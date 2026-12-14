package com.tsdlanm.documentreader.util;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.BitmapRegionDecoder;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;

import java.io.IOException;
import java.io.InputStream;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** One worker-owned source per viewer. Only the current decoder is retained.
 * Draws into software page or sheet bitmaps, never directly onto the display. */
public final class PictureSource {
    private String part;
    private BitmapRegionDecoder decoder;
    private byte[] vector;
    private Bitmap fallback;
    private int fallbackWidth;

    public void clear() {
        if (decoder != null) decoder.recycle();
        decoder = null;
        vector = null;
        releaseFallback();
        part = null;
    }

    private void releaseFallback() {
        if (fallback != null) fallback.recycle();
        fallback = null;
        fallbackWidth = 0;
    }

    @SuppressWarnings("deprecation") // The stream overload with a boolean also works on API 23–30.
    private void open(ZipFile zip, String name) throws IOException {
        if (name.equals(part)) return;
        clear();
        ZipEntry entry = zip.getEntry(name);
        if (entry == null || entry.getSize() > 30L * 1024 * 1024) throw new IOException("Invalid image");
        String lower = name.toLowerCase(Locale.ROOT);
        if (lower.endsWith(".emf") || lower.endsWith(".wmf") || lower.endsWith(".emz") || lower.endsWith(".wmz")) {
            vector = ZipImages.metafile(zip, entry, lower.endsWith("z"));
        } else {
            try (InputStream in = zip.getInputStream(entry)) {
                decoder = BitmapRegionDecoder.newInstance(in, false);
            } catch (IOException | IllegalArgumentException ignored) {
                // Some formats only support BitmapFactory. Cache this fact for the next tile.
            }
        }
        part = name;
    }

    public boolean draw(Canvas canvas, ZipFile zip, String name, RectF box, float[] crop,
                        float scale, Paint paint) {
        if (zip == null || name == null || box.isEmpty() || scale <= 0) return false;
        RectF visible = new RectF(box);
        Rect clip = canvas.getClipBounds();
        if (!visible.intersect(clip.left, clip.top, clip.right, clip.bottom)) return true;
        RectF full = new RectF(box);
        if (crop != null) {
            float x = 1 - crop[0] - crop[2], y = 1 - crop[1] - crop[3];
            if (x <= 0 || y <= 0) return false;
            float w = box.width() / x, h = box.height() / y;
            full.set(box.left - w * crop[0], box.top - h * crop[1],
                    box.right + w * crop[2], box.bottom + h * crop[3]);
        }
        if (!visible.intersect(full)) return true;
        int save = canvas.save();
        try {
            canvas.clipRect(box);
            open(zip, name);
            if (decoder != null) return raster(canvas, full, visible, scale, paint);
            if (vector != null) {
                int w = Math.max(1, (int) Math.ceil(visible.width() * scale));
                int h = Math.max(1, (int) Math.ceil(visible.height() * scale));
                RectF bounds = new RectF(full);
                bounds.offset(-visible.left, -visible.top);
                float sx = w / visible.width(), sy = h / visible.height();
                bounds.set(bounds.left * sx, bounds.top * sy, bounds.right * sx, bounds.bottom * sy);
                return paintBitmap(canvas, Metafile.render(vector, w, h, bounds), visible, paint);
            }
            // Adjacent tiles of a legacy image share one decode on this worker.
            // A larger zoom always requests source detail again.
            int width = Math.max(1, Math.round(full.width() * scale));
            if (width > fallbackWidth || width * 2L < fallbackWidth) {
                releaseFallback();
                fallback = ZipImages.decodeFallback(zip, name, width);
                fallbackWidth = width;
            }
            if (fallback == null) return false;
            canvas.drawBitmap(fallback, null, full, paint);
            return true;
        } catch (IOException | RuntimeException | OutOfMemoryError ex) {
            clear();
            return false;
        } finally {
            canvas.restoreToCount(save);
        }
    }

    private boolean raster(Canvas c, RectF full, RectF v, float scale, Paint paint) {
        int width = decoder.getWidth(), height = decoder.getHeight();
        PictureWindow window = new PictureWindow(width, height, full.width() * scale, full.height() * scale,
                (v.left - full.left) / full.width(), (v.top - full.top) / full.height(),
                (v.right - full.left) / full.width(), (v.bottom - full.top) / full.height());
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inPreferredConfig = Bitmap.Config.ARGB_8888;
        int step = window.sample;
        options.inSampleSize = step;
        int span = PictureWindow.SIDE * step;
        float dx = full.width() / width, dy = full.height() / height;
        Rect source = new Rect();
        RectF target = new RectF();
        for (int y = window.top; y < window.bottom; y += span) {
            for (int x = window.left; x < window.right; x += span) {
                if (Thread.currentThread().isInterrupted()) return false;
                int endX = Math.min(window.right, x + span);
                int endY = Math.min(window.bottom, y + span);
                // One extra sample around each cut supplies the bilinear filter at seams.
                source.set(Math.max(0, x - step), Math.max(0, y - step),
                        Math.min(width, endX + step), Math.min(height, endY + step));
                target.set(full.left + source.left * dx, full.top + source.top * dy,
                        full.left + source.right * dx, full.top + source.bottom * dy);
                int save = c.save();
                try {
                    c.clipRect(full.left + x * dx, full.top + y * dy,
                            full.left + endX * dx, full.top + endY * dy);
                    if (!paintBitmap(c, decoder.decodeRegion(source, options), target, paint)) return false;
                } finally {
                    c.restoreToCount(save);
                }
            }
        }
        return true;
    }

    private static boolean paintBitmap(Canvas c, Bitmap bitmap, RectF target, Paint paint) {
        if (bitmap == null) return false;
        try {
            c.drawBitmap(bitmap, null, target, paint);
            return true;
        } finally {
            bitmap.recycle();
        }
    }
}
