package com.tsdlanm.documentreader.xlsx;

import java.util.Arrays;

/** An immutable prefix sum of equal-height row runs. Empty gaps take one run, even
 * when the next cell is on Excel's last row. Pixel views share the point data. */
public final class RowAxis {
    private final int[] ends;
    private final float[] heights;
    private final double[] sums;
    private final int runs, rows;
    private final float scale, extraHeight;
    final int length; // number of edges, including the bottom edge

    private RowAxis(Builder b) {
        ends = b.ends;
        heights = b.heights;
        sums = b.sums;
        runs = b.size;
        rows = b.count;
        length = rows + 1;
        scale = 1;
        extraHeight = 0;
    }

    private RowAxis(RowAxis points, float scale, int extra, float extraHeight) {
        ends = points.ends;
        heights = points.heights;
        sums = points.sums;
        runs = points.runs;
        rows = points.rows;
        length = rows + extra + 1;
        this.scale = scale;
        this.extraHeight = extraHeight;
    }

    RowAxis pixels(float scale, int extra, float extraHeight) {
        return new RowAxis(this, scale, extra, extraHeight);
    }

    int runCount() {
        return runs;
    }

    private int run(int row) {
        int i = Arrays.binarySearch(ends, 0, runs, row + 1);
        return i < 0 ? -i - 1 : i;
    }

    public float height(int row) {
        return row >= rows ? extraHeight : heights[run(row)] * scale;
    }

    float at(int edge) {
        if (edge <= 0) return 0;
        if (edge >= rows) return (float) ((runs == 0 ? 0 : sums[runs - 1]) * scale
                + (edge - rows) * (double) extraHeight);
        int i = run(edge - 1);
        return (float) ((sums[i] - (ends[i] - edge) * (double) heights[i]) * scale);
    }

    int find(float value) {
        int lo = 0, hi = length - 2;
        while (lo < hi) {
            int mid = (lo + hi + 1) >>> 1;
            if (at(mid) <= value) lo = mid;
            else hi = mid - 1;
        }
        return lo;
    }

    /** Skip filtered-out runs even when they lie between two visible rows. */
    int next(int row) {
        int n = row + 1;
        if (n >= rows) return n;
        int i = run(n);
        return heights[i] == 0 ? ends[i] : n;
    }

    static final class Builder {
        private int[] ends = new int[8];
        private float[] heights = new float[8];
        private double[] sums = new double[8];
        private int size, count;
        private double total;

        void add(int end, float height) {
            if (end <= count) return;
            total += (end - count) * (double) height;
            count = end;
            if (size == 0 || heights[size - 1] != height) {
                if (size == ends.length) {
                    ends = Arrays.copyOf(ends, size * 2);
                    heights = Arrays.copyOf(heights, size * 2);
                    sums = Arrays.copyOf(sums, size * 2);
                }
                heights[size++] = height;
            }
            ends[size - 1] = end;
            sums[size - 1] = total;
        }

        RowAxis build() {
            return new RowAxis(this);
        }
    }
}
