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

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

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
    private final Map<String, Bitmap> tiles = new HashMap<>();
    private final Set<String> fetching = new HashSet<>();
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final ScaleGestureDetector scaleDetector;
    private final GestureDetector tapDetector;
    private float lastTouchX, lastTouchY;
    private int activePointer = MotionEvent.INVALID_POINTER_ID;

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

    /** Reset: whole route fitted in view again. */
    public void fitRoute() {
        userMoved = false;
        zoom = -1;
        invalidate();
    }

    /** Change zoom keeping the geo point under (fx,fy) fixed. */
    private void zoomAround(float fx, float fy, float newZoom) {
        double oldWorld = worldSize(zoom), newWorld = worldSize(newZoom);
        double geoNx = centerNx + (fx - getWidth() / 2.0) / oldWorld;
        double geoNy = centerNy + (fy - getHeight() / 2.0) / oldWorld;
        zoom = newZoom;
        centerNx = clamp01(geoNx - (fx - getWidth() / 2.0) / newWorld);
        centerNy = clamp01(geoNy - (fy - getHeight() / 2.0) / newWorld);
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
                break;
            case MotionEvent.ACTION_POINTER_DOWN:
                // second finger: pinch takes over, drag re-anchors later
                activePointer = MotionEvent.INVALID_POINTER_ID;
                break;
            case MotionEvent.ACTION_MOVE:
                if (!scaleDetector.isInProgress()
                        && activePointer != MotionEvent.INVALID_POINTER_ID
                        && zoom >= 0) {
                    int idx = e.findPointerIndex(activePointer);
                    if (idx >= 0) {
                        float x = e.getX(idx), y = e.getY(idx);
                        double world = worldSize(zoom);
                        centerNx = Route.panCenter(centerNx,
                                x - lastTouchX, world);
                        centerNy = Route.panCenter(centerNy,
                                y - lastTouchY, world);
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
                activePointer = MotionEvent.INVALID_POINTER_ID;
                performClick();
                break;
        }
        return true;
    }

    @Override public boolean performClick() {
        return super.performClick();
    }

    private File tileFile(int z, int x, int y) {
        File dir = new File(getContext().getFilesDir(), "tiles/" + z + "/" + x);
        return new File(dir, y + ".png");
    }

    private Bitmap tile(int z, int x, int y) {
        String key = z + "/" + x + "/" + y;
        if (tiles.containsKey(key)) return tiles.get(key);
        File f = tileFile(z, x, y);
        if (f.exists()) {
            Bitmap b = BitmapFactory.decodeFile(f.getAbsolutePath());
            tiles.put(key, b);
            return b;
        }
        if (!fetching.contains(key)) {
            fetching.add(key);
            new Thread(() -> {
                try {
                    HttpURLConnection c = (HttpURLConnection) new URL(
                            "https://tile.openstreetmap.org/" + z + "/" + x + "/" + y + ".png")
                            .openConnection();
                    c.setConnectTimeout(6000);
                    c.setReadTimeout(6000);
                    c.setRequestProperty("User-Agent",
                            "sabkhone-pedometer/0.1.30 (Android; github.com/sabkhone/pedometer)");
                    if (c.getResponseCode() == 200) {
                        f.getParentFile().mkdirs();
                        try (InputStream in = c.getInputStream();
                             FileOutputStream out = new FileOutputStream(f)) {
                            byte[] buf = new byte[8192];
                            int n;
                            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                        }
                        post(() -> { tiles.remove(key); invalidate(); });
                    }
                } catch (Exception ignored) { /* offline: schematic fallback */ }
                fetching.remove(key);
            }).start();
        }
        return null;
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
        if (!points.isEmpty()) drawMap(cv, w, h);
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
            zoom = Route.fitZoomFloat(points, w, h);
            double minLat = 90, maxLat = -90, minLon = 180, maxLon = -180;
            for (Route.Point pt : points) {
                minLat = Math.min(minLat, pt.lat); maxLat = Math.max(maxLat, pt.lat);
                minLon = Math.min(minLon, pt.lon); maxLon = Math.max(maxLon, pt.lon);
            }
            centerNx = (Route.lonToWorldX(minLon, 0)
                    + Route.lonToWorldX(maxLon, 0)) / 512.0;
            centerNy = (Route.latToWorldY(minLat, 0)
                    + Route.latToWorldY(maxLat, 0)) / 512.0;
        }
        double world = worldSize(zoom);

        // OSM tiles at nearest integer zoom, drawn scaled so fractional
        // pinch zoom stays smooth and registered with the polyline.
        int tileZoom = (int) Math.round(Math.max(3f, Math.min(19f, zoom)));
        int tilesAcross = 1 << tileZoom;
        double tilePx = world / tilesAcross;
        int tx0 = Math.max(0, (int) Math.floor(
                (centerNx - (w / 2.0) / world) * tilesAcross));
        int ty0 = Math.max(0, (int) Math.floor(
                (centerNy - (h / 2.0) / world) * tilesAcross));
        int tx1 = Math.min(tilesAcross - 1, (int) Math.floor(
                (centerNx + (w / 2.0) / world) * tilesAcross));
        int ty1 = Math.min(tilesAcross - 1, (int) Math.floor(
                (centerNy + (h / 2.0) / world) * tilesAcross));
        RectF dest = new RectF();
        for (int tx = tx0; tx <= tx1; tx++)
            for (int ty = ty0; ty <= ty1; ty++) {
                Bitmap b = tile(tileZoom, tx, ty);
                if (b == null) continue;
                float left = (float) ((tx / (double) tilesAcross - centerNx)
                        * world + w / 2.0);
                float top = (float) ((ty / (double) tilesAcross - centerNy)
                        * world + h / 2.0);
                dest.set(left, top, left + (float) tilePx + 1,
                        top + (float) tilePx + 1);
                cv.drawBitmap(b, null, dest, p);
            }

        // Faint map-pin watermark (v0.1.56): above tiles, under the
        // route, low alpha — decoration only, line stays readable.
        {
            float d = getResources().getDisplayMetrics().density;
            float cx = 38 * d, cy = 34 * d, r = 16 * d;
            p.setStyle(Paint.Style.FILL);
            p.setColor(theme.primary);
            p.setAlpha(34);
            cv.drawCircle(cx, cy, r, p);
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeWidth(r * 1.15f);
            cv.drawLine(cx, cy + r * 0.4f, cx, cy + r * 1.9f, p);
            p.setColor(Color.WHITE);
            p.setAlpha(52);
            cv.drawCircle(cx, cy, r * 0.42f, p);
            p.setAlpha(255);
        }

        // route polyline with white casing, start/end markers.
        // Drawn as segments, not a Path (v0.1.47): a stroked Path can
        // silently vanish on some phone GPUs; drawLine cannot.
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
        for (int pass = 0; pass < 2; pass++) {
            p.setColor(pass == 0 ? Color.WHITE : theme.primary);
            p.setStrokeWidth(pass == 0 ? 18f : 11f);
            p.setPathEffect(null);
            for (int i = 1; i < points.size(); i++) {
                if (Route.isGap(points.get(i - 1), points.get(i))) continue;
                cv.drawLine(screenX(points.get(i - 1).lon, w),
                        screenY(points.get(i - 1).lat, h),
                        screenX(points.get(i).lon, w),
                        screenY(points.get(i).lat, h), p);
            }
        }
        // Gap jumps (pause/taxi, v0.1.49): dashed gray, never a solid
        // fake walking line; excluded from distance/speed too.
        p.setColor(Color.parseColor("#8A8A8A"));
        p.setStrokeWidth(7f);
        p.setPathEffect(new android.graphics.DashPathEffect(
                new float[]{18f, 14f}, 0));
        for (int i = 1; i < points.size(); i++) {
            if (!Route.isGap(points.get(i - 1), points.get(i))) continue;
            cv.drawLine(screenX(points.get(i - 1).lon, w),
                    screenY(points.get(i - 1).lat, h),
                    screenX(points.get(i).lon, w),
                    screenY(points.get(i).lat, h), p);
        }
        p.setPathEffect(null);
        p.setStyle(Paint.Style.FILL);
        marker(cv, points.get(0), w, h, Color.parseColor("#2E9E5B"));
        marker(cv, points.get(points.size() - 1), w, h,
                Color.parseColor("#D64550"));

        // attribution (required by OSM tile policy)
        p.setColor(Color.argb(200, 255, 255, 255));
        cv.drawRect(0, h - 30, 330, h, p);
        p.setColor(Color.parseColor("#333333"));
        p.setTextSize(20f);
        cv.drawText("© OpenStreetMap contributors", 8, h - 9, p);
    }

    private void marker(Canvas cv, Route.Point pt, int w, int h, int color) {
        float x = screenX(pt.lon, w), y = screenY(pt.lat, h);
        p.setColor(Color.WHITE);
        cv.drawCircle(x, y, 15f, p);
        p.setColor(color);
        cv.drawCircle(x, y, 11f, p);
    }
}
