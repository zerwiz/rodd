package org.zerwiz.rodd;

import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;

import java.util.ArrayList;

/**
 * Voice to text, as fast as the phone allows (plan 420, phases 2 and 3).
 *
 * <p>Three ears, asked in this order, each taking over when the one before cannot serve:
 * <ol>
 *   <li>the phone's <b>on-device</b> recogniser (Android 12+): no network, the lowest delay, partial words
 *       while he speaks;
 *   <li>the phone's <b>online</b> recogniser: the same streaming, through the phone maker's service;
 *   <li>the <b>house voice</b> (whisper on Rödd's own host, {@link HouseEar}): phrase by phrase, when the phone
 *       has no recogniser, does not know the language, or cannot reach its service.
 * </ol>
 * He can also choose the house voice first, on the setup screen.
 *
 * <p>It listens across pauses: each finished phrase is delivered and listening resumes, until he taps stop,
 * or (for a text field) a pause long enough to mean he is done. Created and driven on the main thread.
 */
final class Dictation {

    interface Listener {
        /** The words of the current phrase so far; replaced by the next partial or by the phrase itself. */
        void onPartial(String text);
        /** One finished phrase. */
        void onPhrase(String text);
        /** Listening has ended (a stop, the closing pause, or an error already reported). */
        void onEnd();
        /** Something went wrong, in words he can read. */
        void onError(String why);
    }

    private static final int ON_DEVICE = 0, ONLINE = 1, HOUSE = 2;

    private final Context context;
    private final Listener listener;
    private final String lang;
    private final boolean keepGoing;
    private final Handler main = new Handler(Looper.getMainLooper());

    private int ear;
    private SpeechRecognizer recognizer;
    private HouseEar house;
    private boolean running;
    private boolean stopping;
    private boolean paused;
    private int phrases;
    private int busyRetries;

    /**
     * @param keepGoing true to listen until {@link #stop()} however long he is quiet (the help mode);
     *                  false to end at the first long pause after he has spoken (a text field).
     */
    Dictation(Context context, String lang, boolean keepGoing, Listener listener) {
        this.context = context.getApplicationContext();
        this.lang = lang;
        this.keepGoing = keepGoing;
        this.listener = listener;
    }

    boolean running() {
        return running;
    }

    void start() {
        if (running) {
            return;
        }
        running = true;
        stopping = false;
        paused = false;
        phrases = 0;
        ear = Prefs.houseFirst(context) ? HOUSE : firstPhoneEar();
        listen();
    }

    /** Stop listening; whatever was heard is still delivered. */
    void stop() {
        stopping = true;
        if (recognizer != null) {
            recognizer.stopListening();
        } else if (house != null) {
            house.stop();
        } else {
            finish();
        }
    }

    /** Stop now and drop what was not yet delivered. */
    void cancel() {
        running = false;
        main.removeCallbacksAndMessages(null);
        release();
    }

    /** Hold the ear while Rödd speaks, so it does not hear itself (the help mode). */
    void pause() {
        paused = true;
        main.removeCallbacksAndMessages(null);
        release();
    }

    void resume() {
        if (running && paused) {
            paused = false;
            listen();
        }
    }

    /** Which ear is listening, in words, for the notification and the setup screen. */
    String earName() {
        return ear == ON_DEVICE ? "the phone, on the device" : ear == ONLINE ? "the phone" : "the house voice";
    }

    // ---- the ears ----------------------------------------------------------------------------

    private int firstPhoneEar() {
        if (Build.VERSION.SDK_INT >= 31 && SpeechRecognizer.isOnDeviceRecognitionAvailable(context)) {
            return ON_DEVICE;
        }
        return SpeechRecognizer.isRecognitionAvailable(context) ? ONLINE : HOUSE;
    }

    private void listen() {
        if (!running || paused) {
            return;
        }
        release();
        if (ear == HOUSE) {
            house = new HouseEar(lang, keepGoing, new Dictation.Listener() {
                @Override public void onPartial(String t) { if (running) listener.onPartial(t); }
                @Override public void onPhrase(String t) { if (running) { phrases++; listener.onPhrase(t); } }
                @Override public void onEnd() { if (!paused) finish(); }
                @Override public void onError(String why) { if (running) listener.onError(why); }
            });
            house.start();
            return;
        }
        try {
            recognizer = ear == ON_DEVICE && Build.VERSION.SDK_INT >= 31
                    ? SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
                    : SpeechRecognizer.createSpeechRecognizer(context);
            recognizer.setRecognitionListener(new Heard(recognizer));
            recognizer.startListening(intent());
        } catch (RuntimeException e) {
            next("The phone's recogniser would not start.");
        }
    }

