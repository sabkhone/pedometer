package ir.sabkhone.pedometer;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.View;

/** Realistic-style dawn walking scene, drawn in code (illustration with
 *  natural proportions, layered depth and shading — not a photograph,
 *  no stock image). Accent colors follow the selected theme. */
public class SplashArtView extends View {
    Themes.Theme theme = Themes.byId(null);
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

    public SplashArtView(Context c) { super(c); }

    @Override protected void onDraw(Canvas cv) {
        int w = getWidth(), h = getHeight();
        boolean dark = theme.dark;
        // natural dawn sky
        p.setShader(new LinearGradient(0, 0, 0, h * 0.72f,
                dark ? new int[]{Color.parseColor("#0E1626"), Color.parseColor("#24314D"),
                        Color.parseColor("#4A3A5E")}
                     : new int[]{Color.parseColor("#7FB2D9"), Color.parseColor("#F2C894"),
                        Color.parseColor("#F7DFC0")},
                new float[]{0f, 0.62f, 1f}, Shader.TileMode.CLAMP));
        cv.drawRect(0, 0, w, h, p);
        p.setShader(null);
        // sun with soft glow
        float sunX = w * 0.72f, sunY = h * 0.34f;
        p.setShader(new RadialGradient(sunX, sunY, w * 0.34f,
                new int[]{Color.argb(dark ? 90 : 170, 255, 224, 160),
                        Color.argb(0, 255, 224, 160)},
                null, Shader.TileMode.CLAMP));
        cv.drawCircle(sunX, sunY, w * 0.34f, p);
        p.setShader(null);
        p.setColor(dark ? Color.parseColor("#E8EDF5") : Color.parseColor("#FFF3D6"));
        cv.drawCircle(sunX, sunY, w * 0.075f, p);
        // distant mountain layers (atmospheric perspective)
        ridge(cv, w, h, 0.52f, dark ? "#2A3750" : "#9DB8CC", 0.05f, 0.16f);
        ridge(cv, w, h, 0.60f, dark ? "#22304A" : "#7FA3B8", 0.04f, 0.10f);
        // mist band
        p.setShader(new LinearGradient(0, h * 0.58f, 0, h * 0.70f,
                new int[]{Color.argb(0, 255, 255, 255), Color.argb(dark ? 40 : 110, 255, 255, 255),
                        Color.argb(0, 255, 255, 255)},
                null, Shader.TileMode.CLAMP));
        cv.drawRect(0, h * 0.58f, w, h * 0.70f, p);
        p.setShader(null);
        // meadow with gradient
        p.setShader(new LinearGradient(0, h * 0.66f, 0, h,
                dark ? new int[]{Color.parseColor("#1E3A36"), Color.parseColor("#12211E")}
                     : new int[]{Color.parseColor("#8FBF7A"), Color.parseColor("#5E9455")},
                null, Shader.TileMode.CLAMP));
        Path meadow = new Path();
        meadow.moveTo(0, h * 0.70f);
        meadow.quadTo(w * 0.45f, h * 0.63f, w, h * 0.71f);
        meadow.lineTo(w, h); meadow.lineTo(0, h); meadow.close();
        cv.drawPath(meadow, p);
        p.setShader(null);
        // dirt path in perspective
        p.setShader(new LinearGradient(0, h * 0.70f, 0, h,
                dark ? new int[]{Color.parseColor("#4A4238"), Color.parseColor("#2E2A24")}
                     : new int[]{Color.parseColor("#D9BE96"), Color.parseColor("#B08D5F")},
                null, Shader.TileMode.CLAMP));
        Path path = new Path();
        path.moveTo(w * 0.50f, h * 0.70f);
        path.lineTo(w * 0.565f, h * 0.70f);
        path.lineTo(w * 0.82f, h);
        path.lineTo(w * 0.30f, h);
        path.close();
        cv.drawPath(path, p);
        p.setShader(null);
        // trees with layered canopy shading
        tree(cv, w * 0.13f, h * 0.74f, w * 0.055f, dark);
        tree(cv, w * 0.89f, h * 0.76f, w * 0.07f, dark);
        tree(cv, w * 0.25f, h * 0.72f, w * 0.04f, dark);
        athlete(cv, w, h, dark);
    }

    private void ridge(Canvas cv, int w, int h, float base, String color, float amp, float phase) {
        p.setColor(Color.parseColor(color));
        Path r = new Path();
        r.moveTo(0, h * base);
        r.lineTo(w * (0.18f + phase), h * (base - amp));
        r.lineTo(w * (0.38f + phase), h * (base - amp * 0.35f));
        r.lineTo(w * (0.58f + phase), h * (base - amp * 1.15f));
        r.lineTo(w * (0.80f + phase), h * (base - amp * 0.4f));
        r.lineTo(w, h * (base - amp * 0.7f));
        r.lineTo(w, h); r.lineTo(0, h); r.close();
        cv.drawPath(r, p);
    }

