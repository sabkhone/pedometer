package ir.sabkhone.pedometer;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** Free pedometer feature logic: goals, streaks, records, pace, BMI,
 *  calendar grid, CSV export, reminder/auto-pause decisions. Pure logic. */
public final class Features {
    private Features() {}

    public static final int DEFAULT_GOAL = 10000;
    /** Range the goal textbox/slider accept (v0.1.12). */
    public static final int GOAL_MIN = 1000, GOAL_MAX = 30000, GOAL_STEP = 500;
    public static int clampGoal(int goal) {
        return Math.max(1000, Math.min(50000, goal));
    }

    /** Parse a goal typed with Persian, Arabic or Latin digits, with or
     *  without thousand separators. Returns -1 when empty, not a plain
     *  whole number, or outside GOAL_MIN..GOAL_MAX. */
    public static int parseGoal(String s) {
        if (s == null) return -1;
        StringBuilder sb = new StringBuilder();
        for (char c : s.trim().toCharArray()) {
            if (c >= '0' && c <= '9') sb.append(c);
            else if (c >= '۰' && c <= '۹') sb.append((char) ('0' + c - '۰'));
            else if (c >= '٠' && c <= '٩') sb.append((char) ('0' + c - '٠'));
            else if (c == '٬' || c == ',' || c == ' ' || c == '‌') { /* separator */ }
            else return -1;
        }
        if (sb.length() == 0 || sb.length() > 6) return -1;
        int v = Integer.parseInt(sb.toString());
        return (v >= GOAL_MIN && v <= GOAL_MAX) ? v : -1;
    }

    /** Slider position (0-based) for a goal, clamped into the slider range. */
    public static int goalToSlider(int goal) {
        int g = Math.max(GOAL_MIN, Math.min(GOAL_MAX, goal));
        return Math.round((g - GOAL_MIN) / (float) GOAL_STEP);
    }
    public static int sliderToGoal(int pos) {
        return GOAL_MIN + Math.max(0, Math.min(
                (GOAL_MAX - GOAL_MIN) / GOAL_STEP, pos)) * GOAL_STEP;
    }

    /** Slider direction convention (v0.1.44): every SeekBar is forced
     *  LAYOUT_DIRECTION_LTR, so the thumb sits at the LEFT for the
     *  minimum value and moves RIGHT as the value rises — deterministic
     *  on every OEM, no RTL mirroring surprises. The end-label row under
     *  a slider must therefore also be LTR with the low label first
     *  (left) and the high label last (right); before this fix the row
     *  inherited the app's RTL direction and rendered «خیلی کم» on the
     *  right under a near-max thumb (owner photo, sensitivity 9/10).
     *  Returns {leftLabel, rightLabel} for an LTR label row. */
    public static String[] sliderEndsFa(String lowLabel, String highLabel) {
        return new String[]{lowLabel, highLabel};
    }

    // --- auto-start vs manual pause (v0.1.12) ---
    /** Counting auto-starts on app open only when the activity permission
     *  is already granted, it is not already running, and the user has not
     *  manually paused (a manual «توقف شمارش» is respected until resume). */
    public static boolean shouldAutoStart(boolean permissionGranted,
                                          boolean manualPause, boolean running) {
        return permissionGranted && !manualPause && !running;
    }

    /** After an app update the process is killed and nothing restarted
     *  counting (owner, v0.1.35: status «متوقف», today shown 0). Restart
     *  when counting was left on — persisted running flag, a recoverable
     *  counter baseline, or a legacy idle soft-pause from an older
     *  version — unless the user manually paused, or battery saver
     *  paused it and saver is still on. */
    public static boolean restartAfterUpdate(boolean wasRunning,
                                             boolean recoverable,
                                             boolean legacyIdlePaused,
                                             boolean manualPause,
                                             boolean saverPaused,
                                             boolean powerSaveOn) {
        if (manualPause) return false;
        if (saverPaused && powerSaveOn) return false;
        return wasRunning || recoverable || legacyIdlePaused || saverPaused;
    }

