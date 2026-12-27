package ir.sabkhone.pedometer;

/** Pure bitmap-size budget for the home-screen widgets (no Android deps,
 *  unit-testable). RemoteViews parcels bitmaps to the launcher process;
 *  oversized bitmaps risk TransactionTooLarge / launcher rejection, so
 *  both widget images together stay well under half a megabyte. */
public final class WidgetBudget {
    private WidgetBudget() {}

    public static final int BG_W = 360, BG_H = 240;
    public static final int PROGRESS_W = 480, PROGRESS_H = 28;
    public static final int MAX_TOTAL_BITMAP_BYTES = 450_000;

    /** ARGB_8888 byte size of a w x h bitmap. */
    public static long bitmapBytes(int w, int h) { return (long) w * h * 4L; }

    /** Total bytes both widget bitmaps parcel to the launcher. */
    public static long totalBitmapBytes() {
        return bitmapBytes(BG_W, BG_H) + bitmapBytes(PROGRESS_W, PROGRESS_H);
    }

    /** Are the widget bitmaps inside the safe budget? */
    public static boolean bitmapsWithinBudget() {
        return totalBitmapBytes() <= MAX_TOTAL_BITMAP_BYTES;
    }
}
