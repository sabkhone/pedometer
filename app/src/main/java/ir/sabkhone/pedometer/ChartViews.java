package ir.sabkhone.pedometer;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.View;

import java.util.List;

/** Circular progress ring for today's steps vs goal. */
class RingView extends View {
    long steps = 0;
    long goal = 10000;
    Typeface font;
    private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);

    RingView(Context c) { super(c); }

    @Override protected void onMeasure(int w, int h) {
        int size = Math.min(MeasureSpec.getSize(w), dp(280));
        setMeasuredDimension(size, size);
    }

    private int dp(int v) { return (int) (v * getResources().getDisplayMetrics().density); }

    @Override protected void onDraw(Canvas canvas) {
        float cx = getWidth() / 2f, cy = getHeight() / 2f;
        float r = Math.min(cx, cy) - dp(16);
        RectF rect = new RectF(cx - r, cy - r, cx + r, cy + r);
        ring.setStyle(Paint.Style.STROKE);
        ring.setStrokeCap(Paint.Cap.ROUND);
        ring.setStrokeWidth(dp(16));
        ring.setColor(Color.parseColor("#E0F2F1"));
        canvas.drawArc(rect, 0, 360, false, ring);
        float frac = goal <= 0 ? 0 : Math.min(1f, (float) steps / goal);
        ring.setColor(Color.parseColor("#00897B"));
        canvas.drawArc(rect, -90, 360 * frac, false, ring);

        text.setTypeface(font);
        text.setTextAlign(Paint.Align.CENTER);
        text.setColor(Color.parseColor("#004D40"));
        text.setTextSize(dp(44));
        canvas.drawText(Fa.num(steps), cx, cy + dp(6), text);
        text.setTextSize(dp(16));
        text.setColor(Color.parseColor("#607D8B"));
        canvas.drawText("قدم امروز", cx, cy + dp(34), text);
        text.setTextSize(dp(13));
        canvas.drawText("هدف: " + Fa.num(goal) + " قدم", cx, cy - dp(38), text);
    }
}

/** Simple rounded bar chart. */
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
            bar.setColor(Color.parseColor(isToday ? "#FB8C00" : "#26A69A"));
            RectF r = new RectF(cx - barW / 2, base - Math.max(h, dp(3)), cx + barW / 2, base);
            canvas.drawRoundRect(r, dp(6), dp(6), bar);
            text.setColor(Color.parseColor("#37474F"));
            text.setTextSize(dp(11));
            if (n <= 14 || i % 5 == 0 || isToday)
                canvas.drawText(Fa.num(values.get(i)), cx, base - Math.max(h, dp(3)) - dp(5), text);
            text.setColor(Color.parseColor("#78909C"));
            if (labels != null && i < labels.size() && (n <= 14 || i % 5 == 0 || isToday))
                canvas.drawText(labels.get(i), cx, getHeight() - dp(8), text);
        }
    }
}
