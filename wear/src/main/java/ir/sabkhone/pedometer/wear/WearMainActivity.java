package ir.sabkhone.pedometer.wear;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.TextView;

import java.time.LocalDate;
import java.util.ArrayDeque;
import java.util.Deque;

/** Experimental Wear OS companion: counts with the watch step sensor,
 *  shows today steps, goal ring and activity icon. Phone sync is
 *  design-only for now (see wear/README-fa.md) — no Play services
 *  Data Layer library in the manual build, and no watch to test on. */
public class WearMainActivity extends Activity implements SensorEventListener {
    private SharedPreferences prefs;
    private SensorManager sm;
    private RingView ring;
    private TextView label;
    private final Deque<Long> stepTimes = new ArrayDeque<>();

    private long today() { return LocalDate.now().toEpochDay(); }

    private int stepsToday() {
        return prefs.getLong("day", -1) == today()
                ? prefs.getInt("steps", 0) : 0;
    }

    private int goal() { return prefs.getInt("goal", 8000); }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = getSharedPreferences("wear", MODE_PRIVATE);
        if (prefs.getLong("day", -1) != today())
            prefs.edit().putLong("day", today()).putInt("steps", 0)
                    .remove("baseline").apply();
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);
        ring = new RingView(this);
        root.addView(ring, new FrameLayout.LayoutParams(-1, -1));
        label = new TextView(this);
        label.setGravity(Gravity.CENTER);
        label.setTextColor(Color.WHITE);
        root.addView(label, new FrameLayout.LayoutParams(-1, -1));
        root.setOnLongClickListener(v -> {
            int g = goal() >= 15000 ? 4000 : goal() + 1000;
            prefs.edit().putInt("goal", g).apply();
            refresh();
            return true;
        });
        setContentView(root);
        if (checkSelfPermission(android.Manifest.permission.ACTIVITY_RECOGNITION)
                != PackageManager.PERMISSION_GRANTED)
            requestPermissions(new String[]{
                    android.Manifest.permission.ACTIVITY_RECOGNITION}, 1);
        refresh();
    }

    @Override protected void onResume() {
        super.onResume();
        sm = (SensorManager) getSystemService(SENSOR_SERVICE);
        Sensor s = sm.getDefaultSensor(Sensor.TYPE_STEP_COUNTER);
        if (s == null) s = sm.getDefaultSensor(Sensor.TYPE_STEP_DETECTOR);
        if (s != null) sm.registerListener(this, s,
                SensorManager.SENSOR_DELAY_NORMAL);
        refresh();
    }

    @Override protected void onPause() {
        if (sm != null) sm.unregisterListener(this);
        super.onPause();
    }

    @Override public void onSensorChanged(SensorEvent e) {
        long now = System.currentTimeMillis();
        if (e.sensor.getType() == Sensor.TYPE_STEP_COUNTER) {
            float raw = e.values[0];
            float base = prefs.getFloat("baseline", -1f);
            if (base < 0 || raw < base) {
                prefs.edit().putFloat("baseline", raw).apply();
                return;
            }
            int delta = (int) (raw - base);
            if (delta > 0) {
                prefs.edit().putFloat("baseline", raw)
                        .putInt("steps", stepsToday() + delta)
                        .putLong("day", today()).apply();
                for (int i = 0; i < Math.min(delta, 200); i++)
                    stepTimes.addLast(now);
            }
        } else { // step detector: one event = one step
            prefs.edit().putInt("steps", stepsToday() + 1)
                    .putLong("day", today()).apply();
            stepTimes.addLast(now);
        }
        while (!stepTimes.isEmpty() && now - stepTimes.peekFirst() > 60000)
            stepTimes.pollFirst();
        refresh();
    }

    @Override public void onAccuracyChanged(Sensor s, int a) {}

    private String activityIcon() {
        long now = System.currentTimeMillis();
        while (!stepTimes.isEmpty() && now - stepTimes.peekFirst() > 60000)
            stepTimes.pollFirst();
        int cadence = stepTimes.size();
        if (cadence >= 140) return "🏃 دویدن";
        if (cadence >= 115) return "🚶‍♂️💨 پیاده‌روی سریع";
        if (cadence >= 20) return "🚶 پیاده‌روی";
        return "✅ آماده شمارش";
    }

    private void refresh() {
        int steps = stepsToday(), g = goal();
        label.setText(activityIcon() + "\n" + fa(steps) + " قدم\n"
                + "هدف " + fa(g) + "\n🧪 آزمایشی");
        label.setTextSize(16);
        ring.fraction = g > 0 ? Math.min(1f, steps / (float) g) : 0f;
        ring.invalidate();
    }

    static String fa(long n) {
        String s = String.valueOf(n), out = "";
        String digits = "۰۱۲۳۴۵۶۷۸۹";
        for (int i = 0; i < s.length(); i++) {
            if (i > 0 && (s.length() - i) % 3 == 0) out += "٬";
            out += digits.charAt(s.charAt(i) - '0');
        }
        return out;
    }

    static class RingView extends View {
        float fraction;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        RingView(Context c) { super(c); }
        @Override protected void onDraw(Canvas cv) {
            float pad = Math.min(getWidth(), getHeight()) * 0.06f;
            RectF r = new RectF(pad, pad, getWidth() - pad, getHeight() - pad);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeWidth(pad * 0.9f);
            paint.setColor(Color.DKGRAY);
            cv.drawArc(r, 0, 360, false, paint);
            paint.setColor(Color.rgb(46, 204, 113));
            cv.drawArc(r, -90, 360 * fraction, false, paint);
        }
    }
}
