package ir.sabkhone.pedometer;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;

import java.util.List;

/** Mini route preview for the history card (v0.1.30): the recorded
 *  polyline drawn locally on canvas from the points themselves —
 *  no map tiles, no network, works offline. Green dot = start,
 *  red dot = end, same as the full map. Tap opens the full map. */
public class RouteThumbView extends View {
    private final List<Route.Point> points;
    private final Themes.Theme theme;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

    public RouteThumbView(Context c, List<Route.Point> points,
                          Themes.Theme theme) {
        super(c);
        this.points = points;
        this.theme = theme;
        setClickable(true);
    }

    @Override protected void onDraw(Canvas cv) {
        int w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;
        float d = getResources().getDisplayMetrics().density;
        float r = Themes.MAP_CORNER_DP * d;
        RectF box = new RectF(0, 0, w, h);
        // Visible frame (v0.1.56): clip content to the rounded box and
        // stroke it in theme primary — bg alone matched the card and
        // the preview box disappeared, floral card included.
        cv.save();
        Path clip = new Path();
        clip.addRoundRect(box, r, r, Path.Direction.CW);
        cv.clipPath(clip);
        p.setStyle(Paint.Style.FILL);
        p.setColor(theme.bg);
        cv.drawRect(box, p);
        drawPinWatermark(cv, w, h, d);
        if (!points.isEmpty()) drawRoute(cv, w, h, d);
        cv.restore();
        float inset = Themes.MAP_FRAME_DP * d / 2f;
        p.setStyle(Paint.Style.STROKE);
        p.setPathEffect(null);
        p.setStrokeWidth(Themes.MAP_FRAME_DP * d);
        p.setColor(Themes.mapFrameColor(theme));
        cv.drawRoundRect(new RectF(inset, inset, w - inset, h - inset),
                r, r, p);
    }

    /** Faint map-pin watermark (v0.1.56, owner request): drawn under
     *  the route at low alpha so the line stays fully readable. */
    private void drawPinWatermark(Canvas cv, int w, int h, float d) {
        float cx = w - 34 * d, cy = 30 * d, r = 15 * d;
        p.setStyle(Paint.Style.FILL);
        p.setColor(theme.primary);
        p.setAlpha(30);
        cv.drawCircle(cx, cy, r, p);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeWidth(r * 1.15f);
        cv.drawLine(cx, cy + r * 0.4f, cx, cy + r * 1.9f, p);
        p.setColor(theme.bg);
        p.setAlpha(46);
        cv.drawCircle(cx, cy, r * 0.42f, p);
        p.setAlpha(255);
    }

    private void drawRoute(Canvas cv, int w, int h, float d) {
        int pad = (int) (14 * d);
        float[][] xy = Route.thumbnailPoints(points, w, h, pad);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
        // Solid walked segments; gap jumps dashed gray (v0.1.49).
        for (int pass = 0; pass < 2; pass++) {
            p.setColor(pass == 0 ? Color.WHITE : theme.primary);
            p.setStrokeWidth(pass == 0 ? 9f : 5f);
            p.setPathEffect(null);
            for (int i = 1; i < xy.length; i++) {
                if (Route.isGap(points.get(i - 1), points.get(i))) continue;
                cv.drawLine(xy[i - 1][0], xy[i - 1][1],
                        xy[i][0], xy[i][1], p);
            }
        }
        p.setColor(Color.parseColor("#8A8A8A"));
        p.setStrokeWidth(4f);
        p.setPathEffect(new android.graphics.DashPathEffect(
                new float[]{10f, 8f}, 0));
        for (int i = 1; i < xy.length; i++) {
            if (!Route.isGap(points.get(i - 1), points.get(i))) continue;
            cv.drawLine(xy[i - 1][0], xy[i - 1][1], xy[i][0], xy[i][1], p);
        }
        p.setPathEffect(null);
        p.setStyle(Paint.Style.FILL);
        dot(cv, xy[0], Color.parseColor("#2E9E5B"));
        dot(cv, xy[xy.length - 1], Color.parseColor("#D64550"));
    }

    private void dot(Canvas cv, float[] xy, int color) {
        p.setColor(Color.WHITE);
        cv.drawCircle(xy[0], xy[1], 9f, p);
        p.setColor(color);
        cv.drawCircle(xy[0], xy[1], 6.5f, p);
    }
}
