package app.alarma.sync;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.Intent;

import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import app.alarma.sync.core.DesiredState;
import app.alarma.sync.core.Days;
import app.alarma.sync.core.SamsungRepeat;

public class StatusReceiverTest extends AndroidTestBase {
    private String request;

    @Before
    public void syncTwoAlarms() {
        final long next = DesiredState.nextWeekly(6, 58, Days.WEEKDAYS, System.currentTimeMillis(), java.time.ZoneId.systemDefault());
        FakeClockProvider.add(1, true, next, 6, 58, SamsungRepeat.encode(Days.WEEKDAYS, SamsungRepeat.TYPE_WEEKLY), "Work");
        FakeClockProvider.add(2, true, next + 3600_000L, 7, 58, SamsungRepeat.encode(Days.WEEKDAYS, SamsungRepeat.TYPE_WEEKLY), "Late");
        setNextAlarm(next, SamsungClock.PACKAGE);
        grantReadAlarm();
        SyncEngine.sync(app, "test", false);
        request = lastSync().getStringExtra(Gadgetbridge.EXTRA_REQUEST_ID);
    }

    private Intent status(final String device, final String requestId, final String status) {
        return new Intent(Gadgetbridge.ACTION_STATUS)
                .putExtra(Gadgetbridge.EXTRA_DEVICE, device)
                .putExtra(Gadgetbridge.EXTRA_REQUEST_ID, requestId)
                .putExtra(Gadgetbridge.EXTRA_STATUS, status)
                .putExtra(Gadgetbridge.EXTRA_MESSAGE, "test")
                .putExtra(Gadgetbridge.EXTRA_SLOTS, 10);
    }

    /** As delivered on Android 14+ from the Gadgetbridge package the request went to. */
    private void receive(final Intent intent) {
        StatusReceiver.handle(app, intent, true, GB);
    }

    private void assertIgnored() {
        assertEquals(Settings.STATUS_SENT, Settings.state(app).getString(Settings.LAST_STATUS, ""));
        assertEquals(AlarmStore.STATE_SENT, row("samsung:1").syncState);
        assertEquals(0, Settings.state(app).getLong(Settings.LAST_VERIFIED_AT, 0));
    }

    @Test
    public void verifiedReplyMarksAlarmsVerifiedWithTheirSlots() {
        receive(status(MAC, request, Gadgetbridge.STATUS_IN_SYNC)
                .putExtra(Gadgetbridge.EXTRA_VERIFIED, true)
                .putIntegerArrayListExtra(Gadgetbridge.EXTRA_ASSIGNED, new ArrayList<>(Arrays.asList(3, 0))));

        assertEquals(AlarmStore.STATE_VERIFIED, row("samsung:1").syncState);
        assertEquals(Integer.valueOf(3), row("samsung:1").bandPosition);
        assertEquals(Integer.valueOf(0), row("samsung:2").bandPosition);
        assertTrue(row("samsung:1").lastSynced > 0);
        assertTrue(Settings.state(app).getLong(Settings.LAST_VERIFIED_AT, 0) > 0);
        assertEquals(10, Settings.state(app).getInt(Settings.BAND_SLOTS, -1));
    }

    @Test
    public void pendingReplyMarksAlarmsQueued() {
        receive(status(MAC, request, Gadgetbridge.STATUS_PENDING));
        assertEquals(AlarmStore.STATE_QUEUED, row("samsung:1").syncState);
        assertEquals(AlarmStore.STATE_QUEUED, row("samsung:2").syncState);
    }

    @Test
    public void droppedAlarmsHaveNoSlot() {
        receive(status(MAC, request, Gadgetbridge.STATUS_APPLIED)
                .putIntegerArrayListExtra(Gadgetbridge.EXTRA_ASSIGNED, new ArrayList<>(List.of(0)))
                .putExtra(Gadgetbridge.EXTRA_DROPPED, 1));
        assertEquals(AlarmStore.STATE_ON_BAND, row("samsung:1").syncState);
        assertEquals(AlarmStore.STATE_NO_SLOT, row("samsung:2").syncState);
        assertNull(row("samsung:2").bandPosition);
    }

    @Test
    public void replyForAnotherBandIsIgnored() {
        receive(status("11:22:33:44:55:66", request, Gadgetbridge.STATUS_FAILED));
        assertEquals(Settings.STATUS_SENT, Settings.state(app).getString(Settings.LAST_STATUS, ""));
        assertEquals(AlarmStore.STATE_SENT, row("samsung:1").syncState);
    }

    @Test
    public void replyToAnOlderRequestIsIgnored() {
        receive(status(MAC, "older", Gadgetbridge.STATUS_IN_SYNC).putExtra(Gadgetbridge.EXTRA_VERIFIED, true));
        assertIgnored();
    }

    @Test
    public void replyWithoutARequestIdIsIgnored() {
        receive(status(MAC, null, Gadgetbridge.STATUS_IN_SYNC).putExtra(Gadgetbridge.EXTRA_VERIFIED, true));
        assertIgnored();
    }

    @Test
    public void replyFromAnotherAppIsIgnored() {
        StatusReceiver.handle(app, status(MAC, request, Gadgetbridge.STATUS_IN_SYNC)
                .putExtra(Gadgetbridge.EXTRA_VERIFIED, true), true, "com.example.other");
        assertIgnored();
    }

    @Test
    public void replyWhoseSenderIsUnknownIsIgnoredWhereAndroidCanTell() {
        StatusReceiver.handle(app, status(MAC, request, Gadgetbridge.STATUS_IN_SYNC)
                .putExtra(Gadgetbridge.EXTRA_VERIFIED, true), true, null);
        assertIgnored();
        // delivered without a sender identity, as an app that does not share it would
        new StatusReceiver().onReceive(app, status(MAC, request, Gadgetbridge.STATUS_IN_SYNC)
                .putExtra(Gadgetbridge.EXTRA_VERIFIED, true));
        assertIgnored();
    }

    @Test
    public void beforeAndroid14TheRequestIdIsEnough() {
        StatusReceiver.handle(app, status(MAC, request, Gadgetbridge.STATUS_PENDING), false, null);
        assertEquals(AlarmStore.STATE_QUEUED, row("samsung:1").syncState);
    }

    @Test
    public void failedReplyIsShownAndUnchangedListIsResentLater() {
        receive(status(MAC, request, Gadgetbridge.STATUS_FAILED));
        assertEquals(AlarmStore.STATE_FAILED, row("samsung:1").syncState);
        // "failed" is not healthy, so the next (unforced) sync sends the same list again
        SyncEngine.sync(app, "retry", false);
        assertEquals(2, syncBroadcasts().size());
    }
}
