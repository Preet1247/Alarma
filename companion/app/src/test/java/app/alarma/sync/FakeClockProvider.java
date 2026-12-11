package app.alarma.sync;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;

import java.util.ArrayList;
import java.util.List;

/** Stand-in for Samsung Clock's alarm provider, with the 12.1.15.12 column names. */
public class FakeClockProvider extends ContentProvider {
    static final String[] DEFAULT_COLUMNS = {"_id", "active", "createtime", "alerttime", "alarmtime", "repeattype", "name"};
    static String[] columns = DEFAULT_COLUMNS;
    static final List<Object[]> rows = new ArrayList<>();

    static void reset() {
        columns = DEFAULT_COLUMNS;
        rows.clear();
    }

    /** Adds a row in DEFAULT_COLUMNS order. */
    static void add(final long id, final boolean active, final long alertTime, final int hour, final int minute,
                    final int repeatType, final String name) {
        rows.add(new Object[]{id, active ? 1 : 0, 0L, alertTime, hour * 100 + minute, repeatType, name});
    }

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public Cursor query(final Uri uri, final String[] projection, final String selection, final String[] selectionArgs,
                        final String sortOrder) {
        final MatrixCursor cursor = new MatrixCursor(columns);
        for (final Object[] row : rows) {
            cursor.addRow(row.length == columns.length ? row : java.util.Arrays.copyOf(row, columns.length));
        }
        return cursor;
    }

    @Override
    public String getType(final Uri uri) {
        return null;
    }

    @Override
    public Uri insert(final Uri uri, final ContentValues values) {
        return null;
    }

    @Override
    public int delete(final Uri uri, final String selection, final String[] selectionArgs) {
        return 0;
    }

    @Override
    public int update(final Uri uri, final ContentValues values, final String selection, final String[] selectionArgs) {
        return 0;
    }
}