    /** Today's steps when the day row and the hourly buckets disagree:
     *  the larger wins. A deliberate reset zeroes BOTH, so hours > day
     *  can only be a lost day row (update/kill), never a reset to undo. */
    public static long recoveredTodaySteps(long daySteps, long hoursSum) {
        return Math.max(Math.max(0, daySteps), Math.max(0, hoursSum));
    }

    // --- large system font layout (v0.1.17, Pouria's enlarged font) ---
    /** Side-by-side buttons stack vertically once the system font is
     *  enlarged enough that Persian labels would truncate. */
    public static boolean stackButtons(float fontScale) {
        return fontScale >= 1.2f;
    }

    /** Auto-size floor in sp, lowered as fontScale grows so the effective
     *  minimum size stays readable-but-fitting instead of truncating:
     *  at fontScale 1.5 a 12sp floor would render 18dp and overflow. */
    public static int autoFitMinSp(int minSp, float fontScale) {
        float scale = Math.max(1f, fontScale);
        return Math.max(7, Math.round(minSp / scale));
    }

    /** Scroll target when a settings section expands: header near the top
     *  of the viewport so the opening is visible, never negative. */
    public static int sectionScrollTarget(int headerTopPx, int marginPx) {
        return Math.max(0, headerTopPx - Math.max(0, marginPx));
    }

    // --- reset-to-zero re-baseline (v0.1.12) ---
    /** Steps to add for a step-counter sensor reading. Counting is purely
     *  delta-based, so after a reset (today := 0) the next readings keep
     *  adding from the last seen counter value: no jump, no double count.
     *  A lower reading means the counter restarted (reboot): re-baseline. */
    public static long counterDelta(float lastCounter, float current) {
        if (lastCounter < 0 || current <= lastCounter) return 0;
        return Math.round(current - lastCounter);
    }

    // --- battery saver pause/resume (v0.1.12) ---
    public static final int BATTERY_NONE = 0, BATTERY_PAUSE = 1, BATTERY_RESUME = 2;
    /** Decide what a power-save-mode change (or toggle change) should do.
     *  Saver on + toggle on + counting -> pause. Saver off (or toggle off)
     *  + we paused for saver + user did not manually pause -> resume. */
    public static int batteryDecision(boolean saverOn, boolean toggleOn,
                                      boolean running, boolean manualPause,
                                      boolean pausedBySaver) {
        return batteryDecision(saverOn, toggleOn, running, manualPause,
                pausedBySaver, false);
    }

    /** Idle-paused counts as active for saver purposes: saver turning on
     *  during an idle soft-pause still pauses fully (sensor off), and
     *  saver resume only fires from a saver pause, never from idle. */
    public static int batteryDecision(boolean saverOn, boolean toggleOn,
                                      boolean running, boolean manualPause,
                                      boolean pausedBySaver, boolean pausedByIdle) {
        if (saverOn && toggleOn && (running || pausedByIdle)) return BATTERY_PAUSE;
        if ((!saverOn || !toggleOn) && pausedBySaver && !manualPause && !running)
            return BATTERY_RESUME;
        return BATTERY_NONE;
    }

    // --- pause kinds (v0.1.23): manual is respected forever, idle is a
    // soft pause that resumes on movement, saver resumes when saver ends
    public static final int PAUSE_NONE = 0, PAUSE_MANUAL = 1,
            PAUSE_IDLE = 2, PAUSE_SAVER = 3;

    public static int pauseKind(boolean manualPause, boolean pausedByIdle,
                                boolean pausedBySaver) {
        if (manualPause) return PAUSE_MANUAL;
        if (pausedBySaver) return PAUSE_SAVER;
        if (pausedByIdle) return PAUSE_IDLE;
        return PAUSE_NONE;
    }

    /** Only an idle soft-pause resumes by itself when steps arrive.
     *  Manual pause never auto-resumes; saver pause waits for saver off. */
    public static boolean shouldResumeOnMovement(int pauseKind, long newSteps) {
        return pauseKind == PAUSE_IDLE && newSteps > 0;
    }

