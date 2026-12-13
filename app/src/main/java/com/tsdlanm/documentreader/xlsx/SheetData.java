package com.tsdlanm.documentreader.xlsx;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

/** Cells of one worksheet, stored compactly per row. Numbers are formatted lazily when drawn. */
public final class SheetData {
    static final byte TEXT = 0, NUMBER = 1, EMPTY = 2, SHARED = 3;

    static final class Row {
        int size;
        // char: column (< 16384) and style indexes (< 64000) fit in 16 bits, half of an int.
        char[] cols = new char[4];
        byte[] kinds = new byte[4];
        double[] nums;
        String[] texts = new String[4];
        char[] styles = new char[4];
        /** Custom height in points, or 0 for the default. */
        float height;
        boolean hidden;

        void add(int col, byte kind, String text, double num, int style) {
            if (size > 0 && cols[size - 1] >= col) {
                // Cells normally come in column order; replace a duplicate, ignore out-of-order.
                if (cols[size - 1] == col) size--;
                else return;
            }
            if (size == cols.length) grow();
            cols[size] = (char) col;
            kinds[size] = kind;
            texts[size] = text;
            styles[size] = (char) Math.max(0, Math.min(style, Character.MAX_VALUE));
            if (kind == NUMBER || kind == SHARED) {
                if (nums == null) nums = new double[cols.length];
                nums[size] = num;
            }
            size++;
        }

        private void grow() {
            resize(Math.max(4, cols.length * 2));
        }

        /** Drops the spare capacity once the row is complete; a big sheet has many rows. */
        void trim() {
            if (size < cols.length) resize(size);
        }

        private void resize(int n) {
            cols = Arrays.copyOf(cols, n);
            kinds = Arrays.copyOf(kinds, n);
            texts = Arrays.copyOf(texts, n);
            styles = Arrays.copyOf(styles, n);
            if (nums != null) nums = Arrays.copyOf(nums, n);
        }

        int find(int col) {
            int lo = 0, hi = size - 1;
            while (lo <= hi) {
                int mid = (lo + hi) >>> 1;
                int c = cols[mid];
                if (c < col) lo = mid + 1;
                else if (c > col) hi = mid - 1;
                else return mid;
            }
            return -1;
        }
    }

    public final int rowCount;
    public final int colCount;
    /** Row heights in points (0 for hidden rows). */
    public final float[] rowHeights;
    /** Column widths in pixels at 96 dpi (0 for hidden columns). */
    public final float[] colWidths;
    /** Merged ranges as {firstRow, firstCol, lastRow, lastCol}. */
    public final List<int[]> merges;
    /** True when the sheet had more cells than the memory limit allowed. */
    public final boolean truncated;
    /** Size of rows and columns without their own: points, and pixels at 96 dpi. */
    public float defaultRowHeight = 15f, defaultColWidth = 64f;
    /** False when the sheet hides Excel's grey gridlines (only real borders are drawn). */
    public boolean showGrid = true;
    /** Rows at the top and columns at the left kept in place while scrolling (freeze panes). */
    public int frozenRows, frozenCols;
    /**
     * AutoFilter range {firstRow, firstCol, lastRow, lastCol}, or null; its first row holds the
     * headers with the filter buttons. {@link #filters} maps a column to the texts shown (a
     * missing column shows everything); "" stands for empty cells.
     */
    public int[] filterRange;
    public final java.util.Map<Integer, java.util.Set<String>> filters = new java.util.HashMap<>();
    /** Heights the rows below the filter header have when shown. */
    float[] filterHeights;

    /** Sorted distinct texts of a column below the filter header ("" for empty cells). */
    public List<String> filterValues(int col) {
        return filterValues(col, new AtomicBoolean());
    }

    public List<String> filterValues(int col, AtomicBoolean cancelled) {
        java.util.TreeSet<String> out = new java.util.TreeSet<>(NATURAL);
        for (int r = filterRange[0] + 1; r <= filterRange[2] && r < rowCount; r++) {
            if (cancelled.get()) return null;
            String t = text(r, col);
            out.add(t == null ? "" : t);
        }
        return new ArrayList<>(out);
    }

