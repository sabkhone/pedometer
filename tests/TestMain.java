import ir.sabkhone.pedometer.*;

import java.util.*;

public class TestMain {
    static int passed = 0, failed = 0;

    static void check(String name, boolean ok) {
        if (ok) passed++; else { failed++; System.out.println("FAIL: " + name); }
    }

    static void near(String name, double got, double want, double tol) {
        check(name + " got=" + got + " want~" + want, Math.abs(got - want) <= tol);
    }

    public static void main(String[] args) {
        // --- profile / stride / calories ---
        Profile m = new Profile(true, 175, 75, 35);
        near("male stride", m.strideMeters(), 0.726, 0.002);
        Profile f = new Profile(false, 165, 60, 30);
        near("female stride", f.strideMeters(), 0.681, 0.002);
        near("10k distance km", m.distanceKm(10000), 7.26, 0.02);
        near("10k calories", m.calories(10000), 7.26 * 75 * 1.036, 2);
        check("heavier burns more", new Profile(true, 175, 100, 35).calories(10000)
                > m.calories(10000));
        check("zero steps zero cal", m.calories(0) == 0);
        check("valid profile", m.isValid());
        check("invalid height", !new Profile(true, 30, 75, 35).isValid());
        check("invalid age", !new Profile(true, 175, 75, 200).isValid());

        // --- dates ---
        check("epoch 1970", Stats.epochDay(1970, 1, 1) == 0);
        check("epoch 2026-12-27", Stats.epochDay(2026, 12, 27) == 20814);
        int[] c = Stats.civil(20814);
        check("civil roundtrip", c[0] == 2026 && c[1] == 12 && c[2] == 27);
        int[] leap = Stats.civil(Stats.epochDay(2024, 2, 29));
        check("leap day", leap[0] == 2024 && leap[1] == 2 && leap[2] == 29);

        // --- aggregation ---
        long today = Stats.epochDay(2026, 12, 27);
        Map<Long, Long> days = new TreeMap<>();
        days.put(today, 5000L);
        days.put(today - 1, 7000L);
        days.put(today - 6, 3000L);
        days.put(today - 7, 9999L); // outside last7
        days.put(Stats.epochDay(2026, 12, 1), 4000L);
        days.put(Stats.epochDay(2026, 11, 30), 8888L); // prev month
        List<Long> last7 = Stats.last7Days(days, today);
        check("last7 size", last7.size() == 7);
        check("last7 sum", Stats.sum(last7) == 15000);
        check("last7 today last", last7.get(6) == 5000);
        check("last7 missing zero", last7.get(1) == 0);
        near("last7 avg", Stats.average(last7), 15000 / 7.0, 0.01);
        List<Long> month = Stats.currentMonth(days, today);
        check("month size 27", month.size() == 27);
        check("month sum", Stats.sum(month) == 4000 + 9999 + 3000 + 7000 + 5000);
        check("month first", month.get(0) == 4000);

        // --- accelerometer step detection, synthetic walking ---
        // 10 s walking at 1.8 steps/s, vertical accel sine amplitude 2.4 m/s^2, 50 Hz
        StepDetector det = new StepDetector();
        int steps = 0;
        Random rnd = new Random(42);
        for (int i = 0; i < 500; i++) {
            long t = i * 20L;
            double z = 9.81 + 2.4 * Math.sin(2 * Math.PI * 1.8 * t / 1000.0)
                    + (rnd.nextDouble() - 0.5) * 0.3;
            double x = (rnd.nextDouble() - 0.5) * 0.4;
            double y = (rnd.nextDouble() - 0.5) * 0.4;
            if (det.onSample(t, x, y, z)) steps++;
        }
        System.out.println("synthetic walking 10s@1.8Hz detected steps=" + steps + " (expect ~18)");
        check("walking steps ~18", steps >= 15 && steps <= 21);

        // still phone: no steps
        StepDetector still = new StepDetector();
        int stillSteps = 0;
        for (int i = 0; i < 500; i++) {
            double z = 9.81 + (rnd.nextDouble() - 0.5) * 0.1;
            if (still.onSample(i * 20L, 0, 0, z)) stillSteps++;
        }
        check("still phone 0 steps", stillSteps == 0);

        // slow walk 1.2 Hz, smaller amplitude, 10 s -> ~12
        StepDetector slow = new StepDetector();
        int slowSteps = 0;
        for (int i = 0; i < 500; i++) {
            long t = i * 20L;
            double z = 9.81 + 1.9 * Math.sin(2 * Math.PI * 1.2 * t / 1000.0);
            if (slow.onSample(t, 0, 0, z)) slowSteps++;
        }
        System.out.println("synthetic slow walk detected=" + slowSteps + " (expect ~12)");
        check("slow walk ~12", slowSteps >= 9 && slowSteps <= 14);

        // --- sensitivity levels (default high, adjustable) ---
        check("default sensitivity high", StepDetector.DEFAULT_LEVEL == 8);
        check("default label زیاد", StepDetector.labelFa(StepDetector.DEFAULT_LEVEL).equals("زیاد"));
        check("label low", StepDetector.labelFa(1).equals("خیلی کم"));
        check("label mid", StepDetector.labelFa(5).equals("متوسط"));
        check("label max", StepDetector.labelFa(10).equals("خیلی زیاد"));
        check("clamp low", StepDetector.clampLevel(0) == 1 && StepDetector.clampLevel(-5) == 1);
        check("clamp high", StepDetector.clampLevel(99) == 10);
        boolean monotonic = true;
        for (int l = 1; l < 10; l++)
            if (!(StepDetector.thresholdFor(l) > StepDetector.thresholdFor(l + 1))) monotonic = false;
        check("threshold decreases with level", monotonic);
        near("level5 threshold ~old 1.1", StepDetector.thresholdFor(5), 1.1, 0.05);
        check("default threshold below old", StepDetector.thresholdFor(8) < 1.1);
        near("rearm ratio", StepDetector.rearmFor(8),
                StepDetector.thresholdFor(8) * 0.32, 0.0001);

        // gentle steps (amplitude 1.0): counted at high sensitivity, missed at low
        int gentleHigh = countSynthetic(new StepDetector(8), 1.8, 1.0);
        int gentleLow = countSynthetic(new StepDetector(1), 1.8, 1.0);
        System.out.println("gentle walk amp1.0: high(8)=" + gentleHigh + " low(1)=" + gentleLow);
        check("gentle steps counted at high", gentleHigh >= 14);
        check("gentle steps missed at low", gentleLow <= 2);
        // firm steps counted at both extremes
        check("firm steps at low", countSynthetic(new StepDetector(1), 1.8, 3.2) >= 14);
        check("firm steps at max", countSynthetic(new StepDetector(10), 1.8, 2.4) >= 14);
        // still phone: no false steps even at max sensitivity
        StepDetector stillMax = new StepDetector(10);
        int stillMaxSteps = 0;
        Random rnd2 = new Random(7);
        for (int i = 0; i < 500; i++) {
            double z = 9.81 + (rnd2.nextDouble() - 0.5) * 0.1;
            if (stillMax.onSample(i * 20L, 0, 0, z)) stillMaxSteps++;
        }
        check("still phone 0 at max sensitivity", stillMaxSteps == 0);
        // live change applies immediately
        StepDetector live = new StepDetector(1);
        live.setSensitivity(9);
        check("live setSensitivity", live.sensitivity() == 9
                && Math.abs(live.threshold() - StepDetector.thresholdFor(9)) < 0.0001);
        check("gentle counted after live raise", countSynthetic(live, 1.8, 1.0) >= 14);

        // --- backup round-trip ---
        String json = Backup.exportJson(m, days);
        Backup.Data back = Backup.importJson(json);
        check("backup profile male", back.profile.male);
        near("backup height", back.profile.heightCm, 175, 0.001);
        near("backup weight", back.profile.weightKg, 75, 0.001);
        check("backup age", back.profile.age == 35);
        check("backup days equal", back.days.equals(days));
        boolean threw = false;
        try { Backup.importJson("{\"hello\":1}"); } catch (Exception e) { threw = true; }
        check("backup invalid rejected", threw);
        Backup.Data empty = Backup.importJson(Backup.exportJson(f, new TreeMap<>()));
        check("backup empty days", empty.days.isEmpty() && !empty.profile.male);

        // --- fa formatting/parsing ---
        check("fa num", Fa.num(12345).equals("۱۲٬۳۴۵"));
        near("fa parse persian", Fa.parse("۱۷۵", 0), 175, 0.001);
        near("fa parse decimal", Fa.parse("۷۲٫۵", 0), 72.5, 0.001);
        near("fa parse latin", Fa.parse("80", 0), 80, 0.001);

        // --- update checker ---
        check("version newer", UpdateChecker.compareVersions("v0.2.0", "0.1.0") > 0);
        check("version same", UpdateChecker.compareVersions("v0.1.0", "0.1.0") == 0);
        check("update repo", UpdateChecker.latestReleaseUrl()
                .equals("https://api.github.com/repos/sabkhone/pedometer/releases/latest"));
        check("google not configured yet", !GoogleAuth.isConfigured());
        check("current version 0.1.2", UpdateChecker.CURRENT_VERSION.equals("0.1.2"));
        check("credit profile url", UpdateChecker.GITHUB_PROFILE_URL.equals("https://github.com/sabkhone"));
        check("same release not newer", !UpdateChecker.isNewer("v0.1.2", UpdateChecker.CURRENT_VERSION));
        check("next release newer", UpdateChecker.isNewer("v0.1.3", UpdateChecker.CURRENT_VERSION));
        String relJson = "{\"tag_name\":\"v0.1.2\",\"body\":\"بهبود حساسیت\",\"assets\":["
                + "{\"name\":\"notes.txt\",\"browser_download_url\":\"https://example.com/n.txt\"},"
                + "{\"name\":\"pedometer.apk\",\"browser_download_url\":"
                + "\"https://github.com/sabkhone/pedometer/releases/download/v0.1.2/pedometer.apk\"}]}";
        UpdateChecker.Release rel = UpdateChecker.parseReleaseJson(relJson);
        check("release tag parsed", rel != null && rel.tag.equals("v0.1.2"));
        check("release apk asset picked", rel != null && rel.apkUrl != null
                && rel.apkUrl.endsWith(".apk"));
        check("google explanation mentions password", GoogleAuth.explanationFa().contains("رمز"));


        // --- motivational quotes (splash) ---
        Quotes.Quote zq = Quotes.parseZenQuotes(
                "[{\"q\":\"Walk on.\",\"a\":\"Some One\",\"h\":\"<blockquote>x</blockquote>\"}]");
        check("zenquotes parse text", zq != null && zq.text.equals("Walk on."));
        check("zenquotes parse author", zq != null && zq.author.equals("Some One"));
        check("zenquotes bad json null", Quotes.parseZenQuotes("not json") == null);
        check("zenquotes empty null", Quotes.parseZenQuotes(null) == null);
        check("persian quote never empty", !Quotes.persianForDay(20000).text.isEmpty());
        check("persian quote rotates", !Quotes.persianForDay(20000).text
                .equals(Quotes.persianForDay(20001).text));
        check("choose fallback without cache",
                Quotes.choose(null, 2, 20000).text.equals(Quotes.persianForDay(20000).text));
        check("choose cached api on even launch",
                Quotes.choose(zq, 2, 20000).text.equals("Walk on."));
        check("choose persian on odd launch",
                Quotes.choose(zq, 3, 20000).text.equals(Quotes.persianForDay(20000).text));

        System.out.println("passed=" + passed + " failed=" + failed);
        if (failed > 0) System.exit(1);
    }

    /** 10 s synthetic walking at freq Hz, vertical sine amplitude amp, 50 Hz. */
    static int countSynthetic(StepDetector det, double freq, double amp) {
        det.reset();
        int steps = 0;
        for (int i = 0; i < 500; i++) {
            long t = i * 20L;
            double z = 9.81 + amp * Math.sin(2 * Math.PI * freq * t / 1000.0);
            if (det.onSample(t, 0, 0, z)) steps++;
        }
        return steps;
    }
}
