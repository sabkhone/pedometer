package ir.sabkhone.pedometer;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

/** Periodic idle check (v0.1.28): while counting is idle-paused, an
 *  inexact wake-up alarm fires about every 15 minutes. Unlike the
 *  sensor listener it survives process death, so on OEMs where the
 *  idle-paused listener never wakes again (owner's Jupiter M25,
 *  2026-12-28: 20 steps walked, nothing resumed) steps are still
 *  credited from the cumulative hardware counter, exactly once.
 *
 *  Process alive: hand over to StepService, whose live baseline does
 *  the crediting. Process dead: this receiver briefly registers the
 *  step counter itself, credits the delta from the persisted
 *  baseline, then tries to restart the service for live counting;
 *  if Android refuses the background start, the next check credits
 *  again — steps are delayed, never lost. No exact-alarm permission,
 *  no wakelock held between checks. */
public class IdleWakeReceiver extends BroadcastReceiver {
    static final long INTERVAL_MS = 15 * 60 * 1000L;
    private static final int REQUEST = 41;
    // counting watchdog (v0.1.40): ~3-minute alarm while counting is
    // enabled (counting or idle-paused). Owner Jupiter lost 29 steps
    // after 10 idle minutes despite the detector witness — listener
    // or service dies silently screen-off. Each tick pokes/restarts
    // the service, which re-registers listeners and logs a heartbeat.
    static final String ACTION_WATCHDOG =
            "ir.sabkhone.pedometer.WATCHDOG";
    private static final int WATCHDOG_REQUEST = 42;

    private static PendingIntent pending(Context ctx) {
        Intent i = new Intent(ctx, IdleWakeReceiver.class);
        return PendingIntent.getBroadcast(ctx, REQUEST, i,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    /** Schedule the next check; called at idle pause and after each
     *  check that leaves counting idle-paused. */
    public static void schedule(Context ctx) {
        try {
            AlarmManager am = (AlarmManager)
                    ctx.getSystemService(Context.ALARM_SERVICE);
            if (am == null) return;
            long at = SystemClock.elapsedRealtime() + INTERVAL_MS;
            // inexact but allowed in doze; quota-friendly at 15 min
            am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP,
                    at, pending(ctx));
        } catch (Throwable ignored) { /* listener/trigger nets remain */ }
    }

    private static PendingIntent watchdogPending(Context ctx) {
        Intent i = new Intent(ctx, IdleWakeReceiver.class)
                .setAction(ACTION_WATCHDOG);
        return PendingIntent.getBroadcast(ctx, WATCHDOG_REQUEST, i,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    /** Arm the next watchdog tick; called when counting starts, on
     *  idle entry, and after every tick that leaves counting enabled. */
    public static void scheduleWatchdog(Context ctx) {
        try {
            AlarmManager am = (AlarmManager)
                    ctx.getSystemService(Context.ALARM_SERVICE);
            if (am == null) return;
            am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP,
                    SystemClock.elapsedRealtime()
                            + Features.WATCHDOG_INTERVAL_MS,
                    watchdogPending(ctx));
        } catch (Throwable ignored) { /* listeners remain the first net */ }
    }

    public static void cancelWatchdog(Context ctx) {
        try {
            AlarmManager am = (AlarmManager)
                    ctx.getSystemService(Context.ALARM_SERVICE);
            if (am != null) am.cancel(watchdogPending(ctx));
        } catch (Throwable ignored) {}
    }

    public static void cancel(Context ctx) {
        try {
            AlarmManager am = (AlarmManager)
                    ctx.getSystemService(Context.ALARM_SERVICE);
            if (am != null) am.cancel(pending(ctx));
        } catch (Throwable ignored) {}
    }

    @Override public void onReceive(Context ctx, Intent intent) {
        if (intent != null && ACTION_WATCHDOG.equals(intent.getAction())) {
            onWatchdog(ctx);
            return;
        }
        SharedPreferences prefs =
                ctx.getSharedPreferences("pedometer", Context.MODE_PRIVATE);
        boolean manual = prefs.getBoolean(StepService.PREF_MANUAL_PAUSE, false);
        boolean saver = prefs.getBoolean(StepService.PREF_PAUSED_BY_SAVER, false);
        boolean idle = prefs.getBoolean(StepService.PREF_PAUSED_BY_IDLE, false);
        boolean aliveIdle = StepService.idlePaused;
        boolean hasStep = StepService.hasStepSensor(ctx);
        int action = Features.idleWakeAction(manual, saver, idle, aliveIdle,
                StepService.running, hasStep);
        if (action == Features.IDLE_WAKE_NONE) return; // deliberate stop
        Diagnostics.log(ctx, "بررسی دوره‌ای توقف موقت انجام شد");
        if (action == Features.IDLE_WAKE_RESUME_SERVICE) {
            if (!startService(ctx))
                schedule(ctx); // refused: next check tries again
            return;
        }
        creditFromCounter(ctx);
    }

    /** Watchdog tick: deliberate stops disarm; a live service gets
     *  poked to re-register its listeners; a dead one is restarted
     *  with baseline recovery so steps meanwhile credit once. The
     *  next tick is always armed while counting stays enabled, even
     *  if Android refuses this start — delayed, never abandoned. */
    private void onWatchdog(Context ctx) {
        SharedPreferences prefs =
                ctx.getSharedPreferences("pedometer", Context.MODE_PRIVATE);
        boolean manual = prefs.getBoolean(StepService.PREF_MANUAL_PAUSE, false);
        boolean saver = prefs.getBoolean(StepService.PREF_PAUSED_BY_SAVER, false);
        boolean enabled = prefs.getBoolean("running", false)
                || prefs.getBoolean(StepService.PREF_PAUSED_BY_IDLE, false);
        boolean alive = StepService.running || StepService.idlePaused;
        int action = Features.watchdogAction(manual, saver, enabled, alive);
        if (action == Features.WATCHDOG_NONE) return; // deliberate stop
        scheduleWatchdog(ctx);
        try {
            Intent i = new Intent(ctx, StepService.class)
                    .setAction(StepService.ACTION_WATCHDOG);
            if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i);
            else ctx.startService(i);
        } catch (Throwable t) {
            Diagnostics.log(ctx, "نگهبان شمارش نتوانست سرویس را بیدار کند؛"
                    + " سه دقیقه دیگر دوباره تلاش می‌کند");
        }
    }

    /** Start the counting service to resume from idle; false when
     *  Android refuses a background foreground-service start. */
    private boolean startService(Context ctx) {
        try {
            Intent i = new Intent(ctx, StepService.class)
                    .setAction(StepService.ACTION_IDLE_WAKE)
                    .putExtra(StepService.EXTRA_WAKE_REASON,
                            StepService.WAKE_PERIODIC);
            if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i);
            else ctx.startService(i);
            return true;
        } catch (Throwable t) {
            Diagnostics.log(ctx, "بررسی دوره‌ای نتوانست شمارش را زنده کند؛"
                    + " قدم‌ها با بررسی بعدی شمرده می‌شوند");
            return false;
        }
    }

