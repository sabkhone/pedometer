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

/** Realistic-style walking athlete silhouette (code-drawn, natural
 *  proportions and shading; not a photo). Mood: 0 standing/resting,
 *  1 walking, 2 celebrating (arms raised). Footprints trail behind. */
class MascotView extends View {
    int mood = 1;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

    MascotView(Context c) { super(c); }

    @Override protected void onMeasure(int w, int h) {
        int size = Math.min(MeasureSpec.getSize(w), dp(132));
        if (size <= 0) size = dp(132);
        setMeasuredDimension(size, size);
    }

    private int dp(int v) { return (int) (v * getResources().getDisplayMetrics().density); }

    private void limb(float x1, float y1, float x2, float y2, float width, int color) {
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeWidth(width);
        p.setColor(color);
        // soft shadow pass for depth
        p.setAlpha(60);
        getCanvas().drawLine(x1 + width * 0.18f, y1 + width * 0.18f,
                x2 + width * 0.18f, y2 + width * 0.18f, p);
        p.setAlpha(255);
        getCanvas().drawLine(x1, y1, x2, y2, p);
    }
    private Canvas cv;
    private Canvas getCanvas() { return cv; }

    @Override protected void onDraw(Canvas canvas) {
        cv = canvas;
        float w = getWidth(), h = getHeight();
        float cx = w * 0.56f, ground = h * 0.94f;
        float u = Math.min(w, h) / 100f;
        int ink = Palette.PLUM;
        int inkSoft = Palette.lighten(ink, 1.35f);

        // ground + shadow
        p.setStyle(Paint.Style.FILL);
        p.setColor(Palette.PINK_SOFT);
        canvas.drawOval(new RectF(cx - 34 * u, ground - 5 * u, cx + 34 * u, ground + 3 * u), p);
        // footprints trailing behind (realistic sole ovals)
        p.setColor(Palette.MUTED);
        p.setAlpha(120);
        for (int i = 0; i < 3; i++) {
            float fx = cx - (30 + i * 15) * u, fy = ground - (i % 2) * 3 * u;
            canvas.save();
            canvas.rotate(-12, fx, fy);
            canvas.drawOval(new RectF(fx - 5 * u, fy - 2.4f * u, fx + 5 * u, fy + 2.4f * u), p);
            canvas.restore();
        }
        p.setAlpha(255);

        // realistic proportions: head ~1/7.5 of height, legs ~half
        float hipY = ground - 46 * u, shoulderY = ground - 74 * u;
        float headCy = ground - 86 * u;
        float lean = mood == 0 ? 0 : 4 * u;
        float hipX = cx, shX = cx + lean, headX = cx + lean + 2 * u;

        // far arm + far leg (lighter = depth)
        if (mood == 2) {
            limb(shX, shoulderY + 3 * u, shX - 20 * u, shoulderY - 16 * u, 6.5f * u, inkSoft);
        } else if (mood == 1) {
            limb(shX, shoulderY + 3 * u, shX - 13 * u, shoulderY + 22 * u, 6.5f * u, inkSoft);
        } else {
            limb(shX, shoulderY + 3 * u, shX - 8 * u, shoulderY + 24 * u, 6.5f * u, inkSoft);
        }
        if (mood == 0) {
            limb(hipX, hipY, hipX - 7 * u, ground - 24 * u, 8 * u, inkSoft);
            limb(hipX - 7 * u, ground - 24 * u, hipX - 8 * u, ground - 2 * u, 6.5f * u, inkSoft);
        } else {
            limb(hipX, hipY, hipX - 17 * u, ground - 26 * u, 8 * u, inkSoft);
            limb(hipX - 17 * u, ground - 26 * u, hipX - 13 * u, ground - 3 * u, 6.5f * u, inkSoft);
        }

        // torso (tapered, shaded)
        Path torso = new Path();
        torso.moveTo(shX - 8 * u, shoulderY);
        torso.lineTo(shX + 8 * u, shoulderY + 2 * u);
        torso.lineTo(hipX + 6 * u, hipY + 4 * u);
        torso.lineTo(hipX - 6 * u, hipY + 4 * u);
        torso.close();
        p.setStyle(Paint.Style.FILL);
        p.setShader(new LinearGradient(shX - 8 * u, 0, shX + 8 * u, 0,
                Palette.CORAL, Palette.lighten(Palette.CORAL, 1.25f), Shader.TileMode.CLAMP));
        canvas.drawPath(torso, p);
        p.setShader(null);

        // near leg (mid-stride when walking)
        if (mood == 0) {
            limb(hipX, hipY, hipX + 7 * u, ground - 24 * u, 8.5f * u, ink);
            limb(hipX + 7 * u, ground - 24 * u, hipX + 8 * u, ground - 2 * u, 7 * u, ink);
        } else {
            limb(hipX, hipY, hipX + 15 * u, ground - 25 * u, 8.5f * u, ink);
            limb(hipX + 15 * u, ground - 25 * u, hipX + 24 * u, ground - 2 * u, 7 * u, ink);
        }
        // shoes
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeWidth(5.5f * u);
        p.setColor(Palette.MINT);
        if (mood == 0) {
            canvas.drawLine(hipX + 5 * u, ground - 2 * u, hipX + 16 * u, ground - 2 * u, p);
            canvas.drawLine(hipX - 11 * u, ground - 2 * u, hipX, ground - 2 * u, p);
        } else {
            canvas.drawLine(hipX + 21 * u, ground - 2 * u, hipX + 33 * u, ground - 2 * u, p);
            canvas.drawLine(hipX - 16 * u, ground - 3 * u, hipX - 5 * u, ground - 3 * u, p);
        }
        // near arm
        if (mood == 2) {
            limb(shX, shoulderY + 3 * u, shX + 21 * u, shoulderY - 15 * u, 7 * u, ink);
        } else if (mood == 1) {
            limb(shX, shoulderY + 3 * u, shX + 16 * u, shoulderY + 20 * u, 7 * u, ink);
        } else {
            limb(shX, shoulderY + 3 * u, shX + 9 * u, shoulderY + 24 * u, 7 * u, ink);
        }
        // neck + head with hair cap shading
        limb(shX + 1 * u, shoulderY, headX, headCy + 7 * u, 6 * u, ink);
        p.setStyle(Paint.Style.FILL);
        p.setShader(new LinearGradient(headX - 8 * u, headCy - 8 * u, headX + 8 * u, headCy + 8 * u,
                Palette.lighten(ink, 1.5f), ink, Shader.TileMode.CLAMP));
        canvas.drawCircle(headX, headCy, 8.5f * u, p);
        p.setShader(null);
        // cap brim
        p.setColor(Palette.CORAL);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(3.2f * u);
        canvas.drawLine(headX + 2 * u, headCy - 6 * u, headX + 15 * u, headCy - 4 * u, p);
        p.setStyle(Paint.Style.FILL);
    }
}

/** Circular progress ring for today's steps vs goal, pastel gradient. */
class RingView extends View {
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

        float frac = goal <= 0 ? 0 : Math.min(1f, (float) steps / goal);
        if (frac > 0) {
            ring.setShader(new SweepGradient(cx, cy,
                    new int[]{Palette.CORAL, Palette.PEACH, Palette.MINT, Palette.CORAL},
                    new float[]{0f, 0.4f, 0.8f, 1f}));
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
        if (frac >= 1f) {
            text.setTextSize(dp(14));
            text.setColor(Palette.MINT);
            canvas.drawText("آفرین! به هدف رسیدی 🎉", cx, cy + dp(62), text);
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
