package ir.sabkhone.pedometer;

import java.util.List;

/** Activity recognition (v0.1.51): normal walk / fast walk / run
 *  estimated from cadence (steps per minute) and, when a GPS route
 *  gives it, speed. Pure logic, unit-tested. Always labeled an
 *  estimate in the UI — cadence alone cannot prove running (a fast
 *  walk and a slow jog overlap), and a vehicle can look fast, which
 *  is why route gaps are excluded before speed is computed. */
public final class Movement {
    private Movement() {}

    public static final int UNKNOWN = 0;
    public static final int WALK = 1;      // پیاده‌روی معمولی
    public static final int FAST_WALK = 2; // پیاده‌روی سریع
    public static final int RUN = 3;       // دویدن

    // Cadence thresholds (steps/min): typical walk 90-110, brisk
    // 115-135, running 140+ (most runners sit at 150-180).
    public static final double CADENCE_FAST = 115;
    public static final double CADENCE_RUN = 140;
    public static final double CADENCE_MIN_WALK = 40;
    // Speed thresholds (km/h): walk 3-5, brisk 5.5-6.5, run 8+.
    public static final double SPEED_FAST_KMH = 5.5;
    public static final double SPEED_RUN_KMH = 8.0;
    public static final double SPEED_MIN_WALK_KMH = 1.5;

    private static int byCadence(double spm) {
        if (spm >= CADENCE_RUN) return RUN;
        if (spm >= CADENCE_FAST) return FAST_WALK;
        if (spm >= CADENCE_MIN_WALK) return WALK;
        return UNKNOWN;
    }

    private static int bySpeed(double kmh) {
        if (kmh >= SPEED_RUN_KMH) return RUN;
        if (kmh >= SPEED_FAST_KMH) return FAST_WALK;
        if (kmh >= SPEED_MIN_WALK_KMH) return WALK;
        return UNKNOWN;
    }

    /** Classify from cadence and/or speed (0 = unknown for either).
     *  When both speak, the stronger signal wins: a runner with a
     *  long stride may show brisk cadence but running speed, and a
     *  short-stride fast walker the reverse. */
    public static int classify(double cadenceSpm, double speedKmh) {
        return Math.max(byCadence(cadenceSpm), bySpeed(speedKmh));
    }

    public static String labelFa(int kind) {
        switch (kind) {
            case WALK: return "پیاده‌روی معمولی";
            case FAST_WALK: return "پیاده‌روی سریع";
            case RUN: return "دویدن";
            default: return "نامشخص";
        }
    }

    /** Pose for the drawn person icon (v0.1.76): the kind itself,
     *  clamped — unknown activity stands still, never fakes a run. */
    public static int personPose(int kind) {
        return kind < UNKNOWN ? UNKNOWN : Math.min(kind, RUN);
    }

    /** Plain label beside the person icon on the home photo. */
    public static String personLabelFa(int kind) {
        switch (personPose(kind)) {
            case WALK: return "پیاده‌روی";
            case FAST_WALK: return "پیاده‌روی سریع";
            case RUN: return "دویدن";
            default: return "آماده حرکت";
        }
    }

    public static String iconFa(int kind) {
        switch (kind) {
            case WALK: return "🚶";
            case FAST_WALK: return "🚶‍♂️💨";
            case RUN: return "🏃";
            default: return "❔";
        }
    }

    /** Live home line, estimate labeled, cadence shown so the user
     *  can judge it: «نوع حرکت (تخمینی): پیاده‌روی سریع — حدود ۱۲۵
     *  قدم در دقیقه». Empty when there is nothing honest to say. */
    public static String liveLineFa(double cadenceSpm) {
        int kind = classify(cadenceSpm, 0);
        if (kind == UNKNOWN) return "";
        return iconFa(kind) + " نوع حرکت (تخمینی): " + labelFa(kind)
                + " — حدود " + Fa.num(Math.round(cadenceSpm))
                + " قدم در دقیقه";
    }

    /** Dominant activity of a finished route from its average
     *  cadence (steps / moving minutes) and average speed. */
    public static int routeKind(long steps, long movingMs,
                                double avgSpeedKmh) {
        double cadence = (steps > 0 && movingMs > 0)
                ? steps / (movingMs / 60000.0) : 0;
        return classify(cadence, avgSpeedKmh);
    }

    /** Route-card line; empty when unknown (never a fake label). */
    public static String routeLineFa(long steps, long movingMs,
                                     double avgSpeedKmh) {
        int kind = routeKind(steps, movingMs, avgSpeedKmh);
        if (kind == UNKNOWN) return "";
        return iconFa(kind) + " نوع حرکت (تخمینی): " + labelFa(kind);
    }

    /** Cadence steps/min from credited-step timestamps in the last
     *  minute. Needs at least 5 steps spanning 5+ seconds, else 0
     *  (too little evidence); extrapolates the observed span so a
     *  walk that just started still classifies within seconds. */
    public static double cadenceSpm(List<Long> stepTimesMs, long nowMs) {
        if (stepTimesMs == null) return 0;
        long from = nowMs - 60000L;
        int n = 0;
        long first = Long.MAX_VALUE, last = Long.MIN_VALUE;
        for (Long t : stepTimesMs) {
            if (t == null || t < from || t > nowMs) continue;
            n++;
            if (t < first) first = t;
            if (t > last) last = t;
        }
        if (n < 5 || last - first < 5000) return 0;
        // intervals between first and last step, not n steps of time
        double minutes = (last - first) / 60000.0;
        return (n - 1) / minutes;
    }

    /** Plain explanation of the thresholds for settings/home caption. */
    public static String explainFa() {
        return "نوع حرکت از آهنگ قدم تخمین زده می‌شود: کمتر از "
                + Fa.num((int) CADENCE_FAST) + " قدم در دقیقه پیاده‌روی "
                + "معمولی، " + Fa.num((int) CADENCE_FAST) + " تا "
                + Fa.num((int) CADENCE_RUN - 1) + " پیاده‌روی سریع و "
                + Fa.num((int) CADENCE_RUN) + " به بالا دویدن. تخمینی "
                + "است؛ پیاده‌روی خیلی سریع و دویدن آرام به هم نزدیک‌اند.";
    }
}
