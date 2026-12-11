package app.alarma.sync.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.time.DayOfWeek;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.Calendar;
import java.util.Collections;
import java.util.List;

import org.junit.Test;

public class DesiredStateTest {
    private static final ZoneId ZONE = ZoneId.of("Europe/London");
    /** Wednesday 2026-12-09 12:00 local. */
    private static final long NOW = millis(2026, 12, 9, 12, 0);

    private static long millis(final int y, final int mo, final int d, final int h, final int mi) {
        return LocalDateTime.of(y, mo, d, h, mi).atZone(ZONE).toInstant().toEpochMilli();
    }

    private static PhoneAlarm weekly(final String key, final int h, final int m, final int days, final boolean on) {
        return new PhoneAlarm(key, PhoneAlarm.SOURCE_SAMSUNG_PROVIDER, h, m, days, on, key, 0);
    }

    private static PhoneAlarm once(final String key, final long trigger) {
        final LocalDateTime t = LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(trigger), ZONE);
        return new PhoneAlarm(key, PhoneAlarm.SOURCE_SAMSUNG_PROVIDER, t.getHour(), t.getMinute(), 0, true, key, trigger);
    }

    @Test
    public void repeatingAlarmsKeepTheirDays() {
        final DesiredState.Result r = DesiredState.build(
                Collections.singletonList(weekly("a", 7, 0, Days.WEEKDAYS, true)), NOW, ZONE, true);
        assertEquals(1, r.alarms.size());
        assertEquals(Days.WEEKDAYS, r.alarms.get(0).days);
        assertTrue(r.alarms.get(0).enabled);
        assertEquals("", r.alarms.get(0).mapping);
        assertEquals(0, r.reevaluateAtMillis);
    }

    @Test
    public void oneTimeWithin24HoursIsNeverAnEnabledOnceAlarm() {
        // the band switches "once" alarms off after ringing, which would differ from the list and
        // make Gadgetbridge switch it on again for the next day
        final DesiredState.Result r = DesiredState.build(
                Collections.singletonList(once("o", millis(2026, 12, 10, 6, 30))), NOW, ZONE, true);
        assertEquals(1, r.alarms.size());
        assertEquals(PhoneAlarm.dayBit(Calendar.THURSDAY), r.alarms.get(0).days);
        assertEquals("weekday", r.alarms.get(0).mapping);
        assertEquals(6, r.alarms.get(0).hour);
        assertEquals(30, r.alarms.get(0).minute);
    }

    @Test
    public void oneTimeLaterTodayIsTodaysWeekday() {
        final DesiredState.Result r = DesiredState.build(
                Collections.singletonList(once("o", millis(2026, 12, 9, 18, 0))), NOW, ZONE, true);
        assertEquals(PhoneAlarm.dayBit(Calendar.WEDNESDAY), r.alarms.get(0).days);
        assertEquals(millis(2026, 12, 9, 18, 0), DesiredState.nextWeekly(18, 0, r.alarms.get(0).days, NOW, ZONE));
    }

    @Test
    public void disabledOneTimeAlarmStaysOnce() {
        final PhoneAlarm off = new PhoneAlarm("off", PhoneAlarm.SOURCE_SAMSUNG_PROVIDER, 6, 30, 0, false, "", 0);
        final DesiredState.Result r = DesiredState.build(Collections.singletonList(off), NOW, ZONE, true);
        assertEquals(0, r.alarms.get(0).days);
        assertFalse(r.alarms.get(0).enabled);
        assertEquals("once", r.alarms.get(0).mapping);
    }

    @Test
    public void atMostSixtyFourAlarmsAreSentEarliestFirst() {
        final List<PhoneAlarm> alarms = new java.util.ArrayList<>();
        for (int i = 0; i < 70; i++) {
            alarms.add(weekly("a" + i, i / 60, i % 60, Days.ALL, true));
        }
        final DesiredState.Result r = DesiredState.build(alarms, NOW, ZONE, true);
        assertEquals(DesiredState.MAX_ALARMS, r.alarms.size());
        assertEquals("a63", r.alarms.get(63).phoneKey);
        assertEquals(6, r.skipped.size());
        assertEquals("more than 64 alarms", r.skipped.get(0)[1]);
    }

    @Test
    public void oneTimeWithinAWeekBecomesThatWeekday() {
        // Saturday 2026-12-12 08:00
        final DesiredState.Result r = DesiredState.build(
                Collections.singletonList(once("o", millis(2026, 12, 12, 8, 0))), NOW, ZONE, true);
        assertEquals(1, r.alarms.size());
        assertEquals(PhoneAlarm.dayBit(Calendar.SATURDAY), r.alarms.get(0).days);
        assertEquals("weekday", r.alarms.get(0).mapping);
    }

    @Test
    public void oneTimeFurtherAwayIsHeldBackAndReevaluated() {
        final long trigger = millis(2026, 12, 20, 9, 0);
        final DesiredState.Result r = DesiredState.build(Collections.singletonList(once("o", trigger)), NOW, ZONE, true);
        assertTrue(r.alarms.isEmpty());
        assertEquals(1, r.skipped.size());
        assertEquals("o", r.skipped.get(0)[0]);
        assertEquals(trigger - DesiredState.RELEASE_BEFORE, r.reevaluateAtMillis);
    }

    @Test
    public void pastOneTimeIsSkipped() {
        final DesiredState.Result r = DesiredState.build(
                Collections.singletonList(once("o", NOW - 60_000)), NOW, ZONE, true);
        assertTrue(r.alarms.isEmpty());
        assertEquals("already rang", r.skipped.get(0)[1]);
    }

    @Test
    public void disabledAlarmsFollowSetting() {
        final List<PhoneAlarm> alarms = Collections.singletonList(weekly("d", 9, 15, Days.ALL, false));
        final DesiredState.Result kept = DesiredState.build(alarms, NOW, ZONE, true);
        assertEquals(1, kept.alarms.size());
        assertFalse(kept.alarms.get(0).enabled);
        assertEquals(Days.ALL, kept.alarms.get(0).days);

        final DesiredState.Result dropped = DesiredState.build(alarms, NOW, ZONE, false);
        assertTrue(dropped.alarms.isEmpty());
        assertEquals("disabled", dropped.skipped.get(0)[1]);
    }

    @Test
    public void orderedByNextRingThenDisabled() {
        final List<PhoneAlarm> alarms = Arrays.asList(
                weekly("off", 5, 0, Days.ALL, false),
                weekly("fri", 6, 0, PhoneAlarm.dayBit(Calendar.FRIDAY), true),
                weekly("today", 18, 0, Days.ALL, true),
                once("tomorrow", millis(2026, 12, 10, 7, 0)));
        final DesiredState.Result r = DesiredState.build(alarms, NOW, ZONE, true);
        assertEquals(Arrays.asList("today", "tomorrow", "fri", "off"), keys(r));
    }

    @Test
    public void nextWeeklyIsStrictlyAfterNow() {
        // 12:00 Wednesday, alarm at 12:00 Wednesdays only -> next week
        final int wed = PhoneAlarm.dayBit(Calendar.WEDNESDAY);
        assertEquals(millis(2026, 12, 16, 12, 0), DesiredState.nextWeekly(12, 0, wed, NOW, ZONE));
        assertEquals(millis(2026, 12, 9, 12, 1), DesiredState.nextWeekly(12, 1, wed, NOW, ZONE));
        assertEquals(Long.MAX_VALUE, DesiredState.nextWeekly(12, 1, 0, NOW, ZONE));
    }

    @Test
    public void nextWeeklyAcrossDaylightSavingChange() {
        // Saturday 2027-03-27 23:00 London; clocks go forward on Sunday 28 March at 01:00
        final long now = millis(2027, 3, 27, 23, 0);
        final long next = DesiredState.nextWeekly(7, 0, PhoneAlarm.dayBit(Calendar.SUNDAY), now, ZONE);
        assertEquals(millis(2027, 3, 28, 7, 0), next);
        assertEquals(8 * 3600_000L - 3600_000L, next - now);
    }

    @Test
    public void labelsAreTrimmedAndLimited() {
        final StringBuilder longLabel = new StringBuilder("  ");
        for (int i = 0; i < 100; i++) {
            longLabel.append('x');
        }
        assertEquals(64, DesiredState.truncate(longLabel.toString()).length());
        assertEquals("", DesiredState.truncate(null));
        assertEquals("Gym", DesiredState.truncate(" Gym "));
    }

    @Test
    public void calendarDayMapping() {
        assertEquals(Calendar.MONDAY, Days.calendarDay(DayOfWeek.MONDAY));
        assertEquals(Calendar.SUNDAY, Days.calendarDay(DayOfWeek.SUNDAY));
        assertEquals(Calendar.SATURDAY, Days.calendarDay(DayOfWeek.SATURDAY));
    }

    private static List<String> keys(final DesiredState.Result r) {
        final String[] keys = new String[r.alarms.size()];
        for (int i = 0; i < keys.length; i++) {
            keys[i] = r.alarms.get(i).phoneKey;
        }
        return Arrays.asList(keys);
    }
}
