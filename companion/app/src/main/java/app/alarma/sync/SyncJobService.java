package app.alarma.sync;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;
import android.content.SharedPreferences;

/**
 * Scheduled work. Nothing polls: the periodic job is a low-frequency safety net that re-sends
 * the (usually unchanged) list, which Gadgetbridge resolves without touching the band.
 */
public final class SyncJobService extends JobService {
    static final int JOB_PERIODIC = 1;
    static final int JOB_PROVIDER_CHANGED = 2;
    static final int JOB_REEVALUATE = 3;
    static final int JOB_RESPONSE_CHECK = 4;
    static final int JOB_RETRY = 5;

    private static final long PERIOD = 6 * 60 * 60 * 1000L;
    private static final long RESPONSE_TIMEOUT = 90 * 1000L;
    private static final long HOLD_RETRY = 2 * 60 * 1000L;
    private static final long[] RETRY_BACKOFF = {5 * 60_000L, 15 * 60_000L, 60 * 60_000L, 6 * 60 * 60_000L};

    @Override
    public boolean onStartJob(final JobParameters params) {
        new Thread(() -> {
            try {
                run(params.getJobId());
            } finally {
                jobFinished(params, false);
            }
        }, "alarma-job").start();
        return true;
    }

    @Override
    public boolean onStopJob(final JobParameters params) {
        return false;
    }

    private void run(final int jobId) {
        final Context context = getApplicationContext();
        switch (jobId) {
            case JOB_PERIODIC:
                SyncEngine.sync(context, "periodic check", true);
                break;
            case JOB_PROVIDER_CHANGED:
                SyncEngine.sync(context, "Samsung Clock alarms changed", false);
                // Content-trigger jobs fire once and count as pending while running, so re-arm
                // explicitly (as in Android's content-job sample) unless the provider is no longer used.
                if (SyncEngine.MODE_PROVIDER.equals(Settings.state(context).getString(Settings.ACTIVE_MODE, ""))) {
                    scheduleProviderJob(context);
                }
                break;
            case JOB_REEVALUATE:
                SyncEngine.sync(context, "alarm came within 7 days", true);
                break;
            case JOB_RESPONSE_CHECK:
                checkResponse(context);
                break;
            case JOB_RETRY:
                SyncEngine.sync(context, "retry", true);
                break;
            default:
                break;
        }
    }

    private static void checkResponse(final Context context) {
        final SharedPreferences state = Settings.state(context);
        if (!Settings.STATUS_SENT.equals(state.getString(Settings.LAST_STATUS, ""))) {
            return; // Gadgetbridge answered
        }
        final int count = state.getInt(Settings.NO_RESPONSE_COUNT, 0);
        state.edit()
                .putString(Settings.LAST_STATUS, Settings.STATUS_NO_RESPONSE)
                .putString(Settings.LAST_STATUS_MESSAGE, "Gadgetbridge did not answer. Is the Alarma build of "
                        + "Gadgetbridge installed and running?")
                .putLong(Settings.LAST_STATUS_AT, System.currentTimeMillis())
                .putInt(Settings.NO_RESPONSE_COUNT, count + 1)
                .apply();
        SyncEngine.applyStatus(context, Settings.STATUS_NO_RESPONSE, false, "", 0, false);
        final long delay = RETRY_BACKOFF[Math.min(count, RETRY_BACKOFF.length - 1)];
        AlarmStore.get(context).log("No answer from Gadgetbridge; retrying in " + delay / 60_000 + " min");
        schedule(context, new JobInfo.Builder(JOB_RETRY, component(context))
                .setMinimumLatency(delay)
                .setOverrideDeadline(delay + 15 * 60_000L)
                .build());
    }

    // ---- scheduling ----

    private static ComponentName component(final Context context) {
        return new ComponentName(context, SyncJobService.class);
    }

    private static void schedule(final Context context, final JobInfo job) {
        try {
            context.getSystemService(JobScheduler.class).schedule(job);
        } catch (final RuntimeException e) {
            AlarmStore.get(context).log("Could not schedule job " + job.getId() + ": " + e);
        }
    }

    static void ensureScheduled(final Context context, final boolean providerMode) {
        final JobScheduler scheduler = context.getSystemService(JobScheduler.class);
        if (scheduler.getPendingJob(JOB_PERIODIC) == null) {
            schedule(context, new JobInfo.Builder(JOB_PERIODIC, component(context))
                    .setPeriodic(PERIOD)
                    .setPersisted(true)
                    .build());
        }
        if (providerMode) {
            if (scheduler.getPendingJob(JOB_PROVIDER_CHANGED) == null) {
                scheduleProviderJob(context);
            }
        } else {
            scheduler.cancel(JOB_PROVIDER_CHANGED);
        }
    }

    /** Runs when Samsung Clock's alarm table changes (batched for a few seconds). */
    static void scheduleProviderJob(final Context context) {
        schedule(context, new JobInfo.Builder(JOB_PROVIDER_CHANGED, component(context))
                .addTriggerContentUri(new JobInfo.TriggerContentUri(SamsungClock.ALARM_URI,
                        JobInfo.TriggerContentUri.FLAG_NOTIFY_FOR_DESCENDANTS))
                .setTriggerContentUpdateDelay(2_000)
                .setTriggerContentMaxDelay(10_000)
                .build());
    }

    static void scheduleReevaluation(final Context context, final long atMillis) {
        final JobScheduler scheduler = context.getSystemService(JobScheduler.class);
        if (atMillis <= 0) {
            scheduler.cancel(JOB_REEVALUATE);
            return;
        }
        final long delay = Math.max(0, atMillis - System.currentTimeMillis());
        schedule(context, new JobInfo.Builder(JOB_REEVALUATE, component(context))
                .setMinimumLatency(delay)
                .setOverrideDeadline(delay + 60 * 60_000L)
                .setPersisted(true)
                .build());
    }

    static void scheduleResponseCheck(final Context context) {
        schedule(context, new JobInfo.Builder(JOB_RESPONSE_CHECK, component(context))
                .setMinimumLatency(RESPONSE_TIMEOUT)
                .setOverrideDeadline(RESPONSE_TIMEOUT + 5 * 60_000L)
                .build());
    }

    /** Retry soon after Samsung Clock's provider could not be read or validated. */
    static void scheduleHoldRetry(final Context context) {
        schedule(context, new JobInfo.Builder(JOB_RETRY, component(context))
                .setMinimumLatency(HOLD_RETRY)
                .setOverrideDeadline(HOLD_RETRY + 5 * 60_000L)
                .build());
    }

    static void cancelAll(final Context context) {
        context.getSystemService(JobScheduler.class).cancelAll();
    }
}
