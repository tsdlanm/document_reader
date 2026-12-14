package com.tsdlanm.documentreader;

import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.provider.OpenableColumns;

import com.tsdlanm.documentreader.util.CacheSpace;
import com.tsdlanm.documentreader.util.Tasks;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.concurrent.atomic.AtomicBoolean;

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

    /** Replay the header so even a one-shot provider can supply the full copy. */
    static DocumentType sniff(InputStream in) throws IOException {
        byte[] head = new byte[1024];
        in.mark(head.length);
        int total = 0;
        while (total < head.length) {
            int n = in.read(head, total, head.length - total);
            if (n < 0) break;
            if (n == 0) throw new IOException("No progress reading header");
            total += n;
        }
        in.reset();
        return DocumentType.sniff(head, total);
    }

    static File localFile(Context ctx, Uri uri, InputStream in, long length, AtomicBoolean cancelled)
            throws IOException {
        if ("file".equals(uri.getScheme()) && uri.getPath() != null) {
            File f = new File(uri.getPath());
            if (f.canRead()) return f;
        }
        return copy(cacheDir(ctx), in, length, cancelled);
    }

    static File copy(File dir, InputStream in, long length, AtomicBoolean cancelled) throws IOException {
        CacheSpace space = new CacheSpace(dir, cancelled);
        space.require(Math.max(0, length));
        File out = File.createTempFile("doc_", ".tmp", dir);
        boolean complete = false;
        try {
            try (OutputStream os = new FileOutputStream(out)) {
                byte[] buf = new byte[64 * 1024];
                while (true) {
                    space.checkCancelled();
                    int n = in.read(buf);
                    if (n < 0) break;
                    if (n == 0) throw new IOException("No progress copying document");
                    space.beforeWrite(n);
                    os.write(buf, 0, n);
                }
            }
            space.checkCancelled();
            complete = true;
            return out;
        } finally {
            //noinspection ResultOfMethodCallIgnored
            if (!complete) out.delete();
        }
    }

    static boolean isCacheCopy(Context ctx, File f) {
        File dir = new File(ctx.getCacheDir(), "open");
        return dir.equals(f.getParentFile());
    }

    private static final Session session = new Session();

    static void onStartup(Context ctx) {
        Context app = ctx.getApplicationContext();
        Tasks.io().execute(() -> session.cleanOnce(new File(app.getCacheDir(), "open")));
    }

    static File cacheDir(Context ctx) throws IOException {
        File dir = new File(ctx.getCacheDir(), "open");
        if (!dir.isDirectory() && !dir.mkdirs() && !dir.isDirectory()) throw new IOException("No cache dir");
        session.cleanOnce(dir);
        return dir;
    }

    /** All writers in the process wait for this sweep before creating their own files. */
    static final class Session {
        private boolean cleaned;

        synchronized void cleanOnce(File dir) {
            if (cleaned) return;
            cleaned = true;
            File[] files = dir.listFiles();
            if (files == null) return;
            for (File file : files) {
                String name = file.getName();
                if ((name.startsWith("doc_") || name.startsWith("flat_")) && file.isFile()) {
                    //noinspection ResultOfMethodCallIgnored
                    file.delete();
                }
            }
        }
    }
}
