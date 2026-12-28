package ir.sabkhone.pedometer;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.Context;
import android.content.Intent;
import android.content.res.Configuration;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.PowerManager;
import android.text.TextUtils;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.provider.Settings;
import android.widget.HorizontalScrollView;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;
import android.widget.FrameLayout;
import android.content.SharedPreferences;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public class MainActivity extends Activity {
    /** Widget reset button: open app and ask before zeroing today. */
    public static final String EXTRA_CONFIRM_RESET = "confirm_reset_today";
    private static final int REQ_EXPORT = 11, REQ_IMPORT = 12, REQ_PERM = 13, REQ_CSV = 14, REQ_BLE = 15;
    private static final int REQ_PERM_ROW = 16, REQ_ROUTE_PERM = 17;
    private static final int REQ_GALLERY = 18;
    private static final int REQ_PHOTO_GALLERY = 19, REQ_PHOTO_CAMERA = 20;
    /** Route awaiting gallery permission on Android < 10 (v0.1.31). */
    private Route.Session pendingGalleryRoute;
    // share-card state (v0.1.50): survives the photo picker round trip
    private Route.Session shareCardRoute;
    private java.util.List<Route.Point> shareCardPts;
    private android.graphics.Bitmap shareCardPhoto;
    private Route.ShareCardLayout shareCardLayout =
            Route.ShareCardLayout.MAP_TOP;
    private android.widget.ImageView shareCardPreview;
    private Button shareCardPhotoBtn, shareCardRemoveBtn;
    private final java.util.List<Button> shareCardLayoutBtns =
            new ArrayList<>();
    private Typeface font, fontBold;
    private Db db;
    private Profile profile;
    /** True once a profile was saved (drives save vs update label). */
    private boolean profileSaved = false;
    private LinearLayout content;
    private ScrollView scrollView;
    /** Settings accordion: title of the open section (session memory). */
    private String openSettingsSection = null;
    private boolean freePlayerOpen = false; // home player card (v0.1.51)
    // in-app podcast player (v0.1.55): static so playback survives
    // tab switches/recreate; stopped only by the user or completion
    private static android.media.MediaPlayer podcastPlayer;
    private static String podcastNowTitle = "";
    private static String podcastNowUrl = "";
    private Podcast.Feed podcastOpenFeed;
    private java.util.List<Podcast.Episode> podcastEpisodes;
    private boolean podcastLoading = false;
    private TextView podcastNowView;
    private PlayPauseView podcastPlayBtn;
    private SeekBar podcastSeek;
    private TextView podcastTimeView;
    private boolean podcastSeeking = false;
    /** Inner podcast/service box scroll, preserved across rerenders
     *  (v0.1.59: rerender used to reset it and the page jumped). */
    private int podcastBoxScrollY = 0;
    /** Episode-selection popup (v0.1.60): tapping a podcast tile
     *  opens this dialog; episodes load into its own scroll list. */
    private AlertDialog podcastDialog;
    private LinearLayout podcastDialogList;
    /** Floating Google «G» button over home (v0.1.59). */
    private android.view.View googleFab;
    private Runnable googleFadeBack;
    private final List<Button> sectionHeaders = new ArrayList<>();
    private final List<LinearLayout> sectionBodies = new ArrayList<>();
    private final List<String> sectionTitles = new ArrayList<>();
    private final Handler ui = new Handler(Looper.getMainLooper());
    private Runnable ticker;
    private int tab = 0; // 0 home, 1 reports, 2 history, 3 profile, 4 settings
    private int historyMonthOffset = 0;
    private BleManager ble;
    private TextView bleStatusView, bleVitalsView;
    private LinearLayout bleListView;
    private int reportMode = 0;
    /** Set when we sent the user to the battery-exemption screen. */
    private boolean batteryExemptionAsked = false; // 0 daily(7d), 1 weekly summary, 2 monthly

    // theme-driven palette (selectable in settings, persisted)
    private Themes.Theme theme = Themes.byId(null);
    private int TEAL, TEAL_DARK, ORANGE, CORAL, BG, CARD, MUTED, PINK_SOFT, MINT_SOFT;

    private void applyThemeColors() {
        TEAL = theme.accent; TEAL_DARK = theme.text; ORANGE = theme.secondary;
        CORAL = theme.primary; BG = theme.bg; CARD = theme.card; MUTED = theme.muted;
        PINK_SOFT = theme.softPrimary; MINT_SOFT = theme.softAccent;
        Palette.apply(theme);
    }

    // --- display units (storage stays kg/km; prefs only switch display) ---
    private boolean weightLb() {
        return getSharedPreferences("pedometer", MODE_PRIVATE)
                .getBoolean("unit_weight_lb", false);
    }
    private boolean distanceMile() {
        return getSharedPreferences("pedometer", MODE_PRIVATE)
                .getBoolean("unit_distance_mile", false);
    }
    private String weightUnitFa() { return weightLb() ? "پوند" : "کیلوگرم"; }
    private String distUnitFa() { return distanceMile() ? "مایل" : "کیلومتر"; }
    private String fmtWeight(double kg, int dec) {
        return Fa.num(weightLb() ? Plan.kgToLb(kg) : kg, dec) + " " + weightUnitFa();
    }
    private String fmtDist(double km, int dec) {
        return Fa.num(distanceMile() ? Plan.kmToMile(km) : km, dec) + " " + distUnitFa();
    }
    private String fmtSpeed(double kmh) {
        return distanceMile() ? Fa.num(Plan.kmToMile(kmh), 1) + " mph"
                : Fa.num(kmh, 1) + " km/h";
    }

    private void loadTheme() {
        SharedPreferences prefs = getSharedPreferences("pedometer", MODE_PRIVATE);
        // Before 0.1.4 only the manual picker wrote theme_id, so an existing
        // value with no manual flag is a manual choice: protect it.
        if (prefs.contains(Themes.PREF_KEY) && !prefs.contains(Themes.PREF_MANUAL))
            prefs.edit().putBoolean(Themes.PREF_MANUAL, true).apply();
        theme = Themes.byId(prefs.getString(Themes.PREF_KEY, Themes.DEFAULT_ID));
        applyThemeColors();
    }

    /** UI state carried across recreate() for a font-size change (same
     *  process, so statics survive): tab, open settings section, scroll. */
    private static int restoreTab = -1;
    private static String restoreSection = null;
    private static int restoreScrollY = 0;
    private static boolean suppressSplashOnce = false;

    /** The app runs at its OWN font scale, not the phone's (Pouria,
     *  2026-12-28: large system font broke the layout). Default معمولی
     *  (1.0) whatever the phone is set to; بزرگ/خیلی بزرگ are chosen
     *  inside the app. Applied here so every view, dialog and toast
     *  created from this activity inherits it. */
    @Override protected void attachBaseContext(Context base) {
        String id = base.getSharedPreferences("pedometer", MODE_PRIVATE)
                .getString(FontSize.PREF_KEY, FontSize.DEFAULT_ID);
        Configuration cfg = new Configuration(base.getResources().getConfiguration());
        cfg.fontScale = FontSize.scaleFor(id);
        super.attachBaseContext(base.createConfigurationContext(cfg));
    }

    /** Recreate with the new font scale, landing back on the same tab,
     *  same open settings section, same scroll position, no splash. */
    private void recreatePreservingUi() {
        restoreTab = tab;
        restoreSection = openSettingsSection;
        restoreScrollY = scrollView == null ? 0 : scrollView.getScrollY();
        suppressSplashOnce = true;
        recreate();
    }

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        CrashLog.install(this);
        db = Db.get(this);
        loadTheme();
        profile = db.loadProfile();
        profileSaved = profile != null;
        try {
            font = Typeface.createFromAsset(getAssets(), "fonts/Vazirmatn-Regular.ttf");
            fontBold = Typeface.createFromAsset(getAssets(), "fonts/Vazirmatn-Bold.ttf");
        } catch (Exception e) { font = Typeface.DEFAULT; fontBold = Typeface.DEFAULT_BOLD; }
        // Fresh install: profile is null until the user saves it. Defaults
        // MUST be set before buildShell(), because buildShell() immediately
        // renders a tab and every tab dereferences profile (v0.1.9 crash:
        // buildShell ran first, showHome hit profile.calories() on null).
        if (profile == null) { profile = Profile.defaults(); tab = 3; }
        if (restoreTab >= 0) {
            tab = restoreTab;
            openSettingsSection = restoreSection;
            restoreTab = -1; restoreSection = null;
        }
        buildShell();
        if (restoreScrollY > 0 && scrollView != null) {
            final int y = restoreScrollY;
            restoreScrollY = 0;
            scrollView.post(() -> scrollView.scrollTo(0, y));
        }
        // Toast queued before a font-size recreate (a toast shown right
        // before recreate can be swallowed with the old window).
        SharedPreferences prefs0 = getSharedPreferences("pedometer", MODE_PRIVATE);
        String pendingToast = prefs0.getString("pending_toast", null);
        if (pendingToast != null) {
            prefs0.edit().remove("pending_toast").apply();
            toast(pendingToast);
        }
        handleOAuthRedirect(getIntent());
        StepService.noteVersionIfChanged(this);
        StepService.todayStepsAuthoritative(this);
        maybeAutoStartCounting();
        checkUpdateSilently();
        if (!suppressSplashOnce) {
            maybeShowWhatsNewOnce();
            try { showSplash(); } catch (Exception ignored) { /* splash is decorative */ }
        }
        suppressSplashOnce = false;
        if (getIntent() != null
                && getIntent().getBooleanExtra(EXTRA_CONFIRM_RESET, false))
            confirmResetToday();
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleOAuthRedirect(intent);
        if (intent != null && intent.getBooleanExtra(EXTRA_CONFIRM_RESET, false))
            confirmResetToday();
    }

    @Override protected void onResume() {
        super.onResume();
        // App open/foreground: widget must match the app right away,
        // even if a launcher dropped an earlier update (v0.1.25).
        StepService.todayStepsAuthoritative(this);
        maybeAutoStartCounting();
        PedometerWidget.refreshAll(this);
        PedometerWidgetLarge.refreshAll(this);
        if (batteryExemptionAsked) {
            batteryExemptionAsked = false;
            toast(isBatteryExempt()
                    ? "اجازه اجرای پس‌زمینه فعال شد ✅ شمارش با صفحه خاموش هم ادامه دارد"
                    : "اجازه اجرای پس‌زمینه فعال نشد؛ گوشی ممکن است شمارش را در پس‌زمینه ببندد");
            if (tab == 4) rerenderPreservingScroll();
        }
        ticker = new Runnable() {
            @Override public void run() {
                if (tab == 0) showTab();
                ui.postDelayed(this, 3000);
            }
        };
        ui.postDelayed(ticker, 3000);
    }

    @Override protected void onPause() {
        super.onPause();
        if (ticker != null) ui.removeCallbacks(ticker);
    }


    // ---------- splash: sunrise walking photo + motivational quote ----------
    private void showSplash() {
        SharedPreferences prefs = getSharedPreferences("pedometer", MODE_PRIVATE);
        long launches = prefs.getLong("launch_count", 0) + 1;
        prefs.edit().putLong("launch_count", launches).apply();
        // Quotes are bundled Persian only (v0.1.16); clear any English
        // quote cached by older versions so it never shows again.
        if (prefs.contains("quote_text") || prefs.contains("quote_author"))
            prefs.edit().remove("quote_text").remove("quote_author").apply();
        long epochDay = System.currentTimeMillis() / 86400000L;
        Quotes.Quote quote = Quotes.choose(launches, epochDay);

        FrameLayout overlay = new FrameLayout(this);
        PhotoView splashArt = new PhotoView(this, "photo-splash.jpg");
        splashArt.gradientOverlay = true;
        overlay.addView(splashArt,
                new FrameLayout.LayoutParams(-1, -1));
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        box.setPadding(dp(28), dp(40), dp(28), dp(24));
        TextView title = tv("قدم‌شمار 👣", 30, Color.WHITE, true);
        title.setGravity(Gravity.CENTER);
        box.addView(title);
        LinearLayout cardBox = new LinearLayout(this);
        cardBox.setOrientation(LinearLayout.VERTICAL);
        cardBox.setPadding(dp(20), dp(16), dp(20), dp(16));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.argb(178, Color.red(CARD), Color.green(CARD), Color.blue(CARD)));
        bg.setCornerRadius(dp(28));
        cardBox.setBackground(bg);
        cardBox.setElevation(dp(8));
        TextView q = tv("«" + quote.text + "»", 21, TEAL_DARK, true);
        q.setGravity(Gravity.CENTER);
        cardBox.addView(q);
        if (!quote.author.isEmpty()) {
            TextView a = tv("— " + quote.author, 15, CORAL, true);
            a.setGravity(Gravity.CENTER);
            cardBox.addView(a);
        }
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(18);
        box.addView(cardBox, lp);
        TextView hint = tv("برای ورود، روی صفحه بزن", 13, Color.WHITE, true);
        hint.setGravity(Gravity.CENTER);
        box.addView(hint);
        overlay.addView(box, new FrameLayout.LayoutParams(-1, -2, Gravity.TOP));
        addContentView(overlay, new FrameLayout.LayoutParams(-1, -1));

        Runnable dismiss = () -> {
            if (overlay.getParent() != null)
                ((android.view.ViewGroup) overlay.getParent()).removeView(overlay);
        };
        overlay.setOnClickListener(v -> { ui.removeCallbacks(dismiss); dismiss.run(); });
        ui.postDelayed(dismiss, 4500); // time to read the quote; tap dismisses
    }

    // ---------- shell ----------
    private void buildShell() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(18), dp(14), dp(22), dp(16));
        header.setElevation(dp(6));
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{theme.headerFrom, theme.headerTo});
        float hr = dp(28);
        g.setCornerRadii(new float[]{0, 0, 0, 0, hr, hr, hr, hr});
        header.setBackground(g);
        // each page gets its own real photo matching its topic (no heads)
        String[] headerAssets = {"photo-header.jpg", "photo-reports.jpg",
                "photo-history.jpg", "photo-profile.jpg", "photo-settings.jpg"};
        float[][] headerFocus = {{0.35f, 0.5f}, {0.30f, 0.5f}, {0.5f, 0.62f},
                {0.72f, 0.5f}, {0.5f, 0.32f}};
        // profile tab: the user's Google photo when connected and cached,
        // otherwise our default profile photo
        PhotoView headerPhoto = tab == 3
                ? new PhotoView(this, GoogleAuth.profilePhotoFile(this), headerAssets[tab])
                : new PhotoView(this, headerAssets[tab]);
        headerPhoto.cornerRadius = dp(20);
        headerPhoto.focusX = headerFocus[tab][0];
        headerPhoto.focusY = headerFocus[tab][1];
        header.addView(headerPhoto, new LinearLayout.LayoutParams(dp(64), dp(76)));
        LinearLayout headerText = new LinearLayout(this);
        headerText.setOrientation(LinearLayout.VERTICAL);
        headerText.setPadding(dp(6), 0, 0, 0);
        TextView headerTitle = tv("👟 قدم‌شمار", 26, theme.onHeader, true);
        headerTitle.setMaxLines(2);
        headerText.addView(headerTitle);
        TextView headerSub = tv("👣 قدم‌هایت را بشمار، کالری بسوزان", 13,
                theme.onHeader, false);
        headerSub.setMaxLines(3); // wraps at large system font, never clipped
        headerText.addView(headerSub);
        header.addView(headerText, new LinearLayout.LayoutParams(0, -2, 1));
        root.addView(header);

        scrollView = new ScrollView(this);
        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(18), dp(18), dp(18), dp(22));
        scrollView.addView(content);
        // Floating Google «G» over the home page bottom (v0.1.59):
        // semi-transparent so it never hides content, fades further
        // while scrolling, tap = sign-in, long-press = offline choice,
        // hidden once signed in (existing homePrompt logic).
        FrameLayout scrollFrame = new FrameLayout(this);
        scrollFrame.addView(scrollView,
                new FrameLayout.LayoutParams(-1, -1));
        googleFab = new GoogleGView(this);
        googleFab.setContentDescription("ورود با گوگل");
        googleFab.setElevation(dp(6));
        googleFab.setAlpha(0.62f);
        googleFab.setOnClickListener(v -> GoogleAuth.startSignIn(this));
        googleFab.setOnLongClickListener(v -> {
            showGoogleSignInDialog();
            return true;
        });
        FrameLayout.LayoutParams fabLp = new FrameLayout.LayoutParams(
                dp(56), dp(56), Gravity.BOTTOM | Gravity.END);
        fabLp.setMargins(dp(16), dp(16), dp(16), dp(16));
        scrollFrame.addView(googleFab, fabLp);
        scrollView.setOnScrollChangeListener((v, x, y, ox, oy) -> {
            if (googleFab == null
                    || googleFab.getVisibility() != View.VISIBLE) return;
            googleFab.setAlpha(0.28f); // fade while scrolling over content
            if (googleFadeBack != null) ui.removeCallbacks(googleFadeBack);
            googleFadeBack = () -> {
                if (googleFab != null) googleFab.setAlpha(0.62f);
            };
            ui.postDelayed(googleFadeBack, 700);
        });
        root.addView(scrollFrame, new LinearLayout.LayoutParams(-1, 0, 1));

        LinearLayout nav = new LinearLayout(this);
        nav.setOrientation(LinearLayout.HORIZONTAL);
        nav.setBackgroundColor(CARD);
        nav.setPadding(dp(10), dp(8), dp(10), dp(10));
        nav.setElevation(dp(10));
        // icon over label, equal widths, label always one line (v0.1.13:
        // «تنظیمات» used to wrap under its icon in the plain button)
        String[] navIcons = {"🏠", "📊", "📅", "👤", "⚙️"};
        String[] labels = {"خانه", "گزارش", "تاریخچه", "پروفایل", "تنظیمات"};
        for (int i = 0; i < labels.length; i++) {
            final int idx = i;
            LinearLayout item = new LinearLayout(this);
            item.setOrientation(LinearLayout.VERTICAL);
            item.setGravity(Gravity.CENTER);
            item.setPadding(dp(2), dp(6), dp(2), dp(6));
            item.setClickable(true);
            item.setFocusable(true);
            item.setContentDescription(labels[i]);
            if (i == tab) {
                GradientDrawable pill = new GradientDrawable();
                pill.setCornerRadius(dp(14));
                pill.setColor(PINK_SOFT);
                item.setBackground(pill);
            }
            TextView icon = tv(navIcons[i], 20, i == tab ? CORAL : MUTED, false);
            icon.setGravity(Gravity.CENTER);
            icon.setPadding(0, 0, 0, 0);
            TextView label = tv(labels[i], 11, i == tab ? CORAL : MUTED, i == tab);
            label.setGravity(Gravity.CENTER);
            label.setSingleLine(true);
            label.setEllipsize(TextUtils.TruncateAt.END);
            autoFit(label, 8, 11); // shrinks instead of truncating at big font
            label.setPadding(0, dp(2), 0, 0);
            item.addView(icon);
            item.addView(label);
            item.setOnClickListener(v -> { tab = idx; buildShell(); });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
            lp.setMargins(dp(2), 0, dp(2), 0);
            nav.addView(item, lp);
        }
        root.addView(nav);
        setContentView(root);
        showTab();
    }

    private void showTab() {
        final int keepY = scrollView == null ? 0 : scrollView.getScrollY();
        content.removeAllViews();
        if (tab == 0) showHome();
        else if (tab == 1) showReports();
        else if (tab == 2) showHistory();
        else if (tab == 3) showProfile();
        else showSettings();
        if (keepY > 0 && scrollView != null)
            scrollView.post(() -> scrollView.scrollTo(0, keepY));
        updateGoogleFab();
    }

    /** Floating Google button: home tab only, until signed in. */
    private void updateGoogleFab() {
        if (googleFab == null) return;
        boolean show = tab == 0 && GoogleAuth.homePrompt(
                GoogleAuth.isSignedIn(this),
                GoogleAuth.offlineChosen(this)) != GoogleAuth.HomePrompt.NONE;
        googleFab.setVisibility(show ? View.VISIBLE : View.GONE);
        if (show) googleFab.setAlpha(0.62f);
    }

    /** Rebuild the whole shell (theme/unit change) without losing the
     *  scroll position or the open settings section. */
    private void rerenderPreservingScroll() {
        final int keepY = scrollView == null ? 0 : scrollView.getScrollY();
        buildShell();
        if (keepY > 0 && scrollView != null)
            scrollView.post(() -> scrollView.scrollTo(0, keepY));
    }

    /** ScrollView that wins touch against the page scroll (v0.1.59):
     *  the old setOnTouchListener never fired when a finger landed on
     *  a button inside, so the outer page intercepted the drag, the
     *  page jumped and episodes could not be selected. Claiming the
     *  gesture on DOWN in dispatchTouchEvent covers children too;
     *  plain taps still click. */
    static final class NestedScrollBox extends ScrollView {
        NestedScrollBox(Context ctx) { super(ctx); }
        @Override public boolean dispatchTouchEvent(android.view.MotionEvent ev) {
            int a = ev.getActionMasked();
            if (a == android.view.MotionEvent.ACTION_DOWN
                    && getParent() != null)
                getParent().requestDisallowInterceptTouchEvent(true);
            else if ((a == android.view.MotionEvent.ACTION_UP
                    || a == android.view.MotionEvent.ACTION_CANCEL)
                    && getParent() != null)
                getParent().requestDisallowInterceptTouchEvent(false);
            return super.dispatchTouchEvent(ev);
        }
    }

    /** Google «G» logo drawn with arcs (v0.1.59 floating button):
     *  red top, yellow left, green bottom, blue right + bar, on a
     *  white circle. No bundled logo asset needed. */
    static final class GoogleGView extends View {
        GoogleGView(Context ctx) { super(ctx); }
        @Override protected void onDraw(android.graphics.Canvas cv) {
            super.onDraw(cv);
            float w = getWidth(), h = getHeight();
            float cx = w / 2f, cy = h / 2f, r = Math.min(w, h) / 2f;
            android.graphics.Paint paint = new android.graphics.Paint(
                    android.graphics.Paint.ANTI_ALIAS_FLAG);
            paint.setColor(Color.WHITE);
            cv.drawCircle(cx, cy, r, paint);
            float ring = r * 0.62f, stroke = r * 0.30f;
            android.graphics.RectF oval = new android.graphics.RectF(
                    cx - ring, cy - ring, cx + ring, cy + ring);
            paint.setStyle(android.graphics.Paint.Style.STROKE);
            paint.setStrokeWidth(stroke);
            // arcs clockwise from the right gap: blue, green, yellow, red
            paint.setColor(Color.parseColor("#4285F4"));
            cv.drawArc(oval, -20, 65, false, paint);
            paint.setColor(Color.parseColor("#34A853"));
            cv.drawArc(oval, 45, 95, false, paint);
            paint.setColor(Color.parseColor("#FBBC05"));
            cv.drawArc(oval, 140, 80, false, paint);
            paint.setColor(Color.parseColor("#EA4335"));
            cv.drawArc(oval, 220, 120, false, paint);
            // blue horizontal bar to the center
            paint.setStyle(android.graphics.Paint.Style.FILL);
            paint.setColor(Color.parseColor("#4285F4"));
            cv.drawRect(cx - stroke * 0.1f, cy - stroke / 2f,
                    cx + ring + stroke / 2f, cy + stroke / 2f, paint);
        }
    }

    /** Drawn play/pause icon (v0.1.59): teal circle, white triangle
     *  for play, white bars for pause — a real drawn ▶, not emoji. */
    static final class PlayPauseView extends View {
        boolean playing;
        int circleColor;
        PlayPauseView(Context ctx, int circleColor) {
            super(ctx);
            this.circleColor = circleColor;
            setClickable(true);
            setFocusable(true);
        }
        @Override protected void onDraw(android.graphics.Canvas cv) {
            super.onDraw(cv);
            float w = getWidth(), h = getHeight();
            float cx = w / 2f, cy = h / 2f, r = Math.min(w, h) / 2f;
            android.graphics.Paint paint = new android.graphics.Paint(
                    android.graphics.Paint.ANTI_ALIAS_FLAG);
            paint.setColor(circleColor);
            cv.drawCircle(cx, cy, r, paint);
            paint.setColor(Color.WHITE);
            if (playing) {
                float bw = r * 0.22f, bh = r * 0.95f, gap = r * 0.18f;
                cv.drawRoundRect(cx - gap - bw, cy - bh / 2,
                        cx - gap, cy + bh / 2, bw / 2, bw / 2, paint);
                cv.drawRoundRect(cx + gap, cy - bh / 2,
                        cx + gap + bw, cy + bh / 2, bw / 2, bw / 2, paint);
            } else {
                android.graphics.Path tri = new android.graphics.Path();
                float tw = r * 0.85f, th = r * 1.0f;
                tri.moveTo(cx - tw * 0.38f, cy - th / 2);
                tri.lineTo(cx - tw * 0.38f, cy + th / 2);
                tri.lineTo(cx + tw * 0.62f, cy);
                tri.close();
                cv.drawPath(tri, paint);
            }
        }
    }

    /** Drawn stop icon: orange circle, white rounded square. */
    static final class StopView extends View {
        int circleColor;
        StopView(Context ctx, int circleColor) {
            super(ctx);
            this.circleColor = circleColor;
            setClickable(true);
            setFocusable(true);
        }
        @Override protected void onDraw(android.graphics.Canvas cv) {
            super.onDraw(cv);
            float w = getWidth(), h = getHeight();
            float cx = w / 2f, cy = h / 2f, r = Math.min(w, h) / 2f;
            android.graphics.Paint paint = new android.graphics.Paint(
                    android.graphics.Paint.ANTI_ALIAS_FLAG);
            paint.setColor(circleColor);
            cv.drawCircle(cx, cy, r, paint);
            paint.setColor(Color.WHITE);
            float half = r * 0.42f;
            cv.drawRoundRect(cx - half, cy - half, cx + half, cy + half,
                    r * 0.12f, r * 0.12f, paint);
        }
    }

    // ---------- home ----------
    private void showHome() {
        long today = Stats.todayEpochDay();
        long steps = db.stepsOn(today);
        // Decorative card: failure degrades to no card, never a crash.
        try { addGoogleHomePrompt(); } catch (Exception ignored) {}

        LinearLayout card = card();
        int goal = StepService.savedGoal(this);
        PhotoView homePhoto = new PhotoView(this, "photo-banner.jpg");
        homePhoto.cornerRadius = dp(24);
        homePhoto.focusY = 0.45f; // running shoes on a park path
        LinearLayout.LayoutParams mp = new LinearLayout.LayoutParams(-1, dp(170));
        mp.bottomMargin = dp(10);
        card.addView(homePhoto, mp);
        TextView cheer = tv(steps >= goal ? "آفرین! امروز به هدف رسیدی 🎉"
                : steps >= goal / 2 ? "نصف راه را رفتی، ادامه بده 💪"
                : steps > 0 ? "شروع خوبی است، قدم‌قدم جلو برو"
                : StepService.running ? "هنوز قدمی ثبت نشده؛ راه برو تا شمرده شود 👟"
                : StepService.idlePaused(this)
                        ? Features.idleStatusFa(Diagnostics.minutesSince(
                                StepService.idleSinceMs(this),
                                System.currentTimeMillis())) + " 👟"
                : StepService.manualPause(this)
                        ? "شمارش را خودت متوقف کرده‌ای؛ برای ادامه «شروع شمارش» را بزن"
                        : "هنوز قدمی ثبت نشده؛ شروع شمارش را بزن 👟", 15, TEAL_DARK, true);
        cheer.setGravity(Gravity.CENTER);
        card.addView(cheer);
        RingView ring = new RingView(this);
        ring.font = fontBold;
        ring.steps = steps;
        ring.goal = goal;
        LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(-2, -2);
        rp.gravity = Gravity.CENTER_HORIZONTAL;
        card.addView(ring, rp);
        content.addView(card);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.addView(statCard("🔥 کالری سوخته", Fa.num(profile.calories(steps), 0) + " کالری",
                        PINK_SOFT),
                new LinearLayout.LayoutParams(0, -2, 1));
        row.addView(statCard("📏 مسافت", fmtDist(profile.distanceKm(steps), 2),
                        MINT_SOFT),
                new LinearLayout.LayoutParams(0, -2, 1));
        content.addView(row);

        boolean sensor = StepService.hasStepSensor(this);
        LinearLayout modeCard = card();
        int sens = StepService.savedSensitivity(this);
        modeCard.addView(tv(sensor
                ? "📡 حالت شمارش: سنسور قدم‌شمار گوشی ✅"
                : "📡 حالت شمارش: شتاب‌سنج (این گوشی سنسور قدم‌شمار ندارد؛ دقت تقریبی است)"
                        + "\n🎚️ حساسیت تشخیص قدم: " + StepDetector.labelFa(sens)
                        + " (" + Fa.num(sens) + " از " + Fa.num(10) + ") — از تنظیمات قابل تغییر است"
                        + "\n👖 جای گوشی مهم است: جیب شلوار دقیق‌تر از کیف و دست است؛"
                        + " اگر گاهی نمی‌شمرد، «اجازه اجرای پس‌زمینه» در تنظیمات را فعال کن.",
                13, TEAL_DARK, false));
        content.addView(modeCard);
        // professional counting-status card (v0.1.39): idle state is
        // visible with its duration, manual/saver states stay distinct
        LinearLayout statusCard = card();
        boolean saverPaused = getSharedPreferences("pedometer", MODE_PRIVATE)
                .getBoolean(StepService.PREF_PAUSED_BY_SAVER, false);
        statusCard.addView(tv(Features.countingStatusFa(
                StepService.countingStatus(this),
                Diagnostics.minutesSince(StepService.lastStepAtMs(this),
                        System.currentTimeMillis()),
                Diagnostics.minutesSince(StepService.idleSinceMs(this),
                        System.currentTimeMillis())), 14, TEAL_DARK, true));
        // live activity estimate (v0.1.51): walk / fast walk / run
        // from cadence, labeled estimate, only while walking
        String actLine = Movement.liveLineFa(StepService.liveCadenceSpm());
        if (!actLine.isEmpty()
                && StepService.countingStatus(this)
                        == Features.STATUS_WALKING) {
            statusCard.addView(tv(actLine, 14, TEAL_DARK, true));
            statusCard.addView(caption(Movement.explainFa()));
        }
        content.addView(statusCard);
        try { addHomeMapCard(); } catch (Exception ignored) {}

        Button toggle = bigButton(StepService.running ? "⏸ توقف شمارش"
                        : StepService.idlePaused(this) ? "▶ ادامه شمارش" : "▶ شروع شمارش",
                StepService.running ? ORANGE : CORAL);
        toggle.setOnClickListener(v -> {
            if (StepService.running) {
                startService(new Intent(this, StepService.class).setAction(StepService.ACTION_PAUSE));
                toast("شمارش قدم متوقف شد؛ تا خودت شروع نکنی، خودکار شروع نمی‌شود");
                ui.postDelayed(this::showTab, 400);
            } else {
                requestPermissionsThenStart();
            }
        });
        content.addView(toggle);
        content.addView(caption(StepService.idlePaused(this) && !StepService.running
                ? "شمارش بعد از ۵ دقیقه بی‌قدمی موقت ایستاده است؛ لازم نیست دکمه "
                        + "بزنی، راه برو خودش ادامه می‌دهد و قدم‌های همین مدت هم "
                        + "شمرده می‌شوند. دکمه ادامه فقط برای شروع همین حالا است."
                : StepService.running
                ? "شمارش خودکار است: لازم نیست برای هر راه رفتن دکمه بزنی و با باز "
                        + "کردن برنامه هم خودش شروع می‌شود. با زدن توقف، شمارش همین حالا "
                        + "می‌ایستد و تا خودت شروع نکنی خودکار شروع نمی‌شود؛ اگر ثبت مسیر "
                        + "روشن بوده مسیرت ذخیره می‌شود."
                : "با زدن شروع، قدم‌هایت با سنسور گوشی شمرده و فقط روی همین گوشی ذخیره "
                        + "می‌شود و از آن به بعد با باز کردن برنامه شمارش خودش شروع می‌شود. "
                        + "اگر ثبت مسیر را روشن کرده باشی، مسیر GPS هم فقط روی گوشی ذخیره "
                        + "می‌شود؛ وگرنه موقعیتت اصلاً ثبت نمی‌شود."));
        Button resetToday = bigButton("🔄 صفر کردن قدم‌های امروز", TEAL);
        resetToday.setOnClickListener(v -> confirmResetToday());
        content.addView(resetToday);
        content.addView(caption("فقط قدم‌های امروز صفر می‌شود و شمارش از همان لحظه "
                + "از صفر ادامه پیدا می‌کند؛ روزهای قبلی و تاریخچه دست نمی‌خورند. "
                + "قبلش از تو تأیید گرفته می‌شود. همین دکمه روی ویجت‌ها هم هست."));
        LinearLayout row2 = new LinearLayout(this);
        row2.setOrientation(LinearLayout.HORIZONTAL);
        row2.addView(statCard("⏱️ زمان فعال",
                        Fa.num(Features.activeMinutes(steps), 0) + " دقیقه", MINT_SOFT),
                new LinearLayout.LayoutParams(0, -2, 1));
        row2.addView(statCard("🚶 سرعت",
                        fmtSpeed(Features.speedKmh(steps, profile)), PINK_SOFT),
                new LinearLayout.LayoutParams(0, -2, 1));
        row2.addView(statCard("🎯 هدف امروز",
                        Fa.num(Features.goalPercentRaw(steps, goal)) + "٪", MINT_SOFT),
                new LinearLayout.LayoutParams(0, -2, 1));
        content.addView(row2);
        content.addView(caption("زمان فعال و سرعت تخمینی‌اند و از روی قدم‌ها "
                + "حساب می‌شوند، نه اندازه‌گیری مستقیم."));

        // today's remaining plan (short line; full plan is in profile)
        long remaining = Plan.remainingSteps(steps, goal);
        LinearLayout planLine = card();
        planLine.addView(tv(remaining > 0
                ? "🎯 برنامه امروز: " + Fa.num(remaining) + " قدم دیگر تا هدف — حدود "
                        + Fa.num(Plan.minutesForSteps(remaining), 0)
                        + " دقیقه پیاده‌روی با سرعت متوسط (حدود ۱۰۰ قدم در دقیقه)، "
                        + fmtDist(profile.distanceKm(remaining), 2)
                : "🎯 هدف امروز کامل شده ✅ آفرین!", 14, TEAL_DARK, true));
        content.addView(planLine);
        try { addFreePlayerCard(); } catch (Exception ignored) {}

        // water counter
        SharedPreferences prefs = getSharedPreferences("pedometer", MODE_PRIVATE);
        String waterKey = "water_" + today;
        int glasses = prefs.getInt(waterKey, 0);
        LinearLayout wCard = card();
        wCard.addView(tv("💧 آب امروز: " + Fa.num(glasses) + " لیوان از " + Fa.num(8), 16, TEAL_DARK, true));
        LinearLayout wRow = new LinearLayout(this);
        wRow.setOrientation(LinearLayout.HORIZONTAL);
        wRow.setGravity(Gravity.CENTER_VERTICAL);
        // equal round buttons (v0.1.13: text-length made +/- different sizes)
        Button wPlus = roundButton("➕", TEAL);
        wPlus.setContentDescription("یک لیوان آب خوردم");
        wPlus.setOnClickListener(v -> {
            prefs.edit().putInt(waterKey, Math.min(30, glasses + 1)).apply();
            toast("💧 یک لیوان ثبت شد؛ امروز " + Fa.num(Math.min(30, glasses + 1)) + " لیوان");
            showTab();
        });
        Button wMinus = roundButton("➖", ORANGE);
        wMinus.setContentDescription("کم کردن یک لیوان");
        wMinus.setOnClickListener(v -> {
            prefs.edit().putInt(waterKey, Math.max(0, glasses - 1)).apply();
            toast("💧 یک لیوان کم شد؛ امروز " + Fa.num(Math.max(0, glasses - 1)) + " لیوان");
            showTab();
        });
        TextView wMid = tv("🥤 یک لیوان", 15, TEAL_DARK, true);
        wMid.setGravity(Gravity.CENTER);
        wRow.addView(wMinus);
        wRow.addView(wMid, new LinearLayout.LayoutParams(0, -2, 1));
        wRow.addView(wPlus);
        wCard.addView(wRow);
        wCard.addView(caption("فقط تعداد لیوان‌های آب امروز روی گوشی ثبت می‌شود تا "
                + "یادت بماند چقدر آب خورده‌ای؛ جایی فرستاده نمی‌شود."));
        content.addView(wCard);

        Button share = bigButton("📤 اشتراک نتیجه امروز", CORAL);
        share.setOnClickListener(v -> shareToday(steps, goal));
        content.addView(share);
        content.addView(caption("با زدن این دکمه، خودت انتخاب می‌کنی عکس و متن نتیجه "
                + "امروز (قدم، درصد هدف، مسافت و کالری) برای چه کسی یا کدام برنامه "
                + "فرستاده شود؛ برنامه خودش چیزی نمی‌فرستد. آمار فقط روی همین گوشی "
                + "ذخیره می‌شود و مسافت و سرعت از طول قدم تخمین زده می‌شوند"
                + (StepService.routeEnabled(this)
                        ? "؛ مسیر GPS فقط هنگام شمارش و فقط روی گوشی ثبت می‌شود."
                        : " (GPS نیست؛ ثبت مسیر از تنظیمات قابل روشن کردن است).")));
    }

    /** Route-card activity suffix with matching person icon
     *  (v0.1.51); empty when the route says nothing honest. */
    private String activitySuffix(Route.Session s,
            java.util.List<Route.Point> pts, double avgKmh) {
        String line = Movement.routeLineFa(s.steps,
                Route.movingDurationMs(pts), avgKmh);
        return line.isEmpty() ? "" : "\n" + line;
    }

    /** Free legal music/podcast card (v0.1.51): collapsible so the
     *  home layout is untouched until tapped; links only, playback
     *  happens in the service's own app/browser, nothing pirated. */
    private void addFreePlayerCard() {
        LinearLayout card = card();
        Button header = bigButton((freePlayerOpen ? "▲ " : "▼ ")
                + FreePlayer.headerFa(), TEAL);
        header.setOnClickListener(v -> {
            freePlayerOpen = !freePlayerOpen;
            toast(freePlayerOpen
                    ? "🎧 موسیقی، پادکست و کتاب صوتی رایگان باز شد"
                    : "🎧 موسیقی، پادکست و کتاب صوتی رایگان بسته شد");
            showTab();
        });
        card.addView(header);
        if (freePlayerOpen) {
            // Bounded smooth-scroll frame (v0.1.55): service/episode
            // selection scrolls inside its own clearly bordered box
            // so the home page never stretches endlessly.
            NestedScrollBox box = new NestedScrollBox(this);
            box.setSmoothScrollingEnabled(true);
            box.setFillViewport(true);
            box.setNestedScrollingEnabled(true);
            GradientDrawable frame = new GradientDrawable();
            frame.setColor(theme.dark ? CARD : lighten(CARD));
            frame.setCornerRadius(dp(20));
            frame.setStroke(dp(2), TEAL);
            box.setBackground(frame);
            box.setPadding(dp(10), dp(8), dp(10), dp(8));
            box.setOnScrollChangeListener((v, x, y, ox, oy) ->
                    podcastBoxScrollY = y);
            LinearLayout inner = new LinearLayout(this);
            inner.setOrientation(LinearLayout.VERTICAL);
            addPodcastPlayer(inner);
            addPlayerSources(inner, FreePlayer.SOURCES);
            inner.addView(tv(FreePlayer.audiobookHeaderFa(), 16, TEAL_DARK, true));
            addPlayerSources(inner, FreePlayer.AUDIOBOOK_SOURCES);
            inner.addView(caption(FreePlayer.captionFa()));
            box.addView(inner);
            LinearLayout.LayoutParams blp =
                    new LinearLayout.LayoutParams(-1, dp(430));
            blp.setMargins(0, dp(6), 0, dp(2));
            card.addView(box, blp);
            if (podcastBoxScrollY > 0)
                box.post(() -> box.scrollTo(0, podcastBoxScrollY));
            card.addView(caption("↕️ فهرست سرویس‌ها داخل همین قاب "
                    + "اسکرول می‌شود؛ صفحه اصلی کش نمی‌آید."));
        }
        content.addView(card);
    }

    /** Music/audiobook service tiles (v0.1.60): two-column grid;
     *  tapping a tile opens that legal free service as before,
     *  with its honest label on the tile itself. */
    private void addPlayerSources(LinearLayout card, FreePlayer.Source[] sources) {
        java.util.List<android.view.View> tiles = new java.util.ArrayList<>();
        int[] colors = {CORAL, TEAL, ORANGE};
        for (int i = 0; i < sources.length; i++) {
            FreePlayer.Source src = sources[i];
            final String url = src.url;
            tiles.add(tileView(src.labelFa, src.descFa,
                    colors[i % colors.length], () -> {
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW,
                            Uri.parse(url)));
                } catch (Exception e) {
                    toast("مرورگر پیدا نشد؛ این سرویس باز نشد");
                }
            }));
        }
        addTileGrid(card, tiles);
    }

    /** One pretty tile (v0.1.60): gradient + seasonal pattern,
     *  bold title and small honest description, whole tile taps. */
    private LinearLayout tileView(String title, String desc, int color,
            Runnable onTap) {
        LinearLayout tile = new LinearLayout(this);
        tile.setOrientation(LinearLayout.VERTICAL);
        tile.setGravity(Gravity.CENTER);
        tile.setPadding(dp(10), dp(12), dp(10), dp(12));
        GradientDrawable bg = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{soften(color), color, darken(color)});
        bg.setCornerRadius(dp(20));
        bg.setStroke(dp(1), soften(color));
        tile.setBackground(withFloral(bg, dp(20), true));
        tile.setElevation(dp(4));
        tile.setClickable(true);
        tile.setFocusable(true);
        tile.setContentDescription(title);
        tile.setOnClickListener(v -> onTap.run());
        TextView t = tv(title, 15, onColor(color), true);
        t.setGravity(Gravity.CENTER);
        t.setMaxLines(2);
        t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        autoFit(t, 11, 15);
        tile.addView(t);
        TextView d = tv(desc, 11, onColor(color), false);
        d.setGravity(Gravity.CENTER);
        d.setMaxLines(3);
        d.setEllipsize(android.text.TextUtils.TruncateAt.END);
        tile.addView(d);
        return tile;
    }

    /** Two-column tile grid (v0.1.60); a lone last tile keeps
     *  half width with an invisible spacer beside it. */
    private void addTileGrid(LinearLayout parent,
            java.util.List<android.view.View> tiles) {
        for (int i = 0; i < tiles.size(); i += 2) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            for (int j = i; j < Math.min(i + 2, tiles.size()); j++) {
                LinearLayout.LayoutParams lp =
                        new LinearLayout.LayoutParams(0, dp(118), 1);
                lp.setMargins(dp(4), dp(4), dp(4), dp(4));
                row.addView(tiles.get(j), lp);
            }
            if (i + 1 >= tiles.size()) {
                android.view.View spacer = new android.view.View(this);
                LinearLayout.LayoutParams lp =
                        new LinearLayout.LayoutParams(0, dp(118), 1);
                lp.setMargins(dp(4), dp(4), dp(4), dp(4));
                row.addView(spacer, lp);
            }
            parent.addView(row);
        }
    }

    /** In-app podcast player (v0.1.55): Persian podcast RSS feeds
     *  with direct mp3 enclosures play inside the app; external
     *  service links stay below for music/audiobooks. */
    private void addPodcastPlayer(LinearLayout card) {
        card.addView(tv(Podcast.playerHeaderFa(), 16, TEAL_DARK, true));
        // now playing + controls
        podcastNowView = tv(podcastNowTitle.isEmpty()
                ? "🎧 هنوز چیزی پخش نمی‌شود؛ روی کاشی یک پادکست بزن و قسمت را انتخاب کن"
                : "🎧 در حال پخش: " + podcastNowTitle, 14, TEAL_DARK, true);
        podcastNowView.setGravity(Gravity.CENTER);
        podcastSeek = new SeekBar(this);
        podcastSeek.setMax(1000);
        podcastSeek.setOnSeekBarChangeListener(
                new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar sb, int p,
                    boolean fromUser) {
                if (fromUser && podcastPlayer != null) {
                    try {
                        int dur = podcastPlayer.getDuration();
                        if (dur > 0) podcastPlayer.seekTo(dur * p / 1000);
                    } catch (Exception ignored) {}
                }
            }
            @Override public void onStartTrackingTouch(SeekBar sb) {
                podcastSeeking = true;
            }
            @Override public void onStopTrackingTouch(SeekBar sb) {
                podcastSeeking = false;
            }
        });
        // framed player box (v0.1.59): now-playing, seek, time and
        // round drawn play/pause + stop controls in one pretty card
        LinearLayout playerBox = new LinearLayout(this);
        playerBox.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable pf = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{lighten(CARD), CARD});
        pf.setCornerRadius(dp(22));
        pf.setStroke(dp(2), TEAL);
        playerBox.setBackground(pf);
        playerBox.setPadding(dp(14), dp(10), dp(14), dp(12));
        playerBox.addView(podcastNowView);
        playerBox.addView(podcastSeek);
        podcastTimeView = tv(Podcast.timeFa(0) + " / " + Podcast.timeFa(0),
                12, MUTED, false);
        podcastTimeView.setGravity(Gravity.CENTER);
        playerBox.addView(podcastTimeView);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER);
        row.setPadding(0, dp(6), 0, 0);
        podcastPlayBtn = new PlayPauseView(this, TEAL);
        podcastPlayBtn.playing = podcastPlaying();
        podcastPlayBtn.setContentDescription(
                podcastPlaying() ? "توقف موقت" : "پخش");
        podcastPlayBtn.setElevation(dp(4));
        podcastPlayBtn.setOnClickListener(v -> togglePodcast());
        TextView playLabel = tv(podcastPlaying() ? "توقف موقت" : "پخش",
                13, TEAL_DARK, true);
        playLabel.setPadding(dp(8), 0, dp(18), 0);
        StopView stop = new StopView(this, ORANGE);
        stop.setContentDescription("قطع پخش");
        stop.setElevation(dp(4));
        stop.setOnClickListener(v -> stopPodcast());
        TextView stopLabel = tv("قطع پخش", 13, TEAL_DARK, true);
        stopLabel.setPadding(dp(8), 0, 0, 0);
        row.addView(podcastPlayBtn,
                new LinearLayout.LayoutParams(dp(64), dp(64)));
        row.addView(playLabel);
        row.addView(stop, new LinearLayout.LayoutParams(dp(52), dp(52)));
        row.addView(stopLabel);
        playerBox.addView(row);
        LinearLayout.LayoutParams pbLp =
                new LinearLayout.LayoutParams(-1, -2);
        pbLp.setMargins(0, dp(4), 0, dp(10));
        card.addView(playerBox, pbLp);
        startPodcastTicker();
        // podcast tiles (v0.1.60): tap a tile, episodes open in
        // a popup; the player controls above stay put
        java.util.List<android.view.View> tiles = new java.util.ArrayList<>();
        int[] tileColors = {CORAL, TEAL, ORANGE};
        for (int i = 0; i < Podcast.FEEDS.length; i++) {
            Podcast.Feed feed = Podcast.FEEDS[i];
            tiles.add(tileView(feed.labelFa, feed.descFa,
                    tileColors[i % tileColors.length],
                    () -> openPodcastFeed(feed)));
        }
        addTileGrid(card, tiles);
        card.addView(caption(Podcast.playerCaptionFa()));
    }

    private boolean podcastPlaying() {
        try {
            return podcastPlayer != null && podcastPlayer.isPlaying();
        } catch (Exception e) { return false; }
    }

    /** Tap a podcast tile (v0.1.60): episode selection opens in
     *  a popup with its own scrollable list; choosing an episode
     *  plays it inside the app and closes the popup so the player
     *  controls on the card are visible again. */
    private void openPodcastFeed(Podcast.Feed feed) {
        podcastOpenFeed = feed;
        podcastEpisodes = null;
        podcastLoading = true;
        podcastDialogList = new LinearLayout(this);
        podcastDialogList.setOrientation(LinearLayout.VERTICAL);
        podcastDialogList.setPadding(dp(16), dp(8), dp(16), dp(8));
        podcastDialogList.addView(tv("⏳ در حال گرفتن قسمت‌ها…",
                14, MUTED, false));
        ScrollView scroll = new ScrollView(this);
        scroll.setSmoothScrollingEnabled(true);
        scroll.addView(podcastDialogList);
        podcastDialog = new AlertDialog.Builder(this)
                .setTitle(feed.labelFa)
                .setView(scroll)
                // clear close button (v0.1.60)
                .setPositiveButton("✖ بستن پنجره", null)
                .show();
        new Thread(() -> {
            String xml = null;
            try {
                HttpURLConnection c = (HttpURLConnection)
                        new URL(feed.feedUrl).openConnection();
                c.setConnectTimeout(15000);
                c.setReadTimeout(20000);
                c.setRequestProperty("User-Agent", "Pedometer/0.1.60");
                try (BufferedReader r = new BufferedReader(
                        new InputStreamReader(c.getInputStream(),
                                StandardCharsets.UTF_8))) {
                    StringBuilder sb = new StringBuilder();
                    char[] buf = new char[8192];
                    int n;
                    while ((n = r.read(buf)) > 0
                            && sb.length() < 2_000_000)
                        sb.append(buf, 0, n);
                    xml = sb.toString();
                }
            } catch (Exception ignored) {}
            final String got = xml;
            ui.post(() -> {
                podcastLoading = false;
                java.util.List<Podcast.Episode> eps =
                        Podcast.parseEpisodes(got, 10);
                if (podcastDialog == null || !podcastDialog.isShowing()
                        || podcastOpenFeed != feed) return;
                podcastDialogList.removeAllViews();
                if (eps.isEmpty()) {
                    podcastEpisodes = null;
                    podcastDialogList.addView(tv(Podcast.feedFailFa(),
                            14, MUTED, false));
                    toast(Podcast.feedFailFa());
                    return;
                }
                podcastEpisodes = eps;
                for (Podcast.Episode ep : eps) {
                    LinearLayout epRow = new LinearLayout(this);
                    epRow.setOrientation(LinearLayout.HORIZONTAL);
                    epRow.setGravity(Gravity.CENTER_VERTICAL);
                    PlayPauseView epIcon = new PlayPauseView(this, TEAL);
                    epIcon.setContentDescription("پخش " + ep.title);
                    epIcon.setOnClickListener(v -> {
                        if (podcastDialog != null) podcastDialog.dismiss();
                        playPodcast(ep);
                    });
                    // title + topic/description subtitle (v0.1.60)
                    LinearLayout epText = new LinearLayout(this);
                    epText.setOrientation(LinearLayout.VERTICAL);
                    epText.setClickable(true);
                    epText.setContentDescription("پخش " + ep.title);
                    epText.setOnClickListener(v -> {
                        if (podcastDialog != null) podcastDialog.dismiss();
                        playPodcast(ep);
                    });
                    TextView epTitle = tv(ep.title, 14, TEAL_DARK, true);
                    epTitle.setMaxLines(2);
                    epTitle.setEllipsize(
                            android.text.TextUtils.TruncateAt.END);
                    epText.addView(epTitle);
                    if (!ep.descFa.isEmpty()) {
                        TextView epDesc = tv(ep.descFa, 12, MUTED, false);
                        epDesc.setMaxLines(3);
                        epDesc.setEllipsize(
                                android.text.TextUtils.TruncateAt.END);
                        epText.addView(epDesc);
                    }
                    epRow.addView(epIcon,
                            new LinearLayout.LayoutParams(dp(44), dp(44)));
                    epRow.addView(epText,
                            new LinearLayout.LayoutParams(0, -2, 1));
                    podcastDialogList.addView(epRow);
                }
                toast("🎧 " + Fa.num(eps.size())
                        + " قسمت تازه آمد؛ یکی را بزن تا پخش شود");
            });
        }).start();
    }

    private void playPodcast(Podcast.Episode ep) {
        try {
            stopPodcastPlayer();
            podcastPlayer = new android.media.MediaPlayer();
            podcastPlayer.setAudioAttributes(
                    new android.media.AudioAttributes.Builder()
                            .setUsage(android.media.AudioAttributes
                                    .USAGE_MEDIA)
                            .setContentType(android.media.AudioAttributes
                                    .CONTENT_TYPE_SPEECH)
                            .build());
            podcastPlayer.setDataSource(ep.audioUrl);
            podcastNowTitle = ep.title;
            podcastNowUrl = ep.audioUrl;
            syncPodcastWidget();
            toast("⏳ در حال آماده شدن پخش…");
            podcastPlayer.setOnPreparedListener(mp -> {
                mp.start();
                syncPodcastWidget();
                toast("▶️ پخش شروع شد: " + ep.title);
                refreshPodcastControls();
            });
            podcastPlayer.setOnErrorListener((mp, what, extra) -> {
                toast("پخش این قسمت روی اینترنتت نشد؛ قسمت یا پادکست دیگری را امتحان کن");
                stopPodcastPlayer();
                refreshPodcastControls();
                return true;
            });
            podcastPlayer.setOnCompletionListener(mp -> {
                toast("✅ قسمت تمام شد");
                stopPodcastPlayer();
                refreshPodcastControls();
            });
            podcastPlayer.prepareAsync();
            refreshPodcastControls();
        } catch (Exception e) {
            toast("پخش شروع نشد؛ اینترنت را بررسی کن");
        }
    }

    private void togglePodcast() {
        if (podcastPlayer == null) {
            toast("اول روی کاشی یک پادکست بزن و یک قسمت انتخاب کن");
            return;
        }
        try {
            if (podcastPlayer.isPlaying()) {
                podcastPlayer.pause();
                toast("⏸ پخش موقت ایستاد");
            } else {
                podcastPlayer.start();
                toast("▶️ پخش ادامه پیدا کرد");
            }
            syncPodcastWidget();
        } catch (Exception e) {
            toast("پخش آماده نیست؛ چند لحظه صبر کن");
        }
        refreshPodcastControls();
    }

    /** Update now-playing title + play button in place (v0.1.59):
     *  full rerender reset the episode list scroll and jumped. */
    private void refreshPodcastControls() {
        if (podcastNowView != null)
            podcastNowView.setText(podcastNowTitle.isEmpty()
                    ? "🎧 هنوز چیزی پخش نمی‌شود؛ روی کاشی یک پادکست بزن و قسمت را انتخاب کن"
                    : "🎧 در حال پخش: " + podcastNowTitle);
        if (podcastPlayBtn != null) {
            podcastPlayBtn.playing = podcastPlaying();
            podcastPlayBtn.setContentDescription(
                    podcastPlaying() ? "توقف موقت" : "پخش");
            podcastPlayBtn.invalidate();
        }
    }

    private void stopPodcastPlayer() {
        try {
            if (podcastPlayer != null) {
                podcastPlayer.stop();
                podcastPlayer.release();
            }
        } catch (Exception ignored) {}
        podcastPlayer = null;
        podcastNowTitle = "";
        podcastNowUrl = "";
        syncPodcastWidget();
    }

    /** Persist playback state for the large widget + refresh it
     *  (v0.1.57). Row hides when no episode is loaded. */
    private void syncPodcastWidget() {
        syncPodcastWidgetState(this);
    }

    private static void syncPodcastWidgetState(android.content.Context ctx) {
        boolean playing = false;
        try {
            playing = podcastPlayer != null && podcastPlayer.isPlaying();
        } catch (Exception ignored) {}
        ctx.getSharedPreferences("pedometer", MODE_PRIVATE).edit()
                .putString(Podcast.PREF_NOW_TITLE, podcastNowTitle)
                .putBoolean(Podcast.PREF_NOW_PLAYING, playing).apply();
        PedometerWidgetLarge.refreshAll(ctx);
        PedometerWidget.refreshAll(ctx);
    }

    /** Widget play/pause tap. If the process died the player is gone:
     *  clear the stale row and say so, never fake a resume. */
    static void togglePodcastFromWidget(android.content.Context ctx) {
        if (podcastPlayer == null) {
            podcastNowTitle = "";
            podcastNowUrl = "";
            syncPodcastWidgetState(ctx);
            android.widget.Toast.makeText(ctx,
                    "پخش تمام شده؛ برنامه را باز کن و قسمت را دوباره بزن",
                    android.widget.Toast.LENGTH_LONG).show();
            return;
        }
        try {
            if (podcastPlayer.isPlaying()) podcastPlayer.pause();
            else podcastPlayer.start();
        } catch (Exception ignored) {}
        syncPodcastWidgetState(ctx);
    }

    private void stopPodcast() {
        stopPodcastPlayer();
        toast("⏹ پخش قطع شد");
        refreshPodcastControls();
    }

    private void startPodcastTicker() {
        ui.postDelayed(new Runnable() {
            @Override public void run() {
                if (podcastSeek == null || !freePlayerOpen || tab != 0)
                    return;
                try {
                    if (podcastPlayer != null && !podcastSeeking) {
                        int dur = podcastPlayer.getDuration();
                        int pos = podcastPlayer.getCurrentPosition();
                        if (dur > 0) {
                            podcastSeek.setProgress(pos * 1000 / dur);
                            if (podcastTimeView != null)
                                podcastTimeView.setText(
                                        Podcast.timeFa(pos) + " / "
                                                + Podcast.timeFa(dur));
                        }
                    }
                } catch (Exception ignored) {}
                ui.postDelayed(this, 1000);
            }
        }, 1000);
    }

    /** Home Google prompt (v0.1.59): the old card/chip became a
     *  floating semi-transparent Google «G» at the bottom of home
     *  (buildShell/updateGoogleFab). Tap signs in, long-press offers
     *  the offline choice, signed in hides it. Nothing in content. */
    private void addGoogleHomePrompt() {
        updateGoogleFab();
    }

    private void showGoogleSignInDialog() {
        new AlertDialog.Builder(this)
                .setTitle("🔐 ورود با گوگل")
                .setMessage(GoogleAuth.homeCardFa())
                .setPositiveButton("ورود با گوگل", (d, w) -> GoogleAuth.startSignIn(this))
                .setNeutralButton("فعلاً آفلاین ادامه بده", (d, w) -> {
                    GoogleAuth.setOfflineChosen(this);
                    toast("باشه، آفلاین ادامه می‌دهی؛ دکمه گوگل پایین صفحه خانه می‌ماند");
                    updateGoogleFab();
                })
                .setNegativeButton("بعداً", null)
                .show();
    }

    /** Drive backup: refresh-token path when signed in, sign-in otherwise. */
    private void driveBackupNow() {
        if (!GoogleAuth.isSignedIn(this)) {
            toast("اول با گوگل وارد شو");
            GoogleAuth.startSignIn(this);
            return;
        }
        toast("در حال ذخیره پشتیبان در گوگل‌درایو…");
        final Profile snapshot = profile;
        new Thread(() -> {
            try {
                String token = GoogleAuth.refreshAccessToken(this);
                if (token == null) { // no refresh token stored: sign in again
                    ui.post(() -> {
                        toast("برای پشتیبان درایو یک بار دیگر وارد گوگل شو");
                        GoogleAuth.startSignIn(this);
                    });
                    return;
                }
                GoogleAuth.uploadBackup(token, Backup.exportJson(snapshot, db.allDays()));
                ui.post(() -> toast("پشتیبان در گوگل‌درایو ذخیره شد ✅"));
            } catch (Exception e) {
                ui.post(() -> toast("پشتیبان درایو انجام نشد؛ "
                        + GoogleAuth.failureFa(e)));
            }
        }).start();
    }

    private void requestPermissionsThenStart() {
        List<String> need = new ArrayList<>();
        if (Build.VERSION.SDK_INT >= 29 && checkSelfPermission(Manifest.permission.ACTIVITY_RECOGNITION)
                != PackageManager.PERMISSION_GRANTED)
            need.add(Manifest.permission.ACTIVITY_RECOGNITION);
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED)
            need.add(Manifest.permission.POST_NOTIFICATIONS);
        if (!need.isEmpty()) {
            requestPermissions(need.toArray(new String[0]), REQ_PERM);
            return;
        }
        startCounting(true);
    }

    @Override public void onRequestPermissionsResult(int req, String[] perms, int[] grants) {
        super.onRequestPermissionsResult(req, perms, grants);
        if (req == REQ_PERM) {
            // accel fallback works even if denied, but say so honestly
            for (int i = 0; i < perms.length; i++)
                if (Manifest.permission.ACTIVITY_RECOGNITION.equals(perms[i])
                        && grants[i] != PackageManager.PERMISSION_GRANTED)
                    toast("اجازه تشخیص فعالیت داده نشد؛ شمارش با شتاب‌سنج ادامه "
                            + "دارد و شاید کم‌دقت‌تر باشد");
            startCounting(true);
        } else if (req == REQ_ROUTE_PERM) {
            boolean granted = grants.length > 0
                    && grants[0] == PackageManager.PERMISSION_GRANTED;
            if (granted) StepService.syncRoute(this);
            toast(granted ? "اجازه موقعیت داده شد؛ ثبت مسیر فعال شد ✅ "
                            + "نقشه زنده در صفحه خانه است"
                    : "اجازه موقعیت داده نشد؛ ثبت مسیر فعال نمی‌شود تا اجازه بدهی");
            if (tab == 4) rerenderPreservingScroll();
        } else if (req == REQ_PERM_ROW) {
            boolean granted = grants.length > 0
                    && grants[0] == PackageManager.PERMISSION_GRANTED;
            toast(granted ? "اجازه داده شد ✅"
                    : "اجازه داده نشد؛ این بخش بدون اجازه فعال نمی‌شود");
            if (tab == 4) rerenderPreservingScroll();
        } else if (req == REQ_GALLERY) {
            boolean granted = grants.length > 0
                    && grants[0] == PackageManager.PERMISSION_GRANTED;
            Route.Session s = pendingGalleryRoute;
            pendingGalleryRoute = null;
            if (granted && s != null) saveRouteImageToGallery(s);
            else toast("اجازه ذخیره در گالری داده نشد؛ عکس ذخیره نشد");
        } else if (req == REQ_BLE) {
            boolean granted = grants.length > 0;
            for (int g : grants) if (g != PackageManager.PERMISSION_GRANTED) granted = false;
            toast(granted ? "اجازه بلوتوث داده شد؛ حالا «جستجوی گجت نزدیک» را بزن"
                    : "اجازه بلوتوث داده نشد؛ جستجوی گجت فعال نمی‌شود");
        }
    }

    private boolean activityPermissionGranted() {
        return Build.VERSION.SDK_INT < 29
                || checkSelfPermission(Manifest.permission.ACTIVITY_RECOGNITION)
                        == PackageManager.PERMISSION_GRANTED;
    }

    /** Auto-start on app open / after profile save: only when permission is
     *  already granted and the user has not manually paused. The first-ever
     *  start still needs the tap that asks for permission. */
    private boolean autoStartSkipLogged = false;

    private void maybeAutoStartCounting() {
        if (Features.shouldAutoStart(activityPermissionGranted(),
                StepService.manualPause(this), StepService.running)) {
            startCounting(false);
        } else if (!activityPermissionGranted() && !StepService.running
                && !StepService.manualPause(this) && !autoStartSkipLogged) {
            // decisive diagnostics: counting is off only because the
            // activity permission is missing (e.g. revoked by an update)
            autoStartSkipLogged = true;
            Diagnostics.log(this, "شمارش خودکار شروع نشد؛ اجازه فعالیت"
                    + " داده نشده است — دکمه شروع شمارش را بزن");
        }
    }

    private void startCounting(boolean manual) {
        Intent i = new Intent(this, StepService.class)
                .setAction(StepService.ACTION_START)
                .putExtra(StepService.EXTRA_MANUAL, manual)
                .putExtra(StepService.EXTRA_RESUME_CAUSE, manual
                        ? Diagnostics.RESUME_MANUAL
                        : Diagnostics.RESUME_APP_OPEN);
        if (Build.VERSION.SDK_INT >= 26) startForegroundService(i); else startService(i);
        ui.postDelayed(this::showTab, 500);
        if (manual) toast("شمارش قدم شروع شد 👟");
    }

    /** Confirm, then zero today's steps (home button and widget button). */
    private void confirmResetToday() {
        long steps = db.stepsOn(Stats.todayEpochDay());
        new AlertDialog.Builder(this)
                .setTitle("قدم‌های امروز صفر شود؟")
                .setMessage("الان " + Fa.num(steps) + " قدم برای امروز ثبت شده. "
                        + "با صفر کردن، شمارش از همین لحظه از صفر ادامه پیدا "
                        + "می‌کند و روزهای قبلی دست نمی‌خورند.")
                .setPositiveButton("بله، صفر کن", (d, w) -> {
                    StepService.resetToday(this);
                    toast("قدم‌های امروز صفر شد؛ از همین حالا دوباره شمرده می‌شود 👟");
                    tab = 0;
                    ui.postDelayed(this::rerenderPreservingScroll, 300);
                })
                .setNegativeButton("نه، نگه دار", null)
                .show();
    }

    private void shareToday(long steps, int goal) {
        String text = "امروز " + Fa.num(steps) + " قدم راه رفتم 👟 ("
                + Fa.num(Features.goalPercentRaw(steps, goal)) + "٪ هدف) • "
                + fmtDist(profile.distanceKm(steps), 2) + " • "
                + Fa.num(profile.calories(steps), 0) + " کالری — قدم‌شمار sabkhone";
        try {
            android.graphics.Bitmap bmp = android.graphics.Bitmap.createBitmap(
                    900, 900, android.graphics.Bitmap.Config.ARGB_8888);
            android.graphics.Canvas cv = new android.graphics.Canvas(bmp);
            android.graphics.Paint paint = new android.graphics.Paint(
                    android.graphics.Paint.ANTI_ALIAS_FLAG);
            paint.setShader(new android.graphics.LinearGradient(0, 0, 900, 900,
                    theme.headerFrom, theme.headerTo,
                    android.graphics.Shader.TileMode.CLAMP));
            cv.drawRect(0, 0, 900, 900, paint);
            paint.setShader(null);
            paint.setColor(theme.onHeader);
            paint.setTypeface(fontBold);
            paint.setTextAlign(android.graphics.Paint.Align.CENTER);
            paint.setTextSize(64);
            cv.drawText("قدم‌شمار 👟", 450, 180, paint);
            paint.setTextSize(150);
            cv.drawText(Fa.num(steps), 450, 420, paint);
            paint.setTextSize(52);
            cv.drawText("قدم امروز", 450, 510, paint);
            paint.setTextSize(44);
            cv.drawText(Fa.num(Features.goalPercentRaw(steps, goal)) + "٪ هدف • "
                    + fmtDist(profile.distanceKm(steps), 2), 450, 640, paint);
            cv.drawText(Fa.num(profile.calories(steps), 0) + " کالری سوخته", 450, 720, paint);
            paint.setTextSize(36);
            cv.drawText("نوشته‌شده توسط sabkhone", 450, 830, paint);
            File dir = new File(getCacheDir(), "shared"); dir.mkdirs();
            File out = new File(dir, "pedometer-today.png");
            try (FileOutputStream os = new FileOutputStream(out)) {
                bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, os);
            }
            shareFile(out, "image/png", text, "اشتراک نتیجه امروز");
        } catch (Exception e) {
            Intent i = new Intent(Intent.ACTION_SEND);
            i.setType("text/plain");
            i.putExtra(Intent.EXTRA_TEXT, text);
            startActivity(Intent.createChooser(i, "اشتراک نتیجه امروز"));
        }
    }

    // ---------- history calendar + records ----------
    private void showHistory() {
        // v0.1.59: a route left unfinished by a kill shows up here
        // instead of waiting for the next recording to recover it
        if (!StepService.routeRecordingActive
                && StepService.activeRouteId <= 0) {
            try {
                db.recoverStaleRoutes(System.currentTimeMillis(),
                        StepService.savedRouteMinSteps(this));
            } catch (Exception ignored) {}
        }
        Map<Long, Long> days = db.allDays();
        long today = Stats.todayEpochDay();
        int goal = StepService.savedGoal(this);
        int[] c = Stats.civil(today);
        int year = c[0], month = c[1] + historyMonthOffset;
        while (month < 1) { month += 12; year--; }
        while (month > 12) { month -= 12; year++; }
        String[] monthNames = {"ژانویه","فوریه","مارس","آوریل","مه","ژوئن",
                "ژوئیه","اوت","سپتامبر","اکتبر","نوامبر","دسامبر"};

        Button prev = bigButton("◀ ماه قبل", TEAL);
        prev.setOnClickListener(v -> { historyMonthOffset--; showTab(); });
        Button next = bigButton("ماه بعد ▶", TEAL);
        next.setEnabled(historyMonthOffset < 0);
        next.setOnClickListener(v -> { historyMonthOffset++; showTab(); });
        content.addView(pairRow(prev, next));
        content.addView(caption("فقط ماه تقویم عوض می‌شود تا قدم‌های ماه‌های قبل را "
                + "ببینی؛ چیزی از گوشی بیرون نمی‌رود."));
        TextView title = tv("📅 " + monthNames[month - 1] + " " + Fa.num(year), 19, TEAL_DARK, true);
        title.setGravity(Gravity.CENTER);
        content.addView(title);

        LinearLayout cal = card();
        String[] week = {"ش","ی","د","س","چ","پ","ج"};
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        for (String dName : week) {
            TextView t = tv(dName, 12, MUTED, true);
            t.setGravity(Gravity.CENTER);
            head.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
        }
        cal.addView(head);
        java.util.List<Long> cells = Features.calendarCells(year, month);
        for (int r = 0; r * 7 < cells.size(); r++) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            for (int col = 0; col < 7; col++) {
                int idx = r * 7 + col;
                TextView cell = tv("", 11, TEAL_DARK, false);
                cell.setGravity(Gravity.CENTER);
                cell.setMaxLines(2);
                autoFit(cell, 7, 11); // day+steps fit the narrow cell at big font
                cell.setPadding(0, dp(7), 0, dp(7));
                if (idx < cells.size() && cells.get(idx) != null) {
                    long day = cells.get(idx);
                    long steps = days.getOrDefault(day, 0L);
                    int[] dc = Stats.civil(day);
                    cell.setText(Fa.num(dc[2]) + (steps > 0 ? "\n" + Fa.num(steps) : ""));
                    GradientDrawable bg = new GradientDrawable();
                    bg.setCornerRadius(dp(12));
                    bg.setColor(steps >= goal ? MINT_SOFT
                            : steps > 0 ? PINK_SOFT : BG);
                    if (day == today) bg.setStroke(dp(2), CORAL);
                    cell.setBackground(bg);
                    cell.setTextColor(day == today ? CORAL : TEAL_DARK);
                }
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
                lp.setMargins(dp(2), dp(2), dp(2), dp(2));
                row.addView(cell, lp);
            }
            cal.addView(row);
        }
        cal.addView(tv("🟩 سبز یعنی هدف آن روز رسیده؛ عدد زیر هر روز قدم‌های همان روز است.",
                11, MUTED, false));
        content.addView(cal);

        long[] best = Features.bestDay(days);
        LinearLayout r1 = new LinearLayout(this); r1.setOrientation(LinearLayout.HORIZONTAL);
        r1.addView(statCard("🏆 بهترین روز", best[0] < 0 ? "—" : Fa.num(best[1]) + " قدم"),
                new LinearLayout.LayoutParams(0, -2, 1));
        r1.addView(statCard("🔥 زنجیره فعلی",
                        Fa.num(Features.currentStreak(days, today, goal)) + " روز"),
                new LinearLayout.LayoutParams(0, -2, 1));
        r1.addView(statCard("⭐ بلندترین زنجیره",
                        Fa.num(Features.longestStreak(days, goal)) + " روز"),
                new LinearLayout.LayoutParams(0, -2, 1));
        content.addView(r1);
        long total = Features.totalSteps(days);
        LinearLayout r2 = new LinearLayout(this); r2.setOrientation(LinearLayout.HORIZONTAL);
        r2.addView(statCard("👟 مجموع قدم‌ها", Fa.num(total)),
                new LinearLayout.LayoutParams(0, -2, 1));
        r2.addView(statCard("📏 مجموع مسافت", fmtDist(profile.distanceKm(total), 1)),
                new LinearLayout.LayoutParams(0, -2, 1));
        r2.addView(statCard("🔥 مجموع کالری", Fa.num(profile.calories(total), 0)),
                new LinearLayout.LayoutParams(0, -2, 1));
        content.addView(r2);
        content.addView(tv("📊 میانگین روزهای فعال: "
                + Fa.num(Features.activeDayAverage(days), 0) + " قدم در روز", 13, TEAL_DARK, false));
        // Records ranking with medals (v0.1.58): top days, gold/
        // silver/bronze beside the first three.
        LinearLayout rankCard = card();
        rankCard.addView(tv("🏆 رتبه‌بندی رکوردها", 18, TEAL_DARK, true));
        java.util.List<long[]> ranked = Features.rankedRecords(days, 5);
        if (ranked.isEmpty()) {
            rankCard.addView(tv("هنوز رکوردی ثبت نشده؛ راه برو تا اولین "
                    + "مدالت را بگیری 🥇", 13, MUTED, false));
        } else {
            for (int i = 0; i < ranked.size(); i++) {
                long[] r = ranked.get(i);
                int[] rc = Stats.civil(r[0]);
                String when = r[0] == today ? "امروز"
                        : Fa.num(rc[0]) + "/" + Fa.num(rc[1]) + "/"
                                + Fa.num(rc[2]);
                rankCard.addView(tv(Features.rankLabelFa(i + 1) + "  "
                        + Fa.num(r[1]) + " قدم — " + when,
                        15, TEAL_DARK, i < 3));
            }
            rankCard.addView(caption("بهترین روزهای قدم‌شماری‌ات؛ "
                    + "🥇 طلا، 🥈 نقره و 🥉 برنز کنار سه رکورد اول است. "
                    + "رکورد قبلی را بشکنی با صدای تشویق خبرت می‌کنیم."));
        }
        content.addView(rankCard);
        content.addView(routesCard());
    }

    /** Saved GPS routes list (local only). Tap = map, buttons = share/delete. */
    private LinearLayout routesCard() {
        LinearLayout rc = card();
        rc.addView(tv("🗺️ مسیرهای ذخیره‌شده", 18, TEAL_DARK, true));
        java.util.List<Route.Session> routes = db.routes();
        if (StepService.routeEnabled(this)) {
            rc.addView(tv(Route.guidanceFa(mapState()), 13, TEAL_DARK, true));
            Button live = bigButton("🗺️ دیدن نقشه مسیر زنده", TEAL);
            live.setOnClickListener(v -> showLiveRouteMap());
            rc.addView(live);
            if (!StepService.running
                    && mapState() == Route.MapState.READY_NOT_COUNTING) {
                Button start = bigButton("▶ شروع شمارش و ثبت مسیر", CORAL);
                start.setOnClickListener(v -> requestPermissionsThenStart());
                rc.addView(start);
            }
        }
        if (routes.isEmpty()) {
            if (!StepService.routeEnabled(this))
                rc.addView(tv(Route.guidanceFa(Route.MapState.OFF),
                        13, MUTED, false));
            else
                rc.addView(tv("مسیر تمام‌شده‌ای هنوز نیست؛ مسیر در حال ثبت را "
                        + "از دکمه نقشه زنده ببین و وقتی شمارش را متوقف کنی "
                        + "اینجا ذخیره می‌شود.", 13, MUTED, false));
            return rc;
        }
        // Horizontal slider of route cards (v0.1.32): listing every
        // route vertically made history endless — the owner could not
        // scroll to the end. A sideways carousel keeps the page height
        // fixed however many routes exist, and cards render in batches
        // of Route.ROUTE_BATCH so 50 routes do not load 50 thumbnails
        // (each reads its points) just to open history.
        java.text.SimpleDateFormat fmt =
                new java.text.SimpleDateFormat("yyyy/MM/dd HH:mm", java.util.Locale.US);
        final int total = routes.size();
        TextView position = tv(Route.routePositionFa(0, total)
                + " — برای مسیرهای دیگر به پهلو بکش", 13, TEAL_DARK, true);
        position.setGravity(Gravity.CENTER);
        rc.addView(position);
        HorizontalScrollView slider = new HorizontalScrollView(this);
        slider.setHorizontalScrollBarEnabled(false);
        // Framed routes box (v0.1.56): clearly bordered like the
        // player frame, so the maps area reads as its own box on
        // the floral card instead of blending into it.
        GradientDrawable sliderFrame = new GradientDrawable();
        sliderFrame.setColor(theme.dark ? CARD : lighten(CARD));
        sliderFrame.setCornerRadius(dp(Themes.MAP_CORNER_DP));
        sliderFrame.setStroke(dp(2), TEAL);
        slider.setBackground(new LayerDrawable(new Drawable[]{
                sliderFrame, new MapWatermarkDrawable(TEAL,
                        dp(Themes.MAP_CORNER_DP))}));
        slider.setPadding(dp(4), dp(4), dp(4), dp(4));
        LinearLayout strip = new LinearLayout(this);
        strip.setOrientation(LinearLayout.HORIZONTAL);
        slider.addView(strip);
        rc.addView(slider, new LinearLayout.LayoutParams(-1, -2));
        int screenW = getResources().getDisplayMetrics().widthPixels;
        // peek of the next card shows it can be swiped sideways
        final int cardW = Math.max(dp(240), screenW - dp(112));
        final int[] rendered = {0};
        final int[] current = {0};
        Button prev = bigButton("▶ مسیر قبلی", TEAL);
        Button next = bigButton("مسیر بعدی ◀", TEAL);
        Runnable updateNav = () -> {
            position.setText(Route.routePositionFa(current[0], total)
                    + " — برای مسیرهای دیگر به پهلو بکش");
            prev.setEnabled(current[0] > 0);
            next.setEnabled(current[0] < total - 1);
        };
        java.util.function.IntConsumer goTo = idx -> {
            int target = Math.max(0, Math.min(idx, total - 1));
            // render batches until the target card exists
            while (rendered[0] <= target) {
                int end = Route.routeBatchEnd(total, rendered[0]);
                for (int i = rendered[0]; i < end; i++)
                    strip.addView(routeItem(routes.get(i), fmt, cardW));
                rendered[0] = end;
            }
            current[0] = target;
            updateNav.run();
            slider.post(() -> {
                if (target < strip.getChildCount()) {
                    View child = strip.getChildAt(target);
                    slider.smoothScrollTo(child.getLeft() - dp(6), 0);
                }
            });
        };
        prev.setOnClickListener(v -> goTo.accept(current[0] - 1));
        next.setOnClickListener(v -> goTo.accept(current[0] + 1));
        slider.setOnScrollChangeListener((v, x, y, ox, oy) -> {
            int n = strip.getChildCount();
            if (n == 0) return;
            int[] centers = new int[n];
            for (int i = 0; i < n; i++) {
                View c = strip.getChildAt(i);
                centers[i] = c.getLeft() + c.getWidth() / 2;
            }
            int idx = Route.routeIndexFromCenters(centers,
                    x + slider.getWidth() / 2);
            if (idx >= 0 && idx != current[0]) {
                current[0] = idx;
                updateNav.run();
            }
        });
        rc.addView(pairRow(prev, next));
        Button more = bigButton("", ORANGE);
        Runnable updateMore = () -> {
            int left = total - rendered[0];
            more.setVisibility(left > 0 ? View.VISIBLE : View.GONE);
            if (left > 0)
                more.setText("نمایش مسیرهای بعدی (" + Fa.num(left)
                        + " مسیر دیگر هست)");
        };
        more.setOnClickListener(v -> {
            int end = Route.routeBatchEnd(total, rendered[0]);
            for (int i = rendered[0]; i < end; i++)
                strip.addView(routeItem(routes.get(i), fmt, cardW));
            rendered[0] = end;
            updateMore.run();
            toast("مسیرهای بعدی اضافه شدند؛ به پهلو بکش");
        });
        rc.addView(more);
        // first batch only; the rest load on demand / navigation
        int firstEnd = Route.routeBatchEnd(total, 0);
        for (int i = 0; i < firstEnd; i++)
            strip.addView(routeItem(routes.get(i), fmt, cardW));
        rendered[0] = firstEnd;
        updateNav.run();
        updateMore.run();
        rc.addView(caption("روی پیش‌نمایش یا دکمه هر مسیر بزن تا نقشه‌اش باز شود "
                + "(تصویر نقشه از OpenStreetMap گرفته می‌شود). «اشتراک» عکس مسیر "
                + "یا فایلش را فقط به هرجا خودت انتخاب کنی می‌فرستد (عکس، شکل "
                + "مسیرت را نشان می‌دهد)؛ حذف، مسیر و نقطه‌هایش را از گوشی پاک می‌کند."));
        rc.addView(tv("مسیرها فقط روی همین گوشی‌اند و داخل فایل پشتیبان JSON نمی‌روند؛ "
                + "فقط با دکمه «اشتراک» خودت بیرون می‌روند.", 11, MUTED, false));
        return rc;
    }

    /** One route card inside the horizontal slider: thumbnail, open
     *  button, equal share/delete pair. Tap thumbnail/button = map. */
    private LinearLayout routeItem(Route.Session s,
            java.text.SimpleDateFormat fmt, int cardW) {
        LinearLayout item = new LinearLayout(this);
        item.setOrientation(LinearLayout.VERTICAL);
        item.setPadding(dp(10), dp(10), dp(10), dp(10));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(20));
        bg.setColor(CARD);
        bg.setStroke(dp(2), TEAL);
        // faint pin watermark on the map card background (v0.1.56);
        // frame stroke above stays clearly visible
        item.setBackground(new LayerDrawable(new Drawable[]{bg,
                new MapWatermarkDrawable(TEAL, dp(20))}));
        LinearLayout.LayoutParams lp =
                new LinearLayout.LayoutParams(cardW, -2);
        lp.setMargins(dp(6), dp(6), dp(6), dp(6));
        item.setLayoutParams(lp);
        long mins = Math.max(1, (s.endMs - s.startMs) / 60000);
        final long routeId = s.id;
        java.util.List<Route.Point> routePts = db.routePoints(routeId);
        RouteThumbView thumb = new RouteThumbView(this, routePts, theme);
        thumb.setContentDescription("پیش‌نمایش مسیر؛ برای نقشه کامل بزن");
        thumb.setOnClickListener(v -> showRouteMap(routeId));
        LinearLayout.LayoutParams thumbLp =
                new LinearLayout.LayoutParams(-1, dp(100));
        thumbLp.setMargins(dp(2), dp(2), dp(2), dp(6));
        item.addView(thumb, thumbLp);
        // Average speed on the card (v0.1.49), from points so gap
        // jumps never inflate it; omitted when unknown.
        double avgKmh = Route.avgSpeedKmh(routePts);
        Button open = bigButton("🗺️ " + Fa.digits(fmt.format(new java.util.Date(s.startMs)))
                + "\n" + fmtDist(Route.distanceM(routePts) / 1000.0, 2)
                + " • " + Fa.num(mins) + " دقیقه • " + Fa.num(s.steps) + " قدم"
                + (avgKmh > 0 ? "\n🚶 " + Route.avgSpeedFa(avgKmh) : "")
                + activitySuffix(s, routePts, avgKmh), TEAL);
        open.setTextSize(13);
        open.setOnClickListener(v -> showRouteMap(routeId));
        item.addView(open);
        Button share = bigButton("📤 اشتراک", ORANGE);
        share.setTextSize(13);
        share.setOnClickListener(v -> showRouteShare(s));
        Button del = bigButton("🗑️ حذف مسیر", CORAL);
        del.setTextSize(13);
        del.setOnClickListener(v -> new AlertDialog.Builder(this)
                .setTitle("حذف مسیر؟")
                .setMessage("این مسیر و همه نقطه‌هایش از گوشی حذف می‌شود و برگشتی ندارد.")
                .setPositiveButton("حذف کن", (d, w) -> {
                    db.deleteRoute(routeId); toast("مسیر حذف شد"); showTab();
                })
                .setNegativeButton("نه", null).show());
        item.addView(pairRow(share, del));
        return item;
    }

    /** Current map state from live facts (pure decision in Route). */
    private Route.MapState mapState() {
        long active = StepService.activeRouteId > 0
                ? StepService.activeRouteId : db.activeRouteId();
        int pts = active > 0 ? db.routePoints(active).size() : 0;
        return Route.mapState(StepService.routeEnabled(this),
                StepService.hasLocationPermission(this),
                StepService.gpsOn(this),
                StepService.running,
                StepService.routeRecordingActive, pts);
    }

    /** Home map card (v0.1.30): when route recording is on, the map is
     *  one tap from home with plain guidance — before this, enabling
     *  the toggle showed nothing anywhere and the owner reasonably
     *  concluded the map did not exist. */
    private void addHomeMapCard() {
        if (!StepService.routeEnabled(this)) return;
        Route.MapState state = mapState();
        LinearLayout mapCard = card();
        mapCard.addView(tv("🗺️ نقشه مسیر", 18, TEAL_DARK, true));
        mapCard.addView(tv(Route.guidanceFa(state), 13, MUTED, false));
        Button open = bigButton("🗺️ دیدن نقشه مسیر زنده", TEAL);
        open.setOnClickListener(v -> showLiveRouteMap());
        mapCard.addView(open);
        mapCard.addView(caption("مسیر فقط روی همین گوشی ثبت می‌شود و جایی "
                + "فرستاده نمی‌شود؛ مسیرهای تمام‌شده در تب تاریخچه‌اند."));
        content.addView(mapCard);
    }

    /** Live/current route map: points so far, refreshed while open.
     *  No points yet = map area + plain explanation, never blank. */
    private void showLiveRouteMap() {
        Route.MapState state = mapState();
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(14), dp(8), dp(14), dp(8));
        TextView guide = tv(Route.guidanceFa(state), 13, TEAL_DARK, true);
        box.addView(guide);
        long active = StepService.activeRouteId > 0
                ? StepService.activeRouteId : db.activeRouteId();
        java.util.List<Route.Point> pts = active > 0
                ? db.routePoints(active) : new java.util.ArrayList<>();
        RouteMapView map = new RouteMapView(this, pts, theme);
        LinearLayout.LayoutParams liveMapLp =
                new LinearLayout.LayoutParams(-1, dp(380));
        liveMapLp.setMargins(0, dp(4), 0, dp(6));
        box.addView(map, liveMapLp);
        TextView info = tv("", 12, MUTED, false);
        box.addView(info);
        Button zin = bigButton("➕ بزرگ‌تر", TEAL);
        zin.setOnClickListener(v -> map.zoomBy(1));
        Button zout = bigButton("➖ کوچک‌تر", ORANGE);
        zout.setOnClickListener(v -> map.zoomBy(-1));
        box.addView(pairRow(zin, zout));
        Button fit = bigButton("🎯 جا دادن کل مسیر در نقشه", TEAL);
        fit.setOnClickListener(v -> map.fitRoute());
        box.addView(fit);
        box.addView(caption("با دو انگشت نقشه را بزرگ و کوچک کن، با یک "
                + "انگشت بکش تا جابه‌جا شود و دوبار بزن تا بزرگ‌تر شود."));
        if (state == Route.MapState.NO_PERMISSION) {
            Button perm = bigButton("📍 اجازه موقعیت بده", CORAL);
            perm.setOnClickListener(v -> requestPermissions(new String[]{
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION}, REQ_ROUTE_PERM));
            box.addView(perm);
        } else if (state == Route.MapState.GPS_OFF) {
            Button gps = bigButton("📍 روشن کردن GPS در تنظیمات گوشی", CORAL);
            gps.setOnClickListener(v -> {
                try {
                    startActivity(new Intent(
                            Settings.ACTION_LOCATION_SOURCE_SETTINGS));
                } catch (Exception e) {
                    toast("تنظیمات موقعیت گوشی باز نشد؛ از تنظیمات گوشی GPS را روشن کن");
                }
            });
            box.addView(gps);
        } else if (state == Route.MapState.READY_NOT_COUNTING) {
            Button start = bigButton("▶ شروع شمارش و ثبت مسیر", CORAL);
            start.setOnClickListener(v -> requestPermissionsThenStart());
            box.addView(start);
        }
        box.addView(caption("نقشه از OpenStreetMap گرفته و روی گوشی ذخیره "
                + "می‌شود تا آفلاین هم دیده شود؛ بدون اینترنت مسیر شماتیک "
                + "کشیده می‌شود. نقطه سبز شروع و قرمز آخرین جای توست."));
        final Runnable[] refresh = new Runnable[1];
        refresh[0] = () -> {
            long a = StepService.activeRouteId > 0
                    ? StepService.activeRouteId : db.activeRouteId();
            java.util.List<Route.Point> now = a > 0
                    ? db.routePoints(a) : new java.util.ArrayList<>();
            map.setPoints(now);
            guide.setText(Route.guidanceFa(mapState()));
            info.setText(now.isEmpty()
                    ? "هنوز نقطه‌ای نرسیده؛ در فضای باز راه برو."
                    : "نقطه‌های ثبت‌شده: " + Fa.num(now.size())
                            + " • مسافت GPS: "
                            + fmtDist(Route.distanceM(now) / 1000.0, 2));
            ui.postDelayed(refresh[0], 5000);
        };
        refresh[0].run();
        new AlertDialog.Builder(this).setTitle("🗺️ نقشه مسیر زنده")
                .setView(box).setPositiveButton("بستن", null)
                .setOnDismissListener(d -> ui.removeCallbacks(refresh[0]))
                .show();
    }

    private void showRouteMap(long routeId) {
        java.util.List<Route.Point> pts = db.routePoints(routeId);
        if (pts.size() < 2) { toast("این مسیر نقطه کافی ندارد"); return; }
        // v0.1.45: dialog content scrolls and the map is first, so the
        // fitted route center is on screen at open — before, a photo
        // header + tall map + buttons overflowed the dialog and the
        // visible strip showed the area above the route (looked like
        // "current location, no route").
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(14), dp(10), dp(14), dp(8));
        RouteMapView map = new RouteMapView(this, pts, theme);
        LinearLayout.LayoutParams mapLp =
                new LinearLayout.LayoutParams(-1, dp(380));
        mapLp.setMargins(0, dp(2), 0, dp(6));
        box.addView(map, mapLp);
        Button zin = bigButton("➕ بزرگ‌تر", TEAL);
        zin.setOnClickListener(v -> map.zoomBy(1));
        Button zout = bigButton("➖ کوچک‌تر", ORANGE);
        zout.setOnClickListener(v -> map.zoomBy(-1));
        box.addView(pairRow(zin, zout));
        Button fit = bigButton("🎯 جا دادن کل مسیر در نقشه", TEAL);
        fit.setOnClickListener(v -> map.fitRoute());
        box.addView(fit);
        box.addView(caption("با دو انگشت نقشه را بزرگ و کوچک کن، با یک "
                + "انگشت بکش تا جابه‌جا شود و دوبار بزن تا بزرگ‌تر شود."));
        box.addView(caption("بزرگ و کوچک کردن نقشه ممکن است تصویر نقشه تازه‌ای از "
                + "OpenStreetMap بگیرد؛ تصویرها روی گوشی ذخیره می‌شوند تا آفلاین هم دیده شوند."));
        Route.Session session = null;
        for (Route.Session s : db.routes())
            if (s.id == routeId) { session = s; break; }
        if (session != null) {
            final Route.Session fs = session;
            Button share = bigButton("📤 اشتراک این مسیر", ORANGE);
            share.setOnClickListener(v -> showRouteShare(fs));
            box.addView(share);
        }
        double mapAvgKmh = Route.avgSpeedKmh(pts);
        int mapGaps = Route.gapCount(pts);
        TextView info = tv("مسافت GPS: " + fmtDist(Route.distanceM(pts) / 1000.0, 2)
                + " • مدت: " + Fa.num(Math.max(1, Route.durationMs(pts) / 60000)) + " دقیقه"
                + (mapAvgKmh > 0 ? " • " + Route.avgSpeedFa(mapAvgKmh) : "")
                + (mapGaps > 0 ? "\nخط‌چین خاکستری یعنی گسست در ثبت مسیر "
                        + "(توقف یا جابه‌جایی با وسیله)؛ در مسافت و سرعت شمرده نشده."
                        : "")
                + "\nنقطه سبز شروع و نقطه قرمز پایان است. نقشه: © OpenStreetMap contributors"
                + " (تایل‌ها روی گوشی ذخیره می‌شوند تا بعداً آفلاین هم دیده شوند؛ "
                + "بدون اینترنت مسیر به‌صورت شماتیک کشیده می‌شود).", 12, MUTED, false);
        box.addView(info);
        ScrollView sv = new ScrollView(this);
        sv.addView(box);
        new AlertDialog.Builder(this).setTitle("🗺️ نقشه مسیر")
                .setView(sv).setPositiveButton("بستن", null).show();
    }

    /** «اشتراک» share-card flow (v0.1.50, owner design): live card
     *  preview (route, stats incl. calories), ask whether to add an
     *  own photo (gallery/camera, removable), layout choice, then
     *  share/save/GPX. Nothing leaves the phone until a button tap. */
    private void showRouteShare(Route.Session s) {
        java.util.List<Route.Point> pts = db.routePoints(s.id);
        if (pts.size() < 2) { toast("این مسیر نقطه کافی ندارد"); return; }
        shareCardRoute = s; shareCardPts = pts;
        shareCardPhoto = null;
        shareCardLayout = Route.ShareCardLayout.MAP_TOP;
        shareCardLayoutBtns.clear();
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(16), dp(8), dp(16), dp(8));
        box.addView(tv("کارت مسیرت این شکلی فرستاده می‌شود؛ "
                + "فقط برای کسی بفرست که اشکالی ندارد مسیرت را ببیند.",
                13, MUTED, false));
        shareCardPreview = new android.widget.ImageView(this);
        shareCardPreview.setAdjustViewBounds(true);
        shareCardPreview.setScaleType(
                android.widget.ImageView.ScaleType.FIT_CENTER);
        LinearLayout.LayoutParams pv = new LinearLayout.LayoutParams(
                -1, dp(300));
        pv.setMargins(dp(4), dp(8), dp(4), dp(8));
        shareCardPreview.setLayoutParams(pv);
        GradientDrawable previewFrame = new GradientDrawable();
        previewFrame.setColor(theme.dark ? CARD : lighten(CARD));
        previewFrame.setCornerRadius(dp(Themes.MAP_CORNER_DP));
        previewFrame.setStroke(dp(Themes.MAP_FRAME_DP), TEAL);
        shareCardPreview.setBackground(previewFrame);
        shareCardPreview.setPadding(dp(6), dp(6), dp(6), dp(6));
        box.addView(shareCardPreview);
        box.addView(tv(Route.SHARE_CARD_ASK_FA, 13, MUTED, false));
        shareCardPhotoBtn = shareCardButton(Route.photoButtonFa(false), TEAL,
                v -> pickSharePhoto());
        box.addView(shareCardPhotoBtn);
        Button camera = shareCardButton("📷 گرفتن عکس با دوربین", ORANGE,
                v -> {
                    try {
                        startActivityForResult(new Intent(
                                android.provider.MediaStore.ACTION_IMAGE_CAPTURE),
                                REQ_PHOTO_CAMERA);
                    } catch (Exception e) {
                        toast("دوربین باز نشد؛ از گالری انتخاب کن");
                    }
                });
        box.addView(camera);
        shareCardRemoveBtn = shareCardButton("🗑️ برداشتن عکس", CORAL, v -> {
            shareCardPhoto = null;
            toast("عکس از کارت برداشته شد");
            refreshShareCard();
        });
        box.addView(shareCardRemoveBtn);
        box.addView(tv("چیدمان کارت:", 13, MUTED, true));
        LinearLayout layoutRow = new LinearLayout(this);
        layoutRow.setOrientation(LinearLayout.HORIZONTAL);
        for (Route.ShareCardLayout l : Route.shareCardLayouts()) {
            Button b = bigButton(l.labelFa, TEAL);
            b.setSingleLine(true);
            b.setEllipsize(android.text.TextUtils.TruncateAt.END);
            autoFit(b, 9, 14);
            LinearLayout.LayoutParams lp =
                    new LinearLayout.LayoutParams(0, dp(52), 1);
            lp.setMargins(dp(3), dp(4), dp(3), dp(4));
            b.setLayoutParams(lp);
            b.setOnClickListener(v -> {
                shareCardLayout = l;
                toast("چیدمان کارت: " + l.labelFa);
                refreshShareCard();
            });
            shareCardLayoutBtns.add(b);
            layoutRow.addView(b);
        }
        box.addView(layoutRow);
        final AlertDialog[] dlg = new AlertDialog[1];
        box.addView(shareCardButton("📤 اشتراک کارت", CORAL, v -> {
            if (dlg[0] != null) dlg[0].dismiss();
            shareRouteImage(s);
        }));
        box.addView(shareCardButton("🖼️ ذخیره کارت در گالری", ORANGE, v -> {
            if (dlg[0] != null) dlg[0].dismiss();
            saveRouteImageToGallery(s);
        }));
        box.addView(shareCardButton("📄 فایل مسیر (GPX)", TEAL, v -> {
            if (dlg[0] != null) dlg[0].dismiss();
            shareGpx(s.id);
        }));
        ScrollView sv = new ScrollView(this);
        sv.addView(box);
        dlg[0] = new AlertDialog.Builder(this)
                .setTitle("📤 کارت اشتراک مسیر")
                .setView(sv)
                .setNegativeButton("نه، بی‌خیال", null)
                .show();
        refreshShareCard();
    }

    private Button shareCardButton(String label, int color,
            View.OnClickListener click) {
        Button b = bigButton(label, color);
        b.setSingleLine(true);
        b.setEllipsize(android.text.TextUtils.TruncateAt.END);
        autoFit(b, 10, 16);
        LinearLayout.LayoutParams lp =
                new LinearLayout.LayoutParams(-1, dp(56));
        lp.setMargins(dp(4), dp(4), dp(4), dp(4));
        b.setLayoutParams(lp);
        b.setOnClickListener(click);
        return b;
    }

    private void pickSharePhoto() {
        try {
            Intent i = new Intent(Intent.ACTION_GET_CONTENT);
            i.setType("image/*");
            startActivityForResult(Intent.createChooser(i,
                    "انتخاب عکس برای کارت مسیر"), REQ_PHOTO_GALLERY);
        } catch (Exception e) {
            toast("گالری باز نشد؛ با دوربین عکس بگیر");
        }
    }

    /** Re-render preview + button states after photo/layout change. */
    private void refreshShareCard() {
        if (shareCardRoute == null || shareCardPreview == null) return;
        try {
            shareCardPreview.setImageBitmap(renderRouteImage(
                    shareCardRoute, shareCardPts));
        } catch (Exception ignored) {}
        boolean has = shareCardPhoto != null;
        if (shareCardPhotoBtn != null)
            shareCardPhotoBtn.setText(Route.photoButtonFa(has));
        if (shareCardRemoveBtn != null)
            shareCardRemoveBtn.setVisibility(has ? View.VISIBLE : View.GONE);
        Route.ShareCardLayout eff = Route.effectiveLayout(
                shareCardLayout, has);
        Route.ShareCardLayout[] all = Route.shareCardLayouts();
        for (int i = 0; i < shareCardLayoutBtns.size() && i < all.length; i++)
            shareCardLayoutBtns.get(i).setAlpha(all[i] == eff ? 1f : 0.45f);
    }

    private void handleSharePhotoResult(int req, int result, Intent data) {
        if (result != RESULT_OK || data == null) return;
        try {
            android.graphics.Bitmap bmp = null;
            if (req == REQ_PHOTO_GALLERY && data.getData() != null) {
                try (InputStream in = getContentResolver()
                        .openInputStream(data.getData())) {
                    if (in != null) bmp = decodeDownsampled(in);
                }
            } else if (req == REQ_PHOTO_CAMERA
                    && data.getExtras() != null) {
                Object t = data.getExtras().get("data");
                if (t instanceof android.graphics.Bitmap)
                    bmp = (android.graphics.Bitmap) t;
            } else return;
            if (bmp == null) { toast("عکس خوانده نشد؛ یک عکس دیگر انتخاب کن"); return; }
            shareCardPhoto = bmp;
            if (shareCardLayout == Route.ShareCardLayout.STATS_ONLY)
                shareCardLayout = Route.ShareCardLayout.PHOTO_TOP;
            toast("عکس به کارت اضافه شد ✅");
            refreshShareCard();
        } catch (Exception e) {
            toast("عکس خوانده نشد؛ یک عکس دیگر انتخاب کن");
        }
    }

    /** Decode a picked photo bounded to ~1080px so a huge gallery
     *  image cannot blow up memory while rendering the card. */
    private android.graphics.Bitmap decodeDownsampled(InputStream in)
            throws Exception {
        byte[] bytes = readAll(in);
        android.graphics.BitmapFactory.Options bounds =
                new android.graphics.BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        android.graphics.BitmapFactory.decodeByteArray(bytes, 0,
                bytes.length, bounds);
        int sample = 1;
        while (bounds.outWidth / sample > 1080
                || bounds.outHeight / sample > 1080) sample *= 2;
        android.graphics.BitmapFactory.Options opts =
                new android.graphics.BitmapFactory.Options();
        opts.inSampleSize = sample;
        return android.graphics.BitmapFactory.decodeByteArray(bytes, 0,
                bytes.length, opts);
    }

    private byte[] readAll(InputStream in) throws Exception {
        java.io.ByteArrayOutputStream out =
                new java.io.ByteArrayOutputStream();
        byte[] buf = new byte[8192]; int n;
        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        return out.toByteArray();
    }

    private String routeDateFa(Route.Session s) {
        java.text.SimpleDateFormat fmt = new java.text.SimpleDateFormat(
                "yyyy/MM/dd HH:mm", java.util.Locale.US);
        return Fa.digits(fmt.format(new java.util.Date(s.startMs)));
    }

    private long routeMinutes(Route.Session s) {
        return Math.max(1, (s.endMs - s.startMs) / 60000);
    }

    /** Draw photo center-cropped into a rounded rect (clip). */
    private void drawPhotoCover(android.graphics.Canvas cv,
            android.graphics.Bitmap photo, android.graphics.RectF dst,
            float radius) {
        if (photo == null) return;
        cv.save();
        android.graphics.Path clip = new android.graphics.Path();
        clip.addRoundRect(dst, radius, radius,
                android.graphics.Path.Direction.CW);
        cv.clipPath(clip);
        float scale = Math.max(dst.width() / photo.getWidth(),
                dst.height() / photo.getHeight());
        float w = photo.getWidth() * scale, h = photo.getHeight() * scale;
        cv.drawBitmap(photo, null, new android.graphics.RectF(
                dst.centerX() - w / 2, dst.centerY() - h / 2,
                dst.centerX() + w / 2, dst.centerY() + h / 2),
                new android.graphics.Paint(
                        android.graphics.Paint.FILTER_BITMAP_FLAG));
        cv.restore();
    }

    /** Rendered share card 1080x1080: layout (map top / photo top /
     *  stats only), optional own photo, stats incl. calories, theme. */
    private android.graphics.Bitmap renderRouteImage(Route.Session s,
            java.util.List<Route.Point> pts) {
        int w = 1080, h = 1080;
        android.graphics.Bitmap bmp = android.graphics.Bitmap.createBitmap(
                w, h, android.graphics.Bitmap.Config.ARGB_8888);
        android.graphics.Canvas cv = new android.graphics.Canvas(bmp);
        android.graphics.Paint p = new android.graphics.Paint(
                android.graphics.Paint.ANTI_ALIAS_FLAG);
        p.setShader(new android.graphics.LinearGradient(0, 0, 0, h,
                theme.headerFrom, theme.headerTo,
                android.graphics.Shader.TileMode.CLAMP));
        cv.drawRect(0, 0, w, h, p);
        p.setShader(null);
        Route.ShareCardLayout layout = Route.effectiveLayout(
                shareCardLayout, shareCardPhoto != null);
        boolean showMap = layout != Route.ShareCardLayout.STATS_ONLY;
        // visual area: photo-top splits photo/map, map-top photo is a
        // corner overlay, stats-only photo (if any) is the visual
        android.graphics.RectF visual =
                new android.graphics.RectF(60, 210, w - 60, 700);
        if (layout == Route.ShareCardLayout.PHOTO_TOP) {
            drawPhotoCover(cv, shareCardPhoto,
                    new android.graphics.RectF(60, 210, w - 60, 480), 48);
            visual = new android.graphics.RectF(60, 500, w - 60, 700);
        } else if (layout == Route.ShareCardLayout.STATS_ONLY
                && shareCardPhoto != null) {
            drawPhotoCover(cv, shareCardPhoto, visual, 48);
        }
        if (showMap) {
            p.setStyle(android.graphics.Paint.Style.FILL);
            p.setColor(theme.card);
            cv.drawRoundRect(visual, 48, 48, p);
            int iw = (int) visual.width() - 80;
            int ih = (int) visual.height() - 60;
            float[][] xy = Route.thumbnailPoints(pts, iw, ih, 30);
            float ox = visual.left + 40, oy = visual.top + 30;
            p.setStyle(android.graphics.Paint.Style.STROKE);
            p.setStrokeCap(android.graphics.Paint.Cap.ROUND);
            p.setStrokeJoin(android.graphics.Paint.Join.ROUND);
            for (int pass = 0; pass < 2; pass++) {
                p.setColor(pass == 0 ? theme.softPrimary : theme.primary);
                p.setStrokeWidth(pass == 0 ? 22f : 12f);
                p.setPathEffect(null);
                for (int i = 1; i < xy.length; i++) {
                    if (Route.isGap(pts.get(i - 1), pts.get(i))) continue;
                    cv.drawLine(xy[i - 1][0] + ox, xy[i - 1][1] + oy,
                            xy[i][0] + ox, xy[i][1] + oy, p);
                }
            }
            p.setColor(Color.parseColor("#8A8A8A"));
            p.setStrokeWidth(9f);
            p.setPathEffect(new android.graphics.DashPathEffect(
                    new float[]{26f, 20f}, 0));
            for (int i = 1; i < xy.length; i++) {
                if (!Route.isGap(pts.get(i - 1), pts.get(i))) continue;
                cv.drawLine(xy[i - 1][0] + ox, xy[i - 1][1] + oy,
                        xy[i][0] + ox, xy[i][1] + oy, p);
            }
            p.setPathEffect(null);
            p.setStyle(android.graphics.Paint.Style.FILL);
            if (xy.length > 0) {
                p.setColor(Color.parseColor("#2E9E5B"));
                cv.drawCircle(xy[0][0] + ox, xy[0][1] + oy, 18f, p);
                p.setColor(Color.parseColor("#D64550"));
                cv.drawCircle(xy[xy.length - 1][0] + ox,
                        xy[xy.length - 1][1] + oy, 18f, p);
            }
            if (layout == Route.ShareCardLayout.MAP_TOP
                    && shareCardPhoto != null)
                drawPhotoCover(cv, shareCardPhoto,
                        new android.graphics.RectF(w - 340, 440, w - 90, 680),
                        36);
        }
        p.setColor(theme.onHeader);
        p.setTypeface(fontBold);
        p.setTextAlign(android.graphics.Paint.Align.CENTER);
        p.setTextSize(72);
        cv.drawText("مسیر پیاده‌روی 👟", w / 2f, 140, p);
        double calories = s.steps > 0 && profile != null
                ? profile.calories(s.steps) : 0;
        String[] lines = Route.cardStatLines(routeDateFa(s),
                fmtDist(Route.distanceM(pts) / 1000.0, 2), s.steps,
                routeMinutes(s), Route.avgSpeedKmh(pts), calories);
        p.setTypeface(font);
        p.setTextSize(lines.length > 5 ? 40 : 44);
        float y = 762;
        float dy = lines.length > 5 ? 50 : 56;
        for (String line : lines) { cv.drawText(line, w / 2f, y, p); y += dy; }
        p.setTextSize(34);
        cv.drawText("قدم‌شمار — نوشته‌شده توسط sabkhone", w / 2f, h - 36, p);
        return bmp;
    }

    /** Share a cache file so the receiving app can actually read it:
     *  the URI must ride in ClipData with the grant flag, otherwise
     *  many receivers (messengers) get a permission error and the
     *  share silently fails (owner report v0.1.45). */
    private void shareFile(File out, String type, String text, String title) {
        shareFile(out, type, text, title, null);
    }

    private void shareFile(File out, String type, String text, String title,
                           String subject) {
        Uri uri = SimpleFileProvider.uriFor(out.getName());
        Intent i = new Intent(Intent.ACTION_SEND);
        i.setType(type);
        i.putExtra(Intent.EXTRA_STREAM, uri);
        if (subject != null) i.putExtra(Intent.EXTRA_SUBJECT, subject);
        if (text != null) i.putExtra(Intent.EXTRA_TEXT, text);
        i.setClipData(ClipData.newUri(getContentResolver(), out.getName(), uri));
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        Intent chooser = Intent.createChooser(i, title);
        chooser.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        startActivity(chooser);
    }

    /** «🐞 گزارش خطا» (v0.1.46): build the obscured log file and open
     *  the user's own email/messenger ready to send. No auto-send and
     *  no fake recipient: the app has no mail server or support
     *  mailbox, so the user picks where it goes and taps send. */
    private void sendBugReport() {
        try {
            String report = diagReport();
            String content = BugReport.encode(report,
                    UpdateChecker.CURRENT_VERSION, System.currentTimeMillis());
            File dir = new File(getCacheDir(), "shared"); dir.mkdirs();
            File out = new File(dir, BugReport.fileName(
                    UpdateChecker.CURRENT_VERSION, report));
            try (FileOutputStream os = new FileOutputStream(out)) {
                os.write(content.getBytes(StandardCharsets.UTF_8));
            }
            if (out.length() == 0) throw new Exception("empty bug report");
            shareFile(out, "text/plain",
                    BugReport.shareTextFa(UpdateChecker.CURRENT_VERSION),
                    "فرستادن گزارش خطا",
                    BugReport.subjectFa(UpdateChecker.CURRENT_VERSION));
            toast("فایل گزارش خطا آماده شد؛ برنامه ارسال را انتخاب کن 🐞");
        } catch (Exception e) {
            toast("ساخت فایل گزارش خطا نشد؛ دکمه کپی گزارش را بزن");
        }
    }

    private void shareRouteImage(Route.Session s) {
        try {
            java.util.List<Route.Point> pts = db.routePoints(s.id);
            if (pts.size() < 2) { toast("این مسیر نقطه کافی ندارد"); return; }
            android.graphics.Bitmap bmp = renderRouteImage(s, pts);
            File dir = new File(getCacheDir(), "shared"); dir.mkdirs();
            File out = new File(dir, Route.shareImageName(s.id));
            try (FileOutputStream os = new FileOutputStream(out)) {
                bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, os);
            }
            if (out.length() == 0) throw new Exception("empty image");
            shareFile(out, "image/png", Route.shareTextFa(routeDateFa(s),
                    fmtDist(Route.distanceM(pts) / 1000.0, 2), s.steps,
                    routeMinutes(s), Route.avgSpeedKmh(pts)),
                    "اشتراک عکس مسیر");
        } catch (Exception e) {
            toast("فرستادن عکس مسیر نشد؛ دوباره بزن یا ذخیره در گالری را انتخاب کن");
        }
    }

    /** Save the route image to the gallery. Android 10+ needs no
     *  permission (MediaStore scoped storage); older phones ask once. */
    private void saveRouteImageToGallery(Route.Session s) {
        if (Build.VERSION.SDK_INT < 29
                && checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                        != PackageManager.PERMISSION_GRANTED) {
            pendingGalleryRoute = s;
            requestPermissions(new String[]{
                    Manifest.permission.WRITE_EXTERNAL_STORAGE}, REQ_GALLERY);
            return;
        }
        try {
            java.util.List<Route.Point> pts = db.routePoints(s.id);
            if (pts.size() < 2) { toast("این مسیر نقطه کافی ندارد"); return; }
            android.graphics.Bitmap bmp = renderRouteImage(s, pts);
            android.content.ContentValues v = new android.content.ContentValues();
            v.put(android.provider.MediaStore.Images.Media.DISPLAY_NAME,
                    Route.shareImageName(s.id));
            v.put(android.provider.MediaStore.Images.Media.MIME_TYPE, "image/png");
            Uri collection = android.provider.MediaStore.Images.Media
                    .EXTERNAL_CONTENT_URI;
            if (Build.VERSION.SDK_INT >= 29) {
                v.put(android.provider.MediaStore.Images.Media.RELATIVE_PATH,
                        "Pictures/Pedometer");
                v.put(android.provider.MediaStore.Images.Media.IS_PENDING, 1);
            }
            Uri uri = getContentResolver().insert(collection, v);
            if (uri == null) { toast("ذخیره در گالری نشد"); return; }
            try (OutputStream os = getContentResolver().openOutputStream(uri)) {
                if (os == null || !bmp.compress(
                        android.graphics.Bitmap.CompressFormat.PNG, 100, os)) {
                    getContentResolver().delete(uri, null, null);
                    toast("ذخیره در گالری نشد");
                    return;
                }
            }
            if (Build.VERSION.SDK_INT >= 29) {
                v.clear();
                v.put(android.provider.MediaStore.Images.Media.IS_PENDING, 0);
                getContentResolver().update(uri, v, null, null);
            }
            toast("عکس مسیر در گالری ذخیره شد ✅");
        } catch (Exception e) {
            toast("ذخیره در گالری نشد");
        }
    }

    private void shareGpx(long routeId) {
        try {
            java.util.List<Route.Point> pts = db.routePoints(routeId);
            File dir = new File(getCacheDir(), "shared"); dir.mkdirs();
            String name = "pedometer-route-" + routeId + ".gpx";
            File out = new File(dir, name);
            try (FileOutputStream os = new FileOutputStream(out)) {
                os.write(Route.toGpx("قدم‌شمار sabkhone", pts)
                        .getBytes(StandardCharsets.UTF_8));
            }
            if (out.length() == 0) throw new Exception("empty gpx");
            shareFile(out, "application/gpx+xml", null, "اشتراک فایل مسیر");
        } catch (Exception e) {
            toast("فرستادن فایل مسیر نشد؛ دوباره بزن");
        }
    }

    // ---------- reports ----------
    private void showReports() {
        Map<Long, Long> days = db.allDays();
        long today = Stats.todayEpochDay();

        LinearLayout seg = new LinearLayout(this);
        seg.setOrientation(LinearLayout.HORIZONTAL);
        String[] modes = {"روزانه (۷ روز)", "هفتگی", "ماهانه"};
        for (int i = 0; i < modes.length; i++) {
            final int idx = i;
            Button b = new Button(this);
            b.setText(modes[i]); b.setTypeface(font); b.setAllCaps(false); b.setTextSize(12);
            b.setMinWidth(0); b.setMinimumWidth(0);
            refreshSegStyle(b, i == reportMode);
            b.setOnClickListener(v -> { reportMode = idx; showTab(); });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
            lp.setMargins(dp(4), 0, dp(4), 0);
            seg.addView(b, lp);
        }
        content.addView(seg);
        content.addView(caption("فقط بازه نمودار عوض می‌شود؛ قدم‌ها و ضربان قلب روی "
                + "همین گوشی خوانده می‌شوند و جایی فرستاده نمی‌شوند."));

        List<Long> values;
        List<String> labels = new ArrayList<>();
        String summary;
        if (reportMode == 0) {
            values = Stats.last7Days(days, today);
            String[] names = {"ش", "ی", "د", "س", "چ", "پ", "ج"};
            for (int i = 6; i >= 0; i--) {
                int[] c = Stats.civil(today - i);
                labels.add(Fa.num(c[2]));
            }
            summary = "مجموع ۷ روز: " + Fa.num(Stats.sum(values)) + " قدم • میانگین روزانه: "
                    + Fa.num(Stats.average(values), 0) + " قدم";
        } else if (reportMode == 1) {
            // last 4 weeks totals
            values = new ArrayList<>();
            for (int w = 3; w >= 0; w--) {
                long s = 0;
                for (long d = today - w * 7L - 6; d <= today - w * 7L; d++)
                    s += days.getOrDefault(d, 0L);
                values.add(s);
                labels.add(w == 0 ? "این هفته" : Fa.num(w) + " هفته قبل");
            }
            summary = "مجموع ۴ هفته: " + Fa.num(Stats.sum(values)) + " قدم";
        } else {
            values = Stats.currentMonth(days, today);
            for (int i = 1; i <= values.size(); i++) labels.add(Fa.num(i));
            summary = "مجموع این ماه تا امروز: " + Fa.num(Stats.sum(values)) + " قدم • میانگین روزانه: "
                    + Fa.num(Stats.average(values), 0) + " قدم";
        }

        LinearLayout card = card();
        BarChartView chart = new BarChartView(this);
        chart.font = font;
        chart.values = values;
        chart.labels = labels;
        // heart-rate overlay aligned with the selected period
        java.util.Calendar cal = java.util.Calendar.getInstance();
        cal.set(java.util.Calendar.HOUR_OF_DAY, 0);
        cal.set(java.util.Calendar.MINUTE, 0);
        cal.set(java.util.Calendar.SECOND, 0);
        cal.set(java.util.Calendar.MILLISECOND, 0);
        long todayStart = cal.getTimeInMillis();
        java.util.List<long[]> hrSamples = db.heartRatesSince(todayStart - 40L * 86400000L);
        java.util.List<Double> hrOverlay;
        if (reportMode == 0) {
            hrOverlay = Features.heartRateDaily(hrSamples, today - 6, today, today, todayStart);
        } else if (reportMode == 1) {
            hrOverlay = new ArrayList<>();
            for (int w = 3; w >= 0; w--) {
                java.util.List<Double> wk = Features.heartRateDaily(hrSamples,
                        today - w * 7L - 6, today - w * 7L, today, todayStart);
                double sum = 0; int n = 0;
                for (double v : wk) if (v > 0) { sum += v; n++; }
                hrOverlay.add(n == 0 ? 0.0 : sum / n);
            }
        } else {
            int[] cc = Stats.civil(today);
            long first = Stats.epochDay(cc[0], cc[1], 1);
            hrOverlay = Features.heartRateDaily(hrSamples, first, today, today, todayStart);
        }
        chart.heartRate = hrOverlay;
        card.addView(chart);
        double[] hrStats = Features.heartRateStats(hrSamples);
        if (hrStats[1] > 0) {
            card.addView(tv("🔴 خط قرمز: میانگین ضربان قلب (bpm) روی میله‌های قدم — "
                    + "کمینه " + Fa.num(hrStats[0], 0) + "، میانگین " + Fa.num(hrStats[1], 0)
                    + "، بیشینه " + Fa.num(hrStats[2], 0), 12, TEAL_DARK, false));
        } else {
            card.addView(tv("❤️ هنوز داده ضربان قلبی ثبت نشده است. از تنظیمات، گجت سلامتی "
                    + "بلوتوثی را وصل کن تا ضربانش اینجا روی نمودار قدم‌ها بیاید؛ "
                    + "یا در Health Connect گوشی اجازه خواندن ضربان را بده.", 12, MUTED, false));
        }
        content.addView(card);

        long totalSteps = Stats.sum(values);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.addView(statCard("👟 قدم", Fa.num(totalSteps)), new LinearLayout.LayoutParams(0, -2, 1));
        row.addView(statCard("🔥 کالری", Fa.num(profile.calories(totalSteps), 0)),
                new LinearLayout.LayoutParams(0, -2, 1));
        row.addView(statCard("📏 مسافت",
                        Fa.num(distanceMile() ? Plan.kmToMile(profile.distanceKm(totalSteps))
                                : profile.distanceKm(totalSteps), 1)
                                + " " + distUnitFa()),
                new LinearLayout.LayoutParams(0, -2, 1));
        content.addView(row);
        content.addView(tv(summary, 13, TEAL_DARK, false));

        // hourly breakdown for today
        LinearLayout hCard = card();
        hCard.addView(tv("🕐 قدم‌های امروز به تفکیک ساعت", 16, TEAL_DARK, true));
        long[] hours = db.hoursOn(today);
        BarChartView hChart = new BarChartView(this);
        hChart.font = font;
        java.util.List<Long> hVals = new ArrayList<>();
        java.util.List<String> hLabels = new ArrayList<>();
        for (int i = 0; i < 24; i++) { hVals.add(hours[i]); hLabels.add(Fa.num(i)); }
        hChart.values = hVals;
        hChart.labels = hLabels;
        java.util.Calendar hcal = java.util.Calendar.getInstance();
        hcal.set(java.util.Calendar.HOUR_OF_DAY, 0);
        hcal.set(java.util.Calendar.MINUTE, 0);
        hcal.set(java.util.Calendar.SECOND, 0);
        hcal.set(java.util.Calendar.MILLISECOND, 0);
        hChart.heartRate = Features.heartRateHourly(
                db.heartRatesSince(hcal.getTimeInMillis()), today, hcal.getTimeInMillis());
        hCard.addView(hChart);
        hCard.addView(tv(Features.hourlySum(hours) == 0
                ? "برای امروز هنوز داده ساعتی نیست؛ از این نسخه به بعد هر ساعت جدا ثبت می‌شود. "
                        + "روزهای گذشته داده ساعتی ندارند."
                : "داده ساعتی از این نسخه به بعد ثبت می‌شود؛ روزهای گذشته داده ساعتی ندارند.",
                11, MUTED, false));
        content.addView(hCard);
    }

    // ---------- profile ----------
    private void showProfile() {
        LinearLayout card = card();
        card.addView(tv("👤 مشخصات تو", 18, TEAL_DARK, true));
        card.addView(tv("📏 برای محاسبه طول قدم و کالری استفاده می‌شود.", 12, MUTED, false));

        final boolean[] male = {profile.male};
        Button bMale = segButton("👨 مرد", male[0]);
        Button bFemale = segButton("👩 زن", !male[0]);
        bMale.setOnClickListener(v -> { male[0] = true; refreshSeg(bMale, bFemale, true);
            toast("جنسیت: مرد انتخاب شد"); });
        bFemale.setOnClickListener(v -> { male[0] = false; refreshSeg(bMale, bFemale, false);
            toast("جنسیت: زن انتخاب شد"); });
        card.addView(pairRow(bMale, bFemale));
        card.addView(caption("جنسیت فقط برای تخمین طول قدم و کالری و انتخاب پوسته "
                + "پیش‌فرض است و فقط روی گوشی می‌ماند؛ پوسته را همیشه از تنظیمات "
                + "می‌توانی خودت عوض کنی."));

        EditText height = input("قد (سانتی‌متر)", Fa.num(profile.heightCm, 0));
        EditText weight = input("وزن (" + weightUnitFa() + ")",
                Fa.num(weightLb() ? Plan.kgToLb(profile.weightKg) : profile.weightKg, 1));
        EditText target = input("وزن هدف (" + weightUnitFa() + ") — اختیاری، خالی یعنی بدون هدف",
                profile.targetWeightKg > 0
                        ? Fa.num(weightLb() ? Plan.kgToLb(profile.targetWeightKg)
                                : profile.targetWeightKg, 1) : "");
        EditText age = input("سن", Fa.num(profile.age));
        card.addView(height); card.addView(weight); card.addView(target); card.addView(age);

        final boolean wasSaved = profileSaved;
        Button save = bigButton(Profile.saveButtonLabelFa(wasSaved), CORAL);
        save.setOnClickListener(v -> {
            double wIn = Fa.parse(weight.getText().toString(), 0);
            double tIn = Fa.parse(target.getText().toString(), 0);
            Profile p = new Profile(male[0],
                    Fa.parse(height.getText().toString(), 0),
                    weightLb() ? Plan.lbToKg(wIn) : wIn,
                    (int) Fa.parse(age.getText().toString(), 0));
            p.targetWeightKg = tIn <= 0 ? 0 : (weightLb() ? Plan.lbToKg(tIn) : tIn);
            if (!p.isValid()) { toast("عددها را درست وارد کن (قد، وزن و سن)"); return; }
            profile = p;
            db.saveProfile(p);
            profileSaved = true;
            SharedPreferences prefs = getSharedPreferences("pedometer", MODE_PRIVATE);
            boolean manual = prefs.getBoolean(Themes.PREF_MANUAL, false);
            String resolved = Themes.resolveAfterProfileSave(p.male, manual, theme.id);
            if (!resolved.equals(theme.id)) {
                theme = Themes.byId(resolved);
                applyThemeColors();
                prefs.edit().putString(Themes.PREF_KEY, resolved)
                        .putBoolean(Themes.PREF_MANUAL, false).apply();
            }
            toast(Profile.savedToastFa(wasSaved) + " طول قدم تو حدود " + Fa.num(p.strideMeters() * 100, 0) + " سانتی‌متر است");
            tab = 0; buildShell();
            maybeAutoStartCounting();
        });
        card.addView(save);
        card.addView(caption("مشخصاتت فقط روی همین گوشی ذخیره می‌شود تا طول قدم، کالری، "
                + "BMI و برنامه‌ات حساب شود؛ حساب کاربری نمی‌خواهد و جایی آپلود نمی‌شود."));
        content.addView(card);
        LinearLayout bmiCard = card();
        double bmi = Features.bmi(profile);
        double[] healthy = Plan.healthyRangeKg(profile.heightCm);
        double excess = Plan.excessKg(profile);
        bmiCard.addView(tv("⚖️ شاخص توده بدنی (BMI): " + Fa.num(bmi, 1)
                + " — " + Features.bmiLabelFa(bmi), 16, TEAL_DARK, true));
        bmiCard.addView(tv("وزن فعلی: " + fmtWeight(profile.weightKg, 1)
                + (profile.targetWeightKg > 0
                        ? " • وزن هدف: " + fmtWeight(profile.targetWeightKg, 1) : ""),
                14, TEAL_DARK, false));
        bmiCard.addView(tv("محدوده وزن سالم برای قد تو (تقریبی): "
                + fmtWeight(healthy[0], 1) + " تا " + fmtWeight(healthy[1], 1),
                14, TEAL_DARK, false));
        bmiCard.addView(tv(excess > 0
                ? "اضافه‌وزن تقریبی نسبت به سقف محدوده سالم: حدود " + fmtWeight(excess, 1)
                : excess < 0
                ? "کمبود وزن تقریبی نسبت به کف محدوده سالم: حدود " + fmtWeight(-excess, 1)
                : "وزنت داخل محدوده سالم است ✅", 14, CORAL, true));
        bmiCard.addView(tv("BMI فقط یک تخمین کلی از قد و وزن است؛ عضله، سن، بارداری و "
                + "شرایط سلامتی را حساب نمی‌کند و جای نظر پزشک را نمی‌گیرد.",
                11, MUTED, false));
        content.addView(bmiCard);
        content.addView(planCard());
        content.addView(tv("کالری تقریبی است: طول قدم از روی قد و جنسیت تخمین زده می‌شود و "
                + "سوخت‌وساز راه رفتن حدود ۱٫۰۴ کالری به ازای هر کیلو وزن در هر کیلومتر حساب می‌شود. "
                + "عدد واقعی به سرعت و زمین بستگی دارد.", 12, MUTED, false));
    }

    /** Suggested walking plan card (profile). Assumptions stated in text:
     *  ~100 steps/min, ~7,700 kcal per kg; very approximate, no promise. */
    private LinearLayout planCard() {
        LinearLayout pc = card();
        pc.addView(tv("🗓️ برنامه پیشنهادی پیاده‌روی", 18, TEAL_DARK, true));
        long today = Stats.todayEpochDay();
        long stepsToday = db.stepsOn(today);
        int goal = StepService.savedGoal(this);
        long remaining = Plan.remainingSteps(stepsToday, goal);
        pc.addView(tv(remaining > 0
                ? "امروز: " + Fa.num(remaining) + " قدم تا هدف روزانه مانده — حدود "
                        + Fa.num(Plan.minutesForSteps(remaining), 0)
                        + " دقیقه با سرعت متوسط (حدود ۱۰۰ قدم در دقیقه) و "
                        + fmtDist(profile.distanceKm(remaining), 2) + " مسافت."
                : "امروز به هدف روزانه‌ات رسیدی ✅", 14, TEAL_DARK, false));
        double kgLose = Plan.kgToLose(profile);
        double avg = Features.activeDayAverage(db.allDays());
        int rec = Plan.recommendedExtraMinutes(avg);
        if (kgLose <= 0) {
            pc.addView(tv("وزنت در محدوده سالم یا پایین‌تر است؛ برنامه کاهش وزن پیشنهاد "
                    + "نمی‌شود. برای حفظ سلامتی، همین هدف روزانه و حدود "
                    + Fa.num(rec) + " دقیقه پیاده‌روی اضافه در روز (حدود "
                    + Fa.num(Plan.stepsForMinutes(rec)) + " قدم) فعالیت خوبی است.",
                    14, TEAL_DARK, false));
        } else {
            pc.addView(tv("برای رسیدن به "
                    + (profile.targetWeightKg > 0 && profile.targetWeightKg < profile.weightKg
                            ? "وزن هدفت" : "سقف محدوده سالم")
                    + " حدود " + fmtWeight(kgLose, 1) + " کم کردن لازم است (تقریبی). "
                    + "پیشنهاد تدریجی ما بر اساس میانگین فعلی‌ات: روزی "
                    + Fa.num(rec) + " دقیقه پیاده‌روی اضافه (حدود "
                    + Fa.num(Plan.stepsForMinutes(rec)) + " قدم، "
                    + fmtDist(profile.distanceKm(Plan.stepsForMinutes(rec)), 2)
                    + ") که حدود "
                    + Fa.num(profile.calories(Plan.stepsForMinutes(rec)), 0)
                    + " کالری می‌سوزاند.", 14, TEAL_DARK, false));
            for (int mins : new int[]{30, 45, 60}) {
                long st = Plan.stepsForMinutes(mins);
                pc.addView(tv("• روزی " + Fa.num(mins) + " دقیقه اضافه ("
                        + Fa.num(st) + " قدم، حدود "
                        + Fa.num(profile.calories(st), 0) + " کالری): رسیدن به هدف "
                        + "در تئوری حدود " + Fa.num(Plan.timelineWeeks(profile, mins), 0)
                        + " هفته طول می‌کشد.", 13, TEAL_DARK, false));
            }
            pc.addView(tv("این زمان‌بندی خیلی تقریبی است: با فرض حدود ۷٬۷۰۰ کالری برای "
                    + "هر کیلو و بدون حساب غذا و سوخت‌وساز بدن؛ قول نتیجه نیست. "
                    + "برای کاهش وزن قابل توجه با پزشک مشورت کن؛ برنامه غذایی نمی‌دهیم.",
                    11, MUTED, false));
        }
        return pc;
    }

    private Button segButton(String label, boolean selected) {
        Button b = new Button(this);
        b.setText(label); b.setTypeface(font); b.setAllCaps(false); b.setTextSize(13);
        b.setMinWidth(0); b.setMinimumWidth(0);
        refreshSegStyle(b, selected);
        return b;
    }

    private void refreshSeg(Button male, Button female, boolean maleSelected) {
        refreshSegStyle(male, maleSelected);
        refreshSegStyle(female, !maleSelected);
    }

    private void refreshSegStyle(Button b, boolean selected) {
        b.setBackground(selected ? pillBg(CORAL) : pillBg(PINK_SOFT));
        b.setTextColor(selected ? onColor(CORAL) : CORAL);
        b.setSingleLine(false); // wraps to 2 lines at large font, no truncation
        b.setMaxLines(2);
        b.setMinHeight(dp(50));
        b.setMinWidth(0); b.setMinimumWidth(0);
        b.setIncludeFontPadding(false);
        b.setPadding(dp(4), dp(10), dp(4), dp(10));
        autoFit(b, 10, 13);
        b.setElevation(dp(3));
        b.setStateListAnimator(null);
    }

    // ---------- privacy policy + delete-all (v0.1.6) ----------
    private LinearLayout privacyCard() {
        LinearLayout pc = card();
        pc.addView(tv("🔒 سیاست حریم خصوصی", 18, TEAL_DARK, true));
        pc.addView(tv(Privacy.SHORT_FA, 13, TEAL_DARK, false));
        final TextView full = tv(Privacy.fullTextFa(), 13, TEAL_DARK, false);
        full.setVisibility(View.GONE);
        Button read = bigButton("📖 خواندن سیاست حریم خصوصی", TEAL);
        read.setOnClickListener(v -> {
            boolean show = full.getVisibility() != View.VISIBLE;
            full.setVisibility(show ? View.VISIBLE : View.GONE);
            read.setText(show ? "📕 بستن سیاست حریم خصوصی"
                    : "📖 خواندن سیاست حریم خصوصی");
        });
        pc.addView(read);
        pc.addView(caption("متن کامل همین‌جا داخل برنامه باز می‌شود؛ برای خواندنش "
                + "اینترنت لازم نیست و چیزی از گوشی بیرون نمی‌رود."));
        pc.addView(full);
        Button wipe = bigButton("🗑️ حذف همه داده‌ها", CORAL);
        wipe.setOnClickListener(v -> new AlertDialog.Builder(this)
                .setTitle("همه داده‌ها حذف شود؟")
                .setMessage("قدم‌ها، پروفایل، مسیرهای GPS، ضربان قلب، آب، تنظیمات، حساب گوگل و "
                        + "نقشه‌های ذخیره‌شده از این گوشی پاک می‌شود و برگشتی ندارد. "
                        + "فایل‌هایی که قبلاً خروجی گرفته‌ای سر جایشان می‌مانند.")
                .setPositiveButton("بله، همه را حذف کن", (d, w) -> deleteAllData())
                .setNegativeButton("نه، نگه دار", null)
                .show());
        pc.addView(wipe);
        pc.addView(caption("با این دکمه همه داده‌های برنامه از همین گوشی پاک می‌شود؛ "
                + "قبلش از تو تأیید گرفته می‌شود و فایل‌های خروجی قبلی‌ات دست نمی‌خورند."));
        return pc;
    }

    private void deleteAllData() {
        try {
            startService(new Intent(this, StepService.class)
                    .setAction(StepService.ACTION_PAUSE)
                    .putExtra(StepService.EXTRA_NOT_MANUAL, true));
        } catch (Exception ignored) {}
        if (ble != null) ble.disconnect();
        db.deleteAllData();
        CrashLog.clear(this);
        getSharedPreferences("pedometer", MODE_PRIVATE).edit().clear().apply();
        deleteRecursive(new File(getFilesDir(), "tiles"));
        GoogleAuth.profilePhotoFile(this).delete(); // cached Google photo too
        deleteRecursive(new File(getCacheDir(), "shared"));
        profile = Profile.defaults();
        theme = Themes.byId(null);
        applyThemeColors();
        PedometerWidget.refreshAll(this);
        PedometerWidgetLarge.refreshAll(this);
        // Prefs were cleared, so text size is back to معمولی too; recreate
        // so the running activity actually drops the old font scale.
        getSharedPreferences("pedometer", MODE_PRIVATE).edit()
                .putString("pending_toast", "همه داده‌ها حذف شد ✅").apply();
        tab = 3; // profile, like a fresh start
        openSettingsSection = null;
        recreatePreservingUi();
    }

    private static void deleteRecursive(File f) {
        if (f == null || !f.exists()) return;
        File[] kids = f.listFiles();
        if (kids != null) for (File k : kids) deleteRecursive(k);
        f.delete();
    }

    /** One collapsible settings section: header row + body that expands in
     *  place. Only one section open at a time; the open one is remembered
     *  across re-renders. Expanding never re-renders, so scroll stays put. */
    private LinearLayout settingsSection(String title) {
        Button header = bigButton("", TEAL_DARK);
        header.setTextSize(15);
        header.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        sectionHeaders.add(header);
        sectionBodies.add(body);
        sectionTitles.add(title);
        header.setOnClickListener(v -> {
            boolean opening = !title.equals(openSettingsSection);
            openSettingsSection = opening ? title : null;
            refreshSettingsSections();
            if (opening) {
                // The section may open below the visible area (bottom
                // sections especially): scroll its header to the top of
                // the viewport so the user sees it opened (v0.1.17).
                body.setAlpha(0f);
                body.animate().alpha(1f).setDuration(250).start();
                if (scrollView != null) scrollView.post(() ->
                        scrollView.smoothScrollTo(0,
                                Features.sectionScrollTarget(header.getTop(), dp(8))));
            }
        });
        content.addView(header);
        content.addView(body);
        refreshSettingsSections();
        return body;
    }

    private void refreshSettingsSections() {
        for (int i = 0; i < sectionTitles.size(); i++) {
            boolean open = sectionTitles.get(i).equals(openSettingsSection);
            sectionHeaders.get(i).setText((open ? "▲ " : "▼ ") + sectionTitles.get(i));
            sectionBodies.get(i).setVisibility(open ? View.VISIBLE : View.GONE);
        }
    }

    // ---------- settings: sectioned menu (accordion) ----------
    private void showSettings() {
        sectionHeaders.clear(); sectionBodies.clear(); sectionTitles.clear();
        content.addView(tv("⚙️ تنظیمات — هر بخش را بزن تا باز شود؛ فقط همان بخش باز می‌ماند.",
                14, TEAL_DARK, true));
        LinearLayout privacyBody = settingsSection("🔒 حریم خصوصی و حذف داده‌ها");
        LinearLayout themeBody = settingsSection("🎨 پوسته، نوشته و واحدها");
        LinearLayout goalBody = settingsSection("🎯 هدف و حساسیت قدم");
        LinearLayout routeBody = settingsSection("🗺️ ثبت مسیر روی نقشه");
        LinearLayout notifBody = settingsSection("🔔 اعلان‌ها و توقف‌های خودکار");
        LinearLayout bleBody = settingsSection("⌚ گجت سلامتی");
        LinearLayout permBody = settingsSection("🔐 دسترسی‌ها");
        LinearLayout backupBody = settingsSection("💾 پشتیبان‌گیری و گوگل");
        LinearLayout updateBody = settingsSection("🔄 به‌روزرسانی و درباره برنامه");
        LinearLayout diagBody = settingsSection("🩺 گزارش آزمایش");
        privacyBody.addView(privacyCard());

        // --- theme picker (live switch, persisted) ---
        LinearLayout tCard = card();
        tCard.addView(tv("🎨 پوسته برنامه", 18, TEAL_DARK, true));
        tCard.addView(tv("پوسته فعلی: " + theme.nameFa + " — با زدن هر پوسته همان لحظه عوض می‌شود.",
                12, MUTED, false));
        for (Themes.Theme t : Themes.ALL) {
            Button b = bigButton((t.id.equals(theme.id) ? "✓ " : "") + t.nameFa, t.primary);
            b.setOnClickListener(v -> {
                theme = t;
                applyThemeColors();
                getSharedPreferences("pedometer", MODE_PRIVATE).edit()
                        .putString(Themes.PREF_KEY, t.id)
                        .putBoolean(Themes.PREF_MANUAL, true).apply();
                PedometerWidget.refreshAll(this);
                PedometerWidgetLarge.refreshAll(this);
                rerenderPreservingScroll(); // live re-render, same place
                toast("پوسته «" + t.nameFa + "» فعال شد ✅");
            });
            tCard.addView(b);
        }
        tCard.addView(caption("فقط رنگ برنامه و ویجت‌ها عوض می‌شود و انتخابت روی گوشی "
                + "ذخیره می‌شود؛ هیچ داده‌ای جابه‌جا نمی‌شود."));
        boolean floral = floralOn();
        Button floralToggle = bigButton((floral ? "✅ " : "⬜ ")
                + Floral.labelFa(floral), floral ? TEAL : ORANGE);
        floralToggle.setOnClickListener(v -> {
            boolean next = !floralOn();
            getSharedPreferences("pedometer", MODE_PRIVATE).edit()
                    .putBoolean(Floral.PREF_KEY, next).apply();
            toast(next ? "پس‌زمینه فصلی فعال شد 🌸"
                    : "پس‌زمینه فصلی غیرفعال شد؛ کارت‌ها ساده شدند");
            rerenderPreservingScroll();
        });
        tCard.addView(floralToggle);
        tCard.addView(caption(Floral.captionFa()));
        // --- seasonal background choice (v0.1.57) ---
        String seasonChoice = getSharedPreferences("pedometer", MODE_PRIVATE)
                .getString(Floral.PREF_SEASON, "auto");
        int curSeason = Floral.resolveSeason(seasonChoice,
                Stats.todayEpochDay());
        tCard.addView(tv("🍂 فصل پس‌زمینه: "
                + Floral.seasonEmoji(curSeason) + " "
                + Floral.seasonNameFa(curSeason), 15, TEAL_DARK, true));
        LinearLayout seasonRow = new LinearLayout(this);
        seasonRow.setOrientation(LinearLayout.HORIZONTAL);
        for (String choice : Floral.SEASON_CHOICES) {
            Button b = segButton(Floral.seasonChoiceLabelFa(choice),
                    choice.equals(seasonChoice));
            b.setOnClickListener(v -> {
                String now = getSharedPreferences("pedometer", MODE_PRIVATE)
                        .getString(Floral.PREF_SEASON, "auto");
                if (choice.equals(now)) {
                    toast("فصل پس‌زمینه همین حالا «"
                            + Floral.seasonChoiceLabelFa(choice) + "» است");
                    return;
                }
                getSharedPreferences("pedometer", MODE_PRIVATE).edit()
                        .putString(Floral.PREF_SEASON, choice).apply();
                int sNow = Floral.resolveSeason(choice,
                        Stats.todayEpochDay());
                toast("فصل پس‌زمینه: " + Floral.seasonEmoji(sNow) + " "
                        + Floral.seasonNameFa(sNow) + " شد ✅");
                rerenderPreservingScroll();
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
            lp.setMargins(dp(3), dp(4), dp(3), dp(4));
            seasonRow.addView(b, lp);
        }
        tCard.addView(seasonRow);
        tCard.addView(caption(Floral.seasonCaptionFa(seasonChoice,
                Stats.todayEpochDay())));
        themeBody.addView(tCard);

        // --- in-app text size (app setting wins over phone font size) ---
        LinearLayout fCard = card();
        fCard.addView(tv("🔤 اندازه نوشته‌های برنامه", 18, TEAL_DARK, true));
        String curFontId = getSharedPreferences("pedometer", MODE_PRIVATE)
                .getString(FontSize.PREF_KEY, FontSize.DEFAULT_ID);
        fCard.addView(tv("اندازه فعلی: " + FontSize.labelFa(curFontId)
                + " — با زدن هر اندازه همان لحظه عوض می‌شود.", 12, MUTED, false));
        LinearLayout fontRow = new LinearLayout(this);
        fontRow.setOrientation(LinearLayout.HORIZONTAL);
        for (FontSize.Option o : FontSize.ALL) {
            Button b = segButton(o.nameFa, o.id.equals(FontSize.byId(curFontId).id));
            b.setOnClickListener(v -> {
                String now = getSharedPreferences("pedometer", MODE_PRIVATE)
                        .getString(FontSize.PREF_KEY, FontSize.DEFAULT_ID);
                if (o.id.equals(FontSize.byId(now).id)) {
                    toast("اندازه نوشته‌ها همین حالا «" + o.nameFa + "» است");
                    return;
                }
                getSharedPreferences("pedometer", MODE_PRIVATE).edit()
                        .putString(FontSize.PREF_KEY, o.id)
                        .putString("pending_toast",
                                "اندازه نوشته‌ها: «" + o.nameFa + "» شد ✅")
                        .apply();
                PedometerWidget.refreshAll(this);
                PedometerWidgetLarge.refreshAll(this);
                recreatePreservingUi();
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
            lp.setMargins(dp(3), dp(4), dp(3), dp(4));
            fontRow.addView(b, lp);
        }
        fCard.addView(fontRow);
        fCard.addView(caption("نوشته‌های قدم‌شمار با همین تنظیم می‌آیند و به اندازه "
                + "فونت گوشی کاری ندارند؛ اگر فونت گوشی‌ات بزرگ است و صفحه به‌هم "
                + "می‌ریخت، روی «معمولی» بماند. اگر برای دیدن نوشته‌ها به متن "
                + "بزرگ‌تر نیاز داری، «بزرگ» یا «خیلی بزرگ» را همین‌جا انتخاب کن؛ "
                + "ویجت‌ها هم با همین اندازه می‌آیند."));
        themeBody.addView(fCard);

        // --- GPS route recording (opt-in, local-only) ---
        LinearLayout routeCard = card();
        routeCard.addView(tv("🗺️ ثبت مسیر روی نقشه", 18, TEAL_DARK, true));
        routeCard.addView(tv("اگر روشن باشد، فقط هنگام شمارش قدم موقعیت GPS ثبت و "
                + "مسیرت روی همین گوشی ذخیره می‌شود؛ هیچ‌جا آپلود نمی‌شود و داخل فایل "
                + "پشتیبان هم نمی‌رود. باتری بیشتری مصرف می‌کند و داخل ساختمان ضعیف است. "
                + "اگر اجازه موقعیت ندهی یا GPS خاموش باشد، شمارش قدم عادی ادامه دارد "
                + "و فقط مسیر ثبت نمی‌شود.", 12, MUTED, false));
        boolean routeOn = StepService.routeEnabled(this);
        Button routeToggle = bigButton((routeOn ? "✅ " : "⬜ ")
                + "ثبت مسیر روی نقشه: " + (routeOn ? "روشن" : "خاموش"), routeOn ? TEAL : ORANGE);
        routeToggle.setOnClickListener(v -> {
            boolean next = !StepService.routeEnabled(this);
            getSharedPreferences("pedometer", MODE_PRIVATE).edit()
                    .putBoolean("route_recording", next).apply();
            boolean needPerm = next && !StepService.hasLocationPermission(this)
                    && Build.VERSION.SDK_INT >= 23;
            if (needPerm) {
                requestPermissions(new String[]{
                        Manifest.permission.ACCESS_FINE_LOCATION,
                        Manifest.permission.ACCESS_COARSE_LOCATION}, REQ_ROUTE_PERM);
            }
            StepService.syncRoute(this); // applies NOW if counting runs
            toast(!next ? "ثبت مسیر غیرفعال شد"
                    : needPerm ? "ثبت مسیر فعال شد، ولی اجازه موقعیت داده نشده؛ "
                            + "تا اجازه ندهی مسیر ثبت نمی‌شود"
                    : StepService.running
                            ? "ثبت مسیر فعال شد ✅ همین حالا دارد ثبت می‌کند؛ "
                                    + "نقشه‌اش در صفحه خانه است"
                            : "ثبت مسیر فعال شد ✅ شمارش را شروع کن و راه برو "
                                    + "تا مسیرت روی نقشه بیاید");
            rerenderPreservingScroll();
        });
        routeCard.addView(routeToggle);
        routeCard.addView(caption(routeOn
                ? "روشن است: اگر شمارش در حال انجام باشد همین حالا ثبت می‌شود و "
                        + "نقشه زنده‌اش در صفحه خانه و تاریخچه است. خاموشش کنی ثبت "
                        + "همان لحظه می‌ایستد؛ مسیرهای قبلی سر جایشان می‌مانند تا "
                        + "خودت از تاریخچه حذفشان کنی."
                : "روشنش کنی اول اجازه موقعیت خواسته می‌شود و فقط هنگام شمارش، مسیرت "
                        + "روی گوشی ذخیره می‌شود؛ آپلود نمی‌شود و داخل پشتیبان هم نمی‌رود."));
        // --- minimum route to save (v0.1.48, adjustable) ---
        int curMin = StepService.savedRouteMinSteps(this);
        routeCard.addView(tv("📏 حداقل مسیر برای ذخیره نقشه: "
                + Route.minSaveLabelFa(curMin), 15, TEAL_DARK, true));
        LinearLayout minRow = new LinearLayout(this);
        minRow.setOrientation(LinearLayout.HORIZONTAL);
        for (int opt : Route.MIN_SAVE_OPTIONS) {
            Button b = segButton(Route.minSaveLabelFa(opt), opt == curMin);
            b.setOnClickListener(v -> {
                if (opt == StepService.savedRouteMinSteps(this)) {
                    toast("حداقل مسیر همین حالا «"
                            + Route.minSaveLabelFa(opt) + "» است");
                    return;
                }
                StepService.saveRouteMinSteps(this, opt);
                toast("حداقل مسیر برای ذخیره نقشه: «"
                        + Route.minSaveLabelFa(opt) + "» شد ✅");
                rerenderPreservingScroll();
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
            lp.setMargins(dp(3), dp(4), dp(3), dp(4));
            minRow.addView(b, lp);
        }
        routeCard.addView(minRow);
        routeCard.addView(caption("مسیر فقط وقتی ذخیره نمی‌شود که هم قدمش و هم "
                + "مسافت GPS‌اش از این اندازه کمتر باشد تا نقشه‌های ریز و "
                + "بی‌فایده جمع نشوند؛ مثلاً روی «۱۰۰ قدم» رسیدن به ۱۰۰ قدم یا "
                + "۵۰ متر، هرکدام به‌تنهایی، برای ذخیره کافی است. اگر هر دو کمتر "
                + "باشند برنامه همان لحظه می‌گوید «مسیر خیلی کوتاه بود و ذخیره "
                + "نشد». «خاموش» یعنی هر مسیری ذخیره شود. مسیرهای قبلی دست "
                + "نمی‌خورند."));
        if (routeOn) {
            routeCard.addView(tv(Route.guidanceFa(mapState()), 13, TEAL_DARK, true));
            Button liveMap = bigButton("🗺️ دیدن نقشه مسیر زنده", TEAL);
            liveMap.setOnClickListener(v -> showLiveRouteMap());
            routeCard.addView(liveMap);
        }
        if (routeOn && !StepService.hasLocationPermission(this))
            routeCard.addView(tv("⚠️ اجازه موقعیت داده نشده؛ مسیر ثبت نمی‌شود تا اجازه بدهی.",
                    12, CORAL, true));
        routeBody.addView(routeCard);

        // --- display units (kg/lb, km/mile; storage stays metric) ---
        LinearLayout unitCard = card();
        unitCard.addView(tv("📐 واحدها", 18, TEAL_DARK, true));
        unitCard.addView(tv("واحد وزن و مسافت در همه‌جا (پروفایل، خانه، گزارش، ویجت) "
                + "با همین انتخاب نشان داده می‌شود؛ عددهای ذخیره‌شده عوض نمی‌شوند.",
                12, MUTED, false));
        Button wUnit = bigButton("⚖️ واحد وزن: " + weightUnitFa()
                + " (برای تغییر بزن)", TEAL);
        wUnit.setOnClickListener(v -> {
            getSharedPreferences("pedometer", MODE_PRIVATE).edit()
                    .putBoolean("unit_weight_lb", !weightLb()).apply();
            toast("واحد وزن: " + weightUnitFa() + " شد ✅");
            rerenderPreservingScroll();
        });
        unitCard.addView(wUnit);
        unitCard.addView(caption("فقط نمایش وزن بین کیلوگرم و پوند عوض می‌شود؛ وزن "
                + "ذخیره‌شده‌ات همان قبلی می‌ماند و جایی نمی‌رود."));
        Button dUnit = bigButton("📏 واحد مسافت: " + distUnitFa()
                + " (برای تغییر بزن)", ORANGE);
        dUnit.setOnClickListener(v -> {
            getSharedPreferences("pedometer", MODE_PRIVATE).edit()
                    .putBoolean("unit_distance_mile", !distanceMile()).apply();
            PedometerWidget.refreshAll(this);
            PedometerWidgetLarge.refreshAll(this);
            toast("واحد مسافت: " + distUnitFa() + " شد ✅");
            rerenderPreservingScroll();
        });
        unitCard.addView(dUnit);
        unitCard.addView(caption("فقط نمایش مسافت و سرعت بین کیلومتر و مایل عوض "
                + "می‌شود؛ عددهای ذخیره‌شده عوض نمی‌شوند."));
        themeBody.addView(unitCard);

        // --- sensitivity (default balanced, manually adjustable) ---
        LinearLayout sCard = card();
        sCard.addView(tv("🎚️ حساسیت تشخیص قدم", 18, TEAL_DARK, true));
        final int curSens = StepService.savedSensitivity(this);
        final TextView sensLabel = tv("حساسیت: " + StepDetector.labelFa(curSens)
                + " (" + Fa.num(curSens) + " از " + Fa.num(10) + ")", 15, CORAL, true);
        sCard.addView(sensLabel);
        SeekBar seek = new SeekBar(this);
        seek.setMax(StepDetector.MAX_LEVEL - StepDetector.MIN_LEVEL);
        seek.setProgress(curSens - StepDetector.MIN_LEVEL);
        seek.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                int level = progress + StepDetector.MIN_LEVEL;
                sensLabel.setText("حساسیت: " + StepDetector.labelFa(level)
                        + " (" + Fa.num(level) + " از " + Fa.num(10) + ")");
                if (!fromUser) return;
                StepService.saveSensitivity(MainActivity.this, level);
                if (StepService.running) // apply live while counting
                    startService(new Intent(MainActivity.this, StepService.class)
                            .setAction(StepService.ACTION_SENSITIVITY)
                            .putExtra(StepService.EXTRA_LEVEL, level));
            }
            @Override public void onStartTrackingTouch(SeekBar bar) {}
            @Override public void onStopTrackingTouch(SeekBar bar) {
                String lvl = StepDetector.labelFa(
                        bar.getProgress() + StepDetector.MIN_LEVEL);
                toast("حساسیت «" + lvl + "» فعال شد ✅");
            }
        });
        sCard.addView(seek);
        sCard.addView(sliderEndsRow("خیلی کم", "خیلی زیاد"));
        sCard.addView(caption("شتاب‌سنج همیشه کنار سنسور قدم و تشخیص قدم کار می‌کند تا اگر"
                + " یکی از آن‌ها روی گوشی‌ات خوابید، قدم‌ها جا نیفتند؛ قدم هر منبع که"
                + " اول برسد شمرده می‌شود و دوباره شمرده نمی‌شود. پیش‌فرض «متوسط» است"
                + " تا تکان دادن گوشی قدم شمرده نشود. اگر با تکان خوردن گوشی در دست"
                + " یا جیب باز هم قدم شمرده شد، نوار را به سمت چپ («خیلی کم») ببر تا"
                + " حساسیت کمتر شود؛ اگر قدم‌های آرام جا می‌افتد، به سمت راست"
                + " («خیلی زیاد») ببر. تغییر همان لحظه اعمال می‌شود. شتاب‌سنج هنگام"
                + " شمارش کمی باتری مصرف می‌کند؛ با توقف شمارش خاموش می‌شود."));
        goalBody.addView(sCard);

        SharedPreferences prefs = getSharedPreferences("pedometer", MODE_PRIVATE);

        // --- daily goal: textbox + slider + presets, all synced ---
        LinearLayout goalCard = card();
        goalCard.addView(tv("🎯 هدف قدم روزانه", 18, TEAL_DARK, true));
        final TextView goalLabel = tv("هدف فعلی: "
                + Fa.num(StepService.savedGoal(this)) + " قدم", 15, CORAL, true);
        goalCard.addView(goalLabel);
        final EditText goalInput = input("هدف را بنویس (مثلاً ۸۰۰۰)",
                Fa.num(StepService.savedGoal(this)));
        goalCard.addView(goalInput);
        final SeekBar goalSeek = new SeekBar(this);
        goalSeek.setMax((Features.GOAL_MAX - Features.GOAL_MIN) / Features.GOAL_STEP);
        goalSeek.setProgress(Features.goalToSlider(StepService.savedGoal(this)));
        goalSeek.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        // shared saver: persist, sync label/textbox/slider, refresh widgets
        final java.util.function.IntConsumer saveGoal = g -> {
            prefs.edit().putInt("goal", g).apply();
            goalLabel.setText("هدف فعلی: " + Fa.num(g) + " قدم");
            goalInput.setText(Fa.num(g));
            goalSeek.setProgress(Features.goalToSlider(g));
            PedometerWidget.refreshAll(this);
            PedometerWidgetLarge.refreshAll(this);
            toast("هدف روزانه " + Fa.num(g) + " قدم فعال شد ✅");
        };
        Button goalSave = bigButton("💾 ذخیره هدف", TEAL);
        goalSave.setOnClickListener(v -> {
            int g = Features.parseGoal(goalInput.getText().toString());
            if (g < 0) {
                toast("هدف فعال نشد: عددی بین " + Fa.num(Features.GOAL_MIN)
                        + " تا " + Fa.num(Features.GOAL_MAX) + " قدم بنویس");
                goalInput.setText(Fa.num(StepService.savedGoal(this)));
                return;
            }
            saveGoal.accept(g);
        });
        goalCard.addView(goalSave);
        goalCard.addView(caption("عدد هدف را خودت بنویس (فارسی یا انگلیسی، بین "
                + Fa.num(Features.GOAL_MIN) + " تا " + Fa.num(Features.GOAL_MAX)
                + " قدم) و ذخیره را بزن؛ یا از نوار زیر و دکمه‌های آماده انتخاب کن."));
        goalSeek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int progress,
                                                    boolean fromUser) {
                if (!fromUser) return;
                int g = Features.sliderToGoal(progress);
                goalLabel.setText("هدف فعلی: " + Fa.num(g) + " قدم");
                goalInput.setText(Fa.num(g));
            }
            @Override public void onStartTrackingTouch(SeekBar bar) {}
            @Override public void onStopTrackingTouch(SeekBar bar) {
                saveGoal.accept(Features.sliderToGoal(bar.getProgress()));
            }
        });
        goalCard.addView(goalSeek);
        goalCard.addView(sliderEndsRow(Fa.num(Features.GOAL_MIN),
                Fa.num(Features.GOAL_MAX)));
        LinearLayout goalRow = new LinearLayout(this);
        goalRow.setOrientation(LinearLayout.HORIZONTAL);
        for (int g : new int[]{5000, 8000, 10000, 12000, 15000}) {
            Button gb = bigButton(Fa.num(g), g == StepService.savedGoal(this) ? TEAL : ORANGE);
            gb.setTextSize(12);
            gb.setOnClickListener(v -> {
                saveGoal.accept(g);
                rerenderPreservingScroll(); // preset highlight, same place
            });
            goalRow.addView(gb, new LinearLayout.LayoutParams(0, -2, 1));
        }
        goalCard.addView(goalRow);
        goalCard.addView(caption("هدف روزانه‌ات روی گوشی ذخیره می‌شود و درصد پیشرفت، "
                + "برنامه امروز، اعلان رسیدن به هدف و ویجت با آن حساب می‌شوند؛ "
                + "جایی فرستاده نمی‌شود."));
        goalBody.addView(goalCard, 0); // goal first, sensitivity below it

        // --- notifications ---
        LinearLayout nCard = card();
        nCard.addView(tv("🔔 اعلان‌ها", 18, TEAL_DARK, true));
        nCard.addView(toggleButton("اعلان شمارش کم‌صدا (تا حد مجاز اندروید)",
                prefs.getBoolean("notif_quiet", false), on ->
                        prefs.edit().putBoolean("notif_quiet", on).apply(),
                "اعلان همیشگی شمارش را تا جایی که اندروید اجازه دهد بی‌صداتر و "
                        + "کم‌اهمیت‌تر می‌کند و از شمارش بعدی اعمال می‌شود؛ شمارش و "
                        + "داده‌ات عوض نمی‌شود."));
        nCard.addView(toggleButton("اعلان رسیدن به هدف روزانه",
                prefs.getBoolean("goal_notif", true), on ->
                        prefs.edit().putBoolean("goal_notif", on).apply(),
                "وقتی به هدف روزانه برسی روی خود گوشی اعلان می‌آید؛ سروری در کار نیست."));
        nCard.addView(toggleButton("اعلان رکورد روزانه و زنجیره هدف",
                prefs.getBoolean("record_notif", true), on ->
                        prefs.edit().putBoolean("record_notif", on).apply(),
                "رکورد و زنجیره از قدم‌های روی گوشی حساب و همان‌جا اعلان می‌شود."));
        nCard.addView(toggleButton("👏 صدای تشویق هنگام شکستن رکورد",
                prefs.getBoolean(StepService.PREF_APPLAUSE, true), on ->
                        prefs.edit().putBoolean(StepService.PREF_APPLAUSE, on).apply(),
                "وقتی رکورد روزانه‌ات شکسته شود اعلان «رکورد زده شد» با "
                        + "صدای تشویق و لرزش کوتاه می‌آید؛ خاموشش کنی فقط "
                        + "اعلان می‌آید. از هدف روزانه هم که رد شوی اعلان "
                        + "می‌پرسد ادامه می‌دهی یا استراحت؛ جواب ندهی شمارش "
                        + "ادامه دارد."));
        nCard.addView(tv("📲 توکن پوش: " + PushToken.statusFa(this), 12, MUTED, false));
        nCard.addView(toggleButton("یادآوری پیاده‌روی هنگام بی‌تحرکی",
                prefs.getBoolean("reminder_on", false), on -> {
                    prefs.edit().putBoolean("reminder_on", on).apply();
                    ReminderReceiver.schedule(this);
                }, "اگر مدتی قدم نزنی روی گوشی یادآوری می‌آید؛ زمان آخرین قدم فقط "
                        + "روی گوشی نگه داشته می‌شود."));
        Button remHours = bigButton("⏰ یادآوری بعد از "
                + Fa.num(prefs.getInt("reminder_hours", 2)) + " ساعت بی‌تحرکی (برای تغییر بزن)", TEAL);
        remHours.setOnClickListener(v -> {
            int cur = prefs.getInt("reminder_hours", 2);
            int next = cur >= 4 ? 1 : cur + 1;
            prefs.edit().putInt("reminder_hours", next).apply();
            ReminderReceiver.schedule(this);
            toast("یادآوری بعد از " + Fa.num(next) + " ساعت بی‌تحرکی فعال شد ✅");
            rerenderPreservingScroll();
        });
        nCard.addView(remHours);
        nCard.addView(caption("فقط فاصله یادآوری عوض می‌شود (۱ تا ۴ ساعت) و روی گوشی "
                + "ذخیره می‌شود."));
        nCard.addView(toggleButton("جمله انگیزشی روزانه (ساعت ۸ صبح)",
                prefs.getBoolean("quote_notif", false), on -> {
                    prefs.edit().putBoolean("quote_notif", on).apply();
                    QuoteReceiver.schedule(this);
                }, "ساعت ۸ صبح روی گوشی یک جمله انگیزشی فارسی می‌آید؛ جمله‌ها داخل "
                        + "خود برنامه‌اند و اینترنتی لازم نیست."));
        nCard.addView(toggleButton("توقف موقت بعد از ۵ دقیقه بی‌قدمی",
                StepService.autoPauseEnabled(this), on -> {
                    prefs.edit().putBoolean(StepService.PREF_AUTO_PAUSE, on).apply();
                    startService(new Intent(this, StepService.class)
                            .setAction(StepService.ACTION_AUTO_PAUSE_SYNC));
                }, "اگر ۵ دقیقه قدم نزنی شمارش موقت می‌ایستد و در برنامه، "
                        + "اعلان و ویجت می‌نویسد «موقت ایستاده»؛ با راه رفتن "
                        + "خودش ادامه می‌دهد و قدم‌های همان مدت هم شمرده "
                        + "می‌شوند، چون سنسورها با مصرف کم بیدار می‌مانند. "
                        + "یک نگهبان هم هر سه دقیقه بیدار می‌شود تا مطمئن "
                        + "شود سنسورها هنوز زنده‌اند؛ بیداری‌اش کوتاه است و "
                        + "مصرف باتری‌اش کم. "
                        + "ثبت مسیر GPS در توقف موقت تمام می‌شود و با ادامه "
                        + "مسیر تازه‌ای شروع می‌شود. خاموشش کنی شمارش همیشه "
                        + "روشن می‌ماند."));
        nCard.addView(toggleButton("توقف شمارش در حالت ذخیره باتری",
                StepService.batteryPauseEnabled(this), on -> {
                    prefs.edit().putBoolean(StepService.PREF_BATTERY_PAUSE, on).apply();
                    // apply right away if counting or saver-paused
                    if (StepService.running
                            || prefs.getBoolean(StepService.PREF_PAUSED_BY_SAVER, false))
                        startService(new Intent(this, StepService.class)
                                .setAction(StepService.ACTION_CHECK_BATTERY));
                }, "اگر گوشی وارد حالت ذخیره باتری شود شمارش خودش متوقف می‌شود و "
                        + "وقتی آن حالت خاموش شود، اگر خودت شمارش را متوقف نکرده "
                        + "باشی، خودش ادامه پیدا می‌کند. قدم‌هایی که در مدت ذخیره "
                        + "باتری راه بروی شمرده نمی‌شوند و ثبت مسیر هم همان‌جا "
                        + "تمام می‌شود."));
        nCard.addView(toggleButton("شروع شمارش بعد از روشن شدن گوشی",
                prefs.getBoolean("start_on_boot", false), on ->
                        prefs.edit().putBoolean("start_on_boot", on).apply(),
                "بعد از روشن شدن گوشی شمارش قدم خودش شروع می‌شود؛ مسیر GPS از این "
                        + "راه شروع نمی‌شود و موقعیتت ثبت نمی‌شود."));
        notifBody.addView(nCard);

        // --- health gadget (BLE) + Health Connect ---
        LinearLayout bleCard = card();
        bleCard.addView(tv("⌚ گجت سلامتی (بلوتوث)", 18, TEAL_DARK, true));
        bleCard.addView(tv(BleManager.explanationFa(), 12, MUTED, false));
        bleStatusView = tv("", 13, TEAL_DARK, false);
        bleListView = new LinearLayout(this);
        bleListView.setOrientation(LinearLayout.VERTICAL);
        bleVitalsView = tv("", 15, CORAL, true);
        final TextView bleStatus = bleStatusView;
        final LinearLayout bleList = bleListView;
        final TextView bleVitals = bleVitalsView;
        if (ble == null) {
            ble = new BleManager(this, new BleManager.Listener() {
                @Override public void onDevices(java.util.List<String[]> devices) {
                    ui.post(() -> {
                        if (bleListView == null) return;
                        bleListView.removeAllViews();
                        for (String[] d : devices) {
                            Button db2 = bigButton("⌚ " + d[0] + " (" + Fa.num(Integer.parseInt(d[2])) + " dBm)", TEAL);
                            db2.setOnClickListener(v -> {
                                toast("در حال وصل شدن به " + d[0] + "…");
                                ble.connect(d[1]);
                            });
                            bleListView.addView(db2);
                        }
                    });
                }
                @Override public void onStatus(String fa) {
                    ui.post(() -> { if (bleStatusView != null) bleStatusView.setText(fa); });
                }
                @Override public void onHeartRate(int bpm) {
                    db.addHeartRate(bpm); // stored locally for the combined chart
                    ui.post(() -> { if (bleVitalsView != null)
                        bleVitalsView.setText("❤️ ضربان قلب: " + Fa.num(bpm) + " bpm"); });
                }
                @Override public void onBattery(int percent) {
                    ui.post(() -> { if (bleVitalsView != null)
                        bleVitalsView.setText(bleVitalsView.getText()
                                + "  🔋 باتری گجت: " + Fa.num(percent) + "٪"); });
                }
            });
        }
        Button scan = bigButton("🔍 جستجوی گجت نزدیک", CORAL);
        scan.setOnClickListener(v -> {
            String[] need = BleManager.neededPermissions();
            java.util.List<String> missing = new ArrayList<>();
            for (String perm : need)
                if (checkSelfPermission(perm) != PackageManager.PERMISSION_GRANTED)
                    missing.add(perm);
            if (!missing.isEmpty()) {
                requestPermissions(missing.toArray(new String[0]), REQ_BLE);
                bleStatus.setText("اول اجازه بلوتوث را بده، بعد دوباره جستجو را بزن.");
                toast("جستجوی گجت فعال نشد: اول اجازه بلوتوث را بده");
            } else {
                toast("جستجوی گجت نزدیک شروع شد 🔍");
                ble.startScan();
            }
        });
        bleCard.addView(scan);
        bleCard.addView(caption("با زدن جستجو، نام گجت‌های بلوتوثی نزدیک روی صفحه "
                + "دیده می‌شود تا انتخاب کنی؛ نام‌ها ذخیره و جایی فرستاده نمی‌شوند. "
                + "روی هر گجت بزنی به همان وصل می‌شود و ضربانش روی گوشی ذخیره می‌شود."));
        Button disc = bigButton("✂️ قطع اتصال گجت", ORANGE);
        disc.setOnClickListener(v -> {
            ble.disconnect();
            bleStatus.setText("اتصال قطع شد.");
            toast("اتصال گجت قطع شد");
        });
        bleCard.addView(disc);
        bleCard.addView(caption("اتصال گجت همان لحظه قطع می‌شود و دیگر ضربانی خوانده "
                + "نمی‌شود؛ ضربان‌های قبلی روی گوشی می‌مانند."));
        bleCard.addView(bleStatus);
        bleCard.addView(bleVitals);
        bleCard.addView(bleList);
        Button hc = bigButton("🏥 باز کردن Health Connect گوشی", TEAL);
        hc.setOnClickListener(v -> {
            try {
                Intent i = getPackageManager().getLaunchIntentForPackage(
                        "com.google.android.apps.healthdata");
                if (i == null) i = new Intent("android.health.connect.action.HEALTH_HOME_SETTINGS");
                startActivity(i);
            } catch (Exception e) {
                showInfo("Health Connect", "Health Connect روی این گوشی پیدا نشد یا باز نشد. "
                        + "خواندن قدم/ضربان از Health Connect به کتابخانه رسمی و اجازه جدا نیاز دارد "
                        + "و در این نسخه وصل نیست؛ شمارش خود برنامه مستقل کار می‌کند.");
            }
        });
        bleCard.addView(hc);
        bleCard.addView(caption("این دکمه فقط برنامه Health Connect گوشی را باز می‌کند؛ "
                + "در این نسخه قدم‌شمار هیچ داده‌ای از آن نمی‌خواند."));
        bleBody.addView(bleCard);

        // --- permissions ---
        LinearLayout permCard = card();
        permCard.addView(tv("🔐 دسترسی‌ها", 18, TEAL_DARK, true));
        permCard.addView(tv("برای تغییر هر دسترسی رویش بزن؛ یا اجازه خواسته می‌شود یا تنظیمات گوشی باز می‌شود.",
                12, MUTED, false));
        permCard.addView(permRow("تشخیص فعالیت بدنی", Manifest.permission.ACTIVITY_RECOGNITION,
                "برای شمردن قدم با سنسور گوشی",
                "ندهی هم شمارش با شتاب‌سنج ادامه دارد، شاید کم‌دقت‌تر؛ قدم‌ها فقط روی گوشی‌اند."));
        permCard.addView(permRow("موقعیت مکانی (GPS)", Manifest.permission.ACCESS_FINE_LOCATION,
                "فقط برای ثبت مسیر، آن هم وقتی خودت روشنش کرده باشی",
                "ندهی شمارش عادی کار می‌کند و فقط مسیر ثبت نمی‌شود؛ موقعیتت هیچ‌جا آپلود نمی‌شود."));
        permCard.addView(permRow("اعلان‌ها", Manifest.permission.POST_NOTIFICATIONS,
                "برای اعلان شمارش، هدف و یادآوری",
                "ندهی شمارش ادامه دارد ولی اعلان‌ها را نمی‌بینی؛ اعلان‌ها روی گوشی ساخته می‌شوند."));
        if (Build.VERSION.SDK_INT >= 31) {
            permCard.addView(permRow("اسکن بلوتوث", Manifest.permission.BLUETOOTH_SCAN,
                    "برای پیدا کردن گجت سلامتی نزدیک (موقعیت مکانی نیست)",
                    "فقط وقتی دکمه جستجوی گجت را بزنی استفاده می‌شود؛ ندهی گجت پیدا نمی‌شود ولی شمارش کار می‌کند."));
            permCard.addView(permRow("اتصال بلوتوث", Manifest.permission.BLUETOOTH_CONNECT,
                    "برای وصل شدن به گجت و خواندن ضربان/باتری",
                    "فقط برای گجتی که خودت انتخاب کنی؛ ضربان روی گوشی می‌ماند و هر وقت خواستی قطعش کن."));
        }
        permCard.addView(permRow("Health Connect: ضربان قلب",
                "android.permission.health.READ_HEART_RATE",
                "برای نمودار ضربان کنار قدم‌ها (اجازه در Health Connect داده می‌شود)",
                "در این نسخه خواندن از Health Connect وصل نیست؛ این اجازه فعلاً داده‌ای نمی‌خواند."));
        permCard.addView(permRow("Health Connect: قدم‌ها",
                "android.permission.health.READ_STEPS",
                "برای خواندن قدم‌های ثبت‌شده در گوشی",
                "در این نسخه خواندن از Health Connect وصل نیست؛ قدم‌ها را خود برنامه می‌شمارد."));
        permCard.addView(permRow("Health Connect: خواب و وزن",
                "android.permission.health.READ_SLEEP",
                "برای نمایش خواب و وزن ثبت‌شده",
                "در این نسخه خواندن از Health Connect وصل نیست؛ خواب و وزنی از آن خوانده نمی‌شود."));
        Button installPerm = bigButton("📦 نصب به‌روزرسانی: "
                + (Build.VERSION.SDK_INT < 26 || getPackageManager().canRequestPackageInstalls()
                        ? "مجاز ✅" : "غیرمجاز — برای اجازه بزن"), TEAL);
        installPerm.setOnClickListener(v -> {
            if (Build.VERSION.SDK_INT >= 26)
                startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:" + getPackageName())));
        });
        permCard.addView(installPerm);
        permCard.addView(caption("این اجازه فقط برای نصب نسخه تازه‌ای است که خودت "
                + "دانلودش را تأیید کرده‌ای؛ برنامه خودش چیزی نصب نمی‌کند."));
        // background-run exemption: OEM battery killers are the likeliest
        // reason counting stops with the screen off (v0.1.13)
        Button bgRun = bigButton("🔋 اجازه اجرای پس‌زمینه: "
                + (isBatteryExempt() ? "فعال ✅" : "غیرفعال — برای فعال کردن بزن"),
                isBatteryExempt() ? TEAL : CORAL);
        bgRun.setOnClickListener(v -> {
            if (isBatteryExempt()) {
                toast("اجازه اجرای پس‌زمینه فعال است ✅");
                return;
            }
            batteryExemptionAsked = true;
            try {
                startActivity(new Intent(
                        Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                        Uri.parse("package:" + getPackageName())));
            } catch (Exception e) {
                try {
                    startActivity(new Intent(
                            Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
                } catch (Exception e2) {
                    batteryExemptionAsked = false;
                    toast("صفحه تنظیمات باتری باز نشد؛ از تنظیمات گوشی، باتری، "
                            + "قدم‌شمار را روی «بدون محدودیت» بگذار");
                }
            }
        });
        permCard.addView(bgRun);
        permCard.addView(caption("بعضی گوشی‌ها برای صرفه‌جویی باتری، برنامه‌ها را در "
                + "پس‌زمینه می‌بندند و شمارش قدم قطع می‌شود. این اجازه را بدهی، "
                + "قدم‌شمار با صفحه خاموش هم می‌شمارد؛ مصرف باتری‌اش کم است و "
                + "هر وقت خواستی از تنظیمات گوشی پسش بگیر."));
        // hibernating phones (v0.1.41): lock in recents + unrestricted
        permCard.addView(tv("🔒 اگر گوشی‌ات برنامه را می‌خواباند", 15,
                TEAL_DARK, true));
        permCard.addView(tv(Diagnostics.keepAliveGuidanceFa(), 13, MUTED,
                false));
        permCard.addView(tv("شروع بعد از روشن شدن گوشی و اینترنت (فقط برای آپدیت/جمله) "
                + "اجازه جداگانه‌ای از تو نمی‌خواهند؛ روشن/خاموششان از بخش اعلان‌هاست. "
                + "موقعیت مکانی فقط با روشن کردن «ثبت مسیر» و هنگام شمارش استفاده می‌شود "
                + "و روی گوشی می‌ماند.", 11, MUTED, false));
        permBody.addView(permCard);

        LinearLayout card = card();
        card.addView(tv("💾 پشتیبان‌گیری", 18, TEAL_DARK, true));
        card.addView(tv("آمار روی گوشی ذخیره است. فقط وقتی دکمه پشتیبان را بزنی فایل ساخته می‌شود. "
                + "مسیرهای GPS داخل پشتیبان نمی‌روند (حریم خصوصی)؛ هر مسیر از تاریخچه با دکمه «اشتراک» جدا بیرون می‌رود.",
                12, MUTED, false));

        Button export = bigButton("⬇️ ساخت فایل پشتیبان (JSON)", TEAL);
        export.setOnClickListener(v -> {
            Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
            i.setType("application/json");
            i.putExtra(Intent.EXTRA_TITLE, "pedometer-backup.json");
            startActivityForResult(i, REQ_EXPORT);
        });
        card.addView(export);
        card.addView(caption("فایل JSON مشخصات و تاریخچه قدم‌ها ساخته می‌شود و خودت "
                + "انتخاب می‌کنی کجا ذخیره شود؛ مسیرهای GPS و ضربان داخلش نیست. "
                + "هرکس فایل را داشته باشد مشخصات و قدم‌هایت را می‌بیند."));

        Button importBtn = bigButton("⬆️ بازگردانی از فایل پشتیبان", ORANGE);
        importBtn.setOnClickListener(v -> {
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            i.setType("*/*");
            startActivityForResult(i, REQ_IMPORT);
        });
        card.addView(importBtn);
        card.addView(caption("فایل پشتیبانی که انتخاب کنی جای قدم‌ها و مشخصات فعلی "
                + "می‌نشیند؛ مسیرها و ضربان‌های روی گوشی دست نمی‌خورند. اول مطمئن شو "
                + "فایل مال خودت است."));

        Button csv = bigButton("📄 خروجی CSV تاریخچه قدم‌ها", TEAL);
        csv.setOnClickListener(v -> {
            Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
            i.setType("text/csv");
            i.putExtra(Intent.EXTRA_TITLE, "pedometer-history.csv");
            startActivityForResult(i, REQ_CSV);
        });
        card.addView(csv);
        card.addView(caption("فایل جدولی تاریخ، قدم، مسافت و کالری هر روز ساخته "
                + "می‌شود و خودت انتخاب می‌کنی کجا برود؛ مشخصات بدنی و مسیر داخلش نیست."));
        backupBody.addView(card);

        LinearLayout gCard = card();
        gCard.addView(tv("🔐 گوگل", 18, TEAL_DARK, true));
        gCard.addView(tv(GoogleAuth.explanationFa(), 12, MUTED, false));
        if (GoogleAuth.isSignedIn(this)) {
            String name = GoogleAuth.accountName(this);
            String email = GoogleAuth.accountEmail(this);
            gCard.addView(tv("✅ وارد شده‌ای"
                    + (name.isEmpty() ? "" : ": " + name)
                    + (email.isEmpty() ? "" : " (" + email + ")"),
                    14, TEAL_DARK, true));
            gCard.addView(caption("نام و ایمیل و عکس حسابت فقط روی همین گوشی "
                    + "ذخیره شده تا بدانی با کدام حساب واردی و عکس بالای صفحه "
                    + "پروفایل دیده شود؛ داخل فایل پشتیبان نمی‌رود."));
            Button driveBackup = bigButton("☁️ پشتیبان در گوگل‌درایو",
                    Color.parseColor("#34A853"));
            driveBackup.setOnClickListener(v -> driveBackupNow());
            gCard.addView(driveBackup);
            gCard.addView(caption("پشتیبان قدم‌ها و مشخصات در پوشه خصوصی خود "
                    + "برنامه در گوگل‌درایو خودت ذخیره می‌شود؛ مسیرهای GPS داخلش "
                    + "نمی‌رود و بدون پرسیدن رمز انجام می‌شود."));
            Button signOut = bigButton("🚪 خروج از حساب گوگل", CORAL);
            signOut.setOnClickListener(v -> new AlertDialog.Builder(this)
                    .setTitle("از حساب گوگل خارج شوی؟")
                    .setMessage("نام و ایمیل و عکس و اجازه دسترسی از این گوشی "
                            + "پاک می‌شود و دکمه گوگل به پایین صفحه خانه برمی‌گردد. "
                            + "قدم‌ها و پشتیبان‌های قبلی در درایو دست نمی‌خورند.")
                    .setPositiveButton("بله، خارج شو", (d, w) -> {
                        GoogleAuth.signOut(this);
                        toast("از حساب گوگل خارج شدی");
                        rerenderPreservingScroll();
                    })
                    .setNegativeButton("نه", null)
                    .show());
            gCard.addView(signOut);
            gCard.addView(caption("با خروج، برنامه آفلاین ادامه می‌دهد و هر وقت "
                    + "خواستی دوباره وارد می‌شوی؛ چیزی از قدم‌هایت پاک نمی‌شود."));
        } else {
            Button signIn = bigButton("🔐 ورود با گوگل", Color.parseColor("#4285F4"));
            signIn.setOnClickListener(v -> GoogleAuth.startSignIn(this));
            gCard.addView(signIn);
            gCard.addView(caption("مرورگر باز می‌شود و حسابت را از فهرست انتخاب "
                    + "می‌کنی؛ رمز داخل برنامه نوشته نمی‌شود و برنامه آن را "
                    + "نمی‌بیند. اگر حسابت عکس داشته باشد همان عکس بالای صفحه "
                    + "پروفایل می‌نشیند و فقط روی همین گوشی ذخیره می‌شود؛ اگر "
                    + "نداشت، عکس پیش‌فرض برنامه می‌ماند."));
            Button driveBackup = bigButton("☁️ پشتیبان در گوگل‌درایو",
                    Color.parseColor("#34A853"));
            driveBackup.setOnClickListener(v -> driveBackupNow());
            gCard.addView(driveBackup);
            gCard.addView(caption("بعد از ورود، پشتیبان در پوشه خصوصی خود برنامه "
                    + "در گوگل‌درایو خودت ذخیره می‌شود. پشتیبان فایلی روی گوشی "
                    + "همین حالا هم کار می‌کند و فایل دست خودت می‌ماند."));
        }
        backupBody.addView(gCard);

        LinearLayout uCard = card();
        uCard.addView(tv("🔄 به‌روزرسانی", 18, TEAL_DARK, true));
        Button upd = bigButton("🔄 بررسی به‌روزرسانی", TEAL_DARK);
        upd.setOnClickListener(v -> checkUpdate(true));
        uCard.addView(upd);
        uCard.addView(caption("از GitHub پرسیده می‌شود نسخه تازه‌ای هست یا نه؛ GitHub "
                + "آی‌پی گوشی‌ات را می‌بیند ولی داده شخصی‌ای فرستاده نمی‌شود. دانلود و "
                + "نصب فقط با تأیید خودت است. همین بررسی هنگام باز کردن برنامه هم "
                + "بی‌صدا انجام می‌شود."));
        Button whatsNew = bigButton("🆕 تغییرات نسخه‌ها", TEAL);
        whatsNew.setOnClickListener(v -> showChangelog(false));
        uCard.addView(whatsNew);
        uCard.addView(caption("فهرست تغییرهای هر نسخه از GitHub گرفته و روی گوشی "
                + "ذخیره می‌شود تا آفلاین هم باز شود؛ GitHub آی‌پی گوشی‌ات را "
                + "می‌بیند ولی داده شخصی‌ای فرستاده نمی‌شود."));
        Button bugReport = bigButton("🐞 گزارش خطا", CORAL);
        bugReport.setOnClickListener(v -> sendBugReport());
        uCard.addView(bugReport);
        uCard.addView(caption(BugReport.captionFa()));
        uCard.addView(tv("نسخه " + Fa.digits(UpdateChecker.CURRENT_VERSION), 12, MUTED, false));
        Button credit = bigButton("✍️ نوشته‌شده توسط sabkhone", CORAL);
        credit.setOnClickListener(v -> {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW,
                        Uri.parse(UpdateChecker.GITHUB_PROFILE_URL)));
            } catch (Exception e) { toast("مرورگر پیدا نشد"); }
        });
        uCard.addView(credit);
        uCard.addView(caption("صفحه sabkhone در GitHub در مرورگر باز می‌شود؛ از برنامه "
                + "چیزی فرستاده نمی‌شود."));
        uCard.addView(tv("عکس‌های واقعی با مجوز آزاد (Pexels): Alin Serban، "
                + "MART PRODUCTION، Kamil Szerlag، Lukas Blazek، Frans van Heerden، "
                + "Annushka Ahuja، Dario Fernandez Ruz و Maël BALLAND", 11, MUTED, false));
        updateBody.addView(uCard);

        // --- diagnostics: why counting works / does not (v0.1.22) ---
        LinearLayout dCard = card();
        dCard.addView(tv("🩺 گزارش آزمایش", 18, TEAL_DARK, true));
        dCard.addView(tv("اگر قدم‌شمار گاهی نمی‌شمارد، این گزارش نشان می‌دهد"
                + " چرا: سنسور گوشی، وضعیت شمارش، اجازه‌ها و رویدادهای اخیر"
                + " (شروع و توقف شمارش و علتشان).", 13, MUTED, false));
        dCard.addView(tv(diagStatus(), 13, TEAL_DARK, false));
        Button diagRefresh = bigButton("🔄 تازه کردن وضعیت", TEAL);
        diagRefresh.setOnClickListener(v -> {
            rerenderPreservingScroll();
            toast("وضعیت تازه شد ✅");
        });
        dCard.addView(diagRefresh);
        Button diagCopy = bigButton("📋 کپی گزارش", TEAL_DARK);
        diagCopy.setOnClickListener(v -> {
            try {
                android.content.ClipboardManager cm =
                        (android.content.ClipboardManager)
                                getSystemService(CLIPBOARD_SERVICE);
                cm.setPrimaryClip(android.content.ClipData.newPlainText(
                        "گزارش آزمایش قدم‌شمار", diagReport()));
                toast("گزارش کپی شد ✅ حالا هرجا خواستی بچسبانش");
            } catch (Exception e) {
                toast("کپی گزارش انجام نشد؛ دکمه فرستادن را بزن");
            }
        });
        dCard.addView(diagCopy);
        Button diagShare = bigButton("📤 فرستادن گزارش", CORAL);
        diagShare.setOnClickListener(v -> {
            try {
                Intent i = new Intent(Intent.ACTION_SEND);
                i.setType("text/plain");
                i.putExtra(Intent.EXTRA_SUBJECT, "گزارش آزمایش قدم‌شمار");
                i.putExtra(Intent.EXTRA_TEXT, diagReport());
                startActivity(Intent.createChooser(i, "فرستادن گزارش آزمایش"));
            } catch (Exception e) {
                toast("برنامه‌ای برای فرستادن پیدا نشد؛ دکمه کپی را بزن");
            }
        });
        dCard.addView(diagShare);
        Button diagBug = bigButton("🐞 گزارش خطا (فایل رمزگذاری‌شده)", CORAL);
        diagBug.setOnClickListener(v -> sendBugReport());
        dCard.addView(diagBug);
        dCard.addView(caption(BugReport.captionFa()));
        dCard.addView(tv("🔒 اگر گوشی‌ات برنامه را می‌خواباند", 15,
                TEAL_DARK, true));
        dCard.addView(tv(Diagnostics.keepAliveGuidanceFa(), 13, MUTED,
                false));
        Button batterySettings = bigButton("🔋 تنظیم باتری برنامه", TEAL);
        batterySettings.setOnClickListener(v -> {
            try {
                startActivity(new Intent(
                        Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                        Uri.parse("package:" + getPackageName())));
            } catch (Exception e) {
                try {
                    startActivity(new Intent(
                            Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
                } catch (Exception e2) {
                    toast("صفحه تنظیمات باتری باز نشد؛ از تنظیمات گوشی، باتری، "
                            + "قدم‌شمار را روی «بدون محدودیت» بگذار");
                }
            }
        });
        dCard.addView(batterySettings);
        dCard.addView(caption("این گزارش فقط روی گوشی توست و تا خودت نفرستی"
                + " جایی نمی‌رود؛ مشخصات بدنی، مسیر و حساب گوگل داخلش نیست،"
                + " فقط وضعیت شمارش و رویدادهای اخیرش است."));
        diagBody.addView(dCard);
    }

    private String diagStatus() {
        return Diagnostics.statusFa(this, StepService.running,
                StepService.manualPause(this),
                getSharedPreferences("pedometer", MODE_PRIVATE)
                        .getBoolean(StepService.PREF_PAUSED_BY_SAVER, false),
                StepService.todayStepsAuthoritative(this),
                StepService.powerSaveOn(this));
    }

    private String diagReport() {
        return Diagnostics.buildReport(this, StepService.running,
                StepService.manualPause(this),
                getSharedPreferences("pedometer", MODE_PRIVATE)
                        .getBoolean(StepService.PREF_PAUSED_BY_SAVER, false),
                StepService.todayStepsAuthoritative(this),
                StepService.powerSaveOn(this));
    }

    @Override protected void onActivityResult(int req, int result, Intent data) {
        super.onActivityResult(req, result, data);
        if (req == REQ_PHOTO_GALLERY || req == REQ_PHOTO_CAMERA) {
            handleSharePhotoResult(req, result, data);
            return;
        }
        if (result != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        if (req == REQ_EXPORT) {
            new Thread(() -> {
                try (OutputStream os = getContentResolver().openOutputStream(uri)) {
                    os.write(Backup.exportJson(profile, db.allDays())
                            .getBytes(StandardCharsets.UTF_8));
                    ui.post(() -> toast("فایل پشتیبان ساخته شد ✅"));
                } catch (Exception e) {
                    ui.post(() -> toast("ساخت پشتیبان ناموفق بود"));
                }
            }).start();
        } else if (req == REQ_CSV) {
            new Thread(() -> {
                try (OutputStream os = getContentResolver().openOutputStream(uri)) {
                    os.write(Features.toCsv(db.allDays(), profile)
                            .getBytes(StandardCharsets.UTF_8));
                    ui.post(() -> toast("فایل CSV ساخته شد ✅"));
                } catch (Exception e) {
                    ui.post(() -> toast("ساخت CSV ناموفق بود"));
                }
            }).start();
        } else if (req == REQ_IMPORT) {
            new Thread(() -> {
                try (InputStream is = getContentResolver().openInputStream(uri);
                     BufferedReader r = new BufferedReader(
                             new InputStreamReader(is, StandardCharsets.UTF_8))) {
                    StringBuilder sb = new StringBuilder();
                    String line;
                    while ((line = r.readLine()) != null) sb.append(line);
                    Backup.Data d = Backup.importJson(sb.toString());
                    db.replaceAll(d.profile, d.days);
                    profile = d.profile;
                    ui.post(() -> { toast("پشتیبان بازگردانده شد ✅"); buildShell(); });
                } catch (Exception e) {
                    ui.post(() -> toast("این فایل پشتیبان معتبر نیست"));
                }
            }).start();
        }
    }

    private void handleOAuthRedirect(Intent intent) {
        if (intent == null || intent.getData() == null) return;
        Uri data = intent.getData();
        if (!"ir.sabkhone.pedometer".equals(data.getScheme())) return;
        String error = data.getQueryParameter("error");
        if (error != null) {
            toast(GoogleAuth.oauthErrorFa(error));
            return;
        }
        String code = data.getQueryParameter("code");
        if (code == null) return;
        toast("در حال کامل کردن ورود گوگل…");
        final Profile snapshot = profile == null ? Profile.defaults() : profile;
        new Thread(() -> {
            try {
                String token = GoogleAuth.exchangeCode(this, code);
                String[] info = GoogleAuth.fetchAndStoreAccount(this, token);
                GoogleAuth.downloadProfilePhoto(info[2],
                        GoogleAuth.profilePhotoFile(this));
                boolean backedUp = true;
                try {
                    GoogleAuth.uploadBackup(token,
                            Backup.exportJson(snapshot, db.allDays()));
                } catch (Exception e) { backedUp = false; }
                final boolean ok = backedUp;
                final String who = info[0].isEmpty() ? info[1] : info[0];
                ui.post(() -> {
                    toast(ok ? "ورود گوگل انجام شد ✅"
                                    + (who.isEmpty() ? "" : " " + who)
                                    + " و پشتیبان در درایو ذخیره شد"
                            : "ورود گوگل انجام شد ✅ ولی پشتیبان درایو ذخیره نشد؛ "
                                    + "از تنظیمات دوباره بزن");
                    tab = 0;
                    buildShell();
                });
            } catch (Exception e) {
                ui.post(() -> toast(GoogleAuth.failureFa(e)));
            }
        }).start();
    }

    // ---------- update ----------
    /** «تغییرات نسخه‌ها»: fetch releases from GitHub, cache on-device,
     *  show clean version/date/notes; offline falls back to the cache. */
    private void showChangelog(boolean onlyLatest) {
        SharedPreferences prefs = getSharedPreferences("pedometer", MODE_PRIVATE);
        String cached = prefs.getString("changelog_cache", null);
        boolean hasCache = cached != null && !cached.isEmpty();
        // One dialog per invocation, never a stack: cached copy first,
        // fresh copy replaces it (dismissing the old) instead of opening
        // a second dialog underneath/over it. Post-update what's-new
        // waits for fresh data unless the cache already holds the
        // installed version, so the previous version's notes are never
        // shown under the new one.
        final AlertDialog[] shown = new AlertDialog[1];
        if (hasCache && (!onlyLatest || Changelog.hasVersion(
                Changelog.parseReleases(cached), UpdateChecker.CURRENT_VERSION)))
            shown[0] = presentChangelog(cached, true, onlyLatest);
        else if (!onlyLatest)
            toast("در حال گرفتن تغییرات نسخه‌ها…");
        new Thread(() -> {
            try {
                HttpURLConnection c = (HttpURLConnection) new URL(Changelog.releasesUrl(
                        UpdateChecker.GITHUB_OWNER, UpdateChecker.GITHUB_REPO)).openConnection();
                c.setRequestProperty("User-Agent", "pedometer-android");
                c.setRequestProperty("Accept", "application/vnd.github+json");
                c.setConnectTimeout(8000); c.setReadTimeout(8000);
                if (c.getResponseCode() != 200) throw new Exception("HTTP " + c.getResponseCode());
                BufferedReader r = new BufferedReader(new InputStreamReader(
                        c.getInputStream(), StandardCharsets.UTF_8));
                StringBuilder sb = new StringBuilder();
                String line;
                while ((line = r.readLine()) != null) sb.append(line);
                String json = sb.toString();
                if (Changelog.parseReleases(json).isEmpty()) throw new Exception("empty");
                prefs.edit().putString("changelog_cache", json).apply();
                if (cached == null || !cached.equals(json))
                    ui.post(() -> {
                        if (shown[0] != null && shown[0].isShowing())
                            shown[0].dismiss();
                        shown[0] = presentChangelog(json, false, onlyLatest);
                    });
            } catch (Exception e) {
                ui.post(() -> {
                    if (shown[0] != null) return; // cached copy already up
                    if (hasCache) {
                        // Offline: fall back to the single newest cached
                        // entry for what's-new, full list in settings.
                        shown[0] = presentChangelog(cached, true, onlyLatest);
                    } else if (!onlyLatest) {
                        toast("تغییرات نسخه‌ها گرفته نشد؛ اینترنت را بررسی کن و دوباره بزن");
                    }
                });
            }
        }).start();
    }

    private AlertDialog presentChangelog(String json, boolean fromCache,
                                         boolean onlyLatest) {
        java.util.List<Changelog.Entry> entries = Changelog.selectForDisplay(
                Changelog.parseReleases(json),
                UpdateChecker.CURRENT_VERSION, onlyLatest);
        if (entries.isEmpty()) {
            if (!onlyLatest) toast("تغییراتی برای نمایش نیست");
            return null;
        }
        ScrollView sv = new ScrollView(this);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(14), dp(20), dp(14));
        if (fromCache && !onlyLatest)
            box.addView(tv("نسخه ذخیره‌شده روی گوشی است؛ اگر اینترنت وصل شود "
                    + "خودش تازه می‌شود.", 11, MUTED, false));
        for (Changelog.Entry e : entries) {
            String head = "🆕 " + e.versionFa()
                    + (e.dateFa().isEmpty() ? "" : "  •  " + e.dateFa());
            TextView h = tv(head, 16, TEAL_DARK, true);
            h.setPadding(0, dp(14), 0, dp(2));
            box.addView(h);
            // v0.1.48: readable changelog notes, not hashed.
            box.addView(tv(e.displayNotes(), 13, TEAL_DARK, false));
        }
        sv.addView(box);
        return new AlertDialog.Builder(this)
                .setTitle(onlyLatest ? "🆕 در این نسخه چه خبر است؟" : "🆕 تغییرات نسخه‌ها")
                .setView(sv)
                .setPositiveButton("باشه", null)
                .show();
    }

    /** After an update installs, show the latest notes once. */
    private void maybeShowWhatsNewOnce() {
        // Decorative: a failure here must never crash entry (v0.1.15 did).
        try {
            SharedPreferences prefs = getSharedPreferences("pedometer", MODE_PRIVATE);
            String seen = prefs.getString("whats_new_seen_version", null);
            boolean show = Changelog.shouldShowWhatsNew(seen,
                    UpdateChecker.CURRENT_VERSION, profileSaved);
            prefs.edit().putString("whats_new_seen_version",
                    UpdateChecker.CURRENT_VERSION).apply();
            if (show) ui.postDelayed(() -> showChangelog(true), 5200);
        } catch (Exception ignored) { /* what's-new is optional */ }
    }

    private void checkUpdateSilently() { checkUpdate(false); }

    private void checkUpdate(boolean manual) {
        new Thread(() -> {
            try {
                HttpURLConnection c = (HttpURLConnection)
                        new URL(UpdateChecker.releasesApiUrl()).openConnection();
                c.setRequestProperty("User-Agent", "pedometer-android");
                c.setRequestProperty("Accept", "application/vnd.github+json");
                c.setConnectTimeout(8000); c.setReadTimeout(8000);
                // Non-200 (rate limit, filtering) is "unreachable",
                // never "you are up to date".
                if (c.getResponseCode() != 200)
                    throw new Exception("HTTP " + c.getResponseCode());
                BufferedReader r = new BufferedReader(new InputStreamReader(
                        c.getInputStream(), StandardCharsets.UTF_8));
                StringBuilder sb = new StringBuilder();
                String line;
                while ((line = r.readLine()) != null) sb.append(line);
                java.util.List<UpdateChecker.Release> fresh =
                        UpdateChecker.parseReleasesJson(sb.toString());
                if (fresh.isEmpty()) throw new Exception("empty");
                // Always the highest version, skipping intermediates;
                // cached changelog data never produces an offer.
                UpdateChecker.Release rel = UpdateChecker.chooseOffer(
                        UpdateChecker.CURRENT_VERSION, fresh, null);
                if (rel != null) {
                    ui.post(() -> new AlertDialog.Builder(this)
                            .setTitle("نسخه جدید: " + Fa.digits(rel.tag))
                            .setMessage(UpdateChecker.offerMessageFa(rel))
                            .setPositiveButton(rel.apkUrl != null
                                            ? "دانلود و نصب"
                                            : "باز کردن صفحه تازه‌ترین نسخه",
                                    (d, w) -> {
                                        if (rel.apkUrl != null)
                                            downloadAndInstall(rel.apkUrl);
                                        else openManualLatest();
                                    })
                            .setNegativeButton("بعداً", null)
                            .show());
                } else if (manual) {
                    ui.post(() -> toast("نسخه‌ات به‌روز است ✅"));
                }
            } catch (Exception e) {
                if (manual) ui.post(() -> new AlertDialog.Builder(this)
                        .setTitle("به‌روزرسانی بررسی نشد")
                        .setMessage(UpdateChecker.unreachableFa()
                                + "\n" + UpdateChecker.manualLatestUrl())
                        .setPositiveButton("باز کردن صفحه تازه‌ترین نسخه",
                                (d, w) -> openManualLatest())
                        .setNegativeButton("باشه", null)
                        .show());
            }
        }).start();
    }

    private void openManualLatest() {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW,
                    Uri.parse(UpdateChecker.manualLatestUrl())));
        } catch (Exception e) {
            toast("مرورگر باز نشد؛ این نشانی را دستی باز کن: "
                    + UpdateChecker.manualLatestUrl());
        }
    }

    private void downloadAndInstall(String url) {
        toast("در حال دانلود…");
        new Thread(() -> {
            try {
                File dir = new File(getCacheDir(), "shared"); dir.mkdirs();
                File out = new File(dir, "pedometer-update.apk");
                HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
                c.setRequestProperty("User-Agent", "pedometer-android");
                c.setConnectTimeout(10000); c.setReadTimeout(30000);
                if (c.getResponseCode() != 200) throw new Exception("HTTP " + c.getResponseCode());
                try (InputStream is = c.getInputStream();
                     FileOutputStream os = new FileOutputStream(out)) {
                    byte[] buf = new byte[8192];
                    int n;
                    while ((n = is.read(buf)) > 0) os.write(buf, 0, n);
                }
                if (out.length() < 10000) throw new Exception("download too small");
                ui.post(() -> installApk(out));
            } catch (Exception e) {
                ui.post(() -> toast("دانلود به‌روزرسانی ناموفق بود"));
            }
        }).start();
    }

    private void installApk(File apk) {
        // Android 8+: user must allow this app to install packages once
        if (Build.VERSION.SDK_INT >= 26 && !getPackageManager().canRequestPackageInstalls()) {
            new AlertDialog.Builder(this)
                    .setTitle("اجازه نصب لازم است")
                    .setMessage("نسخه جدید دانلود شد. برای نصبش، یک بار اجازه «نصب برنامه» "
                            + "را به قدم‌شمار بده و بعد دوباره دکمه بررسی به‌روزرسانی را بزن.")
                    .setPositiveButton("رفتن به تنظیمات", (d, w) -> startActivity(
                            new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                    Uri.parse("package:" + getPackageName()))))
                    .setNegativeButton("بعداً", null)
                    .show();
            return;
        }
        Uri uri = SimpleFileProvider.uriFor(apk.getName());
        Intent i = new Intent(Intent.ACTION_VIEW);
        i.setDataAndType(uri, "application/vnd.android.package-archive");
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
        startActivity(i);
    }

    /** Short reassuring explanation under an activatable option: what
     *  happens when tapped, what data is involved. Muted color passes
     *  WCAG AA on card/bg in every theme (contrast audit in tests). */
    private TextView caption(String text) {
        TextView t = tv("ℹ️ " + text, 11, MUTED, false);
        t.setPadding(dp(8), 0, dp(8), dp(10));
        return t;
    }

    /** End labels under a slider. Sliders are forced LTR (minimum thumb
     *  at left, maximum at right — see Features.sliderEndsFa), so this
     *  row is LTR too: low label at the left end, high label at the
     *  right end, matching the thumb. Inheriting the app RTL direction
     *  here swapped the labels (v0.1.44 fix). */
    private LinearLayout sliderEndsRow(String lowLabel, String highLabel) {
        String[] ends = Features.sliderEndsFa(lowLabel, highLabel);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        TextView lo = tv(ends[0], 11, MUTED, false);
        lo.setGravity(Gravity.LEFT);
        TextView hi = tv(ends[1], 11, MUTED, false);
        hi.setGravity(Gravity.RIGHT);
        row.addView(lo, new LinearLayout.LayoutParams(0, -2, 1));
        row.addView(hi, new LinearLayout.LayoutParams(0, -2, 1));
        return row;
    }

    private boolean isBatteryExempt() {
        if (Build.VERSION.SDK_INT < 23) return true;
        PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
        return pm != null && pm.isIgnoringBatteryOptimizations(getPackageName());
    }

    private interface ToggleAction { void run(boolean on); }

    private LinearLayout toggleButton(String label, boolean on, ToggleAction action,
                                      String captionText) {
        Button b = bigButton((on ? "✅ " : "⬜ ") + label, on ? TEAL : ORANGE);
        b.setTextSize(14);
        final boolean[] state = {on};
        b.setOnClickListener(v -> {
            state[0] = !state[0];
            action.run(state[0]);
            toast(label + ": " + (state[0] ? "فعال شد ✅" : "غیرفعال شد"));
            rerenderPreservingScroll(); // new state, same scroll + open section
        });
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.addView(b);
        wrap.addView(caption(captionText));
        return wrap;
    }

    private LinearLayout permRow(String label, String permission, String why,
                                 String captionText) {
        boolean granted = Build.VERSION.SDK_INT < 23
                || checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED;
        Button b = bigButton((granted ? "✅ " : "❌ ") + label + " — " + why,
                granted ? TEAL : CORAL);
        b.setTextSize(13);
        b.setOnClickListener(v -> {
            if (granted) {
                toast("این اجازه فعال است ✅ برای خاموش کردنش تنظیمات گوشی باز شد");
                startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse("package:" + getPackageName())));
            } else {
                requestPermissions(new String[]{permission}, REQ_PERM_ROW);
            }
        });
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.addView(b);
        wrap.addView(caption(captionText));
        return wrap;
    }

    // ---------- ui helpers ----------
    private int dp(int v) { return (int) (v * getResources().getDisplayMetrics().density); }

    private TextView tv(String s, int size, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(color);
        t.setTypeface(bold ? fontBold : font);
        t.setPadding(0, dp(4), 0, dp(4));
        t.setLineSpacing(dp(3), 1.08f);
        return t;
    }

    /** Floral card/button background (v0.1.53): default on, toggle in
     *  theme settings. Pattern alpha is low enough that text/muted
     *  contrast stays WCAG AA in every theme (audited in tests). */
    private boolean floralOn() {
        return getSharedPreferences("pedometer", MODE_PRIVATE)
                .getBoolean(Floral.PREF_KEY, Floral.DEFAULT_ON);
    }

    private Drawable withFloral(Drawable base, float radiusPx, boolean button) {
        if (!floralOn()) return base;
        int season = Floral.resolveSeason(
                getSharedPreferences("pedometer", MODE_PRIVATE)
                        .getString(Floral.PREF_SEASON, "auto"),
                Stats.todayEpochDay());
        int[] colors = Floral.seasonColors(season);
        FloralDrawable floral = button
                ? new FloralDrawable(Color.WHITE, Color.WHITE,
                        Floral.BUTTON_ALPHA, radiusPx, true, season)
                : new FloralDrawable(colors[0], colors[1],
                        Floral.CARD_ALPHA, radiusPx, false, season);
        return new LayerDrawable(new Drawable[]{base, floral});
    }

    private LinearLayout card() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(dp(20), dp(18), dp(20), dp(18));
        GradientDrawable bg = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{CARD, theme.dark ? CARD : lighten(CARD)});
        bg.setCornerRadius(dp(28));
        bg.setStroke(dp(1), PINK_SOFT);
        c.setBackground(withFloral(bg, dp(28), false));
        c.setElevation(dp(4));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(0, dp(7), 0, dp(7));
        c.setLayoutParams(lp);
        return c;
    }

    /** Shrink text to fit its box instead of spilling (API 26+; older
     *  phones keep the base size, already chosen to fit). */
    private float fontScale() {
        return getResources().getConfiguration().fontScale;
    }

    /** Two buttons side by side, stacked vertically at large system font
     *  so neither label truncates (v0.1.17). */
    /** Two buttons, EXACTLY the same size (v0.1.30, owner request for
     *  GPX/delete): equal weight side by side, or equal full-width
     *  stacked at large font scale; fixed equal height and single-line
     *  auto-fit text so a longer label can never grow one button. */
    private LinearLayout pairRow(Button a, Button b) {
        LinearLayout row = new LinearLayout(this);
        boolean stack = Features.stackButtons(fontScale());
        row.setOrientation(stack ? LinearLayout.VERTICAL
                : LinearLayout.HORIZONTAL);
        for (Button btn : new Button[]{a, b}) {
            btn.setSingleLine(true);
            btn.setEllipsize(android.text.TextUtils.TruncateAt.END);
            btn.setMinHeight(dp(60));
            autoFit(btn, 10, 16);
        }
        LinearLayout.LayoutParams pa = stack
                ? new LinearLayout.LayoutParams(-1, dp(60))
                : new LinearLayout.LayoutParams(0, dp(60), 1);
        LinearLayout.LayoutParams pb = stack
                ? new LinearLayout.LayoutParams(-1, dp(60))
                : new LinearLayout.LayoutParams(0, dp(60), 1);
        pa.setMargins(dp(4), dp(4), dp(4), dp(4));
        pb.setMargins(dp(4), dp(4), dp(4), dp(4));
        row.addView(a, pa);
        row.addView(b, pb);
        return row;
    }

    private void autoFit(TextView v, int minSp, int maxSp) {
        if (Build.VERSION.SDK_INT >= 26)
            v.setAutoSizeTextTypeUniformWithConfiguration(
                    Features.autoFitMinSp(minSp, fontScale()), maxSp, 1,
                    android.util.TypedValue.COMPLEX_UNIT_SP);
    }

    private LinearLayout statCard(String label, String value) {
        return statCard(label, value, CARD);
    }

    private LinearLayout statCard(String label, String value, int tint) {
        LinearLayout c = card();
        // tight padding: card()'s 20dp sides starved 3-column stat boxes
        // and big values spilled out (Pouria's Jupiter, v0.1.13)
        c.setPadding(dp(6), dp(12), dp(6), dp(12));
        GradientDrawable tintBg = new GradientDrawable();
        tintBg.setCornerRadius(dp(16));
        tintBg.setColor(tint);
        c.setBackground(withFloral(tintBg, dp(16), false));
        c.setGravity(Gravity.CENTER_HORIZONTAL);
        TextView v = tv(value, 19, TEAL_DARK, true);
        v.setGravity(Gravity.CENTER);
        v.setSingleLine(true);
        v.setEllipsize(TextUtils.TruncateAt.END);
        v.setIncludeFontPadding(false);
        autoFit(v, 10, 19);
        TextView l = tv(label, 11, MUTED, false);
        l.setGravity(Gravity.CENTER);
        l.setSingleLine(false); // label wraps to 2 lines, never «…» (v0.1.17)
        l.setMaxLines(2);
        l.setIncludeFontPadding(false);
        autoFit(l, 9, 11);
        c.addView(v); c.addView(l);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
        lp.setMargins(dp(4), dp(6), dp(4), dp(6));
        c.setLayoutParams(lp);
        return c;
    }

    /** Readable text color on a filled color: white, or dark when the
     *  fill is too light for white (night theme secondary/accent). */
    private static int onColor(int fill) {
        return Themes.contrastRatio(Color.WHITE, fill) >= 3.0
                ? Color.WHITE : Color.parseColor("#1A1A2E");
    }

    /** Modern rounded-rectangle button background (v0.1.14, was oval pill):
     *  soft gradient, light rim, darker pressed. */
    private StateListDrawable pillBg(int color) {
        GradientDrawable normal = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{soften(color), color, darken(color)});
        normal.setCornerRadius(dp(16));
        normal.setStroke(dp(1), soften(color));
        GradientDrawable pressed = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{darken(color), darken(darken(color))});
        pressed.setCornerRadius(dp(16));
        pressed.setStroke(dp(1), darken(color));
        GradientDrawable disabled = new GradientDrawable();
        disabled.setCornerRadius(dp(16));
        disabled.setColor(MUTED);
        StateListDrawable states = new StateListDrawable();
        states.addState(new int[]{-android.R.attr.state_enabled}, disabled);
        states.addState(new int[]{android.R.attr.state_pressed},
                withFloral(pressed, dp(16), true));
        states.addState(new int[]{}, withFloral(normal, dp(16), true));
        return states;
    }

    private Button bigButton(String label, int color) {
        Button b = new Button(this);
        b.setText(label);
        b.setTypeface(fontBold);
        b.setTextSize(16);
        b.setAllCaps(false);
        b.setTextColor(onColor(color));
        b.setBackground(pillBg(color));
        b.setElevation(dp(4));
        b.setStateListAnimator(null);
        b.setLetterSpacing(0.01f);
        b.setGravity(Gravity.CENTER);
        b.setSingleLine(false); // wraps at large system font, no truncation
        b.setMaxLines(3);
        b.setMinHeight(dp(56));
        b.setPadding(dp(14), dp(12), dp(14), dp(12));
        autoFit(b, 12, 16);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(0, dp(8), 0, dp(8));
        b.setLayoutParams(lp);
        return b;
    }

    /** Equal round icon button (water +/-): fixed 60dp circle. */
    private Button roundButton(String icon, int color) {
        Button b = new Button(this);
        b.setText(icon);
        b.setTypeface(fontBold);
        b.setTextSize(22);
        b.setAllCaps(false);
        b.setTextColor(onColor(color));
        b.setGravity(Gravity.CENTER);
        b.setPadding(0, 0, 0, 0);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        GradientDrawable normal = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{soften(color), color, darken(color)});
        normal.setShape(GradientDrawable.OVAL);
        normal.setStroke(dp(1), soften(color));
        GradientDrawable pressed = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{darken(color), darken(darken(color))});
        pressed.setShape(GradientDrawable.OVAL);
        StateListDrawable states = new StateListDrawable();
        states.addState(new int[]{android.R.attr.state_pressed}, pressed);
        states.addState(new int[]{}, normal);
        b.setBackground(states);
        b.setElevation(dp(4));
        b.setStateListAnimator(null);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(60), dp(60));
        lp.setMargins(dp(6), dp(8), dp(6), dp(8));
        b.setLayoutParams(lp);
        return b;
    }

    /** 14% toward white: gradient top that keeps white text readable. */
    private static int soften(int color) {
        return Color.rgb(
                Color.red(color) + (255 - Color.red(color)) * 14 / 100,
                Color.green(color) + (255 - Color.green(color)) * 14 / 100,
                Color.blue(color) + (255 - Color.blue(color)) * 14 / 100);
    }

    private static int darken(int color) {
        return Color.rgb((int) (Color.red(color) * 0.82f),
                (int) (Color.green(color) * 0.82f), (int) (Color.blue(color) * 0.82f));
    }

    private static int lighten(int color) {
        int r = Math.min(255, (int) (Color.red(color) * 1.18f) + 18);
        int g = Math.min(255, (int) (Color.green(color) * 1.18f) + 18);
        int b = Math.min(255, (int) (Color.blue(color) * 1.18f) + 18);
        return Color.rgb(r, g, b);
    }

    private EditText input(String hint, String value) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setText(value);
        e.setTypeface(font);
        e.setInputType(android.text.InputType.TYPE_CLASS_NUMBER
                | android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL);
        e.setSingleLine(false); // long Persian hints wrap instead of clipping
        e.setMaxLines(2);
        e.setPadding(dp(12), dp(10), dp(12), dp(10));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(18));
        bg.setColor(BG);
        bg.setStroke(dp(1), PINK_SOFT);
        e.setBackground(bg);
        e.setTextColor(TEAL_DARK);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(0, dp(6), 0, dp(6));
        e.setLayoutParams(lp);
        return e;
    }

    private void showInfo(String title, String msg) {
        new AlertDialog.Builder(this).setTitle(title).setMessage(msg)
                .setPositiveButton("باشه", null).show();
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }
}
