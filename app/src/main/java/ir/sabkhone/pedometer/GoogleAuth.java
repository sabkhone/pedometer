package ir.sabkhone.pedometer;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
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
 *  Registered 2026-12-27 in the owner's Google Cloud console (project
 *  pedometer-519019, Drive API enabled, consent External/Testing, Android
 *  OAuth client for ir.sabkhone.pedometer + signing SHA-1). While the
 *  consent screen is in Testing, only test users added in the console can
 *  sign in; everyone else gets Google's refusal, which the UI reports in
 *  plain Persian. The app is fully usable without Google; local backup
 *  export/import always works.
 *
 *  Stored on-device only (app-private prefs, never in the JSON backup,
 *  cleared by delete-all-data and by sign-out): signed-in flag, account
 *  name/email, refresh token, offline choice, cached profile photo file.
 *  Tokens are never logged. */
public final class GoogleAuth {
    private GoogleAuth() {}

    // ===== تنظیم ورود گوگل (تنها جای تغییر) =====
    public static final String CLIENT_ID =
            "1057610185113-lenrkrgu35hq4bngtlv3g9bkirf4hirp.apps.googleusercontent.com";
    // =============================================

    private static final String REDIRECT = "ir.sabkhone.pedometer:/oauth2redirect";
    private static final String SCOPE = "openid email profile https://www.googleapis.com/auth/drive.appdata";
    private static final String PREFS = "pedometer";
    static final String KEY_SIGNED_IN = "google_signed_in";
    static final String KEY_NAME = "google_name";
    static final String KEY_EMAIL = "google_email";
    static final String KEY_REFRESH = "google_refresh_token";
    static final String KEY_OFFLINE = "google_offline_chosen";
    static final String KEY_VERIFIER = "google_code_verifier";

    public static boolean isConfigured() { return CLIENT_ID != null && !CLIENT_ID.isEmpty(); }

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    // ---------- account state (persisted, app-private) ----------
    public static boolean isSignedIn(Context ctx) {
        return prefs(ctx).getBoolean(KEY_SIGNED_IN, false);
    }
    public static String accountName(Context ctx) {
        return prefs(ctx).getString(KEY_NAME, "");
    }
    public static String accountEmail(Context ctx) {
        return prefs(ctx).getString(KEY_EMAIL, "");
    }
    public static boolean offlineChosen(Context ctx) {
        return prefs(ctx).getBoolean(KEY_OFFLINE, false);
    }
    public static void setOfflineChosen(Context ctx) {
        prefs(ctx).edit().putBoolean(KEY_OFFLINE, true).apply();
    }
    static boolean hasRefreshToken(Context ctx) {
        String t = prefs(ctx).getString(KEY_REFRESH, "");
        return t != null && !t.isEmpty();
    }

    /** What the home screen shows about Google (user's design 2026-12-27):
     *  signed in -> nothing; chose offline -> small corner chip; otherwise
     *  the sign-in card. Pure, unit-tested. */
    public enum HomePrompt { CARD, CHIP, NONE }
    public static HomePrompt homePrompt(boolean signedIn, boolean offlineChosen) {
        if (signedIn) return HomePrompt.NONE;
        return offlineChosen ? HomePrompt.CHIP : HomePrompt.CARD;
    }

    /** Sign out: forget account, tokens and photo; the home card returns. */
    public static void signOut(Context ctx) {
        prefs(ctx).edit()
                .remove(KEY_SIGNED_IN).remove(KEY_NAME).remove(KEY_EMAIL)
                .remove(KEY_REFRESH).remove(KEY_OFFLINE).remove(KEY_VERIFIER)
                .apply();
        profilePhotoFile(ctx).delete();
    }

    /** Plain-language explanation shown in settings (Pouria asked what
     *  Google sign-in even means / whether it asks many questions). */
    public static String explanationFa() {
        return "ورود با گوگل یعنی برنامه از خود گوگل می‌پرسد «این کاربر کیست؟»؛ "
                + "فقط حسابت را از فهرست انتخاب می‌کنی و اجازه می‌دهی فایل پشتیبان "
                + "در گوگل‌درایو خودت ذخیره شود. رمزت را داخل برنامه نمی‌نویسی و "
                + "برنامه رمزت را نمی‌بیند. کاملاً اختیاری است؛ بدون آن هم قدم‌شمار "
                + "و پشتیبان فایلی روی گوشی کار می‌کنند.";
    }

    /** Short home-card text. No developer jargon for end users, ever
     *  (Pouria caught console steps in the UI, 2026-12-27). */
    public static String homeCardFa() {
        return "با ورود به گوگل، پشتیبان قدم‌هایت در گوگل‌درایو خودت ذخیره "
                + "می‌شود و اگر حسابت عکس داشته باشد بالای صفحه پروفایل می‌نشیند. "
                + "رمزت را برنامه نمی‌بیند و بدون گوگل هم برنامه کامل کار می‌کند.";
    }

