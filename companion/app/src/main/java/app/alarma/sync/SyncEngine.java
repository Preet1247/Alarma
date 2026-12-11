package app.alarma.sync;

import android.content.Context;
import android.content.SharedPreferences;

import java.security.SecureRandom;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

import app.alarma.sync.core.DesiredState;
import app.alarma.sync.core.Json;
import app.alarma.sync.core.NextAlarm;
import app.alarma.sync.core.PhoneAlarm;
import app.alarma.sync.core.ProviderValidator;

/**
 * Reads the phone alarms, builds the list the band should hold, and hands it to Gadgetbridge.
 *
 * <p>The list sent is always complete (declarative), so sending it again is harmless; Gadgetbridge
 * compares it with the band and only transfers differences. Gadgetbridge also keeps the list and
 * re-applies it when the band reconnects, so this app does not watch Bluetooth.
 */
final class SyncEngine {
    static final String MODE_PROVIDER = "samsung_provider";
    static final String MODE_NEXT_ALARM = "next_alarm";
    /**
     * Provider mode was in use but the provider could not be read or validated this time: keep
     * the list the band has and try again shortly, rather than shrinking it to the next alarm.
     */
    static final String MODE_HOLD = "hold";

    /** Consecutive provider failures tolerated (with retries) before falling back to the next alarm. */
    static final int PROVIDER_FAILURES_BEFORE_FALLBACK = 3;

    /** Re-send an unchanged list at most this often unless forced (safety net, cheap no-op in Gadgetbridge). */
    private static final long RESEND_UNCHANGED_AFTER = 6 * 60 * 60 * 1000L;

    private static final Object LOCK = new Object();
    private static final SecureRandom RANDOM = new SecureRandom();

    private SyncEngine() {
    }

    static void sync(final Context context, final String reason, final boolean force) {
        synchronized (LOCK) {
            try {
                doSync(context.getApplicationContext(), reason, force);
            } catch (final RuntimeException e) {
                AlarmStore.get(context).log("Sync failed (" + reason + "): " + e);
            }
        }
    }

