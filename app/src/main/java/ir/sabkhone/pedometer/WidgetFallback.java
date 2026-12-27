package ir.sabkhone.pedometer;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.content.Context;
import android.content.Intent;
import android.widget.RemoteViews;

/** Last-resort widget rendering: same minimal card, fewest possible
 *  RemoteViews actions, real steps from the DB (never a hard 0 — the
 *  layout placeholder is «…» until a real value is rendered). Shown
 *  only if WidgetCard ever throws, so the launcher never has to
 *  display «Can't load widget». Returns rendered steps or -1. */
final class WidgetFallback {
    private WidgetFallback() {}

    static long update(Context ctx, AppWidgetManager wm, int id) {
        try {
            long today = Stats.todayEpochDay();
            long steps = WidgetSync.stepsToRender(
                    Db.get(ctx).stepsOn(today),
                    StepService.todaySteps, StepService.todayStepsDay, today);
            int goal = StepService.savedGoal(ctx);
            RemoteViews rv = new RemoteViews(ctx.getPackageName(),
                    R.layout.widget_fallback);
            rv.setTextViewText(R.id.widget_steps, Fa.num(steps));
            rv.setTextViewText(R.id.widget_remaining,
                    Features.remainingFa(steps, goal));
            Intent open = new Intent(ctx, MainActivity.class);
            rv.setOnClickPendingIntent(R.id.widget_root,
                    PendingIntent.getActivity(ctx, 0, open,
                            PendingIntent.FLAG_UPDATE_CURRENT
                                    | PendingIntent.FLAG_IMMUTABLE));
            wm.updateAppWidget(id, rv);
            return steps;
        } catch (Throwable ignored) {
            return -1; // never crash the caller (service)
        }
    }
}
