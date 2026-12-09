package com.thorguard.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.view.View;

/**
 * Chart of the fan curve the help screen recommends: temperature along the bottom, fan speed on
 * the left and one dot per pair. Drawn with the app's own colours, no image: black background,
 * thin lines and the curve in white.
 *
 * It is static. It is drawn when the help screen opens or scrolls, and nothing refreshes it.
 */
final class FanCurveView extends View {
    /** The points of the curve: degrees and fan percentage. */
    private static final int[] DEGREES = {25, 45, 65, 85, 105};
    private static final int[] PERCENTAGES = {20, 35, 65, 100, 100};
    private static final int[] GRID = {0, 50, 100};

    private static final int TEXT = 0xFFF5F5F7;
    private static final int TEXT_2 = 0xFFD6D6DC;
    private static final int DIM = 0xFF9A9AA3;
    private static final int LINE = 0xFF1E1E24;
    private static final int AXIS = 0xFF2C2C33;
    private static final int BLACK = 0xFF000000;

    private static final Typeface FACE_CONDENSED = Typeface.create("sans-serif-condensed-medium", Typeface.NORMAL);

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final Path area = new Path();
    private final float[] px = new float[DEGREES.length];
    private final float[] py = new float[DEGREES.length];
    private final float d;
    private final float sp;
    private Shader fade;

    FanCurveView(Context c) {
        super(c);
        d = getResources().getDisplayMetrics().density;
        sp = getResources().getDisplayMetrics().scaledDensity;
        StringBuilder spoken = new StringBuilder();
        for (int i = 0; i < DEGREES.length; i++) {
            spoken.append(i == 0 ? "" : ", ").append(c.getString(R.string.fan_curve_point, DEGREES[i], PERCENTAGES[i]));
        }
        setContentDescription(c.getString(R.string.fan_curve_description, spoken));
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        setMeasuredDimension(getDefaultSize(Math.round(320 * d), widthSpec), Math.round(204 * d));
    }

    @Override
    protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
        float left = 46 * d;
        float right = width - 28 * d;
        float top = 30 * d;
        float bottom = height - 26 * d;
        for (int i = 0; i < DEGREES.length; i++) {
            px[i] = left + (right - left) * i / (DEGREES.length - 1);
            py[i] = bottom - (bottom - top) * PERCENTAGES[i] / 100f;
        }

        // Smooth curve that goes through the points without overshooting them: at each point the
        // slope is the harmonic mean of the slopes of its two segments, and zero where a segment is
        // flat.
        int n = DEGREES.length;
        float[] segment = new float[n - 1];
        for (int i = 0; i < n - 1; i++) {
            segment[i] = (py[i + 1] - py[i]) / (px[i + 1] - px[i]);
        }
        float[] slope = new float[n];
        slope[0] = segment[0];
        slope[n - 1] = segment[n - 2];
        for (int i = 1; i < n - 1; i++) {
            float a = segment[i - 1];
            float b = segment[i];
            slope[i] = a * b <= 0f ? 0f : 2f * a * b / (a + b);
        }
        path.rewind();
        path.moveTo(px[0], py[0]);
        for (int i = 0; i < n - 1; i++) {
            float third = (px[i + 1] - px[i]) / 3f;
            path.cubicTo(px[i] + third, py[i] + slope[i] * third,
                    px[i + 1] - third, py[i + 1] - slope[i + 1] * third,
                    px[i + 1], py[i + 1]);
        }
        area.set(path);
        area.lineTo(px[n - 1], bottom);
        area.lineTo(px[0], bottom);
        area.close();
        fade = new LinearGradient(0, top, 0, bottom, 0x30F5F5F7, 0x00F5F5F7, Shader.TileMode.CLAMP);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float left = px[0];
        float right = px[px.length - 1];
        float top = 30 * d;
        float bottom = getHeight() - 26 * d;

        // Grid: one line per temperature point and three fan heights.
        paint.setShader(null);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(d);
        paint.setColor(LINE);
        for (int i = 1; i < px.length; i++) {
            canvas.drawLine(px[i], top, px[i], bottom, paint);
        }
        for (int r : GRID) {
            float y = bottom - (bottom - top) * r / 100f;
            paint.setColor(r == 0 ? AXIS : LINE);
            canvas.drawLine(left, y, right, y, paint);
        }
        paint.setColor(AXIS);
        canvas.drawLine(left, top, left, bottom, paint);

        // Axis labels.
        paint.setStyle(Paint.Style.FILL);
        paint.setTypeface(FACE_CONDENSED);
        paint.setTextSize(11.5f * sp);
        paint.setColor(DIM);
        paint.setTextAlign(Paint.Align.RIGHT);
        float mid = (paint.descent() + paint.ascent()) / 2f;
        for (int r : GRID) {
            float y = bottom - (bottom - top) * r / 100f;
            canvas.drawText(r + " %", left - 9 * d, y - mid, paint);
        }
        paint.setTextAlign(Paint.Align.CENTER);
        for (int i = 0; i < px.length; i++) {
            canvas.drawText(DEGREES[i] + " °C", px[i], bottom + 17 * d, paint);
        }

        // The fade under the curve, then the curve.
        paint.setShader(fade);
        canvas.drawPath(area, paint);
        paint.setShader(null);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(2.5f * d);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
        paint.setColor(TEXT);
        canvas.drawPath(path, paint);

        // The dots, with a black ring that separates them from the curve, and their value on top.
        paint.setStyle(Paint.Style.FILL);
        for (int i = 0; i < px.length; i++) {
            paint.setColor(BLACK);
            canvas.drawCircle(px[i], py[i], 7f * d, paint);
            paint.setColor(TEXT);
            canvas.drawCircle(px[i], py[i], 4.5f * d, paint);
        }
        paint.setTypeface(Typeface.DEFAULT_BOLD);
        paint.setTextSize(12.5f * sp);
        paint.setColor(TEXT_2);
        for (int i = 0; i < px.length; i++) {
            canvas.drawText(PERCENTAGES[i] + " %", px[i], py[i] - 13 * d, paint);
        }
    }
}
