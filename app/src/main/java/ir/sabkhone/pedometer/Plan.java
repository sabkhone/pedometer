package ir.sabkhone.pedometer;

/** Units, healthy-weight range and suggested walking plan. Pure logic.
 *  Internal storage is always kg/km; lb/mile are display/input only.
 *  Plan assumptions (stated in the UI): moderate cadence ~100 steps/min,
 *  ~7,700 kcal ≈ 1 kg body weight. Very approximate — food, metabolism,
 *  muscle, age and health conditions are not counted; not medical advice. */
public final class Plan {
    private Plan() {}

    public static final double LB_KG = 0.45359237;    // 1 lb in kg (exact)
    public static final double MILE_KM = 1.609344;    // 1 mile in km (exact)
    public static final double STEPS_PER_MIN = 100.0; // moderate cadence
    public static final double KCAL_PER_KG = 7700.0;

    public static double kgToLb(double kg) { return kg / LB_KG; }
    public static double lbToKg(double lb) { return lb * LB_KG; }
    public static double kmToMile(double km) { return km / MILE_KM; }
    public static double mileToKm(double mile) { return mile * MILE_KM; }

    /** Healthy weight range [minKg, maxKg] for a height (BMI 18.5–24.9). */
    public static double[] healthyRangeKg(double heightCm) {
        double m = heightCm / 100.0;
        return new double[]{18.5 * m * m, 24.9 * m * m};
    }

    /** Signed kg outside the healthy range: positive = excess above it,
     *  negative = deficit below it, 0 = inside. Approximate. */
    public static double excessKg(Profile p) {
        double[] r = healthyRangeKg(p.heightCm);
        if (p.weightKg > r[1]) return p.weightKg - r[1];
        if (p.weightKg < r[0]) return p.weightKg - r[0];
        return 0;
    }

    /** Kg the plan aims to lose: to the user's target if set and below
     *  current weight, else the excess above the healthy range. 0 when
     *  BMI is healthy/underweight — then no weight-loss plan is suggested. */
    public static double kgToLose(Profile p) {
        if (Features.bmi(p) < 25) return 0;
        if (p.targetWeightKg > 0 && p.targetWeightKg < p.weightKg)
            return p.weightKg - p.targetWeightKg;
        return Math.max(0, excessKg(p));
    }

    public static long remainingSteps(long stepsToday, int goal) {
        return Math.max(0, Features.clampGoal(goal) - stepsToday);
    }

    public static double minutesForSteps(long steps) { return steps / STEPS_PER_MIN; }
    public static long stepsForMinutes(double minutes) {
        return Math.round(minutes * STEPS_PER_MIN);
    }

    /** Recommended extra walking minutes/day, gradual and capped:
     *  based on the current active-day average when known. */
    public static int recommendedExtraMinutes(double avgDailySteps) {
        if (avgDailySteps >= 8000) return 60;
        if (avgDailySteps >= 5000) return 45;
        return 30;
    }

    /** Theoretical weeks to lose kgToLose walking extraMinutes more per
     *  day, at ~7,700 kcal/kg. 0 when there is nothing to lose. */
    public static double timelineWeeks(Profile p, int extraMinutes) {
        double kg = kgToLose(p);
        if (kg <= 0 || extraMinutes <= 0) return 0;
        double kcalPerDay = p.calories(stepsForMinutes(extraMinutes));
        if (kcalPerDay <= 0) return 0;
        return kg * KCAL_PER_KG / (kcalPerDay * 7);
    }
}
