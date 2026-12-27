package com.termux.x11.nightsky;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;

/**
 * Colours and surfaces of Nightsky Streaming's "Studio Glass" bottom-screen theme.
 * Ported from Nightsky Streaming Build 431 (GPL-3.0): ThorTheme and ThorButtonShape.
 */
final class Look {
    static final int TEXT = 0xffededed, ACCENT = 0xffafafaf, BACKGROUND = Color.BLACK;
    static final int SURFACE = 0xff151515, LINE = 0xff434343, PRESSED = 0xff222222;
    private static final int PAD_FILL = 0xff0e0e0e, PAD_LINE = 0xff505050;

    private Look() { }

    static float density(Context context) {
        return context.getResources().getDisplayMetrics().density;
    }

    static int dp(Context context, float value) {
        return Math.round(value * density(context));
    }

    static StateListDrawable button(Context context, boolean selected) {
        StateListDrawable states = new StateListDrawable();
        states.addState(new int[] {android.R.attr.state_pressed}, new Rim(context, PRESSED, LINE, 5, false, true));
        states.addState(new int[] {}, new Rim(context, selected ? PRESSED : SURFACE, LINE, 5, false, selected));
        return states;
    }

    static GradientDrawable pad(Context context) {
        return new Rim(context, PAD_FILL, PAD_LINE, 8, true, false);
    }

    /** Flat face with straight edge highlights. */
    private static final class Rim extends GradientDrawable {
        private final Paint highlight = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float density, radius;
        private final boolean pad, active;

        Rim(Context context, int fill, int line, float radiusDp, boolean pad, boolean active) {
            density = Look.density(context);
            radius = radiusDp * density;
            this.pad = pad;
            this.active = active;
            int border = Math.max(1, Math.round(density));
            setColor(fill);
            setCornerRadius(radius);
            setStroke(border, active ? 0xff626262 : line);
            highlight.setStrokeWidth(border);
        }

        @Override public ConstantState getConstantState() { return null; }

        @Override public void draw(Canvas canvas) {
            super.draw(canvas);
            Rect bounds = getBounds();
            float left = bounds.left + radius, right = bounds.right - radius;
            if (right <= left || bounds.height() < 2 * density)
                return;
            float inset = highlight.getStrokeWidth() / 2f;
            float top = bounds.top + inset, bottom = bounds.bottom - inset;
            edge(canvas, left, top, right, top, pad ? 0xff696969 : active ? 0xffafafaf : 0xff747474);
            if (pad)
                return;
            edge(canvas, left, bottom, right, bottom, active ? 0xff838383 : 0xff595959);

            float sideTop = bounds.top + 4 * density;
            float sideBottom = Math.min(bounds.top + 8 * density, bottom);
            if (sideBottom <= sideTop)
                return;
            float side = 2 * density;
            edge(canvas, bounds.left + side, sideTop, bounds.left + side, sideBottom, 0xff626262);
            edge(canvas, bounds.right - side, sideTop, bounds.right - side, sideBottom, 0xff626262);
        }

        private void edge(Canvas canvas, float x1, float y1, float x2, float y2, int color) {
            highlight.setColor(color);
            highlight.setAlpha(getAlpha());
            canvas.drawLine(x1, y1, x2, y2, highlight);
        }
    }
}
