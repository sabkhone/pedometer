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

    /** What the map UI should show (v0.1.30). Enabling the toggle used
     *  to show nothing anywhere until a finished route existed in the
     *  history tab — the owner turned the map on and saw no map. Every
     *  state now has plain Persian guidance and a next action. */
    public enum MapState {
        OFF, NO_PERMISSION, GPS_OFF, READY_NOT_COUNTING,
        WAITING_FIRST_POINT, RECORDING
    }

    public static MapState mapState(boolean enabled, boolean permission,
            boolean gpsOn, boolean counting, boolean recording, int points) {
        if (!enabled) return MapState.OFF;
        if (!permission) return MapState.NO_PERMISSION;
        if (!gpsOn) return MapState.GPS_OFF;
        if (recording && points > 0) return MapState.RECORDING;
        if (recording || counting) return MapState.WAITING_FIRST_POINT;
        return MapState.READY_NOT_COUNTING;
    }

    public static String guidanceFa(MapState s) {
        switch (s) {
            case OFF:
                return "ثبت مسیر خاموش است؛ از تنظیمات «ثبت مسیر روی نقشه» را روشن کن "
                        + "تا مسیر پیاده‌روی‌ات روی نقشه بیاید.";
            case NO_PERMISSION:
                return "ثبت مسیر روشن است، ولی اجازه موقعیت داده نشده؛ تا اجازه ندهی "
                        + "نقشه‌ای ثبت نمی‌شود. دکمه زیر را بزن و اجازه بده.";
            case GPS_OFF:
                return "ثبت مسیر روشن است، ولی موقعیت‌یاب (GPS) گوشی خاموش است؛ "
                        + "از تنظیمات گوشی روشنش کن تا مسیر روی نقشه بیاید. "
                        + "شمارش قدم بدون آن هم ادامه دارد.";
            case READY_NOT_COUNTING:
                return "ثبت مسیر روشن است ✅ شمارش را شروع کن و در فضای باز راه برو "
                        + "تا مسیرت همین‌جا روی نقشه بیاید.";
            case WAITING_FIRST_POINT:
                return "ثبت مسیر روشن است و دارد ثبت می‌کند ✅ در فضای باز راه برو؛ "
                        + "اولین نقطه موقعیت که برسد مسیرت روی نقشه می‌آید. "
                        + "داخل ساختمان GPS ضعیف است و ممکن است طول بکشد.";
            default:
                return "مسیرت دارد روی نقشه ثبت می‌شود ✅";
        }
    }

    // v0.1.59: 50 m accuracy cap + 3 m min-move starved real walks
    // indoors / weak GPS of points, so routes with >100 steps were
    // deleted for having <2 accepted points. Caps relaxed; the
    // first point may be rougher still so the map can start.
    public static final double MAX_ACCURACY_M = 100.0;
    public static final double FIRST_POINT_MAX_ACCURACY_M = 150.0;
    public static final double MIN_MOVE_M = 2.0;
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
        if (prev == null)
            return cand.accuracyM <= FIRST_POINT_MAX_ACCURACY_M;
        if (cand.accuracyM > MAX_ACCURACY_M) return false;
        long dtMs = cand.tsMs - prev.tsMs;
        if (dtMs <= 0) return false;
        double d = haversineM(prev.lat, prev.lon, cand.lat, cand.lon);
        if (d < MIN_MOVE_M) return false;
        return d / (dtMs / 1000.0) <= MAX_SPEED_MS;
    }

    // --- route gaps (v0.1.49): pause / taxi / lost GPS must not draw
    // a fake straight walking line or inflate distance/speed ---
    /** Long silence then a moved position = recording gap (paused,
     *  app killed, GPS lost): 3+ minutes and 40+ meters away. */
    public static final long GAP_TIME_MS = 180_000;
    public static final double GAP_MIN_MOVE_M = 40.0;
    /** Faster than any walk/run between two fixes over a real jump
     *  = vehicle segment (taxi/bus), even without a time silence. */
    public static final double GAP_SPEED_MS = 4.0; // 14.4 km/h
    public static final double GAP_JUMP_M = 80.0;

    /** Is the step from a to b a gap (not walked)? A rest in place
     *  (long time, barely moved) is not a gap; normal walking fixes
     *  (seconds apart, walking speed) never are. */
    public static boolean isGap(Point a, Point b) {
        if (a == null || b == null) return false;
        long dtMs = b.tsMs - a.tsMs;
        double d = haversineM(a.lat, a.lon, b.lat, b.lon);
        if (dtMs >= GAP_TIME_MS && d >= GAP_MIN_MOVE_M) return true;
        return dtMs > 0 && d >= GAP_JUMP_M
                && d / (dtMs / 1000.0) > GAP_SPEED_MS;
    }

    public static int gapCount(List<Point> points) {
        int n = 0;
        for (int i = 1; i < points.size(); i++)
            if (isGap(points.get(i - 1), points.get(i))) n++;
        return n;
    }

    /** Walked segments split at gaps; each segment is drawn solid,
     *  the jump between segments dashed (or omitted in GPX as a
     *  separate trkseg). Empty route = no segments. */
    public static java.util.List<java.util.List<Point>> segments(
            List<Point> points) {
        java.util.List<java.util.List<Point>> out =
                new java.util.ArrayList<>();
        java.util.List<Point> cur = null;
        for (int i = 0; i < points.size(); i++) {
            if (cur == null || isGap(points.get(i - 1), points.get(i))) {
                cur = new java.util.ArrayList<>();
                out.add(cur);
            }
            cur.add(points.get(i));
        }
        return out;
    }

    /** Walked distance: gap jumps (taxi ride, resumed elsewhere)
     *  never count toward the route distance. */
    public static double distanceM(List<Point> points) {
        double s = 0;
        for (int i = 1; i < points.size(); i++) {
            Point a = points.get(i - 1), b = points.get(i);
            if (!isGap(a, b)) s += haversineM(a.lat, a.lon, b.lat, b.lon);
        }
        return s;
    }

    /** Moving time: gap silences/rides excluded, so average speed
     *  reflects the walk itself. */
    public static long movingDurationMs(List<Point> points) {
        long s = 0;
        for (int i = 1; i < points.size(); i++) {
            Point a = points.get(i - 1), b = points.get(i);
            if (!isGap(a, b) && b.tsMs > a.tsMs) s += b.tsMs - a.tsMs;
        }
        return s;
    }

    /** Average walking speed km/h from points (gap-free distance /
     *  moving time); 0 when unknown (too few points / no duration),
     *  callers omit the speed then instead of showing a fake 0. */
    public static double avgSpeedKmh(List<Point> points) {
        long ms = movingDurationMs(points);
        if (points.size() < 2 || ms <= 0) return 0;
        return distanceM(points) / (ms / 1000.0) * 3.6;
    }

    /** Average speed km/h from stored session totals; 0 = unknown. */
    public static double avgSpeedKmh(double distanceM, long durationMs) {
        if (distanceM <= 0 || durationMs <= 0) return 0;
        return distanceM / (durationMs / 1000.0) * 3.6;
    }

    /** «سرعت متوسط: ۴٫۸ کیلومتر بر ساعت» (Persian digits, labeled). */
    public static String avgSpeedFa(double kmh) {
        return "سرعت متوسط: " + Fa.num(kmh, 1) + " کیلومتر بر ساعت";
    }

    /** Minimum for a finished route to be saved as a map (v0.1.48,
     *  owner-approved): shorter walks are noise in history. Existing
     *  saved routes are never touched by this gate. */
    public static final long MIN_SAVE_STEPS = 100;
    public static final double MIN_SAVE_DISTANCE_M = 50.0;

    /** User-adjustable minimum (settings «حداقل مسیر برای ذخیره
     *  نقشه»): 0 = off (any route with 2+ points saves), else the
     *  step minimum; distance minimum scales with it (100 قدم =
     *  ۵۰ متر, so 50 -> 25 m, 200 -> 100 m). Default 100. */
    public static final int[] MIN_SAVE_OPTIONS = {0, 50, 100, 200};
    public static final int DEFAULT_MIN_SAVE_STEPS = 100;

    public static int normalizeMinSaveSteps(int v) {
        for (int o : MIN_SAVE_OPTIONS) if (o == v) return v;
        return DEFAULT_MIN_SAVE_STEPS;
    }

    public static double minSaveDistanceM(int minSteps) {
        return normalizeMinSaveSteps(minSteps) * (MIN_SAVE_DISTANCE_M / MIN_SAVE_STEPS);
    }

    public static String minSaveLabelFa(int minSteps) {
        int v = normalizeMinSaveSteps(minSteps);
        return v == 0 ? "خاموش" : Fa.num(v) + " قدم";
    }

    /** Save gate with the user's minimum: at least 2 points, and
     *  EITHER the chosen step count OR its scaled distance (v0.1.54).
     *  The old AND gate discarded real walks over 100 steps when GPS
     *  distance stayed under 50 m (small area / weak GPS), and long
     *  GPS routes whose step session was split. steps < 0 means
     *  unknown (route recovered after a process kill, where the step
     *  count was never stored) — then the distance gate decides, so
     *  a real recovered walk is kept. */
    public static boolean shouldSaveRoute(long steps, double distanceM,
                                          int pointCount, int minSteps) {
        if (pointCount < 2) return false;
        int min = normalizeMinSaveSteps(minSteps);
        if (min == 0) return true;
        return steps >= min || distanceM >= minSaveDistanceM(min);
    }

    public static boolean shouldSaveRoute(long steps, double distanceM,
                                          int pointCount) {
        return shouldSaveRoute(steps, distanceM, pointCount,
                DEFAULT_MIN_SAVE_STEPS);
    }

    public static final String TOO_SHORT_FA =
            "مسیر خیلی کوتاه بود و ذخیره نشد";

    /** Why a finished route was discarded, plain Persian with the
     *  numbers (v0.1.59: every discard toasts + logs its reason —
     *  «نقشه ذخیره نشد» with no explanation is not acceptable). */
    public static String discardReasonFa(long steps, double distanceM,
                                         int pointCount, int minSteps) {
        if (pointCount < 2)
            return "مسیر ذخیره نشد؛ فقط " + Fa.num(pointCount)
                    + " نقطه موقعیت رسید (" + Fa.num(steps) + " قدم)؛ "
                    + "GPS ضعیف بود — در فضای باز راه برو تا نقطه‌ها برسند";
        return TOO_SHORT_FA + " (" + Fa.num(steps) + " قدم، "
                + Fa.num(Math.round(distanceM)) + " متر؛ برای ذخیره دست‌کم "
                + minSaveLabelFa(minSteps) + " یا "
                + Fa.num(Math.round(minSaveDistanceM(minSteps)))
                + " متر لازم است)";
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
        sb.append("<trk><name>").append(xmlEscape(name)).append("</name>");
        java.text.SimpleDateFormat fmt =
                new java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US);
        fmt.setTimeZone(java.util.TimeZone.getTimeZone("UTC"));
        // One trkseg per walked segment (v0.1.49): a gap (pause/taxi)
        // must not become a straight line in other map apps either.
        for (java.util.List<Point> seg : segments(points)) {
            sb.append("<trkseg>\n");
            for (Point p : seg) {
                sb.append(String.format(Locale.US,
                        "<trkpt lat=\"%.6f\" lon=\"%.6f\"><time>%s</time></trkpt>\n",
                        p.lat, p.lon, fmt.format(new java.util.Date(p.tsMs))));
            }
            sb.append("</trkseg>");
        }
        sb.append("</trk></gpx>\n");
        return sb.toString();
    }

    // --- route share (v0.1.31): «اشتراک» replaces the GPX button ---
    /** Share options in dialog order. Plain Persian labels, no jargon
     *  on the main button; GPX stays available as «فایل مسیر». */
    public enum ShareOption {
        IMAGE("📷 اشتراک عکس مسیر"),
        GALLERY("🖼️ ذخیره عکس در گالری"),
        GPX_FILE("📄 فایل مسیر (GPX)");
        public final String labelFa;
        ShareOption(String labelFa) { this.labelFa = labelFa; }
    }

    public static ShareOption[] shareOptions() {
        return new ShareOption[]{ShareOption.IMAGE, ShareOption.GALLERY,
                ShareOption.GPX_FILE};
    }

    /** Duration in plain Persian: «۴۵ دقیقه» / «۱ ساعت» / «۲ ساعت و ۵ دقیقه». */
    public static String durationFa(long minutes) {
        long m = Math.max(1, minutes);
        if (m < 60) return Fa.num(m) + " دقیقه";
        long h = m / 60, r = m % 60;
        if (r == 0) return Fa.num(h) + " ساعت";
        return Fa.num(h) + " ساعت و " + Fa.num(r) + " دقیقه";
    }

    /** Stat lines drawn on the share image / sent as share text.
     *  Steps line omitted when unknown (route recovered after a kill). */
    public static String[] shareStatLines(String dateFa, String distFa,
            long steps, long minutes) {
        return shareStatLines(dateFa, distFa, steps, minutes, 0);
    }

    /** With average speed (v0.1.49); speed line omitted when unknown
     *  (kmh <= 0) rather than showing a fake zero. */
    public static String[] shareStatLines(String dateFa, String distFa,
            long steps, long minutes, double avgSpeedKmh) {
        java.util.List<String> lines = new java.util.ArrayList<>();
        lines.add("📅 " + dateFa);
        lines.add("📏 مسافت: " + distFa);
        if (steps > 0) lines.add("👟 " + Fa.num(steps) + " قدم");
        lines.add("⏱️ مدت: " + durationFa(minutes));
        if (avgSpeedKmh > 0) lines.add("🚶 " + avgSpeedFa(avgSpeedKmh));
        return lines.toArray(new String[0]);
    }

    public static String shareTextFa(String dateFa, String distFa,
            long steps, long minutes) {
        return shareTextFa(dateFa, distFa, steps, minutes, 0);
    }

    public static String shareTextFa(String dateFa, String distFa,
            long steps, long minutes, double avgSpeedKmh) {
        StringBuilder sb = new StringBuilder("مسیر پیاده‌روی من 👟");
        for (String line : shareStatLines(dateFa, distFa, steps, minutes,
                avgSpeedKmh))
            sb.append("\n").append(line);
        sb.append("\n— قدم‌شمار sabkhone");
        return sb.toString();
    }

    /** Gallery/cache image file name for a route (ASCII, MediaStore-safe). */
    public static String shareImageName(long routeId) {
        return "pedometer-route-" + routeId + ".png";
    }

    // --- share card flow (v0.1.50): preview, optional own photo,
    // layout choice, then share/save. Owner saw this in another app:
    // ask whether to add a photo before sharing. ---
    public enum ShareCardLayout {
        MAP_TOP("🗺️ نقشه بالا"),
        PHOTO_TOP("📷 عکس بالا"),
        STATS_ONLY("🔢 فقط آمار");
        public final String labelFa;
        ShareCardLayout(String labelFa) { this.labelFa = labelFa; }
    }

    public static ShareCardLayout[] shareCardLayouts() {
        return ShareCardLayout.values();
    }

    /** Effective layout: «عکس بالا» without a photo falls back to the
     *  map so the card never renders an empty photo area. */
    public static ShareCardLayout effectiveLayout(ShareCardLayout chosen,
            boolean hasPhoto) {
        if (chosen == null) return ShareCardLayout.MAP_TOP;
        if (chosen == ShareCardLayout.PHOTO_TOP && !hasPhoto)
            return ShareCardLayout.MAP_TOP;
        return chosen;
    }

    /** Photo button label by state: add vs change. */
    public static String photoButtonFa(boolean hasPhoto) {
        return hasPhoto ? "🖼️ عوض کردن عکس" : "🖼️ افزودن عکس از گالری";
    }

    public static final String SHARE_CARD_ASK_FA =
            "می‌خواهی عکسی از مسیرت هم روی کارت باشد؟ "
            + "از گالری انتخاب کن یا با دوربین بگیر؛ بدون عکس هم کارت کامل است.";

    /** Card stat lines: date, distance, steps, duration, average
     *  speed, calories. Unknown values (steps<=0, speed<=0,
     *  calories<=0) are omitted, never shown as fake zeros. */
    public static String[] cardStatLines(String dateFa, String distFa,
            long steps, long minutes, double avgSpeedKmh, double calories) {
        java.util.List<String> lines = new java.util.ArrayList<>();
        lines.add("📅 " + dateFa);
        lines.add("📏 مسافت: " + distFa);
        if (steps > 0) lines.add("👟 " + Fa.num(steps) + " قدم");
        lines.add("⏱️ مدت: " + durationFa(minutes));
        if (avgSpeedKmh > 0) lines.add("🚶 " + avgSpeedFa(avgSpeedKmh));
        if (calories > 0)
            lines.add("🔥 کالری سوخته: " + Fa.num(calories, 0) + " کالری");
        return lines.toArray(new String[0]);
    }

    /** Project route points into a w x h thumbnail box (pure, tested):
     *  longitude scaled by cos(latitude) so the shape is not stretched,
     *  aspect preserved, centered, pad px margin. One point = center.
     *  Drawn locally on canvas — no tiles, no network (v0.1.30). */
    public static float[][] thumbnailPoints(List<Point> points,
            int w, int h, int pad) {
        float[][] out = new float[points.size()][2];
        if (points.isEmpty() || w <= 0 || h <= 0) return out;
        double minLat = 90, maxLat = -90, minLon = 180, maxLon = -180;
        for (Point p : points) {
            minLat = Math.min(minLat, p.lat); maxLat = Math.max(maxLat, p.lat);
            minLon = Math.min(minLon, p.lon); maxLon = Math.max(maxLon, p.lon);
        }
        if (maxLat == minLat && maxLon == minLon) {
            for (int i = 0; i < points.size(); i++) {
                out[i][0] = w / 2f; out[i][1] = h / 2f;
            }
            return out;
        }
        double cosLat = Math.max(0.2,
                Math.cos(Math.toRadians((minLat + maxLat) / 2)));
        double spanX = Math.max(1e-9, (maxLon - minLon) * cosLat);
        double spanY = Math.max(1e-9, maxLat - minLat);
        double scale = Math.min((w - 2.0 * pad) / spanX,
                (h - 2.0 * pad) / spanY);
        double drawnW = spanX * scale, drawnH = spanY * scale;
        double offX = (w - drawnW) / 2, offY = (h - drawnH) / 2;
        for (int i = 0; i < points.size(); i++) {
            Point p = points.get(i);
            out[i][0] = (float) (offX + (p.lon - minLon) * cosLat * scale);
            out[i][1] = (float) (offY + (maxLat - p.lat) * scale);
        }
        return out;
    }

    // --- route carousel (v0.1.32): many routes made history endless ---
    /** Routes rendered per batch in the horizontal slider. Rendering all
     *  (each loads its points for the thumbnail) made history open slow
     *  and the page never reach its end; batches keep both bounded. */
    public static final int ROUTE_BATCH = 10;

    /** End index (exclusive) of the next render batch. */
    public static int routeBatchEnd(int total, int rendered) {
        if (total <= 0) return 0;
        int r = Math.max(0, Math.min(rendered, total));
        return Math.min(total, r + ROUTE_BATCH);
    }

    /** «مسیر ۳ از ۵۰» position indicator (index is 0-based). */
    public static String routePositionFa(int index, int total) {
        if (total <= 0) return "";
        int i = Math.max(0, Math.min(index, total - 1));
        return "مسیر " + Fa.num(i + 1) + " از " + Fa.num(total);
    }

    /** Index of the carousel card whose center is nearest the viewport
     *  center; -1 when there are no cards. */
    public static int routeIndexFromCenters(int[] centers, int viewportCenter) {
        if (centers == null || centers.length == 0) return -1;
        int best = 0;
        for (int i = 1; i < centers.length; i++)
            if (Math.abs(centers[i] - viewportCenter)
                    < Math.abs(centers[best] - viewportCenter)) best = i;
        return best;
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

    // --- map gesture math (v0.1.30 pinch/drag) ---
    public static final float MIN_MAP_ZOOM = 3f, MAX_MAP_ZOOM = 19f;

    public static float clampMapZoom(float z) {
        return Math.max(MIN_MAP_ZOOM, Math.min(MAX_MAP_ZOOM, z));
    }

    /** Pinch: scaleFactor 2 = one zoom level in, 0.5 = one out. */
    public static float zoomAfterPinch(float zoom, float scaleFactor) {
        if (scaleFactor <= 0) return clampMapZoom(zoom);
        return clampMapZoom(zoom
                + (float) (Math.log(scaleFactor) / Math.log(2)));
    }

    /** Drag pan in normalized world coords: dragging right moves the
     *  map right, so the center moves left. Clamped to the world. */
    public static double panCenter(double center, double dragPx,
            double worldSizePx) {
        if (worldSizePx <= 0) return center;
        return Math.max(0, Math.min(1, center - dragPx / worldSizePx));
    }

    /** Fractional zoom at which the route bounds fill ~78% of the
     *  tighter viewport axis (v0.1.47). Integer fitZoom capped at 17
     *  left a short route (a few dozen meters) as a sub-marker speck
     *  on the full map — the owner saw only the red end dot, no line,
     *  while the thumbnail (which always fills its box) was correct.
     *  Fractional fit up to 19 makes even a tiny triangle fill the
     *  map like the thumbnail does. */
    public static float fitZoomFloat(List<Point> points, int w, int h) {
        if (points.isEmpty() || w <= 0 || h <= 0) return MIN_MAP_ZOOM;
        double minLat = 90, maxLat = -90, minLon = 180, maxLon = -180;
        for (Point p : points) {
            minLat = Math.min(minLat, p.lat); maxLat = Math.max(maxLat, p.lat);
            minLon = Math.min(minLon, p.lon); maxLon = Math.max(maxLon, p.lon);
        }
        double spanX0 = Math.abs(lonToWorldX(maxLon, 0)
                - lonToWorldX(minLon, 0)); // px at zoom 0
        double spanY0 = Math.abs(latToWorldY(minLat, 0)
                - latToWorldY(maxLat, 0));
        double z = 21;
        if (spanX0 > 1e-9)
            z = Math.min(z, Math.log(0.78 * w / spanX0) / Math.log(2));
        if (spanY0 > 1e-9)
            z = Math.min(z, Math.log(0.78 * h / spanY0) / Math.log(2));
        if (spanX0 <= 1e-9 && spanY0 <= 1e-9) z = 18;
        // fit may pass the tile zoom cap (19): tiles are drawn scaled
        // up, slightly soft, but the route fills the map (v0.1.47)
        return Math.max(MIN_MAP_ZOOM, Math.min(21f, (float) z));
    }

    /** Route points projected to screen px for a fitted map of w x h
     *  (same math RouteMapView draws with): bounds centered, route
     *  filling the viewport. Pure, so the «only a red dot» regression
     *  is testable without a phone. */
    public static float[][] mapFitPoints(List<Point> points, int w, int h) {
        float[][] out = new float[points.size()][2];
        if (points.isEmpty() || w <= 0 || h <= 0) return out;
        double minLat = 90, maxLat = -90, minLon = 180, maxLon = -180;
        for (Point p : points) {
            minLat = Math.min(minLat, p.lat); maxLat = Math.max(maxLat, p.lat);
            minLon = Math.min(minLon, p.lon); maxLon = Math.max(maxLon, p.lon);
        }
        double centerNx = (lonToWorldX(minLon, 0)
                + lonToWorldX(maxLon, 0)) / 512.0;
        double centerNy = (latToWorldY(minLat, 0)
                + latToWorldY(maxLat, 0)) / 512.0;
        double world = 256.0 * Math.pow(2, fitZoomFloat(points, w, h));
        for (int i = 0; i < points.size(); i++) {
            Point p = points.get(i);
            out[i][0] = (float) ((lonToWorldX(p.lon, 0) / 256.0 - centerNx)
                    * world + w / 2.0);
            out[i][1] = (float) ((latToWorldY(p.lat, 0) / 256.0 - centerNy)
                    * world + h / 2.0);
        }
        return out;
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
