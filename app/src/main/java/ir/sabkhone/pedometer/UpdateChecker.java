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
    public static final String CURRENT_VERSION = "0.1.46";
    public static final String GITHUB_PROFILE_URL = "https://github.com/sabkhone";
    // =====================================================

    public static String latestReleaseUrl() {
        return "https://api.github.com/repos/" + GITHUB_OWNER + "/" + GITHUB_REPO + "/releases/latest";
    }

    /** Releases list: the offer is the highest version in it, so the
     *  user jumps straight to the newest release and never installs
     *  intermediate versions one by one (owner complaint, v0.1.36).
     *  Version-max also beats /releases/latest, which is merely the
     *  most recently created release. */
    public static String releasesApiUrl() {
        return "https://api.github.com/repos/" + GITHUB_OWNER + "/"
                + GITHUB_REPO + "/releases?per_page=30";
    }

    /** Human page for the newest release, for manual download when the
     *  in-app check cannot reach GitHub. */
    public static String manualLatestUrl() {
        return "https://github.com/" + GITHUB_OWNER + "/" + GITHUB_REPO
                + "/releases/latest";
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

    /** Parse the releases-list payload; drafts/prereleases never offered. */
    public static java.util.List<Release> parseReleasesJson(String json) {
        java.util.List<Release> out = new java.util.ArrayList<>();
        if (json == null) return out;
        for (String obj : Changelog.topLevelObjects(json)) {
            if (obj.contains("\"draft\": true") || obj.contains("\"draft\":true")
                    || obj.contains("\"prerelease\": true")
                    || obj.contains("\"prerelease\":true")) continue;
            Release r = parseReleaseJson(obj);
            if (r != null) out.add(r);
        }
        return out;
    }

    /** Highest release newer than installed, or null. Intermediate
     *  versions are skipped entirely; if the highest has no APK asset
     *  it is still returned (caller offers the manual page) rather
     *  than downgrading the offer to an older installable version. */
    public static Release chooseLatest(String installed,
                                       java.util.List<Release> releases) {
        Release best = null;
        if (releases != null) for (Release r : releases) {
            if (r == null || !isNewer(r.tag, installed)) continue;
            if (best == null || compareVersions(r.tag, best.tag) > 0) best = r;
        }
        return best;
    }

    /** Offer decision: only fresh network data may produce an offer.
     *  A cached older release is never offered — stale cache was a
     *  path to installing versions one by one. Unreachable (fresh
     *  null/empty) offers nothing; caller shows the manual link. */
    public static Release chooseOffer(String installed,
                                      java.util.List<Release> fresh,
                                      java.util.List<Release> cachedIgnored) {
        if (fresh == null || fresh.isEmpty()) return null;
        return chooseLatest(installed, fresh);
    }

    public static String offerMessageFa(Release rel) {
        StringBuilder sb = new StringBuilder();
        sb.append("مستقیم به تازه‌ترین نسخه می‌روی؛ لازم نیست نسخه‌های "
                + "میانی را یکی‌یکی نصب کنی.");
        // v0.1.45 owner request: changelog text hidden, hash code only.
        if (rel != null && rel.notes != null && !rel.notes.trim().isEmpty())
            sb.append("\n\n🔒 ").append(Changelog.hashCode12(
                    rel.tag + "\n" + Changelog.cleanNotes(rel.notes)));
        return sb.toString();
    }

    public static String unreachableFa() {
        return "بررسی به‌روزرسانی ممکن نشد؛ اینترنت یا دسترسی به GitHub "
                + "را بررسی کن. اگر خواستی، تازه‌ترین نسخه را دستی از "
                + "صفحه انتشار دانلود کن:";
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
