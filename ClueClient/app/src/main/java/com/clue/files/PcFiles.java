package com.clue.files;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.SystemClock;
import android.provider.DocumentsContract;
import android.provider.MediaStore;
import android.provider.OpenableColumns;
import android.text.format.Formatter;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.clue.net.BulkTraffic;
import com.clue.net.HostFiles;
import com.clue.net.HostFolders;
import com.clue.net.NativeFeatures;
import com.clue.net.PairedHttps;
import com.clue.ui.ClueDialog;
import com.clue.ui.ClueUi;
import com.limelight.LimeLog;
import com.limelight.R;
import com.limelight.binding.PlatformBinding;
import com.limelight.computers.ComputerManagerService;
import com.limelight.nvstream.http.ComputerDetails;
import com.limelight.nvstream.http.NvHTTP;
import com.limelight.utils.ServerHelper;

import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * CLUE: sending a file to a PC and fetching one from it, with Rubylight's file transfer
 * ({@link HostFiles}), where the host lists {@code files.upload} / {@code files.download}.
 *
 * <ul>
 *   <li>From the PCs page: Send a file opens Android's document picker (no storage permission),
 *       Get a file lists the PC's transfer folder and opens the picker to choose where to save.</li>
 *   <li>In a stream, Get a file saves straight to Downloads/Clue (Android 10 and newer, through
 *       MediaStore, no permission): the picker is another activity, and leaving {@code Game}
 *       ends the stream. Send a file is not offered in a stream for the same reason.</li>
 * </ul>
 *
 * Transfers start only on the user's choice and run on a background-priority thread over the
 * low-priority sockets of {@link PairedHttps}, paced while a stream runs ({@link BulkTraffic}).
 * A progress dialog shows how far it got and cancels it.
 */
public final class PcFiles {
    /** Request codes the hosting activity passes back to {@link #onActivityResult}. */
    public static final int REQUEST_SEND = 0xC1F0, REQUEST_SAVE = 0xC1F1;

    /** Opens the PC's paired HTTPS client; never called on the UI thread. */
    public interface Connector {
        PairedHttps http() throws IOException;
    }

    private final Activity activity;
    private final boolean streaming;
    private Connector pending;
    private Remote pendingEntry;
    private volatile boolean busy;

    /** @param streaming the activity is a stream: transfers are capped and saves skip the picker */
    public PcFiles(Activity activity, boolean streaming) {
        this.activity = activity;
        this.streaming = streaming;
    }

    /** A connector for a paired PC, as the launcher reaches it. */
    public static Connector connector(Activity a, ComputerManagerService.ComputerManagerBinder binder, ComputerDetails d) {
        final android.content.Context app = a.getApplicationContext();
        return () -> {
            if (binder == null) {
                throw new IOException("No computer manager");
            }
            return new NvHTTP(ServerHelper.getCurrentAddressFromComputer(d), d.httpsPort, binder.getUniqueId(),
                    d.serverCert, PlatformBinding.getCryptoProvider(app)).pairedHttps();
        };
    }

    /** Whether the PC advertised sending files to it. */
    public static boolean canSend(String pcUuid) {
        NativeFeatures f = NativeFeatures.known(pcUuid);
        return f != null && f.has(NativeFeatures.FILES_UPLOAD);
    }

    /** Whether the PC advertised fetching files from it (in a stream, only where Downloads can be written). */
    public static boolean canGet(String pcUuid, boolean streaming) {
        NativeFeatures f = NativeFeatures.known(pcUuid);
        return f != null && f.has(NativeFeatures.FILES_DOWNLOAD)
                && (!streaming || Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q);
    }

    // ---------- send ----------

    /** Send a file: checks this device may, then opens the document picker. */
    public void send(String pcUuid, Connector connector) {
        NativeFeatures f = NativeFeatures.known(pcUuid);
        if (f == null || !f.has(NativeFeatures.FILES_UPLOAD) || busy) {
            return;
        }
        if (!f.fileUpload) {
            tell(activity.getString(R.string.clue_files_no_upload_permission));
            return;
        }
        pending = connector;
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*");
        try {
            activity.startActivityForResult(i, REQUEST_SEND);
        } catch (android.content.ActivityNotFoundException e) {
            tell(activity.getString(R.string.clue_files_no_picker));
        }
    }