    private static void doSync(final Context context, final String reason, final boolean force) {
        final AlarmStore store = AlarmStore.get(context);
        final SharedPreferences state = Settings.state(context);
        final long now = System.currentTimeMillis();
        final ZoneId zone = ZoneId.systemDefault();

        if (!Settings.enabled(context)) {
            store.log("Sync skipped (" + reason + "): automatic sync is off");
            return;
        }
        final String mac = Settings.deviceMac(context);
        if (!mac.matches(Gadgetbridge.MAC_PATTERN)) {
            store.log("Sync skipped (" + reason + "): band MAC address not set");
            return;
        }
        final String gbPackage = Gadgetbridge.target(context);
        if (gbPackage == null) {
            store.log("Sync skipped (" + reason + "): Gadgetbridge not installed");
            return;
        }

        // 1. read phone alarms
        final List<PhoneAlarm> alarms = new ArrayList<>();
        final String mode = readAlarms(context, now, zone, alarms);
        if (MODE_HOLD.equals(mode)) {
            store.log("Samsung Clock alarms not read this time (" + reason + "); keeping the band's list and retrying soon");
            SyncJobService.scheduleHoldRetry(context);
            return;
        }

        // 2. build the band list
        final DesiredState.Result desired = DesiredState.build(alarms, now, zone, Settings.includeDisabled(context));
        final String json = Json.alarms(desired.alarms);
        final List<String> keys = new ArrayList<>();
        for (final DesiredState.BandAlarm alarm : desired.alarms) {
            keys.add(alarm.phoneKey);
        }

        // 3. record
        store.updatePhoneAlarms(alarms, now);
        for (final String[] skipped : desired.skipped) {
            store.setSyncState(skipped[0], AlarmStore.STATE_NOT_SYNCED, skipped[1], null, null, null);
        }
        for (final DesiredState.BandAlarm alarm : desired.alarms) {
            store.setSyncState(alarm.phoneKey, AlarmStore.STATE_SENT, null, null, alarm.mapping, null);
        }
        state.edit().putString(Settings.ACTIVE_MODE, mode).putLong(Settings.REEVALUATE_AT, desired.reevaluateAtMillis).apply();
        SyncJobService.scheduleReevaluation(context, desired.reevaluateAtMillis);
        SyncJobService.ensureScheduled(context, MODE_PROVIDER.equals(mode));

        // 4. send only if needed
        final String lastJson = state.getString(Settings.LAST_SENT_JSON, null);
        final String lastStatus = state.getString(Settings.LAST_STATUS, "");
        final long lastSentAt = state.getLong(Settings.LAST_SENT_AT, 0);
        final boolean unchanged = json.equals(lastJson) && gbPackage.equals(state.getString(Settings.LAST_SENT_PACKAGE, ""));
        final boolean healthy = Gadgetbridge.STATUS_IN_SYNC.equals(lastStatus)
                || Gadgetbridge.STATUS_APPLIED.equals(lastStatus)
                || Gadgetbridge.STATUS_PENDING.equals(lastStatus)
                || Settings.STATUS_SENT.equals(lastStatus);
        if (!force && unchanged && healthy && now - lastSentAt < RESEND_UNCHANGED_AFTER) {
            store.log(String.format(Locale.ROOT, "No change (%s, %s): %d band alarms", reason, mode, desired.alarms.size()));
            restoreStatesFromLastStatus(context);
            return;
        }

        // Record the request before sending, so a fast reply is matched to it.
        final String requestId = newRequestId();
        state.edit()
                .putString(Settings.LAST_SENT_JSON, json)
                .putString(Settings.LAST_SENT_KEYS, String.join("\n", keys))
                .putString(Settings.LAST_SENT_REQUEST, requestId)
                .putString(Settings.LAST_SENT_PACKAGE, gbPackage)
                .putLong(Settings.LAST_SENT_AT, now)
                .putString(Settings.LAST_STATUS, Settings.STATUS_SENT)
                .putString(Settings.LAST_STATUS_MESSAGE, "Waiting for Gadgetbridge")
                .putLong(Settings.LAST_STATUS_AT, now)
                .apply();
        Gadgetbridge.sendSync(context, gbPackage, mac, json, requestId);
        store.log(String.format(Locale.ROOT, "Sent %d band alarms to %s (%s, %s, request %s)",
                desired.alarms.size(), gbPackage, reason, mode, requestId));
        SyncJobService.scheduleResponseCheck(context);
    }

    /** A request ID other apps cannot guess, so status replies cannot be forged for it. */
    static String newRequestId() {
        return Long.toHexString(RANDOM.nextLong() & Long.MAX_VALUE);
    }

