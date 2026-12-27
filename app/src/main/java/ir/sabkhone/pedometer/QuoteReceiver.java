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

/** Daily motivational-quote notification (toggle in settings, ~8:00). */
public class QuoteReceiver extends BroadcastReceiver {
    public static void schedule(Context ctx) {
        SharedPreferences prefs = ctx.getSharedPreferences("pedometer", Context.MODE_PRIVATE);
        AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;
        PendingIntent pi = PendingIntent.getBroadcast(ctx, 9,
                new Intent(ctx, QuoteReceiver.class),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        if (!prefs.getBoolean("quote_notif", false)) { am.cancel(pi); return; }
        Calendar c = Calendar.getInstance();
        c.set(Calendar.HOUR_OF_DAY, 8);
        c.set(Calendar.MINUTE, 0);
        c.set(Calendar.SECOND, 0);
        if (c.getTimeInMillis() <= System.currentTimeMillis())
            c.add(Calendar.DAY_OF_YEAR, 1);
        try {
            am.setInexactRepeating(AlarmManager.RTC_WAKEUP, c.getTimeInMillis(),
                    AlarmManager.INTERVAL_DAY, pi);
        } catch (Exception ignored) {}
    }

    @Override public void onReceive(Context ctx, Intent intent) {
        SharedPreferences prefs = ctx.getSharedPreferences("pedometer", Context.MODE_PRIVATE);
        if (!prefs.getBoolean("quote_notif", false)) return;
        Quotes.Quote q = Quotes.persianForDay(System.currentTimeMillis() / 86400000L);
        NotificationManager nm = (NotificationManager)
                ctx.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;
        String channelId = "alerts";
        if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel(channelId) == null)
            nm.createNotificationChannel(new NotificationChannel(channelId,
                    "هشدارهای قدم‌شمار", NotificationManager.IMPORTANCE_DEFAULT));
        PendingIntent pi = PendingIntent.getActivity(ctx, 10,
                new Intent(ctx, MainActivity.class),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(ctx, channelId) : new Notification.Builder(ctx);
        nm.notify(5, b.setContentTitle("🌅 جمله امروز")
                .setContentText("«" + q.text + "» — " + q.author)
                .setStyle(new Notification.BigTextStyle()
                        .bigText("«" + q.text + "» — " + q.author))
                .setSmallIcon(android.R.drawable.ic_menu_compass)
                .setContentIntent(pi).setAutoCancel(true).build());
    }
}
