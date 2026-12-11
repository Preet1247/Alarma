package app.alarma.sync;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.PermissionInfo;
import android.content.pm.ProviderInfo;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

import app.alarma.sync.core.PhoneAlarm;
import app.alarma.sync.core.SamsungRepeat;

/**
 * Access to Samsung Clock's alarms.
 *
 * <p>Facts used here, from Samsung Clock 12.1.15.12 (decompiled): package
 * {@code com.sec.android.app.clockpackage}; alarm provider authority
 * {@code com.samsung.sec.android.clockpackage}, URI {@code content://.../alarm}, read permission
 * {@code com.sec.android.app.clockpackage.permission.READ_ALARM} (protection level "normal" in
 * that version); columns {@code _id, active, alarmtime (HHMM), repeattype, name, alerttime (epoch
 * ms)}. Newer One UI versions may protect the permission more strictly, so everything is probed
 * at runtime and anything unexpected falls back to the next-alarm API.
 */
final class SamsungClock {
    static final String PACKAGE = "com.sec.android.app.clockpackage";
    static final String AUTHORITY = "com.samsung.sec.android.clockpackage";
    static final Uri ALARM_URI = Uri.parse("content://" + AUTHORITY + "/alarm");
    static final String READ_PERMISSION = "com.sec.android.app.clockpackage.permission.READ_ALARM";

    private static final String[] REQUIRED_COLUMNS = {"_id", "active", "alarmtime", "repeattype", "alerttime"};

    private SamsungClock() {
    }

    /** Result of reading the provider. */
    static final class ProviderRead {
        final boolean ok;
        final List<PhoneAlarm> alarms;
        final String report;

        ProviderRead(final boolean ok, final List<PhoneAlarm> alarms, final String report) {
            this.ok = ok;
            this.alarms = alarms;
            this.report = report;
        }
    }

    static String versionName(final Context context) {
        try {
            final PackageInfo info = context.getPackageManager().getPackageInfo(PACKAGE, 0);
            return info.versionName + " (" + (Build.VERSION.SDK_INT >= 28 ? info.getLongVersionCode() : info.versionCode) + ")";
        } catch (final PackageManager.NameNotFoundException e) {
            return null;
        }
    }

    /** Human-readable description of the provider and its protection, for diagnostics. */
    static String probe(final Context context) {
        final StringBuilder sb = new StringBuilder();
        final PackageManager pm = context.getPackageManager();
        final ProviderInfo provider = pm.resolveContentProvider(AUTHORITY, 0);
        if (provider == null) {
            sb.append("provider ").append(AUTHORITY).append(": not found (not installed, or not visible)\n");
        } else {
            sb.append("provider ").append(provider.name).append(" exported=").append(provider.exported)
                    .append(" readPermission=").append(provider.readPermission).append('\n');
            if (provider.readPermission != null) {
                sb.append("  ").append(describePermission(pm, provider.readPermission)).append('\n');
            }
        }
        sb.append("  ").append(describePermission(pm, READ_PERMISSION)).append('\n');
        sb.append("  granted to this app: ")
                .append(context.checkSelfPermission(READ_PERMISSION) == PackageManager.PERMISSION_GRANTED).append('\n');
        return sb.toString();
    }

    private static String describePermission(final PackageManager pm, final String name) {
        try {
            final PermissionInfo info = pm.getPermissionInfo(name, 0);
            final int level = Build.VERSION.SDK_INT >= 28 ? info.getProtection() : info.protectionLevel & PermissionInfo.PROTECTION_MASK_BASE;
            final int flags = Build.VERSION.SDK_INT >= 28 ? info.getProtectionFlags() : info.protectionLevel & ~PermissionInfo.PROTECTION_MASK_BASE;
            return name + ": protection " + protectionName(level)
                    + ((flags & PermissionInfo.PROTECTION_FLAG_PRIVILEGED) != 0 ? "|privileged" : "")
                    + String.format(Locale.ROOT, " (0x%x)", info.protectionLevel);
        } catch (final PackageManager.NameNotFoundException e) {
            return name + ": not defined on this phone";
        }
    }

    private static String protectionName(final int level) {
        switch (level) {
            case PermissionInfo.PROTECTION_NORMAL:
                return "normal";
            case PermissionInfo.PROTECTION_DANGEROUS:
                return "dangerous";
            case PermissionInfo.PROTECTION_SIGNATURE:
                return "signature";
            default:
                return "other(" + level + ")";
        }
    }

