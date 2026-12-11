package app.alarma.sync;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;

import java.text.DateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

import app.alarma.sync.core.Days;

/**
 * A text report of everything the app knows: phone, Samsung Clock provider probe, next alarm,
 * Gadgetbridge, alarm mapping and recent log. Alarm labels are redacted unless asked for.
 * Contains no account data; the band MAC address is shortened.
 */
final class Diagnostics {
    private Diagnostics() {
    }

    static String report(final Context context, final boolean includeLabels) {
        final StringBuilder sb = new StringBuilder();
        final SharedPreferences state = Settings.state(context);
        final DateFormat fmt = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.MEDIUM);

        sb.append("== Alarma Sync diagnostics ").append(fmt.format(new Date())).append('\n');
        sb.append("app ").append(BuildConfig.VERSION_NAME).append('\n');
        sb.append("phone ").append(Build.MANUFACTURER).append(' ').append(Build.MODEL)
                .append(" (").append(Build.DEVICE).append("), Android ").append(Build.VERSION.RELEASE)
                .append(" / SDK ").append(Build.VERSION.SDK_INT).append(", build ").append(Build.DISPLAY).append('\n');
        sb.append("one ui ").append(oneUiVersion()).append('\n');

        sb.append("\n== Samsung Clock\n");
        final String clockVersion = SamsungClock.versionName(context);
        sb.append("package ").append(SamsungClock.PACKAGE).append(": ")
                .append(clockVersion == null ? "not installed / not visible" : clockVersion).append('\n');
        sb.append(SamsungClock.probe(context));
        final SamsungClock.ProviderRead read = SamsungClock.readProvider(context);
        sb.append("provider read: ").append(read.ok ? "OK" : "not usable").append(" - ")
                .append(includeLabels ? read.report : read.report.replaceAll("columns=\\[[^]]*]", "columns=[...]")).append('\n');
        sb.append("last validation: ").append(state.getString(Settings.PROVIDER_REPORT, "-").split("\n")[0]).append('\n');
        sb.append("consecutive provider failures: ").append(state.getInt(Settings.PROVIDER_FAILURES, 0)).append('\n');

        final SamsungClock.SystemNext next = SamsungClock.systemNext(context);
        sb.append("next alarm clock: ").append(next == null ? "none"
                : fmt.format(new Date(next.triggerMillis)) + " by " + next.creatorPackage).append('\n');

        sb.append("\n== Gadgetbridge\n");
        for (final String pkg : Gadgetbridge.PACKAGES) {
            final String v = Gadgetbridge.versionName(context, pkg);
            if (v != null) {
                sb.append(pkg).append(' ').append(v).append('\n');
            }
        }
        sb.append("target: ").append(Gadgetbridge.target(context)).append('\n');

        sb.append("\n== Battery\n");
        sb.append(Battery.report(context, Gadgetbridge.target(context)));

        sb.append("\n== Sync\n");
        sb.append("enabled=").append(Settings.enabled(context))
                .append(" band=").append(shortMac(Settings.deviceMac(context)))
                .append(" mode setting=").append(Settings.mode(context))
                .append(" active mode=").append(state.getString(Settings.ACTIVE_MODE, "-"))
                .append(" include disabled=").append(Settings.includeDisabled(context)).append('\n');
        sb.append("last sent: ").append(time(fmt, state.getLong(Settings.LAST_SENT_AT, 0)))
                .append(" request ").append(state.getString(Settings.LAST_SENT_REQUEST, "-")).append('\n');
        sb.append("last status: ").append(state.getString(Settings.LAST_STATUS, "-")).append(" - ")
                .append(state.getString(Settings.LAST_STATUS_MESSAGE, "")).append(" at ")
                .append(time(fmt, state.getLong(Settings.LAST_STATUS_AT, 0))).append('\n');
        sb.append("last verified on band: ").append(time(fmt, state.getLong(Settings.LAST_VERIFIED_AT, 0))).append('\n');
        sb.append("band alarm slots: ").append(state.getInt(Settings.BAND_SLOTS, -1)).append('\n');
        final long reevaluate = state.getLong(Settings.REEVALUATE_AT, 0);
        if (reevaluate > 0) {
            sb.append("re-check at: ").append(fmt.format(new Date(reevaluate))).append('\n');
        }

        sb.append("\n== Alarms (phone -> band)\n");
        for (final AlarmStore.Row row : AlarmStore.get(context).rows()) {
            sb.append(describe(row, includeLabels)).append('\n');
        }
        if (includeLabels) {
            sb.append("band alarms reported by Gadgetbridge: ").append(state.getString("last_device_alarms", "-")).append('\n');
        }

        sb.append("\n== Log (newest first)\n");
        final List<String[]> log = AlarmStore.get(context).recentLog(40);
        for (final String[] entry : log) {
            sb.append(fmt.format(new Date(Long.parseLong(entry[0])))).append("  ").append(entry[1]).append('\n');
        }
        return sb.toString();
    }

    static String describe(final AlarmStore.Row row, final boolean includeLabel) {
        final StringBuilder sb = new StringBuilder();
        sb.append(Days.format(row.hour, row.minute, row.days));
        if (!row.enabled) {
            sb.append(" (off)");
        }
        if (includeLabel && !row.label.isEmpty()) {
            sb.append(" \"").append(row.label).append('"');
        }
        sb.append("  [").append(row.phoneKey).append("]  -> ").append(row.syncState);
        if (row.bandPosition != null) {
            sb.append(", band slot ").append(row.bandPosition);
        }
        if (row.bandMapping != null && !row.bandMapping.isEmpty()) {
            sb.append(", as ").append(row.bandMapping);
        }
        if (row.syncNote != null && !row.syncNote.isEmpty()) {
            sb.append(" (").append(row.syncNote).append(')');
        }
        return sb.toString();
    }

    private static String time(final DateFormat fmt, final long millis) {
        return millis <= 0 ? "never" : fmt.format(new Date(millis));
    }

    static String shortMac(final String mac) {
        return mac.length() == 17 ? "..:" + mac.substring(12) : (mac.isEmpty() ? "(not set)" : mac);
    }

    /** Raw value of Samsung's Build.VERSION.SEM_PLATFORM_INT, if the field exists; not decoded here. */
    private static String oneUiVersion() {
        try {
            final int value = Build.VERSION.class.getField("SEM_PLATFORM_INT").getInt(null);
            return String.format(Locale.ROOT, "SEM_PLATFORM_INT=%d", value);
        } catch (final ReflectiveOperationException | RuntimeException e) {
            return "unknown (use: adb shell getprop ro.build.version.oneui)";
        }
    }
}
