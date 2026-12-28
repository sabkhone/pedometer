package ir.sabkhone.pedometer;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;

/** Drawn seasonal pattern overlay (v0.1.53 floral; v0.1.57 seasonal:
 *  spring flowers, summer fruit, autumn leaves, winter snow) at low
 *  alpha, clipped to the rounded card /
 *  pill shape. No bitmaps and only a handful of shapes per draw, so
 *  scrolling stays smooth. Sits in a LayerDrawable above the existing
 *  gradient fill; text is drawn by the view above it. */
public final class FloralDrawable extends Drawable {
    private final Paint petal = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint leaf = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint center = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float cornerRadius;
    private final boolean button;
    private final int season;

    /** @param petalColor flower color, @param leafColor leaf color,
     *  @param alpha petal alpha (leaf/center slightly stronger),
     *  @param cornerRadius clip radius px, @param button smaller/denser
     *  arrangement for pill buttons. */
    public FloralDrawable(int petalColor, int leafColor, int alpha,
                          float cornerRadius, boolean button) {
        this(petalColor, leafColor, alpha, cornerRadius, button,
                Floral.SPRING);
    }

    public FloralDrawable(int petalColor, int leafColor, int alpha,
                          float cornerRadius, boolean button, int season) {
        petal.setColor(petalColor);
        petal.setAlpha(alpha);
        leaf.setColor(leafColor);
        leaf.setAlpha(Math.min(255, alpha + 10));
        center.setColor(leafColor);
        center.setAlpha(Math.min(255, alpha + 18));
        this.cornerRadius = cornerRadius;
        this.button = button;
        this.season = season;
    }

    @Override public void draw(Canvas canvas) {
        Rect b = getBounds();
        if (b.width() <= 0 || b.height() <= 0) return;
        int save = canvas.save();
        Path clip = new Path();
        clip.addRoundRect(new RectF(b), cornerRadius, cornerRadius,
                Path.Direction.CW);
        canvas.clipPath(clip);
        float w = b.width(), h = b.height();
        float base = button ? Math.min(h * 0.34f, 26f)
                : Math.min(Math.max(w, h) * 0.055f, 34f);
        if (button) {
            motif(canvas, b.left + w * 0.08f, b.top + h * 0.30f, base);
            motif(canvas, b.left + w * 0.92f, b.top + h * 0.72f, base * 0.8f);
            leaf(canvas, b.left + w * 0.20f, b.top + h * 0.82f, base * 0.9f, -30f);
            leaf(canvas, b.left + w * 0.80f, b.top + h * 0.18f, base * 0.9f, 150f);
        } else {
            // sparse corners/edges: decoration, never under dense text
            motif(canvas, b.left + w * 0.06f, b.top + h * 0.16f, base);
            motif(canvas, b.left + w * 0.95f, b.top + h * 0.10f, base * 1.25f);
            motif(canvas, b.left + w * 0.90f, b.top + h * 0.88f, base * 0.9f);
            motif(canvas, b.left + w * 0.04f, b.top + h * 0.92f, base * 0.75f);
            leaf(canvas, b.left + w * 0.16f, b.top + h * 0.06f, base, 24f);
            leaf(canvas, b.left + w * 0.82f, b.top + h * 0.96f, base, 204f);
            leaf(canvas, b.left + w * 0.98f, b.top + h * 0.52f, base * 0.85f, 110f);
        }
        canvas.restoreToCount(save);
    }

    private void motif(Canvas canvas, float cx, float cy, float r) {
        switch (season) {
            case Floral.SUMMER: fruit(canvas, cx, cy, r); break;
            case Floral.AUTUMN: leaf(canvas, cx, cy, r, -35f); break;
            case Floral.WINTER: snow(canvas, cx, cy, r); break;
            default: flower(canvas, cx, cy, r);
        }
    }

    /** Watermelon slice: green rind arc, red flesh, dark seeds. */
    private void fruit(Canvas canvas, float cx, float cy, float r) {
        RectF box = new RectF(cx - r, cy - r, cx + r, cy + r);
        canvas.drawArc(box, 15f, 150f, true, leaf);
        RectF inner = new RectF(cx - r * 0.82f, cy - r * 0.82f,
                cx + r * 0.82f, cy + r * 0.82f);
        canvas.drawArc(inner, 15f, 150f, true, petal);
        for (int i = 0; i < 5; i++) {
            double ang = Math.toRadians(35 + i * 28);
            canvas.drawCircle(cx + (float) Math.cos(ang) * r * 0.55f,
                    cy + (float) Math.sin(ang) * r * 0.55f,
                    Math.max(1.2f, r * 0.07f), center);
        }
    }

    /** Six-arm snowflake with small branches. */
    private void snow(Canvas canvas, float cx, float cy, float r) {
        float oldWidth = petal.getStrokeWidth();
        Paint.Style oldStyle = petal.getStyle();
        petal.setStyle(Paint.Style.STROKE);
        petal.setStrokeWidth(Math.max(1.6f, r * 0.14f));
        petal.setStrokeCap(Paint.Cap.ROUND);
        for (int i = 0; i < 6; i++) {
            double ang = Math.toRadians(i * 60 - 90);
            float dx = (float) Math.cos(ang), dy = (float) Math.sin(ang);
            canvas.drawLine(cx, cy, cx + dx * r, cy + dy * r, petal);
            float bx = cx + dx * r * 0.62f, by = cy + dy * r * 0.62f;
            for (int sign = -1; sign <= 1; sign += 2) {
                double ba = ang + sign * Math.toRadians(40);
                canvas.drawLine(bx, by,
                        bx + (float) Math.cos(ba) * r * 0.34f,
                        by + (float) Math.sin(ba) * r * 0.34f, petal);
            }
        }
        petal.setStyle(oldStyle);
        petal.setStrokeWidth(oldWidth);
        canvas.drawCircle(cx, cy, r * 0.16f, center);
    }

    private void flower(Canvas canvas, float cx, float cy, float r) {
        for (int i = 0; i < 5; i++) {
            double ang = Math.toRadians(i * 72 - 90);
            float px = cx + (float) Math.cos(ang) * r * 0.62f;
            float py = cy + (float) Math.sin(ang) * r * 0.62f;
            canvas.drawCircle(px, py, r * 0.52f, petal);
        }
        canvas.drawCircle(cx, cy, r * 0.30f, center);
    }

    private void leaf(Canvas canvas, float cx, float cy, float r, float deg) {
        int save = canvas.save();
        canvas.translate(cx, cy);
        canvas.rotate(deg);
        Path p = new Path();
        p.moveTo(-r, 0);
        p.quadTo(0, -r * 0.55f, r, 0);
        p.quadTo(0, r * 0.55f, -r, 0);
        p.close();
        canvas.drawPath(p, leaf);
        canvas.restoreToCount(save);
    }

    @Override public void setAlpha(int alpha) {
        petal.setAlpha(alpha);
        invalidateSelf();
    }

    @Override public void setColorFilter(ColorFilter cf) {
        petal.setColorFilter(cf);
        leaf.setColorFilter(cf);
        center.setColorFilter(cf);
    }

    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}
