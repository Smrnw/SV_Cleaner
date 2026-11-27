package com.smrnw.svcleaner;

import android.Manifest;
import android.app.AppOpsManager;
import android.app.usage.StorageStats;
import android.app.usage.StorageStatsManager;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Environment;
import android.os.Process;
import android.os.UserHandle;

import java.io.File;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Junk on the TV's shared storage and in app caches.
 *
 * What Android lets an ordinary app do, by version:
 * <ul>
 * <li>Its own cache: always.</li>
 * <li>Files on the shared storage (thumbnails, temp files, logs, APKs, the
 *     caches apps keep in Android/data): with storage access, which is a
 *     runtime permission on Android 6-10 and "all files" access on 11+.</li>
 * <li>The caches of all apps at once: on Android 5 directly; on 11+ through a
 *     system dialog, once "all files" access is granted. Android 6-10 offer no
 *     way without root.</li>
 * </ul>
 */
final class Junk {

    static final int THUMBS = 1;
    static final int TEMP = 2;
    static final int APP_CACHE = 4;
    static final int APK = 8;
    static final int ALL = THUMBS | TEMP | APP_CACHE | APK;
    /** APK files are kept by default: some people keep their installers on purpose. */
    static final int DEFAULT = THUMBS | TEMP | APP_CACHE;
    static final int[] CATEGORIES = {THUMBS, TEMP, APP_CACHE, APK};

    private static final int MAX_DEPTH = 12;
    private static final int MAX_ENTRIES = 150_000;

    /** What a scan found, by category. Directories in {@code targets} lose their content only. */
    static final class Scan {
        final long[] bytes = new long[CATEGORIES.length];
        final int[] files = new int[CATEGORIES.length];
        @SuppressWarnings("unchecked")
        final ArrayList<File>[] targets = new ArrayList[CATEGORIES.length];
        int visited;

        Scan() {
            for (int i = 0; i < targets.length; i++) targets[i] = new ArrayList<>();
        }

        long bytes(int mask) {
            long sum = 0;
            for (int i = 0; i < CATEGORIES.length; i++) {
                if ((mask & CATEGORIES[i]) != 0) sum += bytes[i];
            }
            return sum;
        }
    }

    private Junk() {
    }

    static int index(int category) {
        for (int i = 0; i < CATEGORIES.length; i++) {
            if (CATEGORIES[i] == category) return i;
        }
        return -1;
    }

    // ------------------------------------------------------------------ access

    static boolean hasFileAccess(Context context) {
        if (Build.VERSION.SDK_INT >= 30) return Environment.isExternalStorageManager();
        if (Build.VERSION.SDK_INT >= 23) {
            return context.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                    == PackageManager.PERMISSION_GRANTED;
        }
        return true;
    }

