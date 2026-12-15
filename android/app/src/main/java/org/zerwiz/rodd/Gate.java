package org.zerwiz.rodd;

/**
 * Point first, act only at his word (plan 433, S2): a question is only answered; "do it" starts the errand for it,
 * one step at a time; a risky step waits for his yes, and one yes covers one step. "Stop" empties it at once.
 * No Android.
 */
final class Gate {

    enum Go { NOTHING, START, APPROVED }

    static final long TTL_MS = 60_000;

    private String goal = "";
    private Marks.Action pending;
    private boolean approved;
    private long heldAt;

    /** A question he asked: "do it" within a minute means do this. */
    synchronized void asked(String question, long now) {
        goal = question;
        pending = null;
        approved = false;
        heldAt = now;
    }

    /** A risky step, held for his yes. */
    synchronized void hold(Marks.Action step, long now) {
        pending = step;
        heldAt = now;
    }

    synchronized void clear() {
        goal = "";
        pending = null;
        approved = false;
    }

    synchronized String goal() {
        return goal;
    }

    synchronized boolean approved() {
        return approved;
    }

    /** His yes is spent on the one step it was asked for: true once, then the next risky step asks again. */
    synchronized boolean spend() {
        boolean yes = approved;
        approved = false;
        return yes;
    }

    /** The held step, once. */
    synchronized Marks.Action take() {
        Marks.Action step = pending;
        pending = null;
        return step;
    }

    /** He said "do it" or "yes" in his own voice. */
    synchronized Go word(Voice.Command c, long now) {
        if (goal.isEmpty() || now - heldAt >= TTL_MS) return Go.NOTHING;
        if (c != Voice.Command.DO_IT && c != Voice.Command.YES) return Go.NOTHING;
        if (pending != null) {
            approved = true;
            return Go.APPROVED;
        }
        return c == Voice.Command.DO_IT ? Go.START : Go.NOTHING;
    }
}
