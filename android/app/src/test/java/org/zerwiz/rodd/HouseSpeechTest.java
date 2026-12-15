package org.zerwiz.rodd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.json.JSONObject;
import org.junit.Test;

import java.util.List;

public class HouseSpeechTest {

    @Test
    public void theHouseVoiceIsTheDefaultAndOnlyPhoneMeansPhone() {
        assertEquals("house", HouseSpeech.mode(null));
        assertEquals("house", HouseSpeech.mode(""));
        assertEquals("house", HouseSpeech.mode("anything"));
        assertEquals("phone", HouseSpeech.mode("phone"));
    }

    @Test
    public void swedishIsNotAskedOfTheHouseButSaysWhy() {
        assertNull(HouseSpeech.skipReason("house", "en"));
        assertTrue(HouseSpeech.skipReason("house", "sv").contains("Swedish"));
        assertNull("he chose the phone: nothing to explain", HouseSpeech.skipReason("phone", "sv"));
    }

    @Test
    public void theRequestCarriesTheTextTheLanguageAndOnlyARealVoice() throws Exception {
        JSONObject o = HouseSpeech.request("Hello", "bm_george", "en");
        assertEquals("Hello", o.getString("text"));
        assertEquals("bm_george", o.getString("voice"));
        assertEquals("en", o.getString("lang"));
        assertFalse(HouseSpeech.request("Hello", "../etc", "en").has("voice"));
        assertFalse(HouseSpeech.request("Hello", "", "en").has("voice"));
        assertEquals("sv", HouseSpeech.request("Hej", "", "sv").getString("lang"));
    }

    @Test
    public void voiceNamesAreKokoroEnglishOnly() {
        assertTrue(HouseSpeech.validVoice("af_nicole"));
        assertTrue(HouseSpeech.validVoice("bm_george"));
        assertFalse(HouseSpeech.validVoice("jf_alpha"));
        assertFalse(HouseSpeech.validVoice("af_"));
        assertFalse(HouseSpeech.validVoice("af_Nicole"));
        assertFalse(HouseSpeech.validVoice(null));
    }

    @Test
    public void onlyARealWavCounts() {
        byte[] wav = new byte[200];
        System.arraycopy("RIFF".getBytes(), 0, wav, 0, 4);
        System.arraycopy("WAVE".getBytes(), 0, wav, 8, 4);
        assertTrue(HouseSpeech.looksLikeWav(wav));
        assertFalse(HouseSpeech.looksLikeWav(new byte[200]));
        assertFalse(HouseSpeech.looksLikeWav("<html>sign in</html>".getBytes()));
        assertFalse(HouseSpeech.looksLikeWav(null));
    }

    @Test
    public void theScreenLineNamesTheFallbackAndKeepsItShort() {
        String line = HouseSpeech.fallbackLine("failed to connect");
        assertTrue(line.startsWith("House voice not reachable (failed to connect)"));
        assertTrue(line.endsWith("speaking with the phone's own voice."));
        assertTrue(HouseSpeech.fallbackLine(null).startsWith("House voice not reachable —"));
        assertTrue(HouseSpeech.fallbackLine("x".repeat(500)).length() < 220);
    }

    @Test
    public void theHostsVoiceListIsReadAndBadEntriesAreDropped() {
        List<HouseSpeech.Pick> p = HouseSpeech.voices("{\"default\":\"af_nicole\",\"voices\":["
                + "{\"id\":\"af_nicole\",\"name\":\"nicole\",\"language\":\"American English\",\"gender\":\"female\"},"
                + "{\"id\":\"../x\",\"name\":\"bad\"},{\"id\":\"bm_fable\",\"name\":\"fable\"}]}");
        assertEquals(2, p.size());
        assertEquals("af_nicole", p.get(0).id);
        assertEquals("nicole · American English, female", p.get(0).label);
        assertEquals("fable", p.get(1).label);
        assertTrue(HouseSpeech.voices("<html>").isEmpty());
        assertTrue(HouseSpeech.voices("{}").isEmpty());
    }
}
