package app.alarma.sync;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.BroadcastOptions;
import android.app.job.JobInfo;
import android.app.job.JobScheduler;
import android.content.Intent;
import android.os.Bundle;

import org.junit.Test;

import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;

import app.alarma.sync.core.DesiredState;
import app.alarma.sync.core.Days;
import app.alarma.sync.core.PhoneAlarm;
import app.alarma.sync.core.SamsungRepeat;

public class SyncEngineTest extends AndroidTestBase {
    private static final int WEEKDAYS = SamsungRepeat.encode(Days.WEEKDAYS, SamsungRepeat.TYPE_WEEKLY);
    private static final int WEEKEND = SamsungRepeat.encode(
            PhoneAlarm.dayBit(Calendar.SATURDAY) | PhoneAlarm.dayBit(Calendar.SUNDAY), SamsungRepeat.TYPE_WEEKLY);

    private final ZoneId zone = ZoneId.systemDefault();

    private long nextWeekday(final int hour, final int minute) {
        return DesiredState.nextWeekly(hour, minute, Days.WEEKDAYS, System.currentTimeMillis(), zone);
    }

    /** Samsung Clock with a 06:58 weekday alarm (on, next) and a 09:15 weekend alarm (off). */
    private long twoSamsungAlarms() {
        final long next = nextWeekday(6, 58);
        FakeClockProvider.add(1, true, next, 6, 58, WEEKDAYS, "Work");
        FakeClockProvider.add(2, false, 0, 9, 15, WEEKEND, "Weekend");
        setNextAlarm(next, SamsungClock.PACKAGE);
        return next;
    }

    private List<Integer> jobIds() {
        final List<Integer> ids = new ArrayList<>();
        for (final JobInfo job : app.getSystemService(JobScheduler.class).getAllPendingJobs()) {
            ids.add(job.getId());
        }
        return ids;
    }

    @Test
    public void providerModeSendsTheFullListToGadgetbridge() {
        twoSamsungAlarms();
        grantReadAlarm();

        SyncEngine.sync(app, "test", false);

        final Intent sent = lastSync();
        assertNotNull(sent);
        assertEquals(GB, sent.getPackage());
        assertEquals(MAC, sent.getStringExtra(Gadgetbridge.EXTRA_DEVICE));
        assertEquals(app.getPackageName(), sent.getStringExtra(Gadgetbridge.EXTRA_REPLY_PACKAGE));
        assertEquals("[{\"hour\":6,\"minute\":58,\"days\":[2,3,4,5,6],\"enabled\":true,\"title\":\"Work\"},"
                        + "{\"hour\":9,\"minute\":15,\"days\":[7,1],\"enabled\":false,\"title\":\"Weekend\"}]",
                sent.getStringExtra(Gadgetbridge.EXTRA_ALARMS));
        assertEquals(SyncEngine.MODE_PROVIDER, Settings.state(app).getString(Settings.ACTIVE_MODE, ""));
        assertEquals(AlarmStore.STATE_SENT, row("samsung:1").syncState);
        assertEquals(AlarmStore.STATE_SENT, row("samsung:2").syncState);
        assertTrue("periodic reconcile job", jobIds().contains(1));
        assertTrue("provider content-trigger job", jobIds().contains(2));
        assertTrue("reply check job", jobIds().contains(4));
    }

    @Test
    public void unchangedListIsNotSentAgainUnlessForced() {
        twoSamsungAlarms();
        grantReadAlarm();
        SyncEngine.sync(app, "first", false);
        SyncEngine.sync(app, "second", false);
        assertEquals(1, syncBroadcasts().size());

        SyncEngine.sync(app, "forced", true);
        assertEquals(2, syncBroadcasts().size());
    }

    @Test
    public void changedAlarmIsSent() {
        twoSamsungAlarms();
        grantReadAlarm();
        SyncEngine.sync(app, "first", false);

        // user moves the weekday alarm to 07:05
        FakeClockProvider.reset();
        final long next = nextWeekday(7, 5);
        FakeClockProvider.add(1, true, next, 7, 5, WEEKDAYS, "Work");
        FakeClockProvider.add(2, false, 0, 9, 15, WEEKEND, "Weekend");
        setNextAlarm(next, SamsungClock.PACKAGE);
        SyncEngine.sync(app, "edit", false);

        assertEquals(2, syncBroadcasts().size());
        assertTrue(lastSync().getStringExtra(Gadgetbridge.EXTRA_ALARMS).startsWith("[{\"hour\":7,\"minute\":5,"));
    }

