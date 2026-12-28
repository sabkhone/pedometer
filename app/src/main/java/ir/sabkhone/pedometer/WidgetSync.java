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

    // --- large widget (v0.1.27, user's reference photo) ---
    /** Persian weekday initials, Jalali week starting Saturday:
     *  شنبه یکشنبه دوشنبه سه‌شنبه چهارشنبه پنجشنبه جمعه. */
    public static final String[] WEEKDAY_LETTERS =
            {"ش", "ی", "د", "س", "چ", "پ", "ج"};

    /** Index into WEEKDAY_LETTERS for an epoch day (1970-01-01 = Thursday
     *  = index 5). Floor-mod so pre-epoch days also work. */
    public static int weekdayIndex(long epochDay) {
        return (int) Math.floorMod(epochDay + 5, 7);
    }

    /** Ring current-lap fill, 0..1 (v0.1.62 second lap): 150% of
     *  goal = half of the gold second lap over the full first lap. */
    public static double ringFraction(long steps, int goal) {
        return Features.ringLapFraction(steps, goal);
    }

    /** True when the widget ring's current lap is the gold lap. */
    public static boolean ringLapIsGold(long steps, int goal) {
        return Features.ringLapIsGold(steps, goal);
    }

    /** Large-widget stat values, Persian digits, same estimates as app. */
    public static String distanceFa(double km, boolean mile) {
        return mile ? Fa.num(Plan.kmToMile(km), 2) + " مایل"
                : Fa.num(km, 2) + " کیلومتر";
    }
    public static String caloriesFa(double kcal) {
        return Fa.num(kcal, 0) + " کالری";
    }
    public static String activeMinutesFa(long steps) {
        return Fa.num(Features.activeMinutes(steps), 0) + " دقیقه";
    }

    /** Thin progress bar position, 0..1000, rescaled past the goal
     *  (v0.1.45) so the bar keeps moving instead of sitting full. */
    public static int progressPermille(long steps, int goal) {
        return (int) Math.round(Features.goalFractionScaled(steps, goal) * 1000);
    }
}
