package com.limelight.ui;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * MoonlightPlus: always-visible bar of keys missing from phone keyboards.
 *
 * Modifiers (Ctrl, Alt, Shift, Super) are sticky:
 *  1 tap  = held for the next key (any source: this bar, soft keyboard, physical keyboard),
 *  2 taps = locked until tapped again,
 *  3 taps = released.
 * Arrows, Delete and Backspace are held while pressed, so the host auto-repeats them.
 */
public class KeyBar extends LinearLayout {
    public interface Callbacks {
        /** Send an Android keycode to the host (down or up). */
        void sendKey(int androidKeyCode, boolean down);
        void toggleSoftKeyboard();
        /** MoonlightPlus: open the in-stream quick settings. */
        void openQuickSettings();
        /** MoonlightPlus: zoom key, tap and long press. */
        void cycleZoom();
        void showWholeScreen();
    }

    private static final int STATE_OFF = 0, STATE_ONCE = 1, STATE_LOCKED = 2;

    private static final int COLOR_BAR = 0xE0202020;
    private static final int COLOR_KEY = 0xFF3A3A3A;
    private static final int COLOR_PRESSED = 0xFF5A5A5A;
    private static final int COLOR_ONCE = 0xFF2F6FD0;
    private static final int COLOR_LOCKED = 0xFFD07A2F;

    private static final float BASE_ROW_HEIGHT_DP = 42;

    private final Callbacks callbacks;
    private final int rows;
    private final float scale;
    // Each row scrolls on its own and shows either keys or custom shortcuts (toggled with ★)
    private final HorizontalScrollView[] scrolls;
    private final LinearLayout[] keysGroups, shortcutsGroups;
    private LinearLayout currentParent;
    private TextView starKey, zoomKey;
    private boolean showingShortcuts;

    private static class Modifier {
        final int keyCode;
        final TextView view;
        int state = STATE_OFF;

        Modifier(int keyCode, TextView view) {
            this.keyCode = keyCode;
            this.view = view;
        }
    }

    private final Modifier[] modifiers = new Modifier[4];

    // Keys are sized on a grid of 10 keys across the bar width (like a keyboard row)
    private static final int KEYS_PER_WIDTH = 10;
    private final List<TextView> unitKeys = new ArrayList<>();  // exactly one unit wide
    private final List<TextView> flexKeys = new ArrayList<>();  // at least one unit wide (shortcuts)
    private int unit;

    /**
     * @param rows  1 row, or 2 rows with an arrow pad on the right
     * @param scale size factor of the height and text (1 = default)
     */
    public KeyBar(Context context, Callbacks callbacks, List<Shortcut> shortcuts, int rows, float scale) {
        super(context);
        this.callbacks = callbacks;
        this.rows = rows >= 2 ? 2 : 1;
        this.scale = Math.max(0.5f, Math.min(scale, 2.5f));
        this.unit = getResources().getDisplayMetrics().widthPixels / KEYS_PER_WIDTH;

        setOrientation(HORIZONTAL);
        setBackgroundColor(COLOR_BAR);
        int pad = dp(2);
        setPadding(pad, pad, pad, pad);

        LinearLayout rowsContainer = new LinearLayout(context);
        rowsContainer.setOrientation(VERTICAL);
        addView(rowsContainer, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1));

        scrolls = new HorizontalScrollView[this.rows];
        keysGroups = new LinearLayout[this.rows];
        shortcutsGroups = new LinearLayout[this.rows];
        int fixedRow = this.rows - 1; // ⌨ ★ ⚙ on the last row
        for (int r = 0; r < this.rows; r++) {
            HorizontalScrollView hsv = new HorizontalScrollView(context);
            hsv.setHorizontalScrollBarEnabled(false);
            LinearLayout row = new LinearLayout(context);
            row.setOrientation(HORIZONTAL);
            hsv.addView(row, new HorizontalScrollView.LayoutParams(
                    HorizontalScrollView.LayoutParams.WRAP_CONTENT, HorizontalScrollView.LayoutParams.MATCH_PARENT));
            LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1);
            rowLp.setMargins(0, r > 0 ? pad : 0, 0, 0);
            rowsContainer.addView(hsv, rowLp);
            scrolls[r] = hsv;

