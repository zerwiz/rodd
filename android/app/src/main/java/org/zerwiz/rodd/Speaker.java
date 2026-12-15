package org.zerwiz.rodd;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.os.Handler;
import android.os.Looper;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.util.Log;

import org.json.JSONException;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Everything Rödd says aloud on the phone. The house voice is the default: the words go to the host's
 * /api/speak door (Kokoro) and the audio plays here. The phone's own text-to-speech speaks only when he chose
 * it, or when the house cannot be reached; then {@link Listener#onLine} carries the plain line that goes on
 * screen, so the change of voice is never silent.
 *
 * <p>All methods and callbacks run on the main thread. Nothing is kept: the audio file lives in the cache for
 * the length of one sentence and is deleted when it ends.
 */
final class Speaker {

    private static final String TAG = "RoddSpeaker";

    interface Listener {
        /** Rödd finished speaking (or could not speak at all): listening may resume. */
        void onDone();

        /** A line for the screen (the notification or the status): why the phone's voice speaks. */
        void onLine(String line);
    }

    private final Context context;
    private final Listener listener;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService fetch = Executors.newSingleThreadExecutor();
    private TextToSpeech tts;
    private boolean ttsReady;
    private String waiting;           // phone speech asked for before the engine was ready
    private Locale waitingLocale;
    private MediaPlayer player;
    private File playing;
    private int turn;                 // a new sentence cancels the older ones still being fetched
    private volatile boolean closed;
    private volatile boolean speaking;

    Speaker(Context context, Listener listener) {
        this.context = context.getApplicationContext();
        this.listener = listener;
    }

    boolean speaking() {
        return speaking;
    }

    /** Say it; the house voice first unless he chose the phone's. {@code lang} is "sv" or "en". */
    void speak(String text, String lang) {
        if (closed) {
            return;
        }
        stopSound();
        final int mine = ++turn;
        speaking = true;
        String mode = Prefs.speech(context);
        String skip = HouseSpeech.skipReason(mode, lang);
        if (HouseSpeech.PHONE.equals(mode) || skip != null) {
            if (skip != null) {
                listener.onLine(HouseSpeech.fallbackLine(skip));
            }
            phone(text, lang, mine);
            return;
        }
        final String cookie = House.cookie();
        final String voice = Prefs.houseVoice(context);
        fetch.execute(() -> {
            try {
                byte[] wav = House.post("/api/speak",
                        HouseSpeech.request(text, voice, lang).toString().getBytes(java.nio.charset.StandardCharsets.UTF_8),
                        "application/json", cookie, 30000);
                if (!HouseSpeech.looksLikeWav(wav)) {
                    throw new IOException("the host sent no audio");
                }
                File f = File.createTempFile("house-", ".wav", context.getCacheDir());
                try (FileOutputStream out = new FileOutputStream(f)) {
                    out.write(wav);
                }
                main.post(() -> play(f, text, lang, mine));
            } catch (IOException | JSONException e) {
                Log.w(TAG, "house voice: " + e.getMessage());
                main.post(() -> {
                    if (mine == turn && !closed) {
                        listener.onLine(HouseSpeech.fallbackLine(e.getMessage()));
                        phone(text, lang, mine);
                    }
                });
            }
        });
    }

    /** Stop at once (a new question, Stop, the volume key). */
    void stop() {
        turn++;
        speaking = false;
        stopSound();
        if (tts != null) {
            tts.stop();
        }
    }

    void shutdown() {
        closed = true;
        stop();
        fetch.shutdownNow();
        if (tts != null) {
            tts.shutdown();
            tts = null;
        }
    }

    // ---- the house voice: play the host's WAV ---------------------------------------------------

    private void play(File f, String text, String lang, int mine) {
        if (mine != turn || closed) {
            f.delete();
            return;
        }
        stopSound();
        playing = f;
        try {
            MediaPlayer p = new MediaPlayer();
            player = p;
            p.setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build());
            p.setDataSource(f.getAbsolutePath());
            p.setOnCompletionListener(m -> {
                if (m == player) {
                    stopSound();
                    finish(mine);
                }
            });
            p.setOnErrorListener((m, what, extra) -> {
                if (m == player) {
                    stopSound();
                    if (mine == turn && !closed) {
                        listener.onLine(HouseSpeech.fallbackLine("the audio would not play"));
                        phone(text, lang, mine);
                    }
                }
                return true;
            });
            p.setOnPreparedListener(MediaPlayer::start);
            p.prepareAsync();
        } catch (IOException | RuntimeException e) {
            stopSound();
            listener.onLine(HouseSpeech.fallbackLine("the audio would not play"));
            phone(text, lang, mine);
        }
    }

    private void stopSound() {
        MediaPlayer p = player;
        player = null;
        if (p != null) {
            try {
                p.setOnCompletionListener(null);
                p.setOnErrorListener(null);
                p.stop();
            } catch (RuntimeException ignored) {
                // never started
            }
            p.release();
        }
        if (playing != null) {
            playing.delete();
            playing = null;
        }
    }

    private void finish(int mine) {
        if (mine == turn && !closed) {
            speaking = false;
            listener.onDone();
        }
    }

    // ---- the phone's own voice: the choice, and the fallback -------------------------------------

    private static Locale locale(String lang) {
        return "sv".equals(lang) ? new Locale("sv", "SE") : Locale.US;
    }

    private void phone(String text, String lang, int mine) {
        if (tts == null) {
            waiting = text;
            waitingLocale = locale(lang);
            tts = new TextToSpeech(context, status -> main.post(() -> {
                ttsReady = status == TextToSpeech.SUCCESS;
                if (ttsReady) {
                    tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                        @Override public void onStart(String id) {}
                        @Override public void onDone(String id) { main.post(() -> finish(turn)); }
                        @Override public void onError(String id) { main.post(() -> finish(turn)); }
                    });
                }
                String w = waiting;
                waiting = null;
                if (w != null) {
                    say(w, waitingLocale, turn);
                }
            }));
            return;
        }
        if (!ttsReady) {
            waiting = text;
            waitingLocale = locale(lang);
            return;
        }
        say(text, locale(lang), mine);
    }

    private void say(String text, Locale where, int mine) {
        if (!ttsReady || mine != turn || closed) {
            finish(mine);
            return;
        }
        tts.setLanguage(where);
        if (tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "rodd-" + System.nanoTime()) != TextToSpeech.SUCCESS) {
            finish(mine);
        }
    }
}
