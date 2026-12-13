package org.zerwiz.rodd;

import android.accessibilityservice.AccessibilityService;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

/**
 * The microphone on every text field (plan 420 phase 2).
 *
 * <p>When a text field in any app takes focus, a small bubble appears at its top right corner. A tap starts
 * dictation and the words stream into that field as he speaks; a second tap stops. A long press switches
 * between Swedish and English. The bubble never appears on a password field.
 *
 * <p>How the words go in, in order of preference: the field's own "set text" action (the words appear
 * while he speaks, at the cursor, keeping what was there); when a field refuses it, the finished words are
 * pasted; when even that is refused, they are left on the clipboard and he is told so.
 */
public class FieldMicService extends AccessibilityService {

    /** The running service, so the notification's Stop and the setup screen can reach it. */
    static FieldMicService instance;

    private final Handler main = new Handler(Looper.getMainLooper());
    private WindowManager wm;
    private FrameLayout bubble;
    private TextView langBadge;
    private WindowManager.LayoutParams lp;
    private boolean shown;

    /** The field being dictated into, and what it held around the cursor when dictation began. */
    private AccessibilityNodeInfo target;
    private String before = "";
    private String after = "";
    private String spoken = "";
    private boolean pasteOnly;
    private Dictation dictation;

    private final Runnable look = this::look;

    @Override
    protected void onServiceConnected() {
        instance = this;
        wm = getSystemService(WindowManager.class);
        MicService.channel(this);
    }

    @Override
    public boolean onUnbind(android.content.Intent intent) {
        hide(true);
        instance = null;
        return super.onUnbind(intent);
    }

    @Override
    public void onDestroy() {
        hide(true);
        instance = null;
        super.onDestroy();
    }

