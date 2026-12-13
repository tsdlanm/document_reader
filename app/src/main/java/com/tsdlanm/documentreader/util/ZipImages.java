package com.tsdlanm.documentreader.util;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;

import java.io.InputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** Decodes pictures stored in a document's zip at about the size they are shown. */
public final class ZipImages {
    private ZipImages() {
    }

    // Leave room for several visible images. Assume four bytes per pixel even for JPEG.
    static int pixelLimit(int cacheKb) {
        return Math.max(1, Math.min(2_500_000, cacheKb * 64));
    }

    static int sampleSize(int width, int height, int targetW, int maxPixels) {
        int sample = 1;
        while (sample < (1 << 30)) {
            long w = (width + (long) sample - 1) / sample;
            long h = (height + (long) sample - 1) / sample;
            if (w * h <= maxPixels && width / sample / 2 < Math.max(1, targetW)) break;
            sample *= 2;
        }
        return sample;
    }

    /** Returns null for missing, unsupported or corrupt images. EMF and WMF are drawn. */
    public static Bitmap decode(ZipFile zip, String part, int targetW, int cacheKb) {
        return decodeWhole(zip, part, targetW, pixelLimit(cacheKb), cacheKb * 1024L);
    }

    /** Legacy formats without a region decoder. This bitmap is discarded immediately
     * after painting. It does not have to fit a thumbnail cache. */
    static Bitmap decodeFallback(ZipFile zip, String part, int targetW) {
        long bytes = Math.min(64L * 1024 * 1024, Runtime.getRuntime().maxMemory() / 6);
        return decodeWhole(zip, part, targetW, (int) (bytes / 4), bytes);
    }

    private static Bitmap decodeWhole(ZipFile zip, String part, int targetW, int limit, long maxBytes) {
        try {
            ZipEntry e = zip.getEntry(part);
            if (e == null || e.getSize() > 30L * 1024 * 1024) return null;
            String lower = part.toLowerCase(java.util.Locale.ROOT);
            if (lower.endsWith(".emf") || lower.endsWith(".wmf") || lower.endsWith(".emz") || lower.endsWith(".wmz")) {
                byte[] bytes = metafile(zip, e, lower.endsWith("z"));
                return bytes == null ? null : Metafile.render(bytes, targetW, limit);
            }
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            InputStream in = zip.getInputStream(e);
            try {
                BitmapFactory.decodeStream(in, null, o);
            } finally {
                in.close();
            }
            if (o.outWidth <= 0 || o.outHeight <= 0) return null;
            int sample = sampleSize(o.outWidth, o.outHeight, targetW, limit);
            BitmapFactory.Options d = new BitmapFactory.Options();
            d.inSampleSize = sample;
            d.inPreferredConfig = Bitmap.Config.ARGB_8888;
            in = zip.getInputStream(e);
            try {
                Bitmap decoded = BitmapFactory.decodeStream(in, null, d);
                if (decoded != null && decoded.getByteCount() > maxBytes) {
                    decoded.recycle();
                    return null;
                }
                return decoded;
            } finally {
                in.close();
            }
        } catch (Exception | OutOfMemoryError ex) {
            return null;
        }
    }

    /** A Windows metafile, read whole (they are small) and drawn by {@link Metafile}. */
    static byte[] metafile(ZipFile zip, ZipEntry e, boolean gzipped) throws java.io.IOException {
        InputStream in = zip.getInputStream(e);
        try {
            if (gzipped) in = new java.util.zip.GZIPInputStream(in);
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream(
                    (int) Math.max(1024, Math.min(e.getSize(), 8L * 1024 * 1024)));
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
                if (out.size() > 30 * 1024 * 1024) return null;
            }
            return out.toByteArray();
        } finally {
            in.close();
        }
    }
}
