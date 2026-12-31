package ir.sabkhone.pedometer;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.hardware.Sensor;
import android.hardware.SensorManager;
import android.os.Build;
import android.os.PowerManager;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** «گزارش آزمایش» (v0.1.22): local diagnostics so the owner can see why
 *  counting did or did not work and send Sara a report from his phone.
 *  Ring buffer of plain-Persian events, local only, capped; no profile,
 *  no location, no email/token ever enters it. Every write is guarded —
 *  logging must never crash or slow counting (no disk write per step:
 *  sensor lines are throttled, prefs apply() is async).
 *  Pure helpers (ring/throttle/report) are unit-tested. */
public final class Diagnostics {
    private Diagnostics() {}

    public static final int MAX_LINES = 200;
    public static final int REPORT_LINES = 50;
    private static final String PREF_LOG = "diag_log";
    private static final Object LOCK = new Object();

    // ---------- pure logic ----------

    /** Append one line, keeping only the newest {@code cap} lines. */
    public static List<String> appendLine(List<String> lines, String line, int cap) {
        List<String> out = new ArrayList<>();
        if (lines != null) out.addAll(lines);
        if (line != null && !line.isEmpty()) out.add(line.replace('\n', ' '));
        while (out.size() > cap) out.remove(0);
        return out;
    }

    public static List<String> tail(List<String> lines, int n) {
        if (lines == null || lines.size() <= n)
            return lines == null ? new ArrayList<>() : new ArrayList<>(lines);
        return new ArrayList<>(lines.subList(lines.size() - n, lines.size()));
    }

    /** Sensor snapshot lines: at most one per 10 counted steps, or one
     *  per minute while steps are trickling in. Never per step. */
    public static boolean shouldLogSteps(long lastLoggedSteps, long todaySteps,
                                         long lastLogMs, long nowMs) {
        if (todaySteps <= lastLoggedSteps) return false;
        if (todaySteps - lastLoggedSteps >= 10) return true;
        return lastLogMs > 0 && nowMs - lastLogMs >= 60000;
    }

    /** Widget-success lines are throttled hard (refresh runs every ~5s);
     *  failures always log. */
    public static boolean shouldLogWidgetOk(long lastOkLogMs, long nowMs) {
        return lastOkLogMs <= 0 || nowMs - lastOkLogMs >= 5 * 60000;
    }

    public static String sensorFa(boolean hasStepSensor, boolean hasAccelerometer) {
        if (hasStepSensor) return "سنسور قدم‌شمار گوشی";
        if (hasAccelerometer) return "شتاب‌سنج (گوشی سنسور قدم‌شمار ندارد)";
        return "هیچ‌کدام (این گوشی سنسور قدم ندارد)";
    }

    public static String stateFa(boolean running, boolean manualPause,
                                 boolean pausedBySaver) {
        return stateFa(running, manualPause, pausedBySaver, false);
    }

    public static String stateFa(boolean running, boolean manualPause,
                                 boolean pausedBySaver, boolean pausedByIdle) {
        if (running) return "در حال شمارش";
        if (pausedBySaver) return "متوقف به‌خاطر ذخیره باتری";
        if (manualPause) return "توقف دستی (خودت متوقف کرده‌ای)";
        if (pausedByIdle) return "توقف موقت (با راه رفتن ادامه می‌دهد)";
        return "متوقف";
    }

    public static String yesNoFa(boolean yes) { return yes ? "بله" : "نه"; }

    /** Whole minutes between two timestamps; -1 when the earlier one is
     *  unknown (0) or the clock went backwards. Pure, for the heartbeat. */
    public static long minutesSince(long earlierMs, long nowMs) {
        if (earlierMs <= 0 || nowMs < earlierMs) return -1;
        return (nowMs - earlierMs) / 60000;
    }

    /** First sensor event after a counting start/resume (v0.1.26).
     *  TYPE_STEP_COUNTER delivers a reading right after registration, so
     *  this line proves the listener is alive and shows the hardware
     *  value — its absence after a start is itself the diagnosis. */
    public static String firstReadingFa(boolean stepSensor, long rawValue,
                                        long baseline, long todaySteps) {
        return firstReadingFa(stepSensor, rawValue, baseline, todaySteps, -1);
    }

