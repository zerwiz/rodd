package org.zerwiz.rodd;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.graphics.Bitmap;
import android.graphics.PixelFormat;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.Image;
import android.media.ImageReader;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.Looper;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.util.Base64;
import android.util.DisplayMetrics;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.Locale;
import java.util.UUID;

/**
 * "Help me" (plan 420 phase 4): Rödd sees the screen and hears him, and answers aloud.
 *
 * <p>While it runs, a frame of the screen goes to Rödd's own /api/see door every 1.5 seconds (only when the
 * screen changed, and at least every 20 seconds so the host's copy stays fresh), and each thing he says goes
 * there with the newest frame. Rödd's answer is spoken on the phone. Nothing is stored on the phone; the
 * host holds only the newest frame, in memory, and forgets it when help stops.
 *
 * <p>Android shows its own screen-sharing indicator, and this service's notification carries a Stop button.
 */
public class HelpService extends Service {

    static final String EXTRA_CODE = "code";
    static final String EXTRA_DATA = "data";
    static final String STOP = "org.zerwiz.rodd.HELP_STOP";
    static volatile boolean running;

    private static final String CHANNEL = "help";
    private static final int ID = 43;
    private static final long FRAME_EVERY_MS = 1500;
    private static final long FRAME_REFRESH_MS = 20000;
    private static final int FRAME_WIDTH = 720;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final String session = UUID.randomUUID().toString();
    private HandlerThread worker;
    private Handler work;
    private MediaProjection projection;
    private VirtualDisplay display;
    private ImageReader reader;
    private Dictation dictation;
    private TextToSpeech tts;
    private boolean ttsReady;
    private String cookie = "";
    private String lang = "en";
    private int lastHash;
    private long lastSent;
    private volatile boolean asking;
    private String state = "Starting…";

