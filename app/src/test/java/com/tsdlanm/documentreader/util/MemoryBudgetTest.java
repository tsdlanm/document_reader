package com.tsdlanm.documentreader.util;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class MemoryBudgetTest {
    @Test
    public void decodedPicturesFitAlongsideOtherVisibleImages() {
        int limit = ZipImages.pixelLimit(2457);
        for (int[] dims : new int[][]{{1200, 1600}, {7, 1000000}, {4097, 4095}}) {
            int sample = ZipImages.sampleSize(dims[0], dims[1], 2048, limit);
            long pixels = ((dims[0] + sample - 1) / sample) * (long) ((dims[1] + sample - 1) / sample);
            org.junit.Assert.assertTrue(pixels * 4 <= 2457 * 1024 / 4);
        }
        assertEquals(1, ZipImages.sampleSize(100, 100, 100, limit));
    }

    @Test
    public void capsBitmapSharesByDeviceAndHeap() {
        assertEquals(12 * 1024, MemoryBudget.totalKb(1024, 128 * 1024, false));
        assertEquals(24 * 1024, MemoryBudget.totalKb(2048, 128 * 1024, false));
        assertEquals(12 * 1024, MemoryBudget.totalKb(4096, 128 * 1024, true));
        assertEquals(8 * 1024, MemoryBudget.totalKb(2048, 32 * 1024, false));
    }

    @Test
    public void allowsPartialEdgeTilesWhenPanning() {
        assertEquals(4 * 6 * 288, MemoryBudget.visibleKb(1080, 1920, 384, 2));
        assertEquals(4 * 6 * 576, MemoryBudget.visibleKb(1920, 1080, 384, 4));
    }
}