    @Override
    public void onInterrupt() {}

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        // Events arrive in bursts; one look after the burst settles is enough.
        main.removeCallbacks(look);
        main.postDelayed(look, 90);
    }

    // ---- noticing the field ------------------------------------------------------------------

    private void look() {
        if (listening()) {
            return;     // while he speaks the bubble stays where it is, even if focus wobbles
        }
        AccessibilityNodeInfo node = findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
        if (node == null || !node.isEditable() || node.isPassword()) {
            hide(false);
            return;
        }
        Rect r = new Rect();
        node.getBoundsInScreen(r);
        if (r.isEmpty()) {
            hide(false);
            return;
        }
        show(r);
    }

    // ---- the bubble --------------------------------------------------------------------------

    private boolean canDraw() {
        return Settings.canDrawOverlays(this);
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private void build() {
        int size = dp(44);
        bubble = new FrameLayout(this);
        bubble.setBackgroundResource(R.drawable.bubble);
        bubble.setElevation(dp(6));
        bubble.setContentDescription("Speak into this field");
        ImageView mic = new ImageView(this);
        mic.setImageResource(R.drawable.ic_mic);
        int pad = dp(10);
        mic.setPadding(pad, pad, pad, pad);
        bubble.addView(mic, new FrameLayout.LayoutParams(size, size));
        langBadge = new TextView(this);
        langBadge.setTextSize(9);
        langBadge.setTextColor(getColor(R.color.bone));
        langBadge.setBackgroundColor(getColor(R.color.stone));
        langBadge.setPadding(dp(3), 0, dp(3), 0);
        FrameLayout.LayoutParams badge = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.END);
        bubble.addView(langBadge, badge);

        bubble.setOnClickListener(v -> {
            if (listening()) {
                stopListening();
            } else {
                startListening();
            }
        });
        bubble.setOnLongClickListener(v -> {
            String next = Prefs.toggleLang(this);
            badge();
            Toast.makeText(this, "sv".equals(next) ? "Svenska" : "English", Toast.LENGTH_SHORT).show();
            return true;
        });

        lp = new WindowManager.LayoutParams(size, size,
                Build.VERSION.SDK_INT >= 26 ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                                            : WindowManager.LayoutParams.TYPE_PHONE,
                // Never focusable: the field keeps the keyboard and the cursor while the bubble is tapped.
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.START;
        lp.setTitle("Rödd microphone");
    }

    private void badge() {
        if (langBadge != null) {
            langBadge.setText("sv".equals(Prefs.lang(this)) ? "SV" : "EN");
        }
    }

    private void show(Rect field) {
        if (!canDraw()) {
            return;     // the setup screen says why; nothing is drawn without "display over other apps"
        }
        if (bubble == null) {
            build();
        }
        badge();
        DisplayMetrics dm = getResources().getDisplayMetrics();
        int size = lp.width;
        int gap = dp(4);
        int x = field.right - size - gap;
        int y = field.top - size - gap;                    // above the field's top right corner …
        if (y < dp(24)) {
            y = field.top + (field.height() - size) / 2;  // … or inside its right end when there is no room
        }
        lp.x = Math.max(0, Math.min(x, dm.widthPixels - size));
        lp.y = Math.max(0, Math.min(y, dm.heightPixels - size));
        try {
            if (shown) {
                wm.updateViewLayout(bubble, lp);
            } else {
                wm.addView(bubble, lp);
                shown = true;
            }
        } catch (RuntimeException e) {
            shown = false;
        }
    }

    private void hide(boolean evenWhileListening) {
        if (listening() && !evenWhileListening) {
            return;
        }
        if (evenWhileListening && dictation != null) {
            dictation.cancel();
            dictation = null;
            MicService.stop(this);
        }
        if (shown && bubble != null) {
            try {
                wm.removeView(bubble);
            } catch (RuntimeException ignored) {
                // already gone with its window
            }
        }
        shown = false;
    }

    private void live(boolean on) {
        if (bubble == null) {
            return;
        }
        bubble.setBackgroundResource(on ? R.drawable.bubble_live : R.drawable.bubble);
        bubble.setContentDescription(on ? "Listening. Tap to stop." : "Speak into this field");
        bubble.animate().cancel();
        if (on) {
            pulse();
        } else {
            bubble.setAlpha(1f);
        }
    }

    private void pulse() {
        if (bubble == null || !listening()) {
            return;
        }
        float to = bubble.getAlpha() > 0.8f ? 0.55f : 1f;
        bubble.animate().alpha(to).setDuration(450).withEndAction(this::pulse).start();
    }

    // ---- dictation into the field ------------------------------------------------------------

    boolean listening() {
        return dictation != null && dictation.running();
    }

    void startListening() {
        AccessibilityNodeInfo node = findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
        if (node == null || !node.isEditable() || node.isPassword()) {
            Toast.makeText(this, "Tap a text field first.", Toast.LENGTH_SHORT).show();
            return;
        }
        if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)
                != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            Toast.makeText(this, "Open Rödd once and allow the microphone.", Toast.LENGTH_LONG).show();
            return;
        }
        target = node;
        CharSequence cs = node.getText();
        String text = cs == null ? "" : cs.toString();
        if (Build.VERSION.SDK_INT >= 26 && node.isShowingHintText()) {
            text = "";    // the grey hint is not his text
        }
        int s = node.getTextSelectionStart();
        int e = node.getTextSelectionEnd();
        if (s < 0 || s > text.length()) s = text.length();
        if (e < s || e > text.length()) e = s;
        before = text.substring(0, s);
        after = text.substring(e);
        spoken = "";
        pasteOnly = false;

        MicService.start(this);
        dictation = new Dictation(this, Prefs.lang(this), false, new Dictation.Listener() {
            @Override public void onPartial(String words) {
                put(join(spoken, words), null);
            }
            @Override public void onPhrase(String words) {
                spoken = join(spoken, words);
                put(spoken, words);
            }
            @Override public void onEnd() {
                done();
            }
            @Override public void onError(String why) {
                Toast.makeText(FieldMicService.this, why, Toast.LENGTH_LONG).show();
            }
        });
        live(true);
        dictation.start();
    }

    void stopListening() {
        if (dictation != null) {
            dictation.stop();
        }
    }

    private void done() {
        dictation = null;
        target = null;
        MicService.stop(this);
        live(false);
        main.postDelayed(look, 150);
    }

    private static String join(String a, String b) {
        if (a.isEmpty()) return b;
        if (b.isEmpty()) return a;
        return a + " " + b;
    }

    /** The words as they should sit in the field: a space where one is missing, a capital after a full stop. */
    private String shaped(String words) {
        String w = words.trim();
        if (w.isEmpty()) return "";
        String b = before;
        boolean sentenceStart = b.trim().isEmpty() || b.trim().matches("(?s).*[.!?]$");
        if (sentenceStart) {
            w = Character.toUpperCase(w.charAt(0)) + w.substring(1);
        }
        if (!b.isEmpty() && !Character.isWhitespace(b.charAt(b.length() - 1))) {
            w = " " + w;
        }
        if (!after.isEmpty() && !Character.isWhitespace(after.charAt(0))) {
            w = w + " ";
        }
        return w;
    }

    /**
     * Put the words into the field: live while he speaks, or phrase by phrase when the field only takes a paste.
     *
     * @param words  everything said so far in this dictation, partial words included
     * @param phrase the phrase that just finished, or null while words are still partial
     */
    private void put(String words, String phrase) {
        if (target == null) {
            return;
        }
        String w = shaped(words);
        if (!pasteOnly) {
            target.refresh();
            Bundle args = new Bundle();
            args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, before + w + after);
            if (target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) {
                Bundle sel = new Bundle();
                int at = before.length() + w.length();
                sel.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, at);
                sel.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, at);
                target.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, sel);
                return;
            }
            pasteOnly = true;   // this field refuses to be set; its words go in once, by paste
        }
        if (phrase == null) {
            return;
        }
        String piece = words.equals(phrase) ? w : " " + phrase.trim();
        ClipboardManager cm = getSystemService(ClipboardManager.class);
        cm.setPrimaryClip(ClipData.newPlainText("Rödd", piece));
        target.refresh();
        if (!target.performAction(AccessibilityNodeInfo.ACTION_PASTE)) {
            Toast.makeText(this, "This field will not take the words. They are copied: long-press it and paste.",
                           Toast.LENGTH_LONG).show();
        }
    }

    // ---- what the setup screen asks -----------------------------------------------------------

    static boolean on() {
        return instance != null;
    }
}
