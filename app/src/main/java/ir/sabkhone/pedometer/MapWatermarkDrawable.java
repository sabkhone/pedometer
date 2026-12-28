package ir.sabkhone.pedometer;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;

/** Faint map-pin watermark for map card backgrounds (v0.1.56, owner
 *  request): sparse pins at low alpha over the card fill, under all
 *  content, so route text/line stay fully readable. The card frame
 *  itself is drawn by the base drawable beneath this layer. */
public class MapWatermarkDrawable extends Drawable {
    private final int color;
    private final float radiusPx;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

    public MapWatermarkDrawable(int color, float radiusPx) {
        this.color = color;
        this.radiusPx = radiusPx;
    }

    @Override public void draw(Canvas cv) {
        Rect b = getBounds();
        if (b.width() <= 0 || b.height() <= 0) return;
        float d = Math.max(1f, radiusPx / 20f);
        cv.save();
        android.graphics.Path clip = new android.graphics.Path();
        clip.addRoundRect(new android.graphics.RectF(b), radiusPx,
                radiusPx, android.graphics.Path.Direction.CW);
        cv.clipPath(clip);
        // sparse pin grid, offset rows
        float stepX = 92 * d, stepY = 76 * d;
        int row = 0;
        for (float y = b.top + 26 * d; y < b.bottom; y += stepY, row++)
            for (float x = b.left + 30 * d + (row % 2) * stepX / 2;
                 x < b.right; x += stepX)
                pin(cv, x, y, 11 * d);
        cv.restore();
    }

    private void pin(Canvas cv, float cx, float cy, float r) {
        p.setStyle(Paint.Style.FILL);
        p.setColor(color);
        p.setAlpha(26);
        cv.drawCircle(cx, cy, r, p);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeWidth(r * 1.15f);
        cv.drawLine(cx, cy + r * 0.4f, cx, cy + r * 1.8f, p);
        p.setColor(0xFFFFFFFF);
        p.setAlpha(40);
        cv.drawCircle(cx, cy, r * 0.42f, p);
        p.setAlpha(255);
    }

    @Override public void setAlpha(int alpha) { }
    @Override public void setColorFilter(ColorFilter cf) { }
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}
