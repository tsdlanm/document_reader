package com.tsdlanm.documentreader.util;

import android.app.ActivityManager;
import android.content.Context;

/**
 * Sizes the bitmap caches for the device. Bitmap pixels live outside the Java heap, so the heap
 * limit alone overstates what a 1-2 GB phone can spare; total RAM decides how much to keep.
 */
public final class MemoryBudget {
    private static int total;
    private static boolean small;

    private MemoryBudget() {
    }

    /** One active viewer shares this allowance between page bitmaps, zoom tiles and pictures. */
    static int totalKb(long ramMb, long heapKb, boolean lowRam) {
        int deviceMb;
        if (lowRam || ramMb <= 1536) deviceMb = 12;
        else if (ramMb <= 2560) deviceMb = 24;
        else if (ramMb <= 3584) deviceMb = 36;
        else if (ramMb <= 5120) deviceMb = 48;
        else deviceMb = 72;
        return (int) Math.min(deviceMb * 1024L, heapKb / 4);
    }

    public static int cacheKb(Context context, int percent) {
        init(context);
        return Math.max(256, total * percent / 100);
    }

    /** Keep the visible tiles resident even if the normal cache share is smaller. */
    public static int visibleKb(int w, int h, int tile, int bytesPerPixel) {
        long columns = (w + (long) tile - 1) / tile + 1;
        long rows = (h + (long) tile - 1) / tile + 1;
        return (int) (columns * rows * tile * tile * bytesPerPixel / 1024);
    }

    /** True on phones with about 2 GB of RAM or less. */
    public static boolean low(Context context) {
        init(context);
        return small;
    }

    private static synchronized void init(Context context) {
        if (total > 0) return;
        ActivityManager am = (ActivityManager) context.getApplicationContext()
                .getSystemService(Context.ACTIVITY_SERVICE);
        ActivityManager.MemoryInfo info = new ActivityManager.MemoryInfo();
        am.getMemoryInfo(info);
        long ramMb = info.totalMem / (1024 * 1024);
        boolean low = am.isLowRamDevice();
        small = low || ramMb <= 2560;
        total = totalKb(ramMb, Runtime.getRuntime().maxMemory() / 1024, low);
    }
}
