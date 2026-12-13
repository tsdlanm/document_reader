package com.tsdlanm.documentreader.util;

/** Source coordinates of a clipped picture. The cache size controls how many rendered
 * tiles survive, never the resolution used to draw the visible portion. */
final class PictureWindow {
    static final int SIDE = 512;
    final int left, top, right, bottom, sample;

    PictureWindow(int width, int height, float pixelsWide, float pixelsHigh,
                  float x0, float y0, float x1, float y1) {
        int s = 1;
        // Downsample only when BOTH dimensions still cover the requested screen pixels.
        while (s < (1 << 20) && width / s / 2 >= Math.max(1, pixelsWide)
                && height / s / 2 >= Math.max(1, pixelsHigh)) s *= 2;
        sample = s;
        left = start(width, x0, s);
        top = start(height, y0, s);
        right = end(width, x1, s);
        bottom = end(height, y1, s);
    }

    private static int start(int length, float fraction, int sample) {
        return Math.max(0, (int) Math.floor(length * (double) fraction / sample)) * sample;
    }

    private static int end(int length, float fraction, int sample) {
        return (int) Math.min(length, Math.ceil(length * (double) fraction / sample) * sample);
    }
}
