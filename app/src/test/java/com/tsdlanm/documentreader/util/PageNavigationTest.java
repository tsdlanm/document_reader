package com.tsdlanm.documentreader.util;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class PageNavigationTest {
    @Test
    public void landscapePdfDoesNotAdvanceOnEveryReopen() {
        float gap = 18, height = 1080 * 9f / 16, step = height + gap;
        int page = 19;
        for (int i = 0; i < 10; i++) {
            float top = gap + page * step;
            float y = PageNavigation.target(top, top + height, gap, 1, 168, 2100);
            page = (int) ((y + 1050 - gap) / step);
            assertEquals(19, page);
        }
    }

    @Test
    public void selectingAClampedPageLastsUntilScrollOrZoom() {
        PageNavigation nav = new PageNavigation();
        nav.select(1, -168, 1);
        nav.moved(-168, 1);
        assertEquals(1, nav.current(2, 5, -168, 400, 168));
        nav.moved(40, 1);
        assertEquals(2, nav.current(2, 5, 40, 400, 168));
        nav.select(3, 400, 1);
        assertEquals(3, nav.current(2, 5, 400, 400, 168));
        nav.moved(400, 2);
        assertEquals(2, nav.current(2, 5, 400, 2900, 168));
    }

    @Test
    public void manualScrollReachesBothEndsEvenWithSeveralPagesOnScreen() {
        PageNavigation nav = new PageNavigation();
        assertEquals(0, nav.current(1, 500, -168, 300000, 168));
        assertEquals(499, nav.current(498, 500, 300000, 300000, 168));
        assertEquals(43, nav.current(43, 500, 26000, 300000, 168));
    }
}
