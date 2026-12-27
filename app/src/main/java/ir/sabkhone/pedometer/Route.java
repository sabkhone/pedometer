package ir.sabkhone.pedometer;

import java.util.List;
import java.util.Locale;

/** GPS route logic: filtering, haversine distance, GPX export and
 *  Web-Mercator tile math. Pure logic, unit-tested. Routes are recorded
 *  only when the user opts in, stored only on the phone, and excluded
 *  from the JSON backup (a backup file must not carry home location). */
public final class Route {
    private Route() {}

    public static final class Point {
        public final double lat, lon, accuracyM;
        public final long tsMs;
        public Point(double lat, double lon, long tsMs, double accuracyM) {
            this.lat = lat; this.lon = lon; this.tsMs = tsMs; this.accuracyM = accuracyM;
        }
    }

    public static final class Session {
        public long id, startMs, endMs, steps;
        public double distanceM;
        public int pointCount;
    }

    public static final double MAX_ACCURACY_M = 50.0;
    public static final double MIN_MOVE_M = 3.0;
    public static final double MAX_SPEED_MS = 12.0; // ~43 km/h sanity cap

    /** Great-circle distance in meters. */
    public static double haversineM(double lat1, double lon1, double lat2, double lon2) {
        double r = 6371000.0;
        double dLat = Math.toRadians(lat2 - lat1);
        double dLon = Math.toRadians(lon2 - lon1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                * Math.sin(dLon / 2) * Math.sin(dLon / 2);
        return 2 * r * Math.asin(Math.min(1, Math.sqrt(a)));
    }

    /** Accept a candidate point after prev (null prev = first point):
     *  drops poor accuracy, duplicates/too-close and impossible jumps. */
    public static boolean accept(Point prev, Point cand) {
        if (cand == null || Math.abs(cand.lat) > 90 || Math.abs(cand.lon) > 180) return false;
        if (cand.accuracyM > MAX_ACCURACY_M) return false;
        if (prev == null) return true;
        long dtMs = cand.tsMs - prev.tsMs;
        if (dtMs <= 0) return false;
        double d = haversineM(prev.lat, prev.lon, cand.lat, cand.lon);
        if (d < MIN_MOVE_M) return false;
        return d / (dtMs / 1000.0) <= MAX_SPEED_MS;
    }

    public static double distanceM(List<Point> points) {
        double s = 0;
        for (int i = 1; i < points.size(); i++) {
            Point a = points.get(i - 1), b = points.get(i);
            s += haversineM(a.lat, a.lon, b.lat, b.lon);
        }
        return s;
    }

    public static long durationMs(List<Point> points) {
        if (points.size() < 2) return 0;
        return points.get(points.size() - 1).tsMs - points.get(0).tsMs;
    }

    private static String xmlEscape(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("\"", "&quot;").replace("'", "&apos;");
    }

    /** Standard GPX 1.1 track (manual export is the only way routes leave). */
    public static String toGpx(String name, List<Point> points) {
        StringBuilder sb = new StringBuilder();
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n");
        sb.append("<gpx version=\"1.1\" creator=\"sabkhone pedometer\"")
          .append(" xmlns=\"http://www.topografix.com/GPX/1/1\">\n");
        sb.append("<trk><name>").append(xmlEscape(name)).append("</name><trkseg>\n");
        java.text.SimpleDateFormat fmt =
                new java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US);
        fmt.setTimeZone(java.util.TimeZone.getTimeZone("UTC"));
        for (Point p : points) {
            sb.append(String.format(Locale.US,
                    "<trkpt lat=\"%.6f\" lon=\"%.6f\"><time>%s</time></trkpt>\n",
                    p.lat, p.lon, fmt.format(new java.util.Date(p.tsMs))));
        }
        sb.append("</trkseg></trk></gpx>\n");
        return sb.toString();
    }

    // --- Web-Mercator / OSM tile math ---
    public static double lonToWorldX(double lon, int zoom) {
        return (lon + 180.0) / 360.0 * (256.0 * (1 << zoom));
    }

    public static double latToWorldY(double lat, int zoom) {
        double clamped = Math.max(-85.05112878, Math.min(85.05112878, lat));
        double rad = Math.toRadians(clamped);
        double y = (1 - Math.log(Math.tan(rad) + 1 / Math.cos(rad)) / Math.PI) / 2;
        return y * (256.0 * (1 << zoom));
    }

    /** Highest zoom (<= maxZoom) at which all points fit in w x h pixels
     *  with padding; at least minZoom. */
    public static int fitZoom(List<Point> points, int w, int h, int minZoom, int maxZoom) {
        if (points.isEmpty() || w <= 0 || h <= 0) return minZoom;
        double minLat = 90, maxLat = -90, minLon = 180, maxLon = -180;
        for (Point p : points) {
            minLat = Math.min(minLat, p.lat); maxLat = Math.max(maxLat, p.lat);
            minLon = Math.min(minLon, p.lon); maxLon = Math.max(maxLon, p.lon);
        }
        for (int z = maxZoom; z > minZoom; z--) {
            double dx = Math.abs(lonToWorldX(maxLon, z) - lonToWorldX(minLon, z));
            double dy = Math.abs(latToWorldY(minLat, z) - latToWorldY(maxLat, z));
            if (dx <= w * 0.84 && dy <= h * 0.84) return z;
        }
        return minZoom;
    }
}
