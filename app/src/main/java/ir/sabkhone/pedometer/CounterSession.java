package ir.sabkhone.pedometer;

/** Pure step-counting session logic (no Android deps, unit-testable).
 *
 *  Three sources report the same physical steps on step-sensor phones,
 *  and on the owner's Jupiter each one fails differently (2026-12-28):
 *  the TYPE_STEP_COUNTER raw value freezes while backgrounded (248,
 *  then 328, across walks), TYPE_STEP_DETECTOR events arrive sparse
 *  (8 events, then 2 of 20 steps), and the accelerometer is the only
 *  source that always sees the walking. So all three run in parallel
 *  (v0.1.42) and reconciliation is cumulative max-logic: each source
 *  keeps its own running total for the session, credited steps are
 *  the maximum of the three totals, and an event only credits the
 *  increase of that maximum. Whichever source reports a step first
 *  credits it; the others reporting the same step later raise their
 *  own total without raising the maximum — never double-counted,
 *  whichever order they arrive in.
 *
 *  A source that falls far behind (batch raw jump, sparse detector)
 *  is re-anchored to the credited total when it has been silent long
 *  enough that its missing events are clearly never coming, so its
 *  next real step credits instead of first paying off a stale lag.
 *
 *  The raw baseline + day are persisted (in Db, atomically with the
 *  step count) while counting, so if the process is killed a later
 *  restart recovers steps the hardware counted while we were dead.
 *  Manual pause, battery-saver pause and reset-while-stopped
 *  invalidate the persisted baseline, so steps taken while counting
 *  was off never resurrect. Idle auto-stop is a soft pause: baseline
 *  and witness totals stay alive and steps walked during it count. */
public final class CounterSession {
    /** Accelerometer peaks needed before the accel source starts
     *  crediting (confirmation against shake false positives); once
     *  open, every confirmed peak credits immediately, including the
     *  confirmation peaks themselves. Hardware detector events and
     *  raw deltas need no confirmation. */
    public static final int ACCEL_WITNESS_THRESHOLD = 3;

    /** A lagging source silent longer than this is re-anchored to the
     *  credited total: its events for already-credited steps are not
     *  coming (batched/sparse OEM delivery), and without re-anchoring
     *  its next real steps would be swallowed paying off the lag. */
    public static final long REANCHOR_SILENCE_MS = 3000;

    private float baseline = -1;   // last hardware counter value seen
    private long day = -1;         // epoch day the baseline belongs to
    private boolean counting = false;
    private boolean recovered = false; // baseline came from persistence

