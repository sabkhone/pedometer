package ir.sabkhone.pedometer;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.util.TypedValue;
import android.widget.RemoteViews;

/** Large home-screen widget: steps, remaining to goal, progress, calories, distance. */
public class PedometerWidgetLarge extends AppWidgetProvider {
    @Override public void onUpdate(Context ctx, AppWidgetManager wm, int[] ids) {
        for (int id : ids) updateOne(ctx, wm, id);
    }

    static void refreshAll(Context ctx) {
      try {
        AppWidgetManager wm = AppWidgetManager.getInstance(ctx);
        int[] ids = wm.getAppWidgetIds(new ComponentName(ctx, PedometerWidgetLarge.class));
        for (int id : ids) updateOne(ctx, wm, id);
      } catch (Throwable ignored) { /* widget must never crash callers */ }
    }

    /** Never throws: fancy rendering, else the plain fallback widget. */
    static void updateOne(Context ctx, AppWidgetManager wm, int id) {
        try {
            updateOneFancy(ctx, wm, id);
        } catch (Throwable e) {
            WidgetFallback.update(ctx, wm, id);
        }
    }

    private static void updateOneFancy(Context ctx, AppWidgetManager wm, int id) {
        Db db = Db.get(ctx);
        long steps = db.stepsOn(Stats.todayEpochDay());
        Profile p = db.loadProfile();
        if (p == null) p = Profile.defaults();
        int goal = StepService.savedGoal(ctx);
        SharedPreferences prefs = ctx.getSharedPreferences("pedometer", Context.MODE_PRIVATE);
        Themes.Theme theme = Themes.byId(prefs.getString(Themes.PREF_KEY, Themes.DEFAULT_ID));
        RemoteViews rv = new RemoteViews(ctx.getPackageName(), R.layout.widget_pedometer_large);
        // themed gradient + footprint trail, drawn as a bitmap (RemoteViews
        // cannot do per-theme gradients/shapes reliably)
        try {
            rv.setImageViewBitmap(R.id.widget_large_bg_img, WidgetArt.background(theme));
            rv.setImageViewBitmap(R.id.widget_large_progress_img,
                    WidgetArt.progressBar(Features.goalFraction(steps, goal), theme.accent));
        } catch (Throwable ignored) {
            // keep the layout's own drawable background; text still shows
        }
        rv.setTextViewText(R.id.widget_large_steps, Fa.num(steps) + " قدم");
        rv.setTextViewText(R.id.widget_large_remaining, Features.remainingFa(steps, goal));
        rv.setTextViewText(R.id.widget_large_detail,
                Fa.num(Features.goalPercent(steps, goal)) + "٪ از هدف "
                        + Fa.num(goal) + " قدم • "
                        + Fa.num(p.calories(steps), 0) + " کالری • "
                        + (prefs.getBoolean("unit_distance_mile", false)
                        ? Fa.num(Plan.kmToMile(p.distanceKm(steps)), 2) + " مایل"
                        : Fa.num(p.distanceKm(steps), 2) + " کیلومتر"));
        Intent open = new Intent(ctx, MainActivity.class);
        rv.setOnClickPendingIntent(R.id.widget_large_root, PendingIntent.getActivity(ctx, 0, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));
        // Reset sits quietly at the bottom; tapping opens the app and asks
        // for confirmation there, so a stray tap never wipes today's steps.
        Intent reset = new Intent(ctx, MainActivity.class)
                .putExtra(MainActivity.EXTRA_CONFIRM_RESET, true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                        | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        rv.setOnClickPendingIntent(R.id.widget_large_reset, PendingIntent.getActivity(ctx, 7, reset,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));
        // Text sizes in dp scaled by the in-app font-size setting, so
        // the widget follows the app choice, not the phone font size.
        String fontId = prefs.getString(FontSize.PREF_KEY, FontSize.DEFAULT_ID);
        rv.setTextViewTextSize(R.id.widget_large_title, TypedValue.COMPLEX_UNIT_DIP,
                FontSize.widgetTextDp(14f, fontId));
        rv.setTextViewTextSize(R.id.widget_large_steps, TypedValue.COMPLEX_UNIT_DIP,
                FontSize.widgetTextDp(38f, fontId));
        rv.setTextViewTextSize(R.id.widget_large_remaining, TypedValue.COMPLEX_UNIT_DIP,
                FontSize.widgetTextDp(14f, fontId));
        rv.setTextViewTextSize(R.id.widget_large_detail, TypedValue.COMPLEX_UNIT_DIP,
                FontSize.widgetTextDp(13f, fontId));
        rv.setTextViewTextSize(R.id.widget_large_reset, TypedValue.COMPLEX_UNIT_DIP,
                FontSize.widgetTextDp(11f, fontId));
        wm.updateAppWidget(id, rv);
    }
}