    /** Read all alarms from the provider. Never throws. */
    static ProviderRead readProvider(final Context context) {
        if (context.checkSelfPermission(READ_PERMISSION) != PackageManager.PERMISSION_GRANTED) {
            return new ProviderRead(false, null, "READ_ALARM not granted to this app");
        }
        try (Cursor c = context.getContentResolver().query(ALARM_URI, null, null, null, null)) {
            if (c == null) {
                return new ProviderRead(false, null, "query returned null");
            }
            final List<String> columns = Arrays.asList(c.getColumnNames());
            for (final String required : REQUIRED_COLUMNS) {
                if (!columns.contains(required)) {
                    return new ProviderRead(false, null, "unexpected schema, missing '" + required + "'; columns=" + columns);
                }
            }
            final int iId = c.getColumnIndexOrThrow("_id");
            final int iActive = c.getColumnIndexOrThrow("active");
            final int iTime = c.getColumnIndexOrThrow("alarmtime");
            final int iRepeat = c.getColumnIndexOrThrow("repeattype");
            final int iAlert = c.getColumnIndexOrThrow("alerttime");
            final int iName = c.getColumnIndex("name");

            final List<PhoneAlarm> alarms = new ArrayList<>();
            final StringBuilder notes = new StringBuilder();
            while (c.moveToNext()) {
                final long id = c.getLong(iId);
                final int time = c.getInt(iTime);
                final int hour = time / 100;
                final int minute = time % 100;
                if (hour > 23 || minute > 59 || time < 0) {
                    return new ProviderRead(false, null, "row " + id + ": unexpected alarmtime " + time);
                }
                final int repeat = c.getInt(iRepeat);
                if (!SamsungRepeat.isKnownType(repeat)) {
                    return new ProviderRead(false, null, String.format(Locale.ROOT,
                            "row %d: unknown repeattype 0x%x", id, repeat));
                }
                final int days = SamsungRepeat.isWeekly(repeat) ? SamsungRepeat.days(repeat) : 0;
                if (SamsungRepeat.isWeekly(repeat) && days == 0) {
                    return new ProviderRead(false, null, String.format(Locale.ROOT,
                            "row %d: weekly repeattype 0x%x without days", id, repeat));
                }
                final boolean enabled = c.getInt(iActive) > 0;
                final String name = iName >= 0 && !c.isNull(iName) ? c.getString(iName) : "";
                alarms.add(new PhoneAlarm("samsung:" + id, PhoneAlarm.SOURCE_SAMSUNG_PROVIDER, hour, minute, days,
                        enabled, name, enabled ? c.getLong(iAlert) : 0));
                notes.append(String.format(Locale.ROOT, "  _id=%d active=%d alarmtime=%04d repeattype=0x%08x alerttime=%d\n",
                        id, c.getInt(iActive), time, repeat, c.getLong(iAlert)));
            }
            return new ProviderRead(true, alarms, "read " + alarms.size() + " alarms, columns=" + columns + "\n" + notes);
        } catch (final SecurityException e) {
            return new ProviderRead(false, null, "SecurityException: " + e.getMessage());
        } catch (final RuntimeException e) {
            return new ProviderRead(false, null, e.getClass().getSimpleName() + ": " + e.getMessage());
        }
    }

    /** Android's next alarm clock, with the package that created it. */
    static final class SystemNext {
        final long triggerMillis;
        final String creatorPackage;

        SystemNext(final long triggerMillis, final String creatorPackage) {
            this.triggerMillis = triggerMillis;
            this.creatorPackage = creatorPackage;
        }

        boolean isSamsungClock() {
            return PACKAGE.equals(creatorPackage);
        }
    }

    /** @return the next alarm clock, or null if none is scheduled */
    static SystemNext systemNext(final Context context) {
        final AlarmManager am = context.getSystemService(AlarmManager.class);
        final AlarmManager.AlarmClockInfo info = am == null ? null : am.getNextAlarmClock();
        if (info == null) {
            return null;
        }
        final PendingIntent show = info.getShowIntent();
        return new SystemNext(info.getTriggerTime(), show == null ? null : show.getCreatorPackage());
    }
}
