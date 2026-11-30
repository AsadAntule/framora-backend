package com.framora.util;

public final class TimeFormat {

    private TimeFormat() {}

    /** Formats milliseconds like the SRS does: 18400 becomes "00:18.400", 3723004 becomes "1:02:03.004". */
    public static String timestamp(long totalMs) {
        long ms = Math.max(0, totalMs);
        long hours = ms / 3_600_000;
        long minutes = (ms / 60_000) % 60;
        long seconds = (ms / 1000) % 60;
        long millis = ms % 1000;
        if (hours > 0) {
            return String.format("%d:%02d:%02d.%03d", hours, minutes, seconds, millis);
        }
        return String.format("%02d:%02d.%03d", minutes, seconds, millis);
    }
}