    // --- idle wake safety nets (v0.1.28): on the owner's Jupiter the
    // idle-paused listener never fired again while walking, so wake-up
    // does not rely on it alone. A periodic alarm (survives process
    // death) + motion trigger sensors re-check the cumulative counter.
    public static final int IDLE_WAKE_NONE = 0,
            IDLE_WAKE_RESUME_SERVICE = 1,   // process alive: service resumes
            IDLE_WAKE_CREDIT_RECEIVER = 2;  // process dead: receiver credits

    /** What a periodic idle check should do. Manual/saver stops are
     *  deliberate: never wake. Process alive + idle-paused: hand over to
     *  the service (its live baseline credits exactly once; the receiver
     *  must NOT also credit, or steps would double). Process dead +
     *  idle-paused + step sensor: the receiver reads the cumulative
     *  counter and credits the delta from the persisted baseline.
     *  Accelerometer phones have no cumulative counter, so the receiver
     *  can only restart the service. */
    public static int idleWakeAction(boolean manualPause, boolean pausedBySaver,
                                     boolean pausedByIdle, boolean serviceAliveIdle,
                                     boolean running, boolean hasStepSensor) {
        if (manualPause || pausedBySaver || !pausedByIdle || running)
            return IDLE_WAKE_NONE;
        if (serviceAliveIdle || !hasStepSensor) return IDLE_WAKE_RESUME_SERVICE;
        return IDLE_WAKE_CREDIT_RECEIVER;
    }
    // --- counting watchdog (v0.1.40): owner Jupiter again lost steps
    // after idle (51, 10 min idle, walked 29, still 51) even with the
    // detector witness — the listener or the whole foreground service
    // apparently dies silently with the screen off. A ~3-minute alarm
    // now re-registers the listeners and revives the service while
    // counting is enabled; deliberate pauses are never revived.
    public static final long WATCHDOG_INTERVAL_MS = 3 * 60 * 1000L;
    public static final int WATCHDOG_NONE = 0,       // deliberate stop: disarm
            WATCHDOG_POKE_SERVICE = 1,               // alive: re-register + heartbeat
            WATCHDOG_RESTART_SERVICE = 2;            // dead: restart with recovery

    /** What a watchdog tick should do. countingEnabled is the persisted
     *  intent (running pref or idle-paused pref), serviceAlive is the
     *  live process state. Manual/saver stops always win. */
    public static int watchdogAction(boolean manualPause, boolean pausedBySaver,
                                     boolean countingEnabled, boolean serviceAlive) {
        if (manualPause || pausedBySaver || !countingEnabled)
            return WATCHDOG_NONE;
        return serviceAlive ? WATCHDOG_POKE_SERVICE : WATCHDOG_RESTART_SERVICE;
    }

    /** Heartbeat log throttle: every tick while idle (the failure
     *  window), every 5th tick (~15 min) while actively counting, so
     *  the 200-line diagnostics ring is not flooded. */
    public static boolean watchdogLogDue(boolean idlePaused, long tickCount) {
        return idlePaused || tickCount % 5 == 0;
    }

    public static boolean goalReached(long steps, int goal) { return steps >= clampGoal(goal); }
    public static int goalPercent(long steps, int goal) {
        return (int) Math.min(100, steps * 100 / Math.max(1, clampGoal(goal)));
    }

    /** Uncapped percent of goal (150 = half again past the goal). */
    public static long goalPercentRaw(long steps, int goal) {
        return Math.max(0, steps) * 100 / Math.max(1, clampGoal(goal));
    }

    /** Progress-bar scale multiple (v0.1.45, owner request): at or
     *  under the goal the bar fills toward 1x goal; past it the bar
     *  rescales to the next goal multiple (150% fills toward 2x,
     *  250% toward 3x) instead of sitting full. Pure function of
     *  today's steps, so tomorrow starts back at the default scale. */
    public static long goalScaleMultiple(long steps, int goal) {
        long g = Math.max(1, clampGoal(goal));
        long s = Math.max(0, steps);
        if (s <= g) return 1;
        return (s + g - 1) / g;
    }

