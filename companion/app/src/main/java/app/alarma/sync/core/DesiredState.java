package app.alarma.sync.core;

import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * Turns phone alarms into the ordered list of alarms the band should hold.
 *
 * <p>Band alarms only know a time of day plus weekly repeat days, so one-time phone alarms are
 * mapped by how far away they are:
 * <ul>
 *     <li>up to 7 days: a weekly band alarm on that weekday only, which rings at the right moment
 *     and is removed once the phone alarm has rung and the phone state changes. A one-time band
 *     alarm is never used for an enabled alarm: the band switches it off after ringing, the list
 *     would then differ from the band, and the alarm would be switched on again for the next day;</li>
 *     <li>further away: held back, with {@link Result#reevaluateAtMillis} telling when to look again.</li>
 * </ul>
 *
 * <p>The list is ordered by priority, because the band has a limited number of slots and
 * Gadgetbridge keeps the first ones: enabled alarms by next ring time, then disabled ones. At
 * most {@link #MAX_ALARMS} are sent, the limit Gadgetbridge accepts.
 */
public final class DesiredState {
    /** Most alarms Gadgetbridge accepts in one list. */
    public static final int MAX_ALARMS = 64;
    static final long SEVEN_DAYS = Duration.ofDays(7).toMillis();
    static final long RELEASE_BEFORE = Duration.ofDays(6).toMillis();

    private DesiredState() {
    }

    /** One alarm for the band, linked to the phone alarm it mirrors. */
    public static final class BandAlarm {
        public final String phoneKey;
        public final int hour;
        public final int minute;
        public final int days;
        public final boolean enabled;
        public final String title;
        /** How a one-time alarm was mapped, for display: "weekday", "once" (disabled only), or "" for repeating alarms. */
        public final String mapping;
        final long sortKey;

        BandAlarm(final String phoneKey, final int hour, final int minute, final int days, final boolean enabled,
                  final String title, final String mapping, final long sortKey) {
            this.phoneKey = phoneKey;
            this.hour = hour;
            this.minute = minute;
            this.days = days;
            this.enabled = enabled;
            this.title = title;
            this.mapping = mapping;
            this.sortKey = sortKey;
        }
    }

    public static final class Result {
        public final List<BandAlarm> alarms;
        /** Phone alarms deliberately not sent, with the reason (key, reason). */
        public final List<String[]> skipped;
        /** When the state should be rebuilt because a held-back alarm comes within range; 0 if never. */
        public final long reevaluateAtMillis;

        Result(final List<BandAlarm> alarms, final List<String[]> skipped, final long reevaluateAtMillis) {
            this.alarms = alarms;
            this.skipped = skipped;
            this.reevaluateAtMillis = reevaluateAtMillis;
        }
    }

    public static Result build(final List<PhoneAlarm> phoneAlarms, final long nowMillis, final ZoneId zone,
                               final boolean includeDisabled) {
        final List<BandAlarm> enabled = new ArrayList<>();
        final List<BandAlarm> disabled = new ArrayList<>();
        final List<String[]> skipped = new ArrayList<>();
        long reevaluateAt = 0;

        for (final PhoneAlarm alarm : phoneAlarms) {
            final String title = truncate(alarm.label);
            if (!alarm.enabled) {
                if (includeDisabled) {
                    disabled.add(new BandAlarm(alarm.key, alarm.hour, alarm.minute, alarm.days, false, title,
                            alarm.isRepeating() ? "" : "once", alarm.hour * 60L + alarm.minute));
                } else {
                    skipped.add(new String[]{alarm.key, "disabled"});
                }
                continue;
            }

            if (alarm.isRepeating()) {
                final long next = nextWeekly(alarm.hour, alarm.minute, alarm.days, nowMillis, zone);
                enabled.add(new BandAlarm(alarm.key, alarm.hour, alarm.minute, alarm.days, true, title, "", next));
                continue;
            }

            final long trigger = alarm.nextTriggerMillis > 0
                    ? alarm.nextTriggerMillis
                    : nextWeekly(alarm.hour, alarm.minute, Days.ALL, nowMillis, zone);
            final long delta = trigger - nowMillis;
            if (delta <= 0) {
                skipped.add(new String[]{alarm.key, "already rang"});
            } else if (delta < SEVEN_DAYS) {
                final DayOfWeek day = Instant.ofEpochMilli(trigger).atZone(zone).getDayOfWeek();
                enabled.add(new BandAlarm(alarm.key, alarm.hour, alarm.minute,
                        PhoneAlarm.dayBit(Days.calendarDay(day)), true, title, "weekday", trigger));
            } else {
                skipped.add(new String[]{alarm.key, "more than 7 days away"});
                final long release = trigger - RELEASE_BEFORE;
                reevaluateAt = reevaluateAt == 0 ? release : Math.min(reevaluateAt, release);
            }
        }

        final Comparator<BandAlarm> bySortKey = Comparator.comparingLong(a -> a.sortKey);
        Collections.sort(enabled, bySortKey);
        Collections.sort(disabled, bySortKey);
        final List<BandAlarm> all = new ArrayList<>(enabled);
        all.addAll(disabled);
        while (all.size() > MAX_ALARMS) {
            skipped.add(new String[]{all.remove(all.size() - 1).phoneKey, "more than " + MAX_ALARMS + " alarms"});
        }
        return new Result(all, skipped, reevaluateAt);
    }

    /** Next occurrence of hour:minute on one of the days in the mask, strictly after now. */
    public static long nextWeekly(final int hour, final int minute, final int daysMask, final long nowMillis, final ZoneId zone) {
        final ZonedDateTime now = Instant.ofEpochMilli(nowMillis).atZone(zone);
        for (int offset = 0; offset <= 7; offset++) {
            final ZonedDateTime candidate = now.toLocalDate().plusDays(offset).atTime(hour, minute).atZone(zone);
            if (candidate.toInstant().toEpochMilli() > nowMillis && Days.contains(daysMask, candidate.getDayOfWeek())) {
                return candidate.toInstant().toEpochMilli();
            }
        }
        return Long.MAX_VALUE; // empty mask
    }

    static String truncate(final String label) {
        if (label == null) {
            return "";
        }
        final String trimmed = label.trim();
        return trimmed.length() > 64 ? trimmed.substring(0, 64) : trimmed;
    }
}
