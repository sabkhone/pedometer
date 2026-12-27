package ir.sabkhone.pedometer;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;

/** App updated in place (v0.1.37): installing an update kills the
 *  process and the counting service with it, and nothing restarted it
 *  — the owner updated and counting stayed «متوقف» with today shown
 *  as 0. On MY_PACKAGE_REPLACED: restore today's steps if the day row
 *  was lost, log the migration, refresh widgets, and restart counting
 *  when it was left on (never over a manual pause; battery-saver
 *  pause respected while saver is on). If Android refuses the
 *  foreground-service start from here, app-open auto-start is the
 *  fallback and the log says so plainly. */
public class PackageReplacedReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context ctx, Intent intent) {
        CrashLog.install(ctx);
        try { onReceiveGuarded(ctx, intent); }
        catch (Throwable t) {
            Diagnostics.log(ctx, "بعد از به‌روزرسانی خطایی پیش آمد؛ "
                    + "با باز کردن برنامه شمارش ادامه پیدا می‌کند");
        }
    }

    private void onReceiveGuarded(Context ctx, Intent intent) {
        if (intent == null
                || !Intent.ACTION_MY_PACKAGE_REPLACED.equals(intent.getAction()))
            return;
        StepService.noteVersionIfChanged(ctx);
        long steps = StepService.todayStepsAuthoritative(ctx);
        PedometerWidget.refreshAll(ctx);
        PedometerWidgetLarge.refreshAll(ctx);
        SharedPreferences p = ctx.getSharedPreferences(
                "pedometer", Context.MODE_PRIVATE);
        float[] st = Db.get(ctx).counterState();
        boolean restart = Features.restartAfterUpdate(
                p.getBoolean("running", false),
                st[2] == 1,
                StepService.idlePaused(ctx),
                StepService.manualPause(ctx),
                p.getBoolean(StepService.PREF_PAUSED_BY_SAVER, false),
                StepService.powerSaveOn(ctx));
        if (!restart) {
            Diagnostics.log(ctx, "بعد از به‌روزرسانی شمارش شروع نشد؛ "
                    + (StepService.manualPause(ctx)
                            ? "خودت متوقفش کرده بودی"
                            : "شمارش قبل از به‌روزرسانی روشن نبود")
                    + " — قدم امروز: " + steps);
            return;
        }
        try {
            Intent i = new Intent(ctx, StepService.class)
                    .setAction(StepService.ACTION_START)
                    .putExtra(StepService.EXTRA_RESUME_CAUSE,
                            Diagnostics.RESUME_RESTART);
            if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i);
            else ctx.startService(i);
            Diagnostics.log(ctx, "شمارش بعد از به‌روزرسانی خودش ادامه پیدا کرد"
                    + " — قدم امروز: " + steps);
        } catch (Exception e) {
            Diagnostics.log(ctx, "شروع خودکار شمارش بعد از به‌روزرسانی "
                    + "انجام نشد؛ با باز کردن برنامه ادامه پیدا می‌کند"
                    + " — قدم امروز: " + steps);
        }
    }
}
