package ir.sabkhone.pedometer;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.appwidget.AppWidgetManager;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.hardware.TriggerEvent;
import android.hardware.TriggerEventListener;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Bundle;
import android.os.PowerManager;
import android.widget.Toast;

/** Foreground step-counting service.
 *  Uses TYPE_STEP_COUNTER when the phone has it; otherwise falls back to
 *  accelerometer step detection. (Pouria's Jupiter N25 does have a
 *  step sensor — verified on-device 2026-12-27.)
 *  Mode is exposed so the UI can say honestly which one is active. */
public class StepService extends Service implements SensorEventListener {
    public static final String ACTION_START = "ir.sabkhone.pedometer.START";
    public static final String ACTION_PAUSE = "ir.sabkhone.pedometer.PAUSE";
    public static final String ACTION_SENSITIVITY = "ir.sabkhone.pedometer.SENSITIVITY";
    public static final String ACTION_RESET = "ir.sabkhone.pedometer.RESET_TODAY";
    public static final String ACTION_CHECK_BATTERY = "ir.sabkhone.pedometer.CHECK_BATTERY";
    /** Wake from idle soft-pause (periodic check / motion trigger). */
    public static final String ACTION_IDLE_WAKE = "ir.sabkhone.pedometer.IDLE_WAKE";
    /** Route toggle flipped in settings: start/stop GPS route NOW if
     *  counting is already running (v0.1.30 — before this, enabling the
     *  map mid-count recorded nothing until the next counting start,
     *  which auto-start made "never" from the user's point of view). */
    public static final String ACTION_ROUTE_SYNC = "ir.sabkhone.pedometer.ROUTE_SYNC";
    /** Watchdog tick (v0.1.40): re-register listeners / revive. */
    public static final String ACTION_WATCHDOG = "ir.sabkhone.pedometer.WATCHDOG_TICK";
    /** Idle-state toggle flipped in settings: apply immediately. */
    public static final String ACTION_AUTO_PAUSE_SYNC = "ir.sabkhone.pedometer.AUTO_PAUSE_SYNC";
    /** Goal-exceeded prompt answers (v0.1.58). No answer = counting
     *  continues; only «استراحت» pauses, as a manual pause. */
    public static final String ACTION_GOAL_CONTINUE = "ir.sabkhone.pedometer.GOAL_CONTINUE";
    public static final String ACTION_GOAL_REST = "ir.sabkhone.pedometer.GOAL_REST";
    /** Applause sound toggle (v0.1.58), default on. */
    public static final String PREF_APPLAUSE = "applause_on";
    public static final String EXTRA_WAKE_REASON = "wake_reason";
    public static final int WAKE_PERIODIC = 1, WAKE_MOTION = 2,
            WAKE_STEP_DETECTOR = 3;
    public static final String EXTRA_LEVEL = "level";
    public static final String EXTRA_FROM_BOOT = "from_boot";
    /** User explicitly tapped start: overrides battery-saver pause. */
    public static final String EXTRA_MANUAL = "manual";
    /** Diagnostics.RESUME_* cause for this start (app open, manual tap,
     *  task-removed restart) so resume log/toast stay truthful. */
    public static final String EXTRA_RESUME_CAUSE = "resume_cause";
    /** Pause that is not the user's choice (delete-all): no manual flag. */
    public static final String EXTRA_NOT_MANUAL = "not_manual";
    // prefs: manual_pause (user tapped stop; auto-start respects it),
    // paused_by_saver (we paused for battery saver; resume when it ends),
    // paused_by_idle (5-min idle soft pause; resumes on movement),
    // battery_pause (settings toggle, default on)
    public static final String PREF_MANUAL_PAUSE = "manual_pause";
    public static final String PREF_PAUSED_BY_SAVER = "paused_by_saver";
    public static final String PREF_PAUSED_BY_IDLE = "paused_by_idle";
    public static final String PREF_BATTERY_PAUSE = "battery_pause";
    /** Professional idle state toggle (v0.1.39), default on. */
    public static final String PREF_AUTO_PAUSE = "auto_pause";
    private static final String PREF_IDLE_SINCE = "idle_since_ms";
    // raw hardware value at idle-pause + its day: idle steps are credited
    // exactly once from the cumulative delta, and logged when they land
    private static final String PREF_IDLE_RAW = "idle_pause_raw";
    private static final String PREF_IDLE_RAW_DAY = "idle_pause_day";
    private static final String PREF_SENSITIVITY = "sensitivity";
    public static volatile boolean running = false;
    /** Idle soft-pause: service + sensor listener stay alive so walking
     *  resumes counting by itself (v0.1.23). */
    public static volatile boolean idlePaused = false;
    public static volatile boolean usingStepSensor = false;
    public static volatile long todaySteps = 0;
    /** Epoch day todaySteps belongs to; widget rendering ignores the
     *  live count when it is from another day (WidgetSync). */
    public static volatile long todayStepsDay = -1;

    private SensorManager sm;
    private Sensor sensor;
    private final StepDetector detector = new StepDetector();
    private final CounterSession session = new CounterSession();
    private long prevBestOtherDays = 0; // cached for record checks
    private long lastNotifMs = 0;
    private long currentDay = -1;
    private long lastStepAtMs = 0;
    // diagnostics throttling (v0.1.22): sensor/widget log lines are rare
    private long lastDiagSteps = -1;
    private long lastDiagMs = 0;
    // decisive diagnostics (v0.1.26): first sensor event after each
    // start/resume is logged, so a report proves the listener is alive;
    // last raw value + last real step feed the idle-pause heartbeat
    private boolean awaitingFirstReading = false;
    // deferred resume credit (v0.1.33): cause waiting for the first
    // sensor reading to learn the delta; toast only if it lands > 0
    private int pendingResumeCause = 0;
    private long idlePausedAtMs = 0;
    // professional idle state (v0.1.39): periodic due-check while
    // counting; entering idle never unregisters any listener
    private int lastStatusKind = -1;
    private final Runnable idleCheck = new Runnable() {
        @Override public void run() {
            if (!running || idlePaused) return;
            if (Features.idleDue(autoPauseEnabled(StepService.this),
                    running, manualPause(StepService.this),
                    prefs().getBoolean(PREF_PAUSED_BY_SAVER, false),
                    lastStepAtMs, System.currentTimeMillis())) {
                pauseForIdle();
                return;
            }
            // status transition walking -> ready (~1 min sitting):
            // refresh notification + widget once, no spam (v0.1.43)
            int status = countingStatus(StepService.this);
            if (lastStatusKind != -1 && status != lastStatusKind) {
                NotificationManager nm = (NotificationManager)
                        getSystemService(NOTIFICATION_SERVICE);
                if (nm != null) nm.notify(1, buildNotification());
                updateWidgets();
            }
            lastStatusKind = status;
            handler.postDelayed(this, 15000);
        }
    };

    private void scheduleIdleCheck() {
        handler.removeCallbacks(idleCheck);
        if (running && !idlePaused) handler.postDelayed(idleCheck, 15000);
    }
    private long lastRawValue = -1;
    private long lastRealStepAtMs = 0;
    private long lastWidgetOkLogMs = 0;
    private final Handler handler = new Handler(Looper.getMainLooper());
    // GPS route recording (opt-in pref "route_recording", default off)
    private LocationManager locationManager;
    private LocationListener locationListener;
    private long routeId = -1;
    private Route.Point lastRoutePoint;
    /** Steps credited while THIS route session records. Counted
     *  incrementally (v0.1.54), not as todaySteps minus a start
     *  snapshot: midnight rollover, resetting today, or a stale
     *  todaySteps must not shrink a route the user really walked.
     *  Idle/manual/saver stops end the route, so the next segment
     *  starts its own count from zero. */
    private long routeStepsCount;
    public static volatile boolean routeRecordingActive = false;
    /** Route kept open across idle pause (v0.1.59): GPS listener
     *  suspended, same route resumes on movement — splitting at
     *  every 5-minute rest discarded each segment under the save
     *  minimum even when the whole walk passed it. The rest shows
     *  as a dashed gap (Route.isGap). */
    private boolean routeSuspendedForIdle = false;
    /** Live route for the map UI: DB id + accepted point count. */
    public static volatile long activeRouteId = -1;
    public static volatile int routePointCount = 0;
    /** v0.1.67 diagnostics: point pipeline counters, visible in the
     *  live map card + diagnostics so starvation is never silent. */
    public static volatile String routeCountersFa = "";
    public static volatile long routeLastPointAtMs = 0;
    public static volatile boolean routeLocationFgs = false;
    private Route.PointFilter routeFilter;
    private long lastFilterReceived, lastFilterAccepted, lastFilterRejected;
    private double routeDistanceM = 0;
    // Altitude above sea level (v0.1.74): smoothed from location
    // fixes while a route records; NaN = no real reading, UI hides.
    private final Altitude.Filter altitudeFilter = new Altitude.Filter();
    private Altitude.Summary routeAltitude = new Altitude.Summary();
    public static volatile double currentAltitudeM = Double.NaN;
    public static volatile long currentAltitudeAtMs = 0;
    private long lastAltitudeWidgetMs = 0;

    public static boolean altitudeEnabled(Context ctx) {
        return ctx.getSharedPreferences("pedometer", MODE_PRIVATE)
                .getBoolean(Altitude.PREF_ENABLED, true);
    }

    /** Live altitude for home pill / large widget, or NaN to hide:
     *  toggle on + location permission + fresh real reading only. */
    public static double liveAltitudeM(Context ctx) {
        return Altitude.shouldShow(altitudeEnabled(ctx),
                hasLocationPermission(ctx), currentAltitudeM,
                currentAltitudeAtMs, System.currentTimeMillis())
                ? currentAltitudeM : Double.NaN;
    }
    private boolean locationFgsGranted = false;
    private boolean locationFgsRefusedLogged = false;

    /** Authoritative today count for UI/diagnostics: DB value (restored
     *  from hourly buckets if the day row was lost), never below the
     *  live service count for the same day. The static todaySteps is 0
     *  in a fresh process after an update — showing it made the owner
     *  see «امروز ۰» while the DB still held his steps (v0.1.35). */
    public static long todayStepsAuthoritative(Context ctx) {
        long today = Stats.todayEpochDay();
        long restored = 0;
        try { restored = Db.get(ctx).restoreDayFromHours(today); }
        catch (Throwable ignored) {}
        if (restored > 0)
            Diagnostics.log(ctx, "قدم‌های امروز از ثبت ساعتی بازیابی شد: "
                    + restored + " قدم");
        long dbSteps = Db.get(ctx).stepsOn(today);
        long shown = WidgetSync.stepsToRender(dbSteps, todaySteps,
                todayStepsDay, today);
        if (todayStepsDay != today || shown > todaySteps) {
            todaySteps = shown;
            todayStepsDay = today;
        }
        return shown;
    }

    /** Log an app-version change once (update migration evidence):
     *  which version, today's preserved steps, counting state. Called
     *  from the package-replaced receiver, app open and service start —
     *  whichever runs first after the update. */
    public static void noteVersionIfChanged(Context ctx) {
        try {
            SharedPreferences p = ctx.getSharedPreferences(
                    "pedometer", MODE_PRIVATE);
            String seen = p.getString("last_seen_version", null);
            if (UpdateChecker.CURRENT_VERSION.equals(seen)) return;
            p.edit().putString("last_seen_version",
                    UpdateChecker.CURRENT_VERSION).apply();
            if (seen == null) return; // fresh install, nothing migrated
            long steps = todayStepsAuthoritative(ctx);
            Diagnostics.log(ctx, "برنامه از نسخه " + seen + " به "
                    + UpdateChecker.CURRENT_VERSION
                    + " به‌روزرسانی شد؛ قدم امروز حفظ شد: " + steps
                    + " قدم، وضعیت شمارش: "
                    + Diagnostics.stateFa(running, manualPause(ctx),
                            p.getBoolean(PREF_PAUSED_BY_SAVER, false),
                            idlePaused(ctx)));
        } catch (Throwable ignored) { /* logging never blocks counting */ }
    }

