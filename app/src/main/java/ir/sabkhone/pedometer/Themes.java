package ir.sabkhone.pedometer;

/** Selectable app themes (pure logic, unit-testable). Colors are ARGB ints. */
public final class Themes {
    private Themes() {}

    public static final String PREF_KEY = "theme_id";
    /** true once the user picks a theme manually in settings. */
    public static final String PREF_MANUAL = "theme_manual";
    public static final String DEFAULT_ID = "pastel";
    /** First-run defaults by gender: masculine blue / feminine pastel.
     *  Only a starting point — manual choice in settings always wins. */
    public static final String MALE_DEFAULT_ID = "ocean";
    public static final String FEMALE_DEFAULT_ID = "pastel";

    public static String defaultIdForGender(boolean male) {
        return male ? MALE_DEFAULT_ID : FEMALE_DEFAULT_ID;
    }

    /** Theme to apply after profile save: gender default unless the user
     *  has manually chosen a theme (then keep theirs). */
    public static String resolveAfterProfileSave(boolean male, boolean manualChosen,
                                                 String currentId) {
        if (manualChosen && isValidId(currentId)) return currentId;
        return defaultIdForGender(male);
    }

    public static final class Theme {
        public final String id, nameFa;
        public final int bg, card, text, muted, primary, secondary, accent;
        public final int softPrimary, softAccent, headerFrom, headerTo, onHeader;
        public final boolean dark;
        Theme(String id, String nameFa, boolean dark,
              int bg, int card, int text, int muted,
              int primary, int secondary, int accent,
              int softPrimary, int softAccent,
              int headerFrom, int headerTo, int onHeader) {
            this.id = id; this.nameFa = nameFa; this.dark = dark;
            this.bg = bg; this.card = card; this.text = text; this.muted = muted;
            this.primary = primary; this.secondary = secondary; this.accent = accent;
            this.softPrimary = softPrimary; this.softAccent = softAccent;
            this.headerFrom = headerFrom; this.headerTo = headerTo; this.onHeader = onHeader;
        }
    }

    private static int c(String hex) { return (int) Long.parseLong(hex.substring(1), 16) | 0xFF000000; }

    public static final Theme[] ALL = {
        new Theme("pastel", "پاستلی", false,
            c("#FFF7F0"), c("#FFFFFF"), c("#4A2C3A"), c("#6E5463"),
            c("#B93A58"), c("#C66A1A"), c("#009C85"),
            c("#FFE3E8"), c("#DFF6F0"), c("#B93A58"), c("#A85500"), c("#FFFFFF")),
        new Theme("nature", "طبیعت سبز", false,
            c("#F2F7EE"), c("#FFFFFF"), c("#22392A"), c("#4F6054"),
            c("#096A36"), c("#639812"), c("#2E7D6B"),
            c("#E1F0DC"), c("#DDF0EA"), c("#2E7D4F"), c("#4E7F00"), c("#FFFFFF")),
        new Theme("sunset", "غروب نارنجی", false,
            c("#FFF4E8"), c("#FFFFFF"), c("#4A2A1E"), c("#725547"),
            c("#BC3F00"), c("#B57700"), c("#D64550"),
            c("#FFE7D6"), c("#FDE3E3"), c("#BC3F00"), c("#966200"), c("#FFFFFF")),
        new Theme("ocean", "آبی دریا", false,
            c("#EEF6FA"), c("#FFFFFF"), c("#17384A"), c("#495F6D"),
            c("#0074AF"), c("#0097A9"), c("#009C85"),
            c("#EAF5FB"), c("#DFF6F0"), c("#1565A6"), c("#007D8C"), c("#FFFFFF")),
        new Theme("night", "شب تیره", true,
            c("#141A24"), c("#1F2836"), c("#EDF2F7"), c("#ABB9CA"),
            c("#7C9EFF"), c("#B79CED"), c("#3ED6B5"),
            c("#2A3750"), c("#1E3A36"), c("#24314D"), c("#3B2E5E"), c("#FFFFFF")),
    };

    /** Map frame (v0.1.56): the owner asked «کادر نقشه‌ها چی شد؟» —
     *  thumbnail/full/live maps had no visible border and their bg is
     *  near the card color (worse on the floral card), so the map box
     *  vanished. Every map surface now draws this frame: theme primary,
     *  3dp, 20dp rounded corners. Contrast vs card/bg/floral-worst is
     *  audited >= 3 (WCAG UI) in tests for all five themes. */
    public static final int MAP_FRAME_DP = 3;
    public static final int MAP_CORNER_DP = 20;
    public static int mapFrameColor(Theme t) { return t.primary; }

    /** WCAG contrast ratio between two ARGB colors (1..21). Theme values
     *  are audited in tests: small text pairs >= 4.5, large/UI >= 3.
     *  Muted strengthened again in v0.1.53 so floral card pattern keeps AA.
     *  Colors darkened in v0.1.5 within their hue families (OKLCH ramps
     *  from the color_palette_design skill) after the audit found muted
     *  and white-on-header text below AA in the light themes. */
    public static double contrastRatio(int a, int b) {
        double la = luminance(a), lb = luminance(b);
        return (Math.max(la, lb) + 0.05) / (Math.min(la, lb) + 0.05);
    }

    private static double luminance(int color) {
        double r = channel((color >> 16) & 0xFF);
        double g = channel((color >> 8) & 0xFF);
        double b = channel(color & 0xFF);
        return 0.2126 * r + 0.7152 * g + 0.0722 * b;
    }

    private static double channel(int v) {
        double c = v / 255.0;
        return c <= 0.03928 ? c / 12.92 : Math.pow((c + 0.055) / 1.055, 2.4);
    }

    /** Unknown/null id falls back to the default theme (never crashes). */
    public static Theme byId(String id) {
        if (id != null) for (Theme t : ALL) if (t.id.equals(id)) return t;
        return ALL[0];
    }

    public static boolean isValidId(String id) {
        if (id == null) return false;
        for (Theme t : ALL) if (t.id.equals(id)) return true;
        return false;
    }
}
