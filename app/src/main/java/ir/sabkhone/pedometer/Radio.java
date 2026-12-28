package ir.sabkhone.pedometer;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Persian radio stations from the free Radio Browser directory
 *  (radio-browser.info, no key), filtered to Persian/Iran and played
 *  in-app. Pure logic so tests can guard parsing/filtering. Only
 *  https streams are kept (Android blocks cleartext by default).
 *  News/political/religious-propaganda stations are excluded by name;
 *  this is a walking music radio, not a news feed. */
public final class Radio {
    private Radio() {}

    public static final String API_URL =
            "https://de1.api.radio-browser.info/json/stations/search"
            + "?language=persian&hidebroken=true&order=clickcount"
            + "&reverse=true&limit=40";
    public static final String USER_AGENT = "sabkhone-pedometer/0.1.64";
    public static final int MAX_STATIONS = 12;

    public static final class Station {
        public final String name, url, country, tags;
        public Station(String name, String url, String country, String tags) {
            this.name = name; this.url = url;
            this.country = country; this.tags = tags;
        }
    }

    /** Bundled fallback (verified responding 2026-12-28) so the card
     *  works even if the directory API is unreachable; the live list
     *  replaces it when the fetch succeeds. */
    public static List<Station> fallback() {
        List<Station> out = new ArrayList<>();
        out.add(new Station("رادیو نواهنگ", "https://navairan.com/;stream.nsv",
                "ایران", "پاپ فارسی"));
        out.add(new Station("رادیو فاز", "https://free.rcast.net/230792",
                "ایران", "پاپ فارسی"));
        out.add(new Station("Persian Vibe", "https://radio.aydayazdani.com/stream",
                "", "موسیقی فارسی"));
        out.add(new Station("رادیو شادی", "https://ice9.securenetsystems.net/SHADI",
                "", "موسیقی فارسی"));
        return out;
    }

    private static final String[] BLOCKED = {
        "farda", "iran international", "iran intl", "mojahed", "mojdeh",
        "zan zendegi", "quran", "christian", "gospel", "adventista",
        "worship", "mek", "mko", "pmoi", "presstv", "irib", "parstoday",
    };

    public static boolean blocked(String name, String tags) {
        String hay = (name + " " + tags).toLowerCase(Locale.ROOT);
        for (String b : BLOCKED) if (hay.contains(b)) return true;
        return false;
    }

    /** Parse Radio Browser JSON array; keep Persian/Iran https music
     *  stations, de-duplicated, capped. Tolerant of field order. */
    public static List<Station> parse(String json) {
        List<Station> out = new ArrayList<>();
        if (json == null) return out;
        for (String obj : splitObjects(json)) {
            String name = field(obj, "name").trim();
            String url = field(obj, "url_resolved");
            if (url.isEmpty()) url = field(obj, "url");
            String country = field(obj, "country");
            String language = field(obj, "language").toLowerCase(Locale.ROOT);
            String tags = field(obj, "tags");
            if (name.isEmpty() || !url.startsWith("https://")) continue;
            boolean persian = language.contains("persian")
                    || country.toLowerCase(Locale.ROOT).contains("iran");
            if (!persian || blocked(name, tags)) continue;
            boolean dup = false;
            for (Station s : out)
                if (s.url.equals(url) || s.name.equalsIgnoreCase(name)) dup = true;
            if (!dup) out.add(new Station(name, url, country, tags));
            if (out.size() >= MAX_STATIONS) break;
        }
        return out;
    }

    static List<String> splitObjects(String json) {
        List<String> out = new ArrayList<>();
        int depth = 0, start = -1;
        boolean inStr = false, esc = false;
        for (int i = 0; i < json.length(); i++) {
            char c = json.charAt(i);
            if (inStr) {
                if (esc) esc = false;
                else if (c == '\\') esc = true;
                else if (c == '"') inStr = false;
                continue;
            }
            if (c == '"') inStr = true;
            else if (c == '{') { if (depth++ == 0) start = i; }
            else if (c == '}' && --depth == 0 && start >= 0) {
                out.add(json.substring(start, i + 1));
                start = -1;
            }
        }
        return out;
    }

    static String field(String obj, String key) {
        String needle = "\"" + key + "\"";
        int at = obj.indexOf(needle);
        if (at < 0) return "";
        int colon = obj.indexOf(':', at + needle.length());
        if (colon < 0) return "";
        int i = colon + 1;
        while (i < obj.length() && Character.isWhitespace(obj.charAt(i))) i++;
        if (i >= obj.length() || obj.charAt(i) != '"') return "";
        StringBuilder sb = new StringBuilder();
        for (i++; i < obj.length(); i++) {
            char c = obj.charAt(i);
            if (c == '\\' && i + 1 < obj.length()) {
                char n = obj.charAt(++i);
                if (n == 'u' && i + 4 < obj.length()) {
                    try {
                        sb.append((char) Integer.parseInt(
                                obj.substring(i + 1, i + 5), 16));
                        i += 4;
                    } catch (NumberFormatException e) { sb.append(n); }
                } else if (n == 'n') sb.append('\n');
                else sb.append(n);
            } else if (c == '"') break;
            else sb.append(c);
        }
        return sb.toString();
    }

    /** Reconnect policy (v0.1.64): a failed connect retries twice
     *  with backoff before the honest Persian error. Pure for tests. */
    public static final int MAX_RETRIES = 2;
    public static boolean shouldRetry(int retriesSoFar) {
        return retriesSoFar < MAX_RETRIES;
    }
    public static long retryDelayMs(int retryNumber) {
        return retryNumber <= 1 ? 2000L : 5000L;
    }

    public static String captionFa() {
        return "ایستگاه‌ها از فهرست آزاد Radio Browser با فیلتر فارسی/ایران "
                + "می‌آیند و همان‌جا داخل برنامه پخش می‌شوند؛ به سایت دیگری "
                + "نمی‌روی. پخش زنده اینترنت مصرف می‌کند و چون سرور بعضی "
                + "ایستگاه‌ها بیرون ایران است، ممکن است روی بعضی اینترنت‌ها "
                + "باز نشود؛ اگر یکی باز نشد، یکی دیگر را امتحان کن. پخش با صفحه خاموش "
                + "هم ادامه دارد و از اعلان گوشی کنترل می‌شود.";
    }
}
