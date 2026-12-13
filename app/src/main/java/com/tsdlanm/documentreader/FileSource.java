package com.tsdlanm.documentreader;

import android.content.ContentResolver;
import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.database.Cursor;
import android.os.ParcelFileDescriptor;
import android.net.Uri;
import android.provider.OpenableColumns;

import com.tsdlanm.documentreader.util.DocumentLimits;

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

    static int readHead(ContentResolver cr, Uri uri, byte[] buf) throws IOException {
        InputStream in = cr.openInputStream(uri);
        if (in == null) throw new IOException("Cannot open");
        try {
            int total = 0;
            while (total < buf.length) {
                int n = in.read(buf, total, buf.length - total);
                if (n < 0) break;
                total += n;
            }
            return total;
        } finally {
            in.close();
        }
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

    static File copyToCache(Context ctx, AssetFileDescriptor asset, AtomicBoolean cancelled)
            throws IOException {
        File dir = new File(ctx.getCacheDir(), "open");
        if (!dir.isDirectory() && !dir.mkdirs() && !dir.isDirectory()) throw new IOException("No cache dir");
        clearStaleCopies(dir);
        long length = asset.getLength();
        File out = File.createTempFile("doc_", ".tmp", dir);
        boolean complete = false;
        try {
            try (InputStream in = asset.createInputStream();
                 OutputStream os = new FileOutputStream(out)) {
                new DocumentLimits.Storage(dir).copy(in, os, length, cancelled);
            }
            complete = true;
            return out;
        } finally {
            //noinspection ResultOfMethodCallIgnored
            if (!complete) out.delete();
        }
    }

    /** Removes copies left behind by earlier sessions (e.g. after a crash). */
    private static void clearStaleCopies(File dir) {
        // A second viewer may still be writing or reading a recent copy.
        long cutoff = System.currentTimeMillis() - 24L * 60 * 60 * 1000;
        File[] files = dir.listFiles();
        if (files == null) return;
        for (File f : files) {
            if (f.lastModified() < cutoff) {
                //noinspection ResultOfMethodCallIgnored
                f.delete();
            }
        }
    }
}
