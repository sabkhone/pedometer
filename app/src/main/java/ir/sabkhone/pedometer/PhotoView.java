package ir.sabkhone.pedometer;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.View;

import java.io.InputStream;

/** Real-photograph-style sunrise walking image (AI-generated photorealistic
 *  image made for sabkhone, bundled as assets/sunrise-walk.jpg — not a
 *  drawing, not stock). Center-cropped to fill, optional gradient overlay
 *  for text readability, optional rounded corners. */
public class PhotoView extends View {
    private static Bitmap cached;
    boolean gradientOverlay = false;
    float cornerRadius = 0f;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);

    public PhotoView(Context c) { super(c); }

    static Bitmap photo(Context c) {
        if (cached == null) {
            try (InputStream in = c.getAssets().open("sunrise-walk.jpg")) {
                cached = BitmapFactory.decodeStream(in);
            } catch (Exception e) { cached = null; }
        }
        return cached;
    }

    @Override protected void onDraw(Canvas cv) {
        int w = getWidth(), h = getHeight();
        Bitmap bmp = photo(getContext());
        if (bmp == null) { cv.drawColor(Color.parseColor("#F2C894")); return; }
        float scale = Math.max((float) w / bmp.getWidth(), (float) h / bmp.getHeight());
        float dw = bmp.getWidth() * scale, dh = bmp.getHeight() * scale;
        RectF dst = new RectF((w - dw) / 2f, (h - dh) / 2f, (w + dw) / 2f, (h + dh) / 2f);
        if (cornerRadius > 0) {
            cv.save();
            android.graphics.Path clip = new android.graphics.Path();
            clip.addRoundRect(new RectF(0, 0, w, h), cornerRadius, cornerRadius,
                    android.graphics.Path.Direction.CW);
            cv.clipPath(clip);
        }
        cv.drawBitmap(bmp, null, dst, p);
        if (gradientOverlay) {
            p.setShader(new LinearGradient(0, 0, 0, h,
                    new int[]{Color.argb(140, 20, 16, 10), Color.argb(0, 20, 16, 10),
                            Color.argb(0, 20, 16, 10), Color.argb(120, 20, 16, 10)},
                    new float[]{0f, 0.38f, 0.72f, 1f}, Shader.TileMode.CLAMP));
            cv.drawRect(0, 0, w, h, p);
            p.setShader(null);
        }
        if (cornerRadius > 0) cv.restore();
    }
}
