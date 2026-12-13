package org.zerwiz.rodd;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;

import java.util.ArrayList;

/**
 * Voice to text, as fast as the phone allows (plan 420, phases 2 and 3).
 *
 * <p>The phone's own recogniser is asked first: it streams partial words while he speaks, so the text
 * appears as he talks. Created and driven on the main thread, as Android requires.
 */
final class Dictation {

    interface Listener {
        /** The words of the current phrase so far; replaced by the next partial or by the phrase itself. */
        void onPartial(String text);
        /** One finished phrase. */
        void onPhrase(String text);
        /** Listening has ended (silence after speech, a stop, or an error already reported). */
        void onEnd();
        /** Something went wrong, in words he can read. */
        void onError(String why);
    }

    private final Context context;
    private final Listener listener;
    private final String lang;
    private SpeechRecognizer recognizer;
    private boolean running;

    Dictation(Context context, String lang, Listener listener) {
        this.context = context.getApplicationContext();
        this.lang = lang;
        this.listener = listener;
    }

    boolean running() {
        return running;
    }

    void start() {
        if (running) {
            return;
        }
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            listener.onError("This phone has no speech recogniser. Install or turn on Google's voice typing.");
            listener.onEnd();
            return;
        }
        running = true;
        recognizer = SpeechRecognizer.createSpeechRecognizer(context);
        recognizer.setRecognitionListener(new Heard());
        recognizer.startListening(intent());
    }

    /** Stop listening; whatever was heard is still delivered as a phrase. */
    void stop() {
        if (recognizer != null && running) {
            recognizer.stopListening();
        }
    }

    /** Stop now and drop what was not yet delivered. */
    void cancel() {
        running = false;
        if (recognizer != null) {
            recognizer.cancel();
            recognizer.destroy();
            recognizer = null;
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
        return i;
    }

    private void finish() {
        boolean was = running;
        cancel();
        if (was) {
            listener.onEnd();
        }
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
        @Override public void onReadyForSpeech(Bundle params) {}
        @Override public void onBeginningOfSpeech() {}
        @Override public void onRmsChanged(float rmsdB) {}
        @Override public void onBufferReceived(byte[] buffer) {}
        @Override public void onEndOfSpeech() {}
        @Override public void onEvent(int eventType, Bundle params) {}

        @Override
        public void onPartialResults(Bundle partial) {
            String text = best(partial);
            if (running && !text.isEmpty()) {
                listener.onPartial(text);
            }
        }

        @Override
        public void onResults(Bundle results) {
            String text = best(results);
            if (running && !text.isEmpty()) {
                listener.onPhrase(text);
            }
            finish();
        }

        @Override
        public void onError(int error) {
            if (error != SpeechRecognizer.ERROR_NO_MATCH && error != SpeechRecognizer.ERROR_SPEECH_TIMEOUT
                    && error != SpeechRecognizer.ERROR_CLIENT) {
                listener.onError(why(error));
            }
            finish();
        }
    }
}
