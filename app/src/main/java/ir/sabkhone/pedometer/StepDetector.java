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

    public boolean onSample(long tMs, double x, double y, double z) {
        double mag = Math.sqrt(x * x + y * y + z * z);
        if (first) { baseline = mag; first = false; }
        // slow baseline follows gravity/orientation, not footsteps
        baseline += 0.02 * (mag - baseline);
        double dyn = mag - baseline;
        smoothed += 0.35 * (dyn - smoothed);
        if (smoothed < rearm) armed = true;
        if (armed && smoothed > threshold && tMs - lastStepMs >= MIN_INTERVAL_MS) {
            armed = false;
            lastStepMs = tMs;
            return true;
        }
        return false;
    }

    public void reset() {
        baseline = 9.81; smoothed = 0; armed = true; lastStepMs = -10000; first = true;
    }
}
