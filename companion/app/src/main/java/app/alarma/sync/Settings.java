package app.alarma.sync;

import android.content.Context;
import android.content.SharedPreferences;

/** User settings and sync state (SharedPreferences). */
final class Settings {
    static final String MODE_AUTO = "auto";
    static final String MODE_NEXT_ALARM = "next_alarm";

    private static final String SETTINGS = "settings";
    private static final String STATE = "state";

    private Settings() {
    }

    static SharedPreferences settings(final Context context) {
        return context.getSharedPreferences(SETTINGS, Context.MODE_PRIVATE);
    }

    static SharedPreferences state(final Context context) {
        return context.getSharedPreferences(STATE, Context.MODE_PRIVATE);
    }

    // ---- settings ----

    static boolean enabled(final Context c) {
        return settings(c).getBoolean("enabled", false);
    }

    static String deviceMac(final Context c) {
        return settings(c).getString("device_mac", "");
    }

    /** Explicitly chosen Gadgetbridge package, or empty for automatic detection. */
    static String gadgetbridgePackage(final Context c) {
        return settings(c).getString("gb_package", "");
    }

    static boolean includeDisabled(final Context c) {
        return settings(c).getBoolean("include_disabled", true);
    }

    static String mode(final Context c) {
        return settings(c).getString("mode", MODE_AUTO);
    }

    // ---- state keys ----

    static final String LAST_SENT_JSON = "last_sent_json";
    static final String LAST_SENT_KEYS = "last_sent_keys";
    static final String LAST_SENT_REQUEST = "last_sent_request";
    static final String LAST_SENT_AT = "last_sent_at";
    static final String LAST_SENT_PACKAGE = "last_sent_package";
    static final String LAST_STATUS = "last_status";
    static final String LAST_STATUS_MESSAGE = "last_status_message";
    static final String LAST_STATUS_REQUEST = "last_status_request";
    static final String LAST_STATUS_AT = "last_status_at";
    static final String LAST_VERIFIED_AT = "last_verified_at";
    static final String BAND_SLOTS = "band_slots";
    static final String ACTIVE_MODE = "active_mode";
    static final String PROVIDER_REPORT = "provider_report";
    static final String PROVIDER_FAILURES = "provider_failures";
    static final String REEVALUATE_AT = "reevaluate_at";
    static final String NO_RESPONSE_COUNT = "no_response_count";

    /** Status set locally when Gadgetbridge did not answer a request. */
    static final String STATUS_NO_RESPONSE = "no_response";
    /** Status set locally right after sending. */
    static final String STATUS_SENT = "sent";
}
