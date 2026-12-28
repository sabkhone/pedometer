package ir.sabkhone.pedometer;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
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
        float r = 16f * getResources().getDisplayMetrics().density;
        RectF box = new RectF(0, 0, w, h);
        p.setStyle(Paint.Style.FILL);
        p.setColor(theme.bg);
        cv.drawRoundRect(box, r, r, p);
        if (points.isEmpty()) return;
        int pad = (int) (14 * getResources().getDisplayMetrics().density);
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
