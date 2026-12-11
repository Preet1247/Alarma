package app.alarma.sync.core;

import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;

/** Maps Android's "next alarm clock" to a {@link PhoneAlarm}. */
public final class NextAlarm {
    public static final String KEY = "next";

    private NextAlarm() {
    }

    /**
     * @param triggerMillis {@code AlarmClockInfo.getTriggerTime()}
     * @return a one-time alarm at that moment; {@link DesiredState} decides how to put it on the band
     */
    public static PhoneAlarm fromTrigger(final long triggerMillis, final ZoneId zone) {
        final ZonedDateTime time = Instant.ofEpochMilli(triggerMillis).atZone(zone);
        return new PhoneAlarm(KEY, PhoneAlarm.SOURCE_NEXT_ALARM, time.getHour(), time.getMinute(), 0, true,
                "Next alarm", triggerMillis);
    }
}
