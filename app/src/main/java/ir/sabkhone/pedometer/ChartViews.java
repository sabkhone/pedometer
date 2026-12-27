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

/** Cute pastel palette shared by the custom views («عروسک» look, 2026-12-27). */
final class Palette {
    static final int CREAM = Color.parseColor("#FFF7F0");
    static final int PLUM = Color.parseColor("#4A2C3A");
    static final int MUTED = Color.parseColor("#9A7B8C");
    static final int CORAL = Color.parseColor("#FF7A93");
    static final int PEACH = Color.parseColor("#FFB26B");
    static final int MINT = Color.parseColor("#2FBFA5");
    static final int MINT_SOFT = Color.parseColor("#DFF6F0");
    static final int PINK_SOFT = Color.parseColor("#FFE3E8");
    static final int LAVENDER = Color.parseColor("#B79CED");
    private Palette() {}
}

/** Little doll mascot drawn in code: round face, bow, rosy cheeks, mint
 *  dress and coral shoes. Mood: 0 sleepy, 1 cheerful, 2 celebrating. */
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

    @Override protected void onDraw(Canvas canvas) {
        float w = getWidth(), h = getHeight();
        float cx = w / 2f;
        float u = Math.min(w, h) / 100f; // unit

        // soft ground shadow
        p.setStyle(Paint.Style.FILL);
        p.setColor(Color.parseColor("#F6D9DF"));
        canvas.drawOval(new RectF(cx - 30 * u, h - 12 * u, cx + 30 * u, h - 3 * u), p);

        // shoes
        p.setColor(Palette.CORAL);
        canvas.drawOval(new RectF(cx - 24 * u, h - 16 * u, cx - 4 * u, h - 7 * u), p);
        canvas.drawOval(new RectF(cx + 4 * u, h - 16 * u, cx + 24 * u, h - 7 * u), p);

        // dress (rounded trapezoid)
        Path dress = new Path();
        dress.moveTo(cx - 13 * u, 52 * u);
        dress.lineTo(cx + 13 * u, 52 * u);
        dress.lineTo(cx + 27 * u, h - 14 * u);
        dress.quadTo(cx, h - 8 * u, cx - 27 * u, h - 14 * u);
        dress.close();
        p.setShader(new LinearGradient(0, 52 * u, 0, h,
                Palette.MINT, Color.parseColor("#7BD8C4"), Shader.TileMode.CLAMP));
        canvas.drawPath(dress, p);
        p.setShader(null);
        // dress dots
        p.setColor(Color.WHITE);
        canvas.drawCircle(cx - 10 * u, 68 * u, 2.4f * u, p);
        canvas.drawCircle(cx + 8 * u, 76 * u, 2.4f * u, p);
        canvas.drawCircle(cx - 2 * u, 84 * u, 2.4f * u, p);

        // arms (raised when celebrating)
        p.setColor(Color.parseColor("#FFDFC9"));
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeWidth(7 * u);
        if (mood == 2) {
            canvas.drawLine(cx - 14 * u, 56 * u, cx - 30 * u, 40 * u, p);
            canvas.drawLine(cx + 14 * u, 56 * u, cx + 30 * u, 40 * u, p);
        } else {
            canvas.drawLine(cx - 14 * u, 56 * u, cx - 27 * u, 68 * u, p);
            canvas.drawLine(cx + 14 * u, 56 * u, cx + 27 * u, 68 * u, p);
        }
        p.setStyle(Paint.Style.FILL);

        // hair bun + head
        p.setColor(Color.parseColor("#8A5A44"));
        canvas.drawCircle(cx, 14 * u, 10 * u, p);
        p.setColor(Color.parseColor("#FFDFC9"));
        canvas.drawCircle(cx, 36 * u, 21 * u, p);
        // hair fringe
        p.setColor(Color.parseColor("#8A5A44"));
        canvas.drawArc(new RectF(cx - 21 * u, 15 * u, cx + 21 * u, 46 * u),
                180, 180, true, p);

        // bow
        p.setColor(Palette.CORAL);
        Path bowL = new Path();
        bowL.moveTo(cx + 12 * u, 16 * u);
        bowL.lineTo(cx + 26 * u, 9 * u);
        bowL.lineTo(cx + 26 * u, 23 * u);
        bowL.close();
        Path bowR = new Path();
        bowR.moveTo(cx + 12 * u, 16 * u);
        bowR.lineTo(cx - 2 * u, 9 * u);
        bowR.lineTo(cx - 2 * u, 23 * u);
        bowR.close();
        canvas.drawPath(bowL, p);
        canvas.drawPath(bowR, p);
        p.setColor(Color.parseColor("#FF5C7A"));
        canvas.drawCircle(cx + 12 * u, 16 * u, 3.4f * u, p);

        // cheeks
        p.setColor(Color.parseColor("#FFB3C1"));
        canvas.drawOval(new RectF(cx - 17 * u, 40 * u, cx - 9 * u, 46 * u), p);
        canvas.drawOval(new RectF(cx + 9 * u, 40 * u, cx + 17 * u, 46 * u), p);

        // eyes + mouth by mood
        p.setColor(Palette.PLUM);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(2.2f * u);
        if (mood == 0) { // sleepy closed arcs
            canvas.drawArc(new RectF(cx - 12 * u, 33 * u, cx - 5 * u, 39 * u), 15, 150, false, p);
            canvas.drawArc(new RectF(cx + 5 * u, 33 * u, cx + 12 * u, 39 * u), 15, 150, false, p);
            canvas.drawArc(new RectF(cx - 3 * u, 43 * u, cx + 3 * u, 48 * u), 200, 140, false, p);
        } else {
            p.setStyle(Paint.Style.FILL);
            canvas.drawCircle(cx - 8 * u, 36 * u, 2.3f * u, p);
            canvas.drawCircle(cx + 8 * u, 36 * u, 2.3f * u, p);
            p.setStyle(Paint.Style.STROKE);
            canvas.drawArc(new RectF(cx - 5 * u, 40 * u, cx + 5 * u, 49 * u), 20, 140, false, p);
        }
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
        fill.setColor(Palette.CREAM);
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
        for (int i = 0; i < n; i++) {
            // RTL: first (oldest) on the right
            float cx = getWidth() - slot * (i + 0.5f);
            float h = (base - top) * values.get(i) / (float) max;
            boolean isToday = i == n - 1;
            float barTop = base - Math.max(h, dp(4));
            bar.setShader(new LinearGradient(0, barTop, 0, base,
                    isToday ? Palette.MINT : Palette.CORAL,
                    isToday ? Color.parseColor("#7BD8C4") : Palette.PEACH,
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
    }
}
