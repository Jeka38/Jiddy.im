package p32929.easypasscodelock.Utils;

import android.content.ComponentCallbacks2;
import android.util.Log;

import androidx.appcompat.app.AppCompatActivity;

/**
 * Created by p32929 on 11/16/17.
 */

public class LockscreenHandler extends AppCompatActivity implements ComponentCallbacks2 {
    private static boolean WentToBackground = false;
    private final String TAG = "EasyLock";

    @Override
    public void onTrimMemory(int i) {
        super.onTrimMemory(i);
        // TRIM_MEMORY_UI_HIDDEN is the platform's own signal that the whole UI of this process went
        // to the background, which is exactly the condition we need. The library used to detect it
        // via ActivityManager.getRunningTasks(1).topActivity: that call is deprecated, only lists
        // our own tasks on modern Android and can return a null topActivity, so
        // topActivity.getClassName() threw a NullPointerException for every activity on every trim
        // memory callback.
        if (i == ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN) {
            // We're in the Background
            WentToBackground = true;
            Log.d(TAG, "WentToBackground: " + WentToBackground);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();

        if (WentToBackground && EasylockSP.getString("password", null) != null) {
            // We're in the foreground & password != null
            WentToBackground = false;
            Log.d(TAG, "WentToBackground: " + WentToBackground);

            EasyLock.checkPassword(this);
        }
    }
}
