package ir.sabkhone.pedometer;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** Daily step records and daily/weekly/monthly aggregation. Pure logic.
 *  Dates are epoch days (days since 1970-01-01, local calendar). */
public final class Stats {
    private Stats() {}

    /** Days-from-civil (Howard Hinnant's algorithm). */
    public static long epochDay(int y, int m, int d) {
        y -= m <= 2 ? 1 : 0;
        long era = Math.floorDiv(y, 400);
        long yoe = y - era * 400;
        long mp = (m + 9) % 12;
        long doy = (153 * mp + 2) / 5 + d - 1;
        long doe = yoe * 365 + yoe / 4 - yoe / 100 + doy;
        return era * 146097 + doe - 719468;
    }

    public static long todayEpochDay() {
        Calendar c = Calendar.getInstance();
        return epochDay(c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH));
    }

    /** [year, month, day] from epoch day. */
    public static int[] civil(long epochDay) {
        long z = epochDay + 719468;
        long era = Math.floorDiv(z, 146097);
        long doe = z - era * 146097;
        long yoe = (doe - doe / 1460 + doe / 36524 - doe / 146096) / 365;
        long y = yoe + era * 400;
        long doy = doe - (365 * yoe + yoe / 4 - yoe / 100);
        long mp = (5 * doy + 2) / 153;
        long d = doy - (153 * mp + 2) / 5 + 1;
        long m = mp + (mp < 10 ? 3 : -9);
        if (m <= 2) y += 1;
        return new int[]{(int) y, (int) m, (int) d};
    }

    /** Last 7 days ending today (oldest first), missing days = 0. */
    public static List<Long> last7Days(Map<Long, Long> byDay, long today) {
        List<Long> out = new ArrayList<>();
        for (long d = today - 6; d <= today; d++) out.add(byDay.getOrDefault(d, 0L));
        return out;
    }

    /** Days of today's calendar month up to today (1st..today), missing = 0. */
    public static List<Long> currentMonth(Map<Long, Long> byDay, long today) {
        int[] c = civil(today);
        long first = epochDay(c[0], c[1], 1);
        List<Long> out = new ArrayList<>();
        for (long d = first; d <= today; d++) out.add(byDay.getOrDefault(d, 0L));
        return out;
    }

    public static long sum(List<Long> xs) {
        long s = 0; for (long x : xs) s += x; return s;
    }

    public static double average(List<Long> xs) {
        return xs.isEmpty() ? 0 : (double) sum(xs) / xs.size();
    }

    public static Map<Long, Long> toMap(List<long[]> rows) {
        Map<Long, Long> m = new TreeMap<>();
        for (long[] r : rows) m.put(r[0], r[1]);
        return m;
    }
}