    // Cumulative per-source totals this session + credited maximum.
    private long rawTotal = 0;
    private long detectorBase = 0;     // anchor offset (see gap rule)
    private long detectorCount = 0;    // events seen this session
    private long accelBase = 0;
    private long accelPeaks = 0;       // confirmed peaks seen
    private boolean accelGateOpen = false;
    private long creditedTotal = 0;
    private long lastRawMs = 0;
    private long lastDetectorMs = 0;
    private long lastAccelMs = 0;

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
        clearSources();
    }

    private void clearSources() {
        rawTotal = 0;
        detectorBase = 0;
        detectorCount = 0;
        accelBase = 0;
        accelPeaks = 0;
        accelGateOpen = false;
        creditedTotal = 0;
        lastRawMs = 0;
        lastDetectorMs = 0;
        lastAccelMs = 0;
    }

    /** Idle auto-stop soft pause: session, baseline and source totals
     *  stay alive so steps walked during it count on resume. */
    public void idlePause() { /* deliberately keeps counting state */ }

    /** Stop counting on purpose (manual/battery-saver pause):
     *  baseline invalidated so a later start re-baselines. */
    public void pause() {
        counting = false;
        baseline = -1;
        recovered = false;
        clearSources(); // paused steps never credit, any source
    }

    /** Reset today's steps to zero: baseline stays valid and the next
     *  steps add from zero. Source totals re-anchor at zero, but raw
     *  keeps the reconciliation debt (credited beyond raw) as a
     *  negative total, so a later raw jump covering pre-reset steps
     *  cannot re-add them after zero. */
    public void reset(long today) {
        day = today;
        long debt = Math.max(0, creditedTotal - rawTotal);
        rawTotal = -debt;
        detectorBase = 0;
        detectorCount = 0;
        accelBase = 0;
        accelPeaks = 0;
        // accel gate stays as it was: walking continues after reset
        creditedTotal = 0;
    }

    public boolean isCounting() { return counting; }
    public boolean wasRecovered() { return recovered; }
    public float baseline() { return baseline; }
    public long day() { return day; }
    /** Credited steps the raw counter has not caught up with yet. */
    public long fallbackCredited() {
        return Math.max(0, creditedTotal - rawTotal);
    }
    public boolean fallbackActive() { return fallbackCredited() > 0; }
    /** Accel peaks still waiting for confirmation (gate closed). */
    public long witnessPending() {
        return accelGateOpen ? 0 : accelPeaks;
    }
    public long rawTotal() { return rawTotal; }
    public long detectorTotal() { return detectorBase + detectorCount; }
    public long accelTotal() { return accelEffective(); }
    public long creditedTotal() { return creditedTotal; }

    private long accelEffective() {
        return accelBase + (accelGateOpen ? accelPeaks : 0);
    }

    /** Gap rule: a witness source lagging the credited total by more
     *  than this has clearly missed past events (sparse detector,
     *  recovery delta before it registered); anchor it at the
     *  credited total so its next real step credits instead of
     *  paying off a historical lag. Small lags are just ordering. */
    public static final long GAP_REANCHOR = 5;

    /** Re-anchor sources that lag the credited total and have been
     *  silent past the window (their missing events are not coming).
     *  The source reporting right now is exempt — it is not silent. */
    private void reanchorStale(long nowMs, int reporting) {
        if (nowMs <= 0) return;
        if (reporting != 0 && rawTotal < creditedTotal
                && lastRawMs > 0 && nowMs - lastRawMs > REANCHOR_SILENCE_MS)
            rawTotal = creditedTotal;
        if (detectorTotal() < creditedTotal
                && lastDetectorMs > 0
                && nowMs - lastDetectorMs > REANCHOR_SILENCE_MS)
            detectorBase = creditedTotal - detectorCount;
        if (accelEffective() < creditedTotal
                && lastAccelMs > 0
                && nowMs - lastAccelMs > REANCHOR_SILENCE_MS)
            accelBase = creditedTotal - (accelGateOpen ? accelPeaks : 0);
    }

    /** Credit = increase of the maximum source total. */
    private long settle() {
        long max = Math.max(rawTotal,
                Math.max(detectorTotal(), accelEffective()));
        if (max <= creditedTotal) return 0;
        long credit = max - creditedTotal;
        creditedTotal = max;
        return credit;
    }

    public long onWitnessStep() { return onWitnessStep(true, 0); }

    /** One witness step: hardware step-detector event (credits 1:1
     *  at once) or confirmed accelerometer peak (credits at once once
     *  the confirmation gate is open). Never credits while paused. */
    public long onWitnessStep(boolean hardwareDetector, long nowMs) {
        if (!counting) return 0;
        if (hardwareDetector) {
            reanchorStale(nowMs, 1);
            if (detectorTotal() < creditedTotal - GAP_REANCHOR)
                detectorBase = creditedTotal - detectorCount;
            detectorCount++;
            if (nowMs > 0) lastDetectorMs = nowMs;
        } else {
            // v0.1.59: the confirmation gate re-closes after a long
            // silence, so a later shake bout must re-confirm with
            // rhythmic peaks instead of crediting from the first one
            if (accelGateOpen && nowMs > 0 && lastAccelMs > 0
                    && nowMs - lastAccelMs > 8000) {
                accelGateOpen = false;
                accelPeaks = 0;
                accelBase = creditedTotal;
            }
            reanchorStale(nowMs, 2);
            if (accelEffective() < creditedTotal - GAP_REANCHOR)
                accelBase = creditedTotal - (accelGateOpen ? accelPeaks : 0);
            accelPeaks++;
            if (accelPeaks >= ACCEL_WITNESS_THRESHOLD)
                accelGateOpen = true;
            if (nowMs > 0) lastAccelMs = nowMs;
        }
        return settle();
    }

    /** Feed one hardware counter reading; returns steps to add to
     *  today. Day change while continuously counting attributes the
     *  delta since the last reading to the new day (minus any debt
     *  owed from yesterday's fallback credit). A lower value means
     *  the phone rebooted: re-baseline and re-anchor all sources at
     *  the credited total so nothing re-credits. */
    public long onValue(long today, float value) {
        return onValue(today, value, 0);
    }

    public long onValue(long today, float value, long nowMs) {
        if (!counting) return 0;
        if (today != day) {
            long delta = (baseline >= 0 && value > baseline)
                    ? Math.round(value - baseline) : 0;
            long debt = fallbackCredited();
            day = today;
            baseline = value;
            recovered = false;
            // new day: witness totals belonged to yesterday; raw delta
            // first pays yesterday's debt, only the excess is today's
            rawTotal = delta - debt;
            detectorBase = 0;
            detectorCount = 0;
            accelBase = 0;
            accelPeaks = 0;
            creditedTotal = 0;
            if (nowMs > 0) lastRawMs = nowMs;
            return settle();
        }
        if (baseline < 0) {
            baseline = value;
            if (nowMs > 0) lastRawMs = nowMs;
            return 0;
        }
        if (value < baseline) { // reboot: counter restarted from zero
            baseline = value;
            rawTotal = creditedTotal;
            detectorBase = creditedTotal - detectorCount;
            accelBase = creditedTotal - (accelGateOpen ? accelPeaks : 0);
            if (nowMs > 0) lastRawMs = nowMs;
            return 0;
        }
        if (value == baseline) return 0; // frozen/stale, keep state
        long delta = Math.round(value - baseline);
        baseline = value;
        recovered = false;
        reanchorStale(nowMs, 0);
        rawTotal += delta;
        if (nowMs > 0) lastRawMs = nowMs;
        if (delta > ACCEL_WITNESS_THRESHOLD) {
            // batch jump: detector/accel events for those past steps
            // are never coming; re-anchor them so their next real
            // step credits instead of paying off the lag
            long target = Math.max(rawTotal, creditedTotal);
            if (detectorTotal() < target)
                detectorBase = target - detectorCount;
            if (accelEffective() < target)
                accelBase = target - (accelGateOpen ? accelPeaks : 0);
        }
        return settle();
    }
}
