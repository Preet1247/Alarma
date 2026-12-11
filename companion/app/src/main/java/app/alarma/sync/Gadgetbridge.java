package app.alarma.sync;

import android.app.BroadcastOptions;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.os.Build;

import java.util.ArrayList;
import java.util.List;

/**
 * Talks to Gadgetbridge through its SYNC_ALARMS intent (added by the Alarma Gadgetbridge
 * patches, see gadgetbridge/patches). Intents are sent to one explicit package, never broadcast
 * to everyone, because they contain alarm times and labels.
 *
 * <p>On Android 14 and later, requests share this app's identity: Gadgetbridge then only sends
 * status replies to the app that sent the request, and its replies share Gadgetbridge's identity,
 * which {@link StatusReceiver} checks.
 */
final class Gadgetbridge {
    static final String ACTION_SYNC_ALARMS = "nodomain.freeyourgadget.gadgetbridge.command.SYNC_ALARMS";
    static final String ACTION_STATUS = "nodomain.freeyourgadget.gadgetbridge.action.SYNC_ALARMS_STATUS";

    static final String EXTRA_DEVICE = "device";
    static final String EXTRA_ALARMS = "alarms";
    static final String EXTRA_REQUEST_ID = "request_id";
    static final String EXTRA_REPLY_PACKAGE = "reply_package";
    static final String EXTRA_STOP = "stop";
    static final String EXTRA_STATUS = "status";
    static final String EXTRA_MESSAGE = "message";
    static final String EXTRA_SLOTS = "slots";
    static final String EXTRA_ASSIGNED = "assigned";
    static final String EXTRA_DROPPED = "dropped";
    static final String EXTRA_VERIFIED = "verified";
    static final String EXTRA_DEVICE_ALARMS = "device_alarms";

    static final String STATUS_REJECTED = "rejected";
    static final String STATUS_PENDING = "pending";
    static final String STATUS_APPLIED = "applied";
    static final String STATUS_IN_SYNC = "in_sync";
    static final String STATUS_FAILED = "failed";
    static final String STATUS_STOPPED = "stopped";

    /** Known Gadgetbridge application IDs, the Alarma build first. */
    static final String[] PACKAGES = {
            "nodomain.freeyourgadget.gadgetbridge.alarma",
            "nodomain.freeyourgadget.gadgetbridge",
            "nodomain.freeyourgadget.gadgetbridge.nightly",
            "nodomain.freeyourgadget.gadgetbridge.nightly_nopebble",
    };

    static final String MAC_PATTERN = "^([0-9A-F]{2}:){5}[0-9A-F]{2}$";

    private Gadgetbridge() {
    }

    static List<String> installed(final Context context) {
        final List<String> found = new ArrayList<>();
        for (final String pkg : PACKAGES) {
            if (versionName(context, pkg) != null) {
                found.add(pkg);
            }
        }
        return found;
    }

    static String versionName(final Context context, final String pkg) {
        try {
            final PackageInfo info = context.getPackageManager().getPackageInfo(pkg, 0);
            return info.versionName;
        } catch (final PackageManager.NameNotFoundException e) {
            return null;
        }
    }

    /** The configured package if installed, else the first installed known package, else null. */
    static String target(final Context context) {
        final String configured = Settings.gadgetbridgePackage(context);
        if (!configured.isEmpty()) {
            return versionName(context, configured) != null ? configured : null;
        }
        final List<String> found = installed(context);
        return found.isEmpty() ? null : found.get(0);
    }

    static void sendSync(final Context context, final String pkg, final String mac, final String alarmsJson,
                         final String requestId) {
        send(context, new Intent(ACTION_SYNC_ALARMS)
                .setPackage(pkg)
                .putExtra(EXTRA_DEVICE, mac)
                .putExtra(EXTRA_ALARMS, alarmsJson)
                .putExtra(EXTRA_REQUEST_ID, requestId)
                .putExtra(EXTRA_REPLY_PACKAGE, context.getPackageName()));
    }

    static void sendStop(final Context context, final String pkg, final String mac, final String requestId) {
        send(context, new Intent(ACTION_SYNC_ALARMS)
                .setPackage(pkg)
                .putExtra(EXTRA_DEVICE, mac)
                .putExtra(EXTRA_STOP, true)
                .putExtra(EXTRA_REQUEST_ID, requestId)
                .putExtra(EXTRA_REPLY_PACKAGE, context.getPackageName()));
    }

    private static void send(final Context context, final Intent intent) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            final BroadcastOptions options = BroadcastOptions.makeBasic();
            options.setShareIdentityEnabled(true);
            context.sendBroadcast(intent, null, options.toBundle());
        } else {
            context.sendBroadcast(intent);
        }
    }
}
