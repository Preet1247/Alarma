package app.alarma.sync;

import android.app.AlarmManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * Phone events that can change which alarms the band should hold. All of these are delivered to
 * manifest receivers on Android 8+ (ACTION_NEXT_ALARM_CLOCK_CHANGED, TIME_SET and
 * TIMEZONE_CHANGED are on the implicit-broadcast exemption list; the others are explicit).
 */
public final class EventReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(final Context context, final Intent intent) {
        final String action = intent.getAction();
        if (action == null) {
            return;
        }
        final boolean force;
        final String reason;
        switch (action) {
            case AlarmManager.ACTION_NEXT_ALARM_CLOCK_CHANGED:
                reason = "next alarm changed";
                force = false;
                break;
            case Intent.ACTION_BOOT_COMPLETED:
                reason = "phone restarted";
                force = true;
                break;
            case Intent.ACTION_MY_PACKAGE_REPLACED:
                reason = "app updated";
                force = true;
                break;
            case Intent.ACTION_TIME_CHANGED:
            case Intent.ACTION_TIMEZONE_CHANGED:
                reason = "time or time zone changed";
                force = true;
                break;
            default:
                return;
        }
        final PendingResult pending = goAsync();
        new Thread(() -> {
            try {
                SyncEngine.sync(context, reason, force);
            } finally {
                pending.finish();
            }
        }, "alarma-sync").start();
    }
}