    /** Shows the rows matching every column's filter and hides the others. */
    public void applyFilter() {
        float[] result = filteredHeights(filters, new AtomicBoolean());
        if (result != null) System.arraycopy(result, 0, rowHeights, 0, result.length);
    }

    /** Compute a complete snapshot off the UI thread, without mutating the displayed sheet. */
    public float[] filteredHeights(Map<Integer, Set<String>> selected, AtomicBoolean cancelled) {
        if (filterRange == null || filterHeights == null) return null;
        float[] result = rowHeights.clone();
        for (int r = filterRange[0] + 1; r <= filterRange[2] && r < rowCount; r++) {
            if (cancelled.get()) return null;
            boolean shown = true;
            for (java.util.Map.Entry<Integer, java.util.Set<String>> f : selected.entrySet()) {
                String t = text(r, f.getKey());
                if (!f.getValue().contains(t == null ? "" : t)) {
                    shown = false;
                    break;
                }
            }
            result[r] = shown ? filterHeights[r - filterRange[0] - 1] : 0;
        }
        return result;
    }

    /** Numbers in numeric order, then text, as Excel lists filter values; empty last. */
    private static final java.util.Comparator<String> NATURAL = (a, b) -> {
        if (a.isEmpty() || b.isEmpty()) return a.isEmpty() ? (b.isEmpty() ? 0 : 1) : -1;
        Double x = number(a), y = number(b);
        if (x != null && y != null) return x.compareTo(y) != 0 ? x.compareTo(y) : a.compareTo(b);
        if (x != null) return -1;
        if (y != null) return 1;
        int c = a.compareToIgnoreCase(b);
        return c != 0 ? c : a.compareTo(b);
    };

