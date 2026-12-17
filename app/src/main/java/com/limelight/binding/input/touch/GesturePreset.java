package com.limelight.binding.input.touch;

import android.content.SharedPreferences;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * MoonlightPlus: mapping "touch gesture -> action" used by {@link TrackpadGestures}.
 *
 * Built-in presets: "moonlight" (close to the original Moonlight trackpad), "resting"
 * (resting fingers choose the button) and "classic" (long press = right click).
 * Custom presets "custom1".."custom3" are stored in SharedPreferences as "gesture=action;...".
 */
public class GesturePreset {
    // Gestures
    public static final String TAP1 = "tap1";                       // 1 finger tap
    public static final String TAP_HOLD_DRAG1 = "tap_hold_drag1";   // double tap, 2nd held and dragged
    public static final String LONG_PRESS = "long_press";           // long press without moving
    public static final String LONG_PRESS_DRAG = "long_press_drag"; // long press then move
    public static final String REST1_TAP = "rest1_tap";             // 1 resting + 1 taps
    public static final String REST2_TAP = "rest2_tap";             // 2 resting + 1 taps
    public static final String REST1_DRAG = "rest1_drag";           // 1 resting + 1 moves
    public static final String REST2_DRAG = "rest2_drag";           // 2 resting + 1 moves
    public static final String REST1_TAP_HOLD_DRAG = "rest1_tap_hold_drag"; // 1 resting + double tap held and dragged
    public static final String TAP2 = "tap2";                       // 2 fingers tap together
    public static final String TAP3 = "tap3";                       // 3 fingers tap together
    public static final String TWO_MOVE = "two_move";               // 2 fingers move together
    public static final String PINCH = "pinch";                     // 2 fingers spread / pinch

    public static final String[] ALL = {
            TAP1, TAP_HOLD_DRAG1, LONG_PRESS, LONG_PRESS_DRAG, REST1_TAP, REST2_TAP,
            REST1_DRAG, REST2_DRAG, REST1_TAP_HOLD_DRAG, TAP2, TAP3, TWO_MOVE, PINCH
    };

    // Actions
    public static final String NONE = "none";
    public static final String LEFT = "left";
    public static final String RIGHT = "right";
    public static final String MIDDLE = "middle";
    public static final String BACK = "back";
    public static final String FORWARD = "forward";
    public static final String KEYBOARD = "keyboard";
    public static final String SCROLL = "scroll";
    public static final String ZOOM_VIEW = "zoom_view";
    public static final String WHEEL = "wheel";

    public static final String PRESET_MOONLIGHT = "moonlight";
    public static final String PRESET_RESTING = "resting";
    public static final String PRESET_CLASSIC = "classic";
    public static final String DEFAULT_PRESET = PRESET_RESTING;

    private final Map<String, String> actions = new LinkedHashMap<>();

    private GesturePreset() {
        for (String g : ALL) {
            actions.put(g, NONE);
        }
    }

    public String get(String gesture) {
        String a = actions.get(gesture);
        return a != null ? a : NONE;
    }

    public void set(String gesture, String action) {
        if (actions.containsKey(gesture)) {
            actions.put(gesture, action);
        }
    }

    private GesturePreset with(String gesture, String action) {
        set(gesture, action);
        return this;
    }

    public static boolean isBuiltIn(String name) {
        return PRESET_MOONLIGHT.equals(name) || PRESET_RESTING.equals(name) || PRESET_CLASSIC.equals(name);
    }

    public static GesturePreset builtIn(String name) {
        GesturePreset p = new GesturePreset()
                .with(TAP1, LEFT)
                .with(TAP2, RIGHT)
                .with(TAP3, KEYBOARD)
                .with(TWO_MOVE, SCROLL)
                .with(PINCH, ZOOM_VIEW);

        if (PRESET_MOONLIGHT.equals(name)) {
            return p.with(LONG_PRESS, LEFT)
                    .with(LONG_PRESS_DRAG, LEFT)
                    .with(REST1_TAP, RIGHT);
        }
        else if (PRESET_CLASSIC.equals(name)) {
            return p.with(TAP_HOLD_DRAG1, LEFT)
                    .with(LONG_PRESS, RIGHT)
                    .with(LONG_PRESS_DRAG, RIGHT)
                    .with(REST1_TAP, MIDDLE)
                    .with(REST1_TAP_HOLD_DRAG, MIDDLE);
        }
        else {
            // "resting": resting fingers choose the button
            return p.with(TAP_HOLD_DRAG1, LEFT)
                    .with(REST1_TAP, RIGHT)
                    .with(REST2_TAP, MIDDLE)
                    .with(REST1_DRAG, RIGHT)
                    .with(REST2_DRAG, MIDDLE);
        }
    }

    public static String customKey(String slot) {
        return "gesture_preset_" + slot;
    }

    /** Loads any preset: built-in by name, or a custom slot (defaults to the "classic" preset). */
    public static GesturePreset load(SharedPreferences prefs, String name) {
        if (isBuiltIn(name)) {
            return builtIn(name);
        }
        GesturePreset p = builtIn(PRESET_CLASSIC);
        String stored = prefs.getString(customKey(name), null);
        if (stored != null) {
            for (String pair : stored.split(";")) {
                int eq = pair.indexOf('=');
                if (eq > 0) {
                    p.set(pair.substring(0, eq), pair.substring(eq + 1));
                }
            }
        }
        return p;
    }

    public void save(SharedPreferences prefs, String slot) {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> e : actions.entrySet()) {
            if (sb.length() > 0) {
                sb.append(';');
            }
            sb.append(e.getKey()).append('=').append(e.getValue());
        }
        prefs.edit().putString(customKey(slot), sb.toString()).apply();
    }
}
