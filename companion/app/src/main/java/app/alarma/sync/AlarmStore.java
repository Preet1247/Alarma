package app.alarma.sync;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import app.alarma.sync.core.PhoneAlarm;

/**
 * Local record of each phone alarm and its band counterpart: phone ID, band slot, time, days,
 * label, enabled state, sync status and timestamps. Plus a short event log for diagnostics.
 */
final class AlarmStore extends SQLiteOpenHelper {
    static final String STATE_QUEUED = "queued";            // sent to Gadgetbridge, band not connected yet
    static final String STATE_SENT = "sent";                // waiting for Gadgetbridge / band confirmation
    static final String STATE_ON_BAND = "on band";          // Gadgetbridge sent it to the band
    static final String STATE_VERIFIED = "verified";        // read back from the band
    static final String STATE_NO_SLOT = "no free slot";     // band has fewer slots than alarms
    static final String STATE_NOT_SYNCED = "not synced";    // deliberately skipped (reason in sync_note)
    static final String STATE_FAILED = "failed";

    private static final int LOG_LIMIT = 300;

    private static AlarmStore instance;

    static synchronized AlarmStore get(final Context context) {
        if (instance == null) {
            instance = new AlarmStore(context.getApplicationContext());
        }
        return instance;
    }

    /** Tests only: forget the instance, which belongs to a previous test's application. */
    static synchronized void resetForTests() {
        if (instance != null) {
            instance.close();
            instance = null;
        }
    }

    private AlarmStore(final Context context) {
        super(context, "alarma.db", null, 1);
    }

    @Override
    public void onCreate(final SQLiteDatabase db) {
        db.execSQL("CREATE TABLE alarms ("
                + "phone_key TEXT PRIMARY KEY,"
                + "source TEXT NOT NULL,"
                + "hour INTEGER NOT NULL,"
                + "minute INTEGER NOT NULL,"
                + "days INTEGER NOT NULL,"
                + "enabled INTEGER NOT NULL,"
                + "label TEXT NOT NULL,"
                + "next_trigger INTEGER NOT NULL,"
                + "band_position INTEGER,"     // Gadgetbridge slot position on the band, null if none
                + "band_mapping TEXT,"         // how a one-time alarm was mapped: once / weekday
                + "sync_state TEXT NOT NULL,"
                + "sync_note TEXT,"
                + "last_modified INTEGER NOT NULL,"
                + "last_synced INTEGER)");
        db.execSQL("CREATE TABLE log (ts INTEGER NOT NULL, message TEXT NOT NULL)");
    }

    @Override
    public void onUpgrade(final SQLiteDatabase db, final int oldVersion, final int newVersion) {
        // version 1 only
    }

    static final class Row {
        String phoneKey;
        String source;
        int hour;
        int minute;
        int days;
        boolean enabled;
        String label;
        long nextTrigger;
        Integer bandPosition;
        String bandMapping;
        String syncState;
        String syncNote;
        long lastModified;
        long lastSynced;
    }

