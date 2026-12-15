package org.zerwiz.rodd;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class EarsTest {

    @Test
    public void automaticTriesTheDeviceThenOnlineThenTheHouse() {
        assertEquals(Ears.ON_DEVICE, Ears.first("auto", true, true));
        assertEquals(Ears.PHONE_ONLINE, Ears.first("auto", false, true));
        assertEquals(Ears.HOUSE_EAR, Ears.first("auto", false, false));
    }

    @Test
    public void aChoiceTheDeviceCannotServeFallsDownNeverToSilence() {
        assertEquals(Ears.HOUSE_EAR, Ears.first("house", true, true));
        assertEquals(Ears.PHONE_ONLINE, Ears.first("online", true, true));
        assertEquals(Ears.HOUSE_EAR, Ears.first("online", true, false));
        assertEquals(Ears.PHONE_ONLINE, Ears.first("device", false, true));
        assertEquals(Ears.ON_DEVICE, Ears.first("device", true, false));
    }

    @Test
    public void unknownSavedWordsMeanAutomatic() {
        assertEquals("auto", Ears.clean(null));
        assertEquals("auto", Ears.clean("loud"));
        assertEquals("house", Ears.clean("house"));
        assertEquals(Ears.ON_DEVICE, Ears.first(null, true, true));
    }
}
