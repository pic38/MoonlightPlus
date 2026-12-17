package com.limelight.ui;

import android.view.KeyEvent;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * MoonlightPlus: a custom shortcut for the key bar, parsed from a line such as
 * "Ctrl+C", "Copier = Ctrl+C" or "Alt+F4". Keys are pressed in order and released in reverse.
 */
public class Shortcut {
    public final String label;
    public final int[] keyCodes;

    private Shortcut(String label, int[] keyCodes) {
        this.label = label;
        this.keyCodes = keyCodes;
    }

    private static final Map<String, Integer> NAMES = new HashMap<>();

    private static void name(int keyCode, String... names) {
        for (String n : names) {
            NAMES.put(n, keyCode);
        }
    }

    static {
        name(KeyEvent.KEYCODE_CTRL_LEFT, "ctrl", "control", "ctl");
        name(KeyEvent.KEYCODE_ALT_LEFT, "alt");
        name(KeyEvent.KEYCODE_ALT_RIGHT, "altgr");
        name(KeyEvent.KEYCODE_SHIFT_LEFT, "shift", "maj");
        name(KeyEvent.KEYCODE_META_LEFT, "super", "meta", "win", "windows", "cmd");
        name(KeyEvent.KEYCODE_TAB, "tab");
        name(KeyEvent.KEYCODE_ESCAPE, "esc", "echap", "escape");
        name(KeyEvent.KEYCODE_ENTER, "enter", "entree", "return");
        name(KeyEvent.KEYCODE_SPACE, "space", "espace");
        name(KeyEvent.KEYCODE_DEL, "backspace", "retour", "ret");
        name(KeyEvent.KEYCODE_FORWARD_DEL, "del", "delete", "suppr", "supprimer");
        name(KeyEvent.KEYCODE_INSERT, "insert", "ins", "inser");
        name(KeyEvent.KEYCODE_MOVE_HOME, "home", "debut");
        name(KeyEvent.KEYCODE_MOVE_END, "end", "fin");
        name(KeyEvent.KEYCODE_PAGE_UP, "pgup", "pageup", "pgprec");
        name(KeyEvent.KEYCODE_PAGE_DOWN, "pgdn", "pagedown", "pgsuiv");
        name(KeyEvent.KEYCODE_DPAD_LEFT, "left", "gauche");
        name(KeyEvent.KEYCODE_DPAD_RIGHT, "right", "droite");
        name(KeyEvent.KEYCODE_DPAD_UP, "up", "haut");
        name(KeyEvent.KEYCODE_DPAD_DOWN, "down", "bas");
        name(KeyEvent.KEYCODE_SYSRQ, "print", "printscreen", "impr", "imprecran");
        name(KeyEvent.KEYCODE_MINUS, "-", "minus", "moins");
        name(KeyEvent.KEYCODE_EQUALS, "=", "equals", "egal");
        name(KeyEvent.KEYCODE_PLUS, "+", "plus");
        name(KeyEvent.KEYCODE_COMMA, ",", "virgule");
        name(KeyEvent.KEYCODE_PERIOD, ".", "point");
        name(KeyEvent.KEYCODE_SLASH, "/", "slash");
        for (int i = 1; i <= 12; i++) {
            name(KeyEvent.KEYCODE_F1 + i - 1, "f" + i);
        }
        for (char c = 'a'; c <= 'z'; c++) {
            name(KeyEvent.KEYCODE_A + (c - 'a'), String.valueOf(c));
        }
        for (char c = '0'; c <= '9'; c++) {
            name(KeyEvent.KEYCODE_0 + (c - '0'), String.valueOf(c));
        }
    }

    private static String normalize(String s) {
        String n = Normalizer.normalize(s.trim().toLowerCase(Locale.ROOT), Normalizer.Form.NFD);
        return n.replaceAll("\\p{M}", "").replace(" ", "");
    }

    /** Returns null if the line is empty or contains an unknown key. */
    public static Shortcut parse(String line) {
        line = line.trim();
        if (line.isEmpty() || line.startsWith("#")) {
            return null;
        }

        String label = null;
        String combo = line;
        // "Label = combo". "=" can also be a key ("Ctrl+="), so the separator is the first "="
        // that isn't right after a "+" and has text after it.
        int eq = -1;
        for (int i = 1; i < line.length() - 1; i++) {
            if (line.charAt(i) == '=' && line.charAt(i - 1) != '+') {
                eq = i;
                break;
            }
        }
        if (eq > 0) {
            label = line.substring(0, eq).trim();
            combo = line.substring(eq + 1).trim();
        }

        // Split on "+", but allow "+" itself as the last key ("Ctrl++")
        List<String> parts = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        for (int i = 0; i < combo.length(); i++) {
            char c = combo.charAt(i);
            if (c == '+' && cur.length() > 0) {
                parts.add(cur.toString());
                cur.setLength(0);
            }
            else {
                cur.append(c);
            }
        }
        if (cur.length() > 0) {
            parts.add(cur.toString());
        }
        if (parts.isEmpty()) {
            return null;
        }

        int[] codes = new int[parts.size()];
        for (int i = 0; i < parts.size(); i++) {
            Integer code = NAMES.get(normalize(parts.get(i)));
            if (code == null) {
                return null;
            }
            codes[i] = code;
        }

        if (label == null || label.isEmpty()) {
            label = combo;
        }
        return new Shortcut(label, codes);
    }

    public static List<Shortcut> parseList(String text) {
        List<Shortcut> list = new ArrayList<>();
        if (text == null) {
            return list;
        }
        for (String line : text.split("[\\n;]")) {
            Shortcut s = parse(line);
            if (s != null) {
                list.add(s);
            }
        }
        return list;
    }
}
