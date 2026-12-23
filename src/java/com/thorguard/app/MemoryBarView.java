package com.thorguard.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;

/**
 * The memory bar of the Memory card: RAM and swap together, the part used filled and one mark where
 * the chosen mode starts closing (in the 1-GB mode the 1 GB line). Its numbers are the watchdog's: what is left is the
 * free swap plus the RAM available above the floor, so the mark falls exactly where the watchdog
 * acts.
 *
 * It is redrawn only when something moves by at least one pixel: the screen asks for the numbers
 * every 2 seconds and the idle screen has to draw zero frames.
 */
final class MemoryBarView extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF box = new RectF();
    /** The thin line at the cut point: a very light purple. */
    private static final int CUT_LINE = 0xFFEDE7FF;
    private final int track;
    private final int fill;
    private final int mark;
    private final int reserve;
    private final float density;
    private long capacityKb;
    private long usedKb;
    private long[] marksKb = new long[0];
    /** What was drawn last, in pixels: a change smaller than one pixel draws nothing. */
    private String drawnKey = "";

    /**
     * @param reserveColor the stretch after the first mark: the memory the mode keeps free (to see
     *                     how much the 1-GB mode takes away)
     */
    MemoryBarView(Context c, int trackColor, int fillColor, int markColor, int reserveColor) {
        super(c);
        track = trackColor;
        fill = fillColor;
        mark = markColor;
        reserve = reserveColor;
        density = c.getResources().getDisplayMetrics().density;
        setMinimumHeight(Math.round(22 * density));
    }

    /** New numbers, in KiB: the whole bar, what is used and where the marks go (as used memory). */
    void set(long capacity, long used, long[] marks) {
        capacityKb = capacity;
        // In steps of 0.5 % of the bar: memory moves by a few MB all the time, and the idle screen
        // must not redraw for that (measured: 4 frames in 10 s without this).
        long step = Math.max(1, capacity / 200);
        usedKb = (used + step / 2) / step * step;
        marksKb = marks;
        String key = key(getWidth());
        if (!key.equals(drawnKey)) {
            invalidate();
        }
    }

    private String key(int width) {
        if (capacityKb <= 0 || width <= 0) {
            return "";
        }
        StringBuilder sb = new StringBuilder().append(width).append(' ').append(x(usedKb, width));
        for (long m : marksKb) {
            sb.append(' ').append(x(m, width));
        }
        return sb.toString();
    }

    private int x(long kb, int width) {
        if (kb < 0 || capacityKb <= 0) {
            return -1;
        }
        return (int) Math.max(0, Math.min(width, Math.round((double) kb / capacityKb * width)));
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        setMeasuredDimension(getDefaultSize(getSuggestedMinimumWidth(), widthSpec), Math.round(22 * density));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        int w = getWidth();
        int h = getHeight();
        drawnKey = key(w);
        // A bar with barely rounded corners, the reserve
        // in purple after the cut point, and a thin light line there exactly as tall as the bar.
        float barTop = 6 * density;
        float barBottom = h - 6 * density;
        float r = 3 * density;
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(track);
        box.set(0, barTop, w, barBottom);
        canvas.drawRoundRect(box, r, r, paint);
        if (capacityKb <= 0) {
            return;
        }
        int rx = marksKb.length > 0 ? x(marksKb[0], w) : -1;
        if (rx >= 0 && rx < w) {
            paint.setColor(reserve);
            box.set(rx, barTop, w, barBottom);
            canvas.drawRoundRect(box, r, r, paint);
            canvas.drawRect(rx, barTop, Math.min(w, rx + r), barBottom, paint);
        }
        int used = x(usedKb, w);
        if (used > 0) {
            paint.setColor(fill);
            box.set(0, barTop, Math.max(used, 2 * r), barBottom);
            canvas.drawRoundRect(box, r, r, paint);
        }
        if (rx >= 0) {
            paint.setColor(CUT_LINE);
            float cx = Math.max(density, Math.min(w - density, rx));
            canvas.drawRect(cx - density, barTop, cx + density, barBottom, paint);
        }
    }
}
