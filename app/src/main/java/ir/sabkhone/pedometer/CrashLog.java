package ir.sabkhone.pedometer;

import android.content.Context;
import android.content.SharedPreferences;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Last-crash record (v0.1.38): the owner saw «قدم‌شمار has stopped»
 *  with no trace of why. An uncaught-exception handler writes time,
 *  thread, exception and top frames synchronously to prefs, then
 *  delegates to the previous handler so the system dialog still
 *  shows — never swallowed silently. Shown in «گزارش آزمایش» as
 *  «آخرین خرابی برنامه» and included in the shared report. Pure
 *  formatting helpers are unit-tested. */
public final class CrashLog {
    private CrashLog() {}

    static final String PREF_CRASH = "last_crash";
    private static boolean installed = false;

    // ---------- pure logic ----------

    /** One stored record: when, version, thread, exception, frames. */
    public static String formatRecord(long whenMs, String version,
                                      String threadName, Throwable t) {
        String stamp = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
                .format(new Date(whenMs));
        StringBuilder sb = new StringBuilder();
        sb.append(stamp).append(" | نسخه ").append(version == null ? "?" : version);
        sb.append(" | ").append(threadName == null ? "?" : threadName);
        if (t == null) {
            sb.append(" | خطای نامشخص");
            return sb.toString();
        }
        sb.append(" | ").append(t.getClass().getSimpleName());
        String msg = t.getMessage();
        if (msg != null && !msg.isEmpty())
            sb.append(": ").append(msg.replace('\n', ' '));
        StackTraceElement[] frames = t.getStackTrace();
        int shown = 0;
        if (frames != null) {
            for (StackTraceElement f : frames) {
                if (shown >= 5) break;
                String cls = f.getClassName();
                if (!cls.startsWith("ir.sabkhone.pedometer")) continue;
                sb.append(" | ").append(cls.substring(cls.lastIndexOf('.') + 1))
                        .append('.').append(f.getMethodName())
                        .append(':').append(f.getLineNumber());
                shown++;
            }
            if (shown == 0 && frames.length > 0) {
                StackTraceElement f = frames[0];
                sb.append(" | ").append(f.getClassName())
                        .append('.').append(f.getMethodName())
                        .append(':').append(f.getLineNumber());
            }
        }
        Throwable cause = t.getCause();
        if (cause != null && cause != t)
            sb.append(" | علت: ").append(cause.getClass().getSimpleName());
        return sb.toString();
    }

    /** Plain-Persian section for the diagnostics card/report. */
    public static String sectionFa(String record) {
        if (record == null || record.trim().isEmpty())
            return "آخرین خرابی برنامه: خرابی ثبت نشده است ✅";
        return "آخرین خرابی برنامه: " + record.trim();
    }

    // ---------- Android ----------

    public static synchronized void install(final Context ctx) {
        if (installed || ctx == null) return;
        installed = true;
        final Context app = ctx.getApplicationContext();
        final Thread.UncaughtExceptionHandler previous =
                Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread, t) -> {
            try {
                String record = formatRecord(System.currentTimeMillis(),
                        UpdateChecker.CURRENT_VERSION,
                        thread == null ? null : thread.getName(), t);
                // commit(): process is about to die, apply() would lose it
                app.getSharedPreferences("pedometer", Context.MODE_PRIVATE)
                        .edit().putString(PREF_CRASH, record).commit();
            } catch (Throwable ignored) { /* never mask the real crash */ }
            if (previous != null) previous.uncaughtException(thread, t);
        });
    }

    public static String lastRecord(Context ctx) {
        try {
            SharedPreferences p = ctx.getSharedPreferences(
                    "pedometer", Context.MODE_PRIVATE);
            return p.getString(PREF_CRASH, "");
        } catch (Throwable t) {
            return "";
        }
    }

    public static void clear(Context ctx) {
        try {
            ctx.getSharedPreferences("pedometer", Context.MODE_PRIVATE)
                    .edit().remove(PREF_CRASH).apply();
        } catch (Throwable ignored) {}
    }
}
