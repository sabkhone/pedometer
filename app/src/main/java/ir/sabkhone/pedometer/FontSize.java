package ir.sabkhone.pedometer;

/** In-app text size (pure logic, unit-testable).
 *
 *  Pouria, 2026-12-28: «فونت بزرگ باشه صفحه میره اون‌طرف؛ نمیشه برنامه رو
 *  مجبور کنی با تنظیمات خودش بالا بیاد نه گوشی؟» — with a large system
 *  font the layout breaks, so the app now always runs at its OWN font
 *  scale (Configuration.fontScale overridden in MainActivity
 *  .attachBaseContext) instead of the phone's. Default is the app's
 *  normal 1.0 no matter what the phone is set to; users who need bigger
 *  text for vision pick بزرگ / خیلی بزرگ here and the layout's large-font
 *  fixes (v0.1.17 stacking/wrapping/auto-fit) absorb those scales.
 *  Widgets follow too: their text sizes are set in dp (not sp) scaled by
 *  the same factor, so the phone's font setting cannot blow them up. */
public final class FontSize {
    private FontSize() {}

    public static final String PREF_KEY = "font_size_id";
    public static final String DEFAULT_ID = "normal";

    public static final class Option {
        public final String id, nameFa;
        public final float scale;
        Option(String id, String nameFa, float scale) {
            this.id = id; this.nameFa = nameFa; this.scale = scale;
        }
    }

    public static final Option[] ALL = {
        new Option("small", "کوچک", 0.9f),
        new Option("normal", "معمولی", 1.0f),
        new Option("large", "بزرگ", 1.15f),
        new Option("xlarge", "خیلی بزرگ", 1.3f),
    };

    /** Unknown/null id falls back to معمولی (never crashes, never inherits
     *  the phone's font scale by accident). */
    public static Option byId(String id) {
        if (id != null) for (Option o : ALL) if (o.id.equals(id)) return o;
        for (Option o : ALL) if (o.id.equals(DEFAULT_ID)) return o;
        return ALL[0];
    }

    public static boolean isValidId(String id) {
        if (id == null) return false;
        for (Option o : ALL) if (o.id.equals(id)) return true;
        return false;
    }

    /** Font scale the whole app runs at for this choice. Deliberately NOT
     *  multiplied by the system fontScale: the app setting replaces it. */
    public static float scaleFor(String id) {
        return byId(id).scale;
    }

    public static String labelFa(String id) {
        return byId(id).nameFa;
    }

    /** Widget text size in dp for a base size designed in sp: dp ignores
     *  the phone's font setting, and multiplying by the app scale makes
     *  the widget follow the in-app choice instead. */
    public static float widgetTextDp(float baseSp, String id) {
        return baseSp * scaleFor(id);
    }
}
