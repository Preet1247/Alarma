package app.alarma.sync;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** Setup and status screen. Plain platform widgets, no support libraries. */
public final class MainActivity extends Activity implements SharedPreferences.OnSharedPreferenceChangeListener {
    private final Handler handler = new Handler(Looper.getMainLooper());

    private TextView statusView;
    private TextView batteryView;
    private Button batteryButton;
    private TextView unusedView;
    private Button unusedButton;
    private TextView alarmsView;
    private TextView logView;
    private TextView gbView;
    private EditText macInput;
    private Switch enabledSwitch;
    private Switch disabledSwitch;
    private Switch nextOnlySwitch;

    @Override
    protected void onCreate(final Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        final ScrollView scroll = new ScrollView(this);
        final LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        final int pad = dp(16);
        root.setPadding(pad, pad, pad, pad);
        scroll.addView(root);
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            // edge-to-edge is enforced from Android 15: keep content clear of the system bars
            scroll.setOnApplyWindowInsetsListener((v, insets) -> {
                final android.graphics.Insets bars = insets.getInsets(
                        WindowInsets.Type.systemBars() | WindowInsets.Type.ime());
                v.setPadding(bars.left, bars.top, bars.right, bars.bottom);
                return insets;
            });
        }
        setContentView(scroll);

        root.addView(heading("Status"));
        statusView = body();
        root.addView(statusView);
        batteryView = body();
        root.addView(batteryView);
        batteryButton = button("Open battery optimisation settings", v -> openBatterySettings());
        root.addView(batteryButton);
        unusedView = body();
        unusedView.setText("Android may pause Alarma Sync if you don't open it for a few months. It only runs in "
                + "the background, so syncing would then stop. Switch off pausing (or removing permissions) "
                + "for unused apps on its settings page.");
        root.addView(unusedView);
        unusedButton = button("Open Alarma Sync's app settings", v -> openUnusedAppSettings());
        root.addView(unusedButton);

