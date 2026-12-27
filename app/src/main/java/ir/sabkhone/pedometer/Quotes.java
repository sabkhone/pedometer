package ir.sabkhone.pedometer;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Motivational quotes for the splash screen.
 * Primary: bundled Persian quotes (always available, offline).
 * Supplement: ZenQuotes free API (https://zenquotes.io/api/random, no key,
 * English only) fetched in background and cached for a later launch.
 * Splash never blocks on the network.
 */
public final class Quotes {
    private Quotes() {}

    public static final String API_URL = "https://zenquotes.io/api/random";

    public static final class Quote {
        public final String text;
        public final String author; // may be empty
        public Quote(String text, String author) {
            this.text = text == null ? "" : text.trim();
            this.author = author == null ? "" : author.trim();
        }
    }

    private static final Quote[] PERSIAN = {
        new Quote("در طلب، هر قدم که برداری، راهی تازه پیش رویت باز می‌شود.", "مولانا"),
        new Quote("به راه بادیه رفتن به از نشستن باطل؛ و گر مراد نیابم به قدر وسع بکوشم.", "سعدی"),
        new Quote("دست از طلب ندارم تا کام من برآید.", "حافظ"),
        new Quote("آدمی را تنفس از حرکت است؛ چون ایستاد، مرد.", "سعدی"),
        new Quote("هر که در این بزم مقرب‌تر است، جام بلا بیشترش می‌دهند.", "حافظ"),
        new Quote("تو پای به راه در نه و هیچ مپرس؛ خود راه بگویدت که چون باید رفت.", "عطار"),
        new Quote("زندگی یعنی حرکت؛ هر روز یک قدم جلوتر از دیروز.", ""),
        new Quote("بدن سالم، خانهٔ روح سالم است؛ هر قدم، یک سرمایه‌گذاری است.", ""),
        new Quote("قله‌ها را قدم‌های کوچک فتح می‌کنند، نه پرش‌های بزرگ.", ""),
        new Quote("امروز همان روزی است که دیروز منتظرش بودی؛ راه بیفت.", ""),
        new Quote("سلامتی تاجی است بر سر انسان سالم که فقط بیمار آن را می‌بیند.", ""),
        new Quote("هر قدم، تو را به نسخهٔ بهتر خودت نزدیک‌تر می‌کند.", ""),
    };

    /** Deterministic daily pick from the bundled Persian set. */
    public static Quote persianForDay(long epochDay) {
        int i = (int) Math.floorMod(epochDay, PERSIAN.length);
        return PERSIAN[i];
    }

    public static int persianCount() { return PERSIAN.length; }

    /** Parse ZenQuotes JSON: [{"q":"...","a":"...","h":"..."}]. Null on failure. */
    public static Quote parseZenQuotes(String json) {
        if (json == null) return null;
        String q = jsonField(json, "q");
        if (q == null || q.trim().isEmpty()) return null;
        String a = jsonField(json, "a");
        return new Quote(unescape(q), a == null ? "" : unescape(a));
    }

    private static String jsonField(String json, String key) {
        Matcher m = Pattern.compile("\"" + key + "\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\])*)\"")
                .matcher(json);
        return m.find() ? m.group(1) : null;
    }

    static String unescape(String s) {
        return s.replace("\\\"", "\"").replace("\\/", "/")
                .replace("\\n", " ").replace("\\u2019", "’")
                .replace("\\u201c", "“").replace("\\u201d", "”")
                .replace("\\\\", "\\").trim();
    }

    /**
     * Which quote to show: cached API quote on even launches (when present),
     * bundled Persian otherwise. Never empty.
     */
    public static Quote choose(Quote cachedApi, long launchCount, long epochDay) {
        if (cachedApi != null && !cachedApi.text.isEmpty() && launchCount % 2 == 0)
            return cachedApi;
        return persianForDay(epochDay);
    }
}
