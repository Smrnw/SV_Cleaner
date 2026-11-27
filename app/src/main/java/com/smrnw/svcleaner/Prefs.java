package com.smrnw.svcleaner;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.HashSet;
import java.util.Set;

/** Everything the cleaner remembers between runs. */
final class Prefs {

    /** Hours between automatic cleanings; 0 is off. */
    static final int[] INTERVAL_HOURS = {0, 1, 3, 6, 12, 24};
    /** Automatic cleaning runs only above this share of used memory; 0 is always. */
    static final int[] THRESHOLDS = {0, 60, 70, 80};

    /** Whether SV Launcher shows the status next to the date. */
    static final int LAUNCHER_SHOW = 0;
    static final int LAUNCHER_OFF = 1;

    private static final String FILE = "cleaner";
    private static final String KEY_INTERVAL = "interval";
    private static final String KEY_THRESHOLD = "threshold";
    private static final String KEY_AUTO_JUNK = "auto_junk";
    private static final String KEY_AUTO_TOAST = "auto_toast";
    private static final String KEY_SYSTEM = "include_system";
    private static final String KEY_EXCLUDED = "excluded";
    private static final String KEY_JUNK = "junk_mask";
    private static final String KEY_LAUNCHER = "launcher_line";
    private static final String KEY_ADB = "use_adb";

    private Prefs() {
    }

    private static SharedPreferences sp(Context context) {
        return context.getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    /** Index into {@link #INTERVAL_HOURS}; every 3 hours by default. */
    static int interval(Context context) {
        return clamp(sp(context).getInt(KEY_INTERVAL, 2), INTERVAL_HOURS.length);
    }

    static void setInterval(Context context, int index) {
        sp(context).edit().putInt(KEY_INTERVAL, index).apply();
    }

    static int intervalHours(Context context) {
        return INTERVAL_HOURS[interval(context)];
    }

    /** Index into {@link #THRESHOLDS}; above 70% by default. */
    static int threshold(Context context) {
        return clamp(sp(context).getInt(KEY_THRESHOLD, 2), THRESHOLDS.length);
    }

    static void setThreshold(Context context, int index) {
        sp(context).edit().putInt(KEY_THRESHOLD, index).apply();
    }

    static boolean autoJunk(Context context) {
        return sp(context).getBoolean(KEY_AUTO_JUNK, true);
    }

    static void setAutoJunk(Context context, boolean on) {
        sp(context).edit().putBoolean(KEY_AUTO_JUNK, on).apply();
    }

    static boolean autoToast(Context context) {
        return sp(context).getBoolean(KEY_AUTO_TOAST, false);
    }

    static void setAutoToast(Context context, boolean on) {
        sp(context).edit().putBoolean(KEY_AUTO_TOAST, on).apply();
    }

    /** Whether preinstalled apps that were never updated are closed, too. */
    static boolean includeSystem(Context context) {
        return sp(context).getBoolean(KEY_SYSTEM, false);
    }

    static void setIncludeSystem(Context context, boolean on) {
        sp(context).edit().putBoolean(KEY_SYSTEM, on).apply();
    }

    /** Packages the user never wants closed. */
    static HashSet<String> excluded(Context context) {
        // The stored set must not be changed in place: hand out a copy.
        Set<String> stored = sp(context).getStringSet(KEY_EXCLUDED, null);
        return stored == null ? new HashSet<>() : new HashSet<>(stored);
    }

    static void setExcluded(Context context, Set<String> packages) {
        sp(context).edit().putStringSet(KEY_EXCLUDED, new HashSet<>(packages)).apply();
    }

    /** {@link Junk} categories that count as junk. */
    static int junkMask(Context context) {
        return sp(context).getInt(KEY_JUNK, Junk.DEFAULT) & Junk.ALL;
    }

    static void setJunkMask(Context context, int mask) {
        sp(context).edit().putInt(KEY_JUNK, mask & Junk.ALL).apply();
    }

    static int launcherLine(Context context) {
        return clamp(sp(context).getInt(KEY_LAUNCHER, LAUNCHER_SHOW), 2);
    }

    static void setLauncherLine(Context context, int mode) {
        sp(context).edit().putInt(KEY_LAUNCHER, mode).apply();
    }

    /** Deep cleaning through the TV's own ADB (see {@link AdbShell}). */
    static boolean useAdb(Context context) {
        return sp(context).getBoolean(KEY_ADB, false);
    }

    static void setUseAdb(Context context, boolean on) {
        sp(context).edit().putBoolean(KEY_ADB, on).apply();
    }

    private static int clamp(int index, int size) {
        return index < 0 || index >= size ? 0 : index;
    }
}
