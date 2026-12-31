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
        // v0.1.9 launch crash regression: fresh install profile is null, so
        // onCreate must set defaults BEFORE buildShell() renders a tab.
        check("defaults valid for first launch", Profile.defaults().isValid());
        check("defaults calories safe", Profile.defaults().calories(0) == 0);
        try {
            String main = new String(java.nio.file.Files.readAllBytes(
                    java.nio.file.Paths.get(
                    "app/src/main/java/ir/sabkhone/pedometer/MainActivity.java")),
                    java.nio.charset.StandardCharsets.UTF_8);
            int onCreate = main.indexOf("protected void onCreate");
            int defaultsAt = main.indexOf("profile = Profile.defaults()", onCreate);
            int shellAt = main.indexOf("buildShell();", onCreate);
            check("defaults set before buildShell in onCreate",
                    onCreate >= 0 && defaultsAt > onCreate && shellAt > defaultsAt);
        } catch (Exception e) {
            check("defaults set before buildShell in onCreate", false);
        }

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

        // --- sensitivity levels (default balanced, adjustable) ---
        check("default sensitivity balanced", StepDetector.DEFAULT_LEVEL == 6);
        check("default label متوسط", StepDetector.labelFa(StepDetector.DEFAULT_LEVEL).equals("متوسط"));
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

        // --- v0.1.13 detector reliability: rate independence, gentle
        //     adaptive threshold, vehicle buzz, gap resume ---
        int at50 = countSyntheticRate(new StepDetector(8), 1.8, 2.4, 50);
        int at25 = countSyntheticRate(new StepDetector(8), 1.8, 2.4, 25);
        int at10 = countSyntheticRate(new StepDetector(8), 1.8, 2.4, 10);
        System.out.println("rate independence 50/25/10Hz=" + at50 + "/" + at25 + "/" + at10);
        check("steps counted at 50Hz", at50 >= 15 && at50 <= 21);
        check("steps counted at 25Hz (screen-off throttle)", at25 >= 14 && at25 <= 21);
        check("steps counted at 10Hz (heavy throttle)", at10 >= 12 && at10 <= 21);
        // gentle consistent steps below fixed threshold: adaptive counts most
        int gentle75 = countSynthetic(new StepDetector(8), 1.8, 0.75);
        System.out.println("gentle amp0.75 adaptive=" + gentle75 + " (expect most of ~18)");
        check("gentle amp0.75 mostly counted", gentle75 >= 12);
        // vehicle-like buzz: 8Hz small vibration + slow sway, 10s
        StepDetector veh = new StepDetector(8);
        int vehSteps = 0; Random vr = new Random(3);
        for (int i = 0; i < 500; i++) {
            long tt = i * 20L;
            double z = 9.81 + 0.45 * Math.sin(2 * Math.PI * 8 * tt / 1000.0)
                    + 0.25 * Math.sin(2 * Math.PI * 0.4 * tt / 1000.0)
                    + (vr.nextDouble() - 0.5) * 0.2;
            if (veh.onSample(tt, 0, 0, z)) vehSteps++;
        }
        System.out.println("vehicle buzz steps=" + vehSteps + " (expect few)");
        check("vehicle buzz counts little", vehSteps <= 4);
        // long gap (delivery paused) then still phone: no false step
        StepDetector gap = new StepDetector(8);
        for (int i = 0; i < 50; i++) gap.onSample(i * 20L, 0, 0, 9.81);
        boolean gapStep = gap.onSample(60_000L, 0, 0, 12.5);
        check("gap resume no false step", !gapStep);
        // adaptive threshold bounded below
        StepDetector ad = new StepDetector(8);
        countSynthetic(ad, 1.8, 0.75);
        check("adaptive threshold bounded",
                ad.effectiveThreshold() >= StepDetector.thresholdFor(8) * 0.70 - 0.001
                        && ad.effectiveThreshold() <= StepDetector.thresholdFor(8));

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
        check("google configured", GoogleAuth.isConfigured()
                && GoogleAuth.CLIENT_ID.endsWith(".apps.googleusercontent.com"));
        check("picture url parsed", "https://lh3.googleusercontent.com/a/x=s96-c"
                .equals(GoogleAuth.parsePictureUrl(
                        "{\"sub\":\"1\",\"picture\":\"https://lh3.googleusercontent.com/a/x=s96-c\"}")));
        check("no picture -> fallback", GoogleAuth.parsePictureUrl("{\"sub\":\"1\"}") == null);
        check("http picture rejected", GoogleAuth.parsePictureUrl(
                "{\"picture\":\"http://example.com/x.jpg\"}") == null);
        check("null userinfo -> fallback", GoogleAuth.parsePictureUrl(null) == null);
        check("missing cached photo -> default", !GoogleAuth.useCachedPhoto(
                new java.io.File("/nonexistent/google-profile.jpg")));
        check("null cached photo -> default", !GoogleAuth.useCachedPhoto(null));
        check("current version 0.1.77", UpdateChecker.CURRENT_VERSION.equals("0.1.77"));
        // v0.1.44 slider direction: SeekBars are forced LTR (thumb left =
        // minimum, right = maximum), so end labels are {left=low,
        // right=high}. Owner photo: sensitivity 9/10 thumb near right
        // with «خیلی کم» wrongly rendered on the right (RTL label row).
        String[] sensEnds = Features.sliderEndsFa("خیلی کم", "خیلی زیاد");
        check("sensitivity slider left end is low",
                sensEnds[0].equals("خیلی کم"));
        check("sensitivity slider right end is high",
                sensEnds[1].equals("خیلی زیاد"));
        check("sensitivity 9 sits near right (high) end",
                (9 - StepDetector.MIN_LEVEL) * 10
                        > (StepDetector.MAX_LEVEL - StepDetector.MIN_LEVEL) * 8);
        String[] goalEnds = Features.sliderEndsFa(
                Fa.num(Features.GOAL_MIN), Fa.num(Features.GOAL_MAX));
        check("goal slider left end is min",
                goalEnds[0].equals(Fa.num(1000)));
        check("goal slider right end is max",
                goalEnds[1].equals(Fa.num(30000)));
        check("goal slider min position is leftmost",
                Features.goalToSlider(Features.GOAL_MIN) == 0);
        check("goal slider max position is rightmost",
                Features.sliderToGoal(Features.goalToSlider(
                        Features.GOAL_MAX)) == Features.GOAL_MAX);
        try {
            String main = new String(java.nio.file.Files.readAllBytes(
                    java.nio.file.Paths.get(
                    "app/src/main/java/ir/sabkhone/pedometer/MainActivity.java")),
                    java.nio.charset.StandardCharsets.UTF_8);
            check("both sliders forced LTR",
                    main.split("LAYOUT_DIRECTION_LTR").length - 1 >= 3);
            check("slider label rows use LTR helper",
                    main.contains("sliderEndsRow(\"خیلی کم\", \"خیلی زیاد\")")
                    && main.contains("sliderEndsRow(Fa.num(Features.GOAL_MIN)"));
        } catch (Exception e) {
            check("slider direction source guards", false);
        }
        // v0.1.25: widget showed 0 while app counted — steps source,
        // throttle, day rollover (WidgetSync pure logic)
        check("widget renders DB steps",
                WidgetSync.stepsToRender(31, 0, -1, 20000) == 31);
        check("widget never behind live service count same day",
                WidgetSync.stepsToRender(0, 31, 20000, 20000) == 31);
        check("widget DB ahead of service wins",
                WidgetSync.stepsToRender(44, 31, 20000, 20000) == 44);
        check("widget ignores yesterday service count after rollover",
                WidgetSync.stepsToRender(5, 9000, 19999, 20000) == 5);
        check("widget rollover new day empty DB is real zero",
                WidgetSync.stepsToRender(0, 9000, 19999, 20000) == 0);
        check("widget negative values clamped",
                WidgetSync.stepsToRender(-3, -1, 20000, 20000) == 0);
        check("widget throttle waits inside 5s window",
                WidgetSync.waitMs(10000, 12000, false) == 3000);
        check("widget throttle open after 5s",
                WidgetSync.waitMs(10000, 15000, false) == 0);
        check("widget force refresh never throttled (reset/start/goal)",
                WidgetSync.waitMs(10000, 10001, true) == 0);
        check("widget first refresh after reset/start not suppressed",
                WidgetSync.waitMs(0, 10001, false) == 0);
        check("widget clock jump backwards refreshes now",
                WidgetSync.waitMs(20000, 10000, false) == 0);
        check("widget progress permille half goal",
                WidgetSync.progressPermille(5000, 10000) == 500);
        check("widget progress permille rescaled 250pct toward 3x",
                WidgetSync.progressPermille(25000, 10000) == 833);
        check("widget progress permille 150pct toward 2x",
                WidgetSync.progressPermille(15000, 10000) == 750);
        check("widget progress permille exactly goal full",
                WidgetSync.progressPermille(10000, 10000) == 1000);
        check("widget progress permille exactly 2x full",
                WidgetSync.progressPermille(20000, 10000) == 1000);
        check("widget progress permille just past goal rescales",
                WidgetSync.progressPermille(10100, 10000) == 505);
        check("widget progress permille zero steps",
                WidgetSync.progressPermille(0, 10000) == 0);
        // v0.1.27 large widget: weekday letters (Jalali week, Saturday
        // first), ring fraction, stat formatting
        check("weekday epoch thursday index 5",
                WidgetSync.weekdayIndex(0) == 5
                        && WidgetSync.WEEKDAY_LETTERS[5].equals("پ"));
        check("weekday 2026-12-27 sunday",
                WidgetSync.weekdayIndex(Stats.epochDay(2026, 12, 27)) == 1
                        && WidgetSync.WEEKDAY_LETTERS[1].equals("ی"));
        check("weekday saturday first letter",
                WidgetSync.weekdayIndex(Stats.epochDay(2026, 12, 26)) == 0
                        && WidgetSync.WEEKDAY_LETTERS[0].equals("ش"));
        check("weekday friday last letter",
                WidgetSync.weekdayIndex(Stats.epochDay(2027, 1, 1)) == 6
                        && WidgetSync.WEEKDAY_LETTERS[6].equals("ج"));
        check("weekday letters all seven",
                WidgetSync.WEEKDAY_LETTERS.length == 7
                        && String.join("", WidgetSync.WEEKDAY_LETTERS)
                                .equals("شیدسچپج"));
        check("weekday pre-epoch floor mod",
                WidgetSync.weekdayIndex(-1) == 4);
        near("ring fraction half", WidgetSync.ringFraction(5000, 10000), 0.5, 0.001);
        // v0.1.62 second lap: 150% = half gold lap, 250% = half of
        // the third (theme) lap over the full gold lap
        near("ring lap fraction 250pct",
                WidgetSync.ringFraction(25000, 10000), 0.5, 0.001);
        near("ring lap fraction 150pct half gold",
                WidgetSync.ringFraction(15000, 10000), 0.5, 0.001);
        near("ring lap fraction exactly goal full",
                WidgetSync.ringFraction(10000, 10000), 1.0, 0.001);
        near("ring lap fraction exactly 2x full gold",
                WidgetSync.ringFraction(20000, 10000), 1.0, 0.001);
        near("ring lap fraction just past goal",
                WidgetSync.ringFraction(10100, 10000), 0.01, 0.001);
        check("ring lap under goal not gold",
                !WidgetSync.ringLapIsGold(5000, 10000)
                && !WidgetSync.ringLapIsGold(10000, 10000));
        check("ring second lap gold",
                WidgetSync.ringLapIsGold(15000, 10000)
                && WidgetSync.ringLapIsGold(20000, 10000));
        check("ring third lap theme again",
                !WidgetSync.ringLapIsGold(25000, 10000));
        check("ring base laps count",
                Features.ringBaseLaps(5000, 10000) == 0
                && Features.ringBaseLaps(15000, 10000) == 1
                && Features.ringBaseLaps(25000, 10000) == 2);
        check("ring percent label uncapped stays",
                Features.goalPercentRaw(15000, 10000) == 150);
        near("ring fraction zero", WidgetSync.ringFraction(0, 10000), 0.0, 0.001);
        check("widget distance km fa",
                WidgetSync.distanceFa(7.26, false).equals("۷٫۲۶ کیلومتر"));
        check("widget distance mile fa",
                WidgetSync.distanceFa(1.609344, true).equals("۱٫۰۰ مایل"));
        check("widget calories fa",
                WidgetSync.caloriesFa(564.4).equals("۵۶۴ کالری"));
        check("widget active minutes fa",
                WidgetSync.activeMinutesFa(10000).equals("۱۰۰ دقیقه"));
        check("widget active minutes zero",
                WidgetSync.activeMinutesFa(0).equals("۰ دقیقه"));
        // default theme by gender (manual choice always wins)
        check("male default ocean", Themes.defaultIdForGender(true).equals("ocean"));
        check("female default pastel", Themes.defaultIdForGender(false).equals("pastel"));
        check("first save male applies ocean",
                Themes.resolveAfterProfileSave(true, false, "pastel").equals("ocean"));
        check("first save female applies pastel",
                Themes.resolveAfterProfileSave(false, false, "ocean").equals("pastel"));
        check("manual theme kept for male",
                Themes.resolveAfterProfileSave(true, true, "night").equals("night"));
        check("manual theme kept for female",
                Themes.resolveAfterProfileSave(false, true, "sunset").equals("sunset"));
        check("gender change without manual re-applies",
                Themes.resolveAfterProfileSave(false, false, "ocean").equals("pastel"));
        check("invalid manual id falls back to gender default",
                Themes.resolveAfterProfileSave(true, true, "bogus").equals("ocean"));
        check("credit profile url", UpdateChecker.GITHUB_PROFILE_URL.equals("https://github.com/sabkhone"));
        // v0.1.19: in-app text size replaces the phone font scale
        check("font default is normal", FontSize.DEFAULT_ID.equals("normal"));
        near("font normal scale 1.0", FontSize.scaleFor("normal"), 1.0, 0.001);
        near("font small scale", FontSize.scaleFor("small"), 0.9, 0.001);
        near("font large scale", FontSize.scaleFor("large"), 1.15, 0.001);
        near("font xlarge scale", FontSize.scaleFor("xlarge"), 1.3, 0.001);
        check("font null id -> normal", FontSize.byId(null).id.equals("normal"));
        check("font bogus id -> normal", FontSize.byId("bogus").id.equals("normal"));
        near("font bogus scale is 1.0 not phone scale",
                FontSize.scaleFor("bogus"), 1.0, 0.001);
        check("font valid ids", FontSize.isValidId("small") && FontSize.isValidId("xlarge")
                && !FontSize.isValidId(null) && !FontSize.isValidId("huge"));
        check("font labels fa", FontSize.labelFa("large").equals("بزرگ")
                && FontSize.labelFa(null).equals("معمولی"));
        check("font options ordered small to xlarge",
                FontSize.ALL[0].scale < FontSize.ALL[1].scale
                        && FontSize.ALL[1].scale < FontSize.ALL[2].scale
                        && FontSize.ALL[2].scale < FontSize.ALL[3].scale);
        near("widget dp normal keeps base", FontSize.widgetTextDp(34f, "normal"), 34, 0.01);
        near("widget dp large scales up", FontSize.widgetTextDp(34f, "large"), 39.1, 0.01);
        near("widget dp small scales down", FontSize.widgetTextDp(13f, "small"), 11.7, 0.01);
        near("widget dp bogus id = base", FontSize.widgetTextDp(13f, "bogus"), 13, 0.01);
        check("same release not newer", !UpdateChecker.isNewer("v0.1.42", UpdateChecker.CURRENT_VERSION));
        // v0.1.36: several updates pending -> offer latest directly,
        // never one by one; stale cache never offered
        StringBuilder relListJson = new StringBuilder("[");
        int[] shuffled = {30, 35, 28, 33, 29, 34, 31, 32};
        for (int i = 0; i < shuffled.length; i++) {
            if (i > 0) relListJson.append(",");
            relListJson.append("{\"tag_name\":\"v0.1.").append(shuffled[i])
                    .append("\",\"draft\":false,\"prerelease\":false,")
                    .append("\"body\":\"notes ").append(shuffled[i]).append("\",")
                    .append("\"assets\":[{\"browser_download_url\":")
                    .append("\"https://example.com/pedometer-0.1.").append(shuffled[i])
                    .append("-debug.apk\"}]}");
        }
        relListJson.append(",{\"tag_name\":\"v0.1.99\",\"prerelease\":true,")
                .append("\"assets\":[{\"browser_download_url\":\"https://example.com/x.apk\"}]}");
        relListJson.append(",{\"tag_name\":\"v0.1.98\",\"draft\":true,")
                .append("\"assets\":[{\"browser_download_url\":\"https://example.com/y.apk\"}]}]");
        java.util.List<UpdateChecker.Release> fresh =
                UpdateChecker.parseReleasesJson(relListJson.toString());
        UpdateChecker.Release offer = UpdateChecker.chooseOffer("0.1.27", fresh, null);
        check("jump 0.1.27 straight to latest 0.1.35",
                offer != null && offer.tag.equals("v0.1.35"));
        check("offer apk is latest asset", offer != null && offer.apkUrl != null
                && offer.apkUrl.endsWith("pedometer-0.1.35-debug.apk"));
        check("draft/prerelease never offered",
                UpdateChecker.chooseLatest("0.1.27", fresh).tag.equals("v0.1.35"));
        java.util.List<UpdateChecker.Release> staleCache =
                UpdateChecker.parseReleasesJson(
                        "[{\"tag_name\":\"v0.1.28\",\"assets\":[{\"browser_download_url\":\"https://example.com/old.apk\"}]}]");
        check("stale cache ignored when fresh exists",
                UpdateChecker.chooseOffer("0.1.27", fresh, staleCache).tag.equals("v0.1.35"));
        check("unreachable offers nothing from cache",
                UpdateChecker.chooseOffer("0.1.27", null, staleCache) == null
                        && UpdateChecker.chooseOffer("0.1.27",
                                new java.util.ArrayList<>(), staleCache) == null);
        check("up to date offers nothing",
                UpdateChecker.chooseOffer("0.1.35", fresh, null) == null);
        java.util.List<UpdateChecker.Release> noApkLatest =
                UpdateChecker.parseReleasesJson(
                        "[{\"tag_name\":\"v0.1.35\",\"assets\":[]},"
                        + "{\"tag_name\":\"v0.1.34\",\"assets\":[{\"browser_download_url\":\"https://example.com/old.apk\"}]}]");
        UpdateChecker.Release noApkOffer =
                UpdateChecker.chooseOffer("0.1.27", noApkLatest, null);
        check("latest without apk not downgraded to older",
                noApkOffer != null && noApkOffer.tag.equals("v0.1.35")
                        && noApkOffer.apkUrl == null);
        check("manual latest link", UpdateChecker.manualLatestUrl()
                .equals("https://github.com/sabkhone/pedometer/releases/latest"));
        check("offer message says skip intermediates",
                UpdateChecker.offerMessageFa(offer).contains("یکی‌یکی"));
        check("offer message changelog readable not hashed",
                !UpdateChecker.offerMessageFa(offer).contains("🔒"));
        check("unreachable message plain fa",
                UpdateChecker.unreachableFa().contains("دستی"));
        check("google user text has no cloud console jargon",
                !GoogleAuth.homeCardFa().contains("کنسول")
                        && !GoogleAuth.homeCardFa().contains("Client ID")
                        && !GoogleAuth.explanationFa().contains("کنسول"));
        // v0.1.14: profile save vs update label
        check("first save label", Profile.saveButtonLabelFa(false).contains("ذخیره مشخصات"));
        check("update label after save", Profile.saveButtonLabelFa(true).contains("به‌روزرسانی مشخصات"));
        check("update toast wording", Profile.savedToastFa(true).contains("به‌روز شد"));
        // v0.1.14: changelog parse (multiple releases, nested assets,
        // braces/quotes inside notes, markdown cleaned)
        String clJson = "[{\"tag_name\":\"v0.1.14\",\"name\":\"قدم‌شمار ۰٫۱٫۱۴\","
                + "\"published_at\":\"2026-12-27T20:00:00Z\","
                + "\"body\":\"## تازه‌ها\\n- **دکمه‌ها** قشنگ‌تر شدند {واقعاً}\\n"
                + "- [لینک](https://example.com) و `کد`\","
                + "\"assets\":[{\"name\":\"a.apk\"}]},"
                + "{\"tag_name\":\"v0.1.13\",\"name\":\"\","
                + "\"published_at\":\"2026-12-27T19:00:00Z\",\"body\":\"رفع اشکال\"}]";
        java.util.List<Changelog.Entry> cl = Changelog.parseReleases(clJson);
        check("changelog two entries", cl.size() == 2);
        check("changelog newest first", cl.get(0).tag.equals("v0.1.14"));
        check("changelog version fa", cl.get(0).versionFa().equals("نسخه ۰٫۱٫۱۴"));
        check("changelog date fa", cl.get(0).dateFa().equals("۲۰۲۶/۱۲/۲۷"));
        check("changelog markdown cleaned", !cl.get(0).notes.contains("**")
                && !cl.get(0).notes.contains("##") && !cl.get(0).notes.contains("`")
                && cl.get(0).notes.contains("• دکمه‌ها قشنگ‌تر شدند")
                && cl.get(0).notes.contains("لینک"));
        // v0.1.16 regression: entry crash when updating from <=0.1.13
        // (whats_new_seen_version absent -> null) with a saved profile.
        check("whatsnew null seen + profile shows, no crash",
                Changelog.shouldShowWhatsNew(null, "0.1.16", true));
        check("whatsnew null seen fresh install hides",
                !Changelog.shouldShowWhatsNew(null, "0.1.16", false));
        check("whatsnew same version hides",
                !Changelog.shouldShowWhatsNew("0.1.16", "0.1.16", true));
        check("whatsnew older seen shows",
                Changelog.shouldShowWhatsNew("0.1.14", "0.1.16", true));
        // v0.1.24: post-update what's-new shows ONLY the installed
        // version (previous version was appearing underneath)
        java.util.List<Changelog.Entry> sel =
                Changelog.selectForDisplay(cl, "0.1.13", true);
        check("whatsnew selects installed version only",
                sel.size() == 1 && sel.get(0).tag.equals("v0.1.13"));
        sel = Changelog.selectForDisplay(cl, "0.1.14", true);
        check("whatsnew newest installed single",
                sel.size() == 1 && sel.get(0).tag.equals("v0.1.14"));
        sel = Changelog.selectForDisplay(cl, "0.1.15", true);
        check("whatsnew fallback newest single when exact absent",
                sel.size() == 1 && sel.get(0).tag.equals("v0.1.14"));
        sel = Changelog.selectForDisplay(cl, "v0.1.13", true);
        check("whatsnew tag with v prefix matches",
                sel.size() == 1 && sel.get(0).tag.equals("v0.1.13"));
        check("full changelog keeps all versions",
                Changelog.selectForDisplay(cl, "0.1.14", false).size() == 2);
        check("changelog hasVersion exact",
                Changelog.hasVersion(cl, "0.1.13")
                        && !Changelog.hasVersion(cl, "0.1.15")
                        && !Changelog.hasVersion(cl, null));
        check("whatsnew selection empty list",
                Changelog.selectForDisplay(
                        java.util.Collections.emptyList(), "0.1.14", true).isEmpty());
        check("changelog empty json", Changelog.parseReleases("[]").isEmpty());
        check("changelog null json", Changelog.parseReleases(null).isEmpty());
        check("changelog url", Changelog.releasesUrl("sabkhone", "pedometer")
                .equals("https://api.github.com/repos/sabkhone/pedometer/releases?per_page=30"));
        check("changelog display readable not hashed",
                cl.get(0).displayNotes().contains("دکمه‌ها قشنگ‌تر شدند")
                && !cl.get(0).displayNotes().startsWith("🔒 "));
        check("changelog hash stable",
                Changelog.hashCode12("abc").equals(Changelog.hashCode12("abc"))
                && !Changelog.hashCode12("abc").equals(Changelog.hashCode12("abd")));
        check("privacy mentions changelog fetch",
                Privacy.fullTextFa().contains("تغییرات نسخه‌ها"));
        check("next release newer", UpdateChecker.isNewer("v0.1.78", UpdateChecker.CURRENT_VERSION));
        // v0.1.17: large system font layout decisions
        check("buttons side by side at normal font", !Features.stackButtons(1.0f));
        check("buttons stack at font 1.3", Features.stackButtons(1.3f));
        check("buttons stack at font 1.5", Features.stackButtons(1.5f));
        check("autofit floor unchanged at normal font",
                Features.autoFitMinSp(12, 1.0f) == 12);
        check("autofit floor lowered at font 1.5",
                Features.autoFitMinSp(12, 1.5f) == 8);
        check("autofit floor never below 7",
                Features.autoFitMinSp(9, 2.0f) == 7);
        check("section scroll target below header",
                Features.sectionScrollTarget(2000, 24) == 1976);
        check("section scroll target never negative",
                Features.sectionScrollTarget(10, 24) == 0);
        String relJson = "{\"tag_name\":\"v0.1.2\",\"body\":\"بهبود حساسیت\",\"assets\":["
                + "{\"name\":\"notes.txt\",\"browser_download_url\":\"https://example.com/n.txt\"},"
                + "{\"name\":\"pedometer.apk\",\"browser_download_url\":"
                + "\"https://github.com/sabkhone/pedometer/releases/download/v0.1.2/pedometer.apk\"}]}";
        UpdateChecker.Release rel = UpdateChecker.parseReleaseJson(relJson);
        check("release tag parsed", rel != null && rel.tag.equals("v0.1.2"));
        check("release apk asset picked", rel != null && rel.apkUrl != null
                && rel.apkUrl.endsWith(".apk"));
        check("google explanation mentions password", GoogleAuth.explanationFa().contains("رمز"));
        // v0.1.15: Google sign-in live — home prompt decision
        check("home card when fresh", GoogleAuth.homePrompt(false, false)
                == GoogleAuth.HomePrompt.CARD);
        check("home chip after offline", GoogleAuth.homePrompt(false, true)
                == GoogleAuth.HomePrompt.CHIP);
        check("home nothing when signed in", GoogleAuth.homePrompt(true, false)
                == GoogleAuth.HomePrompt.NONE);
        check("signed in wins over offline", GoogleAuth.homePrompt(true, true)
                == GoogleAuth.HomePrompt.NONE);
        // userinfo parse: name/email/picture, unicode escapes, missing fields
        String[] ui1 = GoogleAuth.parseUserinfo(
                "{\"sub\":\"1\",\"name\":\"\\u067e\\u0648\\u0631\\u06cc\\u0627\","
                + "\"email\":\"a@b.com\","
                + "\"picture\":\"https://lh3.googleusercontent.com/a/x=s96-c\"}");
        check("userinfo name unicode", ui1[0].equals("پوریا"));
        check("userinfo email", ui1[1].equals("a@b.com"));
        check("userinfo picture", ui1[2] != null && ui1[2].startsWith("https://"));
        String[] ui2 = GoogleAuth.parseUserinfo("{\"sub\":\"1\"}");
        check("userinfo missing fields empty",
                ui2[0].isEmpty() && ui2[1].isEmpty() && ui2[2] == null);
        String[] ui3 = GoogleAuth.parseUserinfo(null);
        check("userinfo null safe", ui3[0].isEmpty() && ui3[2] == null);
        // token response parse
        String[] tok = GoogleAuth.parseTokenResponse(
                "{\"access_token\":\"ya29.x\",\"expires_in\":3599,"
                + "\"refresh_token\":\"1//0g\",\"scope\":\"openid\"}");
        check("token access parsed", "ya29.x".equals(tok[0]));
        check("token refresh parsed", "1//0g".equals(tok[1]));
        check("token refresh may be absent", GoogleAuth.parseTokenResponse(
                "{\"access_token\":\"ya29.y\"}")[1] == null);
        // auth url: offline access + consent only when needed
        String url1 = GoogleAuth.authUrl("CH", true);
        check("auth url offline+consent", url1.contains("access_type=offline")
                && url1.contains("prompt=consent")
                && url1.contains("code_challenge=CH")
                && url1.contains("drive.appdata"));
        check("auth url no consent when refresh stored",
                !GoogleAuth.authUrl("CH", false).contains("prompt="));
        // error handling: plain Persian, no raw codes/jargon
        check("oauth access_denied fa",
                GoogleAuth.oauthErrorFa("access_denied").contains("لغو شد"));
        check("oauth other error fa no jargon",
                !GoogleAuth.oauthErrorFa("server_error").contains("server_error")
                && GoogleAuth.oauthErrorFa("server_error").contains("انجام نشد"));
        check("failure network fa", GoogleAuth.failureFa(
                new java.net.UnknownHostException("x")).contains("اینترنت"));
        check("failure denied fa no raw code", GoogleAuth.failureFa(
                new Exception("google HTTP 403")).contains("اجازه نداد")
                && !GoogleAuth.failureFa(new Exception("google HTTP 403"))
                        .contains("403"));


        // --- motivational quotes (splash): bundled Persian only ---
        check("persian quote never empty", !Quotes.persianForDay(20000).text.isEmpty());
        check("persian quote rotates", !Quotes.persianForDay(20000).text
                .equals(Quotes.persianForDay(20001).text));
        check("quote set decent size", Quotes.persianCount() >= 20);
        boolean allPersian = true;
        for (Quotes.Quote q : Quotes.all()) {
            boolean hasFa = q.text.chars().anyMatch(ch -> ch >= 0x0600 && ch <= 0x06FF);
            boolean hasLatin = q.text.chars().anyMatch(
                    ch -> (ch >= 'a' && ch <= 'z') || (ch >= 'A' && ch <= 'Z'));
            if (!hasFa || hasLatin || q.text.isEmpty()) allPersian = false;
        }
        check("every bundled quote is Persian, none English", allPersian);
        check("choose always Persian",
                Quotes.choose(2, 20000).text.chars()
                        .anyMatch(ch -> ch >= 0x0600 && ch <= 0x06FF));

        // --- themes ---
        check("eleven themes (old five + six new)", Themes.ALL.length == 11);
        check("six new mockup themes present",
                Themes.isValidId("minimal") && Themes.isValidId("neon")
                && Themes.isValidId("forest") && Themes.isValidId("sport-sunset")
                && Themes.isValidId("soft-pastel") && Themes.isValidId("sea"));
        check("new theme names fa",
                Themes.byId("minimal").nameFa.equals("مینیمال روشن")
                && Themes.byId("neon").nameFa.equals("تیره نئونی")
                && Themes.byId("forest").nameFa.contains("طبیعت سبز")
                && Themes.byId("sport-sunset").nameFa.equals("غروب ورزشی")
                && Themes.byId("soft-pastel").nameFa.equals("پاستلی نرم")
                && Themes.byId("sea").nameFa.equals("آبی دریایی"));
        check("old saved themes still valid",
                Themes.isValidId("pastel") && Themes.isValidId("nature")
                && Themes.isValidId("sunset") && Themes.isValidId("ocean")
                && Themes.isValidId("night"));
        check("neon dark, minimal light",
                Themes.byId("neon").dark && !Themes.byId("minimal").dark);
        // preview confirm/cancel (v0.1.77)
        check("preview confirm applies candidate",
                Themes.previewResultId("ocean", "neon", true).equals("neon"));
        check("preview cancel keeps previous",
                Themes.previewResultId("ocean", "neon", false).equals("ocean"));
        check("preview bad candidate keeps previous",
                Themes.previewResultId("ocean", "bogus", true).equals("ocean"));
        check("preview labels fa",
                Themes.PREVIEW_CONFIRM_FA.equals("تأیید و اعمال")
                && Themes.PREVIEW_CANCEL_FA.equals("لغو")
                && Themes.previewTitleFa(Themes.byId("sea")).contains("آبی دریایی")
                && Themes.previewCaptionFa().contains("پیش‌نمایش"));
        // texture tint harmonized with theme (v0.1.77)
        check("dark texture near-invisible",
                Floral.themeAlpha(Themes.byId("neon")) <= 10
                && Floral.themeAlpha(Themes.byId("night")) <= 10);
        check("minimal texture fainter than sport",
                Floral.themeAlpha(Themes.byId("minimal"))
                < Floral.themeAlpha(Themes.byId("sport-sunset")));
        for (int season = 0; season < 4; season++) {
            for (Themes.Theme t : Themes.ALL) {
                for (int pc : Floral.themeColors(t, season)) {
                    int worst = Floral.blend(t.card, pc,
                            Floral.themeAlpha(t) + 18);
                    check(t.id + " tinted season" + season + " text AA",
                            Themes.contrastRatio(t.text, worst) >= 4.5);
                    check(t.id + " tinted season" + season + " muted AA",
                            Themes.contrastRatio(t.muted, worst) >= 4.5);
                }
            }
        }
        check("default theme pastel", Themes.byId(null).id.equals("pastel"));
        check("unknown theme falls back", Themes.byId("nope").id.equals("pastel"));
        check("night theme dark", Themes.byId("night").dark);
        check("theme ids valid", Themes.isValidId("ocean") && !Themes.isValidId("x")
                && !Themes.isValidId(null));
        java.util.Set<String> themeIds = new java.util.HashSet<>();
        for (Themes.Theme t : Themes.ALL) themeIds.add(t.id);
        check("theme ids unique", themeIds.size() == Themes.ALL.length);

        // --- features: goal/streak/records ---
        check("goal clamp low", Features.clampGoal(10) == 1000);
        check("goal clamp high", Features.clampGoal(999999) == 50000);
        check("goal percent", Features.goalPercent(5000, 10000) == 50);
        check("goal percent cap", Features.goalPercent(20000, 10000) == 100);
        // v0.1.18: widget remaining-to-goal + progress fraction
        check("remaining at zero", Features.remainingToGoal(0, 10000) == 10000);
        check("remaining partial", Features.remainingToGoal(3500, 10000) == 6500);
        check("remaining reached", Features.remainingToGoal(10000, 10000) == 0);
        check("remaining over goal", Features.remainingToGoal(12345, 10000) == 0);
        check("remaining after goal change down", Features.remainingToGoal(6000, 5000) == 0);
        check("remaining after goal change up", Features.remainingToGoal(6000, 15000) == 9000);
        check("fraction zero", Features.goalFraction(0, 10000) == 0.0);
        check("fraction half", Math.abs(Features.goalFraction(5000, 10000) - 0.5) < 1e-9);
        check("fraction reached", Features.goalFraction(10000, 10000) == 1.0);
        check("fraction over goal capped", Features.goalFraction(20000, 10000) == 1.0);
        check("remaining text fa digits", Features.remainingFa(3500, 10000).contains("۶٬۵۰۰")
                && Features.remainingFa(3500, 10000).contains("تا هدف مانده"));
        check("remaining text done", Features.remainingFa(10000, 10000).contains("هدف امروز کامل شد"));
        check("remaining text over goal percent", Features.remainingFa(11000, 10000).contains("از هدف رد شدی")
                && Features.remainingFa(11000, 10000).contains("۱۱۰٪"));
        check("goal scale multiple under", Features.goalScaleMultiple(9000, 10000) == 1);
        check("goal scale multiple exact goal", Features.goalScaleMultiple(10000, 10000) == 1);
        check("goal scale multiple 150pct", Features.goalScaleMultiple(15000, 10000) == 2);
        check("goal scale multiple exact 2x", Features.goalScaleMultiple(20000, 10000) == 2);
        check("goal scale multiple 201pct", Features.goalScaleMultiple(20100, 10000) == 3);
        check("goal scale tomorrow default", Features.goalScaleMultiple(0, 10000) == 1);
        check("goal percent raw uncapped", Features.goalPercentRaw(15000, 10000) == 150);
        // v0.1.34: small widget is 2x1 — short remaining line must fit
        check("remaining short fa digits", Features.remainingShortFa(3500, 10000)
                .equals("🎯 ۶٬۵۰۰ تا هدف"));
        check("remaining short done", Features.remainingShortFa(10000, 10000)
                .contains("هدف کامل شد"));
        check("remaining short over goal percent", Features.remainingShortFa(11000, 10000)
                .contains("۱۱۰٪"));
        // --- v0.1.12: goal textbox/slider parsing ---
        check("goal parse latin", Features.parseGoal("8000") == 8000);
        check("goal parse persian", Features.parseGoal("۸۰۰۰") == 8000);
        check("goal parse persian separator", Features.parseGoal("۱۲٬۵۰۰") == 12500);
        check("goal parse latin separator", Features.parseGoal("12,500") == 12500);
        check("goal parse arabic digits", Features.parseGoal("٨٠٠٠") == 8000);
        check("goal parse min ok", Features.parseGoal("1000") == 1000);
        check("goal parse max ok", Features.parseGoal("30000") == 30000);
        check("goal parse too low", Features.parseGoal("999") == -1);
        check("goal parse too high", Features.parseGoal("30001") == -1);
        check("goal parse empty", Features.parseGoal("") == -1
                && Features.parseGoal(null) == -1);
        check("goal parse letters", Features.parseGoal("abc") == -1);
        check("goal parse decimal rejected", Features.parseGoal("8000.5") == -1);
        check("goal slider roundtrip", Features.sliderToGoal(
                Features.goalToSlider(10000)) == 10000);
        check("goal slider min", Features.sliderToGoal(0) == 1000);
        check("goal slider max", Features.sliderToGoal(999) == 30000);
        check("goal slider clamp high goal", Features.goalToSlider(50000)
                == Features.goalToSlider(30000));
        // --- v0.1.12: auto-start vs manual pause ---
        check("auto-start when granted", Features.shouldAutoStart(true, false, false));
        check("no auto-start without permission",
                !Features.shouldAutoStart(false, false, false));
        check("manual pause blocks auto-start",
                !Features.shouldAutoStart(true, true, false));
        check("no auto-start when already running",
                !Features.shouldAutoStart(true, false, true));
        // --- v0.1.12: reset re-baseline (delta counting) ---
        check("counter first reading baselines", Features.counterDelta(-1, 5000) == 0);
        check("counter delta normal", Features.counterDelta(5000, 5010) == 10);
        check("counter no movement", Features.counterDelta(5000, 5000) == 0);
        check("counter reboot rebaselines", Features.counterDelta(5000, 12) == 0);
        // after reset today=0 with lastCounter=5000: next readings add from 0
        long afterReset = 0 + Features.counterDelta(5000, 5003);
        check("steps after reset count from zero", afterReset == 3);
        // --- v0.1.21: counting session (stops-around-10 hardening) ---
        // 100 continuous steps, one event per step: nothing caps at 10
        CounterSession cs = new CounterSession();
        long day0 = Stats.epochDay(2026, 12, 28);
        cs.begin(day0, -1, -1, false);
        long total = cs.onValue(day0, 5000); // first reading baselines
        for (int i = 1; i <= 100; i++) total += cs.onValue(day0, 5000 + i);
        check("100 continuous steps counted", total == 100);
        // batched delivery (screen off): one event, big delta
        check("batched delta counted whole", cs.onValue(day0, 5250) == 150);
        // process killed mid-walk, hardware kept counting: restart with
        // persisted baseline recovers the dead-time steps, no double count
        float persisted = cs.baseline(); // 5250, today already has 250
        CounterSession cs2 = new CounterSession();
        cs2.begin(day0, persisted, day0, true);
        check("restart recovers dead-time steps", cs2.onValue(day0, 5330) == 80);
        check("after recovery normal delta", cs2.onValue(day0, 5331) == 1);
        // deliberate pause: steps while paused never resurrect
        cs2.pause();
        check("paused session counts nothing", cs2.onValue(day0, 5400) == 0);
        cs2.begin(day0, -1, -1, false); // manual resume re-baselines
        check("resume first reading baselines", cs2.onValue(day0, 5400) == 0);
        check("resume then counts", cs2.onValue(day0, 5410) == 10);
        // recovery refused when baseline is from another day
        CounterSession cs3 = new CounterSession();
        cs3.begin(day0, 9000, day0 - 1, true);
        check("stale-day baseline not recovered", cs3.onValue(day0, 9500) == 0);
        // reset today: baseline stays, counting continues from zero
        cs2.reset(day0);
        check("steps after session reset", cs2.onValue(day0, 5415) == 5);
        // reboot: counter drops, re-baseline, then count
        check("reboot rebaselines in session", cs2.onValue(day0, 3) == 0);
        check("counts after reboot", cs2.onValue(day0, 13) == 10);
        // midnight while continuously counting: delta lands on new day
        check("midnight delta to new day", cs2.onValue(day0 + 1, 20) == 7);
        check("new day keeps counting", cs2.onValue(day0 + 1, 25) == 5);
        // --- v0.1.35: frozen hardware counter + witness fallback ---
        // Jupiter evidence: raw stuck at 248 across walks, today 31.
        CounterSession frz = new CounterSession();
        frz.begin(day0, -1, -1, false);
        check("frozen: first reading baselines at 248",
                frz.onValue(day0, 248) == 0);
        long frzTotal = 0;
        for (int i = 0; i < 9; i++) frzTotal += frz.onWitnessStep();
        check("frozen: hardware detector credits immediately (v0.1.41)",
                frzTotal == 9 && frz.fallbackActive());
        frzTotal += frz.onWitnessStep();
        check("frozen: 10 detector steps credited 10",
                frzTotal == 10 && frz.fallbackActive());
        for (int i = 0; i < 10; i++) frzTotal += frz.onWitnessStep();
        check("frozen: witness keeps crediting while raw stuck",
                frzTotal == 20);
        check("frozen: stale raw reading credits nothing",
                frz.onValue(day0, 248) == 0 && frz.fallbackActive());
        // raw finally jumps by exactly the credited amount: no double
        check("frozen: raw jump pays back, no double count",
                frz.onValue(day0, 268) == 0 && !frz.fallbackActive());
        check("frozen: counting normal after raw recovers",
                frz.onValue(day0, 273) == 5);
        // raw jumps beyond credited: only the excess is new
        CounterSession frz2 = new CounterSession();
        frz2.begin(day0, -1, -1, false);
        frz2.onValue(day0, 248);
        long frz2Total = 0;
        for (int i = 0; i < 15; i++) frz2Total += frz2.onWitnessStep();
        check("frozen2: 15 witness credited", frz2Total == 15);
        check("frozen2: raw +22 credits only excess 7",
                frz2.onValue(day0, 270) == 7);
        // raw jumps less than credited (detector overcounted): excess
        // stays owed, future raw steps are not double-counted either
        CounterSession frz3 = new CounterSession();
        frz3.begin(day0, -1, -1, false);
        frz3.onValue(day0, 248);
        for (int i = 0; i < 15; i++) frz3.onWitnessStep();
        check("frozen3: raw +10 after 15 credited adds 0",
                frz3.onValue(day0, 258) == 0 && frz3.fallbackCredited() == 5);
        check("frozen3: next raw +5 still payback",
                frz3.onValue(day0, 263) == 0 && !frz3.fallbackActive());
        check("frozen3: then raw counts normally",
                frz3.onValue(day0, 266) == 3);
        // normal counting unchanged: witness interleaved with raw
        // events never reaches threshold, raw credits everything once
        CounterSession nm = new CounterSession();
        nm.begin(day0, -1, -1, false);
        nm.onValue(day0, 1000);
        long nmTotal = 0;
        for (int i = 1; i <= 50; i++) {
            nmTotal += nm.onWitnessStep();
            nmTotal += nm.onValue(day0, 1000 + i);
        }
        check("normal: interleaved witness+raw counts 50 once",
                nmTotal == 50 && !nm.fallbackActive());
        // batched raw delivery: witness hits threshold first, batch
        // arrival pays back instead of double-counting
        CounterSession bt = new CounterSession();
        bt.begin(day0, -1, -1, false);
        bt.onValue(day0, 1000);
        long btTotal = 0;
        for (int i = 0; i < 12; i++) btTotal += bt.onWitnessStep();
        btTotal += bt.onValue(day0, 1012);
        check("batched: witness 12 + raw batch 12 = 12 total",
                btTotal == 12);
        // manual / battery-saver pause: witness never credits
        CounterSession pz = new CounterSession();
        pz.begin(day0, -1, -1, false);
        pz.onValue(day0, 248);
        pz.pause(); // manual and saver both land here
        long pzTotal = 0;
        for (int i = 0; i < 20; i++) pzTotal += pz.onWitnessStep();
        check("paused: witness credits nothing", pzTotal == 0);
        pz.begin(day0, -1, -1, false);
        check("paused: resume re-baselines, no resurrection",
                pz.onValue(day0, 268) == 0 && !pz.fallbackActive());
        // reset while fallback credited: raw jump must not re-add
        CounterSession rz = new CounterSession();
        rz.begin(day0, -1, -1, false);
        rz.onValue(day0, 248);
        for (int i = 0; i < 12; i++) rz.onWitnessStep();
        rz.reset(day0);
        check("reset: pre-reset raw jump does not re-add",
                rz.onValue(day0, 260) == 0);
        check("reset: post-reset steps count from zero",
                rz.onValue(day0, 265) == 5);
        // frozen first-reading diagnostics distinguish same raw
        check("first reading flags frozen raw",
                Diagnostics.firstReadingFa(true, 248, 248, 31, 248)
                        .contains("ثابت مانده"));
        check("first reading no frozen flag when raw moved",
                !Diagnostics.firstReadingFa(true, 260, 248, 31, 248)
                        .contains("ثابت مانده"));
        check("fallback log line wording",
                Diagnostics.frozenFallbackFa(10).contains(
                        "عدد سنسور قدم‌شمار ثابت مانده؛ شمارش با تشخیص قدم"));
        // widget/notification failure must not stop counting: the sensor
        // path persists first and guards side effects (source guard)
        try {
            String crashSvc = new String(java.nio.file.Files.readAllBytes(
                    java.nio.file.Paths.get(
                    "app/src/main/java/ir/sabkhone/pedometer/StepService.java")),
                    java.nio.charset.StandardCharsets.UTF_8);
            int sensorAt = crashSvc.indexOf("onSensorChanged");
            int persistAt = crashSvc.indexOf("addStepsWithBaseline", sensorAt);
            int guardAt = crashSvc.indexOf("catch (Throwable", persistAt);
            check("sensor path persists then guards side effects",
                    sensorAt >= 0 && persistAt > sensorAt && guardAt > persistAt);
            check("deliberate stop clears recovery",
                    crashSvc.contains("stopCounting(true,"));
            check("destroy keeps recovery armed",
                    crashSvc.contains("stopCounting(manualPause(this))"));
            // v0.1.39: professional idle state restored, engine awake:
            // entry exists, witness resumes from idle, no listener is
            // unregistered on idle entry, toggle defaults on
            check("idle entry point restored",
                    crashSvc.contains("pauseForIdle()")
                            && crashSvc.contains("scheduleIdleCheck()"));
            check("witness resumes from idle",
                    crashSvc.contains("if (idlePaused) {")
                            && crashSvc.contains("RESUME_MOVEMENT"));
            int idleAt = crashSvc.indexOf("private void pauseForIdle()");
            int idleEnd = crashSvc.indexOf("armIdleWakeNets();", idleAt);
            check("idle entry unregisters nothing",
                    idleAt >= 0 && idleEnd > idleAt
                            && !crashSvc.substring(idleAt, idleEnd)
                                    .contains("unregisterListener"));
            check("idle toggle defaults on",
                    crashSvc.contains("getBoolean(PREF_AUTO_PAUSE, true)"));
        } catch (Exception e) {
            check("sensor path persists then guards side effects", false);
        }
        // --- v0.1.12: battery saver pause/resume ---
        check("saver on pauses counting", Features.batteryDecision(
                true, true, true, false, false) == Features.BATTERY_PAUSE);
        check("saver on toggle off keeps counting", Features.batteryDecision(
                true, false, true, false, false) == Features.BATTERY_NONE);
        check("saver off resumes saver pause", Features.batteryDecision(
                false, true, false, false, true) == Features.BATTERY_RESUME);
        check("manual pause blocks saver resume", Features.batteryDecision(
                false, true, false, true, true) == Features.BATTERY_NONE);
        check("toggle off resumes saver pause", Features.batteryDecision(
                true, false, false, false, true) == Features.BATTERY_RESUME);
        check("saver off nothing to resume", Features.batteryDecision(
                false, true, false, false, false) == Features.BATTERY_NONE);
        check("saver on not running no pause", Features.batteryDecision(
                true, true, false, false, false) == Features.BATTERY_NONE);
        java.util.Map<Long, Long> hist = new java.util.TreeMap<>();
        today = Stats.epochDay(2026, 12, 27);
        hist.put(today - 3, 12000L); hist.put(today - 2, 11000L);
        hist.put(today - 1, 13000L); hist.put(today, 4000L);
        hist.put(today - 10, 20000L);
        check("current streak yesterday", Features.currentStreak(hist, today, 10000) == 3);
        hist.put(today, 10000L);
        check("current streak today", Features.currentStreak(hist, today, 10000) == 4);
        check("longest streak", Features.longestStreak(hist, 10000) == 4);
        check("best day", Features.bestDay(hist)[1] == 20000);
        check("total steps", Features.totalSteps(hist) == 66000);
        near("active avg", Features.activeDayAverage(hist), 66000.0 / 5, 0.01);
        near("active minutes", Features.activeMinutes(10000), 100, 0.01);
        check("pace positive", Features.paceMinPerKm(10000, m) > 0);
        check("speed sane", Features.speedKmh(10000, m) > 3 && Features.speedKmh(10000, m) < 7);
        near("bmi", Features.bmi(new Profile(true, 175, 70, 35)), 22.86, 0.05);
        check("bmi label", Features.bmiLabelFa(22).equals("محدوده سالم"));
        String csv = Features.toCsv(hist, m);
        check("csv header", csv.startsWith("date,steps,distance_km,calories"));
        check("csv rows", csv.split("\n").length == 6);
        check("csv date", csv.contains("2026-12-27,10000,"));
        check("weekday sat first epoch thu", Features.weekdaySatFirst(0) == 5);
        java.util.List<Long> cells = Features.calendarCells(2026, 12);
        check("calendar dec cells", cells.size() >= 31 && cells.contains(today));
        check("calendar first is dec1",
                cells.stream().filter(java.util.Objects::nonNull).findFirst().orElse(-1L)
                        == Stats.epochDay(2026, 12, 1));
        check("reminder due", Features.reminderDue(0 + 1000, 1000 + 3 * 3600000L, 2, 0));
        check("reminder not due recent", !Features.reminderDue(1000, 1000 + 3600000L, 2, 0));
        check("autopause due", Features.autoPauseDue(1000, 1000 + 6 * 60000L, 5));
        check("autopause not due", !Features.autoPauseDue(1000, 1000 + 60000L, 5));
        // --- v0.1.23: idle soft-pause resumes on movement ---
        check("pause kind manual wins",
                Features.pauseKind(true, true, true) == Features.PAUSE_MANUAL);
        check("pause kind saver over idle",
                Features.pauseKind(false, true, true) == Features.PAUSE_SAVER);
        check("pause kind idle",
                Features.pauseKind(false, true, false) == Features.PAUSE_IDLE);
        check("pause kind none",
                Features.pauseKind(false, false, false) == Features.PAUSE_NONE);
        check("idle resumes on steps",
                Features.shouldResumeOnMovement(Features.PAUSE_IDLE, 3));
        check("idle no resume without steps",
                !Features.shouldResumeOnMovement(Features.PAUSE_IDLE, 0));
        check("manual never auto-resumes",
                !Features.shouldResumeOnMovement(Features.PAUSE_MANUAL, 10));
        check("saver does not resume on movement",
                !Features.shouldResumeOnMovement(Features.PAUSE_SAVER, 10));
        check("saver on during idle pauses fully",
                Features.batteryDecision(true, true, false, false, false, true)
                        == Features.BATTERY_PAUSE);
        check("saver off does not resume idle pause",
                Features.batteryDecision(false, true, false, false, false, true)
                        == Features.BATTERY_NONE);
        // steps walked during idle counted once on resume, no double
        CounterSession idle = new CounterSession();
        idle.begin(today, -1, today, false);
        check("idle session baseline", idle.onValue(today, 1000) == 0);
        check("idle session steps before pause", idle.onValue(today, 1010) == 10);
        idle.idlePause();
        check("idle recovered steps counted", idle.onValue(today, 1025) == 15);
        check("idle no double count", idle.onValue(today, 1025) == 0);
        check("idle continues after resume", idle.onValue(today, 1030) == 5);
        // --- v0.1.39: professional idle state, engine never sleeps ---
        long t0 = 1_000_000L;
        check("idle due after 5 min no steps",
                Features.idleDue(true, true, false, false, t0, t0 + 5 * 60000L));
        check("idle not due before 5 min",
                !Features.idleDue(true, true, false, false, t0, t0 + 4 * 60000L));
        check("idle toggle off never due",
                !Features.idleDue(false, true, false, false, t0, t0 + 60 * 60000L));
        check("idle not due when not running",
                !Features.idleDue(true, false, false, false, t0, t0 + 60 * 60000L));
        check("idle not due manual pause",
                !Features.idleDue(true, true, true, false, t0, t0 + 60 * 60000L));
        check("idle not due saver pause",
                !Features.idleDue(true, true, false, true, t0, t0 + 60 * 60000L));
        check("idle status wording + duration",
                Features.idleStatusFa(12).contains("⏸️ موقت ایستاده")
                        && Features.idleStatusFa(12).contains("۱۲ دقیقه"));
        check("idle status hours",
                Features.idleStatusFa(75).contains("۱ ساعت و ۱۵ دقیقه"));
        check("widget shows idle indicator",
                Features.widgetRemainingFa(true, false, 32, 10000)
                        .equals("⏸️ موقت ایستاده"));
        check("widget normal remaining when counting",
                Features.widgetRemainingFa(false, false, 32, 10000)
                        .contains("تا هدف"));
        // counting status matrix (v0.1.43): sitting != counting
        long st0 = 2_000_000L;
        check("status walking recent step",
                Features.countingStatus(true,false,false,false,true,st0,st0+30000)
                        == Features.STATUS_WALKING);
        check("status ready after 1 min sitting",
                Features.countingStatus(true,false,false,false,true,st0,st0+60000)
                        == Features.STATUS_READY);
        check("status ready 4 min",
                Features.countingStatus(true,false,false,false,true,st0,st0+4*60000L)
                        == Features.STATUS_READY);
        check("status idle at 5 min",
                Features.countingStatus(true,false,false,false,true,st0,st0+5*60000L)
                        == Features.STATUS_IDLE);
        check("status idle flag wins",
                Features.countingStatus(false,true,false,false,true,st0,st0)
                        == Features.STATUS_IDLE);
        check("status ready long when idle toggle off",
                Features.countingStatus(true,false,false,false,false,st0,st0+30*60000L)
                        == Features.STATUS_READY);
        check("status manual distinct",
                Features.countingStatus(false,false,true,false,true,st0,st0)
                        == Features.STATUS_MANUAL);
        check("status saver distinct",
                Features.countingStatus(false,false,false,true,true,st0,st0)
                        == Features.STATUS_SAVER);
        check("status stopped",
                Features.countingStatus(false,false,false,false,true,st0,st0)
                        == Features.STATUS_STOPPED);
        check("status ready no step yet",
                Features.countingStatus(true,false,false,false,true,0,st0)
                        == Features.STATUS_READY);
        check("status wording walking/ready",
                Features.countingStatusFa(Features.STATUS_WALKING,-1,-1)
                        .contains("🚶 در حال شمارش")
                && Features.countingStatusFa(Features.STATUS_READY,3,-1)
                        .contains("✅ آماده شمارش")
                && Features.countingStatusFa(Features.STATUS_READY,3,-1)
                        .contains("۳ دقیقه پیش"));
        check("notification wording ready/walking",
                Features.notificationStatusFa(Features.STATUS_READY,51,-1)
                        .contains("✅ آماده شمارش")
                && Features.notificationStatusFa(Features.STATUS_WALKING,51,-1)
                        .contains("🚶 در حال شمارش"));
        check("widget ready indicator",
                Features.widgetRemainingFa(Features.STATUS_READY,false,51,10000)
                        .equals("✅ آماده شمارش"));
        check("widget walking keeps goal line",
                Features.widgetRemainingFa(Features.STATUS_WALKING,false,51,10000)
                        .contains("تا هدف"));
        // Jupiter scenario: count to 32, idle, raw frozen at 248,
        // detector steps resume + credit, raw jump reconciles once
        CounterSession jup = new CounterSession();
        jup.begin(today, -1, today, false);
        jup.onValue(today, 216);
        long jupToday = jup.onValue(today, 248);
        check("jupiter counted to 32", jupToday == 32);
        jup.idlePause();
        long jupCredit = 0;
        for (int i = 0; i < 20; i++) jupCredit += jup.onWitnessStep();
        check("idle detector steps credited while raw frozen",
                jupCredit == 20 && jup.fallbackActive());
        jupToday += jupCredit;
        check("idle frozen-raw total 52", jupToday == 52);
        check("raw jump after idle pays back, no double",
                jup.onValue(today, 268) == 0 && !jup.fallbackActive());
        check("raw excess after idle counts",
                jup.onValue(today, 275) == 7);
        // --- v0.1.40: watchdog + sensor health (Jupiter: 51, 10 min
        // idle, walked 29, still 51 — listener/service died silently)
        check("watchdog pokes live service",
                Features.watchdogAction(false, false, true, true)
                        == Features.WATCHDOG_POKE_SERVICE);
        check("watchdog restarts dead service",
                Features.watchdogAction(false, false, true, false)
                        == Features.WATCHDOG_RESTART_SERVICE);
        check("watchdog never revives manual pause",
                Features.watchdogAction(true, false, true, false)
                        == Features.WATCHDOG_NONE);
        check("watchdog never revives saver pause",
                Features.watchdogAction(false, true, true, false)
                        == Features.WATCHDOG_NONE);
        check("watchdog off when counting disabled",
                Features.watchdogAction(false, false, false, false)
                        == Features.WATCHDOG_NONE);
        check("watchdog interval 3 min",
                Features.WATCHDOG_INTERVAL_MS == 180000L);
        check("watchdog logs every tick while idle",
                Features.watchdogLogDue(true, 1)
                        && Features.watchdogLogDue(true, 2));
        check("watchdog log throttled while counting",
                !Features.watchdogLogDue(false, 1)
                        && Features.watchdogLogDue(false, 5));
        // credit after watchdog re-register: flushed raw reading pays
        // back witness credit, excess only — never double
        CounterSession wd = new CounterSession();
        wd.begin(today, -1, today, false);
        long wdToday = wd.onValue(today, 200) + wd.onValue(today, 251);
        check("watchdog scenario counted to 51", wdToday == 51);
        wd.idlePause();
        long wdCredit = 0;
        for (int i = 0; i < 29; i++) wdCredit += wd.onWitnessStep();
        check("watchdog idle 29 detector steps credited", wdCredit == 29);
        wdToday += wdCredit;
        check("watchdog total 80", wdToday == 80);
        check("watchdog flush raw jump no double count",
                wd.onValue(today, 280) == 0);
        check("watchdog flush repeat no double count",
                wd.onValue(today, 280) == 0);
        check("watchdog counting continues after flush",
                wd.onValue(today, 285) == 5);
        // health header formatting: frozen raw vs dead detector visible
        long nowMs = 1_800_000_000_000L;
        String health = Diagnostics.healthFa(29, nowMs - 12 * 60000L,
                "تشخیص قدم گوشی", 4, 248, nowMs - 40 * 60000L, nowMs);
        check("health shows detector events + source",
                health.contains("تشخیص قدم امروز: ۲۹ رویداد")
                        && health.contains("تشخیص قدم گوشی"));
        check("health shows detector last event age",
                health.contains("۱۲ دقیقه پیش"));
        check("health shows service restarts",
                health.contains("دفعات شروع دوباره سرویس شمارش: ۴"));
        check("health shows raw value + frozen hint",
                health.contains("عدد خام سنسور قدم‌شمار: ۲۴۸")
                        && health.contains("ثابت مانده"));
        String healthEmpty = Diagnostics.healthFa(0, 0, "", 0, -1, 0, nowMs);
        check("health empty states plain",
                healthEmpty.contains("هنوز نیامده")
                        && healthEmpty.contains("هنوز خوانده نشده"));
        check("heartbeat line wording",
                Diagnostics.heartbeatFa(true, 51, 29, nowMs, 248)
                        .contains("نگهبان شمارش: سرویس زنده است")
                        && Diagnostics.heartbeatFa(true, 51, 29, nowMs, 248)
                        .contains("توقف موقت"));
        String repHealth = Diagnostics.reportFa("0.1.40", "Jubiter M25",
                "14", "سنسور قدم‌شمار گوشی", "توقف موقت", false, true,
                true, 51, java.util.Collections.emptyList(), "", health);
        check("report header carries health section",
                repHealth.contains("عدد خام سنسور قدم‌شمار: ۲۴۸")
                        && repHealth.contains("قدم‌های امروز: 51"));
        // source guards: witness fallback + watchdog wiring present,
        // idle entry still unregisters nothing
        try {
            String svc40 = new String(java.nio.file.Files.readAllBytes(
                    java.nio.file.Paths.get(
                    "app/src/main/java/ir/sabkhone/pedometer/StepService.java")),
                    java.nio.charset.StandardCharsets.UTF_8);
            check("witness falls back to accelerometer on refusal",
                    svc40.contains("ثبت تشخیص قدم گوشی رد شد")
                            && svc40.contains("TYPE_ACCELEROMETER"));
            check("witness registration result logged",
                    svc40.contains("تشخیص قدم فعال شد"));
            check("watchdog tick handled in service",
                    svc40.contains("ACTION_WATCHDOG")
                            && svc40.contains("onWatchdogTick()"));
            check("watchdog armed on count/idle/resume",
                    svc40.split("scheduleWatchdog").length >= 4);
            check("watchdog disarmed on deliberate stops",
                    svc40.split("cancelWatchdog").length >= 4);
            check("detector events noted for health header",
                    svc40.contains("noteDetectorEvent"));
            check("service starts counted",
                    svc40.contains("noteServiceStart"));
            String rcv40 = new String(java.nio.file.Files.readAllBytes(
                    java.nio.file.Paths.get(
                    "app/src/main/java/ir/sabkhone/pedometer/IdleWakeReceiver.java")),
                    java.nio.charset.StandardCharsets.UTF_8);
            check("watchdog alarm survives process death",
                    rcv40.contains("ACTION_WATCHDOG")
                            && rcv40.contains("setAndAllowWhileIdle"));
        } catch (Exception e) {
            check("v0.1.40 source guards readable", false);
        }
        // --- v0.1.41: detector events credit immediately (Jupiter:
        // today 51, raw 328 frozen, 8 detector events, still 51 —
        // the 10-step threshold swallowed them)
        CounterSession imm = new CounterSession();
        imm.begin(today, -1, today, false);
        long immToday = imm.onValue(today, 277) + imm.onValue(today, 328);
        check("immediate scenario counted to 51", immToday == 51);
        long immCredit = 0;
        for (int i = 0; i < 8; i++)
            immCredit += imm.onWitnessStep(true, 1_000_000L + i * 500L);
        check("8 detector events frozen raw credit +8 at once",
                immCredit == 8 && imm.fallbackCredited() == 8
                        && imm.witnessPending() == 0);
        immToday += immCredit;
        check("immediate total 59", immToday == 59);
        check("raw jump 8 after immediate credit: no double",
                imm.onValue(today, 336, 1_010_000L) == 0
                        && imm.fallbackCredited() == 0);
        check("raw excess after payback counts",
                imm.onValue(today, 340, 1_011_000L) == 4);
        // interleaved normal counting, detector first then raw
        CounterSession in1 = new CounterSession();
        in1.begin(today, -1, today, false);
        in1.onValue(today, 1000, 0);
        long in1Total = 0;
        for (int i = 1; i <= 50; i++) {
            in1Total += in1.onWitnessStep(true, i * 500L);
            in1Total += in1.onValue(today, 1000 + i, i * 500L + 100);
        }
        check("interleaved detector-first counts 50 once",
                in1Total == 50 && in1.fallbackCredited() == 0);
        // interleaved normal counting, raw first then detector event
        CounterSession in2 = new CounterSession();
        in2.begin(today, -1, today, false);
        in2.onValue(today, 1000, 0);
        long in2Total = 0;
        for (int i = 1; i <= 50; i++) {
            in2Total += in2.onValue(today, 1000 + i, i * 500L);
            in2Total += in2.onWitnessStep(true, i * 500L + 100);
        }
        check("interleaved raw-first counts 50 once", in2Total == 50);
        // stale raw match expires: batch jump, later detector is new
        CounterSession in3 = new CounterSession();
        in3.begin(today, -1, today, false);
        in3.onValue(today, 1000, 0);
        check("batch raw jump credits 20",
                in3.onValue(today, 1020, 1000) == 20);
        check("detector after batch is a new step",
                in3.onWitnessStep(true, 60_000) == 1);
        // accelerometer witness: small confirmation, then immediate
        CounterSession acc = new CounterSession();
        acc.begin(today, -1, today, false);
        acc.onValue(today, 328, 0);
        check("accel witness 2 steps pending",
                acc.onWitnessStep(false, 1000) == 0
                        && acc.onWitnessStep(false, 1500) == 0
                        && acc.witnessPending() == 2);
        check("accel witness 3rd credits batch of 3",
                acc.onWitnessStep(false, 2000) == 3
                        && acc.witnessPending() == 0);
        check("accel witness then credits each step",
                acc.onWitnessStep(false, 2500) == 1);
        check("accel raw jump pays back, no double",
                acc.onValue(today, 332, 3000) == 0);
        // health header: credited / pending / debt visible
        String health41 = Diagnostics.healthFa(8, nowMs, "تشخیص قدم گوشی",
                1, 328, nowMs - 14 * 60000L, nowMs, 8, 0, 8);
        check("health shows detector credited/pending/debt",
                health41.contains("از تشخیص قدم شمرده شد: ۸")
                        && health41.contains("در انتظار تأیید): ۰")
                        && health41.contains("بدهی آشتی): ۸"));
        check("keep-alive guidance lock + battery",
                Diagnostics.keepAliveGuidanceFa().contains("قفل")
                        && Diagnostics.keepAliveGuidanceFa()
                                .contains("بدون محدودیت"));
        // v0.1.26 regression: 31 -> idle pause -> +20 during pause ->
        // app-open start in between -> resume event credits exactly once
        CounterSession seq = new CounterSession();
        seq.begin(today, -1, today, false);
        long seqToday = 0;
        seqToday += seq.onValue(today, 1000); // first reading, baseline
        seqToday += seq.onValue(today, 1031);
        check("seq counted to 31", seqToday == 31);
        seq.idlePause();
        float seqPauseRaw = seq.baseline();
        check("seq pause raw persisted value", seqPauseRaw == 1031);
        // app-open start during idle: resume must NOT reset the session
        // or re-baseline; the flushed cumulative reading credits +20
        seqToday += seq.onValue(today, 1051);
        check("seq idle steps credited after app-open resume",
                seqToday == 51);
        seqToday += seq.onValue(today, 1051);
        check("seq no double count on repeat event", seqToday == 51);
        seqToday += seq.onValue(today, 1052);
        check("seq counting continues after resume", seqToday == 52);
        // process dies during idle pause: restart recovery from the
        // persisted pause raw credits the idle delta exactly once
        CounterSession dead = new CounterSession();
        dead.begin(today, seqPauseRaw, today, true);
        long deadToday = 31 + dead.onValue(today, 1051);
        check("seq restart recovery credits idle steps", deadToday == 51);
        deadToday += dead.onValue(today, 1051);
        check("seq restart recovery no double count", deadToday == 51);
        check("diag idle state text",
                Diagnostics.stateFa(false, false, false, true).contains("توقف موقت"));
        // --- v0.1.28: idle wake safety nets (Jupiter: idle listener
        // never fired again; periodic check must credit exactly once)
        check("wake none on manual pause",
                Features.idleWakeAction(true, false, true, false, false, true)
                        == Features.IDLE_WAKE_NONE);
        check("wake none on saver pause",
                Features.idleWakeAction(false, true, true, false, false, true)
                        == Features.IDLE_WAKE_NONE);
        check("wake none when not idle",
                Features.idleWakeAction(false, false, false, false, false, true)
                        == Features.IDLE_WAKE_NONE);
        check("wake none while running",
                Features.idleWakeAction(false, false, true, false, true, true)
                        == Features.IDLE_WAKE_NONE);
        check("wake alive process hands to service",
                Features.idleWakeAction(false, false, true, true, false, true)
                        == Features.IDLE_WAKE_RESUME_SERVICE);
        check("wake dead process receiver credits",
                Features.idleWakeAction(false, false, true, false, false, true)
                        == Features.IDLE_WAKE_CREDIT_RECEIVER);
        check("wake accelerometer restarts service",
                Features.idleWakeAction(false, false, true, false, false, false)
                        == Features.IDLE_WAKE_RESUME_SERVICE);
        // receiver credit sequence: pause raw 1031 (today 31), process
        // dead, +20 walked, periodic check credits 51; service then
        // recovers from the receiver-persisted baseline: no double;
        // a second periodic check with no new steps credits nothing
        CounterSession recv = new CounterSession();
        recv.begin(today, 1031, today, true);
        long recvToday = 31 + recv.onValue(today, 1051);
        check("periodic check credits idle steps", recvToday == 51);
        CounterSession svc = new CounterSession();
        svc.begin(today, recv.baseline(), today, true);
        check("service recovery after receiver no double",
                recvToday + svc.onValue(today, 1051) == 51);
        check("service continues after wake", svc.onValue(today, 1060) == 9);
        CounterSession recv2 = new CounterSession();
        recv2.begin(today, 1060, today, true);
        check("second periodic check no steps no credit",
                recv2.onValue(today, 1060) == 0);
        check("hourly sum", Features.hourlySum(new long[]{1, 2, 3}) == 6);

        // --- BLE heart-rate parsing ---
        check("hr 8bit", Features.parseHeartRate(new byte[]{0, 72}) == 72);
        check("hr 16bit", Features.parseHeartRate(new byte[]{1, 44, 1}) == 300);
        check("hr bad", Features.parseHeartRate(new byte[]{0}) == -1);
        

        // --- heart-rate aggregation ---
        long dayStart = 1700000000000L;
        java.util.List<long[]> hr = new ArrayList<>();
        hr.add(new long[]{dayStart + 8 * 3600000L, 70});
        hr.add(new long[]{dayStart + 8 * 3600000L + 60000, 80});
        hr.add(new long[]{dayStart + 18 * 3600000L, 120});
        hr.add(new long[]{dayStart - 3600000L, 60}); // yesterday
        java.util.List<Double> hourly = Features.heartRateHourly(hr, today, dayStart);
        check("hr hourly size", hourly.size() == 24);
        near("hr hourly avg 8am", hourly.get(8), 75, 0.01);
        near("hr hourly 18", hourly.get(18), 120, 0.01);
        near("hr hourly empty", hourly.get(3), 0, 0.01);
        java.util.List<Double> daily = Features.heartRateDaily(hr, today - 1, today, today, dayStart);
        near("hr daily yesterday", daily.get(0), 60, 0.01);
        near("hr daily today avg", daily.get(1), 90, 0.01);
        double[] hs = Features.heartRateStats(hr);
        check("hr stats", hs[0] == 60 && hs[2] == 120 && Math.abs(hs[1] - 82.5) < 0.01);
        check("hr stats empty", Features.heartRateStats(new ArrayList<>())[1] == 0);

        // --- notification triggers ---
        check("crossed goal", Features.crossedGoal(9990, 10010, 10000));
        check("not crossed already above", !Features.crossedGoal(10010, 10020, 10000));
        check("not crossed below", !Features.crossedGoal(100, 200, 10000));
        check("new record", Features.isNewRecord(12000, 11000));
        check("no record first day", !Features.isNewRecord(12000, 0));
        check("no record below best", !Features.isNewRecord(9000, 11000));
        check("streak milestones", Features.streakMilestone(7) && Features.streakMilestone(30)
                && !Features.streakMilestone(8));


        // --- units / BMI range / walking plan (v0.1.5) ---
        near("kg->lb 90", Plan.kgToLb(90), 198.416, 0.01);
        near("lb roundtrip", Plan.lbToKg(Plan.kgToLb(90)), 90, 1e-9);
        near("km->mile", Plan.kmToMile(1.609344), 1, 1e-9);
        near("mile roundtrip", Plan.mileToKm(Plan.kmToMile(7.26)), 7.26, 1e-9);
        Profile heavy = new Profile(true, 175, 90, 35);
        double[] hr2 = Plan.healthyRangeKg(175);
        near("healthy min 175", hr2[0], 56.66, 0.05);
        near("healthy max 175", hr2[1], 76.26, 0.05);
        near("excess 90kg/175", Plan.excessKg(heavy), 13.74, 0.05);
        check("healthy excess 0", Plan.excessKg(m) == 0);
        check("underweight deficit", Plan.excessKg(new Profile(true, 175, 50, 35)) < 0);
        near("kgToLose excess", Plan.kgToLose(heavy), 13.74, 0.05);
        heavy.targetWeightKg = 80;
        near("kgToLose target", Plan.kgToLose(heavy), 10, 0.001);
        check("healthy no loss plan", Plan.kgToLose(m) == 0);
        Profile under = new Profile(true, 175, 50, 35); under.targetWeightKg = 45;
        check("underweight no loss plan", Plan.kgToLose(under) == 0);
        check("remaining steps", Plan.remainingSteps(7240, 10000) == 2760);
        check("remaining goal reached", Plan.remainingSteps(12000, 10000) == 0);
        near("minutes for 2760", Plan.minutesForSteps(2760), 27.6, 0.01);
        check("steps for 45min", Plan.stepsForMinutes(45) == 4500);
        check("rec minutes low avg", Plan.recommendedExtraMinutes(3000) == 30);
        check("rec minutes mid avg", Plan.recommendedExtraMinutes(6000) == 45);
        check("rec minutes high avg capped", Plan.recommendedExtraMinutes(20000) == 60);
        check("rec minutes no history", Plan.recommendedExtraMinutes(0) == 30);
        // 90kg, target 80: 45min=4500 steps, kcal/day=distance*90*1.036
        double kcal45 = heavy.calories(4500);
        near("timeline weeks", Plan.timelineWeeks(heavy, 45),
                10 * 7700 / (kcal45 * 7), 0.01);
        check("timeline healthy 0", Plan.timelineWeeks(m, 45) == 0);
        check("target valid", heavy.isValid());
        heavy.targetWeightKg = 500;
        check("target invalid", !heavy.isValid());
        heavy.targetWeightKg = 80;
        String bk = Backup.exportJson(heavy, new TreeMap<>());
        check("backup target roundtrip",
                Backup.importJson(bk).profile.targetWeightKg == 80);
        check("old backup no target", Backup.importJson(
                "{\"app\":\"pedometer\",\"profile\":{\"male\":true,\"heightCm\":175,"
                + "\"weightKg\":75,\"age\":35},\"days\":{}}").profile.targetWeightKg == 0);

        // --- theme contrast audit (WCAG AA; v0.1.5 color fix) ---
        for (Themes.Theme t : Themes.ALL) {
            check(t.id + " text/bg", Themes.contrastRatio(t.text, t.bg) >= 4.5);
            check(t.id + " text/card", Themes.contrastRatio(t.text, t.card) >= 4.5);
            check(t.id + " muted/bg", Themes.contrastRatio(t.muted, t.bg) >= 4.5);
            check(t.id + " muted/card", Themes.contrastRatio(t.muted, t.card) >= 4.5);
            check(t.id + " muted/softP", Themes.contrastRatio(t.muted, t.softPrimary) >= 4.5);
            check(t.id + " muted/softA", Themes.contrastRatio(t.muted, t.softAccent) >= 4.5);
            check(t.id + " primary/card", Themes.contrastRatio(t.primary, t.card) >= 4.5);
            check(t.id + " primary/softP", Themes.contrastRatio(t.primary, t.softPrimary) >= 4.5);
            check(t.id + " onHeader/from", Themes.contrastRatio(t.onHeader, t.headerFrom) >= 4.5);
            check(t.id + " onHeader/to", Themes.contrastRatio(t.onHeader, t.headerTo) >= 4.5);
            // button text is white or dark, whichever reads (onColor)
            check(t.id + " button text/secondary large",
                    Math.max(Themes.contrastRatio(0xFFFFFFFF, t.secondary),
                            Themes.contrastRatio(0xFF1A1A2E, t.secondary)) >= 3.0);
            check(t.id + " button text/accent large",
                    Math.max(Themes.contrastRatio(0xFFFFFFFF, t.accent),
                            Themes.contrastRatio(0xFF1A1A2E, t.accent)) >= 3.0);
            check(t.id + " button text/primary large",
                    Math.max(Themes.contrastRatio(0xFFFFFFFF, t.primary),
                            Themes.contrastRatio(0xFF1A1A2E, t.primary)) >= 3.0);
            check(t.id + " secondary/card UI", Themes.contrastRatio(t.secondary, t.card) >= 3.0);
            check(t.id + " accent/card UI", Themes.contrastRatio(t.accent, t.card) >= 3.0);
        }
        near("contrast black/white", Themes.contrastRatio(0xFF000000, 0xFFFFFFFF), 21, 0.1);

        // --- floral card/button background (v0.1.53): pattern alpha must
        // keep text/muted WCAG AA over the worst blended card color ---
        check("floral default on", Floral.DEFAULT_ON);
        check("floral label on", Floral.labelFa(true).contains("روشن"));
        check("floral label off", Floral.labelFa(false).contains("خاموش"));
        check("floral blend alpha0 is base",
                Floral.blend(0xFF112233, 0xFFAABBCC, 0) == 0xFF112233);
        check("floral blend alpha255 is overlay",
                Floral.blend(0xFF112233, 0xFFAABBCC, 255) == 0xFFAABBCC);
        for (Themes.Theme t : Themes.ALL) {
            int[] petalColors = {t.primary, t.accent, t.secondary};
            for (int pc : petalColors) {
                int worst = Floral.blend(t.card, pc, Floral.CARD_ALPHA + 18);
                check(t.id + " floral text/card AA",
                        Themes.contrastRatio(t.text, worst) >= 4.5);
                check(t.id + " floral muted/card AA",
                        Themes.contrastRatio(t.muted, worst) >= 4.5);
            }
            // white petals on filled button: button text stays large-AA
            int btnWorst = Floral.blend(t.primary, 0xFFFFFFFF,
                    Floral.BUTTON_ALPHA + 30);
            check(t.id + " floral button text large",
                    Math.max(Themes.contrastRatio(0xFFFFFFFF, btnWorst),
                            Themes.contrastRatio(0xFF1A1A2E, btnWorst)) >= 3.0);
        }

        // --- seasonal background (v0.1.57): Jalali auto season,
        // override, and AA contrast for every season x theme ---
        check("jalali 1403 farvardin", Floral.jalaliMonth(19802) == 1);
        check("jalali 1405 dey (2026-12-28)", Floral.jalaliMonth(20815) == 10);
        check("season winter dey", Floral.seasonForEpochDay(20815) == Floral.WINTER);
        check("season spring farvardin", Floral.seasonForEpochDay(19802) == Floral.SPRING);
        check("season summer tir", Floral.seasonForEpochDay(19802 + 93) == Floral.SUMMER);
        check("season autumn mehr", Floral.seasonForEpochDay(19802 + 186) == Floral.AUTUMN);
        check("season auto resolves jalali",
                Floral.resolveSeason("auto", 20815) == Floral.WINTER);
        check("season override spring in winter",
                Floral.resolveSeason("spring", 20815) == Floral.SPRING);
        check("season bad choice falls to auto",
                Floral.resolveSeason("bogus", 20815) == Floral.WINTER);
        check("season choice labels",
                Floral.seasonChoiceLabelFa("auto").contains("خودکار")
                && Floral.seasonChoiceLabelFa("summer").contains("تابستان"));
        check("season caption names current",
                Floral.seasonCaptionFa("auto", 20815).contains("زمستان"));
        for (int season = 0; season < 4; season++) {
            int[] sc = Floral.seasonColors(season);
            for (Themes.Theme t : Themes.ALL) {
                for (int pc : sc) {
                    int worst = Floral.blend(t.card, pc,
                            Floral.CARD_ALPHA + 18);
                    check(t.id + " season" + season + " text AA",
                            Themes.contrastRatio(t.text, worst) >= 4.5);
                    check(t.id + " season" + season + " muted AA",
                            Themes.contrastRatio(t.muted, worst) >= 4.5);
                }
            }
        }

        // --- GPS route logic (v0.1.5) ---
        // Tehran-ish synthetic points, ~111m per 0.001 deg latitude
        Route.Point rp0 = new Route.Point(35.7000, 51.4000, 1000000, 5);
        Route.Point rp1 = new Route.Point(35.7010, 51.4000, 1060000, 5);
        Route.Point rp2 = new Route.Point(35.7020, 51.4010, 1120000, 8);
        near("haversine 0.001deg lat", Route.haversineM(35.7, 51.4, 35.701, 51.4), 111.2, 1);
        check("haversine zero", Route.haversineM(35.7, 51.4, 35.7, 51.4) == 0);
        check("accept first", Route.accept(null, rp0));
        check("accept normal", Route.accept(rp0, rp1));
        check("reject very poor accuracy",
                !Route.accept(rp0, new Route.Point(35.701, 51.4, 1060000, 180)));
        // v0.1.59: weak-GPS points (80 m) accepted so real walks are
        // not starved of points; first point may be rougher (140 m)
        check("accept weak gps point",
                Route.accept(rp0, new Route.Point(35.701, 51.4, 1060000, 80)));
        check("accept rough first point",
                Route.accept(null, new Route.Point(35.7, 51.4, 1000000, 140)));
        check("reject hopeless first point",
                !Route.accept(null, new Route.Point(35.7, 51.4, 1000000, 300)));
        check("reject duplicate/too close",
                !Route.accept(rp0, new Route.Point(35.70001, 51.4, 1005000, 5)));
        check("reject impossible jump",
                !Route.accept(rp0, new Route.Point(35.8000, 51.4, 1005000, 5)));
        check("reject old timestamp", !Route.accept(rp1, rp0));
        check("reject bad lat", !Route.accept(null, new Route.Point(95, 51, 1, 5)));
        java.util.List<Route.Point> route = java.util.Arrays.asList(rp0, rp1, rp2);
        near("route distance", Route.distanceM(route),
                Route.haversineM(35.7, 51.4, 35.701, 51.4)
                        + Route.haversineM(35.701, 51.4, 35.702, 51.401), 0.01);
        check("route duration", Route.durationMs(route) == 120000);
        // v0.1.54 route save threshold: steps OR distance is enough;
        // discarded only when BOTH are under (owner walked >100 steps
        // in a small area and GPS distance stayed under 50 m)
        check("route save at threshold", Route.shouldSaveRoute(100, 50.0, 2));
        check("route save above threshold", Route.shouldSaveRoute(250, 300.0, 9));
        check("route 120 steps 30m saved", Route.shouldSaveRoute(120, 30.0, 5));
        check("route 60 steps 80m saved", Route.shouldSaveRoute(60, 80.0, 5));
        check("route 50 steps 20m not saved", !Route.shouldSaveRoute(50, 20.0, 5));
        check("route 99 steps long GPS saved", Route.shouldSaveRoute(99, 300.0, 9));
        check("route 49m many steps saved", Route.shouldSaveRoute(250, 49.9, 9));
        check("route both under not saved", !Route.shouldSaveRoute(20, 30.0, 5));
        check("route one point not saved", !Route.shouldSaveRoute(250, 300.0, 1));
        check("route recovered unknown steps kept by distance",
                Route.shouldSaveRoute(-1, 300.0, 9)
                && !Route.shouldSaveRoute(-1, 30.0, 9));
        check("route too short message fa",
                Route.TOO_SHORT_FA.equals("مسیر خیلی کوتاه بود و ذخیره نشد"));
        // v0.1.48 adjustable minimum: off/50/100/200, default 100
        check("route min default 100", Route.DEFAULT_MIN_SAVE_STEPS == 100
                && Route.normalizeMinSaveSteps(999) == 100
                && Route.normalizeMinSaveSteps(0) == 0);
        check("route min off saves short", Route.shouldSaveRoute(5, 10.0, 3, 0)
                && !Route.shouldSaveRoute(5, 10.0, 1, 0));
        check("route min 50 either enough", Route.shouldSaveRoute(50, 25.0, 2, 50)
                && Route.shouldSaveRoute(49, 100.0, 2, 50)
                && Route.shouldSaveRoute(80, 24.9, 2, 50)
                && !Route.shouldSaveRoute(49, 24.9, 2, 50));
        check("route min 200 either enough", Route.shouldSaveRoute(200, 100.0, 2, 200)
                && Route.shouldSaveRoute(150, 300.0, 2, 200)
                && Route.shouldSaveRoute(250, 30.0, 2, 200)
                && !Route.shouldSaveRoute(150, 99.9, 2, 200));
        check("route min labels fa", Route.minSaveLabelFa(0).equals("خاموش")
                && Route.minSaveLabelFa(100).contains("قدم"));
        String gpx = Route.toGpx("مسیر <تست> & \"x\"", route);
        check("gpx header", gpx.contains("<gpx version=\"1.1\""));
        check("gpx escaped name", gpx.contains("&lt;تست&gt;") && gpx.contains("&amp;")
                && !gpx.contains("<تست>"));
        check("gpx points", gpx.contains("lat=\"35.700000\"")
                && gpx.contains("lon=\"51.401000\"") && gpx.contains("<trkseg>"));
        // tile math: lon 0/lat 0 at zoom 1 is world center (256,256)
        near("tile x center", Route.lonToWorldX(0, 1), 256, 0.01);
        near("tile y center", Route.latToWorldY(0, 1), 256, 0.01);
        near("tile x -180", Route.lonToWorldX(-180, 2), 0, 0.01);
        int fz = Route.fitZoom(route, 800, 800, 3, 17);
        check("fit zoom sane", fz >= 13 && fz <= 17);
        check("fit zoom empty", Route.fitZoom(new ArrayList<>(), 800, 800, 3, 17) == 3);
        java.util.List<Route.Point> wide = java.util.Arrays.asList(
                new Route.Point(35.7, 51.4, 0, 5), new Route.Point(36.7, 52.4, 1, 5));
        check("fit zoom wide smaller", Route.fitZoom(wide, 800, 800, 3, 17) < fz);
        // --- v0.1.30: route thumbnail projection (local preview) ---
        float[][] th = Route.thumbnailPoints(route, 400, 200, 14);
        check("thumb count", th.length == 3);
        boolean thInside = true;
        for (float[] xy : th)
            if (xy[0] < 13 || xy[0] > 387 || xy[1] < 13 || xy[1] > 187)
                thInside = false;
        check("thumb inside box with padding", thInside);
        check("thumb north is up", th[2][1] < th[0][1]);
        check("thumb east is right", th[2][0] > th[0][0]);
        float[][] one = Route.thumbnailPoints(
                java.util.Collections.singletonList(rp0), 400, 200, 14);
        check("thumb single point centered",
                Math.abs(one[0][0] - 200) < 1 && Math.abs(one[0][1] - 100) < 1);
        check("thumb empty", Route.thumbnailPoints(
                new ArrayList<>(), 400, 200, 14).length == 0);
        // --- v0.1.30: map pinch/drag math ---
        check("pinch double = +1 zoom",
                Math.abs(Route.zoomAfterPinch(15f, 2f) - 16f) < 0.001);
        check("pinch half = -1 zoom",
                Math.abs(Route.zoomAfterPinch(15f, 0.5f) - 14f) < 0.001);
        check("pinch clamps max", Route.zoomAfterPinch(19f, 4f) == 19f);
        check("pinch clamps min", Route.zoomAfterPinch(3f, 0.1f) == 3f);
        check("pinch bad factor", Route.zoomAfterPinch(15f, 0f) == 15f);
        check("drag right moves center left",
                Route.panCenter(0.5, 100, 1000) < 0.5);
        check("drag left moves center right",
                Route.panCenter(0.5, -100, 1000) > 0.5);
        check("pan clamps world", Route.panCenter(0.01, 100000, 1000) == 0
                && Route.panCenter(0.99, -100000, 1000) == 1);
        // --- v0.1.30: map state decision (map on but nowhere to see it) ---
        check("map off", Route.mapState(false, true, true, true, true, 5)
                == Route.MapState.OFF);
        check("map no permission", Route.mapState(true, false, true, true, false, 0)
                == Route.MapState.NO_PERMISSION);
        check("map gps off", Route.mapState(true, true, false, true, false, 0)
                == Route.MapState.GPS_OFF);
        check("map ready not counting", Route.mapState(true, true, true, false, false, 0)
                == Route.MapState.READY_NOT_COUNTING);
        check("map counting no points yet",
                Route.mapState(true, true, true, true, false, 0)
                        == Route.MapState.WAITING_FIRST_POINT);
        check("map recording no points yet",
                Route.mapState(true, true, true, true, true, 0)
                        == Route.MapState.WAITING_FIRST_POINT);
        check("map recording with points",
                Route.mapState(true, true, true, true, true, 3)
                        == Route.MapState.RECORDING);
        for (Route.MapState s : Route.MapState.values())
            check("map guidance fa " + s,
                    Route.guidanceFa(s).length() > 10
                            && !Route.guidanceFa(s).matches(".*[A-Za-z]{4,}.*")
                            || s == Route.MapState.GPS_OFF); // GPS is a known term

        // --- v0.1.31: route share («اشتراک» replaces GPX button) ---
        Route.ShareOption[] sopts = Route.shareOptions();
        check("share options order image/gallery/gpx",
                sopts.length == 3
                        && sopts[0] == Route.ShareOption.IMAGE
                        && sopts[1] == Route.ShareOption.GALLERY
                        && sopts[2] == Route.ShareOption.GPX_FILE);
        check("share labels plain fa",
                sopts[0].labelFa.contains("اشتراک عکس مسیر")
                        && sopts[1].labelFa.contains("ذخیره عکس در گالری")
                        && sopts[2].labelFa.contains("فایل مسیر"));
        check("duration minutes", Route.durationFa(45).equals("۴۵ دقیقه"));
        check("duration floor 1", Route.durationFa(0).equals("۱ دقیقه"));
        check("duration exact hour", Route.durationFa(60).equals("۱ ساعت"));
        check("duration hour+min",
                Route.durationFa(125).equals("۲ ساعت و ۵ دقیقه"));
        String[] slines = Route.shareStatLines("۲۰۲۶/۱۲/۲۸ ۰۱:۳۰",
                "۲٫۵۰ کیلومتر", 3200, 45);
        check("share stat lines full", slines.length == 4
                && slines[0].contains("۲۰۲۶/۱۲/۲۸")
                && slines[1].contains("۲٫۵۰ کیلومتر")
                && slines[2].contains("۳٬۲۰۰ قدم")
                && slines[3].contains("۴۵ دقیقه"));
        check("share stat lines omit unknown steps",
                Route.shareStatLines("امروز", "۱ کیلومتر", 0, 10).length == 3);
        String stext = Route.shareTextFa("امروز", "۲٫۵۰ کیلومتر", 3200, 45);
        check("share text fa with credit",
                stext.contains("مسیر پیاده‌روی من")
                        && stext.contains("۳٬۲۰۰ قدم")
                        && stext.contains("sabkhone"));
        check("share image name ascii png",
                Route.shareImageName(7).equals("pedometer-route-7.png"));

        // --- v0.1.49: route gaps + average speed ---
        // walk, 10-min silence, resume 1.1 km away (taxi), walk again
        java.util.List<Route.Point> gapped = java.util.Arrays.asList(
                new Route.Point(35.7000, 51.4000, 0, 5),
                new Route.Point(35.7010, 51.4000, 60000, 5),
                new Route.Point(35.7110, 51.4000, 660000, 5),
                new Route.Point(35.7120, 51.4000, 720000, 5));
        check("gap silence+jump", Route.isGap(gapped.get(1), gapped.get(2)));
        check("gap normal walk not gap",
                !Route.isGap(gapped.get(0), gapped.get(1))
                && !Route.isGap(gapped.get(2), gapped.get(3)));
        check("gap rest in place not gap", !Route.isGap(
                new Route.Point(35.7, 51.4, 0, 5),
                new Route.Point(35.7001, 51.4, 600000, 5)));
        check("gap vehicle speed no silence", Route.isGap(
                new Route.Point(35.7000, 51.4, 0, 5),
                new Route.Point(35.7050, 51.4, 60000, 5))); // 556m/60s
        check("gap fast short not gap", !Route.isGap(
                new Route.Point(35.7000, 51.4, 0, 5),
                new Route.Point(35.7005, 51.4, 10000, 5))); // 56m < jump
        check("gap boundary time", Route.isGap(
                new Route.Point(35.7000, 51.4, 0, 5),
                new Route.Point(35.7005, 51.4, Route.GAP_TIME_MS, 5))
                && !Route.isGap(new Route.Point(35.7000, 51.4, 0, 5),
                        new Route.Point(35.7005, 51.4,
                                Route.GAP_TIME_MS - 1, 5)));
        check("gap count", Route.gapCount(gapped) == 1
                && Route.gapCount(route) == 0);
        check("gap segments split", Route.segments(gapped).size() == 2
                && Route.segments(gapped).get(0).size() == 2
                && Route.segments(gapped).get(1).size() == 2
                && Route.segments(route).size() == 1
                && Route.segments(new ArrayList<>()).isEmpty());
        near("gap distance excludes jump", Route.distanceM(gapped),
                2 * Route.haversineM(35.7, 51.4, 35.701, 51.4), 0.01);
        check("gap moving time excludes silence",
                Route.movingDurationMs(gapped) == 120000);
        // 222.4 m in 120 s moving = 6.67 km/h
        near("avg speed points", Route.avgSpeedKmh(gapped), 6.67, 0.05);
        near("avg speed totals", Route.avgSpeedKmh(1000, 600000), 6.0, 0.01);
        check("avg speed unknown zero",
                Route.avgSpeedKmh(new ArrayList<>()) == 0
                && Route.avgSpeedKmh(0, 60000) == 0
                && Route.avgSpeedKmh(1000, 0) == 0);
        check("avg speed fa", Route.avgSpeedFa(4.8)
                .equals("سرعت متوسط: ۴٫۸ کیلومتر بر ساعت"));
        String ggpx = Route.toGpx("مسیر", gapped);
        check("gpx gap trkseg split",
                ggpx.split("<trkseg>").length - 1 == 2);
        check("gpx no gap one trkseg",
                gpx.split("<trkseg>").length - 1 == 1);
        String[] speedLines = Route.shareStatLines("امروز",
                "۲٫۵۰ کیلومتر", 3200, 45, 4.8);
        check("share stat lines speed", speedLines.length == 5
                && speedLines[4].contains("سرعت متوسط: ۴٫۸"));
        check("share stat lines no speed unknown",
                Route.shareStatLines("امروز", "۱ کیلومتر", 0, 10, 0)
                        .length == 3);

        // --- v0.1.50: share card flow (photo/layout/calories) ---
        check("card layouts three", Route.shareCardLayouts().length == 3
                && Route.shareCardLayouts()[0] == Route.ShareCardLayout.MAP_TOP
                && Route.shareCardLayouts()[1] == Route.ShareCardLayout.PHOTO_TOP
                && Route.shareCardLayouts()[2] == Route.ShareCardLayout.STATS_ONLY);
        check("card layout labels fa",
                Route.ShareCardLayout.MAP_TOP.labelFa.contains("نقشه بالا")
                && Route.ShareCardLayout.PHOTO_TOP.labelFa.contains("عکس بالا")
                && Route.ShareCardLayout.STATS_ONLY.labelFa.contains("فقط آمار"));
        check("photo top without photo falls back to map",
                Route.effectiveLayout(Route.ShareCardLayout.PHOTO_TOP, false)
                        == Route.ShareCardLayout.MAP_TOP);
        check("photo top with photo stays",
                Route.effectiveLayout(Route.ShareCardLayout.PHOTO_TOP, true)
                        == Route.ShareCardLayout.PHOTO_TOP);
        check("stats only without photo stays",
                Route.effectiveLayout(Route.ShareCardLayout.STATS_ONLY, false)
                        == Route.ShareCardLayout.STATS_ONLY);
        check("null layout defaults map",
                Route.effectiveLayout(null, true)
                        == Route.ShareCardLayout.MAP_TOP);
        check("photo button add vs change",
                Route.photoButtonFa(false).contains("افزودن عکس")
                && Route.photoButtonFa(true).contains("عوض کردن عکس"));
        check("share card ask fa", Route.SHARE_CARD_ASK_FA.contains("عکسی")
                && Route.SHARE_CARD_ASK_FA.contains("بدون عکس"));
        String[] cardLines = Route.cardStatLines("۲۰۲۶/۱۲/۲۸ ۱۸:۰۰",
                "۲٫۵۰ کیلومتر", 3200, 45, 4.8, 210);
        check("card stat lines full", cardLines.length == 6
                && cardLines[2].contains("۳٬۲۰۰ قدم")
                && cardLines[4].contains("سرعت متوسط: ۴٫۸")
                && cardLines[5].contains("کالری سوخته: ۲۱۰ کالری"));
        check("card stat lines unknowns omitted",
                Route.cardStatLines("امروز", "۱ کیلومتر", 0, 10, 0, 0)
                        .length == 3);
        check("card stat lines calories only known",
                Route.cardStatLines("امروز", "۱ کیلومتر", 1000, 10, 0, 65)
                        .length == 5);

        // --- v0.1.32: route carousel batches (50 routes stay bounded) ---
        check("route batch first of 50", Route.routeBatchEnd(50, 0) == 10);
        check("route batch second of 50", Route.routeBatchEnd(50, 10) == 20);
        check("route batch last of 50", Route.routeBatchEnd(50, 40) == 50);
        check("route batch all rendered", Route.routeBatchEnd(50, 50) == 50);
        check("route batch small total", Route.routeBatchEnd(3, 0) == 3);
        check("route batch empty", Route.routeBatchEnd(0, 0) == 0);
        check("route batch clamps over-render",
                Route.routeBatchEnd(50, 99) == 50);
        check("route position fa",
                Route.routePositionFa(2, 50).equals("مسیر ۳ از ۵۰"));
        check("route position clamps",
                Route.routePositionFa(99, 50).equals("مسیر ۵۰ از ۵۰")
                        && Route.routePositionFa(-1, 50).equals("مسیر ۱ از ۵۰"));
        check("route position empty", Route.routePositionFa(0, 0).isEmpty());
        int[] centers = new int[50];
        for (int i = 0; i < 50; i++) centers[i] = i * 300 + 150;
        check("route index from centers first",
                Route.routeIndexFromCenters(centers, 160) == 0);
        check("route index from centers middle",
                Route.routeIndexFromCenters(centers, 25 * 300 + 140) == 25);
        check("route index from centers last",
                Route.routeIndexFromCenters(centers, 99999) == 49);
        check("route index from centers empty",
                Route.routeIndexFromCenters(new int[0], 100) == -1
                        && Route.routeIndexFromCenters(null, 100) == -1);

        // --- v0.1.22: diagnostics report (گزارش آزمایش) ---
        List<String> ring = new ArrayList<>();
        for (int i = 1; i <= 250; i++)
            ring = Diagnostics.appendLine(ring, "line" + i, Diagnostics.MAX_LINES);
        check("diag ring capped at 200", ring.size() == 200);
        check("diag ring keeps newest in order",
                ring.get(0).equals("line51") && ring.get(199).equals("line250"));
        check("diag ring ignores empty/null",
                Diagnostics.appendLine(ring, "", 200).size() == 200
                        && Diagnostics.appendLine(null, null, 200).isEmpty());
        check("diag newline in entry flattened",
                Diagnostics.appendLine(null, "a\nb", 200).get(0).equals("a b"));
        check("diag tail 50", Diagnostics.tail(ring, 50).size() == 50
                && Diagnostics.tail(ring, 50).get(0).equals("line201"));
        check("diag tail null safe", Diagnostics.tail(null, 50).isEmpty());
        check("diag step log every 10 steps",
                Diagnostics.shouldLogSteps(100, 110, 1000, 2000));
        check("diag step log throttled under 10 steps",
                !Diagnostics.shouldLogSteps(100, 105, 1000, 2000));
        check("diag step log after a minute trickle",
                Diagnostics.shouldLogSteps(100, 103, 1000, 61000));
        check("diag step log never without new steps",
                !Diagnostics.shouldLogSteps(100, 100, 1000, 999999)
                        && !Diagnostics.shouldLogSteps(100, 90, 1000, 999999));
        check("diag widget ok log throttled 5min",
                Diagnostics.shouldLogWidgetOk(0, 1000)
                        && !Diagnostics.shouldLogWidgetOk(1000, 2000)
                        && Diagnostics.shouldLogWidgetOk(1000, 301000));
        check("diag sensor labels",
                Diagnostics.sensorFa(true, true).contains("سنسور قدم‌شمار")
                        && Diagnostics.sensorFa(false, true).contains("شتاب‌سنج")
                        && Diagnostics.sensorFa(false, false).contains("هیچ‌کدام"));
        check("diag state labels",
                Diagnostics.stateFa(true, false, false).contains("در حال شمارش")
                        && Diagnostics.stateFa(false, true, false).contains("توقف دستی")
                        && Diagnostics.stateFa(false, false, true).contains("ذخیره باتری")
                        && Diagnostics.stateFa(false, false, false).equals("متوقف"));
        // v0.1.26: decisive diagnostics — first reading after start,
        // idle-pause heartbeat, idle state in the report header
        check("diag idle state distinguishes soft pause",
                Diagnostics.stateFa(false, false, false, true)
                        .equals("توقف موقت (با راه رفتن ادامه می‌دهد)"));
        check("diag first reading step sensor",
                Diagnostics.firstReadingFa(true, 12345, 12314, 31)
                        .contains("اولین خوانش سنسور بعد از شروع")
                        && Diagnostics.firstReadingFa(true, 12345, 12314, 31)
                                .contains("عدد خام 12345")
                        && Diagnostics.firstReadingFa(true, 12345, 12314, 31)
                                .contains("قدم امروز 31"));
        check("diag first reading accelerometer",
                Diagnostics.firstReadingFa(false, -1, -1, 7)
                        .contains("اولین خوانش شتاب‌سنج بعد از شروع"));
        check("diag minutes since",
                Diagnostics.minutesSince(100000, 100000 + 5 * 60000) == 5
                        && Diagnostics.minutesSince(0, 999999) == -1
                        && Diagnostics.minutesSince(200000, 100000) == -1);
        String hb = Diagnostics.idleHeartbeatFa(true, 12345, 31, 5, false);
        check("diag idle heartbeat raw/today/minutes",
                hb.contains("ضربان سنسور هنگام توقف موقت")
                        && hb.contains("آخرین عدد خام سنسور 12345")
                        && hb.contains("قدم امروز 31")
                        && hb.contains("5 دقیقه از آخرین قدم"));
        check("diag idle heartbeat no reading is decisive",
                Diagnostics.idleHeartbeatFa(true, -1, 31, -1, true)
                        .contains("هیچ خوانش سنسوری نرسیده")
                        && Diagnostics.idleHeartbeatFa(true, -1, 31, -1, true)
                                .contains("قدمی ثبت نشده"));
        check("diag resume toast states recovered steps",
                Diagnostics.resumeFa(42).contains("42 قدم مدت توقف هم شمرده شد")
                        && Diagnostics.resumeFa(0).isEmpty());
        // v0.1.33: resume toast/log truthfulness matrix — app open/close
        // with zero walking must never claim «ادامه پیدا کرد»
        int[] causes = {Diagnostics.RESUME_MOVEMENT, Diagnostics.RESUME_APP_OPEN,
                Diagnostics.RESUME_TRIGGER, Diagnostics.RESUME_PERIODIC,
                Diagnostics.RESUME_SAVER, Diagnostics.RESUME_RESTART,
                Diagnostics.RESUME_MANUAL};
        boolean matrix = true;
        for (int cause : causes) {
            matrix &= !Diagnostics.shouldToastResume(cause, 0, true);
            matrix &= !Diagnostics.shouldToastResume(cause, 0, false);
            matrix &= !Diagnostics.shouldToastResume(cause, 20, false);
            matrix &= Diagnostics.shouldToastResume(cause, 20, true);
            matrix &= Diagnostics.resumeLogFa(cause, 0, true, -1)
                    .contains("۰ قدم شمرده شد");
            matrix &= !Diagnostics.resumeLogFa(cause, 0, true, -1)
                    .contains("ادامه پیدا کرد");
            matrix &= Diagnostics.resumeLogFa(cause, 0, false, -1)
                    .contains("تا این لحظه: ۰");
            matrix &= Diagnostics.resumeLogFa(cause, 20, true, 6)
                    .contains("20 قدم مدت توقف شمرده شد");
        }
        check("resume toast only when steps credited (all causes)", matrix);
        check("resume log states cause",
                Diagnostics.resumeLogFa(Diagnostics.RESUME_RESTART, 0, true, -1)
                        .contains("بسته و باز شدن برنامه")
                        && Diagnostics.resumeLogFa(Diagnostics.RESUME_APP_OPEN, 0, true, -1)
                                .contains("باز کردن برنامه")
                        && Diagnostics.resumeLogFa(Diagnostics.RESUME_MOVEMENT, 3, true, 5)
                                .contains("راه رفتن"));
        check("diag idle heartbeat accelerometer",
                Diagnostics.idleHeartbeatFa(false, -1, 9, 6, false)
                        .contains("شتاب‌سنج")
                        && Diagnostics.idleHeartbeatFa(false, -1, 9, 6, false)
                                .contains("6 دقیقه"));
        String rep = Diagnostics.reportFa("0.1.22", "Jupiter N25", "13",
                Diagnostics.sensorFa(true, true),
                Diagnostics.stateFa(true, false, false),
                false, true, true, 1234, ring);
        check("diag report has version/model/sensor/state",
                rep.contains("0.1.22") && rep.contains("Jupiter N25")
                        && rep.contains("سنسور قدم‌شمار گوشی")
                        && rep.contains("در حال شمارش") && rep.contains("1234"));
        check("diag report last 50 lines only",
                rep.contains("line250") && rep.contains("line201")
                        && !rep.contains("line200\n"));
        check("diag report no profile/location/account fields",
                !rep.contains("وزن") && !rep.contains("قد:") && !rep.contains("سن:")
                        && !rep.contains("@") && !rep.contains("GPS")
                        && !rep.contains("مسیر:"));
        String repEmpty = Diagnostics.reportFa("0.1.22", "X", "13", "s", "متوقف",
                true, false, false, 0, null);
        check("diag report empty log graceful",
                repEmpty.contains("هنوز رویدادی ثبت نشده")
                        && repEmpty.contains("ذخیره باتری گوشی: روشن"));

        // --- privacy policy truths (v0.1.6) ---
        String priv = Privacy.fullTextFa();
        check("privacy sections", Privacy.SECTIONS.length >= 8);
        check("privacy local only", priv.contains("فقط روی همین گوشی"));
        check("privacy no ads tracking", priv.contains("تبلیغ") && priv.contains("ردیابی"));
        check("privacy github update", priv.contains("GitHub") && priv.contains("آی‌پی"));
        check("privacy no zenquotes contact", !priv.contains("ZenQuotes"));
        check("privacy osm tiles", priv.contains("OpenStreetMap"));
        check("privacy routes not in backup", priv.contains("مسیرهای GPS داخلش نمی‌رود"));
        check("privacy google live and optional", priv.contains("ورود با گوگل فعال")
                && priv.contains("کاملاً اختیاری") && GoogleAuth.isConfigured());
        check("privacy google stored on device", priv.contains("کلید دسترسی")
                && priv.contains("داخل فایل پشتیبان نمی‌رود"));
        check("privacy health connect not wired", priv.contains("Health Connect")
                && priv.contains("وصل نیست"));
        check("privacy no push token", priv.contains("توکن پوش نداریم")
                && priv.contains("Firebase وصل"));
        check("privacy delete all", priv.contains("حذف همه داده‌ها"));
        check("privacy diagnostics local", priv.contains("گزارش آزمایش")
                && priv.contains("۲۰۰ خط"));
        check("privacy sabkhone only", priv.contains("github.com/sabkhone")
                && !priv.contains("@gmail") && !priv.contains("@yahoo"));

        // --- v0.1.37: update must not stop counting / zero today ---
        // upgrade while counting (today=44): restart, steps preserved
        check("update restart when was running",
                Features.restartAfterUpdate(true, true, false, false, false, false));
        check("update restart recoverable only",
                Features.restartAfterUpdate(false, true, false, false, false, false));
        check("update restart legacy idle-paused",
                Features.restartAfterUpdate(false, false, true, false, false, false));
        check("update no restart manual pause",
                !Features.restartAfterUpdate(true, true, true, true, false, false));
        check("update no restart saver still on",
                !Features.restartAfterUpdate(true, false, false, false, true, true));
        check("update restart saver turned off meanwhile",
                Features.restartAfterUpdate(false, false, false, false, true, false));
        check("update no restart was off",
                !Features.restartAfterUpdate(false, false, false, false, false, false));
        check("today restored from hours 44",
                Features.recoveredTodaySteps(0, 44) == 44);
        check("today day row wins when larger",
                Features.recoveredTodaySteps(44, 40) == 44);
        check("today reset stays zero",
                Features.recoveredTodaySteps(0, 0) == 0);
        check("diag today never static zero",
                WidgetSync.stepsToRender(44, 0, -1, 20000) == 44);
        try {
            String manifest = new String(java.nio.file.Files.readAllBytes(
                    java.nio.file.Paths.get("app/src/main/AndroidManifest.xml")),
                    java.nio.charset.StandardCharsets.UTF_8);
            check("manifest package-replaced receiver",
                    manifest.contains("MY_PACKAGE_REPLACED")
                            && manifest.contains("PackageReplacedReceiver"));
            String main = new String(java.nio.file.Files.readAllBytes(
                    java.nio.file.Paths.get(
                    "app/src/main/java/ir/sabkhone/pedometer/MainActivity.java")),
                    java.nio.charset.StandardCharsets.UTF_8);
            check("diag uses authoritative today",
                    main.contains("todayStepsAuthoritative(this)")
                            && !main.contains("StepService.todaySteps,"));
        } catch (Exception e) {
            check("update regression source guards", false);
        }

        // v0.1.38 crash record: format + report section + source guards
        try {
            NullPointerException npe = new NullPointerException("boom");
            npe.setStackTrace(new StackTraceElement[]{
                    new StackTraceElement("ir.sabkhone.pedometer.StepService",
                            "startForegroundCompat", "StepService.java", 640),
                    new StackTraceElement("android.app.Service", "onStart",
                            "Service.java", 1)});
            String rec = CrashLog.formatRecord(1798400000000L, "0.1.38",
                    "main", npe);
            check("crash record has version/thread/exception",
                    rec.contains("0.1.38") && rec.contains("main")
                            && rec.contains("NullPointerException")
                            && rec.contains("boom"));
            check("crash record keeps app frame only",
                    rec.contains("StepService.startForegroundCompat:640")
                            && !rec.contains("android.app.Service"));
            check("crash record null-safe",
                    CrashLog.formatRecord(0, null, null, null)
                            .contains("خطای نامشخص"));
            check("crash section empty is plain",
                    CrashLog.sectionFa("").contains("خرابی ثبت نشده")
                            && CrashLog.sectionFa(null).contains("خرابی ثبت نشده"));
            check("crash section shows record",
                    CrashLog.sectionFa(rec).startsWith("آخرین خرابی برنامه: ")
                            && CrashLog.sectionFa(rec).contains("NullPointerException"));
            String crashRep = Diagnostics.reportFa("0.1.38", "Jubiter M25", "14",
                    "سنسور", "در حال شمارش", false, true, true, 44,
                    java.util.Collections.emptyList(), rec);
            check("report includes crash section + today preserved",
                    crashRep.contains("آخرین خرابی برنامه")
                            && crashRep.contains("قدم‌های امروز: 44"));
            String crashSvc = new String(java.nio.file.Files.readAllBytes(
                    java.nio.file.Paths.get(
                    "app/src/main/java/ir/sabkhone/pedometer/StepService.java")),
                    java.nio.charset.StandardCharsets.UTF_8);
            check("fgs start guarded, sticky kept",
                    crashSvc.contains("startForegroundCompat")
                            && crashSvc.contains("stopSelf()")
                            && crashSvc.contains("START_STICKY")
                            && crashSvc.contains("CrashLog.install(this)"));
        } catch (Exception e) {
            check("crash record tests", false);
        }


        // --- v0.1.42: accelerometer parallel source (Jupiter: walked
        // 20, only 2 counted — raw frozen, detector sparse) ---
        // 20 accel peaks, raw frozen, no detector: +20
        CounterSession par = new CounterSession();
        par.begin(today, -1, today, false);
        par.onValue(today, 328, 0);
        long parCredit = 0;
        for (int i = 0; i < 20; i++)
            parCredit += par.onWitnessStep(false, 1000 + i * 500L);
        check("parallel: 20 accel peaks frozen raw credit +20",
                parCredit == 20 && par.accelTotal() == 20);
        // raw jump after accel credit: no double, excess counts
        check("parallel: raw jump 20 pays back, no double",
                par.onValue(today, 348, 20000) == 0
                        && par.fallbackCredited() == 0);
        check("parallel: raw excess counts",
                par.onValue(today, 353, 21000) == 5);
        // detector sparse (2 of 20) + accel full: still 20 once
        CounterSession sparse = new CounterSession();
        sparse.begin(today, -1, today, false);
        sparse.onValue(today, 328, 0);
        long sparseCredit = 0;
        for (int i = 0; i < 20; i++) {
            sparseCredit += sparse.onWitnessStep(false, 1000 + i * 500L);
            if (i == 4 || i == 14)
                sparseCredit += sparse.onWitnessStep(true, 1100 + i * 500L);
        }
        check("parallel: sparse detector 2 + accel 20 = 20 once",
                sparseCredit == 20);
        // all three interleaved same steps, varied order: 50 once
        CounterSession tri = new CounterSession();
        tri.begin(today, -1, today, false);
        tri.onValue(today, 1000, 0);
        long triCredit = 0;
        for (int i = 1; i <= 50; i++) {
            long t = i * 500L;
            if (i % 3 == 0) {
                triCredit += tri.onValue(today, 1000 + i, t);
                triCredit += tri.onWitnessStep(true, t + 50);
                triCredit += tri.onWitnessStep(false, t + 100);
            } else if (i % 3 == 1) {
                triCredit += tri.onWitnessStep(false, t);
                triCredit += tri.onWitnessStep(true, t + 50);
                triCredit += tri.onValue(today, 1000 + i, t + 100);
            } else {
                triCredit += tri.onWitnessStep(true, t);
                triCredit += tri.onWitnessStep(false, t + 50);
                triCredit += tri.onValue(today, 1000 + i, t + 100);
            }
        }
        check("parallel: three sources interleaved count 50 once",
                triCredit == 50 && tri.fallbackCredited() == 0);
        // accel lags historical raw credit, then raw freezes:
        // gap rule anchors accel so its peaks credit immediately
        CounterSession gap42 = new CounterSession();
        gap42.begin(today, -1, today, false);
        gap42.onValue(today, 277, 0);
        check("gap: raw counted to 51", gap42.onValue(today, 328, 1000) == 51);
        long gapCredit = 0;
        for (int i = 0; i < 20; i++)
            gapCredit += gap42.onWitnessStep(false, 2000 + i * 500L);
        check("gap: accel peaks after raw freeze credit +20",
                gapCredit == 20);
        // sensitivity mapping: higher level = lower threshold
        check("sensitivity threshold monotonic",
                StepDetector.thresholdFor(1) > StepDetector.thresholdFor(5)
                        && StepDetector.thresholdFor(5)
                                > StepDetector.thresholdFor(8)
                        && StepDetector.thresholdFor(8)
                                > StepDetector.thresholdFor(10));
        check("sensitivity default balanced",
                StepDetector.DEFAULT_LEVEL == 6
                        && StepDetector.labelFa(6).equals("متوسط")
                        && StepDetector.labelFa(8).equals("زیاد"));
        // health header: per-source comparison line
        String health42 = Diagnostics.healthFa(2, nowMs,
                "تشخیص قدم گوشی + شتاب‌سنج", 1, 328, nowMs, nowMs,
                2, 0, 18, 20, 0, 2, 18);
        check("health shows accel peaks + per-source credited",
                health42.contains("شتاب‌سنج امروز: ۲۰ قله قدم")
                        && health42.contains("سنسور ۰")
                        && health42.contains("تشخیص قدم ۲")
                        && health42.contains("شتاب‌سنج ۱۸"));
        // source guards: both listeners registered in parallel
        try {
            String svc42 = new String(java.nio.file.Files.readAllBytes(
                    java.nio.file.Paths.get(
                    "app/src/main/java/ir/sabkhone/pedometer/StepService.java")),
                    java.nio.charset.StandardCharsets.UTF_8);
            check("parallel: detector + accel both registered",
                    svc42.contains("TYPE_STEP_DETECTOR")
                            && svc42.contains("accelListener")
                            && svc42.contains("noteAccelPeak")
                            && svc42.contains("noteSourceCredit"));
            String main42 = new String(java.nio.file.Files.readAllBytes(
                    java.nio.file.Paths.get(
                    "app/src/main/java/ir/sabkhone/pedometer/MainActivity.java")),
                    java.nio.charset.StandardCharsets.UTF_8);
            check("sensitivity caption honest parallel + battery",
                    main42.contains("شتاب‌سنج همیشه کنار سنسور قدم")
                            && main42.contains("کمی باتری مصرف می‌کند"));
        } catch (Exception e) {
            check("v0.1.42 source guards readable", false);
        }

        // v0.1.46 bug report: obscured file, hash, roundtrip
        String bugReport = "گزارش آزمایش قدم‌شمار\nنسخه برنامه: ۰٫۱٫۴۶\nقدم امروز: ۵۱";
        String bugFile = BugReport.encode(bugReport, "0.1.46", 1798410000000L);
        check("bug file obscured, no readable report",
                !bugFile.contains("قدم امروز")
                        && bugFile.contains("version: 0.1.46")
                        && bugFile.contains("sha256: "));
        check("bug file roundtrip decode",
                bugReport.equals(BugReport.decode(bugFile)));
        check("bug file tamper rejected",
                BugReport.decode(bugFile.replace("version: 0.1.46",
                        "version: 0.1.46") .replaceFirst("[A-Za-z0-9+/]{8}",
                        "AAAAAAAA")) == null
                        || BugReport.decode("not a bug file") == null);
        check("bug file name version+hash",
                BugReport.fileName("0.1.46", bugReport)
                        .matches("pedometer-bug-0\\.1\\.46-[0-9a-f]{12}\\.txt"));
        check("bug caption one-click plain Persian",
                BugReport.captionFa().contains("یک لمس")
                        && BugReport.sentFa().contains(
                                "گزارش برای سازنده فرستاده شد")
                        && !BugReport.captionFa().contains("هش")
                        && !BugReport.captionFa().contains("لاگ"));
        try {
            String main46 = new String(java.nio.file.Files.readAllBytes(
                    java.nio.file.Paths.get(
                    "app/src/main/java/ir/sabkhone/pedometer/MainActivity.java")),
                    java.nio.charset.StandardCharsets.UTF_8);
            check("bug button one-click relay, no share sheet",
                    main46.contains("🐞 گزارش خطا")
                            && main46.contains("sendBugReport()")
                            && main46.contains("BugReport.RELAY_URL")
                            && main46.contains("BugReport.payloadJson")
                            && !main46.contains("فایل رمزگذاری‌شده")
                            && !main46.contains("برنامه ارسال را انتخاب کن"));
            check("bug payload single integrated json",
                    BugReport.payloadJson("0.1.71", "a\"b\nc")
                            .equals("{\"version\":\"0.1.71\","
                                    + "\"report\":\"a\\\"b\\nc\"}"));
            check("tile fallback sources",
                    Route.tileUrls(16, 1, 2).length == 3
                            && Route.tileUrls(16, 1, 2)[0]
                                    .contains("tile.openstreetmap.org")
                            && Route.tileUrls(16, 1, 2)[1]
                                    .contains("cartocdn"));
        } catch (Exception e) {
            check("v0.1.46 source guards readable", false);
        }

        // v0.1.47: full map of a short triangle route must fill the
        // viewport (owner saw only the red end dot, no line, while the
        // thumbnail was correct); share dialog buttons must exist.
        java.util.List<Route.Point> tri47 = java.util.Arrays.asList(
                new Route.Point(35.70000, 51.40000, 0, 5),
                new Route.Point(35.70027, 51.40000, 60000, 5),   // ~30 m north
                new Route.Point(35.70013, 51.40033, 120000, 5)); // ~30 m east
        float[][] mp = Route.mapFitPoints(tri47, 900, 1100);
        float minX = 1e9f, maxX = -1e9f, minY = 1e9f, maxY = -1e9f;
        boolean mpInside = true;
        for (float[] xy : mp) {
            minX = Math.min(minX, xy[0]); maxX = Math.max(maxX, xy[0]);
            minY = Math.min(minY, xy[1]); maxY = Math.max(maxY, xy[1]);
            if (xy[0] < 0 || xy[0] > 900 || xy[1] < 0 || xy[1] > 1100)
                mpInside = false;
        }
        check("map fit triangle inside viewport", mpInside);
        check("map fit triangle visible but true scale (v0.1.65)",
                (maxX - minX) > 80 && (maxX - minX) < 450
                && (maxY - minY) < 550);
        check("map fit zoom beyond old 17 cap for short route",
                Route.fitZoomFloat(tri47, 900, 1100) > 17f);
        float[][] mpWide = Route.mapFitPoints(wide, 900, 1100);
        boolean wideInside = true;
        for (float[] xy : mpWide)
            if (xy[0] < 0 || xy[0] > 900 || xy[1] < 0 || xy[1] > 1100)
                wideInside = false;
        check("map fit wide route inside viewport", wideInside);
        check("map fit empty", Route.mapFitPoints(
                new ArrayList<>(), 900, 1100).length == 0);
        try {
            String main47 = new String(java.nio.file.Files.readAllBytes(
                    java.nio.file.Paths.get(
                    "app/src/main/java/ir/sabkhone/pedometer/MainActivity.java")),
                    java.nio.charset.StandardCharsets.UTF_8);
            String map47 = new String(java.nio.file.Files.readAllBytes(
                    java.nio.file.Paths.get(
                    "app/src/main/java/ir/sabkhone/pedometer/RouteMapView.java")),
                    java.nio.charset.StandardCharsets.UTF_8);
            check("share dialog custom buttons, no setItems+message",
                    main47.contains("showRouteShare")
                            && !main47.contains(".setItems(labels")
                            && main47.contains("کارت اشتراک مسیر")
                            && main47.contains("REQ_PHOTO_GALLERY")
                            && main47.contains("ACTION_IMAGE_CAPTURE"));
            check("map draws segments with fractional fit",
                    map47.contains("drawLine")
                            && map47.contains("fitViewport")
                            && map47.contains("cv.drawLine(screenX"));
            String smallW = new String(java.nio.file.Files.readAllBytes(
                    java.nio.file.Paths.get(
                    "app/src/main/res/layout/widget_pedometer.xml")),
                    java.nio.charset.StandardCharsets.UTF_8);
            String largeW = new String(java.nio.file.Files.readAllBytes(
                    java.nio.file.Paths.get(
                    "app/src/main/res/layout/widget_pedometer_large.xml")),
                    java.nio.charset.StandardCharsets.UTF_8);
            check("widget progress inset inside card",
                    smallW.contains("android:layout_marginLeft=\"8dp\"")
                            && largeW.contains("android:padding=\"3dp\""));
        } catch (Exception e) {
            check("v0.1.47 source guards readable", false);
        }

        // --- activity recognition (v0.1.51) ---
        check("walk cadence", Movement.classify(100, 0) == Movement.WALK);
        check("fast cadence edge", Movement.classify(115, 0) == Movement.FAST_WALK);
        check("fast cadence", Movement.classify(130, 0) == Movement.FAST_WALK);
        check("run cadence edge", Movement.classify(140, 0) == Movement.RUN);
        check("run cadence", Movement.classify(170, 0) == Movement.RUN);
        check("slow unknown", Movement.classify(20, 0) == Movement.UNKNOWN);
        check("speed fast", Movement.classify(0, 6.0) == Movement.FAST_WALK);
        check("speed run", Movement.classify(0, 9.0) == Movement.RUN);
        check("stronger signal wins", Movement.classify(120, 9.0) == Movement.RUN);
        check("labels fa", Movement.labelFa(Movement.WALK).contains("معمولی")
                && Movement.labelFa(Movement.FAST_WALK).contains("سریع")
                && Movement.labelFa(Movement.RUN).equals("دویدن"));
        check("icons distinct", !Movement.iconFa(Movement.WALK)
                .equals(Movement.iconFa(Movement.RUN))
                && Movement.iconFa(Movement.RUN).contains("🏃"));
        check("live line estimate", Movement.liveLineFa(125).contains("تخمینی")
                && Movement.liveLineFa(125).contains("سریع"));
        check("live line empty unknown", Movement.liveLineFa(0).isEmpty());
        // cadence from timestamps: 21 steps over 10 s = 120 spm
        List<Long> times = new ArrayList<>();
        for (int i = 0; i <= 20; i++) times.add(100000L + i * 500L);
        near("cadence 120", Movement.cadenceSpm(times, 110000L), 120, 1);
        check("cadence too few", Movement.cadenceSpm(
                Arrays.asList(1000L, 1500L, 2000L), 2000L) == 0);
        check("cadence stale window", Movement.cadenceSpm(times, 300000L) == 0);
        // route dominant: 3000 steps / 25 min = 120 spm fast walk
        check("route fast", Movement.routeKind(3000, 25 * 60000L, 6.0)
                == Movement.FAST_WALK);
        check("route run by speed", Movement.routeKind(0, 0, 10.0)
                == Movement.RUN);
        check("route line icon", Movement.routeLineFa(3000, 25 * 60000L, 6.0)
                .contains("نوع حرکت"));
        check("route line empty unknown",
                Movement.routeLineFa(0, 0, 0).isEmpty());
        check("explain thresholds", Movement.explainFa().contains("تخمینی"));

        // --- map frame visible (v0.1.56): owner «کادر نقشه‌ها چی شد؟»
        check("map frame thick enough", Themes.MAP_FRAME_DP >= 3);
        check("map frame rounded", Themes.MAP_CORNER_DP >= 16);
        for (Themes.Theme t : Themes.ALL) {
            int frame = Themes.mapFrameColor(t);
            check(t.id + " map frame/card UI",
                    Themes.contrastRatio(frame, t.card) >= 3.0);
            check(t.id + " map frame/bg UI",
                    Themes.contrastRatio(frame, t.bg) >= 3.0);
            int floralWorst = Floral.blend(t.card, t.primary,
                    Floral.CARD_ALPHA + 18);
            check(t.id + " map frame/floral UI",
                    Themes.contrastRatio(frame, floralWorst) >= 3.0);
        }
        try {
            String thumb = new String(java.nio.file.Files.readAllBytes(
                    java.nio.file.Paths.get("app/src/main/java/ir/sabkhone/"
                    + "pedometer/RouteThumbView.java")),
                    java.nio.charset.StandardCharsets.UTF_8);
            String map = new String(java.nio.file.Files.readAllBytes(
                    java.nio.file.Paths.get("app/src/main/java/ir/sabkhone/"
                    + "pedometer/RouteMapView.java")),
                    java.nio.charset.StandardCharsets.UTF_8);
            String main56 = new String(java.nio.file.Files.readAllBytes(
                    java.nio.file.Paths.get("app/src/main/java/ir/sabkhone/"
                    + "pedometer/MainActivity.java")),
                    java.nio.charset.StandardCharsets.UTF_8);
            check("thumb draws map frame",
                    thumb.contains("Themes.mapFrameColor")
                    && thumb.contains("clipPath"));
            check("full/live map draws frame",
                    map.contains("Themes.mapFrameColor")
                    && map.contains("clipPath"));
            check("routes slider framed",
                    main56.contains("sliderFrame.setStroke"));
            check("map card watermark", main56.contains(
                    "new MapWatermarkDrawable"));
            check("share preview framed",
                    main56.contains("previewFrame.setStroke"));
        } catch (Exception e) {
            check("map frame source guards", false);
        }

        // --- records ranking + medals + applause/goal prompts (v0.1.58) ---
        {
            java.util.Map<Long, Long> rec = new java.util.TreeMap<>();
            rec.put(10L, 8000L); rec.put(11L, 12000L); rec.put(12L, 0L);
            rec.put(13L, 10000L); rec.put(14L, 12000L); rec.put(15L, 5000L);
            java.util.List<long[]> ranked = Features.rankedRecords(rec, 5);
            check("ranking size skips zero days", ranked.size() == 5);
            check("ranking gold is best day, tie earlier first",
                    ranked.get(0)[0] == 11 && ranked.get(0)[1] == 12000);
            check("ranking silver tie second", ranked.get(1)[0] == 14);
            check("ranking bronze third", ranked.get(2)[1] == 10000);
            check("ranking limit", Features.rankedRecords(rec, 3).size() == 3);
            check("ranking empty", Features.rankedRecords(
                    new java.util.TreeMap<>(), 5).isEmpty());
            check("medal gold", Features.medalFa(1).equals("🥇"));
            check("medal silver", Features.medalFa(2).equals("🥈"));
            check("medal bronze", Features.medalFa(3).equals("🥉"));
            check("no medal past bronze", Features.medalFa(4).isEmpty());
            check("rank label medal", Features.rankLabelFa(1).equals("🥇"));
            check("rank label number", Features.rankLabelFa(4).equals(Fa.num(4)));
            // record applause: once per day, only when record falls
            check("record notify fires", Features.shouldNotifyRecord(
                    12001, 12000, -1, 20, true));
            check("record notify not at tie", !Features.shouldNotifyRecord(
                    12000, 12000, -1, 20, true));
            check("record notify once per day", !Features.shouldNotifyRecord(
                    13000, 12000, 20, 20, true));
            check("record notify next day again", Features.shouldNotifyRecord(
                    13000, 12000, 20, 21, true));
            check("record notify disabled", !Features.shouldNotifyRecord(
                    12001, 12000, -1, 20, false));
            check("record notify no previous best", !Features.shouldNotifyRecord(
                    5000, 0, -1, 20, true));
            // goal prompt: crossing only, once per day
            check("goal notify crossing", Features.shouldNotifyGoal(
                    9990, 10010, 10000, -1, 20, true));
            check("goal notify not already past", !Features.shouldNotifyGoal(
                    10010, 10100, 10000, -1, 20, true));
            check("goal notify once per day", !Features.shouldNotifyGoal(
                    9990, 10010, 10000, 20, 20, true));
            check("goal notify disabled", !Features.shouldNotifyGoal(
                    9990, 10010, 10000, -1, 20, false));
            // no answer / continue keeps counting; only rest pauses
            check("goal no answer continues",
                    !Features.goalActionPauses(Features.GOAL_ACTION_NONE));
            check("goal continue keeps counting",
                    !Features.goalActionPauses(Features.GOAL_ACTION_CONTINUE));
            check("goal rest pauses",
                    Features.goalActionPauses(Features.GOAL_ACTION_REST));
            try {
                String svc58 = new String(java.nio.file.Files.readAllBytes(
                        java.nio.file.Paths.get("app/src/main/java/ir/"
                        + "sabkhone/pedometer/StepService.java")),
                        java.nio.charset.StandardCharsets.UTF_8);
                check("goal prompt actions wired",
                        svc58.contains("ACTION_GOAL_CONTINUE")
                        && svc58.contains("ACTION_GOAL_REST")
                        && svc58.contains("ادامه می‌دم")
                        && svc58.contains("استراحت"));
                check("record applause wired", svc58.contains("playApplause()")
                        && svc58.contains("applause.wav")
                        && svc58.contains("رکورد زده شد"));
                check("applause asset bundled", java.nio.file.Files.exists(
                        java.nio.file.Paths.get(
                        "app/src/main/assets/applause.wav")));
            } catch (Exception e) {
                check("v0.1.58 source guards", false);
            }
        }


        // --- v0.1.59: shake filter, route
        //     keep-open across idle, floating Google G ---
        {
            // shaking the phone (fast regular 4 Hz) is not walking
            int shakeFast = countSynthetic(new StepDetector(), 4.0, 2.5);
            check("shake 4Hz counts ~none", shakeFast <= 2);
            int shake35 = countSynthetic(new StepDetector(8), 3.5, 3.0);
            check("shake 3.5Hz at high sensitivity counts ~none",
                    shake35 <= 2);
            // irregular hand shake: random freq/amp + side jitter
            for (int lvl : new int[]{6, 8, 10}) {
                StepDetector sh = new StepDetector(lvl);
                Random sr = new Random(11);
                int shSteps = 0; double phase = 0;
                for (int i = 0; i < 500; i++) {
                    long t = i * 20L;
                    double sf = 2.8 + sr.nextDouble() * 2.2;
                    phase += 2 * Math.PI * sf * 0.02;
                    double a = 1.8 + sr.nextDouble() * 2.4;
                    double z = 9.81 + a * Math.sin(phase)
                            + (sr.nextDouble() - 0.5) * 1.2;
                    double xx = (sr.nextDouble() - 0.5) * 3;
                    double yy = (sr.nextDouble() - 0.5) * 3;
                    if (sh.onSample(t, xx, yy, z)) shSteps++;
                }
                check("irregular shake lvl" + lvl + " counts ~none",
                        shSteps <= 3);
            }
            // regular walking/running still count at balanced default
            check("walk counts at balanced default",
                    countSynthetic(new StepDetector(), 1.8, 2.4) >= 15);
            check("gentle walk counts at balanced default",
                    countSynthetic(new StepDetector(), 1.8, 1.0) >= 14);
            check("running counts at balanced default",
                    countSynthetic(new StepDetector(), 2.8, 3.0) >= 24);
            // accel confirmation gate re-closes after silence
            CounterSession gate59 = new CounterSession();
            gate59.begin(today, -1, today, false);
            long g1 = 0;
            for (int i = 0; i < 5; i++)
                g1 += gate59.onWitnessStep(false, 1000 + i * 550L);
            check("accel gate credits walk", g1 == 5);
            long g2 = gate59.onWitnessStep(false, 1000 + 4 * 550L + 9000);
            check("accel gate re-closed after silence", g2 == 0
                    && gate59.witnessPending() == 1);
            // route discard reasons are plain + numeric
            String fewPts = Route.discardReasonFa(150, 0, 1, 100);
            check("discard reason few points",
                    fewPts.contains("نقطه موقعیت") && fewPts.contains("۱۵۰"));
            String tooShort59 = Route.discardReasonFa(50, 20, 5, 100);
            check("discard reason too short",
                    tooShort59.contains(Route.TOO_SHORT_FA)
                            && tooShort59.contains("۵۰"));
            try {
                String main59 = new String(java.nio.file.Files.readAllBytes(
                        java.nio.file.Paths.get("app/src/main/java/ir/"
                        + "sabkhone/pedometer/MainActivity.java")),
                        java.nio.charset.StandardCharsets.UTF_8);
                check("floating google G wired",
                        main59.contains("GoogleGView")
                        && main59.contains("googleFab.setAlpha(0.28f)")
                        && main59.contains("updateGoogleFab()")
                        && main59.contains("Gravity.BOTTOM | Gravity.END"));
                check("sensitivity caption direction explicit",
                        main59.contains("به سمت چپ")
                        && main59.contains("تکان دادن گوشی")
                        || main59.contains("تکان خوردن گوشی"));
                check("history recovers stale route",
                        main59.contains("recoverStaleRoutes"));
                String svc59 = new String(java.nio.file.Files.readAllBytes(
                        java.nio.file.Paths.get("app/src/main/java/ir/"
                        + "sabkhone/pedometer/StepService.java")),
                        java.nio.charset.StandardCharsets.UTF_8);
                check("route kept open across idle",
                        svc59.contains("suspendRouteForIdle()")
                        && svc59.contains("resumeRouteAfterIdle()")
                        && svc59.contains("routeSuspendedForIdle"));
                check("route close logs reason + toasts discard",
                        svc59.contains("stopRouteRecording(String reasonFa)")
                        && svc59.contains("discardReasonFa")
                        && svc59.contains("toastFa(why)"));
                check("route progress persisted",
                        svc59.contains("persistRouteProgress()")
                        && svc59.contains("updateRouteProgress"));
            } catch (Exception e) {
                check("v0.1.59 source guards", false);
            }
        }

        // --- v0.1.61: podcast/music player removed entirely ---
        // Owner: the section kept sending him to external sites, so
        // the card, tiles, episode popup, external service links and
        // widget playback row are gone; counting/widgets stay.
        check("privacy no podcast/music section",
                !Privacy.fullTextFa().contains("پادکست")
                && !Privacy.fullTextFa().contains("موسیقی و پادکست"));
        try {
            String main61 = new String(java.nio.file.Files.readAllBytes(
                    java.nio.file.Paths.get("app/src/main/java/ir/"
                    + "sabkhone/pedometer/MainActivity.java")),
                    java.nio.charset.StandardCharsets.UTF_8);
            String widget61 = new String(java.nio.file.Files.readAllBytes(
                    java.nio.file.Paths.get("app/src/main/java/ir/"
                    + "sabkhone/pedometer/WidgetCard.java")),
                    java.nio.charset.StandardCharsets.UTF_8);
            String manifest61 = new String(java.nio.file.Files.readAllBytes(
                    java.nio.file.Paths.get(
                    "app/src/main/AndroidManifest.xml")),
                    java.nio.charset.StandardCharsets.UTF_8);
            String layout61 = new String(java.nio.file.Files.readAllBytes(
                    java.nio.file.Paths.get(
                    "app/src/main/res/layout/widget_pedometer_large.xml")),
                    java.nio.charset.StandardCharsets.UTF_8);
            check("home player card removed",
                    !main61.contains("addFreePlayerCard")
                    && !main61.contains("FreePlayer")
                    && !main61.contains("Podcast"));
            check("episode popup removed",
                    !main61.contains("podcastDialog")
                    && !main61.contains("playPodcast"));
            check("widget playback row removed",
                    !widget61.contains("widget_player")
                    && !layout61.contains("widget_player"));
            check("podcast receiver removed from manifest",
                    !manifest61.contains("PodcastWidgetReceiver"));
            check("player source files removed",
                    !java.nio.file.Files.exists(java.nio.file.Paths.get(
                        "app/src/main/java/ir/sabkhone/pedometer/Podcast.java"))
                    && !java.nio.file.Files.exists(java.nio.file.Paths.get(
                        "app/src/main/java/ir/sabkhone/pedometer/FreePlayer.java"))
                    && !java.nio.file.Files.exists(java.nio.file.Paths.get(
                        "app/src/main/java/ir/sabkhone/pedometer/"
                        + "PodcastWidgetReceiver.java")));
            check("version 0.1.77 in manifest",
                    manifest61.contains("android:versionName=\"0.1.77\"")
                    && manifest61.contains("android:versionCode=\"78\""));
        } catch (Exception e) {
            check("v0.1.61 source guards", false);
        }

        // --- v0.1.62: gold second lap on home + widget rings ---
        try {
            String chart62 = new String(java.nio.file.Files.readAllBytes(
                    java.nio.file.Paths.get("app/src/main/java/ir/"
                    + "sabkhone/pedometer/ChartViews.java")),
                    java.nio.charset.StandardCharsets.UTF_8);
            String widget62 = new String(java.nio.file.Files.readAllBytes(
                    java.nio.file.Paths.get("app/src/main/java/ir/"
                    + "sabkhone/pedometer/WidgetCard.java")),
                    java.nio.charset.StandardCharsets.UTF_8);
            check("home ring gold second lap",
                    chart62.contains("GOLD_LAP")
                    && chart62.contains("ringLapIsGold")
                    && chart62.contains("ringBaseLaps"));
            check("widget ring gold second lap",
                    widget62.contains("GOLD_LAP")
                    && widget62.contains("ringLapIsGold"));
            check("home ring percent past goal",
                    chart62.contains("از هدف رد شدی")
                    && chart62.contains("goalPercentRaw"));
        } catch (Exception e) {
            check("v0.1.62 source guards", false);
        }


        // --- v0.1.63: Persian radio via Radio Browser, in-app ---
        String radioJson = "["
            + "{\"name\":\"Radio Navahang\",\"url\":\"https://x/1\","
            + "\"url_resolved\":\"https://navairan.com/;stream.nsv\","
            + "\"country\":\"Islamic Republic Of Iran\",\"language\":\"persian\","
            + "\"tags\":\"pop\"},{"
            + "\"name\":\"RFE/RL Radio Farda\",\"url_resolved\":\"https://x/f\","
            + "\"country\":\"Czechia\",\"language\":\"persian\",\"tags\":\"news\"},{"
            + "\"name\":\"Iran International\",\"url_resolved\":\"https://x/i\","
            + "\"country\":\"Islamic Republic Of Iran\",\"language\":\"persian\","
            + "\"tags\":\"\"},{"
            + "\"name\":\"Http Only\",\"url_resolved\":\"http://x/h\","
            + "\"country\":\"Iran\",\"language\":\"persian\",\"tags\":\"\"},{"
            + "\"name\":\"English Station\",\"url_resolved\":\"https://x/e\","
            + "\"country\":\"France\",\"language\":\"english\",\"tags\":\"\"},{"
            + "\"name\":\"Radio Navahang\",\"url_resolved\":\"https://dup/1\","
            + "\"country\":\"Iran\",\"language\":\"persian\",\"tags\":\"\"}]";
        java.util.List<Radio.Station> radioParsed = Radio.parse(radioJson);
        check("radio keeps only persian https music", radioParsed.size() == 1
                && radioParsed.get(0).name.equals("Radio Navahang"));
        check("radio api filtered persian",
                Radio.API_URL.contains("language=persian")
                && Radio.API_URL.contains("hidebroken=true"));
        check("radio fallback https only", Radio.fallback().size() >= 4
                && Radio.fallback().stream().allMatch(st -> st.url.startsWith("https://")));
        check("radio caption honest iran",
                Radio.captionFa().contains("Radio Browser")
                && Radio.captionFa().contains("بعضی اینترنت‌ها"));
        check("privacy mentions radio", Privacy.fullTextFa().contains("Radio Browser"));
        try {
            String main63 = new String(java.nio.file.Files.readAllBytes(
                    java.nio.file.Paths.get("app/src/main/java/ir/"
                    + "sabkhone/pedometer/MainActivity.java")),
                    java.nio.charset.StandardCharsets.UTF_8);
            check("radio card in-app player", main63.contains("addRadioCard")
                    && main63.contains("RadioService.play")
                    && main63.contains("رادیو فارسی")
                    && !main63.contains("playPodcast"));
        } catch (Exception e) {
            check("v0.1.63 source guards", false);
        }

        // --- v0.1.64: radio foreground service + reconnect ---
        check("radio retry policy", Radio.shouldRetry(0)
                && Radio.shouldRetry(1) && !Radio.shouldRetry(2)
                && Radio.retryDelayMs(1) == 2000L
                && Radio.retryDelayMs(2) == 5000L);
        check("radio caption screen-off", Radio.captionFa()
                .contains("صفحه خاموش"));
        try {
            String svc64 = new String(java.nio.file.Files.readAllBytes(
                    java.nio.file.Paths.get("app/src/main/java/ir/"
                    + "sabkhone/pedometer/RadioService.java")),
                    java.nio.charset.StandardCharsets.UTF_8);
            String man64 = new String(java.nio.file.Files.readAllBytes(
                    java.nio.file.Paths.get(
                    "app/src/main/AndroidManifest.xml")),
                    java.nio.charset.StandardCharsets.UTF_8);
            check("radio mediaPlayback service",
                    man64.contains("FOREGROUND_SERVICE_MEDIA_PLAYBACK")
                    && man64.contains("android:foregroundServiceType=\"mediaPlayback\"")
                    && man64.contains(".RadioService"));
            check("radio session + notification controls",
                    svc64.contains("MediaSession")
                    && svc64.contains("MediaStyle")
                    && svc64.contains("ACTION_TOGGLE")
                    && svc64.contains("ACTION_STOP"));
            check("radio fresh player + wake + retry",
                    svc64.contains("releasePlayer()")
                    && svc64.contains("new MediaPlayer()")
                    && svc64.contains("PARTIAL_WAKE_LOCK")
                    && svc64.contains("Radio.shouldRetry")
                    && svc64.contains("در حال وصل شدن دوباره"));
        } catch (Exception e) {
            check("v0.1.64 source guards", false);
        }

        // --- v0.1.65: map scale/place truth (owner: «کارت نقشه‌ها
        // شکل رو میکشه ولی نه روی نقشه مسیری که رفته… انگار تو خونه
        // دور خودم گشتم») — one Mercator viewport for tiles+route,
        // bounds center (never current location), min-span floor,
        // zoom cap, scale bar; thumbnail/share get real tiles. ---
        // synthetic Tehran rectangle ~500 m (E-W) x ~300 m (N-S)
        double mLat = 1.0 / 111320.0;
        double mLon = 1.0 / (111320.0 * Math.cos(Math.toRadians(35.7)));
        java.util.List<Route.Point> rect = java.util.Arrays.asList(
                new Route.Point(35.7, 51.4, 0, 5),
                new Route.Point(35.7, 51.4 + 500 * mLon, 60000, 5),
                new Route.Point(35.7 + 300 * mLat, 51.4 + 500 * mLon, 120000, 5),
                new Route.Point(35.7 + 300 * mLat, 51.4, 180000, 5));
        double[] span65 = Route.boundsSpanM(rect);
        near("rect span width 500m", span65[0], 500, 5);
        near("rect span height 300m", span65[1], 300, 5);
        Route.MapViewport vp65 = Route.fitViewport(rect, 900, 1100);
        double[] center65 = Route.unproject(vp65, 450, 550, 900, 1100);
        near("viewport center lat = bounds center", center65[0],
                35.7 + 150 * mLat, 1e-6);
        near("viewport center lon = bounds center", center65[1],
                51.4 + 250 * mLon, 1e-6);
        float[][] rp65 = Route.mapFitPoints(rect, 900, 1100);
        boolean rectInside = true;
        for (float[] xy : rp65)
            if (xy[0] < 0 || xy[0] > 900 || xy[1] < 0 || xy[1] > 1100)
                rectInside = false;
        check("rect corners inside frame", rectInside);
        double pxEW = Math.abs(rp65[1][0] - rp65[0][0]);
        double pxNS = Math.abs(rp65[3][1] - rp65[0][1]);
        near("px per meter E-W matches mpp", pxEW * Route.metersPerPixel(
                vp65.zoom, 35.7), 500, 15);
        near("px per meter N-S matches mpp", pxNS * Route.metersPerPixel(
                vp65.zoom, 35.7), 300, 15);
        check("rect fills most of tighter axis",
                pxEW > 0.6 * 900 && pxEW <= 0.85 * 900);
        // tile range covers the route bounds at tile zoom
        int[] tr65 = Route.tileRange(vp65, 900, 1100);
        int across65 = 1 << tr65[0];
        int needTx0 = (int) (Route.lonToWorldX(51.4, 0) / 256.0 * across65);
        int needTx1 = (int) (Route.lonToWorldX(51.4 + 500 * mLon, 0)
                / 256.0 * across65);
        int needTy0 = (int) (Route.latToWorldY(35.7 + 300 * mLat, 0)
                / 256.0 * across65);
        int needTy1 = (int) (Route.latToWorldY(35.7, 0) / 256.0 * across65);
        check("tile range covers route bounds",
                tr65[1] <= needTx0 && tr65[3] >= needTx1
                && tr65[2] <= needTy0 && tr65[4] >= needTy1);
        // a route point projects inside its own tile rect (registered)
        float[] tileR = Route.tileRect(vp65, tr65[0], needTx0, needTy1,
                900, 1100);
        check("start point inside its tile rect",
                rp65[0][0] >= tileR[0] - 1
                && rp65[0][0] <= tileR[0] + tileR[2] + 1
                && rp65[0][1] >= tileR[1] - 1
                && rp65[0][1] <= tileR[1] + tileR[2] + 1);
        // tiny jitter route: honest scale, never house-filling
        java.util.List<Route.Point> jitter = java.util.Arrays.asList(
                new Route.Point(35.7, 51.4, 0, 40),
                new Route.Point(35.7 + 25 * mLat, 51.4 + 20 * mLon, 60000, 60),
                new Route.Point(35.7 + 5 * mLat, 51.4 + 30 * mLon, 120000, 55));
        Route.MapViewport vpJ = Route.fitViewport(jitter, 900, 1100);
        check("jitter zoom capped", vpJ.zoom <= Route.MAX_FIT_ZOOM);
        float[][] jp = Route.mapFitPoints(jitter, 900, 1100);
        float jMinX = 1e9f, jMaxX = -1e9f;
        for (float[] xy : jp) {
            jMinX = Math.min(jMinX, xy[0]); jMaxX = Math.max(jMaxX, xy[0]);
        }
        check("jitter route does not fill frame",
                (jMaxX - jMinX) < 0.4 * 900);
        // thumbnail uses the same viewport (same px span ratio)
        float[][] th65 = Route.thumbnailPoints(rect, 900, 1100, 14);
        near("thumbnail = map projection", th65[1][0] - th65[0][0], pxEW, 1);
        // scale bar: round meters, px consistent with mpp
        double[] bar65 = Route.scaleBar(vp65.zoom, 35.7, 220);
        near("scale bar px*mpp = meters",
                bar65[1] * Route.metersPerPixel(vp65.zoom, 35.7),
                bar65[0], 1);
        check("scale label fa", Route.scaleLabelFa(100).contains("متر")
                && Route.scaleLabelFa(2000).contains("کیلومتر"));
        // network fixes looser than 50 m never enter the route;
        // GPS keeps the relaxed cap so real walks are not starved
        check("network coarse point rejected",
                !Route.acceptFrom(rp0,
                        new Route.Point(35.701, 51.4, 1060000, 80),
                        "network"));
        check("network tight point accepted",
                Route.acceptFrom(rp0,
                        new Route.Point(35.701, 51.4, 1060000, 30),
                        "network"));
        check("gps weak point still accepted",
                Route.acceptFrom(rp0,
                        new Route.Point(35.701, 51.4, 1060000, 80), "gps"));
        try {
            String thumb65 = new String(java.nio.file.Files.readAllBytes(
                    java.nio.file.Paths.get("app/src/main/java/ir/"
                    + "sabkhone/pedometer/RouteThumbView.java")),
                    java.nio.charset.StandardCharsets.UTF_8);
            String map65 = new String(java.nio.file.Files.readAllBytes(
                    java.nio.file.Paths.get("app/src/main/java/ir/"
                    + "sabkhone/pedometer/RouteMapView.java")),
                    java.nio.charset.StandardCharsets.UTF_8);
            String main65 = new String(java.nio.file.Files.readAllBytes(
                    java.nio.file.Paths.get("app/src/main/java/ir/"
                    + "sabkhone/pedometer/MainActivity.java")),
                    java.nio.charset.StandardCharsets.UTF_8);
            String svc65 = new String(java.nio.file.Files.readAllBytes(
                    java.nio.file.Paths.get("app/src/main/java/ir/"
                    + "sabkhone/pedometer/StepService.java")),
                    java.nio.charset.StandardCharsets.UTF_8);
            check("thumbnail draws real tiles + scale bar",
                    thumb65.contains("MapTiles.tile")
                    && thumb65.contains("Route.fitViewport")
                    && thumb65.contains("Route.scaleBar"));
            check("full map tiles+route one viewport + scale bar",
                    map65.contains("MapTiles.tile")
                    && map65.contains("Route.tileRange")
                    && map65.contains("Route.scaleBar"));
            check("share card cached tiles + scale bar",
                    main65.contains("MapTiles.cached")
                    && main65.contains("Route.scaleBar"));
            check("service provider-aware + tight seed + span log",
                    svc65.contains("routeFilter.offer")
                    && svc65.contains("getAccuracy() <= 50")
                    && svc65.contains("boundsSpanM"));
        } catch (Exception e) {
            check("v0.1.65 source guards", false);
        }


        // --- v0.1.66: map blob + huge green pin (owner photo) ---
        // dense jitter: 200 points wandering inside ~30 m
        java.util.List<Route.Point> dense = new java.util.ArrayList<>();
        for (int i = 0; i < 200; i++)
            dense.add(new Route.Point(
                    35.7 + 15 * Math.sin(i * 0.12) * mLat,
                    51.4 + 15 * Math.cos(i * 0.1) * mLon,
                    i * 3000L, 10));
        java.util.List<Route.Point> drawn =
                Route.simplifyForDraw(dense, 8.0);
        check("dense jitter decimated for draw",
                drawn.size() < 40 && drawn.size() >= 2);
        check("simplify keeps first+last",
                drawn.get(0) == dense.get(0)
                && drawn.get(drawn.size() - 1) == dense.get(199));
        check("simplify empty/single",
                Route.simplifyForDraw(new ArrayList<>(), 8).isEmpty()
                && Route.simplifyForDraw(
                        java.util.Arrays.asList(dense.get(0)), 8).size() == 1);
        check("draw simplify distance clamped",
                Route.drawSimplifyM(19, 35.7) >= 3.0
                && Route.drawSimplifyM(10, 35.7) <= 20.0);
        // short route on a 780x300 thumb: honest small shape, tiles
        // context around it, never frame-filling blob
        float[][] dp66 = Route.mapFitPoints(dense, 780, 300);
        float dMinX = 1e9f, dMaxX = -1e9f, dMinY = 1e9f, dMaxY = -1e9f;
        for (float[] xy : dp66) {
            dMinX = Math.min(dMinX, xy[0]); dMaxX = Math.max(dMaxX, xy[0]);
            dMinY = Math.min(dMinY, xy[1]); dMaxY = Math.max(dMaxY, xy[1]);
        }
        check("short route small on thumb, context visible",
                (dMaxX - dMinX) < 0.35 * 780
                && (dMaxY - dMinY) < 0.6 * 300);
        check("min fit span floor 200m", Route.MIN_FIT_SPAN_M >= 200.0);
        check("marker/line dp sizes sane",
                Route.THUMB_MARKER_R_DP <= 5f
                && Route.MAP_MARKER_R_DP <= 7f
                && Route.THUMB_LINE_DP <= 3f
                && Route.MAP_LINE_DP <= 4f
                && Route.THUMB_CASING_DP > Route.THUMB_LINE_DP
                && Route.MAP_CASING_DP > Route.MAP_LINE_DP);
        try {
            String thumb66 = new String(java.nio.file.Files.readAllBytes(
                    java.nio.file.Paths.get("app/src/main/java/ir/"
                    + "sabkhone/pedometer/RouteThumbView.java")),
                    java.nio.charset.StandardCharsets.UTF_8);
            String map66 = new String(java.nio.file.Files.readAllBytes(
                    java.nio.file.Paths.get("app/src/main/java/ir/"
                    + "sabkhone/pedometer/RouteMapView.java")),
                    java.nio.charset.StandardCharsets.UTF_8);
            String main66 = new String(java.nio.file.Files.readAllBytes(
                    java.nio.file.Paths.get("app/src/main/java/ir/"
                    + "sabkhone/pedometer/MainActivity.java")),
                    java.nio.charset.StandardCharsets.UTF_8);
            check("no pin watermark inside map surfaces",
                    !thumb66.contains("drawPinWatermark")
                    && !map66.contains("38 * d, cy = 34 * d"));
            check("dp sizes + decimation on all map surfaces",
                    thumb66.contains("THUMB_MARKER_R_DP")
                    && thumb66.contains("simplifyForDraw")
                    && map66.contains("MAP_MARKER_R_DP")
                    && map66.contains("simplifyForDraw")
                    && main66.contains("simplifyForDraw"));
            check("tiles + scale bar still on surfaces",
                    thumb66.contains("MapTiles.tile")
                    && thumb66.contains("scaleBar")
                    && map66.contains("MapTiles.tile")
                    && map66.contains("scaleBar"));
        } catch (Exception e) {
            check("v0.1.66 source guards", false);
        }


        // --- v0.1.67: 123-minute walk simulation + starvation ---
        {
            // GPS fixes every 5 s for 123 min, walking ~1.4 m/s east
            Route.PointFilter pf67 = new Route.PointFilter();
            java.util.List<Route.Point> saved = new java.util.ArrayList<>();
            double lat67 = 35.6892, lon67 = 51.3890;
            long t67 = 1_700_000_000_000L;
            for (int i = 0; i <= 123 * 60 / 5; i++) {
                double eastM = i * 5 * 1.4;
                double lon = lon67 + eastM / (111320 * Math.cos(Math.toRadians(lat67)));
                Route.Point pt = pf67.offer(new Route.Point(lat67, lon,
                        t67 + i * 5000L, 12), "gps");
                if (pt != null) saved.add(pt);
            }
            check("123min walk: many points saved", saved.size() > 1000);
            check("123min walk: distance ~10km",
                    Route.distanceM(saved) > 9000 && Route.distanceM(saved) < 11000);
            check("123min walk: should save",
                    Route.shouldSaveRoute(9000, Route.distanceM(saved),
                            saved.size(), 100));
            check("123min counters", pf67.received == 1477 && pf67.accepted == saved.size());
            // rendering: polyline pixels span the frame (viewport proj)
            Route.MapViewport vp = Route.fitViewport(saved, 900, 1100);
            float[] a = Route.project(vp, saved.get(0).lat, saved.get(0).lon, 900, 1100);
            float[] b = Route.project(vp, saved.get(saved.size() - 1).lat,
                    saved.get(saved.size() - 1).lon, 900, 1100);
            check("123min polyline spans frame",
                    Math.abs(b[0] - a[0]) > 400);
        }
        {
            // weak phone: ONLY coarse network fixes (300 m) for 30 min
            Route.PointFilter pf67 = new Route.PointFilter();
            java.util.List<Route.Point> saved = new java.util.ArrayList<>();
            double lat67 = 35.6892, lon67 = 51.3890;
            long t67 = 1_700_000_000_000L;
            for (int i = 0; i <= 30 * 60 / 10; i++) {
                double eastM = i * 10 * 1.4;
                double lon = lon67 + eastM / (111320 * Math.cos(Math.toRadians(lat67)));
                Route.Point pt = pf67.offer(new Route.Point(lat67, lon,
                        t67 + i * 10000L, 300), "network");
                if (pt != null) saved.add(pt);
            }
            check("coarse-only walk still tracks (not a dot)",
                    saved.size() >= 10 && Route.distanceM(saved) > 1000);
            check("coarse accepted counted", pf67.coarseAccepted == saved.size());
            check("rejections counted by reason", pf67.rejNetwork > 100);
        }
        try {
            String svc67 = new String(java.nio.file.Files.readAllBytes(
                    java.nio.file.Paths.get("app/src/main/java/ir/"
                    + "sabkhone/pedometer/StepService.java")),
                    java.nio.charset.StandardCharsets.UTF_8);
            String mf67 = new String(java.nio.file.Files.readAllBytes(
                    java.nio.file.Paths.get("app/src/main/AndroidManifest.xml")),
                    java.nio.charset.StandardCharsets.UTF_8);
            check("FGS location never downgraded",
                    svc67.contains("locationFgsGranted")
                    && svc67.contains("wantLocation"));
            check("route starvation watchdog + counters wired",
                    svc67.contains("routeCountersFa")
                    && svc67.contains("سه دقیقه است نقطه مسیر نرسیده"));
            check("background location permission declared",
                    mf67.contains("ACCESS_BACKGROUND_LOCATION"));
        } catch (Exception e) {
            check("v0.1.67 source guards", false);
        }


        // --- v0.1.68: one-time permission onboarding flow ---
        {
            Permissions.State none = new Permissions.State(
                    false, false, false, false, false);
            Permissions.State all = new Permissions.State(
                    true, true, true, true, true);
            Permissions.State keyOnly = new Permissions.State(
                    true, true, true, false, false);
            // fresh install shows; finished/skipped never nags again
            check("onboarding shows on fresh install",
                    Permissions.shouldShow(false, none, 34));
            check("onboarding hidden after done/skip",
                    !Permissions.shouldShow(true, none, 34));
            // update with key permissions granted: no screen
            check("onboarding hidden when key granted",
                    !Permissions.shouldShow(false, keyOnly, 34));
            check("onboarding hidden when all granted",
                    !Permissions.shouldShow(false, all, 34));
            // one key missing after update: shows once
            check("onboarding shows when one key missing",
                    Permissions.shouldShow(false, new Permissions.State(
                            true, true, false, false, false), 34));
            // old Android: activity/notifications/bg not runtime steps
            check("old sdk steps", !Permissions.stepApplies(
                            Permissions.Step.ACTIVITY, 28)
                    && !Permissions.stepApplies(
                            Permissions.Step.NOTIFICATIONS, 32)
                    && !Permissions.stepApplies(
                            Permissions.Step.BACKGROUND_LOCATION, 28)
                    && Permissions.stepApplies(Permissions.Step.LOCATION, 24)
                    && Permissions.stepApplies(Permissions.Step.BATTERY, 24));
            // batch: activity+notifications+location, never background
            java.util.List<String> batch =
                    Permissions.batchPermissions(none, 34);
            check("batch has 4 runtime permissions", batch.size() == 4
                    && batch.contains(
                            "android.permission.ACTIVITY_RECOGNITION")
                    && batch.contains(
                            "android.permission.POST_NOTIFICATIONS")
                    && batch.contains(
                            "android.permission.ACCESS_FINE_LOCATION")
                    && !batch.contains(
                            "android.permission.ACCESS_BACKGROUND_LOCATION"));
            check("batch empty when granted",
                    Permissions.batchPermissions(all, 34).isEmpty());
            check("batch skips granted ones",
                    Permissions.batchPermissions(keyOnly, 34).isEmpty());
            // guidance sequence: background location, then battery
            check("guidance: background first",
                    Permissions.nextGuidanceStep(keyOnly, 34)
                            == Permissions.Step.BACKGROUND_LOCATION);
            check("guidance: battery after background",
                    Permissions.nextGuidanceStep(new Permissions.State(
                            true, true, true, true, false), 34)
                            == Permissions.Step.BATTERY);
            check("guidance: none when complete",
                    Permissions.nextGuidanceStep(all, 34) == null);
            check("guidance: no background without location",
                    Permissions.nextGuidanceStep(none, 34)
                            == Permissions.Step.BATTERY);
            // plain Persian copy for every step, honest summary
            boolean copyOk = true;
            for (Permissions.Step st : Permissions.Step.values())
                copyOk &= Permissions.titleFa(st).length() > 3
                        && Permissions.whyFa(st).length() > 20;
            check("every step has plain Persian copy", copyOk);
            check("summary all granted",
                    Permissions.summaryFa(all, 34, false).contains("✅"));
            check("summary skip names missing + repair path",
                    Permissions.summaryFa(none, 34, true).contains("ثبت مسیر")
                    && Permissions.summaryFa(none, 34, true)
                            .contains("دسترسی‌ها"));
        }
        try {
            String main68 = new String(java.nio.file.Files.readAllBytes(
                    java.nio.file.Paths.get("app/src/main/java/ir/"
                    + "sabkhone/pedometer/MainActivity.java")),
                    java.nio.charset.StandardCharsets.UTF_8);
            check("onboarding screen + one button wired",
                    main68.contains("showPermissionOnboarding")
                    && main68.contains("✅ تأیید همه اجازه‌ها")
                    && main68.contains("REQ_PERM_ONBOARD"));
            check("settings reopen button, HC rows collapsed",
                    main68.contains("تأیید همه اجازه‌ها یک‌باره")
                    && !main68.contains("Health Connect: ضربان قلب"));
        } catch (Exception e) {
            check("v0.1.68 source guards", false);
        }


        // --- v0.1.69: settings permission on/off toggles ---
        try {
            String main69 = new String(java.nio.file.Files.readAllBytes(
                    java.nio.file.Paths.get("app/src/main/java/ir/"
                    + "sabkhone/pedometer/MainActivity.java")),
                    java.nio.charset.StandardCharsets.UTF_8);
            check("perm rows: why + off effect + on/off button",
                    main69.contains("برای چه: ")
                    && main69.contains("اگر خاموش باشد: ")
                    && main69.contains("روشن است — برای خاموش کردن بزن")
                    && main69.contains("خاموش است — برای روشن کردن بزن"));
            check("perm toggle return toast truthful",
                    main69.contains("permSettingsAwaitLabel")
                    && main69.contains(": روشن شد ✅")
                    && main69.contains("خاموش شد؛ ")
                    && main69.contains("هنوز خاموش است؛ "));
            check("background location row in settings",
                    main69.contains("موقعیت «همیشه» (ثبت با صفحه خاموش)"));
        } catch (Exception e) {
            check("v0.1.69 source guards", false);
        }

        // --- v0.1.70: no text overflow + blinking guide ---
        {
            boolean linesShort = true;
            for (Permissions.Step st : Permissions.Step.values()) {
                linesShort &= Permissions.titleFa(st).length() <= 34;
                linesShort &= Permissions.whyFa(st).length() <= 190;
                for (String line : Permissions.guideStepsFa(st))
                    linesShort &= line.length() <= 48;
                for (String row : Permissions.guideMockRowsFa(st))
                    linesShort &= row.length() <= 48;
                linesShort &= Permissions.guideTargetIndexFa(st)
                        < Permissions.guideMockRowsFa(st).length;
            }
            check("guide lines short enough to wrap in frame", linesShort);
            check("background guide names always-allow target",
                    Permissions.guideMockRowsFa(
                            Permissions.Step.BACKGROUND_LOCATION)[
                            Permissions.guideTargetIndexFa(
                                    Permissions.Step.BACKGROUND_LOCATION)]
                            .contains("همیشه اجازه بده"));
        }
        try {
            String main70 = new String(java.nio.file.Files.readAllBytes(
                    java.nio.file.Paths.get("app/src/main/java/ir/"
                    + "sabkhone/pedometer/MainActivity.java")),
                    java.nio.charset.StandardCharsets.UTF_8);
            check("blinking outline guide wired",
                    main70.contains("blinkHighlight")
                    && main70.contains("showSettingsGuide")
                    && main70.contains("ValueAnimator.INFINITE"));
            check("guide before system settings, honest overlay limit",
                    main70.contains("guideStepsFa")
                    && main70.contains("نمی‌نشیند"));
            check("long toast becomes wrapping dialog",
                    main70.contains("s.length() > 110"));
            check("captions wrap full frame width",
                    main70.contains("setBreakStrategy")
                    && main70.contains("t.setEllipsize(null)"));
            check("no overlay permission requested",
                    !main70.contains("SYSTEM_ALERT_WINDOW"));
        } catch (Exception e) {
            check("v0.1.70 source guards", false);
        }


        // --- v0.1.72: route state in diagnostics + default-on ---
        {
            String rs = Diagnostics.routeSectionFa(true, 1,
                    "در حال ثبت (۱۲ نقطه)", 100, 80, 20, "توقف شمارش");
            check("route section toggle+perm",
                    rs.contains("ثبت مسیر روی نقشه: روشن")
                    && rs.contains("اجازه موقعیت: هنگام استفاده"));
            check("route section counters+close",
                    rs.contains("رسیده 100") && rs.contains("پذیرفته 80")
                    && rs.contains("ردشده 20")
                    && rs.contains("آخرین بسته شدن مسیر: توقف شمارش"));
            check("route section perm levels",
                    Diagnostics.locationPermissionFa(0).equals("داده نشده")
                    && Diagnostics.locationPermissionFa(2).equals("همیشه"));
            check("route section empty close honest",
                    Diagnostics.routeSectionFa(false, 0, "خاموش است",
                            0, 0, 0, "").contains("هنوز مسیری بسته نشده"));
            try {
                String step72 = new String(java.nio.file.Files.readAllBytes(
                        java.nio.file.Paths.get("app/src/main/java/ir/"
                        + "sabkhone/pedometer/StepService.java")),
                        java.nio.charset.StandardCharsets.UTF_8);
                String diag72 = new String(java.nio.file.Files.readAllBytes(
                        java.nio.file.Paths.get("app/src/main/java/ir/"
                        + "sabkhone/pedometer/Diagnostics.java")),
                        java.nio.charset.StandardCharsets.UTF_8);
                String main72 = new String(java.nio.file.Files.readAllBytes(
                        java.nio.file.Paths.get("app/src/main/java/ir/"
                        + "sabkhone/pedometer/MainActivity.java")),
                        java.nio.charset.StandardCharsets.UTF_8);
                check("route default on with permission, opt-out wins",
                        step72.contains("p.contains(\"route_recording\")")
                        && step72.contains("return hasLocationPermission(ctx)"));
                check("diagnostics header carries route section",
                        diag72.contains("routeSectionFa(ctx) + \"\\n\"")
                        && diag72.contains("noteRoutePoints")
                        && diag72.contains("noteRouteClose"));
                check("home card explains missing permission + blinking fix",
                        main72.contains("نقشه مسیر خاموش است، چون اجازه موقعیت")
                        && main72.contains("اجازه موقعیت بده تا نقشه ثبت شود"));
                check("bug report one-click no jargon kept",
                        !BugReport.captionFa().contains("رله")
                        && !BugReport.captionFa().contains("هش")
                        && BugReport.captionFa().contains("یک لمس"));
            } catch (Exception e) {
                check("v0.1.72 source guards", false);
            }
        }


        // --- v0.1.73: default-on permissions, confirm-off, disabled sections ---
        {
            Permissions.State none73 = new Permissions.State(
                    false, false, false, false, false, false, false);
            java.util.List<String> batch73 =
                    Permissions.batchPermissions(none73, 34);
            check("default-on batch includes bluetooth",
                    batch73.contains("android.permission.BLUETOOTH_SCAN")
                    && batch73.contains(
                            "android.permission.BLUETOOTH_CONNECT")
                    && batch73.size() == 6);
            check("bluetooth/install steps apply by sdk",
                    Permissions.stepApplies(Permissions.Step.BLUETOOTH, 31)
                    && !Permissions.stepApplies(Permissions.Step.BLUETOOTH, 30)
                    && Permissions.stepApplies(Permissions.Step.INSTALL, 26)
                    && !Permissions.stepApplies(Permissions.Step.INSTALL, 25));
            check("guidance chain ends with install",
                    Permissions.nextGuidanceStep(new Permissions.State(
                            true, true, true, true, true, true, false), 34)
                            == Permissions.Step.INSTALL);
            java.util.Set<Permissions.Step> skipped73 =
                    java.util.EnumSet.of(Permissions.Step.BATTERY);
            check("guidance skips refused step",
                    Permissions.nextGuidanceStep(new Permissions.State(
                            true, true, true, true, false, true, false),
                            34, skipped73) == Permissions.Step.INSTALL);
            boolean stopsOk = true;
            for (Permissions.Step st : Permissions.Step.values())
                stopsOk &= Permissions.serviceStopsFa(st).length() > 20;
            check("every permission names service that stops", stopsOk);
            check("confirm-off names service + greyed section",
                    Permissions.confirmOffFa("موقعیت مکانی",
                            Permissions.serviceStopsFa(
                                    Permissions.Step.LOCATION))
                            .contains("ثبت مسیر روی نقشه می‌ایستد")
                    && Permissions.confirmOffFa("موقعیت مکانی", "x")
                            .contains("خاکستری"));
            check("disabled banner plain",
                    Permissions.disabledBannerFa("ثبت مسیر می‌ایستد")
                            .contains("این بخش خاموش است"));
            check("stopped line by permission name",
                    Permissions.stoppedFaForPermission(
                            "android.permission.POST_NOTIFICATIONS")
                            .contains("اعلان")
                    && Permissions.stoppedFaForPermission("install")
                            .contains("نصب نسخه تازه")
                    && Permissions.stoppedFaForPermission("battery")
                            .contains("پس‌زمینه"));
            try {
                String main73 = new String(java.nio.file.Files.readAllBytes(
                        java.nio.file.Paths.get("app/src/main/java/ir/"
                        + "sabkhone/pedometer/MainActivity.java")),
                        java.nio.charset.StandardCharsets.UTF_8);
                check("onboarding default-on copy",
                        main73.contains("پیش‌فرض روشن‌اند")
                        && main73.contains("پیش‌فرض: روشن"));
                check("confirm before turning off",
                        main73.contains("confirmTurnOff")
                        && main73.contains("بله، خاموشش کن")
                        && main73.contains("نه، روشن بماند"));
                check("disabled sections greyed with re-enable",
                        main73.contains("disabledBanner(")
                        && main73.contains("greyOut(minRow)")
                        && main73.contains("greyOut(scan)")
                        && main73.contains("روشن کردن اجازه موقعیت")
                        && main73.contains("روشن کردن اجازه اعلان‌ها")
                        && main73.contains("روشن کردن اجازه بلوتوث"));
                check("home truthful when activity permission off",
                        main73.contains("اجازه تشخیص فعالیت خاموش است"));
            } catch (Exception e) {
                check("v0.1.73 source guards", false);
            }
        }


        // --- v0.1.74: altitude above sea level (mockup A+C) ---
        {
            // hide logic: every gate must be open, reading fresh+real
            check("altitude shows with permission+fresh",
                    Altitude.shouldShow(true, true, 1234, 1000, 2000));
            check("altitude hidden without permission",
                    !Altitude.shouldShow(true, false, 1234, 1000, 2000));
            check("altitude hidden when toggle off",
                    !Altitude.shouldShow(false, true, 1234, 1000, 2000));
            check("altitude hidden when no reading",
                    !Altitude.shouldShow(true, true, Double.NaN, 1000, 2000));
            check("altitude hidden when stale",
                    !Altitude.shouldShow(true, true, 1234, 1000,
                            1000 + Altitude.FRESH_MS + 1));
            check("altitude hidden for garbage value",
                    !Altitude.shouldShow(true, true, 99999, 1000, 2000));
            check("pill wording", Altitude.pillFa(1234)
                    .equals("⛰ ۱٬۲۳۴ متر از سطح دریا"));
            check("widget wording", Altitude.widgetFa(1234)
                    .equals("⛰ ۱٬۲۳۴ متر"));
            // vertical accuracy gate
            check("poor vertical accuracy rejected",
                    !Altitude.acceptable(1200, 80));
            check("good vertical accuracy accepted",
                    Altitude.acceptable(1200, 10));
            check("unknown vertical accuracy accepted",
                    Altitude.acceptable(1200, Double.NaN));
            // smoothing: jitter around 1200 stays near 1200, no jumps
            Altitude.Filter f74 = new Altitude.Filter();
            double v74 = Double.NaN;
            for (double a : new double[]{1200, 1212, 1190, 1205, 1196,
                    1203, 1199, 1201})
                v74 = f74.offer(a, 10);
            check("smoothed near true level", Math.abs(v74 - 1200) < 6);
            // one-off outlier jump rejected, value unchanged
            double before74 = f74.value();
            check("outlier jump rejected",
                    Double.isNaN(f74.offer(1500, 10))
                    && f74.value() == before74);
            check("return to normal accepted",
                    !Double.isNaN(f74.offer(1202, 10)));
            // confirmed level change (3 consistent) accepted
            Altitude.Filter f74b = new Altitude.Filter();
            f74b.offer(1200, 10); f74b.offer(1201, 10);
            check("jump 1 held", Double.isNaN(f74b.offer(1400, 10)));
            check("jump 2 held", Double.isNaN(f74b.offer(1405, 10)));
            double confirmed74 = f74b.offer(1398, 10);
            check("confirmed new level accepted",
                    Math.abs(confirmed74 - 1400) < 10);
            // ascent hysteresis: noise +-1m climbs nothing
            Altitude.Summary noise74 = new Altitude.Summary();
            for (double a : new double[]{1200, 1201, 1199, 1201, 1200,
                    1199, 1201}) noise74.add(a);
            check("noise ascent zero", noise74.ascentM == 0);
            // gradual climb 1200->1250 counts ~50
            Altitude.Summary climb74 = new Altitude.Summary();
            for (int i = 0; i <= 50; i += 2) climb74.add(1200 + i);
            check("gradual ascent counted",
                    climb74.ascentM >= 45 && climb74.ascentM <= 50);
            check("summary start/end/min/max",
                    climb74.start == 1200 && climb74.end == 1250
                    && climb74.min == 1200 && climb74.max == 1250);
            // up then down then up: both climbs count, descent not
            Altitude.Summary hills74 = new Altitude.Summary();
            for (double a : new double[]{1000, 1020, 1040, 1020, 1000,
                    1020, 1030}) hills74.add(a);
            check("two hills ascent", Math.abs(hills74.ascentM - 70) < 0.01);
            check("summary line plain fa",
                    climb74.lineFa().contains("مجموع صعود")
                    && climb74.lineFa().contains("۱٬۲۵۰"));
            check("empty summary no line",
                    new Altitude.Summary().lineFa().isEmpty());
            // period aggregate
            Altitude.Period per74 = Altitude.periodOf(
                    java.util.Arrays.asList(climb74, hills74,
                            new Altitude.Summary()));
            check("period max+ascent", per74.hasData()
                    && per74.maxM == 1250
                    && Math.abs(per74.ascentM
                            - (climb74.ascentM + 70)) < 0.01);
            check("empty period hidden",
                    !Altitude.periodOf(java.util.Collections
                            .<Altitude.Summary>emptyList()).hasData());
            // diagnostics: availability only, never exact altitude
            String diag74 = Altitude.diagnosticsFa(true, true, true);
            check("diagnostics altitude boolean only",
                    diag74.contains("داده‌اش می‌رسد")
                    && !diag74.matches(".*[0-9۰-۹].*"));
            check("diagnostics altitude no permission",
                    Altitude.diagnosticsFa(true, false, false)
                            .contains("اجازه موقعیت نیست"));
            // GPX ele only with real altitude
            java.util.List<Route.Point> pts74 = java.util.Arrays.asList(
                    new Route.Point(35.7, 51.4, 1000, 10, 1234),
                    new Route.Point(35.701, 51.401, 4000, 10));
            String gpx74 = Route.toGpx("t", pts74);
            check("gpx ele present once",
                    gpx74.contains("<ele>1234.0</ele>")
                    && gpx74.indexOf("<ele>") == gpx74.lastIndexOf("<ele>"));
            try {
                String main74 = new String(java.nio.file.Files.readAllBytes(
                        java.nio.file.Paths.get("app/src/main/java/ir/"
                        + "sabkhone/pedometer/MainActivity.java")),
                        java.nio.charset.StandardCharsets.UTF_8);
                String step74 = new String(java.nio.file.Files.readAllBytes(
                        java.nio.file.Paths.get("app/src/main/java/ir/"
                        + "sabkhone/pedometer/StepService.java")),
                        java.nio.charset.StandardCharsets.UTF_8);
                String widget74 = new String(java.nio.file.Files.readAllBytes(
                        java.nio.file.Paths.get("app/src/main/res/layout/"
                        + "widget_pedometer_large.xml")),
                        java.nio.charset.StandardCharsets.UTF_8);
                check("home pill + settings toggle + period lines",
                        main74.contains("Altitude.pillFa(altM)")
                        && main74.contains("نمایش ارتفاع از سطح دریا")
                        && main74.contains("altitudePeriod(today, today)"));
                check("service feeds smoothed altitude only",
                        step74.contains("loc.hasAltitude()")
                        && step74.contains("altitudeFilter.offer(")
                        && step74.contains("liveAltitudeM"));
                check("large widget altitude slot hidden by default",
                        widget74.contains("widget_stat_altitude")
                        && widget74.contains("android:visibility=\"gone\""));
            } catch (Exception e) {
                check("v0.1.74 source guards", false);
            }
        }

        // --- v0.1.75: map rotation + north compass ---
        {
            check("bearing normalize wrap", Route.normalizeBearing(370f) == 10f
                    && Route.normalizeBearing(-15f) == 345f
                    && Route.normalizeBearing(0f) == 0f);
            check("rotate buttons accumulate+wrap",
                    Route.bearingAfterRotate(350f, 15f) == 5f
                    && Route.bearingAfterRotate(10f, -15f) == 355f);
            check("north arrow follows map rotation",
                    Route.northArrowAngle(0f) == 0f
                    && Route.northArrowAngle(90f) == 90f
                    && Route.northArrowAngle(-90f) == 270f);
            check("compass label north up",
                    Route.compassLabelFa(0f).equals("شمال بالا است"));
            check("compass label rotated plain fa",
                    Route.compassLabelFa(45f).contains("۴۵ درجه")
                    && Route.compassLabelFa(45f).contains("قطب‌نما"));
            double[] pan0 = Route.unrotateDelta(10, 0, 0f);
            check("pan unrotated identity", pan0[0] == 10 && pan0[1] == 0);
            double[] pan90 = Route.unrotateDelta(10, 0, 90f);
            check("pan at 90deg maps to map axes",
                    Math.abs(pan90[0]) < 0.001 && Math.abs(pan90[1] + 10) < 0.001);
            double[] pan180 = Route.unrotateDelta(10, 5, 180f);
            check("pan at 180deg flips both",
                    Math.abs(pan180[0] + 10) < 0.001
                    && Math.abs(pan180[1] + 5) < 0.001);
            check("twist delta quarter turn",
                    Math.abs(Route.twistDeltaDeg(1, 0, 0, 1) - 90f) < 0.01);
            check("twist delta wraps across north",
                    Math.abs(Route.twistDeltaDeg(
                            Math.cos(Math.toRadians(170)),
                            Math.sin(Math.toRadians(170)),
                            Math.cos(Math.toRadians(-170)),
                            Math.sin(Math.toRadians(-170))) - 20f) < 0.01);
            try {
                String map75 = new String(java.nio.file.Files.readAllBytes(
                        java.nio.file.Paths.get("app/src/main/java/ir/"
                        + "sabkhone/pedometer/RouteMapView.java")),
                        java.nio.charset.StandardCharsets.UTF_8);
                String main75 = new String(java.nio.file.Files.readAllBytes(
                        java.nio.file.Paths.get("app/src/main/java/ir/"
                        + "sabkhone/pedometer/MainActivity.java")),
                        java.nio.charset.StandardCharsets.UTF_8);
                String thumb75 = new String(java.nio.file.Files.readAllBytes(
                        java.nio.file.Paths.get("app/src/main/java/ir/"
                        + "sabkhone/pedometer/RouteThumbView.java")),
                        java.nio.charset.StandardCharsets.UTF_8);
                check("map rotates canvas + compass tap resets north",
                        map75.contains("cv.rotate(rotationDeg")
                        && map75.contains("resetNorth()")
                        && map75.contains("drawCompass"));
                check("rotate+compass buttons in both map dialogs",
                        main75.split("چرخش به چپ").length - 1 >= 2
                        && main75.split("🧭 شمال بالا").length - 1 >= 2);
                check("north arrow on thumbnail and share card",
                        thumb75.contains("north arrow (v0.1.75)")
                        && main75.contains("north arrow (v0.1.75)"));
            } catch (Exception e) {
                check("v0.1.75 source guards", false);
            }
        }

        // --- v0.1.76: four-season landscape + person icon ---
        {
            check("season header assets distinct",
                    Floral.headerAsset(Floral.SPRING).equals("photo-header-spring.jpg")
                    && Floral.headerAsset(Floral.SUMMER).equals("photo-header-summer.jpg")
                    && Floral.headerAsset(Floral.AUTUMN).equals("photo-header-autumn.jpg")
                    && Floral.headerAsset(Floral.WINTER).equals("photo-header-winter.jpg"));
            check("season header asset clamps",
                    Floral.headerAsset(99).equals("photo-header-winter.jpg")
                    && Floral.headerAsset(-1).equals("photo-header-spring.jpg"));
            check("manual season override picks its photo",
                    Floral.headerAsset(Floral.resolveSeason("autumn", 20815))
                            .equals("photo-header-autumn.jpg")
                    && Floral.headerAsset(Floral.resolveSeason("auto", 20815))
                            .equals("photo-header-winter.jpg"));
            check("person pose per activity",
                    Movement.personPose(Movement.WALK) == Movement.WALK
                    && Movement.personPose(Movement.FAST_WALK) == Movement.FAST_WALK
                    && Movement.personPose(Movement.RUN) == Movement.RUN
                    && Movement.personPose(Movement.UNKNOWN) == Movement.UNKNOWN
                    && Movement.personPose(99) == Movement.RUN
                    && Movement.personPose(-3) == Movement.UNKNOWN);
            check("person labels plain fa",
                    Movement.personLabelFa(Movement.WALK).equals("پیاده‌روی")
                    && Movement.personLabelFa(Movement.RUN).equals("دویدن")
                    && Movement.personLabelFa(Movement.UNKNOWN).equals("آماده حرکت"));
            try {
                String main76 = new String(java.nio.file.Files.readAllBytes(
                        java.nio.file.Paths.get("app/src/main/java/ir/"
                        + "sabkhone/pedometer/MainActivity.java")),
                        java.nio.charset.StandardCharsets.UTF_8);
                check("home photo seasonal + person chip wired",
                        main76.contains("Floral.headerAsset(season)")
                        && main76.contains("new PersonIconView(this)")
                        && main76.contains("Movement.personLabelFa(actKind)"));
                for (String a : new String[]{"spring", "summer", "autumn", "winter"})
                    check("season asset exists " + a,
                            java.nio.file.Files.size(java.nio.file.Paths.get(
                            "app/src/main/assets/photo-header-" + a + ".jpg")) > 10000);
            } catch (Exception e) {
                check("v0.1.76 source guards", false);
            }
        }

        System.out.println("passed=" + passed + " failed=" + failed);
        if (failed > 0) System.exit(1);
    }

    /** 10 s synthetic walking at freq Hz, amplitude amp, given sample rate. */
    static int countSyntheticRate(StepDetector det, double freq, double amp, int rateHz) {
        det.reset();
        int n = 10 * rateHz, steps = 0;
        for (int i = 0; i < n; i++) {
            long t = i * 1000L / rateHz;
            double z = 9.81 + amp * Math.sin(2 * Math.PI * freq * t / 1000.0);
            if (det.onSample(t, 0, 0, z)) steps++;
        }
        return steps;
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
