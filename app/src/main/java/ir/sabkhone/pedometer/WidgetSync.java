package ir.sabkhone.pedometer;

/** Pure widget-sync logic (no Android deps, unit-testable).
 *
 *  v0.1.25: the home-screen widget showed «0» while the app counted.
 *  The widget already read Db.stepsOn(today) at render time, but the
 *  fancy RemoteViews carried ~400KB of bitmaps (gradient background +
 *  progress bar) parceled to the launcher on every refresh; a launcher
 *  that rejects or drops that update keeps showing the initial layout
 *  (whose placeholder text was «۰ قدم») while refreshAll returned
 *  normally and diagnostics logged «ویجت به‌روز شد» with the service's
 *  in-memory count — success that was never verified. The redesign
 *  drops bitmaps entirely (shape drawables + ProgressBar), renders the
 *  authoritative DB value (never below the live service count for the
 *  same day), and diagnostics logs the value actually rendered. */
public final class WidgetSync {
    private WidgetSync() {}

    /** Step-driven widget refresh throttle: at most one per ~5s. */
    public static final long THROTTLE_MS = 5000;

    /** Steps the widget must show: the DB value for today, but never
     *  less than the counting service's live count for the SAME day
     *  (a failed DB write must not make the widget fall behind the app).
     *  A service count from another day (process alive across midnight,
     *  service dead since yesterday) is ignored — day rollover shows
     *  today's DB value, not yesterday's leftover. */
    public static long stepsToRender(long dbSteps, long serviceSteps,
                                     long serviceDay, long today) {
        long live = serviceDay == today ? Math.max(0, serviceSteps) : 0;
        return Math.max(Math.max(0, dbSteps), live);
    }

    /** Milliseconds to wait before a step-driven widget refresh.
     *  force (start/resume/reset/goal/app-open) and the first refresh
     *  after a reset/start (lastMs reset to 0) are never suppressed by
     *  the throttle; a clock jump backwards refreshes immediately. */
    public static long waitMs(long lastMs, long nowMs, boolean force) {
        if (force || lastMs <= 0 || nowMs < lastMs) return 0;
        return Math.max(0, THROTTLE_MS - (nowMs - lastMs));
    }

    /** Thin progress bar position, 0..1000 (permille of goal). */
    public static int progressPermille(long steps, int goal) {
        return (int) Math.round(Features.goalFraction(steps, goal) * 1000);
    }
}
