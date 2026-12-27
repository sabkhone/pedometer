package ir.sabkhone.pedometer;

import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;

/** Large home-screen widget: minimal card, today's steps,
 *  thin progress bar to goal, remaining steps, quiet reset.
 *  Rendering lives in WidgetCard (no bitmaps; DB-authoritative). */
public class PedometerWidgetLarge extends AppWidgetProvider {
    @Override public void onUpdate(Context ctx, AppWidgetManager wm, int[] ids) {
        for (int id : ids) WidgetCard.update(ctx, wm, id, true);
    }

    /** Refresh every placed widget of this size. Returns the steps
     *  value actually rendered, or -1 when no widget is placed or the
     *  update failed — callers must not log success on -1. */
    static long refreshAll(Context ctx) {
        try {
            AppWidgetManager wm = AppWidgetManager.getInstance(ctx);
            int[] ids = wm.getAppWidgetIds(new ComponentName(ctx, PedometerWidgetLarge.class));
            long rendered = -1;
            for (int id : ids) {
                long r = WidgetCard.update(ctx, wm, id, true);
                if (r >= 0) rendered = r;
            }
            return rendered;
        } catch (Throwable ignored) {
            return -1; // widget must never crash callers
        }
    }
}