    static boolean hasUsageAccess(Context context) {
        try {
            AppOpsManager ops = (AppOpsManager) context.getSystemService(Context.APP_OPS_SERVICE);
            int mode = ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS,
                    Process.myUid(), context.getPackageName());
            if (mode == AppOpsManager.MODE_DEFAULT && Build.VERSION.SDK_INT >= 23) {
                return context.checkSelfPermission(Manifest.permission.PACKAGE_USAGE_STATS)
                        == PackageManager.PERMISSION_GRANTED;
            }
            return mode == AppOpsManager.MODE_ALLOWED;
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** Android 11+ with "all files" access: the system dialog that clears every cache. */
    static boolean canAskToClearAllCaches(Context context) {
        return Build.VERSION.SDK_INT >= 30 && Environment.isExternalStorageManager();
    }

    /** Android 5 clears every app's cache silently. */
    static boolean canClearAllCachesSilently() {
        return Build.VERSION.SDK_INT < 23;
    }

    // -------------------------------------------------------------------- scan

    /** Walks the shared storage. Slow on big drives: background thread only. */
    static Scan scan(Context context) {
        Scan scan = new Scan();
        if (!hasFileAccess(context)) return scan;
        File root = Environment.getExternalStorageDirectory();
        if (root != null) walk(context, root, 0, scan);
        return scan;
    }

    private static void walk(Context context, File dir, int depth, Scan scan) {
        if (depth > MAX_DEPTH || scan.visited > MAX_ENTRIES) return;
        File[] list = dir.listFiles();
        if (list == null) return;
        for (File f : list) {
            scan.visited++;
            String name = f.getName();
            if (f.isDirectory()) {
                if (isLink(f)) continue;
                if (name.equals(".thumbnails") || name.equals(".thumbcache")) {
                    add(scan, THUMBS, f);
                } else if (depth == 0 && name.equals("LOST.DIR")) {
                    add(scan, TEMP, f);
                } else if (depth == 0 && name.equals("Android")) {
                    scanAppCaches(context, f, scan);
                } else {
                    walk(context, f, depth + 1, scan);
                }
            } else {
                String lower = name.toLowerCase(Locale.ROOT);
                if (lower.endsWith(".tmp") || lower.endsWith(".temp") || lower.endsWith(".log")) {
                    add(scan, TEMP, f);
                } else if (lower.endsWith(".apk")) {
                    add(scan, APK, f);
                }
            }
        }
    }

    /** Android/data/&lt;app&gt;/cache: readable on Android 10 and older only. */
    private static void scanAppCaches(Context context, File android, Scan scan) {
        File[] apps = new File(android, "data").listFiles();
        if (apps == null) return;
        for (File app : apps) {
            // Our own external cache is cleaned separately, every time.
            if (app.getName().equals(context.getPackageName())) continue;
            File cache = new File(app, "cache");
            if (cache.isDirectory()) add(scan, APP_CACHE, cache);
        }
    }

    private static void add(Scan scan, int category, File f) {
        int[] count = new int[1];
        long size = sizeOf(f, 0, count);
        if (size <= 0 && count[0] == 0) return;
        int i = index(category);
        scan.bytes[i] += size;
        scan.files[i] += Math.max(1, count[0]);
        scan.targets[i].add(f);
    }

    private static long sizeOf(File f, int depth, int[] count) {
        if (!f.isDirectory()) {
            count[0]++;
            return f.length();
        }
        if (depth > MAX_DEPTH || isLink(f)) return 0;
        File[] list = f.listFiles();
        if (list == null) return 0;
        long sum = 0;
        for (File child : list) sum += sizeOf(child, depth + 1, count);
        return sum;
    }

    private static boolean isLink(File f) {
        if (Build.VERSION.SDK_INT < 26) return false;
        try {
            return Files.isSymbolicLink(f.toPath());
        } catch (RuntimeException e) {
            return true; // unsure: leave it alone
        }
    }

    // ------------------------------------------------------------------ delete

    /** Deletes what the scan found in the categories of {@code mask}; returns bytes freed. */
    static long delete(Scan scan, int mask) {
        long freed = 0;
        for (int i = 0; i < CATEGORIES.length; i++) {
            if ((mask & CATEGORIES[i]) == 0) continue;
            for (File f : scan.targets[i]) {
                freed += f.isDirectory() ? deleteContents(f, 0) : deleteFile(f);
            }
        }
        return freed;
    }

    /** The cleaner's own caches. */
    static long deleteOwnCache(Context context) {
        long freed = deleteContents(context.getCacheDir(), 0);
        File external = context.getExternalCacheDir();
        if (external != null) freed += deleteContents(external, 0);
        return freed;
    }

    private static long deleteContents(File dir, int depth) {
        if (dir == null || depth > MAX_DEPTH || isLink(dir)) return 0;
        File[] list = dir.listFiles();
        if (list == null) return 0;
        long freed = 0;
        for (File f : list) {
            if (f.isDirectory() && !isLink(f)) {
                freed += deleteContents(f, depth + 1);
                f.delete(); // fails if something was left inside, which is fine
            } else {
                freed += deleteFile(f);
            }
        }
        return freed;
    }

    private static long deleteFile(File f) {
        long size = f.length();
        return f.delete() ? size : 0;
    }

    // ------------------------------------------------------------- app caches

    /** Sum of every app's cache, or -1 without usage access (Android 8+ only). */
    static long appCacheBytes(Context context) {
        if (Build.VERSION.SDK_INT < 26 || !hasUsageAccess(context)) return -1;
        StorageStatsManager ssm = context.getSystemService(StorageStatsManager.class);
        if (ssm == null) return -1;
        UserHandle user = Process.myUserHandle();
        long sum = 0;
        List<ApplicationInfo> apps;
        try {
            apps = context.getPackageManager().getInstalledApplications(0);
        } catch (RuntimeException e) {
            return -1;
        }
        for (ApplicationInfo ai : apps) {
            try {
                StorageStats stats = ssm.queryStatsForPackage(ai.storageUuid, ai.packageName, user);
                sum += stats.getCacheBytes();
            } catch (Exception ignored) {
                // Package went away or is on an unmounted drive.
            }
        }
        return sum;
    }

    /**
     * Android 5: asks the package manager to free "all" space, which empties
     * every app's cache. Returns the bytes freed on the data partition.
     */
    static long clearAllCachesSilently(Context context) {
        if (!canClearAllCachesSilently()) return 0;
        long before = Memory.storage().free;
        try {
            // A hidden method of the package manager, public before Android 6.
            Class<?> observer = Class.forName("android.content.pm.IPackageDataObserver");
            Method m = PackageManager.class.getMethod("freeStorageAndNotify", long.class, observer);
            m.invoke(context.getPackageManager(), Long.MAX_VALUE - 1, null);
            Thread.sleep(1500); // the work is asynchronous
        } catch (Throwable ignored) {
            return 0;
        }
        return Math.max(0, Memory.storage().free - before);
    }
}
