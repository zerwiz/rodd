package org.zerwiz.rodd;

import android.accessibilityservice.AccessibilityService;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Point;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.WindowManager;

import java.util.Collections;
import java.util.List;

/**
 * Rödd's finger on the screen: boxes, arrows and labels over other apps, click-through, at the frame's own
 * 0..1000 coordinates. It is an accessibility overlay, so touches pass through untouched. Main thread only.
 */
final class PointerOverlay {

    private static final long FADE_MS = 12_000;

    private final AccessibilityService service;
    private final WindowManager wm;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable fade = this::clear;
    private Layer layer;

    PointerOverlay(AccessibilityService service) {
        this.service = service;
        this.wm = service.getSystemService(WindowManager.class);
    }

    /** The whole display in pixels, the space the screen frames are taken in. */
    static Point screen(Context c) {
        Point p = new Point();
        c.getSystemService(android.hardware.display.DisplayManager.class)
                .getDisplay(android.view.Display.DEFAULT_DISPLAY).getRealSize(p);
        return p;
    }

    boolean showing() {
        return layer != null;
    }

    void draw(List<Marks.Mark> marks) {
        clear();
        if (marks.isEmpty()) return;
        layer = new Layer(service, marks);
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        if (android.os.Build.VERSION.SDK_INT >= 28) {
            lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        }
        lp.setTitle("Rödd pointer");
        try {
            wm.addView(layer, lp);
        } catch (RuntimeException e) {
            layer = null;
        }
        main.postDelayed(fade, FADE_MS);
    }

    void clear() {
        main.removeCallbacks(fade);
        if (layer != null) {
            try {
                wm.removeViewImmediate(layer);
            } catch (RuntimeException ignored) {
                // already gone with its window
            }
            layer = null;
        }
    }

    private static final class Layer extends View {
        private final List<Marks.Mark> marks;
        private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint word = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint back = new Paint();
        private final float d;

        Layer(Context c, List<Marks.Mark> marks) {
            super(c);
            this.marks = Collections.unmodifiableList(marks);
            d = c.getResources().getDisplayMetrics().density;
            line.setColor(Color.rgb(226, 154, 62));
            line.setStyle(Paint.Style.STROKE);
            line.setStrokeWidth(4 * d);
            word.setColor(Color.WHITE);
            word.setTextSize(15 * d);
            back.setColor(Color.argb(220, 25, 23, 20));
        }

        @Override
        protected void onDraw(Canvas canvas) {
            Point s = screen(getContext());
            int[] at = new int[2];
            getLocationOnScreen(at);
            canvas.translate(-at[0], -at[1]);
            for (Marks.Mark m : marks) {
                float x1 = Marks.px(m.x1, s.x), y1 = Marks.px(m.y1, s.y), x2 = Marks.px(m.x2, s.x), y2 = Marks.px(m.y2, s.y);
                if ("box".equals(m.type)) {
                    canvas.drawRoundRect(x1, y1, x2, y2, 8 * d, 8 * d, line);
                    tag(canvas, m.label, x1, y1 - 8 * d, s);
                } else if ("arrow".equals(m.type)) {
                    canvas.drawLine(x1, y1, x2, y2, line);
                    double a = Math.atan2(y2 - y1, x2 - x1);
                    for (double side : new double[] { 0.45, -0.45 }) {
                        canvas.drawLine(x2, y2, (float) (x2 - 18 * d * Math.cos(a + side)),
                                (float) (y2 - 18 * d * Math.sin(a + side)), line);
                    }
                    tag(canvas, m.label, x1, y1, s);
                } else {
                    tag(canvas, m.label, x1, y1, s);
                }
            }
        }

        private void tag(Canvas canvas, String text, float x, float y, Point s) {
            if (text.isEmpty()) return;
            float w = word.measureText(text), h = word.getTextSize();
            float left = Math.max(4, Math.min(x, s.x - w - 12 * d));
            float base = Math.max(h + 30 * d, y);
            canvas.drawRoundRect(left, base - h - 4 * d, left + w + 8 * d, base + 6 * d, 6 * d, 6 * d, back);
            canvas.drawText(text, left + 4 * d, base, word);
        }
    }
}
