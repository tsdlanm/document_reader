package com.tsdlanm.documentreader;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.io.BufferedInputStream;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;

public class FileSourceTest {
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
