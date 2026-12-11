package app.alarma.sync.core;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * Cross-checks alarms decoded from Samsung Clock's provider against ground truth before they are
 * trusted, because the provider schema was only confirmed for an older Samsung Clock version.
 *
 * <p>Checks:
 * <ol>
 *     <li>Every enabled alarm with a future next-ring time rings at its own time of day.</li>
 *     <li>Every enabled weekly alarm's next-ring time falls on one of its decoded days.</li>
 *     <li>If Android reports a next alarm clock created by Samsung Clock, one decoded enabled
 *     alarm rings then; and if decoded alarms are enabled, Android must report one.</li>
 * </ol>
 *
 * <p>Snoozing moves the next ring after the alarm's own time. A ring up to {@link #SNOOZE_LIMIT}
 * late is accepted only as a snooze: the occurrence it is late for must already have passed
 * (the alarm has rung), which a misread time or day would rarely satisfy. Otherwise a ring may
 * be off by {@link #TOLERANCE} at most. A snoozed alarm's day is checked on that occurrence.
 */
public final class ProviderValidator {
    static final long TOLERANCE = Duration.ofMinutes(15).toMillis();
    /** Longest delay accepted as a snooze (Samsung Clock: up to 30 minutes, several times). */
    static final long SNOOZE_LIMIT = Duration.ofHours(3).toMillis();

    private ProviderValidator() {
    }

    /**
     * @param systemNextMillis trigger time of {@code AlarmManager.getNextAlarmClock()} if it was
     *                         created by Samsung Clock, else 0
     * @param systemNextIsOther whether Android reports a next alarm clock from another app
     *                          (then check 3 cannot be applied)
     * @return problems found; empty when the alarms look consistent
     */
    public static List<String> validate(final List<PhoneAlarm> alarms, final long systemNextMillis,
                                        final boolean systemNextIsOther, final long nowMillis, final ZoneId zone) {
        final List<String> problems = new ArrayList<>();
        long earliest = Long.MAX_VALUE;

        for (final PhoneAlarm alarm : alarms) {
            if (!alarm.enabled || alarm.nextTriggerMillis <= nowMillis) {
                continue;
            }
            earliest = Math.min(earliest, alarm.nextTriggerMillis);
            final ZonedDateTime ring = Instant.ofEpochMilli(alarm.nextTriggerMillis).atZone(zone);
            final ZonedDateTime scheduled = scheduledOccurrence(alarm, alarm.nextTriggerMillis, nowMillis, zone);
            if (scheduled == null) {
                problems.add(alarm.key + ": next ring " + ring.toLocalTime() + " does not match its time "
                        + Days.format(alarm.hour, alarm.minute, alarm.days));
                continue;
            }
            if (alarm.isRepeating() && !Days.contains(alarm.days, scheduled.getDayOfWeek())) {
                problems.add(alarm.key + ": next ring on " + scheduled.getDayOfWeek()
                        + " is not one of its decoded days " + Days.format(alarm.hour, alarm.minute, alarm.days));
            }
        }

        if (!systemNextIsOther) {
            if (systemNextMillis > 0) {
                boolean found = false;
                for (final PhoneAlarm alarm : alarms) {
                    if (alarm.enabled && Math.abs(alarm.nextTriggerMillis - systemNextMillis) <= TOLERANCE) {
                        found = true;
                        break;
                    }
                    // Snoozed, while the provider holds the alarm's regular next ring (or, for a
                    // one-time alarm, may already show it as off).
                    final ZonedDateTime scheduled = scheduledOccurrence(alarm, systemNextMillis, nowMillis, zone);
                    if (scheduled != null && scheduled.toInstant().toEpochMilli() <= nowMillis
                            && (!alarm.isRepeating() || Days.contains(alarm.days, scheduled.getDayOfWeek()))) {
                        found = true;
                        break;
                    }
                }
                if (!found) {
                    problems.add("Android's next Samsung alarm (" + Instant.ofEpochMilli(systemNextMillis).atZone(zone)
                            + ") is not among the decoded alarms");
                }
            } else if (earliest != Long.MAX_VALUE) {
                problems.add("decoded alarms are enabled, but Android reports no next alarm");
            }
        }
        return problems;
    }

    /**
     * The occurrence of the alarm's time of day that a ring at {@code ringMillis} belongs to: the
     * nearest one within {@link #TOLERANCE}, or else the latest one up to {@link #SNOOZE_LIMIT}
     * earlier that has already passed (a snooze). Null if the ring fits neither.
     */
    static ZonedDateTime scheduledOccurrence(final PhoneAlarm alarm, final long ringMillis, final long nowMillis,
                                             final ZoneId zone) {
        final ZonedDateTime ring = Instant.ofEpochMilli(ringMillis).atZone(zone);
        ZonedDateTime snoozedFrom = null;
        for (int dayOffset = -1; dayOffset <= 1; dayOffset++) {
            final ZonedDateTime candidate = ring.toLocalDate().plusDays(dayOffset)
                    .atTime(alarm.hour, alarm.minute).atZone(zone);
            final long late = ringMillis - candidate.toInstant().toEpochMilli();
            if (Math.abs(late) <= TOLERANCE) {
                return candidate;
            }
            if (late > 0 && late <= SNOOZE_LIMIT && candidate.toInstant().toEpochMilli() <= nowMillis) {
                snoozedFrom = candidate;
            }
        }
        return snoozedFrom;
    }
}
