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

    private Db(Context ctx) { super(ctx, "pedometer.db", null, 5); }

    @Override public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE profile(id INTEGER PRIMARY KEY CHECK(id=1),"
                + " male INTEGER, heightCm REAL, weightKg REAL, age INTEGER, targetWeightKg REAL DEFAULT 0)");
        db.execSQL("CREATE TABLE days(epochDay INTEGER PRIMARY KEY, steps INTEGER)");
        db.execSQL("CREATE TABLE IF NOT EXISTS hours(epochDay INTEGER, hour INTEGER,"
                + " steps INTEGER, PRIMARY KEY(epochDay, hour))");
        db.execSQL("CREATE TABLE IF NOT EXISTS heart(ts INTEGER, bpm INTEGER)");
        createRouteTables(db);
    }

    private static void createRouteTables(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE IF NOT EXISTS routes(id INTEGER PRIMARY KEY AUTOINCREMENT,"
                + " startMs INTEGER, endMs INTEGER, steps INTEGER, distanceM REAL)");
        db.execSQL("CREATE TABLE IF NOT EXISTS route_points(routeId INTEGER, lat REAL,"
                + " lon REAL, ts INTEGER, accuracy REAL)");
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
        getWritableDatabase().insert("route_points", null, v);
    }

    public synchronized void finishRoute(long routeId, long endMs, long steps, double distanceM) {
        ContentValues v = new ContentValues();
        v.put("endMs", endMs); v.put("steps", steps); v.put("distanceM", distanceM);
        getWritableDatabase().update("routes", v, "id=?",
                new String[]{String.valueOf(routeId)});
    }

    public java.util.List<Route.Session> routes() {
        java.util.List<Route.Session> out = new ArrayList<>();
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT r.id,r.startMs,r.endMs,r.steps,r.distanceM,"
                + "(SELECT COUNT(*) FROM route_points WHERE routeId=r.id) "
                + "FROM routes r WHERE r.endMs>0 ORDER BY r.startMs DESC", null);
        try {
            while (c.moveToNext()) {
                Route.Session s = new Route.Session();
                s.id = c.getLong(0); s.startMs = c.getLong(1); s.endMs = c.getLong(2);
                s.steps = c.getLong(3); s.distanceM = c.getDouble(4);
                s.pointCount = c.getInt(5);
                if (s.pointCount >= 2) out.add(s);
            }
        } finally { c.close(); }
        return out;
    }

    public java.util.List<Route.Point> routePoints(long routeId) {
        java.util.List<Route.Point> out = new ArrayList<>();
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT lat,lon,ts,accuracy FROM route_points WHERE routeId=? ORDER BY ts",
                new String[]{String.valueOf(routeId)});
        try {
            while (c.moveToNext())
                out.add(new Route.Point(c.getDouble(0), c.getDouble(1),
                        c.getLong(2), c.getDouble(3)));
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
