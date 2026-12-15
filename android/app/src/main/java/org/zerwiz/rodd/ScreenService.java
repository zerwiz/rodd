package org.zerwiz.rodd;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Point;
import android.graphics.Rect;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.Image;
import android.media.ImageReader;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.util.Base64;

import java.io.ByteArrayOutputStream;
import java.util.List;

/**
 * She sees (plan 433): Android's screen capture, kept alive between his words. The newest picture is held in
 * memory, once a second at most; nothing is written and nothing leaves by itself: {@link Pilot} takes one still
 * when he asks. Android asks its own consent for every session, and shows its own indicator.
 */
public class ScreenService extends Service {

    static final String EXTRA_CODE = "code";
    static final String EXTRA_DATA = "data";
    static final String STOP = "org.zerwiz.rodd.SEE_STOP";
    static volatile ScreenService instance;

    private static final String CHANNEL = "see";
    private static final int ID = 45;
    private static final long EVERY_MS = 1000;
    static final int LONG_SIDE = 1568;

    private final Handler main = new Handler(Looper.getMainLooper());
    private MediaProjection projection;
    private VirtualDisplay display;
    private ImageReader reader;
    private Bitmap newest;

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null || STOP.equals(intent.getAction())) {
            end();
            return START_NOT_STICKY;
        }
        if (projection != null) return START_NOT_STICKY;
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(ID, notice(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION);
            } else {
                startForeground(ID, notice());
            }
        } catch (RuntimeException e) {
            stopSelf();
            return START_NOT_STICKY;
        }
        Intent data = Build.VERSION.SDK_INT >= 33 ? intent.getParcelableExtra(EXTRA_DATA, Intent.class)
                                                  : intent.getParcelableExtra(EXTRA_DATA);
        projection = data == null ? null
                : getSystemService(MediaProjectionManager.class).getMediaProjection(intent.getIntExtra(EXTRA_CODE, 0), data);
        if (projection == null) {
            end();
            return START_NOT_STICKY;
        }
        projection.registerCallback(new MediaProjection.Callback() {
            @Override
            public void onStop() {
                main.post(ScreenService.this::end);
            }
        }, main);
        Point s = PointerOverlay.screen(this);
        float scale = Math.min(1f, LONG_SIDE / (float) Math.max(s.x, s.y));
        int w = Math.round(s.x * scale), h = Math.round(s.y * scale);
        reader = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 2);
        display = projection.createVirtualDisplay("rodd-see", w, h, getResources().getDisplayMetrics().densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, reader.getSurface(), null, main);
        instance = this;
        tick.run();
        ListenService.refresh();
        return START_NOT_STICKY;
    }

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            grab();
            main.postDelayed(this, EVERY_MS);
        }
    };

    private void grab() {
        if (reader == null) return;
        try (Image img = reader.acquireLatestImage()) {
            if (img == null) return;       // the screen did not change: the last picture still holds
            Image.Plane p = img.getPlanes()[0];
            int row = p.getRowStride() / p.getPixelStride();
            Bitmap full = Bitmap.createBitmap(row, img.getHeight(), Bitmap.Config.ARGB_8888);
            full.copyPixelsFromBuffer(p.getBuffer());
            newest = Bitmap.createBitmap(full, 0, 0, img.getWidth(), img.getHeight());
        } catch (RuntimeException ignored) {
            // a picture lost; the next one follows
        }
    }

    /** One still, as base64 JPEG with the secret places blacked out, or null. Main thread. */
    Frame frame(List<Rect> blank) {
        grab();
        if (newest == null) return null;
        Bitmap b = newest.copy(Bitmap.Config.ARGB_8888, true);
        Point s = PointerOverlay.screen(this);
        Canvas c = new Canvas(b);
        Paint black = new Paint();
        float fx = b.getWidth() / (float) s.x, fy = b.getHeight() / (float) s.y;
        for (Rect r : blank) c.drawRect(r.left * fx, r.top * fy, r.right * fx, r.bottom * fy, black);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        b.compress(Bitmap.CompressFormat.JPEG, 70, out);
        int w = b.getWidth(), h = b.getHeight();
        b.recycle();
        return new Frame(Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP), w, h);
    }

    static final class Frame {
        final String data;
        final int width, height;
        Frame(String data, int width, int height) { this.data = data; this.width = width; this.height = height; }
    }

    void end() {
        instance = null;
        main.removeCallbacks(tick);
        newest = null;
        if (display != null) { display.release(); display = null; }
        if (reader != null) { reader.close(); reader = null; }
        if (projection != null) {
            MediaProjection p = projection;
            projection = null;
            p.stop();
        }
        stopForeground(true);
        stopSelf();
        ListenService.refresh();
    }

    @Override
    public void onDestroy() {
        if (instance == this) end();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private Notification notice() {
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel ch = new NotificationChannel(CHANNEL, "Rödd can see the screen",
                                                             NotificationManager.IMPORTANCE_LOW);
            ch.setShowBadge(false);
            getSystemService(NotificationManager.class).createNotificationChannel(ch);
        }
        PendingIntent stop = PendingIntent.getService(this, 11, new Intent(this, ScreenService.class).setAction(STOP),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(this, CHANNEL)
                                                             : new Notification.Builder(this);
        return b.setSmallIcon(R.drawable.ic_mic)
                .setContentTitle("Rödd can see your screen")
                .setContentText("A picture leaves only when you ask.")
                .setOngoing(true)
                .addAction(new Notification.Action.Builder(null, "Stop seeing", stop).build())
                .build();
    }
}
