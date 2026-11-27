package com.smrnw.svcleaner;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.util.AttributeSet;
import android.view.View;
import android.view.animation.DecelerateInterpolator;

/**
 * The gauge on the main screen: an open ring with a big number and a small label
 * in the middle. White on a faint track, round ends, like the SV Cleaner mark.
 */
public final class RingView extends View {

    /** The ring is open at the bottom: it spans 270 degrees from the lower left. */
    private static final float START = 135f;
    private static final float SWEEP = 270f;

    private final Paint track = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint arc = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint big = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint small = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF box = new RectF();

    private float value;
    private String number = "";
    private String label = "";
    private ValueAnimator animator;

    public RingView(Context context, AttributeSet attrs) {
        super(context, attrs);
        float dp = getResources().getDisplayMetrics().density;
        float sp = getResources().getDisplayMetrics().scaledDensity;
        float stroke = 12 * dp;
        track.setStyle(Paint.Style.STROKE);
        track.setStrokeWidth(stroke);
        track.setStrokeCap(Paint.Cap.ROUND);
        track.setColor(getResources().getColor(R.color.ring_track));
        arc.setStyle(Paint.Style.STROKE);
        arc.setStrokeWidth(stroke);
        arc.setStrokeCap(Paint.Cap.ROUND);
        arc.setColor(getResources().getColor(R.color.text));
        big.setColor(getResources().getColor(R.color.text));
        big.setTextAlign(Paint.Align.CENTER);
        big.setTextSize(52 * sp);
        big.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        small.setColor(getResources().getColor(R.color.text_dim));
        small.setTextAlign(Paint.Align.CENTER);
        small.setTextSize(13 * sp);
        setLayerType(LAYER_TYPE_HARDWARE, null);
    }

    /** Moves the ring to {@code fraction} (0..1) and sets the texts in the middle. */
    void show(float fraction, String number, String label, boolean animate) {
        this.number = number;
        this.label = label;
        float target = Math.max(0f, Math.min(1f, fraction));
        if (animator != null) animator.cancel();
        if (!animate || !isAttachedToWindow()) {
            value = target;
            invalidate();
            return;
        }
        animator = ValueAnimator.ofFloat(value, target);
        animator.setDuration(500);
        animator.setInterpolator(new DecelerateInterpolator());
        animator.addUpdateListener(a -> {
            value = (float) a.getAnimatedValue();
            invalidate();
        });
        animator.start();
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        if (animator != null) animator.cancel();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float half = track.getStrokeWidth() / 2f;
        float size = Math.min(getWidth(), getHeight());
        float left = (getWidth() - size) / 2f;
        float top = (getHeight() - size) / 2f;
        box.set(left + half, top + half, left + size - half, top + size - half);
        canvas.drawArc(box, START, SWEEP, false, track);
        if (value > 0.004f) canvas.drawArc(box, START, SWEEP * value, false, arc);

        float cx = getWidth() / 2f;
        float cy = getHeight() / 2f;
        canvas.drawText(number, cx, cy + big.getTextSize() * 0.3f, big);
        canvas.drawText(label, cx, cy + big.getTextSize() * 0.3f + small.getTextSize() * 1.9f, small);
    }
}
