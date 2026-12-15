package org.zerwiz.rodd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

public class VoiceTest {
    private static Voice.Command heard(String text) {
        return Voice.onDevice(text, 1);
    }

    @Test
    public void wakesOnlyWhenThePhraseStandsAlone() {
        assertEquals(Voice.Command.WAKE, heard("hey var"));
        assertEquals(Voice.Command.WAKE, heard("hey war"));
        assertEquals(Voice.Command.WAKE, heard("hey bar"));
        assertEquals(Voice.Command.NONE, heard("hey war [unk]"));
        assertEquals(Voice.Command.NONE, heard("hey there"));
        assertEquals(Voice.Command.NONE, heard("var"));
        assertEquals(Voice.Command.NONE, Voice.onDevice("hey var", 0.4));
    }

    @Test
    public void sleepStopAndTheWrittenForms() {
        assertEquals(Voice.Command.SLEEP, heard("var go to sleep"));
        assertEquals(Voice.Command.STOP_LISTENING, heard("war stop listening"));
        assertEquals(Voice.Command.STOP, heard("stop"));
        assertEquals(Voice.Command.SLEEP, Voice.command("Vár, go to sleep."));
        assertEquals(Voice.Command.RECORD, Voice.command("Record this."));
        assertEquals(Voice.Command.STOP_RECORD, Voice.command("Stop recording"));
        assertEquals(Voice.Command.DO_IT, Voice.command("Do it!"));
        assertEquals(Voice.Command.NONE, Voice.command("Can you stop by the shop and go to sleep later?"));
        assertEquals("what is this?", Voice.afterWake("Hey Vár, what is this?"));
        assertEquals("on my way", Voice.typed("Type on my way"));
        assertNull(Voice.typed("what type is this"));
    }

    @Test
    public void offIsLeftOnlyByHisTap() {
        assertEquals(Voice.State.OFF, Voice.next(Voice.State.OFF, Voice.Command.WAKE));
        assertEquals(Voice.State.AWAKE, Voice.next(Voice.State.ASLEEP, Voice.Command.WAKE));
        assertEquals(Voice.State.ASLEEP, Voice.next(Voice.State.AWAKE, Voice.Command.SLEEP));
        assertEquals(Voice.State.OFF, Voice.next(Voice.State.ASLEEP, Voice.Command.STOP_LISTENING));
    }
}
