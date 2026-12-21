// SPDX-License-Identifier: GPL-3.0-only
package dev.tiktokf.you;

import android.app.Activity;
import android.app.Dialog;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.Intent;
import android.graphics.Rect;
import android.net.Uri;
import android.os.CancellationSignal;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewTreeObserver;
import android.widget.FrameLayout;
import android.widget.ProgressBar;
import android.widget.Toast;
import java.lang.ref.WeakReference;
import java.util.HashSet;

/**
 * Embed in a publisher-owned feed. The host owns the current item, permissions,
 * quality list, downloader, cache, FileProvider and gallery. No app internals,
 * network client or account state are required by the button.
 */
public final class YouButton implements AutoCloseable {
    public static final class Quality {
        public final String key, title, note;
        public Quality(String key, String title, String note) {
            if (key == null || key.trim().isEmpty() || title == null || title.trim().isEmpty())
                throw new IllegalArgumentException("Missing quality id or title");
            this.key = key;
            this.title = title;
            this.note = note == null ? "" : note;
        }
    }

    /** Return a grantable MP4 content URI once, or null on failure. Any thread. */
    public interface Result { void ready(Uri video); }

    public interface Clip {
        /** True only for this exact, visible item with download permission. */
        boolean canDownload();
        /** Recheck the current item's separate sharing permission. */
        boolean canShare();
        /** Ask the native downloader to save this variant in the gallery once. */
        void save(String qualityKey);
        /** Prepare a local, temporary file without saving it to the gallery. */
        void prepare(String qualityKey, CancellationSignal cancel, Result result);
    }

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private final Activity activity;
    private final FrameLayout layer, slot;
    private final View search, arrow;
    private final ProgressBar spinner;
    private final Rect rect = new Rect();
    private final int[] origin = new int[2];
    private final int[] anchor = new int[2];
    private final int size, gap;
    private final ViewTreeObserver.OnPreDrawListener align = this::position;
    private final View.OnAttachStateChangeListener lifetime = new View.OnAttachStateChangeListener() {
        @Override public void onViewAttachedToWindow(View ignored) {}
        @Override public void onViewDetachedFromWindow(View ignored) { close(); }
    };
    private Clip clip;
    private Quality[] formats;
    private Dialog dialog;
    private CancellationSignal job;
    private boolean closed;
    private long generation;

    private static void mainThread() {
        if (Looper.myLooper() != Looper.getMainLooper()) throw new IllegalStateException("UI thread required");
    }

    /** Call once on the UI thread when both views are attached to the feed window. */
    public YouButton(Activity activity, FrameLayout layer, View search) {
        mainThread();
        if (!layer.isAttachedToWindow() || !search.isAttachedToWindow()
                || layer.getRootView() != search.getRootView()
                || layer.getRootView() != activity.getWindow().getDecorView())
            throw new IllegalArgumentException("Expected a feed and search icon in the same window");
        this.activity = activity;
        this.layer = layer;
        this.search = search;
        float density = activity.getResources().getDisplayMetrics().density;
        size = Math.round(48 * density);
        gap = Math.round(4 * density);
        slot = new FrameLayout(activity);
        slot.setVisibility(View.INVISIBLE);
        slot.setElevation(8 * density);
        arrow = new View(activity);
        DownloadPanel.style(arrow);
        arrow.setOnClickListener(v -> open());
        slot.addView(arrow, size, size);
        spinner = new ProgressBar(activity);
        spinner.setVisibility(View.GONE);
        int side = Math.round(24 * density);
        slot.addView(spinner,new FrameLayout.LayoutParams(side,side,Gravity.CENTER));
        layer.addView(slot, new FrameLayout.LayoutParams(size,size,Gravity.TOP | Gravity.LEFT));
        layer.getViewTreeObserver().addOnPreDrawListener(align);
        layer.addOnAttachStateChangeListener(lifetime);
        search.addOnAttachStateChangeListener(lifetime);
    }

    /** Bind one snapshot per media change. Never pass playback URLs or credentials. */
    public void bind(Clip selected, Quality... choices) {
        mainThread();
        if (closed) throw new IllegalStateException("View detached");
        clear();
        if (selected == null || choices == null || choices.length == 0 || !selected.canDownload()) return;
        HashSet<String> keys = new HashSet<>();
        for (Quality q : choices) {
            if (q == null || !keys.add(q.key)) throw new IllegalArgumentException("Invalid quality");
        }
        formats = choices.clone();
        clip = selected;
        position();
        layer.invalidate();
    }

