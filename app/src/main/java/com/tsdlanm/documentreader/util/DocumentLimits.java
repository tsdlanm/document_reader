package com.tsdlanm.documentreader.util;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

public final class DocumentLimits {
    private static final long MIB = 1024L * 1024;
    private static final long MAX_COPY = 512 * MIB;
    private static final long RESERVE = 64 * MIB;
    static final long MAX_PART = 128 * MIB;

    private DocumentLimits() {
    }

    public static final class TooLarge extends IOException {
    }

    public static final class LowSpace extends IOException {
    }

    public static void copy(InputStream in, OutputStream out, File directory) throws IOException {
        byte[] buffer = new byte[64 * 1024];
        long total = 0;
        long available = 0;
        int count;
        while ((count = in.read(buffer)) != -1) {
            if (count > MAX_COPY - total) throw new TooLarge();
            // Recheck free storage at least once per MiB during a long copy.
            if (count > available) {
                available = Math.min(MIB, directory.getUsableSpace() - RESERVE);
                if (count > available) throw new LowSpace();
            }
            out.write(buffer, 0, count);
            total += count;
            available -= count;
        }
    }

    /** Check the full length before a known-size copy, then recheck space as it grows. */
    public static void checkSpace(File directory, long written, long count) throws IOException {
        if (count > MAX_COPY - written) throw new TooLarge();
        if (count > directory.getUsableSpace() - RESERVE) throw new LowSpace();
    }
}