    /**
     * Reads alarms from Samsung Clock's provider if it is readable and its contents agree with
     * Android's next-alarm information; otherwise uses only the next alarm. If the provider was
     * in use and fails only briefly (for example while Samsung Clock rewrites a row), returns
     * {@link #MODE_HOLD} without alarms for up to {@link #PROVIDER_FAILURES_BEFORE_FALLBACK}
     * consecutive attempts.
     *
     * @return the mode used
     */
    static String readAlarms(final Context context, final long now, final ZoneId zone, final List<PhoneAlarm> out) {
        final AlarmStore store = AlarmStore.get(context);
        final SharedPreferences state = Settings.state(context);
        final SamsungClock.SystemNext next = SamsungClock.systemNext(context);

        if (Settings.MODE_AUTO.equals(Settings.mode(context))) {
            final SamsungClock.ProviderRead read = SamsungClock.readProvider(context);
            if (read.ok) {
                final List<String> problems = ProviderValidator.validate(read.alarms,
                        next != null && next.isSamsungClock() ? next.triggerMillis : 0,
                        next != null && !next.isSamsungClock(), now, zone);
                if (problems.isEmpty()) {
                    state.edit().putString(Settings.PROVIDER_REPORT, "OK: " + read.report)
                            .putInt(Settings.PROVIDER_FAILURES, 0).apply();
                    out.addAll(read.alarms);
                    return MODE_PROVIDER;
                }
                final String report = "Provider data did not pass validation: " + String.join("; ", problems);
                if (!report.equals(state.getString(Settings.PROVIDER_REPORT, ""))) {
                    store.log(report);
                }
                state.edit().putString(Settings.PROVIDER_REPORT, report + "\n" + read.report).apply();
            } else {
                final String report = "Provider not usable: " + read.report;
                if (!report.equals(state.getString(Settings.PROVIDER_REPORT, ""))) {
                    store.log(report);
                }
                state.edit().putString(Settings.PROVIDER_REPORT, report).apply();
            }
            final int failures = state.getInt(Settings.PROVIDER_FAILURES, 0) + 1;
            state.edit().putInt(Settings.PROVIDER_FAILURES, failures).apply();
            if (MODE_PROVIDER.equals(state.getString(Settings.ACTIVE_MODE, ""))
                    && failures < PROVIDER_FAILURES_BEFORE_FALLBACK) {
                return MODE_HOLD;
            }
        }

        if (next != null && next.isSamsungClock()) {
            out.add(NextAlarm.fromTrigger(next.triggerMillis, zone));
        } else if (next != null) {
            // Another app's alarm comes first, so Samsung Clock's next alarm is not visible.
            // Keep the last known Samsung alarm while it is still in the future.
            for (final AlarmStore.Row row : store.rows()) {
                if (NextAlarm.KEY.equals(row.phoneKey) && row.nextTrigger > now) {
                    out.add(NextAlarm.fromTrigger(row.nextTrigger, zone));
                    store.log("Next alarm belongs to " + next.creatorPackage + "; keeping last known Samsung alarm");
                }
            }
        }
        return MODE_NEXT_ALARM;
    }

    /** After a "no change" decision, keep showing the band state from the last Gadgetbridge reply. */
    private static void restoreStatesFromLastStatus(final Context context) {
        final SharedPreferences state = Settings.state(context);
        applyStatus(context, state.getString(Settings.LAST_STATUS, ""), state.getBoolean("last_verified", false),
                state.getString("last_assigned", ""), state.getInt("last_dropped", 0), false);
    }

    /** Updates per-alarm states from a Gadgetbridge status (or a stored copy of one). */
    static void applyStatus(final Context context, final String status, final boolean verified,
                            final String assignedCsv, final int dropped, final boolean fresh) {
        final AlarmStore store = AlarmStore.get(context);
        final SharedPreferences state = Settings.state(context);
        final String keysJoined = state.getString(Settings.LAST_SENT_KEYS, "");
        final List<String> keys = keysJoined.isEmpty() ? Collections.emptyList() : Arrays.asList(keysJoined.split("\n"));
        final String[] assigned = assignedCsv.isEmpty() ? new String[0] : assignedCsv.split(",");
        final long now = System.currentTimeMillis();

        final String alarmState;
        switch (status) {
            case Gadgetbridge.STATUS_IN_SYNC:
                alarmState = verified ? AlarmStore.STATE_VERIFIED : AlarmStore.STATE_ON_BAND;
                break;
            case Gadgetbridge.STATUS_APPLIED:
                alarmState = AlarmStore.STATE_ON_BAND;
                break;
            case Gadgetbridge.STATUS_PENDING:
                alarmState = AlarmStore.STATE_QUEUED;
                break;
            case Gadgetbridge.STATUS_REJECTED:
            case Gadgetbridge.STATUS_FAILED:
            case Settings.STATUS_NO_RESPONSE:
                alarmState = AlarmStore.STATE_FAILED;
                break;
            default:
                alarmState = AlarmStore.STATE_SENT;
        }
        for (int i = 0; i < keys.size(); i++) {
            final String key = keys.get(i);
            if (i < assigned.length && !assigned[i].isEmpty()) {
                store.setSyncState(key, alarmState, null, Integer.parseInt(assigned[i].trim()), null,
                        fresh && AlarmStore.STATE_VERIFIED.equals(alarmState) ? now : null);
            } else if (dropped > 0 && i >= keys.size() - dropped) {
                store.setSyncState(key, AlarmStore.STATE_NO_SLOT, "band has no free slot", null, null, null);
            } else {
                store.setSyncState(key, alarmState, null, null, null, null);
            }
        }
    }
}
