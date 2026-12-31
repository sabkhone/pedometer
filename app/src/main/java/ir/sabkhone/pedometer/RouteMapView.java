package ir.sabkhone.pedometer;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;

import java.util.List;

/** Route map: OpenStreetMap raster tiles (© OpenStreetMap contributors,
 *  https://www.openstreetmap.org/copyright) fetched on demand for the
 *  viewed route only — no bulk prefetch — and cached on-device so a
 *  viewed route works offline later. Without tiles (offline), the route
 *  is drawn schematically on a plain themed background, never blank.
 *
 *  Gestures (v0.1.30): pinch to zoom (smooth fractional zoom, tiles
 *  drawn scaled between integer levels), drag to pan, double-tap to
 *  zoom in. Center is kept in normalized world coordinates so the
 *  polyline/markers/tiles stay registered at every zoom. */
public class RouteMapView extends View {
    private List<Route.Point> points;
    private final Themes.Theme theme;
    private float zoom = -1; // fractional; -1 = fit on next draw
    private double centerNx = 0.5, centerNy = 0.5; // normalized world
    private boolean userMoved = false;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final ScaleGestureDetector scaleDetector;
    private final GestureDetector tapDetector;
    private float lastTouchX, lastTouchY;
    private int activePointer = MotionEvent.INVALID_POINTER_ID;
    // Map rotation (v0.1.75): degrees clockwise, 0 = north up.
    private float rotationDeg = 0f;
    private float lastTwistAngle = Float.NaN;
    private boolean compassTapCandidate = false;

    public RouteMapView(Context c, List<Route.Point> points, Themes.Theme theme) {
        super(c);
        this.points = points;
        this.theme = theme;
        setClickable(true);
        scaleDetector = new ScaleGestureDetector(c,
                new ScaleGestureDetector.SimpleOnScaleGestureListener() {
                    @Override public boolean onScale(ScaleGestureDetector d) {
                        if (zoom < 0 || points.isEmpty()) return true;
                        zoomAround(d.getFocusX(), d.getFocusY(),
                                Route.zoomAfterPinch(zoom, d.getScaleFactor()));
                        userMoved = true;
                        invalidate();
                        return true;
                    }
                });
        tapDetector = new GestureDetector(c,
                new GestureDetector.SimpleOnGestureListener() {
                    @Override public boolean onDoubleTap(MotionEvent e) {
                        if (zoom < 0 || points.isEmpty()) return true;
                        zoomAround(e.getX(), e.getY(),
                                Route.clampMapZoom(zoom + 1));
                        userMoved = true;
                        invalidate();
                        return true;
                    }
                });
    }

    /** Live route: replace points as new ones arrive. Refit while the
     *  user has not panned/zoomed, so the growing route stays visible;
     *  once they move the map, never yank it away from them. */
    public void setPoints(List<Route.Point> pts) {
        points = pts;
        if (!userMoved) zoom = -1;
        invalidate();
    }

