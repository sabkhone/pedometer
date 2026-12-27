package ir.sabkhone.pedometer;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.util.Base64;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;

/** Google sign-in + Drive appDataFolder backup via OAuth 2.0 (PKCE, REST).
 *
 *  HONEST LIMIT: this cannot work until the app is registered in the owner's
 *  Google Cloud console (OAuth client for Android with package
 *  ir.sabkhone.pedometer + the signing SHA-1, Drive API enabled) and the
 *  client ID is put in CLIENT_ID below. Until then isConfigured() is false
 *  and the UI says so plainly instead of faking a sign-in. The app is fully
 *  usable without Google; local backup export/import always works. */
public final class GoogleAuth {
    private GoogleAuth() {}

    // ===== تنظیم ورود گوگل (تنها جای تغییر) =====
    public static final String CLIENT_ID = ""; // e.g. "1234567890-abc.apps.googleusercontent.com"
    // =============================================

    private static final String REDIRECT = "ir.sabkhone.pedometer:/oauth2redirect";
    private static final String SCOPE = "openid email profile https://www.googleapis.com/auth/drive.appdata";
    private static String codeVerifier;

    public static boolean isConfigured() { return CLIENT_ID != null && !CLIENT_ID.isEmpty(); }

    /** Plain-language explanation shown in settings (Pouria asked what
     *  Google sign-in even means / whether it asks many questions). */
    public static String explanationFa() {
        return "ورود با گوگل یعنی برنامه از خود گوگل می‌پرسد «این کاربر کیست؟»؛ "
                + "فقط حسابت را از فهرست انتخاب می‌کنی و اجازه می‌دهی فایل پشتیبان "
                + "در گوگل‌درایو خودت ذخیره شود. رمزت را داخل برنامه نمی‌نویسی و "
                + "برنامه رمزت را نمی‌بیند. کاملاً اختیاری است؛ بدون آن هم قدم‌شمار "
                + "و پشتیبان فایلی روی گوشی کار می‌کنند.";
    }

    public static String activationStepsFa() {
        return explanationFa() + "\n\n"
                + "ورود با گوگل هنوز فعال نیست.\n\n"
                + "برای فعال شدنش باید این برنامه در کنسول گوگل کلاود صاحبش ثبت شود:\n"
                + "۱) ساخت پروژه و فعال‌کردن Drive API\n"
                + "۲) ساخت OAuth Client از نوع Android با پکیج ir.sabkhone.pedometer و اثر انگشت SHA-1 کلید امضا\n"
                + "۳) گذاشتن Client ID در کد برنامه\n\n"
                + "تا آن موقع برنامه بدون گوگل کامل کار می‌کند و پشتیبان‌گیری روی فایل (دکمه پشتیبان) فعال است. "
                + "بعد از فعال‌سازی، دکمه پشتیبان در گوگل‌درایو نسخه را در پوشه خصوصی خود برنامه (appDataFolder) می‌گذارد.";
    }

    /** Launch browser-based Google sign-in (only when configured). */
    public static void startSignIn(Context ctx) {
        byte[] rnd = new byte[32];
        new SecureRandom().nextBytes(rnd);
        codeVerifier = b64(rnd);
        String challenge;
        try {
            challenge = b64(MessageDigest.getInstance("SHA-256")
                    .digest(codeVerifier.getBytes(StandardCharsets.US_ASCII)));
        } catch (Exception e) { challenge = codeVerifier; }
        String url = "https://accounts.google.com/o/oauth2/v2/auth"
                + "?client_id=" + enc(CLIENT_ID)
                + "&redirect_uri=" + enc(REDIRECT)
                + "&response_type=code"
                + "&scope=" + enc(SCOPE)
                + "&code_challenge=" + enc(challenge)
                + "&code_challenge_method=S256";
        ctx.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
    }

    /** Exchange auth code for access token (background thread). */
    public static String exchangeCode(String code) throws Exception {
        String body = "code=" + enc(code)
                + "&client_id=" + enc(CLIENT_ID)
                + "&redirect_uri=" + enc(REDIRECT)
                + "&grant_type=authorization_code"
                + "&code_verifier=" + enc(codeVerifier == null ? "" : codeVerifier);
        String resp = post("https://oauth2.googleapis.com/token", body,
                "application/x-www-form-urlencoded", null);
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("\"access_token\"\\s*:\\s*\"([^\"]+)\"").matcher(resp);
        if (!m.find()) throw new Exception("توکن گرفته نشد");
        return m.group(1);
    }

