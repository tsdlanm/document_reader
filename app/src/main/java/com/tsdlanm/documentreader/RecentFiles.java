package com.tsdlanm.documentreader;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;

import java.util.ArrayList;
import java.util.List;

/**
 * Small most-recently-opened list kept in SharedPreferences: at most {@link #MAX} entries of a
 * name and a link (a few KB). The files themselves are not copied. A file leaving the list also
 * gives back its read permission, so permissions do not pile up either.
 */
final class RecentFiles {
    private static final String PREFS = "recent";
    private static final String KEY = "items";
    private static final int MAX = 30;

    static final class Item {
        final Uri uri;
        final String name;
        final long time;

        Item(Uri uri, String name, long time) {
            this.uri = uri;
            this.name = name;
            this.time = time;
        }
    }

    /** One bookmark per recent URI. Older installations simply have no position yet. */
    static final class Position {
        final boolean readingMode;
        final int index;
        final int row;
        final int column;

        Position(boolean readingMode, int index, int row, int column) {
            this.readingMode = readingMode;
            this.index = Math.max(0, index);
            this.row = Math.max(0, row);
            this.column = Math.max(0, column);
        }

        static Position load(Context ctx, Uri uri) {
            String saved = prefs(ctx).getString("position/" + uri, "");
            String[] parts = saved.split(",");
            if (parts.length == 4) {
                try {
                    return new Position("r".equals(parts[0]), Integer.parseInt(parts[1]),
                            Integer.parseInt(parts[2]), Integer.parseInt(parts[3]));
                } catch (NumberFormatException ignored) {
                    // A stale bookmark must not prevent opening the document.
                }
            }
            return new Position(false, 0, 0, 0);
        }

        void save(Context ctx, Uri uri) {
            for (Item it : RecentFiles.load(ctx)) {
                if (it.uri.equals(uri)) {
                    prefs(ctx).edit().putString("position/" + uri,
                            (readingMode ? "r" : "p") + "," + index + "," + row + "," + column).apply();
                    return;
                }
            }
        }
    }

    private RecentFiles() {
    }

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    static List<Item> load(Context ctx) {
        List<Item> out = new ArrayList<>();
        String raw = prefs(ctx).getString(KEY, "");
        if (raw == null || raw.isEmpty()) return out;
        for (String line : raw.split("\n")) {
            String[] f = line.split("\t", 3);
            if (f.length < 3) continue;
            try {
                out.add(new Item(Uri.parse(f[2]), f[1], Long.parseLong(f[0])));
            } catch (NumberFormatException ignored) {
            }
        }
        return out;
    }

    private static void save(Context ctx, List<Item> items) {
        for (int i = MAX; i < items.size(); i++) release(ctx, items.get(i).uri);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < items.size() && i < MAX; i++) {
            Item it = items.get(i);
            if (sb.length() > 0) sb.append('\n');
            sb.append(it.time).append('\t').append(clean(it.name)).append('\t').append(it.uri);
        }
        prefs(ctx).edit().putString(KEY, sb.toString()).apply();
    }

    private static String clean(String s) {
        return s == null ? "" : s.replace('\t', ' ').replace('\n', ' ');
    }

    static void add(Context ctx, Uri uri, String name) {
        List<Item> items = load(ctx);
        remove(items, uri);
        items.add(0, new Item(uri, name, System.currentTimeMillis()));
        save(ctx, items);
    }

    static void remove(Context ctx, Uri uri) {
        List<Item> items = load(ctx);
        if (remove(items, uri)) save(ctx, items);
        release(ctx, uri);
    }

    static void clear(Context ctx) {
        for (Item it : load(ctx)) release(ctx, it.uri);
        prefs(ctx).edit().remove(KEY).apply();
    }

    /** Gives back the lasting read permission taken when the file was opened. */
    private static void release(Context ctx, Uri uri) {
        prefs(ctx).edit().remove("position/" + uri).apply();
        if (!"content".equals(uri.getScheme())) return;
        try {
            ctx.getContentResolver().releasePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
        } catch (SecurityException ignored) {
            // Never held, or already gone.
        }
    }

    private static boolean remove(List<Item> items, Uri uri) {
        boolean changed = false;
        for (int i = items.size() - 1; i >= 0; i--) {
            if (items.get(i).uri.equals(uri)) {
                items.remove(i);
                changed = true;
            }
        }
        return changed;
    }
}
