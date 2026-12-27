package ir.sabkhone.pedometer;

import java.text.DecimalFormat;

/** Persian digit formatting. */
public final class Fa {
    private Fa() {}
    private static final String DIGITS = "۰۱۲۳۴۵۶۷۸۹";

    public static String num(long n) {
        String s = new DecimalFormat("#,###").format(n);
        return digits(s);
    }

    public static String num(double v, int decimals) {
        StringBuilder pat = new StringBuilder("#,##0");
        if (decimals > 0) { pat.append('.'); for (int i = 0; i < decimals; i++) pat.append('0'); }
        return digits(new DecimalFormat(pat.toString()).format(v));
    }

    public static String digits(String s) {
        StringBuilder sb = new StringBuilder();
        for (char c : s.toCharArray()) {
            if (c >= '0' && c <= '9') sb.append(DIGITS.charAt(c - '0'));
            else if (c == ',') sb.append('٬');
            else if (c == '.') sb.append('٫');
            else sb.append(c);
        }
        return sb.toString();
    }

    /** Parse a number typed with Persian or Latin digits. */
    public static double parse(String s, double def) {
        if (s == null) return def;
        StringBuilder sb = new StringBuilder();
        for (char c : s.trim().toCharArray()) {
            int fa = DIGITS.indexOf(c);
            if (fa >= 0) sb.append(fa);
            else if (c == '٫' || c == '.') sb.append('.');
            else if (c >= '0' && c <= '9') sb.append(c);
        }
        try { return Double.parseDouble(sb.toString()); } catch (Exception e) { return def; }
    }
}
