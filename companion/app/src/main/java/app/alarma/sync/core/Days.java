package app.alarma.sync.core;

import java.time.DayOfWeek;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;

/** Helpers for the {@link PhoneAlarm#days} bitmask (bit {@code d-1} for {@link Calendar} day {@code d}). */
public final class Days {
    public static final int ALL = 0x7f;
    public static final int WEEKDAYS = PhoneAlarm.dayBit(Calendar.MONDAY) | PhoneAlarm.dayBit(Calendar.TUESDAY)
            | PhoneAlarm.dayBit(Calendar.WEDNESDAY) | PhoneAlarm.dayBit(Calendar.THURSDAY) | PhoneAlarm.dayBit(Calendar.FRIDAY);

    private static final String[] NAMES = {"Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat"};

    private Days() {
    }

    /** {@link Calendar} day (SUNDAY = 1) for a {@link DayOfWeek} (MONDAY = 1). */
    public static int calendarDay(final DayOfWeek dayOfWeek) {
        return dayOfWeek.getValue() % 7 + 1;
    }

    /** Calendar days in the mask, Monday first (the order the Gadgetbridge API does not care about). */
    public static List<Integer> toCalendarDays(final int mask) {
        final List<Integer> days = new ArrayList<>();
        for (final int day : new int[]{Calendar.MONDAY, Calendar.TUESDAY, Calendar.WEDNESDAY, Calendar.THURSDAY,
                Calendar.FRIDAY, Calendar.SATURDAY, Calendar.SUNDAY}) {
            if ((mask & PhoneAlarm.dayBit(day)) != 0) {
                days.add(day);
            }
        }
        return days;
    }

    public static boolean contains(final int mask, final DayOfWeek dayOfWeek) {
        return (mask & PhoneAlarm.dayBit(calendarDay(dayOfWeek))) != 0;
    }

    public static String format(final int hour, final int minute, final int mask) {
        final StringBuilder sb = new StringBuilder(String.format(Locale.ROOT, "%02d:%02d", hour, minute));
        if (mask == 0) {
            return sb.append(" once").toString();
        }
        if (mask == ALL) {
            return sb.append(" daily").toString();
        }
        if (mask == WEEKDAYS) {
            return sb.append(" Mon-Fri").toString();
        }
        String sep = " ";
        for (final int day : toCalendarDays(mask)) {
            sb.append(sep).append(NAMES[day - 1]);
            sep = ",";
        }
        return sb.toString();
    }
}
