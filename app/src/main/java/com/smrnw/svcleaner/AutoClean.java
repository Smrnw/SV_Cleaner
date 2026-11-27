package com.smrnw.svcleaner;

import android.app.job.JobInfo;
import android.app.job.JobScheduler;
import android.content.ComponentName;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;

/**
 * The schedule of automatic cleanings, kept by the system's JobScheduler: it
 * survives restarts and costs nothing between runs.
 */
final class AutoClean {

    private static final int JOB_ID = 1;
    private static final long HOUR_MS = 60 * 60 * 1000L;
    private static final long MAX_FLEX_MS = 30 * 60 * 1000L;

    private static final String FILE = "auto";
    /** When the current interval was set up. */
    private static final String KEY_FROM = "from";
    /** When the job last ran, whether it cleaned or found nothing to do. */
    private static final String KEY_LAST_RUN = "last_run";

    private AutoClean() {
    }

    private static SharedPreferences sp(Context context) {
        return context.getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    /** Brings the job in line with the settings. Cheap when nothing changed. */
    static void schedule(Context context) {
        JobScheduler js = (JobScheduler) context.getSystemService(Context.JOB_SCHEDULER_SERVICE);
        if (js == null) return;
        int hours = Prefs.intervalHours(context);
        if (hours == 0) {
            js.cancel(JOB_ID);
            Status.changed(context);
            return;
        }
        long period = hours * HOUR_MS;
        JobInfo pending = pending(js);
        if (pending != null && pending.isPeriodic() && pending.getIntervalMillis() == period) return;

        JobInfo.Builder b = new JobInfo.Builder(JOB_ID, new ComponentName(context, AutoCleanJob.class))
                .setPersisted(true);
        if (Build.VERSION.SDK_INT >= 24) {
            b.setPeriodic(period, Math.min(period / 4, MAX_FLEX_MS));
        } else {
            b.setPeriodic(period);
        }
        try {
            js.schedule(b.build());
            sp(context).edit().putLong(KEY_FROM, System.currentTimeMillis()).apply();
        } catch (RuntimeException ignored) {
            // Some firmwares limit jobs; the next start of the app tries again.
        }
        Status.changed(context);
    }

    private static JobInfo pending(JobScheduler js) {
        try {
            if (Build.VERSION.SDK_INT >= 24) return js.getPendingJob(JOB_ID);
            for (JobInfo job : js.getAllPendingJobs()) {
                if (job.getId() == JOB_ID) return job;
            }
        } catch (RuntimeException ignored) {
            // Treat as not scheduled.
        }
        return null;
    }

    static void ran(Context context) {
        sp(context).edit().putLong(KEY_LAST_RUN, System.currentTimeMillis()).apply();
    }

    /** About when the next automatic cleaning runs; 0 when it is off. */
    static long next(Context context) {
        int hours = Prefs.intervalHours(context);
        if (hours == 0) return 0;
        long period = hours * HOUR_MS;
        long base = Math.max(sp(context).getLong(KEY_FROM, 0), sp(context).getLong(KEY_LAST_RUN, 0));
        if (base == 0) return 0;
        long next = base + period;
        // Missed while the TV was off: it runs soon after it wakes up.
        long now = System.currentTimeMillis();
        while (next < now) next += period;
        return next;
    }
}
