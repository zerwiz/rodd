package org.zerwiz.rodd;

import android.graphics.Point;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Skydive on the phone (plan 433): a question, one still, the walls, Rödd's own /api/see door and marks on the
 * screen; on "do it", one step at a time as skydive/core/act.mjs does it: look, show, touch, look again. Every wall
 * runs on the phone, before anything leaves and again before each touch. Main thread; the road runs on one worker.
 */
final class Pilot {

    interface Voiceover {
        void say(String words);
    }

    private static final long SHOW_MS = 900;      // the mark stays this long before the touch: time to say stop
    private static final long SETTLE_MS = 700;    // the screen after a touch, before it is looked at again
    private static final long CLEAR_MS = 150;     // the marks leave the screen before a picture is taken
    private static final int MAX_STEPS = 8;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService road = Executors.newSingleThreadExecutor();
    private final Gate gate = new Gate();
    private final String session = UUID.randomUUID().toString();
    private final ListenService home;
    private final Voiceover voice;
    private int run;          // "stop" raises it; anything from an older run is dropped
    private boolean acting;
    private JSONArray history = new JSONArray();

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

    boolean acting() {
        return acting;
    }

    /** A question: answered and pointed at, never acted on. */
    void ask(String question) {
        stop();
        gate.asked(question, System.currentTimeMillis());
        final int mine = run;
        send(question, Voice.wantsPointing(question), false, null, mine, (reply, screen) -> {
            FieldMicService a = FieldMicService.instance;
            if (a != null) a.draw(Marks.marks(reply.optJSONArray("marks")));
            String words = reply.optString("answer", "").trim();
            voice.say(words.isEmpty() ? "I got no answer." : words);
        });
    }

    /** "do it" or "yes": starts the errand, or lets the held step run. False when the words mean something else. */
    boolean word(Voice.Command c) {
        switch (gate.word(c, System.currentTimeMillis())) {
            case START:
                acting = true;
                history = new JSONArray();
                look(gate.goal(), ++run);
                return true;
            case APPROVED:
                acting = true;
                Marks.Action held = gate.take();
                FieldMicService a = FieldMicService.instance;
                if (held != null && a != null) show(gate.goal(), held, a.front(), ++run);
                return true;
            default:
                return false;
        }
    }

    /** The next step, from a fresh picture. */
    private void look(String goal, int mine) {
        if (mine != run) return;
        if (history.length() >= MAX_STEPS) {
            finish("I have taken as many steps as one request allows. Say go on if you want more.");
            return;
        }
        send(goal, false, true, history, mine, (reply, screen) -> {
            Marks.Action step = Marks.action(reply.optJSONObject("action"));
            if (reply.optBoolean("done") || step == null) {
                String words = reply.optString("answer", "").trim();
                finish(words.isEmpty() ? "Done." : words);
                return;
            }
            show(goal, step, screen.pkg, mine);
        });
    }

    /** Judge the step, mark it, give him a moment, check the walls again, then touch. */
    private void show(String goal, Marks.Action x, String seenIn, int mine) {
        FieldMicService a = FieldMicService.instance;
        if (mine != run || a == null) return;
        Point s = PointerOverlay.screen(home);
        int px = Marks.px(x.x, s.x), py = Marks.px(x.y, s.y);
        String risk = Walls.risk(x, "click".equals(x.what) ? a.controlAt(px, py) : "", goal, seenIn);
        String name = x.label.isEmpty() ? x.what : x.label;
        if ("signin".equals(risk)) {
            finish("That would sign you in, so it is yours to do.");
            return;
        }
        boolean click = "click".equals(x.what);
        a.draw(Collections.singletonList(new Marks.Mark(click ? "box" : "label",
                Math.max(0, x.x - 30), Math.max(0, x.y - 15), Math.min(Marks.GRID, x.x + 30),
                Math.min(Marks.GRID, x.y + 15), name)));
        boolean yes = gate.spend();        // a yes covers this one step only
        if (!risk.isEmpty() && !yes) {
            gate.hold(x, System.currentTimeMillis());
            acting = false;
            voice.say("That step would " + deed(risk) + ": " + name + ". Shall I?");
            return;
        }
        main.postDelayed(() -> {
            if (mine != run) return;
            a.clearMarks();
            FieldMicService.Screen now = a.screen();
            String no = wall(now);
            if (no != null) {
                finish(no);
                return;
            }
            if (!now.pkg.equals(seenIn)) {        // what she saw is gone: look again
                history.put(skipped());
                look(goal, mine);
                return;
            }
            if (!a.perform(x, px, py)) {
                finish("That step did not work, so I stopped.");
                return;
            }
            history.put(x.raw);
            android.util.Log.i("rodd.act", x.what + " " + x.label);     // what was done, never the screen
            main.postDelayed(() -> look(goal, mine), SETTLE_MS);
        }, SHOW_MS);
    }

    private static JSONObject skipped() {
        try {
            return new JSONObject().put("do", "skipped").put("why", "the window changed");
        } catch (JSONException e) {
            return new JSONObject();
        }
    }

    private void finish(String words) {
        stop();
        voice.say(words);
    }

    private static String deed(String risk) {
        switch (risk) {
            case "send": return "send something";
            case "delete": return "delete something";
            case "pay": return "spend money";
            case "shell": return "run something in a terminal";
            default: return "reach outside the house";
        }
    }

    private interface Reply {
        void got(JSONObject reply, FieldMicService.Screen screen);
    }

    /** Walls, a picture with the secrets blacked out, and the question to Rödd's door. */
    private void send(String question, boolean point, boolean act, JSONArray taken, int mine, Reply then) {
        FieldMicService a = FieldMicService.instance;
        if (a == null) {
            finish("Turn on Rödd in Accessibility first. Without it I cannot tell what is on the screen.");
            return;
        }
        a.clearMarks();
        main.postDelayed(() -> {
            if (mine != run) return;
            final String lang = Prefs.lang(home);
            FieldMicService.Screen screen = a.screen();
            String no = wall(screen);
            if (no != null) {
                finish(no);
                return;
            }
            ScreenService see = ScreenService.instance;
            ScreenService.Frame frame = see == null ? null : see.frame(screen.blank);
            if (frame == null) {
                finish("I cannot see the screen yet. Tap Let her see in my notification.");
                return;
            }
            final String cookie = House.cookie();
            final JSONObject body = new JSONObject();
            try {
                JSONObject window = new JSONObject().put("app", screen.pkg).put("title", screen.label);
                body.put("session", session).put("question", question).put("point", point).put("act", act)
                        .put("context", new JSONObject().put("active", window)
                                .put("windows", new JSONArray().put(window))
                                .put("passwordFocused", false).put("tree", screen.tree))
                        .put("frame", new JSONObject().put("mime", "image/jpeg").put("data", frame.data)
                                .put("width", frame.width).put("height", frame.height));
                if (taken != null) body.put("history", new JSONArray(taken.toString()));
            } catch (JSONException e) {
                return;
            }
            road.execute(() -> {
                JSONObject reply = null;
                String failed = null;
                try {
                    reply = House.postJson("/api/see", body, cookie, 45000);
                } catch (IOException e) {
                    failed = ("sv".equals(lang) ? "Rödd svarar inte just nu. " : "Rödd is not answering. ")
                            + e.getMessage();
                }
                final JSONObject r = reply;
                final String why = failed;
                main.post(() -> {
                    if (mine != run) return;
                    if (r == null) finish(why);
                    else then.got(r, screen);
                });
            });
        }, CLEAR_MS);
    }
}