    /** The current ear cannot serve: the next one takes over, or he is told why there is none. */
    private void next(String why) {
        release();
        if (ear < HOUSE) {
            ear = ear == ON_DEVICE && SpeechRecognizer.isRecognitionAvailable(context) ? ONLINE : HOUSE;
            main.post(this::listen);
            return;
        }
        listener.onError(why);
        finish();
    }

    private void release() {
        if (recognizer != null) {
            recognizer.cancel();
            recognizer.destroy();
            recognizer = null;
        }
        if (house != null) {
            house.cancel();
            house = null;
        }
    }

    private Intent intent() {
        Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, Prefs.tag(lang));
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, Prefs.tag(lang));
        i.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true);
        i.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1);
        i.putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.getPackageName());
        // a phrase ends at a short pause, so its words are final quickly; listening then resumes
        i.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 900L);
        i.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 700L);
        if (ear == ONLINE) {
            i.putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, false);
        }
        return i;
    }

    private void finish() {
        boolean was = running;
        running = false;
        main.removeCallbacksAndMessages(null);
        release();
        if (was) {
            listener.onEnd();
        }
    }

    /** After a phrase or a pause: listen again, or end. */
    private void again(boolean heardNothing) {
        if (stopping || !running) {
            finish();
            return;
        }
        if (!keepGoing && heardNothing) {
            finish();       // a text field: a pause with nothing new means he is done
            return;
        }
        main.postDelayed(this::listen, 40);
    }

    private static String best(Bundle results) {
        if (results == null) {
            return "";
        }
        ArrayList<String> words = results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
        return words == null || words.isEmpty() || words.get(0) == null ? "" : words.get(0).trim();
    }

    static String why(int error) {
        switch (error) {
            case SpeechRecognizer.ERROR_AUDIO: return "The microphone could not be read.";
            case SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS: return "Rödd is not allowed to use the microphone.";
            case SpeechRecognizer.ERROR_NETWORK:
            case SpeechRecognizer.ERROR_NETWORK_TIMEOUT: return "The recogniser needs the network and could not reach it.";
            case SpeechRecognizer.ERROR_SERVER: return "The recogniser's server refused.";
            case SpeechRecognizer.ERROR_RECOGNIZER_BUSY: return "The recogniser is busy with another app.";
            case 12: return "The recogniser does not know this language yet.";      // ERROR_LANGUAGE_NOT_SUPPORTED
            case 13: return "This language is not downloaded on the phone yet.";  // ERROR_LANGUAGE_UNAVAILABLE
            default: return "The recogniser stopped (error " + error + ").";
        }
    }

    private final class Heard implements RecognitionListener {
        private final SpeechRecognizer mine;
        private boolean spoke;

        Heard(SpeechRecognizer mine) {
            this.mine = mine;
        }

        private boolean current() {
            return running && recognizer == mine;
        }

        @Override public void onReadyForSpeech(Bundle params) { busyRetries = 0; }
        @Override public void onBeginningOfSpeech() { spoke = true; }
        @Override public void onRmsChanged(float rmsdB) {}
        @Override public void onBufferReceived(byte[] buffer) {}
        @Override public void onEndOfSpeech() {}
        @Override public void onEvent(int eventType, Bundle params) {}

        @Override
        public void onPartialResults(Bundle partial) {
            String text = best(partial);
            if (current() && !text.isEmpty()) {
                listener.onPartial(text);
            }
        }

        @Override
        public void onResults(Bundle results) {
            if (!current()) {
                return;
            }
            String text = best(results);
            if (!text.isEmpty()) {
                phrases++;
                listener.onPhrase(text);
            }
            again(text.isEmpty());
        }

        @Override
        public void onError(int error) {
            if (!current()) {
                return;
            }
            switch (error) {
                case SpeechRecognizer.ERROR_NO_MATCH:
                case SpeechRecognizer.ERROR_SPEECH_TIMEOUT:
                    again(true);
                    return;
                case SpeechRecognizer.ERROR_CLIENT:
                    // the recogniser's own "stopped" after stopListening, or a hiccup between phrases
                    if (stopping) finish(); else again(!spoke);
                    return;
                case SpeechRecognizer.ERROR_RECOGNIZER_BUSY:
                    if (busyRetries++ < 3) {
                        release();
                        main.postDelayed(Dictation.this::listen, 300);
                        return;
                    }
                    break;
                case SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS:
                case SpeechRecognizer.ERROR_AUDIO:
                    listener.onError(why(error));
                    finish();
                    return;
                default:
                    break;
            }
            // the language, the network or the service failed: the next ear takes over
            next(why(error));
        }
    }
}
