package ir.sabkhone.pedometer;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;
import android.view.View;

/** Drawn illustration: an athlete walking at sunrise (no stock photo). */
public class SplashArtView extends View {
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

    public SplashArtView(Context c) { super(c); }

    @Override protected void onDraw(Canvas cv) {
        int w = getWidth(), h = getHeight();
        // sky
        p.setShader(new LinearGradient(0, 0, 0, h,
                new int[]{Color.parseColor("#FFD9A0"), Color.parseColor("#FF9E9E"),
                        Color.parseColor("#FFF3E4")},
                new float[]{0f, 0.45f, 1f}, Shader.TileMode.CLAMP));
        cv.drawRect(0, 0, w, h, p);
        p.setShader(null);
        // sun
        p.setColor(Color.parseColor("#FFF2C9"));
        cv.drawCircle(w * 0.72f, h * 0.30f, w * 0.16f, p);
        p.setColor(Color.parseColor("#FFE29A"));
        cv.drawCircle(w * 0.72f, h * 0.30f, w * 0.12f, p);
        // hills
        p.setColor(Color.parseColor("#BFE8D2"));
        Path hill = new Path();
        hill.moveTo(0, h * 0.62f);
        hill.quadTo(w * 0.3f, h * 0.50f, w * 0.62f, h * 0.60f);
        hill.quadTo(w * 0.85f, h * 0.66f, w, h * 0.60f);
        hill.lineTo(w, h); hill.lineTo(0, h); hill.close();
        cv.drawPath(hill, p);
        p.setColor(Color.parseColor("#93D8B4"));
        Path hill2 = new Path();
        hill2.moveTo(0, h * 0.74f);
        hill2.quadTo(w * 0.4f, h * 0.64f, w, h * 0.76f);
        hill2.lineTo(w, h); hill2.lineTo(0, h); hill2.close();
        cv.drawPath(hill2, p);
        // walking path
        p.setColor(Color.parseColor("#F6D9B8"));
        Path path = new Path();
        path.moveTo(w * 0.42f, h);
        path.lineTo(w * 0.52f, h * 0.70f);
        path.lineTo(w * 0.60f, h * 0.70f);
        path.lineTo(w * 0.78f, h);
        path.close();
        cv.drawPath(path, p);
        // trees
        tree(cv, w * 0.14f, h * 0.66f, w * 0.05f);
        tree(cv, w * 0.88f, h * 0.70f, w * 0.065f);
        tree(cv, w * 0.24f, h * 0.72f, w * 0.04f);
        // athlete walking (silhouette, mid-stride)
        float cx = w * 0.55f, ground = h * 0.86f, s = h * 0.0016f;
        int ink = Color.parseColor("#4A2C3A");
        p.setColor(ink);
        p.setStrokeCap(Paint.Cap.ROUND);
        // head + cap
        cv.drawCircle(cx + 6 * s, ground - 148 * s, 17 * s, p);
        p.setStrokeWidth(7 * s);
        cv.drawLine(cx + 2 * s, ground - 160 * s, cx + 30 * s, ground - 156 * s, p);
        // torso leaning forward
        p.setStrokeWidth(17 * s);
        cv.drawLine(cx + 4 * s, ground - 128 * s, cx - 8 * s, ground - 78 * s, p);
        // arms swinging
        p.setStrokeWidth(11 * s);
        cv.drawLine(cx + 2 * s, ground - 120 * s, cx + 34 * s, ground - 88 * s, p);
        cv.drawLine(cx + 2 * s, ground - 120 * s, cx - 30 * s, ground - 92 * s, p);
        // legs mid-stride
        p.setStrokeWidth(13 * s);
        cv.drawLine(cx - 8 * s, ground - 78 * s, cx + 26 * s, ground - 42 * s, p);
        cv.drawLine(cx + 26 * s, ground - 42 * s, cx + 44 * s, ground - 4 * s, p);
        cv.drawLine(cx - 8 * s, ground - 78 * s, cx - 34 * s, ground - 46 * s, p);
        cv.drawLine(cx - 34 * s, ground - 46 * s, cx - 30 * s, ground - 6 * s, p);
        // shoes
        p.setColor(Color.parseColor("#FF7A93"));
        p.setStrokeWidth(9 * s);
        cv.drawLine(cx + 40 * s, ground - 4 * s, cx + 58 * s, ground - 4 * s, p);
        cv.drawLine(cx - 34 * s, ground - 6 * s, cx - 16 * s, ground - 6 * s, p);
        // footprints behind
        p.setColor(Color.parseColor("#E8B98A"));
        for (int i = 0; i < 4; i++) {
            float fx = cx - (70 + i * 46) * s, fy = ground + (6 - (i % 2) * 8) * s;
            cv.drawOval(fx - 10 * s, fy - 4 * s, fx + 10 * s, fy + 4 * s, p);
        }
    }

    private void tree(Canvas cv, float x, float baseY, float r) {
        p.setColor(Color.parseColor("#8A5A44"));
        p.setStrokeWidth(r * 0.35f);
        p.setStrokeCap(Paint.Cap.ROUND);
        cv.drawLine(x, baseY, x, baseY - r * 1.6f, p);
        p.setColor(Color.parseColor("#5FBF8F"));
        cv.drawCircle(x, baseY - r * 2.1f, r, p);
        cv.drawCircle(x - r * 0.7f, baseY - r * 1.7f, r * 0.7f, p);
        cv.drawCircle(x + r * 0.7f, baseY - r * 1.7f, r * 0.7f, p);
    }
}
