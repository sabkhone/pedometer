package ir.sabkhone.pedometer;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/** «🐞 گزارش خطا» file (v0.1.46, owner request): the diagnostics log
 *  travels as an obscured file — readable text is XOR-scrambled and
 *  Base64-wrapped, with a SHA-256 hash line so tampering/truncation is
 *  visible. Only we can read it back (decode below); to anyone else it
 *  is meaningless characters, like the hashed changelog (v0.1.45).
 *  This is obfuscation, not strong encryption — stated honestly.
 *  Pure logic, unit-tested. The app has no mail server or account, so
 *  sending is via the user's own email/messenger share sheet; nothing
 *  is auto-sent behind the user's back. */
public final class BugReport {
    private BugReport() {}

    private static final String MAGIC = "PEDOMETER-BUG-REPORT v1";
    private static final byte[] KEY = keyBytes();

    private static byte[] keyBytes() {
        try {
            return MessageDigest.getInstance("SHA-256").digest(
                    "sabkhone-pedometer-bug-report".getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            return "sabkhone".getBytes(StandardCharsets.UTF_8);
        }
    }

    /** File name: version + short hash, ASCII/MediaStore-safe. */
    public static String fileName(String version, String report) {
        String v = version == null ? "0" : version.replaceAll("[^0-9.]", "");
        if (v.isEmpty()) v = "0";
        return "pedometer-bug-" + v + "-" + Changelog.hashCode12(report) + ".txt";
    }

    /** Build the obscured file content from the readable report. */
    public static String encode(String report, String version, long epochMs) {
        String body = report == null ? "" : report;
        byte[] raw = body.getBytes(StandardCharsets.UTF_8);
        byte[] scrambled = new byte[raw.length];
        for (int i = 0; i < raw.length; i++)
            scrambled[i] = (byte) (raw[i] ^ KEY[i % KEY.length]);
        String b64 = b64Encode(scrambled);
        return MAGIC + "\n"
                + "version: " + (version == null ? "" : version) + "\n"
                + "time: " + epochMs + "\n"
                + "sha256: " + sha256Hex(body) + "\n"
                + "----\n" + b64 + "\n";
    }

    /** Read an obscured file back (our side). Returns null when the
     *  file is not ours or the hash does not match. */
    public static String decode(String content) {
        if (content == null || !content.startsWith(MAGIC)) return null;
        String hash = null;
        int sep = content.indexOf("\n----\n");
        if (sep < 0) return null;
        for (String line : content.substring(0, sep).split("\n"))
            if (line.startsWith("sha256: ")) hash = line.substring(8).trim();
        try {
            byte[] scrambled = b64Decode(content.substring(sep + 6));
            if (scrambled == null) return null;
            byte[] raw = new byte[scrambled.length];
            for (int i = 0; i < scrambled.length; i++)
                raw[i] = (byte) (scrambled[i] ^ KEY[i % KEY.length]);
            String body = new String(raw, StandardCharsets.UTF_8);
            return hash != null && hash.equals(sha256Hex(body)) ? body : null;
        } catch (Exception e) {
            return null;
        }
    }

    // Manual Base64 (java.util.Base64 needs API 26; minSdk is 24).
    private static final String B64 =
            "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";

    static String b64Encode(byte[] data) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < data.length; i += 3) {
            int b0 = data[i] & 0xff;
            int b1 = i + 1 < data.length ? data[i + 1] & 0xff : 0;
            int b2 = i + 2 < data.length ? data[i + 2] & 0xff : 0;
            sb.append(B64.charAt(b0 >> 2));
            sb.append(B64.charAt(((b0 & 3) << 4) | (b1 >> 4)));
            sb.append(i + 1 < data.length
                    ? B64.charAt(((b1 & 15) << 2) | (b2 >> 6)) : '=');
            sb.append(i + 2 < data.length ? B64.charAt(b2 & 63) : '=');
            if (sb.length() % 65 == 64) sb.append('\n');
        }
        return sb.toString();
    }

    static byte[] b64Decode(String text) {
        String clean = text.replaceAll("[^A-Za-z0-9+/=]", "");
        if (clean.length() % 4 != 0) return null;
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        for (int i = 0; i < clean.length(); i += 4) {
            int[] v = new int[4];
            for (int j = 0; j < 4; j++) {
                char c = clean.charAt(i + j);
                v[j] = c == '=' ? 0 : B64.indexOf(c);
                if (v[j] < 0) return null;
            }
            out.write((v[0] << 2) | (v[1] >> 4));
            if (clean.charAt(i + 2) != '=')
                out.write(((v[1] & 15) << 4) | (v[2] >> 2));
            if (clean.charAt(i + 3) != '=')
                out.write(((v[2] & 3) << 6) | v[3]);
        }
        return out.toByteArray();
    }

    static String sha256Hex(String text) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-256")
                    .digest(text.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : d) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (Exception e) {
            return "";
        }
    }

    /** Share text that rides with the file (plain Persian, no jargon). */
    public static String shareTextFa(String version) {
        return "گزارش خطای قدم‌شمار (نسخه " + Fa.digits(version == null ? "" : version)
                + ")";
    }

    public static String subjectFa(String version) {
        return "گزارش خطا قدم‌شمار " + (version == null ? "" : version);
    }

    /** One-click relay (v0.1.71): one tap posts ONE integrated
     *  report straight to the maker's relay — no share sheet, no
     *  separate parts, and the recipient address is never in the
     *  app; it lives only as a server-side secret on the relay. */
    public static final String RELAY_URL =
            "https://pedometer-bug.hariri-pouria.workers.dev/report";

    /** JSON body for the relay: version + the single report. */
    public static String payloadJson(String version, String report) {
        return "{\"version\":\"" + jsonEscape(version == null ? "" : version)
                + "\",\"report\":\""
                + jsonEscape(report == null ? "" : report) + "\"}";
    }

    static String jsonEscape(String s) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"': sb.append("\\\""); break;
                case '\\': sb.append("\\\\"); break;
                case '\n': sb.append("\\n"); break;
                case '\r': sb.append("\\r"); break;
                case '\t': sb.append("\\t"); break;
                default:
                    if (c < 0x20) sb.append(String.format("\\u%04x", (int) c));
                    else sb.append(c);
            }
        }
        return sb.toString();
    }

    public static String captionFa() {
        return "با یک لمس روی «گزارش خطا» گزارش برنامه همان‌جا برای"
                + " سازنده فرستاده می‌شود؛ لازم نیست برنامه دیگری باز کنی"
                + " یا چیزی انتخاب کنی.";
    }

    public static String sendingFa() {
        return "در حال فرستادن گزارش…";
    }

    public static String sentFa() {
        return "گزارش برای سازنده فرستاده شد ✅";
    }

    public static String failedFa() {
        return "گزارش فرستاده نشد؛ اینترنت را بررسی کن و دوباره بزن";
    }
}
