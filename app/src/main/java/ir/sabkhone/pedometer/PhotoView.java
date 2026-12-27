package ir.sabkhone.pedometer;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.View;

import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;

/** Real camera photographs with a free license (Pexels License,
 *  https://www.pexels.com/license/), bundled as distinct assets, one per
 *  page, none showing a head: photo-splash.jpg (Alin Serban),
 *  photo-banner.jpg (MART PRODUCTION), photo-header.jpg (Kamil Szerlag —
 *  forest path), photo-reports.jpg (Lukas Blazek — charts),
 *  photo-history.jpg (Frans van Heerden — footprints in sand),
 *  photo-profile.jpg (Annushka Ahuja — apple + measuring tape),
 *  photo-settings.jpg (Dario Fernandez Ruz — smartwatch),
 *  photo-route.jpg (Maël BALLAND — trail signpost).
 *  Cover-cropped to fill around a focus point, optional gradient overlay
 *  for text readability, optional rounded corners. */
public class PhotoView extends View {
    private static final Map<String, Bitmap> CACHE = new HashMap<>();
    private final String asset;
    private final java.io.File localFile; // when set and decodable, wins over asset
    boolean gradientOverlay = false;
    float cornerRadius = 0f;
    /** Crop focus: 0 = left/top edge, 0.5 = center, 1 = right/bottom. */
    float focusX = 0.5f, focusY = 0.5f;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);

    public PhotoView(Context c, String asset) { super(c); this.asset = asset; this.localFile = null; }

    /** Local file photo (e.g. cached Google profile photo) with a bundled
     *  asset as fallback when the file is missing or does not decode. */
    public PhotoView(Context c, java.io.File localFile, String fallbackAsset) {
        super(c); this.localFile = localFile; this.asset = fallbackAsset;
    }

    static Bitmap photo(Context c, String asset) {
        if (!CACHE.containsKey(asset)) {
            Bitmap bmp = null;
            try (InputStream in = c.getAssets().open(asset)) {
                bmp = BitmapFactory.decodeStream(in);
            } catch (Exception e) { bmp = null; }
            CACHE.put(asset, bmp);
        }
        return CACHE.get(asset);
    }

    @Override protected void onDraw(Canvas cv) {
        int w = getWidth(), h = getHeight();
        Bitmap bmp = null;
        if (localFile != null && GoogleAuth.useCachedPhoto(localFile)) {
            String key = "file:" + localFile.getAbsolutePath() + ":" + localFile.lastModified();
            if (!CACHE.containsKey(key))
                CACHE.put(key, BitmapFactory.decodeFile(localFile.getAbsolutePath()));
            bmp = CACHE.get(key);
        }
        if (bmp == null) bmp = photo(getContext(), asset);
        if (bmp == null) { cv.drawColor(Color.parseColor("#F2C894")); return; }
        float scale = Math.max((float) w / bmp.getWidth(), (float) h / bmp.getHeight());
        float dw = bmp.getWidth() * scale, dh = bmp.getHeight() * scale;
        float left = (w - dw) * focusX, top = (h - dh) * focusY;
        RectF dst = new RectF(left, top, left + dw, top + dh);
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
