package com.thorguard.app;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.SystemClock;
import android.widget.CompoundButton;

/**
 * Hand-drawn switch: a track and a thumb. On, the track fills with its colour; off, only the
 * outline is left. The screen is AMOLED: what is off lights almost no pixels.
 *
 * It only redraws when it changes. The thumb animation lasts 140 ms and starts only on a tap from
 * the user: when the screen refreshes itself it uses snapTo(), which does not animate.
 *
 * The gamepad focus is not drawn by the switch: it is drawn by the group that holds it, as a frame
 * around the whole function (MainActivity.frame). Here only the grey highlight is removed, the one
 * Android adds on its own to anything focused that has no background.
 */
final class SwitchView extends CompoundButton {
    private static final int OUTLINE = 0xFF55555E;
    private static final int THUMB_OFF = 0xFF8A8A94;
    private static final int BLACK = 0xFF000000;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF box = new RectF();
    private final boolean ready;
    private float oneDp;
    private float trackWidth;
    private float trackHeight;
    private int color;
    private boolean onRight;
    private float position;
    private ValueAnimator animator;
    private boolean noAnimation;
    /** Until this moment (uptime) a tap does nothing: the last change is still being applied. */
    private long lockedUntil;

    /**
     * @param color    track colour when the switch is on
     * @param widthDp  track width
     * @param heightDp track height
     * @param onRight  the track sits against the right edge of the view; otherwise against the left
     *                 one. The rest of the view is invisible margin so a finger hits it easily.
     */
    SwitchView(Context c, int color, float widthDp, float heightDp, boolean onRight) {
        super(c);
        oneDp = getResources().getDisplayMetrics().density;
        this.color = color;
        this.trackWidth = widthDp * oneDp;
        this.trackHeight = heightDp * oneDp;
        this.onRight = onRight;
        setButtonDrawable(null);
        setBackground(null);
        setPadding(0, 0, 0, 0);
        setMinWidth(0);
        setMinimumWidth(0);
        setMinHeight(0);
        setMinimumHeight(0);
        setFocusable(true);
        setClickable(true);
        setDefaultFocusHighlightEnabled(false);
        position = isChecked() ? 1f : 0f;
        ready = true;
    }

    /**
     * Ignores taps until that moment (uptime), so a second tap cannot start a change while the
     * previous one is still being applied. The switch does not move.
     */
    void lockUntil(long uptimeMs) {
        lockedUntil = uptimeMs;
    }

    @Override
    public boolean performClick() {
        if (SystemClock.uptimeMillis() < lockedUntil) {
            return true;
        }
        return super.performClick();
    }

    /** Sets the position without animating. This is what the screen uses when it refreshes every two seconds. */
    void snapTo(boolean checked) {
        if (isChecked() == checked) {
            return;
        }
        noAnimation = true;
        setChecked(checked);
        noAnimation = false;
    }

    @Override
    public void setChecked(boolean checked) {
        boolean before = isChecked();
        super.setChecked(checked);
        if (!ready || before == checked) {
            return;
        }
        if (animator != null) {
            animator.cancel();
            animator = null;
        }
        float target = checked ? 1f : 0f;
        if (noAnimation || !isShown()) {
            position = target;
            invalidate();
            return;
        }
        animator = ValueAnimator.ofFloat(position, target);
        animator.setDuration(140);
        animator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator a) {
                position = (Float) a.getAnimatedValue();
                invalidate();
            }
        });
        animator.start();
    }

    @Override
    public void setEnabled(boolean enabled) {
        if (enabled == isEnabled()) {
            return;
        }
        super.setEnabled(enabled);
        setAlpha(enabled ? 1f : 0.4f);
    }

    @Override
    public CharSequence getAccessibilityClassName() {
        return "android.widget.Switch";
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        // 14 dp of margin on one side and 40 dp of height: a comfortable touch target without
        // changing the drawing.
        setMeasuredDimension(Math.round(trackWidth + 14f * oneDp), Math.round(Math.max(trackHeight, 40f * oneDp)));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float x = onRight ? getWidth() - trackWidth : 0f;
        float y = (getHeight() - trackHeight) / 2f;
        float radius = trackHeight / 2f;
        float t = position;

        if (t < 1f) {
            float border = 1.5f * oneDp;
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(border);
            paint.setColor(OUTLINE);
            paint.setAlpha(Math.round(255f * (1f - t)));
            box.set(x + border / 2f, y + border / 2f, x + trackWidth - border / 2f, y + trackHeight - border / 2f);
            canvas.drawRoundRect(box, radius, radius, paint);
        }
        if (t > 0f) {
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(color);
            paint.setAlpha(Math.round(255f * t));
            box.set(x, y, x + trackWidth, y + trackHeight);
            canvas.drawRoundRect(box, radius, radius, paint);
        }
        float radiusOn = (trackHeight - 6f * oneDp) / 2f;
        float radiusOff = radiusOn - oneDp;
        float centerOff = x + 4f * oneDp + radiusOff;
        float centerOn = x + trackWidth - 3f * oneDp - radiusOn;
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(blend(THUMB_OFF, BLACK, t));
        canvas.drawCircle(centerOff + (centerOn - centerOff) * t, y + trackHeight / 2f,
                radiusOff + (radiusOn - radiusOff) * t, paint);
    }

    private static int blend(int a, int b, float t) {
        int r = Math.round(((a >> 16) & 255) + (((b >> 16) & 255) - ((a >> 16) & 255)) * t);
        int g = Math.round(((a >> 8) & 255) + (((b >> 8) & 255) - ((a >> 8) & 255)) * t);
        int z = Math.round((a & 255) + ((b & 255) - (a & 255)) * t);
        return 0xFF000000 | (r << 16) | (g << 8) | z;
    }
}
