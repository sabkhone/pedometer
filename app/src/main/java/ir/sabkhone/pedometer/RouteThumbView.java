package ir.sabkhone.pedometer;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;

import java.util.List;

/** Mini route preview for the history card: the recorded polyline
 *  over real OpenStreetMap tiles (v0.1.65 — before, the card drew
 *  the shape on a blank box at any scale: «شکل رو میکشه ولی نه روی
 *  نقشه»). Same Route.MapViewport projection as the full map, so
 *  thumbnail and full map agree on place and scale; tiles come
 *  from the shared MapTiles cache (fetched on demand, then
 *  offline). Without tiles the route is schematic, never blank.
 *  Green dot = start, red dot = end. Tap opens the full map. */
public class RouteThumbView extends View {
    private final List<Route.Point> points;
    private final Themes.Theme theme;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG
            | Paint.FILTER_BITMAP_FLAG);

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


    private void drawRoute(Canvas cv, int w, int h, float d) {
        Route.MapViewport vp = Route.fitViewport(points, w, h);
        // real map under the shape, same projection as the full map
        int[] tr = Route.tileRange(vp, w, h);
        RectF dest = new RectF();
        boolean anyTile = false;
        for (int tx = tr[1]; tx <= tr[3]; tx++)
            for (int ty = tr[2]; ty <= tr[4]; ty++) {
                Bitmap b = MapTiles.tile(getContext(), tr[0], tx, ty,
                        () -> post(this::invalidate));
                if (b == null) continue;
                anyTile = true;
                float[] r = Route.tileRect(vp, tr[0], tx, ty, w, h);
                dest.set(r[0], r[1], r[0] + r[2] + 1, r[1] + r[2] + 1);
                cv.drawBitmap(b, null, dest, p);
            }
        // decimated for drawing (v0.1.66): dense jitter must not
        // merge into a blob on the small card
        java.util.List<Route.Point> draw = Route.simplifyForDraw(
                points, Route.drawSimplifyM(vp.zoom,
                        points.get(points.size() / 2).lat));
        float[][] xy = new float[draw.size()][2];
        for (int i = 0; i < draw.size(); i++)
            xy[i] = Route.project(vp, draw.get(i).lat,
                    draw.get(i).lon, w, h);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
        // Solid walked segments; gap jumps dashed gray (v0.1.49).
        for (int pass = 0; pass < 2; pass++) {
            p.setColor(pass == 0 ? Color.WHITE : theme.primary);
            p.setStrokeWidth((pass == 0 ? Route.THUMB_CASING_DP
                    : Route.THUMB_LINE_DP) * d);
            p.setPathEffect(null);
            for (int i = 1; i < xy.length; i++) {
                if (Route.isGap(draw.get(i - 1), draw.get(i))) continue;
                cv.drawLine(xy[i - 1][0], xy[i - 1][1],
                        xy[i][0], xy[i][1], p);
            }
        }
        p.setColor(Color.parseColor("#8A8A8A"));
        p.setStrokeWidth(1.8f * d);
        p.setPathEffect(new android.graphics.DashPathEffect(
                new float[]{4f * d, 3.5f * d}, 0));
        for (int i = 1; i < xy.length; i++) {
            if (!Route.isGap(draw.get(i - 1), draw.get(i))) continue;
            cv.drawLine(xy[i - 1][0], xy[i - 1][1], xy[i][0], xy[i][1], p);
        }
        p.setPathEffect(null);
        p.setStyle(Paint.Style.FILL);
        dot(cv, xy[0], Color.parseColor("#2E9E5B"), d);
        dot(cv, xy[xy.length - 1], Color.parseColor("#D64550"), d);
        // scale bar + attribution: scale must be readable on the card
        double midLat = points.get(points.size() / 2).lat;
        double[] bar = Route.scaleBar(vp.zoom, midLat, 90 * d);
        float bx = 10 * d, by = h - 10 * d;
        p.setColor(Color.argb(190, 255, 255, 255));
        cv.drawRect(bx - 4 * d, by - 16 * d,
                bx + (float) bar[1] + 4 * d, by + 4 * d, p);
        p.setColor(Color.parseColor("#333333"));
        p.setStrokeWidth(2.5f * d);
        cv.drawLine(bx, by, bx + (float) bar[1], by, p);
        p.setTextSize(9 * d);
        p.setTextAlign(Paint.Align.CENTER);
        cv.drawText(Route.scaleLabelFa(bar[0]),
                bx + (float) bar[1] / 2, by - 4 * d, p);
        p.setTextAlign(Paint.Align.LEFT);
        // north arrow (v0.1.75): thumbnail is north-up
        {
            float nx = w - 18 * d, ny = 18 * d, nr = 11 * d;
            p.setStyle(Paint.Style.FILL);
            p.setColor(Color.argb(235, 255, 255, 255));
            cv.drawCircle(nx, ny, nr, p);
            Path na = new Path();
            na.moveTo(nx, ny - nr * 0.75f);
            na.lineTo(nx - nr * 0.32f, ny + nr * 0.25f);
            na.lineTo(nx + nr * 0.32f, ny + nr * 0.25f);
            na.close();
            p.setColor(Color.parseColor("#D64550"));
            cv.drawPath(na, p);
            p.setColor(Color.parseColor("#333333"));
            p.setTextSize(8 * d);
            p.setTextAlign(Paint.Align.CENTER);
            cv.drawText("ش", nx, ny + nr + 9 * d, p);
            p.setTextAlign(Paint.Align.LEFT);
        }
        if (anyTile) {
            p.setTextSize(8 * d);
            String attr = "© OpenStreetMap";
            float tw = p.measureText(attr);
            p.setColor(Color.argb(170, 255, 255, 255));
            cv.drawRect(w - tw - 8 * d, h - 13 * d, w, h, p);
            p.setColor(Color.parseColor("#333333"));
            cv.drawText(attr, w - tw - 4 * d, h - 4 * d, p);
        }
    }

    private void dot(Canvas cv, float[] xy, int color, float d) {
        // small fixed dp (v0.1.66), same visual size on any density
        p.setColor(Color.WHITE);
        cv.drawCircle(xy[0], xy[1], (Route.THUMB_MARKER_R_DP + 1.5f) * d, p);
        p.setColor(color);
        cv.drawCircle(xy[0], xy[1], Route.THUMB_MARKER_R_DP * d, p);
    }
}
