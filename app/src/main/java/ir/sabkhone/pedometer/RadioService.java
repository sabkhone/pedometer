package ir.sabkhone.pedometer;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaMetadata;
import android.media.MediaPlayer;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.widget.Toast;

import java.util.HashMap;
import java.util.Map;

/** Persian radio playback (v0.1.64): foreground service of type
 *  mediaPlayback + framework MediaSession, so playback continues
 *  with the screen off and is controllable from the notification.
 *  (Media3/ExoPlayer AARs do not fit this manual no-Gradle build;
 *  this is the framework equivalent, stated honestly in README.)
 *
 *  Reconnect fix for «connected once, then never again»: every
 *  connect uses a FRESH MediaPlayer (old one stopped+released
 *  first), resume after pause reconnects the live stream instead
 *  of start()ing a stale buffer, and a failed connect retries
 *  twice with backoff before giving up with a Persian toast. */
public class RadioService extends Service {
    public static final String ACTION_PLAY = "ir.sabkhone.pedometer.RADIO_PLAY";
    public static final String ACTION_TOGGLE = "ir.sabkhone.pedometer.RADIO_TOGGLE";
    public static final String ACTION_STOP = "ir.sabkhone.pedometer.RADIO_STOP";
    private static final String CH = "radio";
    private static final int NOTIF_ID = 7;

    // State read by MainActivity's radio card.
    public static volatile String stationName, stationUrl;
    public static volatile boolean playing, loading, retrying;
    public static volatile Runnable uiListener;

    private MediaPlayer player;
    private MediaSession session;
    private AudioManager audioManager;
    private AudioFocusRequest focusRequest;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private int retries;
    private boolean pausedByFocusLoss;

    public static void play(Context ctx, Radio.Station st) {
        Intent i = new Intent(ctx, RadioService.class).setAction(ACTION_PLAY)
                .putExtra("name", st.name).putExtra("url", st.url);
        start(ctx, i);
    }

    public static void toggle(Context ctx) {
        start(ctx, new Intent(ctx, RadioService.class).setAction(ACTION_TOGGLE));
    }

    public static void stop(Context ctx) {
        // Plain startService is fine: service is already foreground.
        try { ctx.startService(new Intent(ctx, RadioService.class)
                .setAction(ACTION_STOP)); } catch (Exception ignored) {}
    }

