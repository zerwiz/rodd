package org.zerwiz.rodd;

import android.content.Context;
import android.content.SharedPreferences;

/** The few choices the phone powers keep: the language he speaks, and whether the first-run screen was seen. */
final class Prefs {

    private Prefs() {}

    private static SharedPreferences p(Context c) {
        return c.getApplicationContext().getSharedPreferences("rodd", Context.MODE_PRIVATE);
    }

    /** "sv" or "en". The first guess is the phone's own language; Swedish when the phone is Swedish. */
    static String lang(Context c) {
        String l = p(c).getString("lang", "");
        if (!l.isEmpty()) {
            return l;
        }
        return java.util.Locale.getDefault().getLanguage().equals("sv") ? "sv" : "en";
    }

    static void setLang(Context c, String lang) {
        p(c).edit().putString("lang", "sv".equals(lang) ? "sv" : "en").apply();
    }

    /** The other language, for the bubble's long-press. */
    static String toggleLang(Context c) {
        String next = "sv".equals(lang(c)) ? "en" : "sv";
        setLang(c, next);
        return next;
    }

    /** The recogniser's tag for a language: Swedish as spoken in Sweden, English as the phone knows it best. */
    static String tag(String lang) {
        return "sv".equals(lang) ? "sv-SE" : "en-US";
    }

    /** True when he chose the house voice (whisper on Rödd's host) before the phone's own recogniser. */
    static boolean houseFirst(Context c) {
        return p(c).getBoolean("house_first", false);
    }

    static void setHouseFirst(Context c, boolean on) {
        p(c).edit().putBoolean("house_first", on).apply();
    }

    /** Which ear listens first: auto, device, online or house. The older yes/no "house first" counts as house. */
    static String ear(Context c) {
        String e = p(c).getString("ear", "");
        if (e.isEmpty()) {
            return houseFirst(c) ? Ears.HOUSE : Ears.AUTO;
        }
        return Ears.clean(e);
    }

    static void setEar(Context c, String ear) {
        p(c).edit().putString("ear", Ears.clean(ear)).putBoolean("house_first", Ears.HOUSE.equals(ear)).apply();
    }

    /** Whose voice speaks the answers: the house's Kokoro (the default) or the phone's own. */
    static String speech(Context c) {
        return HouseSpeech.mode(p(c).getString("speech", HouseSpeech.HOUSE));
    }

    static void setSpeech(Context c, String mode) {
        p(c).edit().putString("speech", HouseSpeech.mode(mode)).apply();
    }

    /** The Kokoro voice he picked, or "" for the host's own default. */
    static String houseVoice(Context c) {
        String v = p(c).getString("house_voice", "");
        return HouseSpeech.validVoice(v) ? v : "";
    }

    static void setHouseVoice(Context c, String id) {
        p(c).edit().putString("house_voice", HouseSpeech.validVoice(id) ? id : "").apply();
    }

    /** He turned the always-on ear on, so it is offered back after a reboot. */
    static boolean alwaysOn(Context c) {
        return p(c).getBoolean("always_on", false);
    }

    static void setAlwaysOn(Context c, boolean on) {
        p(c).edit().putBoolean("always_on", on).apply();
    }

    /** His own deny words, one per line or comma, on top of the built-in banking and password apps. */
    static String deny(Context c) {
        return p(c).getString("deny", "");
    }

    static void setDeny(Context c, String words) {
        p(c).edit().putString("deny", words).apply();
    }

    static boolean floatMic(Context c) {
        return p(c).getBoolean("float_mic", false);
    }

    static void setFloatMic(Context c, boolean on) {
        p(c).edit().putBoolean("float_mic", on).apply();
    }

    static String device(Context c) {
        return p(c).getString("device", "");
    }

    static void setDevice(Context c, String id) {
        p(c).edit().putString("device", id).apply();
    }

    static boolean setupSeen(Context c) {
        return p(c).getBoolean("setup_seen", false);
    }

    static void markSetupSeen(Context c) {
        p(c).edit().putBoolean("setup_seen", true).apply();
    }
}
