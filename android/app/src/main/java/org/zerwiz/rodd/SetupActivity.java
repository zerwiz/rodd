package org.zerwiz.rodd;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * The first-run screen for Rödd's phone powers (plan 420 phase 2): it sends him to each switch Android
 * wants turned on, says in plain words why, shows which are already on, and gives him a field to try the
 * microphone in. It opens once by itself after install, and from the menu after that.
 */
public class SetupActivity extends Activity {

    private static final int ASK = 21;
    static final String EXTRA_START = "start_ear";

    private LinearLayout list;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        Prefs.markSetupSeen(this);
        setTitle("Rödd's phone powers");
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

    /** The always-on ear, the screen and the walls (plan 433). */
    private void alwaysOn() {
        heading("Always on: Hey Vár");
        text("Rödd waits for \"Hey Vár\". Until then no sound leaves the phone. Awake, she writes what you say on "
           + "your own Rödd host. Say \"record this\", \"go to sleep\" or \"stop listening\". A notification and "
           + "Android's green dot show whenever she listens. Recording others? Tell them.");
        button(ListenService.instance == null ? "Turn her on" : "Turn her off", v -> {
            if (ListenService.instance == null) {
                turnOn();
            } else {
                Prefs.setAlwaysOn(this, false);
                startService(new Intent(this, ListenService.class).setAction(ListenService.ACTION_QUIT));
            }
            v.postDelayed(this::draw, 600);
        });
        button("Let her see the screen", v -> startActivity(new Intent(this, SeeActivity.class)));
        button(Prefs.floatMic(this) ? "Floating microphone: on" : "Floating microphone: off", v -> {
            Prefs.setFloatMic(this, !Prefs.floatMic(this));
            draw();
        });
        text("Banking, password and authenticator apps are always left alone. More apps to leave alone, "
           + "one name per line:");
        EditText deny = new EditText(this);
        deny.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        deny.setText(Prefs.deny(this));
        deny.setOnFocusChangeListener((v, has) -> {
            if (!has) Prefs.setDeny(this, deny.getText().toString());
        });
        list.addView(deny);
        button("Save the list", v -> Prefs.setDeny(this, deny.getText().toString()));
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

    private void draw() {
        ScrollView scroll = new ScrollView(this);
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(dp(20), dp(16), dp(20), dp(32));
        scroll.addView(list);

        heading("Rödd's phone powers");
        text("A small microphone appears beside any text field you tap, in any app. Tap it, speak, and the "
           + "words are typed in while you talk. Android asks for a few switches first; each is one tap away.");

        alwaysOn();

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

        heading("The language you speak");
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

        heading("Voice to text");
        android.widget.CheckBox house = new android.widget.CheckBox(this);
        house.setText("Use the house voice first (whisper on Rödd's own host)");
        house.setTextColor(getColor(R.color.bone));
        house.setChecked(Prefs.houseFirst(this));
        house.setOnCheckedChangeListener((b, on) -> Prefs.setHouseFirst(this, on));
        list.addView(house);
        text("Off (the fastest): the phone's own recogniser hears you, on the phone itself when it can, and the "
           + "words appear while you speak. The house voice takes over by itself when the phone cannot serve "
           + "the language or the moment; it writes phrase by phrase, and needs Rödd to be signed in here.");

        heading("Try it here");
        EditText field = new EditText(this);
        field.setHint("Tap here, then the microphone");
        field.setHintTextColor(getColor(R.color.bone_dim));
        field.setTextColor(getColor(R.color.bone));
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                         | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        field.setMinLines(2);
        list.addView(field, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                                                          ViewGroup.LayoutParams.WRAP_CONTENT));
        if (!(mic && overlay && service)) {
            text("The microphone appears here once all three switches above are on.");
        }

        heading("Help me");
        text("Rödd looks at your screen and listens, and tells you aloud what is there and what to tap. Android "
           + "asks your consent every time, shows that the screen is shared, and the notification has a Stop "
           + "button. The screen goes only to Rödd's own host, is kept only in its memory, and is forgotten "
           + "when you stop. Also on Rödd's icon: long-press it, then Help me.");
        button(HelpService.running ? "Stop Help me" : "Help me: share my screen with Rödd",
               v -> startActivity(new Intent(this, HelpActivity.class)));

        button("Done: open Rödd", v -> {
            startActivity(new Intent(this, MainActivity.class));
            finish();
        });

        setContentView(scroll);
    }

    private void heading(String s) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(20);
        t.setTextColor(getColor(R.color.bronze));
        t.setPadding(0, dp(18), 0, dp(6));
        list.addView(t);
    }

    private void text(String s) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(15);
        t.setTextColor(getColor(R.color.bone_dim));
        t.setLineSpacing(0, 1.2f);
        t.setPadding(0, dp(2), 0, dp(6));
        list.addView(t);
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