    /** As above, plus frozen-counter evidence (v0.1.35): when the first
     *  raw value equals the last raw value of the previous session, say
     *  so plainly — on the owner's Jupiter raw stayed 248 across walks
     *  (01:22/01:36/01:37) while today was stuck, which is exactly the
     *  frozen-HAL signature the witness fallback now covers. */
    public static String firstReadingFa(boolean stepSensor, long rawValue,
                                        long baseline, long todaySteps,
                                        long prevSessionRaw) {
        if (!stepSensor)
            return "اولین خوانش شتاب‌سنج بعد از شروع رسید"
                    + " — قدم امروز: " + todaySteps;
        String s = "اولین خوانش سنسور بعد از شروع: عدد خام " + rawValue
                + "، مبنا " + baseline + "، قدم امروز " + todaySteps;
        if (prevSessionRaw >= 0 && rawValue == prevSessionRaw)
            s += " (همان عدد خام نوبت قبل است؛ اگر راه رفته‌ای و عوض"
                    + " نشده، عدد سنسور ثابت مانده و شمارش پشتیبان"
                    + " تشخیص قدم آن را جبران می‌کند)";
        return s;
    }

    /** Frozen-counter fallback activation line (v0.1.35). */
    public static String frozenFallbackFa(long creditedSteps) {
        return "عدد سنسور قدم‌شمار ثابت مانده؛ شمارش با تشخیص قدم"
                + " ادامه دارد (" + creditedSteps
                + " قدم از تشخیص قدم شمرده شد)";
    }

    // Resume causes (v0.1.33): every resume is logged with its cause and
    // the recovered count, and the «ادامه پیدا کرد» toast fires ONLY
    // when steps were actually credited. Owner report 2026-12-28:
    // closing the app (which restarts the service) toasted «ادامه پیدا
    // کرد» with zero walking — a state change is not a resume.
    public static final int RESUME_MOVEMENT = 1;
    public static final int RESUME_APP_OPEN = 2;
    public static final int RESUME_TRIGGER = 3;
    public static final int RESUME_PERIODIC = 4;
    public static final int RESUME_SAVER = 5;
    public static final int RESUME_RESTART = 6;
    public static final int RESUME_MANUAL = 7;

    public static String resumeCauseFa(int cause) {
        switch (cause) {
            case RESUME_MOVEMENT: return "راه رفتن";
            case RESUME_APP_OPEN: return "باز کردن برنامه";
            case RESUME_TRIGGER: return "حرکت گوشی";
            case RESUME_PERIODIC: return "بررسی دوره‌ای";
            case RESUME_SAVER: return "خاموش شدن ذخیره باتری";
            case RESUME_RESTART: return "بسته و باز شدن برنامه";
            case RESUME_MANUAL: return "زدن دکمه ادامه";
            default: return "نامشخص";
        }
    }

    /** Toast decision matrix: unknown delta (deferred credit, first
     *  reading not landed yet) never toasts; known zero never toasts,
     *  whatever the cause (app open/close, trigger, periodic, saver);
     *  known positive always toasts with the count. Movement resume
     *  reaches here only with a real sensor delta > 0. */
    public static boolean shouldToastResume(int cause, long recoveredSteps,
                                            boolean deltaKnown) {
        return deltaKnown && recoveredSteps > 0;
    }

    /** Resume toast wording: empty when nothing was credited, so a
     *  caller can never claim «ادامه پیدا کرد» for zero steps. */
    public static String resumeFa(long recoveredSteps) {
        return recoveredSteps > 0
                ? "شمارش ادامه پیدا کرد؛ " + recoveredSteps
                        + " قدم مدت توقف هم شمرده شد 👟"
                : "";
    }

    /** Diagnostics line for every resume: cause + recovered count
     *  (0 stated plainly) or, while the credit is deferred to the
     *  first sensor reading, that nothing is credited yet. */
    public static String resumeLogFa(int cause, long recoveredSteps,
                                     boolean deltaKnown, long idleMinutes) {
        StringBuilder sb = new StringBuilder();
        if (deltaKnown && recoveredSteps > 0)
            sb.append("شمارش ادامه پیدا کرد");
        else
            sb.append("شمارش آماده ادامه شد");
        sb.append(" (علت: ").append(resumeCauseFa(cause)).append(")؛ ");
        if (!deltaKnown)
            sb.append("قدم شمرده‌شده تا این لحظه: ۰، قدم‌های مدت توقف"
                    + " با اولین خوانش سنسور معلوم می‌شود");
        else if (recoveredSteps > 0)
            sb.append(recoveredSteps).append(" قدم مدت توقف شمرده شد");
        else
            sb.append("قدم تازه‌ای نبود (۰ قدم شمرده شد)");
        if (idleMinutes >= 0)
            sb.append(" (توقف موقت ").append(idleMinutes)
                    .append(" دقیقه طول کشید)");
        return sb.toString();
    }