    /** Bar/ring fill under the rescaled scale, 0..1. */
    public static double goalFractionScaled(long steps, int goal) {
        long g = Math.max(1, clampGoal(goal));
        double f = (double) Math.max(0, steps)
                / (g * goalScaleMultiple(steps, goal));
        return Math.max(0, Math.min(1, f));
    }

    // --- progress ring laps (v0.1.62, owner approved): past the goal
    // the ring starts a second lap in a different (gold) colour over
    // the completed first lap — 150% = full theme lap + half gold lap.
    // Further laps keep alternating so the ring never sits still.
    /** Completed goal laps under the current overlay (0 under goal). */
    public static long ringBaseLaps(long steps, int goal) {
        long g = Math.max(1, clampGoal(goal));
        long s = Math.max(0, steps);
        if (s <= g) return 0;
        return (s - 1) / g;
    }

    /** Current lap fill 0..1: 50% goal = 0.5, exactly goal = 1,
     *  150% = 0.5 (second lap half), exactly 2x = 1. */
    public static double ringLapFraction(long steps, int goal) {
        long g = Math.max(1, clampGoal(goal));
        long s = Math.max(0, steps);
        if (s == 0) return 0;
        long inLap = s - ringBaseLaps(steps, goal) * g;
        return Math.max(0, Math.min(1, (double) inLap / g));
    }

    /** True when the current lap is an even lap (2nd, 4th…) drawn in
     *  the distinct gold colour over the completed lap beneath. */
    public static boolean ringLapIsGold(long steps, int goal) {
        return ringBaseLaps(steps, goal) % 2 == 1;
    }

    /** Steps still needed to reach today's goal; 0 once reached/passed. */
    public static long remainingToGoal(long steps, int goal) {
        return Math.max(0, clampGoal(goal) - Math.max(0, steps));
    }

    /** Progress toward goal as a 0..1 fraction for bars/rings. */
    public static double goalFraction(long steps, int goal) {
        double f = (double) Math.max(0, steps) / Math.max(1, clampGoal(goal));
        return Math.max(0, Math.min(1, f));
    }

    /** Widget/home line: how much is left, or celebration when done. */
    public static String remainingFa(long steps, int goal) {
        long left = remainingToGoal(steps, goal);
        if (left > 0) return "🎯 " + Fa.num(left) + " قدم تا هدف مانده";
        if (steps > clampGoal(goal))
            return "🎉 از هدف رد شدی! " + Fa.num(goalPercentRaw(steps, goal)) + "٪ هدف";
        return "🎉 هدف امروز کامل شد!";
    }

    /** Short remaining line for the 2x1 small widget (v0.1.34): same
     *  meaning as remainingFa, few enough characters to fit one row. */
    public static String remainingShortFa(long steps, int goal) {
        long left = remainingToGoal(steps, goal);
        if (left > 0) return "🎯 " + Fa.num(left) + " تا هدف";
        if (steps > clampGoal(goal))
            return "🎉 " + Fa.num(goalPercentRaw(steps, goal)) + "٪ هدف";
        return "🎉 هدف کامل شد";
    }

    /** Consecutive goal-met days ending today (or yesterday if today not yet met). */
    public static int currentStreak(Map<Long, Long> days, long today, int goal) {
        int streak = 0;
        long d = goalReached(days.getOrDefault(today, 0L), goal) ? today : today - 1;
        while (goalReached(days.getOrDefault(d, 0L), goal)) { streak++; d--; }
        return streak;
    }

