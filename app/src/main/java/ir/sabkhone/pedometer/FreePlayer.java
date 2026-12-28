package ir.sabkhone.pedometer;

/** Free legal music/podcast entry (v0.1.51): a link hub to services
 *  whose free tier / free-license catalog is legal to listen to.
 *  The app itself streams nothing and bundles no audio: tapping a
 *  row opens that service in the browser/app, where its own account
 *  and terms apply. No pirated streams, ever. Pure data, tested. */
public final class FreePlayer {
    private FreePlayer() {}

    public static final class Source {
        public final String labelFa;
        public final String descFa;
        public final String url;
        Source(String labelFa, String descFa, String url) {
            this.labelFa = labelFa;
            this.descFa = descFa;
            this.url = url;
        }
    }

    public static final Source[] SOURCES = {
        new Source("🎵 جامندو — موسیقی رایگان",
                "آهنگ‌های رایگان با مجوز آزاد، بدون حساب هم پخش می‌شود",
                "https://www.jamendo.com/explore"),
        new Source("🎙️ کست‌باکس — پادکست رایگان",
                "پادکست‌های فارسی و انگلیسی، نسخه رایگان دارد",
                "https://castbox.fm/"),
        new Source("📻 آرشیو اینترنت — صدای رایگان",
                "موسیقی و کتاب صوتی قدیمی و آزاد",
                "https://archive.org/details/audio"),
        new Source("🎧 اسپاتیفای — نسخه رایگان",
                "با حساب رایگان و تبلیغ، اگر در کشورت در دسترس باشد",
                "https://open.spotify.com/"),
        new Source("▶️ یوتیوب موزیک — نسخه رایگان",
                "با حساب گوگل و تبلیغ پخش می‌شود",
                "https://music.youtube.com/"),
    };

    /** Honest caption: links only, nothing plays inside the app,
     *  availability depends on the service and the network. */
    public static String captionFa() {
        return "این‌ها لینک سرویس‌های رایگان و قانونی‌اند؛ پخش داخل "
                + "برنامه نیست و با زدن هر کدام، همان سرویس در مرورگر "
                + "یا برنامه خودش باز می‌شود. بعضی‌ها حساب رایگان "
                + "می‌خواهند و ممکن است روی بعضی اینترنت‌ها باز نشوند. "
                + "قدم‌شمار هیچ آهنگی ذخیره یا پخش نمی‌کند.";
    }

    public static String headerFa() {
        return "🎧 موسیقی و پادکست رایگان";
    }
}
