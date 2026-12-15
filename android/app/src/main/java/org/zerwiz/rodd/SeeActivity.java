package org.zerwiz.rodd;

import android.app.Activity;
import android.content.Intent;
import android.media.projection.MediaProjectionManager;
import android.os.Build;
import android.os.Bundle;
import android.widget.Toast;

/** One tap from the notification: Android's own screen-sharing consent, handed to {@link ScreenService}. */
public class SeeActivity extends Activity {

    private static final int ASK = 41;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (ScreenService.instance != null) {
            finish();
            return;
        }
        if (state == null) {
            startActivityForResult(getSystemService(MediaProjectionManager.class).createScreenCaptureIntent(), ASK);
        }
    }

    @Override
    protected void onActivityResult(int code, int result, Intent data) {
        if (code == ASK && result == RESULT_OK && data != null) {
            Intent i = new Intent(this, ScreenService.class)
                    .putExtra(ScreenService.EXTRA_CODE, result).putExtra(ScreenService.EXTRA_DATA, data);
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(i);
            else startService(i);
        } else {
            Toast.makeText(this, "Nothing is shared.", Toast.LENGTH_SHORT).show();
        }
        finish();
    }
}
