package ir.sabkhone.pedometer;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Auto-update against GitHub Releases of the public sabkhone/pedometer repo
 * (created + first release published 2026-12-27, so checks are live).
 * Silent check on launch + manual button; failures show a Persian message,
 * never crash. Keep CURRENT_VERSION in sync with AndroidManifest versionName.
 */
public final class UpdateChecker {
    private UpdateChecker() {}

    // ====== تنظیم مخزن به‌روزرسانی (تنها جای تغییر) ======
    public static final String GITHUB_OWNER = "sabkhone";
    public static final String GITHUB_REPO = "pedometer";
    public static final String CURRENT_VERSION = "0.1.21";
    public static final String GITHUB_PROFILE_URL = "https://github.com/sabkhone";
    // =====================================================

    public static String latestReleaseUrl() {
        return "https://api.github.com/repos/" + GITHUB_OWNER + "/" + GITHUB_REPO + "/releases/latest";
    }

    public static final class Release {
        public final String tag;       // e.g. v0.2.0
        public final String notes;     // release body (may be empty)
        public final String apkUrl;    // first .apk asset download URL, may be null
        Release(String tag, String notes, String apkUrl) {
            this.tag = tag; this.notes = notes; this.apkUrl = apkUrl;
        }
    }

    /** Compare dotted versions; leading v and suffixes like -beta are ignored for the numeric part. */
    public static int compareVersions(String a, String b) {
        int[] va = parse(a), vb = parse(b);
        int n = Math.max(va.length, vb.length);
        for (int i = 0; i < n; i++) {
            int x = i < va.length ? va[i] : 0;
            int y = i < vb.length ? vb[i] : 0;
            if (x != y) return Integer.compare(x, y);
        }
        return 0;
    }

    public static boolean isNewer(String latestTag, String currentVersion) {
        return compareVersions(latestTag, currentVersion) > 0;
    }

    private static int[] parse(String v) {
        if (v == null) return new int[]{0};
        String s = v.trim().toLowerCase();
        if (s.startsWith("v")) s = s.substring(1);
        int dash = s.indexOf('-');
        if (dash >= 0) s = s.substring(0, dash);
        int plus = s.indexOf('+');
        if (plus >= 0) s = s.substring(0, plus);
        String[] parts = s.split("\\.");
        int[] out = new int[parts.length];
        for (int i = 0; i < parts.length; i++) {
            try { out[i] = Integer.parseInt(parts[i].replaceAll("[^0-9]", "")); }
            catch (NumberFormatException e) { out[i] = 0; }
        }
        return out;
    }

    /** Minimal JSON extraction for the GitHub release payload (no JSON lib dependency). */
    public static Release parseReleaseJson(String json) {
        if (json == null) return null;
        String tag = jsonString(json, "tag_name");
        if (tag == null) return null;
        String notes = jsonString(json, "body");
        String apkUrl = null;
        Matcher m = Pattern.compile("\"browser_download_url\"\\s*:\\s*\"([^\"]+)\"").matcher(json);
        while (m.find()) {
            String url = unescape(m.group(1));
            if (url.toLowerCase().endsWith(".apk")) { apkUrl = url; break; }
        }
        return new Release(tag, notes == null ? "" : notes, apkUrl);
    }

    private static String jsonString(String json, String key) {
        Matcher m = Pattern.compile("\"" + key + "\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\])*)\"").matcher(json);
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
                    case 'r': sb.append('\r'); break;
                    case 'u':
                        if (i + 4 < s.length()) {
                            try { sb.append((char) Integer.parseInt(s.substring(i + 1, i + 5), 16)); i += 4; }
                            catch (NumberFormatException e) { sb.append('u'); }
                        } else sb.append('u');
                        break;
                    default: sb.append(n);
                }
            } else sb.append(c);
        }
        return sb.toString();
    }
}
