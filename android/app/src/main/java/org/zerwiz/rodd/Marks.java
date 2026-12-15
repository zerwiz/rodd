package org.zerwiz.rodd;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * The drawing commands and actions of Skydive mode, as skydive/core/PROTOCOL.md writes them: coordinates are
 * integers 0..1000 of the frame. Model output is untrusted: anything malformed is dropped. No Android.
 */
final class Marks {

    private Marks() {}

    static final int GRID = 1000;
    static final int MAX = 12;
    static final int MAX_ACTIONS = 8;

    /** A box or arrow (x1..y2), or a label (x1,y1 with text). */
    static final class Mark {
        final String type;
        final int x1, y1, x2, y2;
        final String label;
        Mark(String type, int x1, int y1, int x2, int y2, String label) {
            this.type = type; this.x1 = x1; this.y1 = y1; this.x2 = x2; this.y2 = y2; this.label = label;
        }
    }

    /** click, type, key or scroll. */
    static final class Action {
        final String what, text, label, risk;
        final int x, y, dy;
        Action(String what, int x, int y, int dy, String text, String label, String risk) {
            this.what = what; this.x = x; this.y = y; this.dy = dy; this.text = text; this.label = label; this.risk = risk;
        }
    }

    private static int num(JSONObject o, String key) {
        Object v = o.opt(key);
        if (!(v instanceof Number)) return -1;
        double d = ((Number) v).doubleValue();
        return Double.isNaN(d) ? -1 : (int) Math.round(Math.max(0, Math.min(GRID, d)));
    }

    private static String clean(String s, int max) {
        String t = s.replaceAll("[\\u0000-\\u001f]+", " ").trim();
        return t.length() > max ? t.substring(0, max) : t;
    }

    static List<Mark> marks(JSONArray list) {
        List<Mark> out = new ArrayList<>();
        for (int i = 0; list != null && i < list.length() && out.size() < MAX; i++) {
            JSONObject o = list.optJSONObject(i);
            if (o == null) continue;
            String type = o.optString("type");
            if ("label".equals(type)) {
                int x = num(o, "x"), y = num(o, "y");
                String t = clean(o.optString("text", o.optString("label")), 80);
                if (x >= 0 && y >= 0 && !t.isEmpty()) out.add(new Mark(type, x, y, x, y, t));
            } else if ("box".equals(type) || "arrow".equals(type)) {
                int x1 = num(o, "x1"), y1 = num(o, "y1"), x2 = num(o, "x2"), y2 = num(o, "y2");
                if (x1 < 0 || y1 < 0 || x2 < 0 || y2 < 0) continue;
                if ("box".equals(type)) {
                    int a = Math.min(x1, x2), b = Math.max(x1, x2), c = Math.min(y1, y2), d = Math.max(y1, y2);
                    if (b - a < 2 || d - c < 2) continue;
                    x1 = a; x2 = b; y1 = c; y2 = d;
                }
                out.add(new Mark(type, x1, y1, x2, y2, clean(o.optString("label"), 80)));
            }
        }
        return out;
    }

    static List<Action> actions(JSONArray list) {
        List<Action> out = new ArrayList<>();
        for (int i = 0; list != null && i < list.length() && out.size() < MAX_ACTIONS; i++) {
            JSONObject o = list.optJSONObject(i);
            if (o == null) continue;
            String what = o.optString("do");
            int x = num(o, "x"), y = num(o, "y");
            String text = o.optString("text", o.optString("keys", ""));
            int dy = Math.max(-10, Math.min(10, o.optInt("dy", 0)));
            boolean ok = "click".equals(what) && x >= 0 && y >= 0
                    || "type".equals(what) && !text.isEmpty()
                    || "key".equals(what) && !text.isEmpty()
                    || "scroll".equals(what) && dy != 0;
            if (ok) {
                out.add(new Action(what, x < 0 ? GRID / 2 : x, y < 0 ? GRID / 2 : y, dy,
                        text.length() > 2000 ? text.substring(0, 2000) : text,
                        clean(o.optString("label"), 80), o.optString("risk", "")));
            }
        }
        return out;
    }

    static int px(int grid, int size) {
        return Math.round(grid / (float) GRID * size);
    }

    static int grid(int px, int size) {
        return size <= 0 ? 0 : Math.max(0, Math.min(GRID, Math.round(px * (float) GRID / size)));
    }
}
