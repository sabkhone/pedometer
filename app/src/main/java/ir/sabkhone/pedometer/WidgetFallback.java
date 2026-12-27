package ir.sabkhone.pedometer;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.content.Context;
import android.content.Intent;
import android.widget.RemoteViews;

/** Last-resort widget rendering: plain layout, no bitmaps, only
 *  RemoteViews-supported views. If anything in the fancy widget path
 *  throws, this still shows today's steps instead of the launcher's
 *  «Can't load widget». Never throws. */
final class WidgetFallback {
    private WidgetFallback() {}

    static void update(Context ctx, AppWidgetManager wm, int id) {
        try {
            String steps = "👣 قدم‌شمار";
            try {
                steps = Fa.num(Db.get(ctx).stepsOn(Stats.todayEpochDay())) + " قدم";
            } catch (Throwable ignored) { /* keep generic label */ }
            RemoteViews rv = new RemoteViews(ctx.getPackageName(),
                    R.layout.widget_fallback);
            rv.setTextViewText(R.id.widget_fallback_steps, steps);
            Intent open = new Intent(ctx, MainActivity.class);
            rv.setOnClickPendingIntent(R.id.widget_fallback_root,
                    PendingIntent.getActivity(ctx, 0, open,
                            PendingIntent.FLAG_UPDATE_CURRENT
                                    | PendingIntent.FLAG_IMMUTABLE));
            wm.updateAppWidget(id, rv);
        } catch (Throwable ignored) {
            // Nothing safe left to do; never crash the caller (service).
        }
    }
}
