package com.sitakoecoguard.monitor;

import com.sitakoecoguard.SitakoEcoGuardPlugin;
import com.sitakoecoguard.database.EcoDatabase;
import com.sitakoecoguard.util.FormatUtil;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.milkbowl.vault.economy.Economy;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.scheduler.BukkitTask;

import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public final class BalanceMonitor implements Listener {

    private static final MiniMessage MM = MiniMessage.miniMessage();

    private final SitakoEcoGuardPlugin plugin;
    private final EcoDatabase database;
    private volatile SpikeDetector detector;
    private BukkitTask sampleTask;
    private BukkitTask supplyTask;
    private volatile boolean supplyScanning = false;

    public BalanceMonitor(SitakoEcoGuardPlugin plugin, EcoDatabase database) {
        this.plugin = plugin;
        this.database = database;
        reloadSettings();
    }

    public void reloadSettings() {
        var cfg = plugin.getConfig();
        this.detector = new SpikeDetector(
                cfg.getInt("monitoring.spike-window-minutes", 10),
                cfg.getDouble("monitoring.warning-gain-threshold", 250000.0),
                cfg.getDouble("monitoring.critical-gain-threshold", 1000000.0),
                cfg.getDouble("monitoring.hourly-gain-threshold", 750000.0),
                cfg.getInt("monitoring.alert-cooldown-minutes", 5)
        );
        stop();
        long intervalTicks = Math.max(10L, cfg.getLong("monitoring.check-interval-seconds", 30L)) * 20L;
        this.sampleTask = Bukkit.getScheduler().runTaskTimer(plugin, this::sampleOnlinePlayers, 100L, intervalTicks);

        long supplyTicks = Math.max(5L, cfg.getLong("monitoring.supply-scan-interval-minutes", 15L)) * 60L * 20L;
        this.supplyTask = Bukkit.getScheduler().runTaskTimer(plugin, this::triggerSupplyScan, 200L, supplyTicks);
    }

    public void stop() {
        if (sampleTask != null) {
            sampleTask.cancel();
            sampleTask = null;
        }
        if (supplyTask != null) {
            supplyTask.cancel();
            supplyTask = null;
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player p = event.getPlayer();
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (!p.isOnline()) return;
            Economy eco = plugin.getEconomy();
            if (eco == null) return;
            double bal = safeBalance(eco, p);
            long now = System.currentTimeMillis();
            detector.recordAndEvaluate(p.getUniqueId(), bal, now);
            Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> database.recordSnapshot(now, p.getUniqueId(), p.getName(), bal));
        }, 40L);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        Player p = event.getPlayer();
        Economy eco = plugin.getEconomy();
        if (eco != null) {
            double bal = safeBalance(eco, p);
            long now = System.currentTimeMillis();
            Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> database.recordSnapshot(now, p.getUniqueId(), p.getName(), bal));
        }
        detector.remove(p.getUniqueId());
    }

    private void sampleOnlinePlayers() {
        Economy eco = plugin.getEconomy();
        if (eco == null) return;
        boolean exemptOps = plugin.getConfig().getBoolean("monitoring.exempt-ops", false);
        long now = System.currentTimeMillis();
        List<PlayerSnapshot> batch = new ArrayList<>();

        for (Player p : Bukkit.getOnlinePlayers()) {
            double bal = safeBalance(eco, p);
            batch.add(new PlayerSnapshot(p.getUniqueId(), p.getName(), bal));

            boolean exempt = p.hasPermission("sitakoecoguard.exempt") || (exemptOps && p.isOp());
            SpikeDetector.Evaluation eval = detector.recordAndEvaluate(p.getUniqueId(), bal, now);
            if (!exempt && eval.severity() != SpikeDetector.Severity.NONE) {
                handleAlert(p.getUniqueId(), p.getName(), eval, now);
            }
        }

        if (!batch.isEmpty()) {
            long retentionMs = Math.max(1L, plugin.getConfig().getLong("monitoring.snapshot-retention-hours", 48L)) * 3_600_000L;
            Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
                for (PlayerSnapshot s : batch) {
                    database.recordSnapshot(now, s.uuid, s.name, s.balance);
                }
                database.pruneSnapshotsOlderThan(now - retentionMs);
            });
        }
    }

    private void handleAlert(UUID uuid, String name, SpikeDetector.Evaluation eval, long now) {
        String sevName = eval.severity().name();
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () ->
                database.recordAlert(now, uuid, name, eval.delta(), eval.windowMinutes(), eval.currentBalance(), sevName, eval.reason()));

        boolean critical = eval.severity() == SpikeDetector.Severity.CRITICAL;
        String badge = critical ? "<dark_red><bold>CRITICAL</bold></dark_red>" : "<gold><bold>ALERT</bold></gold>";
        Component msg = MM.deserialize(
                        "<dark_gray>[<gradient:#ff5555:#ffaa00><bold>EcoGuard</bold></gradient>]</dark_gray> "
                                + badge + " <white><bold>" + name + "</bold></white> <gray>gained</gray> "
                                + "<green><bold>" + FormatUtil.signedMoney(eval.delta()) + "</bold></green> "
                                + "<gray>in " + eval.windowMinutes() + "m</gray> "
                                + "<dark_gray>(Bal: <yellow>" + FormatUtil.money(eval.currentBalance()) + "</yellow>)</dark_gray> "
                                + "<aqua><underlined>[Audit]</underlined></aqua>")
                .clickEvent(ClickEvent.runCommand("/ecoaudit player " + name))
                .hoverEvent(HoverEvent.showText(MM.deserialize("<yellow>Click to inspect " + name + "'s economy alerts")));

        for (Player staff : Bukkit.getOnlinePlayers()) {
            if (staff.hasPermission("sitakoecoguard.alerts")) {
                staff.sendMessage(msg);
                staff.playSound(staff.getLocation(), critical ? Sound.ENTITY_ENDER_DRAGON_GROWL : Sound.BLOCK_NOTE_BLOCK_PLING, 0.7f, critical ? 0.8f : 1.4f);
            }
        }
        plugin.getLogger().warning("[EcoGuard " + sevName + "] " + name + " gained " + FormatUtil.signedMoney(eval.delta())
                + " in " + eval.windowMinutes() + "m (Bal: " + FormatUtil.money(eval.currentBalance()) + ") - " + eval.reason());

        String webhook = plugin.getConfig().getString("discord.webhook-url", "");
        boolean onlyCrit = plugin.getConfig().getBoolean("discord.alert-only-critical", false);
        if (webhook != null && !webhook.isBlank() && (!onlyCrit || critical)) {
            Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> postDiscordWebhook(webhook, name, eval, critical));
        }
    }

    private void postDiscordWebhook(String webhookUrl, String playerName, SpikeDetector.Evaluation eval, boolean critical) {
        try {
            int color = critical ? 15158332 : 15844367;
            String title = (critical ? "CRITICAL" : "ALERT") + " Economy Spike: " + playerName;
            String desc = "Gained **" + FormatUtil.signedMoney(eval.delta()) + "** in **" + eval.windowMinutes()
                    + "m**\\nNew Balance: **" + FormatUtil.money(eval.currentBalance()) + "**\\nReason: " + eval.reason();
            String json = "{\"embeds\":[{\"title\":\"" + escapeJson(title) + "\",\"description\":\""
                    + escapeJson(desc) + "\",\"color\":" + color + "}]}";
            HttpURLConnection conn = (HttpURLConnection) new URL(webhookUrl).openConnection();
            conn.setRequestMethod("POST");
            conn.setConnectTimeout(5000);
            conn.setReadTimeout(5000);
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "application/json");
            try (OutputStream os = conn.getOutputStream()) {
                os.write(json.getBytes(StandardCharsets.UTF_8));
            }
            conn.getResponseCode();
            conn.disconnect();
        } catch (Exception ignored) {}
    }

    private static String escapeJson(String s) {
        return s.replace("\\", "\\\\").replace("\"", "\\\"");
    }

    /**
     * Chunked main-thread Vault balance scan (50 OfflinePlayers per tick) so calculating
     * total server money supply never stalls TPS even with thousands of players.
     */
    public void triggerSupplyScan() {
        Economy eco = plugin.getEconomy();
        if (eco == null || supplyScanning) return;
        supplyScanning = true;
        OfflinePlayer[] all = Bukkit.getOfflinePlayers();
        final int[] index = {0};
        final double[] total = {0.0};
        final int[] count = {0};

        Bukkit.getScheduler().runTaskTimer(plugin, task -> {
            if (!plugin.isEnabled()) {
                supplyScanning = false;
                task.cancel();
                return;
            }
            int limit = Math.min(all.length, index[0] + 50);
            while (index[0] < limit) {
                OfflinePlayer op = all[index[0]++];
                if (op == null || op.getUniqueId() == null) continue;
                try {
                    double b = eco.getBalance(op);
                    if (Double.isFinite(b) && b > 0) {
                        total[0] += b;
                        count[0]++;
                    }
                } catch (Exception ignored) {}
            }
            if (index[0] >= all.length) {
                task.cancel();
                supplyScanning = false;
                long now = System.currentTimeMillis();
                double finalTotal = total[0];
                int finalCount = count[0];
                Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> database.recordSupply(now, finalTotal, finalCount));
            }
        }, 1L, 1L);
    }

    private static double safeBalance(Economy eco, OfflinePlayer player) {
        try {
            double b = eco.getBalance(player);
            return Double.isFinite(b) ? b : 0.0;
        } catch (Exception e) {
            return 0.0;
        }
    }

    private record PlayerSnapshot(UUID uuid, String name, double balance) {}
}
