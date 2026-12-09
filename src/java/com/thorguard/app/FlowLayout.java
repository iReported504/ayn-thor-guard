package com.thorguard.app;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;

/** Lays out its children one after another and wraps to a new line when they do not fit. Used for the app chips. */
final class FlowLayout extends ViewGroup {
    private final int gap;

    FlowLayout(Context c, int gapPx) {
        super(c);
        gap = gapPx;
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        boolean unbounded = MeasureSpec.getMode(widthSpec) == MeasureSpec.UNSPECIFIED;
        int limit = unbounded ? Integer.MAX_VALUE : MeasureSpec.getSize(widthSpec);
        int childSpec = unbounded
                ? MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
                : MeasureSpec.makeMeasureSpec(limit, MeasureSpec.AT_MOST);
        int free = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED);
        int x = 0;
        int y = 0;
        int rowHeight = 0;
        int usedWidth = 0;
        for (int i = 0; i < getChildCount(); i++) {
            View v = getChildAt(i);
            if (v.getVisibility() == GONE) {
                continue;
            }
            v.measure(childSpec, free);
            int w = v.getMeasuredWidth();
            if (x > 0 && x + w > limit) {
                x = 0;
                y += rowHeight + gap;
                rowHeight = 0;
            }
            x += w;
            usedWidth = Math.max(usedWidth, x);
            x += gap;
            rowHeight = Math.max(rowHeight, v.getMeasuredHeight());
        }
        int width = MeasureSpec.getMode(widthSpec) == MeasureSpec.EXACTLY ? limit : Math.min(usedWidth, limit);
        setMeasuredDimension(width, resolveSize(y + rowHeight, heightSpec));
    }

    @Override
    protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        int limit = right - left;
        int x = 0;
        int y = 0;
        int rowHeight = 0;
        for (int i = 0; i < getChildCount(); i++) {
            View v = getChildAt(i);
            if (v.getVisibility() == GONE) {
                continue;
            }
            int w = v.getMeasuredWidth();
            int h = v.getMeasuredHeight();
            if (x > 0 && x + w > limit) {
                x = 0;
                y += rowHeight + gap;
                rowHeight = 0;
            }
            v.layout(x, y, x + w, y + h);
            x += w + gap;
            rowHeight = Math.max(rowHeight, h);
        }
    }
}
