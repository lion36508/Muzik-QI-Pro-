package org.schabi.newpipe;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.schabi.newpipe.streams.io.StoredFileHelper;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/**
 * Publishes a finished download from app-private storage into the public
 * MediaStore collections (Movies/Muzik QI Pro or Music/Muzik QI Pro) so it
 * is visible in the phone Gallery and other players, not only inside the app.
 * On any failure the original private file is kept untouched.
 */
public final class MediaStorePublisher {
    private static final String TAG = "MediaStorePublisher";
    private static final String FOLDER = "Muzik QI Pro";

    private MediaStorePublisher() {
    }

    /**
     * @return a StoredFileHelper for the published public copy, or null if
     * publishing failed (caller keeps the private original).
     */
    @Nullable
    public static StoredFileHelper publish(@NonNull final Context context,
                                           @NonNull final StoredFileHelper storage,
                                           final boolean isVideo) {
        try {
            final String name = storage.getName();
            if (name == null || name.isEmpty()) {
                return null;
            }
            final String mime = storage.getType();
            final long expectedLength = storage.length();
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                return publishViaMediaStore(context, storage, name, mime, isVideo,
                        expectedLength);
            }
            return publishLegacy(context, storage, name, mime, isVideo, expectedLength);
        } catch (final Exception e) {
            Log.w(TAG, "Could not publish download to Gallery", e);
            return null;
        }
    }

    @Nullable
    private static StoredFileHelper publishViaMediaStore(
            @NonNull final Context context, @NonNull final StoredFileHelper storage,
            @NonNull final String name, @Nullable final String mime, final boolean isVideo,
            final long expectedLength) throws IOException {
        final ContentResolver resolver = context.getContentResolver();
        final Uri collection = isVideo
                ? MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                : MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);
        final ContentValues values = new ContentValues();
        values.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
        if (mime != null && !mime.isEmpty()) {
            values.put(MediaStore.MediaColumns.MIME_TYPE, mime);
        }
        values.put(MediaStore.MediaColumns.RELATIVE_PATH,
                (isVideo ? Environment.DIRECTORY_MOVIES : Environment.DIRECTORY_MUSIC)
                        + "/" + FOLDER);
        values.put(MediaStore.MediaColumns.IS_PENDING, 1);
        final Uri itemUri = resolver.insert(collection, values);
        if (itemUri == null) {
            return null;
        }
        boolean ok = false;
        try {
            final long copied;
            try (InputStream in = openInput(context, storage);
                 OutputStream out = resolver.openOutputStream(itemUri)) {
                if (in == null || out == null) {
                    throw new IOException("Could not open download streams");
                }
                copied = copy(in, out);
            }
            if (expectedLength > 0 && copied != expectedLength) {
                throw new IOException("Published copy size mismatch");
            }
            final ContentValues done = new ContentValues();
            done.put(MediaStore.MediaColumns.IS_PENDING, 0);
            resolver.update(itemUri, done, null, null);
            ok = true;
        } finally {
            if (!ok) {
                resolver.delete(itemUri, null, null);
            }
        }
        final StoredFileHelper published = new StoredFileHelper(context, itemUri, mime);
        deletePrivateOriginal(storage);
        return published;
    }

    @Nullable
    private static StoredFileHelper publishLegacy(
            @NonNull final Context context, @NonNull final StoredFileHelper storage,
            @NonNull final String name, @Nullable final String mime, final boolean isVideo,
            final long expectedLength) throws IOException {
        final File publicDir = new File(
                Environment.getExternalStoragePublicDirectory(
                        isVideo ? Environment.DIRECTORY_MOVIES : Environment.DIRECTORY_MUSIC),
                FOLDER);
        if (!publicDir.exists() && !publicDir.mkdirs()) {
            return null;
        }
        File target = new File(publicDir, name);
        int suffix = 1;
        while (target.exists()) {
            final int dot = name.lastIndexOf('.');
            final String renamed = dot > 0
                    ? name.substring(0, dot) + " (" + suffix + ")" + name.substring(dot)
                    : name + " (" + suffix + ")";
            target = new File(publicDir, renamed);
            suffix++;
        }
        final long copied;
        try (InputStream in = openInput(context, storage);
             OutputStream out = new FileOutputStream(target)) {
            if (in == null) {
                throw new IOException("Could not open download");
            }
            copied = copy(in, out);
        }
        if (expectedLength > 0 && copied != expectedLength) {
            //noinspection ResultOfMethodCallIgnored
            target.delete();
            return null;
        }
        MediaScannerConnection.scanFile(context, new String[]{target.getAbsolutePath()},
                mime != null ? new String[]{mime} : null, null);
        final StoredFileHelper published =
                new StoredFileHelper(context, Uri.fromFile(target), mime);
        deletePrivateOriginal(storage);
        return published;
    }

    @Nullable
    private static InputStream openInput(@NonNull final Context context,
                                         @NonNull final StoredFileHelper storage)
            throws IOException {
        final Uri uri = storage.getUri();
        if ("file".equals(uri.getScheme()) && uri.getPath() != null) {
            return new FileInputStream(new File(uri.getPath()));
        }
        return context.getContentResolver().openInputStream(uri);
    }

    private static long copy(@NonNull final InputStream in,
                             @NonNull final OutputStream out) throws IOException {
        final byte[] buffer = new byte[64 * 1024];
        long total = 0;
        int read;
        while ((read = in.read(buffer)) != -1) {
            out.write(buffer, 0, read);
            total += read;
        }
        out.flush();
        return total;
    }

    private static void deletePrivateOriginal(@NonNull final StoredFileHelper storage) {
        try {
            final Uri uri = storage.getUri();
            if ("file".equals(uri.getScheme()) && uri.getPath() != null
                    && uri.getPath().contains("/Android/data/")) {
                //noinspection ResultOfMethodCallIgnored
                new File(uri.getPath()).delete();
            }
        } catch (final Exception ignored) {
            // Keeping the private copy is harmless; the public one is canonical.
        }
    }
}
