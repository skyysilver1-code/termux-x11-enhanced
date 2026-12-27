package com.termux.x11.nightsky;

import android.annotation.SuppressLint;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.os.Build;
import android.os.SystemClock;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Nightsky Streaming's bottom-screen keyboard and trackpad, sitting under the X11 screen.
 *
 * Ported from Nightsky Streaming Build 431 (GPL-3.0): ThorControlsLayout. The streaming-only parts (on-screen gamepad,
 * hotkey grid, stream statistics, picture settings) are not carried over.
 *
 * Every key and button which goes down is tracked with the view or gesture that owns it, so it always comes up again:
 * when the finger lifts or leaves the key, when the page changes, and when the panel or the window goes away.
 */
@SuppressLint("ViewConstructor")
public final class NightskyPanel extends LinearLayout {
    public interface Sink {
        /** An Android key code going down or up. */
        void key(int keyCode, boolean down);
        /** Puts copied text into the focused X11 window. */
        void paste(String text);
        /** Relative pixels, with the pointer speed already applied. */
        void move(float dx, float dy);
        /** Wheel units, 120 per notch: positive vertical is wheel up, positive horizontal is wheel right. */
        void scroll(float vertical, float horizontal);
        /** 1 left, 2 middle, 3 right. */
        void mouseButton(int button, boolean down);
        void openSettings();
        void hide();
    }

    private static final int SHIFT = KeyEvent.KEYCODE_SHIFT_LEFT, WIN = KeyEvent.KEYCODE_META_LEFT;
    private static final int BUTTONS = 4;
    private static final int FILL = LayoutParams.MATCH_PARENT, WRAP = LayoutParams.WRAP_CONTENT;
    private static final String KEYBOARD = "keyboard", FUNCTIONS = "functions", NUMPAD = "numpad", SCROLL_PAD = "scroll_pad";

    private final Sink sink;
    private final SharedPreferences state;
    private PanelSettings settings;

    // What the panel shows.
    private boolean keyboardVisible, functions, numpad, scrollPadVisible, symbols;
    private Trackpad pad;
    private ScrollLane strip, scrollPad;
    private KeyButton keyboardToggle;
    private final List<KeyButton> modifierKeys = new ArrayList<>(), characterKeys = new ArrayList<>();

    // Armed modifiers apply to the next key, locked ones to every key until they are tapped again.
    private final Set<Integer> armed = new LinkedHashSet<>(), locked = new LinkedHashSet<>();
    private final Map<Integer, Long> lastModifierTap = new HashMap<>();
    private boolean capsLock;
    private long lastShiftTap = -1, lastClipboardTap = -1;

    // Who holds what.
    private final Map<Object, int[]> heldKeys = new HashMap<>();
    private final Map<Integer, Integer> keyOwners = new HashMap<>();
    private final Map<Object, Integer> heldModifiers = new HashMap<>(), heldButtons = new HashMap<>();
    private final Set<Object> usedModifiers = new HashSet<>();
    private final boolean[] padHeld = new boolean[BUTTONS];
    private boolean shiftForClick;

    // Holding the keyboard button locks everything else on the panel.
    private boolean inputLocked, lockedTouchAllowed;
    // A swipe in from the right edge switches between the keyboard and the trackpad.
    private MotionEvent edgeDown;
    private boolean edgeConsumed;

    private final Runnable copy = () -> {
        lastClipboardTap = -1;
        chord(KeyEvent.KEYCODE_CTRL_LEFT, KeyEvent.KEYCODE_C);
    };
    private final ClipboardManager.OnPrimaryClipChangedListener clipListener = () -> CopiedTexts.remember(getContext());

    public NightskyPanel(Context context, PanelSettings settings, Sink sink) {
        super(context);
        this.settings = settings;
        this.sink = sink;
        state = context.getSharedPreferences("nightsky_panel", Context.MODE_PRIVATE);
        keyboardVisible = state.getBoolean(KEYBOARD, true);
        functions = state.getBoolean(FUNCTIONS, false);
        numpad = state.getBoolean(NUMPAD, false);
        scrollPadVisible = state.getBoolean(SCROLL_PAD, false);
        setOrientation(VERTICAL);
        setBackgroundColor(Look.BACKGROUND);
        setMotionEventSplittingEnabled(true);
        setLayoutDirection(LAYOUT_DIRECTION_LTR);
        // Empty space belongs to the panel, a touch there must not reach what is below it.
        setClickable(true);
        setFocusable(false);
        build();
    }

    public void configure(PanelSettings updated) {
        if (updated.key().equals(settings.key()))
            return;
        settings = updated;
        build();
    }

    // ---- Layout -------------------------------------------------------------------------------------------------

    private int dp(float value) {
        return Look.dp(getContext(), value);
    }

    private LinearLayout row() {
        LinearLayout row = new LinearLayout(getContext());
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMotionEventSplittingEnabled(true);
        return row;
    }

    private LinearLayout column() {
        LinearLayout column = new LinearLayout(getContext());
        column.setOrientation(VERTICAL);
        column.setMotionEventSplittingEnabled(true);
        return column;
    }

    private static LayoutParams wide(float weight) {
        return new LayoutParams(0, FILL, weight);
    }

