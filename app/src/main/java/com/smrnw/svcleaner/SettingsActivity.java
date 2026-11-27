package com.smrnw.svcleaner;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;

/**
 * Settings: a panel docked to the right edge, the same as in SV Launcher. One
 * page of rows in groups; every row shows its state under its title.
 */
public final class SettingsActivity extends Activity {

    private static final String LAUNCHER = "com.smrnw.svlauncher";

    private ViewGroup rows;
    /** Focusable rows in screen order; the focus is restored by index. */
    private final ArrayList<View> focusables = new ArrayList<>();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().setLayout(getResources().getDimensionPixelSize(R.dimen.side_panel_width),
                ViewGroup.LayoutParams.MATCH_PARENT);
        getWindow().setGravity(Gravity.END);
        setContentView(R.layout.settings);
        rows = findViewById(R.id.rows);
    }

    @Override
    protected void onResume() {
        super.onResume();
        // Also picks up accesses granted on system screens opened from here.
        build(focusedRow());
    }

    @Override
    public void finish() {
        super.finish();
        overridePendingTransition(0, R.anim.panel_out);
    }

    private int focusedRow() {
        return Math.max(focusables.indexOf(getCurrentFocus()), 0);
    }

    private void refresh() {
        build(focusedRow());
    }

    private void build(int focus) {
        rows.removeViews(1, rows.getChildCount() - 1); // index 0 is the header
        focusables.clear();

        addSection(R.string.section_auto);
        addRow(R.drawable.ic_schedule, R.string.row_interval,
                getResources().getStringArray(R.array.intervals)[Prefs.interval(this)], v -> chooseInterval());
        if (Prefs.intervalHours(this) > 0) {
            addRow(0, R.string.row_threshold, thresholdState(), v -> chooseThreshold());
            addRow(0, R.string.row_auto_junk, onOff(Prefs.autoJunk(this)), v -> {
                Prefs.setAutoJunk(this, !Prefs.autoJunk(this));
                refresh();
            });
            addRow(0, R.string.row_toast, onOff(Prefs.autoToast(this)), v -> {
                Prefs.setAutoToast(this, !Prefs.autoToast(this));
                refresh();
            });
        }

        addSection(R.string.section_clean);
        addRow(R.drawable.ic_key, R.string.row_adb, getText(Prefs.useAdb(this) ? R.string.adb_on : R.string.adb_off),
                v -> toggleAdb());
        addRow(R.drawable.ic_shield, R.string.row_exclusions, exclusionsState(),
                v -> Exclusions.show(this, this::refresh));
        addRow(R.drawable.ic_memory, R.string.row_system,
                getText(Prefs.includeSystem(this) ? R.string.system_on : R.string.system_off),
                v -> toggleSystem());
        addRow(R.drawable.ic_junk, R.string.row_junk, junkState(), v -> chooseJunk());
        final Intent storage = Access.storageScreen(this);
        if (storage != null) {
            addRow(R.drawable.ic_storage, R.string.row_storage, getText(R.string.storage_summary),
                    v -> Access.open(this, storage));
        }

        addSection(R.string.section_speed);
        addRow(R.drawable.ic_speed, R.string.row_animations, animationState(), v -> chooseAnimations());

        addSection(R.string.section_launcher);
        addRow(R.drawable.ic_tv, R.string.row_launcher, launcherState(), v -> chooseLauncherLine());

        addSection(R.string.section_access);
        addRow(R.drawable.ic_folder, R.string.row_files, granted(Junk.hasFileAccess(this)),
                v -> Access.requestFiles(this));
        if (android.os.Build.VERSION.SDK_INT >= 26) {
            addRow(R.drawable.ic_info, R.string.row_usage, granted(Junk.hasUsageAccess(this)),
                    v -> Access.requestUsage(this));
        }
        addRow(R.drawable.ic_key, R.string.row_secure, granted(Speed.canChange(this)),
                v -> Access.requestSecureSettings(this));

        addSection(R.string.section_about);
        addRow(0, R.string.row_version, versionName(), null);

        if (!focusables.isEmpty()) {
            focusables.get(Math.max(0, Math.min(focus, focusables.size() - 1))).requestFocus();
        }
    }

    // ------------------------------------------------------------------- rows

    private void addRow(int icon, int titleRes, CharSequence summary, View.OnClickListener onClick) {
        View row = getLayoutInflater().inflate(R.layout.settings_row, rows, false);
        // Rows without an icon keep its room, so every title starts at one line.
        ImageView iconView = row.findViewById(R.id.row_icon);
        if (icon != 0) iconView.setImageResource(icon);
        iconView.setVisibility(icon != 0 ? View.VISIBLE : View.INVISIBLE);
        ((TextView) row.findViewById(R.id.row_title)).setText(titleRes);
        TextView summaryView = row.findViewById(R.id.row_summary);
        summaryView.setText(summary);
        summaryView.setVisibility(TextUtils.isEmpty(summary) ? View.GONE : View.VISIBLE);
        if (onClick != null) row.setOnClickListener(onClick);
        rows.addView(row);
        focusables.add(row);
    }

    private void addSection(int titleRes) {
        TextView section = (TextView) getLayoutInflater().inflate(R.layout.settings_section, rows, false);
        section.setText(titleRes);
        rows.addView(section);
    }

    private CharSequence onOff(boolean on) {
        return getText(on ? R.string.on : R.string.off);
    }

    private CharSequence granted(boolean on) {
        return getText(on ? R.string.granted : R.string.not_granted);
    }

    // ----------------------------------------------------------------- states

    private CharSequence thresholdState() {
        return getResources().getStringArray(R.array.thresholds)[Prefs.threshold(this)];
    }

    private CharSequence exclusionsState() {
        int n = Prefs.excluded(this).size();
        return n == 0 ? getText(R.string.exclusions_off)
                : getResources().getQuantityString(R.plurals.apps_count, n, n);
    }

    private CharSequence junkState() {
        int mask = Prefs.junkMask(this);
        if (mask == 0) return getText(R.string.off);
        String[] names = getResources().getStringArray(R.array.junk_categories);
        ArrayList<String> on = new ArrayList<>(names.length);
        for (int i = 0; i < Junk.CATEGORIES.length; i++) {
            if ((mask & Junk.CATEGORIES[i]) != 0) on.add(names[i]);
        }
        return TextUtils.join(", ", on);
    }

    private CharSequence animationState() {
        String level = getResources().getStringArray(R.array.speed_levels)[Speed.level(this)];
        return Speed.canChange(this) ? level : level + " · " + getString(R.string.needs_adb);
    }

    private CharSequence launcherState() {
        String mode = getResources().getStringArray(R.array.launcher_modes)[Prefs.launcherLine(this)];
        return launcherInstalled() ? mode : getString(R.string.launcher_missing);
    }

    private boolean launcherInstalled() {
        try {
            getPackageManager().getPackageInfo(LAUNCHER, 0);
            return true;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    private String versionName() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (PackageManager.NameNotFoundException e) {
            return "";
        }
    }

    // ---------------------------------------------------------------- choices

    private void chooseInterval() {
        single(R.string.interval_dialog, R.array.intervals, Prefs.interval(this), which -> {
            Prefs.setInterval(this, which);
            AutoClean.schedule(this);
        });
    }

    private void chooseThreshold() {
        single(R.string.threshold_dialog, R.array.thresholds, Prefs.threshold(this),
                which -> Prefs.setThreshold(this, which));
    }

    private void chooseLauncherLine() {
        single(R.string.launcher_dialog, R.array.launcher_modes, Prefs.launcherLine(this), which -> {
            Prefs.setLauncherLine(this, which);
            Status.changed(this);
        });
    }

    private void chooseAnimations() {
        if (!Speed.canChange(this)) {
            Access.requestSecureSettings(this);
            return;
        }
        single(R.string.speed_dialog, R.array.speed_levels, Speed.level(this), which -> {
            if (!Speed.set(this, which)) {
                Toast.makeText(this, R.string.speed_failed, Toast.LENGTH_LONG).show();
            }
        });
    }

    private void chooseJunk() {
        final boolean[] on = new boolean[Junk.CATEGORIES.length];
        int mask = Prefs.junkMask(this);
        for (int i = 0; i < on.length; i++) on[i] = (mask & Junk.CATEGORIES[i]) != 0;
        new AlertDialog.Builder(this)
                .setTitle(R.string.junk_categories_dialog)
                .setMultiChoiceItems(R.array.junk_categories, on, (d, which, checked) -> on[which] = checked)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(android.R.string.ok, (d, w) -> {
                    int chosen = 0;
                    for (int i = 0; i < on.length; i++) {
                        if (on[i]) chosen |= Junk.CATEGORIES[i];
                    }
                    Prefs.setJunkMask(this, chosen);
                    refresh();
                })
                .show();
    }

    /**
     * Deep cleaning: connects to the TV's own ADB once while the user is here, so
     * that the "Allow debugging?" question is answered now and not in the middle of
     * an automatic cleaning.
     */
    private void toggleAdb() {
        if (Prefs.useAdb(this)) {
            Prefs.setUseAdb(this, false);
            refresh();
            return;
        }
        Toast.makeText(this, R.string.adb_connecting, Toast.LENGTH_LONG).show();
        Worker.bg(() -> {
            int failure = 0;
            try {
                // With the shell at hand, the optional accesses are given right
                // away, so the user needs no computer for them. Commands that do not
                // apply to this Android version just fail quietly.
                String pkg = getPackageName();
                String out = AdbShell.run(this,
                        "appops set --uid " + pkg + " MANAGE_EXTERNAL_STORAGE allow 2>/dev/null;"
                                + "pm grant " + pkg + " android.permission.READ_EXTERNAL_STORAGE 2>/dev/null;"
                                + "pm grant " + pkg + " android.permission.WRITE_EXTERNAL_STORAGE 2>/dev/null;"
                                + "appops set " + pkg + " GET_USAGE_STATS allow 2>/dev/null;"
                                + "pm grant " + pkg + " android.permission.WRITE_SECURE_SETTINGS 2>/dev/null;"
                                + "echo ok", 60_000);
                if (!out.trim().endsWith("ok")) failure = AdbShell.Failure.BROKEN;
            } catch (AdbShell.Failure f) {
                failure = f.reason;
            } catch (java.io.IOException e) {
                failure = AdbShell.Failure.BROKEN;
            }
            final int reason = failure;
            Worker.MAIN.post(() -> {
                if (isFinishing()) return;
                if (reason == 0) {
                    Prefs.setUseAdb(this, true);
                    Toast.makeText(this, R.string.adb_ready, Toast.LENGTH_LONG).show();
                    refresh();
                    return;
                }
                int text = reason == AdbShell.Failure.NO_PORT ? R.string.adb_no_port
                        : reason == AdbShell.Failure.REJECTED ? R.string.adb_rejected
                        : reason == AdbShell.Failure.TLS ? R.string.adb_tls
                        : R.string.adb_broken;
                new AlertDialog.Builder(this)
                        .setTitle(R.string.row_adb)
                        .setMessage(text)
                        .setPositiveButton(android.R.string.ok, null)
                        .show();
            });
        });
    }

    private void toggleSystem() {
        if (Prefs.includeSystem(this)) {
            Prefs.setIncludeSystem(this, false);
            refresh();
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle(R.string.row_system)
                .setMessage(R.string.system_warning)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.system_on, (d, w) -> {
                    Prefs.setIncludeSystem(this, true);
                    refresh();
                })
                .show();
    }

    private interface Choice {
        void chosen(int which);
    }

    private void single(int titleRes, int itemsRes, int checked, final Choice choice) {
        new AlertDialog.Builder(this)
                .setTitle(titleRes)
                .setSingleChoiceItems(itemsRes, checked, (d, which) -> {
                    choice.chosen(which);
                    d.dismiss();
                    refresh();
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }
}
