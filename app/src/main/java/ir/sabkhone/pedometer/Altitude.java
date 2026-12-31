package ir.sabkhone.pedometer;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Altitude above sea level from the phone's location fixes (v0.1.74).
 *  Pure logic, unit-tested. Rules the owner approved (mockup A+C):
 *  shown only with location permission AND a real altitude reading —
 *  never a guessed/fake number, hidden otherwise. GPS altitude is
 *  noisy, so readings are median+EMA smoothed, poor vertical accuracy
 *  and one-off jumps/outliers are rejected, and total ascent uses a
 *  hysteresis threshold so standing still does not climb mountains.
 *  The exact altitude never goes into diagnostics/bug reports — only
 *  whether altitude is available at all. */
public final class Altitude {
    private Altitude() {}

    public static final String PREF_ENABLED = "altitude_enabled";
    /** Plausible Earth range; outside = sensor garbage. */
    public static final double MIN_M = -500, MAX_M = 9000;
    /** Vertical accuracy worse than this (when the phone reports it)
     *  is too rough to show or store. */
    public static final double MAX_VERTICAL_ACCURACY_M = 50;
    /** One reading this far from the smoothed value is an outlier
     *  unless several consistent readings confirm a real level change
     *  (e.g. GPS finally locked after a tunnel/elevator). */
    public static final double JUMP_M = 60;
    public static final int JUMP_CONFIRM = 3;
    /** Ascent hysteresis: rises smaller than this are noise. */
    public static final double ASCENT_THRESHOLD_M = 3;
    /** A reading older than this is stale and must not be shown. */
    public static final long FRESH_MS = 5 * 60_000L;

    public static boolean plausible(double altM) {
        return !Double.isNaN(altM) && !Double.isInfinite(altM)
                && altM >= MIN_M && altM <= MAX_M;
    }

    /** Accept one raw reading? verticalAccuracyM NaN = phone does not
     *  report it (pre-Android-8 or provider without it) — accepted,
     *  smoothing still guards the value. */
    public static boolean acceptable(double altM, double verticalAccuracyM) {
        if (!plausible(altM)) return false;
        return Double.isNaN(verticalAccuracyM)
                || (verticalAccuracyM > 0
                        && verticalAccuracyM <= MAX_VERTICAL_ACCURACY_M);
    }

    /** Show the pill/widget stat only when every gate is open and the
     *  reading is fresh. Any doubt = hide, never invent a number. */
    public static boolean shouldShow(boolean enabled, boolean permission,
            double altM, long altAtMs, long nowMs) {
        return enabled && permission && plausible(altM)
                && altAtMs > 0 && nowMs - altAtMs >= 0
                && nowMs - altAtMs <= FRESH_MS;
    }

    /** «⛰ ۱٬۲۳۴ متر از سطح دریا» (mockup A/C wording). */
    public static String pillFa(double altM) {
        return "⛰ " + Fa.num(Math.round(altM)) + " متر از سطح دریا";
    }

    /** Short widget form for the bottom stats row. */
    public static String widgetFa(double altM) {
        return "⛰ " + Fa.num(Math.round(altM)) + " متر";
    }

    /** Stateful smoother: median of the last few accepted readings,
     *  then EMA. Outlier jumps are held back until JUMP_CONFIRM
     *  consistent readings prove the new level is real. */
    public static final class Filter {
        private final List<Double> window = new ArrayList<>();
        private double smoothed = Double.NaN;
        private double pendingLevel = Double.NaN;
        private int pendingCount = 0;
        public long accepted, rejected;

        public boolean hasValue() { return plausible(smoothed); }
        public double value() { return smoothed; }

        /** Feed one raw reading; returns the smoothed altitude to
         *  show/store, or NaN when this reading was rejected (keep
         *  showing the previous smoothed value if any). */
        public double offer(double altM, double verticalAccuracyM) {
            if (!acceptable(altM, verticalAccuracyM)) {
                rejected++;
                return Double.NaN;
            }
            if (hasValue() && Math.abs(altM - smoothed) > JUMP_M) {
                if (plausible(pendingLevel)
                        && Math.abs(altM - pendingLevel) <= 15) {
                    pendingCount++;
                    pendingLevel = (pendingLevel + altM) / 2;
                } else {
                    pendingLevel = altM;
                    pendingCount = 1;
                }
                if (pendingCount < JUMP_CONFIRM) {
                    rejected++;
                    return Double.NaN;
                }
                // confirmed new level: reset smoothing around it
                window.clear();
                smoothed = Double.NaN;
                pendingLevel = Double.NaN;
                pendingCount = 0;
            } else {
                pendingLevel = Double.NaN;
                pendingCount = 0;
            }
            window.add(altM);
            if (window.size() > 5) window.remove(0);
            double med = median(window);
            smoothed = Double.isNaN(smoothed) ? med
                    : smoothed + 0.35 * (med - smoothed);
            accepted++;
            return smoothed;
        }

