package ir.sabkhone.pedometer;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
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
    private static final int REQ_EXPORT = 11, REQ_IMPORT = 12, REQ_PERM = 13;
    private Typeface font, fontBold;
    private Db db;
    private Profile profile;
    private LinearLayout content;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private Runnable ticker;
    private int tab = 0; // 0 home, 1 reports, 2 profile, 3 settings
    private int reportMode = 0; // 0 daily(7d), 1 weekly summary, 2 monthly

    // cute pastel palette («عروسک» look)
    private static final int TEAL = Color.parseColor("#2FBFA5");       // mint
    private static final int TEAL_DARK = Color.parseColor("#4A2C3A");  // plum text
    private static final int ORANGE = Color.parseColor("#FF9E57");     // peach
    private static final int CORAL = Color.parseColor("#FF7A93");
    private static final int BG = Color.parseColor("#FFF7F0");         // cream
    private static final int CARD = Color.WHITE;
    private static final int MUTED = Color.parseColor("#9A7B8C");
    private static final int PINK_SOFT = Color.parseColor("#FFE3E8");
    private static final int MINT_SOFT = Color.parseColor("#DFF6F0");

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        db = Db.get(this);
        profile = db.loadProfile();
        try {
            font = Typeface.createFromAsset(getAssets(), "fonts/Vazirmatn-Regular.ttf");
            fontBold = Typeface.createFromAsset(getAssets(), "fonts/Vazirmatn-Bold.ttf");
        } catch (Exception e) { font = Typeface.DEFAULT; fontBold = Typeface.DEFAULT_BOLD; }
        handleOAuthRedirect(getIntent());
        buildShell();
        if (profile == null) { profile = Profile.defaults(); tab = 2; showTab(); }
        checkUpdateSilently();
        showSplash();
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        handleOAuthRedirect(intent);
    }

    @Override protected void onResume() {
        super.onResume();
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


    // ---------- splash: athlete illustration + motivational quote ----------
    private void showSplash() {
        SharedPreferences prefs = getSharedPreferences("pedometer", MODE_PRIVATE);
        long launches = prefs.getLong("launch_count", 0) + 1;
        prefs.edit().putLong("launch_count", launches).apply();
        String cachedText = prefs.getString("quote_text", "");
        Quotes.Quote cached = cachedText.isEmpty() ? null
                : new Quotes.Quote(cachedText, prefs.getString("quote_author", ""));
        long epochDay = System.currentTimeMillis() / 86400000L;
        Quotes.Quote quote = Quotes.choose(cached, launches, epochDay);

        FrameLayout overlay = new FrameLayout(this);
        overlay.addView(new SplashArtView(this),
                new FrameLayout.LayoutParams(-1, -1));
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        box.setPadding(dp(28), dp(40), dp(28), dp(24));
        TextView title = tv("قدم‌شمار 👣", 30, TEAL_DARK, true);
        title.setGravity(Gravity.CENTER);
        box.addView(title);
        LinearLayout cardBox = new LinearLayout(this);
        cardBox.setOrientation(LinearLayout.VERTICAL);
        cardBox.setPadding(dp(20), dp(16), dp(20), dp(16));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.argb(225, 255, 255, 255));
        bg.setCornerRadius(dp(24));
        cardBox.setBackground(bg);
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
        TextView hint = tv("برای ورود، روی صفحه بزن", 13, MUTED, false);
        hint.setGravity(Gravity.CENTER);
        box.addView(hint);
        overlay.addView(box, new FrameLayout.LayoutParams(-1, -2, Gravity.TOP));
        addContentView(overlay, new FrameLayout.LayoutParams(-1, -1));

        Runnable dismiss = () -> {
            if (overlay.getParent() != null)
                ((android.view.ViewGroup) overlay.getParent()).removeView(overlay);
        };
        overlay.setOnClickListener(v -> { ui.removeCallbacks(dismiss); dismiss.run(); });
        ui.postDelayed(dismiss, 2200);
        fetchQuoteForNextLaunch(prefs);
    }

    /** Background fetch from ZenQuotes (free, no key); cached for a later launch. */
    private void fetchQuoteForNextLaunch(SharedPreferences prefs) {
        new Thread(() -> {
            try {
                HttpURLConnection c = (HttpURLConnection) new URL(Quotes.API_URL).openConnection();
                c.setConnectTimeout(4000);
                c.setReadTimeout(4000);
                c.setRequestProperty("User-Agent", "pedometer-android");
                if (c.getResponseCode() != 200) return;
                StringBuilder sb = new StringBuilder();
                try (BufferedReader r = new BufferedReader(
                        new InputStreamReader(c.getInputStream(), StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = r.readLine()) != null) sb.append(line);
                }
                Quotes.Quote q = Quotes.parseZenQuotes(sb.toString());
                if (q != null && !q.text.isEmpty())
                    prefs.edit().putString("quote_text", q.text)
                            .putString("quote_author", q.author).apply();
            } catch (Exception ignored) { /* offline: Persian fallback covers it */ }
        }).start();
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
        header.setPadding(dp(16), dp(10), dp(20), dp(10));
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{CORAL, ORANGE});
        float hr = dp(28);
        g.setCornerRadii(new float[]{0, 0, 0, 0, hr, hr, hr, hr});
        header.setBackground(g);
        MascotView mascot = new MascotView(this);
        mascot.mood = 1;
        header.addView(mascot, new LinearLayout.LayoutParams(dp(76), dp(76)));
        LinearLayout headerText = new LinearLayout(this);
        headerText.setOrientation(LinearLayout.VERTICAL);
        headerText.setPadding(dp(6), 0, 0, 0);
        headerText.addView(tv("👟 قدم‌شمار", 26, Color.WHITE, true));
        headerText.addView(tv("قدم‌هایت را بشمار، کالری بسوزان 🌸", 13,
                Color.parseColor("#FFF1E6"), false));
        header.addView(headerText);
        root.addView(header);

        ScrollView scroll = new ScrollView(this);
        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(16), dp(16), dp(16), dp(16));
        scroll.addView(content);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));

        LinearLayout nav = new LinearLayout(this);
        nav.setOrientation(LinearLayout.HORIZONTAL);
        nav.setBackgroundColor(Color.parseColor("#FFFDFB"));
        nav.setPadding(dp(8), dp(6), dp(8), dp(6));
        String[] labels = {"🏠 خانه", "📊 گزارش", "👤 پروفایل", "⚙️ تنظیمات"};
        for (int i = 0; i < labels.length; i++) {
            final int idx = i;
            Button b = new Button(this);
            b.setText(labels[i]);
            b.setTypeface(font);
            b.setTextSize(13);
            b.setAllCaps(false);
            if (i == tab) {
                GradientDrawable pill = new GradientDrawable();
                pill.setCornerRadius(dp(20));
                pill.setColor(PINK_SOFT);
                b.setBackground(pill);
            } else b.setBackgroundColor(Color.TRANSPARENT);
            b.setTextColor(i == tab ? CORAL : MUTED);
            b.setOnClickListener(v -> { tab = idx; buildShell(); });
            nav.addView(b, new LinearLayout.LayoutParams(0, -2, 1));
        }
        root.addView(nav);
        setContentView(root);
        showTab();
    }

    private void showTab() {
        content.removeAllViews();
        if (tab == 0) showHome();
        else if (tab == 1) showReports();
        else if (tab == 2) showProfile();
        else showSettings();
    }

    // ---------- home ----------
    private void showHome() {
        long today = Stats.todayEpochDay();
        long steps = db.stepsOn(today);

        LinearLayout card = card();
        MascotView mascot = new MascotView(this);
        mascot.mood = steps >= 10000 ? 2 : (steps > 0 ? 1 : 0);
        LinearLayout.LayoutParams mp = new LinearLayout.LayoutParams(dp(120), dp(120));
        mp.gravity = Gravity.CENTER_HORIZONTAL;
        card.addView(mascot, mp);
        TextView cheer = tv(steps >= 10000 ? "آفرین! امروز به هدف رسیدی 🎉"
                : steps >= 5000 ? "نصف راه را رفتی، ادامه بده 💪"
                : steps > 0 ? "شروع خوبی است، قدم‌قدم جلو برو 🌸"
                : "هنوز قدمی ثبت نشده؛ شروع شمارش را بزن 👟", 15, TEAL_DARK, true);
        cheer.setGravity(Gravity.CENTER);
        card.addView(cheer);
        RingView ring = new RingView(this);
        ring.font = fontBold;
        ring.steps = steps;
        LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(-2, -2);
        rp.gravity = Gravity.CENTER_HORIZONTAL;
        card.addView(ring, rp);
        content.addView(card);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.addView(statCard("🔥 کالری سوخته", Fa.num(profile.calories(steps), 0) + " کالری",
                        Color.parseColor("#FFF0E2")),
                new LinearLayout.LayoutParams(0, -2, 1));
        row.addView(statCard("📏 مسافت", Fa.num(profile.distanceKm(steps), 2) + " کیلومتر",
                        MINT_SOFT),
                new LinearLayout.LayoutParams(0, -2, 1));
        content.addView(row);

        boolean sensor = StepService.hasStepSensor(this);
        LinearLayout modeCard = card();
        int sens = StepService.savedSensitivity(this);
        modeCard.addView(tv(sensor
                ? "حالت شمارش: سنسور قدم‌شمار گوشی ✅"
                : "حالت شمارش: شتاب‌سنج (این گوشی سنسور قدم‌شمار ندارد؛ دقت تقریبی است)"
                        + "\nحساسیت تشخیص قدم: " + StepDetector.labelFa(sens)
                        + " (" + Fa.num(sens) + " از " + Fa.num(10) + ") — از تنظیمات قابل تغییر است",
                13, TEAL_DARK, false));
        content.addView(modeCard);

        Button toggle = bigButton(StepService.running ? "⏸ توقف شمارش" : "▶ شروع شمارش",
                StepService.running ? ORANGE : CORAL);
        toggle.setOnClickListener(v -> {
            if (StepService.running) {
                startService(new Intent(this, StepService.class).setAction(StepService.ACTION_PAUSE));
                ui.postDelayed(this::showTab, 400);
            } else {
                requestPermissionsThenStart();
            }
        });
        content.addView(toggle);
        content.addView(tv("آمار فقط روی همین گوشی ذخیره می‌شود؛ چیزی آپلود نمی‌شود مگر دکمه پشتیبان را بزنی.",
                12, MUTED, false));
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
        startCounting();
    }

    @Override public void onRequestPermissionsResult(int req, String[] perms, int[] grants) {
        super.onRequestPermissionsResult(req, perms, grants);
        if (req == REQ_PERM) startCounting(); // accel fallback works even if denied
    }

    private void startCounting() {
        Intent i = new Intent(this, StepService.class).setAction(StepService.ACTION_START);
        if (Build.VERSION.SDK_INT >= 26) startForegroundService(i); else startService(i);
        ui.postDelayed(this::showTab, 500);
        toast("شمارش قدم شروع شد 👟");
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
            b.setText(modes[i]); b.setTypeface(font); b.setAllCaps(false); b.setTextSize(13);
            b.setTextColor(i == reportMode ? Color.WHITE : CORAL);
            GradientDrawable bg = new GradientDrawable();
            bg.setCornerRadius(dp(20));
            bg.setColor(i == reportMode ? CORAL : PINK_SOFT);
            b.setBackground(bg);
            b.setOnClickListener(v -> { reportMode = idx; showTab(); });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
            lp.setMargins(dp(4), 0, dp(4), 0);
            seg.addView(b, lp);
        }
        content.addView(seg);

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
        card.addView(chart);
        content.addView(card);

        long totalSteps = Stats.sum(values);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.addView(statCard("👟 قدم", Fa.num(totalSteps)), new LinearLayout.LayoutParams(0, -2, 1));
        row.addView(statCard("🔥 کالری", Fa.num(profile.calories(totalSteps), 0)),
                new LinearLayout.LayoutParams(0, -2, 1));
        row.addView(statCard("📏 کیلومتر", Fa.num(profile.distanceKm(totalSteps), 1)),
                new LinearLayout.LayoutParams(0, -2, 1));
        content.addView(row);
        content.addView(tv(summary, 13, TEAL_DARK, false));
    }

    // ---------- profile ----------
    private void showProfile() {
        LinearLayout card = card();
        card.addView(tv("مشخصات تو", 18, TEAL_DARK, true));
        card.addView(tv("برای محاسبه طول قدم و کالری استفاده می‌شود.", 12, MUTED, false));

        final boolean[] male = {profile.male};
        LinearLayout genderRow = new LinearLayout(this);
        genderRow.setOrientation(LinearLayout.HORIZONTAL);
        Button bMale = segButton("👨 مرد", male[0]);
        Button bFemale = segButton("👩 زن", !male[0]);
        bMale.setOnClickListener(v -> { male[0] = true; refreshSeg(bMale, bFemale, true); });
        bFemale.setOnClickListener(v -> { male[0] = false; refreshSeg(bMale, bFemale, false); });
        genderRow.addView(bMale, new LinearLayout.LayoutParams(0, -2, 1));
        genderRow.addView(bFemale, new LinearLayout.LayoutParams(0, -2, 1));
        card.addView(genderRow);

        EditText height = input("قد (سانتی‌متر)", Fa.num(profile.heightCm, 0));
        EditText weight = input("وزن (کیلوگرم)", Fa.num(profile.weightKg, 0));
        EditText age = input("سن", Fa.num(profile.age));
        card.addView(height); card.addView(weight); card.addView(age);

        Button save = bigButton("💾 ذخیره مشخصات", CORAL);
        save.setOnClickListener(v -> {
            Profile p = new Profile(male[0],
                    Fa.parse(height.getText().toString(), 0),
                    Fa.parse(weight.getText().toString(), 0),
                    (int) Fa.parse(age.getText().toString(), 0));
            if (!p.isValid()) { toast("عددها را درست وارد کن (قد، وزن و سن)"); return; }
            profile = p;
            db.saveProfile(p);
            toast("ذخیره شد ✅ طول قدم تو حدود " + Fa.num(p.strideMeters() * 100, 0) + " سانتی‌متر است");
            tab = 0; buildShell();
        });
        card.addView(save);
        content.addView(card);
        content.addView(tv("کالری تقریبی است: طول قدم از روی قد و جنسیت تخمین زده می‌شود و "
                + "سوخت‌وساز راه رفتن حدود ۱٫۰۴ کالری به ازای هر کیلو وزن در هر کیلومتر حساب می‌شود. "
                + "عدد واقعی به سرعت و زمین بستگی دارد.", 12, MUTED, false));
    }

    private Button segButton(String label, boolean selected) {
        Button b = new Button(this);
        b.setText(label); b.setTypeface(font); b.setAllCaps(false);
        refreshSegStyle(b, selected);
        return b;
    }

    private void refreshSeg(Button male, Button female, boolean maleSelected) {
        refreshSegStyle(male, maleSelected);
        refreshSegStyle(female, !maleSelected);
    }

    private void refreshSegStyle(Button b, boolean selected) {
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(20));
        bg.setColor(selected ? CORAL : PINK_SOFT);
        b.setBackground(bg);
        b.setTextColor(selected ? Color.WHITE : CORAL);
    }

    // ---------- settings: backup, google, update ----------
    private void showSettings() {
        // --- sensitivity (default high, manually adjustable) ---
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
                toast("حساسیت ذخیره شد: "
                        + StepDetector.labelFa(bar.getProgress() + StepDetector.MIN_LEVEL));
            }
        });
        sCard.addView(seek);
        LinearLayout ends = new LinearLayout(this);
        ends.setOrientation(LinearLayout.HORIZONTAL);
        TextView lo = tv("خیلی کم", 11, MUTED, false);
        TextView hi = tv("خیلی زیاد", 11, MUTED, false);
        hi.setGravity(Gravity.END);
        ends.addView(lo, new LinearLayout.LayoutParams(0, -2, 1));
        ends.addView(hi, new LinearLayout.LayoutParams(0, -2, 1));
        sCard.addView(ends);
        sCard.addView(tv("پیش‌فرض «زیاد» است تا قدم‌های آرام هم شمرده شوند. اگر حرکت‌های "
                + "غیرقدم (مثل تکان خوردن گوشی در جیب) هم شمرده شد، حساسیت را کمتر کن؛ "
                + "اگر قدم‌هایت جا می‌افتد، بیشترش کن. تغییر همان لحظه اعمال و ذخیره می‌شود. "
                + "این تنظیم فقط حالت شتاب‌سنج را تغییر می‌دهد.", 12, MUTED, false));
        content.addView(sCard);

        LinearLayout card = card();
        card.addView(tv("پشتیبان‌گیری", 18, TEAL_DARK, true));
        card.addView(tv("آمار روی گوشی ذخیره است. فقط وقتی دکمه پشتیبان را بزنی فایل ساخته می‌شود.",
                12, MUTED, false));

        Button export = bigButton("⬇️ ساخت فایل پشتیبان (JSON)", TEAL);
        export.setOnClickListener(v -> {
            Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
            i.setType("application/json");
            i.putExtra(Intent.EXTRA_TITLE, "pedometer-backup.json");
            startActivityForResult(i, REQ_EXPORT);
        });
        card.addView(export);

        Button importBtn = bigButton("⬆️ بازگردانی از فایل پشتیبان", ORANGE);
        importBtn.setOnClickListener(v -> {
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            i.setType("*/*");
            startActivityForResult(i, REQ_IMPORT);
        });
        card.addView(importBtn);
        content.addView(card);

        LinearLayout gCard = card();
        gCard.addView(tv("گوگل", 18, TEAL_DARK, true));
        gCard.addView(tv(GoogleAuth.explanationFa(), 12, MUTED, false));
        Button signIn = bigButton("🔐 ورود با گوگل", Color.parseColor("#4285F4"));
        signIn.setOnClickListener(v -> {
            if (!GoogleAuth.isConfigured()) showInfo("ورود با گوگل", GoogleAuth.activationStepsFa());
            else GoogleAuth.startSignIn(this);
        });
        gCard.addView(signIn);
        Button driveBackup = bigButton("☁️ پشتیبان در گوگل‌درایو", Color.parseColor("#34A853"));
        driveBackup.setOnClickListener(v -> {
            if (!GoogleAuth.isConfigured()) showInfo("پشتیبان گوگل‌درایو", GoogleAuth.activationStepsFa());
            else toast("اول با گوگل وارد شو");
        });
        gCard.addView(driveBackup);
        if (!GoogleAuth.isConfigured())
            gCard.addView(tv("ورود گوگل هنوز فعال نیست (ثبت برنامه در کنسول گوگل لازم است)؛ "
                    + "برنامه بدون آن کامل کار می‌کند.", 12, MUTED, false));
        content.addView(gCard);

        LinearLayout uCard = card();
        uCard.addView(tv("به‌روزرسانی", 18, TEAL_DARK, true));
        Button upd = bigButton("🔄 بررسی به‌روزرسانی", TEAL_DARK);
        upd.setOnClickListener(v -> checkUpdate(true));
        uCard.addView(upd);
        uCard.addView(tv("نسخه " + Fa.digits(UpdateChecker.CURRENT_VERSION), 12, MUTED, false));
        Button credit = bigButton("✍️ نوشته‌شده توسط sabkhone", CORAL);
        credit.setOnClickListener(v -> {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW,
                        Uri.parse(UpdateChecker.GITHUB_PROFILE_URL)));
            } catch (Exception e) { toast("مرورگر پیدا نشد"); }
        });
        uCard.addView(credit);
        content.addView(uCard);
    }

    @Override protected void onActivityResult(int req, int result, Intent data) {
        super.onActivityResult(req, result, data);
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
        String code = intent.getData().getQueryParameter("code");
        if (code == null || !GoogleAuth.isConfigured()) return;
        new Thread(() -> {
            try {
                String token = GoogleAuth.exchangeCode(code);
                GoogleAuth.uploadBackup(token, Backup.exportJson(profile, db.allDays()));
                ui.post(() -> toast("ورود گوگل و پشتیبان در درایو انجام شد ✅"));
            } catch (Exception e) {
                ui.post(() -> toast("ورود گوگل ناموفق بود: " + e.getMessage()));
            }
        }).start();
    }

    // ---------- update ----------
    private void checkUpdateSilently() { checkUpdate(false); }

    private void checkUpdate(boolean manual) {
        new Thread(() -> {
            try {
                HttpURLConnection c = (HttpURLConnection)
                        new URL(UpdateChecker.latestReleaseUrl()).openConnection();
                c.setRequestProperty("User-Agent", "pedometer-android");
                c.setConnectTimeout(8000); c.setReadTimeout(8000);
                if (c.getResponseCode() == 404) {
                    if (manual) ui.post(() -> toast("هنوز نسخه‌ای منتشر نشده است"));
                    return;
                }
                BufferedReader r = new BufferedReader(new InputStreamReader(
                        c.getInputStream(), StandardCharsets.UTF_8));
                StringBuilder sb = new StringBuilder();
                String line;
                while ((line = r.readLine()) != null) sb.append(line);
                UpdateChecker.Release rel = UpdateChecker.parseReleaseJson(sb.toString());
                if (rel != null && UpdateChecker.compareVersions(rel.tag, UpdateChecker.CURRENT_VERSION) > 0
                        && rel.apkUrl != null) {
                    ui.post(() -> new AlertDialog.Builder(this)
                            .setTitle("نسخه جدید: " + Fa.digits(rel.tag))
                            .setMessage(rel.notes == null || rel.notes.isEmpty()
                                    ? "نسخه جدید آماده است. دانلود و نصب شود؟" : rel.notes)
                            .setPositiveButton("دانلود و نصب", (d, w) -> downloadAndInstall(rel.apkUrl))
                            .setNegativeButton("بعداً", null)
                            .show());
                } else if (manual) {
                    ui.post(() -> toast("نسخه‌ات به‌روز است ✅"));
                }
            } catch (Exception e) {
                if (manual) ui.post(() -> toast("بررسی به‌روزرسانی ممکن نشد (اینترنت؟)"));
            }
        }).start();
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

    // ---------- ui helpers ----------
    private int dp(int v) { return (int) (v * getResources().getDisplayMetrics().density); }

    private TextView tv(String s, int size, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(color);
        t.setTypeface(bold ? fontBold : font);
        t.setPadding(0, dp(4), 0, dp(4));
        return t;
    }

    private LinearLayout card() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(dp(18), dp(16), dp(18), dp(16));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(26));
        bg.setColor(CARD);
        bg.setStroke(dp(1), PINK_SOFT);
        c.setBackground(bg);
        c.setElevation(dp(3));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(0, dp(6), 0, dp(6));
        c.setLayoutParams(lp);
        return c;
    }

    private LinearLayout statCard(String label, String value) {
        return statCard(label, value, CARD);
    }

    private LinearLayout statCard(String label, String value, int tint) {
        LinearLayout c = card();
        GradientDrawable tintBg = new GradientDrawable();
        tintBg.setCornerRadius(dp(26));
        tintBg.setColor(tint);
        c.setBackground(tintBg);
        c.setGravity(Gravity.CENTER_HORIZONTAL);
        TextView v = tv(value, 20, TEAL_DARK, true);
        v.setGravity(Gravity.CENTER);
        TextView l = tv(label, 12, MUTED, false);
        l.setGravity(Gravity.CENTER);
        c.addView(v); c.addView(l);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
        lp.setMargins(dp(4), dp(6), dp(4), dp(6));
        c.setLayoutParams(lp);
        return c;
    }

    private Button bigButton(String label, int color) {
        Button b = new Button(this);
        b.setText(label);
        b.setTypeface(fontBold);
        b.setTextSize(16);
        b.setAllCaps(false);
        b.setTextColor(Color.WHITE);
        GradientDrawable bg = new GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT, new int[]{color, lighten(color)});
        bg.setCornerRadius(dp(28));
        b.setBackground(bg);
        b.setElevation(dp(3));
        b.setPadding(dp(16), dp(12), dp(16), dp(12));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(0, dp(8), 0, dp(8));
        b.setLayoutParams(lp);
        return b;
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
