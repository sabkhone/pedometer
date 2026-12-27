package ir.sabkhone.pedometer;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.util.TypedValue;
import android.widget.RemoteViews;

/** Minimal home-screen widget card (v0.1.25, user's reference photos):
 *  clean white card on light themes, black card on the dark theme, big
 *  step number, small «قدم امروز» label, thin progress bar to goal,
 *  «X قدم تا هدف مانده», walking icon, reset small at the bottom.
 *
 *  No bitmaps at all — shape-drawable background + ProgressBar only.
 *  The previous gradient/footprint bitmaps (~400KB parceled to the
 *  launcher per refresh) could be dropped by the launcher, leaving the
 *  initial layout's placeholder «۰ قدم» on screen while the app counted
 *  and diagnostics claimed the widget was updated. Simple RemoteViews
 *  are far harder for a launcher to reject.
 *
 *  Steps are read from the DB at render time (authoritative), never
 *  below the live service count for the same day (WidgetSync).
 *  Returns the steps value actually rendered, or -1 on failure, so
 *  callers/diagnostics never claim an unverified update. */
final class WidgetCard {
    private WidgetCard() {}

    static long update(Context ctx, AppWidgetManager wm, int id, boolean large) {
        try {
            return updateCard(ctx, wm, id, large);
        } catch (Throwable e) {
            return WidgetFallback.update(ctx, wm, id);
        }
    }

    private static long updateCard(Context ctx, AppWidgetManager wm, int id,
                                   boolean large) {
        Db db = Db.get(ctx);
        long today = Stats.todayEpochDay();
        long steps = WidgetSync.stepsToRender(db.stepsOn(today),
                StepService.todaySteps, StepService.todayStepsDay, today);
        Profile p = db.loadProfile();
        if (p == null) p = Profile.defaults();
        int goal = StepService.savedGoal(ctx);
        SharedPreferences prefs = ctx.getSharedPreferences("pedometer",
                Context.MODE_PRIVATE);
        Themes.Theme theme = Themes.byId(
                prefs.getString(Themes.PREF_KEY, Themes.DEFAULT_ID));
        boolean dark = theme.dark;

        RemoteViews rv = new RemoteViews(ctx.getPackageName(), large
                ? R.layout.widget_pedometer_large : R.layout.widget_pedometer);
        rv.setInt(R.id.widget_root, "setBackgroundResource", dark
                ? R.drawable.widget_card_dark : R.drawable.widget_card_light);
        rv.setTextColor(R.id.widget_steps, theme.text);
        rv.setTextColor(R.id.widget_label, theme.muted);
        rv.setTextColor(R.id.widget_remaining, theme.muted);
        rv.setTextColor(R.id.widget_reset, theme.muted);
        rv.setInt(R.id.widget_reset, "setBackgroundResource", dark
                ? R.drawable.widget_reset_bg_dark
                : R.drawable.widget_reset_bg_light);
        // Progress drawable is fixed in the layout (translucent track +
        // teal fill reads on both white and black cards); RemoteViews
        // cannot swap a ProgressBar drawable by resource id.

        rv.setTextViewText(R.id.widget_steps, Fa.num(steps));
        rv.setTextViewText(R.id.widget_label, "🚶 قدم امروز");
        rv.setTextViewText(R.id.widget_remaining,
                Features.remainingFa(steps, goal));
        rv.setProgressBar(R.id.widget_progress, 1000,
                WidgetSync.progressPermille(steps, goal), false);
        if (large) {
            rv.setTextColor(R.id.widget_detail, theme.muted);
            rv.setTextViewText(R.id.widget_detail,
                    Fa.num(Features.goalPercent(steps, goal)) + "٪ از هدف "
                            + Fa.num(goal) + " قدم • "
                            + Fa.num(p.calories(steps), 0) + " کالری • "
                            + (prefs.getBoolean("unit_distance_mile", false)
                            ? Fa.num(Plan.kmToMile(p.distanceKm(steps)), 2) + " مایل"
                            : Fa.num(p.distanceKm(steps), 2) + " کیلومتر"));
        }

        Intent open = new Intent(ctx, MainActivity.class);
        rv.setOnClickPendingIntent(R.id.widget_root,
                PendingIntent.getActivity(ctx, 0, open,
                        PendingIntent.FLAG_UPDATE_CURRENT
                                | PendingIntent.FLAG_IMMUTABLE));
        // Reset sits quietly at the bottom; tapping opens the app and asks
        // for confirmation there, so a stray tap never wipes today's steps.
        Intent reset = new Intent(ctx, MainActivity.class)
                .putExtra(MainActivity.EXTRA_CONFIRM_RESET, true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                        | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        rv.setOnClickPendingIntent(R.id.widget_reset,
                PendingIntent.getActivity(ctx, 7, reset,
                        PendingIntent.FLAG_UPDATE_CURRENT
                                | PendingIntent.FLAG_IMMUTABLE));

        // Text sizes in dp scaled by the in-app font-size setting, so
        // the widget follows the app choice, not the phone font size.
        String fontId = prefs.getString(FontSize.PREF_KEY, FontSize.DEFAULT_ID);
        rv.setTextViewTextSize(R.id.widget_steps, TypedValue.COMPLEX_UNIT_DIP,
                FontSize.widgetTextDp(large ? 48f : 40f, fontId));
        rv.setTextViewTextSize(R.id.widget_label, TypedValue.COMPLEX_UNIT_DIP,
                FontSize.widgetTextDp(13f, fontId));
        rv.setTextViewTextSize(R.id.widget_remaining, TypedValue.COMPLEX_UNIT_DIP,
                FontSize.widgetTextDp(12f, fontId));
        rv.setTextViewTextSize(R.id.widget_reset, TypedValue.COMPLEX_UNIT_DIP,
                FontSize.widgetTextDp(11f, fontId));
        if (large)
            rv.setTextViewTextSize(R.id.widget_detail, TypedValue.COMPLEX_UNIT_DIP,
                    FontSize.widgetTextDp(12f, fontId));

        wm.updateAppWidget(id, rv);
        return steps;
    }
}
