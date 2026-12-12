package app.alarma.sync;

import android.app.usage.UsageStatsManager;
import android.content.Context;
import android.os.Build;
import android.os.PowerManager;

import java.util.ArrayList;
import java.util.List;

/**
 * Background restrictions that can delay or stop syncing. Android reports whether an app is exempt
 * from battery optimisation (any package), this app's own standby bucket, and whether this app is
 * exempt from being paused when unused. Samsung's "Sleeping apps" and "Deep sleeping apps" lists
 * cannot be read by apps; the warnings point to them.
 */
final class Battery {
    private Battery() {
    }

    /** Battery warnings for the status screen; empty if nothing is known to be restricted. */
    static List<String> warnings(final Context context, final String gbPackage) {
        final List<String> warnings = new ArrayList<>();
        final PowerManager pm = context.getSystemService(PowerManager.class);
        if (pm != null && gbPackage != null && !pm.isIgnoringBatteryOptimizations(gbPackage)) {
            warnings.add("Gadgetbridge is battery optimised: Android may stop it in the background, and the band "
                    + "then gets changes late. Set Gadgetbridge to \"Unrestricted\" and keep it out of Samsung's "
                    + "\"Sleeping apps\" and \"Deep sleeping apps\".");
        }
        final int bucket = standbyBucket(context);
        if (bucket >= UsageStatsManager.STANDBY_BUCKET_RARE) {
            warnings.add("Android restricts this app's background work (standby bucket " + bucketName(bucket)
                    + "): checks may run late. Set Alarma Sync to \"Unrestricted\" or open it once.");
        }
        return warnings;
    }

    /**
     * Whether Android may pause this app after it has not been opened for a few months (unused app
     * hibernation, Android 11 and later). Receiving broadcasts does not count as use, and a paused
     * app receives none, so syncing would stop without notice. The user can exempt the app.
     */
    static boolean mayBePausedWhenUnused(final Context context) {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
                && !context.getPackageManager().isAutoRevokeWhitelisted();
    }

    /** One line per fact, for diagnostics. */
    static String report(final Context context, final String gbPackage) {
        final PowerManager pm = context.getSystemService(PowerManager.class);
        final StringBuilder sb = new StringBuilder();
        if (pm != null) {
            sb.append("this app exempt from battery optimisation: ")
                    .append(pm.isIgnoringBatteryOptimizations(context.getPackageName())).append('\n');
            if (gbPackage != null) {
                sb.append("Gadgetbridge exempt from battery optimisation: ")
                        .append(pm.isIgnoringBatteryOptimizations(gbPackage)).append('\n');
            }
            sb.append("power save mode: ").append(pm.isPowerSaveMode()).append('\n');
        }
        sb.append("standby bucket: ").append(bucketName(standbyBucket(context))).append('\n');
        sb.append("may be paused when unused: ").append(mayBePausedWhenUnused(context)).append('\n');
        return sb.toString();
    }

    /** This app's standby bucket, or 0 if unknown (before Android 9). */
    private static int standbyBucket(final Context context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
            return 0;
        }
        final UsageStatsManager usage = context.getSystemService(UsageStatsManager.class);
        return usage == null ? 0 : usage.getAppStandbyBucket();
    }

    private static String bucketName(final int bucket) {
        switch (bucket) {
            case 0:
                return "unknown";
            case UsageStatsManager.STANDBY_BUCKET_ACTIVE:
                return "active";
            case UsageStatsManager.STANDBY_BUCKET_WORKING_SET:
                return "working set";
            case UsageStatsManager.STANDBY_BUCKET_FREQUENT:
                return "frequent";
            case UsageStatsManager.STANDBY_BUCKET_RARE:
                return "rare";
            case UsageStatsManager.STANDBY_BUCKET_RESTRICTED:
                return "restricted";
            default:
                return Integer.toString(bucket);
        }
    }
}
