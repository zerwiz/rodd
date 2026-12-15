package org.zerwiz.rodd;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.vosk.Model;
import org.vosk.Recognizer;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The always-on ear (plan 433): a foreground service of type microphone with its permanent notification.
 *
 * <p>Asleep, only the recogniser on the phone listens, for "Hey Vár"; no sound and no words leave. Awake, each
 * phrase goes to Rödd's own house voice to be written down and acted on. Off, the microphone is released and only
 * a tap turns it on again. The energy gate in {@link Vad} keeps the recogniser idle while the room is quiet.
 */
public class ListenService extends Service {

    static final String ACTION_WAKE = "org.zerwiz.rodd.WAKE";
    static final String ACTION_SLEEP = "org.zerwiz.rodd.SLEEP";
    static final String ACTION_OFF = "org.zerwiz.rodd.OFF";
    static final String ACTION_QUIT = "org.zerwiz.rodd.QUIT";
    static final String ACTION_STOP_RECORD = "org.zerwiz.rodd.STOP_RECORD";

    private static final String TAG = "rodd.listen";
    private static final String CHANNEL = "always";
    private static final int ID = 44;
    private static final long SLEEP_AFTER_MS = 5 * 60_000;
    private static final String UNSENT = "unsent-recording.json";

    static volatile ListenService instance;
    private static final Set<String> HOLDS = new HashSet<>();

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService road = Executors.newSingleThreadExecutor();
    private volatile Voice.State state = Voice.State.OFF;
    private volatile boolean recording;
    private volatile boolean speaking;
    private volatile Thread ear;
    private Model model;
    private Pilot pilot;
    private TextToSpeech tts;
    private boolean ttsReady;
    private final List<String> transcript = new ArrayList<>();
    private long recordStarted;
    private String note = "";

    /** Another part of the app needs the microphone (the field bubble, Help me): let go, and take it back after. */
    static void hold(String who, boolean on) {
        synchronized (HOLDS) {
            if (on) HOLDS.add(who);
            else HOLDS.remove(who);
        }
    }

    private static boolean held() {
        synchronized (HOLDS) {
            return !HOLDS.isEmpty();
        }
    }

    static void refresh() {
        ListenService s = instance;
        if (s != null) s.main.post(s::show);
    }

