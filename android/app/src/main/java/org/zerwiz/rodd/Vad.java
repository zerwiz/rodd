package org.zerwiz.rodd;

/**
 * Voice activity, by energy against the room's own hum: the cheap gate in front of everything, so the wake-word
 * recogniser works only when somebody speaks (plan 433, battery). No Android.
 */
final class Vad {

    enum Edge { QUIET, START, SPEECH, END }

    static final int FRAME = 320;                 // 20 ms at 16 kHz
    private static final int START_FRAMES = 3;    // 60 ms above the gate
    private static final int END_FRAMES = 40;     // 800 ms of quiet
    private static final int MAX_FRAMES = 15 * 50;

    private double floor = 250;
    private int loud, quiet, frames;
    private boolean speaking;
    private double peak;

    Edge feed(short[] f, int n) {
        double sum = 0;
        for (int i = 0; i < n; i++) sum += (double) f[i] * f[i];
        double rms = Math.sqrt(sum / Math.max(1, n));
        boolean above = rms > Math.max(500, floor * 3);
        if (!speaking) {
            floor = floor * 0.95 + Math.min(rms, 3000) * 0.05;
            loud = above ? loud + 1 : 0;
            if (loud >= START_FRAMES) {
                speaking = true;
                quiet = 0;
                frames = 0;
                peak = rms;
                return Edge.START;
            }
            return Edge.QUIET;
        }
        frames++;
        peak = Math.max(peak, rms);
        quiet = above ? 0 : quiet + 1;
        if (quiet >= END_FRAMES || frames >= MAX_FRAMES) {
            speaking = false;
            loud = 0;
            return Edge.END;
        }
        return Edge.SPEECH;
    }

    /** How loud the last utterance was: the device that heard "Hey Vár" best answers. */
    int loudness() {
        return (int) peak;
    }
}
