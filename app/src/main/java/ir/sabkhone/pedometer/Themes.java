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
            c("#FFF7F0"), c("#FFFFFF"), c("#4A2C3A"), c("#9A7B8C"),
            c("#FF7A93"), c("#FF9E57"), c("#2FBFA5"),
            c("#FFE3E8"), c("#DFF6F0"), c("#FF7A93"), c("#FF9E57"), c("#FFFFFF")),
        new Theme("nature", "طبیعت سبز", false,
            c("#F2F7EE"), c("#FFFFFF"), c("#22392A"), c("#6E8574"),
            c("#3E9B5F"), c("#8BC34A"), c("#2E7D6B"),
            c("#E1F0DC"), c("#DDF0EA"), c("#2E7D4F"), c("#7CB342"), c("#FFFFFF")),
        new Theme("sunset", "غروب نارنجی", false,
            c("#FFF4E8"), c("#FFFFFF"), c("#4A2A1E"), c("#A07A68"),
            c("#F26D3D"), c("#F5A623"), c("#D64550"),
            c("#FFE7D6"), c("#FDE3E3"), c("#E6512E"), c("#F5A623"), c("#FFFFFF")),
        new Theme("ocean", "آبی دریا", false,
            c("#EEF6FA"), c("#FFFFFF"), c("#17384A"), c("#68879A"),
            c("#1E88C7"), c("#38B6C9"), c("#2FBFA5"),
            c("#DDEFF8"), c("#DFF6F0"), c("#1565A6"), c("#38B6C9"), c("#FFFFFF")),
        new Theme("night", "شب تیره", true,
            c("#141A24"), c("#1F2836"), c("#EDF2F7"), c("#9FB0C3"),
            c("#7C9EFF"), c("#B79CED"), c("#3ED6B5"),
            c("#2A3750"), c("#1E3A36"), c("#24314D"), c("#3B2E5E"), c("#FFFFFF")),
    };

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
