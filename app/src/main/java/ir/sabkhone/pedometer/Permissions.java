package ir.sabkhone.pedometer;

/**
 * One-time permission onboarding flow (v0.1.68).
 *
 * Android does not grant runtime permissions at install time, so the
 * first launch (and, once, an update where a key permission is still
 * missing) shows one plain-Persian screen: what each permission is
 * for, one «تأیید همه اجازه‌ها» button that walks the system dialogs
 * in sequence, live checkmarks, and an honest skip. Pure logic here
 * so the flow is unit-tested; MainActivity only renders and requests.
 */
public final class Permissions {
    private Permissions() {}

    /** Prefs flag: onboarding finished or skipped — never nag again. */
    public static final String PREF_DONE = "perm_onboarding_done";

    /** Steps in the order the system dialogs are walked. */
    public enum Step { ACTIVITY, NOTIFICATIONS, LOCATION, BACKGROUND_LOCATION, BATTERY, BLUETOOTH, INSTALL }

    /** Snapshot of what the phone currently allows. */
    public static final class State {
        public final boolean activity, notifications, location,
                backgroundLocation, battery, bluetooth, install;
        public State(boolean activity, boolean notifications,
                     boolean location, boolean backgroundLocation,
                     boolean battery) {
            this(activity, notifications, location, backgroundLocation,
                    battery, true, true);
        }
        public State(boolean activity, boolean notifications,
                     boolean location, boolean backgroundLocation,
                     boolean battery, boolean bluetooth, boolean install) {
            this.activity = activity;
            this.notifications = notifications;
            this.location = location;
            this.backgroundLocation = backgroundLocation;
            this.battery = battery;
            this.bluetooth = bluetooth;
            this.install = install;
        }
        public boolean granted(Step s) {
            switch (s) {
                case ACTIVITY: return activity;
                case NOTIFICATIONS: return notifications;
                case LOCATION: return location;
                case BACKGROUND_LOCATION: return backgroundLocation;
                case BLUETOOTH: return bluetooth;
                case INSTALL: return install;
                default: return battery;
            }
        }
    }

    /** Which steps exist on this Android version at all. Activity
     *  recognition is a runtime permission from Android 10, background
     *  location likewise; notifications from Android 13. Below those
     *  the permission is implicitly granted, so no step is shown. */
    public static boolean stepApplies(Step s, int sdk) {
        switch (s) {
            case ACTIVITY: return sdk >= 29;
            case NOTIFICATIONS: return sdk >= 33;
            case BACKGROUND_LOCATION: return sdk >= 29;
            case BLUETOOTH: return sdk >= 31;
            case INSTALL: return sdk >= 26;
            default: return true; // LOCATION, BATTERY
        }
    }

    /** Key permissions: without these the core app is hobbled. Battery
     *  exemption and background location are guidance steps, not key —
     *  their absence alone never reopens the onboarding. */
    public static boolean isKey(Step s) {
        return s == Step.ACTIVITY || s == Step.NOTIFICATIONS
                || s == Step.LOCATION;
    }

    public static boolean anyKeyMissing(State st, int sdk) {
        for (Step s : Step.values())
            if (isKey(s) && stepApplies(s, sdk) && !st.granted(s)) return true;
        return false;
    }

    /** Show once: fresh install (key permissions missing) or an update
     *  where a key permission is still missing. Once finished or
     *  skipped, never again; an update with everything granted marks
     *  itself done silently. */
    public static boolean shouldShow(boolean done, State st, int sdk) {
        return !done && anyKeyMissing(st, sdk);
    }

    /** Runtime permissions requested together in the first batch;
     *  Android still shows each dialog in turn. Background location
     *  is deliberately NOT here: Android requires it as a separate
     *  step after foreground location, via system settings. */
    public static java.util.List<String> batchPermissions(State st, int sdk) {
        java.util.List<String> need = new java.util.ArrayList<>();
        if (sdk >= 29 && !st.activity)
            need.add("android.permission.ACTIVITY_RECOGNITION");
        if (sdk >= 33 && !st.notifications)
            need.add("android.permission.POST_NOTIFICATIONS");
        if (!st.location) {
            need.add("android.permission.ACCESS_FINE_LOCATION");
            need.add("android.permission.ACCESS_COARSE_LOCATION");
        }
        if (sdk >= 31 && !st.bluetooth) {
            need.add("android.permission.BLUETOOTH_SCAN");
            need.add("android.permission.BLUETOOTH_CONNECT");
        }
        return need;
    }

    /** Next guidance step after the batch, or null when the flow is
     *  complete. Background location only makes sense once foreground
     *  location is granted; battery guidance is last. */
    public static Step nextGuidanceStep(State st, int sdk) {
        if (sdk >= 29 && st.location && !st.backgroundLocation)
            return Step.BACKGROUND_LOCATION;
        if (!st.battery) return Step.BATTERY;
        if (sdk >= 26 && !st.install) return Step.INSTALL;
        return null;
    }

