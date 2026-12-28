package ir.sabkhone.pedometer;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Large-widget play/pause tap (v0.1.57). The MediaPlayer lives
 *  statically in MainActivity; if the process was killed the player
 *  is gone, so the stale widget row is cleared honestly instead of
 *  pretending playback resumed. */
public class PodcastWidgetReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context ctx, Intent intent) {
        if (intent == null
                || !Podcast.ACTION_WIDGET_TOGGLE.equals(intent.getAction()))
            return;
        MainActivity.togglePodcastFromWidget(ctx);
    }
}
