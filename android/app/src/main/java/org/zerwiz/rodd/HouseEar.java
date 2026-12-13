package org.zerwiz.rodd;

import android.annotation.SuppressLint;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The house voice as the fallback ear (plan 420 phase 3): whisper on Rödd's own host, through its /api/hear
 * door. Used when the phone has no recogniser, or its recogniser cannot serve the language or the moment.
 *
 * <p>It cannot stream word by word the way the phone's recogniser does, so it streams phrase by phrase: a
 * small energy gate cuts his speech at each pause, and each phrase is sent as soon as it ends. The words
 * of one phrase appear while he is already saying the next. Nothing is kept on the phone or on the host.
 */
final class HouseEar {

    private static final int RATE = 16000;
    private static final int FRAME = 320;                 // 20 ms
    private static final int PREROLL_FRAMES = 15;         // 300 ms kept before speech starts
    private static final int START_FRAMES = 3;            // 60 ms above the gate starts a phrase
    private static final int END_FRAMES = 40;             // 800 ms of quiet ends it
    private static final int MAX_FRAMES = 15 * 50;        // a phrase is cut at 15 s
    private static final int IDLE_FIRST_FRAMES = 6 * 50;  // nothing said within 6 s: done
    private static final int IDLE_AFTER_FRAMES = 3 * 50;  // 3 s of quiet after the last phrase: done

    private final String lang;
    private final boolean keepGoing;
    private final Dictation.Listener listener;
    private final String cookie;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService sender = Executors.newSingleThreadExecutor();
    private volatile boolean stop;
    private volatile boolean cancelled;
    private Thread thread;

    /** Create on the main thread: the sign-in is read from the window's cookie jar there. */
    HouseEar(String lang, boolean keepGoing, Dictation.Listener listener) {
        this.lang = lang;
        this.keepGoing = keepGoing;
        this.listener = listener;
        this.cookie = House.cookie();
    }

    void start() {
        thread = new Thread(this::run, "rodd-house-ear");
        thread.start();
    }

    /** Stop listening; the phrase in progress is still sent and delivered. */
    void stop() {
        stop = true;
    }

    /** Stop now; nothing more is delivered. */
    void cancel() {
        cancelled = true;
        stop = true;
        sender.shutdownNow();
    }

    @SuppressLint("MissingPermission")   // the callers check RECORD_AUDIO before they start any ear
    private void run() {
        int min = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
        AudioRecord rec;
        try {
            rec = new AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, RATE, AudioFormat.CHANNEL_IN_MONO,
                                  AudioFormat.ENCODING_PCM_16BIT, Math.max(min, FRAME * 2 * 10));
            if (rec.getState() != AudioRecord.STATE_INITIALIZED) {
                throw new IllegalStateException("not initialised");
            }
            rec.startRecording();
        } catch (RuntimeException e) {
            main.post(() -> {
                listener.onError("The microphone could not be opened for the house voice.");
                listener.onEnd();
            });
            return;
        }

        short[] frame = new short[FRAME];
        ArrayDeque<short[]> preroll = new ArrayDeque<>();
        ByteArrayOutputStream phrase = null;
        double floor = 250;
        int loud = 0, quiet = 0, frames = 0, idle = 0;
        boolean saidAnything = false;

        try {
            while (!stop) {
                int n = rec.read(frame, 0, FRAME);
                if (n <= 0) {
                    continue;
                }
                double sum = 0;
                for (int i = 0; i < n; i++) sum += (double) frame[i] * frame[i];
                double rms = Math.sqrt(sum / n);
                double gate = Math.max(500, floor * 3);
                boolean above = rms > gate;

                if (phrase == null) {
                    floor = floor * 0.95 + Math.min(rms, 3000) * 0.05;   // the room's own hum, learned while quiet
                    preroll.addLast(frame.clone());
                    if (preroll.size() > PREROLL_FRAMES) preroll.removeFirst();
                    loud = above ? loud + 1 : 0;
                    idle++;
                    if (loud >= START_FRAMES) {
                        phrase = new ByteArrayOutputStream();
                        for (short[] f : preroll) pcm(phrase, f, f.length);
                        preroll.clear();
                        quiet = 0;
                        frames = 0;
                        idle = 0;
                    } else if (!keepGoing && idle > (saidAnything ? IDLE_AFTER_FRAMES : IDLE_FIRST_FRAMES)) {
                        break;
                    }
                } else {
                    pcm(phrase, frame, n);
                    frames++;
                    quiet = above ? 0 : quiet + 1;
                    if (quiet >= END_FRAMES || frames >= MAX_FRAMES) {
                        send(phrase.toByteArray());
                        saidAnything = true;
                        phrase = null;
                        loud = 0;
                    }
                }
            }
            if (phrase != null && !cancelled) {
                send(phrase.toByteArray());
            }
        } finally {
            rec.stop();
            rec.release();
        }
        try {
            // after every phrase still being heard on the host, so the last words land before the end
            sender.execute(() -> main.post(() -> {
                if (!cancelled) listener.onEnd();
            }));
            sender.shutdown();
        } catch (java.util.concurrent.RejectedExecutionException ignored) {
            // cancelled: nothing more is delivered
        }
    }

    private static void pcm(ByteArrayOutputStream out, short[] f, int n) {
        ByteBuffer b = ByteBuffer.allocate(n * 2).order(ByteOrder.LITTLE_ENDIAN);
        for (int i = 0; i < n; i++) b.putShort(f[i]);
        out.write(b.array(), 0, n * 2);
    }

    private void send(byte[] pcm) {
        if (pcm.length < RATE / 2) {
            return;     // under a quarter second: a click, not a word
        }
        byte[] wav = wav(pcm);
        main.post(() -> listener.onPartial("…"));
        try {
            sender.execute(() -> {
                String words = "";
                String error = null;
                try {
                    JSONObject a = new JSONObject(new String(
                            House.post("/api/hear?lang=" + lang, wav, "audio/wav", cookie, 30000),
                            StandardCharsets.UTF_8));
                    words = a.optString("text", "").trim();
                } catch (IOException | JSONException e) {
                    error = "The house voice did not answer: " + e.getMessage();
                }
                final String w = words, why = error;
                main.post(() -> {
                    if (cancelled) return;
                    if (why != null) listener.onError(why);
                    else if (!w.isEmpty()) listener.onPhrase(w);
                    else listener.onPartial("");
                });
            });
        } catch (java.util.concurrent.RejectedExecutionException ignored) {
            // cancelled while the phrase was ending
        }
    }

    private static byte[] wav(byte[] pcm) {
        ByteBuffer h = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN);
        h.put("RIFF".getBytes(StandardCharsets.US_ASCII)).putInt(36 + pcm.length)
         .put("WAVE".getBytes(StandardCharsets.US_ASCII)).put("fmt ".getBytes(StandardCharsets.US_ASCII))
         .putInt(16).putShort((short) 1).putShort((short) 1).putInt(RATE).putInt(RATE * 2)
         .putShort((short) 2).putShort((short) 16)
         .put("data".getBytes(StandardCharsets.US_ASCII)).putInt(pcm.length);
        byte[] out = new byte[44 + pcm.length];
        System.arraycopy(h.array(), 0, out, 0, 44);
        System.arraycopy(pcm, 0, out, 44, pcm.length);
        return out;
    }
}
