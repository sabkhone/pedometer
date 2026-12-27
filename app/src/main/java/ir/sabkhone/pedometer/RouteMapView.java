package ir.sabkhone.pedometer;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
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
 *  is drawn schematically on a plain themed background, never blank. */
public class RouteMapView extends View {
    private List<Route.Point> points;
    private final Themes.Theme theme;
    private int zoom = -1; // fitted on first layout
    private final Map<String, Bitmap> tiles = new HashMap<>();
    private final Set<String> fetching = new HashSet<>();
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);

    public RouteMapView(Context c, List<Route.Point> points, Themes.Theme theme) {
        super(c);
        this.points = points;
        this.theme = theme;
    }

    /** Live route: replace points as new ones arrive; refit zoom
     *  only while there is at most one point (first fix centers map). */
    public void setPoints(List<Route.Point> pts) {
        if (points.size() <= 1 && pts.size() > 1) zoom = -1;
        points = pts;
        invalidate();
    }

    public void zoomBy(int delta) {
        if (zoom < 0) return;
        zoom = Math.max(3, Math.min(19, zoom + delta));
        invalidate();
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
                            "sabkhone-pedometer/0.1.6 (Android; github.com/sabkhone/pedometer)");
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

    @Override protected void onDraw(Canvas cv) {
        int w = getWidth(), h = getHeight();
        cv.drawColor(theme.bg);
        if (points.isEmpty()) return;
        if (zoom < 0) zoom = Route.fitZoom(points, w, h, 3, 17);
        double minLat = 90, maxLat = -90, minLon = 180, maxLon = -180;
        for (Route.Point pt : points) {
            minLat = Math.min(minLat, pt.lat); maxLat = Math.max(maxLat, pt.lat);
            minLon = Math.min(minLon, pt.lon); maxLon = Math.max(maxLon, pt.lon);
        }
        double centerX = (Route.lonToWorldX(minLon, zoom) + Route.lonToWorldX(maxLon, zoom)) / 2;
        double centerY = (Route.latToWorldY(minLat, zoom) + Route.latToWorldY(maxLat, zoom)) / 2;
        double originX = centerX - w / 2.0, originY = centerY - h / 2.0;

        // OSM tiles covering the viewport (cached; missing = plain bg)
        int maxTile = (1 << zoom) - 1;
        int tx0 = Math.max(0, (int) Math.floor(originX / 256));
        int ty0 = Math.max(0, (int) Math.floor(originY / 256));
        int tx1 = Math.min(maxTile, (int) Math.floor((originX + w) / 256));
        int ty1 = Math.min(maxTile, (int) Math.floor((originY + h) / 256));
        for (int tx = tx0; tx <= tx1; tx++)
            for (int ty = ty0; ty <= ty1; ty++) {
                Bitmap b = tile(zoom, tx, ty);
                if (b != null)
                    cv.drawBitmap(b, (float) (tx * 256 - originX),
                            (float) (ty * 256 - originY), p);
            }

        // route polyline with white casing, start/end markers
        Path path = new Path();
        for (int i = 0; i < points.size(); i++) {
            float x = (float) (Route.lonToWorldX(points.get(i).lon, zoom) - originX);
            float y = (float) (Route.latToWorldY(points.get(i).lat, zoom) - originY);
            if (i == 0) path.moveTo(x, y); else path.lineTo(x, y);
        }
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
        p.setColor(Color.WHITE);
        p.setStrokeWidth(13f);
        cv.drawPath(path, p);
        p.setColor(theme.primary);
        p.setStrokeWidth(8f);
        cv.drawPath(path, p);
        p.setStyle(Paint.Style.FILL);
        marker(cv, points.get(0), originX, originY, Color.parseColor("#2E9E5B"));
        marker(cv, points.get(points.size() - 1), originX, originY,
                Color.parseColor("#D64550"));

        // attribution (required by OSM tile policy)
        p.setColor(Color.argb(200, 255, 255, 255));
        cv.drawRect(0, h - 30, 330, h, p);
        p.setColor(Color.parseColor("#333333"));
        p.setTextSize(20f);
        cv.drawText("© OpenStreetMap contributors", 8, h - 9, p);
    }

    private void marker(Canvas cv, Route.Point pt, double originX, double originY, int color) {
        float x = (float) (Route.lonToWorldX(pt.lon, zoom) - originX);
        float y = (float) (Route.latToWorldY(pt.lat, zoom) - originY);
        p.setColor(Color.WHITE);
        cv.drawCircle(x, y, 15f, p);
        p.setColor(color);
        cv.drawCircle(x, y, 11f, p);
    }
}