    // ---------- Google profile photo (shown on the profile page header) ----------
    /** Cached photo file in internal storage; delete-all-data removes it,
     *  and it is never included in the JSON backup. */
    public static java.io.File profilePhotoFile(Context ctx) {
        return new java.io.File(ctx.getFilesDir(), "google-profile.jpg");
    }

    /** Pure: extract the "picture" URL from an OpenID userinfo JSON body.
     *  Returns null when absent or not an https URL (fallback photo stays). */
    public static String parsePictureUrl(String userinfoJson) {
        if (userinfoJson == null) return null;
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("\"picture\"\\s*:\\s*\"([^\"]+)\"").matcher(userinfoJson);
        if (!m.find()) return null;
        String url = m.group(1).replace("\\/", "/");
        return url.startsWith("https://") ? url : null;
    }

    /** Pure decision: use the cached Google photo only when it exists and
     *  has content; otherwise the bundled default profile photo. */
    public static boolean useCachedPhoto(java.io.File f) {
        return f != null && f.isFile() && f.length() > 0;
    }

    /** After sign-in: fetch userinfo, and if the account has a photo,
     *  download it (https only, size-capped, timed out) into internal
     *  storage. Any failure keeps the default photo. Background thread. */
    public static boolean fetchProfilePhoto(String accessToken, java.io.File dest) {
        try {
            HttpURLConnection c = (HttpURLConnection) new URL(
                    "https://openidconnect.googleapis.com/v1/userinfo").openConnection();
            c.setRequestProperty("Authorization", "Bearer " + accessToken);
            c.setConnectTimeout(8000); c.setReadTimeout(8000);
            if (c.getResponseCode() >= 400) return false;
            StringBuilder sb = new StringBuilder();
            try (BufferedReader r = new BufferedReader(new InputStreamReader(
                    c.getInputStream(), StandardCharsets.UTF_8))) {
                String line; while ((line = r.readLine()) != null) sb.append(line);
            }
            String url = parsePictureUrl(sb.toString());
            if (url == null) return false;
            HttpURLConnection img = (HttpURLConnection) new URL(url).openConnection();
            img.setConnectTimeout(8000); img.setReadTimeout(8000);
            if (img.getResponseCode() >= 400) return false;
            java.io.File tmp = new java.io.File(dest.getParentFile(), dest.getName() + ".tmp");
            long total = 0;
            try (java.io.InputStream in = img.getInputStream();
                 OutputStream os = new java.io.FileOutputStream(tmp)) {
                byte[] buf = new byte[8192]; int n;
                while ((n = in.read(buf)) > 0) {
                    total += n;
                    if (total > 512 * 1024) { tmp.delete(); return false; }
                    os.write(buf, 0, n);
                }
            }
            if (total == 0) { tmp.delete(); return false; }
            if (dest.exists()) dest.delete();
            return tmp.renameTo(dest);
        } catch (Exception e) { return false; }
    }

    /** Upload backup JSON to Drive appDataFolder (background thread). */
    public static void uploadBackup(String accessToken, String json) throws Exception {
        String boundary = "pedometer-boundary";
        String meta = "{\"name\":\"pedometer-backup.json\",\"parents\":[\"appDataFolder\"]}";
        String body = "--" + boundary + "\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n"
                + meta + "\r\n--" + boundary + "\r\nContent-Type: application/json\r\n\r\n"
                + json + "\r\n--" + boundary + "--";
        post("https://www.googleapis.com/upload/drive/v3/files?uploadType=multipart",
                body, "multipart/related; boundary=" + boundary, accessToken);
    }

    private static String post(String url, String body, String contentType, String token)
            throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setRequestMethod("POST");
        c.setDoOutput(true);
        c.setRequestProperty("Content-Type", contentType);
        if (token != null) c.setRequestProperty("Authorization", "Bearer " + token);
        try (OutputStream os = c.getOutputStream()) {
            os.write(body.getBytes(StandardCharsets.UTF_8));
        }
        int code = c.getResponseCode();
        BufferedReader r = new BufferedReader(new InputStreamReader(
                code < 400 ? c.getInputStream() : c.getErrorStream(), StandardCharsets.UTF_8));
        StringBuilder sb = new StringBuilder();
        String line;
        while ((line = r.readLine()) != null) sb.append(line);
        if (code >= 400) throw new Exception("خطای سرور گوگل: " + code);
        return sb.toString();
    }

    private static String b64(byte[] b) {
        return Base64.encodeToString(b, Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING);
    }

    private static String enc(String s) {
        try { return URLEncoder.encode(s, "UTF-8"); } catch (Exception e) { return s; }
    }
}
