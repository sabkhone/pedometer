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

    // Iran-accessible sources first (v0.1.52): Iranian services that
    // work under ordinary filtering lead; foreign ones that may not
    // open on some networks are labelled honestly. Radio Farda is
    // deliberately absent: its site is blocked in Iran.
    public static final Source[] SOURCES = {
        new Source("🎙️ شنوتو — پادکست فارسی",
                "پادکست و کتاب صوتی فارسی، بخش رایگان دارد و در ایران باز می‌شود",
                "https://shenoto.com/"),
        new Source("🎵 آپارات — موسیقی و کلیپ",
                "سرویس ایرانی اشتراک ویدئو؛ آهنگ و کلیپ رایگان دارد",
                "https://www.aparat.com/"),
        new Source("🎬 نماشا — موسیقی و کلیپ",
                "سرویس ایرانی اشتراک ویدئو؛ آهنگ و کلیپ رایگان دارد",
                "https://www.namasha.com/"),
        new Source("🎧 کست‌باکس — پادکست رایگان",
                "پادکست فارسی و انگلیسی، نسخه رایگان دارد؛ ممکن است روی بعضی اینترنت‌ها باز نشود",
                "https://castbox.fm/"),
        new Source("🎵 جامندو — موسیقی رایگان",
                "آهنگ‌های رایگان با مجوز آزاد؛ ممکن است روی بعضی اینترنت‌ها باز نشود",
                "https://www.jamendo.com/explore"),
    };

    // Audiobook section (v0.1.53): Iranian legal sources first.
    // Fidibo/Navar are mostly paid — labelled honestly as free
    // samples only. LibriVox is public-domain but foreign, so it
    // carries the may-not-open label.
    public static final Source[] AUDIOBOOK_SOURCES = {
        new Source("📚 شنوتو — کتاب صوتی",
                "کتاب صوتی و پادکست فارسی، بخش رایگان دارد و در ایران باز می‌شود",
                "https://shenoto.com/"),
        new Source("📖 طاقچه — کتاب‌های رایگان",
                "کتاب الکترونیکی و صوتی؛ هزاران عنوان رایگان قانونی دارد",
                "https://taaghche.com/"),
        new Source("🎙️ ایران‌صدا — کتاب گویا",
                "رادیو اینترنتی رسمی ایران؛ کتاب‌های گویای فارسی رایگان",
                "https://book.iranseda.ir/"),
        new Source("📚 فیدیبو — کتاب صوتی",
                "بیشتر کتاب‌هایش پولی‌اند؛ نمونه و بخش رایگان هم دارد",
                "https://fidibo.com/landing/audiobook"),
        new Source("🎧 نوار — کتاب صوتی",
                "بیشتر کتاب‌هایش پولی‌اند؛ نمونه و بخش رایگان هم دارد",
                "https://www.navaar.ir/"),
        new Source("🌍 لیبری‌واکس — کتاب صوتی کلاسیک",
                "کتاب‌های کلاسیک انگلیسی با مجوز عمومی و رایگان؛ ممکن است روی بعضی اینترنت‌ها باز نشود",
                "https://librivox.org/"),
    };

    public static String audiobookHeaderFa() {
        return "📚 کتاب صوتی";
    }

    /** Honest caption (v0.1.55): podcasts above play inside the
     *  app; the rows below are external service links. */
    public static String captionFa() {
        return "سرویس‌های ایرانی اول آمده‌اند تا در ایران باز شوند. "
                + "پادکست‌های بالای کارت همین‌جا در برنامه پخش می‌شوند؛ "
                + "این کاشی‌ها لینک سرویس‌های رایگان و قانونی‌اند و با "
                + "زدن هر کاشی، همان سرویس در مرورگر یا برنامه خودش باز "
                + "می‌شود. بعضی‌ها حساب رایگان می‌خواهند و ممکن است روی "
                + "بعضی اینترنت‌ها باز نشوند.";
    }

    public static String headerFa() {
        return "🎧 موسیقی، پادکست و کتاب صوتی رایگان";
    }
}
