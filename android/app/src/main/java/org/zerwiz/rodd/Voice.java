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
     * Phrases for the on-device recogniser. "Vár" is not in the small English model's words, so it is spelled
     * as the model can hear it: "var", "war". "[unk]" takes everything else.
     */
    static final String[] GRAMMAR = {
            "hey var", "hey war", "hay var",
            "var go to sleep", "war go to sleep", "go to sleep",
            "var stop listening", "war stop listening", "stop listening",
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
        if (body.matches("(?:yes|yes please|confirm|ja|ja tack)")) return Command.YES;
        // "hey var, what is this": the wake word opened the phrase, the rest is for her
        return named && (t.startsWith("hey ") || t.startsWith("hay ") || t.startsWith("hej ")) ? Command.WAKE : Command.NONE;
    }

    /**
     * What the on-device recogniser heard. A phrase with anything else around it ("[unk]") commands nothing:
     * "hey, what is for dinner" half-matches the wake word, so she wakes only when the phrase stands alone.
     */
    static Command onDevice(String heard) {
        return heard == null || heard.contains("unk") ? Command.NONE : command(heard);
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
