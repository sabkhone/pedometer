package ir.sabkhone.pedometer;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;

import java.util.Calendar;

/** Gentle walk reminder when inactive for X hours (toggle in settings). */
public class ReminderReceiver extends BroadcastReceiver {
    public static void schedule(Context ctx) {
        SharedPreferences prefs = ctx.getSharedPreferences("pedometer", Context.MODE_PRIVATE);
        AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;
        Intent i = new Intent(ctx, ReminderReceiver.class);
        PendingIntent pi = PendingIntent.getBroadcast(ctx, 7, i,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        if (!prefs.getBoolean("reminder_on", false)) { am.cancel(pi); return; }
        long next = System.currentTimeMillis() + 30 * 60000L;
        try {
            am.setInexactRepeating(AlarmManager.RTC_WAKEUP, next, 30 * 60000L, pi);
        } catch (Exception ignored) {}
    }

    @Override public void onReceive(Context ctx, Intent intent) {
        SharedPreferences prefs = ctx.getSharedPreferences("pedometer", Context.MODE_PRIVATE);
        if (!prefs.getBoolean("reminder_on", false)) return;
        int hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
        if (hour < 8 || hour >= 22) return; // quiet at night
        long now = System.currentTimeMillis();
        long lastStep = prefs.getLong("last_step_at", 0);
        int hours = prefs.getInt("reminder_hours", 2);
        if (!Features.reminderDue(lastStep, now, hours, prefs.getLong("last_reminded", 0)))
            return;
        prefs.edit().putLong("last_reminded", now).apply();
        NotificationManager nm = (NotificationManager)
                ctx.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;
        String channelId = "alerts";
        if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel(channelId) == null)
            nm.createNotificationChannel(new NotificationChannel(channelId,
                    "هشدارهای قدم‌شمار", NotificationManager.IMPORTANCE_DEFAULT));
        Intent open = new Intent(ctx, MainActivity.class);
        PendingIntent pi = PendingIntent.getActivity(ctx, 8, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(ctx, channelId) : new Notification.Builder(ctx);
        nm.notify(4, b.setContentTitle("🚶 وقت یک پیاده‌روی کوتاه است")
                .setContentText(hours + " ساعت است قدمی ثبت نشده؛ چند دقیقه راه برو.")
                .setSmallIcon(android.R.drawable.ic_menu_compass)
                .setContentIntent(pi).setAutoCancel(true).build());
    }
}
