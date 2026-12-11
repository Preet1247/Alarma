package app.alarma.sync.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.Calendar;
import java.util.Collections;

import org.junit.Test;

public class JsonAndNextAlarmTest {
    private static final ZoneId ZONE = ZoneId.of("Asia/Kolkata");

    @Test
    public void serializesGadgetbridgeFormat() {
        final DesiredState.BandAlarm weekdays = new DesiredState.BandAlarm("a", 7, 5, Days.WEEKDAYS, true, "Work", "", 0);
        final DesiredState.BandAlarm off = new DesiredState.BandAlarm("b", 22, 0, 0, false, "", "once", 0);
        assertEquals("[{\"hour\":7,\"minute\":5,\"days\":[2,3,4,5,6],\"enabled\":true,\"title\":\"Work\"},"
                        + "{\"hour\":22,\"minute\":0,\"days\":[],\"enabled\":false,\"title\":\"\"}]",
                Json.alarms(Arrays.asList(weekdays, off)));
        assertEquals("[]", Json.alarms(Collections.emptyList()));
    }

    @Test
    public void sundayIsLastAndUsesCalendarValue() {
        final int weekend = PhoneAlarm.dayBit(Calendar.SATURDAY) | PhoneAlarm.dayBit(Calendar.SUNDAY);
        final String json = Json.alarms(Collections.singletonList(
                new DesiredState.BandAlarm("w", 9, 0, weekend, true, "", "", 0)));
        assertTrue(json, json.contains("\"days\":[7,1]"));
    }

    @Test
    public void escapesStrings() {
        final StringBuilder sb = new StringBuilder();
        Json.string(sb, "a\"b\\c\nd\u0001é");
        assertEquals("\"a\\\"b\\\\c\\nd\\u0001é\"", sb.toString());
    }

    @Test
    public void nextAlarmBecomesOneTimeAlarmAtThatTime() {
        final long trigger = LocalDateTime.of(2026, 12, 10, 6, 45).atZone(ZONE).toInstant().toEpochMilli();
        final PhoneAlarm alarm = NextAlarm.fromTrigger(trigger, ZONE);
        assertEquals(NextAlarm.KEY, alarm.key);
        assertEquals(6, alarm.hour);
        assertEquals(45, alarm.minute);
        assertEquals(0, alarm.days);
        assertTrue(alarm.enabled);
        assertEquals(trigger, alarm.nextTriggerMillis);
    }

    @Test
    public void daysFormat() {
        assertEquals("07:00 Mon-Fri", Days.format(7, 0, Days.WEEKDAYS));
        assertEquals("07:00 daily", Days.format(7, 0, Days.ALL));
        assertEquals("07:00 once", Days.format(7, 0, 0));
        assertEquals("07:00 Sat,Sun", Days.format(7, 0,
                PhoneAlarm.dayBit(Calendar.SATURDAY) | PhoneAlarm.dayBit(Calendar.SUNDAY)));
    }

    @Test
    public void phoneAlarmDefinitionIgnoresTrigger() {
        final PhoneAlarm a = new PhoneAlarm("k", PhoneAlarm.SOURCE_SAMSUNG_PROVIDER, 7, 0, 3, true, null, 1);
        final PhoneAlarm b = new PhoneAlarm("k", PhoneAlarm.SOURCE_SAMSUNG_PROVIDER, 7, 0, 3, true, "", 2);
        assertTrue(a.sameDefinition(b));
    }

    @Test(expected = IllegalArgumentException.class)
    public void rejectsInvalidTime() {
        new PhoneAlarm("k", PhoneAlarm.SOURCE_SAMSUNG_PROVIDER, 24, 0, 0, true, "", 0);
    }
}
