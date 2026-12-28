package ir.sabkhone.pedometer;

/** Subtle floral/nature background for cards and pill buttons (v0.1.53,
 *  owner request: «برای دکمه کپسولی‌ها یا کارت‌ها بک‌گراند بذار گلی چیزی
 *  از سادگی دربیاد»). Pure logic: the pattern is drawn at low alpha in
 *  theme colors over the existing card/button fills, so text contrast
 *  stays WCAG AA — audited in tests against the worst-case blended
 *  color under the text for every theme. */
public final class Floral {
    private Floral() {}

    public static final String PREF_KEY = "floral_bg";
    /** Default on; user can turn it off in theme settings. */
    public static final boolean DEFAULT_ON = true;
    /** Petal alpha over a card fill (0..255): visible, never gaudy. */
    public static final int CARD_ALPHA = 30;
    /** Petal alpha over a filled pill button (light petals on color). */
    public static final int BUTTON_ALPHA = 46;

    /** Color of {@code overlay} at {@code alpha} over opaque {@code base}. */
    public static int blend(int base, int overlay, int alpha) {
        int a = Math.max(0, Math.min(255, alpha));
        int r = mix((base >> 16) & 0xFF, (overlay >> 16) & 0xFF, a);
        int g = mix((base >> 8) & 0xFF, (overlay >> 8) & 0xFF, a);
        int b = mix(base & 0xFF, overlay & 0xFF, a);
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }

    private static int mix(int base, int over, int alpha) {
        return (base * (255 - alpha) + over * alpha + 127) / 255;
    }

    public static String labelFa(boolean on) {
        return "🌸 پس‌زمینه گل‌دار کارت‌ها و دکمه‌ها: "
                + (on ? "روشن" : "خاموش");
    }

    public static String captionFa() {
        return "نقش گل و برگ کم‌رنگ با رنگ‌های همان پوسته روی کارت‌ها و "
                + "دکمه‌ها می‌نشیند تا صفحه از سادگی دربیاید؛ نوشته‌ها "
                + "همچنان خوانا می‌مانند. اگر ساده‌تر دوست داری خاموشش کن؛ "
                + "انتخابت روی گوشی ذخیره می‌شود.";
    }
}
