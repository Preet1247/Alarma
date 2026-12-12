package app.alarma.sync;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.usage.UsageStatsManager;
import android.os.PowerManager;

import org.junit.Before;
import org.junit.Test;

import java.util.List;

public class BatteryTest extends AndroidTestBase {
    @Before
    public void nothingRestricted() {
        shadowOf(app.getSystemService(PowerManager.class)).setIgnoringBatteryOptimizations(GB, true);
        shadowOf(app.getSystemService(UsageStatsManager.class))
                .setCurrentAppStandbyBucket(UsageStatsManager.STANDBY_BUCKET_ACTIVE);
        shadowOf(app.getPackageManager()).setAutoRevokeWhitelisted(true);
    }

    @Test
    public void noWarningsWhenNothingIsRestricted() {
        assertTrue(Battery.warnings(app, GB).isEmpty());
        assertFalse(Battery.mayBePausedWhenUnused(app));
    }

    @Test
    public void batteryOptimisedGadgetbridgeIsReported() {
        shadowOf(app.getSystemService(PowerManager.class)).setIgnoringBatteryOptimizations(GB, false);
        final List<String> warnings = Battery.warnings(app, GB);
        assertEquals(1, warnings.size());
        assertTrue(warnings.get(0).startsWith("Gadgetbridge is battery optimised"));
    }

    @Test
    public void restrictedStandbyBucketIsReported() {
        shadowOf(app.getSystemService(UsageStatsManager.class))
                .setCurrentAppStandbyBucket(UsageStatsManager.STANDBY_BUCKET_RESTRICTED);
        final List<String> warnings = Battery.warnings(app, GB);
        assertEquals(1, warnings.size());
        assertTrue(warnings.get(0).contains("standby bucket restricted"));
    }

    @Test
    public void pausingWhenUnusedIsReported() {
        shadowOf(app.getPackageManager()).setAutoRevokeWhitelisted(false);
        assertTrue(Battery.mayBePausedWhenUnused(app));
        assertTrue(Battery.report(app, GB).contains("may be paused when unused: true"));
    }
}