        private static double median(List<Double> in) {
            List<Double> s = new ArrayList<>(in);
            Collections.sort(s);
            int n = s.size();
            return n % 2 == 1 ? s.get(n / 2)
                    : (s.get(n / 2 - 1) + s.get(n / 2)) / 2;
        }
    }

    /** Route altitude summary: start/end/min/max + total ascent with
     *  hysteresis, built from smoothed readings only. */
    public static final class Summary {
        public double start = Double.NaN, end = Double.NaN;
        public double min = Double.NaN, max = Double.NaN;
        public double ascentM = 0;
        public int count = 0;
        private double anchor = Double.NaN;

        public boolean hasData() { return count > 0 && plausible(start); }

        public void add(double smoothedAltM) {
            if (!plausible(smoothedAltM)) return;
            if (count == 0) {
                start = min = max = anchor = smoothedAltM;
            } else {
                min = Math.min(min, smoothedAltM);
                max = Math.max(max, smoothedAltM);
                if (smoothedAltM - anchor >= ASCENT_THRESHOLD_M) {
                    ascentM += smoothedAltM - anchor;
                    anchor = smoothedAltM;
                } else if (anchor - smoothedAltM >= ASCENT_THRESHOLD_M) {
                    anchor = smoothedAltM; // real descent: re-anchor
                }
            }
            end = smoothedAltM;
            count++;
        }

        /** Plain-Persian one/two-line summary for a route card, or ""
         *  when the route has no altitude data (old routes, no GPS
         *  altitude) — the line is simply omitted, never faked. */
        public String lineFa() {
            if (!hasData()) return "";
            return "⛰ ارتفاع: شروع " + Fa.num(Math.round(start))
                    + "، پایان " + Fa.num(Math.round(end))
                    + "، کمترین " + Fa.num(Math.round(min))
                    + "، بیشترین " + Fa.num(Math.round(max)) + " متر"
                    + "\n🧗 مجموع صعود: حدود "
                    + Fa.num(Math.round(ascentM)) + " متر";
        }
    }

    /** Summary from stored smoothed altitudes (route points). */
    public static Summary summarize(List<Double> smoothedAltitudes) {
        Summary s = new Summary();
        if (smoothedAltitudes != null)
            for (Double a : smoothedAltitudes)
                if (a != null) s.add(a);
        return s;
    }

    /** Period aggregate (day/week/month) over route summaries:
     *  highest altitude reached + total ascent. */
    public static final class Period {
        public double maxM = Double.NaN, ascentM = 0;
        public int routes = 0;
        public boolean hasData() { return routes > 0 && plausible(maxM); }
        public String lineFa(String periodFa) {
            if (!hasData()) return "";
            return "⛰ ارتفاع " + periodFa + ": بیشترین "
                    + Fa.num(Math.round(maxM)) + " متر از سطح دریا"
                    + " • مجموع صعود: حدود "
                    + Fa.num(Math.round(ascentM)) + " متر";
        }
    }

    public static Period periodOf(List<Summary> summaries) {
        Period p = new Period();
        if (summaries != null) for (Summary s : summaries) {
            if (s == null || !s.hasData()) continue;
            p.maxM = Double.isNaN(p.maxM) ? s.max : Math.max(p.maxM, s.max);
            p.ascentM += Math.max(0, s.ascentM);
            p.routes++;
        }
        return p;
    }

    /** Diagnostics/bug-report line: availability ONLY, never the
     *  exact altitude (it reveals roughly where the user lives). */
    public static String diagnosticsFa(boolean enabled, boolean permission,
            boolean available) {
        return "ارتفاع از سطح دریا: "
                + (!enabled ? "خاموش است"
                        : !permission ? "اجازه موقعیت نیست"
                        : available ? "داده‌اش می‌رسد"
                        : "فعلاً داده‌ای از گوشی نمی‌رسد");
    }
}
