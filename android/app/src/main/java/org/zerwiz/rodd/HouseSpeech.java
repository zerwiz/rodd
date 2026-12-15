package org.zerwiz.rodd;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * The plain rules of the house voice on the phone (no Android in here, so they are unit-tested): what is
 * asked of the host's /api/speak door, whether the house can speak a language at all, which voice names
 * are real, and the line shown on screen when the phone's own voice has to speak instead.
 */
final class HouseSpeech {

    private HouseSpeech() {}

    static final String HOUSE = "house";
    static final String PHONE = "phone";

    /** One Kokoro voice the host offers. */
    static final class Pick {
        final String id;
        final String label;
        Pick(String id, String label) {
            this.id = id;
            this.label = label;
        }
    }

    /** "house" (the default) or "phone"; anything else is the default. */
    static String mode(String saved) {
        return PHONE.equals(saved) ? PHONE : HOUSE;
    }

    /** A Kokoro voice id: two letters (language, gender), an underscore, a name. The host checks it again. */
    static boolean validVoice(String id) {
        return id != null && id.matches("[ab][fm]_[a-z0-9]{2,24}");
    }

    /**
     * Why the house voice is not even asked, or null when it is. Kokoro has no Swedish voice, so a Swedish
     * answer is spoken by the phone, and the screen says so rather than leaving him to wonder.
     */
    static String skipReason(String mode, String lang) {
        if (PHONE.equals(mode)) {
            return null;     // he chose the phone: nothing to explain
        }
        return "sv".equals(lang) ? "the house voice has no Swedish voice" : null;
    }

    /** The body of the /api/speak request. */
    static JSONObject request(String text, String voice, String lang) throws JSONException {
        JSONObject o = new JSONObject().put("text", text).put("lang", "sv".equals(lang) ? "sv" : "en");
        if (validVoice(voice)) {
            o.put("voice", voice);
        }
        return o;
    }

    /** A real WAV from the host: RIFF…WAVE with some audio after the header. */
    static boolean looksLikeWav(byte[] b) {
        return b != null && b.length > 64 && b[0] == 'R' && b[1] == 'I' && b[2] == 'F' && b[3] == 'F'
                && b[8] == 'W' && b[9] == 'A' && b[10] == 'V' && b[11] == 'E';
    }

    /** The line shown on screen when the phone's own voice speaks because the house could not. */
    static String fallbackLine(String why) {
        String w = why == null ? "" : why.trim();
        if (w.length() > 120) {
            w = w.substring(0, 120);
        }
        return "House voice not reachable" + (w.isEmpty() ? "" : " (" + w + ")") + " — speaking with the phone's own voice.";
    }

    /** The host's voice list: {"default": id, "voices": [{id, name, language, gender}]}; bad entries are dropped. */
    static List<Pick> voices(String json) {
        List<Pick> out = new ArrayList<>();
        try {
            JSONArray a = new JSONObject(json).optJSONArray("voices");
            for (int i = 0; a != null && i < a.length(); i++) {
                JSONObject v = a.optJSONObject(i);
                if (v == null || !validVoice(v.optString("id"))) {
                    continue;
                }
                String who = v.optString("name", v.optString("id"));
                String lang = v.optString("language", "");
                String sex = v.optString("gender", "");
                out.add(new Pick(v.optString("id"), who + (lang.isEmpty() ? "" : " · " + lang)
                                                      + (sex.isEmpty() ? "" : ", " + sex)));
            }
        } catch (JSONException ignored) {
            // not a list: no choices, and the host's own default speaks
        }
        return out;
    }
}
