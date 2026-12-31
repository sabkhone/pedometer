package ir.sabkhone.pedometer;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Local-only storage (SQLite on the phone). Nothing leaves the device
 *  unless the user explicitly presses a backup button. */
public final class Db extends SQLiteOpenHelper {
    private static Db instance;

    public static synchronized Db get(Context ctx) {
        if (instance == null) instance = new Db(ctx.getApplicationContext());
        return instance;
    }

    private Db(Context ctx) { super(ctx, "pedometer.db", null, 7); }

    @Override public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE profile(id INTEGER PRIMARY KEY CHECK(id=1),"
                + " male INTEGER, heightCm REAL, weightKg REAL, age INTEGER, targetWeightKg REAL DEFAULT 0)");
        db.execSQL("CREATE TABLE days(epochDay INTEGER PRIMARY KEY, steps INTEGER)");
        db.execSQL("CREATE TABLE IF NOT EXISTS hours(epochDay INTEGER, hour INTEGER,"
                + " steps INTEGER, PRIMARY KEY(epochDay, hour))");
        db.execSQL("CREATE TABLE IF NOT EXISTS heart(ts INTEGER, bpm INTEGER)");
        createRouteTables(db);
        createCounterStateTable(db);
    }

    /** Persisted TYPE_STEP_COUNTER baseline (v6): lets a restarted
     *  service recover steps counted by hardware while the process was
     *  dead. recoverable=0 when counting was stopped on purpose. */
    private static void createCounterStateTable(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE IF NOT EXISTS counter_state(id INTEGER PRIMARY KEY"
                + " CHECK(id=1), baseline REAL, epochDay INTEGER, recoverable INTEGER)");
    }

    private static void createRouteTables(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE IF NOT EXISTS routes(id INTEGER PRIMARY KEY AUTOINCREMENT,"
                + " startMs INTEGER, endMs INTEGER, steps INTEGER, distanceM REAL)");
        db.execSQL("CREATE TABLE IF NOT EXISTS route_points(routeId INTEGER, lat REAL,"
                + " lon REAL, ts INTEGER, accuracy REAL)");
        // v7: altitude (v0.1.74) — smoothed altitude per point plus a
        // stored per-route summary; NULL = no real altitude, never 0.
        for (String sql : new String[]{
                "ALTER TABLE route_points ADD COLUMN altitude REAL",
                "ALTER TABLE routes ADD COLUMN altStart REAL",
                "ALTER TABLE routes ADD COLUMN altEnd REAL",
                "ALTER TABLE routes ADD COLUMN altMin REAL",
                "ALTER TABLE routes ADD COLUMN altMax REAL",
                "ALTER TABLE routes ADD COLUMN altAscent REAL",
                "ALTER TABLE routes ADD COLUMN altCount INTEGER DEFAULT 0"})
            try { db.execSQL(sql); } catch (Exception ignored) {}
    }

    @Override public void onUpgrade(SQLiteDatabase db, int o, int n) {
        // v2: hourly buckets (past days honestly have no hourly data)
        db.execSQL("CREATE TABLE IF NOT EXISTS hours(epochDay INTEGER, hour INTEGER,"
                + " steps INTEGER, PRIMARY KEY(epochDay, hour))");
        db.execSQL("CREATE TABLE IF NOT EXISTS heart(ts INTEGER, bpm INTEGER)");
        // v4: optional target weight; existing profile/steps are kept
        try { db.execSQL("ALTER TABLE profile ADD COLUMN targetWeightKg REAL DEFAULT 0"); }
        catch (Exception ignored) { /* column already there */ }
        // v5: GPS routes (local only, never in JSON backup)
        createRouteTables(db);
        // v6: persisted step-counter baseline for restart recovery
        createCounterStateTable(db);
    }

    public synchronized void addHeartRate(int bpm) {
        if (bpm < 30 || bpm > 220) return;
        ContentValues v = new ContentValues();
        v.put("ts", System.currentTimeMillis());
        v.put("bpm", bpm);
        getWritableDatabase().insert("heart", null, v);
    }

    /** Heart-rate samples [tsMs, bpm] since the given time, oldest first. */
    public java.util.List<long[]> heartRatesSince(long sinceMs) {
        java.util.List<long[]> out = new ArrayList<>();
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT ts,bpm FROM heart WHERE ts>=? ORDER BY ts",
                new String[]{String.valueOf(sinceMs)});
        try { while (c.moveToNext()) out.add(new long[]{c.getLong(0), c.getLong(1)}); }
        finally { c.close(); }
        return out;
    }

    public Profile loadProfile() {
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT male,heightCm,weightKg,age,targetWeightKg FROM profile WHERE id=1", null);
        try {
            if (c.moveToFirst()) {
                Profile p = new Profile(c.getInt(0) == 1, c.getDouble(1), c.getDouble(2), c.getInt(3));
                p.targetWeightKg = c.isNull(4) ? 0 : c.getDouble(4);
                return p;
            }
        } finally { c.close(); }
        return null;
    }

    public void saveProfile(Profile p) {
        ContentValues v = new ContentValues();
        v.put("id", 1); v.put("male", p.male ? 1 : 0);
        v.put("heightCm", p.heightCm); v.put("weightKg", p.weightKg); v.put("age", p.age);
        v.put("targetWeightKg", p.targetWeightKg);
        getWritableDatabase().insertWithOnConflict("profile", null, v,
                SQLiteDatabase.CONFLICT_REPLACE);
    }

    public synchronized long addSteps(long epochDay, long delta) {
        SQLiteDatabase db = getWritableDatabase();
        long cur = stepsOn(epochDay);
        ContentValues v = new ContentValues();
        v.put("epochDay", epochDay); v.put("steps", cur + delta);
        db.insertWithOnConflict("days", null, v, SQLiteDatabase.CONFLICT_REPLACE);
        int hour = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY);
        long[] hours = hoursOn(epochDay);
        ContentValues hv = new ContentValues();
        hv.put("epochDay", epochDay); hv.put("hour", hour);
        hv.put("steps", hours[hour] + delta);
        db.insertWithOnConflict("hours", null, hv, SQLiteDatabase.CONFLICT_REPLACE);
        return cur + delta;
    }

    /** Hourly step buckets for a day (24 entries; zeros when not recorded). */
    public long[] hoursOn(long epochDay) {
        long[] out = new long[24];
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT hour,steps FROM hours WHERE epochDay=?",
                new String[]{String.valueOf(epochDay)});
        try {
            while (c.moveToNext()) {
                int h = c.getInt(0);
                if (h >= 0 && h < 24) out[h] = c.getLong(1);
            }
        } finally { c.close(); }
        return out;
    }

    /** Zero one day's steps and its hourly buckets (reset-to-zero button).
     *  Other days are untouched. */
    public synchronized void resetDay(long epochDay) {
        SQLiteDatabase db = getWritableDatabase();
        ContentValues v = new ContentValues();
        v.put("epochDay", epochDay); v.put("steps", 0);
        db.insertWithOnConflict("days", null, v, SQLiteDatabase.CONFLICT_REPLACE);
        db.delete("hours", "epochDay=?", new String[]{String.valueOf(epochDay)});
        // a reset while counting is stopped must not let a later restart
        // recover steps from before the reset
        ContentValues cv = new ContentValues();
        cv.put("recoverable", 0);
        db.update("counter_state", cv, "id=1", null);
    }

    /** Save the step-counter baseline. recoverable only while counting
     *  was left on (process death), never after a deliberate stop. */
    public synchronized void saveCounterState(float baseline, long epochDay,
                                              boolean recoverable) {
        ContentValues v = new ContentValues();
        v.put("id", 1); v.put("baseline", baseline);
        v.put("epochDay", epochDay); v.put("recoverable", recoverable ? 1 : 0);
        getWritableDatabase().insertWithOnConflict("counter_state", null, v,
                SQLiteDatabase.CONFLICT_REPLACE);
    }

    /** {baseline, epochDay, recoverable?1:0}; baseline -1 when absent. */
    public synchronized float[] counterState() {
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT baseline,epochDay,recoverable FROM counter_state WHERE id=1",
                null);
        try {
            if (c.moveToFirst())
                return new float[]{c.getFloat(0), c.getLong(1), c.getInt(2)};
        } finally { c.close(); }
        return new float[]{-1, -1, 0};
    }

    /** Add steps AND persist the new counter baseline in one transaction,
     *  so a kill between the two can neither lose nor double-count steps. */
    public synchronized long addStepsWithBaseline(long epochDay, long delta,
                                                  float baseline) {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            long total = addSteps(epochDay, delta);
            ContentValues v = new ContentValues();
            v.put("id", 1); v.put("baseline", baseline);
            v.put("epochDay", epochDay); v.put("recoverable", 1);
            db.insertWithOnConflict("counter_state", null, v,
                    SQLiteDatabase.CONFLICT_REPLACE);
            db.setTransactionSuccessful();
            return total;
        } finally { db.endTransaction(); }
    }

    /** Reset today from the running service: the in-memory baseline stays
     *  valid (delta counting), so keep it recoverable. */
    public synchronized void resetDayKeepingBaseline(long epochDay,
                                                     float baseline,
                                                     boolean recoverable) {
        resetDay(epochDay);
        saveCounterState(baseline, epochDay, recoverable && baseline >= 0);
    }

    /** If today's day row is missing/zero but hourly buckets hold steps
     *  (lost write around an update/kill), restore the day row from the
     *  hours. A deliberate reset clears hours too, so this can never
     *  resurrect reset steps. Returns restored steps, 0 when nothing
     *  needed restoring. */
    public synchronized long restoreDayFromHours(long epochDay) {
        long day = stepsOn(epochDay);
        long hours = 0;
        for (long h : hoursOn(epochDay)) hours += h;
        long recovered = Features.recoveredTodaySteps(day, hours);
        if (recovered <= day) return 0;
        ContentValues v = new ContentValues();
        v.put("epochDay", epochDay); v.put("steps", recovered);
        getWritableDatabase().insertWithOnConflict("days", null, v,
                SQLiteDatabase.CONFLICT_REPLACE);
        return recovered;
    }

    public long stepsOn(long epochDay) {
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT steps FROM days WHERE epochDay=?",
                new String[]{String.valueOf(epochDay)});
        try { return c.moveToFirst() ? c.getLong(0) : 0; } finally { c.close(); }
    }

    public Map<Long, Long> allDays() {
        List<long[]> rows = new ArrayList<>();
        Cursor c = getReadableDatabase().rawQuery("SELECT epochDay,steps FROM days", null);
        try {
            while (c.moveToNext()) rows.add(new long[]{c.getLong(0), c.getLong(1)});
        } finally { c.close(); }
        return Stats.toMap(rows);
    }

    // --- GPS routes (local only; excluded from backup on purpose) ---
    public synchronized long startRoute(long startMs) {
        ContentValues v = new ContentValues();
        v.put("startMs", startMs); v.put("endMs", 0); v.put("steps", 0); v.put("distanceM", 0);
        return getWritableDatabase().insert("routes", null, v);
    }

    public synchronized void addRoutePoint(long routeId, Route.Point pt) {
        ContentValues v = new ContentValues();
        v.put("routeId", routeId); v.put("lat", pt.lat); v.put("lon", pt.lon);
        v.put("ts", pt.tsMs); v.put("accuracy", pt.accuracyM);
        if (Altitude.plausible(pt.altitudeM)) v.put("altitude", pt.altitudeM);
        else v.putNull("altitude");
        getWritableDatabase().insert("route_points", null, v);
    }

    /** Persist in-progress totals (v0.1.59) so a route killed
     *  mid-recording recovers with its real step count instead of
     *  being judged by GPS distance alone and deleted. */
    public synchronized void updateRouteProgress(long routeId, long steps,
                                                 double distanceM) {
        updateRouteProgress(routeId, steps, distanceM, null);
    }

    public synchronized void updateRouteProgress(long routeId, long steps,
            double distanceM, Altitude.Summary alt) {
        ContentValues v = new ContentValues();
        v.put("steps", steps); v.put("distanceM", distanceM);
        putAltitude(v, alt);
        getWritableDatabase().update("routes", v, "id=? AND endMs=0",
                new String[]{String.valueOf(routeId)});
    }

    public synchronized void finishRoute(long routeId, long endMs, long steps, double distanceM) {
        finishRoute(routeId, endMs, steps, distanceM, null);
    }

    public synchronized void finishRoute(long routeId, long endMs, long steps,
            double distanceM, Altitude.Summary alt) {
        ContentValues v = new ContentValues();
        v.put("endMs", endMs); v.put("steps", steps); v.put("distanceM", distanceM);
        putAltitude(v, alt);
        getWritableDatabase().update("routes", v, "id=?",
                new String[]{String.valueOf(routeId)});
    }

    private static void putAltitude(ContentValues v, Altitude.Summary alt) {
        if (alt == null || !alt.hasData()) return; // keep NULLs: no data
        v.put("altStart", alt.start); v.put("altEnd", alt.end);
        v.put("altMin", alt.min); v.put("altMax", alt.max);
        v.put("altAscent", alt.ascentM); v.put("altCount", alt.count);
    }

    private static Altitude.Summary readAltitude(Cursor c, int startCol) {
        Altitude.Summary a = new Altitude.Summary();
        if (c.isNull(startCol)) return a;
        a.start = c.getDouble(startCol); a.end = c.getDouble(startCol + 1);
        a.min = c.getDouble(startCol + 2); a.max = c.getDouble(startCol + 3);
        a.ascentM = c.getDouble(startCol + 4);
        a.count = c.isNull(startCol + 5) ? 1 : c.getInt(startCol + 5);
        return a;
    }

    public java.util.List<Route.Session> routes() {
        java.util.List<Route.Session> out = new ArrayList<>();
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT r.id,r.startMs,r.endMs,r.steps,r.distanceM,"
                + "(SELECT COUNT(*) FROM route_points WHERE routeId=r.id),"
                + "r.altStart,r.altEnd,r.altMin,r.altMax,r.altAscent,r.altCount "
                + "FROM routes r WHERE r.endMs>0 ORDER BY r.startMs DESC", null);
        try {
            while (c.moveToNext()) {
                Route.Session s = new Route.Session();
                s.id = c.getLong(0); s.startMs = c.getLong(1); s.endMs = c.getLong(2);
                s.steps = c.getLong(3); s.distanceM = c.getDouble(4);
                s.pointCount = c.getInt(5);
                s.altitude = readAltitude(c, 6);
                if (s.pointCount >= 2) out.add(s);
            }
        } finally { c.close(); }
        return out;
    }

    /** The in-progress route (endMs=0), newest first, or -1. The live
     *  map reads this so a recording route is visible before it ends. */
    public synchronized long activeRouteId() {
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT id FROM routes WHERE endMs=0 ORDER BY startMs DESC LIMIT 1",
                null);
        try { return c.moveToNext() ? c.getLong(0) : -1; }
        finally { c.close(); }
    }

    /** Routes left unfinished by a process kill mid-recording would stay
     *  invisible forever (routes() filters endMs>0). Finish the ones
     *  with enough points (distance real, steps unknown = 0), delete
     *  the rest. Called before a new route starts. Returns how many
     *  were recovered into history. */
    public synchronized int recoverStaleRoutes(long nowMs, int minSteps) {
        java.util.List<long[]> stale = new ArrayList<>();
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT id,steps FROM routes WHERE endMs=0", null);
        try {
            while (c.moveToNext())
                stale.add(new long[]{c.getLong(0), c.getLong(1)});
        } finally { c.close(); }
        int recovered = 0;
        for (long[] row : stale) {
            long id = row[0];
            // v0.1.59: stored in-progress steps decide too (either
            // steps or distance enough, same OR gate as live close);
            // older rows with 0 steps fall back to distance only
            long steps = row[1] > 0 ? row[1] : -1;
            java.util.List<Route.Point> pts = routePoints(id);
            if (Route.shouldSaveRoute(steps, Route.distanceM(pts), pts.size(), minSteps)) {
                java.util.List<Double> alts = new ArrayList<>();
                for (Route.Point pt : pts) alts.add(pt.altitudeM);
                finishRoute(id, pts.get(pts.size() - 1).tsMs,
                        Math.max(0, steps), Route.distanceM(pts),
                        Altitude.summarize(alts));
                recovered++;
            } else deleteRoute(id);
        }
        return recovered;
    }

    public java.util.List<Route.Point> routePoints(long routeId) {
        java.util.List<Route.Point> out = new ArrayList<>();
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT lat,lon,ts,accuracy,altitude FROM route_points WHERE routeId=? ORDER BY ts",
                new String[]{String.valueOf(routeId)});
        try {
            while (c.moveToNext())
                out.add(new Route.Point(c.getDouble(0), c.getDouble(1),
                        c.getLong(2), c.getDouble(3),
                        c.isNull(4) ? Double.NaN : c.getDouble(4)));
        } finally { c.close(); }
        return out;
    }

    public synchronized void deleteRoute(long routeId) {
        SQLiteDatabase db = getWritableDatabase();
        db.delete("route_points", "routeId=?", new String[]{String.valueOf(routeId)});
        db.delete("routes", "id=?", new String[]{String.valueOf(routeId)});
    }

    /** Erase every user table (privacy delete-all). Schema stays. */
    public synchronized void deleteAllData() {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            for (String t : new String[]{"route_points", "routes", "heart",
                    "hours", "days", "profile"})
                db.delete(t, null, null);
            db.setTransactionSuccessful();
        } finally { db.endTransaction(); }
    }

    public void replaceAll(Profile p, Map<Long, Long> days) {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            db.delete("days", null, null);
            db.delete("hours", null, null);
            for (Map.Entry<Long, Long> e : days.entrySet()) {
                ContentValues v = new ContentValues();
                v.put("epochDay", e.getKey()); v.put("steps", e.getValue());
                db.insert("days", null, v);
            }
            db.setTransactionSuccessful();
        } finally { db.endTransaction(); }
        if (p != null) saveProfile(p);
    }
}
