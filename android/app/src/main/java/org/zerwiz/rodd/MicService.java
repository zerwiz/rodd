package org.zerwiz.rodd;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;

/**
 * The microphone's foreground service, held only while the field bubble listens (plan 420 phase 2).
 *
 * <p>Android lets an app hear only while it is in front of him, or while it shows a notification that it
 * is listening. The bubble sits over another app, so this service is that notification: it starts on the
 * tap, carries a Stop button, and ends the moment the words are in.
 */
public class MicService extends Service {

    static final String CHANNEL = "listening";
    private static final int ID = 42;
    private static final String STOP = "org.zerwiz.rodd.MIC_STOP";

    static void start(Context c) {
        Intent i = new Intent(c, MicService.class);
        try {
            if (Build.VERSION.SDK_INT >= 26) {
                c.startForegroundService(i);
            } else {
                c.startService(i);
            }
        } catch (RuntimeException refused) {
            // Android refused a foreground start (the overlay was not visible yet). The recogniser may still
            // hear him: a bound accessibility service counts as in use on most phones.
        }
    }

    static void stop(Context c) {
        c.stopService(new Intent(c, MicService.class));
    }

    static void channel(Context c) {
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel ch = new NotificationChannel(CHANNEL, c.getString(R.string.mic_channel),
                                                             NotificationManager.IMPORTANCE_LOW);
            ch.setShowBadge(false);
            c.getSystemService(NotificationManager.class).createNotificationChannel(ch);
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && STOP.equals(intent.getAction())) {
            FieldMicService f = FieldMicService.instance;
            if (f != null) {
                f.stopListening();
            }
            stopSelf();
            return START_NOT_STICKY;
        }
        channel(this);
        Intent stop = new Intent(this, MicService.class).setAction(STOP);
        PendingIntent stopPi = PendingIntent.getService(this, 1, stop,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(this, CHANNEL)
                                                             : new Notification.Builder(this);
        Notification n = b.setSmallIcon(R.drawable.ic_mic)
                .setContentTitle(getString(R.string.mic_listening))
                .setOngoing(true)
                .addAction(new Notification.Action.Builder(null, getString(R.string.stop), stopPi).build())
                .build();
        try {
            if (Build.VERSION.SDK_INT >= 30) {     // the microphone type exists from Android 11
                startForeground(ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE);
            } else {
                startForeground(ID, n);
            }
        } catch (RuntimeException refused) {
            stopSelf();
        }
        return START_NOT_STICKY;
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
