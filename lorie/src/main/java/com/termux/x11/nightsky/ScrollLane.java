package com.termux.x11.nightsky;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.MotionEvent;
import android.view.View;

/**
 * The narrow scroll strip beside the trackpad, or the wider scroll pad which also scrolls sideways. A drag on the
 * scroll pad keeps to the axis it starts along, so a slightly crooked drag never scrolls the other way.
 * Ported from Nightsky Streaming Build 431 (GPL-3.0): ThorControlsLayout.ScrollStrip and AxisScrollPad.
 */
@SuppressLint("ViewConstructor")
final class ScrollLane extends View {
    private static final int NONE = 0, VERTICAL = 1, HORIZONTAL = 2;

    private final boolean twoWay;
    private final PanelSettings settings;
    private final ScrollMomentum.Output output;
    private final ScrollMomentum inertia;
    private final Runnable tick;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float density;
    private float lastX, lastY, sumX, sumY, travelled;
    private int pointer = -1, axis = NONE;

    ScrollLane(Context context, boolean twoWay, PanelSettings settings, ScrollMomentum.Output output, Runnable tick) {
        super(context);
        this.twoWay = twoWay;
        this.settings = settings;
        this.output = output;
        this.tick = tick;
        inertia = new ScrollMomentum(output);
        density = Look.density(context);
        paint.setColor(Look.TEXT);
        paint.setStrokeWidth(2 * density);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        setBackground(Look.pad(context));
        setClickable(true);
        setFocusable(false);
        setContentDescription(twoWay ? "Scroll pad" : "Scroll strip");
    }

    void cancel() {
        inertia.stop();
        pointer = -1;
        axis = NONE;
        if (getParent() != null)
            getParent().requestDisallowInterceptTouchEvent(false);
    }

    @Override protected void onDraw(Canvas c) {
        super.onDraw(c);
        float span = 5 * density, cx = getWidth() / 2f, cy = getHeight() / 2f;
        for (int i = 0; i < 2; i++) {
            float direction = i == 0 ? 1 : -1, y = getHeight() * (i == 0 ? .14f : .86f);
            c.drawLine(cx - span, y + span * direction, cx, y, paint);
            c.drawLine(cx, y, cx + span, y + span * direction, paint);
            if (!twoWay)
                continue;
            float x = getWidth() * (i == 0 ? .14f : .86f);
            c.drawLine(x + span * direction, cy - span, x, cy, paint);
            c.drawLine(x, cy, x + span * direction, cy + span, paint);
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    @Override public boolean onTouchEvent(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                inertia.begin(e.getEventTime());
                pointer = e.getPointerId(0);
                lastX = e.getX();
                lastY = e.getY();
                sumX = sumY = travelled = 0;
                axis = twoWay ? NONE : VERTICAL;
                getParent().requestDisallowInterceptTouchEvent(true);
                return true;
            case MotionEvent.ACTION_MOVE:
                int index = e.findPointerIndex(pointer);
                if (index < 0)
                    cancel();
                else
                    moved(e.getX(index), e.getY(index), e.getEventTime());
                return true;
            case MotionEvent.ACTION_POINTER_UP:
                if (e.getPointerId(e.getActionIndex()) == pointer)
                    cancel();
                return true;
            case MotionEvent.ACTION_UP:
                if (settings.momentum)
                    inertia.fling(e.getEventTime());
                else
                    inertia.stop();
                pointer = -1;
                axis = NONE;
                getParent().requestDisallowInterceptTouchEvent(false);
                return true;
            case MotionEvent.ACTION_CANCEL:
                cancel();
                return true;
            default:
                return true;
        }
    }

    private void moved(float x, float y, long time) {
        float dx = x - lastX, dy = y - lastY;
        lastX = x;
        lastY = y;
        if (axis == NONE) {
            sumX += dx;
            sumY += dy;
            if (Math.hypot(sumX, sumY) < 6 * density)
                return;
            axis = Math.abs(sumY) >= Math.abs(sumX) ? VERTICAL : HORIZONTAL;
            dx = sumX;
            dy = sumY;
        }
        float scale = (settings.naturalScroll ? 1 : -1) * 3f * settings.scrollSpeed / 100f / density;
        float vertical = axis == VERTICAL ? dy * scale : 0;
        // Wheel-right and wheel-up have opposite content-motion signs, as on the trackpad's two-finger scroll.
        float horizontal = axis == HORIZONTAL ? -dx * scale : 0;
        if (vertical == 0 && horizontal == 0)
            return;
        output.scroll(vertical, horizontal);
        inertia.record(vertical, horizontal, time);
        travelled += Math.abs(axis == VERTICAL ? dy : dx);
        if (travelled >= 18 * density) {
            travelled %= 18 * density;
            tick.run();
        }
    }
}
