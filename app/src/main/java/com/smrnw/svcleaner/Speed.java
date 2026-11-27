package com.smrnw.svcleaner;

import android.Manifest;
import android.content.ContentResolver;
import android.content.Context;
import android.content.pm.PackageManager;
import android.provider.Settings;

/**
 * Faster interface: the three animation scales of the developer options. Writing
 * them needs WRITE_SECURE_SETTINGS, which only ADB can grant (one command, once).
 */
final class Speed {

    /** Normal, fast (half the time), off. */
    static final float[] LEVELS = {1f, 0.5f, 0f};

    private static final String[] KEYS = {
            Settings.Global.WINDOW_ANIMATION_SCALE,
            Settings.Global.TRANSITION_ANIMATION_SCALE,
            Settings.Global.ANIMATOR_DURATION_SCALE,
    };

    private Speed() {
    }

    static boolean canChange(Context context) {
        return context.checkCallingOrSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS)
                == PackageManager.PERMISSION_GRANTED;
    }

    /** Index into {@link #LEVELS} closest to what the TV uses now. */
    static int level(Context context) {
        float now = Settings.Global.getFloat(context.getContentResolver(),
                Settings.Global.ANIMATOR_DURATION_SCALE, 1f);
        int best = 0;
        for (int i = 1; i < LEVELS.length; i++) {
            if (Math.abs(LEVELS[i] - now) < Math.abs(LEVELS[best] - now)) best = i;
        }
        return best;
    }

    static boolean set(Context context, int level) {
        ContentResolver cr = context.getContentResolver();
        try {
            for (String key : KEYS) Settings.Global.putFloat(cr, key, LEVELS[level]);
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }
}
