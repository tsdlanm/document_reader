package com.tsdlanm.documentreader.util;

/** Shared by the page indicator, bookmarks and explicit jumps in the PDF and Office views. */
public final class PageNavigation {
    private int selected = -1;
    private float selectedY, selectedZoom;

    /** Keep the top of a tall page visible. Centre short pages when the next page would
     * otherwise occupy the middle of the screen. The view clamps this to the scroll range. */
    public static float target(float top, float bottom, float gap, float zoom, int inset, int viewport) {
        float alignTop = (top - gap) * zoom - inset;
        if (bottom * zoom > alignTop + viewport / 2f) return alignTop;
        return (top + bottom) * zoom / 2f - viewport / 2f;
    }

    /** A short first or last page may never reach the centre. Remember the actual destination
     * after clamping so a redraw or immediate pause cannot change the requested page. */
    public void select(int index, float y, float zoom) {
        selected = index;
        selectedY = y;
        selectedZoom = zoom;
    }

    public int selected() {
        return selected;
    }

    public void moved(float y, float zoom) {
        if (zoom != selectedZoom || Math.abs(y - selectedY) >= 1f) selected = -1;
    }

    public int current(int centre, int count, float y, float maxY, int inset) {
        if (selected >= 0 && selected < count) return selected;
        if (y <= -inset || count <= 1) return 0;
        if (maxY > 0 && y >= maxY) return count - 1;
        return centre;
    }
}
