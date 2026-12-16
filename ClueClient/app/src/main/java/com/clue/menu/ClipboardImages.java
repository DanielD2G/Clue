package com.clue.menu;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipDescription;
import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.PersistableBundle;

import com.clue.net.BulkTraffic;
import com.clue.net.ClipboardImage;
import com.clue.net.NativeFeatures;
import com.clue.net.PairedHttps;
import com.limelight.LimeLog;
import com.limelight.R;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.regex.Pattern;

/**
 * CLUE: images through the game menu's Send clipboard and Get clipboard, on a host that lists
 * {@code clipboard.image} ({@link ClipboardImage}). Send takes the image on Android's clipboard,
 * as a PNG (converting any other image Android decodes); Get puts the PC's image on Android's
 * clipboard through {@link ClipboardImageProvider}. Text works as before: Send falls back to the
 * text path when the clip holds no image or the host has no image clipboard, and Get falls back
 * when the PC's clipboard holds no image.
 *
 * <p>Each runs only on the user's tap, on a background thread ({@link BulkTraffic#start}), paced
 * while the stream runs. The automatic clipboard sync stays text only.
 */
public final class ClipboardImages {
    /** What the stream gives this class. */
    public interface Host {
        Activity activity();

        /** The PC's paired HTTPS client; throws when the host can't be reached. */
        PairedHttps http() throws IOException;

        String pcUuid();

        /** A stream is running (transfers are capped). */
        boolean streaming();

        /** The "Say when something was copied" setting. */
        boolean tellSuccess();

        /** The "Hide what was copied" setting. */
        boolean hideContent();

        /** The label and marker Game's clipboard sync puts on what it copied. */
        String clipLabel();
    }

    private static final String DIRECTORY = "clipboard";
    private static final Pattern OUR_NAME = Pattern.compile("clip-[0-9]{1,19}\\.png");

    private final Host host;
    private volatile boolean running;

    public ClipboardImages(Host host) {
        this.host = host;
    }

    /**
     * Send clipboard: when the clip holds an image, sends it on a background thread and returns
     * true; {@code textPath} runs (on the UI thread) instead where the host has no image
     * clipboard. Returns false, doing nothing, when the clip holds no image.
     */
    public boolean send(ClipboardManager cm, Runnable textPath) {
        ClipData clip = cm != null && cm.hasPrimaryClip() ? cm.getPrimaryClip() : null;
        final Uri uri = imageUri(clip);
        if (uri == null) {
            return false;
        }
        startOnce("Clue clipboard image send", () -> {
            if (!hostHasImages()) {
                ui(textPath);
                return;
            }
            Activity a = host.activity();
            File png = null;
            ClipboardImage.Result result;
            try {
                png = toPng(a, uri);
                result = png == null ? ClipboardImage.Result.NOT_PNG
                        : ClipboardImage.send(host.http(), png, BulkTraffic.Pacer.forStream(host.streaming()));
            } catch (IOException | RuntimeException | OutOfMemoryError e) {
                LimeLog.warning("Clipboard image send: " + e);
                result = e instanceof OutOfMemoryError ? ClipboardImage.Result.TOO_LARGE : ClipboardImage.Result.FAILED;
            } finally {
                if (png != null && !png.delete()) {
                    LimeLog.warning("Clipboard image not removed: " + png);
                }
            }
            LimeLog.info("Clipboard image send: " + result);
            tell(result, true);
        });
        return true;
    }

    /**
     * Get clipboard: where the host has an image clipboard, asks for the PC's image and puts it on
     * Android's clipboard; {@code textPath} runs (on the UI thread) instead where the host has
     * none, or when the PC's clipboard holds no image.
     */
    public void get(ClipboardManager cm, Runnable textPath) {
        startOnce("Clue clipboard image get", () -> {
            if (!hostHasImages()) {
                ui(textPath);
                return;
            }
            Activity a = host.activity();
            File dir = directory(a);
            File target = new File(dir, "clip-" + System.currentTimeMillis() + ".png");
            ClipboardImage.Result result;
            try {
                if (!dir.isDirectory() && !dir.mkdirs()) {
                    throw new IOException("No clipboard directory");
                }
                try (OutputStream out = new FileOutputStream(target)) {
                    result = ClipboardImage.get(host.http(), out, BulkTraffic.Pacer.forStream(host.streaming()));
                }
                if (result == ClipboardImage.Result.OK) {
                    result = ClipboardImage.checkHeader(ClipboardImage.head(target), target.length());
                    if (result == ClipboardImage.Result.TOO_LARGE) {
                        result = ClipboardImage.Result.OK; // the PC sent it, so Android can hold it
                    }
                }
            } catch (IOException | RuntimeException e) {
                LimeLog.warning("Clipboard image get: " + e);
                result = ClipboardImage.Result.FAILED;
            }
            LimeLog.info("Clipboard image get: " + result);
            if (result != ClipboardImage.Result.OK) {
                delete(target);
                if (result == ClipboardImage.Result.NO_IMAGE || result == ClipboardImage.Result.FORBIDDEN) {
                    // No image there (or the image clipboard was turned off): the text answers
                    ui(textPath);
                } else {
                    tell(result, false);
                }
                return;
            }
            final File image = target;
            ui(() -> {
                ClipData data = ClipData.newUri(a.getContentResolver(), host.clipLabel(),
                        ClipboardImageProvider.uriFor(a.getPackageName(), image));
                PersistableBundle extras = new PersistableBundle();
                extras.putBoolean(host.clipLabel(), true);
                if (host.hideContent()) {
                    extras.putBoolean("android.content.extra.IS_SENSITIVE", true);
                }
                data.getDescription().setExtras(extras);
                cm.setPrimaryClip(data);
                keepOnly(directory(a), image);
                tell(ClipboardImage.Result.OK, false);
            });
        });
    }