    /** Pure: auth URL. access_type=offline asks Google for a refresh token
     *  so the Drive backup button works later without signing in again;
     *  prompt=consent (only when we have no refresh token yet) makes Google
     *  actually issue one. */
    public static String authUrl(String challenge, boolean needConsentPrompt) {
        return "https://accounts.google.com/o/oauth2/v2/auth"
                + "?client_id=" + enc(CLIENT_ID)
                + "&redirect_uri=" + enc(REDIRECT)
                + "&response_type=code"
                + "&scope=" + enc(SCOPE)
                + "&access_type=offline"
                + (needConsentPrompt ? "&prompt=consent" : "")
                + "&code_challenge=" + enc(challenge)
                + "&code_challenge_method=S256";
    }

    /** Launch browser-based Google sign-in. The PKCE verifier is persisted
     *  (commit, not apply) before leaving, so it survives the process being
     *  killed while the browser is in front. */
    public static void startSignIn(Context ctx) {
        byte[] rnd = new byte[32];
        new SecureRandom().nextBytes(rnd);
        String verifier = b64(rnd);
        prefs(ctx).edit().putString(KEY_VERIFIER, verifier).commit();
        String challenge;
        try {
            challenge = b64(MessageDigest.getInstance("SHA-256")
                    .digest(verifier.getBytes(StandardCharsets.US_ASCII)));
        } catch (Exception e) { challenge = verifier; }
        ctx.startActivity(new Intent(Intent.ACTION_VIEW,
                Uri.parse(authUrl(challenge, !hasRefreshToken(ctx)))));
    }

    /** Pure: [accessToken, refreshTokenOrNull] from a token-endpoint body. */
    public static String[] parseTokenResponse(String json) {
        return new String[]{jsonString(json, "access_token"),
                jsonString(json, "refresh_token")};
    }

    /** Exchange auth code for tokens; stores the refresh token when Google
     *  sends one. Background thread. */
    public static String exchangeCode(Context ctx, String code) throws Exception {
        String verifier = prefs(ctx).getString(KEY_VERIFIER, "");
        String body = "code=" + enc(code)
                + "&client_id=" + enc(CLIENT_ID)
                + "&redirect_uri=" + enc(REDIRECT)
                + "&grant_type=authorization_code"
                + "&code_verifier=" + enc(verifier == null ? "" : verifier);
        String resp = post("https://oauth2.googleapis.com/token", body,
                "application/x-www-form-urlencoded", null);
        prefs(ctx).edit().remove(KEY_VERIFIER).apply();
        String[] tokens = parseTokenResponse(resp);
        if (tokens[0] == null) throw new Exception("no access token");
        if (tokens[1] != null && !tokens[1].isEmpty())
            prefs(ctx).edit().putString(KEY_REFRESH, tokens[1]).apply();
        return tokens[0];
    }

    /** Fresh access token from the stored refresh token, or null when we
     *  have none (caller falls back to sign-in). Background thread. */
    public static String refreshAccessToken(Context ctx) throws Exception {
        String refresh = prefs(ctx).getString(KEY_REFRESH, "");
        if (refresh == null || refresh.isEmpty()) return null;
        String body = "client_id=" + enc(CLIENT_ID)
                + "&grant_type=refresh_token"
                + "&refresh_token=" + enc(refresh);
        String resp = post("https://oauth2.googleapis.com/token", body,
                "application/x-www-form-urlencoded", null);
        String[] tokens = parseTokenResponse(resp);
        if (tokens[0] == null) throw new Exception("no access token");
        if (tokens[1] != null && !tokens[1].isEmpty())
            prefs(ctx).edit().putString(KEY_REFRESH, tokens[1]).apply();
        return tokens[0];
    }

    /** Pure: plain Persian for an OAuth error redirect parameter. While the
     *  consent screen is in Testing, non-test users land here too. */
    public static String oauthErrorFa(String error) {
        if ("access_denied".equals(error))
            return "ورود با گوگل لغو شد یا اجازه داده نشد؛ هر وقت خواستی دوباره بزن. "
                    + "برنامه بدون گوگل هم کامل کار می‌کند.";
        return "ورود با گوگل انجام نشد؛ ممکن است این حساب هنوز اجازه ورود به "
                + "برنامه را نداشته باشد. برنامه بدون گوگل هم کامل کار می‌کند.";
    }

    /** Pure: plain Persian category for a sign-in/backup failure. Raw
     *  codes and exception text never reach the user. */
    public static String failureFa(Throwable e) {
        String n = e == null ? "" : e.getClass().getName();
        if (n.contains("UnknownHost") || n.contains("ConnectException")
                || n.contains("SocketTimeout") || n.contains("NoRouteToHost"))
            return "به گوگل وصل نشد؛ اینترنت گوشی را بررسی کن و دوباره بزن.";
        String m = e == null || e.getMessage() == null ? "" : e.getMessage();
        if (m.contains("400") || m.contains("401") || m.contains("403"))
            return "گوگل اجازه نداد؛ ممکن است این حساب هنوز اجازه ورود به برنامه "
                    + "را نداشته باشد، یا اجازه قبلی پس گرفته شده باشد. "
                    + "یک بار از حساب خارج شو و دوباره وارد شو.";
        return "ورود با گوگل انجام نشد؛ کمی بعد دوباره بزن. "
                + "برنامه بدون گوگل هم کامل کار می‌کند.";
    }

