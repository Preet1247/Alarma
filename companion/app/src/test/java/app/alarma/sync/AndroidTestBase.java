package app.alarma.sync;

import static org.robolectric.Shadows.shadowOf;

import android.app.AlarmManager;
import android.app.Application;
import android.app.PendingIntent;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;

import org.junit.After;
import org.junit.Before;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.List;

/** Robolectric set-up shared by the Android-level tests: settings, Gadgetbridge, Samsung Clock. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public abstract class AndroidTestBase {
    static final String MAC = "AA:BB:CC:DD:EE:FF";
    static final String GB = "nodomain.freeyourgadget.gadgetbridge.alarma";

    Application app;
    private int pendingIntentCode;

    @Before
    public void setUpAndroid() {
        AlarmStore.resetForTests();
        app = RuntimeEnvironment.getApplication();
        FakeClockProvider.reset();
        Robolectric.setupContentProvider(FakeClockProvider.class, SamsungClock.AUTHORITY);
        install(GB, "2026.11.1-alarma");
        install(SamsungClock.PACKAGE, "12.1.15.12");
        Settings.settings(app).edit().putBoolean("enabled", true).putString("device_mac", MAC).commit();
    }

    @After
    public void tearDownAndroid() {
        AlarmStore.resetForTests();
    }

    void install(final String pkg, final String version) {
        final PackageInfo info = new PackageInfo();
        info.packageName = pkg;
        info.versionName = version;
        info.applicationInfo = new ApplicationInfo();
        info.applicationInfo.packageName = pkg;
        shadowOf(app.getPackageManager()).installPackage(info);
    }

    void grantReadAlarm() {
        shadowOf(app).grantPermissions(SamsungClock.READ_PERMISSION);
    }

    /** Schedules an alarm clock as if {@code creator} had set it. */
    void setNextAlarm(final long trigger, final String creator) {
        final AlarmManager am = app.getSystemService(AlarmManager.class);
        final PendingIntent show = PendingIntent.getActivity(app, ++pendingIntentCode, new Intent("show"),
                PendingIntent.FLAG_IMMUTABLE);
        shadowOf(show).setCreatorPackage(creator);
        final PendingIntent operation = PendingIntent.getBroadcast(app, ++pendingIntentCode, new Intent("ring"),
                PendingIntent.FLAG_IMMUTABLE);
        am.setAlarmClock(new AlarmManager.AlarmClockInfo(trigger, show), operation);
    }

    /** SYNC_ALARMS broadcasts sent so far. */
    List<Intent> syncBroadcasts() {
        final List<Intent> sent = new ArrayList<>();
        for (final Intent intent : shadowOf(app).getBroadcastIntents()) {
            if (Gadgetbridge.ACTION_SYNC_ALARMS.equals(intent.getAction())) {
                sent.add(intent);
            }
        }
        return sent;
    }

    Intent lastSync() {
        final List<Intent> sent = syncBroadcasts();
        return sent.isEmpty() ? null : sent.get(sent.size() - 1);
    }

    AlarmStore.Row row(final String key) {
        for (final AlarmStore.Row row : AlarmStore.get(app).rows()) {
            if (row.phoneKey.equals(key)) {
                return row;
            }
        }
        return null;
    }
}
