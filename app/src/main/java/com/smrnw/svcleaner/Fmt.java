package com.smrnw.svcleaner;

import android.content.Context;
import android.text.format.DateUtils;
import android.text.format.Formatter;

import java.text.DateFormat;

/** Sizes and times in the TV's language. */
final class Fmt {

    private Fmt() {
    }

    static String size(Context context, long bytes) {
        return Formatter.formatShortFileSize(context, Math.max(0, bytes));
    }

    /** "14:05" today, a short date on other days. */
    static String when(long time) {
        return DateUtils.formatSameDayTime(time, System.currentTimeMillis(),
                DateFormat.SHORT, DateFormat.SHORT).toString();
    }

    /** "14:05" always. */
    static String clock(Context context, long time) {
        return android.text.format.DateFormat.getTimeFormat(context).format(time);
    }
}
