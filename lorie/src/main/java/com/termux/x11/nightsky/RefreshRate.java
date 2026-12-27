package com.termux.x11.nightsky;

import android.os.Build;
import android.view.Display;
import android.view.Surface;
import android.view.Window;
import android.view.WindowManager;

/**
 * Asks Android for a high refresh rate. Some phones hold an app that states no preference at 60 Hz,
 * whatever the rate chosen in the system settings.
 */
public final class RefreshRate {
    /** Leaves room for panels that report 120 Hz as a slightly higher number. */
    private static final float TOLERANCE = 0.5f;

    private RefreshRate() {}

    /** The highest rate the setting allows, or 0 to leave the choice to the system. */
    static float limit(String setting) {
        switch (setting) {
            case "120": return 120;
            case "highest": return Float.MAX_VALUE;
            default: return 0;
        }
    }

    /**
     * Index of the fastest mode within the limit that keeps the current resolution, or -1.
     * Changing the resolution would make the whole display blink and resize every app.
     */
    static int pick(int width, int height, int[] widths, int[] heights, float[] rates, float limit) {
        int best = -1;
        for (int i = 0; i < rates.length; i++)
            if (widths[i] == width && heights[i] == height && rates[i] <= limit + TOLERANCE && (best < 0 || rates[i] > rates[best]))
                best = i;
        return best;
    }

    /** The mode to ask for, or null to leave the choice to the system. */
    public static Display.Mode choose(Display display, String setting) {
        float limit = limit(setting);
        if (display == null || limit <= 0)
            return null;

        Display.Mode current = display.getMode();
        Display.Mode[] modes = display.getSupportedModes();
        int[] widths = new int[modes.length], heights = new int[modes.length];
        float[] rates = new float[modes.length];
        for (int i = 0; i < modes.length; i++) {
            widths[i] = modes[i].getPhysicalWidth();
            heights[i] = modes[i].getPhysicalHeight();
            rates[i] = modes[i].getRefreshRate();
        }
        int index = pick(current.getPhysicalWidth(), current.getPhysicalHeight(), widths, heights, rates, limit);
        return index < 0 ? null : modes[index];
    }

    /** Null takes an earlier request back. */
    public static void apply(Window window, Display.Mode mode) {
        WindowManager.LayoutParams attributes = window.getAttributes();
        int id = mode == null ? 0 : mode.getModeId();
        float rate = mode == null ? 0 : mode.getRefreshRate();
        if (attributes.preferredDisplayModeId == id && attributes.preferredRefreshRate == rate)
            return;
        attributes.preferredDisplayModeId = id;
        attributes.preferredRefreshRate = rate;
        window.setAttributes(attributes);
    }

    /** The surface has its own vote, and a rate of 0 takes it back. */
    public static void apply(Surface surface, float rate) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && surface != null && surface.isValid())
            surface.setFrameRate(rate, Surface.FRAME_RATE_COMPATIBILITY_DEFAULT);
    }
}
