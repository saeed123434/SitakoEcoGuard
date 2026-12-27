package com.sitakoecoguard;

import com.sitakoecoguard.database.EcoDatabase;
import com.sitakoecoguard.monitor.SpikeDetector;
import com.sitakoecoguard.util.FormatUtil;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;

class SitakoEcoGuardTest {

    @Test
    void formatMoneyAndRelativeTime() {
        assertEquals("$500.00", FormatUtil.money(500.0));
        assertEquals("$25.50K", FormatUtil.money(25_500.0));
        assertEquals("$3.25M", FormatUtil.money(3_250_000.0));
        assertEquals("-$1.50B", FormatUtil.money(-1_500_000_000.0));
        assertEquals("+$100.00K", FormatUtil.signedMoney(100_000.0));
        assertEquals("45s ago", FormatUtil.relativeTime(1000L, 46_000L));
        assertEquals("5m ago", FormatUtil.relativeTime(0L, 300_000L));
    }

    @Test
    void spikeDetectorThresholdsAndCooldown() {
        SpikeDetector detector = new SpikeDetector(10, 250_000.0, 1_000_000.0, 750_000.0, 5);
        UUID id = UUID.randomUUID();
        long t0 = 1_000_000L;

        assertEquals(SpikeDetector.Severity.NONE, detector.recordAndEvaluate(id, 50_000.0, t0).severity());
        assertEquals(SpikeDetector.Severity.NONE, detector.recordAndEvaluate(id, 120_000.0, t0 + 60_000L).severity());

        // +300k in 2 mins -> WARNING
        SpikeDetector.Evaluation warn = detector.recordAndEvaluate(id, 350_000.0, t0 + 120_000L);
        assertEquals(SpikeDetector.Severity.WARNING, warn.severity());
        assertEquals(300_000.0, warn.delta(), 0.01);

        // Immediately again within cooldown -> suppressed (NONE)
        SpikeDetector.Evaluation cooled = detector.recordAndEvaluate(id, 400_000.0, t0 + 150_000L);
        assertEquals(SpikeDetector.Severity.NONE, cooled.severity());

        // After cooldown + huge +1.2M jump -> CRITICAL
        SpikeDetector.Evaluation crit = detector.recordAndEvaluate(id, 1_600_000.0, t0 + 500_000L);
        assertEquals(SpikeDetector.Severity.CRITICAL, crit.severity());
    }

    @Test
    void sqliteDatabaseRoundTrip(@TempDir Path tmp) throws Exception {
        File dbFile = tmp.resolve("ecoguard.db").toFile();
        EcoDatabase db = new EcoDatabase(dbFile, Logger.getLogger("Test"));
        db.init();
        try {
            UUID p1 = UUID.randomUUID();
            UUID p2 = UUID.randomUUID();
            long now = 10_000_000L;

            db.recordSnapshot(now - 600_000L, p1, "RichMiner", 100_000.0);
            db.recordSnapshot(now, p1, "RichMiner", 650_000.0);
            db.recordSnapshot(now - 600_000L, p2, "Builder", 50_000.0);
            db.recordSnapshot(now, p2, "Builder", 80_000.0);

            List<EcoDatabase.EarnerRow> top = db.getTopEarners(now - 3_600_000L, 10);
            assertEquals(2, top.size());
            assertEquals("RichMiner", top.get(0).playerName());
            assertEquals(550_000.0, top.get(0).netGain(), 0.01);

            db.recordAlert(now, p1, "RichMiner", 550_000.0, 10, 650_000.0, "WARNING", "Rapid balance spike");
            assertEquals(1, db.getRecentAlerts(5).size());
            assertEquals(1, db.getPlayerAlerts("richminer", 5).size());

            db.recordSupply(now - 10_000L, 10_000_000.0, 50);
            db.recordSupply(now, 12_000_000.0, 55);
            assertEquals(12_000_000.0, db.getLatestSupply().totalSupply(), 0.01);
            assertEquals(10_000_000.0, db.getOldestSupplySince(now - 86_400_000L).totalSupply(), 0.01);
        } finally {
            db.close();
        }
    }
}
