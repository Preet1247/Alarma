package app.alarma.sync.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Calendar;

import org.junit.Test;

public class SamsungRepeatTest {
    @Test
    public void dayBits_followSamsungClockFormula() {
        // ((repeattype >> 4) & (0x10000000 >> 4d)) > 0, Sunday = 1 .. Saturday = 7
        assertEquals(0x10000000, SamsungRepeat.samsungDayBit(Calendar.SUNDAY));
        assertEquals(0x01000000, SamsungRepeat.samsungDayBit(Calendar.MONDAY));
        assertEquals(0x00100000, SamsungRepeat.samsungDayBit(Calendar.TUESDAY));
        assertEquals(0x00010000, SamsungRepeat.samsungDayBit(Calendar.WEDNESDAY));
        assertEquals(0x00001000, SamsungRepeat.samsungDayBit(Calendar.THURSDAY));
        assertEquals(0x00000100, SamsungRepeat.samsungDayBit(Calendar.FRIDAY));
        assertEquals(0x00000010, SamsungRepeat.samsungDayBit(Calendar.SATURDAY));
        for (int d = 1; d <= 7; d++) {
            final int value = SamsungRepeat.samsungDayBit(d) | SamsungRepeat.TYPE_WEEKLY;
            assertTrue(((value >> 4) & (0x10000000 >> (4 * d))) > 0);
        }
    }

    @Test
    public void decodesWeekdays() {
        final int monToFri = 0x01111105;
        assertTrue(SamsungRepeat.isKnownType(monToFri));
        assertTrue(SamsungRepeat.isWeekly(monToFri));
        assertEquals(Days.WEEKDAYS, SamsungRepeat.days(monToFri));
    }

    @Test
    public void decodesEveryDayAndOnce() {
        assertEquals(Days.ALL, SamsungRepeat.days(0x11111115));
        assertEquals(SamsungRepeat.TYPE_ONCE, SamsungRepeat.type(0x00000001));
        assertFalse(SamsungRepeat.isWeekly(0x00000001));
        assertEquals(0, SamsungRepeat.days(0x00000001));
    }

    @Test
    public void rejectsUnknownTypes() {
        assertFalse(SamsungRepeat.isKnownType(0x01111100));
        assertFalse(SamsungRepeat.isKnownType(0x01111103));
    }

    @Test
    public void encodeIsInverseOfDays() {
        for (int mask = 0; mask <= Days.ALL; mask++) {
            final int encoded = SamsungRepeat.encode(mask, SamsungRepeat.TYPE_WEEKLY);
            assertEquals(mask, SamsungRepeat.days(encoded));
            assertEquals(SamsungRepeat.TYPE_WEEKLY, SamsungRepeat.type(encoded));
        }
    }
}
