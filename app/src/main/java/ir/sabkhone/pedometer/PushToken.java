package ir.sabkhone.pedometer;

import android.content.Context;
import android.content.SharedPreferences;

import java.io.File;

/** Remote push (FCM) readiness — honest stub.
 *  Local notifications (goal, record, streak, reminder, quote) need NO
 *  token and work fully offline; they are already implemented.
 *  Remote push needs a free Firebase project: create it in Firebase
 *  console, register package ir.sabkhone.pedometer, download
 *  google-services.json into the project, add Firebase Messaging
 *  dependency, then registration returns a real FCM token to display
 *  here. Until then NO token exists and none is invented. */
public final class PushToken {
    private PushToken() {}

    // TODO(firebase): set true only after google-services.json + FCM
    // dependency are added and token registration is wired.
    public static final boolean FIREBASE_CONFIGURED = false;

    public static String statusFa(Context ctx) {
        if (!FIREBASE_CONFIGURED)
            return "پوش از راه دور هنوز فعال نیست: پروژه رایگان Firebase لازم است. "
                    + "اعلان‌های هدف، رکورد، زنجیره و یادآوری روی خود گوشی و بدون توکن کار می‌کنند.";
        String token = savedToken(ctx);
        return token.isEmpty() ? "در حال گرفتن توکن پوش…" : "توکن پوش: " + token;
    }

    public static String savedToken(Context ctx) {
        SharedPreferences prefs = ctx.getSharedPreferences("pedometer", Context.MODE_PRIVATE);
        return prefs.getString("fcm_token", "");
    }

    /** Called by the future FCM service when Firebase delivers a token. */
    public static void saveToken(Context ctx, String token) {
        if (token == null || token.isEmpty()) return;
        ctx.getSharedPreferences("pedometer", Context.MODE_PRIVATE).edit()
                .putString("fcm_token", token).apply();
    }

    public static boolean configFilePresent(Context ctx) {
        return new File(ctx.getFilesDir(), "google-services.json").exists();
    }
}
