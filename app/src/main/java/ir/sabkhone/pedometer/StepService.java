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
import android.os.IBinder;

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
            prefs().edit().putBoolean("running", true).apply();
        }
        return START_STICKY;
    }

    private void stopCounting() {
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
            todaySteps = Db.get(this).addSteps(currentDay, delta);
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
        int[] ids = wm.getAppWidgetIds(new ComponentName(this, PedometerWidget.class));
        for (int id : ids) PedometerWidget.updateOne(this, wm, id);
    }

    private Notification buildNotification() {
        String channelId = "steps";
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (nm != null && nm.getNotificationChannel(channelId) == null)
                nm.createNotificationChannel(new NotificationChannel(channelId,
                        "قدم‌شمار", NotificationManager.IMPORTANCE_LOW));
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