    private void startOnce(String name, Runnable work) {
        if (running) {
            return;
        }
        running = true;
        BulkTraffic.start(name, () -> {
            try {
                work.run();
            } finally {
                running = false;
            }
        });
    }

    /** What the PC advertised, asking it now when this process never did. */
    private boolean hostHasImages() {
        NativeFeatures f = NativeFeatures.known(host.pcUuid());
        if (f == null) {
            try {
                f = host.http().askFeatures(host.pcUuid());
            } catch (IOException e) {
                f = null;
            }
        }
        return f != null && f.has(NativeFeatures.CLIPBOARD_IMAGE);
    }

    private void ui(Runnable r) {
        if (r != null) {
            host.activity().runOnUiThread(r);
        }
    }

    private void tell(ClipboardImage.Result result, boolean send) {
        if (result == ClipboardImage.Result.OK && !host.tellSuccess()) {
            return;
        }
        final int text = message(result, send);
        if (result == ClipboardImage.Result.OK) {
            com.clue.ui.ClueToast.done(host.activity(), host.activity().getText(text));
        } else {
            com.clue.ui.ClueToast.note(host.activity(), text);
        }
    }

    /** What to tell the user after a request, for an image going to the PC when {@code send}. */
    static int message(ClipboardImage.Result result, boolean send) {
        switch (result) {
            case OK: return send ? R.string.clue_clip_image_sent : R.string.clue_clip_image_got;
            case TOO_LARGE: return send ? R.string.clue_clip_image_too_large : R.string.clue_clip_image_too_large_here;
            case NOT_PNG: return R.string.clue_clip_image_unreadable;
            case UNSUPPORTED: return R.string.clue_clip_image_unsupported;
            case FORBIDDEN: return R.string.clue_clip_image_forbidden;
            case BUSY: return R.string.clue_clip_image_busy;
            default: return send ? R.string.clue_clip_image_send_failed : R.string.clue_clip_image_get_failed;
        }
    }

    // ---------- Android's side ----------

    /** The first image a clip holds by its description's type, or null. */
    static Uri imageUri(ClipData clip) {
        if (clip == null) {
            return null;
        }
        ClipDescription d = clip.getDescription();
        if (d == null || !d.hasMimeType("image/*")) {
            return null;
        }
        for (int i = 0; i < clip.getItemCount(); i++) {
            Uri uri = clip.getItemAt(i).getUri();
            if (uri != null) {
                return uri;
            }
        }
        return null;
    }

    /** The folder in the cache that holds the images Clue copied from the PC. */
    static File directory(Context c) {
        return new File(c.getCacheDir(), DIRECTORY);
    }

    /** Whether {@code name} is one of the provider's files (and nothing outside its folder). */
    static boolean isOurName(String name) {
        return name != null && OUR_NAME.matcher(name).matches();
    }

    /**
     * The image at {@code uri} as a PNG file in the cache, for the caller to delete: a PNG as it
     * is, any other image Android decodes converted. Null when it is no image Android can read.
     */
    static File toPng(Context c, Uri uri) throws IOException {
        File dir = new File(c.getCacheDir(), "clipboard-out");
        if (!dir.isDirectory() && !dir.mkdirs()) {
            throw new IOException("No clipboard directory");
        }
        File copy = File.createTempFile("out-", ".img", dir);
        boolean keep = false;
        try {
            try (InputStream in = c.getContentResolver().openInputStream(uri);
                 OutputStream out = new FileOutputStream(copy)) {
                if (in == null) {
                    return null;
                }
                long n = copyAtMost(in, out, ClipboardImage.MAX_BYTES);
                if (n < 0) {
                    throw new TooLarge();
                }
            }
            if (ClipboardImage.isPng(ClipboardImage.head(copy))) {
                keep = true;
                return copy;
            }
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(copy.getPath(), bounds);
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                return null;
            }
            Runtime rt = Runtime.getRuntime();
            long heap = rt.maxMemory() - (rt.totalMemory() - rt.freeMemory());
            if (!ClipboardImage.fits(bounds.outWidth, bounds.outHeight)
                    || (long) bounds.outWidth * bounds.outHeight * 4 > heap) {
                throw new TooLarge();
            }
            Bitmap bitmap = BitmapFactory.decodeFile(copy.getPath());
            if (bitmap == null) {
                return null;
            }
            File png = File.createTempFile("out-", ".png", dir);
            try (OutputStream out = new FileOutputStream(png)) {
                if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)) {
                    delete(png);
                    return null;
                }
            } finally {
                bitmap.recycle();
            }
            return png;
        } finally {
            if (!keep) {
                delete(copy);
            }
        }
    }

    /** An image over the host's limits; reported as {@link ClipboardImage.Result#TOO_LARGE}. */
    static final class TooLarge extends OutOfMemoryError {
    }

    /** Copies at most {@code limit} bytes; -1 when there was more. */
    static long copyAtMost(InputStream in, OutputStream out, long limit) throws IOException {
        byte[] buffer = new byte[BulkTraffic.CHUNK];
        long total = 0;
        int n;
        while ((n = in.read(buffer)) != -1) {
            if (total + n > limit) {
                return -1;
            }
            out.write(buffer, 0, n);
            total += n;
        }
        return total;
    }

    /** Removes the images before {@code image}: the clipboard holds one clip, and it replaced theirs. */
    static void keepOnly(File dir, File image) {
        File[] files = dir.listFiles();
        if (files == null) {
            return;
        }
        for (File f : files) {
            if (!f.equals(image)) {
                delete(f);
            }
        }
    }

    private static void delete(File f) {
        if (f.exists() && !f.delete()) {
            LimeLog.warning("Clipboard image not removed: " + f);
        }
    }
}