    public static boolean manualPause(Context ctx) {
        return ctx.getSharedPreferences("pedometer", MODE_PRIVATE)
                .getBoolean(PREF_MANUAL_PAUSE, false);
    }

    public static boolean idlePaused(Context ctx) {
        return idlePaused || ctx.getSharedPreferences("pedometer", MODE_PRIVATE)
                .getBoolean(PREF_PAUSED_BY_IDLE, false);
    }

    public static boolean autoPauseEnabled(Context ctx) {
        return ctx.getSharedPreferences("pedometer", MODE_PRIVATE)
                .getBoolean(PREF_AUTO_PAUSE, true);
    }

    /** When the current idle state began (0 = not idle), for the
     *  home status duration. */
    public static long idleSinceMs(Context ctx) {
        return ctx.getSharedPreferences("pedometer", MODE_PRIVATE)
                .getLong(PREF_IDLE_SINCE, 0);
    }

    /** Last real credited step time (persisted), 0 = none yet. */
    public static long lastStepAtMs(Context ctx) {
        return ctx.getSharedPreferences("pedometer", MODE_PRIVATE)
                .getLong("last_step_at", 0);
    }

    // live cadence ring (v0.1.51): timestamps of recently credited
    // steps, for walk / fast-walk / run estimation on the home card.
    // In-memory only; a process restart just relearns it in seconds.
    private static final java.util.ArrayDeque<Long> recentStepTimes =
            new java.util.ArrayDeque<>();

    /** Note credited steps for cadence. Recovery batches (>20 at
     *  once) are skipped: their real timing is unknown and would
     *  fake a running cadence. */
    static void noteCreditedSteps(long credit) {
        if (credit <= 0 || credit > 20) return;
        long now = System.currentTimeMillis();
        synchronized (recentStepTimes) {
            for (long i = 0; i < credit; i++) recentStepTimes.addLast(now);
            while (!recentStepTimes.isEmpty()
                    && recentStepTimes.peekFirst() < now - 90000L)
                recentStepTimes.pollFirst();
            while (recentStepTimes.size() > 300)
                recentStepTimes.pollFirst();
        }
    }

    /** Live cadence steps/min (0 = too little evidence yet). */
    public static double liveCadenceSpm() {
        java.util.List<Long> copy;
        synchronized (recentStepTimes) {
            copy = new java.util.ArrayList<>(recentStepTimes);
        }
        return Movement.cadenceSpm(copy, System.currentTimeMillis());
    }

    /** Professional counting status (v0.1.43) for home/notification/
     *  widget: walking vs ready vs idle vs manual/saver/stopped. */
    public static int countingStatus(Context ctx) {
        SharedPreferences p = ctx.getSharedPreferences("pedometer",
                MODE_PRIVATE);
        boolean enabled = running || p.getBoolean("running", false);
        return Features.countingStatus(enabled, idlePaused(ctx),
                manualPause(ctx), p.getBoolean(PREF_PAUSED_BY_SAVER, false),
                autoPauseEnabled(ctx), lastStepAtMs(ctx),
                System.currentTimeMillis());
    }

    public static boolean batteryPauseEnabled(Context ctx) {
        return ctx.getSharedPreferences("pedometer", MODE_PRIVATE)
                .getBoolean(PREF_BATTERY_PAUSE, true);
    }

    public static boolean powerSaveOn(Context ctx) {
        PowerManager pm = (PowerManager) ctx.getSystemService(POWER_SERVICE);
        return pm != null && pm.isPowerSaveMode();
    }

    /** Zero today's steps. Goes through the service when it is alive
     *  (counting or saver-paused) so its in-memory count re-baselines too;
     *  otherwise writes the DB directly. Previous days untouched. */
    public static void resetToday(Context ctx) {
        boolean saverPaused = ctx.getSharedPreferences("pedometer", MODE_PRIVATE)
                .getBoolean(PREF_PAUSED_BY_SAVER, false);
        if (running || saverPaused || idlePaused(ctx)) {
            try {
                ctx.startService(new Intent(ctx, StepService.class)
                        .setAction(ACTION_RESET));
                return;
            } catch (Exception ignored) { /* fall through to direct write */ }
        }
        Db.get(ctx).resetDay(Stats.todayEpochDay());
        todaySteps = 0;
        todayStepsDay = Stats.todayEpochDay();
        Diagnostics.log(ctx, "قدم‌های امروز صفر شد");
        ctx.getSharedPreferences("pedometer", MODE_PRIVATE).edit()
                .remove("goal_notified_day").remove("record_notified_day").apply();
        PedometerWidget.refreshAll(ctx);
        PedometerWidgetLarge.refreshAll(ctx);
    }

    /** Route recording default (v0.1.72): ON when location permission
     *  is granted — the owner granted it in onboarding and expected a
     *  map, but the separate opt-in toggle stayed off and zero route
     *  events ever fired. Explicit opt-out in settings wins. */
    public static boolean routeEnabled(Context ctx) {
        SharedPreferences p = ctx.getSharedPreferences("pedometer", MODE_PRIVATE);
        if (p.contains("route_recording"))
            return p.getBoolean("route_recording", false);
        return hasLocationPermission(ctx);
    }

    public static int locationPermissionLevel(Context ctx) {
        if (!hasLocationPermission(ctx)) return 0;
        if (Build.VERSION.SDK_INT >= 29 && ctx.checkSelfPermission(
                android.Manifest.permission.ACCESS_BACKGROUND_LOCATION)
                == PackageManager.PERMISSION_GRANTED) return 2;
        return 1;
    }

    /** «حداقل مسیر برای ذخیره نقشه» (0/50/100/200 قدم, default 100). */
    public static int savedRouteMinSteps(Context ctx) {
        return Route.normalizeMinSaveSteps(
                ctx.getSharedPreferences("pedometer", MODE_PRIVATE)
                        .getInt("route_min_steps", Route.DEFAULT_MIN_SAVE_STEPS));
    }

    public static void saveRouteMinSteps(Context ctx, int minSteps) {
        ctx.getSharedPreferences("pedometer", MODE_PRIVATE).edit()
                .putInt("route_min_steps",
                        Route.normalizeMinSaveSteps(minSteps)).apply();
    }

