package ir.sabkhone.pedometer;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.TypedValue;
import android.widget.RemoteViews;

/** Home-screen widgets (v0.1.27 reference photos; v0.1.34 sizes at
 *  the user's request: small 2x1, large 4x2):
 *  SMALL (2 columns x 1 row): clean white rounded card (black on dark
 *  theme), big number beside «قدم‌ها» + short remaining-to-goal, thin
 *  progress bar at the bottom. No reset (compactness); tap opens app.
 *  LARGE (4 columns x 2 rows): wide white rounded card, thin ring
 *  with 🚶 + steps on the
 *  start side, weekday letters (today in a red pill) and
 *  distance/calories/active-minutes stats on the other side,
 *  refresh icon top corner, quiet reset bottom corner.
 *
 *  Bitmap budget: ONLY the large ring is a bitmap, capped at
 *  150x150 ARGB (~130KB parceled). The v0.1.24 failure was ~400KB of
 *  gradient/footprint bitmaps the launcher could drop, leaving a fake
 *  placeholder; card backgrounds stay shape drawables.
 *
 *  Steps are read from the DB at render time (authoritative), never
 *  below the live service count for the same day (WidgetSync).
 *  Returns the steps value actually rendered, or -1 on failure. */
final class WidgetCard {
    private WidgetCard() {}

    private static final int ACCENT_RED = 0xFFE53935;
    private static final int RING_PX = 150;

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
        long steps = StepService.todayStepsAuthoritative(ctx);
        Profile p = db.loadProfile();
        if (p == null) p = Profile.defaults();
        int goal = StepService.savedGoal(ctx);
        SharedPreferences prefs = ctx.getSharedPreferences("pedometer",
                Context.MODE_PRIVATE);
        Themes.Theme theme = Themes.byId(
                prefs.getString(Themes.PREF_KEY, Themes.DEFAULT_ID));
        boolean dark = theme.dark;
        String fontId = prefs.getString(FontSize.PREF_KEY, FontSize.DEFAULT_ID);

        RemoteViews rv = new RemoteViews(ctx.getPackageName(), large
                ? R.layout.widget_pedometer_large : R.layout.widget_pedometer);
        rv.setInt(R.id.widget_root, "setBackgroundResource", dark
                ? R.drawable.widget_card_dark : R.drawable.widget_card_light);
        rv.setTextColor(R.id.widget_steps, theme.text);
        rv.setTextColor(R.id.widget_label, theme.muted);
        rv.setTextColor(R.id.widget_remaining, theme.muted);
        rv.setTextViewText(R.id.widget_steps, Fa.num(steps));
        rv.setTextViewText(R.id.widget_remaining,
                Features.widgetRemainingFa(StepService.countingStatus(ctx),
                        large, steps, goal));