    public static int longestStreak(Map<Long, Long> days, int goal) {
        int best = 0, cur = 0;
        long prev = Long.MIN_VALUE;
        for (Map.Entry<Long, Long> e : new TreeMap<>(days).entrySet()) {
            if (goalReached(e.getValue(), goal)) {
                cur = (e.getKey() == prev + 1) ? cur + 1 : 1;
                best = Math.max(best, cur);
            } else cur = 0;
            prev = e.getKey();
        }
        return best;
    }

    /** [epochDay, steps] of the best recorded day, or [-1,0] when empty. */
    public static long[] bestDay(Map<Long, Long> days) {
        long bestDay = -1, best = 0;
        for (Map.Entry<Long, Long> e : days.entrySet())
            if (e.getValue() > best) { best = e.getValue(); bestDay = e.getKey(); }
        return new long[]{bestDay, best};
    }

    public static long totalSteps(Map<Long, Long> days) {
        long s = 0; for (long v : days.values()) s += v; return s;
    }

    /** Average over days that have any steps (active days). */
    public static double activeDayAverage(Map<Long, Long> days) {
        long s = 0; int n = 0;
        for (long v : days.values()) if (v > 0) { s += v; n++; }
        return n == 0 ? 0 : (double) s / n;
    }

    /** Estimated active walking minutes at ~100 steps/min cadence. */
    public static double activeMinutes(long steps) { return steps / 100.0; }

    /** Estimated pace, minutes per km (0 when no distance). */
    public static double paceMinPerKm(long steps, Profile p) {
        double km = p.distanceKm(steps);
        return km <= 0 ? 0 : activeMinutes(steps) / km;
    }

    /** Estimated speed km/h from stride + cadence estimate. */
    public static double speedKmh(long steps, Profile p) {
        double min = activeMinutes(steps);
        return min <= 0 ? 0 : p.distanceKm(steps) / (min / 60.0);
    }

    public static double bmi(Profile p) {
        double m = p.heightCm / 100.0;
        return m <= 0 ? 0 : p.weightKg / (m * m);
    }

    public static String bmiLabelFa(double bmi) {
        if (bmi <= 0) return "نامشخص";
        if (bmi < 18.5) return "کم‌وزن";
        if (bmi < 25) return "محدوده سالم";
        if (bmi < 30) return "اضافه‌وزن";
        return "چاقی";
    }

    /** CSV history: date,steps,distance_km,calories (sorted by day). */
    public static String toCsv(Map<Long, Long> days, Profile p) {
        StringBuilder sb = new StringBuilder("date,steps,distance_km,calories\n");
        for (Map.Entry<Long, Long> e : new TreeMap<>(days).entrySet()) {
            int[] c = Stats.civil(e.getKey());
            sb.append(String.format("%04d-%02d-%02d", c[0], c[1], c[2])).append(',')
              .append(e.getValue()).append(',')
              .append(String.format(java.util.Locale.US, "%.2f", p.distanceKm(e.getValue()))).append(',')
              .append(String.format(java.util.Locale.US, "%.0f", p.calories(e.getValue())))
              .append('\n');
        }
        return sb.toString();
    }

    /** Weekday index with Saturday=0 .. Friday=6 (Persian week).
     *  Epoch day 0 (1970-01-01) was a Thursday (=5 in this scheme). */
    public static int weekdaySatFirst(long epochDay) {
        return (int) Math.floorMod(epochDay + 5, 7);
    }

    /** Calendar cells for a month: leading blanks (null) then epoch days. */
    public static List<Long> calendarCells(int year, int month) {
        long first = Stats.epochDay(year, month, 1);
        int[] next = month == 12 ? new int[]{year + 1, 1} : new int[]{year, month + 1};
        long nextFirst = Stats.epochDay(next[0], next[1], 1);
        List<Long> cells = new ArrayList<>();
        for (int i = 0; i < weekdaySatFirst(first); i++) cells.add(null);
        for (long d = first; d < nextFirst; d++) cells.add(d);
        return cells;
    }

