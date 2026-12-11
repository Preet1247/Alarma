package app.alarma.sync;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

/**
 * Test hooks for ADB scripts. Protected by android.permission.DUMP in the manifest, which only
 * the shell (adb) and the system hold, so other apps cannot use it.
 *
 * <pre>
 * adb shell am broadcast -n app.alarma.sync/.DebugReceiver -a app.alarma.sync.debug.CONFIGURE \
 *     --es mac AA:BB:CC:DD:EE:FF --ez enabled true [--es gb_package ...] [--es mode next_alarm]
 * adb shell am broadcast -n app.alarma.sync/.DebugReceiver -a app.alarma.sync.debug.SYNC
 * adb shell am broadcast -n app.alarma.sync/.DebugReceiver -a app.alarma.sync.debug.DUMP
 * adb logcat -s AlarmaSync
 * </pre>
 */
public final class DebugReceiver extends BroadcastReceiver {
    static final String TAG = "AlarmaSync";

    @Override
    public void onReceive(final Context context, final Intent intent) {
        final String action = intent.getAction();
        if (action == null) {
            return;
        }
        final PendingResult pending = goAsync();
        new Thread(() -> {
            try {
                switch (action) {
                    case "app.alarma.sync.debug.CONFIGURE":
                        configure(context, intent);
                        break;
                    case "app.alarma.sync.debug.SYNC":
                        SyncEngine.sync(context, "adb", true);
                        break;
                    case "app.alarma.sync.debug.DUMP":
                        for (final String line : Diagnostics.report(context, true).split("\n")) {
                            Log.i(TAG, "DUMP " + line);
                        }
                        break;
                    default:
                        Log.w(TAG, "Unknown debug action " + action);
                }
            } finally {
                pending.finish();
            }
        }, "alarma-debug").start();
    }

    @android.annotation.SuppressLint("ApplySharedPref")
    private static void configure(final Context context, final Intent intent) {
        final android.content.SharedPreferences.Editor editor = Settings.settings(context).edit();
        if (intent.hasExtra("mac")) {
            editor.putString("device_mac", intent.getStringExtra("mac").toUpperCase(java.util.Locale.ROOT));
        }
        if (intent.hasExtra("enabled")) {
            editor.putBoolean("enabled", intent.getBooleanExtra("enabled", false));
        }
        if (intent.hasExtra("gb_package")) {
            editor.putString("gb_package", intent.getStringExtra("gb_package"));
        }
        if (intent.hasExtra("mode")) {
            editor.putString("mode", intent.getStringExtra("mode"));
        }
        if (intent.hasExtra("include_disabled")) {
            editor.putBoolean("include_disabled", intent.getBooleanExtra("include_disabled", true));
        }
        editor.commit(); // on a worker thread; the values must be stored before the next adb step
        AlarmStore.get(context).log("Configured via adb");
        Log.i(TAG, "CONFIGURED mac=" + Settings.deviceMac(context) + " enabled=" + Settings.enabled(context)
                + " gb=" + Gadgetbridge.target(context) + " mode=" + Settings.mode(context));
    }
}
