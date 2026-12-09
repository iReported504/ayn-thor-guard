package com.thorguard.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.View;

/** The two icons of the screen, drawn as strokes on a 24-unit grid: the pencil and the warning sign. */
final class IconView extends View {
    static final int PENCIL = 0;
    static final int WARNING = 1;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final float side;

    IconView(Context c, int type, float sideDp, int color) {
        super(c);
        side = sideDp * getResources().getDisplayMetrics().density;
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeJoin(Paint.Join.ROUND);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setColor(color);
        if (type == PENCIL) {
            paint.setStrokeWidth(1.9f);
            path.moveTo(4f, 20f);
            path.lineTo(8f, 20f);
            path.lineTo(19f, 9f);
            path.lineTo(15f, 5f);
            path.lineTo(4f, 16f);
            path.close();
            path.moveTo(13.5f, 6.5f);
            path.lineTo(17.5f, 10.5f);
        } else {
            paint.setStrokeWidth(2.2f);
            path.moveTo(12f, 4f);
            path.lineTo(2.8f, 19.5f);
            path.lineTo(21.2f, 19.5f);
            path.close();
            path.moveTo(12f, 10f);
            path.lineTo(12f, 14.5f);
            path.moveTo(12f, 17.2f);
            path.lineTo(12.01f, 17.2f);
        }
    }

    /**
     * A plain View, when offered "up to this much", takes it all and stretches the whole row. This
     * one asks only for its side, and if the row then gives it an exact size, it accepts it.
     */
    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        setMeasuredDimension(dimension(widthSpec), dimension(heightSpec));
    }

    private int dimension(int spec) {
        int mode = MeasureSpec.getMode(spec);
        int base = Math.round(side);
        if (mode == MeasureSpec.EXACTLY) {
            return MeasureSpec.getSize(spec);
        }
        return mode == MeasureSpec.AT_MOST ? Math.min(base, MeasureSpec.getSize(spec)) : base;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float factor = side / 24f;
        canvas.save();
        canvas.translate((getWidth() - side) / 2f, (getHeight() - side) / 2f);
        canvas.scale(factor, factor);
        canvas.drawPath(path, paint);
        canvas.restore();
    }
}
