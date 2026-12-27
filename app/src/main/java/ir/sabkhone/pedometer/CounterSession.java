package ir.sabkhone.pedometer;

/** Pure TYPE_STEP_COUNTER session logic (no Android deps, unit-testable).
 *
 *  The hardware counter reports total steps since reboot; we count deltas
 *  from a baseline. The baseline + day are persisted (in Db, atomically
 *  with the step count) while counting, so if the process is killed —
 *  OEM battery manager, widget crash in older versions, swipe from
 *  recents — a later restart can recover the steps the hardware counted
 *  while we were dead instead of re-baselining and losing them.
 *
 *  Recovery is only allowed when the previous session was counting and
 *  was not stopped on purpose: manual pause, battery-saver pause and
 *  reset-while-stopped invalidate the persisted baseline, so steps
 *  taken while the user had counting off never resurrect. The idle
 *  auto-stop (v0.1.23) is a soft pause: the baseline stays valid and
 *  steps walked during it are counted when movement resumes. */
public final class CounterSession {
    /** Accelerometer-witness steps needed before crediting (v0.1.41):
     *  a small confirmation against shake false positives. Hardware
     *  step-detector events need no confirmation — each one is a real
     *  step and credits immediately (the old 10-step threshold
     *  swallowed 8 detector events on the owner's Jupiter while today
     *  stayed at 51, raw frozen at 328). */
    public static final int ACCEL_WITNESS_THRESHOLD = 3;

    /** A raw-counter step credited just before its detector event
     *  arrives must not be credited again by that event; match them
     *  only within this window (batch raw jumps are not matched —
     *  detector events for past steps never arrive). */
    public static final long RAW_MATCH_WINDOW_MS = 2000;

    private float baseline = -1;   // last hardware counter value seen
    private long day = -1;         // epoch day the baseline belongs to
    private boolean counting = false;
    private boolean recovered = false; // baseline came from persistence
    // Frozen-counter fallback (v0.1.35): on the owner's Jupiter the
    // TYPE_STEP_COUNTER value stayed at 248 across walks while the
    // phone was backgrounded (diagnostics 2026-12-28 01:22/01:36/
    // 01:37, today stuck at 31) — the HAL froze/staled instead of
    // incrementing. A witness (TYPE_STEP_DETECTOR, else accelerometer
    // detector) counts steps meanwhile; once enough witness steps
    // arrive with no raw movement, they are credited. When the raw
    // value later jumps, max-logic reconciles: raw delta first pays
    // back fallback-credited steps, only the excess is new — so a
    // step is never counted twice, whichever source reports it.
    private long witnessPending = 0;   // accel witness steps not yet credited
    private long fallbackCredited = 0; // credited, not yet matched by raw
    private boolean fallbackActive = false;
    private long matchableRawAhead = 0; // raw steps awaiting detector match
    private long lastRawCreditMs = 0;

    /** Begin counting. If recover is true and a persisted baseline from
     *  the same day exists, the first reading's delta includes steps
     *  taken while the process was dead. Otherwise the first reading
     *  only re-baselines (steps before this start are not counted). */
    public void begin(long today, float persistedBaseline, long persistedDay,
                      boolean recover) {
        day = today;
        counting = true;
        recovered = recover && persistedBaseline >= 0 && persistedDay == today;
        baseline = recovered ? persistedBaseline : -1;
        clearWitness();
    }

    private void clearWitness() {
        witnessPending = 0;
        fallbackCredited = 0;
        fallbackActive = false;
        matchableRawAhead = 0;
        lastRawCreditMs = 0;
    }

    /** Idle auto-stop soft pause: session and baseline stay alive so
     *  the next hardware reading's delta (steps walked meanwhile) is
     *  counted on auto-resume, exactly once. */
    public void idlePause() { /* deliberately keeps counting state */ }

    /** Stop counting on purpose (manual/battery-saver pause):
     *  baseline invalidated so a later start re-baselines. */
    public void pause() {
        counting = false;
        baseline = -1;
        recovered = false;
        clearWitness(); // paused steps never credit, witness included
    }

    /** Reset today's steps to zero: delta counting means the baseline
     *  stays valid and the next steps add from zero. Uncredited witness
     *  steps are pre-reset and dropped; fallback-credited steps stay
     *  owed against a later raw jump so they cannot re-add after zero. */
    public void reset(long today) {
        day = today;
        witnessPending = 0;
        matchableRawAhead = 0;
    }