    /** Heartbeat logged when the idle auto-pause triggers (v0.1.26):
     *  last raw hardware value, today's steps, minutes since the last
     *  real step — or plainly that no sensor reading arrived at all
     *  since this counting session started (awaitingFirstReading). */
    public static String idleHeartbeatFa(boolean stepSensor, long lastRawValue,
                                         long todaySteps,
                                         long minutesSinceLastStep,
                                         boolean awaitingFirstReading) {
        StringBuilder sb = new StringBuilder("ضربان سنسور هنگام توقف موقت: ");
        if (awaitingFirstReading)
            sb.append("از شروع این نوبت هیچ خوانش سنسوری نرسیده");
        else if (stepSensor && lastRawValue >= 0)
            sb.append("آخرین عدد خام سنسور ").append(lastRawValue);
        else if (stepSensor)
            sb.append("عدد خام سنسور در این نوبت ثبت نشده");
        else
            sb.append("شتاب‌سنج در این نوبت خوانش داشته");
        sb.append("، قدم امروز ").append(todaySteps);
        if (minutesSinceLastStep >= 0)
            sb.append("، ").append(minutesSinceLastStep)
                    .append(" دقیقه از آخرین قدم گذشته");
        else
            sb.append("، از شروع این نوبت قدمی ثبت نشده");
        return sb.toString();
    }

    // ---------- sensor health (v0.1.40) ----------
    // Owner Jupiter: 51 steps, 10 min idle, walked 29, still 51 — was
    // the raw counter frozen, the step-detector dead, or the service
    // killed? The header now answers all three at a glance: detector
    // events today + last event time, service restart count, last raw
    // value + when it last changed. Stored in prefs so it survives
    // process death; delete-all clears prefs, so it clears this too.