    /** Guidance chain skipping steps refused in this flow. */
    public static Step nextGuidanceStep(State st, int sdk,
                                        java.util.Set<Step> skipped) {
        Step[] order = {Step.BACKGROUND_LOCATION, Step.BATTERY, Step.INSTALL};
        for (Step step : order) {
            if (skipped != null && skipped.contains(step)) continue;
            if (step == Step.BACKGROUND_LOCATION
                    && sdk >= 29 && st.location && !st.backgroundLocation)
                return step;
            if (step == Step.BATTERY && !st.battery) return step;
            if (step == Step.INSTALL && sdk >= 26 && !st.install)
                return step;
        }
        return null;
    }

    public static String titleFa(Step s) {
        switch (s) {
            case ACTIVITY: return "👟 شمردن قدم‌ها";
            case NOTIFICATIONS: return "🔔 اعلان‌ها";
            case LOCATION: return "📍 ثبت مسیر روی نقشه";
            case BACKGROUND_LOCATION: return "📍 موقعیت «همیشه»";
            case BLUETOOTH: return "⌚ گجت سلامتی (بلوتوث)";
            case INSTALL: return "📦 نصب به‌روزرسانی";
            default: return "🔋 اجرای پس‌زمینه";
        }
    }

    public static String whyFa(Step s) {
        switch (s) {
            case ACTIVITY:
                return "برای شمردن قدم با سنسور گوشی. ندهی هم شمارش با "
                        + "شتاب‌سنج ادامه دارد، شاید کم‌دقت‌تر.";
            case NOTIFICATIONS:
                return "برای اعلان شمارش، رسیدن به هدف و رکورد. ندهی "
                        + "شمارش ادامه دارد ولی اعلان‌ها را نمی‌بینی.";
            case LOCATION:
                return "فقط برای ثبت مسیر روی نقشه؛ با اجازه‌ات خودش "
                        + "روشن می‌شود و از تنظیمات خاموشش می‌کنی. مسیر "
                        + "روی همین گوشی می‌ماند. ندهی فقط مسیر ثبت نمی‌شود.";
            case BACKGROUND_LOCATION:
                return "قدم بعدی و جدا: اگر موقعیت روی «همیشه اجازه بده» "
                        + "باشد، ثبت مسیر با صفحه خاموش در پیاده‌روی طولانی "
                        + "قطع نمی‌شود. گوشی این را در تنظیمات خودش می‌پرسد.";
            case BLUETOOTH:
                return "برای پیدا کردن و وصل شدن به گجت سلامتی نزدیک و "
                        + "خواندن ضربانش. ندهی فقط گجت کار نمی‌کند؛ "
                        + "شمارش قدم ادامه دارد.";
            case INSTALL:
                return "برای نصب نسخه تازه‌ای که خودت دانلودش را تأیید "
                        + "کرده‌ای. ندهی نسخه تازه از داخل برنامه نصب "
                        + "نمی‌شود؛ شمارش ادامه دارد.";
            default:
                return "بعضی گوشی‌ها برای صرفه‌جویی باتری برنامه را در "
                        + "پس‌زمینه می‌بندند و شمارش قطع می‌شود. این اجازه "
                        + "یعنی قدم‌شمار با صفحه خاموش هم بشمارد.";
        }
    }

    /** Short tap-by-tap path shown BEFORE opening system settings
     *  (v0.1.70). Each line is deliberately short so it wraps inside
     *  its frame even at large font — long instruction toasts spilled
     *  out of their box on the owner's phone. The app cannot draw a
     *  blinking outline over the phone's own settings without an
     *  overlay permission (not requested), so the dialog shows a
     *  mock of the target row with the blinking outline instead. */
    public static String[] guideStepsFa(Step s) {
        switch (s) {
            case BACKGROUND_LOCATION:
                return new String[]{
                        "۱. در صفحه‌ای که باز می‌شود",
                        "«مجوزها» را بزن.",
                        "۲. «موقعیت مکانی» را بزن.",
                        "۳. «همیشه اجازه بده» را انتخاب کن.",
                        "۴. با دکمه برگشت به قدم‌شمار برگرد."};
            case INSTALL:
                return new String[]{
                        "۱. در صفحه‌ای که باز می‌شود",
                        "گزینه نصب را روشن کن.",
                        "۲. با دکمه برگشت به قدم‌شمار برگرد."};
            case BATTERY:
                return new String[]{
                        "۱. در پنجره گوشی «اجازه بده» را بزن.",
                        "۲. اگر فهرست باتری باز شد،",
                        "«قدم‌شمار» را پیدا کن و رویش بزن.",
                        "۳. حالت «بدون محدودیت» را انتخاب کن.",
                        "۴. با دکمه برگشت به قدم‌شمار برگرد."};
            default:
                return new String[]{
                        "۱. در صفحه‌ای که باز می‌شود",
                        "اجازه را روشن کن.",
                        "۲. با دکمه برگشت به قدم‌شمار برگرد."};
        }
    }