    private static LayoutParams tall(float weight) {
        return new LayoutParams(FILL, 0, weight);
    }

    private KeyButton button(KeyButton.Art art, String label, String description, Runnable action) {
        KeyButton b = new KeyButton(getContext(), art);
        b.setText(label);
        b.setContentDescription(description);
        b.setTextColor(Look.TEXT);
        b.setAllCaps(false);
        b.setSingleLine(true);
        b.setIncludeFontPadding(false);
        b.setPadding(0, 0, 0, 0);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setMinHeight(0);
        b.setMinimumHeight(0);
        b.setFocusable(false); // The X11 screen keeps the input focus.
        b.setSoundEffectsEnabled(false);
        b.setStateListAnimator(null);
        b.setBackgroundTintList(null);
        b.setBackground(Look.button(getContext(), false));
        b.setOnClickListener(v -> {
            feedback();
            action.run();
        });
        return b;
    }

    private void clear() {
        releaseInputs();
        removeAllViews();
        modifierKeys.clear();
        characterKeys.clear();
        pad = null;
        strip = scrollPad = null;
        keyboardToggle = null;
    }

    private void build() {
        clear();
        addToolbar();
        LinearLayout body = row();
        body.setPadding(dp(12), 0, dp(12), dp(6));
        addView(body, tall(1));
        if (keyboardVisible)
            body.addView(numpad ? numpad() : keyboard(), wide(1));
        else
            addPads(body);
        addMouseButtons();
        refreshModifiers();
        applyInputLock();
    }

    private void addToolbar() {
        LinearLayout bar = row();
        bar.setPadding(dp(12), dp(6), dp(12), dp(6));
        LinearLayout status = row();
        status.setGravity(Gravity.LEFT | Gravity.CENTER_VERTICAL);
        status.addView(new StatusView(getContext(), settings.clock24), new LayoutParams(WRAP, FILL));
        bar.addView(status, wide(1));
        addTool(bar, KeyButton.Art.NONE, "Fn", "Function keys", () -> show(FUNCTIONS, functions = !functions || numpad));
        addTool(bar, KeyButton.Art.NONE, "123", "Number pad", () -> show(NUMPAD, numpad = !numpad || !keyboardVisible));
        addTool(bar, KeyButton.Art.SCROLL_PAD, "", "Show or hide the scroll pad", () -> {
            scrollPadVisible = !scrollPadVisible || keyboardVisible;
            keyboardVisible = false;
            state.edit().putBoolean(SCROLL_PAD, scrollPadVisible).putBoolean(KEYBOARD, false).apply();
            build();
        });
        addTool(bar, KeyButton.Art.SETTINGS, "", "Settings", () -> {
            releaseInputs();
            sink.openSettings();
        });
        addTool(bar, KeyButton.Art.CLOSE, "", "Hide the panel", () -> {
            releaseInputs();
            sink.hide();
        });
        addView(bar, new LayoutParams(FILL, dp(48)));
        View line = new View(getContext());
        line.setBackgroundColor(Look.LINE);
        LayoutParams size = new LayoutParams(FILL, Math.max(1, dp(1)));
        size.bottomMargin = dp(6);
        addView(line, size);
    }

    private void addTool(LinearLayout bar, KeyButton.Art art, String label, String description, Runnable action) {
        KeyButton tool = button(art, label, description, action);
        tool.setTextSize(12);
        LayoutParams size = new LayoutParams(dp(36), dp(36));
        size.leftMargin = dp(3);
        bar.addView(tool, size);
    }

    /** Fn and 123 both bring the keyboard up. Fn leaves the number pad, which has no function keys. */
    private void show(String key, boolean on) {
        if (key.equals(FUNCTIONS))
            numpad = false;
        keyboardVisible = true;
        state.edit().putBoolean(key, on).putBoolean(NUMPAD, numpad).putBoolean(KEYBOARD, true).apply();
        build();
    }

    private void toggleKeyboard() {
        keyboardVisible = !keyboardVisible;
        state.edit().putBoolean(KEYBOARD, keyboardVisible).apply();
        build();
    }

    private void addPads(LinearLayout body) {
        if (scrollPadVisible) {
            scrollPad = new ScrollLane(getContext(), true, settings, sink::scroll, this::feedback);
            LayoutParams size = wide(.475f);
            size.rightMargin = dp(6);
            body.addView(scrollPad, size);
        }
        pad = new Trackpad(getContext(), settings, new Trackpad.Sink() {
            @Override public void move(float dx, float dy) { sink.move(dx, dy); }
            @Override public void scroll(float vertical, float horizontal) { sink.scroll(vertical, horizontal); }
            @Override public void mouseButton(int button, boolean down) { padButton(button, down); }
        });
        body.addView(pad, wide(1));
        strip = new ScrollLane(getContext(), false, settings, sink::scroll, this::feedback);
        LayoutParams size = new LayoutParams(dp(44), FILL);
        size.leftMargin = dp(6);
        body.addView(strip, size);
    }