    // ---------- userinfo: name / email / picture ----------
    /** Pure: [name, email, pictureUrl] from an OpenID userinfo JSON body;
     *  missing fields come back empty/null, picture https-only. */
    public static String[] parseUserinfo(String json) {
        String name = jsonString(json, "name");
        String email = jsonString(json, "email");
        return new String[]{name == null ? "" : name,
                email == null ? "" : email, parsePictureUrl(json)};
    }

    /** Pure: extract the "picture" URL from an OpenID userinfo JSON body.
     *  Returns null when absent or not an https URL (fallback photo stays). */
    public static String parsePictureUrl(String userinfoJson) {
        String url = jsonString(userinfoJson, "picture");
        return url != null && url.startsWith("https://") ? url : null;
    }

    /** Minimal JSON string extraction with \\uXXXX and escape handling. */
    static String jsonString(String json, String key) {
        if (json == null) return null;
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("\"" + key + "\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\])*)\"")
                .matcher(json);
        if (!m.find()) return null;
        String s = m.group(1);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\\' && i + 1 < s.length()) {
                char n = s.charAt(++i);
                if (n == 'u' && i + 4 < s.length()) {
                    try {
                        sb.append((char) Integer.parseInt(s.substring(i + 1, i + 5), 16));
                        i += 4;
                    } catch (NumberFormatException e) { sb.append('u'); }
                } else if (n == 'n') sb.append('\n');
                else if (n == 't') sb.append('\t');
                else sb.append(n); // \" \\ \/ and anything else, literally
            } else sb.append(c);
        }
        return sb.toString();
    }

    /** Fetch userinfo and remember the account on-device. Returns
     *  [name, email, pictureUrl]. Background thread. */
    public static String[] fetchAndStoreAccount(Context ctx, String accessToken)
            throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(
                "https://openidconnect.googleapis.com/v1/userinfo").openConnection();
        c.setRequestProperty("Authorization", "Bearer " + accessToken);
        c.setConnectTimeout(8000); c.setReadTimeout(8000);
        int code = c.getResponseCode();
        if (code >= 400) throw new Exception("userinfo HTTP " + code);
        StringBuilder sb = new StringBuilder();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(
                c.getInputStream(), StandardCharsets.UTF_8))) {
            String line; while ((line = r.readLine()) != null) sb.append(line);
        }
        String[] info = parseUserinfo(sb.toString());
        prefs(ctx).edit()
                .putBoolean(KEY_SIGNED_IN, true)
                .putString(KEY_NAME, info[0])
                .putString(KEY_EMAIL, info[1])
                .remove(KEY_OFFLINE)
                .apply();
        return info;
    }

    // ---------- Google profile photo (shown on the profile page header) ----------
    /** Cached photo file in internal storage; delete-all-data and sign-out
     *  remove it, and it is never included in the JSON backup. */
    public static java.io.File profilePhotoFile(Context ctx) {
        return new java.io.File(ctx.getFilesDir(), "google-profile.jpg");
    }

    /** Pure decision: use the cached Google photo only when it exists and
     *  has content; otherwise the bundled default profile photo. */
    public static boolean useCachedPhoto(java.io.File f) {
        return f != null && f.isFile() && f.length() > 0;
    }

    /** Download the account photo (https only, size-capped, timed out) into
     *  internal storage. Any failure keeps the default photo.
     *  Background thread. */
    public static boolean downloadProfilePhoto(String url, java.io.File dest) {
        if (url == null || !url.startsWith("https://")) return false;
        try {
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
        c.setConnectTimeout(10000); c.setReadTimeout(15000);
        if (token != null) c.setRequestProperty("Authorization", "Bearer " + token);
        try (OutputStream os = c.getOutputStream()) {
            os.write(body.getBytes(StandardCharsets.UTF_8));
        }
        int code = c.getResponseCode();
        java.io.InputStream stream = code < 400 ? c.getInputStream() : c.getErrorStream();
        StringBuilder sb = new StringBuilder();
        if (stream != null) {
            try (BufferedReader r = new BufferedReader(new InputStreamReader(
                    stream, StandardCharsets.UTF_8))) {
                String line;
                while ((line = r.readLine()) != null) sb.append(line);
            }
        }
        // status only in the message: error bodies may echo request details
        if (code >= 400) throw new Exception("google HTTP " + code);
        return sb.toString();
    }

    private static String b64(byte[] b) {
        return Base64.encodeToString(b, Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING);
    }

    private static String enc(String s) {
        try { return URLEncoder.encode(s, "UTF-8"); } catch (Exception e) { return s; }
    }
}