            if (r == fixedRow) {
                currentParent = row;
                addAction("⌨", new Runnable() { // soft keyboard
                    @Override
                    public void run() {
                        KeyBar.this.callbacks.toggleSoftKeyboard();
                    }
                });
                starKey = addAction("★", new Runnable() { // custom shortcuts
                    @Override
                    public void run() {
                        toggleShortcuts();
                    }
                });
                zoomKey = addAction("x?", new Runnable() { // zoom level
                    @Override
                    public void run() {
                        KeyBar.this.callbacks.cycleZoom();
                    }
                });
                zoomKey.setOnLongClickListener(new OnLongClickListener() {
                    @Override
                    public boolean onLongClick(View v) {
                        KeyBar.this.callbacks.showWholeScreen();
                        return true;
                    }
                });
                addAction("⚙", new Runnable() { // quick settings
                    @Override
                    public void run() {
                        KeyBar.this.callbacks.openQuickSettings();
                    }
                });
            }

            keysGroups[r] = new LinearLayout(context);
            keysGroups[r].setOrientation(HORIZONTAL);
            row.addView(keysGroups[r], new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.MATCH_PARENT));
            shortcutsGroups[r] = new LinearLayout(context);
            shortcutsGroups[r].setOrientation(HORIZONTAL);
            shortcutsGroups[r].setVisibility(View.GONE);
            row.addView(shortcutsGroups[r], new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.MATCH_PARENT));
        }

        // Shortcuts: spread over the rows
        int perRow = Math.max(1, (shortcuts.size() + this.rows - 1) / this.rows);
        for (int i = 0; i < shortcuts.size(); i++) {
            currentParent = shortcutsGroups[Math.min(i / perRow, this.rows - 1)];
            addShortcut(shortcuts.get(i));
        }

        currentParent = keysGroups[0];
        addTapKey("Échap", KeyEvent.KEYCODE_ESCAPE);
        addTapKey("Tab", KeyEvent.KEYCODE_TAB);
        modifiers[0] = addModifier("Ctrl", KeyEvent.KEYCODE_CTRL_LEFT);
        modifiers[1] = addModifier("Alt", KeyEvent.KEYCODE_ALT_LEFT);
        modifiers[2] = addModifier("Maj", KeyEvent.KEYCODE_SHIFT_LEFT);
        modifiers[3] = addModifier("Super", KeyEvent.KEYCODE_META_LEFT);
        if (this.rows == 2) {
            addHoldKey("⌫", KeyEvent.KEYCODE_DEL);
            addHoldKey("Suppr", KeyEvent.KEYCODE_FORWARD_DEL);
            currentParent = keysGroups[1];
            addTapKey("Entrée", KeyEvent.KEYCODE_ENTER);
        }
        else {
            addHoldKey("←", KeyEvent.KEYCODE_DPAD_LEFT);
            addHoldKey("↑", KeyEvent.KEYCODE_DPAD_UP);
            addHoldKey("↓", KeyEvent.KEYCODE_DPAD_DOWN);
            addHoldKey("→", KeyEvent.KEYCODE_DPAD_RIGHT);
            addHoldKey("⌫", KeyEvent.KEYCODE_DEL);
            addHoldKey("Suppr", KeyEvent.KEYCODE_FORWARD_DEL);
            addTapKey("Entrée", KeyEvent.KEYCODE_ENTER);
        }
        addTapKey("Début", KeyEvent.KEYCODE_MOVE_HOME);
        addTapKey("Fin", KeyEvent.KEYCODE_MOVE_END);
        addHoldKey("Pg↑", KeyEvent.KEYCODE_PAGE_UP);
        addHoldKey("Pg↓", KeyEvent.KEYCODE_PAGE_DOWN);
        for (int i = 1; i <= 12; i++) {
            addTapKey("F" + i, KeyEvent.KEYCODE_F1 + i - 1);
        }

        if (this.rows == 2) {
            // Arrow pad on the right, over both rows:   [ ][↑][ ]
            //                                           [←][↓][→]
            LinearLayout pad3 = new LinearLayout(context);
            pad3.setOrientation(VERTICAL);
            LinearLayout.LayoutParams padLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.MATCH_PARENT);
            padLp.setMargins(dp(4), 0, 0, 0);
            addView(pad3, padLp);

            LinearLayout top = new LinearLayout(context), bottom = new LinearLayout(context);
            top.setOrientation(HORIZONTAL);
            bottom.setOrientation(HORIZONTAL);
            LinearLayout.LayoutParams bottomLp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, 0, 1);
            bottomLp.setMargins(0, pad, 0, 0);
            pad3.addView(top, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, 0, 1));
            pad3.addView(bottom, bottomLp);

            currentParent = top;
            makeKey("", true).setBackground(null);
            addHoldKey("↑", KeyEvent.KEYCODE_DPAD_UP);
            makeKey("", true).setBackground(null);
            currentParent = bottom;
            addHoldKey("←", KeyEvent.KEYCODE_DPAD_LEFT);
            addHoldKey("↓", KeyEvent.KEYCODE_DPAD_DOWN);
            addHoldKey("→", KeyEvent.KEYCODE_DPAD_RIGHT);
        }
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (w > 0 && w / KEYS_PER_WIDTH != unit) {
            unit = w / KEYS_PER_WIDTH;
            post(new Runnable() {
                @Override
                public void run() {
                    applyUnit();
                }
            });
        }
    }

    public void setZoomLabel(String label) {
        if (!label.contentEquals(zoomKey.getText())) {
            zoomKey.setText(label);
        }
    }

    private void applyUnit() {
        int keyW = Math.max(1, unit - 2 * dp(2));
        for (TextView tv : unitKeys) {
            tv.getLayoutParams().width = keyW;
            tv.requestLayout();
        }
        for (TextView tv : flexKeys) {
            tv.setMinWidth(keyW);
        }
    }

    private void toggleShortcuts() {
        showingShortcuts = !showingShortcuts;
        for (int r = 0; r < rows; r++) {
            shortcutsGroups[r].setVisibility(showingShortcuts ? View.VISIBLE : View.GONE);
            keysGroups[r].setVisibility(showingShortcuts ? View.GONE : View.VISIBLE);
            scrolls[r].scrollTo(0, 0);
        }
        setKeyColor(starKey, showingShortcuts ? COLOR_ONCE : COLOR_KEY);
    }

    private boolean isModifierActive(int keyCode) {
        for (Modifier m : modifiers) {
            if (m != null && m.keyCode == keyCode && m.state != STATE_OFF) {
                return true;
            }
        }
        return false;
    }

    /** A custom shortcut: keys pressed in order, released in reverse, on tap release. */
    @SuppressLint("ClickableViewAccessibility")
    private void addShortcut(final Shortcut shortcut) {
        final TextView tv = makeKey(shortcut.label, false);
        tv.setOnTouchListener(new OnTouchListener() {
            @Override
            public boolean onTouch(View v, MotionEvent event) {
                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        setKeyColor(tv, COLOR_PRESSED);
                        return true;
                    case MotionEvent.ACTION_UP:
                        setKeyColor(tv, COLOR_KEY);
                        // Modifiers already held by the bar stay held
                        boolean[] skip = new boolean[shortcut.keyCodes.length];
                        for (int i = 0; i < shortcut.keyCodes.length; i++) {
                            skip[i] = isModifierActive(shortcut.keyCodes[i]);
                            if (!skip[i]) {
                                callbacks.sendKey(shortcut.keyCodes[i], true);
                            }
                        }
                        for (int i = shortcut.keyCodes.length - 1; i >= 0; i--) {
                            if (!skip[i]) {
                                callbacks.sendKey(shortcut.keyCodes[i], false);
                            }
                        }
                        onNonModifierKeyUp();
                        return true;
                    case MotionEvent.ACTION_CANCEL:
                        setKeyColor(tv, COLOR_KEY);
                        return true;
                }
                return true;
            }
        });
    }

    private int dp(float v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics());
    }

    public FrameLayout.LayoutParams makeLayoutParams() {
        return new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT,
                dp(BASE_ROW_HEIGHT_DP * scale) * rows, Gravity.BOTTOM);
    }

    private TextView makeKey(String label) {
        return makeKey(label, true);
    }

    /** @param unitWidth true: exactly one grid unit wide; false: at least one unit (long labels). */
    private TextView makeKey(String label, boolean unitWidth) {
        TextView tv = new TextView(getContext());
        tv.setText(label);
        tv.setTextColor(Color.WHITE);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(dp(2), 0, dp(2), 0);
        tv.setMaxLines(unitWidth ? 1 : 2);
        int maxSp = Math.round(15 * scale);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, maxSp);
        if (unitWidth && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            // Shrink long labels to fit the key
            tv.setAutoSizeTextTypeUniformWithConfiguration(8, Math.max(9, maxSp), 1, TypedValue.COMPLEX_UNIT_SP);
        }
        setKeyColor(tv, COLOR_KEY);

        int keyW = Math.max(1, unit - 2 * dp(2));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                unitWidth ? keyW : LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.MATCH_PARENT);
        lp.setMargins(dp(2), 0, dp(2), 0);
        if (unitWidth) {
            unitKeys.add(tv);
        }
        else {
            tv.setMinWidth(keyW);
            tv.setPadding(dp(6), 0, dp(6), 0);
            tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, Math.round(12 * scale));
            flexKeys.add(tv);
        }
        currentParent.addView(tv, lp);
        return tv;
    }

    private void setKeyColor(TextView tv, int color) {
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(color);
        bg.setCornerRadius(dp(6));
        tv.setBackground(bg);
    }

    /** A key sent on release, so that scrolling the bar doesn't type it. */
    @SuppressLint("ClickableViewAccessibility")
    private void addTapKey(String label, final int keyCode) {
        final TextView tv = makeKey(label);
        tv.setOnTouchListener(new OnTouchListener() {
            @Override
            public boolean onTouch(View v, MotionEvent event) {
                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        setKeyColor(tv, COLOR_PRESSED);
                        return true;
                    case MotionEvent.ACTION_UP:
                        setKeyColor(tv, COLOR_KEY);
                        callbacks.sendKey(keyCode, true);
                        callbacks.sendKey(keyCode, false);
                        onNonModifierKeyUp();
                        return true;
                    case MotionEvent.ACTION_CANCEL:
                        setKeyColor(tv, COLOR_KEY);
                        return true;
                }
                return true;
            }
        });
    }

    /** A key held down while pressed (the host auto-repeats it). */
    @SuppressLint("ClickableViewAccessibility")
    private void addHoldKey(String label, final int keyCode) {
        final TextView tv = makeKey(label);
        tv.setOnTouchListener(new OnTouchListener() {
            private boolean down;

            @Override
            public boolean onTouch(View v, MotionEvent event) {
                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        setKeyColor(tv, COLOR_PRESSED);
                        // Don't let the scroll view steal a held key
                        if (v.getParent() != null) {
                            v.getParent().requestDisallowInterceptTouchEvent(true);
                        }
                        callbacks.sendKey(keyCode, true);
                        down = true;
                        return true;
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        setKeyColor(tv, COLOR_KEY);
                        if (down) {
                            callbacks.sendKey(keyCode, false);
                            down = false;
                            onNonModifierKeyUp();
                        }
                        return true;
                }
                return true;
            }
        });
    }

    private TextView addAction(String label, final Runnable action) {
        TextView tv = makeKey(label);
        tv.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                action.run();
            }
        });
        return tv;
    }

    private Modifier addModifier(String label, int keyCode) {
        TextView tv = makeKey(label);
        final Modifier m = new Modifier(keyCode, tv);
        tv.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                switch (m.state) {
                    case STATE_OFF:
                        callbacks.sendKey(m.keyCode, true);
                        setModifierState(m, STATE_ONCE);
                        break;
                    case STATE_ONCE:
                        setModifierState(m, STATE_LOCKED);
                        break;
                    default:
                        callbacks.sendKey(m.keyCode, false);
                        setModifierState(m, STATE_OFF);
                        break;
                }
            }
        });
        return m;
    }

    private void setModifierState(Modifier m, int state) {
        m.state = state;
        setKeyColor(m.view, state == STATE_ONCE ? COLOR_ONCE : state == STATE_LOCKED ? COLOR_LOCKED : COLOR_KEY);
    }

    /**
     * Call after any non-modifier key was released (from any source): one-shot modifiers
     * are released.
     */
    public void onNonModifierKeyUp() {
        for (Modifier m : modifiers) {
            if (m != null && m.state == STATE_ONCE) {
                callbacks.sendKey(m.keyCode, false);
                setModifierState(m, STATE_OFF);
            }
        }
    }

    /** Release everything (e.g. when the stream stops or loses focus). */
    public void releaseAll() {
        for (Modifier m : modifiers) {
            if (m != null && m.state != STATE_OFF) {
                callbacks.sendKey(m.keyCode, false);
                setModifierState(m, STATE_OFF);
            }
        }
    }

    public static boolean isModifierKey(int keyCode) {
        return KeyEvent.isModifierKey(keyCode);
    }
}
