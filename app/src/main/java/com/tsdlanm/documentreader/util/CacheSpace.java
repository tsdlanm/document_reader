package com.tsdlanm.documentreader.util;

import java.io.File;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.util.concurrent.atomic.AtomicBoolean;

/** Storage checks shared by document copies and annotated PDFs. */
public final class CacheSpace {
    public static final int MIB = 1024 * 1024;

    public static final class LowSpace extends IOException {
    }

    private final File dir;
    private final AtomicBoolean cancelled;
    private final long reserve;
    private long remaining;

    public CacheSpace(File dir, AtomicBoolean cancelled) {
        this.dir = dir;
        this.cancelled = cancelled;
        // Fix the reserve at the start so a long copy cannot gradually consume it.
        reserve = Math.max(5L * MIB, Math.min(32L * MIB, dir.getUsableSpace() / 50));
    }

    public void checkCancelled() throws InterruptedIOException {
        if (cancelled.get()) throw new InterruptedIOException();
    }

    public void require(long bytes) throws IOException {
        checkCancelled();
        long available = dir.getUsableSpace() - reserve;
        if (bytes > available) throw new LowSpace();
        remaining = Math.min(MIB, available);
    }

    /** Recheck at least once per MiB, even if a provider understates the length. */
    public void beforeWrite(int bytes) throws IOException {
        checkCancelled();
        if (bytes > remaining) require(bytes);
        remaining -= bytes;
    }
}
