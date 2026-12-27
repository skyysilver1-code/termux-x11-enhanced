package com.termux.x11.nightsky;

import android.annotation.SuppressLint;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;

/**
 * A relative pad: one finger moves the pointer, two fingers scroll, taps click, holding still drags.
 * Ported from Nightsky Streaming Build 431 (GPL-3.0): DesktopTrackpad.
 */
@SuppressLint("ViewConstructor")
final class Trackpad extends View {
    interface Sink {
        void move(float dx, float dy);
        void scroll(float vertical, float horizontal);
        void mouseButton(int button, boolean down);
    }

    private static final int LEFT = 1, RIGHT = 3, BUTTONS = 4;

    private final Sink sink;
    private final PanelSettings settings;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ScrollMomentum inertia;
    private final float density, slop, doubleTapSlop;
    private final boolean[] pulsed = new boolean[BUTTONS];
    private final Runnable[] releases = new Runnable[BUTTONS];
    private final Runnable confirmSingleTap = this::confirmSingleTap, beginDrag = this::beginDrag;
    private long pendingTapTime = -1, downTime;
    private float pendingTapX, pendingTapY, lastX, lastY, distance;
    private boolean secondTap, active, ignored, moved, wasTwoFinger, dragging;

    Trackpad(Context context, PanelSettings settings, Sink sink) {
        super(context);
        this.settings = settings;
        this.sink = sink;
        inertia = new ScrollMomentum(sink::scroll);
        density = Look.density(context);
        ViewConfiguration thresholds = ViewConfiguration.get(context);
        slop = thresholds.getScaledTouchSlop();
        doubleTapSlop = thresholds.getScaledDoubleTapSlop();
        setBackground(Look.pad(context));
        setClickable(true);
        setFocusable(false);
        setContentDescription("Trackpad");
        for (int i = LEFT; i < BUTTONS; i++) {
            final int button = i;
            releases[i] = () -> {
                if (pulsed[button]) {
                    pulsed[button] = false;
                    sink.mouseButton(button, false);
                }
            };
        }
    }

    private void beginDrag() {
        if (!active || ignored || moved || wasTwoFinger)
            return;
        confirmSingleTap();
        releases[LEFT].run();
        dragging = true;
        sink.mouseButton(LEFT, true);
    }

