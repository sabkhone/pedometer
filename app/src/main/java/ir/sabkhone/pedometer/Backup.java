package ir.sabkhone.pedometer;

import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Backup export/import as JSON. Pure logic, round-trip tested.
 *  Format: {"app":"pedometer","version":1,"profile":{...},"days":{"<epochDay>":steps,...}} */
public final class Backup {
    private Backup() {}

    public static final class Data {
        public Profile profile;
        public Map<Long, Long> days = new TreeMap<>();
    }

    public static String exportJson(Profile p, Map<Long, Long> days) {
        StringBuilder sb = new StringBuilder();
        sb.append("{\"app\":\"pedometer\",\"version\":1,\"profile\":{");
        sb.append("\"male\":").append(p.male);
        sb.append(",\"heightCm\":").append(p.heightCm);
        sb.append(",\"weightKg\":").append(p.weightKg);
        sb.append(",\"age\":").append(p.age);
        sb.append(",\"targetWeightKg\":").append(p.targetWeightKg);
        sb.append("},\"days\":{");
        boolean first = true;
        for (Map.Entry<Long, Long> e : new TreeMap<>(days).entrySet()) {
            if (!first) sb.append(',');
            first = false;
            sb.append('"').append(e.getKey()).append("\":").append(e.getValue());
        }
        sb.append("}}");
        return sb.toString();
    }

    public static Data importJson(String json) {
        if (json == null || !json.contains("\"pedometer\""))
            throw new IllegalArgumentException("فایل پشتیبان معتبر نیست");
        Data d = new Data();
        boolean male = json.contains("\"male\":true");
        double h = num(json, "heightCm", 175), w = num(json, "weightKg", 75);
        int age = (int) num(json, "age", 35);
        d.profile = new Profile(male, h, w, age);
        d.profile.targetWeightKg = num(json, "targetWeightKg", 0);
        int daysAt = json.indexOf("\"days\"");
        if (daysAt >= 0) {
            Matcher m = Pattern.compile("\"(-?\\d+)\"\\s*:\\s*(\\d+)")
                    .matcher(json.substring(daysAt));
            while (m.find()) d.days.put(Long.parseLong(m.group(1)), Long.parseLong(m.group(2)));
        }
        return d;
    }

    private static double num(String json, String key, double def) {
        Matcher m = Pattern.compile("\"" + key + "\"\\s*:\\s*([0-9.]+)").matcher(json);
        return m.find() ? Double.parseDouble(m.group(1)) : def;
    }
}
