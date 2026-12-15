package org.zerwiz.rodd;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.media.projection.MediaProjectionManager;
import android.os.Build;
import android.os.Bundle;
import android.widget.Toast;

/**
 * "Help me" (plan 420 phase 4): asks Android's own screen-sharing consent, every time, and hands the answer
 * to {@link HelpService}. Opened again while help is running, it stops it. It shows nothing of its own.
 */
public class HelpActivity extends Activity {

    private static final int ASK_SCREEN = 31;
    private static final int ASK_PERMS = 32;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (HelpService.running) {
            startService(new Intent(this, HelpService.class).setAction(HelpService.STOP));
            Toast.makeText(this, "Rödd no longer sees your screen.", Toast.LENGTH_SHORT).show();
            finish();
            return;
        }
        boolean mic = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
        boolean note = Build.VERSION.SDK_INT < 33
                || checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED;
        if (!mic || !note) {
            // the microphone to hear him; the notification so the Stop button is always in reach
            requestPermissions(Build.VERSION.SDK_INT >= 33
                    ? new String[] { Manifest.permission.RECORD_AUDIO, Manifest.permission.POST_NOTIFICATIONS }
                    : new String[] { Manifest.permission.RECORD_AUDIO }, ASK_PERMS);
            return;
        }
        askScreen();
    }

    private void askScreen() {
        MediaProjectionManager mpm = getSystemService(MediaProjectionManager.class);
        startActivityForResult(mpm.createScreenCaptureIntent(), ASK_SCREEN);
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] permissions, int[] granted) {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            Toast.makeText(this, "Rödd needs the microphone to hear what you need.", Toast.LENGTH_LONG).show();
            finish();
            return;
        }
        askScreen();
    }

    @Override
    protected void onActivityResult(int code, int result, Intent data) {
        if (code == ASK_SCREEN && result == RESULT_OK && data != null) {
            Intent i = new Intent(this, HelpService.class)
                    .putExtra(HelpService.EXTRA_CODE, result)
                    .putExtra(HelpService.EXTRA_DATA, data);
            if (Build.VERSION.SDK_INT >= 26) {
                startForegroundService(i);
            } else {
                startService(i);
            }
        } else if (code == ASK_SCREEN) {
            Toast.makeText(this, "Nothing is shared.", Toast.LENGTH_SHORT).show();
        }
        finish();
    }
}