    private void addMouseButtons() {
        LinearLayout footer = row();
        footer.setPadding(dp(11), 0, dp(11), dp(8));
        addMouseButton(footer, "Left click", 1);
        addMouseButton(footer, "Middle", 2);
        addMouseButton(footer, "Right click", 3);
        keyboardToggle = button(KeyButton.Art.KEYBOARD, "",
                "Switch between the keyboard and the trackpad, hold to lock the panel", () -> {
            if (inputLocked)
                setInputLocked(false);
            else
                toggleKeyboard();
        });
        keyboardToggle.setOnLongClickListener(v -> {
            feedback();
            setInputLocked(!inputLocked);
            return true;
        });
        footer.addView(keyboardToggle, spaced(wide(.65f)));
        addView(footer, new LayoutParams(FILL, dp(52)));
    }

    private LayoutParams spaced(LayoutParams size) {
        size.setMargins(dp(1), dp(1), dp(1), dp(1));
        return size;
    }

    private void addMouseButton(LinearLayout footer, String label, int button) {
        KeyButton b = button(KeyButton.Art.NONE, label, label, () -> click(button));
        b.setTextSize(13);
        bindHold(b, () -> pressButton(b, button));
        footer.addView(b, spaced(wide(1)));
    }

    // ---- Keyboard -----------------------------------------------------------------------------------------------

    /** Rows of keys sharing the height they are given, with legends that follow the size of their row. */
    private static final class KeyRows extends LinearLayout {
        KeyRows(Context context) {
            super(context);
            setOrientation(VERTICAL);
            setMotionEventSplittingEnabled(true);
        }

        @Override protected void onMeasure(int widthSpec, int heightSpec) {
            super.onMeasure(widthSpec, heightSpec);
            boolean changed = false;
            for (int i = 0; i < getChildCount(); i++)
                changed |= fitLegends(getChildAt(i));
            if (changed)
                super.onMeasure(widthSpec, heightSpec);
        }

        private static boolean fitLegends(View view) {
            if (view instanceof LinearLayout) {
                boolean changed = false;
                for (int i = 0; i < ((LinearLayout) view).getChildCount(); i++)
                    changed |= fitLegends(((LinearLayout) view).getChildAt(i));
                return changed;
            }
            if (!(view instanceof KeyButton) || view.getMeasuredHeight() == 0)
                return false;
            KeyButton key = (KeyButton) view;
            boolean single = key.getText().length() == 1;
            float height = key.getMeasuredHeight() / Look.density(key.getContext()) - 2;
            float size = Math.max(9, Math.min(single ? 21 : 15, height * (single ? .5f : .38f)));
            float current = key.getTextSize() / key.getResources().getDisplayMetrics().scaledDensity;
            if (Math.abs(current - size) < .3f)
                return false;
            key.setTextSize(size);
            return true;
        }
    }

    private LinearLayout keyRow(KeyRows rows, float weight) {
        LinearLayout row = row();
        rows.addView(row, tall(weight));
        return row;
    }

    private void addKey(LinearLayout row, KeyButton key, float weight) {
        key.setInset(dp(1));
        key.setBackground(Look.button(getContext(), false));
        key.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        row.addView(key, row.getOrientation() == VERTICAL ? tall(weight) : wide(weight));
    }

    private KeyButton key(LinearLayout row, String label, int code, float weight) {
        KeyButton.Art art = code == KeyEvent.KEYCODE_ENTER || code == KeyEvent.KEYCODE_NUMPAD_ENTER ? KeyButton.Art.ENTER
                : code == KeyEvent.KEYCODE_DEL ? KeyButton.Art.BACKSPACE : KeyButton.Art.NONE;
        KeyButton key = button(art, label, label, () -> tapKeys(code));
        bindHold(key, () -> pressKeys(key, true, code));
        addKey(row, key, weight);
        return key;
    }

    /** A key whose legend follows Shift. */
    private void character(LinearLayout row, int code) {
        KeyButton key = key(row, "", code, 1);
        key.setTag(code);
        characterKeys.add(key);
    }

    private void modifier(LinearLayout row, String label, int code, float weight) {
        KeyButton key = button(code == SHIFT ? KeyButton.Art.SHIFT : KeyButton.Art.NONE, label, label,
                () -> modifierTapped(code));
        key.setTag(code);
        modifierKeys.add(key);
        bindModifier(key, code);
        addKey(row, key, weight);
    }

