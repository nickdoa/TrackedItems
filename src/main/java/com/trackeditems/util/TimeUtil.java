package com.trackeditems.util;

import java.util.concurrent.TimeUnit;

/**
 * Formats elapsed time for the GUI lore. Only non-zero units are shown, largest
 * first, so a leading/trailing zero unit never appears.
 *
 * <ul>
 *   <li>One day or older &rarr; {@code Xd ago} (e.g. {@code 3d ago}).</li>
 *   <li>Otherwise &rarr; the non-zero hour/minute/second parts (e.g. {@code 2h 14m 8s ago},
 *       {@code 11m ago}, {@code 8s ago}).</li>
 * </ul>
 *
 * The surrounding parentheses, if any, come from the configurable lore template.
 */
public final class TimeUtil {

    private TimeUtil() {
    }

    /**
     * Formats the time elapsed between {@code thenEpochMillis} and now.
     *
     * @param thenEpochMillis a past instant in epoch millis
     * @return a human-readable "... ago" string with zero units omitted
     */
    public static String since(long thenEpochMillis) {
        long diff = System.currentTimeMillis() - thenEpochMillis;
        if (diff < 0) {
            diff = 0;
        }

        long totalSeconds = TimeUnit.MILLISECONDS.toSeconds(diff);

        // One day or older: show only whole days.
        long days = totalSeconds / 86_400L;
        if (days >= 1) {
            return days + "d ago";
        }

        long hours = (totalSeconds % 86_400L) / 3_600L;
        long minutes = (totalSeconds % 3_600L) / 60L;
        long seconds = totalSeconds % 60L;

        StringBuilder sb = new StringBuilder();
        if (hours > 0) {
            sb.append(hours).append("h ");
        }
        if (minutes > 0) {
            sb.append(minutes).append("m ");
        }
        if (seconds > 0) {
            sb.append(seconds).append("s ");
        }
        if (sb.length() == 0) {
            sb.append("0s "); // brand new / sub-second
        }
        return sb.append("ago").toString();
    }
}
