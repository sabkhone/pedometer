package ir.sabkhone.pedometer;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.Context;
import android.content.Intent;
import android.widget.RemoteViews;

/** Home-screen widget: today's steps + estimated calories. */
public class PedometerWidget extends AppWidgetProvider {
    @Override public void onUpdate(Context ctx, AppWidgetManager wm, int[] ids) {
        for (int id : ids) updateOne(ctx, wm, id);
    }

    static void updateOne(Context ctx, AppWidgetManager wm, int id) {
        Db db = Db.get(ctx);
        long steps = db.stepsOn(Stats.todayEpochDay());
        Profile p = db.loadProfile();
        if (p == null) p = Profile.defaults();
        RemoteViews rv = new RemoteViews(ctx.getPackageName(), R.layout.widget_pedometer);
        rv.setTextViewText(R.id.widget_steps, Fa.num(steps) + " قدم");
        rv.setTextViewText(R.id.widget_cal,
                Fa.num(p.calories(steps), 0) + " کالری • " + Fa.num(p.distanceKm(steps), 2) + " کیلومتر");
        Intent open = new Intent(ctx, MainActivity.class);
        rv.setOnClickPendingIntent(R.id.widget_root, PendingIntent.getActivity(ctx, 0, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));
        wm.updateAppWidget(id, rv);
    }
}
