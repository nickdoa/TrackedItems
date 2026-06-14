package com.trackeditems.util;

import java.util.concurrent.TimeUnit;

/**
 * Formats elapsed time for the GUI lore.
 *
 * <ul>
 *   <li>Less than one day old &rarr; {@code Xh Xm Xs ago} (e.g. {@code 2h 14m 8s ago}).</li>
 *   <li>One day or older &rarr; {@code Xd ago} (e.g. {@code 3d ago}).</li>
 * </ul>
 */
public final class TimeUtil {

    private static final long MILLIS_PER_DAY = TimeUnit.DAYS.toMillis(1);

    private TimeUtil() {
    }

    /**
     * Formats the time elapsed between {@code thenEpochMillis} and now.
     *
     * @param thenEpochMillis a past instant in epoch millis
     * @return a human-readable "... ago" string
     */
    public static String since(long thenEpochMillis) {
        long diff = System.currentTimeMillis() - thenEpochMillis;
        if (diff < 0) {
            diff = 0;
        }

        if (diff >= MILLIS_PER_DAY) {
            long days = TimeUnit.MILLISECONDS.toDays(diff);
            return days + "d ago";
        }

        long hours = TimeUnit.MILLISECONDS.toHours(diff);
        long minutes = TimeUnit.MILLISECONDS.toMinutes(diff) % 60;
        long seconds = TimeUnit.MILLISECONDS.toSeconds(diff) % 60;
        return hours + "h " + minutes + "m " + seconds + "s ago";
    }
}
