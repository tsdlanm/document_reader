package com.tsdlanm.documentreader.util;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;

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
        assertThrows(DocumentLimits.LowSpace.class, () -> DocumentLimits.copy(in, out, dir));
        assertEquals(65536, out.size());
    }

    @Test
    public void annotatedCopyCountsAppendedBytes() throws Exception {
        File dir = storage(1024 * MIB);
        DocumentLimits.checkSpace(dir, 512 * MIB - 1, 1);
        assertThrows(DocumentLimits.TooLarge.class,
                () -> DocumentLimits.checkSpace(dir, 512 * MIB, 1));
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
