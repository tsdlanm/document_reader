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
    public void zoomUsesOriginalPixelsForTheVisibleCrop() {
        PictureWindow fit = new PictureWindow(8000, 6000, 1000, 750, 0, 0, 1, 1);
        assertEquals(8, fit.sample);
        PictureWindow zoom = new PictureWindow(8000, 6000, 5000, 3750,
                0.25f, 0.5f, 0.375f, 0.625f);
        assertEquals(1, zoom.sample);
        assertEquals(2000, zoom.left);
        assertEquals(3000, zoom.right);
        assertEquals(3000, zoom.top);
        assertEquals(3750, zoom.bottom);
    }

    @Test
    public void sampleNeverLosesDetailOnTheMoreMagnifiedAxis() {
        assertEquals(1, new PictureWindow(4000, 2048, 500, 1600, 0, 0, 1, 1).sample);
        assertEquals(1, new PictureWindow(1200, 1600, 2400, 3200, 0, 0, 1, 1).sample);
        PictureWindow edge = new PictureWindow(4097, 4095, 500, 500, 0.25f, 0.25f, 1, 1);
        assertEquals(8, edge.sample);
        assertEquals(1024, edge.left);
        assertEquals(1016, edge.top);
        assertEquals(4097, edge.right);
        assertEquals(4095, edge.bottom);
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
