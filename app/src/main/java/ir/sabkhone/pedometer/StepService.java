package ir.sabkhone.pedometer;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.appwidget.AppWidgetManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;

/** Foreground step-counting service.
 *  Uses TYPE_STEP_COUNTER when the phone has it; otherwise falls back to
 *  accelerometer step detection (Jupiter N25 has no step sensor).
 *  Mode is exposed so the UI can say honestly which one is active. */
public class StepService extends Service implements SensorEventListener {
    public static final String ACTION_START = "ir.sabkhone.pedometer.START";
    public static final String ACTION_PAUSE = "ir.sabkhone.pedometer.PAUSE";
    public static final String ACTION_SENSITIVITY = "ir.sabkhone.pedometer.SENSITIVITY";
    public static final String EXTRA_LEVEL = "level";
    private static final String PREF_SENSITIVITY = "sensitivity";
    public static volatile boolean running = false;
    public static volatile boolean usingStepSensor = false;
    public static volatile long todaySteps = 0;

    private SensorManager sm;
    private Sensor sensor;
    private final StepDetector detector = new StepDetector();
    private float lastCounter = -1;
    private long currentDay = -1;
    private long lastStepAtMs = 0;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private Runnable autoPauseCheck;

    public static int savedGoal(Context ctx) {
        return Features.clampGoal(ctx.getSharedPreferences("pedometer", MODE_PRIVATE)
                .getInt("goal", Features.DEFAULT_GOAL));
    }

    /** Saved sensitivity level (1..10), default high (زیاد). */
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
        sm = (SensorManager) getSystemService(SENSOR_SERVICE);
        Sensor step = sm.getDefaultSensor(Sensor.TYPE_STEP_COUNTER);
        usingStepSensor = step != null;
        sensor = usingStepSensor ? step : sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
        detector.setSensitivity(savedSensitivity(this));
        currentDay = Stats.todayEpochDay();
        todaySteps = Db.get(this).stepsOn(currentDay);
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent == null ? ACTION_START : intent.getAction();
        if (ACTION_SENSITIVITY.equals(action)) {
            // live-apply while counting; also persisted by the settings UI
            detector.setSensitivity(intent.getIntExtra(EXTRA_LEVEL, savedSensitivity(this)));
            return START_STICKY;
        }
        if (ACTION_PAUSE.equals(action)) {
            stopCounting();
            stopSelf();
            return START_NOT_STICKY;
        }
        startForeground(1, buildNotification());
        if (!running && sensor != null) {
            detector.setSensitivity(savedSensitivity(this));
            detector.reset();
            lastCounter = -1;
            sm.registerListener(this, sensor, SensorManager.SENSOR_DELAY_GAME);
            running = true;
            lastStepAtMs = System.currentTimeMillis();
            prefs().edit().putBoolean("running", true).apply();
            scheduleAutoPauseCheck();
        }
        return START_STICKY;
    }

    private void scheduleAutoPauseCheck() {
        if (autoPauseCheck != null) handler.removeCallbacks(autoPauseCheck);
        autoPauseCheck = () -> {
            if (!running) return;
            if (prefs().getBoolean("auto_pause", false)
                    && Features.autoPauseDue(lastStepAtMs, System.currentTimeMillis(), 5)) {
                notifySimple(3, "شمارش خودکار متوقف شد",
                        "۵ دقیقه قدمی ثبت نشد؛ برای ادامه دکمه شروع را بزن.");
                stopCounting();
                stopSelf();
                return;
            }
            handler.postDelayed(autoPauseCheck, 30000);
        };
        handler.postDelayed(autoPauseCheck, 30000);
    }

    private void stopCounting() {
        if (autoPauseCheck != null) handler.removeCallbacks(autoPauseCheck);
        if (sm != null) sm.unregisterListener(this);
        running = false;
        prefs().edit().putBoolean("running", false).apply();
        updateWidgets();
    }

    @Override public void onDestroy() {
        stopCounting();
        super.onDestroy();
    }

    @Override public void onSensorChanged(SensorEvent e) {
        long day = Stats.todayEpochDay();
        if (day != currentDay) { // midnight rollover
            currentDay = day;
            todaySteps = Db.get(this).stepsOn(day);
        }
        long delta = 0;
        if (usingStepSensor) {
            float v = e.values[0];
            if (lastCounter < 0) lastCounter = v;
            else if (v > lastCounter) { delta = Math.round(v - lastCounter); lastCounter = v; }
            else if (v < lastCounter) lastCounter = v; // reboot reset
        } else {
            long t = e.timestamp / 1_000_000L;
            if (detector.onSample(t, e.values[0], e.values[1], e.values[2])) delta = 1;
        }
        if (delta > 0) {
            long before = todaySteps;
            todaySteps = Db.get(this).addSteps(currentDay, delta);
            lastStepAtMs = System.currentTimeMillis();
            prefs().edit().putLong("last_step_at", lastStepAtMs).apply();
            int goal = savedGoal(this);
            if (Features.crossedGoal(before, todaySteps, goal)
                    && prefs().getBoolean("goal_notif", true)
                    && prefs().getLong("goal_notified_day", -1) != currentDay) {
                prefs().edit().putLong("goal_notified_day", currentDay).apply();
                notifySimple(2, "🎉 به هدف امروز رسیدی!",
                        Fa.num(todaySteps) + " قدم — آفرین، ادامه بده!");
                int streak = Features.currentStreak(
                        Db.get(this).allDays(), currentDay, goal);
                if (Features.streakMilestone(streak))
                    notifySimple(6, "🔥 زنجیره " + Fa.num(streak) + " روزه!",
                            Fa.num(streak) + " روز پشت سر هم به هدفت رسیدی.");
            }
            if (prefs().getBoolean("record_notif", true)
                    && prefs().getLong("record_notified_day", -1) != currentDay) {
                java.util.Map<Long, Long> all = Db.get(this).allDays();
                long prevBest = 0;
                for (java.util.Map.Entry<Long, Long> en : all.entrySet())
                    if (en.getKey() != currentDay) prevBest = Math.max(prevBest, en.getValue());
                if (Features.isNewRecord(todaySteps, prevBest)) {
                    prefs().edit().putLong("record_notified_day", currentDay).apply();
                    notifySimple(7, "🏆 رکورد روزانه جدید!",
                            "امروز " + Fa.num(todaySteps) + " قدم — بهترین روزت تا حالا!");
                }
            }
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (nm != null) nm.notify(1, buildNotification());
            if (todaySteps % 10 == 0) updateWidgets();
        }
    }

    @Override public void onAccuracyChanged(Sensor s, int accuracy) {}

    @Override public IBinder onBind(Intent intent) { return null; }

    private SharedPreferences prefs() {
        return getSharedPreferences("pedometer", MODE_PRIVATE);
    }

    private void updateWidgets() {
        AppWidgetManager wm = AppWidgetManager.getInstance(this);
        PedometerWidget.refreshAll(this);
        PedometerWidgetLarge.refreshAll(this);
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
                .setContentText("امروز: " + Fa.num(todaySteps) + " قدم")
                .setSmallIcon(android.R.drawable.ic_menu_compass)
                .setContentIntent(pi)
                .setOngoing(true)
                .addAction(android.R.drawable.ic_media_pause, "توقف", pausePi)
                .build();
    }
}
