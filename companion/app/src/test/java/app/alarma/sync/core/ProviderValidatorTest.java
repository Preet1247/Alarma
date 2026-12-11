package app.alarma.sync.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.Calendar;
import java.util.Collections;
import java.util.List;

import org.junit.Test;

public class ProviderValidatorTest {
    private static final ZoneId ZONE = ZoneId.of("Europe/Berlin");
    /** Wednesday 2026-12-09 12:00 local. */
    private static final long NOW = millis(2026, 12, 9, 12, 0);

    private static long millis(final int y, final int mo, final int d, final int h, final int mi) {
        return LocalDateTime.of(y, mo, d, h, mi).atZone(ZONE).toInstant().toEpochMilli();
    }

    private static PhoneAlarm alarm(final String key, final int h, final int m, final int days, final boolean on,
                                    final long next) {
        return new PhoneAlarm(key, PhoneAlarm.SOURCE_SAMSUNG_PROVIDER, h, m, days, on, "", next);
    }

    @Test
    public void consistentDataPasses() {
        final long thursday7 = millis(2026, 12, 10, 7, 0);
        final List<PhoneAlarm> alarms = Arrays.asList(
                alarm("samsung:1", 7, 0, Days.WEEKDAYS, true, thursday7),
                alarm("samsung:2", 9, 30, Days.ALL, false, 0));
        assertEquals(Collections.emptyList(), ProviderValidator.validate(alarms, thursday7, false, NOW, ZONE));
    }

    @Test
    public void wrongTimeOfDayFails() {
        final long ring = millis(2026, 12, 10, 8, 0);
        final List<String> problems = ProviderValidator.validate(
                Collections.singletonList(alarm("samsung:1", 7, 0, Days.WEEKDAYS, true, ring)), ring, false, NOW, ZONE);
        assertEquals(1, problems.size());
        assertTrue(problems.get(0).contains("does not match its time"));
    }

    @Test
    public void wrongDayFails() {
        // decoded as Saturday only, but rings on Thursday: the day bits were misread
        final long ring = millis(2026, 12, 10, 7, 0);
        final List<String> problems = ProviderValidator.validate(Collections.singletonList(
                alarm("samsung:1", 7, 0, PhoneAlarm.dayBit(Calendar.SATURDAY), true, ring)), ring, false, NOW, ZONE);
        assertEquals(1, problems.size());
        assertTrue(problems.get(0).contains("decoded days"));
    }

    @Test
    public void snoozeWithinToleranceIsAccepted() {
        final long snoozed = millis(2026, 12, 10, 7, 10);
        assertTrue(ProviderValidator.validate(Collections.singletonList(
                alarm("samsung:1", 7, 0, Days.WEEKDAYS, true, snoozed)), snoozed, false, NOW, ZONE).isEmpty());
    }

    @Test
    public void midnightWrapIsAccepted() {
        final long ring = millis(2026, 12, 10, 0, 5);
        assertTrue(ProviderValidator.validate(Collections.singletonList(
                alarm("samsung:1", 23, 55, Days.ALL, true, ring)), ring, false, NOW, ZONE).isEmpty());
    }

    @Test
    public void systemNextMissingFromDecodedFails() {
        final List<PhoneAlarm> alarms = Collections.singletonList(
                alarm("samsung:1", 7, 0, Days.WEEKDAYS, true, millis(2026, 12, 10, 7, 0)));
        final List<String> problems = ProviderValidator.validate(alarms, millis(2026, 12, 9, 18, 0), false, NOW, ZONE);
        assertEquals(1, problems.size());
        assertTrue(problems.get(0).contains("not among the decoded alarms"));
    }

    @Test
    public void enabledAlarmsButNoSystemNextFails() {
        final List<PhoneAlarm> alarms = Collections.singletonList(
                alarm("samsung:1", 7, 0, Days.WEEKDAYS, true, millis(2026, 12, 10, 7, 0)));
        assertEquals(1, ProviderValidator.validate(alarms, 0, false, NOW, ZONE).size());
    }

    @Test
    public void otherAppsNextAlarmSkipsCrossCheck() {
        final List<PhoneAlarm> alarms = Collections.singletonList(
                alarm("samsung:1", 7, 0, Days.WEEKDAYS, true, millis(2026, 12, 10, 7, 0)));
        assertTrue(ProviderValidator.validate(alarms, 0, true, NOW, ZONE).isEmpty());
    }

    @Test
    public void noEnabledAlarmsAndNoSystemNextPasses() {
        assertTrue(ProviderValidator.validate(Collections.singletonList(
                alarm("samsung:1", 7, 0, Days.WEEKDAYS, false, 0)), 0, false, NOW, ZONE).isEmpty());
    }

    // ---- snooze ----

    /** Thursday 2026-12-10 07:12: the 07:00 weekday alarm rang and was snoozed. */
    private static final long SNOOZING = millis(2026, 12, 10, 7, 12);

    @Test
    public void ringUpToThreeHoursLateIsAcceptedAsASnoozeOnceTheAlarmHasRung() {
        final long snoozed = millis(2026, 12, 10, 7, 40);
        assertTrue(ProviderValidator.validate(Collections.singletonList(
                alarm("samsung:1", 7, 0, Days.WEEKDAYS, true, snoozed)), snoozed, false, SNOOZING, ZONE).isEmpty());
    }

    @Test
    public void lateRingIsNotASnoozeBeforeTheAlarmHasRung() {
        // same data at 06:00: 07:40 cannot be a snooze of 07:00, so the time was misread
        final long ring = millis(2026, 12, 10, 7, 40);
        assertEquals(1, ProviderValidator.validate(Collections.singletonList(
                alarm("samsung:1", 7, 0, Days.WEEKDAYS, true, ring)), ring, false, millis(2026, 12, 10, 6, 0), ZONE).size());
    }

    @Test
    public void snoozedSystemNextIsExplainedByTheAlarmThatRang() {
        // the provider already shows Friday's ring; Android reports the snooze at 07:20
        final List<PhoneAlarm> alarms = Collections.singletonList(
                alarm("samsung:1", 7, 0, Days.WEEKDAYS, true, millis(2026, 12, 11, 7, 0)));
        assertTrue(ProviderValidator.validate(alarms, millis(2026, 12, 10, 7, 20), false, SNOOZING, ZONE).isEmpty());
    }

    @Test
    public void snoozedOneTimeAlarmShownAsOffIsAccepted() {
        final List<PhoneAlarm> alarms = Collections.singletonList(alarm("samsung:1", 7, 0, 0, false, 0));
        assertTrue(ProviderValidator.validate(alarms, millis(2026, 12, 10, 7, 20), false, SNOOZING, ZONE).isEmpty());
    }

    @Test
    public void snoozeOnADayTheAlarmDoesNotRingFails() {
        final List<PhoneAlarm> alarms = Collections.singletonList(
                alarm("samsung:1", 7, 0, PhoneAlarm.dayBit(Calendar.SATURDAY), true, millis(2026, 12, 12, 7, 0)));
        assertEquals(1, ProviderValidator.validate(alarms, millis(2026, 12, 10, 7, 20), false, SNOOZING, ZONE).size());
    }

    @Test
    public void systemNextTooLongAfterTheAlarmFails() {
        final List<PhoneAlarm> alarms = Collections.singletonList(
                alarm("samsung:1", 7, 0, Days.WEEKDAYS, true, millis(2026, 12, 11, 7, 0)));
        final long now = millis(2026, 12, 10, 10, 30);
        assertEquals(1, ProviderValidator.validate(alarms, millis(2026, 12, 10, 10, 31), false, now, ZONE).size());
    }
}
