package com.tsdlanm.documentreader.util;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.io.OutputStream;
import java.util.concurrent.atomic.AtomicBoolean;

public final class DocumentLimits {
    private static final long MIB = 1024L * 1024;

    private DocumentLimits() {
    }

    public static final class TooLarge extends IOException {
    }

    public static final class LowSpace extends IOException {
    }

    /** Keep the initial reserve fixed even as the cache grows. */
    public static final class Storage {
        private final File directory;
        private final long reserve;

        public Storage(File directory) {
            this.directory = directory;
            reserve = Math.max(64 * MIB, Math.min(512 * MIB, directory.getUsableSpace() / 20));
        }

        public void require(long bytes) throws LowSpace {
            if (bytes > directory.getUsableSpace() - reserve) throw new LowSpace();
        }

        public void copy(InputStream in, OutputStream out, long length, AtomicBoolean cancelled)
                throws IOException {
            if (length >= 0) require(length);
            byte[] buffer = new byte[64 * 1024];
            long available = 0;
            while (true) {
                if (cancelled.get()) throw new InterruptedIOException();
                int count = in.read(buffer);
                if (count < 0) return;
                if (count == 0) throw new IOException("No progress reading document");
                // A provider can omit or understate the length. Recheck at least once per MiB.
                if (count > available) {
                    available = Math.min(MIB, directory.getUsableSpace() - reserve);
                    if (count > available) throw new LowSpace();
                }
                out.write(buffer, 0, count);
                available -= count;
            }
        }
    }

    /** Uncompressed XML is streamed. Limit work separately from the on-disk file size. */
    static long partLimit(long heap) {
        return Math.max(32 * MIB, Math.min(512 * MIB, heap));
    }

    static long heapAvailable() {
        Runtime runtime = Runtime.getRuntime();
        return runtime.maxMemory() - (runtime.totalMemory() - runtime.freeMemory());
    }

    public static void checkHeap() throws TooLarge {
        long reserve = Math.min(16 * MIB, Runtime.getRuntime().maxMemory() / 10);
        if (heapAvailable() < reserve) throw new TooLarge();
    }
}
