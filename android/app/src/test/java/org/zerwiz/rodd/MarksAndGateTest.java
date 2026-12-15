package org.zerwiz.rodd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.json.JSONArray;
import org.junit.Test;

import java.util.List;

public class MarksAndGateTest {
    @Test
    public void marksAreCleanedAsTheCoreCleansThem() throws Exception {
        List<Marks.Mark> m = Marks.marks(new JSONArray("[{\"type\":\"box\",\"x1\":500,\"y1\":20,\"x2\":100,\"y2\":1500},"
                + "{\"type\":\"label\",\"x\":1,\"y\":2,\"text\":\"here\"},{\"type\":\"box\",\"x1\":1,\"y1\":1,\"x2\":1,\"y2\":9},"
                + "{\"type\":\"circle\"},{\"type\":\"arrow\",\"x1\":\"a\",\"y1\":1,\"x2\":2,\"y2\":3}]"));
        assertEquals(2, m.size());
        assertEquals(100, m.get(0).x1);
        assertEquals(1000, m.get(0).y2);
        assertEquals(540, Marks.px(500, 1080));
        assertEquals(500, Marks.grid(540, 1080));
    }

    private static List<Marks.Action> click() throws Exception {
        return Marks.actions(new JSONArray("[{\"do\":\"click\",\"x\":10,\"y\":10,\"label\":\"Send\"},{\"do\":\"rm\"}]"));
    }

    @Test
    public void nothingRunsUntilDoItAndARiskyOneNeedsOneYes() throws Exception {
        Gate g = new Gate();
        g.hold(click(), 0);
        assertTrue(g.word(Voice.Command.YES, "", 1).isEmpty());
        assertEquals(1, g.word(Voice.Command.DO_IT, "", 2).size());
        assertTrue(g.word(Voice.Command.DO_IT, "", 3).isEmpty());

        g.hold(click(), 0);
        assertTrue(g.word(Voice.Command.DO_IT, "send", 1).isEmpty());
        assertTrue(g.awaitingYes());
        assertEquals(1, g.word(Voice.Command.YES, "", 2).size());

        g.hold(click(), 0);
        g.clear();
        assertTrue(g.word(Voice.Command.DO_IT, "", 1).isEmpty());
        g.hold(click(), 0);
        assertTrue(g.word(Voice.Command.DO_IT, "", Gate.TTL_MS + 1).isEmpty());
    }

    @Test
    public void theGateHearsSpeechAndNotTheQuietRoom() {
        Vad v = new Vad();
        short[] quiet = new short[Vad.FRAME];
        short[] loud = new short[Vad.FRAME];
        java.util.Arrays.fill(loud, (short) 6000);
        for (int i = 0; i < 100; i++) assertEquals(Vad.Edge.QUIET, v.feed(quiet, Vad.FRAME));
        v.feed(loud, Vad.FRAME);
        v.feed(loud, Vad.FRAME);
        assertEquals(Vad.Edge.START, v.feed(loud, Vad.FRAME));
        Vad.Edge e = Vad.Edge.SPEECH;
        for (int i = 0; i < 40; i++) e = v.feed(quiet, Vad.FRAME);
        assertEquals(Vad.Edge.END, e);
        assertEquals(6000, v.loudness());
    }
}
