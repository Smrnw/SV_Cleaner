package com.smrnw.svcleaner;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;

/**
 * Asking for the optional accesses. TVs often lack the system screens for them
 * (or show an empty list there), so every dialog also gives the one ADB command
 * that does the same from a computer.
 */
final class Access {

    static final int REQUEST_STORAGE = 1;
    static final int REQUEST_CLEAR_CACHE = 2;

    private Access() {
    }

    static void requestFiles(Activity a) {
        if (Build.VERSION.SDK_INT >= 23 && Build.VERSION.SDK_INT < 30) {
            a.requestPermissions(new String[]{
                    Manifest.permission.READ_EXTERNAL_STORAGE,
                    Manifest.permission.WRITE_EXTERNAL_STORAGE}, REQUEST_STORAGE);
            return;
        }
        Intent screen = null;
        if (Build.VERSION.SDK_INT >= 30) {
            screen = new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                    Uri.parse("package:" + a.getPackageName()));
            if (!resolves(a, screen)) screen = new Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION);
        }
        explain(a, R.string.access_files_title, R.string.access_files_text, screen,
                "appops set --uid " + a.getPackageName() + " MANAGE_EXTERNAL_STORAGE allow");
    }

    static void requestUsage(Activity a) {
        explain(a, R.string.access_usage_title, R.string.access_usage_text,
                new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS),
                "appops set " + a.getPackageName() + " GET_USAGE_STATS allow");
    }

    static void requestSecureSettings(Activity a) {
        explain(a, R.string.access_secure_title, R.string.access_secure_text, null,
                "pm grant " + a.getPackageName() + " android.permission.WRITE_SECURE_SETTINGS");
    }

    /** Android 11+: the system's own "clear all app caches?" dialog. */
    static boolean askToClearAllCaches(Activity a) {
        if (Build.VERSION.SDK_INT < 30) return false;
        try {
            a.startActivityForResult(new Intent(android.os.storage.StorageManager.ACTION_CLEAR_APP_CACHE),
                    REQUEST_CLEAR_CACHE);
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** The TV's storage screen, where caches can be cleared app by app. */
    static Intent storageScreen(Activity a) {
        Intent i = new Intent(Settings.ACTION_INTERNAL_STORAGE_SETTINGS);
        return resolves(a, i) ? i : null;
    }

    private static void explain(final Activity a, int title, int text, final Intent screen,
                                String command) {
        AlertDialog.Builder b = new AlertDialog.Builder(a)
                .setTitle(title)
                .setMessage(a.getString(text) + "\n\n" + a.getString(R.string.access_adb)
                        + "\n\nadb shell " + command)
                .setNegativeButton(R.string.close, null);
        if (screen != null && resolves(a, screen)) {
            b.setPositiveButton(R.string.open_settings, (d, w) -> open(a, screen));
        }
        b.show();
    }

    static boolean resolves(Activity a, Intent intent) {
        ResolveInfo ri = a.getPackageManager().resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY);
        return ri != null && ri.activityInfo != null && ri.activityInfo.exported;
    }

    static void open(Activity a, Intent intent) {
        try {
            a.startActivity(intent);
        } catch (ActivityNotFoundException | SecurityException ignored) {
            // The dialog already showed the ADB way.
        }
    }
}
