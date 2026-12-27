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
    private float baseline = -1;   // last hardware counter value seen
    private long day = -1;         // epoch day the baseline belongs to
    private boolean counting = false;
    private boolean recovered = false; // baseline came from persistence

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
    }

    /** Reset today's steps to zero: delta counting means the baseline
     *  stays valid and the next steps add from zero. */
    public void reset(long today) {
        day = today;
    }

    public boolean isCounting() { return counting; }
    public boolean wasRecovered() { return recovered; }
    public float baseline() { return baseline; }
    public long day() { return day; }

    /** Feed one hardware counter reading; returns steps to add to today.
     *  Day change while continuously counting attributes the delta since
     *  the last reading to the new day; a recovered baseline from a
     *  previous day is discarded (begin() already guards that, this is
     *  belt-and-braces). A lower value means the phone rebooted: the
     *  counter restarted from zero, so just re-baseline. */
    public long onValue(long today, float value) {
        if (!counting) return 0;
        if (today != day) {
            long delta = (baseline >= 0 && value > baseline)
                    ? Math.round(value - baseline) : 0;
            day = today;
            baseline = value;
            recovered = false;
            return delta;
        }
        if (baseline < 0) { baseline = value; return 0; }
        if (value <= baseline) { baseline = value; return 0; }
        long delta = Math.round(value - baseline);
        baseline = value;
        recovered = false;
        return delta;
    }
}
