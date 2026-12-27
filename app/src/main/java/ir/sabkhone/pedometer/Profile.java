package ir.sabkhone.pedometer;

/** User profile + stride/calorie estimation. Pure logic, unit-tested.
 *  Estimates, honestly: stride ≈ height × 0.415 (male) / 0.413 (female),
 *  a common anthropometric approximation. Walking energy ≈ 1.036 kcal per
 *  kg of body weight per km walked (standard walking-cost approximation).
 *  Real values vary with pace, terrain and the person. */
public final class Profile {
    public boolean male;
    public double heightCm;
    public double weightKg;
    public int age;
    /** Optional target weight in kg; 0 = no target. */
    public double targetWeightKg;

    public Profile(boolean male, double heightCm, double weightKg, int age) {
        this.male = male; this.heightCm = heightCm; this.weightKg = weightKg; this.age = age;
    }

    public static Profile defaults() { return new Profile(true, 175, 75, 35); }

    /** Save-button label: first save vs updating an already-saved profile
     *  (Pouria, 2026-12-27: after saving once it should say update). */
    public static String saveButtonLabelFa(boolean alreadySaved) {
        return alreadySaved ? "💾 به‌روزرسانی مشخصات" : "💾 ذخیره مشخصات";
    }

    public static String savedToastFa(boolean alreadySaved) {
        return alreadySaved ? "مشخصات به‌روز شد ✅" : "ذخیره شد ✅";
    }

    public boolean isValid() {
        return heightCm >= 80 && heightCm <= 250 && weightKg >= 20 && weightKg <= 300
                && age >= 5 && age <= 120
                && (targetWeightKg == 0 || (targetWeightKg >= 20 && targetWeightKg <= 300));
    }

    /** Stride length in meters. */
    public double strideMeters() {
        return (heightCm / 100.0) * (male ? 0.415 : 0.413);
    }

    public double distanceKm(long steps) {
        return steps * strideMeters() / 1000.0;
    }

    /** Estimated kcal burned walking the given steps. */
    public double calories(long steps) {
        return distanceKm(steps) * weightKg * 1.036;
    }

    public double caloriesPerStep() { return calories(1); }
}
