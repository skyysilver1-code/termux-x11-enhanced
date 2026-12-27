package com.termux.x11.nightsky;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.InsetDrawable;
import android.widget.Button;

/**
 * A key of the on-screen keyboard: a text legend, or line art which does not depend on the installed fonts.
 * Ported from Nightsky Streaming Build 431 (GPL-3.0): ThorKeyButton, ThorKeyboardIconButton,
 * ThorClipboardButton and ThorGlyphButton.
 */
@SuppressLint({"ViewConstructor", "AppCompatCustomView"})
final class KeyButton extends Button {
    enum Art { NONE, SHIFT, ENTER, BACKSPACE, CLIPBOARD, KEYBOARD, SCROLL_PAD, SETTINGS, CLOSE }

    private final Art art;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private int inset;
    private boolean marked;

    KeyButton(Context context, Art art) {
        super(context);
        this.art = art;
    }

    /** Keeps the visual gutter inside the button, so a touch between two keys still lands on one of them. */
    void setInset(int inset) {
        this.inset = inset;
    }

    /** Caps Lock under the Shift arrow, or a padlock on the keyboard button. */
    void setMarked(boolean marked) {
        if (this.marked != marked) {
            this.marked = marked;
            invalidate();
        }
    }

    @Override public void setBackground(Drawable background) {
        super.setBackground(background != null && inset != 0 ? new InsetDrawable(background, inset) : background);
    }

    @Override protected void onDraw(Canvas canvas) {
        int save = canvas.save();
        if (isPressed())
            canvas.translate(0, Math.max(1, Math.round(Look.density(getContext()))));
        if (art == Art.NONE)
            super.onDraw(canvas);
        else
            drawArt(canvas);
        canvas.restoreToCount(save);
    }

    private void drawArt(Canvas c) {
        float d = Look.density(getContext());
        float scale = d * Math.min(1f, Math.min(getWidth() / (26 * d), getHeight() / (24 * d)));
        c.translate(getWidth() / 2f + getScrollX(), getHeight() / 2f + getScrollY());
        c.scale(scale, scale);
        paint.setColor(getCurrentTextColor());
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(1.5f);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
        path.rewind();
        switch (art) {
            case SHIFT:
                polygon(-8, 0, 0, -8, 8, 0, 3.5f, 0, 3.5f, 7, -3.5f, 7, -3.5f, 0);
                c.drawPath(path, paint);
                if (marked)
                    c.drawLine(-4, 10, 4, 10, paint);
                break;
            case ENTER:
                path.moveTo(8, -7);
                path.lineTo(8, 1);
                path.quadTo(8, 4, 5, 4);
                path.lineTo(-8, 4);
                path.moveTo(-3, -1);
                path.lineTo(-8, 4);
                path.lineTo(-3, 9);
                c.drawPath(path, paint);
                break;
            case BACKSPACE:
                polygon(-10, 0, -4, -6, 9, -6, 9, 6, -4, 6);
                c.drawPath(path, paint);
                c.drawLine(-1, -3, 5, 3, paint);
                c.drawLine(-1, 3, 5, -3, paint);
                break;
            case CLIPBOARD:
                c.drawRoundRect(-8, -9, 8, 10, 1, 1, paint);
                paint.setStyle(Paint.Style.FILL);
                c.drawRoundRect(-3.5f, -10.5f, 3.5f, -7.5f, 1, 1, paint);
                c.drawLine(-4, -2, 4, -2, paint);
                c.drawLine(-4, 3, 4, 3, paint);
                break;
            case SCROLL_PAD:
                c.drawLine(-8, 0, 8, 0, paint);
                c.drawLine(0, -8, 0, 8, paint);
                for (int s = -1; s <= 1; s += 2) {
                    c.drawLine(-2.5f, s * 5.5f, 0, s * 8, paint);
                    c.drawLine(2.5f, s * 5.5f, 0, s * 8, paint);
                    c.drawLine(s * 5.5f, -2.5f, s * 8, 0, paint);
                    c.drawLine(s * 5.5f, 2.5f, s * 8, 0, paint);
                }
                break;
            case SETTINGS:
                c.drawCircle(0, 0, 6, paint);
                c.drawCircle(0, 0, 2, paint);
                for (int i = 0; i < 8; i++) {
                    double a = i * Math.PI / 4;
                    c.drawLine((float) Math.cos(a) * 6, (float) Math.sin(a) * 6,
                            (float) Math.cos(a) * 9, (float) Math.sin(a) * 9, paint);
                }
                break;
            case CLOSE:
                c.drawLine(-6, -6, 6, 6, paint);
                c.drawLine(-6, 6, 6, -6, paint);
                break;
            default: // KEYBOARD
                c.drawRoundRect(-10, -7, 10, 7, 2, 2, paint);
                for (int y = -3; y <= 1; y += 4)
                    for (int x = -6; x <= 6; x += 4)
                        c.drawPoint(x, y, paint);
                c.drawLine(-5, 4, 5, 4, paint);
                if (marked) {
                    paint.setStyle(Paint.Style.FILL_AND_STROKE);
                    c.drawRoundRect(4, 2, 11, 9, 1.5f, 1.5f, paint);
                    paint.setStyle(Paint.Style.STROKE);
                    c.drawArc(5.2f, -3f, 9.8f, 4f, 180, 180, false, paint);
                }
        }
    }

    private void polygon(float... points) {
        path.moveTo(points[0], points[1]);
        for (int i = 2; i < points.length; i += 2)
            path.lineTo(points[i], points[i + 1]);
        path.close();
    }
}