        root.addView(heading("Setup"));
        root.addView(text("1. Install the Alarma build of Gadgetbridge and connect your Xiaomi Smart Band 11 in it.\n"
                + "2. In Gadgetbridge: band settings (gear icon) > Developer settings > Intent API > enable \"Allow 3rd party apps to set alarms\".\n"
                + "3. Enter the band's MAC address (Gadgetbridge > band > Device info) and switch on automatic sync.\n"
                + "4. For Gadgetbridge and for Alarma Sync: Settings > Apps > (app) > Battery: Unrestricted, and "
                + "Settings > Battery > Background usage limits > Never sleeping apps: add both. Alarma Sync only runs "
                + "in the background, so Samsung would otherwise put it to sleep as unused.\n\n"
                + "While sync is on, the band's alarm list is made to match Samsung Clock: alarms set only on the band "
                + "or in Gadgetbridge are removed."));
        macInput = new EditText(this);
        macInput.setHint("Band MAC address, e.g. AA:BB:CC:DD:EE:FF");
        macInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS);
        macInput.setSingleLine(true);
        root.addView(macInput);
        root.addView(button("Save MAC address", v -> saveMac()));

        enabledSwitch = new Switch(this);
        enabledSwitch.setText("Automatic sync");
        root.addView(enabledSwitch);
        disabledSwitch = new Switch(this);
        disabledSwitch.setText("Keep disabled phone alarms as disabled band alarms");
        root.addView(disabledSwitch);
        nextOnlySwitch = new Switch(this);
        nextOnlySwitch.setText("Only sync the next alarm (don't read Samsung Clock's alarm list)");
        root.addView(nextOnlySwitch);

        gbView = body();
        root.addView(gbView);
        root.addView(button("Choose Gadgetbridge app", v -> chooseGadgetbridge()));

        root.addView(heading("Actions"));
        root.addView(button("Sync now", v -> syncNow()));
        root.addView(button("Stop syncing and hand alarms back to Gadgetbridge", v -> confirmStop()));
        root.addView(button("Share diagnostics", v -> shareDiagnostics()));

        root.addView(heading("Alarms (phone -> band)"));
        alarmsView = body();
        alarmsView.setTypeface(Typeface.MONOSPACE);
        root.addView(alarmsView);

        root.addView(heading("Recent activity"));
        logView = body();
        logView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        root.addView(logView);
    }

    @Override
    protected void onResume() {
        super.onResume();
        Settings.state(this).registerOnSharedPreferenceChangeListener(this);
        refresh();
    }

    @Override
    protected void onPause() {
        Settings.state(this).unregisterOnSharedPreferenceChangeListener(this);
        super.onPause();
    }

    @Override
    public void onSharedPreferenceChanged(final SharedPreferences prefs, final String key) {
        handler.removeCallbacks(this::refresh);
        handler.postDelayed(this::refresh, 200);
    }

    private void refresh() {
        final SharedPreferences settings = Settings.settings(this);
        final SharedPreferences state = Settings.state(this);
        final DateFormat fmt = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT);

        if (!macInput.hasFocus()) {
            macInput.setText(Settings.deviceMac(this));
        }
        setSwitch(enabledSwitch, Settings.enabled(this), checked -> {
            settings.edit().putBoolean("enabled", checked).apply();
            if (checked) {
                syncNow();
            }
        });
        setSwitch(disabledSwitch, Settings.includeDisabled(this), checked -> {
            settings.edit().putBoolean("include_disabled", checked).apply();
            syncNow();
        });
        setSwitch(nextOnlySwitch, Settings.MODE_NEXT_ALARM.equals(Settings.mode(this)), checked -> {
            settings.edit().putString("mode", checked ? Settings.MODE_NEXT_ALARM : Settings.MODE_AUTO).apply();
            syncNow();
        });

        final String target = Gadgetbridge.target(this);
        gbView.setText("Gadgetbridge app: " + (target == null ? "not found" : target
                + " " + Gadgetbridge.versionName(this, target))
                + (Settings.gadgetbridgePackage(this).isEmpty() ? " (automatic)" : ""));

        final String mode = state.getString(Settings.ACTIVE_MODE, "");
        final StringBuilder status = new StringBuilder();
        status.append("Detection: ").append(SyncEngine.MODE_PROVIDER.equals(mode)
                ? "full Samsung Clock alarm list"
                : SyncEngine.MODE_NEXT_ALARM.equals(mode) ? "next Samsung Clock alarm only" : "not run yet");
        if (SyncEngine.MODE_PROVIDER.equals(mode) && state.getInt(Settings.PROVIDER_FAILURES, 0) > 0) {
            status.append(" (last read did not pass the checks; retrying)");
        }
        status.append('\n');
        status.append("Gadgetbridge: ").append(statusText(state.getString(Settings.LAST_STATUS, "")));
        final String message = state.getString(Settings.LAST_STATUS_MESSAGE, "");
        if (!message.isEmpty()) {
            status.append(" - ").append(message);
        }
        final long statusAt = state.getLong(Settings.LAST_STATUS_AT, 0);
        if (statusAt > 0) {
            status.append(" (").append(fmt.format(new Date(statusAt))).append(')');
        }
        final long verified = state.getLong(Settings.LAST_VERIFIED_AT, 0);
        status.append("\nLast confirmed on band: ").append(verified > 0 ? fmt.format(new Date(verified)) : "never");
        final int slots = state.getInt(Settings.BAND_SLOTS, -1);
        if (slots >= 0) {
            status.append("\nBand alarm slots: ").append(slots);
        }
        statusView.setText(status);

        final List<String> warnings = Battery.warnings(this, target);
        batteryView.setText(warnings.isEmpty() ? "" : "Battery: " + String.join("\n", warnings));
        batteryView.setVisibility(warnings.isEmpty() ? View.GONE : View.VISIBLE);
        batteryButton.setVisibility(warnings.isEmpty() ? View.GONE : View.VISIBLE);
        final int unused = Battery.mayBePausedWhenUnused(this) ? View.VISIBLE : View.GONE;
        unusedView.setVisibility(unused);
        unusedButton.setVisibility(unused);

        final StringBuilder alarms = new StringBuilder();
        for (final AlarmStore.Row row : AlarmStore.get(this).rows()) {
            alarms.append(Diagnostics.describe(row, true)).append('\n');
        }
        alarmsView.setText(alarms.length() == 0 ? "No alarms read yet." : alarms.toString().trim());

        final StringBuilder log = new StringBuilder();
        final DateFormat timeFmt = DateFormat.getTimeInstance(DateFormat.SHORT);
        for (final String[] entry : AlarmStore.get(this).recentLog(15)) {
            log.append(timeFmt.format(new Date(Long.parseLong(entry[0])))).append("  ").append(entry[1]).append('\n');
        }
        logView.setText(log.toString().trim());
    }

    private static String statusText(final String status) {
        switch (status) {
            case Gadgetbridge.STATUS_IN_SYNC:
                return "in sync";
            case Gadgetbridge.STATUS_APPLIED:
                return "sent to band";
            case Gadgetbridge.STATUS_PENDING:
                return "queued until the band connects";
            case Gadgetbridge.STATUS_REJECTED:
                return "rejected";
            case Gadgetbridge.STATUS_FAILED:
                return "band did not accept the changes";
            case Gadgetbridge.STATUS_STOPPED:
                return "stopped";
            case Settings.STATUS_SENT:
                return "waiting for an answer";
            case Settings.STATUS_NO_RESPONSE:
                return "no answer";
            default:
                return "-";
        }
    }

    private void saveMac() {
        final String mac = macInput.getText().toString().trim().toUpperCase(Locale.ROOT);
        if (!mac.matches(Gadgetbridge.MAC_PATTERN)) {
            Toast.makeText(this, "That is not a MAC address (AA:BB:CC:DD:EE:FF)", Toast.LENGTH_LONG).show();
            return;
        }
        Settings.settings(this).edit().putString("device_mac", mac).apply();
        macInput.clearFocus();
        Toast.makeText(this, "Saved", Toast.LENGTH_SHORT).show();
        syncNow();
    }

    private void chooseGadgetbridge() {
        final List<String> options = new ArrayList<>();
        options.add("Automatic");
        options.addAll(Gadgetbridge.installed(this));
        new AlertDialog.Builder(this)
                .setTitle("Gadgetbridge app")
                .setItems(options.toArray(new String[0]), (d, which) -> {
                    Settings.settings(this).edit().putString("gb_package", which == 0 ? "" : options.get(which)).apply();
                    refresh();
                    syncNow();
                })
                .show();
    }

    private void syncNow() {
        new Thread(() -> {
            SyncEngine.sync(this, "manual", true);
            handler.post(this::refresh);
        }, "alarma-manual").start();
    }

    private void confirmStop() {
        new AlertDialog.Builder(this)
                .setTitle("Stop syncing?")
                .setMessage("Gadgetbridge will forget the synced list and stop changing the band's alarms. "
                        + "Alarms currently on the band stay there.")
                .setPositiveButton("Stop", (d, w) -> stop())
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void stop() {
        Settings.settings(this).edit().putBoolean("enabled", false).apply();
        SyncJobService.cancelAll(this);
        final String target = Gadgetbridge.target(this);
        final String mac = Settings.deviceMac(this);
        if (target != null && mac.matches(Gadgetbridge.MAC_PATTERN)) {
            final String request = SyncEngine.newRequestId();
            Settings.state(this).edit().putString(Settings.LAST_SENT_REQUEST, request)
                    .putString(Settings.LAST_SENT_PACKAGE, target)
                    .remove(Settings.LAST_SENT_JSON).apply();
            Gadgetbridge.sendStop(this, target, mac, request);
            AlarmStore.get(this).log("Asked Gadgetbridge to stop mirroring");
        }
        refresh();
    }

    private void openBatterySettings() {
        try {
            startActivity(new Intent(android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
        } catch (final ActivityNotFoundException e) {
            Toast.makeText(this, "Open Settings > Apps > Gadgetbridge > Battery", Toast.LENGTH_LONG).show();
        }
    }

    @android.annotation.SuppressLint("InlinedApi") // only shown on Android 11+, see Battery.mayBePausedWhenUnused
    private void openUnusedAppSettings() {
        final android.net.Uri uri = android.net.Uri.fromParts("package", getPackageName(), null);
        try {
            startActivity(new Intent(Intent.ACTION_AUTO_REVOKE_PERMISSIONS, uri));
        } catch (final ActivityNotFoundException e) {
            startActivity(new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, uri));
        }
    }

    private void shareDiagnostics() {
        new Thread(() -> {
            final String report = Diagnostics.report(this, false);
            handler.post(() -> startActivity(Intent.createChooser(new Intent(Intent.ACTION_SEND)
                    .setType("text/plain")
                    .putExtra(Intent.EXTRA_SUBJECT, "Alarma Sync diagnostics")
                    .putExtra(Intent.EXTRA_TEXT, report), "Share diagnostics")));
        }, "alarma-diag").start();
    }

    // ---- small view helpers ----

    private interface CheckedListener {
        void onChanged(boolean checked);
    }

    private static void setSwitch(final Switch view, final boolean checked, final CheckedListener listener) {
        view.setOnCheckedChangeListener(null);
        view.setChecked(checked);
        view.setOnCheckedChangeListener((b, isChecked) -> listener.onChanged(isChecked));
    }

    private TextView heading(final String text) {
        final TextView view = text(text);
        view.setTypeface(Typeface.DEFAULT_BOLD);
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        view.setPadding(0, dp(20), 0, dp(6));
        return view;
    }

    private TextView text(final String text) {
        final TextView view = new TextView(this);
        view.setText(text);
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        return view;
    }

    private TextView body() {
        final TextView view = text("");
        view.setTextIsSelectable(true);
        return view;
    }

    private Button button(final String label, final View.OnClickListener listener) {
        final Button button = new Button(this);
        button.setText(label);
        button.setAllCaps(false);
        button.setOnClickListener(listener);
        button.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        return button;
    }

    private int dp(final int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