    /** HH:mm:ss clock time, or plain «هنوز نیامده» when unknown. */
    public static String clockFa(long ms) {
        if (ms <= 0) return "هنوز نیامده";
        return new SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date(ms));
    }

    /** «۱۲ دقیقه پیش» style age; empty when unknown/future. */
    public static String agoFa(long thenMs, long nowMs) {
        if (thenMs <= 0 || nowMs < thenMs) return "";
        long min = (nowMs - thenMs) / 60000;
        if (min < 1) return "همین حالا";
        if (min < 60) return Fa.num(min) + " دقیقه پیش";
        return Fa.num(min / 60) + " ساعت و " + Fa.num(min % 60) + " دقیقه پیش";
    }

    /** Plain guidance for phones that hibernate apps (v0.1.41): lock
     *  the app in recents + battery unrestricted — on the owner's
     *  Jupiter locking fixed another app's widget instantly. */
    public static String keepAliveGuidanceFa() {
        return "اگر گوشی‌ات برنامه‌ها را می‌خواباند و شمارش قطع می‌شود،"
                + " این دو کار کمک می‌کند:\n"
                + "۱) دکمه برنامه‌های اخیر را بزن، روی کارت قدم‌شمار"
                + " نگه دار و «قفل» یا 🔒 را بزن تا بسته نشود.\n"
                + "۲) در تنظیمات گوشی، بخش باتری، قدم‌شمار را روی"
                + " «بدون محدودیت» بگذار (دکمه پایین همان صفحه را باز"
                + " می‌کند).";
    }

    /** Health lines for the report/status header (pure, tested). */
    public static String healthFa(long detectorEventsToday, long detectorLastMs,
                                  String detectorSourceFa, long serviceRestarts,
                                  long lastRaw, long rawChangedMs, long nowMs) {
        return healthFa(detectorEventsToday, detectorLastMs, detectorSourceFa,
                serviceRestarts, lastRaw, rawChangedMs, nowMs, -1, 0, 0);
    }

    /** As above, plus witness crediting state (v0.1.41): detector
     *  events vs actually credited vs still pending vs reconciliation
     *  debt owed by the raw counter — the 8-events-0-credited gap on
     *  the owner's Jupiter must be visible at a glance. */
    public static String healthFa(long detectorEventsToday, long detectorLastMs,
                                  String detectorSourceFa, long serviceRestarts,
                                  long lastRaw, long rawChangedMs, long nowMs,
                                  long detectorCreditedToday,
                                  long witnessPending, long reconcileDebt) {
        return healthFa(detectorEventsToday, detectorLastMs, detectorSourceFa,
                serviceRestarts, lastRaw, rawChangedMs, nowMs,
                detectorCreditedToday, witnessPending, reconcileDebt,
                -1, -1, -1, -1);
    }

    /** As above, plus parallel-source comparison (v0.1.42): accel
     *  peaks today and steps credited by each source (raw counter /
     *  step-detector / accelerometer) — on the owner's Jupiter the
     *  three disagree wildly and the report must show which one is
     *  actually carrying the count. */
    public static String healthFa(long detectorEventsToday, long detectorLastMs,
                                  String detectorSourceFa, long serviceRestarts,
                                  long lastRaw, long rawChangedMs, long nowMs,
                                  long detectorCreditedToday,
                                  long witnessPending, long reconcileDebt,
                                  long accelPeaksToday, long rawCreditedToday,
                                  long detectorSrcCreditedToday,
                                  long accelCreditedToday) {
        StringBuilder sb = new StringBuilder();
        sb.append("تشخیص قدم امروز: ").append(Fa.num(detectorEventsToday))
                .append(" رویداد");
        if (detectorSourceFa != null && !detectorSourceFa.isEmpty())
            sb.append(" (").append(detectorSourceFa).append(')');
        sb.append("، آخرین رویداد: ").append(clockFa(detectorLastMs));
        String ago = agoFa(detectorLastMs, nowMs);
        if (!ago.isEmpty()) sb.append(" (").append(ago).append(')');
        if (detectorCreditedToday >= 0)
            sb.append("\nاز تشخیص قدم شمرده شد: ")
                    .append(Fa.num(detectorCreditedToday))
                    .append(" قدم، هنوز شمرده نشده (در انتظار تأیید): ")
                    .append(Fa.num(witnessPending))
                    .append("، منتظر عدد سنسور (بدهی آشتی): ")
                    .append(Fa.num(reconcileDebt));
        if (accelPeaksToday >= 0)
            sb.append("\nشتاب‌سنج امروز: ").append(Fa.num(accelPeaksToday))
                    .append(" قله قدم")
                    .append("\nقدم شمرده‌شده از هر منبع امروز: سنسور ")
                    .append(Fa.num(rawCreditedToday))
                    .append("، تشخیص قدم ")
                    .append(Fa.num(detectorSrcCreditedToday))
                    .append("، شتاب‌سنج ")
                    .append(Fa.num(accelCreditedToday));
        sb.append("\nدفعات شروع دوباره سرویس شمارش: ")
                .append(Fa.num(serviceRestarts));
        sb.append("\nعدد خام سنسور قدم‌شمار: ");
        if (lastRaw < 0) sb.append("هنوز خوانده نشده");
        else {
            sb.append(Fa.num(lastRaw)).append("، آخرین تغییرش: ")
                    .append(clockFa(rawChangedMs));
            String rawAgo = agoFa(rawChangedMs, nowMs);
            if (!rawAgo.isEmpty()) sb.append(" (").append(rawAgo).append(')');
            sb.append(" — اگر راه رفته‌ای و این عدد عوض نشده، سنسور"
                    + " گوشی ثابت مانده و شمارش با تشخیص قدم ادامه دارد");
        }
        return sb.toString();
    }

    /** Watchdog heartbeat line (v0.1.40): proves the service was alive
     *  at that minute and shows detector/raw state then. */
    public static String heartbeatFa(boolean idlePaused, long todaySteps,
                                     long detectorEventsToday,
                                     long detectorLastMs, long lastRaw) {
        return "نگهبان شمارش: سرویس زنده است، وضعیت "
                + (idlePaused ? "توقف موقت" : "در حال شمارش")
                + "، قدم امروز " + todaySteps
                + "، رویداد تشخیص قدم امروز " + detectorEventsToday
                + " (آخرین: " + clockFa(detectorLastMs) + ")"
                + "، عدد خام سنسور "
                + (lastRaw < 0 ? "خوانده نشده" : String.valueOf(lastRaw));
    }

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences("pedometer", Context.MODE_PRIVATE);
    }

    /** One step-detector/accelerometer witness event. */
    public static void noteDetectorEvent(Context ctx, String sourceFa) {
        try {
            SharedPreferences p = prefs(ctx);
            long today = Stats.todayEpochDay();
            long count = p.getLong("health_detector_day", -1) == today
                    ? p.getLong("health_detector_events", 0) + 1 : 1;
            p.edit().putLong("health_detector_day", today)
                    .putLong("health_detector_events", count)
                    .putLong("health_detector_last_ms",
                            System.currentTimeMillis())
                    .putString("health_detector_source", sourceFa)
                    .apply();
        } catch (Throwable ignored) {}
    }

    public static long detectorEventsToday(Context ctx) {
        try {
            SharedPreferences p = prefs(ctx);
            return p.getLong("health_detector_day", -1) == Stats.todayEpochDay()
                    ? p.getLong("health_detector_events", 0) : 0;
        } catch (Throwable t) { return 0; }
    }

    /** Witness credit landed (v0.1.41): cumulative credited today
     *  plus the live pending/debt snapshot for the health header. */
    public static void noteWitnessCredit(Context ctx, long credit,
                                         long pending, long debt) {
        try {
            SharedPreferences p = prefs(ctx);
            long today = Stats.todayEpochDay();
            long total = p.getLong("health_witness_day", -1) == today
                    ? p.getLong("health_witness_credited", 0) + credit
                    : credit;
            p.edit().putLong("health_witness_day", today)
                    .putLong("health_witness_credited", total)
                    .putLong("health_witness_pending", pending)
                    .putLong("health_witness_debt", debt).apply();
        } catch (Throwable ignored) {}
    }

    /** Pending/debt snapshot without a credit (raw reconcile, or an
     *  event matched to an already-counted raw step). */
    public static void noteWitnessState(Context ctx, long pending, long debt) {
        try {
            prefs(ctx).edit()
                    .putLong("health_witness_pending", pending)
                    .putLong("health_witness_debt", debt).apply();
        } catch (Throwable ignored) {}
    }

    public static final int SOURCE_RAW = 0;
    public static final int SOURCE_DETECTOR = 1;
    public static final int SOURCE_ACCEL = 2;

    /** One confirmed accelerometer peak today (v0.1.42). */
    public static void noteAccelPeak(Context ctx) {
        try {
            SharedPreferences p = prefs(ctx);
            long today = Stats.todayEpochDay();
            long count = p.getLong("health_accel_day", -1) == today
                    ? p.getLong("health_accel_peaks", 0) + 1 : 1;
            p.edit().putLong("health_accel_day", today)
                    .putLong("health_accel_peaks", count).apply();
        } catch (Throwable ignored) {}
    }

    /** Steps credited by one source today (attribution: the source
     *  whose report raised the credited maximum). */
    public static void noteSourceCredit(Context ctx, int source, long credit) {
        if (credit <= 0) return;
        try {
            SharedPreferences p = prefs(ctx);
            long today = Stats.todayEpochDay();
            boolean sameDay = p.getLong("health_src_day", -1) == today;
            String key = source == SOURCE_RAW ? "health_src_raw"
                    : source == SOURCE_DETECTOR ? "health_src_detector"
                    : "health_src_accel";
            long total = (sameDay ? p.getLong(key, 0) : 0) + credit;
            SharedPreferences.Editor e = p.edit()
                    .putLong("health_src_day", today)
                    .putLong(key, total);
            if (!sameDay) {
                if (!key.equals("health_src_raw"))
                    e.putLong("health_src_raw", 0);
                if (!key.equals("health_src_detector"))
                    e.putLong("health_src_detector", 0);
                if (!key.equals("health_src_accel"))
                    e.putLong("health_src_accel", 0);
            }
            e.apply();
        } catch (Throwable ignored) {}
    }

    public static long detectorLastMs(Context ctx) {
        try { return prefs(ctx).getLong("health_detector_last_ms", 0); }
        catch (Throwable t) { return 0; }
    }

    /** Service (re)start counter: incremented in StepService.onCreate,
     *  so a rising number in reports = OEM keeps killing the service. */
    public static long noteServiceStart(Context ctx) {
        try {
            SharedPreferences p = prefs(ctx);
            long n = p.getLong("health_service_restarts", 0) + 1;
            p.edit().putLong("health_service_restarts", n).apply();
            return n;
        } catch (Throwable t) { return 0; }
    }

    /** Last raw counter value + when it last actually changed. */
    public static void noteRaw(Context ctx, long raw) {
        try {
            SharedPreferences p = prefs(ctx);
            if (p.getLong("health_raw_value", -1) == raw) return;
            p.edit().putLong("health_raw_value", raw)
                    .putLong("health_raw_changed_ms",
                            System.currentTimeMillis()).apply();
        } catch (Throwable ignored) {}
    }

    public static String healthSectionFa(Context ctx) {
        try {
            SharedPreferences p = prefs(ctx);
            long credited = p.getLong("health_witness_day", -1)
                    == Stats.todayEpochDay()
                    ? p.getLong("health_witness_credited", 0) : 0;
            long today = Stats.todayEpochDay();
            boolean srcDay = p.getLong("health_src_day", -1) == today;
            return healthFa(detectorEventsToday(ctx), detectorLastMs(ctx),
                    p.getString("health_detector_source", ""),
                    p.getLong("health_service_restarts", 0),
                    p.getLong("health_raw_value", -1),
                    p.getLong("health_raw_changed_ms", 0),
                    System.currentTimeMillis(), credited,
                    p.getLong("health_witness_pending", 0),
                    p.getLong("health_witness_debt", 0),
                    p.getLong("health_accel_day", -1) == today
                            ? p.getLong("health_accel_peaks", 0) : 0,
                    srcDay ? p.getLong("health_src_raw", 0) : 0,
                    srcDay ? p.getLong("health_src_detector", 0) : 0,
                    srcDay ? p.getLong("health_src_accel", 0) : 0);
        } catch (Throwable t) { return ""; }
    }


    // ---------- route/map state (v0.1.72) ----------
    // Owner's real v0.1.70 log: 4811 steps, ZERO route events, and the
    // header said nothing about route toggle/permission — the map
    // failure was undiagnosable from the report. These lines always
    // answer: toggle, permission level, recording state, today's
    // point counters, last route close reason. No coordinates ever.

    public static String locationPermissionFa(int level) {
        if (level >= 2) return "همیشه";
        if (level == 1) return "هنگام استفاده از برنامه";
        return "داده نشده";
    }

    public static String routeSectionFa(boolean toggleOn, int permLevel,
            String recordingStateFa, long received, long accepted,
            long rejected, String lastCloseFa) {
        return "ثبت مسیر روی نقشه: " + (toggleOn ? "روشن" : "خاموش") + "\n"
                + "اجازه موقعیت: " + locationPermissionFa(permLevel) + "\n"
                + "وضعیت ثبت مسیر: " + recordingStateFa + "\n"
                + "نقطه‌های مسیر امروز: رسیده " + received
                + "، پذیرفته " + accepted + "، ردشده " + rejected + "\n"
                + "آخرین بسته شدن مسیر: "
                + (lastCloseFa == null || lastCloseFa.isEmpty()
                        ? "هنوز مسیری بسته نشده" : lastCloseFa);
    }

    public static void noteRoutePoints(Context ctx, long dReceived,
            long dAccepted, long dRejected) {
        try {
            SharedPreferences p = ctx.getSharedPreferences(
                    "pedometer", Context.MODE_PRIVATE);
            long today = Stats.todayEpochDay();
            boolean sameDay = p.getLong("diag_route_day", -1) == today;
            p.edit().putLong("diag_route_day", today)
                    .putLong("diag_route_received",
                            (sameDay ? p.getLong("diag_route_received", 0) : 0)
                                    + Math.max(0, dReceived))
                    .putLong("diag_route_accepted",
                            (sameDay ? p.getLong("diag_route_accepted", 0) : 0)
                                    + Math.max(0, dAccepted))
                    .putLong("diag_route_rejected",
                            (sameDay ? p.getLong("diag_route_rejected", 0) : 0)
                                    + Math.max(0, dRejected))
                    .apply();
        } catch (Throwable ignored) {}
    }

    public static void noteRouteClose(Context ctx, String reasonFa) {
        try {
            ctx.getSharedPreferences("pedometer", Context.MODE_PRIVATE)
                    .edit().putString("diag_route_last_close", reasonFa)
                    .apply();
        } catch (Throwable ignored) {}
    }

    public static void noteRouteState(Context ctx, String stateFa) {
        try {
            ctx.getSharedPreferences("pedometer", Context.MODE_PRIVATE)
                    .edit().putString("diag_route_state", stateFa).apply();
        } catch (Throwable ignored) {}
    }

    private static int locationLevel(Context ctx) {
        try {
            boolean fine = Build.VERSION.SDK_INT < 23 || ctx.checkSelfPermission(
                    android.Manifest.permission.ACCESS_FINE_LOCATION)
                    == PackageManager.PERMISSION_GRANTED
                    || ctx.checkSelfPermission(
                    android.Manifest.permission.ACCESS_COARSE_LOCATION)
                    == PackageManager.PERMISSION_GRANTED;
            if (!fine) return 0;
            if (Build.VERSION.SDK_INT >= 29 && ctx.checkSelfPermission(
                    android.Manifest.permission.ACCESS_BACKGROUND_LOCATION)
                    == PackageManager.PERMISSION_GRANTED) return 2;
            return 1;
        } catch (Throwable t) { return 0; }
    }

    public static String routeSectionFa(Context ctx) {
        try {
            SharedPreferences p = ctx.getSharedPreferences(
                    "pedometer", Context.MODE_PRIVATE);
            long today = Stats.todayEpochDay();
            boolean sameDay = p.getLong("diag_route_day", -1) == today;
            int level = locationLevel(ctx);
            boolean toggle = p.contains("route_recording")
                    ? p.getBoolean("route_recording", false) : level > 0;
            String state = p.getString("diag_route_state", "");
            if (state == null || state.isEmpty())
                state = !toggle ? "خاموش است"
                        : level == 0 ? "روشن ولی اجازه موقعیت نیست"
                        : "روشن، هنوز ثبت شروع نشده";
            return routeSectionFa(toggle, level, state,
                    sameDay ? p.getLong("diag_route_received", 0) : 0,
                    sameDay ? p.getLong("diag_route_accepted", 0) : 0,
                    sameDay ? p.getLong("diag_route_rejected", 0) : 0,
                    p.getString("diag_route_last_close", ""))
                    // altitude availability only, never the exact value
                    + "\n" + Altitude.diagnosticsFa(
                            p.getBoolean(Altitude.PREF_ENABLED, true),
                            level > 0,
                            p.getBoolean("diag_altitude_available", false));
        } catch (Throwable t) { return ""; }
    }

    /** Clean report for pasting into chat. Persian labels; only version,
     *  phone, sensor, state, permissions and the event log — callers must
     *  never pass profile/location/account data in here. */
    public static String reportFa(String version, String model, String android,
                                  String sensor, String state,
                                  boolean batterySaverOn,
                                  boolean backgroundAllowed,
                                  boolean activityAllowed,
                                  long todaySteps, List<String> logLines) {
        return reportFa(version, model, android, sensor, state, batterySaverOn,
                backgroundAllowed, activityAllowed, todaySteps, logLines, "");
    }

    public static String reportFa(String version, String model, String android,
                                  String sensor, String state,
                                  boolean batterySaverOn,
                                  boolean backgroundAllowed,
                                  boolean activityAllowed,
                                  long todaySteps, List<String> logLines,
                                  String crashRecord) {
        return reportFa(version, model, android, sensor, state, batterySaverOn,
                backgroundAllowed, activityAllowed, todaySteps, logLines,
                crashRecord, "");
    }

    public static String reportFa(String version, String model, String android,
                                  String sensor, String state,
                                  boolean batterySaverOn,
                                  boolean backgroundAllowed,
                                  boolean activityAllowed,
                                  long todaySteps, List<String> logLines,
                                  String crashRecord, String healthSection) {
        StringBuilder sb = new StringBuilder();
        sb.append("🩺 گزارش آزمایش قدم‌شمار\n");
        sb.append("نسخه برنامه: ").append(version).append('\n');
        sb.append("گوشی: ").append(model)
                .append(" — اندروید ").append(android).append('\n');
        sb.append("سنسور شمارش: ").append(sensor).append('\n');
        sb.append("وضعیت شمارش: ").append(state).append('\n');
        sb.append("قدم‌های امروز: ").append(todaySteps).append('\n');
        sb.append("حالت ذخیره باتری گوشی: ")
                .append(batterySaverOn ? "روشن" : "خاموش").append('\n');
        sb.append("اجازه اجرای پس‌زمینه: ").append(yesNoFa(backgroundAllowed))
                .append('\n');
        sb.append("اجازه تشخیص فعالیت بدنی: ").append(yesNoFa(activityAllowed))
                .append('\n');
        if (healthSection != null && !healthSection.isEmpty())
            sb.append(healthSection).append('\n');
        sb.append(CrashLog.sectionFa(crashRecord)).append('\n');
        List<String> last = tail(logLines, REPORT_LINES);
        sb.append("\nرویدادهای اخیر (").append(last.size()).append(" خط آخر):\n");
        if (last.isEmpty()) sb.append("هنوز رویدادی ثبت نشده است.\n");
        for (String l : last) sb.append(l).append('\n');
        return sb.toString();
    }

    // ---------- Android storage / snapshot ----------

    /** Record one event. Guarded end to end: any failure is swallowed. */
    public static void log(Context ctx, String eventFa) {
        try {
            if (ctx == null || eventFa == null || eventFa.isEmpty()) return;
            String stamp = new SimpleDateFormat("MM-dd HH:mm:ss", Locale.US)
                    .format(new Date());
            synchronized (LOCK) {
                SharedPreferences p = ctx.getSharedPreferences(
                        "pedometer", Context.MODE_PRIVATE);
                List<String> lines = split(p.getString(PREF_LOG, ""));
                lines = appendLine(lines, stamp + " " + eventFa, MAX_LINES);
                p.edit().putString(PREF_LOG, join(lines)).apply();
            }
        } catch (Throwable ignored) { /* diagnostics never break counting */ }
    }

    public static List<String> lines(Context ctx) {
        try {
            return split(ctx.getSharedPreferences("pedometer", Context.MODE_PRIVATE)
                    .getString(PREF_LOG, ""));
        } catch (Throwable t) {
            return new ArrayList<>();
        }
    }

    private static List<String> split(String stored) {
        List<String> out = new ArrayList<>();
        if (stored == null || stored.isEmpty()) return out;
        for (String s : stored.split("\n")) if (!s.isEmpty()) out.add(s);
        return tail(out, MAX_LINES);
    }

    private static String join(List<String> lines) {
        StringBuilder sb = new StringBuilder();
        for (String l : lines) {
            if (sb.length() > 0) sb.append('\n');
            sb.append(l);
        }
        return sb.toString();
    }

    public static boolean hasAccelerometer(Context ctx) {
        try {
            SensorManager m = (SensorManager)
                    ctx.getSystemService(Context.SENSOR_SERVICE);
            return m != null
                    && m.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) != null;
        } catch (Throwable t) { return false; }
    }

    public static boolean backgroundAllowed(Context ctx) {
        try {
            if (Build.VERSION.SDK_INT < 23) return true;
            PowerManager pm = (PowerManager)
                    ctx.getSystemService(Context.POWER_SERVICE);
            return pm != null && pm.isIgnoringBatteryOptimizations(
                    ctx.getPackageName());
        } catch (Throwable t) { return false; }
    }

    public static boolean activityAllowed(Context ctx) {
        try {
            if (Build.VERSION.SDK_INT < 29) return true; // permission is newer
            return ctx.checkSelfPermission(
                    android.Manifest.permission.ACTIVITY_RECOGNITION)
                    == PackageManager.PERMISSION_GRANTED;
        } catch (Throwable t) { return false; }
    }

    /** Status lines for the settings card (same facts as the report).
     *  Counting state is passed in so this class stays decoupled from
     *  StepService (and unit-testable without the whole service). */
    public static String statusFa(Context ctx, boolean running,
                                  boolean manualPause, boolean pausedBySaver,
                                  long todaySteps, boolean batterySaverOn) {
        return "نسخه برنامه: " + Fa.digits(UpdateChecker.CURRENT_VERSION) + "\n"
                + "گوشی: " + Build.MANUFACTURER + " " + Build.MODEL
                + " — اندروید " + Fa.digits(String.valueOf(Build.VERSION.RELEASE))
                + "\n"
                + "سنسور شمارش: " + sensorFa(hasStepSensor(ctx),
                        hasAccelerometer(ctx)) + "\n"
                + "وضعیت شمارش: " + stateFa(running, manualPause, pausedBySaver,
                        pausedByIdle(ctx))
                + "\n"
                + "قدم‌های امروز: " + Fa.num(todaySteps) + "\n"
                + "حالت ذخیره باتری گوشی: " + (batterySaverOn ? "روشن" : "خاموش")
                + "\n"
                + "اجازه اجرای پس‌زمینه: " + yesNoFa(backgroundAllowed(ctx))
                + "\n"
                + "اجازه تشخیص فعالیت بدنی: " + yesNoFa(activityAllowed(ctx))
                + "\n" + routeSectionFa(ctx)
                + "\n" + healthSectionFa(ctx)
                + "\n" + CrashLog.sectionFa(CrashLog.lastRecord(ctx));
    }

    /** Full shareable report from live state. */
    public static String buildReport(Context ctx, boolean running,
                                     boolean manualPause, boolean pausedBySaver,
                                     long todaySteps, boolean batterySaverOn) {
        return reportFa(UpdateChecker.CURRENT_VERSION,
                Build.MANUFACTURER + " " + Build.MODEL,
                String.valueOf(Build.VERSION.RELEASE),
                sensorFa(hasStepSensor(ctx), hasAccelerometer(ctx)),
                stateFa(running, manualPause, pausedBySaver, pausedByIdle(ctx)),
                batterySaverOn, backgroundAllowed(ctx),
                activityAllowed(ctx), todaySteps, lines(ctx),
                CrashLog.lastRecord(ctx),
                routeSectionFa(ctx) + "\n" + healthSectionFa(ctx));
    }

    private static boolean pausedByIdle(Context ctx) {
        try {
            return ctx.getSharedPreferences("pedometer", Context.MODE_PRIVATE)
                    .getBoolean("paused_by_idle", false);
        } catch (Throwable t) { return false; }
    }

    public static boolean hasStepSensor(Context ctx) {
        try {
            SensorManager m = (SensorManager)
                    ctx.getSystemService(Context.SENSOR_SERVICE);
            return m != null
                    && m.getDefaultSensor(Sensor.TYPE_STEP_COUNTER) != null;
        } catch (Throwable t) { return false; }
    }
}