    private void upload(final Connector connector, final Uri uri) {
        ContentResolver resolver = activity.getContentResolver();
        String name = null;
        long size = -1;
        try (Cursor c = resolver.query(uri, new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE}, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                name = c.isNull(0) ? null : c.getString(0);
                size = c.isNull(1) ? -1 : c.getLong(1);
            }
        } catch (RuntimeException e) {
            LimeLog.warning("Files: cannot read the picked file: " + e);
        }
        if (size < 0) {
            tell(activity.getString(R.string.clue_files_unknown_size));
            return;
        }
        final String target = HostFiles.safeName(name);
        final long length = size;
        final Progress progress = new Progress(activity.getString(R.string.clue_files_sending, target), length);
        progress.thread = BulkTraffic.start("Clue file send", () -> {
            String result;
            try {
                PairedHttps http = connector.http();
                HostFiles.Outcome<HostFiles.Listing> listing = HostFiles.list(http);
                String refusal = listing.ok() ? roomFor(listing.value, length) : null;
                if (refusal != null) {
                    result = refusal;
                } else {
                    try (InputStream in = resolver.openInputStream(uri)) {
                        if (in == null) {
                            throw new IOException("The file could not be opened");
                        }
                        HostFiles.Outcome<String> sent = HostFiles.upload(http, target, length, in,
                                BulkTraffic.Pacer.forStream(streaming), progress::at);
                        result = sent.ok() ? activity.getString(R.string.clue_files_sent, sent.value,
                                listing.ok() && listing.value.folder != null ? listing.value.folder
                                        : activity.getString(R.string.clue_files_transfer_folder))
                                : failure(sent, true);
                    }
                }
            } catch (InterruptedIOException e) {
                result = activity.getString(R.string.clue_files_cancelled);
            } catch (IOException | RuntimeException e) {
                LimeLog.warning("Files: send failed: " + e);
                result = activity.getString(R.string.clue_files_send_failed);
            }
            progress.done(result);
        });
    }

    /** Why the PC can't take {@code length} bytes now, from its listing; null when it can. */
    private String roomFor(HostFiles.Listing l, long length) {
        if (l.maxFileBytes >= 0 && length > l.maxFileBytes) {
            return activity.getString(R.string.clue_files_too_large, Formatter.formatShortFileSize(activity, l.maxFileBytes));
        }
        if (l.freeBytes >= 0 && length > l.freeBytes) {
            return activity.getString(R.string.clue_files_no_room, Formatter.formatShortFileSize(activity, l.freeBytes));
        }
        return null;
    }

    // ---------- get ----------

    /** Get a file: lists the PC's transfer folder for the user to choose one. */
    public void get(String pcUuid, final Connector connector) {
        NativeFeatures f = NativeFeatures.known(pcUuid);
        if (f == null || !f.has(NativeFeatures.FILES_DOWNLOAD) || busy) {
            return;
        }
        if (!f.fileDownload) {
            tell(activity.getString(R.string.clue_files_no_download_permission));
            return;
        }
        busy = true;
        BulkTraffic.start("Clue file list", () -> {
            HostFiles.Outcome<HostFiles.Listing> listing;
            try {
                listing = HostFiles.list(connector.http());
            } catch (IOException | RuntimeException e) {
                listing = null;
            }
            busy = false;
            final HostFiles.Outcome<HostFiles.Listing> l = listing;
            activity.runOnUiThread(() -> {
                if (l == null || !l.ok()) {
                    tell(l != null ? failure(l, false) : activity.getString(R.string.clue_files_list_failed));
                } else {
                    choose(connector, l.value.files);
                }
            });
        });
    }

    private void choose(final Connector connector, final List<HostFiles.Entry> files) {
        if (activity.isFinishing()) {
            return;
        }
        if (files.isEmpty()) {
            tell(activity.getString(R.string.clue_files_empty));
            return;
        }
        CharSequence[] names = new CharSequence[files.size()], sizes = new CharSequence[files.size()];
        for (int i = 0; i < names.length; i++) {
            HostFiles.Entry e = files.get(i);
            names[i] = e.name;
            sizes[i] = Formatter.formatShortFileSize(activity, e.size);
        }
        list(activity.getString(R.string.clue_files_choose), names, sizes,
                which -> save(connector, Remote.ofFile(files.get(which))));
    }

    // ---------- shared folders ----------

    /** Whether the PC advertised shared folders (in a stream, only where Downloads can be written). */
    public static boolean canBrowse(String pcUuid, boolean streaming) {
        NativeFeatures f = NativeFeatures.known(pcUuid);
        return f != null && f.has(NativeFeatures.FOLDERS)
                && (!streaming || Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q);
    }

    /** Shared folders: lists the folders the PC shares with this device, to browse and download from. */
    public void browse(String pcUuid, final Connector connector) {
        NativeFeatures f = NativeFeatures.known(pcUuid);
        if (f == null || !f.has(NativeFeatures.FOLDERS) || busy) {
            return;
        }
        if (!f.sharedFolders) {
            tell(activity.getString(R.string.clue_folders_no_grant));
            return;
        }
        ask(() -> HostFolders.list(connector.http()), folders -> {
            if (folders.isEmpty()) {
                tell(activity.getString(R.string.clue_folders_no_grant));
                return;
            }
            showFolders(connector, folders);
        });
    }

    /** The shared folders, to go into one. Back closes the browser. */
    private void showFolders(final Connector connector, final List<HostFolders.Folder> folders) {
        CharSequence[] names = new CharSequence[folders.size()];
        for (int i = 0; i < names.length; i++) {
            names[i] = folders.get(i).name;
        }
        list(activity.getString(R.string.clue_folders), names, null, which -> open(connector, folders, folders.get(which), ""));
    }

    /**
     * One folder level: its folders (to go into), its files (to download), and Up below the top.
     * Back (B) goes up one level, and from a folder's top back to the shared folders; Cancel
     * closes the browser.
     */
    private void open(final Connector connector, final List<HostFolders.Folder> folders,
                      final HostFolders.Folder folder, final String path) {
        ask(() -> HostFolders.entries(connector.http(), folder.id, path), entries -> {
            final boolean up = !path.isEmpty();
            int n = entries.size() + (up ? 1 : 0);
            CharSequence[] names = new CharSequence[n], details = new CharSequence[n];
            int at = 0;
            if (up) {
                names[at++] = activity.getString(R.string.clue_folders_up);
            }
            for (HostFolders.Entry e : entries) {
                names[at] = e.dir ? e.name + "/" : e.name;
                details[at++] = e.dir ? null : Formatter.formatShortFileSize(activity, e.size);
            }
            String title = path.isEmpty() ? folder.name : folder.name + "/" + path;
            AlertDialog d;
            if (n == 0) {
                d = track(ClueDialog.show(activity, title, activity.getString(R.string.clue_folders_empty), null,
                        new CharSequence[]{activity.getString(R.string.clue_gp_cancel)}, null));
            } else {
                d = list(title, names, details, which -> {
                    if (up && which == 0) {
                        open(connector, folders, folder, HostFolders.parent(path));
                        return;
                    }
                    HostFolders.Entry e = entries.get(which - (up ? 1 : 0));
                    final String child = HostFolders.child(path, e.name);
                    if (e.dir) {
                        open(connector, folders, folder, child);
                    } else {
                        save(connector, new Remote(e.name, e.size,
                                (http, out, pacer, progress) -> HostFolders.download(http, folder.id, child, out, pacer, progress)));
                    }
                });
            }
            // Back is the way up; a tap outside does nothing rather than go up
            d.setCanceledOnTouchOutside(false);
            d.setOnCancelListener(x -> {
                if (up) {
                    open(connector, folders, folder, HostFolders.parent(path));
                } else {
                    showFolders(connector, folders);
                }
            });
        });
    }

    /** A host answer worth waiting for. */
    private interface Ask<T> {
        HostFiles.Outcome<T> run() throws IOException;
    }

    /** What to do with a host answer, on the UI thread. */
    private interface Then<T> {
        void with(T value);
    }

    /** Asks the host on a background thread, then shows its answer or its refusal. */
    private <T> void ask(final Ask<T> ask, final Then<T> then) {
        busy = true;
        BulkTraffic.start("Clue folder list", () -> {
            HostFiles.Outcome<T> o;
            try {
                o = ask.run();
            } catch (IOException | RuntimeException e) {
                o = null;
            }
            busy = false;
            final HostFiles.Outcome<T> answer = o;
            activity.runOnUiThread(() -> {
                if (activity.isFinishing() || activity.isDestroyed()) {
                    return;
                }
                if (answer == null || !answer.ok()) {
                    tell(answer != null ? failure(answer, false) : activity.getString(R.string.clue_files_list_failed));
                } else {
                    then.with(answer.value);
                }
            });
        });
    }

    // ---------- saving what the PC sends ----------

    /** Fetches a file's bytes from the PC. */
    interface Fetch {
        HostFiles.Outcome<Long> fetch(PairedHttps http, OutputStream out, BulkTraffic.Pacer pacer,
                                      BulkTraffic.Progress progress) throws InterruptedIOException;
    }

    /** A file on the PC to save here: from the transfer folder or a shared folder. */
    static final class Remote {
        final String name;
        final long size;
        final Fetch fetch;

        Remote(String name, long size, Fetch fetch) {
            this.name = name;
            this.size = size;
            this.fetch = fetch;
        }

        static Remote ofFile(HostFiles.Entry e) {
            return new Remote(e.name, e.size, (http, out, pacer, progress) -> HostFiles.download(http, e.name, out, pacer, progress));
        }
    }

    private void save(Connector connector, Remote entry) {
        if (streaming) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                downloadToDownloads(connector, entry);
            }
            return;
        }
        pending = connector;
        pendingEntry = entry;
        Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType("application/octet-stream").putExtra(Intent.EXTRA_TITLE, entry.name);
        try {
            activity.startActivityForResult(i, REQUEST_SAVE);
        } catch (android.content.ActivityNotFoundException e) {
            tell(activity.getString(R.string.clue_files_no_picker));
        }
    }

    /** Where the bytes of a download go, and how to drop a partial file. */
    private interface Target {
        OutputStream open() throws IOException;

        void finish(boolean ok);
    }

    private void downloadTo(final Connector connector, final Remote entry, final Target target, final String where) {
        final Progress progress = new Progress(activity.getString(R.string.clue_files_getting, entry.name), entry.size);
        progress.thread = BulkTraffic.start("Clue file get", () -> {
            String result;
            boolean ok = false;
            try (OutputStream out = target.open()) {
                HostFiles.Outcome<Long> got = entry.fetch.fetch(connector.http(), out,
                        BulkTraffic.Pacer.forStream(streaming), progress::at);
                ok = got.ok();
                result = ok ? activity.getString(R.string.clue_files_saved, entry.name, where) : failure(got, false);
            } catch (InterruptedIOException e) {
                result = activity.getString(R.string.clue_files_cancelled);
            } catch (IOException | RuntimeException e) {
                LimeLog.warning("Files: get failed: " + e);
                result = activity.getString(R.string.clue_files_get_failed);
            }
            try {
                target.finish(ok);
            } catch (RuntimeException e) {
                LimeLog.warning("Files: cleanup failed: " + e);
            }
            progress.done(result);
        });
    }

    private void downloadToDocument(Connector connector, Remote entry, final Uri uri) {
        final ContentResolver resolver = activity.getContentResolver();
        downloadTo(connector, entry, new Target() {
            @Override
            public OutputStream open() throws IOException {
                OutputStream out = resolver.openOutputStream(uri, "w");
                if (out == null) {
                    throw new IOException("Cannot write the chosen file");
                }
                return out;
            }

            @Override
            public void finish(boolean ok) {
                if (!ok) {
                    try {
                        DocumentsContract.deleteDocument(resolver, uri);
                    } catch (IOException | RuntimeException e) {
                        LimeLog.warning("Files: partial file not removed: " + e);
                    }
                }
            }
        }, activity.getString(R.string.clue_files_where_chosen));
    }

    private void downloadToDownloads(Connector connector, Remote entry) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return;
        }
        final ContentResolver resolver = activity.getContentResolver();
        final Uri[] item = new Uri[1];
        downloadTo(connector, entry, new Target() {
            @Override
            public OutputStream open() throws IOException {
                ContentValues v = new ContentValues();
                v.put(MediaStore.MediaColumns.DISPLAY_NAME, entry.name);
                v.put(MediaStore.MediaColumns.RELATIVE_PATH, "Download/Clue");
                v.put(MediaStore.MediaColumns.IS_PENDING, 1);
                item[0] = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
                OutputStream out = item[0] != null ? resolver.openOutputStream(item[0], "w") : null;
                if (out == null) {
                    throw new IOException("Cannot write to Downloads");
                }
                return out;
            }

            @Override
            public void finish(boolean ok) {
                if (item[0] == null) {
                    return;
                }
                if (ok) {
                    ContentValues v = new ContentValues();
                    v.put(MediaStore.MediaColumns.IS_PENDING, 0);
                    resolver.update(item[0], v, null, null);
                } else {
                    resolver.delete(item[0], null, null);
                }
            }
        }, activity.getString(R.string.clue_files_where_downloads));
    }

    // ---------- the activity's results ----------

    /** Hands the pickers' answers on; true when the request was one of these. */
    public boolean onActivityResult(int request, int result, Intent data) {
        if (request != REQUEST_SEND && request != REQUEST_SAVE) {
            return false;
        }
        Connector connector = pending;
        Remote entry = pendingEntry;
        pending = null;
        pendingEntry = null;
        Uri uri = data != null ? data.getData() : null;
        if (result != Activity.RESULT_OK || uri == null || connector == null) {
            return true;
        }
        if (request == REQUEST_SEND) {
            upload(connector, uri);
        } else if (entry != null) {
            downloadToDocument(connector, entry, uri);
        }
        return true;
    }

    // ---------- telling the user ----------

    private String failure(HostFiles.Outcome<?> o, boolean send) {
        if (o.message != null) {
            return o.message;
        }
        if (o.status == 0) {
            return activity.getString(send ? R.string.clue_files_send_failed : R.string.clue_files_get_failed);
        }
        return activity.getString(R.string.clue_files_host_refused, o.status);
    }

    private void tell(String text) {
        if (activity.isFinishing() || activity.isDestroyed()) {
            return;
        }
        track(ClueDialog.show(activity, null, text, null, null, null));
    }

    // ---------- dialogs ----------

    /** What to do with the row chosen in a list. */
    private interface Pick {
        void picked(int index);
    }

    /**
     * A Clue dialog with rows to choose from (a name, and a dim detail such as the size) and
     * Cancel. A controller lands on the first row; choosing one closes the dialog first.
     */
    private AlertDialog list(CharSequence title, CharSequence[] names, CharSequence[] details, final Pick pick) {
        LinearLayout rows = new LinearLayout(activity);
        rows.setOrientation(LinearLayout.VERTICAL);
        // The dialog's card pads its content; the rows only keep room for a focused row's lift
        int side = ClueUi.dp(activity, 4);
        rows.setPadding(side, side, side, side);
        rows.setClipChildren(false);
        final AlertDialog[] shown = new AlertDialog[1];
        LayoutInflater inflater = LayoutInflater.from(activity);
        View first = null;
        for (int i = 0; i < names.length; i++) {
            final int index = i;
            LinearLayout row = (LinearLayout) inflater.inflate(R.layout.clue_menu_row, rows, false);
            ((TextView) row.findViewById(R.id.clue_menu_row_label)).setText(names[i]);
            if (details != null && details[i] != null) {
                TextView detail = ClueUi.text(activity, 14, ClueUi.TEXT_DIM, 500);
                detail.setText(details[i]);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT);
                lp.leftMargin = ClueUi.dp(activity, 12);
                row.addView(detail, row.getChildCount() - 1, lp); // before the (hidden) check
            }
            row.setOnClickListener(v -> {
                // Once: a second tap before the dialog is gone does nothing
                if (shown[0] != null && shown[0].isShowing()) {
                    shown[0].dismiss();
                    pick.picked(index);
                }
            });
            rows.addView(row);
            if (first == null) {
                first = row;
            }
        }
        // A long folder scrolls inside the dialog
        final int cap = Math.round(activity.getResources().getDisplayMetrics().heightPixels * 0.5f);
        ScrollView scroll = new ScrollView(activity) {
            @Override
            protected void onMeasure(int w, int h) {
                super.onMeasure(w, MeasureSpec.makeMeasureSpec(cap, MeasureSpec.AT_MOST));
            }
        };
        scroll.setVerticalScrollBarEnabled(false);
        scroll.addView(rows);
        shown[0] = track(ClueDialog.show(activity, title, null, scroll,
                new CharSequence[]{activity.getString(R.string.clue_gp_cancel)}, null));
        if (first != null) {
            first.requestFocus();
        }
        return shown[0];
    }

    // The dialogs on screen, which closeDialogs() closes
    private final List<AlertDialog> dialogs = new ArrayList<>();

    private AlertDialog track(final AlertDialog d) {
        dialogs.add(d);
        d.setOnDismissListener(x -> dialogs.remove(d));
        return d;
    }

    /**
     * Closes the file and folder dialogs on screen, for an activity that stops (a stream that
     * ends). A transfer that runs goes on and saves as before; only its dialogs go.
     */
    public void closeDialogs() {
        for (AlertDialog d : new ArrayList<>(dialogs)) {
            if (d.isShowing()) {
                d.dismiss();
            }
        }
        dialogs.clear();
    }

    /** The dialog that follows one transfer: how far it got, Cancel (or B), then its result. */
    private final class Progress {
        private final AlertDialog dialog;
        private final String title;
        private final long total;
        private long lastShownMs;
        volatile Thread thread;

        Progress(String title, long total) {
            busy = true;
            this.title = title;
            this.total = total;
            dialog = track(ClueDialog.busy(activity, title, line(0), () -> {
                Thread t = thread;
                if (t != null) {
                    t.interrupt();
                }
            }));
            if (total > 0) {
                ClueDialog.setBusyProgress(dialog, 0f); // the size is known: the bar fills as the text counts
            }
        }

        private String line(long done) {
            String of = Formatter.formatShortFileSize(activity, done) + " / " + Formatter.formatShortFileSize(activity, total);
            return total > 0 ? of + "  (" + (done * 100 / total) + "%)" : of;
        }

        /** After each chunk, on the transfer's thread; the dialog follows at most 4 times a second. */
        void at(long done) {
            long now = SystemClock.uptimeMillis();
            if (now - lastShownMs < 250) {
                return;
            }
            lastShownMs = now;
            final String text = line(done);
            final float fraction = total > 0 ? (float) done / total : -1f;
            activity.runOnUiThread(() -> {
                if (dialog.isShowing()) {
                    dialog.setMessage(text);
                    if (fraction >= 0f) {
                        ClueDialog.setBusyProgress(dialog, fraction);
                    }
                }
            });
        }

        void done(String result) {
            busy = false;
            activity.runOnUiThread(() -> {
                if (dialog.isShowing()) {
                    dialog.dismiss();
                }
                if (!activity.isFinishing() && !activity.isDestroyed()) {
                    track(ClueDialog.show(activity, title, result, null, null, null));
                }
            });
        }
    }
}
