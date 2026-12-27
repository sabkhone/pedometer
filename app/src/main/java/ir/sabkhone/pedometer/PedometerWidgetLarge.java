package ir.sabkhone.pedometer;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.widget.RemoteViews;

/** Large home-screen widget: steps, goal progress, calories, distance. */
public class PedometerWidgetLarge extends AppWidgetProvider {
    @Override public void onUpdate(Context ctx, AppWidgetManager wm, int[] ids) {
        for (int id : ids) updateOne(ctx, wm, id);
    }

    static void refreshAll(Context ctx) {
        AppWidgetManager wm = AppWidgetManager.getInstance(ctx);
        int[] ids = wm.getAppWidgetIds(new ComponentName(ctx, PedometerWidgetLarge.class));
        for (int id : ids) updateOne(ctx, wm, id);
    }

    static void updateOne(Context ctx, AppWidgetManager wm, int id) {
        Db db = Db.get(ctx);
        long steps = db.stepsOn(Stats.todayEpochDay());
        Profile p = db.loadProfile();
        if (p == null) p = Profile.defaults();
        int goal = StepService.savedGoal(ctx);
        SharedPreferences prefs = ctx.getSharedPreferences("pedometer", Context.MODE_PRIVATE);
        Themes.Theme theme = Themes.byId(prefs.getString(Themes.PREF_KEY, Themes.DEFAULT_ID));
        RemoteViews rv = new RemoteViews(ctx.getPackageName(), R.layout.widget_pedometer_large);
        rv.setInt(R.id.widget_large_root, "setBackgroundColor",
                Color.argb(235, Color.red(theme.headerFrom),
                        Color.green(theme.headerFrom), Color.blue(theme.headerFrom)));
        rv.setTextColor(R.id.widget_large_title, theme.onHeader);
        rv.setTextColor(R.id.widget_large_steps, theme.onHeader);
        rv.setTextColor(R.id.widget_large_detail, theme.onHeader);
        rv.setTextViewText(R.id.widget_large_steps,
                Fa.num(steps) + " از " + Fa.num(goal) + " قدم");
        rv.setProgressBar(R.id.widget_large_progress, 100,
                Features.goalPercent(steps, goal), false);
        rv.setTextViewText(R.id.widget_large_detail,
                Fa.num(Features.goalPercent(steps, goal)) + "٪ هدف • "
                        + Fa.num(p.calories(steps), 0) + " کالری • "
                        + (prefs.getBoolean("unit_distance_mile", false)
                        ? Fa.num(Plan.kmToMile(p.distanceKm(steps)), 2) + " مایل"
                        : Fa.num(p.distanceKm(steps), 2) + " کیلومتر"));
        Intent open = new Intent(ctx, MainActivity.class);
        rv.setOnClickPendingIntent(R.id.widget_large_root, PendingIntent.getActivity(ctx, 0, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));
        // Reset button: opens the app and asks for confirmation there, so a
        // stray tap on the home screen never wipes today's steps.
        rv.setTextColor(R.id.widget_large_reset, theme.onHeader);
        Intent reset = new Intent(ctx, MainActivity.class)
                .putExtra(MainActivity.EXTRA_CONFIRM_RESET, true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                        | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        rv.setOnClickPendingIntent(R.id.widget_large_reset, PendingIntent.getActivity(ctx, 7, reset,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));
        wm.updateAppWidget(id, rv);
    }
}
