package com.smrnw.svcleaner;

import android.app.ActivityManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.Build;
import android.os.Environment;
import android.os.StatFs;
import android.provider.Settings;
import android.text.TextUtils;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;

/**
 * Memory figures and closing of apps that wait in the background.
 *
 * Closing goes through {@link ActivityManager#killBackgroundProcesses}: the system
 * ends only processes that are cached or in the background. Whatever is on the
 * screen, plays music in a foreground service or is persistent stays untouched, so
 * a cleaning can never stop the film the user is watching. The same app starts
 * again as usual the next time it is opened.
 */
final class Memory {

    /** Never closed whatever the settings say: the system, launchers and helpers. */
    private static final HashSet<String> ALWAYS_KEPT = new HashSet<>(Arrays.asList(
            "android",
            "com.android.systemui",
            "com.android.phone",
            "com.android.bluetooth",
            "com.android.tv",
            "com.android.tv.settings",
            "com.android.settings",
            "com.android.vending",
            "com.google.android.gms",
            "com.google.android.gsf",
            "com.google.android.tvlauncher",
            "com.google.android.apps.tv.launcherx",
            "com.google.android.katniss",
            "com.google.android.tvrecommendations",
            "com.smrnw.svlauncher"));
    private static final String[] KEPT_PREFIXES = {
            "com.android.providers.", "com.android.inputmethod.", "com.google.android.inputmethod."};

    static final class Info {
        long total;
        long avail;

        long used() {
            return Math.max(0, total - avail);
        }

        int percent() {
            return total <= 0 ? 0 : Math.round(100f * used() / total);
        }
    }

    static final class Storage {
        long total;
        long free;
    }

    private Memory() {
    }

    static Info read(Context context) {
        Info info = new Info();
        ActivityManager am = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
        if (am != null) {
            ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
            am.getMemoryInfo(mi);
            info.total = mi.totalMem;
            info.avail = mi.availMem;
        }
        return info;
    }

    static Storage storage() {
        Storage s = new Storage();
        try {
            StatFs fs = new StatFs(Environment.getDataDirectory().getPath());
            s.total = fs.getTotalBytes();
            s.free = fs.getAvailableBytes();
        } catch (RuntimeException ignored) {
            // Unknown: the screen shows nothing for it.
        }
        return s;
    }

    /**
     * Android 14 lets an app end only its own background processes, and some
     * firmwares (Xiaomi) do so on older versions, too. Through ADB it works anyway.
     */
    static boolean canCloseApps(Context context) {
        return Build.VERSION.SDK_INT < 34 || Prefs.useAdb(context);
    }

    /** Several "am kill" in one shell command: the same "background only" rule as the API. */
    static String killCommand(List<String> packages) {
        StringBuilder sb = new StringBuilder();
        for (String pkg : packages) {
            if (sb.length() > 0) sb.append(';');
            sb.append("am kill ").append(pkg);
        }
        return sb.toString();
    }

    /**
     * Packages that are never closed: the cleaner itself, the home screen, the
     * keyboard, enabled accessibility services and the system's own parts.
     */
    static HashSet<String> kept(Context context) {
        HashSet<String> kept = new HashSet<>(ALWAYS_KEPT);
        kept.add(context.getPackageName());
        PackageManager pm = context.getPackageManager();
        try {
            Intent home = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
            for (ResolveInfo ri : pm.queryIntentActivities(home, 0)) {
                kept.add(ri.activityInfo.packageName);
            }
        } catch (RuntimeException ignored) {
            // Keep what we have.
        }
        String ime = Settings.Secure.getString(context.getContentResolver(),
                Settings.Secure.DEFAULT_INPUT_METHOD);
        if (!TextUtils.isEmpty(ime)) kept.add(ime.split("/")[0]);
        String services = Settings.Secure.getString(context.getContentResolver(),
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        if (!TextUtils.isEmpty(services)) {
            for (String service : services.split(":")) {
                if (!service.isEmpty()) kept.add(service.split("/")[0]);
            }
        }
        return kept;
    }

    private static boolean keptByPrefix(String pkg) {
        for (String prefix : KEPT_PREFIXES) {
            if (pkg.startsWith(prefix)) return true;
        }
        return false;
    }

    /** A system app that was never updated: part of the firmware. */
    static boolean isFirmware(ApplicationInfo ai) {
        return (ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0
                && (ai.flags & ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) == 0;
    }

    /**
     * Apps that may be closed. With {@code forList} it is every app the user can
     * choose as an exception, running or not and excluded or not; otherwise only
     * apps that have run since they were last stopped and are not excluded.
     */
    static List<ApplicationInfo> candidates(Context context, boolean forList) {
        PackageManager pm = context.getPackageManager();
        HashSet<String> kept = kept(context);
        HashSet<String> excluded = forList ? new HashSet<>() : Prefs.excluded(context);
        boolean system = Prefs.includeSystem(context);
        ArrayList<ApplicationInfo> result = new ArrayList<>();
        List<ApplicationInfo> apps;
        try {
            apps = pm.getInstalledApplications(0);
        } catch (RuntimeException e) {
            return result; // the package service gave up; nothing to do this time
        }
        for (ApplicationInfo ai : apps) {
            String pkg = ai.packageName;
            if (kept.contains(pkg) || keptByPrefix(pkg) || excluded.contains(pkg)) continue;
            if (!ai.enabled || (ai.flags & ApplicationInfo.FLAG_PERSISTENT) != 0) continue;
            if (!system && isFirmware(ai)) continue;
            // A stopped app has no process since it was force-stopped or installed.
            if (!forList && (ai.flags & ApplicationInfo.FLAG_STOPPED) != 0) continue;
            result.add(ai);
        }
        return result;
    }

    /** Asks the system to end the package's background processes. */
    static void close(Context context, String pkg) {
        ActivityManager am = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
        if (am == null) return;
        try {
            am.killBackgroundProcesses(pkg);
        } catch (RuntimeException ignored) {
            // SecurityException on firmwares that withhold the permission: skip.
        }
    }
}