    private boolean valid() {
        return !closed && clip != null && !activity.isFinishing() && !activity.isDestroyed()
                && layer.isAttachedToWindow() && search.isShown() && search.getAlpha() > 0f
                && search.getGlobalVisibleRect(rect) && !rect.isEmpty();
    }

    private boolean position() {
        boolean visible = valid() && layer.getWidth() >= size;
        if (visible) {
            layer.getLocationInWindow(origin);
            search.getLocationInWindow(anchor);
            int x = anchor[0] - origin[0] + (search.getWidth() - size) / 2;
            int y = anchor[1] - origin[1] + search.getHeight() + gap;
            visible = y >= 0 && y + size <= layer.getHeight()
                    && x + size / 2 >= 0 && x + size / 2 < layer.getWidth();
            if (visible) {
                float left = Math.max(0, Math.min(x, layer.getWidth()-size));
                if (slot.getX() != left) slot.setX(left);
                if (slot.getY() != y) slot.setY(y);
            }
        }
        int visibility = visible ? View.VISIBLE : View.INVISIBLE;
        if (slot.getVisibility() != visibility) slot.setVisibility(visibility);
        return true;
    }

    private void open() {
        if (job != null || !valid() || (dialog != null && dialog.isShowing())) return;
        if (!clip.canDownload()) { clear(); return; }
        final long token = generation;
        String[] titles = new String[formats.length], notes = new String[formats.length];
        for (int i = 0; i < formats.length; ++i) {
            titles[i] = formats[i].title;
            notes[i] = formats[i].note;
        }
        dialog = DownloadPanel.show(activity,titles,notes,(index,action) -> choose(token,index,action));
    }

    private void choose(long token, int index, int action) {
        if (generation != token || !valid() || job != null) return;
        dialog = null;
        if (!clip.canDownload()) { clear(); return; }
        String key = formats[index].key;
        if (action == DownloadPanel.SAVE) {
            clip.save(key);
            return;
        }
        if (action != DownloadPanel.WHATSAPP || !clip.canShare()) {
            tell("Для этого видео отправка недоступна");
            return;
        }
        CancellationSignal task = new CancellationSignal();
        job = task;
        busy(true);
        WeakReference<YouButton> weak = new WeakReference<>(this);
        try {
            clip.prepare(key, task, uri -> MAIN.post(() -> {
                YouButton owner = weak.get();
                if (owner != null) owner.complete(task, uri);
            }));
        } catch (RuntimeException failure) { complete(task,null); }
    }

    private void busy(boolean pending) {
        spinner.setVisibility(pending ? View.VISIBLE : View.GONE);
        arrow.setVisibility(pending ? View.INVISIBLE : View.VISIBLE);
        arrow.setEnabled(!pending);
    }

    private void complete(CancellationSignal task, Uri uri) {
        if (task != job) return;
        job = null;
        busy(false);
        if (task.isCanceled() || !valid() || !clip.canDownload() || !clip.canShare()) return;
        if (uri == null || !"content".equals(uri.getScheme()) || uri.getAuthority() == null
                || uri.getAuthority().isEmpty() || uri.getUserInfo() != null) {
            tell("Не удалось подготовить видео");
            return;
        }
        for (String target : new String[]{"com.whatsapp","com.whatsapp.w4b"}) {
            Intent send = new Intent(Intent.ACTION_SEND).setPackage(target).setType("video/mp4")
                    .putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            send.setClipData(ClipData.newRawUri("MP4", uri));
            try {
                activity.startActivity(send);
                return;
            } catch (ActivityNotFoundException | SecurityException ignored) { }
        }
        tell("Не удалось открыть WhatsApp. Можно сохранить видео в галерею.");
    }

    private void tell(String message) {
        Toast.makeText(activity,message,Toast.LENGTH_SHORT).show();
    }

    /** Call on pause and when leaving the feed or displaying a non-video item. */
    public void clear() {
        mainThread();
        ++generation;
        clip = null;
        formats = null;
        CancellationSignal previous = job;
        job = null;
        busy(false);
        if (dialog != null && dialog.isShowing()) dialog.dismiss();
        dialog = null;
        slot.setVisibility(View.INVISIBLE);
        if (previous != null) previous.cancel();
    }

    /** Remove listeners and never display stale results after changing screens. */
    @Override public void close() {
        mainThread();
        if (closed) return;
        closed = true;
        layer.removeOnAttachStateChangeListener(lifetime);
        search.removeOnAttachStateChangeListener(lifetime);
        ViewTreeObserver tree = layer.getViewTreeObserver();
        if (tree.isAlive()) tree.removeOnPreDrawListener(align);
        clear();
        if (slot.getParent() == layer) layer.removeView(slot);
    }
}