    /** Reminder due when inactive at least X hours (and never reminded this hour). */
    public static boolean reminderDue(long lastStepAtMs, long nowMs, int hours,
                                      long lastRemindedMs) {
        if (hours <= 0 || lastStepAtMs <= 0) return false;
        long inactive = nowMs - lastStepAtMs;
        return inactive >= hours * 3600000L && nowMs - lastRemindedMs >= 3600000L;
    }

    /** Auto-pause due when counting but no step for the given minutes. */
    public static boolean autoPauseDue(long lastStepAtMs, long nowMs, int minutes) {
        return minutes > 0 && lastStepAtMs > 0 && nowMs - lastStepAtMs >= minutes * 60000L;
    }

    // --- professional idle state (v0.1.39): removing the idle stop in
    // v0.1.35 made the app feel unprofessional to the owner, so the
    // 5-minute idle state is back as UX — but the engine never sleeps:
    // foreground service + step-counter + step-detector witness stay
    // registered, so resume credits instantly and no step is lost.
    public static final int IDLE_MINUTES = 5;

    /** Enter idle only while actively counting, toggle on, no steps
     *  for IDLE_MINUTES, and no deliberate pause in play. */
    public static boolean idleDue(boolean toggleOn, boolean running,
                                  boolean manualPause, boolean pausedBySaver,
                                  long lastStepAtMs, long nowMs) {
        return toggleOn && running && !manualPause && !pausedBySaver
                && autoPauseDue(lastStepAtMs, nowMs, IDLE_MINUTES);
    }

    /** Home/notification idle line with duration (minutes >= 0). */
    public static String idleStatusFa(long idleMinutes) {
        String base = "⏸️ موقت ایستاده؛ با راه رفتن خودش ادامه می‌دهد";
        if (idleMinutes < 0) return base;
        if (idleMinutes < 1) return base + " (تازه ایستاده)";
        if (idleMinutes < 60)
            return base + " (" + Fa.num(idleMinutes) + " دقیقه است)";
        return base + " (" + Fa.num(idleMinutes / 60) + " ساعت و "
                + Fa.num(idleMinutes % 60) + " دقیقه است)";
    }

    // --- professional counting status (v0.1.43): sitting with counting
    // enabled is not «در حال شمارش». Walking (step within a minute),
    // ready (enabled, no recent step), idle (>=5 min, existing state),
    // manual/saver/stopped stay distinct everywhere.
    public static final int STATUS_WALKING = 1;
    public static final int STATUS_READY = 2;
    public static final int STATUS_IDLE = 3;
    public static final int STATUS_MANUAL = 4;
    public static final int STATUS_SAVER = 5;
    public static final int STATUS_STOPPED = 6;
    public static final int READY_AFTER_MINUTES = 1;

    public static int countingStatus(boolean running, boolean idlePaused,
                                     boolean manualPause, boolean saverPaused,
                                     boolean autoPauseOn,
                                     long lastStepAtMs, long nowMs) {
        if (saverPaused) return STATUS_SAVER;
        if (manualPause) return STATUS_MANUAL;
        if (idlePaused) return STATUS_IDLE;
        if (!running) return STATUS_STOPPED;
        if (lastStepAtMs <= 0) return STATUS_READY;
        long idleMs = nowMs - lastStepAtMs;
        if (idleMs < READY_AFTER_MINUTES * 60000L) return STATUS_WALKING;
        if (autoPauseOn && idleMs >= IDLE_MINUTES * 60000L)
            return STATUS_IDLE;
        return STATUS_READY;
    }

    /** Home status line; minutesSinceStep <0 = unknown. */
    public static String countingStatusFa(int status, long minutesSinceStep,
                                          long idleMinutes) {
        switch (status) {
            case STATUS_WALKING:
                return "🚶 در حال شمارش — قدم‌هایت همین حالا شمرده می‌شوند";
            case STATUS_READY: {
                String base = "✅ آماده شمارش — با راه رفتن خودش ادامه می‌دهد";
                if (minutesSinceStep >= 1)
                    return base + " (آخرین قدم " + Fa.num(minutesSinceStep)
                            + " دقیقه پیش)";
                return base;
            }
            case STATUS_IDLE: return idleStatusFa(idleMinutes);
            case STATUS_MANUAL:
                return "⏹️ شمارش را خودت متوقف کرده‌ای؛ تا شروع نکنی شروع نمی‌شود";
            case STATUS_SAVER:
                return "🔋 به‌خاطر حالت ذخیره باتری متوقف شده؛ با خاموش شدنش "
                        + "خودش ادامه می‌دهد";
            default: return "⚪ شمارش متوقف است";
        }
    }

