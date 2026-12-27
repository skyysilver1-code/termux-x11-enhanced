package com.termux.x11.nightsky;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;

import java.util.ArrayList;
import java.util.List;

/**
 * A short list of the texts copied while the panel is open, for its clipboard key. It is kept in memory only and is
 * never written to storage. Ported from Nightsky Streaming Build 431 (GPL-3.0): ThorClipboard.
 */
final class CopiedTexts {
    private static final int MAX_ITEMS = 20, MAX_LENGTH = 16384;
    private static final List<String> HISTORY = new ArrayList<>();
    private static String dismissed;

    private CopiedTexts() { }

    private static String current(Context context) {
        try {
            ClipboardManager manager = (ClipboardManager) context.getSystemService(Context.CLIPBOARD_SERVICE);
            ClipData clip = manager == null ? null : manager.getPrimaryClip();
            CharSequence text = clip == null || clip.getItemCount() == 0 ? null : clip.getItemAt(0).getText();
            return text == null ? "" : limit(text.toString());
        } catch (RuntimeException unavailable) {
            return "";
        }
    }

    private static String limit(String text) {
        int points = Math.min(MAX_LENGTH, text.codePointCount(0, text.length()));
        return text.substring(0, text.offsetByCodePoints(0, points));
    }

    /** Newest first. A repeated text moves to the top instead of being listed twice. */
    static void remember(Context context) {
        String text = current(context);
        if (text.trim().isEmpty() || text.equals(dismissed))
            return;
        dismissed = null;
        HISTORY.remove(text);
        HISTORY.add(0, text);
        while (HISTORY.size() > MAX_ITEMS)
            HISTORY.remove(HISTORY.size() - 1);
    }

    static List<String> items(Context context) {
        remember(context);
        return new ArrayList<>(HISTORY);
    }

    /** A removed text stays gone even while it is still on the clipboard; a new copy brings it back. */
    static void remove(String text) {
        HISTORY.remove(text);
        dismissed = text;
    }

    static void clear(Context context) {
        HISTORY.clear();
        String now = current(context);
        dismissed = now.isEmpty() ? null : now;
    }

    /** One line for a list row. */
    static String preview(String text) {
        String line = text.replaceAll("\\s+", " ").trim();
        return line.length() > 140 ? line.substring(0, 140) + "…" : line;
    }
}
