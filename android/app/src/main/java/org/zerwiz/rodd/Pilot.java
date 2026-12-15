package org.zerwiz.rodd;

import android.graphics.Point;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Skydive on the phone (plan 433): a question, one still, the walls, Rödd's own /api/see door, marks on the
 * screen, and actions held until he says "do it". Every wall runs on the phone, before anything leaves and again
 * before each touch. Main thread; the road runs on one worker.
 */
final class Pilot {

    interface Voiceover {
        void say(String words);
    }

    private static final long STEP_MS = 900;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService road = Executors.newSingleThreadExecutor();
    private final Gate gate = new Gate();
    private final String session = UUID.randomUUID().toString();
    private final ListenService home;
    private final Voiceover voice;
    private int run;          // "stop" raises it; anything from an older run is dropped
    private boolean acting;

    Pilot(ListenService home, Voiceover voice) {
        this.home = home;
        this.voice = voice;
    }

    /** Stop at once: no answer is spoken, no held or running action continues, the marks leave. */
    void stop() {
        run++;
        acting = false;
        gate.clear();
        FieldMicService a = FieldMicService.instance;
        if (a != null) a.clearMarks();
    }

    private static boolean sv(String lang) {
        return "sv".equals(lang);
    }

    /** Why nothing may be seen or touched now, or null. */
    private String wall(FieldMicService.Screen screen) {
        return Walls.refuse(screen.pkg, screen.label, screen.titles, screen.password, home.inCall(), Prefs.deny(home));
    }

    void ask(String question) {
        final String lang = Prefs.lang(home);
        FieldMicService a = FieldMicService.instance;
        if (a == null) {
            voice.say("Turn on Rödd in Accessibility first. Without it I cannot tell what is on the screen.");
            return;
        }
        a.clearMarks();
        gate.clear();
        final int mine = ++run;
        FieldMicService.Screen screen = a.screen();
        String no = wall(screen);
        if (no != null) {
            voice.say(no);
            return;
        }
        ScreenService see = ScreenService.instance;
        ScreenService.Frame frame = see == null ? null : see.frame(screen.blank);
        if (see != null && frame == null) {
            voice.say("I have no picture of the screen yet.");
            return;
        }
        final String cookie = House.cookie();
        final JSONObject body = new JSONObject();
        try {
            body.put("session", session).put("question", question).put("lang", lang)
                    .put("point", Voice.wantsPointing(question))
                    .put("context", new JSONObject()
                            .put("active", new JSONObject().put("app", screen.pkg).put("title", screen.label))
                            .put("windows", new JSONArray().put(new JSONObject().put("app", screen.pkg).put("title", screen.label)))
                            .put("passwordFocused", false).put("tree", screen.tree));
            if (frame != null) {
                body.put("frame", new JSONObject().put("mime", "image/jpeg").put("data", frame.data)
                        .put("width", frame.width).put("height", frame.height));
            }
        } catch (JSONException e) {
            return;
        }
        road.execute(() -> {
            JSONObject reply = null;
            String failed = null;
            try {
                reply = House.postJson("/api/see", body, cookie, 45000);
            } catch (IOException e) {
                failed = (sv(lang) ? "Rödd svarar inte just nu. " : "Rödd is not answering. ") + e.getMessage();
            }
            final JSONObject r = reply;
            final String why = failed;
            main.post(() -> {
                if (mine != run) return;
                if (r == null) {
                    voice.say(why);
                    return;
                }
                answer(r);
            });
        });
    }

    private void answer(JSONObject reply) {
        List<Marks.Mark> marks = Marks.marks(reply.optJSONArray("marks"));
        List<Marks.Action> actions = Marks.actions(reply.optJSONArray("actions"));
        FieldMicService a = FieldMicService.instance;
        if (a != null) a.draw(marks);
        String words = reply.optString("answer", "").trim();
        if (!actions.isEmpty()) {
            gate.hold(actions, System.currentTimeMillis());
            words += " Say do it, and I will.";
        }
        voice.say(words.isEmpty() ? "I got no answer." : words);
    }

    boolean acting() {
        return acting;
    }

    private static String deed(String risk) {
        return "outside".equals(risk) ? "reach outside the house" : risk + " something";
    }

    /** "do it" or "yes": runs what is held. False when nothing was held, so the words mean something else. */
    boolean word(Voice.Command c) {
        long now = System.currentTimeMillis();
        if (!gate.waiting(now)) return false;
        List<Marks.Action> todo = gate.word(c, gate.awaitingYes() ? "" : worst(), now);
        if (todo.isEmpty()) {
            if (gate.awaitingYes()) voice.say("That would " + deed(worst()) + ". Say yes to do it.");
            return true;
        }
        acting = true;
        step(todo, 0, ++run, c == Voice.Command.YES);
        return true;
    }

    private String worst() {
        FieldMicService a = FieldMicService.instance;
        Point s = PointerOverlay.screen(home);
        for (Marks.Action x : gate.held()) {
            String control = a != null && "click".equals(x.what) ? a.controlAt(Marks.px(x.x, s.x), Marks.px(x.y, s.y)) : "";
            String risk = Walls.risk(control + " " + x.label, x.risk);
            if (!risk.isEmpty()) return risk;
        }
        return "";
    }

    /** One action: the walls, its mark, a moment for him to say stop, then the touch. */
    private void step(List<Marks.Action> todo, int i, int mine, boolean yes) {
        if (mine != run) return;
        FieldMicService a = FieldMicService.instance;
        if (a == null || i >= todo.size()) {
            acting = false;
            if (a != null) {
                a.clearMarks();
                voice.say(Prefs.lang(home).equals("sv") ? "Klart." : "Done.");
            }
            return;
        }
        Marks.Action x = todo.get(i);
        String no = wall(a.screen());
        if (no != null) {
            stop();
            voice.say(no);
            return;
        }
        Point s = PointerOverlay.screen(home);
        int px = Marks.px(x.x, s.x), py = Marks.px(x.y, s.y);
        String risk = Walls.risk(("click".equals(x.what) ? a.controlAt(px, py) : "") + " " + x.label, x.risk);
        if ("signin".equals(risk)) {
            stop();
            voice.say("That would sign in. That one is yours.");
            return;
        }
        if (!risk.isEmpty() && !yes) {
            stop();
            voice.say("I stop here: the next step would " + deed(risk) + ". Ask me again and say yes.");
            return;
        }
        a.draw(java.util.Collections.singletonList(new Marks.Mark("click".equals(x.what) ? "box" : "label",
                Math.max(0, x.x - 30), Math.max(0, x.y - 15), Math.min(Marks.GRID, x.x + 30), Math.min(Marks.GRID, x.y + 15),
                x.label.isEmpty() ? x.what : x.label)));
        main.postDelayed(() -> {
            if (mine != run) return;
            a.clearMarks();
            if (!a.perform(x, px, py)) {
                stop();
                voice.say("That step did not work, so I stopped.");
                return;
            }
            android.util.Log.i("rodd.act", x.what + " " + x.label);     // what was done, never the screen
            main.postDelayed(() -> step(todo, i + 1, mine, yes), STEP_MS);
        }, STEP_MS);
    }
}