    // ---- life ---------------------------------------------------------------------------------

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null || STOP.equals(intent.getAction())) {
            stopHelp();
            return START_NOT_STICKY;
        }
        if (running) {
            return START_NOT_STICKY;
        }
        // Android requires the foreground notice BEFORE the consent is turned into a projection.
        try {
            if (Build.VERSION.SDK_INT >= 30) {
                startForeground(ID, notice(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
                                             | ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE);
            } else if (Build.VERSION.SDK_INT >= 29) {
                startForeground(ID, notice(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION);
            } else {
                startForeground(ID, notice());
            }
        } catch (RuntimeException e) {
            stopSelf();
            return START_NOT_STICKY;
        }
        int code = intent.getIntExtra(EXTRA_CODE, 0);
        Intent data = Build.VERSION.SDK_INT >= 33 ? intent.getParcelableExtra(EXTRA_DATA, Intent.class)
                                                  : intent.getParcelableExtra(EXTRA_DATA);
        MediaProjectionManager mpm = getSystemService(MediaProjectionManager.class);
        projection = data == null ? null : mpm.getMediaProjection(code, data);
        if (projection == null) {
            stopHelp();
            return START_NOT_STICKY;
        }
        running = true;
        ListenService.hold("help", true);
        lang = Prefs.lang(this);
        cookie = House.cookie();
        worker = new HandlerThread("rodd-help");
        worker.start();
        work = new Handler(worker.getLooper());

        projection.registerCallback(new MediaProjection.Callback() {
            @Override
            public void onStop() {
                main.post(HelpService.this::stopHelp);   // he ended the sharing from Android's own control
            }
        }, main);
        capture();
        speakers();
        work.postDelayed(this::pump, FRAME_EVERY_MS);
        return START_NOT_STICKY;
    }

    @Override
    public void onDestroy() {
        stopHelp();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private void stopHelp() {
        boolean was = running;
        running = false;
        ListenService.hold("help", false);
        if (dictation != null) {
            dictation.cancel();
            dictation = null;
        }
        if (tts != null) {
            tts.stop();
            tts.shutdown();
            tts = null;
        }
        if (display != null) {
            display.release();
            display = null;
        }
        if (reader != null) {
            reader.close();
            reader = null;
        }
        if (projection != null) {
            projection.stop();
            projection = null;
        }
        if (was && work != null) {
            // the host forgets the frame and the conversation at once, not after its timeout
            final String c = cookie;
            final Handler w = work;
            final HandlerThread t = worker;
            w.removeCallbacksAndMessages(null);
            w.post(() -> {
                try {
                    House.postJson("/api/see", new JSONObject().put("session", session).put("end", true), c, 5000);
                } catch (IOException | JSONException ignored) {
                    // the host forgets it by itself within its timeout
                }
                t.quitSafely();
            });
        } else if (worker != null) {
            worker.quitSafely();
        }
        work = null;
        worker = null;
        stopForeground(true);
        stopSelf();
    }

    // ---- the screen ---------------------------------------------------------------------------

    private void capture() {
        DisplayMetrics dm = getResources().getDisplayMetrics();
        int w = Math.min(FRAME_WIDTH, dm.widthPixels);
        int h = Math.round(dm.heightPixels * (w / (float) dm.widthPixels));
        reader = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 2);
        display = projection.createVirtualDisplay("rodd-help", w, h, dm.densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, reader.getSurface(), null, work);
    }

    /** The newest screen as a JPEG, or null when there is none yet. Runs on the worker thread. */
    private byte[] frame() {
        ImageReader r = reader;
        if (r == null) {
            return null;
        }
        Image img;
        try {
            img = r.acquireLatestImage();
        } catch (RuntimeException e) {
            return null;
        }
        if (img == null) {
            return lastJpeg;
        }
        try {
            Image.Plane p = img.getPlanes()[0];
            ByteBuffer buf = p.getBuffer();
            int pixel = p.getPixelStride(), row = p.getRowStride();
            int w = img.getWidth(), h = img.getHeight();
            Bitmap bmp = Bitmap.createBitmap(row / pixel, h, Bitmap.Config.ARGB_8888);
            bmp.copyPixelsFromBuffer(buf);
            Bitmap crop = Bitmap.createBitmap(bmp, 0, 0, w, h);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            crop.compress(Bitmap.CompressFormat.JPEG, 60, out);
            if (crop != bmp) crop.recycle();
            bmp.recycle();
            lastJpeg = out.toByteArray();
            return lastJpeg;
        } finally {
            img.close();
        }
    }

    private byte[] lastJpeg;

    private static String dataUrl(byte[] jpeg) {
        return "data:image/jpeg;base64," + Base64.encodeToString(jpeg, Base64.NO_WRAP);
    }

    /** Every 1.5 s: the screen to Rödd, when it changed (or has not been sent for a while). */
    private void pump() {
        if (!running || work == null) {
            return;
        }
        try {
            if (!asking) {
                byte[] jpeg = frame();
                if (jpeg != null) {
                    int hash = Arrays.hashCode(jpeg);
                    long now = System.currentTimeMillis();
                    if (hash != lastHash || now - lastSent > FRAME_REFRESH_MS) {
                        House.postJson("/api/see", new JSONObject().put("session", session)
                                .put("frame", dataUrl(jpeg)), cookie, 10000);
                        lastHash = hash;
                        lastSent = now;
                    }
                }
            }
        } catch (House.Refused e) {
            if (e.status == 401 || e.status == 403 || e.status / 100 == 3) {
                main.post(() -> {
                    say(Locale.getDefault(), e.getMessage());
                    stopHelp();
                });
                return;
            }
        } catch (IOException | JSONException ignored) {
            // one frame lost on the road; the next one follows
        }
        Handler w = work;
        if (w != null) {
            w.postDelayed(this::pump, FRAME_EVERY_MS);
        }
    }

    // ---- the voice ----------------------------------------------------------------------------

    private Locale locale() {
        return "sv".equals(lang) ? new Locale("sv", "SE") : Locale.US;
    }

    private void speakers() {
        tts = new TextToSpeech(this, status -> {
            ttsReady = status == TextToSpeech.SUCCESS;
            if (ttsReady) {
                tts.setLanguage(locale());
                tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                    @Override public void onStart(String id) {}
                    @Override public void onDone(String id) { main.post(HelpService.this::listen); }
                    @Override public void onError(String id) { main.post(HelpService.this::listen); }
                });
            }
            say(locale(), "sv".equals(lang) ? "Jag ser din skärm. Vad behöver du hjälp med?"
                                            : "I can see your screen. What do you need help with?");
        });
        dictation = new Dictation(this, lang, true, new Dictation.Listener() {
            @Override public void onPartial(String text) {
                if (!text.isEmpty() && !"…".equals(text)) note("You: " + text + "…");
            }
            @Override public void onPhrase(String text) { ask(text); }
            @Override public void onEnd() {
                if (running) note("Listening stopped. Tap Stop and start Help me again.");
            }
            @Override public void onError(String why) { note(why); }
        });
    }

    /** Say something aloud; listening is held while Rödd speaks, so it does not hear itself. */
    private void say(Locale where, String words) {
        if (dictation != null) {
            dictation.pause();
        }
        note(words);
        if (tts != null && ttsReady) {
            tts.setLanguage(where);
            tts.speak(words, TextToSpeech.QUEUE_FLUSH, null, "rodd-" + System.nanoTime());
        } else {
            listen();
        }
    }

    private void listen() {
        if (!running || dictation == null) {
            return;
        }
        if (dictation.running()) {
            dictation.resume();
        } else {
            dictation.start();
        }
        note("Listening (" + dictation.earName() + ")…");
    }

    /** One thing he said, with the newest frame, to Rödd; the answer is spoken. */
    private void ask(String text) {
        if (asking || work == null) {
            return;
        }
        asking = true;
        dictation.pause();
        note("You: " + text + "\nRödd is looking…");
        work.post(() -> {
            String answer;
            try {
                JSONObject body = new JSONObject().put("session", session).put("text", text).put("lang", lang);
                byte[] jpeg = frame();
                if (jpeg != null) {
                    body.put("frame", dataUrl(jpeg));
                    lastHash = Arrays.hashCode(jpeg);
                    lastSent = System.currentTimeMillis();
                }
                answer = House.postJson("/api/see", body, cookie, 45000).optString("answer", "").trim();
                if (answer.isEmpty()) {
                    answer = "sv".equals(lang) ? "Jag fick inget svar." : "I got no answer.";
                }
            } catch (IOException | JSONException e) {
                answer = ("sv".equals(lang) ? "Rödd svarar inte just nu. " : "Rödd is not answering right now. ")
                        + (e.getMessage() == null ? "" : e.getMessage());
            }
            final String a = answer;
            main.post(() -> {
                asking = false;
                if (running) say(locale(), a);
            });
        });
    }

    // ---- the notification -----------------------------------------------------------------------

    private void note(String text) {
        state = text;
        if (running) {
            getSystemService(NotificationManager.class).notify(ID, notice());
        }
    }

    private Notification notice() {
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel ch = new NotificationChannel(CHANNEL, "Help me (screen shared)",
                                                             NotificationManager.IMPORTANCE_DEFAULT);
            ch.setSound(null, null);
            ch.setShowBadge(false);
            getSystemService(NotificationManager.class).createNotificationChannel(ch);
        }
        PendingIntent stop = PendingIntent.getService(this, 2,
                new Intent(this, HelpService.class).setAction(STOP),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        PendingIntent open = PendingIntent.getActivity(this, 3, new Intent(this, MainActivity.class),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(this, CHANNEL)
                                                             : new Notification.Builder(this);
        return b.setSmallIcon(R.drawable.ic_mic)
                .setContentTitle("Rödd sees your screen")
                .setContentText(state)
                .setStyle(new Notification.BigTextStyle().bigText(state))
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setContentIntent(open)
                .addAction(new Notification.Action.Builder(null, "Stop sharing", stop).build())
                .build();
    }
}
