package com.tsdlanm.documentreader;

import com.tsdlanm.documentreader.util.CacheSpace;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.BufferedInputStream;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.nio.file.Files;
import java.util.concurrent.atomic.AtomicBoolean;

import static com.tsdlanm.documentreader.util.CacheSpace.MIB;
import static org.junit.Assert.*;

public class FileSourceTest {
    @Rule public TemporaryFolder tmp = new TemporaryFolder();
    private final AtomicBoolean cancelled = new AtomicBoolean();

    private File storage(long bytes) {
        return new File(tmp.getRoot().getPath()) {
            @Override public long getUsableSpace() {
                return bytes;
            }
        };
    }

    @Test public void sweepOnlyRemovesOldCopiesOnce() throws IOException {
        FileSource.Session session = new FileSource.Session();
        File abandoned = tmp.newFile("doc_old");
        File annotation = tmp.newFile("flat_old");
        File other = tmp.newFile("keep");
        session.cleanOnce(tmp.getRoot());
        assertFalse(abandoned.exists());
        assertFalse(annotation.exists());
        File active = tmp.newFile("doc_active.tmp");
        File activePdf = tmp.newFile("flat_active.pdf");
        session.cleanOnce(tmp.getRoot());
        assertTrue(active.exists());
        assertTrue(activePdf.exists());
        assertTrue(other.exists());
    }

    @Test public void headerAndRemainderUseOneStream() throws IOException {
        byte[] bytes = new byte[130000];
        new java.util.Random(42).nextBytes(bytes);
        bytes[0] = 'P';
        bytes[1] = 'K';
        bytes[2] = 3;
        bytes[3] = 4;
        try (InputStream in = new BufferedInputStream(new ByteArrayInputStream(bytes), 1024)) {
            assertEquals(DocumentType.ZIP, FileSource.sniff(in));
            File copy = FileSource.copy(storage(6L * MIB), in, -1, cancelled);
            assertArrayEquals(bytes, Files.readAllBytes(copy.toPath()));
        }
    }

    @Test public void knownSizeRejectedBeforeReadingOrCreatingFile() {
        ByteArrayInputStream in = new ByteArrayInputStream(new byte[20]);
        assertThrows(CacheSpace.LowSpace.class, () ->
                FileSource.copy(storage(50L * MIB), in, 45L * MIB + 1, cancelled));
        assertEquals(20, in.available());
        assertEquals(0, tmp.getRoot().list().length);
    }

    @Test public void initialReserveHasFloorPercentageAndCeiling() throws IOException {
        for (long[] limits : new long[][]{{50, 45}, {500, 490}, {4096, 4064}}) {
            CacheSpace space = new CacheSpace(storage(limits[0] * MIB), cancelled);
            space.require(limits[1] * MIB);
            assertThrows(CacheSpace.LowSpace.class, () -> space.require(limits[1] * MIB + 1));
        }
    }

    @Test public void decliningSpaceStopsUnknownLengthAndDeletesPartialFile() {
        File dir = new File(tmp.getRoot().getPath()) {
            @Override public long getUsableSpace() {
                File[] files = listFiles();
                return files.length == 0 || files[0].length() < MIB ? 500L * MIB : 9L * MIB;
            }
        };
        InputStream in = new ByteArrayInputStream(new byte[MIB + 1]);
        assertThrows(CacheSpace.LowSpace.class, () -> FileSource.copy(dir, in, -1, cancelled));
        assertEquals(0, tmp.getRoot().list().length);
    }

    @Test public void cancellationDuringReadDeletesIncompleteCopy() {
        InputStream in = new ByteArrayInputStream(new byte[MIB]) {
            @Override public int read(byte[] bytes, int offset, int length) {
                if (pos > 0) cancelled.set(true);
                return super.read(bytes, offset, length);
            }
        };
        assertThrows(InterruptedIOException.class, () -> FileSource.copy(storage(9L * MIB), in, MIB, cancelled));
        assertEquals(0, tmp.getRoot().list().length);
    }
}
