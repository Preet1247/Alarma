package app.alarma.sync.core;

/**
 * Decoder for the {@code repeattype} column of Samsung Clock's alarm table.
 *
 * <p>Derived from Samsung Clock 12.1.15.12 ({@code AlarmItemUtil.getNextOrPrevAlertDayOffset},
 * smali {@code com/sec/android/app/clockpackage/m/s/g.smali}): a day {@code d}
 * ({@link java.util.Calendar#DAY_OF_WEEK}, SUNDAY = 1) is active when
 * {@code ((repeattype >> 4) & (0x10000000 >> (4 * d))) > 0}, i.e. one nibble per day from Sunday
 * (bit 28) to Saturday (bit 4). The lowest nibble is the type: 5 = weekly, 1 = once.
 *
 * <p>Newer Samsung Clock versions are not verified; {@link ProviderValidator} cross-checks the
 * decoded alarms against Android's next-alarm information before they are trusted.
 */
public final class SamsungRepeat {
    public static final int TYPE_ONCE = 1;
    public static final int TYPE_WEEKLY = 5;

    private SamsungRepeat() {
    }

    public static int type(final int repeattype) {
        return repeattype & 0xf;
    }

    public static boolean isKnownType(final int repeattype) {
        final int type = type(repeattype);
        return type == TYPE_ONCE || type == TYPE_WEEKLY;
    }

    public static boolean isWeekly(final int repeattype) {
        return type(repeattype) == TYPE_WEEKLY;
    }

    /** Bit of {@link java.util.Calendar} day {@code d} in {@code repeattype}. */
    static int samsungDayBit(final int calendarDay) {
        return (0x10000000 >>> (4 * calendarDay)) << 4;
    }

    /** Days encoded in {@code repeattype}, as a {@link PhoneAlarm#days} mask. */
    public static int days(final int repeattype) {
        int mask = 0;
        for (int day = 1; day <= 7; day++) {
            if ((repeattype & samsungDayBit(day)) != 0) {
                mask |= PhoneAlarm.dayBit(day);
            }
        }
        return mask;
    }

    /** Inverse of {@link #days}, for tests and diagnostics. */
    public static int encode(final int daysMask, final int type) {
        int value = type & 0xf;
        for (int day = 1; day <= 7; day++) {
            if ((daysMask & PhoneAlarm.dayBit(day)) != 0) {
                value |= samsungDayBit(day);
            }
        }
        return value;
    }
}