    private void endDrag() {
        handler.removeCallbacks(beginDrag);
        if (dragging) {
            dragging = false;
            sink.mouseButton(LEFT, false);
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    @Override public boolean onTouchEvent(MotionEvent event) {
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            down(event);
            return true;
        }
        if (action == MotionEvent.ACTION_CANCEL || ((!active || ignored) && action == MotionEvent.ACTION_UP)) {
            releaseInputs();
            return true;
        }
        if (!active || ignored)
            return true;
        switch (action) {
            case MotionEvent.ACTION_POINTER_DOWN:
                endDrag();
                if (event.getPointerCount() > 2) {
                    inertia.stop();
                    clearPendingTap();
                    ignored = moved = true;
                } else {
                    wasTwoFinger = true;
                    inertia.begin(event.getEventTime());
                    follow(event, -1);
                }
                break;
            case MotionEvent.ACTION_POINTER_UP:
                if ((event.getFlags() & MotionEvent.FLAG_CANCELED) != 0)
                    releaseInputs();
                else
                    follow(event, event.getActionIndex());
                break;
            case MotionEvent.ACTION_MOVE:
                move(event);
                break;
            case MotionEvent.ACTION_UP:
                up(event);
                break;
        }
        return true;
    }

    private void down(MotionEvent event) {
        requestUnbufferedDispatch(event);
        resetTouch();
        secondTap = pendingTapTime >= 0 && event.getEventTime() >= pendingTapTime
                && event.getEventTime() - pendingTapTime <= ViewConfiguration.getDoubleTapTimeout()
                && Math.hypot(event.getX() - pendingTapX, event.getY() - pendingTapY) <= doubleTapSlop;
        if (secondTap)
            handler.removeCallbacks(confirmSingleTap);
        else
            confirmSingleTap();
        active = true;
        distance = 0;
        downTime = event.getEventTime();
        follow(event, -1);
        if (settings.holdToDrag)
            handler.postDelayed(beginDrag, 420);
        if (getParent() != null)
            getParent().requestDisallowInterceptTouchEvent(true);
    }

    private void move(MotionEvent event) {
        float x = centroid(event, true, -1), y = centroid(event, false, -1), dx = x - lastX, dy = y - lastY;
        distance += Math.hypot(dx, dy);
        moved |= distance > slop;
        if (moved)
            handler.removeCallbacks(beginDrag);
        // A confirmed earlier tap must not become a drag when this contact moves.
        if ((dx != 0 || dy != 0) && pulsed[LEFT])
            releases[LEFT].run();
        if (event.getPointerCount() == 2) {
            if (moved) {
                // 40 dp of travel is one 120-unit high-resolution wheel notch.
                // Wheel-up and wheel-right have opposite content-motion signs.
                float scale = (settings.naturalScroll ? 1 : -1) * 3 / density * settings.scrollSpeed / 100f;
                float vertical = dy * scale, horizontal = -dx * scale;
                sink.scroll(vertical, horizontal);
                inertia.record(vertical, horizontal, event.getEventTime());
            }
        } else if (!wasTwoFinger && (dx != 0 || dy != 0)) {
            float scale = settings.pointerSpeed / 100f;
            sink.move(dx * scale, dy * scale);
        }
        // After a two-finger gesture, the remaining finger cannot move or click accidentally.
        lastX = x;
        lastY = y;
    }

    private void up(MotionEvent event) {
        boolean canceled = (event.getFlags() & MotionEvent.FLAG_CANCELED) != 0;
        boolean tap = !dragging && !moved && event.getEventTime() - downTime <= 300 && !canceled;
        endDrag();
        if (settings.momentum && wasTwoFinger && moved && !canceled)
            inertia.fling(event.getEventTime());
        else
            inertia.stop();
        active = false;
        if (getParent() != null)
            getParent().requestDisallowInterceptTouchEvent(false);
        if (canceled) {
            clearPendingTap();
        } else if (tap && !wasTwoFinger && settings.doubleTapRightClick) {
            if (secondTap) {
                clearPendingTap();
                pulse(RIGHT);
            } else {
                pendingTapTime = event.getEventTime();
                pendingTapX = event.getX();
                pendingTapY = event.getY();
                handler.postDelayed(confirmSingleTap, ViewConfiguration.getDoubleTapTimeout());
            }
        } else {
            confirmSingleTap();
            if (tap && settings.tapToClick) {
                if (wasTwoFinger)
                    pulse(RIGHT);
                else
                    performClick();
            }
        }
    }

    private void follow(MotionEvent event, int skip) {
        lastX = centroid(event, true, skip);
        lastY = centroid(event, false, skip);
    }

    private static float centroid(MotionEvent event, boolean x, int skip) {
        float total = 0;
        int count = 0;
        for (int i = 0; i < event.getPointerCount(); i++) {
            if (i == skip)
                continue;
            total += x ? event.getX(i) : event.getY(i);
            count++;
        }
        return count == 0 ? 0 : total / count;
    }

    @Override public boolean performClick() {
        super.performClick();
        pulse(LEFT);
        return true;
    }

    private void pulse(int button) {
        handler.removeCallbacks(releases[button]);
        releases[button].run();
        pulsed[button] = true;
        sink.mouseButton(button, true);
        handler.postDelayed(releases[button], 100);
    }

    void releaseInputs() {
        clearPendingTap();
        resetTouch();
    }

    private void confirmSingleTap() {
        if (pendingTapTime < 0)
            return;
        clearPendingTap();
        if (settings.tapToClick)
            performClick();
    }

    private void clearPendingTap() {
        handler.removeCallbacks(confirmSingleTap);
        pendingTapTime = -1;
        secondTap = false;
    }

    private void resetTouch() {
        inertia.stop();
        endDrag();
        active = ignored = moved = wasTwoFinger = false;
        for (int i = LEFT; i < BUTTONS; i++) {
            handler.removeCallbacks(releases[i]);
            releases[i].run();
        }
        if (getParent() != null)
            getParent().requestDisallowInterceptTouchEvent(false);
    }

    @Override protected void onDetachedFromWindow() {
        releaseInputs();
        super.onDetachedFromWindow();
    }
}