    @Test
    public void deletedAlarmDisappearsFromTheList() {
        twoSamsungAlarms();
        grantReadAlarm();
        SyncEngine.sync(app, "first", false);

        FakeClockProvider.reset();
        FakeClockProvider.add(2, false, 0, 9, 15, WEEKEND, "Weekend");
        app.getSystemService(android.app.AlarmManager.class).cancel(
                android.app.PendingIntent.getBroadcast(app, 2, new Intent("ring"), android.app.PendingIntent.FLAG_IMMUTABLE));
        SyncEngine.sync(app, "delete", false);

        assertEquals("[{\"hour\":9,\"minute\":15,\"days\":[7,1],\"enabled\":false,\"title\":\"Weekend\"}]",
                lastSync().getStringExtra(Gadgetbridge.EXTRA_ALARMS));
        assertNull("deleted alarm removed from the local table", row("samsung:1"));
    }

    @Test
    public void withoutPermissionOnlyTheNextAlarmIsSent() {
        final long next = twoSamsungAlarms();

        SyncEngine.sync(app, "test", false);

        assertEquals(SyncEngine.MODE_NEXT_ALARM, Settings.state(app).getString(Settings.ACTIVE_MODE, ""));
        final String json = lastSync().getStringExtra(Gadgetbridge.EXTRA_ALARMS);
        assertTrue(json, json.startsWith("[{\"hour\":6,\"minute\":58,"));
        assertTrue(json, json.contains("\"title\":\"Next alarm\""));
        assertEquals(1, json.split("\\{").length - 1);
        assertNotNull(row("next"));
        assertEquals(next, row("next").nextTrigger);
        assertFalse("no provider job in next-alarm mode", jobIds().contains(2));
    }

    @Test
    public void providerDataThatDisagreesWithAndroidIsNotTrusted() {
        // provider says 06:58, but Android's next Samsung alarm is at 07:30
        FakeClockProvider.add(1, true, nextWeekday(6, 58), 6, 58, WEEKDAYS, "Work");
        setNextAlarm(nextWeekday(7, 30), SamsungClock.PACKAGE);
        grantReadAlarm();

        SyncEngine.sync(app, "test", false);

        assertEquals(SyncEngine.MODE_NEXT_ALARM, Settings.state(app).getString(Settings.ACTIVE_MODE, ""));
        assertTrue(Settings.state(app).getString(Settings.PROVIDER_REPORT, "").startsWith("Provider data did not pass validation"));
        assertTrue(lastSync().getStringExtra(Gadgetbridge.EXTRA_ALARMS).startsWith("[{\"hour\":7,\"minute\":30,"));
    }

    @Test
    public void unknownSchemaFallsBackToNextAlarm() {
        FakeClockProvider.columns = new String[]{"_id", "enabled", "time"};
        FakeClockProvider.rows.add(new Object[]{1L, 1, 658});
        setNextAlarm(nextWeekday(6, 58), SamsungClock.PACKAGE);
        grantReadAlarm();

        SyncEngine.sync(app, "test", false);

        assertEquals(SyncEngine.MODE_NEXT_ALARM, Settings.state(app).getString(Settings.ACTIVE_MODE, ""));
        assertTrue(Settings.state(app).getString(Settings.PROVIDER_REPORT, "").contains("missing 'active'"));
    }

    @Test
    public void anotherAppsEarlierAlarmKeepsTheLastKnownSamsungAlarm() {
        final long samsung = nextWeekday(6, 58);
        setNextAlarm(samsung, SamsungClock.PACKAGE);
        SyncEngine.sync(app, "first", false);
        final String first = lastSync().getStringExtra(Gadgetbridge.EXTRA_ALARMS);

        setNextAlarm(samsung - 3600_000L, "com.google.android.deskclock");
        SyncEngine.sync(app, "other app", false);

        assertEquals("band keeps the Samsung alarm; nothing new to send", 1, syncBroadcasts().size());
        assertEquals(first, Settings.state(app).getString(Settings.LAST_SENT_JSON, ""));
    }

    @Test
    public void otherAppsAlarmsAreNeverSent() {
        setNextAlarm(nextWeekday(6, 58), "com.google.android.deskclock");
        SyncEngine.sync(app, "test", false);
        assertEquals("[]", lastSync().getStringExtra(Gadgetbridge.EXTRA_ALARMS));
    }

    @Test
    public void nothingIsSentWhileSyncIsOffOrUnconfigured() {
        twoSamsungAlarms();
        Settings.settings(app).edit().putBoolean("enabled", false).commit();
        SyncEngine.sync(app, "off", true);
        Settings.settings(app).edit().putBoolean("enabled", true).putString("device_mac", "not a mac").commit();
        SyncEngine.sync(app, "bad mac", true);
        assertTrue(syncBroadcasts().isEmpty());
    }

    @Test
    public void gadgetbridgeMissingIsReported() {
        shadowOf(app.getPackageManager()).removePackage(GB);
        twoSamsungAlarms();
        SyncEngine.sync(app, "test", true);
        assertTrue(syncBroadcasts().isEmpty());
        assertTrue(AlarmStore.get(app).recentLog(1).get(0)[1].contains("Gadgetbridge not installed"));
    }

