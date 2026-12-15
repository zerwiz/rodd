package org.zerwiz.rodd;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.os.PowerManager;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.Switch;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * Rödd's settings on the phone (plan 420 phases 2 to 4, reworked 2026-12-15). The page's own settings are the
 * desktop's: a server address, a noise gate, speakers, a model picker. None of that belongs on a phone, so the
 * app opens this screen instead of the page's settings, and it shows only what the phone can do:
 * the ears, the voice, the wake word, Skydive and Help me, the microphone bubble, notifications, and battery
 * and always-on. Every row is one large touch target. The desktop's settings are not changed.
 */
public class SetupActivity extends Activity {

    private static final int ASK = 21;
    static final String EXTRA_START = "start_ear";

    private LinearLayout list;
    private Speaker speaker;
    private TextView houseStatus;
    private TextView sayLine;
    private Spinner picker;
    private List<HouseSpeech.Pick> picks = new ArrayList<>();
    private boolean askedHouse;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        Prefs.markSetupSeen(this);
        setTitle("Rödd settings");
        speaker = new Speaker(this, new Speaker.Listener() {
            @Override public void onDone() {}
            @Override public void onLine(String line) { runOnUiThread(() -> showSay(line)); }
        });
    }

    @Override
    protected void onDestroy() {
        if (speaker != null) {
            speaker.shutdown();
        }
        super.onDestroy();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);      // the boot notice tapped while this screen is already up
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (getIntent().getBooleanExtra(EXTRA_START, false)) {
            getIntent().removeExtra(EXTRA_START);
            turnOn();
        }
        draw();     // a switch turned on in Settings shows as on when he comes back
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    // ---- the screen ---------------------------------------------------------------------------

    private void draw() {
        ScrollView scroll = new ScrollView(this);
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(dp(20), dp(16), dp(20), dp(40));
        scroll.addView(list);

        heading("Rödd settings");
        text("Only what this phone can do. Rödd's other settings (server, speakers, noise gate) live on the "
           + "desktop.");

        language();
        ears();
        voice();
        wakeWord();
        skydive();
        bubble();
        notifications();
        battery();

        button("Done: open Rödd", v -> {
            startActivity(new Intent(this, MainActivity.class));
            finish();
        });

        setContentView(scroll);
    }

    private void language() {
        heading("Language");
        RadioGroup langs = new RadioGroup(this);
        langs.setOrientation(LinearLayout.HORIZONTAL);
        RadioButton sv = radio("Svenska");
        RadioButton en = radio("English");
        langs.addView(sv);
        langs.addView(en);
        (("sv".equals(Prefs.lang(this))) ? sv : en).setChecked(true);
        langs.setOnCheckedChangeListener((g, id) -> Prefs.setLang(this, id == sv.getId() ? "sv" : "en"));
        list.addView(langs);
        text("Long-press the microphone to switch, any time.");
    }

    /** Ears: who turns your voice into words. */
    private void ears() {
        heading("Ears: how Rödd hears you");
        String now = Prefs.ear(this);
        RadioGroup g = new RadioGroup(this);
        g.setOrientation(LinearLayout.VERTICAL);
        RadioButton auto = radio("Automatic: the phone first, the house when it cannot");
        RadioButton device = radio("On this phone only (private, no network)");
        RadioButton online = radio("The phone's online recogniser");
        RadioButton house = radio("The house: Whisper on Rödd's own host");
        for (RadioButton r : new RadioButton[] { auto, device, online, house }) {
            r.setMinHeight(dp(56));
            g.addView(r);
        }
        (Ears.HOUSE.equals(now) ? house : Ears.ONLINE.equals(now) ? online
                : Ears.DEVICE.equals(now) ? device : auto).setChecked(true);
        g.setOnCheckedChangeListener((grp, id) -> Prefs.setEar(this,
                id == house.getId() ? Ears.HOUSE : id == online.getId() ? Ears.ONLINE
                        : id == device.getId() ? Ears.DEVICE : Ears.AUTO));
        list.addView(g);
        text("A choice the phone cannot serve falls to the next one down, so there is always an ear. The house "
           + "writes phrase by phrase and needs Rödd to be signed in here.");
    }

    /** Voice: who speaks the answers. */
    private void voice() {
        heading("Voice: how Rödd speaks");
        boolean phone = HouseSpeech.PHONE.equals(Prefs.speech(this));
        RadioGroup g = new RadioGroup(this);
        g.setOrientation(LinearLayout.VERTICAL);
        RadioButton house = radio("The house voice (Kokoro on Rödd's host)");
        RadioButton own = radio("This phone's own voice");
        house.setMinHeight(dp(56));
        own.setMinHeight(dp(56));
        g.addView(house);
        g.addView(own);
        (phone ? own : house).setChecked(true);
        g.setOnCheckedChangeListener((grp, id) -> {
            Prefs.setSpeech(this, id == own.getId() ? HouseSpeech.PHONE : HouseSpeech.HOUSE);
            if (picker != null) {
                picker.setEnabled(id != own.getId());
            }
        });
        list.addView(g);

        houseStatus = text(askedHouse ? houseStatusLine() : "Asking the house for its voices…");
        picker = new Spinner(this);
        picker.setMinimumHeight(dp(56));
        picker.setEnabled(!phone);
        list.addView(picker);
        fillPicker();
        button("Hear it", v -> {
            String lang = Prefs.lang(this);
            showSay(null);
            speaker.speak("sv".equals(lang) ? "Det här är Rödds röst." : "This is Rödd's voice, speaking.", lang);
        });
        sayLine = text("");
        showSay(null);
        text("When the house cannot be reached, the phone's own voice speaks and a line here says so. The house "
           + "has no Swedish voice, so Swedish answers are spoken by the phone.");
        if (!askedHouse) {
            askedHouse = true;
            new Thread(() -> {
                String cookie = cookieNow();
                String json = null;
                String why = null;
                try {
                    json = House.get("/api/speak/voices", cookie, 8000);
                } catch (java.io.IOException e) {
                    why = e.getMessage();
                }
                final String j = json, w = why;
                runOnUiThread(() -> {
                    picks = j == null ? new ArrayList<>() : HouseSpeech.voices(j);
                    houseReach = j != null;
                    houseWhy = w;
                    if (houseStatus != null) {
                        houseStatus.setText(houseStatusLine());
                    }
                    fillPicker();
                });
            }).start();
        }
    }

    private boolean houseReach;
    private String houseWhy;

    private String houseStatusLine() {
        return houseReach ? "The house voice is ready (" + picks.size() + " voices)."
                          : HouseSpeech.fallbackLine(houseWhy);
    }

    private String cookieNow() {
        // the cookie jar is read on the main thread; this runs once from onResume's draw via a thread, so ask
        // the window's jar through a small post and wait for it
        final String[] out = { "" };
        final java.util.concurrent.CountDownLatch latch = new java.util.concurrent.CountDownLatch(1);
        runOnUiThread(() -> {
            out[0] = House.cookie();
            latch.countDown();
        });
        try {
            latch.await(2, java.util.concurrent.TimeUnit.SECONDS);
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        }
        return out[0];
    }

    private void fillPicker() {
        if (picker == null) {
            return;
        }
        List<String> labels = new ArrayList<>();
        labels.add("The host's own choice");
        int at = 0;
        String saved = Prefs.houseVoice(this);
        for (int i = 0; i < picks.size(); i++) {
            labels.add(picks.get(i).label);
            if (picks.get(i).id.equals(saved)) {
                at = i + 1;
            }
        }
        picker.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, labels));
        picker.setSelection(at, false);
        picker.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parent, View view, int pos, long id) {
                Prefs.setHouseVoice(SetupActivity.this, pos == 0 ? "" : picks.get(pos - 1).id);
            }
            @Override public void onNothingSelected(AdapterView<?> parent) {}
        });
    }

    private void showSay(String line) {
        if (sayLine != null) {
            sayLine.setText(line == null ? "" : line);
            sayLine.setVisibility(line == null || line.isEmpty() ? View.GONE : View.VISIBLE);
        }
    }

    /** The wake word: "Hey Vár", the always-on ear. */
    private void wakeWord() {
        heading("Wake word: Hey Vár");
        text("Rödd waits for \"Hey Vár\". Until then no sound leaves the phone. Awake, she writes what you say on "
           + "your own Rödd host. Say \"record this\", \"go to sleep\" or \"stop listening\". A notification and "
           + "Android's green dot show whenever she listens. Recording others? Tell them.");
        boolean on = ListenService.instance != null;
        toggle("Always listening for Hey Vár", on, (b, want) -> {
            if (want) {
                turnOn();
            } else {
                Prefs.setAlwaysOn(this, false);
                startService(new Intent(this, ListenService.class).setAction(ListenService.ACTION_QUIT));
            }
            b.postDelayed(this::draw, 700);
        });
    }

    /** Skydive and Help me: Rödd sees the screen. */
    private void skydive() {
        heading("Skydive and Help me");
        text("Rödd looks at your screen and listens, and tells you aloud what is there and what to tap. Android "
           + "asks your consent every time, shows that the screen is shared, and the notification has a Stop "
           + "button. The screen goes only to Rödd's own host, is kept only in its memory, and is forgotten "
           + "when you stop.");
        button(HelpService.running ? "Stop Help me" : "Help me: share my screen with Rödd",
               v -> startActivity(new Intent(this, HelpActivity.class)));
        button("Skydive: let her see and point", v -> startActivity(new Intent(this, SeeActivity.class)));
        text("Banking, password and authenticator apps are always left alone. More apps to leave alone, "
           + "one name per line:");
        EditText deny = new EditText(this);
        deny.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        deny.setText(Prefs.deny(this));
        deny.setMinHeight(dp(56));
        deny.setOnFocusChangeListener((v, has) -> {
            if (!has) Prefs.setDeny(this, deny.getText().toString());
        });
        list.addView(deny);
        button("Save the list", v -> Prefs.setDeny(this, deny.getText().toString()));
    }

    /** The microphone bubble beside every text field. */
    private void bubble() {
        heading("Microphone bubble");
        text("A small microphone appears beside any text field you tap, in any app. Tap it, speak, and the "
           + "words are typed in while you talk. Android asks for three switches first; each is one tap away.");
        toggle("Floating microphone", Prefs.floatMic(this), (b, want) -> Prefs.setFloatMic(this, want));

        boolean mic = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
        boolean overlay = Settings.canDrawOverlays(this);
        boolean service = FieldMicService.on();

        step(1, "The microphone", mic,
             "Rödd hears you only after you tap its microphone.",
             "Allow the microphone", v -> requestPermissions(new String[] { Manifest.permission.RECORD_AUDIO }, ASK));
        step(2, "Display over other apps", overlay,
             "Lets the little microphone sit on top of the app you are typing in.",
             "Open the switch", v -> open(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                                       Uri.parse("package:" + getPackageName()))));
        step(3, "Rödd in Accessibility", service,
             "Lets Rödd see which text field you tapped and type your words into it. "
           + "On a Samsung: Installed apps → Rödd → turn it on.\n\n"
           + "If the switch is grey (\"Restricted setting\"): open App info below, tap ⋮ at the top right, "
           + "choose \"Allow restricted settings\", then come back and turn Rödd on.",
             "Open Accessibility", v -> open(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));
        if (!service) {
            button("Open App info (for a grey switch)", v -> open(new Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName()))));
        }
        EditText field = new EditText(this);
        field.setHint("Try it: tap here, then the microphone");
        field.setHintTextColor(getColor(R.color.bone_dim));
        field.setTextColor(getColor(R.color.bone));
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                         | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        field.setMinLines(2);
        list.addView(field, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                                                          ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    private void notifications() {
        heading("Notifications");
        boolean allowed = Build.VERSION.SDK_INT < 33
                || checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED;
        text(allowed ? "On. Rödd's notification shows when she listens or sees the screen, and has the Stop button."
                     : "Off. Without it Android may hide the notice that shows Rödd is listening.");
        button(allowed ? "Open Rödd's notification settings" : "Allow notifications", v -> {
            if (!allowed) {
                requestPermissions(new String[] { Manifest.permission.POST_NOTIFICATIONS }, ASK);
            } else {
                open(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                        .putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName()));
            }
        });
    }

    private void battery() {
        heading("Battery and always-on");
        PowerManager pm = getSystemService(PowerManager.class);
        boolean free = pm != null && pm.isIgnoringBatteryOptimizations(getPackageName());
        text(free ? "Rödd is exempt from battery saving, so the always-on ear keeps listening with the screen off."
                  : "Android may stop the always-on ear to save battery. Exempt Rödd so she keeps listening with "
                  + "the screen off (a little more battery).");
        button(free ? "Battery settings" : "Exempt Rödd from battery saving", v -> open(new Intent(
                Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)));
        toggle("Turn the always-on ear back on after a restart", Prefs.alwaysOn(this),
               (b, want) -> Prefs.setAlwaysOn(this, want));
    }

    private void turnOn() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED
                || Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(Build.VERSION.SDK_INT >= 33
                    ? new String[] { Manifest.permission.RECORD_AUDIO, Manifest.permission.POST_NOTIFICATIONS }
                    : new String[] { Manifest.permission.RECORD_AUDIO }, ASK);
            return;
        }
        Prefs.setAlwaysOn(this, true);
        ListenService.start(this);
    }

    private void heading(String s) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(20);
        t.setTextColor(getColor(R.color.bronze));
        t.setPadding(0, dp(18), 0, dp(6));
        list.addView(t);
    }

    private TextView text(String s) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(15);
        t.setTextColor(getColor(R.color.bone_dim));
        t.setLineSpacing(0, 1.2f);
        t.setPadding(0, dp(2), 0, dp(6));
        list.addView(t);
        return t;
    }

    /** One on/off row, a large touch target. */
    private void toggle(String label, boolean on, java.util.function.BiConsumer<Switch, Boolean> changed) {
        Switch sw = new Switch(this);
        sw.setText(label);
        sw.setTextSize(17);
        sw.setTextColor(getColor(R.color.bone));
        sw.setMinHeight(dp(56));
        sw.setPadding(0, dp(8), 0, dp(8));
        sw.setChecked(on);
        sw.setOnCheckedChangeListener((b, want) -> changed.accept(sw, want));
        list.addView(sw);
    }

    private void step(int n, String title, boolean done, String why, String action, View.OnClickListener go) {
        TextView t = new TextView(this);
        t.setText((done ? "✓  " : n + ".  ") + title + (done ? "  (on)" : ""));
        t.setTextSize(17);
        t.setTextColor(getColor(done ? R.color.bronze : R.color.bone));
        t.setPadding(0, dp(14), 0, dp(2));
        list.addView(t);
        text(why);
        if (!done) {
            button(action, go);
        }
    }

    private void button(String label, View.OnClickListener go) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setGravity(Gravity.CENTER);
        b.setMinHeight(dp(56));
        b.setTextSize(16);
        b.setOnClickListener(go);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(4);
        list.addView(b, lp);
    }

    private RadioButton radio(String label) {
        RadioButton r = new RadioButton(this);
        r.setId(View.generateViewId());
        r.setText(label);
        r.setTextColor(getColor(R.color.bone));
        r.setTextSize(16);
        r.setMinHeight(dp(48));
        r.setPadding(dp(4), 0, dp(24), 0);
        return r;
    }

    private void open(Intent i) {
        try {
            startActivity(i);
        } catch (RuntimeException e) {
            startActivity(new Intent(Settings.ACTION_SETTINGS));
        }
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] permissions, int[] granted) {
        draw();
        if (code == ASK && Build.VERSION.SDK_INT >= 23 && granted.length > 0
                && granted[0] != PackageManager.PERMISSION_GRANTED
                && !shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO)) {
            open(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName())));
        }
    }
}