    public boolean isCounting() { return counting; }
    public boolean wasRecovered() { return recovered; }
    public float baseline() { return baseline; }
    public long day() { return day; }
    public boolean fallbackActive() { return fallbackActive; }
    public long witnessPending() { return witnessPending; }
    public long fallbackCredited() { return fallbackCredited; }

    /** One hardware step-detector event: credits immediately (v0.1.41).
     *  Kept for callers/tests that do not track event time. */
    public long onWitnessStep() { return onWitnessStep(true, 0); }

    /** One witness step while the hardware counter is the main source.
     *  Hardware step-detector events credit 1:1 at once — if the raw
     *  counter later jumps, reconcile() pays the debt back instead of
     *  double-counting; if the raw step landed just before its
     *  detector event, the event matches it and credits nothing.
     *  Accelerometer witness steps keep a small confirmation
     *  (ACCEL_WITNESS_THRESHOLD) against shake false positives, and a
     *  raw delta drains their pending count. Never credits paused. */
    public long onWitnessStep(boolean hardwareDetector, long nowMs) {
        if (!counting) return 0;
        if (matchableRawAhead > 0) {
            boolean inWindow = nowMs <= 0 || lastRawCreditMs <= 0
                    || nowMs - lastRawCreditMs <= RAW_MATCH_WINDOW_MS;
            if (inWindow) { matchableRawAhead--; return 0; }
            matchableRawAhead = 0; // stale: this is a new step
        }
        if (hardwareDetector) {
            fallbackActive = true;
            fallbackCredited++;
            return 1;
        }
        witnessPending++;
        if (!fallbackActive
                && witnessPending < ACCEL_WITNESS_THRESHOLD) return 0;
        fallbackActive = true;
        long credit = witnessPending;
        witnessPending = 0;
        fallbackCredited += credit;
        return credit;
    }

    /** Reconcile a raw delta against witness state: the delta first
     *  matches pending witness steps and pays back fallback-credited
     *  steps; only the excess is newly counted. A small excess may
     *  still be matched by detector events arriving right after it;
     *  a batch jump clears matching (past detector events are gone). */
    private long reconcile(long rawDelta, long nowMs) {
        if (rawDelta <= 0) return 0;
        witnessPending = Math.max(0, witnessPending - rawDelta);
        long credit = Math.max(0, rawDelta - fallbackCredited);
        fallbackCredited = Math.max(0, fallbackCredited - rawDelta);
        if (fallbackCredited == 0) fallbackActive = false;
        if (credit > 0 && rawDelta <= ACCEL_WITNESS_THRESHOLD) {
            matchableRawAhead = Math.min(ACCEL_WITNESS_THRESHOLD,
                    matchableRawAhead + credit);
            if (nowMs > 0) lastRawCreditMs = nowMs;
        } else if (rawDelta > ACCEL_WITNESS_THRESHOLD) {
            matchableRawAhead = 0;
        }
        return credit;
    }

    /** Feed one hardware counter reading; returns steps to add to today.
     *  Day change while continuously counting attributes the delta since
     *  the last reading to the new day; a recovered baseline from a
     *  previous day is discarded (begin() already guards that, this is
     *  belt-and-braces). A lower value means the phone rebooted: the
     *  counter restarted from zero, so just re-baseline. */
    public long onValue(long today, float value) {
        return onValue(today, value, 0);
    }

    public long onValue(long today, float value, long nowMs) {
        if (!counting) return 0;
        if (today != day) {
            long delta = (baseline >= 0 && value > baseline)
                    ? Math.round(value - baseline) : 0;
            day = today;
            baseline = value;
            recovered = false;
            long credit = reconcile(delta, nowMs);
            witnessPending = 0; // witness steps belonged to the old day
            matchableRawAhead = 0;
            return credit;
        }
        if (baseline < 0) { baseline = value; return 0; }
        if (value < baseline) { // reboot: counter restarted from zero
            baseline = value;
            clearWitness(); // old credited steps never reappear in raw
            return 0;
        }
        if (value == baseline) return 0; // frozen/stale reading, keep state
        long delta = Math.round(value - baseline);
        baseline = value;
        recovered = false;
        return reconcile(delta, nowMs);
    }
}