    static void start(Context c) {
        Intent i = new Intent(c, ListenService.class).setAction(ACTION_SLEEP);
        if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i);
        else c.startService(i);
    }

    boolean inCall() {
        int mode = getSystemService(AudioManager.class).getMode();
        return mode == AudioManager.MODE_IN_CALL || mode == AudioManager.MODE_IN_COMMUNICATION;
    }

    // ---- life ---------------------------------------------------------------------------------

    @Override
    public void onCreate() {
        super.onCreate();
        instance = this;
        pilot = new Pilot(this, this::say);
        tts = new TextToSpeech(this, status -> {
            ttsReady = status == TextToSpeech.SUCCESS;
            if (!ttsReady) return;
            tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                @Override public void onStart(String id) { speaking = true; }
                @Override public void onDone(String id) { speaking = false; }
                @Override public void onError(String id) { speaking = false; }
                @Override public void onStop(String id, boolean interrupted) { speaking = false; }
            });
        });
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent == null ? ACTION_SLEEP : String.valueOf(intent.getAction());
        if (!foreground()) {
            stopSelf();
            return START_NOT_STICKY;
        }
        switch (action) {
            case ACTION_WAKE: to(Voice.State.AWAKE); break;
            case ACTION_OFF: stopEverything(); break;
            case ACTION_STOP_RECORD: finishRecording(); break;
            case ACTION_QUIT:
                stopEverything();
                stopForeground(true);
                stopSelf();
                return START_NOT_STICKY;
            default: to(Voice.State.ASLEEP);
        }
        foreground();       // the notice as it is now: an update just after the first post can be dropped
        getSystemService(NotificationManager.class).cancel(46);     // the boot's "not listening yet"
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        instance = null;
        state = Voice.State.OFF;
        closeEar();
        pilot.stop();
        if (tts != null) tts.shutdown();
        road.shutdown();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private boolean foreground() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) return false;
        try {
            if (Build.VERSION.SDK_INT >= 30) {
                startForeground(ID, notice(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE);
            } else {
                startForeground(ID, notice());
            }
            return true;
        } catch (RuntimeException refused) {
            Log.w(TAG, "Android refused the microphone service: " + refused.getClass().getSimpleName());
            return false;
        }
    }

    // ---- the three states -----------------------------------------------------------------------

    private void to(Voice.State next) {
        boolean changed = state != next;
        state = next;
        note = "";
        main.removeCallbacks(drowse);
        if (next == Voice.State.OFF) {
            closeEar();
        } else {
            openEar();
            if (next == Voice.State.AWAKE) main.postDelayed(drowse, SLEEP_AFTER_MS);
        }
        if (next != Voice.State.AWAKE) {
            pilot.stop();
            if (next == Voice.State.ASLEEP && tts != null) tts.stop();
        }
        show();
        if (changed) tellRoom(next);
    }

    private final Runnable drowse = () -> {
        if (state == Voice.State.AWAKE && !recording) to(Voice.State.ASLEEP);
    };

    /** "Stop listening": everything pauses, the screen sharing too. */
    private void stopEverything() {
        if (recording) finishRecording();
        ScreenService see = ScreenService.instance;
        if (see != null) see.end();
        if (tts != null) tts.stop();
        to(Voice.State.OFF);
    }

    boolean acting() {
        return pilot != null && pilot.acting();
    }

    /** Stop speaking and acting at once (the volume key). */
    void stopActing() {
        hush();
    }

    // ---- the ear --------------------------------------------------------------------------------

    private synchronized void openEar() {
        if (ear != null) return;
        ear = new Thread(this::listen, "rodd-ear");
        ear.start();
    }

    private synchronized void closeEar() {
        ear = null;
    }

    @SuppressLint("MissingPermission")   // foreground() refused to start without RECORD_AUDIO
    private void listen() {
        Thread me = Thread.currentThread();
        AudioRecord mic = null;
        Recognizer words = null;
        try {
            if (model == null) model = new Model(unpack().getAbsolutePath());
            words = new Recognizer(model, 16000f, new JSONArray(java.util.Arrays.asList(Voice.GRAMMAR)).toString());
            words.setWords(true);
            Vad vad = new Vad();
            short[] frame = new short[Vad.FRAME];
            ArrayDeque<short[]> preroll = new ArrayDeque<>();
            ByteArrayOutputStream phrase = null;
            boolean stopped = false;
            boolean own = false;         // her own voice was in this breath
            while (ear == me) {
                if (held()) {
                    if (mic != null) { mic.stop(); mic.release(); mic = null; phrase = null; vad = new Vad(); }
                    Thread.sleep(200);
                    continue;
                }
                if (mic == null) {
                    int min = AudioRecord.getMinBufferSize(16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
                    mic = new AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, 16000, AudioFormat.CHANNEL_IN_MONO,
                            AudioFormat.ENCODING_PCM_16BIT, Math.max(min, Vad.FRAME * 2 * 10));
                    mic.startRecording();
                    if (mic.getRecordingState() != AudioRecord.RECORDSTATE_RECORDING) {
                        throw new IOException("the microphone would not open");
                    }
                }
                int n = mic.read(frame, 0, Vad.FRAME);
                if (n < 0) throw new IOException("the microphone stopped");
                if (n == 0) continue;
                Vad.Edge edge = vad.feed(frame, n);
                if (phrase == null) {
                    preroll.addLast(frame.clone());
                    if (preroll.size() > 15) preroll.removeFirst();
                    if (edge != Vad.Edge.START) continue;
                    phrase = new ByteArrayOutputStream();
                    words.reset();
                    stopped = false;
                    own = speaking;
                    for (short[] f : preroll) {
                        words.acceptWaveForm(f, f.length);
                        HouseEar.pcm(phrase, f, f.length);
                    }
                    preroll.clear();
                    continue;
                }
                words.acceptWaveForm(frame, n);
                HouseEar.pcm(phrase, frame, n);
                own |= speaking;
                if (!stopped && "stop".equals(new JSONObject(words.getPartialResult()).optString("partial"))) {
                    stopped = true;              // "stop" does not wait for the end of the breath
                    main.post(this::hush);
                }
                if (edge == Vad.Edge.END) {
                    final JSONObject result = new JSONObject(words.getFinalResult());
                    final String heard = result.optString("text");
                    final double sure = confidence(result.optJSONArray("result"));
                    final byte[] pcm = phrase.toByteArray();
                    final int loudness = vad.loudness();
                    final boolean hers = own;
                    phrase = null;
                    main.post(() -> { if (ear == me) heard(heard, sure, pcm, loudness, hers); });
                }
            }
        } catch (IOException | JSONException | RuntimeException | UnsatisfiedLinkError e) {
            Log.w(TAG, "the ear failed: " + e);
            main.post(() -> {
                if (ear != me) return;
                ear = null;
                state = Voice.State.OFF;
                note = "The microphone or the wake word could not start.";
                show();
            });
        } catch (InterruptedException ignored) {
            // the service is going
        } finally {
            if (mic != null) { try { mic.stop(); } catch (RuntimeException ignored) { } mic.release(); }
            if (words != null) words.close();
        }
    }

    /** The mean of the recogniser's word confidences; 1 when it gives none. */
    private static double confidence(JSONArray words) {
        if (words == null || words.length() == 0) return 1;
        double sum = 0;
        for (int i = 0; i < words.length(); i++) sum += words.optJSONObject(i).optDouble("conf", 1);
        return sum / words.length();
    }

    /** The speech model ships in the APK and is unpacked once: the recogniser reads real files. */
    private File unpack() throws IOException {
        File root = new File(getFilesDir(), "wake-model");
        File done = new File(root, ".done-" + BuildConfig.VERSION_CODE);
        if (!done.exists()) {
            copy("model-en", root);
            if (!done.createNewFile()) Log.w(TAG, "the model's mark was not written");
        }
        return root;
    }

    private void copy(String asset, File to) throws IOException {
        String[] inside = getAssets().list(asset);
        if (inside == null || inside.length == 0) {
            try (InputStream in = getAssets().open(asset); OutputStream out = new FileOutputStream(to)) {
                byte[] buf = new byte[65536];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            }
            return;
        }
        if (!to.isDirectory() && !to.mkdirs()) throw new IOException("cannot unpack the speech model");
        for (String name : inside) copy(asset + "/" + name, new File(to, name));
    }

    // ---- what was heard ---------------------------------------------------------------------------

    private void hush() {
        pilot.stop();
        if (tts != null) tts.stop();
        speaking = false;
    }

    private void heard(String onDevice, double sure, byte[] pcm, int loudness, boolean herOwn) {
        Voice.Command c = Voice.onDevice(onDevice, sure);
        if (c == Voice.Command.STOP) { hush(); return; }
        if (herOwn) return;          // her own voice comes back through the microphone
        if (c == Voice.Command.STOP_LISTENING) { stopEverything(); return; }
        if (recording) {             // a talk among people: its words are written down, never obeyed
            if (state == Voice.State.AWAKE && !inCall() && !behindDeniedApp()) write(pcm, true);
            return;
        }
        if (c == Voice.Command.SLEEP) {
            to(Voice.State.ASLEEP);
            return;
        }
        if (state == Voice.State.ASLEEP) {
            if (c == Voice.Command.WAKE) claim(loudness);
            return;                  // nothing else is looked at, and nothing leaves
        }
        if (state != Voice.State.AWAKE || inCall() || behindDeniedApp()) return;
        main.removeCallbacks(drowse);
        main.postDelayed(drowse, SLEEP_AFTER_MS);
        if (c == Voice.Command.WAKE) { say("sv".equals(Prefs.lang(this)) ? "Ja?" : "Yes?"); return; }
        write(pcm, false);
    }

    private boolean behindDeniedApp() {
        FieldMicService a = FieldMicService.instance;
        return a != null && Walls.denied(a.front(), "", Prefs.deny(this));
    }

    private void write(byte[] pcm, boolean forRecord) {
        final String cookie = House.cookie();
        final String lang = Prefs.lang(this);
        final byte[] wav = HouseEar.wav(pcm);
        road.execute(() -> {
            try {
                String text = new JSONObject(new String(House.post("/api/hear?lang=" + lang, wav, "audio/wav",
                        cookie, 30000), StandardCharsets.UTF_8)).optString("text", "").trim();
                if (!text.isEmpty()) main.post(() -> {
                    if (forRecord) recorded(text);
                    else route(text);
                });
            } catch (IOException | JSONException e) {
                main.post(() -> {
                    note = "Rödd's host did not answer: " + e.getMessage();
                    show();
                });
            }
        });
    }

    /** One written phrase while awake: a word she knows, words to type, or a question for her. */
    private void route(String text) {
        if (state != Voice.State.AWAKE) return;
        if (recording) return;       // said before "record this": late, and not acted on
        Voice.Command c = Voice.command(text);
        switch (c) {
            case SLEEP: to(Voice.State.ASLEEP); return;
            case STOP_LISTENING: stopEverything(); return;
            case STOP: hush(); return;
            case RECORD: startRecording(); return;
            case DO_IT:
            case YES:
                if (pilot.word(c)) return;
                break;
            case WAKE: {
                String rest = Voice.afterWake(text);
                if (rest.isEmpty()) return;
                text = rest;
                break;
            }
            default:
        }
        String typed = Voice.typed(text);
        if (typed != null) {
            FieldMicService a = FieldMicService.instance;
            if (a == null || !a.typeIntoFocused(typed)) say("I could not type there.");
            return;
        }
        pilot.ask(text);
    }

    void say(String words) {
        note = words;
        show();
        if (tts != null && ttsReady && state != Voice.State.OFF) {
            tts.setLanguage("sv".equals(Prefs.lang(this)) ? new Locale("sv", "SE") : Locale.US);
            speaking = true;
            if (tts.speak(words, TextToSpeech.QUEUE_FLUSH, null, "rodd-" + System.nanoTime()) != TextToSpeech.SUCCESS) {
                speaking = false;
            }
        }
    }

    // ---- "record this" ------------------------------------------------------------------------

    /** One phrase of the recording. It may land just after the stop: the send waits behind it. */
    private void recorded(String text) {
        Voice.Command c = Voice.command(text);
        if (c == Voice.Command.STOP_RECORD) finishRecording();
        else if (c == Voice.Command.STOP_LISTENING) stopEverything();
        else transcript.add(text);
    }

    private void startRecording() {
        transcript.clear();
        recordStarted = System.currentTimeMillis();
        recording = true;
        main.removeCallbacks(drowse);
        say("sv".equals(Prefs.lang(this)) ? "Jag spelar in. Säg till de andra."
                                          : "I am recording. Tell the others.");
    }

    private void finishRecording() {
        if (!recording) return;
        recording = false;
        if (state == Voice.State.AWAKE) main.postDelayed(drowse, SLEEP_AFTER_MS);
        // after the phrases still on the road: the same single worker writes them down first
        final String cookie = House.cookie();
        road.execute(() -> main.post(() -> send(cookie)));
        show();
    }

    private void send(String cookie) {
        if (transcript.isEmpty()) {
            say("I heard nothing to record.");
            return;
        }
        final JSONObject body = new JSONObject();
        try {
            body.put("started", recordStarted).put("lang", Prefs.lang(this)).put("lines", new JSONArray(transcript));
        } catch (JSONException e) {
            return;
        }
        transcript.clear();
        road.execute(() -> {
            String words;
            try {
                House.postJson("/api/record", body, cookie, 30000);
                words = "The recording is filed.";
            } catch (IOException e) {
                words = keep(body) ? "I could not send the recording. I kept it on the phone and will send it later."
                                   : "I could not send or keep the recording.";
            }
            final String w = words;
            main.post(() -> say(w));
        });
    }

    /** He said record, so a recording the road refused is kept in the app's own storage until it goes. */
    private boolean keep(JSONObject body) {
        try {
            Files.write(new File(getFilesDir(), UNSENT + "-" + System.currentTimeMillis()).toPath(),
                    body.toString().getBytes(StandardCharsets.UTF_8));
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    private void sendKept(String cookie) {
        File[] kept = getFilesDir().listFiles((d, name) -> name.startsWith(UNSENT));
        if (kept == null) return;
        for (File f : kept) {
            try {
                House.postJson("/api/record", new JSONObject(new String(Files.readAllBytes(f.toPath()),
                        StandardCharsets.UTF_8)), cookie, 30000);
                if (!f.delete()) Log.w(TAG, "a sent recording stayed behind");
            } catch (IOException | JSONException e) {
                return;      // next time
            }
        }
    }

    // ---- the room: one device answers ------------------------------------------------------------

    private String device() {
        String id = Prefs.device(this);
        if (id.isEmpty()) {
            id = "phone-" + UUID.randomUUID().toString().substring(0, 8);
            Prefs.setDevice(this, id);
        }
        return id;
    }

    /** "Hey Vár" was heard here: ask the room who heard it best. A room out of reach answers yes. */
    private void claim(int loudness) {
        final String cookie = House.cookie();
        final String id = device();
        road.execute(() -> {
            boolean mine = true;
            try {
                mine = House.postJson("/api/wake", new JSONObject().put("device", id).put("loudness", loudness),
                        cookie, 4000).optBoolean("answer", true);
            } catch (IOException | JSONException e) {
                Log.i(TAG, "the room was not asked: " + e.getClass().getSimpleName());
            }
            final boolean answer = mine;
            main.post(() -> {
                if (!answer || state != Voice.State.ASLEEP) return;
                to(Voice.State.AWAKE);
                say("sv".equals(Prefs.lang(this)) ? "Ja?" : "Yes?");
                road.execute(() -> sendKept(cookie));
            });
        });
    }

    private void tellRoom(Voice.State s) {
        final String cookie = House.cookie();
        final String id = device();
        road.execute(() -> {
            try {
                House.postJson("/api/state", new JSONObject().put("device", id)
                        .put("state", s.name().toLowerCase(Locale.ROOT)), cookie, 4000);
            } catch (IOException | JSONException ignored) {
                // the room is told at the next change
            }
        });
    }

    // ---- the permanent notification -----------------------------------------------------------------

    private void show() {
        if (instance == this) getSystemService(NotificationManager.class).notify(ID, notice());
    }

    private PendingIntent to(String action, int code) {
        return PendingIntent.getService(this, code, new Intent(this, ListenService.class).setAction(action),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    private static Notification.Action button(String title, PendingIntent p) {
        return new Notification.Action.Builder(null, title, p).build();
    }

    private Notification notice() {
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel ch = new NotificationChannel(CHANNEL, "Rödd always listening",
                    NotificationManager.IMPORTANCE_LOW);
            ch.setShowBadge(false);
            getSystemService(NotificationManager.class).createNotificationChannel(ch);
        }
        String title = recording ? "Rödd is recording"
                : state == Voice.State.AWAKE ? "Rödd is awake"
                : state == Voice.State.ASLEEP ? "Asleep, listening for Hey Vár"
                : "Rödd is off";
        String text = !note.isEmpty() ? note
                : state == Voice.State.OFF ? "Not listening. Tap Wake to turn her on."
                : state == Voice.State.ASLEEP ? "No sound leaves the phone."
                : "Say: record this, go to sleep, stop listening.";
        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(this, CHANNEL)
                                                             : new Notification.Builder(this);
        b.setSmallIcon(R.drawable.ic_mic)
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(new Notification.BigTextStyle().bigText(text))
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setContentIntent(PendingIntent.getActivity(this, 20, new Intent(this, SetupActivity.class),
                        PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));
        if (recording) b.addAction(button("Stop recording", to(ACTION_STOP_RECORD, 21)));
        if (state == Voice.State.AWAKE) b.addAction(button("Sleep", to(ACTION_SLEEP, 22)));
        else b.addAction(button("Wake", to(ACTION_WAKE, 23)));
        if (state != Voice.State.OFF) b.addAction(button("Stop listening", to(ACTION_OFF, 24)));
        if (ScreenService.instance == null && state != Voice.State.OFF) {
            b.addAction(button("Let her see", PendingIntent.getActivity(this, 25,
                    new Intent(this, SeeActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT)));
        }
        return b.build();
    }
}
