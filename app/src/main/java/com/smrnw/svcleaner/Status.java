package com.smrnw.svcleaner;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * The result of the last cleaning, and the short line that SV Launcher shows next
 * to its date. Every change is announced on {@link StatusProvider#URI}.
 */
final class Status {

    /** Green in SV Launcher: nothing to do. */
    static final String STATE_OK = "ok";
    /** Yellow: a cleaning would help. */
    static final String STATE_WARN = "warn";
    /** Red: memory is nearly full. */
    static final String STATE_HIGH = "high";
    /** Blue: a cleaning is running. */
    static final String STATE_CLEANING = "cleaning";

    /** From this share of used memory on, the status suggests a cleaning. */
    static final int WARN_PERCENT = 75;
    /** From this share on, memory counts as full. */
    static final int HIGH_PERCENT = 90;

    private static final String FILE = "status";
    private static final String KEY_TIME = "time";
    private static final String KEY_RAM = "ram";
    private static final String KEY_JUNK = "junk";
    private static final String KEY_APPS = "apps";
    private static final String KEY_AUTO = "auto";

    private Status() {
    }

    private static SharedPreferences sp(Context context) {
        return context.getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    static void save(Context context, Cleaner.Result r) {
        sp(context).edit()
                .putLong(KEY_TIME, r.time)
                .putLong(KEY_RAM, r.ramFreed)
                .putLong(KEY_JUNK, r.junkFreed)
                .putInt(KEY_APPS, r.apps)
                .putBoolean(KEY_AUTO, r.auto)
                .commit();
        changed(context);
    }

    /** Tells SV Launcher (and anyone watching the provider) to read the status again. */
    static void changed(Context context) {
        try {
            context.getContentResolver().notifyChange(StatusProvider.URI, null, false);
        } catch (RuntimeException ignored) {
            // No one to tell.
        }
    }

    static long lastTime(Context context) {
        return sp(context).getLong(KEY_TIME, 0);
    }

    static long lastRam(Context context) {
        return sp(context).getLong(KEY_RAM, 0);
    }

    static long lastJunk(Context context) {
        return sp(context).getLong(KEY_JUNK, 0);
    }

    static long lastFreed(Context context) {
        return lastRam(context) + lastJunk(context);
    }

    static boolean lastAuto(Context context) {
        return sp(context).getBoolean(KEY_AUTO, false);
    }

    static String state(Context context, Memory.Info info) {
        if (Cleaner.isRunning()) return STATE_CLEANING;
        int percent = info.percent();
        if (percent >= HIGH_PERCENT) return STATE_HIGH;
        return percent >= WARN_PERCENT ? STATE_WARN : STATE_OK;
    }

    /** "Cleaned 412 MB at 14:05", or that no cleaning has been done yet. */
    static String lastLine(Context context) {
        long time = lastTime(context);
        if (time == 0) return context.getString(R.string.line_never);
        long freed = lastFreed(context);
        if (freed <= 0) return context.getString(R.string.line_checked, Fmt.when(time));
        return context.getString(R.string.line_cleaned, Fmt.size(context, freed), Fmt.when(time));
    }

    /**
     * The status word for SV Launcher's top bar, matching {@link #state}; empty
     * when the user turned it off. The launcher draws the coloured dot itself.
     */
    static String launcherLine(Context context, Memory.Info info) {
        if (Prefs.launcherLine(context) == Prefs.LAUNCHER_OFF) return "";
        switch (state(context, info)) {
            case STATE_CLEANING:
                return context.getString(R.string.line_cleaning);
            case STATE_HIGH:
                return context.getString(R.string.line_high);
            case STATE_WARN:
                return context.getString(R.string.line_warn);
            default:
                return context.getString(R.string.line_ok);
        }
    }
}