    /** Notification line per status (no minute counter: refresh only
     *  on transitions, so a stale minute count never lies). */
    public static String notificationStatusFa(int status, long todaySteps,
                                              long idleMinutes) {
        String today = " — امروز: " + Fa.num(todaySteps) + " قدم";
        switch (status) {
            case STATUS_WALKING: return "🚶 در حال شمارش" + today;
            case STATUS_READY: return "✅ آماده شمارش" + today;
            case STATUS_IDLE: return idleStatusFa(idleMinutes) + today;
            case STATUS_SAVER:
                return "به‌خاطر حالت ذخیره باتری شمارش متوقف شد";
            default: return "امروز: " + Fa.num(todaySteps) + " قدم";
        }
    }

    /** Widget remaining line: idle indicator replaces remaining-to-goal
     *  while idle-paused, so the widget state matches the app. */
    public static String widgetRemainingFa(boolean idlePaused, boolean large,
                                           long steps, int goal) {
        if (idlePaused) return "⏸️ موقت ایستاده";
        return large ? remainingFa(steps, goal)
                : remainingShortFa(steps, goal);
    }

    /** Widget line per counting status: ready/idle indicators replace
     *  remaining-to-goal; walking keeps the goal line. */
    public static String widgetRemainingFa(int status, boolean large,
                                           long steps, int goal) {
        if (status == STATUS_IDLE) return "⏸️ موقت ایستاده";
        if (status == STATUS_READY) return "✅ آماده شمارش";
        return large ? remainingFa(steps, goal)
                : remainingShortFa(steps, goal);
    }

    /** Standard BLE HR measurement: flags byte, then 8- or 16-bit bpm. */
    public static int parseHeartRate(byte[] v) {
        if (v == null || v.length < 2) return -1;
        if ((v[0] & 0x01) != 0) {
            if (v.length < 3) return -1;
            return (v[1] & 0xFF) | ((v[2] & 0xFF) << 8);
        }
        return v[1] & 0xFF;
    }

    // --- heart-rate aggregation (samples: [timestampMs, bpm]) ---
    /** Average bpm per hour of a day (24 values, 0 = no sample). */
    public static java.util.List<Double> heartRateHourly(
            java.util.List<long[]> samples, long epochDay, long dayStartMs) {
        double[] sum = new double[24]; int[] n = new int[24];
        for (long[] smp : samples) {
            long offset = smp[0] - dayStartMs;
            if (offset < 0 || offset >= 86400000L) continue;
            int h = (int) (offset / 3600000L);
            sum[h] += smp[1]; n[h]++;
        }
        java.util.List<Double> out = new ArrayList<>();
        for (int i = 0; i < 24; i++) out.add(n[i] == 0 ? 0.0 : sum[i] / n[i]);
        return out;
    }

    /** Average bpm for each epoch day in [fromDay..toDay] using local day starts
     *  approximated by dayStartMsOfToday - (today-day)*86400000. */
    public static java.util.List<Double> heartRateDaily(
            java.util.List<long[]> samples, long fromDay, long toDay,
            long today, long todayStartMs) {
        java.util.List<Double> out = new ArrayList<>();
        for (long d = fromDay; d <= toDay; d++) {
            long start = todayStartMs - (today - d) * 86400000L;
            double sum = 0; int n = 0;
            for (long[] smp : samples)
                if (smp[0] >= start && smp[0] < start + 86400000L) { sum += smp[1]; n++; }
            out.add(n == 0 ? 0.0 : sum / n);
        }
        return out;
    }

