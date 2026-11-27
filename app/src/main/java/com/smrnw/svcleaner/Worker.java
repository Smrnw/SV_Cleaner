package com.smrnw.svcleaner;

import android.os.Handler;
import android.os.Looper;
import android.os.Process;

import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * Two single background threads, as in SV Launcher: one for the cleaning itself,
 * one for quick reads (memory figures, app lists, the junk scan). Both exit after
 * a few seconds of inactivity, so an idle app keeps no extra threads alive.
 */
final class Worker {

    static final Handler MAIN = new Handler(Looper.getMainLooper());

    private static final ThreadPoolExecutor CLEAN = pool("svc-clean");
    private static final ThreadPoolExecutor BG = pool("svc-bg");

    private Worker() {
    }

    /** The cleaning run: one at a time, in order. */
    static void clean(Runnable r) {
        CLEAN.execute(r);
    }

    /** Short reads for the screen. */
    static void bg(Runnable r) {
        BG.execute(r);
    }

    private static ThreadPoolExecutor pool(final String name) {
        ThreadPoolExecutor p = new ThreadPoolExecutor(1, 1, 5, TimeUnit.SECONDS,
                new LinkedBlockingQueue<Runnable>(), r -> new Thread(() -> {
                    Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND);
                    r.run();
                }, name));
        p.allowCoreThreadTimeOut(true);
        return p;
    }
}
