package org.zerwiz.rodd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

public class VoiceTest {
    @Test
    public void wakesOnlyWhenThePhraseStandsAlone() {
        assertEquals(Voice.Command.WAKE, Voice.onDevice("hey var"));
        assertEquals(Voice.Command.WAKE, Voice.onDevice("hey war"));
        // what the recogniser really returned for ordinary sentences, measured 2026-12-15
        assertEquals(Voice.Command.NONE, Voice.onDevice("hey war [unk]"));
        assertEquals(Voice.Command.NONE, Voice.onDevice("hey var hey [unk]"));
        assertEquals(Voice.Command.NONE, Voice.onDevice("[unk] to go to sleep [unk]"));
        assertEquals(Voice.Command.NONE, Voice.onDevice("[unk]"));
        assertEquals(Voice.Command.NONE, Voice.onDevice("var"));
    }

    @Test
    public void sleepStopAndTheWrittenForms() {
        assertEquals(Voice.Command.SLEEP, Voice.onDevice("var go to sleep"));
        assertEquals(Voice.Command.STOP_LISTENING, Voice.onDevice("war stop listening"));
        assertEquals(Voice.Command.STOP, Voice.onDevice("stop"));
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
