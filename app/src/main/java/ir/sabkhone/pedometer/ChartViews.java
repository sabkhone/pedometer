package ir.sabkhone.pedometer;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.SweepGradient;
import android.graphics.Typeface;
import android.view.View;

import java.util.List;

/** Theme-driven palette shared by the custom views. */
final class Palette {
    static int CREAM = Color.parseColor("#FFF7F0");
    static int PLUM = Color.parseColor("#4A2C3A");
    static int MUTED = Color.parseColor("#9A7B8C");
    static int CORAL = Color.parseColor("#FF7A93");
    static int PEACH = Color.parseColor("#FFB26B");
    static int MINT = Color.parseColor("#2FBFA5");
    static int MINT_SOFT = Color.parseColor("#DFF6F0");
    static int PINK_SOFT = Color.parseColor("#FFE3E8");
    static int CARD = Color.WHITE;
    private Palette() {}
    static void apply(Themes.Theme t) {
        CREAM = t.bg; PLUM = t.text; MUTED = t.muted; CORAL = t.primary;
        PEACH = t.secondary; MINT = t.accent; MINT_SOFT = t.softAccent;
        PINK_SOFT = t.softPrimary; CARD = t.card;
    }
    static int lighten(int color, float f) {
        int r = Math.min(255, (int) (Color.red(color) * f) + 14);
        int g = Math.min(255, (int) (Color.green(color) * f) + 14);
        int b = Math.min(255, (int) (Color.blue(color) * f) + 14);
        return Color.rgb(r, g, b);
    }
}

/** Circular progress ring for today's steps vs goal, pastel gradient. */
class RingView extends View {
    /** Distinct second-lap colour (gold), same on home and widget. */
    static final int GOLD_LAP = Color.parseColor("#F2A900");
    long steps = 0;
    long goal = 10000;
    Typeface font;
    private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);

    RingView(Context c) { super(c); }

    @Override protected void onMeasure(int w, int h) {
        int size = Math.min(MeasureSpec.getSize(w), dp(280));
        setMeasuredDimension(size, size);
    }

    private int dp(int v) { return (int) (v * getResources().getDisplayMetrics().density); }

    @Override protected void onDraw(Canvas canvas) {
        float cx = getWidth() / 2f, cy = getHeight() / 2f;
        float r = Math.min(cx, cy) - dp(18);
        RectF rect = new RectF(cx - r, cy - r, cx + r, cy + r);

        // soft inner disc
        fill.setColor(Palette.CARD);
        canvas.drawCircle(cx, cy, r - dp(10), fill);

        ring.setStyle(Paint.Style.STROKE);
        ring.setStrokeCap(Paint.Cap.ROUND);
        ring.setStrokeWidth(dp(17));
        ring.setShader(null);
        ring.setColor(Palette.PINK_SOFT);
        canvas.drawArc(rect, 0, 360, false, ring);

        // v0.1.62: past the goal a second lap in gold runs over the
        // completed theme lap (150% = full lap + half gold lap);
        // further laps alternate colours so progress stays visible.
        int g = (int) Math.max(1, goal);
        float frac = (float) Features.ringLapFraction(steps, g);
        boolean goldLap = Features.ringLapIsGold(steps, g);
        if (Features.ringBaseLaps(steps, g) > 0) {
            // completed lap beneath, full circle in the other colour
            if (goldLap) {
                ring.setShader(new SweepGradient(cx, cy,
                        new int[]{Palette.CORAL, Palette.PEACH, Palette.MINT, Palette.CORAL},
                        new float[]{0f, 0.4f, 0.8f, 1f}));
            } else {
                ring.setColor(GOLD_LAP);
            }
            canvas.drawArc(rect, 0, 360, false, ring);
            ring.setShader(null);
        }
        if (frac > 0) {
            if (goldLap) {
                ring.setColor(GOLD_LAP);
            } else {
                ring.setShader(new SweepGradient(cx, cy,
                        new int[]{Palette.CORAL, Palette.PEACH, Palette.MINT, Palette.CORAL},
                        new float[]{0f, 0.4f, 0.8f, 1f}));
            }
            canvas.save();
            canvas.rotate(-90, cx, cy);
            canvas.drawArc(rect, 0, 360 * frac, false, ring);
            canvas.restore();
            ring.setShader(null);
        }

        text.setTypeface(font);
        text.setTextAlign(Paint.Align.CENTER);
        text.setColor(Palette.MUTED);
        text.setTextSize(dp(13));
        canvas.drawText("هدف: " + Fa.num(goal) + " قدم 🎯", cx, cy - dp(40), text);
        text.setColor(Palette.PLUM);
        text.setTextSize(dp(46));
        canvas.drawText(Fa.num(steps), cx, cy + dp(8), text);
        text.setTextSize(dp(16));
        text.setColor(Palette.MUTED);
        canvas.drawText("قدم امروز 👟", cx, cy + dp(38), text);
        if (steps >= g) {
            text.setTextSize(dp(14));
            text.setColor(Palette.MINT);
            canvas.drawText(steps > g
                    ? "آفرین! از هدف رد شدی 🎉 "
                            + Fa.num(Features.goalPercentRaw(steps, g)) + "٪"
                    : "آفرین! به هدف رسیدی 🎉", cx, cy + dp(62), text);
        }
    }
}

