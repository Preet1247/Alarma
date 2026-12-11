package app.alarma.sync.core;

import java.util.Objects;

/**
 * One alarm as read from the phone. Pure data, no Android dependencies.
 *
 * <p>{@link #days} is a bitmask with bit {@code (d - 1)} set for each {@link java.util.Calendar}
 * day {@code d} ({@code SUNDAY = 1} .. {@code SATURDAY = 7}) on which the alarm repeats weekly;
 * {@code 0} means a one-time alarm, which rings at {@link #nextTriggerMillis}.
 */
public final class PhoneAlarm {
    public static final String SOURCE_SAMSUNG_PROVIDER = "samsung_provider";
    public static final String SOURCE_NEXT_ALARM = "next_alarm";

    /** Stable phone-side identifier, e.g. {@code samsung:12}, or {@code next} in next-alarm mode. */
    public final String key;
    public final String source;
    public final int hour;
    public final int minute;
    public final int days;
    public final boolean enabled;
    public final String label;
    /** Next ring time in epoch milliseconds, or 0 if unknown (e.g. disabled). */
    public final long nextTriggerMillis;

    public PhoneAlarm(final String key, final String source, final int hour, final int minute, final int days,
                      final boolean enabled, final String label, final long nextTriggerMillis) {
        if (hour < 0 || hour > 23 || minute < 0 || minute > 59) {
            throw new IllegalArgumentException("invalid time " + hour + ":" + minute);
        }
        this.key = Objects.requireNonNull(key);
        this.source = Objects.requireNonNull(source);
        this.hour = hour;
        this.minute = minute;
        this.days = days & 0x7f;
        this.enabled = enabled;
        this.label = label == null ? "" : label;
        this.nextTriggerMillis = nextTriggerMillis;
    }

    public boolean isRepeating() {
        return days != 0;
    }

    public static int dayBit(final int calendarDay) {
        return 1 << (calendarDay - 1);
    }

    /** Whether the user-visible definition matches (ignores the computed next trigger). */
    public boolean sameDefinition(final PhoneAlarm other) {
        return other != null
                && hour == other.hour
                && minute == other.minute
                && days == other.days
                && enabled == other.enabled
                && label.equals(other.label);
    }

    @Override
    public String toString() {
        return key + "{" + Days.format(hour, minute, days) + (enabled ? "" : ", off") + "}";
    }
}
