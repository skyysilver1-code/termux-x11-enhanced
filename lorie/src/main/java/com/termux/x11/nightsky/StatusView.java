package com.termux.x11.nightsky;

import android.annotation.SuppressLint;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.os.BatteryManager;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Battery and clock for the toolbar.
 * Ported from Nightsky Streaming Build 431 (GPL-3.0): ThorStatusView.
 */
@SuppressLint("ViewConstructor")
final class StatusView extends LinearLayout {
    private final TextView clock;
    private final Battery battery;
    private final boolean clock24;
    private boolean registered;
    private final Runnable tick = new Runnable() {
        @Override public void run() {
            refreshClock();
            postDelayed(this, 15_000);
        }
    };
    private final BroadcastReceiver batteryReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            if (Intent.ACTION_BATTERY_CHANGED.equals(intent.getAction()))
                updateBattery(intent);
        }
    };

    StatusView(Context context, boolean clock24) {
        super(context);
        this.clock24 = clock24;
        setGravity(Gravity.CENTER_VERTICAL);
        battery = new Battery(context);
        addView(battery, new LayoutParams(Look.dp(context, 24), Look.dp(context, 12)));
        clock = new TextView(context);
        clock.setTextSize(11);
        clock.setTextColor(Look.TEXT);
        clock.setSingleLine(true);
        LayoutParams size = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        size.leftMargin = Look.dp(context, 10);
        addView(clock, size);
        refreshClock();
    }

    private void refreshClock() {
        clock.setText(new SimpleDateFormat(clock24 ? "HH:mm" : "h:mm a", Locale.getDefault()).format(new Date()));
    }

    private void updateBattery(Intent intent) {
        int level = intent == null ? -1 : intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
        int scale = intent == null ? 0 : intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
        battery.percent = level >= 0 && scale > 0 ? Math.max(0, Math.min(100, Math.round(level * 100f / scale))) : -1;
        battery.setContentDescription(battery.percent < 0 ? "Battery unavailable" : "Battery " + battery.percent + "%");
        battery.invalidate();
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        // This receiver listens only to Android's protected system battery broadcast.
        updateBattery(getContext().registerReceiver(batteryReceiver, new IntentFilter(Intent.ACTION_BATTERY_CHANGED)));
        registered = true;
        tick.run();
    }

    @Override protected void onDetachedFromWindow() {
        removeCallbacks(tick);
        if (registered)
            getContext().unregisterReceiver(batteryReceiver);
        registered = false;
        super.onDetachedFromWindow();
    }

    private static final class Battery extends View {
        private int percent = -1;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        Battery(Context context) {
            super(context);
        }

        @Override protected void onDraw(Canvas canvas) {
            float d = Look.density(getContext()), stroke = 1.4f * d, width = getWidth() - 2 * d, height = getHeight();
            paint.setColor(Look.TEXT);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(stroke);
            canvas.drawRoundRect(stroke / 2, stroke / 2, width - stroke / 2, height - stroke / 2, 3 * d, 3 * d, paint);
            paint.setStyle(Paint.Style.FILL);
            canvas.drawRoundRect(width - .5f * d, .28f * height, width + 2 * d, .72f * height, 1.5f * d, 1.5f * d, paint);
            if (percent < 0)
                return;
            paint.setTextSize(9 * d);
            paint.setTypeface(Typeface.DEFAULT_BOLD);
            paint.setTextAlign(Paint.Align.CENTER);
            canvas.drawText(Integer.toString(percent), width / 2,
                    height / 2 - (paint.ascent() + paint.descent()) / 2, paint);
        }
    }
}
