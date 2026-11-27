package com.smrnw.svcleaner;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;

import java.text.Collator;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;

/** The list of apps that are never closed, as a dialog with check boxes. */
final class Exclusions {

    private Exclusions() {
    }

    static void show(final Activity a, final Runnable onChange) {
        Worker.bg(() -> {
            PackageManager pm = a.getPackageManager();
            List<ApplicationInfo> apps = Memory.candidates(a, true);
            final ArrayList<String[]> items = new ArrayList<>(apps.size()); // {label, package}
            for (ApplicationInfo ai : apps) {
                items.add(new String[]{ai.loadLabel(pm).toString(), ai.packageName});
            }
            final Collator collator = Collator.getInstance();
            Collections.sort(items, (x, y) -> collator.compare(x[0], y[0]));
            Worker.MAIN.post(() -> {
                if (a.isFinishing()) return;
                if (items.isEmpty()) {
                    new AlertDialog.Builder(a)
                            .setTitle(R.string.exclusions_title)
                            .setMessage(R.string.exclusions_none)
                            .setPositiveButton(android.R.string.ok, null)
                            .show();
                    return;
                }
                final HashSet<String> excluded = Prefs.excluded(a);
                CharSequence[] labels = new CharSequence[items.size()];
                boolean[] checked = new boolean[items.size()];
                for (int i = 0; i < items.size(); i++) {
                    labels[i] = items.get(i)[0];
                    checked[i] = excluded.contains(items.get(i)[1]);
                }
                new AlertDialog.Builder(a)
                        .setTitle(R.string.exclusions_dialog)
                        .setMultiChoiceItems(labels, checked, (d, which, on) -> {
                            if (on) {
                                excluded.add(items.get(which)[1]);
                            } else {
                                excluded.remove(items.get(which)[1]);
                            }
                        })
                        .setNegativeButton(android.R.string.cancel, null)
                        .setPositiveButton(android.R.string.ok, (d, w) -> {
                            // Apps uninstalled meanwhile drop out of the list.
                            HashSet<String> keep = new HashSet<>();
                            for (String[] item : items) {
                                if (excluded.contains(item[1])) keep.add(item[1]);
                            }
                            Prefs.setExcluded(a, keep);
                            if (onChange != null) onChange.run();
                        })
                        .show();
            });
        });
    }
}
