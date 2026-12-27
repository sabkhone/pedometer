package ir.sabkhone.pedometer;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;

/** Artwork for the home-screen widgets, rendered to Bitmaps because
 *  RemoteViews cannot do gradients-per-theme, decorative shapes or a
 *  rounded progress bar reliably across launchers. Bitmaps are kept
 *  small (widgets refresh at most every ~5s while walking). */
final class WidgetArt {
    private WidgetArt() {}


    /** Rounded diagonal gradient in the theme's header colors, with soft
     *  translucent circles and a trail of footprints for a bit of soul. */
    static Bitmap background(Themes.Theme theme) {
        int w = WidgetBudget.BG_W, h = WidgetBudget.BG_H;
        Bitmap bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setShader(new LinearGradient(0, 0, w, h,
                theme.headerFrom, theme.headerTo, Shader.TileMode.CLAMP));
        c.drawRoundRect(new RectF(0, 0, w, h), 56, 56, p);
        p.setShader(null);
        // soft light circles, top-start and bottom-end
        p.setColor(Color.argb(38, 255, 255, 255));
        c.drawCircle(w * 0.08f, h * 0.05f, h * 0.42f, p);
        p.setColor(Color.argb(26, 255, 255, 255));
        c.drawCircle(w * 0.97f, h * 1.02f, h * 0.55f, p);
        // footprint trail climbing toward the goal (end side)
        p.setColor(Color.argb(52, 255, 255, 255));
        float[][] feet = {
                {0.66f, 0.86f}, {0.76f, 0.70f}, {0.68f, 0.54f},
                {0.79f, 0.38f}, {0.72f, 0.22f}, {0.84f, 0.10f}};
        for (int i = 0; i < feet.length; i++) {
            float x = feet[i][0] * w, y = feet[i][1] * h;
            c.save();
            c.translate(x, y);
            c.rotate(i % 2 == 0 ? -18 : 14);
            // sole + heel
            c.drawOval(new RectF(-9, -20, 9, 8), p);
            c.drawOval(new RectF(-7, 12, 7, 24), p);
            c.restore();
        }
        return bmp;
    }

    /** Rounded progress bar: translucent track, white fill with a soft
     *  accent tip. fraction is clamped to 0..1 by the caller logic. */
    static Bitmap progressBar(double fraction, int accent) {
        int w = WidgetBudget.PROGRESS_W, h = WidgetBudget.PROGRESS_H;
        Bitmap bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        float r = h / 2f;
        p.setColor(Color.argb(70, 255, 255, 255));
        c.drawRoundRect(new RectF(0, 0, w, h), r, r, p);
        double f = Math.max(0, Math.min(1, fraction));
        if (f > 0) {
            float fillW = Math.max(h, (float) (w * f));
            p.setShader(new LinearGradient(0, 0, fillW, 0,
                    Color.WHITE, accent, Shader.TileMode.CLAMP));
            c.drawRoundRect(new RectF(0, 0, fillW, h), r, r, p);
            p.setShader(null);
            // glowing tip dot at the head of the fill
            p.setColor(Color.WHITE);
            c.drawCircle(fillW - r, r, r * 0.45f, p);
        }
        return bmp;
    }
}
