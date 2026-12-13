package com.tsdlanm.documentreader;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.io.BufferedInputStream;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;

public class FileSourceTest {
    @org.junit.Rule
    public org.junit.rules.TemporaryFolder tmp = new org.junit.rules.TemporaryFolder();

    @Test
    public void newSessionCleansCrashRemnantsButKeepsLiveCopies() throws Exception {
        java.io.File original = tmp.newFile("doc_aborted.tmp");
        java.io.File pdf = tmp.newFile("flat_aborted.pdf");
        java.io.File unrelated = tmp.newFile("other.txt");
        FileSource.Session session = new FileSource.Session();
        session.cleanOnce(tmp.getRoot());
        org.junit.Assert.assertFalse(original.exists());
        org.junit.Assert.assertFalse(pdf.exists());
        org.junit.Assert.assertTrue(unrelated.exists());
        java.io.File active = tmp.newFile("doc_active.tmp");
        session.cleanOnce(tmp.getRoot());
        org.junit.Assert.assertTrue(active.exists());
    }

    @Test
    public void headerDetectionReplaysEveryByteFromShortAndLongStreams() throws Exception {
        for (int size : new int[]{4, 1024, 1025, 9000}) {
            byte[] data = new byte[size];
            data[0] = 'P';
            data[1] = 'K';
            data[2] = 3;
            data[3] = 4;
            for (int i = 4; i < size; i++) data[i] = (byte) i;
            try (BufferedInputStream in = new BufferedInputStream(new ByteArrayInputStream(data), 1024)) {
                assertEquals(DocumentType.ZIP, FileSource.sniff(in));
                ByteArrayOutputStream copy = new ByteArrayOutputStream();
                byte[] buffer = new byte[333];
                int count;
                while ((count = in.read(buffer)) != -1) copy.write(buffer, 0, count);
                assertArrayEquals(data, copy.toByteArray());
            }
        }
    }
}
