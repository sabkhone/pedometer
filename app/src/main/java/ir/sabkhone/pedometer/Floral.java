package ir.sabkhone.pedometer;

/** Subtle seasonal nature background for cards and pill buttons
 *  (v0.1.53 floral; v0.1.57 seasonal at the owner's request: «این
 *  بک‌گراند گل‌ها میشه بر اساس فصل بشه؟ برگ، برف، گل، میوه تابستانی»).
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
        return "🌸 پس‌زمینه فصلی کارت‌ها و دکمه‌ها: "
                + (on ? "روشن" : "خاموش");
    }

    // ---------- seasons (v0.1.57) ----------
    public static final int SPRING = 0, SUMMER = 1, AUTUMN = 2, WINTER = 3;
    public static final String PREF_SEASON = "floral_season";
    public static final String[] SEASON_CHOICES =
            {"auto", "spring", "summer", "autumn", "winter"};
    private static final String[] SEASON_NAMES =
            {"بهار", "تابستان", "پاییز", "زمستان"};
    private static final String[] SEASON_EMOJI =
            {"🌸", "🍉", "🍂", "❄️"};
    private static final String[] SEASON_MOTIF =
            {"گل", "میوه تابستانی", "برگ پاییزی", "برف"};

    public static String seasonNameFa(int season) {
        return SEASON_NAMES[clampSeason(season)];
    }

    public static String seasonEmoji(int season) {
        return SEASON_EMOJI[clampSeason(season)];
    }

    public static String seasonChoiceLabelFa(String choice) {
        if ("auto".equals(choice)) return "🔄 خودکار";
        int s = seasonOfChoice(choice);
        return s < 0 ? "🔄 خودکار"
                : SEASON_EMOJI[s] + " " + SEASON_NAMES[s];
    }

    private static int clampSeason(int season) {
        return Math.max(0, Math.min(3, season));
    }

    private static int seasonOfChoice(String choice) {
        if ("spring".equals(choice)) return SPRING;
        if ("summer".equals(choice)) return SUMMER;
        if ("autumn".equals(choice)) return AUTUMN;
        if ("winter".equals(choice)) return WINTER;
        return -1;
    }

    /** Season to draw: the user's override, else auto by Jalali date. */
    public static int resolveSeason(String choice, long epochDay) {
        int s = seasonOfChoice(choice);
        return s >= 0 ? s : seasonForEpochDay(epochDay);
    }

    public static int seasonForEpochDay(long epochDay) {
        int m = jalaliMonth(epochDay);
        return m <= 3 ? SPRING : m <= 6 ? SUMMER : m <= 9 ? AUTUMN : WINTER;
    }

    /** Jalali month 1..12 for an epoch day. Anchored at 1 Farvardin
     *  1403 = 2024-03-20 (epoch day 19802); leap years by the 33-year
     *  cycle (remainders 1,5,9,13,17,22,26,30), exact for this era. */
    public static int jalaliMonth(long epochDay) {
        long day = epochDay - 19802L;
        int year = 1403;
        while (day >= jalaliYearDays(year)) { day -= jalaliYearDays(year); year++; }
        while (day < 0) { year--; day += jalaliYearDays(year); }
        int month = 1;
        while (month <= 12) {
            int len = month <= 6 ? 31 : month <= 11 ? 30
                    : (isJalaliLeap(year) ? 30 : 29);
            if (day < len) return month;
            day -= len;
            month++;
        }
        return 12;
    }

    private static int jalaliYearDays(int year) {
        return isJalaliLeap(year) ? 366 : 365;
    }

    private static boolean isJalaliLeap(int year) {
        int r = ((year % 33) + 33) % 33;
        return r == 1 || r == 5 || r == 9 || r == 13 || r == 17
                || r == 22 || r == 26 || r == 30;
    }

    /** Motif colors per season {main, accent}; drawn at CARD_ALPHA /
     *  BUTTON_ALPHA, contrast-audited in tests for every theme. */
    public static int[] seasonColors(int season) {
        switch (clampSeason(season)) {
            case SUMMER: return new int[]{0xFFE5484D, 0xFF2E9E5B};
            case AUTUMN: return new int[]{0xFFD97A16, 0xFFA64B2A};
            case WINTER: return new int[]{0xFF5B9BD5, 0xFF9CC8E8};
            default:     return new int[]{0xFFE56B9F, 0xFF3FA46A};
        }
    }

    /** Home landscape photo per season (v0.1.76): four graded
     *  versions of the same forest path, so the picture itself —
     *  not only the card motif — changes with the season. The
     *  original photo-header.jpg stays as fallback. */
    /** Texture tint harmonized with the selected theme (v0.1.77):
     *  the seasonal shape stays, but its colors are pulled toward
     *  the theme primary/accent so a blue theme no longer carries
     *  a green snowflake. */
    public static int[] themeColors(Themes.Theme t, int season) {
        int[] sc = seasonColors(season);
        return new int[]{blend(sc[0], t.primary, 170),
                         blend(sc[1], t.accent, 170)};
    }
    /** Texture strength by theme: near-invisible on dark themes so
     *  readability and the neon look survive; faint on minimal. */
    public static int themeAlpha(Themes.Theme t) {
        if (t.dark) return 8;
        if ("minimal".equals(t.id)) return 14;
        if ("soft-pastel".equals(t.id) || "pastel".equals(t.id)) return 18;
        return 24;
    }
    public static int themeButtonAlpha(Themes.Theme t) {
        return t.dark ? 14 : BUTTON_ALPHA;
    }

    public static String headerAsset(int season) {
        switch (clampSeason(season)) {
            case SUMMER: return "photo-header-summer.jpg";
            case AUTUMN: return "photo-header-autumn.jpg";
            case WINTER: return "photo-header-winter.jpg";
            default:     return "photo-header-spring.jpg";
        }
    }

    public static String seasonCaptionFa(String choice, long epochDay) {
        int s = resolveSeason(choice, epochDay);
        return "نقش پس‌زمینه با فصل عوض می‌شود: بهار گل 🌸، تابستان "
                + "میوه 🍉، پاییز برگ 🍂 و زمستان برف ❄️. روی «خودکار» "
                + "از تاریخ شمسی خوانده می‌شود؛ الان «"
                + SEASON_NAMES[s] + "» و نقش " + SEASON_MOTIF[s]
                + " است. اگر فصل دیگری دوست داری خودت انتخابش کن؛ "
                + "انتخابت روی گوشی ذخیره می‌شود. عکس منظره خانه هم با همان "
                + "فصل عوض می‌شود: یک جنگل در چهار فصل.";
    }

    public static String captionFa() {
        return "نقش فصلی کم‌رنگ روی کارت‌ها و "
                + "دکمه‌ها می‌نشیند تا صفحه از سادگی دربیاید؛ نوشته‌ها "
                + "همچنان خوانا می‌مانند. اگر ساده‌تر دوست داری خاموشش کن؛ "
                + "انتخابت روی گوشی ذخیره می‌شود.";
    }
}