/** Simple rounded bar chart, pastel bars, today highlighted mint. */
class BarChartView extends View {
    List<Long> values;
    List<String> labels;
    java.util.List<Double> heartRate; // optional bpm overlay line, same length
    Typeface font;
    private final Paint bar = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);

    BarChartView(Context c) { super(c); }

    private int dp(int v) { return (int) (v * getResources().getDisplayMetrics().density); }

    @Override protected void onMeasure(int w, int h) {
        setMeasuredDimension(MeasureSpec.getSize(w), dp(210));
    }

    @Override protected void onDraw(Canvas canvas) {
        if (values == null || values.isEmpty()) return;
        long max = 1;
        for (long v : values) max = Math.max(max, v);
        int n = values.size();
        float slot = (float) getWidth() / n;
        float barW = Math.min(slot * 0.55f, dp(34));
        float base = getHeight() - dp(28);
        float top = dp(26);
        text.setTypeface(font);
        text.setTextAlign(Paint.Align.CENTER);
        Paint grid = new Paint(Paint.ANTI_ALIAS_FLAG);
        grid.setColor(Palette.PINK_SOFT);
        grid.setStrokeWidth(1.5f);
        for (int g = 0; g <= 3; g++) {
            float gy = top + (base - top) * g / 3f;
            canvas.drawLine(0, gy, getWidth(), gy, grid);
        }
        for (int i = 0; i < n; i++) {
            // RTL: first (oldest) on the right
            float cx = getWidth() - slot * (i + 0.5f);
            float h = (base - top) * values.get(i) / (float) max;
            boolean isToday = i == n - 1;
            float barTop = base - Math.max(h, dp(4));
            bar.setShader(new LinearGradient(0, barTop, 0, base,
                    isToday ? Palette.MINT : Palette.CORAL,
                    Palette.lighten(isToday ? Palette.MINT : Palette.CORAL, 1.25f),
                    Shader.TileMode.CLAMP));
            RectF r = new RectF(cx - barW / 2, barTop, cx + barW / 2, base);
            canvas.drawRoundRect(r, dp(9), dp(9), bar);
            bar.setShader(null);
            text.setColor(Palette.PLUM);
            text.setTextSize(dp(11));
            if (n <= 14 || i % 5 == 0 || isToday)
                canvas.drawText(Fa.num(values.get(i)), cx, barTop - dp(5), text);
            text.setColor(Palette.MUTED);
            if (labels != null && i < labels.size() && (n <= 14 || i % 5 == 0 || isToday))
                canvas.drawText(labels.get(i), cx, getHeight() - dp(8), text);
        }
        // heart-rate overlay line (scaled 40..180 bpm to chart height)
        if (heartRate != null && heartRate.size() == n) {
            Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
            line.setStyle(Paint.Style.STROKE);
            line.setStrokeWidth(dp(3));
            line.setStrokeCap(Paint.Cap.ROUND);
            line.setColor(Color.parseColor("#E53935"));
            Path path = new Path();
            boolean started = false;
            for (int i = 0; i < n; i++) {
                double bpm = heartRate.get(i);
                if (bpm <= 0) { started = false; continue; }
                float cx = getWidth() - slot * (i + 0.5f);
                float frac = (float) Math.max(0, Math.min(1, (bpm - 40) / 140.0));
                float y = base - frac * (base - top);
                if (!started) { path.moveTo(cx, y); started = true; }
                else path.lineTo(cx, y);
                Paint dot = new Paint(Paint.ANTI_ALIAS_FLAG);
                dot.setColor(Color.parseColor("#E53935"));
                canvas.drawCircle(cx, y, dp(4), dot);
            }
            canvas.drawPath(path, line);
        }
    }
}
