package ir.sabkhone.pedometer;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** In-app podcast player data (v0.1.55): Persian podcasts whose
 *  public RSS feeds carry direct mp3 enclosures, so episodes play
 *  inside the app with MediaPlayer — no external site, nothing
 *  pirated (podcast RSS is published by the makers for listening
 *  in any player). Feed URLs verified 2026-12-28 via Apple
 *  Podcasts directory lookup; episode audio verified responding.
 *  Iran reachability of the feed hosts cannot be proven from the
 *  build network — the owner's phone is the proof, and the UI
 *  says so honestly when a feed fails to load. Pure logic. */
public final class Podcast {
    private Podcast() {}

    public static final class Feed {
        public final String labelFa;
        public final String descFa;
        public final String feedUrl;
        Feed(String labelFa, String descFa, String feedUrl) {
            this.labelFa = labelFa;
            this.descFa = descFa;
            this.feedUrl = feedUrl;
        }
    }

    public static final Feed[] FEEDS = {
        new Feed("🎙️ چنل‌بی",
                "ماجراهای واقعی فارسی؛ قسمت‌ها همین‌جا در برنامه پخش می‌شوند",
                "https://feeds.acast.com/public/shows/651e9d60130f3400115df9a0"),
        new Feed("📖 بی‌پلاس",
                "خلاصه فارسی کتاب‌های غیرداستانی؛ پخش داخل برنامه",
                "https://feeds.acast.com/public/shows/65417dfc6143f1001280fb90"),
        new Feed("🛤️ رادیو راه",
                "گفت‌وگوهای مجتبی شکوری؛ پخش داخل برنامه",
                "https://feed.podbean.com/RadioRaah/feed.xml"),
        new Feed("🎧 پادکست رخ",
                "داستان و روایت فارسی؛ پخش داخل برنامه",
                "https://feeds.acast.com/public/shows/65e095ffbec0f30016047f7e"),
        new Feed("💭 جافکری",
                "پادکست فارسی جافکری؛ پخش داخل برنامه",
                "https://feeds.acast.com/public/shows/66556d86a8e5c200126c6fac"),
    };

    public static final class Episode {
        public final String title;
        public final String audioUrl;
        /** Topic/description shown as subtitle under the title
         *  in the episode popup (v0.1.60); empty when the feed
         *  carries none — never invented. */
        public final String descFa;
        Episode(String title, String audioUrl) {
            this(title, audioUrl, "");
        }
        Episode(String title, String audioUrl, String descFa) {
            this.title = title;
            this.audioUrl = audioUrl;
            this.descFa = descFa == null ? "" : descFa;
        }
    }

    private static final Pattern ITEM =
            Pattern.compile("(?s)<item[ >].*?</item>");
    private static final Pattern TITLE =
            Pattern.compile("(?s)<title>(?:<!\\[CDATA\\[)?(.*?)(?:\\]\\]>)?</title>");
    private static final Pattern ENCLOSURE = Pattern.compile(
            "<enclosure[^>]*url=\"([^\"]+)\"[^>]*>");
    // episode topic/description (v0.1.60): subtitle/summary first,
    // plain description as fallback
    private static final Pattern[] DESC_PATTERNS = {
        Pattern.compile("(?s)<itunes:subtitle>(?:<!\\[CDATA\\[)?(.*?)(?:\\]\\]>)?</itunes:subtitle>"),
        Pattern.compile("(?s)<itunes:summary>(?:<!\\[CDATA\\[)?(.*?)(?:\\]\\]>)?</itunes:summary>"),
        Pattern.compile("(?s)<description>(?:<!\\[CDATA\\[)?(.*?)(?:\\]\\]>)?</description>"),
    };

    /** Latest episodes with a direct audio enclosure, newest first
     *  as published in the feed. Items without audio are skipped. */
    public static List<Episode> parseEpisodes(String xml, int max) {
        List<Episode> out = new ArrayList<>();
        if (xml == null) return out;
        Matcher items = ITEM.matcher(xml);
        while (items.find() && out.size() < max) {
            String item = items.group();
            Matcher enc = ENCLOSURE.matcher(item);
            if (!enc.find()) continue;
            String url = unescape(enc.group(1).trim());
            if (!url.startsWith("https://") && !url.startsWith("http://"))
                continue;
            Matcher t = TITLE.matcher(item);
            String title = t.find() ? unescape(t.group(1).trim()) : "";
            if (title.isEmpty()) title = "قسمت بدون عنوان";
            out.add(new Episode(title, url, episodeDesc(item)));
        }
        return out;
    }

    /** Clean episode description for the popup subtitle: HTML
     *  stripped, whitespace folded, capped so the row stays tidy. */
    static String episodeDesc(String item) {
        for (Pattern pat : DESC_PATTERNS) {
            Matcher m = pat.matcher(item);
            if (!m.find()) continue;
            String text = unescape(m.group(1))
                    .replaceAll("(?s)<[^>]+>", " ")
                    .replaceAll("\\s+", " ").trim();
            if (text.isEmpty()) continue;
            if (text.length() > 160)
                text = text.substring(0, 160).trim() + "…";
            return text;
        }
        return "";
    }

    static String unescape(String s) {
        return s.replace("&amp;", "&").replace("&lt;", "<")
                .replace("&gt;", ">").replace("&quot;", "\"")
                .replace("&#39;", "'").replace("&apos;", "'");
    }

    /** mm:ss / h:mm:ss with Persian digits for the seek row. */
    public static String timeFa(long ms) {
        if (ms < 0) ms = 0;
        long sec = ms / 1000;
        long h = sec / 3600, m = (sec % 3600) / 60, s = sec % 60;
        String core = h > 0
                ? h + ":" + pad(m) + ":" + pad(s)
                : m + ":" + pad(s);
        return Fa.digits(core);
    }

    private static String pad(long v) {
        return v < 10 ? "0" + v : "" + v;
    }

    public static String playerHeaderFa() {
        return "▶️ پخش داخل برنامه — پادکست فارسی";
    }

    public static String playerCaptionFa() {
        return "روی کاشی هر پادکست بزن تا قسمت‌هایش در یک پنجره باز "
                + "شود؛ قسمت‌ها همین‌جا در برنامه پخش می‌شوند و لازم "
                + "نیست به سایت دیگری بروی. پخش از اینترنت گوشی "
                + "استفاده می‌کند؛ اگر فیدی روی اینترنتت باز نشد، "
                + "برنامه صادقانه می‌گوید و کاشی‌های پایین کارت هنوز هست.";
    }

    // ---------- widget playback controls (v0.1.57) ----------
    public static final String PREF_NOW_TITLE = "podcast_now_title";
    public static final String PREF_NOW_PLAYING = "podcast_now_playing";
    public static final String ACTION_WIDGET_TOGGLE =
            "ir.sabkhone.pedometer.PODCAST_TOGGLE";

    /** Large-widget player row shows only while an episode is loaded. */
    public static boolean widgetRowVisible(String title) {
        return title != null && !title.trim().isEmpty();
    }

    public static String widgetTitleFa(String title, boolean playing) {
        return (playing ? "🎧 " : "⏸ ") + (title == null ? "" : title.trim());
    }

    public static String widgetToggleFa(boolean playing) {
        return playing ? "⏸" : "▶️";
    }

    public static String feedFailFa() {
        return "این پادکست روی اینترنتت باز نشد؛ شاید میزبان فیدش "
                + "در دسترس نیست. یکی دیگر را امتحان کن.";
    }
}
