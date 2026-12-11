package app.alarma.sync.core;

import java.util.List;

/** Serializes the desired band state for Gadgetbridge's SYNC_ALARMS intent. No Android dependencies. */
public final class Json {
    private Json() {
    }

    /** {@code [{"hour":7,"minute":0,"days":[2,3,4,5,6],"enabled":true,"title":"Work"}, ...]} */
    public static String alarms(final List<DesiredState.BandAlarm> alarms) {
        final StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < alarms.size(); i++) {
            final DesiredState.BandAlarm alarm = alarms.get(i);
            if (i > 0) {
                sb.append(',');
            }
            sb.append("{\"hour\":").append(alarm.hour)
                    .append(",\"minute\":").append(alarm.minute)
                    .append(",\"days\":[");
            final List<Integer> days = Days.toCalendarDays(alarm.days);
            for (int d = 0; d < days.size(); d++) {
                if (d > 0) {
                    sb.append(',');
                }
                sb.append(days.get(d));
            }
            sb.append("],\"enabled\":").append(alarm.enabled)
                    .append(",\"title\":");
            string(sb, alarm.title);
            sb.append('}');
        }
        return sb.append(']').toString();
    }

    public static void string(final StringBuilder sb, final String value) {
        sb.append('"');
        for (int i = 0; i < value.length(); i++) {
            final char c = value.charAt(i);
            switch (c) {
                case '"':
                    sb.append("\\\"");
                    break;
                case '\\':
                    sb.append("\\\\");
                    break;
                case '\n':
                    sb.append("\\n");
                    break;
                case '\r':
                    sb.append("\\r");
                    break;
                case '\t':
                    sb.append("\\t");
                    break;
                default:
                    if (c < 0x20) {
                        sb.append(String.format(java.util.Locale.ROOT, "\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
            }
        }
        sb.append('"');
    }
}