    @Test
    public void aBriefProviderFailureKeepsTheBandListAndRetries() {
        final long next = twoSamsungAlarms();
        grantReadAlarm();
        SyncEngine.sync(app, "first", false);
        final String sent = lastSync().getStringExtra(Gadgetbridge.EXTRA_ALARMS);

        // Samsung Clock is mid-way through rewriting the row: its ring time is not yet updated
        FakeClockProvider.reset();
        FakeClockProvider.add(1, true, next + 2 * 3600_000L, 6, 58, WEEKDAYS, "Work");
        FakeClockProvider.add(2, false, 0, 9, 15, WEEKEND, "Weekend");
        SyncEngine.sync(app, "glitch", false);

        assertEquals("nothing sent while holding", 1, syncBroadcasts().size());
        assertEquals(SyncEngine.MODE_PROVIDER, Settings.state(app).getString(Settings.ACTIVE_MODE, ""));
        assertEquals(1, Settings.state(app).getInt(Settings.PROVIDER_FAILURES, 0));
        assertTrue("retry scheduled", jobIds().contains(SyncJobService.JOB_RETRY));
        assertNotNull("phone alarms are not forgotten", row("samsung:2"));

        // the row is complete again
        FakeClockProvider.reset();
        twoSamsungAlarms();
        SyncEngine.sync(app, "retry", false);
        assertEquals(1, syncBroadcasts().size());
        assertEquals(sent, Settings.state(app).getString(Settings.LAST_SENT_JSON, ""));
        assertEquals(0, Settings.state(app).getInt(Settings.PROVIDER_FAILURES, 0));
    }

    @Test
    public void aLastingProviderFailureFallsBackToTheNextAlarm() {
        final long next = twoSamsungAlarms();
        grantReadAlarm();
        SyncEngine.sync(app, "first", false);

        FakeClockProvider.reset();
        FakeClockProvider.add(1, true, next + 2 * 3600_000L, 6, 58, WEEKDAYS, "Work");
        for (int i = 1; i < SyncEngine.PROVIDER_FAILURES_BEFORE_FALLBACK; i++) {
            SyncEngine.sync(app, "failure " + i, false);
            assertEquals(1, syncBroadcasts().size());
        }
        SyncEngine.sync(app, "failure " + SyncEngine.PROVIDER_FAILURES_BEFORE_FALLBACK, false);

        assertEquals(2, syncBroadcasts().size());
        assertEquals(SyncEngine.MODE_NEXT_ALARM, Settings.state(app).getString(Settings.ACTIVE_MODE, ""));
        final String json = lastSync().getStringExtra(Gadgetbridge.EXTRA_ALARMS);
        assertTrue(json, json.contains("\"title\":\"Next alarm\""));
    }

    @Test
    public void requestIdsAreUnguessableAndRecorded() {
        twoSamsungAlarms();
        grantReadAlarm();
        SyncEngine.sync(app, "a", true);
        SyncEngine.sync(app, "b", true);
        final String first = syncBroadcasts().get(0).getStringExtra(Gadgetbridge.EXTRA_REQUEST_ID);
        final String second = syncBroadcasts().get(1).getStringExtra(Gadgetbridge.EXTRA_REQUEST_ID);
        assertTrue(first, first.matches("[0-9a-f]{1,16}"));
        assertFalse(first.equals(second));
        assertEquals(second, Settings.state(app).getString(Settings.LAST_SENT_REQUEST, ""));
    }

    @Test
    public void oneTimeAlarmTomorrowIsSentAsThatWeekday() {
        final long tomorrow = System.currentTimeMillis() + 20 * 3600_000L;
        final java.time.ZonedDateTime t = java.time.Instant.ofEpochMilli(tomorrow).atZone(zone);
        FakeClockProvider.add(3, true, tomorrow, t.getHour(), t.getMinute(), SamsungRepeat.TYPE_ONCE, "Flight");
        setNextAlarm(tomorrow, SamsungClock.PACKAGE);
        grantReadAlarm();

        SyncEngine.sync(app, "test", false);

        final int calendarDay = Days.calendarDay(t.getDayOfWeek());
        assertEquals("[{\"hour\":" + t.getHour() + ",\"minute\":" + t.getMinute() + ",\"days\":[" + calendarDay
                + "],\"enabled\":true,\"title\":\"Flight\"}]", lastSync().getStringExtra(Gadgetbridge.EXTRA_ALARMS));
        assertEquals("weekday", row("samsung:3").bandMapping);
    }

    @Test
    public void requestsShareThisAppsIdentityWithGadgetbridge() {
        // Android 14+: Gadgetbridge only replies to a sender it can identify
        twoSamsungAlarms();
        grantReadAlarm();
        SyncEngine.sync(app, "test", false);

        final Bundle options = shadowOf(app).getBroadcastOptions(lastSync());
        assertNotNull("request sent without broadcast options", options);
        assertTrue(BroadcastOptions.fromBundle(options).isShareIdentityEnabled());
    }
}
