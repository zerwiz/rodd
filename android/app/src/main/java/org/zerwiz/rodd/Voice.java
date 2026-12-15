package org.zerwiz.rodd;

import java.text.Normalizer;
import java.util.Locale;

/**
 * The words Rödd knows by herself, and her three states (plan 433). Pure: no Android, so it is unit-tested.
 *
 * <p>The wake grammar is what the on-device recogniser (Vosk) is allowed to hear; everything else is "[unk]".
 * The same phrases are recognised in the house voice's written words while she is awake.
 */
final class Voice {

    private Voice() {}

    enum State { OFF, ASLEEP, AWAKE }

    enum Command { NONE, WAKE, SLEEP, STOP_LISTENING, STOP, RECORD, STOP_RECORD, DO_IT, YES }

    /**
     * The on-device recogniser's phrases: skydive/core/wake.mjs's GRAMMAR, plus "stop" so the phone stops without
     * the network (a test compares the two). "Vár" is not in the small English model, so it is heard as these
     * words; the decoys give "hey there" somewhere else to go.
     */
    static final String[] GRAMMAR = {
            "hey var", "hey war",
            "var go to sleep", "var stop listening", "war go to sleep", "war stop listening",
            "bar go to sleep", "bar stop listening",
            "hey there", "hey bob", "hey what", "hey where", "hey man", "hey", "there", "var", "were", "where",
            "very", "their", "far", "car",
            "stop", "[unk]"
    };

    /** Lower case, no accents, no punctuation, one space. */
    static String plain(String s) {
        String n = Normalizer.normalize(s == null ? "" : s, Normalizer.Form.NFD).replaceAll("\\p{M}+", "");
        return n.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9 ]+", " ").replaceAll("\\s+", " ").trim();
    }

    private static final String NAME = "(?:var|war|vaar|vor|waar)";

    /** What a heard or written phrase asks for. Only a whole short phrase commands, never a word inside talk. */
    static Command command(String heard) {
        String t = plain(heard);
        if (t.isEmpty()) return Command.NONE;
        String body = t.replaceFirst("^(?:(?:hey|hay|hej) " + NAME + "|" + NAME + "|rodd) ?", "");
        boolean named = !body.equals(t);
        if (body.isEmpty()) {
            return t.startsWith("hey ") || t.startsWith("hay ") || t.startsWith("hej ") ? Command.WAKE : Command.NONE;
        }
        if (body.matches("(?:go to sleep|ga och (?:sov|lagg dig)|somna)")) return Command.SLEEP;
        if (body.matches("(?:stop listening|sluta lyssna)")) return Command.STOP_LISTENING;
        if (body.matches("(?:stop recording|stop the recording|sluta spela in)")) return Command.STOP_RECORD;
        if (body.matches("(?:record this|start recording|spela in (?:det har|detta))")) return Command.RECORD;
        if (body.matches("(?:stop|stop it|stoppa|avbryt|cancel)")) return Command.STOP;
        if (body.matches("(?:do it|yes do it|gor det|ja gor det)")) return Command.DO_IT;
        if (body.matches("(?:yes|yeah|yep|yes please|yes do that|go ahead|confirm|confirmed|ja|japp|ja tack|kor)")) return Command.YES;
        // "hey var, what is this": the wake word opened the phrase, the rest is for her
        return named && (t.startsWith("hey ") || t.startsWith("hay ") || t.startsWith("hej ")) ? Command.WAKE : Command.NONE;
    }

    private static final String HEARD = "(?:var|war|bar)";

    /** wake.mjs's classify: what a finished utterance asks for. A wake is the phrase and nothing else. */
    static Command onDevice(String heard, double confidence) {
        String said = heard == null ? "" : heard.trim();
        if (confidence < 0.5) return Command.NONE;
        if (said.matches(".*\\b" + HEARD + " go to sleep\\b.*")) return Command.SLEEP;
        if (said.matches(".*\\b" + HEARD + " stop listening\\b.*")) return Command.STOP_LISTENING;
        if (said.equals("stop")) return Command.STOP;
        return said.matches("hey " + HEARD) ? Command.WAKE : Command.NONE;
    }

    /** What is left of a phrase after the wake word, so "Hey Vár, what is this" is asked in one breath. */
    static String afterWake(String written) {
        return (written == null ? "" : written).trim()
                .replaceFirst("(?iu)^(?:hey|hay|hej)[ ,]+(?:vár|vår|var|war|vaar|vor)\\b[ ,.!?]*", "").trim();
    }

    /** The state after a command. OFF is left only by his tap, never by a word. */
    static State next(State now, Command c) {
        if (now == State.OFF) return State.OFF;
        if (c == Command.STOP_LISTENING) return State.OFF;
        if (c == Command.SLEEP) return State.ASLEEP;
        if (c == Command.WAKE) return State.AWAKE;
        return now;
    }

    /** "type …" / "skriv …": the words to put into the focused field, or null. */
    static String typed(String written) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(?isu)^\\s*(?:type|write|skriv)\\b[ ,:]*(.+)$")
                .matcher(written == null ? "" : written);
        return m.matches() ? m.group(1).trim() : null;
    }

    /** True when he wants to be shown where something is. */
    static boolean wantsPointing(String written) {
        return plain(written).matches("(?:where|show me|point|var |var ar|visa|peka)\\b.*");
    }
}
