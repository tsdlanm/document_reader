package com.tsdlanm.documentreader.util;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class MemoryBudgetTest {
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