    /** Location services on at all (GPS or network provider)? */
    public static boolean gpsOn(Context ctx) {
        try {
            LocationManager lm = (LocationManager)
                    ctx.getSystemService(LOCATION_SERVICE);
            return lm != null
                    && (lm.isProviderEnabled(LocationManager.GPS_PROVIDER)
                    || lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER));
        } catch (Exception e) { return false; }
    }

    /** Ask the running service to apply the route toggle immediately.
     *  Safe when the service is dead: it starts, syncs, and stops
     *  itself again if it is not counting. */
    public static void syncRoute(Context ctx) {
        try {
            Intent i = new Intent(ctx, StepService.class)
                    .setAction(ACTION_ROUTE_SYNC);
            if (Build.VERSION.SDK_INT >= 26 && running)
                ctx.startForegroundService(i);
            else ctx.startService(i);
        } catch (Exception ignored) { /* next counting start applies it */ }
    }

    public static boolean hasLocationPermission(Context ctx) {
        return Build.VERSION.SDK_INT < 23
                || ctx.checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION)
                        == PackageManager.PERMISSION_GRANTED
                || ctx.checkSelfPermission(android.Manifest.permission.ACCESS_COARSE_LOCATION)
                        == PackageManager.PERMISSION_GRANTED;
    }
    // idle wake nets (v0.1.28): significant-motion trigger + step
    // detector, registered only while idle-paused
    private TriggerEventListener motionTrigger;
    private SensorEventListener stepDetectorListener;
    // Parallel sources (v0.1.42): while counting with the hardware
    // counter, BOTH the step-detector and the accelerometer peak
    // detector run alongside it — on the owner's Jupiter raw freezes
    // (248, then 328) and detector events arrive sparse (2 of 20),
    // while the accelerometer always sees the walking.
    // CounterSession reconciles all three by cumulative max-logic,
    // so a step credits once whichever source reports it first.
    private SensorEventListener witnessListener; // step-detector
    private SensorEventListener accelListener;   // accelerometer peaks
    private String witnessSourceFa = ""; // which sources registered
    private long watchdogTicks = 0;
    private final StepDetector witnessDetector = new StepDetector();
    private long prevSessionRaw = -1; // last raw of previous session
    private BroadcastReceiver powerSaveReceiver;
    // widget near-live sync (v0.1.13): refresh at most every ~5s while
    // steps change, immediately on pause/reset; not every 10 steps
    private long lastWidgetMs = 0;
    private boolean widgetPending = false;
    private final Runnable widgetFlush = () -> {
        widgetPending = false;
        lastWidgetMs = System.currentTimeMillis();
        try {
            logWidgetOk(Math.max(PedometerWidget.refreshAll(this),
                    PedometerWidgetLarge.refreshAll(this)));
        } catch (Throwable t) {
            Diagnostics.log(this, "به‌روزرسانی ویجت انجام نشد ("
                    + t.getClass().getSimpleName() + ")");
        }
    };
    // accelerometer mode only: some OEMs throttle/kill sensor delivery
    // with the screen off; a partial wakelock while counting keeps samples
    // flowing (step-sensor phones count in hardware, no wakelock needed)
    private PowerManager.WakeLock wakeLock;

    public static int savedGoal(Context ctx) {
        return Features.clampGoal(ctx.getSharedPreferences("pedometer", MODE_PRIVATE)
                .getInt("goal", Features.DEFAULT_GOAL));
    }

    /** Saved sensitivity level (1..10), default balanced (متوسط). */
    public static int savedSensitivity(Context ctx) {
        return StepDetector.clampLevel(ctx.getSharedPreferences("pedometer", MODE_PRIVATE)
                .getInt(PREF_SENSITIVITY, StepDetector.DEFAULT_LEVEL));
    }

    public static void saveSensitivity(Context ctx, int level) {
        ctx.getSharedPreferences("pedometer", MODE_PRIVATE).edit()
                .putInt(PREF_SENSITIVITY, StepDetector.clampLevel(level)).apply();
    }

    public static boolean hasStepSensor(Context ctx) {
        SensorManager m = (SensorManager) ctx.getSystemService(SENSOR_SERVICE);
        return m != null && m.getDefaultSensor(Sensor.TYPE_STEP_COUNTER) != null;
    }

    @Override public void onCreate() {
        super.onCreate();
        CrashLog.install(this);
        sm = (SensorManager) getSystemService(SENSOR_SERVICE);
        Sensor step = sm.getDefaultSensor(Sensor.TYPE_STEP_COUNTER);
        usingStepSensor = step != null;
        sensor = usingStepSensor ? step : sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
        detector.setSensitivity(savedSensitivity(this));
        currentDay = Stats.todayEpochDay();
        Diagnostics.noteServiceStart(this); // restart count for reports
        noteVersionIfChanged(this);
        todaySteps = todayStepsAuthoritative(this);
        todayStepsDay = currentDay;
        // Battery saver: pause counting while it is on (toggle in settings,
        // default on), resume when it turns off if we were the ones who
        // paused. The service stays alive (foreground, sensor off) while
        // saver-paused so this receiver can hear saver turn off.
        powerSaveReceiver = new BroadcastReceiver() {
            @Override public void onReceive(Context ctx, Intent intent) {
                evaluateBattery();
            }
        };
        if (idlePaused(this) && !manualPause(this))
            Diagnostics.log(this, "برنامه دوباره بیدار شد؛ شمارش در توقف"
                    + " موقت بود و قدم‌های سنسور بازیابی می‌شود");
        try {
            registerReceiver(powerSaveReceiver,
                    new android.content.IntentFilter(
                            PowerManager.ACTION_POWER_SAVE_MODE_CHANGED));
        } catch (Exception ignored) { /* counting still works without it */ }
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent == null ? ACTION_START : intent.getAction();
        if (ACTION_SENSITIVITY.equals(action)) {
            // live-apply while counting; also persisted by the settings UI
            detector.setSensitivity(intent.getIntExtra(EXTRA_LEVEL, savedSensitivity(this)));
            witnessDetector.setSensitivity(savedSensitivity(this));
            return START_STICKY;
        }
        if (ACTION_WATCHDOG.equals(action)) {
            onWatchdogTick();
            return START_STICKY;
        }
        if (ACTION_GOAL_CONTINUE.equals(action)) {
            // «ادامه می‌دم»: dismiss the prompt, counting untouched
            NotificationManager nm = (NotificationManager)
                    getSystemService(NOTIFICATION_SERVICE);
            if (nm != null) nm.cancel(2);
            Diagnostics.log(this, "از هدف رد شدی و گفتی ادامه می‌دهی؛ شمارش ادامه دارد");
            toastFa("آفرین! شمارش ادامه دارد 👟");
            if (!running && !idlePaused
                    && !prefs().getBoolean(PREF_PAUSED_BY_SAVER, false))
                stopSelf();
            return START_STICKY;
        }
        if (ACTION_GOAL_REST.equals(action)) {
            // «استراحت»: explicit choice, same as manual pause
            NotificationManager nm = (NotificationManager)
                    getSystemService(NOTIFICATION_SERVICE);
            if (nm != null) nm.cancel(2);
            idlePaused = false;
            prefs().edit().putBoolean(PREF_MANUAL_PAUSE, true)
                    .putBoolean(PREF_PAUSED_BY_SAVER, false)
                    .putBoolean(PREF_PAUSED_BY_IDLE, false).apply();
            cancelIdleWakeNets();
            IdleWakeReceiver.cancelWatchdog(this);
            stopCounting(true, "بعد از رد شدن از هدف، استراحت را انتخاب کردی");
            stopSelf();
            return START_NOT_STICKY;
        }
        if (ACTION_PAUSE.equals(action)) {
            boolean notManual = intent != null
                    && intent.getBooleanExtra(EXTRA_NOT_MANUAL, false);
            idlePaused = false;
            if (!notManual)
                prefs().edit().putBoolean(PREF_MANUAL_PAUSE, true)
                        .putBoolean(PREF_PAUSED_BY_SAVER, false)
                        .putBoolean(PREF_PAUSED_BY_IDLE, false).apply();
            else
                prefs().edit().putBoolean(PREF_PAUSED_BY_IDLE, false).apply();
            cancelIdleWakeNets();
            IdleWakeReceiver.cancelWatchdog(this);
            stopCounting(true, notManual
                    ? "شمارش متوقف شد (حذف داده‌ها)"
                    : "شمارش با دست خودت متوقف شد");
            stopSelf();
            return START_NOT_STICKY;
        }
        if (ACTION_IDLE_WAKE.equals(action)) {
            int reason = intent == null ? WAKE_PERIODIC
                    : intent.getIntExtra(EXTRA_WAKE_REASON, WAKE_PERIODIC);
            if (manualPause(this)
                    || prefs().getBoolean(PREF_PAUSED_BY_SAVER, false)) {
                cancelIdleWakeNets();
                if (!running) stopSelf();
                return START_NOT_STICKY;
            }
            startForegroundCompat(false);
            if (!running && idlePaused && session.isCounting()
                    && sensor != null) {
                resumeFromIdle(0, reason == WAKE_PERIODIC
                        ? Diagnostics.RESUME_PERIODIC
                        : Diagnostics.RESUME_TRIGGER); // flush credits once
            } else if (!running && sensor != null
                    && prefs().getBoolean(PREF_PAUSED_BY_IDLE, false)) {
                // process was dead; receiver may already have credited
                // up to the persisted baseline, recovery credits the rest
                idlePaused = false;
                prefs().edit().putBoolean(PREF_PAUSED_BY_IDLE, false).apply();
                Diagnostics.log(this, Diagnostics.resumeLogFa(
                        Diagnostics.RESUME_PERIODIC, 0, false, -1)
                        + " (برنامه بسته بود)");
                beginCounting(true);
                if (session.wasRecovered())
                    pendingResumeCause = Diagnostics.RESUME_PERIODIC;
                running = true;
                lastStepAtMs = System.currentTimeMillis();
                prefs().edit().putBoolean("running", true).apply();
                        maybeStartRoute();
            }
            return START_STICKY;
        }
        if (ACTION_AUTO_PAUSE_SYNC.equals(action)) {
            if (!autoPauseEnabled(this) && idlePaused
                    && session.isCounting() && sensor != null) {
                // toggle turned off while idle: counting continues now,
                // silently unless the first reading credits steps
                resumeFromIdle(0, Diagnostics.RESUME_MANUAL);
            } else if (running) {
                scheduleIdleCheck();
            }
            if (!running && !idlePaused
                    && !prefs().getBoolean(PREF_PAUSED_BY_SAVER, false))
                stopSelf();
            return START_STICKY;
        }
        if (ACTION_ROUTE_SYNC.equals(action)) {
            if (!routeEnabled(this)) {
                if (routeRecordingActive || routeId > 0)
                    stopRouteRecording("خاموش کردن تنظیم ثبت مسیر");
            } else if (running) {
                maybeStartRoute();
            } else if (idlePaused) {
                Diagnostics.log(this, "ثبت مسیر روشن شد؛ با راه رفتن "
                        + "و ادامه شمارش، ثبت مسیر شروع می‌شود");
            }
            if (!running && !idlePaused
                    && !prefs().getBoolean(PREF_PAUSED_BY_SAVER, false))
                stopSelf();
            return START_STICKY;
        }
        if (ACTION_RESET.equals(action)) {
            doResetToday();
            if (!running && !idlePaused
                    && !prefs().getBoolean(PREF_PAUSED_BY_SAVER, false))
                stopSelf();
            return START_STICKY;
        }
        if (ACTION_CHECK_BATTERY.equals(action)) {
            evaluateBattery();
            if (!running && !idlePaused
                    && !prefs().getBoolean(PREF_PAUSED_BY_SAVER, false)) {
                // Started only to re-check battery after the process had
                // been killed mid-count: resume instead of dying again.
                float[] st = Db.get(this).counterState();
                if (st[2] == 1 && !manualPause(this) && sensor != null) {
                    startForegroundCompat(false);
                    Diagnostics.log(this, Diagnostics.resumeLogFa(
                            Diagnostics.RESUME_RESTART, 0, false, -1));
                    beginCounting(true);
                    if (session.wasRecovered())
                        pendingResumeCause = Diagnostics.RESUME_RESTART;
                    running = true;
                    todayStepsDay = currentDay;
        lastStepAtMs = System.currentTimeMillis();
                    prefs().edit().putBoolean("running", true).apply();
                                maybeStartRoute();
                } else stopSelf();
            }
            return START_STICKY;
        }
        // system restart after a kill (null intent) must not override a
        // manual stop the user chose
        if (intent == null && manualPause(this) && !running) { stopSelf(); return START_NOT_STICKY; }
        boolean manual = intent != null && intent.getBooleanExtra(EXTRA_MANUAL, false);
        if (manual)
            prefs().edit().putBoolean(PREF_MANUAL_PAUSE, false)
                    .putBoolean(PREF_PAUSED_BY_SAVER, false)
                    .putBoolean(PREF_PAUSED_BY_IDLE, false).apply();
        // Battery saver on + toggle on + not a manual start: stay paused
        // (foreground, sensor off) until saver turns off.
        if (!manual && !running && powerSaveOn(this) && batteryPauseEnabled(this)) {
            prefs().edit().putBoolean(PREF_PAUSED_BY_SAVER, true).apply();
            startForegroundCompat(false);
            Diagnostics.log(this,
                    "شمارش شروع نشد؛ حالت ذخیره باتری گوشی روشن است");
            toastFa("به‌خاطر حالت ذخیره باتری شمارش متوقف شد");
            return START_STICKY;
        }
        // FGS type: location only when opted in AND permission granted
        // (Android 14 requires the permission before a location FGS start);
        // otherwise health only, and counting works without any route.
        boolean wantRoute = routeEnabled(this) && hasLocationPermission(this)
                && !(intent != null && intent.getBooleanExtra(EXTRA_FROM_BOOT, false));
        startForegroundCompat(wantRoute);
        if (!running && idlePaused && session.isCounting() && sensor != null) {
            // App opened / start tapped / task-removed restart during
            // idle soft-pause: resume with the live baseline (steps
            // meanwhile stay countable). No toast unless the first
            // reading actually credits steps (v0.1.33).
            prefs().edit().putBoolean(PREF_PAUSED_BY_SAVER, false).apply();
            int cause = intent == null ? Diagnostics.RESUME_RESTART
                    : intent.getIntExtra(EXTRA_RESUME_CAUSE,
                            manual ? Diagnostics.RESUME_MANUAL
                                    : Diagnostics.RESUME_APP_OPEN);
            resumeFromIdle(0, cause); // restarts the route itself
            return START_STICKY;
        }
        if (!running && sensor != null) {
            idlePaused = false;
            prefs().edit().putBoolean(PREF_PAUSED_BY_SAVER, false)
                    .putBoolean(PREF_PAUSED_BY_IDLE, false).apply();
            // A manual tap starts fresh (steps while stopped not counted).
            // Auto-start / sticky restart / boot recover the persisted
            // baseline, so steps the hardware counted while the process
            // was dead are not lost. Deliberate stops clear recoverable
            // in Db, so recovery can never resurrect paused steps.
            beginCounting(!manual);
            if (!manual && session.wasRecovered())
                pendingResumeCause = intent != null
                        && intent.getBooleanExtra(EXTRA_FROM_BOOT, false)
                        ? Diagnostics.RESUME_RESTART
                        : intent == null ? Diagnostics.RESUME_RESTART
                        : intent.getIntExtra(EXTRA_RESUME_CAUSE,
                                Diagnostics.RESUME_APP_OPEN);
            running = true;
            lastStepAtMs = System.currentTimeMillis();
            prefs().edit().putBoolean("running", true).apply();
            if (wantRoute) startRouteRecording();
            }
        return START_STICKY;
    }

    /** Register the sensor and begin a counting session. */
    private void beginCounting(boolean recover) {
        detector.setSensitivity(savedSensitivity(this));
        detector.reset();
        float[] st = Db.get(this).counterState();
        session.begin(Stats.todayEpochDay(), st[0], (long) st[1],
                recover && st[2] == 1 && !manualPause(this));
        if (!session.wasRecovered())
            Db.get(this).saveCounterState(-1, Stats.todayEpochDay(), false);
        currentDay = Stats.todayEpochDay();
        todaySteps = Db.get(this).stepsOn(currentDay);
        todayStepsDay = currentDay;
        refreshPrevBest();
        // Step counter: normal delay is plenty (one event per step, and
        // it is a wake-up sensor, so screen-off delivery is by design).
        // Accelerometer: explicit 20ms, no batching latency, so screen-off
        // throttling only lowers the rate, which the time-aware detector
        // tolerates, instead of delivering stale bursts.
        awaitingFirstReading = false;
        prevSessionRaw = prefs().getLong("last_raw_value", -1);
        lastRawValue = -1;
        lastRealStepAtMs = 0;
        boolean ok = usingStepSensor
                ? sm.registerListener(this, sensor, SensorManager.SENSOR_DELAY_NORMAL, 0)
                : sm.registerListener(this, sensor, 20000, 0);
        if (!ok) // some OEMs reject exotic periods; plain normal delay next
            ok = sm.registerListener(this, sensor,
                    SensorManager.SENSOR_DELAY_NORMAL);
        if (!ok) {
            Diagnostics.log(this, "سنسور پاسخ نداد؛ شمارش شروع نشد");
            toastFa("سنسور قدم‌شمار پاسخ نداد؛ شمارش شروع نشد");
        } else {
            awaitingFirstReading = true;
            lastDiagSteps = todaySteps;
            lastDiagMs = System.currentTimeMillis();
            Diagnostics.log(this, "شمارش شروع شد با "
                    + Diagnostics.sensorFa(usingStepSensor, sensor != null)
                    + " — قدم امروز تا اینجا: " + todaySteps
                    + (session.wasRecovered()
                            ? " (بازیابی بعد از بسته شدن برنامه فعال است)" : ""));
        }
        acquireWakeLockIfNeeded();
        registerWitness();
        IdleWakeReceiver.scheduleWatchdog(this);
        lastStepAtMs = System.currentTimeMillis();
        scheduleIdleCheck();
        updateWidgets(); // counting start/resume: widget matches now
        lastWidgetMs = 0; // first step after start refreshes at once
    }

    /** Parallel witness sources (v0.1.42), step-sensor mode only:
     *  TYPE_STEP_DETECTOR and the accelerometer peak detector (user
     *  sensitivity) BOTH registered while counting AND while
     *  idle-paused — first steps resume counting instantly even when
     *  raw is frozen and detector events are sparse. Never credits
     *  during manual/saver pause (listeners unregistered there,
     *  CounterSession.pause clears). Registration results are logged;
     *  re-registration swaps listeners (new before old) so there is
     *  no dead gap. Accelerometer listener costs some battery while
     *  counting — stated in the sensitivity caption. */
    private void registerWitness() {
        if (!usingStepSensor || sm == null) return;
        SensorEventListener freshDet = null;
        SensorEventListener freshAcc = null;
        try {
            Sensor det = sm.getDefaultSensor(Sensor.TYPE_STEP_DETECTOR);
            if (det != null) {
                SensorEventListener l = new SensorEventListener() {
                    @Override public void onSensorChanged(SensorEvent e) {
                        onWitnessStep(true); // hardware: credit at once
                    }
                    @Override public void onAccuracyChanged(Sensor s, int a) {}
                };
                if (sm.registerListener(l, det,
                        SensorManager.SENSOR_DELAY_NORMAL, 0)) {
                    freshDet = l;
                } else {
                    Diagnostics.log(this, "ثبت تشخیص قدم گوشی رد شد؛"
                            + " شمارش با شتاب‌سنج و سنسور ادامه دارد");
                }
            }
        } catch (Throwable ignored) { freshDet = null; }
        try {
            Sensor acc = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
            if (acc != null) {
                witnessDetector.setSensitivity(savedSensitivity(this));
                // keep detector state across re-registration: resetting
                // here (watchdog, every ~3 min) would eat real steps
                SensorEventListener l = new SensorEventListener() {
                    @Override public void onSensorChanged(SensorEvent e) {
                        long t = e.timestamp / 1_000_000L;
                        if (witnessDetector.onSample(t, e.values[0],
                                e.values[1], e.values[2])) onWitnessStep(false);
                    }
                    @Override public void onAccuracyChanged(Sensor s, int a) {}
                };
                // explicit 20ms, no batching: screen-off throttling
                // only lowers the rate, which the time-aware peak
                // detector tolerates (same as accelerometer mode)
                if (sm.registerListener(l, acc, 20000, 0)
                        || sm.registerListener(l, acc,
                                SensorManager.SENSOR_DELAY_NORMAL, 0)) {
                    freshAcc = l;
                } else {
                    Diagnostics.log(this, "ثبت شتاب‌سنج رد شد؛ شمارش با"
                            + " تشخیص قدم و سنسور ادامه دارد");
                }
            }
        } catch (Throwable ignored) { freshAcc = null; }
        if (freshDet == null && freshAcc == null) {
            Diagnostics.log(this, "تشخیص قدم و شتاب‌سنج فعال نشدند؛ اگر"
                    + " عدد سنسور ثابت بماند قدم‌ها دیر شمرده می‌شوند");
            return; // keep any previous listeners rather than none
        }
        // swap: new registered before old unregistered, no dead gap
        SensorEventListener oldDet = witnessListener;
        SensorEventListener oldAcc = accelListener;
        if (freshDet != null) witnessListener = freshDet;
        if (freshAcc != null) accelListener = freshAcc;
        if (oldDet != null && oldDet != witnessListener) {
            try { sm.unregisterListener(oldDet); } catch (Throwable ignored) {}
        }
        if (oldAcc != null && oldAcc != accelListener) {
            try { sm.unregisterListener(oldAcc); } catch (Throwable ignored) {}
        }
        witnessSourceFa = (witnessListener != null && accelListener != null)
                ? "تشخیص قدم گوشی + شتاب‌سنج"
                : witnessListener != null ? "تشخیص قدم گوشی" : "شتاب‌سنج";
        Diagnostics.log(this, "تشخیص قدم فعال شد (" + witnessSourceFa + ")");
    }

    /** Watchdog tick (v0.1.40): the OEM may silently kill listener
     *  delivery or the whole service screen-off (owner: 51, 10 min
     *  idle, walked 29, still 51). While counting is enabled, every
     *  ~3 minutes: revive counting with recovery if this process was
     *  restarted dead, re-register witness + main listener (flush
     *  reading credits any raw delta exactly once), and log a
     *  heartbeat. Deliberate pauses disarm and are never revived. */
    private void onWatchdogTick() {
        watchdogTicks++;
        boolean manual = manualPause(this);
        boolean saver = prefs().getBoolean(PREF_PAUSED_BY_SAVER, false);
        boolean enabled = running || idlePaused
                || prefs().getBoolean("running", false)
                || prefs().getBoolean(PREF_PAUSED_BY_IDLE, false);
        int action = Features.watchdogAction(manual, saver, enabled,
                running || idlePaused);
        if (action == Features.WATCHDOG_NONE) {
            IdleWakeReceiver.cancelWatchdog(this);
            if (!running && !idlePaused && !saver) stopSelf();
            return;
        }
        IdleWakeReceiver.scheduleWatchdog(this);
        startForegroundCompat(false);
        if (action == Features.WATCHDOG_RESTART_SERVICE && sensor != null) {
            // process was killed while counting/idle: recover baseline
            Diagnostics.log(this, "نگهبان شمارش سرویس را دوباره زنده کرد؛"
                    + " قدم‌های مدت بسته بودن بازیابی می‌شود");
            idlePaused = false;
            prefs().edit().putBoolean(PREF_PAUSED_BY_IDLE, false)
                    .remove(PREF_IDLE_SINCE).apply();
            beginCounting(true);
            if (session.wasRecovered())
                pendingResumeCause = Diagnostics.RESUME_RESTART;
            running = true;
            lastStepAtMs = System.currentTimeMillis();
            prefs().edit().putBoolean("running", true).apply();
            maybeStartRoute();
        } else {
            // alive: refresh both registrations in case delivery died
            registerWitness();
            if (usingStepSensor && sensor != null && sm != null) {
                try {
                    sm.unregisterListener(this);
                    if (sm.registerListener(this, sensor,
                            SensorManager.SENSOR_DELAY_NORMAL, 0))
                        awaitingFirstReading = true; // flush proves life
                } catch (Throwable ignored) {}
            }
        }
        // v0.1.67: route starvation watchdog — recording but no point
        // for 3+ minutes while counting: re-register providers and
        // re-assert location FGS type, and say so in diagnostics.
        if (routeRecordingActive && routeId > 0 && !idlePaused) {
            long sincePoint = routeLastPointAtMs > 0
                    ? System.currentTimeMillis() - routeLastPointAtMs
                    : Long.MAX_VALUE;
            if (sincePoint > 180_000) {
                startForegroundCompat(true);
                unregisterRouteListener();
                boolean ok = registerRouteListener();
                Diagnostics.log(this, "سه دقیقه است نقطه مسیر نرسیده ("
                        + (routeFilter != null ? routeFilter.countersFa()
                                : "هنوز نقطه‌ای نرسیده")
                        + ")؛ موقعیت‌یاب دوباره وصل شد"
                        + (ok ? "" : " ولی GPS گوشی خاموش است"));
                routeLastPointAtMs = System.currentTimeMillis();
            }
        }
        if (Features.watchdogLogDue(idlePaused, watchdogTicks))
            Diagnostics.log(this, Diagnostics.heartbeatFa(idlePaused,
                    todayStepsAuthoritative(this),
                    Diagnostics.detectorEventsToday(this),
                    Diagnostics.detectorLastMs(this), lastRawValue));
    }

    private void unregisterWitness() {
        if (sm != null && witnessListener != null) {
            try { sm.unregisterListener(witnessListener); }
            catch (Throwable ignored) {}
        }
        if (sm != null && accelListener != null) {
            try { sm.unregisterListener(accelListener); }
            catch (Throwable ignored) {}
        }
        witnessListener = null;
        accelListener = null;
    }

    /** One witness step: CounterSession decides whether the raw
     *  counter looks frozen and credits; persist first, side effects
     *  guarded, exactly like the main sensor path. */
    private void onWitnessStep(boolean hardwareDetector) {
        try {
            if (hardwareDetector)
                Diagnostics.noteDetectorEvent(this, witnessSourceFa);
            else
                Diagnostics.noteAccelPeak(this);
            briefWakeLock(); // finish crediting before the CPU sleeps
            if ((!running && !idlePaused) || manualPause(this)
                    || prefs().getBoolean(PREF_PAUSED_BY_SAVER, false))
                return;
            if (idlePaused) {
                // first detector step after idle: resume now; this very
                // step then flows through the witness credit below, and
                // the toast waits for the credited count (v0.1.33)
                resumeFromIdle(0, Diagnostics.RESUME_MOVEMENT);
            }
            long debtBefore = session.fallbackCredited();
            long credit = session.onWitnessStep(hardwareDetector,
                    System.currentTimeMillis());
            if (credit <= 0) {
                Diagnostics.noteWitnessState(this,
                        session.witnessPending(), session.fallbackCredited());
                return;
            }
            Diagnostics.noteWitnessCredit(this, credit,
                    session.witnessPending(), session.fallbackCredited());
            Diagnostics.noteSourceCredit(this,
                    hardwareDetector ? Diagnostics.SOURCE_DETECTOR
                            : Diagnostics.SOURCE_ACCEL, credit);
            long day = Stats.todayEpochDay();
            if (day != currentDay) {
                currentDay = day;
                todaySteps = Db.get(this).stepsOn(day);
                todayStepsDay = day;
                refreshPrevBest();
            }
            long beforeSteps = todaySteps;
            try {
                todaySteps = session.baseline() >= 0
                        ? Db.get(this).addStepsWithBaseline(currentDay,
                                credit, session.baseline())
                        : Db.get(this).addSteps(currentDay, credit);
            } catch (Throwable t) {
                todaySteps = beforeSteps + credit;
            }
            lastStepAtMs = System.currentTimeMillis();
            lastRealStepAtMs = lastStepAtMs;
            if (routeId > 0) {
                routeStepsCount += credit;
                persistRouteProgress();
            }
            noteCreditedSteps(credit);
            if (debtBefore < 3 && session.fallbackCredited() >= 3)
                Diagnostics.log(this, Diagnostics.frozenFallbackFa(
                        session.fallbackCredited())
                        + " — قدم امروز: " + todaySteps);
            settlePendingResume(credit);
            try { prefs().edit().putLong("last_step_at", lastStepAtMs).apply(); }
            catch (Throwable ignored) {}
            try { afterSteps(beforeSteps); } catch (Throwable ignored) {}
        } catch (Throwable ignored) { /* witness never stops counting */ }
    }

    private void refreshPrevBest() {
        long best = 0;
        for (java.util.Map.Entry<Long, Long> en : Db.get(this).allDays().entrySet())
            if (en.getKey() != currentDay) best = Math.max(best, en.getValue());
        prevBestOtherDays = best;
    }

    /** Android 14 refuses a foreground type whose permission is missing
     *  (health needs activity recognition, location needs location) and
     *  the untyped fallback can throw too — that crash showed as
     *  «قدم‌شمار has stopped» (v0.1.38). Try typed, then health-only,
     *  then untyped; if all are refused, log plainly and stop self
     *  inside the start window instead of crashing the process. */
    private void startForegroundCompat(boolean wantRoute) {
        // v0.1.67 ROOT CAUSE of the 123-minute dot: the watchdog (and
        // idle-wake/battery paths) re-called startForeground with
        // wantRoute=false every ~3 minutes, which REPLACED the
        // foreground-service type health|location with health-only.
        // With only while-in-use location permission, background
        // location delivery then stops screen-off — the first minutes
        // recorded, the rest of the walk never arrived. Never
        // downgrade: once location type is granted (or a route is
        // recording / wanted with permission), keep it.
        boolean wantLocation = wantRoute || locationFgsGranted
                || routeRecordingActive
                || (routeEnabled(this) && hasLocationPermission(this)
                        && (running || idlePaused));
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                int type = ServiceInfo.FOREGROUND_SERVICE_TYPE_HEALTH;
                if (wantLocation) type |= ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION;
                try {
                    startForeground(1, buildNotification(), type);
                    if (wantLocation) {
                        locationFgsGranted = true;
                        routeLocationFgs = true;
                        locationFgsRefusedLogged = false;
                    }
                    return;
                } catch (Exception e) { /* fall through to health-only */ }
                if (wantLocation && !locationFgsRefusedLogged) {
                    locationFgsRefusedLogged = true;
                    routeLocationFgs = false;
                    Diagnostics.log(this, "گوشی اجازه ثبت مسیر در پس‌زمینه را"
                            + " نداد (شروع از پس‌زمینه)؛ برنامه را باز کن تا"
                            + " ثبت مسیر با صفحه خاموش فعال شود، یا اجازه"
                            + " موقعیت را روی «همیشه» بگذار");
                }
                try {
                    startForeground(1, buildNotification(),
                            ServiceInfo.FOREGROUND_SERVICE_TYPE_HEALTH);
                    return;
                } catch (Exception e) { /* fall through to untyped */ }
            }
            startForeground(1, buildNotification());
        } catch (Throwable t) {
            Diagnostics.log(this, "شروع شمارش در پس‌زمینه از طرف گوشی رد شد؛ "
                    + "اجازه تشخیص فعالیت بدنی را بررسی کن");
            try { stopSelf(); } catch (Throwable ignored) {}
        }
    }

    private void toastFa(String s) {
        try { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }
        catch (Exception ignored) {}
    }

    /** Apply the battery-saver decision (pure logic in Features). */
    private void evaluateBattery() {
        int decision = Features.batteryDecision(powerSaveOn(this),
                batteryPauseEnabled(this), running, manualPause(this),
                prefs().getBoolean(PREF_PAUSED_BY_SAVER, false), idlePaused);
        if (decision == Features.BATTERY_PAUSE) pauseForSaver();
        else if (decision == Features.BATTERY_RESUME) resumeFromSaver();
    }

    private PowerManager.WakeLock briefWakeLock;

    /** Short partial wakelock on a detector event (v0.1.40): the CPU
     *  may be about to sleep screen-off; 10s is plenty to credit and
     *  persist, and it releases itself. */
    private void briefWakeLock() {
        try {
            if (briefWakeLock == null) {
                PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
                if (pm != null) briefWakeLock = pm.newWakeLock(
                        PowerManager.PARTIAL_WAKE_LOCK, "pedometer:detector");
            }
            if (briefWakeLock != null && !briefWakeLock.isHeld())
                briefWakeLock.acquire(10000);
        } catch (Throwable ignored) { /* crediting continues regardless */ }
    }

    private void acquireWakeLockIfNeeded() {
        if (usingStepSensor) return; // hardware counts screen-off by itself
        try {
            if (wakeLock == null) {
                PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
                if (pm != null) wakeLock = pm.newWakeLock(
                        PowerManager.PARTIAL_WAKE_LOCK, "pedometer:counting");
            }
            if (wakeLock != null && !wakeLock.isHeld()) wakeLock.acquire();
        } catch (Exception ignored) { /* counting continues without it */ }
    }

    private void releaseWakeLock() {
        try { if (wakeLock != null && wakeLock.isHeld()) wakeLock.release(); }
        catch (Exception ignored) {}
    }

    /** App swiped from recents: OEMs often kill the service with it.
     *  Restart counting unless the user manually paused. */
    @Override public void onTaskRemoved(Intent rootIntent) {
        if ((running || idlePaused) && !manualPause(this)) {
            try {
                Intent restart = new Intent(this, StepService.class)
                        .setAction(ACTION_START)
                        .putExtra(EXTRA_RESUME_CAUSE,
                                Diagnostics.RESUME_RESTART);
                if (Build.VERSION.SDK_INT >= 26) startForegroundService(restart);
                else startService(restart);
            } catch (Exception ignored) {}
        }
        super.onTaskRemoved(rootIntent);
    }

    private void pauseForSaver() {
        handler.removeCallbacks(idleCheck);
        pendingResumeCause = 0;
        cancelIdleWakeNets();
        IdleWakeReceiver.cancelWatchdog(this);
        clearIdleRaw(); // deliberate stop: idle steps never resurrect
        awaitingFirstReading = false;
        releaseWakeLock();
        stopRouteRecording("حالت ذخیره باتری"); // new route next count
        if (sm != null) sm.unregisterListener(this);
        unregisterWitness(); // saver pause: witness must not credit
        session.pause();
        Db.get(this).saveCounterState(-1, Stats.todayEpochDay(), false);
        running = false;
        idlePaused = false;
        prefs().edit().putBoolean("running", false)
                .putBoolean(PREF_PAUSED_BY_IDLE, false)
                .remove(PREF_IDLE_SINCE)
                .putBoolean(PREF_PAUSED_BY_SAVER, true).apply();
        startForegroundCompat(false); // stays alive to hear saver turn off
        Diagnostics.log(this, "شمارش به‌خاطر حالت ذخیره باتری متوقف شد"
                + " — قدم امروز: " + todaySteps);
        toastFa("به‌خاطر حالت ذخیره باتری شمارش متوقف شد");
        updateWidgets();
    }

    private void resumeFromSaver() {
        prefs().edit().putBoolean(PREF_PAUSED_BY_SAVER, false).apply();
        if (sensor == null) { stopSelf(); return; }
        beginCounting(false); // steps during saver are not counted
        running = true;
        lastStepAtMs = System.currentTimeMillis();
        prefs().edit().putBoolean("running", true).apply();
        maybeStartRoute(); // route resumes with counting (v0.1.30)
        Diagnostics.log(this, Diagnostics.resumeLogFa(
                Diagnostics.RESUME_SAVER, 0, true, -1));
        toastFa("حالت ذخیره باتری خاموش شد؛ شمارش قدم ادامه دارد 👟");
        updateWidgets();
    }

    /** Zero today in DB + memory. Delta-based counting means the sensor
     *  baseline stays valid: next steps add from 0. */
    private void doResetToday() {
        clearIdleRaw(); // pre-reset idle steps must not re-add after zero
        long day = Stats.todayEpochDay();
        currentDay = day;
        todaySteps = 0;
        todayStepsDay = day;
        session.reset(day);
        // idle-paused reset: baseline stays recoverable so the periodic
        // check credits post-reset steps instead of re-baselining
        Db.get(this).resetDayKeepingBaseline(day, session.baseline(),
                running || idlePaused);
        detector.reset();
        prefs().edit().remove("goal_notified_day")
                .remove("record_notified_day").apply();
        lastDiagSteps = 0;
        Diagnostics.log(this, "قدم‌های امروز صفر شد");
        NotificationManager nm = (NotificationManager)
                getSystemService(NOTIFICATION_SERVICE);
        if (nm != null && (running || idlePaused
                || prefs().getBoolean(PREF_PAUSED_BY_SAVER, false)))
            nm.notify(1, buildNotification());
        updateWidgets();
        lastWidgetMs = 0; // first step after reset refreshes at once
    }

    /** Enter the professional idle state (v0.1.39): after 5 minutes
     *  without a step the UI/notification/widget say «موقت ایستاده؛ با
     *  راه رفتن خودش ادامه می‌دهد» and the GPS route ends — but the
     *  counting engine never sleeps. Foreground service, step-counter
     *  listener and step-detector witness all stay registered, so the
     *  first detector steps resume instantly and credit through the
     *  frozen-raw fallback/reconciliation exactly once. (v0.1.35
     *  removed idle entirely after steps were lost on the Jupiter;
     *  the owner then said the app no longer felt professional. The
     *  loss came from listener re-registration + a frozen raw value,
     *  both now covered — idle is a state, not a shutdown.) */
    private void pauseForIdle() {
        if (!running || idlePaused) return;
        handler.removeCallbacks(idleCheck);
        suspendRouteForIdle(); // same route resumes on movement (v0.1.59)
        session.idlePause();
        if (usingStepSensor) {
            // persist raw at pause + recoverable baseline: if the
            // process dies while idle, restart/periodic check recovers
            // steps walked meanwhile, credited exactly once
            prefs().edit()
                    .putFloat(PREF_IDLE_RAW, session.baseline())
                    .putLong(PREF_IDLE_RAW_DAY, Stats.todayEpochDay())
                    .apply();
            if (session.baseline() >= 0) {
                try { Db.get(this).saveCounterState(session.baseline(),
                        Stats.todayEpochDay(), true); }
                catch (Throwable ignored) {}
            }
        }
        idlePausedAtMs = System.currentTimeMillis();
        running = false;
        idlePaused = true;
        prefs().edit().putBoolean("running", false)
                .putBoolean(PREF_PAUSED_BY_IDLE, true)
                .putLong(PREF_IDLE_SINCE, idlePausedAtMs).apply();
        startForegroundCompat(false); // stays alive to hear movement
        Diagnostics.log(this, "شمارش بعد از ۵ دقیقه بی‌قدمی موقت ایستاد؛"
                + " با راه رفتن خودش ادامه می‌دهد — قدم امروز: "
                + todaySteps);
        Diagnostics.log(this, Diagnostics.idleHeartbeatFa(usingStepSensor,
                lastRawValue, todaySteps,
                Diagnostics.minutesSince(lastRealStepAtMs,
                        System.currentTimeMillis()),
                awaitingFirstReading));
        if (witnessListener == null || accelListener == null) registerWitness(); // idle needs them alive
        armIdleWakeNets();
        IdleWakeReceiver.scheduleWatchdog(this);
        NotificationManager nm = (NotificationManager)
                getSystemService(NOTIFICATION_SERVICE);
        if (nm != null) nm.notify(1, buildNotification());
        updateWidgets();
    }

    /** Safety nets while idle (v0.1.28, restored v0.1.39): periodic
     *  alarm surviving process death + significant-motion trigger.
     *  The witness listener is the primary instant-resume path; these
     *  only cover a killed process / dead listener. */
    private void armIdleWakeNets() {
        IdleWakeReceiver.schedule(this);
        if (sm == null || motionTrigger != null) return;
        try {
            Sensor motion = sm.getDefaultSensor(
                    Sensor.TYPE_SIGNIFICANT_MOTION);
            if (motion == null) return;
            motionTrigger = new TriggerEventListener() {
                @Override public void onTrigger(TriggerEvent e) {
                    if (!idlePaused || manualPause(StepService.this))
                        return;
                    Diagnostics.log(StepService.this,
                            "با حرکت گوشی بیدار شد");
                    resumeFromIdle(0, Diagnostics.RESUME_TRIGGER);
                }
            };
            boolean ok = sm.requestTriggerSensor(motionTrigger, motion);
            Diagnostics.log(this, ok
                    ? "بیدارباش حرکتی فعال شد"
                    : "بیدارباش حرکتی فعال نشد؛ تشخیص قدم و بررسی دوره‌ای هست");
            if (!ok) motionTrigger = null;
        } catch (Throwable ignored) { motionTrigger = null; }
    }

    /** Idle soft-pause resume: the
     *  5-minute idle auto-stop was removed entirely — on the owner's
     *  Jupiter counting reached 44, idle-stopped, and never rose
     *  again after walking. Counting now stays on (foreground service
     *  + listener always alive) until manual or battery-saver pause.
     *  This path only rescues users left idle-paused by an older
     *  version; nothing enters idle pause any more.
     *  App-open resume (v0.1.25 bug): no sensor event had arrived, so
     *  recoveredSteps was 0 and the idle delta stayed stranded at the
     *  old count until some future event. Re-registering below flushes
     *  an immediate cumulative reading, whose delta credits the idle
     *  steps exactly once and is logged in onSensorChanged. */
    private void resumeFromIdle(long recoveredSteps, int cause) {
        boolean viaMovement = cause == Diagnostics.RESUME_MOVEMENT;
        cancelIdleWakeNets();
        awaitingFirstReading = true;
        idlePaused = false;
        running = true;
        lastStepAtMs = System.currentTimeMillis();
        prefs().edit().putBoolean("running", true)
                .putBoolean(PREF_PAUSED_BY_IDLE, false).apply();
        if (!usingStepSensor && sm != null && sensor != null) {
            try {
                sm.unregisterListener(this);
                if (!sm.registerListener(this, sensor, 20000, 0))
                    sm.registerListener(this, sensor,
                            SensorManager.SENSOR_DELAY_NORMAL);
            } catch (Exception ignored) {}
            detector.reset();
        } else if (usingStepSensor && !viaMovement
                && sm != null && sensor != null) {
            // App-open / periodic / trigger resume: no step event has
            // arrived yet, so re-register once to flush an immediate
            // cumulative reading; its delta credits the idle steps
            // exactly once. Movement resume skips this: delivery just
            // proved itself and the registration stays untouched.
            try {
                sm.unregisterListener(this);
                sm.registerListener(this, sensor,
                        SensorManager.SENSOR_DELAY_NORMAL, 0);
            } catch (Exception ignored) {}
        }
        acquireWakeLockIfNeeded();
        if (witnessListener == null || accelListener == null) registerWitness(); // no re-register gap
        IdleWakeReceiver.scheduleWatchdog(this);
        prefs().edit().remove(PREF_IDLE_SINCE).apply();
        scheduleIdleCheck();
        maybeStartRoute(); // resumes the idle-suspended route (v0.1.59)
        long idleMin = Diagnostics.minutesSince(idlePausedAtMs,
                System.currentTimeMillis());
        idlePausedAtMs = 0;
        if (viaMovement && recoveredSteps > 0) clearIdleRaw();
        // Truthful toast/log (v0.1.33): movement resume arrives with a
        // real delta already known; every other cause (app open/close,
        // trigger, periodic, manual) defers to the first sensor
        // reading — silent if it credits zero, toast with the count
        // only if it credits steps.
        boolean deltaKnown = viaMovement;
        Diagnostics.log(this, Diagnostics.resumeLogFa(
                cause, recoveredSteps, deltaKnown, idleMin));
        if (Diagnostics.shouldToastResume(cause, recoveredSteps, deltaKnown))
            toastFa(Diagnostics.resumeFa(recoveredSteps));
        else if (!deltaKnown || recoveredSteps <= 0)
            // credit may still land via witness/raw; toast then, with count
            pendingResumeCause = cause;
        updateWidgets();
    }

    /** Disarm wake nets on resume / deliberate stop. System kill does
     *  NOT call this: the periodic alarm must survive to credit steps. */
    private void cancelIdleWakeNets() {
        IdleWakeReceiver.cancel(this);
        if (sm != null && motionTrigger != null) {
            try {
                Sensor motion =
                        sm.getDefaultSensor(Sensor.TYPE_SIGNIFICANT_MOTION);
                if (motion != null) sm.cancelTriggerSensor(motionTrigger, motion);
            } catch (Throwable ignored) {}
        }
        motionTrigger = null;
        if (sm != null && stepDetectorListener != null) {
            try { sm.unregisterListener(stepDetectorListener); }
            catch (Throwable ignored) {}
        }
        stepDetectorListener = null;
    }

    /** Start the GPS route if every gate is open; otherwise log why
     *  not, so a diagnostics report answers "map on but no map". */
    private void maybeStartRoute() {
        if (routeRecordingActive) { startForegroundCompat(true); return; }
        if (routeSuspendedForIdle && routeId > 0 && routeEnabled(this)
                && hasLocationPermission(this) && gpsOn(this)) {
            startForegroundCompat(true);
            resumeRouteAfterIdle();
            return;
        }
        if (!routeEnabled(this)) { startForegroundCompat(false); return; }
        if (!hasLocationPermission(this)) {
            Diagnostics.log(this, "ثبت مسیر روشن است ولی اجازه موقعیت نیست؛ "
                    + "مسیر ثبت نمی‌شود");
            startForegroundCompat(false);
            return;
        }
        if (!gpsOn(this)) {
            Diagnostics.log(this, "ثبت مسیر روشن است ولی GPS گوشی خاموش است؛ "
                    + "مسیر ثبت نمی‌شود");
            startForegroundCompat(false);
            return;
        }
        startForegroundCompat(true); // location FGS type before GPS use
        startRouteRecording();
    }

    /** Persist in-progress route totals (v0.1.59): a kill mid-route
     *  then recovers with real steps, not distance-only judgment. */
    private void persistRouteProgress() {
        if (routeId <= 0) return;
        try {
            // incremental distance (v0.1.67): reloading every point on
            // every step batch was O(n^2) over a long walk
            Db.get(this).updateRouteProgress(routeId,
                    Math.max(0, routeStepsCount), routeDistanceM,
                    routeAltitude);
        } catch (Throwable ignored) { /* never block counting */ }
    }

    private LocationListener makeRouteListener() {
        return new LocationListener() {
            @Override public void onLocationChanged(Location loc) {
                if (routeId <= 0) return;
                if (routeFilter == null) routeFilter = new Route.PointFilter();
                // Altitude (v0.1.74): only a real fix altitude, smoothed;
                // rejected readings keep the previous value, never fake.
                double smoothedAlt = Double.NaN;
                if (altitudeEnabled(StepService.this) && loc.hasAltitude()) {
                    double vAcc = Build.VERSION.SDK_INT >= 26
                            && loc.hasVerticalAccuracy()
                            ? loc.getVerticalAccuracyMeters() : Double.NaN;
                    smoothedAlt = altitudeFilter.offer(
                            loc.getAltitude(), vAcc);
                    if (Altitude.plausible(smoothedAlt)) {
                        currentAltitudeM = smoothedAlt;
                        currentAltitudeAtMs = System.currentTimeMillis();
                        if (!prefs().getBoolean(
                                "diag_altitude_available", false))
                            prefs().edit().putBoolean(
                                    "diag_altitude_available", true)
                                    .apply();
                        routeAltitude.add(smoothedAlt);
                        long nowMs = System.currentTimeMillis();
                        if (nowMs - lastAltitudeWidgetMs > 15000) {
                            lastAltitudeWidgetMs = nowMs;
                            PedometerWidgetLarge.refreshAll(
                                    StepService.this);
                        }
                    }
                }
                Route.Point cand = new Route.Point(loc.getLatitude(),
                        loc.getLongitude(), loc.getTime(),
                        loc.hasAccuracy() ? loc.getAccuracy() : 999,
                        Altitude.plausible(smoothedAlt) ? smoothedAlt
                                : altitudeFilter.hasValue()
                                        ? altitudeFilter.value()
                                        : Double.NaN);
                Route.Point pt = routeFilter.offer(cand, loc.getProvider());
                routeCountersFa = routeFilter.countersFa();
                Diagnostics.noteRoutePoints(StepService.this,
                        routeFilter.received - lastFilterReceived,
                        routeFilter.accepted - lastFilterAccepted,
                        routeFilter.rejected() - lastFilterRejected);
                lastFilterReceived = routeFilter.received;
                lastFilterAccepted = routeFilter.accepted;
                lastFilterRejected = routeFilter.rejected();
                if (pt != null) {
                    Db.get(StepService.this).addRoutePoint(routeId, pt);
                    if (lastRoutePoint != null && !Route.isGap(lastRoutePoint, pt))
                        routeDistanceM += Route.haversineM(lastRoutePoint.lat,
                                lastRoutePoint.lon, pt.lat, pt.lon);
                    if (lastRoutePoint == null)
                        Diagnostics.log(StepService.this,
                                "اولین نقطه مسیر رسید؛ مسیر روی نقشه می‌آید");
                    lastRoutePoint = pt;
                    routePointCount++;
                    routeLastPointAtMs = System.currentTimeMillis();
                    persistRouteProgress();
                }
            }
            @Override public void onStatusChanged(String p, int s, Bundle b) {}
            @Override public void onProviderEnabled(String p) {
                Diagnostics.log(StepService.this,
                        "موقعیت‌یاب گوشی روشن شد؛ ثبت مسیر ادامه دارد");
            }
            @Override public void onProviderDisabled(String p) {
                Diagnostics.log(StepService.this,
                        "موقعیت‌یاب گوشی خاموش شد؛ ثبت مسیر منتظر می‌ماند");
            }
        };
    }

    /** Register GPS+network updates; false when no provider is on. */
    private boolean registerRouteListener() {
        if (locationManager == null)
            locationManager = (LocationManager) getSystemService(LOCATION_SERVICE);
        if (locationManager == null) return false;
        if (locationListener == null) locationListener = makeRouteListener();
        boolean any = false;
        // Fused provider too (v0.1.71, Android 12+): on phones with
        // weak raw GPS it delivers the steady fixes a long walk
        // needs; GPS+network stay registered beside it.
        java.util.List<String> providers = new java.util.ArrayList<>(
                java.util.Arrays.asList(LocationManager.GPS_PROVIDER,
                        LocationManager.NETWORK_PROVIDER));
        if (android.os.Build.VERSION.SDK_INT >= 31)
            providers.add(LocationManager.FUSED_PROVIDER);
        for (String provider : providers) {
            try {
                if (locationManager.isProviderEnabled(provider)) {
                    locationManager.requestLocationUpdates(
                            provider, 3000, 2, locationListener);
                    any = true;
                }
            } catch (Exception ignored) { /* other provider may work */ }
        }
        return any;
    }

    private void unregisterRouteListener() {
        if (locationManager != null && locationListener != null) {
            try { locationManager.removeUpdates(locationListener); }
            catch (Exception ignored) {}
        }
        locationListener = null;
    }

    /** Idle pause: keep the SAME route open, GPS off meanwhile
     *  (v0.1.59). Closing at every rest split one walk into
     *  segments that each fell under the save minimum. */
    private void suspendRouteForIdle() {
        if (routeId <= 0 || !routeRecordingActive) return;
        unregisterRouteListener();
        routeRecordingActive = false;
        routeSuspendedForIdle = true;
        Diagnostics.noteRouteState(this, "در توقف موقت نگه داشته شده ("
                + routePointCount + " نقطه)");
        persistRouteProgress();
        Diagnostics.log(this, "ثبت مسیر در توقف موقت نگه داشته شد ("
                + routeStepsCount + " قدم، " + routePointCount
                + " نقطه)؛ با راه رفتن همان مسیر ادامه پیدا می‌کند");
    }

    private void resumeRouteAfterIdle() {
        if (registerRouteListener()) {
            routeRecordingActive = true;
            routeSuspendedForIdle = false;
            Diagnostics.noteRouteState(this, "در حال ثبت");
            activeRouteId = routeId;
            Diagnostics.log(this, "ثبت همان مسیر بعد از توقف موقت ادامه پیدا کرد");
        } else {
            Diagnostics.log(this, "ادامه ثبت مسیر نشد؛ GPS گوشی خاموش است؛ "
                    + "مسیر تا اینجا نگه داشته شده");
        }
    }

    private void startRouteRecording() {
        if (routeRecordingActive || routeId > 0) return;
        try {
            locationManager = (LocationManager) getSystemService(LOCATION_SERVICE);
            if (locationManager == null) return;
            int recovered = Db.get(this).recoverStaleRoutes(
                    System.currentTimeMillis(), savedRouteMinSteps(this));
            if (recovered > 0)
                Diagnostics.log(this, "مسیر ناتمام قبلی به تاریخچه برگشت ("
                        + recovered + " مسیر)");
            routeId = Db.get(this).startRoute(System.currentTimeMillis());
            activeRouteId = routeId;
            routePointCount = 0;
            lastRoutePoint = null;
            routeFilter = new Route.PointFilter();
            lastFilterReceived = lastFilterAccepted = lastFilterRejected = 0;
            routeDistanceM = 0;
            routeAltitude = new Altitude.Summary();
            routeCountersFa = "";
            routeLastPointAtMs = 0;
            routeStepsCount = 0;
            routeSuspendedForIdle = false;
            if (!registerRouteListener()) { // GPS off between check/register
                Db.get(this).deleteRoute(routeId);
                routeId = -1; activeRouteId = -1;
                Diagnostics.log(this, "ثبت مسیر شروع نشد؛ GPS گوشی خاموش است");
                return;
            }
            routeRecordingActive = true;
            Diagnostics.noteRouteState(this, "در حال ثبت");
            Diagnostics.log(this, "ثبت مسیر روی نقشه شروع شد");
            // Seed with a FRESH, tight GPS fix only (v0.1.65): a
            // stale/coarse last-known point (home cell tower, up to
            // 10 min old) anchored saved routes to the house while
            // the walk happened elsewhere. No seed is better than a
            // wrong start point; the first real fix starts the map.
            for (String provider : new String[]{LocationManager.GPS_PROVIDER}) {
                try {
                    Location last = locationManager.getLastKnownLocation(provider);
                    if (last != null && last.hasAccuracy()
                            && last.getAccuracy() <= 50
                            && System.currentTimeMillis() - last.getTime() < 120000) {
                        locationListener.onLocationChanged(last);
                        if (routePointCount > 0) break;
                    }
                } catch (Exception ignored) {}
            }
        } catch (Exception e) {
            routeRecordingActive = false; // never block step counting
            Diagnostics.log(this, "ثبت مسیر شروع نشد ("
                    + e.getClass().getSimpleName() + ")");
        }
    }

    /** Close the route for a stated reason (v0.1.59): every close
     *  logs steps/distance/points + reason, and every discard also
     *  toasts its plain-Persian reason. Save gate: steps OR
     *  distance enough (v0.1.54), at least 2 points to draw. */
    private void stopRouteRecording(String reasonFa) {
        unregisterRouteListener();
        routeRecordingActive = false;
        routeSuspendedForIdle = false;
        activeRouteId = -1;
        Diagnostics.noteRouteState(this, routeEnabled(this)
                ? "روشن، مسیر قبلی بسته شد" : "خاموش است");
        if (routeId > 0) {
            java.util.List<Route.Point> pts = Db.get(this).routePoints(routeId);
            long routeSteps = Math.max(0, routeStepsCount);
            double routeDistM = Route.distanceM(pts);
            int minSteps = savedRouteMinSteps(this);
            double[] spanM = Route.boundsSpanM(pts);
            String facts = routeSteps + " قدم، " + pts.size() + " نقطه، "
                    + (routeFilter != null ? routeFilter.countersFa() + "، " : "")
                    + Math.round(routeDistM) + " متر، گستره نقشه "
                    + Math.round(spanM[0]) + "×" + Math.round(spanM[1])
                    + " متر";
            if (Route.shouldSaveRoute(routeSteps, routeDistM, pts.size(), minSteps)) {
                if (!routeAltitude.hasData()) {
                    java.util.List<Double> alts =
                            new java.util.ArrayList<>();
                    for (Route.Point pt : pts) alts.add(pt.altitudeM);
                    routeAltitude = Altitude.summarize(alts);
                }
                Db.get(this).finishRoute(routeId, System.currentTimeMillis(),
                        routeSteps, routeDistM, routeAltitude);
                int routeGaps = Route.gapCount(pts);
                Diagnostics.log(this, "مسیر ذخیره شد (" + reasonFa + "): "
                        + facts
                        + (routeGaps > 0 ? "، " + routeGaps
                                + " گسست (خط‌چین، در مسافت شمرده نشده)" : "")
                        + "؛ از تاریخچه روی نقشه دیده می‌شود");
                toastFa("🗺️ مسیر ذخیره شد؛ در تاریخچه روی نقشه است");
            } else {
                Db.get(this).deleteRoute(routeId);
                String why = Route.discardReasonFa(routeSteps, routeDistM,
                        pts.size(), minSteps);
                Diagnostics.log(this, why + " — بسته شدن مسیر: " + reasonFa
                        + " (" + facts + ")");
                toastFa(why);
            }
            Diagnostics.noteRouteClose(this, reasonFa + " — " + facts);
            routeId = -1;
            routePointCount = 0;
            routeStepsCount = 0;
        }
    }

    /** @param deliberate true for user/auto/battery stops: the persisted
     *  baseline is invalidated so paused steps never resurrect. false
     *  when the system destroys the service: recovery stays armed so a
     *  sticky restart picks up where the hardware counter left off. */
    private void stopCounting(boolean deliberate) {
        stopCounting(deliberate, null);
    }

    private void stopCounting(boolean deliberate, String reasonFa) {
        handler.removeCallbacks(idleCheck);
        if (deliberate) {
            pendingResumeCause = 0;
            cancelIdleWakeNets(); clearIdleRaw();
            IdleWakeReceiver.cancelWatchdog(this);
        }
        awaitingFirstReading = false;
        releaseWakeLock();
        stopRouteRecording(deliberate ? "توقف شمارش" : "بسته شدن برنامه");
        if (sm != null) sm.unregisterListener(this);
        unregisterWitness();
        if (deliberate) {
            session.pause();
            try { Db.get(this).saveCounterState(-1, Stats.todayEpochDay(), false); }
            catch (Throwable ignored) {}
        }
        boolean wasRunning = running;
        running = false;
        if (deliberate) {
            idlePaused = false;
            prefs().edit().putBoolean(PREF_PAUSED_BY_IDLE, false)
                    .remove(PREF_IDLE_SINCE).apply();
        }
        prefs().edit().putBoolean("running", false).apply();
        if (reasonFa != null && wasRunning)
            Diagnostics.log(this, reasonFa + " — قدم امروز: " + todaySteps);
        updateWidgets();
    }

    @Override public void onDestroy() {
        if (powerSaveReceiver != null) {
            try { unregisterReceiver(powerSaveReceiver); } catch (Exception ignored) {}
            powerSaveReceiver = null;
        }
        // system kill (not manual): recovery stays armed; say so in log
        if ((running || idlePaused) && !manualPause(this))
            Diagnostics.log(this, "برنامه توسط گوشی بسته شد؛ قدم‌های سنسور"
                    + " هنگام باز شدن بعدی بازیابی می‌شود — قدم امروز: "
                    + todaySteps);
        stopCounting(manualPause(this));
        super.onDestroy();
    }

    @Override public void onSensorChanged(SensorEvent e) {
        // Counting must survive anything the side effects do (widget,
        // notification, goal/record checks): persist the delta first,
        // then run every side effect guarded. An unguarded exception
        // here used to kill the whole process — and with it counting.
        long day = Stats.todayEpochDay();
        if (day != currentDay) { // midnight rollover
            currentDay = day;
            todaySteps = Db.get(this).stepsOn(day);
            todayStepsDay = day;
            refreshPrevBest();
        }
        long delta = 0;
        boolean wasRecovered = session.wasRecovered();
        float rawValue = usingStepSensor ? e.values[0] : -1;
        if (usingStepSensor) {
            float before = session.baseline();
            delta = session.onValue(day, e.values[0], System.currentTimeMillis());
            Diagnostics.noteWitnessState(this, session.witnessPending(),
                    session.fallbackCredited());
            if (delta == 0 && session.baseline() != before) {
                // first reading / reboot re-baseline: persist it so a
                // kill right after start still recovers correctly
                try { Db.get(this).saveCounterState(session.baseline(), day, true); }
                catch (Throwable ignored) {}
                if (idlePaused) {
                    // first reading arrived during idle (baseline was
                    // unknown at pause): this raw is the pause raw now
                    try {
                        prefs().edit()
                                .putFloat(PREF_IDLE_RAW, session.baseline())
                                .putLong(PREF_IDLE_RAW_DAY, day).apply();
                    } catch (Throwable ignored) {}
                }
            }
        } else {
            long t = e.timestamp / 1_000_000L;
            if (detector.onSample(t, e.values[0], e.values[1], e.values[2])) delta = 1;
        }
        if (usingStepSensor && (long) rawValue != lastRawValue) {
            lastRawValue = (long) rawValue;
            // remember across sessions so the next first reading can
            // say plainly whether raw is frozen at the same value
            try { prefs().edit().putLong("last_raw_value", lastRawValue).apply(); }
            catch (Throwable ignored) {}
            Diagnostics.noteRaw(this, lastRawValue);
        }
        if (delta > 0 && idlePaused) {
            int kind = Features.pauseKind(manualPause(this), true,
                    prefs().getBoolean(PREF_PAUSED_BY_SAVER, false));
            if (!Features.shouldResumeOnMovement(kind, delta)) {
                // manual/saver stop: baseline already advanced by
                // onValue; persist it non-recoverable so a restart can
                // neither resurrect nor double-count these steps
                clearIdleRaw();
                try { Db.get(this).saveCounterState(session.baseline(),
                        day, false); }
                catch (Throwable ignored) {}
                return;
            }
            resumeFromIdle(delta, Diagnostics.RESUME_MOVEMENT); // added below
        }
        if (awaitingFirstReading) {
            // proof the listener is alive after this start/resume; on a
            // movement-resume this very event is that first reading
            awaitingFirstReading = false;
            try {
                Diagnostics.log(this, Diagnostics.firstReadingFa(
                        usingStepSensor, (long) rawValue,
                        (long) session.baseline(),
                        todaySteps + Math.max(0, delta), prevSessionRaw));
            } catch (Throwable ignored) { /* logging never stops counting */ }
        }
        if (delta <= 0) {
            // first reading after a deferred resume credited nothing:
            // log the zero, no «ادامه پیدا کرد» toast (v0.1.33)
            if (!awaitingFirstReading) settlePendingResume(0);
            return;
        }
        long beforeSteps = todaySteps;
        try {
            todaySteps = usingStepSensor
                    ? Db.get(this).addStepsWithBaseline(currentDay, delta,
                            session.baseline())
                    : Db.get(this).addSteps(currentDay, delta);
        } catch (Throwable t) {
            todaySteps = beforeSteps + delta; // keep UI honest; DB retries next step
        }
        lastStepAtMs = System.currentTimeMillis();
        lastRealStepAtMs = lastStepAtMs;
        if (routeId > 0) {
            routeStepsCount += delta;
            persistRouteProgress();
        }
        noteCreditedSteps(delta);
        if (usingStepSensor)
            Diagnostics.noteSourceCredit(this, Diagnostics.SOURCE_RAW, delta);
        settlePendingResume(delta); // deferred credit: toast iff > 0
        try {
            // idle steps landing after an app-open resume or a restart
            // recovery: say so explicitly, once (pending raw cleared)
            if (usingStepSensor && pendingIdleRaw(currentDay) >= 0) {
                clearIdleRaw();
                Diagnostics.log(this, delta + " قدم مدت توقف موقت شمرده شد"
                        + " — قدم امروز: " + todaySteps);
            }
        } catch (Throwable ignored) {}
        try {
            if (wasRecovered && delta > 0)
                Diagnostics.log(this, "بازیابی انجام شد: " + delta
                        + " قدم از زمانی که برنامه بسته بود برگشت");
            long nowMs = System.currentTimeMillis();
            if (Diagnostics.shouldLogSteps(lastDiagSteps, todaySteps,
                    lastDiagMs, nowMs)) {
                lastDiagSteps = todaySteps;
                lastDiagMs = nowMs;
                Diagnostics.log(this, usingStepSensor
                        ? "سنسور: عدد خام " + (long) rawValue
                                + "، مبنا " + (long) session.baseline()
                                + "، قدم امروز " + todaySteps
                        : "شتاب‌سنج: قدم امروز " + todaySteps);
            }
        } catch (Throwable ignored) { /* logging never stops counting */ }
        try { prefs().edit().putLong("last_step_at", lastStepAtMs).apply(); }
        catch (Throwable ignored) {}
        try { afterSteps(beforeSteps); } catch (Throwable ignored) {}
    }

    /** Goal/record notifications, ongoing notification, widget sync.
     *  All guarded by the caller: none of this may stop counting. */
    private void afterSteps(long before) {
        int goal = savedGoal(this);
        if (Features.shouldNotifyGoal(before, todaySteps, goal,
                prefs().getLong("goal_notified_day", -1), currentDay,
                prefs().getBoolean("goal_notif", true))) {
            prefs().edit().putLong("goal_notified_day", currentDay).apply();
            Diagnostics.log(this, "از هدف امروز رد شدی: " + todaySteps
                    + " قدم؛ اگر جواب ندهی شمارش ادامه دارد");
            notifyGoalExceeded(goal);
            int streak = Features.currentStreak(
                    Db.get(this).allDays(), currentDay, goal);
            if (Features.streakMilestone(streak))
                notifySimple(6, "🔥 زنجیره " + Fa.num(streak) + " روزه!",
                        Fa.num(streak) + " روز پشت سر هم به هدفت رسیدی.");
        }
        if (Features.shouldNotifyRecord(todaySteps, prevBestOtherDays,
                prefs().getLong("record_notified_day", -1), currentDay,
                prefs().getBoolean("record_notif", true))) {
            prefs().edit().putLong("record_notified_day", currentDay).apply();
            Diagnostics.log(this, "رکورد زده شد: رکورد قبلی "
                    + prevBestOtherDays + " قدم، امروز " + todaySteps + " قدم");
            notifySimple(7, "🏆 رکورد زده شد!",
                    "رکورد قبلی " + Fa.num(prevBestOtherDays) + " قدم بود؛ "
                            + "امروز به " + Fa.num(todaySteps)
                            + " قدم رسیدی — بهترین روزت تا حالا! 🥇");
            playApplause();
        }
        // ongoing notification at most once a second (system rate-limits
        // faster updates anyway); widget sync stays on its 5s throttle
        long now = System.currentTimeMillis();
        if (now - lastNotifMs >= 1000) {
            lastNotifMs = now;
            NotificationManager nm = (NotificationManager)
                    getSystemService(NOTIFICATION_SERVICE);
            if (nm != null) nm.notify(1, buildNotification());
        }
        scheduleWidgetUpdate();
    }

    /** Deferred resume credit landed (first reading after an app-open /
     *  trigger / periodic / restart resume): toast with the count only
     *  when steps were actually credited; zero stays silent in the UI
     *  and is stated plainly in diagnostics. Runs once per resume. */
    private void settlePendingResume(long delta) {
        if (pendingResumeCause == 0) return;
        int cause = pendingResumeCause;
        pendingResumeCause = 0;
        try {
            Diagnostics.log(this, Diagnostics.resumeLogFa(
                    cause, Math.max(0, delta), true, -1));
            if (Diagnostics.shouldToastResume(cause, delta, true))
                toastFa(Diagnostics.resumeFa(delta));
        } catch (Throwable ignored) { /* never stop counting */ }
    }

    @Override public void onAccuracyChanged(Sensor s, int accuracy) {}

    @Override public IBinder onBind(Intent intent) { return null; }

    private void clearIdleRaw() {
        try {
            prefs().edit().remove(PREF_IDLE_RAW)
                    .remove(PREF_IDLE_RAW_DAY).apply();
        } catch (Throwable ignored) {}
    }

    /** Pending idle-pause raw for today, or -1 when none/stale. */
    private float pendingIdleRaw(long day) {
        try {
            if (prefs().getLong(PREF_IDLE_RAW_DAY, -1) != day) return -1;
            return prefs().getFloat(PREF_IDLE_RAW, -1);
        } catch (Throwable t) { return -1; }
    }

    private SharedPreferences prefs() {
        return getSharedPreferences("pedometer", MODE_PRIVATE);
    }

    /** Immediate widget refresh (pause/reset/saver/goal): widget matches
     *  the app right away. */
    private void updateWidgets() {
        handler.removeCallbacks(widgetFlush);
        widgetPending = false;
        lastWidgetMs = System.currentTimeMillis();
        try {
            logWidgetOk(Math.max(PedometerWidget.refreshAll(this),
                    PedometerWidgetLarge.refreshAll(this)));
        } catch (Throwable t) {
            Diagnostics.log(this, "به‌روزرسانی ویجت انجام نشد ("
                    + t.getClass().getSimpleName() + ")");
        }
    }

    /** Log only a verified render: rendered is the steps value the
     *  widget actually wrote (-1 = no widget placed / update failed,
     *  never logged as success — v0.1.25, this line used to print the
     *  in-memory count while the widget still showed 0). */
    private void logWidgetOk(long rendered) {
        if (rendered < 0) return;
        long now = System.currentTimeMillis();
        if (Diagnostics.shouldLogWidgetOk(lastWidgetOkLogMs, now)) {
            lastWidgetOkLogMs = now;
            Diagnostics.log(this, "ویجت به‌روز شد — قدم امروز: " + rendered);
        }
    }

    /** Step-driven refresh, throttled to ~5s so the widget number is
     *  near-live (was: every 10 steps, plus the 30-min widget period). */
    private void scheduleWidgetUpdate() {
        long now = System.currentTimeMillis();
        long wait = WidgetSync.waitMs(lastWidgetMs, now, false);
        if (wait <= 0) { updateWidgets(); return; }
        if (!widgetPending) {
            widgetPending = true;
            handler.postDelayed(widgetFlush, wait);
        }
    }

    private void notifySimple(int id, String title, String text) {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm == null) return;
        String channelId = "alerts";
        if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel(channelId) == null)
            nm.createNotificationChannel(new NotificationChannel(channelId,
                    "هشدارهای قدم‌شمار", NotificationManager.IMPORTANCE_DEFAULT));
        Intent open = new Intent(this, MainActivity.class);
        PendingIntent pi = PendingIntent.getActivity(this, id, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, channelId) : new Notification.Builder(this);
        nm.notify(id, b.setContentTitle(title).setContentText(text)
                .setSmallIcon(android.R.drawable.ic_menu_compass)
                .setContentIntent(pi).setAutoCancel(true).build());
    }

    /** Goal-exceeded prompt (v0.1.58): «از هدف رد شدی 🎉 می‌خوای
     *  ادامه بدی؟» with ادامه می‌دم / استراحت actions. Ignoring it
     *  keeps counting — nothing here stops the service. */
    private void notifyGoalExceeded(int goal) {
        NotificationManager nm = (NotificationManager)
                getSystemService(NOTIFICATION_SERVICE);
        if (nm == null) return;
        String channelId = "alerts";
        if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel(channelId) == null)
            nm.createNotificationChannel(new NotificationChannel(channelId,
                    "هشدارهای قدم‌شمار", NotificationManager.IMPORTANCE_DEFAULT));
        Intent open = new Intent(this, MainActivity.class);
        PendingIntent pi = PendingIntent.getActivity(this, 2, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        PendingIntent cont = PendingIntent.getService(this, 21,
                new Intent(this, StepService.class)
                        .setAction(ACTION_GOAL_CONTINUE),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        PendingIntent rest = PendingIntent.getService(this, 22,
                new Intent(this, StepService.class)
                        .setAction(ACTION_GOAL_REST),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, channelId)
                : new Notification.Builder(this);
        String text = Fa.num(todaySteps) + " قدم از هدف " + Fa.num(goal)
                + " قدمی رد شدی — می‌خوای ادامه بدی؟ "
                + "اگر جواب ندهی شمارش ادامه دارد.";
        nm.notify(2, b.setContentTitle("🎉 از هدف رد شدی!")
                .setContentText(text)
                .setStyle(new Notification.BigTextStyle().bigText(text))
                .setSmallIcon(android.R.drawable.ic_menu_compass)
                .setContentIntent(pi).setAutoCancel(true)
                .addAction(new Notification.Action.Builder(null,
                        "👟 ادامه می‌دم", cont).build())
                .addAction(new Notification.Action.Builder(null,
                        "😌 استراحت", rest).build())
                .build());
    }

    /** Applause for a broken record (v0.1.58): generated clap sound
     *  bundled in assets (no copyrighted audio), plus a short
     *  vibration pattern. Toggleable in settings; never blocks or
     *  crashes counting. */
    private void playApplause() {
        if (!prefs().getBoolean(PREF_APPLAUSE, true)) return;
        try {
            android.os.Vibrator vib = (android.os.Vibrator)
                    getSystemService(VIBRATOR_SERVICE);
            if (vib != null) {
                long[] pattern = {0, 120, 80, 120, 80, 200};
                if (Build.VERSION.SDK_INT >= 26)
                    vib.vibrate(android.os.VibrationEffect
                            .createWaveform(pattern, -1));
                else vib.vibrate(pattern, -1);
            }
        } catch (Throwable ignored) {}
        try {
            android.content.res.AssetFileDescriptor afd =
                    getAssets().openFd("applause.wav");
            android.media.MediaPlayer mp = new android.media.MediaPlayer();
            mp.setDataSource(afd.getFileDescriptor(),
                    afd.getStartOffset(), afd.getLength());
            mp.setOnCompletionListener(p -> {
                try { p.release(); } catch (Throwable ignored) {}
            });
            mp.setOnErrorListener((p, what, extra) -> {
                try { p.release(); } catch (Throwable ignored) {}
                return true;
            });
            mp.prepare();
            mp.start();
            afd.close();
        } catch (Throwable ignored) { /* sound is decoration */ }
    }

    private Notification buildNotification() {
        String channelId = "steps";
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (nm != null && nm.getNotificationChannel(channelId) == null)
                nm.createNotificationChannel(new NotificationChannel(channelId,
                        "قدم‌شمار", prefs().getBoolean("notif_quiet", false)
                                ? NotificationManager.IMPORTANCE_MIN
                                : NotificationManager.IMPORTANCE_LOW));
        }
        Intent open = new Intent(this, MainActivity.class);
        PendingIntent pi = PendingIntent.getActivity(this, 0, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Intent pause = new Intent(this, StepService.class).setAction(ACTION_PAUSE);
        PendingIntent pausePi = PendingIntent.getService(this, 1, pause,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, channelId)
                : new Notification.Builder(this);
        return b.setContentTitle("قدم‌شمار")
                .setContentText(Features.notificationStatusFa(
                        countingStatus(this), todaySteps,
                        Diagnostics.minutesSince(idleSinceMs(this),
                                System.currentTimeMillis())))
                .setSmallIcon(android.R.drawable.ic_menu_compass)
                .setContentIntent(pi)
                .setOngoing(true)
                .addAction(android.R.drawable.ic_media_pause, "توقف", pausePi)
                .build();
    }
}
