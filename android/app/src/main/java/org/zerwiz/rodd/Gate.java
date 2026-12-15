package org.zerwiz.rodd;

import java.util.ArrayList;
import java.util.List;

/**
 * Point first, act only at his word (plan 433, S2): actions wait here until "do it"; a risky one then waits for
 * a spoken yes; "stop" empties it at once. One yes covers one errand. No Android.
 */
final class Gate {

    private List<Marks.Action> pending = new ArrayList<>();
    private boolean awaitingYes;
    private long heldAt;

    static final long TTL_MS = 60_000;

    synchronized void hold(List<Marks.Action> actions, long now) {
        pending = new ArrayList<>(actions);
        awaitingYes = false;
        heldAt = now;
    }

    synchronized void clear() {
        pending = new ArrayList<>();
        awaitingYes = false;
    }

    synchronized boolean waiting(long now) {
        return !pending.isEmpty() && now - heldAt < TTL_MS;
    }

    synchronized List<Marks.Action> held() {
        return new ArrayList<>(pending);
    }

    synchronized boolean awaitingYes() {
        return awaitingYes;
    }

    /**
     * He said "do it" or "yes".
     *
     * @param risk the worst risk the phone itself sees in the held actions ("" for none)
     * @return the actions to run now, or an empty list when nothing runs (nothing held, or a yes is now asked)
     */
    synchronized List<Marks.Action> word(Voice.Command c, String risk, long now) {
        if (!waiting(now) || (c != Voice.Command.DO_IT && c != Voice.Command.YES)) return new ArrayList<>();
        if (c == Voice.Command.YES && !awaitingYes) return new ArrayList<>();
        if (!risk.isEmpty() && !awaitingYes) {
            awaitingYes = true;
            heldAt = now;
            return new ArrayList<>();
        }
        List<Marks.Action> run = pending;
        clear();
        return run;
    }
}