    private static void start(Context ctx, Intent i) {
        if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i);
        else ctx.startService(i);
    }

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override public void onCreate() {
        super.onCreate();
        audioManager = (AudioManager) getSystemService(AUDIO_SERVICE);
        NotificationManager nm = (NotificationManager)
                getSystemService(NOTIFICATION_SERVICE);
        if (nm != null && Build.VERSION.SDK_INT >= 26) {
            NotificationChannel ch = new NotificationChannel(CH,
                    "رادیو فارسی", NotificationManager.IMPORTANCE_LOW);
            ch.setDescription("پخش رادیو فارسی قدم‌شمار");
            nm.createNotificationChannel(ch);
        }
        session = new MediaSession(this, "pedometer-radio");
        session.setCallback(new MediaSession.Callback() {
            @Override public void onPlay() { resume(); }
            @Override public void onPause() { pause(); }
            @Override public void onStop() { stopPlayback(true); }
        });
        session.setActive(true);
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent != null ? intent.getAction() : null;
        if (ACTION_PLAY.equals(action)) {
            stationName = intent.getStringExtra("name");
            stationUrl = intent.getStringExtra("url");
            retries = 0;
            foreground();
            connect();
        } else if (ACTION_TOGGLE.equals(action)) {
            foreground();
            if (playing || loading) pause();
            else resume();
        } else if (ACTION_STOP.equals(action)) {
            stopPlayback(true);
        } else {
            foreground();
        }
        return START_STICKY;
    }

    /** Fresh player every connect; the old one is fully released. */
    private void connect() {
        if (stationUrl == null) { stopPlayback(true); return; }
        releasePlayer();
        handler.removeCallbacksAndMessages(null);
        loading = true;
        playing = false;
        notifyUi();
        updateNotification();
        requestFocus();
        try {
            player = new MediaPlayer();
            player.setWakeMode(getApplicationContext(),
                    PowerManager.PARTIAL_WAKE_LOCK);
            player.setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build());
            Map<String, String> headers = new HashMap<>();
            headers.put("User-Agent", Radio.USER_AGENT);
            player.setDataSource(this, Uri.parse(stationUrl), headers);
            player.setOnPreparedListener(mp -> {
                retries = 0;
                retrying = false;
                loading = false;
                playing = true;
                try { mp.start(); } catch (Exception e) { onStreamError(); return; }
                toast("🎧 در حال پخش: " + stationName);
                notifyUi();
                updateNotification();
            });
            player.setOnErrorListener((mp, what, extra) -> {
                onStreamError();
                return true;
            });
            player.setOnInfoListener((mp, what, extra) -> {
                if (what == MediaPlayer.MEDIA_INFO_BUFFERING_START) {
                    loading = true; notifyUi(); updateNotification();
                } else if (what == MediaPlayer.MEDIA_INFO_BUFFERING_END) {
                    loading = false; notifyUi(); updateNotification();
                }
                return false;
            });
            player.prepareAsync();
        } catch (Exception e) {
            onStreamError();
        }
    }

    private void onStreamError() {
        releasePlayer();
        playing = false;
        if (Radio.shouldRetry(retries)) {
            retries++;
            retrying = true;
            loading = true;
            notifyUi();
            updateNotification();
            handler.postDelayed(this::connect, Radio.retryDelayMs(retries));
        } else {
            retrying = false;
            loading = false;
            toast("این ایستگاه روی اینترنتت باز نشد؛ یکی دیگر را امتحان کن");
            notifyUi();
            stopForeground(true);
            updateSessionState();
            stopSelf();
        }
    }

    private void pause() {
        handler.removeCallbacksAndMessages(null);
        if (player != null) {
            try { player.pause(); } catch (Exception ignored) {}
        }
        playing = false;
        loading = false;
        retrying = false;
        toast("پخش موقت متوقف شد ⏸");
        notifyUi();
        // Keep the notification (with ▶) but leave foreground so the
        // paused radio does not hold the phone awake.
        stopForeground(false);
        updateNotification();
    }

    /** Live radio: resume = fresh reconnect, never stale start(). */
    private void resume() {
        if (stationUrl == null) {
            toast("اول یک ایستگاه را انتخاب کن 📻");
            stopForeground(true);
            stopSelf();
            return;
        }
        retries = 0;
        foreground();
        connect();
    }

    private void stopPlayback(boolean announce) {
        handler.removeCallbacksAndMessages(null);
        releasePlayer();
        playing = false;
        loading = false;
        retrying = false;
        stationName = null;
        stationUrl = null;
        abandonFocus();
        if (announce) toast("پخش رادیو قطع شد ⏹");
        notifyUi();
        stopForeground(true);
        NotificationManager nm = (NotificationManager)
                getSystemService(NOTIFICATION_SERVICE);
        if (nm != null) nm.cancel(NOTIF_ID);
        updateSessionState();
        stopSelf();
    }

    private void releasePlayer() {
        if (player != null) {
            try { player.stop(); } catch (Exception ignored) {}
            try { player.reset(); } catch (Exception ignored) {}
            try { player.release(); } catch (Exception ignored) {}
            player = null;
        }
    }

    private void requestFocus() {
        if (audioManager == null) return;
        AudioManager.OnAudioFocusChangeListener listener = change -> {
            if (change == AudioManager.AUDIOFOCUS_LOSS
                    || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) {
                if (playing) { pausedByFocusLoss = true; pause(); }
            } else if (change == AudioManager.AUDIOFOCUS_GAIN
                    && pausedByFocusLoss) {
                pausedByFocusLoss = false;
                resume();
            }
        };
        try {
            if (Build.VERSION.SDK_INT >= 26) {
                focusRequest = new AudioFocusRequest.Builder(
                        AudioManager.AUDIOFOCUS_GAIN)
                        .setAudioAttributes(new AudioAttributes.Builder()
                                .setUsage(AudioAttributes.USAGE_MEDIA)
                                .setContentType(
                                        AudioAttributes.CONTENT_TYPE_MUSIC)
                                .build())
                        .setOnAudioFocusChangeListener(listener, handler)
                        .build();
                audioManager.requestAudioFocus(focusRequest);
            } else {
                audioManager.requestAudioFocus(listener,
                        AudioManager.STREAM_MUSIC,
                        AudioManager.AUDIOFOCUS_GAIN);
            }
        } catch (Exception ignored) {}
    }

    private void abandonFocus() {
        if (audioManager == null) return;
        try {
            if (Build.VERSION.SDK_INT >= 26 && focusRequest != null)
                audioManager.abandonAudioFocusRequest(focusRequest);
        } catch (Exception ignored) {}
    }

    private void foreground() {
        Notification n = buildNotification();
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(NOTIF_ID, n,
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
                return;
            }
        } catch (Exception ignored) {}
        try { startForeground(NOTIF_ID, n); } catch (Exception ignored) {}
    }

    private void updateNotification() {
        updateSessionState();
        NotificationManager nm = (NotificationManager)
                getSystemService(NOTIFICATION_SERVICE);
        if (nm != null && stationName != null)
            nm.notify(NOTIF_ID, buildNotification());
    }

    private void updateSessionState() {
        if (session == null) return;
        try {
            session.setMetadata(new MediaMetadata.Builder()
                    .putString(MediaMetadata.METADATA_KEY_TITLE,
                            stationName != null ? stationName : "رادیو فارسی")
                    .putString(MediaMetadata.METADATA_KEY_ARTIST,
                            "قدم‌شمار")
                    .build());
            int state = playing ? PlaybackState.STATE_PLAYING
                    : loading ? PlaybackState.STATE_BUFFERING
                    : PlaybackState.STATE_PAUSED;
            session.setPlaybackState(new PlaybackState.Builder()
                    .setActions(PlaybackState.ACTION_PLAY
                            | PlaybackState.ACTION_PAUSE
                            | PlaybackState.ACTION_STOP)
                    .setState(state, PlaybackState.PLAYBACK_POSITION_UNKNOWN,
                            playing ? 1f : 0f)
                    .build());
        } catch (Exception ignored) {}
    }

    private PendingIntent serviceIntent(String action, int code) {
        Intent i = new Intent(this, RadioService.class).setAction(action);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT
                | (Build.VERSION.SDK_INT >= 23
                        ? PendingIntent.FLAG_IMMUTABLE : 0);
        return PendingIntent.getService(this, code, i, flags);
    }

    private Notification buildNotification() {
        String title = stationName != null ? stationName : "رادیو فارسی";
        String text = loading ? (retrying
                        ? "⏳ در حال وصل شدن دوباره…"
                        : "⏳ در حال وصل شدن…")
                : playing ? "🎧 در حال پخش" : "⏸ متوقف";
        Intent open = new Intent(this, MainActivity.class);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT
                | (Build.VERSION.SDK_INT >= 23
                        ? PendingIntent.FLAG_IMMUTABLE : 0);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CH)
                : new Notification.Builder(this);
        b.setSmallIcon(android.R.drawable.ic_media_play)
                .setContentTitle("📻 " + title)
                .setContentText(text)
                .setContentIntent(PendingIntent.getActivity(this, 0, open, flags))
                .setOngoing(playing || loading)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .addAction(playing || loading
                                ? android.R.drawable.ic_media_pause
                                : android.R.drawable.ic_media_play,
                        playing || loading ? "توقف موقت" : "پخش",
                        serviceIntent(ACTION_TOGGLE, 1))
                .addAction(android.R.drawable.ic_menu_close_clear_cancel,
                        "قطع پخش", serviceIntent(ACTION_STOP, 2));
        if (session != null && Build.VERSION.SDK_INT >= 21) {
            b.setStyle(new Notification.MediaStyle()
                    .setMediaSession(session.getSessionToken())
                    .setShowActionsInCompactView(0, 1));
        }
        return b.build();
    }

    private void toast(String msg) {
        handler.post(() -> Toast.makeText(this, msg,
                Toast.LENGTH_SHORT).show());
    }

    private void notifyUi() {
        Runnable r = uiListener;
        if (r != null) handler.post(r);
    }

    @Override public void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        releasePlayer();
        abandonFocus();
        if (session != null) {
            session.setActive(false);
            session.release();
            session = null;
        }
        playing = false;
        loading = false;
        retrying = false;
        notifyUi();
        super.onDestroy();
    }
}
