package com.tsdlanm.documentreader;

import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.database.Cursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;

import com.tsdlanm.documentreader.util.DocumentLimits;
import com.tsdlanm.documentreader.util.Tasks;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.zip.ZipFile;

/** Access to the document behind a content:// or file:// URI. */
final class FileSource {
    private FileSource() {
    }

    static String displayName(Context ctx, Uri uri) {
        if ("file".equals(uri.getScheme())) {
            String p = uri.getLastPathSegment();
            return p == null ? "" : p;
        }
        Cursor c = null;
        try {
            c = ctx.getContentResolver().query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null);
            if (c != null && c.moveToFirst()) {
                String n = c.getString(0);
                if (n != null) return n;
            }
        } catch (RuntimeException ignored) {
            // Some providers throw for unsupported columns.
        } finally {
            if (c != null) c.close();
        }
        String last = uri.getLastPathSegment();
        if (last == null) return "";
        int slash = last.lastIndexOf('/');
        return slash >= 0 ? last.substring(slash + 1) : last;
    }

    /** Replay the sniffed bytes when a provider only supplies a one-shot stream. */
    static DocumentType sniff(InputStream in) throws IOException {
        byte[] head = new byte[1024];
        in.mark(head.length);
        int total = 0;
        while (total < head.length) {
            int n = in.read(head, total, head.length - total);
            if (n < 0) break;
            if (n == 0) throw new IOException("No progress reading document header");
            total += n;
        }
        in.reset();
        return DocumentType.sniff(head, total);
    }

    static File readableFile(Uri uri) {
        if (!"file".equals(uri.getScheme()) || uri.getPath() == null) return null;
        File file = new File(uri.getPath());
        return file.isFile() && file.canRead() ? file : null;
    }

    static AssetFileDescriptor openAsset(Context ctx, Uri uri) throws IOException {
        AssetFileDescriptor asset = ctx.getContentResolver().openAssetFileDescriptor(uri, "r");
        if (asset == null) throw new IOException("Cannot open document");
        return asset;
    }

    /** ZipFile opens its own handle. Only try a whole file, never a pipe or a subrange. */
    static ZipFile tryDirectZip(AssetFileDescriptor asset) {
        ParcelFileDescriptor descriptor = asset.getParcelFileDescriptor();
        long size = descriptor.getStatSize();
        if (size < 0 || asset.getStartOffset() != 0 || asset.getLength() != size) return null;
        try {
            // Some Android versions/providers disallow reopening a descriptor as a path.
            return new ZipFile("/proc/self/fd/" + descriptor.getFd());
        } catch (IOException | SecurityException ignored) {
            return null;
        }
    }

    static File copyToCache(Context ctx, InputStream in, long length, AtomicBoolean cancelled)
            throws IOException {
        File dir = new File(ctx.getCacheDir(), "open");
        if (!dir.isDirectory() && !dir.mkdirs() && !dir.isDirectory()) throw new IOException("No cache dir");
        session.cleanOnce(dir);
        File out = File.createTempFile("doc_", ".tmp", dir);
        boolean complete = false;
        try {
            try (OutputStream os = new FileOutputStream(out)) {
                new DocumentLimits.Storage(dir).copy(in, os, length, cancelled);
            }
            complete = true;
            return out;
        } finally {
            //noinspection ResultOfMethodCallIgnored
            if (!complete) out.delete();
        }
    }

    private static final Session session = new Session();

    static void onStartup(Context context) {
        Context app = context.getApplicationContext();
        Tasks.io().execute(() -> session.cleanOnce(new File(app.getCacheDir(), "open")));
    }

    static File annotationCopy(Context context) throws IOException {
        File dir = new File(context.getCacheDir(), "open");
        if (!dir.isDirectory() && !dir.mkdirs() && !dir.isDirectory()) throw new IOException("No cache dir");
        session.cleanOnce(dir);
        return File.createTempFile("flat_", ".pdf", dir);
    }

    /** Both activities and both copy paths share a single process. Every writer waits for
     * the first sweep before creating its file. Later viewers never sweep live copies. */
    static final class Session {
        private boolean cleaned;

        synchronized void cleanOnce(File dir) {
            if (cleaned) return;
            File[] files = dir.listFiles();
            if (files == null && dir.exists()) return;
            if (files != null) {
                for (File f : files) {
                    String name = f.getName();
                    if ((name.startsWith("doc_") || name.startsWith("flat_")) && f.isFile()) {
                        //noinspection ResultOfMethodCallIgnored
                        f.delete();
                    }
                }
            }
            cleaned = true;
        }
    }
}