    /** Process dead: read the cumulative counter once and credit the
     *  delta since the persisted idle baseline, exactly once (the new
     *  baseline is persisted atomically with the steps). */
    private void creditFromCounter(final Context ctx) {
        final PendingResult result = goAsync();
        final SensorManager sm = (SensorManager)
                ctx.getSystemService(Context.SENSOR_SERVICE);
        Sensor step = sm == null ? null
                : sm.getDefaultSensor(Sensor.TYPE_STEP_COUNTER);
        if (step == null) { schedule(ctx); result.finish(); return; }
        final boolean[] done = {false};
        final Handler handler = new Handler(Looper.getMainLooper());
        final SensorEventListener listener = new SensorEventListener() {
            @Override public void onSensorChanged(SensorEvent e) {
                if (done[0]) return;
                done[0] = true;
                handler.removeCallbacksAndMessages(null);
                try { sm.unregisterListener(this); } catch (Throwable ignored) {}
                long credited = 0;
                try {
                    long today = Stats.todayEpochDay();
                    float[] st = Db.get(ctx).counterState();
                    SharedPreferences prefs = ctx.getSharedPreferences(
                            "pedometer", Context.MODE_PRIVATE);
                    float baseline = st[0];
                    long baselineDay = (long) st[1];
                    boolean recover = st[2] == 1;
                    if (baseline < 0
                            && prefs.getLong("idle_pause_day", -1) == today) {
                        // fallback: raw value persisted at idle pause
                        baseline = prefs.getFloat("idle_pause_raw", -1);
                        baselineDay = today;
                        recover = baseline >= 0;
                    }
                    CounterSession session = new CounterSession();
                    session.begin(today, baseline, baselineDay, recover);
                    long delta = session.onValue(today, e.values[0]);
                    if (delta > 0) {
                        long total = Db.get(ctx).addStepsWithBaseline(
                                today, delta, session.baseline());
                        credited = delta;
                        StepService.todaySteps = total;
                        StepService.todayStepsDay = today;
                        Diagnostics.log(ctx, "بررسی دوره‌ای شمارش را ادامه داد: "
                                + delta + " قدم مدت توقف موقت شمرده شد"
                                + " — قدم امروز: " + total);
                    } else {
                        // zero credited: state it, claim no resume
                        Diagnostics.log(ctx, Diagnostics.resumeLogFa(
                                Diagnostics.RESUME_PERIODIC, 0, true, -1));
                        if (session.baseline() >= 0) {
                        // re-baseline (first reading / reboot): keep the
                        // recovery armed for the next check
                            Db.get(ctx).saveCounterState(session.baseline(),
                                    today, true);
                        }
                    }
                    PedometerWidget.refreshAll(ctx);
                    PedometerWidgetLarge.refreshAll(ctx);
                } catch (Throwable ignored) { /* next check retries */ }
                if (credited > 0 && startService(ctx)) {
                    // service resumes live counting and cancels the alarm
                } else {
                    schedule(ctx); // still idle-paused: check again later
                }
                result.finish();
            }
            @Override public void onAccuracyChanged(Sensor s, int a) {}
        };
        boolean ok = false;
        try {
            ok = sm.registerListener(listener, step,
                    SensorManager.SENSOR_DELAY_NORMAL, 0);
        } catch (Throwable ignored) {}
        if (!ok) {
            Diagnostics.log(ctx, "بررسی دوره‌ای: سنسور پاسخ نداد");
            schedule(ctx);
            result.finish();
            return;
        }
        handler.postDelayed(() -> {
            if (done[0]) return;
            done[0] = true;
            try { sm.unregisterListener(listener); } catch (Throwable ignored) {}
            Diagnostics.log(ctx, "بررسی دوره‌ای: خوانش سنسور نرسید");
            schedule(ctx);
            result.finish();
        }, 10000);
    }
}