    private static Double number(String s) {
        try {
            return Double.valueOf(s.replace(",", ""));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** Pictures and charts floating over the cells. */
    public final List<Picture> pictures = new ArrayList<>();

    /**
     * A picture (or a chart, drawn as a labelled box) anchored to cells: its top-left corner is
     * {@code fromCol/fromRow} plus offsets, its bottom-right {@code toCol/toRow} plus offsets, or
     * when {@code toCol < 0}, the top-left plus {@code width/height}. Offsets and sizes in EMU.
     */
    public static final class Picture {
        /** Image part in the zip, or null for a chart. */
        public String part;
        public int fromCol, fromRow, toCol = -1, toRow;
        public long fromColOff, fromRowOff, toColOff, toRowOff, width, height;
        /** Drawn shapes (boxes, buttons, lines) instead of a picture; null for a picture or chart. */
        public List<Shape> shapes;
    }

    /** A shape inside an anchor; {@code x0..y1} is its part of the anchor's box (0..1). */
    public static final class Shape {
        public float x0, y0, x1 = 1, y1 = 1;
        /** DocModel.GEOM_*; {@link #path} for GEOM_PATH. */
        public int geometry;
        public float[] path;
        public boolean flipH, flipV;
        public float rotation;
        /** Fill colour (0 for none) or a gradient. */
        public int fill;
        public com.tsdlanm.documentreader.docx.DocModel.Gradient gradient;
        /** Outline colour (0 for none) and width in points. */
        public int line;
        public float lineWidth = 0.75f;
        /** Text paragraphs; vertical anchor 0 top, 1 middle, 2 bottom; insets in points. */
        public List<Para> text;
        public int anchor;
        public float insetL = 7.2f, insetT = 3.6f, insetR = 7.2f, insetB = 3.6f;
        /** Layout cache for the drawing code. */
        public transient Object layout;
        public transient float layoutKey;
    }

    public static final class Para {
        /** android.text.Layout.Alignment ordinal: 0 normal, 1 opposite, 2 centre. */
        public int align;
        public final List<Run> runs = new ArrayList<>();
        /** Size of an empty paragraph, in points. */
        public float size = 11;
    }

    public static final class Run {
        public String text;
        public float size = 11;
        public boolean bold, italic, underline;
        public int color = 0xFF000000;
    }

    private final Row[] rows;
    private final CellStyle[] styles;
    private final boolean date1904;

    SheetData(Row[] rows, int colCount, float[] rowHeights, float[] colWidths, List<int[]> merges,
              boolean truncated, CellStyle[] styles, boolean date1904) {
        this.rows = rows;
        this.rowCount = rows.length;
        this.colCount = colCount;
        this.rowHeights = rowHeights;
        this.colWidths = colWidths;
        this.merges = merges == null ? new ArrayList<int[]>() : merges;
        this.truncated = truncated;
        this.styles = styles;
        this.date1904 = date1904;
    }

    public boolean isEmpty() {
        return rowCount == 0 || colCount == 0;
    }

    private int index(Row row, int col) {
        return row == null ? -1 : row.find(col);
    }

    /** Display text of a cell, or null when empty. */
    public String text(int r, int c) {
        if (r < 0 || r >= rowCount) return null;
        Row row = rows[r];
        int i = index(row, c);
        if (i < 0) return null;
        String t = row.texts[i];
        if (t == null && row.kinds[i] == NUMBER) {
            t = style(row.styles[i]).format.format(row.nums[i], date1904);
            row.texts[i] = t;
        }
        return t;
    }

    /** The value of a number cell, or NaN. */
    double number(int r, int c) {
        if (r < 0 || r >= rowCount) return Double.NaN;
        Row row = rows[r];
        int i = index(row, c);
        return i >= 0 && row.kinds[i] == NUMBER ? row.nums[i] : Double.NaN;
    }

    public boolean isNumber(int r, int c) {
        if (r < 0 || r >= rowCount) return false;
        Row row = rows[r];
        int i = index(row, c);
        return i >= 0 && row.kinds[i] == NUMBER;
    }

    public CellStyle style(int r, int c) {
        if (r < 0 || r >= rowCount) return CellStyle.DEFAULT;
        Row row = rows[r];
        int i = index(row, c);
        return i < 0 ? CellStyle.DEFAULT : style(row.styles[i]);
    }

    private CellStyle style(int idx) {
        return idx >= 0 && idx < styles.length && styles[idx] != null ? styles[idx] : CellStyle.DEFAULT;
    }

    /** True when the cell has a value (not just formatting). */
    public boolean hasCell(int r, int c) {
        if (r < 0 || r >= rowCount) return false;
        Row row = rows[r];
        int i = index(row, c);
        return i >= 0 && row.kinds[i] != EMPTY;
    }

    /** Cells {@link #search} keeps at most; a count above it is shown as "N+". */
    public static final int MAX_HITS = 5000;

    /**
     * Cells whose shown text contains {@code query}, ignoring case, as row, column pairs in
     * reading order (at most {@link #MAX_HITS}). Hidden rows and columns are skipped. Meant for a
     * background thread: it only reads, and numbers are formatted without being kept, so a search
     * does not grow the sheet in memory. {@code cancelled} is checked once per row.
     */
    public int[] search(String query, java.util.concurrent.atomic.AtomicBoolean cancelled) {
        int[] out = new int[64];
        int n = 0;
        int len = query.length();
        if (len == 0) return new int[0];
        for (int r = 0; r < rowCount && n / 2 < MAX_HITS; r++) {
            if (cancelled.get()) return null;
            Row row = rows[r];
            if (row == null || rowHeights[r] <= 0) continue;
            for (int i = 0; i < row.size && n / 2 < MAX_HITS; i++) {
                int c = row.cols[i];
                if (c < colCount && colWidths[c] <= 0) continue;
                String t = row.texts[i];
                if (t == null) {
                    if (row.kinds[i] != NUMBER) continue;
                    t = style(row.styles[i]).format.format(row.nums[i], date1904);
                }
                if (t == null || !containsIgnoreCase(t, query)) continue;
                if (n + 2 > out.length) out = Arrays.copyOf(out, out.length * 2);
                out[n++] = r;
                out[n++] = c;
            }
        }
        return Arrays.copyOf(out, n);
    }

    private static boolean containsIgnoreCase(String text, String query) {
        int len = query.length();
        for (int i = 0, end = text.length() - len; i <= end; i++) {
            if (text.regionMatches(true, i, query, 0, len)) return true;
        }
        return false;
    }

    /** Column letters for a 0-based index: 0 -> A, 26 -> AA. */
    public static String columnName(int c) {
        StringBuilder sb = new StringBuilder();
        int n = c + 1;
        while (n > 0) {
            int rem = (n - 1) % 26;
            sb.insert(0, (char) ('A' + rem));
            n = (n - 1) / 26;
        }
        return sb.toString();
    }
}
