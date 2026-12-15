package org.zerwiz.rodd;

import java.util.List;
import java.util.regex.Pattern;

/**
 * When the screen must not be looked at or touched (plan 433): the phone's copy of skydive/core/walls.mjs, with
 * the phone's own facts (package names). Pure: no Android. Unknown is never safe.
 */
final class Walls {

    private Walls() {}

    /** Banking, payment, password and authenticator apps, by package or label. */
    private static final Pattern[] DENY = compile(
            "bank", "\\bswish\\b", "vipps", "mobilepay", "paypal", "revolut", "klarna", "transferwise",
            "nordea", "swedbank", "handelsbanken", "(^|\\.)sebank", "(^|\\.)seb(\\.|$)", "avanza",
            "keepass", "bitwarden", "1password", "onepassword", "agilebits", "lastpass", "dashlane", "proton\\.?pass",
            "enpass", "nordpass", "authenticator", "authy", "aegis", "freeotp", "\\botp\\b", "okta", "duosecurity",
            "freja", "passwordmanager", "password manager", "credentialmanager", "walletnfcrel",
            "apps\\.wallet", "samsung\\.android\\.spay", "samsungpass");

    private static final Pattern[] NDA = compile("\\bnda\\b", "confidential", "\\bvault\\b", "hnitbj(o|ö)rg", "\\.env\\b");

    private static final Pattern[] SIGNIN = compile("sign[ -]?in\\b", "sign[ -]?up\\b", "log[ -]?in\\b", "logga in",
            "\\bpassword\\b", "lösenord", "two[- ]factor", "\\b2fa\\b", "verification code", "engångskod");

    /** Token shapes that must not leave the phone: their place on the frame is blacked out. */
    private static final Pattern TOKEN = Pattern.compile(
            "(sk-[A-Za-z0-9_-]{16,}|gh[pousr]_[A-Za-z0-9]{20,}|github_pat_\\w{20,}|AKIA[0-9A-Z]{12,}|AIza[\\w-]{30,}"
            + "|xox[baprs]-[\\w-]{10,}|eyJ[\\w-]{10,}\\.[\\w-]{10,}|-----BEGIN|\\b\\d{8,}:[\\w-]{30,}|\\b(?:\\d[ -]?){13,19}\\b)");

    private static Pattern[] compile(String... all) {
        Pattern[] out = new Pattern[all.length];
        for (int i = 0; i < all.length; i++) out[i] = Pattern.compile(all[i], Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
        return out;
    }

    private static boolean any(Pattern[] list, String hay) {
        for (Pattern p : list) if (p.matcher(hay).find()) return true;
        return false;
    }

    /** True for an app she never listens in, looks at or touches. {@code own}: his own deny words. */
    static boolean denied(String pkg, String label, String own) {
        String hay = (pkg == null ? "" : pkg) + " " + (label == null ? "" : label);
        if (any(DENY, hay)) return true;
        String low = hay.toLowerCase(java.util.Locale.ROOT);
        for (String word : (own == null ? "" : own).split("[,\n]")) {
            String w = word.trim().toLowerCase(java.util.Locale.ROOT);
            if (!w.isEmpty() && low.contains(w)) return true;
        }
        return false;
    }

    static boolean secretText(String text) {
        return text != null && TOKEN.matcher(text).find();
    }

    /**
     * Why the screen must not be taken, in words to say, or null when it may.
     *
     * @param pkg      the app in front; null or empty means it could not be read
     * @param titles   the window titles and the screen's headings and buttons
     * @param password a password field is on the screen
     * @param inCall   a phone or voice call holds the phone
     */
    static String refuse(String pkg, String label, List<String> titles, boolean password, boolean inCall, String own) {
        if (pkg == null || pkg.isEmpty()) return "I cannot read what is on the screen, so I will not look.";
        if (inCall) return "You are in a call, so I do not look.";
        if (password) return "A password field is on the screen, so I am paused.";
        if (denied(pkg, label, own)) return "This app is on my deny list, so I stay out of it.";
        boolean form = false;
        for (String t : titles) {
            if (any(NDA, t)) return "Something confidential is on the screen, so I will not look.";
            // a heading or button that asks him to sign in, not a long text that merely mentions it
            if (t.length() <= 40 && any(SIGNIN, t)) form = true;
        }
        return form ? "This is a sign-in screen; that one is yours." : null;
    }

    /**
     * What a tap on a control would do, judged on the phone from the control's own words, whatever the model
     * claimed: "signin" (never done), "delete", "pay", "send" (one spoken yes), or "".
     */
    static String risk(String control, String claimed) {
        String t = control == null ? "" : control;
        if (any(SIGNIN, t) || "signin".equals(claimed)) return "signin";
        if (t.matches("(?isu).*\\b(delete|remove|erase|discard|uninstall|reset|radera|ta bort|rensa)\\b.*")) return "delete";
        if (t.matches("(?isu).*\\b(pay|buy|purchase|order|checkout|subscribe|transfer|betala|köp|beställ|swisha)\\b.*")) return "pay";
        if (t.matches("(?isu).*\\b(send|post|publish|submit|reply|share|call|skicka|publicera|dela|ring|svara)\\b.*")) return "send";
        return claimed == null ? "" : claimed;
    }
}
