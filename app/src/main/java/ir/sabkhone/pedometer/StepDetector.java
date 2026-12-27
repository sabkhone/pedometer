package ir.sabkhone.pedometer;

/** Accelerometer-based step detection for phones without a step-counter
 *  sensor (e.g. Jupiter N25). Pure logic: feed timestamped accelerometer
 *  samples (m/s²), it returns true when a step is detected.
 *
 *  Method: track a slow baseline (≈ gravity), look at dynamic acceleration
 *  above it, smoothed; a step is a rise above the threshold after having
 *  fallen below the rearm level, with a refractory period so one footfall
 *  counts once.
 *
 *  v0.1.13 reliability (Pouria's Jupiter counted sometimes, sometimes not):
 *  filters are TIME-aware (alpha from the sample interval), because many
 *  phones throttle accelerometer delivery with the screen off — fixed
 *  per-sample alphas silently changed the effective threshold with the
 *  sampling rate. The threshold also adapts down (bounded) toward the
 *  recent rhythmic peak level, so consistent gentle steps below the fixed
 *  threshold still count, and a long sample gap re-baselines instead of
 *  firing a false step on resume.
 *
 *  Sensitivity is user-adjustable, level 1 (خیلی کم) … 10 (خیلی زیاد),
 *  default 8 (زیاد, per Pouria 2026-12-27: «حساسیت رو هم بالا بذار ولی
 *  دستی هم بشه قابل تنظیم باشه»). Higher level = lower threshold = gentler
 *  steps still count, at the risk of counting non-step movement. */
public final class StepDetector {
    public static final int MIN_LEVEL = 1;
    public static final int MAX_LEVEL = 10;
    public static final int DEFAULT_LEVEL = 8; // زیاد
    static final long MIN_INTERVAL_MS = 280;

    private int level;
    private double threshold;
    private double rearm;

    private double baseline = 9.81;
    private double smoothed = 0;
    private boolean armed = true;
    private long lastStepMs = -10000;
    private boolean first = true;
    private long lastSampleMs = -1;
    /** EMA of recent positive peaks of the smoothed signal. */
    private double peakEma = 0;
    private double prevSmoothed = 0;
    private boolean rising = false;

    // filter time constants (ms): baseline follows gravity slowly,
    // smoothing keeps footfall shape but kills vehicle buzz
    static final double BASELINE_TAU_MS = 2500;
    static final double SMOOTH_TAU_MS = 70;
    /** Sample gap longer than this = delivery was throttled/paused. */
    static final long GAP_MS = 2000;
    /** Adaptive threshold never drops below this fraction of the user's. */
    static final double ADAPT_FLOOR = 0.58;

    public StepDetector() { this(DEFAULT_LEVEL); }

    public StepDetector(int sensitivityLevel) { setSensitivity(sensitivityLevel); }

    /** Apply a new sensitivity level live, without losing detector state. */
    public void setSensitivity(int sensitivityLevel) {
        level = clampLevel(sensitivityLevel);
        threshold = thresholdFor(level);
        rearm = rearmFor(level);
    }

    public int sensitivity() { return level; }
    public double threshold() { return threshold; }

    public static int clampLevel(int level) {
        return Math.max(MIN_LEVEL, Math.min(MAX_LEVEL, level));
    }

    /** Dynamic-acceleration threshold (m/s², smoothed) for a level.
     *  Level 5 ≈ the old fixed 1.1; default level 8 ≈ 0.62 (gentle steps
     *  count); level 1 ≈ 2.2 (only firm steps); level 10 ≈ 0.43. */
    public static double thresholdFor(int level) {
        return 2.2 * Math.exp(-0.18 * (clampLevel(level) - 1));
    }

    public static double rearmFor(int level) {
        return thresholdFor(level) * 0.32;
    }

    public static String labelFa(int level) {
        int l = clampLevel(level);
        if (l <= 2) return "خیلی کم";
        if (l <= 4) return "کم";
        if (l <= 6) return "متوسط";
        if (l <= 8) return "زیاد";
        return "خیلی زیاد";
    }

    /** Effective threshold: the user's, adapted down (bounded) when the
     *  recent rhythmic peaks are consistently gentler than it. */
    public double effectiveThreshold() {
        if (peakEma <= 0) return threshold;
        double adapted = Math.max(threshold * ADAPT_FLOOR, peakEma * 0.62);
        return Math.min(threshold, adapted);
    }

    private static double alphaFor(double tauMs, long dtMs) {
        return 1.0 - Math.exp(-dtMs / tauMs);
    }

    public boolean onSample(long tMs, double x, double y, double z) {
        double mag = Math.sqrt(x * x + y * y + z * z);
        if (first) { baseline = mag; first = false; lastSampleMs = tMs; }
        long dt = tMs - lastSampleMs;
        lastSampleMs = tMs;
        if (dt > GAP_MS) {
            // delivery paused/throttled (screen off, OEM killer): re-baseline
            // so the resume jump is not counted as a step
            baseline = mag; smoothed = 0; prevSmoothed = 0;
            armed = true; rising = false;
            return false;
        }
        if (dt <= 0) dt = 20;
        // slow baseline follows gravity/orientation, not footsteps
        baseline += alphaFor(BASELINE_TAU_MS, dt) * (mag - baseline);
        double dyn = mag - baseline;
        smoothed += alphaFor(SMOOTH_TAU_MS, dt) * (dyn - smoothed);
        // track rhythmic peaks for the adaptive threshold
        if (smoothed > prevSmoothed) rising = true;
        else if (rising && prevSmoothed > rearm) {
            peakEma = peakEma <= 0 ? prevSmoothed
                    : peakEma + 0.25 * (prevSmoothed - peakEma);
            rising = false;
        }
        prevSmoothed = smoothed;
        if (smoothed < rearm) armed = true;
        if (armed && smoothed > effectiveThreshold()
                && tMs - lastStepMs >= MIN_INTERVAL_MS) {
            armed = false;
            lastStepMs = tMs;
            return true;
        }
        return false;
    }

    public void reset() {
        baseline = 9.81; smoothed = 0; armed = true; lastStepMs = -10000;
        first = true; lastSampleMs = -1; peakEma = 0; prevSmoothed = 0;
        rising = false;
    }
}
