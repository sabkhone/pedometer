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
 *  default 6 (متوسط, v0.1.59: the old high default 8 counted phone
 *  shaking as steps on the owner's Jupiter). Higher level = lower
 *  threshold = gentler steps still count, at the risk of counting
 *  non-step movement; lower (slider toward «خیلی کم») = fewer
 *  shake counts.
 *
 *  Shake filter (v0.1.59): shaking the phone in hand is faster and
 *  more irregular than walking — candidate peaks closer than a
 *  running cadence, wild interval swings, a high zero-crossing rate
 *  of the dynamic signal, or violent amplitude all mark shake and
 *  suppress candidates until the motion calms. Regular walking
 *  rhythm (roughly even intervals) passes untouched. */
public final class StepDetector {
    public static final int MIN_LEVEL = 1;
    public static final int MAX_LEVEL = 10;
    public static final int DEFAULT_LEVEL = 6; // متوسط (متعادل)
    static final long MIN_INTERVAL_MS = 330; // ~180 spm ceiling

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
    // shake filter state (v0.1.59)
    private long lastCandidateMs = -10000;
    private long lastIntervalMs = 0;
    private int irregularStrikes = 0;
    private long shakeUntilMs = 0;
    private int dynSign = 0;
    private final long[] crossingMs = new long[16];
    private int crossingHead = 0;
    /** Smoothed dynamic accel above this is a violent shake, not a step. */
    static final double SHAKE_PEAK = 5.0;
    /** Zero crossings of the dynamic signal in 1 s above this = shake
     *  frequency (walking ~2 per step, running ~6/s at 180 spm). */
    static final int SHAKE_CROSSINGS_PER_SEC = 8;

    // filter time constants (ms): baseline follows gravity slowly,
    // smoothing keeps footfall shape but kills vehicle buzz
    static final double BASELINE_TAU_MS = 2500;
    static final double SMOOTH_TAU_MS = 70;
    /** Sample gap longer than this = delivery was throttled/paused. */
    static final long GAP_MS = 2000;
    /** Adaptive threshold never drops below this fraction of the user's. */
    static final double ADAPT_FLOOR = 0.70;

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
            lastCandidateMs = -10000; lastIntervalMs = 0;
            irregularStrikes = 0; shakeUntilMs = 0; dynSign = 0;
            crossingHead = 0;
            java.util.Arrays.fill(crossingMs, 0);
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
        // shake witnesses: violent amplitude or high-frequency sign
        // flips of the dynamic signal (hand shaking, vehicle buzz)
        if (Math.abs(smoothed) > SHAKE_PEAK)
            shakeUntilMs = Math.max(shakeUntilMs, tMs + 1200);
        int sign = dyn > 0.15 ? 1 : dyn < -0.15 ? -1 : 0;
        if (sign != 0) {
            if (dynSign != 0 && sign != dynSign) {
                crossingMs[crossingHead % crossingMs.length] = tMs;
                crossingHead++;
                int recent = 0;
                for (long c : crossingMs)
                    if (c > 0 && tMs - c <= 1000) recent++;
                if (recent >= SHAKE_CROSSINGS_PER_SEC)
                    shakeUntilMs = Math.max(shakeUntilMs, tMs + 1000);
            }
            dynSign = sign;
        }
        if (smoothed < rearm) armed = true;
        if (armed && smoothed > effectiveThreshold()) {
            armed = false;
            long interval = tMs - lastCandidateMs;
            lastCandidateMs = tMs;
            if (tMs < shakeUntilMs) return false; // shaking: no step
            if (interval < MIN_INTERVAL_MS && lastIntervalMs > 0) {
                // faster than a running cadence: shake strike
                if (++irregularStrikes >= 2)
                    shakeUntilMs = tMs + 1200;
                return false;
            }
            if (lastIntervalMs > 0 && interval <= 2000) {
                double ratio = (double) interval / lastIntervalMs;
                if (ratio < 0.55 || ratio > 1.8) {
                    if (++irregularStrikes >= 2) {
                        shakeUntilMs = tMs + 1200;
                        irregularStrikes = 0;
                        return false;
                    }
                } else irregularStrikes = 0;
            } else irregularStrikes = 0;
            if (interval > 0 && interval <= 2000)
                lastIntervalMs = interval;
            if (tMs - lastStepMs < MIN_INTERVAL_MS) return false;
            lastStepMs = tMs;
            return true;
        }
        return false;
    }

    public void reset() {
        baseline = 9.81; smoothed = 0; armed = true; lastStepMs = -10000;
        first = true; lastSampleMs = -1; peakEma = 0; prevSmoothed = 0;
        rising = false;
        lastCandidateMs = -10000; lastIntervalMs = 0;
        irregularStrikes = 0; shakeUntilMs = 0; dynSign = 0;
        crossingHead = 0;
        java.util.Arrays.fill(crossingMs, 0);
    }
}
