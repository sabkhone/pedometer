package ir.sabkhone.pedometer;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

/** Optional: resume counting after phone restart (toggle in settings). */
public class BootReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context ctx, Intent intent) {
        if (intent == null || !Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())) return;
        boolean enabled = ctx.getSharedPreferences("pedometer", Context.MODE_PRIVATE)
                .getBoolean("start_on_boot", false);
        if (!enabled) return;
        if (StepService.manualPause(ctx)) return; // user stopped it on purpose
        try {
            Intent i = new Intent(ctx, StepService.class).setAction(StepService.ACTION_START)
                    .putExtra(StepService.EXTRA_FROM_BOOT, true) // no GPS route from boot
                    .putExtra(StepService.EXTRA_RESUME_CAUSE,
                            Diagnostics.RESUME_RESTART);
            if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i);
            else ctx.startService(i);
        } catch (Exception ignored) {
            // Android may restrict foreground-service starts after boot on some
            // devices; user can start counting manually from the app.
        }
    }
}
