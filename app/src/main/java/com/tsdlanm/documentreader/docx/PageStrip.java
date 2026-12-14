package com.tsdlanm.documentreader.docx;

import java.util.Arrays;

/** Vertical page positions at fit-to-width. Only a change of scale requires rebuilding them. */
final class PageStrip {
    private float[] tops = new float[16];
    private int count;
    private float end, gap;

    void reset(float spacing) {
        gap = spacing;
        end = gap;
        count = 0;
    }

    void append(float height) {
        if (count == tops.length) tops = Arrays.copyOf(tops, count * 2);
        tops[count++] = end;
        end += height + gap;
    }

    int size() {
        return count;
    }

    float top(int i) {
        return tops[i];
    }

    float height() {
        return end;
    }

    int pageAt(float y) {
        int lo = 0, hi = count - 1, ans = 0;
        while (lo <= hi) {
            int mid = (lo + hi) >>> 1;
            if (tops[mid] <= y) {
                ans = mid;
                lo = mid + 1;
            } else hi = mid - 1;
        }
        return ans;
    }

    /** Tall pages start below the toolbar. Short slides are centred so the centre-based
     * page indicator and bookmark still identify the slide we just restored. */
    float target(int i, float zoom, int inset, int viewport) {
        float bottom = (i + 1 < count ? tops[i + 1] : end) - gap;
        float alignTop = (tops[i] - gap) * zoom - inset;
        float centre = (tops[i] + bottom) * zoom / 2f - viewport / 2f;
        return bottom * zoom > alignTop + viewport / 2f ? alignTop : centre;
    }

    /** Wait for the space below a bookmarked slide before applying the scroll clamp. */
    boolean ready(int i, float zoom, int inset, int viewport) {
        return i >= 0 && i < count && target(i, zoom, inset, viewport) <= Math.max(0, end * zoom - viewport);
    }

    static long previewKb(float width, float height, float scale) {
        long w = Math.max(1, Math.round(width * scale));
        long h = Math.max(1, Math.round(height * scale));
        return (w * h + 255) / 256; // ARGB_8888, rounded up to KiB
    }
}