    private View keyboard() {
        KeyRows rows = new KeyRows(getContext());
        LinearLayout r;
        if (functions) {
            r = keyRow(rows, .84f);
            for (int i = 0; i < 10; i++)
                key(r, "F" + (i + 1), KeyEvent.KEYCODE_F1 + i, 1);
            r = keyRow(rows, .84f);
            String[] names = {"F11", "F12", "Ins", "Del", "Home", "End", "PgUp", "PgDn", "PrtSc"};
            int[] codes = {KeyEvent.KEYCODE_F11, KeyEvent.KEYCODE_F12, KeyEvent.KEYCODE_INSERT,
                    KeyEvent.KEYCODE_FORWARD_DEL, KeyEvent.KEYCODE_MOVE_HOME, KeyEvent.KEYCODE_MOVE_END,
                    KeyEvent.KEYCODE_PAGE_UP, KeyEvent.KEYCODE_PAGE_DOWN, KeyEvent.KEYCODE_SYSRQ};
            for (int i = 0; i < codes.length; i++)
                key(r, names[i], codes[i], 1);
        }
        r = keyRow(rows, 1);
        key(r, "Esc", KeyEvent.KEYCODE_ESCAPE, .9f);
        modifier(r, "Win", WIN, .9f);
        modifier(r, "Shift", SHIFT, 1);
        modifier(r, "Ctrl", KeyEvent.KEYCODE_CTRL_LEFT, 1);
        modifier(r, "Alt", KeyEvent.KEYCODE_ALT_LEFT, .9f);
        key(r, "Tab", KeyEvent.KEYCODE_TAB, 1);
        key(r, "←", KeyEvent.KEYCODE_DPAD_LEFT, .75f);
        key(r, "↑", KeyEvent.KEYCODE_DPAD_UP, .75f);
        key(r, "↓", KeyEvent.KEYCODE_DPAD_DOWN, .75f);
        key(r, "→", KeyEvent.KEYCODE_DPAD_RIGHT, .75f);

        if (symbols)
            addSymbolRows(rows);
        else
            addLetterRows(rows);

        r = keyRow(rows, 1);
        addKey(r, button(KeyButton.Art.NONE, symbols ? "abc" : "!#", symbols ? "Letters" : "Symbols", () -> {
            symbols = !symbols;
            build();
        }), 1.5f);
        KeyButton clipboard = button(KeyButton.Art.CLIPBOARD, "",
                "Tap to copy, double tap to paste, hold for the copied texts", this::clipboardTapped);
        clipboard.setOnLongClickListener(v -> {
            feedback();
            showCopiedTexts();
            return true;
        });
        addKey(r, clipboard, 1.2f);
        character(r, KeyEvent.KEYCODE_COMMA);
        character(r, KeyEvent.KEYCODE_MINUS);
        key(r, "Space", KeyEvent.KEYCODE_SPACE, 3);
        character(r, KeyEvent.KEYCODE_PERIOD);
        key(r, "Enter", KeyEvent.KEYCODE_ENTER, 1.5f);
        return rows;
    }

    private void addLetterRows(KeyRows rows) {
        LinearLayout r = keyRow(rows, 1);
        for (char c : "1234567890".toCharArray())
            character(r, KeyEvent.KEYCODE_0 + c - '0');
        r = keyRow(rows, 1);
        for (char c : "qwertyuiop".toCharArray())
            character(r, KeyEvent.KEYCODE_A + c - 'a');
        r = keyRow(rows, 1);
        for (char c : "asdfghjkl".toCharArray())
            character(r, KeyEvent.KEYCODE_A + c - 'a');
        r = keyRow(rows, 1);
        modifier(r, "Shift", SHIFT, 1.5f);
        for (char c : "zxcvbnm".toCharArray())
            character(r, KeyEvent.KEYCODE_A + c - 'a');
        key(r, "Backspace", KeyEvent.KEYCODE_DEL, 1.5f);
    }

    private void addSymbolRows(KeyRows rows) {
        for (String symbolRow : new String[] {"!@#$%^&*()", "~`_+=[]{}|", ";:'\"\\<>?/"}) {
            LinearLayout r = keyRow(rows, 1);
            for (char c : symbolRow.toCharArray())
                symbol(r, c);
            if (symbolRow.startsWith(";"))
                key(r, "Backspace", KeyEvent.KEYCODE_DEL, 1.5f);
        }
    }

    /** Symbols are sent as the keys which type them on a US keyboard. */
    private void symbol(LinearLayout row, char c) {
        int index = "!@#$%^&*()~_+{}|:\"<>?".indexOf(c);
        int code = plainKey(index < 0 ? c : "1234567890`-=[]\\;',./".charAt(index));
        int[] keys = index < 0 ? new int[] {code} : new int[] {SHIFT, code};
        KeyButton key = button(KeyButton.Art.NONE, String.valueOf(c), String.valueOf(c), () -> tapKeys(keys));
        bindHold(key, () -> pressKeys(key, true, keys));
        addKey(row, key, 1);
    }

    private static int plainKey(char c) {
        switch (c) {
            case '`': return KeyEvent.KEYCODE_GRAVE;
            case '-': return KeyEvent.KEYCODE_MINUS;
            case '=': return KeyEvent.KEYCODE_EQUALS;
            case '[': return KeyEvent.KEYCODE_LEFT_BRACKET;
            case ']': return KeyEvent.KEYCODE_RIGHT_BRACKET;
            case '\\': return KeyEvent.KEYCODE_BACKSLASH;
            case ';': return KeyEvent.KEYCODE_SEMICOLON;
            case '\'': return KeyEvent.KEYCODE_APOSTROPHE;
            case ',': return KeyEvent.KEYCODE_COMMA;
            case '.': return KeyEvent.KEYCODE_PERIOD;
            case '/': return KeyEvent.KEYCODE_SLASH;
            default: return KeyEvent.KEYCODE_0 + c - '0';
        }
    }