        // person icon matches live activity (v0.1.51): 🚶 walk,
        // 🚶‍♂️💨 fast walk, 🏃 run; unknown keeps the walking icon
        int actKind = Movement.classify(StepService.liveCadenceSpm(), 0);
        String actIcon = actKind == Movement.UNKNOWN
                ? "🚶" : Movement.iconFa(actKind);
        String nowTitle = prefs.getString(Podcast.PREF_NOW_TITLE, "");
        boolean nowPlaying = prefs.getBoolean(Podcast.PREF_NOW_PLAYING, false);
        if (!large) {
            rv.setTextViewText(R.id.widget_label,
                    (Podcast.widgetRowVisible(nowTitle) && nowPlaying
                            ? "🎧 " : "") + actIcon + " قدم‌ها");
            rv.setProgressBar(R.id.widget_progress, 1000,
                    WidgetSync.progressPermille(steps, goal), false);
            rv.setTextViewTextSize(R.id.widget_steps,
                    TypedValue.COMPLEX_UNIT_DIP,
                    FontSize.widgetTextDp(22f, fontId));
            rv.setTextViewTextSize(R.id.widget_label,
                    TypedValue.COMPLEX_UNIT_DIP,
                    FontSize.widgetTextDp(10f, fontId));
            rv.setTextViewTextSize(R.id.widget_remaining,
                    TypedValue.COMPLEX_UNIT_DIP,
                    FontSize.widgetTextDp(9f, fontId));
        } else {
            rv.setTextViewText(R.id.widget_label, actIcon + " قدم امروز"
                    + (actKind == Movement.UNKNOWN ? ""
                            : " • " + Movement.labelFa(actKind)));
            rv.setImageViewBitmap(R.id.widget_ring,
                    ringBitmap(WidgetSync.ringFraction(steps, goal), dark));
            rv.setTextColor(R.id.widget_goal_percent, theme.muted);
            rv.setTextViewText(R.id.widget_goal_percent,
                    Fa.num(Features.goalPercentRaw(steps, goal)) + "٪ هدف");

            int[] dayIds = {R.id.widget_day0, R.id.widget_day1,
                    R.id.widget_day2, R.id.widget_day3, R.id.widget_day4,
                    R.id.widget_day5, R.id.widget_day6};
            int todayIdx = WidgetSync.weekdayIndex(today);
            for (int i = 0; i < 7; i++) {
                rv.setTextViewText(dayIds[i], WidgetSync.WEEKDAY_LETTERS[i]);
                if (i == todayIdx) {
                    rv.setInt(dayIds[i], "setBackgroundResource",
                            R.drawable.widget_day_today);
                    rv.setTextColor(dayIds[i], Color.WHITE);
                } else {
                    rv.setTextColor(dayIds[i], theme.muted);
                }
                rv.setTextViewTextSize(dayIds[i],
                        TypedValue.COMPLEX_UNIT_DIP,
                        FontSize.widgetTextDp(11f, fontId));
            }

            boolean mile = prefs.getBoolean("unit_distance_mile", false);
            rv.setTextViewText(R.id.widget_stat_distance, "📍 "
                    + WidgetSync.distanceFa(p.distanceKm(steps), mile));
            rv.setTextViewText(R.id.widget_stat_calories, "🔥 "
                    + WidgetSync.caloriesFa(p.calories(steps)));
            rv.setTextViewText(R.id.widget_stat_minutes, "⏱️ "
                    + WidgetSync.activeMinutesFa(steps));
            int[] statIds = {R.id.widget_stat_distance,
                    R.id.widget_stat_calories, R.id.widget_stat_minutes};
            for (int sid : statIds) {
                rv.setTextColor(sid, theme.text);
                rv.setTextViewTextSize(sid, TypedValue.COMPLEX_UNIT_DIP,
                        FontSize.widgetTextDp(12f, fontId));
            }
            rv.setTextColor(R.id.widget_detail, theme.muted);

            // Refresh icon: force this widget to re-render from the DB.
            Intent refresh = new Intent(ctx, PedometerWidgetLarge.class)
                    .setAction(AppWidgetManager.ACTION_APPWIDGET_UPDATE)
                    .putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS,
                            new int[]{id});
            rv.setOnClickPendingIntent(R.id.widget_refresh,
                    PendingIntent.getBroadcast(ctx, 1000 + id, refresh,
                            PendingIntent.FLAG_UPDATE_CURRENT
                                    | PendingIntent.FLAG_IMMUTABLE));
            // Reset quiet at the bottom; opens the app and asks there, so
            // a stray tap never wipes today's steps.
            rv.setTextColor(R.id.widget_reset, theme.muted);
            rv.setInt(R.id.widget_reset, "setBackgroundResource", dark
                    ? R.drawable.widget_reset_bg_dark
                    : R.drawable.widget_reset_bg_light);
            Intent reset = new Intent(ctx, MainActivity.class)
                    .putExtra(MainActivity.EXTRA_CONFIRM_RESET, true)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                            | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            rv.setOnClickPendingIntent(R.id.widget_reset,
                    PendingIntent.getActivity(ctx, 7, reset,
                            PendingIntent.FLAG_UPDATE_CURRENT
                                    | PendingIntent.FLAG_IMMUTABLE));
            rv.setTextViewTextSize(R.id.widget_steps,
                    TypedValue.COMPLEX_UNIT_DIP,
                    FontSize.widgetTextDp(20f, fontId));
            rv.setTextViewTextSize(R.id.widget_label,
                    TypedValue.COMPLEX_UNIT_DIP,
                    FontSize.widgetTextDp(11f, fontId));
            rv.setTextViewTextSize(R.id.widget_remaining,
                    TypedValue.COMPLEX_UNIT_DIP,
                    FontSize.widgetTextDp(10f, fontId));
            rv.setTextViewTextSize(R.id.widget_reset,
                    TypedValue.COMPLEX_UNIT_DIP,
                    FontSize.widgetTextDp(10f, fontId));
            // playback controls (v0.1.57): episode title + play/pause,
            // only while an episode is loaded in the in-app player
            boolean showPlayer = Podcast.widgetRowVisible(nowTitle);
            rv.setViewVisibility(R.id.widget_player_row, showPlayer
                    ? android.view.View.VISIBLE : android.view.View.GONE);
            if (showPlayer) {
                rv.setTextViewText(R.id.widget_player_title,
                        Podcast.widgetTitleFa(nowTitle, nowPlaying));
                rv.setTextColor(R.id.widget_player_title, theme.muted);
                rv.setTextViewTextSize(R.id.widget_player_title,
                        TypedValue.COMPLEX_UNIT_DIP,
                        FontSize.widgetTextDp(10f, fontId));
                rv.setTextViewText(R.id.widget_player_toggle,
                        Podcast.widgetToggleFa(nowPlaying));
                rv.setInt(R.id.widget_player_toggle, "setBackgroundResource",
                        dark ? R.drawable.widget_reset_bg_dark
                                : R.drawable.widget_reset_bg_light);
                Intent toggle = new Intent(ctx, PodcastWidgetReceiver.class)
                        .setAction(Podcast.ACTION_WIDGET_TOGGLE);
                rv.setOnClickPendingIntent(R.id.widget_player_toggle,
                        PendingIntent.getBroadcast(ctx, 2000 + id, toggle,
                                PendingIntent.FLAG_UPDATE_CURRENT
                                        | PendingIntent.FLAG_IMMUTABLE));
            }
        }

        Intent open = new Intent(ctx, MainActivity.class);
        rv.setOnClickPendingIntent(R.id.widget_root,
                PendingIntent.getActivity(ctx, 0, open,
                        PendingIntent.FLAG_UPDATE_CURRENT
                                | PendingIntent.FLAG_IMMUTABLE));

        wm.updateAppWidget(id, rv);
        return steps;
    }

    /** Thin ring toward goal, capped 180x180. Track is a faint circle;
     *  the filled arc is accent red from the top, clockwise, round cap. */
    private static Bitmap ringBitmap(double fraction, boolean dark) {
        Bitmap bmp = Bitmap.createBitmap(RING_PX, RING_PX,
                Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        float stroke = RING_PX * 0.055f;
        float inset = stroke / 2f + RING_PX * 0.06f; // ring fully inside card frame (v0.1.47)
        RectF oval = new RectF(inset, inset, RING_PX - inset, RING_PX - inset);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(stroke);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setColor(dark ? 0x33FFFFFF : 0x1F000000);
        c.drawArc(oval, 0, 360, false, paint);
        double f = Math.max(0, Math.min(1, fraction));
        if (f > 0) {
            paint.setColor(ACCENT_RED);
            c.drawArc(oval, -90, (float) (360 * f), false, paint);
        }
        return bmp;
    }
}