    /** Mock rows of the system screen, target row last-marked by
     *  guideTargetIndexFa — rendered with a blinking outline. */
    public static String[] guideMockRowsFa(Step s) {
        switch (s) {
            case BACKGROUND_LOCATION:
                return new String[]{"فقط هنگام استفاده از برنامه",
                        "همیشه اجازه بده", "اجازه نده"};
            case INSTALL:
                return new String[]{"اجازه نصب: خاموش", "اجازه نصب: روشن"};
            case BATTERY:
                return new String[]{"بهینه‌سازی باتری: روشن",
                        "بدون محدودیت (اجازه اجرای پس‌زمینه)"};
            default:
                return new String[]{"اجازه: خاموش", "اجازه: روشن"};
        }
    }

    public static int guideTargetIndexFa(Step s) {
        return s == Step.BACKGROUND_LOCATION ? 1 : 1;
    }

    /** v0.1.73: every recommended permission defaults ON in the
     *  first-run confirmation; settings can turn each off, and
     *  turning off must name the service that stops. */
    public static String serviceStopsFa(Step s) {
        switch (s) {
            case ACTIVITY:
                return "شمارش دقیق قدم با سنسور گوشی می‌ایستد و فقط "
                        + "شتاب‌سنج می‌ماند که شاید کم‌دقت‌تر باشد";
            case NOTIFICATIONS:
                return "اعلان شمارش، رسیدن به هدف، رکورد و یادآوری "
                        + "دیگر نمی‌آید؛ شمارش ادامه دارد";
            case LOCATION:
                return "ثبت مسیر روی نقشه می‌ایستد و مسیر تازه‌ای ثبت "
                        + "نمی‌شود؛ شمارش قدم ادامه دارد";
            case BACKGROUND_LOCATION:
                return "ثبت مسیر با صفحه خاموش ممکن است قطع شود و "
                        + "نقشه فقط یک نقطه شود؛ شمارش قدم ادامه دارد";
            case BLUETOOTH:
                return "جستجو و اتصال گجت سلامتی می‌ایستد و ضربان "
                        + "خوانده نمی‌شود؛ شمارش قدم ادامه دارد";
            case INSTALL:
                return "نصب نسخه تازه از داخل برنامه می‌ایستد و باید "
                        + "فایلش را خودت نصب کنی؛ شمارش ادامه دارد";
            default:
                return "گوشی ممکن است شمارش را در پس‌زمینه ببندد و "
                        + "قدم‌های صفحه خاموش جا بیفتند";
        }
    }

    public static String confirmOffFa(String label, String stopsFa) {
        return "اگر «" + label + "» را خاموش کنی: " + stopsFa + ". "
                + "آن بخش در برنامه خاکستری و غیرفعال می‌شود و وضعیت "
                + "دروغین نشان نمی‌دهد. هر وقت خواستی از همین‌جا "
                + "دوباره روشنش می‌کنی.";
    }

    public static String disabledBannerFa(String serviceFa) {
        return "⛔ این بخش خاموش است: " + serviceFa
                + ". تا اجازه را روشن نکنی کار نمی‌کند.";
    }

    public static String stoppedFaForPermission(String permission) {
        if (permission == null) return "";
        if (permission.endsWith("ACTIVITY_RECOGNITION"))
            return serviceStopsFa(Step.ACTIVITY);
        if (permission.endsWith("POST_NOTIFICATIONS"))
            return serviceStopsFa(Step.NOTIFICATIONS);
        if (permission.endsWith("ACCESS_BACKGROUND_LOCATION"))
            return serviceStopsFa(Step.BACKGROUND_LOCATION);
        if (permission.contains("LOCATION"))
            return serviceStopsFa(Step.LOCATION);
        if (permission.contains("BLUETOOTH"))
            return serviceStopsFa(Step.BLUETOOTH);
        if (permission.equals("install"))
            return serviceStopsFa(Step.INSTALL);
        if (permission.equals("battery"))
            return serviceStopsFa(Step.BATTERY);
        return "";
    }

    /** Honest one-line result after finishing or skipping. */
    public static String summaryFa(State st, int sdk, boolean skipped) {
        if (!anyKeyMissing(st, sdk))
            return "همه اجازه‌های اصلی داده شد ✅ شمارش آماده است";
        StringBuilder missing = new StringBuilder();
        if (sdk >= 29 && !st.activity) missing.append("شمردن دقیق قدم، ");
        if (sdk >= 33 && !st.notifications) missing.append("اعلان‌ها، ");
        if (!st.location) missing.append("ثبت مسیر، ");
        String list = missing.length() > 2
                ? missing.substring(0, missing.length() - 2) : "";
        return (skipped ? "باشه، فعلاً بدون اجازه ادامه می‌دهی؛ " : "")
                + "این‌ها هنوز اجازه ندارند: " + list
                + ". هر وقت خواستی از تنظیمات ← دسترسی‌ها فعالشان کن";
    }
}
