package org.zerwiz.rodd;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

/** After a reboot Android lets no app open the microphone by itself: offer it back in one tap. */
public class BootReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context c, Intent intent) {
        if (!Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction()) || !Prefs.alwaysOn(c)) return;
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        Notification.Builder b;
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(new NotificationChannel("boot", "Turn Rödd on again",
                    NotificationManager.IMPORTANCE_DEFAULT));
            b = new Notification.Builder(c, "boot");
        } else {
            b = new Notification.Builder(c);
        }
        PendingIntent open = PendingIntent.getActivity(c, 30,
                new Intent(c, SetupActivity.class).putExtra(SetupActivity.EXTRA_START, true),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        nm.notify(46, b.setSmallIcon(R.drawable.ic_mic).setContentTitle("Rödd is not listening yet")
                .setContentText("Tap to turn her on again.").setContentIntent(open).setAutoCancel(true).build());
    }
}
