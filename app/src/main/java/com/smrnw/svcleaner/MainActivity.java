package com.smrnw.svcleaner;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;

/**
 * The main screen: memory gauge, the "Clean up" button and four tiles (memory
 * only, junk, automatic cleaning, exceptions). Laid out like the SV Launcher home.
 */
public final class MainActivity extends Activity {

    static final String ACTION_CLEAN = "com.smrnw.svcleaner.action.CLEAN";

    private static final long TICK_MS = 3000L;
    /** How long the result stays in the ring before it shows memory again. */
    private static final long RESULT_MS = 2500L;

    private RingView ring;
    private TextView title;
    private TextView details;
    private TextView progress;
    private TextView cleanButton;
    private TextView memorySummary;
    private TextView junkSummary;
    private TextView autoSummary;
    private TextView exclusionsSummary;

    private boolean started;
    private boolean cleaning;
    /** Until this time the ring keeps the result of the last cleaning. */
    private long holdResultUntil;

    private Junk.Scan scan;
    private long appCache = -1;
    private boolean scanning;
    /** The user also chose "caches of all apps": asked for after the cleaning. */
    private boolean askSystemCache;

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            refreshMemory(true);
            Worker.MAIN.postDelayed(this, TICK_MS);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.main);
        ring = findViewById(R.id.ring);
        title = findViewById(R.id.title);
        details = findViewById(R.id.details);
        progress = findViewById(R.id.progress);
        cleanButton = findViewById(R.id.clean);
        cleanButton.setOnClickListener(v -> startClean(Cleaner.FULL));
        findViewById(R.id.settings).setOnClickListener(v ->
                startActivity(new Intent(this, SettingsActivity.class)));
        buildTiles();
        cleanButton.requestFocus();
        if (savedInstanceState == null) handleIntent(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleIntent(intent);
    }

    private void handleIntent(Intent intent) {
        if (intent != null && ACTION_CLEAN.equals(intent.getAction())) {
            cleanButton.post(() -> startClean(Cleaner.FULL));
        }
    }

    @Override
    protected void onStart() {
        super.onStart();
        started = true;
        // Settings may have changed in the panel.
        AutoClean.schedule(this);
        if (Cleaner.isRunning() && !cleaning) showBusyElsewhere();
        refreshMemory(false);
        refreshTiles();
        scanJunk();
        Worker.MAIN.postDelayed(tick, TICK_MS);
    }

    @Override
    protected void onStop() {
        super.onStop();
        started = false;
        Worker.MAIN.removeCallbacks(tick);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        if (requestCode == Access.REQUEST_STORAGE) {
            refreshTiles();
            scanJunk();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        if (requestCode == Access.REQUEST_CLEAR_CACHE) {
            if (resultCode == RESULT_OK) progress.setText(R.string.cache_cleared);
            scanJunk();
        }
    }

    // ------------------------------------------------------------------- tiles

    private void buildTiles() {
        LinearLayout tiles = findViewById(R.id.tiles);
        int gap = getResources().getDimensionPixelSize(R.dimen.tile_gap);
        memorySummary = addTile(tiles, gap, R.drawable.ic_memory, R.string.tile_memory,
                v -> startClean(Cleaner.MEMORY));
        junkSummary = addTile(tiles, gap, R.drawable.ic_junk, R.string.tile_junk, v -> showJunk());
        autoSummary = addTile(tiles, gap, R.drawable.ic_schedule, R.string.tile_auto,
                v -> chooseInterval());
        exclusionsSummary = addTile(tiles, gap, R.drawable.ic_shield, R.string.tile_exclusions,
                v -> Exclusions.show(this, this::refreshTiles));
        // Up from any tile leads to the main button, not to the gear.
        for (int i = 0; i < tiles.getChildCount(); i++) {
            tiles.getChildAt(i).setNextFocusUpId(R.id.clean);
        }
        cleanButton.setNextFocusDownId(tiles.getChildAt(0).getId());
    }

    private TextView addTile(LinearLayout parent, int gap, int icon, int titleRes,
                             View.OnClickListener onClick) {
        View tile = getLayoutInflater().inflate(R.layout.settings_tile, parent, false);
        tile.setId(View.generateViewId());
        ((ImageView) tile.findViewById(R.id.tile_icon)).setImageResource(icon);
        ((TextView) tile.findViewById(R.id.tile_title)).setText(titleRes);
        TextView summary = tile.findViewById(R.id.tile_summary);
        summary.setVisibility(View.VISIBLE);
        tile.setOnClickListener(onClick);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        if (parent.getChildCount() > 0) lp.setMarginStart(gap);
        parent.addView(tile, lp);
        return summary;
    }

    private void refreshTiles() {
        Worker.bg(() -> {
            final int background = Memory.canCloseApps(this) ? Memory.candidates(this, false).size() : -1;
            final int excluded = Prefs.excluded(this).size();
            Worker.MAIN.post(() -> {
                if (isFinishing()) return;
                memorySummary.setText(background < 0
                        ? getText(R.string.memory_system)
                        : getResources().getQuantityString(R.plurals.apps_background, background, background));
                exclusionsSummary.setText(excluded == 0
                        ? getText(R.string.exclusions_off)
                        : getResources().getQuantityString(R.plurals.apps_count, excluded, excluded));
                autoSummary.setText(intervalState());
                junkSummary.setText(junkState());
            });
        });
    }

    private CharSequence intervalState() {
        // The tile is narrow: when it is on, the next time says more than the interval.
        long next = AutoClean.next(this);
        if (next > 0) return getString(R.string.next_at, Fmt.clock(this, next));
        return getResources().getStringArray(R.array.intervals)[Prefs.interval(this)];
    }

    private CharSequence junkState() {
        if (!Junk.hasFileAccess(this)) return getText(R.string.junk_no_access);
        if (scanning || scan == null) return getText(R.string.junk_scanning);
        long bytes = scan.bytes(Prefs.junkMask(this));
        String found = bytes > 0 ? getString(R.string.junk_found, Fmt.size(this, bytes))
                : getString(R.string.junk_nothing);
        if (appCache > 0) found += " · " + getString(R.string.junk_cache, Fmt.size(this, appCache));
        return found;
    }

    private void scanJunk() {
        if (scanning) return;
        scanning = true;
        junkSummary.setText(junkState());
        Worker.bg(() -> {
            final Junk.Scan found = Junk.scan(this);
            final long cache = Junk.appCacheBytes(this);
            Worker.MAIN.post(() -> {
                scan = found;
                appCache = cache;
                scanning = false;
                if (!isFinishing()) junkSummary.setText(junkState());
            });
        });
    }

    // ------------------------------------------------------------------ memory

    private void refreshMemory(final boolean animate) {
        if (cleaning || System.currentTimeMillis() < holdResultUntil) return;
        Worker.bg(() -> {
            final Memory.Info info = Memory.read(this);
            final Memory.Storage storage = Memory.storage();
            Worker.MAIN.post(() -> {
                if (!started || cleaning || System.currentTimeMillis() < holdResultUntil) return;
                int percent = info.percent();
                ring.show(percent / 100f, percent + "%", getString(R.string.ring_ram), animate);
                title.setText(percent >= Status.HIGH_PERCENT
                        ? getString(R.string.title_high)
                        : getString(R.string.title_ram, percent));
                String text = getString(R.string.details_ram,
                        Fmt.size(this, info.avail), Fmt.size(this, info.total));
                if (storage.total > 0) {
                    text += "\n" + getString(R.string.details_storage,
                            Fmt.size(this, storage.free), Fmt.size(this, storage.total));
                }
                details.setText(text);
                progress.setText(lastState());
            });
        });
    }

    private String lastState() {
        String last = Status.lastLine(this);
        if (Status.lastTime(this) != 0 && Status.lastAuto(this)) {
            last += " · " + getString(R.string.last_auto);
        }
        return last;
    }

    // ---------------------------------------------------------------- cleaning

    private void startClean(final int what) {
        if (cleaning) return;
        final boolean ok = Cleaner.start(this, what, Prefs.junkMask(this), false, new Cleaner.Listener() {
            @Override
            public void onProgress(CharSequence label, int done, int total) {
                if (isFinishing()) return;
                progress.setText(label);
                if (total > 0) {
                    ring.show(done / (float) total, Integer.toString(done),
                            getString(R.string.ring_closed), true);
                } else {
                    ring.show(1f, "", getString(R.string.ring_junk), true);
                }
            }

            @Override
            public void onDone(Cleaner.Result result) {
                cleaning = false;
                if (isFinishing()) return;
                showResult(result);
            }
        });
        if (!ok) {
            showBusyElsewhere();
            return;
        }
        cleaning = true;
        cleanButton.setText(R.string.cleaning);
        title.setText(R.string.title_cleaning);
        details.setText((what & Cleaner.MEMORY) != 0 && Memory.canCloseApps(this)
                ? R.string.details_cleaning : R.string.details_cleaning_junk);
        progress.setText("");
        ring.show(0f, "0", getString(R.string.ring_closed), true);
    }

    /** An automatic cleaning (or SV Launcher) is running already. */
    private void showBusyElsewhere() {
        title.setText(R.string.title_cleaning);
        progress.setText(R.string.busy);
    }

    private void showResult(Cleaner.Result r) {
        cleanButton.setText(R.string.clean);
        title.setText(R.string.title_done);
        if (r == null) {
            details.setText(R.string.result_nothing);
            return;
        }
        ArrayList<String> parts = new ArrayList<>(2);
        if ((r.what & Cleaner.MEMORY) != 0) {
            if (r.memorySkipped) {
                parts.add(getString(R.string.result_memory_system));
            } else {
                parts.add(getString(R.string.result_memory, Fmt.size(this, r.ramFreed),
                        getResources().getQuantityString(R.plurals.apps_closed, r.apps, r.apps)));
            }
            if (r.adbFailed) {
                parts.add(getString(R.string.result_adb_failed));
            } else if (!Prefs.useAdb(this)) {
                // Many firmwares ignore the app API: point to the mode that works.
                parts.add(getString(R.string.result_try_adb));
            }
        }
        if ((r.what & Cleaner.JUNK) != 0) {
            parts.add(getString(R.string.result_junk, Fmt.size(this, r.junkFreed)));
        }
        details.setText(parts.isEmpty() ? getString(R.string.result_nothing) : android.text.TextUtils.join("\n", parts));
        progress.setText(lastState());
        ring.show(1f, Fmt.size(this, r.freed()), getString(R.string.ring_done), true);
        holdResultUntil = System.currentTimeMillis() + RESULT_MS;
        Worker.MAIN.postDelayed(() -> refreshMemory(true), RESULT_MS + 50);
        refreshTiles();
        scanJunk();
        if (askSystemCache) {
            askSystemCache = false;
            Access.askToClearAllCaches(this);
        }
    }

    // -------------------------------------------------------------------- junk

    private void showJunk() {
        if (!Junk.hasFileAccess(this)) {
            Access.requestFiles(this);
            return;
        }
        if (scanning || scan == null) {
            progress.setText(R.string.junk_scanning);
            return;
        }
        String[] names = getResources().getStringArray(R.array.junk_categories);
        final boolean system = Junk.canAskToClearAllCaches(this);
        int count = Junk.CATEGORIES.length + (system ? 1 : 0);
        CharSequence[] items = new CharSequence[count];
        final boolean[] on = new boolean[count];
        int mask = Prefs.junkMask(this);
        for (int i = 0; i < Junk.CATEGORIES.length; i++) {
            items[i] = getString(R.string.junk_item, names[i], Fmt.size(this, scan.bytes[i]));
            on[i] = (mask & Junk.CATEGORIES[i]) != 0;
        }
        if (system) {
            items[count - 1] = appCache > 0
                    ? getString(R.string.junk_item, getString(R.string.junk_system_cache), Fmt.size(this, appCache))
                    : getString(R.string.junk_system_cache);
            on[count - 1] = true;
        }
        AlertDialog.Builder b = new AlertDialog.Builder(this)
                .setTitle(R.string.junk_dialog)
                .setMultiChoiceItems(items, on, (d, which, checked) -> on[which] = checked)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.delete, (d, w) -> {
                    int chosen = 0;
                    for (int i = 0; i < Junk.CATEGORIES.length; i++) {
                        if (on[i]) chosen |= Junk.CATEGORIES[i];
                    }
                    Prefs.setJunkMask(this, chosen);
                    askSystemCache = system && on[on.length - 1];
                    startClean(Cleaner.JUNK);
                });
        final Intent storage = Access.storageScreen(this);
        if (!system && storage != null) {
            // Android 6-10: caches of other apps only from the TV's own screen.
            b.setNeutralButton(R.string.storage_screen, (d, w) -> Access.open(this, storage));
        }
        b.show();
    }

    // ---------------------------------------------------------------- schedule

    private void chooseInterval() {
        new AlertDialog.Builder(this)
                .setTitle(R.string.interval_dialog)
                .setSingleChoiceItems(R.array.intervals, Prefs.interval(this), (d, which) -> {
                    Prefs.setInterval(this, which);
                    AutoClean.schedule(this);
                    refreshTiles();
                    d.dismiss();
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }
}
