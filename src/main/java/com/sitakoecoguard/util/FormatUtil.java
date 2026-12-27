package com.sitakoecoguard.util;

import java.util.Locale;

public final class FormatUtil {

    private FormatUtil() {}

    public static String money(double amount) {
        double abs = Math.abs(amount);
        String sign = amount < 0 ? "-" : "";
        if (abs >= 1_000_000_000.0) {
            return String.format(Locale.US, "%s$%.2fB", sign, abs / 1_000_000_000.0);
        }
        if (abs >= 1_000_000.0) {
            return String.format(Locale.US, "%s$%.2fM", sign, abs / 1_000_000.0);
        }
        if (abs >= 1_000.0) {
            return String.format(Locale.US, "%s$%.2fK", sign, abs / 1_000.0);
        }
        return String.format(Locale.US, "%s$%.2f", sign, abs);
    }

    public static String signedMoney(double amount) {
        return (amount >= 0 ? "+" : "") + money(amount);
    }

    public static String relativeTime(long timestampMillis, long nowMillis) {
        long diffSec = Math.max(0L, (nowMillis - timestampMillis) / 1000L);
        if (diffSec < 60) return diffSec + "s ago";
        if (diffSec < 3600) return (diffSec / 60) + "m ago";
        if (diffSec < 86400) return (diffSec / 3600) + "h " + ((diffSec % 3600) / 60) + "m ago";
        return (diffSec / 86400) + "d ago";
    }
}