    /** Arrow keys beside a real number pad: a wide 0, with + and Enter two rows tall. */
    private View numpad() {
        KeyRows rows = new KeyRows(getContext());
        LinearLayout whole = row();
        rows.addView(whole, tall(1));

        LinearLayout arrows = column();
        whole.addView(arrows, wide(3));
        arrows.addView(new View(getContext()), tall(3));
        LinearLayout r = row();
        arrows.addView(r, tall(1));
        r.addView(new View(getContext()), wide(1));
        key(r, "↑", KeyEvent.KEYCODE_DPAD_UP, 1);
        r.addView(new View(getContext()), wide(1));
        r = row();
        arrows.addView(r, tall(1));
        key(r, "←", KeyEvent.KEYCODE_DPAD_LEFT, 1);
        key(r, "↓", KeyEvent.KEYCODE_DPAD_DOWN, 1);
        key(r, "→", KeyEvent.KEYCODE_DPAD_RIGHT, 1);
        whole.addView(new View(getContext()), wide(.4f));

        LinearLayout digits = column();
        whole.addView(digits, wide(3));
        r = row();
        digits.addView(r, tall(1));
        key(r, "Num", KeyEvent.KEYCODE_NUM_LOCK, 1);
        key(r, "/", KeyEvent.KEYCODE_NUMPAD_DIVIDE, 1);
        key(r, "*", KeyEvent.KEYCODE_NUMPAD_MULTIPLY, 1);
        for (int start = 7; start > 0; start -= 3) {
            r = row();
            digits.addView(r, tall(1));
            for (int i = start; i < start + 3; i++)
                key(r, String.valueOf(i), KeyEvent.KEYCODE_NUMPAD_0 + i, 1);
        }
        r = row();
        digits.addView(r, tall(1));
        key(r, "0", KeyEvent.KEYCODE_NUMPAD_0, 2);
        key(r, ".", KeyEvent.KEYCODE_NUMPAD_DOT, 1);

        LinearLayout edge = column();
        whole.addView(edge, wide(1));
        key(edge, "-", KeyEvent.KEYCODE_NUMPAD_SUBTRACT, 1);
        key(edge, "+", KeyEvent.KEYCODE_NUMPAD_ADD, 2);
        key(edge, "Enter", KeyEvent.KEYCODE_NUMPAD_ENTER, 2);
        return rows;
    }

    // ---- Modifiers ----------------------------------------------------------------------------------------------

    /**
     * Held, a modifier is a real key for as long as the finger is down. Tapped, it is armed for the next key. Tapped
     * twice, Ctrl and Alt stay armed, Shift is Caps Lock and Win opens the start menu.
     */
    private void modifierTapped(int code) {
        long now = SystemClock.uptimeMillis();
        if (code == SHIFT) {
            boolean again = lastShiftTap >= 0 && now - lastShiftTap <= ViewConfiguration.getDoubleTapTimeout();
            if (capsLock || again) {
                capsLock = !capsLock;
                lastShiftTap = -1;
                armed.remove(SHIFT);
                chord(KeyEvent.KEYCODE_CAPS_LOCK);
            } else {
                lastShiftTap = now;
                toggleArmed(SHIFT);
            }
            refreshModifiers();
            return;
        }
        Long last = lastModifierTap.remove(code);
        boolean again = last != null && now - last <= ViewConfiguration.getDoubleTapTimeout();
        if (locked.remove(code)) {
            armed.remove(code);
        } else if (again && code == WIN) {
            armed.remove(code);
            chord(WIN);
        } else if (again) {
            locked.add(code);
            armed.add(code);
        } else {
            lastModifierTap.put(code, now);
            toggleArmed(code);
        }
        refreshModifiers();
    }

    private void toggleArmed(int code) {
        if (!armed.remove(code))
            armed.add(code);
    }

    private void clearArmed() {
        armed.clear();
        armed.addAll(locked);
        refreshModifiers();
    }

    private static boolean isModifier(int code) {
        return code == SHIFT || code == WIN || code == KeyEvent.KEYCODE_CTRL_LEFT || code == KeyEvent.KEYCODE_ALT_LEFT;
    }

    private boolean shifted() {
        return armed.contains(SHIFT) || heldModifiers.containsValue(SHIFT);
    }

    /** A held modifier which was used with a key or a click does not arm itself when it is let go. */
    private void noteModifierUse() {
        for (Object owner : new ArrayList<>(heldModifiers.keySet()))
            if (heldModifiers.get(owner) == WIN && !heldKeys.containsKey(owner))
                pressKeys(owner, false, WIN);
        usedModifiers.addAll(heldModifiers.keySet());
        lastShiftTap = -1;
    }

    private void refreshModifiers() {
        for (KeyButton key : modifierKeys) {
            int code = (Integer) key.getTag();
            boolean on = armed.contains(code) || heldModifiers.containsValue(code) || (code == SHIFT && capsLock);
            key.setSelected(on);
            key.setMarked(code == SHIFT && capsLock);
            if (code != SHIFT)
                key.setText(locked.contains(code) ? key.getContentDescription() + " •" : key.getContentDescription());
            key.setBackground(Look.button(getContext(), on));
        }
        boolean shift = shifted();
        for (KeyButton key : characterKeys)
            key.setText(String.valueOf(legend((Integer) key.getTag(), shift, capsLock)));
    }