    /** [min, avg, max] bpm, zeros when no samples. */
    public static double[] heartRateStats(java.util.List<long[]> samples) {
        if (samples == null || samples.isEmpty()) return new double[]{0, 0, 0};
        long min = Long.MAX_VALUE, max = 0, sum = 0;
        for (long[] smp : samples) {
            min = Math.min(min, smp[1]); max = Math.max(max, smp[1]); sum += smp[1];
        }
        return new double[]{min, (double) sum / samples.size(), max};
    }

    // --- records ranking + medals (v0.1.58, owner's request:
    // «رتبه بندی رکورد ها رو که میکنی کنارشان مدال طلا نقره برنز بزن») ---
    /** Top recorded days as [epochDay, steps], most steps first;
     *  ties go to the earlier day. Zero-step days never rank. */
    public static java.util.List<long[]> rankedRecords(
            Map<Long, Long> days, int limit) {
        java.util.List<long[]> out = new ArrayList<>();
        if (days == null || limit <= 0) return out;
        for (Map.Entry<Long, Long> e : days.entrySet())
            if (e.getValue() != null && e.getValue() > 0)
                out.add(new long[]{e.getKey(), e.getValue()});
        out.sort((a, b) -> a[1] != b[1]
                ? Long.compare(b[1], a[1]) : Long.compare(a[0], b[0]));
        return out.size() > limit ? out.subList(0, limit) : out;
    }
    /** Medal for a 1-based rank; empty past bronze. */
    public static String medalFa(int rank) {
        if (rank == 1) return "🥇";
        if (rank == 2) return "🥈";
        if (rank == 3) return "🥉";
        return "";
    }
    /** Rank label: medal for the top three, plain number after. */
    public static String rankLabelFa(int rank) {
        String m = medalFa(rank);
        return m.isEmpty() ? Fa.num(rank) : m;
    }

    // --- local notification triggers (no token / no server needed) ---
    public static boolean crossedGoal(long before, long after, int goal) {
        return before < clampGoal(goal) && after >= clampGoal(goal);
    }
    /** Goal-exceeded prompt fires once per day, only on the crossing. */
    public static boolean shouldNotifyGoal(long before, long after, int goal,
            long notifiedDay, long currentDay, boolean enabled) {
        return enabled && notifiedDay != currentDay
                && crossedGoal(before, after, goal);
    }
    /** New all-time daily record: today passed the previous best (other days). */
    public static boolean isNewRecord(long todaySteps, long previousBestOtherDays) {
        return previousBestOtherDays > 0 && todaySteps > previousBestOtherDays;
    }
    /** Record-broken applause fires once per day, only when the old
     *  record actually falls (never on a first-ever day). */
    public static boolean shouldNotifyRecord(long todaySteps,
            long previousBestOtherDays, long notifiedDay, long currentDay,
            boolean enabled) {
        return enabled && notifiedDay != currentDay
                && isNewRecord(todaySteps, previousBestOtherDays);
    }
    // Goal prompt actions (v0.1.58): «از هدف رد شدی میخوای ادامه بدی؟
    // اگر جواب نداد ادامه بده» — no answer, or «ادامه می‌دم», keeps
    // counting; only an explicit «استراحت» pauses (manual pause).
    public static final int GOAL_ACTION_NONE = 0, GOAL_ACTION_CONTINUE = 1,
            GOAL_ACTION_REST = 2;
    public static boolean goalActionPauses(int action) {
        return action == GOAL_ACTION_REST;
    }
    public static boolean streakMilestone(int streakDays) {
        return streakDays == 3 || streakDays == 7 || streakDays == 14
                || streakDays == 30 || streakDays == 100;
    }

    /** Sum hourly buckets (24) — sanity for hourly breakdown. */
    public static long hourlySum(long[] hours) {
        long s = 0; if (hours != null) for (long v : hours) s += v; return s;
    }
}