    /**
     * Replace the stored phone alarms with the current ones. Keeps last_modified for alarms whose
     * definition did not change, and band information until the next status says otherwise.
     */
    synchronized void updatePhoneAlarms(final List<PhoneAlarm> alarms, final long now) {
        final SQLiteDatabase db = getWritableDatabase();
        final Map<String, Row> existing = new HashMap<>();
        for (final Row row : rows()) {
            existing.put(row.phoneKey, row);
        }
        db.beginTransaction();
        try {
            final Set<String> keep = new HashSet<>();
            for (final PhoneAlarm alarm : alarms) {
                keep.add(alarm.key);
                final Row old = existing.get(alarm.key);
                final boolean changed = old == null || old.hour != alarm.hour || old.minute != alarm.minute
                        || old.days != alarm.days || old.enabled != alarm.enabled || !old.label.equals(alarm.label);
                final ContentValues values = new ContentValues();
                values.put("phone_key", alarm.key);
                values.put("source", alarm.source);
                values.put("hour", alarm.hour);
                values.put("minute", alarm.minute);
                values.put("days", alarm.days);
                values.put("enabled", alarm.enabled ? 1 : 0);
                values.put("label", alarm.label);
                values.put("next_trigger", alarm.nextTriggerMillis);
                values.put("last_modified", changed ? now : old.lastModified);
                if (old == null) {
                    values.put("sync_state", STATE_SENT);
                    db.insertOrThrow("alarms", null, values);
                } else {
                    if (changed) {
                        values.put("sync_state", STATE_SENT);
                    }
                    db.update("alarms", values, "phone_key = ?", new String[]{alarm.key});
                }
            }
            for (final String key : existing.keySet()) {
                if (!keep.contains(key)) {
                    db.delete("alarms", "phone_key = ?", new String[]{key});
                    log("Removed from phone: " + key);
                }
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    synchronized void setSyncState(final String phoneKey, final String state, final String note,
                                   final Integer bandPosition, final String mapping, final Long syncedAt) {
        final ContentValues values = new ContentValues();
        values.put("sync_state", state);
        values.put("sync_note", note);
        if (bandPosition != null) {
            values.put("band_position", bandPosition);
        } else if (STATE_NOT_SYNCED.equals(state) || STATE_NO_SLOT.equals(state)) {
            values.putNull("band_position");
        }
        if (mapping != null) {
            values.put("band_mapping", mapping);
        }
        if (syncedAt != null) {
            values.put("last_synced", syncedAt);
        }
        getWritableDatabase().update("alarms", values, "phone_key = ?", new String[]{phoneKey});
    }

    synchronized List<Row> rows() {
        final List<Row> rows = new ArrayList<>();
        try (Cursor c = getReadableDatabase().query("alarms", null, null, null, null, null, "hour, minute")) {
            while (c.moveToNext()) {
                final Row row = new Row();
                row.phoneKey = c.getString(c.getColumnIndexOrThrow("phone_key"));
                row.source = c.getString(c.getColumnIndexOrThrow("source"));
                row.hour = c.getInt(c.getColumnIndexOrThrow("hour"));
                row.minute = c.getInt(c.getColumnIndexOrThrow("minute"));
                row.days = c.getInt(c.getColumnIndexOrThrow("days"));
                row.enabled = c.getInt(c.getColumnIndexOrThrow("enabled")) != 0;
                row.label = c.getString(c.getColumnIndexOrThrow("label"));
                row.nextTrigger = c.getLong(c.getColumnIndexOrThrow("next_trigger"));
                final int pos = c.getColumnIndexOrThrow("band_position");
                row.bandPosition = c.isNull(pos) ? null : c.getInt(pos);
                row.bandMapping = c.getString(c.getColumnIndexOrThrow("band_mapping"));
                row.syncState = c.getString(c.getColumnIndexOrThrow("sync_state"));
                row.syncNote = c.getString(c.getColumnIndexOrThrow("sync_note"));
                row.lastModified = c.getLong(c.getColumnIndexOrThrow("last_modified"));
                final int synced = c.getColumnIndexOrThrow("last_synced");
                row.lastSynced = c.isNull(synced) ? 0 : c.getLong(synced);
                rows.add(row);
            }
        }
        return rows;
    }

    synchronized void log(final String message) {
        final SQLiteDatabase db = getWritableDatabase();
        final ContentValues values = new ContentValues();
        values.put("ts", System.currentTimeMillis());
        values.put("message", message);
        db.insert("log", null, values);
        db.execSQL("DELETE FROM log WHERE rowid NOT IN (SELECT rowid FROM log ORDER BY ts DESC, rowid DESC LIMIT " + LOG_LIMIT + ")");
        android.util.Log.i("AlarmaSync", message);
    }

    /** Newest first. */
    synchronized List<String[]> recentLog(final int limit) {
        final List<String[]> entries = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT ts, message FROM log ORDER BY ts DESC, rowid DESC LIMIT " + limit, null)) {
            while (c.moveToNext()) {
                entries.add(new String[]{String.valueOf(c.getLong(0)), c.getString(1)});
            }
        }
        return entries;
    }
}
