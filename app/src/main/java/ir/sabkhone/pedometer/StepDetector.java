package ir.sabkhone.pedometer;

/** Accelerometer-based step detection for phones without a step-counter
 *  sensor (e.g. Jupiter N25). Pure logic: feed timestamped accelerometer
 *  samples (m/s²), it returns true when a step is detected.
 *
 *  Method: track a slow baseline (≈ gravity), look at dynamic acceleration
 *  above it, smoothed; a step is a rise above THRESHOLD after having fallen
 *  below REARM, with a refractory period so one footfall counts once. */
public final class StepDetector {
    static final double THRESHOLD = 1.1;   // m/s² dynamic, smoothed
    static final double REARM = 0.35;
    static final long MIN_INTERVAL_MS = 280;

    private double baseline = 9.81;
    private double smoothed = 0;
    private boolean armed = true;
    private long lastStepMs = -10000;
    private boolean first = true;

    public boolean onSample(long tMs, double x, double y, double z) {
        double mag = Math.sqrt(x * x + y * y + z * z);
        if (first) { baseline = mag; first = false; }
        // slow baseline follows gravity/orientation, not footsteps
        baseline += 0.02 * (mag - baseline);
        double dyn = mag - baseline;
        smoothed += 0.35 * (dyn - smoothed);
        if (smoothed < REARM) armed = true;
        if (armed && smoothed > THRESHOLD && tMs - lastStepMs >= MIN_INTERVAL_MS) {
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
