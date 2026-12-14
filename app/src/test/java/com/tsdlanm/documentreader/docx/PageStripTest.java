package com.tsdlanm.documentreader.docx;

import org.junit.Test;

import static org.junit.Assert.*;

public class PageStripTest {
    private static final int HEIGHT = 2100;
    private static final int INSET = 168;
    private static final float SLIDE = 1032 * 9f / 16;

    private PageStrip slides(int count) {
        PageStrip strip = new PageStrip();
        strip.reset(24);
        for (int i = 0; i < count; i++) strip.append(SLIDE);
        return strip;
    }

    @Test
    public void restoreWaitsForRoomBelowSlideTwenty() {
        PageStrip strip = slides(20);
        assertFalse(strip.ready(19, 1, INSET, HEIGHT));
        float oldClamp = strip.height() - HEIGHT;
        assertEquals(18, strip.pageAt(oldClamp + HEIGHT / 2f));
        for (int i = 0; i < 6; i++) strip.append(SLIDE);
        assertTrue(strip.ready(19, 1, INSET, HEIGHT));
        float sy = strip.target(19, 1, INSET, HEIGHT);
        assertEquals(19, strip.pageAt(sy + HEIGHT / 2f));
        assertTrue(sy <= strip.height() - HEIGHT);
    }

    @Test
    public void distantBookmarksUseRegularBatches() {
        PageStrip strip = slides(6);
        int target = 499;
        while (!strip.ready(target, 1, INSET, HEIGHT) && strip.size() < 510) {
            for (int i = 0; i < 6; i++) strip.append(SLIDE);
        }
        assertEquals(504, strip.size());
        assertEquals(target, strip.pageAt(strip.target(target, 1, INSET, HEIGHT) + HEIGHT / 2f));
    }

    @Test
    public void visiblePreviewsExceedSixMiBOnPortraitScreen() {
        PageStrip strip = slides(6);
        int count = strip.pageAt(HEIGHT - INSET) + 1;
        assertEquals(4, count);
        long kb = PageStrip.previewKb(1600, 900, 1032f / 1600);
        assertTrue(kb * 2 <= 6144);
        assertTrue(kb * count > 6144);
    }

    @Test
    public void appendingAndResizingKeepWordPagesAligned() {
        PageStrip strip = new PageStrip();
        strip.reset(24);
        for (int i = 0; i < 1000; i++) strip.append(1500);
        assertEquals(24 + 999 * 1524, strip.top(999), 0f);
        assertEquals(24 + 1000 * 1524, strip.height(), 0f);
        assertEquals(500 * 1524 - INSET, strip.target(500, 1, INSET, HEIGHT), 0f);
        strip.reset(16);
        strip.append(1200);
        assertEquals(1, strip.size());
        assertEquals(16, strip.top(0), 0f);
        assertEquals(1232, strip.height(), 0f);
        assertFalse(strip.ready(999, 1, INSET, HEIGHT));
    }
}
