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
    public enum Step { ACTIVITY, NOTIFICATIONS, LOCATION, BACKGROUND_LOCATION, BATTERY }

    /** Snapshot of what the phone currently allows. */
    public static final class State {
        public final boolean activity, notifications, location,
                backgroundLocation, battery;
        public State(boolean activity, boolean notifications,
                     boolean location, boolean backgroundLocation,
                     boolean battery) {
            this.activity = activity;
            this.notifications = notifications;
            this.location = location;
            this.backgroundLocation = backgroundLocation;
            this.battery = battery;
        }
        public boolean granted(Step s) {
            switch (s) {
                case ACTIVITY: return activity;
                case NOTIFICATIONS: return notifications;
                case LOCATION: return location;
                case BACKGROUND_LOCATION: return backgroundLocation;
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
        return need;
    }

    /** Next guidance step after the batch, or null when the flow is
     *  complete. Background location only makes sense once foreground
     *  location is granted; battery guidance is last. */
    public static Step nextGuidanceStep(State st, int sdk) {
        if (sdk >= 29 && st.location && !st.backgroundLocation)
            return Step.BACKGROUND_LOCATION;
        if (!st.battery) return Step.BATTERY;
        return null;
    }

    public static String titleFa(Step s) {
        switch (s) {
            case ACTIVITY: return "👟 شمردن قدم‌ها";
            case NOTIFICATIONS: return "🔔 اعلان‌ها";
            case LOCATION: return "📍 ثبت مسیر روی نقشه";
            case BACKGROUND_LOCATION: return "📍 موقعیت «همیشه»";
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
                return "فقط برای ثبت مسیر پیاده‌روی روی نقشه، آن هم وقتی "
                        + "خودت روشنش کنی. مسیر روی همین گوشی می‌ماند و "
                        + "هیچ‌جا فرستاده نمی‌شود. ندهی فقط مسیر ثبت نمی‌شود.";
            case BACKGROUND_LOCATION:
                return "قدم بعدی و جدا: اگر موقعیت روی «همیشه اجازه بده» "
                        + "باشد، ثبت مسیر با صفحه خاموش در پیاده‌روی طولانی "
                        + "قطع نمی‌شود. گوشی این را در تنظیمات خودش می‌پرسد.";
            default:
                return "بعضی گوشی‌ها برای صرفه‌جویی باتری برنامه را در "
                        + "پس‌زمینه می‌بندند و شمارش قطع می‌شود. این اجازه "
                        + "یعنی قدم‌شمار با صفحه خاموش هم بشمارد.";
        }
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
