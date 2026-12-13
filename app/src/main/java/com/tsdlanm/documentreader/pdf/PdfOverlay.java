package com.tsdlanm.documentreader.pdf;

import android.annotation.TargetApi;
import android.content.Context;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.ParcelFileDescriptor;
import android.os.ProxyFileDescriptorCallback;
import android.os.storage.StorageManager;
import android.system.ErrnoException;
import android.system.OsConstants;

import java.io.FileInputStream;
import java.io.IOException;

/** Presents the original PDF and its incremental annotation update as one seekable file. */
@TargetApi(26)
public final class PdfOverlay extends ProxyFileDescriptorCallback {
    private final ParcelFileDescriptor.AutoCloseInputStream source;
    private final long length;
    private final PdfAnnotations.Update update;
    private final HandlerThread worker = new HandlerThread("pdf-overlay");

    private PdfOverlay(FileInputStream original, PdfAnnotations.Update update) throws IOException {
        length = original.getChannel().size();
        this.update = update;
        source = new ParcelFileDescriptor.AutoCloseInputStream(ParcelFileDescriptor.dup(original.getFD()));
    }

    public static PdfEngine open(Context context, FileInputStream original, PdfAnnotations.Update update)
            throws IOException {
        PdfOverlay callback = new PdfOverlay(original, update);
        ParcelFileDescriptor descriptor = null;
        try {
            callback.worker.start();
            descriptor = context.getSystemService(StorageManager.class).openProxyFileDescriptor(
                    ParcelFileDescriptor.MODE_READ_ONLY, callback, new Handler(callback.worker.getLooper()));
            return PdfEngine.open(descriptor);
        } catch (IOException | RuntimeException | OutOfMemoryError error) {
            if (descriptor == null) callback.onRelease();
            else descriptor.close();
            throw error;
        }
    }

    @Override
    public long onGetSize() {
        return length + update.size();
    }

    @Override
    public int onRead(long offset, int size, byte[] data) throws ErrnoException {
        try {
            return update.read(source.getChannel(), length, offset, size, data);
        } catch (IOException error) {
            throw new ErrnoException("read", OsConstants.EIO, error);
        }
    }

    @Override
    public void onRelease() {
        try {
            source.close();
        } catch (IOException ignored) {
        } finally {
            worker.quitSafely();
        }
    }
}
