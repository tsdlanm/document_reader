package com.tsdlanm.documentreader.util;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.InterruptedIOException;
import java.util.concurrent.atomic.AtomicBoolean;

public class DocumentLimitsTest {
    private static final long MIB = 1024L * 1024;

    private static File storage(long bytes) {
        return new File(".") {
            @Override
            public long getUsableSpace() {
                return bytes;
            }
        };
    }

    @Test
    public void unknownLengthStopsBeforeUsingReservedSpace() {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        InputStream in = new ByteArrayInputStream(new byte[65537]);
        File dir = new File(".") {
            @Override
            public long getUsableSpace() {
                return 64 * MIB + 65536 - out.size();
            }
        };
        assertThrows(DocumentLimits.LowSpace.class, () -> new DocumentLimits.Storage(dir).copy(in, out, -1, new AtomicBoolean()));
        assertEquals(65536, out.size());
    }

    @Test
    public void reserveHasFloorPercentageAndCeiling() throws Exception {
        long[][] examples = {{100, 36}, {1024, 960}, {5120, 4864}, {20480, 19968}};
        for (long[] example : examples) {
            DocumentLimits.Storage space = new DocumentLimits.Storage(storage(example[0] * MIB));
            space.require(example[1] * MIB);
            assertThrows(DocumentLimits.LowSpace.class, () -> space.require(example[1] * MIB + 1));
        }
    }

    @Test
    public void multiGigabyteStreamUsesLongCountsAndBoundedBuffer() throws Exception {
        final long size = 4L * 1024 * MIB;
        InputStream in = new InputStream() {
            private long remaining = size;

            @Override
            public int read() {
                throw new AssertionError("Expected bulk reads");
            }

            @Override
            public int read(byte[] bytes, int off, int length) {
                if (remaining == 0) return -1;
                assertEquals(65536, bytes.length);
                int count = (int) Math.min(length, remaining);
                remaining -= count;
                return count;
            }
        };
        class Counter extends OutputStream {
            long written;

            @Override
            public void write(int b) {
                throw new AssertionError("Expected bulk writes");
            }

            @Override
            public void write(byte[] bytes, int off, int count) {
                written += count;
            }
        }
        Counter out = new Counter();
        new DocumentLimits.Storage(storage(20480 * MIB)).copy(in, out, size, new AtomicBoolean());
        assertEquals(size, out.written);
    }

    @Test
    public void knownSizeFailingPreflightReadsNothing() {
        ByteArrayInputStream in = new ByteArrayInputStream(new byte[1]);
        DocumentLimits.Storage space = new DocumentLimits.Storage(storage(100 * MIB));
        assertThrows(DocumentLimits.LowSpace.class, () ->
                space.copy(in, new ByteArrayOutputStream(), 70 * MIB, new AtomicBoolean()));
        assertEquals(1, in.available());
    }

    @Test
    public void cancelledCopyWritesNothing() {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        DocumentLimits.Storage space = new DocumentLimits.Storage(storage(2048 * MIB));
        assertThrows(InterruptedIOException.class, () ->
                space.copy(new ByteArrayInputStream(new byte[16]), out, 16, new AtomicBoolean(true)));
        assertEquals(0, out.size());
    }

    @Test
    public void reserveStaysFixedWhenFreeSpaceDrops() {
        File dir = new File(".") {
            private boolean initial = true;

            @Override
            public long getUsableSpace() {
                if (!initial) return 200 * MIB;
                initial = false;
                return 5120 * MIB;
            }
        };
        DocumentLimits.Storage space = new DocumentLimits.Storage(dir);
        assertThrows(DocumentLimits.LowSpace.class, () -> space.require(1));
    }

    @Test
    public void xmlLimitScalesWithHeap() {
        assertEquals(64 * MIB, DocumentLimits.partLimit(64 * MIB));
        assertEquals(256 * MIB, DocumentLimits.partLimit(256 * MIB));
        assertEquals(512 * MIB, DocumentLimits.partLimit(2048 * MIB));
    }

    @Test
    public void exactXmlLimitAllowsEndOfStream() throws Exception {
        InputStream in = new ZipParts.Limited(new ByteArrayInputStream(new byte[2]), 2);
        assertEquals(2, in.read(new byte[4]));
        assertEquals(-1, in.read());
    }

    @Test
    public void xmlPartsShareAllowanceIncludingSkippedBytes() throws Exception {
        ZipParts.Budget budget = new ZipParts.Budget(3);
        InputStream first = new ZipParts.Limited(new ByteArrayInputStream(new byte[2]), budget);
        assertEquals(2, first.skip(2));
        InputStream next = new ZipParts.Limited(new ByteArrayInputStream(new byte[2]), budget);
        assertEquals(1, next.read(new byte[2]));
        assertThrows(DocumentLimits.TooLarge.class, next::read);
    }
}