    private void tree(Canvas cv, float x, float baseY, float r, boolean dark) {
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setColor(dark ? Color.parseColor("#2E241C") : Color.parseColor("#5C4033"));
        p.setStrokeWidth(r * 0.32f);
        cv.drawLine(x, baseY, x, baseY - r * 1.7f, p);
        p.setStyle(Paint.Style.FILL);
        int[] greens = dark
                ? new int[]{Color.parseColor("#17352B"), Color.parseColor("#1F4A38"),
                        Color.parseColor("#2A5F47")}
                : new int[]{Color.parseColor("#3E7C4F"), Color.parseColor("#4F9A63"),
                        Color.parseColor("#6FB57E")};
        // back-to-front canopy clusters with light from upper right
        float[][] blobs = {{-0.75f, -1.9f, 0.78f}, {0.75f, -1.9f, 0.78f},
                {0f, -2.45f, 1f}, {-0.4f, -2.2f, 0.7f}, {0.45f, -2.25f, 0.66f}};
        for (int i = 0; i < blobs.length; i++) {
            p.setColor(greens[Math.min(i, greens.length - 1)]);
            cv.drawCircle(x + blobs[i][0] * r, baseY + blobs[i][1] * r, blobs[i][2] * r, p);
        }
    }

    /** Walking athlete, realistic proportions, shaded silhouette with rim light. */
    private void athlete(Canvas cv, int w, int h, boolean dark) {
        float ground = h * 0.90f;
        float s = h * 0.0019f;               // figure ~165 units tall
        float cx = w * 0.545f;
        int ink = dark ? Color.parseColor("#0B0F16") : Color.parseColor("#2E2A33");
        int inkSoft = dark ? Color.parseColor("#1B2432") : Color.parseColor("#4A4453");
        // long morning shadow
        p.setStyle(Paint.Style.FILL);
        p.setColor(Color.argb(dark ? 90 : 70, 20, 30, 20));
        cv.drawOval(new RectF(cx - 95 * s, ground - 4 * s, cx + 55 * s, ground + 7 * s), p);
        // footprints along the path
        p.setColor(Color.argb(110, 90, 70, 45));
        for (int i = 0; i < 4; i++) {
            float fx = cx - (58 + i * 34) * s, fy = ground + (5 - (i % 2) * 7) * s;
            cv.save(); cv.rotate(-10, fx, fy);
            cv.drawOval(new RectF(fx - 11 * s, fy - 4.5f * s, fx + 11 * s, fy + 4.5f * s), p);
            cv.restore();
        }
        float hipX = cx, hipY = ground - 84 * s;
        float shX = cx + 9 * s, shY = ground - 132 * s;
        float headX = cx + 13 * s, headY = ground - 152 * s;
        p.setStrokeCap(Paint.Cap.ROUND);
        // far limbs (lighter, depth)
        limb(cv, shX, shY + 5 * s, shX - 24 * s, shY + 42 * s, 11 * s, inkSoft);
        limb(cv, hipX, hipY, hipX - 30 * s, ground - 46 * s, 14 * s, inkSoft);
        limb(cv, hipX - 30 * s, ground - 46 * s, hipX - 22 * s, ground - 6 * s, 11 * s, inkSoft);
        // torso with theme-colored top, shaded
        Path torso = new Path();
        torso.moveTo(shX - 14 * s, shY);
        torso.lineTo(shX + 14 * s, shY + 4 * s);
        torso.lineTo(hipX + 11 * s, hipY + 7 * s);
        torso.lineTo(hipX - 11 * s, hipY + 7 * s);
        torso.close();
        p.setStyle(Paint.Style.FILL);
        p.setShader(new LinearGradient(shX - 14 * s, 0, shX + 14 * s, 0,
                theme.primary, Palette.lighten(theme.primary, 1.3f), Shader.TileMode.CLAMP));
        cv.drawPath(torso, p);
        p.setShader(null);
        // near limbs
        limb(cv, hipX, hipY, hipX + 27 * s, ground - 45 * s, 15 * s, ink);
        limb(cv, hipX + 27 * s, ground - 45 * s, hipX + 43 * s, ground - 5 * s, 12 * s, ink);
        limb(cv, shX, shY + 5 * s, shX + 29 * s, shY + 38 * s, 12 * s, ink);
        // shoes (theme accent)
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(9 * s);
        p.setColor(theme.accent);
        cv.drawLine(hipX + 38 * s, ground - 4 * s, hipX + 60 * s, ground - 4 * s, p);
        cv.drawLine(hipX - 27 * s, ground - 6 * s, hipX - 6 * s, ground - 6 * s, p);
        // neck + head + cap
        limb(cv, shX + 2 * s, shY, headX, headY + 12 * s, 10 * s, ink);
        p.setStyle(Paint.Style.FILL);
        p.setShader(new LinearGradient(headX - 14 * s, headY - 14 * s,
                headX + 14 * s, headY + 14 * s,
                Palette.lighten(ink, 1.55f), ink, Shader.TileMode.CLAMP));
        cv.drawCircle(headX, headY, 14.5f * s, p);
        p.setShader(null);
        p.setColor(theme.primary);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(5.5f * s);
        cv.drawLine(headX + 3 * s, headY - 11 * s, headX + 27 * s, headY - 7 * s, p);
        p.setStyle(Paint.Style.FILL);
    }

    private void limb(Canvas cv, float x1, float y1, float x2, float y2, float width, int color) {
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeWidth(width);
        p.setColor(color);
        cv.drawLine(x1, y1, x2, y2, p);
    }
}
