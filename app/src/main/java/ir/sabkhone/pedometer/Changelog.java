package ir.sabkhone.pedometer;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** In-app «تغییرات نسخه‌ها» (what's new): parses the GitHub releases list
 *  JSON (repos/sabkhone/pedometer/releases) into clean, readable entries.
 *  Pure logic (no Android imports) so it is unit-tested. Notes are cleaned
 *  of markdown noise so they read like a store listing, not a dev log. */
public final class Changelog {
    private Changelog() {}

    /** Pure: show what's-new once after an update. seenVersion is null when
     *  the user updated from a version predating this feature (<=0.1.13) —
     *  that MUST count as "not seen", never crash (v0.1.15 entry crash:
     *  seen.equals() on null for existing-profile upgraders). Fresh install
     *  (no saved profile) gets no announcement. */
    public static boolean shouldShowWhatsNew(String seenVersion,
                                             String currentVersion,
                                             boolean profileSaved) {
        if (!profileSaved) return false;
        return currentVersion != null && !currentVersion.equals(seenVersion);
    }

    public static final class Entry {
        public final String tag;    // e.g. v0.1.14
        public final String name;   // release title, may be empty
        public final String date;   // ISO published_at, may be empty
        public final String notes;  // cleaned plain-text notes
        Entry(String tag, String name, String date, String notes) {
            this.tag = tag; this.name = name; this.date = date; this.notes = notes;
        }
        /** «نسخه ۰٫۱٫۱۴» for display. */
        public String versionFa() {
            String v = tag == null ? "" : tag.trim();
            if (v.startsWith("v") || v.startsWith("V")) v = v.substring(1);
            return "نسخه " + Fa.digits(v);
        }
        /** Display notes: readable Persian changelog text (v0.1.48 —
         *  owner reversed the v0.1.45 hash-only display: show this
         *  version's changes readable, do not hash them). */
        public String displayNotes() {
            return notes == null || notes.trim().isEmpty()
                    ? "تغییرات این نسخه نوشته نشده است." : notes.trim();
        }
        /** ISO date -> Persian digits yyyy/mm/dd, or empty. */
        public String dateFa() {
            if (date == null || date.length() < 10) return "";
            return Fa.digits(date.substring(0, 10).replace('-', '/'));
        }
    }

    /** Pure presentation selection. Post-update what's-new (onlyLatest)
     *  shows exactly one entry: the installed version's release when it is
     *  in the list, otherwise the newest single release — never a stack
     *  with the previous version underneath. Full changelog keeps all. */
    public static List<Entry> selectForDisplay(List<Entry> entries,
                                               String currentVersion,
                                               boolean onlyLatest) {
        List<Entry> out = new ArrayList<>();
        if (entries == null || entries.isEmpty()) return out;
        if (!onlyLatest) { out.addAll(entries); return out; }
        String current = normalizeVersion(currentVersion);
        Entry newest = null;
        for (Entry e : entries) {
            if (e == null) continue;
            if (!current.isEmpty() && current.equals(normalizeVersion(e.tag))) {
                out.add(e);
                return out;
            }
            if (newest == null || compareVersions(e.tag, newest.tag) > 0)
                newest = e;
        }
        if (newest != null) out.add(newest);
        return out;
    }

    /** True when the list already contains the installed version's notes,
     *  so a cached copy can be shown without waiting for the network. */
    public static boolean hasVersion(List<Entry> entries, String version) {
        String wanted = normalizeVersion(version);
        if (entries == null || wanted.isEmpty()) return false;
        for (Entry e : entries)
            if (e != null && wanted.equals(normalizeVersion(e.tag))) return true;
        return false;
    }

    static String normalizeVersion(String v) {
        if (v == null) return "";
        String s = v.trim().toLowerCase();
        if (s.startsWith("v")) s = s.substring(1);
        int dash = s.indexOf('-');
        if (dash >= 0) s = s.substring(0, dash);
        return s;
    }

    private static int compareVersions(String a, String b) {
        String[] pa = normalizeVersion(a).split("\\.");
        String[] pb = normalizeVersion(b).split("\\.");
        int n = Math.max(pa.length, pb.length);
        for (int i = 0; i < n; i++) {
            int x = i < pa.length ? parsePart(pa[i]) : 0;
            int y = i < pb.length ? parsePart(pb[i]) : 0;
            if (x != y) return Integer.compare(x, y);
        }
        return 0;
    }

    private static int parsePart(String s) {
        try { return Integer.parseInt(s.replaceAll("[^0-9]", "")); }
        catch (NumberFormatException e) { return 0; }
    }

    /** Short SHA-256 code (12 hex chars) of changelog text. */
    public static String hashCode12(String text) {
        try {
            byte[] d = java.security.MessageDigest.getInstance("SHA-256")
                    .digest((text == null ? "" : text)
                            .getBytes(java.nio.charset.StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 6; i++) sb.append(String.format("%02x", d[i]));
            return sb.toString();
        } catch (Exception e) {
            return "------------";
        }
    }

    public static String releasesUrl(String owner, String repo) {
        return "https://api.github.com/repos/" + owner + "/" + repo
                + "/releases?per_page=30";
    }

    /** Parse the releases array; tolerant of extra fields and nesting. */
    public static List<Entry> parseReleases(String json) {
        List<Entry> out = new ArrayList<>();
        if (json == null) return out;
        for (String obj : topLevelObjects(json)) {
            String tag = jsonString(obj, "tag_name");
            if (tag == null || tag.isEmpty()) continue;
            String name = jsonString(obj, "name");
            String date = jsonString(obj, "published_at");
            String body = jsonString(obj, "body");
            out.add(new Entry(tag, name == null ? "" : name.trim(),
                    date == null ? "" : date, cleanNotes(body)));
        }
        return out;
    }

    /** Split a JSON array into its top-level object strings, respecting
     *  strings/escapes so braces inside release notes don't break it. */
    static List<String> topLevelObjects(String json) {
        List<String> objs = new ArrayList<>();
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
            else if (c == '{') { if (depth == 0) start = i; depth++; }
            else if (c == '}') {
                depth--;
                if (depth == 0 && start >= 0) { objs.add(json.substring(start, i + 1)); start = -1; }
            }
        }
        return objs;
    }

    private static String jsonString(String json, String key) {
        Matcher m = Pattern.compile("\"" + key + "\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\])*)\"")
                .matcher(json);
        return m.find() ? unescape(m.group(1)) : null;
    }

    private static String unescape(String s) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\\' && i + 1 < s.length()) {
                char n = s.charAt(++i);
                switch (n) {
                    case 'n': sb.append('\n'); break;
                    case 't': sb.append('\t'); break;
                    case 'r': break;
                    case 'u':
                        if (i + 4 < s.length()) {
                            try {
                                sb.append((char) Integer.parseInt(s.substring(i + 1, i + 5), 16));
                                i += 4;
                            } catch (NumberFormatException e) { sb.append('u'); }
                        } else sb.append('u');
                        break;
                    default: sb.append(n);
                }
            } else sb.append(c);
        }
        return sb.toString();
    }

    /** Markdown -> readable plain text: headings, bold/italic, links,
     *  code ticks and list markers become clean lines with «•». */
    public static String cleanNotes(String body) {
        if (body == null) return "";
        String s = body.replace("\r\n", "\n").replace('\r', '\n');
        s = s.replaceAll("!\\[([^]]*)]\\([^)]*\\)", "$1");          // images -> alt
        s = s.replaceAll("\\[([^]]+)]\\([^)]*\\)", "$1");           // links -> text
        s = s.replaceAll("(?m)^\\s{0,3}#{1,6}\\s*", "");            // headings
        s = s.replaceAll("(?m)^\\s*[-*+]\\s+", "• ");               // bullets
        s = s.replaceAll("(?m)^\\s*>\\s?", "");                     // quotes
        s = s.replaceAll("\\*\\*([^*]+)\\*\\*", "$1");              // bold
        s = s.replaceAll("__([^_]+)__", "$1");
        s = s.replaceAll("(?<!\\w)\\*([^*\\n]+)\\*(?!\\w)", "$1");  // italic
        s = s.replace("`", "");                                     // code ticks
        s = s.replaceAll("(?m)^\\s*-{3,}\\s*$", "");                // rules
        s = s.replaceAll("\n{3,}", "\n\n");
        return s.trim();
    }
}
