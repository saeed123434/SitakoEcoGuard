package com.sitakoecoguard.monitor;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Pure, testable rolling-window balance spike detector.
 */
public final class SpikeDetector {

    public enum Severity {
        NONE,
        WARNING,
        CRITICAL
    }

    public record Sample(long timestampMillis, double balance) {}

    public record Evaluation(
            Severity severity,
            double delta,
            int windowMinutes,
            double currentBalance,
            String reason
    ) {}

    private final Map<UUID, Deque<Sample>> history = new ConcurrentHashMap<>();
    private final Map<UUID, Long> lastAlertTime = new ConcurrentHashMap<>();

    private final long windowMillis;
    private final int windowMinutes;
    private final double warningThreshold;
    private final double criticalThreshold;
    private final double hourlyThreshold;
    private final long cooldownMillis;

    public SpikeDetector(int windowMinutes, double warningThreshold, double criticalThreshold,
                         double hourlyThreshold, int cooldownMinutes) {
        this.windowMinutes = Math.max(1, windowMinutes);
        this.windowMillis = this.windowMinutes * 60_000L;
        this.warningThreshold = Math.max(1.0, warningThreshold);
        this.criticalThreshold = Math.max(this.warningThreshold, criticalThreshold);
        this.hourlyThreshold = Math.max(1.0, hourlyThreshold);
        this.cooldownMillis = Math.max(1, cooldownMinutes) * 60_000L;
    }

    public Evaluation recordAndEvaluate(UUID uuid, double balance, long nowMillis) {
        Deque<Sample> deque = history.computeIfAbsent(uuid, k -> new ArrayDeque<>());
        synchronized (deque) {
            deque.addLast(new Sample(nowMillis, balance));
            long hourCutoff = nowMillis - 3_600_000L;
            while (deque.size() > 2 && deque.peekFirst().timestampMillis() < hourCutoff) {
                deque.removeFirst();
            }

            // Find earliest sample inside the short spike window (or last sample just before it)
            double shortBaseline = balance;
            long shortCutoff = nowMillis - windowMillis;
            for (Sample s : deque) {
                if (s.timestampMillis() >= shortCutoff) {
                    shortBaseline = s.balance();
                    break;
                }
                shortBaseline = s.balance();
            }

            double hourBaseline = deque.peekFirst().balance();
            double shortDelta = balance - shortBaseline;
            double hourDelta = balance - hourBaseline;

            Severity sev = Severity.NONE;
            double reportDelta = shortDelta;
            int reportWindow = windowMinutes;
            String reason = "";

            if (shortDelta >= criticalThreshold) {
                sev = Severity.CRITICAL;
                reason = "Rapid balance spike (CRITICAL)";
            } else if (shortDelta >= warningThreshold) {
                sev = Severity.WARNING;
                reason = "Rapid balance spike";
            } else if (hourDelta >= hourlyThreshold) {
                sev = Severity.WARNING;
                reportDelta = hourDelta;
                reportWindow = 60;
                reason = "High sustained 1h earnings";
            }

            if (sev == Severity.NONE) {
                return new Evaluation(Severity.NONE, shortDelta, windowMinutes, balance, "");
            }

            Long prevAlert = lastAlertTime.get(uuid);
            if (prevAlert != null && (nowMillis - prevAlert) < cooldownMillis && sev != Severity.CRITICAL) {
                return new Evaluation(Severity.NONE, reportDelta, reportWindow, balance, "cooldown");
            }
            if (prevAlert != null && (nowMillis - prevAlert) < (cooldownMillis / 2L)) {
                return new Evaluation(Severity.NONE, reportDelta, reportWindow, balance, "cooldown");
            }
            lastAlertTime.put(uuid, nowMillis);
            return new Evaluation(sev, reportDelta, reportWindow, balance, reason);
        }
    }

    public void remove(UUID uuid) {
        history.remove(uuid);
    }
}