    /** Dialog layout settles after first draw; refit once the real
     *  size is known so the whole route is framed at open (v0.1.45). */
    @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        if (!userMoved && w > 0 && h > 0) { zoom = -1; invalidate(); }
    }

    public void zoomBy(int delta) {
        if (zoom < 0) return;
        zoomAround(getWidth() / 2f, getHeight() / 2f,
                Route.clampMapZoom(zoom + delta));
        userMoved = true;
        invalidate();
    }

    /** Reset: whole route fitted in view again (north up too). */
    public void fitRoute() {
        userMoved = false;
        zoom = -1;
        rotationDeg = 0f;
        invalidate();
    }

    /** Rotate map by delta degrees (on-map buttons, v0.1.75). */
    public void rotateBy(float delta) {
        rotationDeg = Route.bearingAfterRotate(rotationDeg, delta);
        userMoved = true;
        invalidate();
    }

    /** Compass tap: back to north-up. */
    public void resetNorth() {
        rotationDeg = 0f;
        invalidate();
    }

    public float rotationDeg() { return rotationDeg; }

    /** Change zoom keeping the geo point under (fx,fy) fixed. */
    private void zoomAround(float fx, float fy, float newZoom) {
        double oldWorld = worldSize(zoom), newWorld = worldSize(newZoom);
        double[] off = Route.unrotateDelta(fx - getWidth() / 2.0,
                fy - getHeight() / 2.0, rotationDeg);
        double geoNx = centerNx + off[0] / oldWorld;
        double geoNy = centerNy + off[1] / oldWorld;
        zoom = newZoom;
        centerNx = clamp01(geoNx - off[0] / newWorld);
        centerNy = clamp01(geoNy - off[1] / newWorld);
    }

    private static double clamp01(double v) {
        return Math.max(0, Math.min(1, v));
    }

    private static double worldSize(float z) {
        return 256.0 * Math.pow(2, z);
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        if (points.isEmpty()) return super.onTouchEvent(e);
        // The map lives in a dialog that may scroll: once a gesture
        // starts here, the parent must not steal it mid-pinch/drag.
        if (getParent() != null) {
            if (e.getActionMasked() == MotionEvent.ACTION_DOWN)
                getParent().requestDisallowInterceptTouchEvent(true);
            else if (e.getActionMasked() == MotionEvent.ACTION_UP
                    || e.getActionMasked() == MotionEvent.ACTION_CANCEL)
                getParent().requestDisallowInterceptTouchEvent(false);
        }
        scaleDetector.onTouchEvent(e);
        tapDetector.onTouchEvent(e);
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                activePointer = e.getPointerId(0);
                lastTouchX = e.getX(); lastTouchY = e.getY();
                compassTapCandidate = inCompass(e.getX(), e.getY());
                break;
            case MotionEvent.ACTION_POINTER_DOWN:
                // second finger: pinch/twist takes over
                activePointer = MotionEvent.INVALID_POINTER_ID;
                compassTapCandidate = false;
                if (e.getPointerCount() >= 2)
                    lastTwistAngle = twistAngle(e);
                break;
            case MotionEvent.ACTION_MOVE:
                if (e.getPointerCount() >= 2 && zoom >= 0) {
                    float a = twistAngle(e);
                    if (!Float.isNaN(lastTwistAngle)) {
                        float delta = Route.twistDeltaDeg(
                                Math.cos(Math.toRadians(lastTwistAngle)),
                                Math.sin(Math.toRadians(lastTwistAngle)),
                                Math.cos(Math.toRadians(a)),
                                Math.sin(Math.toRadians(a)));
                        if (Math.abs(delta) > 0.2f) {
                            rotationDeg = Route.bearingAfterRotate(
                                    rotationDeg, delta);
                            userMoved = true;
                            invalidate();
                        }
                    }
                    lastTwistAngle = a;
                }
                if (!scaleDetector.isInProgress()
                        && activePointer != MotionEvent.INVALID_POINTER_ID
                        && zoom >= 0) {
                    int idx = e.findPointerIndex(activePointer);
                    if (idx >= 0) {
                        float x = e.getX(idx), y = e.getY(idx);
                        double world = worldSize(zoom);
                        double[] drag = Route.unrotateDelta(
                                x - lastTouchX, y - lastTouchY,
                                rotationDeg);
                        centerNx = Route.panCenter(centerNx, drag[0], world);
                        centerNy = Route.panCenter(centerNy, drag[1], world);
                        if (Math.abs(x - lastTouchX) > 2
                                || Math.abs(y - lastTouchY) > 2)
                            userMoved = true;
                        lastTouchX = x; lastTouchY = y;
                        invalidate();
                    }
                }
                break;
            case MotionEvent.ACTION_POINTER_UP: {
                int upIdx = e.getActionIndex();
                if (e.getPointerId(upIdx) == activePointer) {
                    int next = upIdx == 0 ? 1 : 0;
                    if (next < e.getPointerCount()) {
                        activePointer = e.getPointerId(next);
                        lastTouchX = e.getX(next);
                        lastTouchY = e.getY(next);
                    } else activePointer = MotionEvent.INVALID_POINTER_ID;
                }
                break;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if (compassTapCandidate
                        && inCompass(e.getX(), e.getY())
                        && e.getActionMasked() == MotionEvent.ACTION_UP)
                    resetNorth();
                compassTapCandidate = false;
                lastTwistAngle = Float.NaN;
                activePointer = MotionEvent.INVALID_POINTER_ID;
                performClick();
                break;
        }
        return true;
    }

    @Override public boolean performClick() {
        return super.performClick();
    }

    private float twistAngle(MotionEvent e) {
        return (float) Math.toDegrees(Math.atan2(
                e.getY(1) - e.getY(0), e.getX(1) - e.getX(0)));
    }

    /** Compass button geometry: top-start circle on the map. */
    private float compassCx() {
        return 34f * getResources().getDisplayMetrics().density;
    }
    private float compassCy() { return compassCx(); }
    private float compassR() {
        return 24f * getResources().getDisplayMetrics().density;
    }
    private boolean inCompass(float x, float y) {
        float dx = x - compassCx(), dy = y - compassCy();
        float r = compassR() * 1.25f;
        return dx * dx + dy * dy <= r * r;
    }

    private float screenX(double lon, int w) {
        double nx = Route.lonToWorldX(lon, 0) / 256.0;
        return (float) ((nx - centerNx) * worldSize(zoom) + w / 2.0);
    }

    private float screenY(double lat, int h) {
        double ny = Route.latToWorldY(lat, 0) / 256.0;
        return (float) ((ny - centerNy) * worldSize(zoom) + h / 2.0);
    }

    @Override protected void onDraw(Canvas cv) {
        int w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;
        // Visible frame (v0.1.56): rounded clip + primary border on
        // top of tiles, so the map box is delineated in the dialog
        // even when tiles are pale or still loading. Empty live map
        // gets the same framed box, never a blank strip.
        float d = getResources().getDisplayMetrics().density;
        float r = Themes.MAP_CORNER_DP * d;
        cv.save();
        Path clip = new Path();
        clip.addRoundRect(new RectF(0, 0, w, h), r, r, Path.Direction.CW);
        cv.clipPath(clip);
        cv.drawColor(theme.bg);
        if (!points.isEmpty()) {
            cv.save();
            cv.rotate(rotationDeg, w / 2f, h / 2f);
            drawMap(cv, w, h);
            cv.restore();
            drawScaleAndAttribution(cv, w, h, d);
        }
        drawCompass(cv, d);
        cv.restore();
        float inset = Themes.MAP_FRAME_DP * d / 2f;
        p.setStyle(Paint.Style.STROKE);
        p.setPathEffect(null);
        p.setStrokeWidth(Themes.MAP_FRAME_DP * d);
        p.setColor(Themes.mapFrameColor(theme));
        cv.drawRoundRect(new RectF(inset, inset, w - inset, h - inset),
                r, r, p);
    }

    private void drawMap(Canvas cv, int w, int h) {
        if (zoom < 0) {
            // Fit to the ROUTE bounds (v0.1.65): center is the bounds
            // center, never the current location; minimum-span floor
            // + zoom cap keep scale honest on tiny/jitter routes.
            Route.MapViewport vp = Route.fitViewport(points, w, h);
            zoom = vp.zoom;
            centerNx = vp.centerNx;
            centerNy = vp.centerNy;
        }
        Route.MapViewport vp = new Route.MapViewport(centerNx, centerNy, zoom);

        // OSM tiles at nearest integer zoom, drawn scaled so fractional
        // pinch zoom stays smooth. Tiles and polyline project through
        // the SAME viewport, so the route lands on its own streets.
        int diag = (int) Math.ceil(Math.hypot(w, h));
        int[] tr = Route.tileRange(vp, diag, diag);
        int tileZoom = tr[0];
        RectF dest = new RectF();
        for (int tx = tr[1]; tx <= tr[3]; tx++)
            for (int ty = tr[2]; ty <= tr[4]; ty++) {
                Bitmap b = MapTiles.tile(getContext(), tileZoom, tx, ty,
                        () -> post(this::invalidate));
                if (b == null) continue;
                float[] r = Route.tileRect(vp, tileZoom, tx, ty, w, h);
                dest.set(r[0], r[1], r[0] + r[2] + 1, r[1] + r[2] + 1);
                cv.drawBitmap(b, null, dest, p);
            }

        // No pin watermark on the map itself (v0.1.66): at 58 dp
        // tall it read as a huge green pin covering the route.

        // route polyline with white casing, start/end markers.
        // Decimated for drawing (v0.1.66) so dense jitter points
        // do not merge into a blob; sizes in dp, not raw px.
        float d = getResources().getDisplayMetrics().density;
        java.util.List<Route.Point> draw = Route.simplifyForDraw(
                points, Route.drawSimplifyM(zoom,
                        points.get(points.size() / 2).lat));
        // Drawn as segments, not a Path (v0.1.47): a stroked Path can
        // silently vanish on some phone GPUs; drawLine cannot.
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
        for (int pass = 0; pass < 2; pass++) {
            p.setColor(pass == 0 ? Color.WHITE : theme.primary);
            p.setStrokeWidth((pass == 0 ? Route.MAP_CASING_DP
                        : Route.MAP_LINE_DP) * d);
            p.setPathEffect(null);
            for (int i = 1; i < draw.size(); i++) {
                if (Route.isGap(draw.get(i - 1), draw.get(i))) continue;
                cv.drawLine(screenX(draw.get(i - 1).lon, w),
                        screenY(draw.get(i - 1).lat, h),
                        screenX(draw.get(i).lon, w),
                        screenY(draw.get(i).lat, h), p);
            }
        }
        // Gap jumps (pause/taxi, v0.1.49): dashed gray, never a solid
        // fake walking line; excluded from distance/speed too.
        p.setColor(Color.parseColor("#8A8A8A"));
        p.setStrokeWidth(2.5f * d);
        p.setPathEffect(new android.graphics.DashPathEffect(
                new float[]{6f * d, 5f * d}, 0));
        for (int i = 1; i < draw.size(); i++) {
            if (!Route.isGap(draw.get(i - 1), draw.get(i))) continue;
            cv.drawLine(screenX(draw.get(i - 1).lon, w),
                    screenY(draw.get(i - 1).lat, h),
                    screenX(draw.get(i).lon, w),
                    screenY(draw.get(i).lat, h), p);
        }
        p.setPathEffect(null);
        p.setStyle(Paint.Style.FILL);
        marker(cv, points.get(0), w, h, Color.parseColor("#2E9E5B"));
        marker(cv, points.get(points.size() - 1), w, h,
                Color.parseColor("#D64550"));

    }

    /** Scale bar + attribution, drawn unrotated so they stay
     *  readable at any map rotation (v0.1.75). Scale itself is
     *  rotation-invariant (meters per pixel unchanged). */
    private void drawScaleAndAttribution(Canvas cv, int w, int h,
            float d) {
        if (points.isEmpty() || zoom < 0) return;
            // scale bar (v0.1.65): the map scale must be readable, so a
            // short route never masquerades as a long one
            {
                double midLat = points.get(points.size() / 2).lat;
                double[] bar = Route.scaleBar(zoom, midLat, 90 * d);
                float bx = w - 10 * d - (float) bar[1], by = h - 16 * d;
                p.setStyle(Paint.Style.FILL);
                p.setColor(Color.argb(200, 255, 255, 255));
                cv.drawRect(bx - 4 * d, by - 18 * d, w - 6 * d, by + 5 * d, p);
                p.setColor(Color.parseColor("#333333"));
                p.setStrokeWidth(2f * d);
                cv.drawLine(bx, by, bx + (float) bar[1], by, p);
                cv.drawLine(bx, by - 3 * d, bx, by + 3 * d, p);
                cv.drawLine(bx + (float) bar[1], by - 3 * d,
                        bx + (float) bar[1], by + 3 * d, p);
                p.setTextSize(10 * d);
                p.setTextAlign(Paint.Align.CENTER);
                cv.drawText(Route.scaleLabelFa(bar[0]),
                        bx + (float) bar[1] / 2, by - 5 * d, p);
                p.setTextAlign(Paint.Align.LEFT);
            }

            // attribution (required by OSM tile policy)
            p.setColor(Color.argb(200, 255, 255, 255));
            p.setTextSize(9 * d);
            float attrW = p.measureText("© OpenStreetMap contributors");
            cv.drawRect(0, h - 14 * d, attrW + 8 * d, h, p);
            p.setColor(Color.parseColor("#333333"));
            cv.drawText("© OpenStreetMap contributors", 4 * d, h - 4 * d, p);
    }

    /** North compass button on the map (v0.1.75): white circle,
     *  red north arrow rotating with the map, «ش» for شمال.
     *  Tap resets to north-up. */
    private void drawCompass(Canvas cv, float d) {
        float cx = compassCx(), cy = compassCy(), r = compassR();
        p.setStyle(Paint.Style.FILL);
        p.setPathEffect(null);
        p.setColor(Color.argb(235, 255, 255, 255));
        cv.drawCircle(cx, cy, r, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(1.5f * d);
        p.setColor(Color.parseColor("#B0BEC5"));
        cv.drawCircle(cx, cy, r, p);
        cv.save();
        cv.rotate(Route.northArrowAngle(rotationDeg), cx, cy);
        Path arrow = new Path();
        arrow.moveTo(cx, cy - r * 0.72f);
        arrow.lineTo(cx - r * 0.30f, cy + r * 0.18f);
        arrow.lineTo(cx + r * 0.30f, cy + r * 0.18f);
        arrow.close();
        p.setStyle(Paint.Style.FILL);
        p.setColor(Color.parseColor("#D64550"));
        cv.drawPath(arrow, p);
        Path tail = new Path();
        tail.moveTo(cx, cy + r * 0.72f);
        tail.lineTo(cx - r * 0.30f, cy + r * 0.18f);
        tail.lineTo(cx + r * 0.30f, cy + r * 0.18f);
        tail.close();
        p.setColor(Color.parseColor("#90A4AE"));
        cv.drawPath(tail, p);
        cv.restore();
        p.setColor(Color.parseColor("#333333"));
        p.setTextSize(11 * d);
        p.setTextAlign(Paint.Align.CENTER);
        cv.drawText("ش", cx, cy + r + 13 * d, p);
        p.setTextAlign(Paint.Align.LEFT);
    }

    private void marker(Canvas cv, Route.Point pt, int w, int h, int color) {
        // small fixed dp (v0.1.66), same visual size on any density
        float d = getResources().getDisplayMetrics().density;
        float x = screenX(pt.lon, w), y = screenY(pt.lat, h);
        p.setColor(Color.WHITE);
        cv.drawCircle(x, y, (Route.MAP_MARKER_R_DP + 2f) * d, p);
        p.setColor(color);
        cv.drawCircle(x, y, Route.MAP_MARKER_R_DP * d, p);
    }
}