    static char legend(int code, boolean shift, boolean caps) {
        if (code >= KeyEvent.KEYCODE_A && code <= KeyEvent.KEYCODE_Z)
            return (char) ((caps ^ shift ? 'A' : 'a') + code - KeyEvent.KEYCODE_A);
        if (code == KeyEvent.KEYCODE_COMMA)
            return shift ? '"' : ',';
        if (code == KeyEvent.KEYCODE_MINUS)
            return shift ? '_' : '-';
        if (code == KeyEvent.KEYCODE_PERIOD)
            return shift ? '?' : '.';
        int digit = code - KeyEvent.KEYCODE_0;
        return shift ? ")!@#$%^&*(".charAt(digit) : (char) ('0' + digit);
    }

    /** With Shift, the comma key types a quotation mark and the period key a question mark, as their legends say. */
    private static int shiftedKey(int code) {
        return code == KeyEvent.KEYCODE_COMMA ? KeyEvent.KEYCODE_APOSTROPHE
                : code == KeyEvent.KEYCODE_PERIOD ? KeyEvent.KEYCODE_SLASH : code;
    }

    // ---- Presses ------------------------------------------------------------------------------------------------

    private void feedback() {
        if (settings.haptics)
            performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP, HapticFeedbackConstants.FLAG_IGNORE_VIEW_SETTING);
    }

    /** Taps keys together, without the armed modifiers. */
    private void chord(int... codes) {
        for (int code : codes)
            holdKey(code);
        for (int i = codes.length - 1; i >= 0; i--)
            letGoKey(codes[i]);
    }

    /** A click without a touch, from an accessibility service. */
    private void tapKeys(int... codes) {
        Object owner = new Object();
        pressKeys(owner, true, codes);
        release(owner);
    }

    private void click(int button) {
        Object owner = new Object();
        pressButton(owner, button);
        release(owner);
    }

    private void holdKey(int code) {
        int owners = keyOwners.getOrDefault(code, 0);
        keyOwners.put(code, owners + 1);
        if (owners == 0)
            sink.key(code, true);
    }

    private void letGoKey(int code) {
        int owners = keyOwners.getOrDefault(code, 0) - 1;
        if (owners > 0) {
            keyOwners.put(code, owners);
            return;
        }
        keyOwners.remove(code);
        if (owners == 0)
            sink.key(code, false);
    }

    private void pressKeys(Object owner, boolean withArmed, int... codes) {
        for (int code : codes)
            if (!isModifier(code)) {
                noteModifierUse();
                break;
            }
        boolean shift = withArmed && shifted();
        Set<Integer> chord = new LinkedHashSet<>();
        if (withArmed)
            chord.addAll(armed);
        for (int code : codes)
            chord.add(shift ? shiftedKey(code) : code);
        int[] held = new int[chord.size()];
        int i = 0;
        for (int code : chord) {
            held[i++] = code;
            holdKey(code);
        }
        heldKeys.put(owner, held);
        if (withArmed)
            clearArmed();
    }

    private boolean buttonHeld(int button) {
        return padHeld[button] || heldButtons.containsValue(button);
    }

    private void pressButton(Object owner, int button) {
        noteModifierUse();
        boolean before = buttonHeld(button);
        heldButtons.put(owner, button);
        buttonChanged(button, before);
    }

    private void padButton(int button, boolean down) {
        if (down) {
            noteModifierUse();
            feedback();
        }
        boolean before = buttonHeld(button);
        padHeld[button] = down;
        buttonChanged(button, before);
    }

    private void buttonChanged(int button, boolean before) {
        boolean after = buttonHeld(button);
        // A Shift armed on the keyboard goes down with the click and up after it, as a real Shift+click.
        if (after && !before && !shiftForClick && armed.contains(SHIFT)) {
            shiftForClick = true;
            holdKey(SHIFT);
            armed.remove(SHIFT);
            refreshModifiers();
        }
        if (before != after)
            sink.mouseButton(button, after);
        if (shiftForClick && !buttonHeld(1) && !buttonHeld(2) && !buttonHeld(3)) {
            shiftForClick = false;
            letGoKey(SHIFT);
        }
    }

    private void release(Object owner) {
        boolean modifier = heldModifiers.remove(owner) != null;
        usedModifiers.remove(owner);
        int[] keys = heldKeys.remove(owner);
        if (keys != null)
            for (int i = keys.length - 1; i >= 0; i--)
                letGoKey(keys[i]);
        Integer button = heldButtons.get(owner);
        if (button != null) {
            heldButtons.remove(owner);
            buttonChanged(button, true);
        }
        if (owner instanceof View)
            ((View) owner).setPressed(false);
        if (modifier)
            refreshModifiers();
    }

    /** Lets go of everything the panel holds down. */
    public void releaseInputs() {
        clearEdge();
        removeCallbacks(copy);
        lastShiftTap = lastClipboardTap = -1;
        for (Object owner : new ArrayList<>(heldKeys.keySet()))
            release(owner);
        for (Object owner : new ArrayList<>(heldButtons.keySet()))
            release(owner);
        for (Object owner : new ArrayList<>(heldModifiers.keySet()))
            release(owner);
        if (pad != null)
            pad.releaseInputs();
        if (strip != null)
            strip.cancel();
        if (scrollPad != null)
            scrollPad.cancel();
        armed.clear();
        locked.clear();
        lastModifierTap.clear();
        refreshModifiers();
    }

    private boolean outside(View view, MotionEvent event, int pointer) {
        int index = event.findPointerIndex(pointer);
        int slack = dp(8);
        return index < 0 || event.getX(index) < -slack || event.getX(index) > view.getWidth() + slack
                || event.getY(index) < -slack || event.getY(index) > view.getHeight() + slack;
    }

    /** Down with the finger, up when it lifts or slides off. */
    @SuppressLint("ClickableViewAccessibility")
    private void bindHold(Button button, Runnable press) {
        int[] pointer = {-1};
        button.setOnTouchListener((view, event) -> {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    release(view);
                    pointer[0] = event.getPointerId(0);
                    feedback();
                    press.run();
                    view.setPressed(true);
                    break;
                case MotionEvent.ACTION_MOVE:
                    if (pointer[0] >= 0 && outside(view, event, pointer[0])) {
                        pointer[0] = -1;
                        release(view);
                    }
                    break;
                case MotionEvent.ACTION_POINTER_UP:
                    if (event.getPointerId(event.getActionIndex()) != pointer[0])
                        break;
                    // fall through
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    pointer[0] = -1;
                    release(view);
                    break;
            }
            return true;
        });
    }

    @SuppressLint("ClickableViewAccessibility")
    private void bindModifier(Button button, int code) {
        int[] pointer = {-1}, generation = {0};
        long[] started = {0};
        boolean[] wasArmed = {false};
        button.setOnTouchListener((view, event) -> {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    release(view);
                    pointer[0] = event.getPointerId(0);
                    started[0] = event.getEventTime();
                    wasArmed[0] = armed.remove(code);
                    if (code != SHIFT)
                        lastShiftTap = -1;
                    heldModifiers.put(view, code);
                    feedback();
                    int serial = ++generation[0];
                    if (code == WIN)
                        // Win on its own opens the start menu, so it only goes down for a hold or with another key.
                        postDelayed(() -> {
                            if (generation[0] == serial && heldModifiers.containsKey(view) && !heldKeys.containsKey(view))
                                pressKeys(view, false, WIN);
                        }, ViewConfiguration.getLongPressTimeout());
                    else
                        pressKeys(view, false, code);
                    view.setPressed(true);
                    refreshModifiers();
                    break;
                case MotionEvent.ACTION_MOVE:
                    // A finger resting on Shift keeps it down even when it drifts off the key.
                    if (pointer[0] >= 0 && code != SHIFT && outside(view, event, pointer[0])) {
                        pointer[0] = -1;
                        release(view);
                    }
                    break;
                case MotionEvent.ACTION_POINTER_UP:
                    if (event.getPointerId(event.getActionIndex()) != pointer[0])
                        break;
                    // fall through
                case MotionEvent.ACTION_UP:
                    boolean tap = pointer[0] >= 0 && heldModifiers.containsKey(view) && !usedModifiers.contains(view)
                            && !(code == WIN && heldKeys.containsKey(view))
                            && event.getEventTime() - started[0] <= ViewConfiguration.getLongPressTimeout();
                    pointer[0] = -1;
                    release(view);
                    if (tap) {
                        if (wasArmed[0])
                            armed.add(code);
                        modifierTapped(code);
                    } else {
                        if (wasArmed[0] && locked.contains(code))
                            armed.add(code);
                        if (code == SHIFT)
                            lastShiftTap = -1;
                        refreshModifiers();
                    }
                    break;
                case MotionEvent.ACTION_CANCEL:
                    pointer[0] = -1;
                    release(view);
                    lastShiftTap = -1;
                    break;
            }
            return true;
        });
    }

    // ---- Clipboard ----------------------------------------------------------------------------------------------

    private void clipboardTapped() {
        long now = SystemClock.uptimeMillis();
        if (lastClipboardTap < 0 || now - lastClipboardTap > ViewConfiguration.getDoubleTapTimeout()) {
            lastClipboardTap = now;
            postDelayed(copy, ViewConfiguration.getDoubleTapTimeout());
            return;
        }
        removeCallbacks(copy);
        lastClipboardTap = -1;
        List<String> items = CopiedTexts.items(getContext());
        if (items.isEmpty())
            chord(KeyEvent.KEYCODE_CTRL_LEFT, KeyEvent.KEYCODE_V);
        else
            sink.paste(items.get(0));
    }

    private void showCopiedTexts() {
        clear();
        LinearLayout header = row();
        header.setPadding(dp(12), dp(6), dp(12), dp(6));
        header.addView(caption("Copied texts", 15), new LayoutParams(0, WRAP, 1));
        addAction(header, "Clear all", () -> {
            CopiedTexts.clear(getContext());
            showCopiedTexts();
        });
        addAction(header, "Back", this::build);
        addView(header, new LayoutParams(FILL, dp(52)));

        LinearLayout list = column();
        list.setPadding(dp(12), 0, dp(12), dp(12));
        List<String> items = CopiedTexts.items(getContext());
        if (items.isEmpty())
            list.addView(caption("Nothing copied yet.", 15));
        for (String item : items) {
            LinearLayout line = row();
            line.setPadding(0, dp(3), 0, dp(3));
            TextView text = caption(CopiedTexts.preview(item), 14);
            text.setMaxLines(2);
            text.setEllipsize(TextUtils.TruncateAt.END);
            line.addView(text, new LayoutParams(0, WRAP, 1));
            addAction(line, "Paste", () -> {
                sink.paste(item);
                build();
            });
            addAction(line, "Remove", () -> {
                CopiedTexts.remove(item);
                showCopiedTexts();
            });
            list.addView(line);
        }
        ScrollView scroll = new ScrollView(getContext());
        scroll.addView(list);
        addView(scroll, tall(1));
    }

    private void addAction(LinearLayout row, String label, Runnable action) {
        KeyButton b = button(KeyButton.Art.NONE, label, label, action);
        b.setTextSize(13);
        LayoutParams size = new LayoutParams(dp(76), dp(40));
        size.leftMargin = dp(6);
        row.addView(b, size);
    }

    private TextView caption(String text, int size) {
        TextView view = new TextView(getContext());
        view.setText(text);
        view.setTextSize(size);
        view.setTextColor(Look.TEXT);
        return view;
    }

    // ---- Panel-wide touches and lifecycle -----------------------------------------------------------------------

    private void setInputLocked(boolean lock) {
        inputLocked = lock;
        if (lock)
            releaseInputs();
        applyInputLock();
    }

    /** Dims everything but the keyboard button while locked, and puts a padlock on that button. */
    private void applyInputLock() {
        if (keyboardToggle == null)
            return;
        keyboardToggle.setMarked(inputLocked);
        LinearLayout footer = (LinearLayout) keyboardToggle.getParent();
        for (LinearLayout group : new LinearLayout[] {this, footer})
            for (int i = 0; i < group.getChildCount(); i++) {
                View child = group.getChildAt(i);
                child.setAlpha(inputLocked && child != footer && child != keyboardToggle ? .35f : 1);
            }
    }

    private boolean overKeyboardToggle(MotionEvent event) {
        if (keyboardToggle == null)
            return false;
        View footer = (View) keyboardToggle.getParent();
        float x = event.getX() - footer.getLeft() - keyboardToggle.getLeft();
        float y = event.getY() - footer.getTop() - keyboardToggle.getTop();
        return x >= 0 && y >= 0 && x <= keyboardToggle.getWidth() && y <= keyboardToggle.getHeight();
    }

    private void clearEdge() {
        if (edgeDown != null)
            edgeDown.recycle();
        edgeDown = null;
        edgeConsumed = false;
    }

    /** The touch at the edge was not a swipe after all, so the view under it gets the touch it missed. */
    private void replayEdgeDown() {
        MotionEvent down = edgeDown;
        edgeDown = null;
        super.dispatchTouchEvent(down);
        down.recycle();
    }

    @Override public boolean dispatchTouchEvent(MotionEvent event) {
        int action = event.getActionMasked();
        if (inputLocked) {
            if (action == MotionEvent.ACTION_DOWN)
                lockedTouchAllowed = overKeyboardToggle(event);
            return !lockedTouchAllowed || super.dispatchTouchEvent(event);
        }
        if (action == MotionEvent.ACTION_DOWN) {
            clearEdge();
            if (keyboardToggle != null && event.getX() >= getWidth() - dp(24)) {
                edgeDown = MotionEvent.obtain(event);
                return true;
            }
        }
        if (edgeConsumed) {
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL)
                clearEdge();
            return true;
        }
        if (edgeDown != null) {
            if (action == MotionEvent.ACTION_CANCEL) {
                clearEdge();
                return true;
            }
            if (action == MotionEvent.ACTION_MOVE) {
                float distance = edgeDown.getX() - event.getX(), dy = Math.abs(event.getY() - edgeDown.getY());
                if (distance >= dp(40) && distance >= dy * .65f) {
                    clearEdge();
                    feedback();
                    toggleKeyboard();
                    edgeConsumed = true;
                    return true;
                }
                if (distance > -dp(10) && (dy < dp(10) || dy <= Math.abs(distance) * 1.15f))
                    return true;
            }
            replayEdgeDown();
        }
        return super.dispatchTouchEvent(event);
    }

    @Override protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        super.onLayout(changed, left, top, right, bottom);
        // Without this, typing near the edge or swiping in from it would count as Android's Back gesture.
        if (changed && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q)
            setSystemGestureExclusionRects(Collections.singletonList(new Rect(0, 0, right - left, bottom - top)));
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        ClipboardManager clipboard = (ClipboardManager) getContext().getSystemService(Context.CLIPBOARD_SERVICE);
        if (clipboard != null)
            clipboard.addPrimaryClipChangedListener(clipListener);
    }

    @Override protected void onDetachedFromWindow() {
        ClipboardManager clipboard = (ClipboardManager) getContext().getSystemService(Context.CLIPBOARD_SERVICE);
        if (clipboard != null)
            clipboard.removePrimaryClipChangedListener(clipListener);
        releaseInputs();
        super.onDetachedFromWindow();
    }

    @Override public void onWindowFocusChanged(boolean hasWindowFocus) {
        super.onWindowFocusChanged(hasWindowFocus);
        if (!hasWindowFocus)
            releaseInputs();
    }

    @Override protected void onVisibilityChanged(View changedView, int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        // Runs from the superclass constructor too, before the panel has any state.
        if (visibility != VISIBLE && heldKeys != null)
            releaseInputs();
    }
}
