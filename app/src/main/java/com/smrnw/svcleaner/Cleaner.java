package com.smrnw.svcleaner;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.SystemClock;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/** One cleaning run: closing background apps, then junk. One run at a time. */
final class Cleaner {

    static final int MEMORY = 1;
    static final int JUNK = 2;
    static final int FULL = MEMORY | JUNK;

    /** A short pause per app when the user watches: the progress can be read. */
    private static final long PACE_MS = 45;
    /** The system frees memory a moment after the processes are gone. */
    private static final long SETTLE_MS = 3000;
    private static final long SAMPLE_MS = 300;
    /** Packages per "am kill" shell command. */
    private static final int ADB_BATCH = 4;
    /** A run never waits for the "Allow debugging?" answer: that is asked in the settings. */
    private static final int ADB_AUTH_MS = 3000;

    interface Listener {
        /** {@code total} is 0 while the step has no count (the junk search). */
        void onProgress(CharSequence what, int done, int total);

        void onDone(Result result);
    }

    static final class Result {
        int what;
        boolean auto;
        long time;
        /** Apps asked to close. */
        int apps;
        long ramFreed;
        long junkFreed;
        /** Closing other apps is not allowed here and ADB is off. */
        boolean memorySkipped;
        /** ADB mode is on but the TV refused the connection; the app API was used. */
        boolean adbFailed;

        long freed() {
            return ramFreed + junkFreed;
        }
    }

    private static final AtomicBoolean RUNNING = new AtomicBoolean();

    private Cleaner() {
    }

    static boolean isRunning() {
        return RUNNING.get();
    }

    /**
     * Starts a run in the background. Returns false if one is going already. The
     * listener, if any, is called on the main thread.
     */
    static boolean start(Context context, final int what, final int junkMask, final boolean auto,
                         final Listener listener) {
        if (!RUNNING.compareAndSet(false, true)) return false;
        final Context app = context.getApplicationContext();
        Status.changed(app);
        Worker.clean(() -> {
            Result result = null;
            try {
                result = run(app, what, junkMask, auto, listener);
            } finally {
                RUNNING.set(false);
                if (result != null) {
                    Status.save(app, result);
                } else {
                    Status.changed(app);
                }
            }
            final Result done = result;
            if (listener != null) Worker.MAIN.post(() -> listener.onDone(done));
        });
        return true;
    }

    private static Result run(Context app, int what, int junkMask, boolean auto, Listener listener) {
        Result r = new Result();
        r.what = what;
        r.auto = auto;

        boolean adb = Prefs.useAdb(app);

        if ((what & MEMORY) != 0) {
            if (!Memory.canCloseApps(app)) {
                r.memorySkipped = true;
            } else {
                long before = Memory.read(app).avail;
                List<ApplicationInfo> apps = Memory.candidates(app, false);
                PackageManager pm = app.getPackageManager();
                int total = apps.size();
                ArrayList<String> batch = new ArrayList<>(ADB_BATCH);
                for (int i = 0; i < total; i++) {
                    ApplicationInfo ai = apps.get(i);
                    if (listener != null) progress(listener, ai.loadLabel(pm), i, total);
                    if (adb) {
                        batch.add(ai.packageName);
                        if (batch.size() == ADB_BATCH || i == total - 1) {
                            if (!closeOverAdb(app, batch)) {
                                adb = false; // fall back for the rest of the run
                                r.adbFailed = true;
                                for (String pkg : batch) Memory.close(app, pkg);
                            }
                            batch.clear();
                        }
                    } else {
                        Memory.close(app, ai.packageName);
                    }
                    if (!auto) SystemClock.sleep(PACE_MS);
                }
                r.apps = total;
                if (listener != null) progress(listener, app.getText(R.string.progress_settle), total, total);
                r.ramFreed = Math.max(0, settledAvail(app) - before);
            }
        }

        if ((what & JUNK) != 0) {
            if (listener != null) progress(listener, app.getText(R.string.progress_junk), 0, 0);
            r.junkFreed += Junk.deleteOwnCache(app);
            if (junkMask != 0 && Junk.hasFileAccess(app)) {
                r.junkFreed += Junk.delete(Junk.scan(app), junkMask);
            }
            if (Junk.canClearAllCachesSilently()) {
                r.junkFreed += Junk.clearAllCachesSilently(app);
            } else if (adb) {
                // The shell may empty every app's cache on any Android version.
                long free = Memory.storage().free;
                try {
                    AdbShell.run(app, "pm trim-caches 1000G", ADB_AUTH_MS);
                    r.junkFreed += Math.max(0, Memory.storage().free - free);
                } catch (IOException e) {
                    r.adbFailed = true;
                }
            }
        }

        r.time = System.currentTimeMillis();
        return r;
    }

    private static boolean closeOverAdb(Context app, List<String> packages) {
        try {
            AdbShell.run(app, Memory.killCommand(packages), ADB_AUTH_MS);
            return true;
        } catch (IOException e) {
            android.util.Log.w("SVCleaner", "adb kill failed", e);
            return false;
        }
    }

    /**
     * The system hands freed memory back a moment after the processes are gone,
     * and not all at once: the best of several samples over a few seconds.
     */
    private static long settledAvail(Context app) {
        long best = 0;
        long end = SystemClock.elapsedRealtime() + SETTLE_MS;
        while (true) {
            best = Math.max(best, Memory.read(app).avail);
            if (SystemClock.elapsedRealtime() >= end) return best;
            SystemClock.sleep(SAMPLE_MS);
        }
    }

    private static void progress(final Listener l, final CharSequence what, final int done, final int total) {
        Worker.MAIN.post(() -> l.onProgress(what, done, total));
    }
}
