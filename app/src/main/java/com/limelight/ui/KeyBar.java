package com.limelight.ui;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;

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
public class KeyBar extends HorizontalScrollView {
    public interface Callbacks {
        /** Send an Android keycode to the host (down or up). */
        void sendKey(int androidKeyCode, boolean down);
        void toggleSoftKeyboard();
    }

    private static final int STATE_OFF = 0, STATE_ONCE = 1, STATE_LOCKED = 2;

    private static final int COLOR_BAR = 0xE0202020;
    private static final int COLOR_KEY = 0xFF3A3A3A;
    private static final int COLOR_PRESSED = 0xFF5A5A5A;
    private static final int COLOR_ONCE = 0xFF2F6FD0;
    private static final int COLOR_LOCKED = 0xFFD07A2F;

    private final Callbacks callbacks;
    private final LinearLayout row;
    // MoonlightPlus: the bar shows either the keys or the custom shortcuts (toggled with ★)
    private final LinearLayout keysGroup, shortcutsGroup;
    private LinearLayout currentParent;
    private TextView starKey;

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

    public KeyBar(Context context, Callbacks callbacks, List<Shortcut> shortcuts) {
        super(context);
        this.callbacks = callbacks;

        setHorizontalScrollBarEnabled(false);
        setBackgroundColor(COLOR_BAR);
        setFillViewport(true);

        row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        int pad = dp(2);
        row.setPadding(pad, pad, pad, pad);
        addView(row, new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT));

        currentParent = row;
        addAction("⌨", new Runnable() { // keyboard symbol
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

        keysGroup = new LinearLayout(context);
        keysGroup.setOrientation(LinearLayout.HORIZONTAL);
        row.addView(keysGroup, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.MATCH_PARENT));
        shortcutsGroup = new LinearLayout(context);
        shortcutsGroup.setOrientation(LinearLayout.HORIZONTAL);
        shortcutsGroup.setVisibility(View.GONE);
        row.addView(shortcutsGroup, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.MATCH_PARENT));

        currentParent = shortcutsGroup;
        for (Shortcut sc : shortcuts) {
            addShortcut(sc);
        }

        currentParent = keysGroup;
        addTapKey("Échap", KeyEvent.KEYCODE_ESCAPE);
        addTapKey("Tab", KeyEvent.KEYCODE_TAB);
        modifiers[0] = addModifier("Ctrl", KeyEvent.KEYCODE_CTRL_LEFT);
        modifiers[1] = addModifier("Alt", KeyEvent.KEYCODE_ALT_LEFT);
        modifiers[2] = addModifier("Maj", KeyEvent.KEYCODE_SHIFT_LEFT);
        modifiers[3] = addModifier("Super", KeyEvent.KEYCODE_META_LEFT);
        addHoldKey("←", KeyEvent.KEYCODE_DPAD_LEFT);
        addHoldKey("↑", KeyEvent.KEYCODE_DPAD_UP);
        addHoldKey("↓", KeyEvent.KEYCODE_DPAD_DOWN);
        addHoldKey("→", KeyEvent.KEYCODE_DPAD_RIGHT);
        addHoldKey("⌫", KeyEvent.KEYCODE_DEL);         // backspace
        addHoldKey("Suppr", KeyEvent.KEYCODE_FORWARD_DEL);
        addTapKey("Entrée", KeyEvent.KEYCODE_ENTER);
        addTapKey("Début", KeyEvent.KEYCODE_MOVE_HOME);
        addTapKey("Fin", KeyEvent.KEYCODE_MOVE_END);
        addHoldKey("PgPréc", KeyEvent.KEYCODE_PAGE_UP);
        addHoldKey("PgSuiv", KeyEvent.KEYCODE_PAGE_DOWN);
        for (int i = 1; i <= 12; i++) {
            addTapKey("F" + i, KeyEvent.KEYCODE_F1 + i - 1);
        }
    }

    private void toggleShortcuts() {
        boolean showShortcuts = shortcutsGroup.getVisibility() != View.VISIBLE;
        shortcutsGroup.setVisibility(showShortcuts ? View.VISIBLE : View.GONE);
        keysGroup.setVisibility(showShortcuts ? View.GONE : View.VISIBLE);
        setKeyColor(starKey, showShortcuts ? COLOR_ONCE : COLOR_KEY);
        scrollTo(0, 0);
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
        final TextView tv = makeKey(shortcut.label);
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

    public static int preferredHeightPx(Context context) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 42, context.getResources().getDisplayMetrics());
    }

    public FrameLayout.LayoutParams makeLayoutParams() {
        return new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT,
                preferredHeightPx(getContext()), Gravity.BOTTOM);
    }

    private TextView makeKey(String label) {
        TextView tv = new TextView(getContext());
        tv.setText(label);
        tv.setTextColor(Color.WHITE);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setGravity(Gravity.CENTER);
        tv.setMinWidth(dp(40));
        tv.setPadding(dp(8), 0, dp(8), 0);
        setKeyColor(tv, COLOR_KEY);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.MATCH_PARENT);
        lp.setMargins(dp(2), 0, dp(2), 0);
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
                        requestDisallowInterceptTouchEvent(true);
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
