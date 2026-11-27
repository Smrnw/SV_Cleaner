package com.smrnw.svcleaner;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.Binder;
import android.os.Bundle;

/**
 * The status for SV Launcher: one row, read-only. The contract is described in
 * docs/INTEGRATION.md; columns are only ever added, never renamed.
 *
 * <pre>
 * content://com.smrnw.svcleaner.status/status
 * </pre>
 *
 * Observers of that URI are notified whenever a cleaning starts or ends.
 */
public final class StatusProvider extends ContentProvider {

    static final String AUTHORITY = "com.smrnw.svcleaner.status";
    static final Uri URI = Uri.parse("content://" + AUTHORITY + "/status");

    /** Version of the contract, raised when a column is added. */
    static final int VERSION = 1;

    static final String METHOD_CLEAN = "clean";
    private static final String LAUNCHER = "com.smrnw.svlauncher";

    private static final String[] COLUMNS = {
            "version",      // int: contract version
            "state",        // "idle" | "cleaning" | "high"
            "line",         // ready-made short text for the top bar; empty = show nothing
            "ram_percent",  // int: used memory, %
            "ram_used",     // long: bytes
            "ram_total",    // long: bytes
            "last_clean",   // long: ms since epoch, 0 = never
            "last_freed",   // long: bytes freed by the last cleaning (memory + junk)
            "next_clean",   // long: ms since epoch, approximate; 0 = automatic cleaning off
            "auto_hours",   // int: hours between automatic cleanings, 0 = off
    };

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs,
                        String sortOrder) {
        Context context = getContext();
        if (context == null) return null;
        long identity = Binder.clearCallingIdentity();
        try {
            Memory.Info info = Memory.read(context);
            MatrixCursor cursor = new MatrixCursor(COLUMNS, 1);
            cursor.addRow(new Object[]{
                    VERSION,
                    Status.state(context, info),
                    Status.launcherLine(context, info),
                    info.percent(),
                    info.used(),
                    info.total,
                    Status.lastTime(context),
                    Status.lastFreed(context),
                    AutoClean.next(context),
                    Prefs.intervalHours(context),
            });
            cursor.setNotificationUri(context.getContentResolver(), URI);
            return cursor;
        } finally {
            Binder.restoreCallingIdentity(identity);
        }
    }

    /**
     * {@code call("clean")} starts a full cleaning in the background, the same as
     * the main button. Only SV Launcher may ask for it.
     */
    @Override
    public Bundle call(String method, String arg, Bundle extras) {
        Bundle out = new Bundle();
        Context context = getContext();
        if (context == null || !METHOD_CLEAN.equals(method) || !callerIsLauncher(context)) {
            out.putBoolean("started", false);
            return out;
        }
        long identity = Binder.clearCallingIdentity();
        try {
            out.putBoolean("started", Cleaner.start(context, Cleaner.FULL,
                    Prefs.junkMask(context), false, null));
        } finally {
            Binder.restoreCallingIdentity(identity);
        }
        return out;
    }

    private static boolean callerIsLauncher(Context context) {
        String[] packages = context.getPackageManager().getPackagesForUid(Binder.getCallingUid());
        if (packages == null) return false;
        for (String p : packages) {
            if (LAUNCHER.equals(p) || context.getPackageName().equals(p)) return true;
        }
        return false;
    }

    @Override
    public String getType(Uri uri) {
        return "vnd.android.cursor.item/vnd.com.smrnw.svcleaner.status";
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        throw new UnsupportedOperationException("read-only");
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
        throw new UnsupportedOperationException("read-only");
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
        throw new UnsupportedOperationException("read-only");
    }
}
