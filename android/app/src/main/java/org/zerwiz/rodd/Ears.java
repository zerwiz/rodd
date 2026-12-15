package org.zerwiz.rodd;

/** Which recogniser listens first (the phone settings' "Ears"), as a plain rule that can be tested. */
final class Ears {

    private Ears() {}

    static final String AUTO = "auto", DEVICE = "device", ONLINE = "online", HOUSE = "house";
    static final int ON_DEVICE = 0, PHONE_ONLINE = 1, HOUSE_EAR = 2;

    /** A saved value, cleaned: unknown words are "auto". */
    static String clean(String saved) {
        if (DEVICE.equals(saved) || ONLINE.equals(saved) || HOUSE.equals(saved)) {
            return saved;
        }
        return AUTO;
    }

    /**
     * The ear to start with. A choice the phone cannot serve falls to the next one down (on-device → online →
     * house), so a choice never leaves him with no ear.
     */
    static int first(String pref, boolean onDeviceUsable, boolean onlineUsable) {
        switch (clean(pref)) {
            case HOUSE:
                return HOUSE_EAR;
            case ONLINE:
                return onlineUsable ? PHONE_ONLINE : HOUSE_EAR;
            case DEVICE:
            case AUTO:
            default:
                if (onDeviceUsable) {
                    return ON_DEVICE;
                }
                return onlineUsable ? PHONE_ONLINE : HOUSE_EAR;
        }
    }
}
