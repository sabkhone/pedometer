package ir.sabkhone.pedometer;

/**
 * Motivational quotes for the splash screen: bundled Persian set only,
 * fully offline. (Until v0.1.15 an English ZenQuotes fetch was cached and
 * shown on alternate launches; Pouria objected 2026-12-28 — quotes must be
 * Persian — so the network fetch was removed entirely.)
 * Attribution only where the saying is well-known and certain; the rest
 * are original walking/health lines with no author.
 */
public final class Quotes {
    private Quotes() {}

    public static final class Quote {
        public final String text;
        public final String author; // may be empty
        public Quote(String text, String author) {
            this.text = text == null ? "" : text.trim();
            this.author = author == null ? "" : author.trim();
        }
    }

    private static final Quote[] PERSIAN = {
        new Quote("تو پای به راه در نه و هیچ مپرس؛ خود راه بگویدت که چون باید رفت.", "عطار"),
        new Quote("به راه بادیه رفتن به از نشستن باطل؛ و گر مراد نیابم به قدر وسع بکوشم.", "سعدی"),
        new Quote("دست از طلب ندارم تا کام من برآید.", "حافظ"),
        new Quote("زندگی یعنی حرکت؛ هر روز یک قدم جلوتر از دیروز.", ""),
        new Quote("قله‌ها را قدم‌های کوچک فتح می‌کنند، نه پرش‌های بزرگ.", ""),
        new Quote("امروز همان روزی است که دیروز منتظرش بودی؛ راه بیفت.", ""),
        new Quote("هر قدم، تو را به نسخهٔ بهتر خودت نزدیک‌تر می‌کند.", ""),
        new Quote("بدن سالم، خانهٔ روح سالم است؛ هر قدم یک سرمایه‌گذاری است.", ""),
        new Quote("سلامتی تاجی است بر سر انسان سالم که فقط بیمار آن را می‌بیند.", ""),
        new Quote("راه هزار فرسنگی با یک قدم آغاز می‌شود.", ""),
        new Quote("آهسته و پیوسته برو؛ رسیدن، کارِ ادامه دادن است.", ""),
        new Quote("بهترین زمان شروع دیروز بود؛ دومین بهترین زمان، همین امروز است.", ""),
        new Quote("قدم‌های امروز، خاطرهٔ سلامتی فرداست.", ""),
        new Quote("خستگی راه را با نشستن درمان نکن؛ با قدم بعدی درمان کن.", ""),
        new Quote("هر صبح یک فرصت تازه است برای اینکه از دیروز بهتر باشی.", ""),
        new Quote("پیاده‌روی، ارزان‌ترین داروی دنیا و بی‌عارضه‌ترین آن است.", ""),
        new Quote("هدف بزرگ را به قدم‌های کوچک تقسیم کن؛ بعد فقط قدم بعدی را بردار.", ""),
        new Quote("کسی که هر روز کمی جلو می‌رود، از کسی که گاهی می‌دود جلوتر است.", ""),
        new Quote("بدنت تنها خانه‌ای است که همیشه در آن زندگی می‌کنی؛ از آن مراقبت کن.", ""),
        new Quote("انگیزه شروع می‌کند، عادت ادامه می‌دهد؛ امروز عادت بساز.", ""),
        new Quote("قدم بزن، نفس بکش، لبخند بزن؛ همین سه‌تا خیلی کارها می‌کند.", ""),
        new Quote("هیچ روزی آن‌قدر شلوغ نیست که ده دقیقه پیاده‌روی در آن جا نشود.", ""),
        new Quote("به خودت قول داده‌ای؛ قدم بعدی را برای همان قول بردار.", ""),
        new Quote("سلامتی را نمی‌شود خرید، ولی می‌شود هر روز قدم‌به‌قدم ساخت.", ""),
    };

    /** Deterministic pick from the bundled Persian set (day + launch vary it). */
    public static Quote persianForDay(long epochDay) {
        int i = (int) Math.floorMod(epochDay, PERSIAN.length);
        return PERSIAN[i];
    }

    public static Quote choose(long launchCount, long epochDay) {
        return persianForDay(epochDay + launchCount);
    }

    public static int persianCount() { return PERSIAN.length; }

    /** All bundled quotes (for tests: every one must be Persian). */
    public static Quote[] all() { return PERSIAN.clone(); }
}
