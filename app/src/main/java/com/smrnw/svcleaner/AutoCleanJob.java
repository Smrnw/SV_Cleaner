package com.smrnw.svcleaner;

import android.app.job.JobParameters;
import android.app.job.JobService;
import android.content.Context;
import android.widget.Toast;

/**
 * The automatic cleaning. Memory is cleaned only above the user's threshold, junk
 * every time if allowed. Whatever is on the screen keeps running: the system ends
 * background processes only (see {@link Memory}).
 */
public final class AutoCleanJob extends JobService {

    @Override
    public boolean onStartJob(final JobParameters params) {
        final Context app = getApplicationContext();
        AutoClean.ran(app);
        int threshold = Prefs.THRESHOLDS[Prefs.threshold(app)];
        boolean memory = Memory.canCloseApps(app)
                && (threshold == 0 || Memory.read(app).percent() >= threshold);
        boolean junk = Prefs.autoJunk(app);
        int what = (memory ? Cleaner.MEMORY : 0) | (junk ? Cleaner.JUNK : 0);
        if (what == 0) {
            Status.changed(app); // the "next cleaning" time moved on
            return false;
        }
        boolean started = Cleaner.start(app, what, Prefs.junkMask(app), true, new Cleaner.Listener() {
            @Override
            public void onProgress(CharSequence label, int done, int total) {
            }

            @Override
            public void onDone(Cleaner.Result result) {
                if (result != null && Prefs.autoToast(app) && result.freed() > 0) {
                    Toast.makeText(app, app.getString(R.string.toast_auto,
                            Fmt.size(app, result.freed())), Toast.LENGTH_LONG).show();
                }
                jobFinished(params, false);
            }
        });
        return started;
    }

    @Override
    public boolean onStopJob(JobParameters params) {
        // The run finishes on its own; the next one comes with the next period.
        return false;
    }
}
