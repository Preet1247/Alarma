package app.alarma.sync;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;

import java.util.ArrayList;
import java.util.Locale;

/**
 * Status replies from Gadgetbridge (sent to this package only). The receiver is exported so that
 * Gadgetbridge can reach it, so a reply is only used if it carries the random ID of the last
 * request sent, is for the configured band, and, on Android 14 and later, comes from the
 * Gadgetbridge package the request went to.
 */
public final class StatusReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(final Context context, final Intent intent) {
        final boolean senderKnowable = Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE;
        handle(context, intent, senderKnowable, senderKnowable ? getSentFromPackage() : null);
    }

    /**
     * @param senderKnowable whether Android can tell who sent the reply (14 and later)
     * @param sender         the sending package, or null if unknown or not shared
     */
    static void handle(final Context context, final Intent intent, final boolean senderKnowable, final String sender) {
        if (!Gadgetbridge.ACTION_STATUS.equals(intent.getAction())) {
            return;
        }
        final SharedPreferences state = Settings.state(context);
        final String device = intent.getStringExtra(Gadgetbridge.EXTRA_DEVICE);
        final String requestId = intent.getStringExtra(Gadgetbridge.EXTRA_REQUEST_ID);
        final String status = intent.getStringExtra(Gadgetbridge.EXTRA_STATUS);
        final String message = intent.getStringExtra(Gadgetbridge.EXTRA_MESSAGE);
        final AlarmStore store = AlarmStore.get(context);

        if (device == null || !device.equalsIgnoreCase(Settings.deviceMac(context)) || status == null) {
            store.log("Ignored status for another device: " + device);
            return;
        }
        final String lastRequest = state.getString(Settings.LAST_SENT_REQUEST, null);
        if (lastRequest == null || !lastRequest.equals(requestId)) {
            store.log("Ignored status for another request: " + requestId);
            return;
        }
        final String expectedSender = state.getString(Settings.LAST_SENT_PACKAGE, null);
        if (senderKnowable && (sender == null || !sender.equals(expectedSender))) {
            store.log("Ignored status not sent by " + expectedSender + " (sender: "
                    + (sender == null ? "not shared" : sender) + ")");
            return;
        }

        final boolean verified = intent.getBooleanExtra(Gadgetbridge.EXTRA_VERIFIED, false);
        final ArrayList<Integer> assigned = intent.getIntegerArrayListExtra(Gadgetbridge.EXTRA_ASSIGNED);
        final StringBuilder assignedCsv = new StringBuilder();
        if (assigned != null) {
            for (int i = 0; i < assigned.size(); i++) {
                if (i > 0) {
                    assignedCsv.append(',');
                }
                assignedCsv.append(assigned.get(i));
            }
        }
        final int dropped = intent.getIntExtra(Gadgetbridge.EXTRA_DROPPED, 0);
        final int slots = intent.getIntExtra(Gadgetbridge.EXTRA_SLOTS, -1);
        final long now = System.currentTimeMillis();

        final SharedPreferences.Editor editor = state.edit()
                .putString(Settings.LAST_STATUS, status)
                .putString(Settings.LAST_STATUS_MESSAGE, message)
                .putString(Settings.LAST_STATUS_REQUEST, requestId)
                .putLong(Settings.LAST_STATUS_AT, now)
                .putBoolean("last_verified", verified)
                .putInt(Settings.NO_RESPONSE_COUNT, 0);
        if (assigned != null) {
            editor.putString("last_assigned", assignedCsv.toString()).putInt("last_dropped", dropped);
        }
        if (slots >= 0) {
            editor.putInt(Settings.BAND_SLOTS, slots);
        }
        if (Gadgetbridge.STATUS_IN_SYNC.equals(status) && verified) {
            editor.putLong(Settings.LAST_VERIFIED_AT, now);
        }
        final String deviceAlarms = intent.getStringExtra(Gadgetbridge.EXTRA_DEVICE_ALARMS);
        if (deviceAlarms != null) {
            editor.putString("last_device_alarms", deviceAlarms);
        }
        editor.apply();

        store.log(String.format(Locale.ROOT, "Gadgetbridge: %s%s - %s", status, verified ? " (verified)" : "", message));
        if (Gadgetbridge.STATUS_STOPPED.equals(status)) {
            return;
        }
        SyncEngine.applyStatus(context, status, verified, assigned != null ? assignedCsv.toString()
                : state.getString("last_assigned", ""), assigned != null ? dropped : state.getInt("last_dropped", 0), true);
    }
}
