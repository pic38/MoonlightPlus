package com.limelight.binding.input;

import java.util.HashMap;
import java.util.Map;

/**
 * MoonlightPlus: translation of typed characters for the keyboard layout used by the host PC.
 *
 * Moonlight sends key positions (Windows virtual keys of a US QWERTY keyboard). When the host
 * uses another layout, typing "a" on the phone would give "q" on an AZERTY host. With a host
 * layout selected, each character is sent as the key (and Shift/AltGr) that produces it on
 * that layout. "qwerty" means no translation (original Moonlight behaviour).
 */
public class HostKeyboardLayout {
    public static final String QWERTY = "qwerty";
    public static final String AZERTY = "azerty";
    public static final String QWERTZ = "qwertz";

    /** Key to press on the host: virtual key code of the US position, plus Shift/AltGr. */
    public static class KeyStroke {
        public final short vk;
        public final boolean shift;
        public final boolean altGr;

        KeyStroke(int vk, boolean shift, boolean altGr) {
            this.vk = (short) vk;
            this.shift = shift;
            this.altGr = altGr;
        }
    }

    // Virtual keys of US positions
    private static final int VK_OEM_1 = 0xBA;      // ;
    private static final int VK_OEM_PLUS = 0xBB;   // =
    private static final int VK_OEM_COMMA = 0xBC;  // ,
    private static final int VK_OEM_MINUS = 0xBD;  // -
    private static final int VK_OEM_PERIOD = 0xBE; // .
    private static final int VK_OEM_2 = 0xBF;      // /
    private static final int VK_OEM_3 = 0xC0;      // `
    private static final int VK_OEM_4 = 0xDB;      // [
    private static final int VK_OEM_5 = 0xDC;      // \ (next to Enter on ISO keyboards)
    private static final int VK_OEM_6 = 0xDD;      // ]
    private static final int VK_OEM_7 = 0xDE;      // '
    private static final int VK_OEM_102 = 0xE2;    // < > (ISO key next to left Shift)

    public static final short VK_LSHIFT = 0xA0;
    public static final short VK_RMENU = 0xA5;     // right Alt = AltGr

    private final Map<Character, KeyStroke> map = new HashMap<>();

    private HostKeyboardLayout() {
    }

    /** Returns null for QWERTY (no translation). */
    public static HostKeyboardLayout forName(String name) {
        if (AZERTY.equals(name)) {
            return azerty();
        }
        else if (QWERTZ.equals(name)) {
            return qwertz();
        }
        return null;
    }

    public KeyStroke map(char c) {
        return map.get(c);
    }

    private void put(char c, int vk) {
        map.put(c, new KeyStroke(vk, false, false));
    }

    private void shift(char c, int vk) {
        map.put(c, new KeyStroke(vk, true, false));
    }

    private void altGr(char c, int vk) {
        map.put(c, new KeyStroke(vk, false, true));
    }

    /** Letters at their US position, lower case plain and upper case with Shift. */
    private void letters(String lettersAtUsPositions) {
        // lettersAtUsPositions[i] is the letter produced by the US key 'a' + i
        for (int i = 0; i < 26; i++) {
            char c = lettersAtUsPositions.charAt(i);
            if (!Character.isLetter(c)) {
                continue; // that US position doesn't give a letter on this layout
            }
            put(c, 'A' + i);
            shift(Character.toUpperCase(c), 'A' + i);
        }
    }

    // French AZERTY (Linux "fr")
    private static HostKeyboardLayout azerty() {
        HostKeyboardLayout l = new HostKeyboardLayout();
        //              US: abcdefghijklmnopqrstuvwxyz
        l.letters(         "qbcdefghijkl-noparstuvzxyw");
        // The US 'm' position gives ',' on AZERTY; the letter m is on the US ';' position
        l.put('m', VK_OEM_1);
        l.shift('M', VK_OEM_1);

        // Digit row: plain symbols, digits with Shift, AltGr symbols
        String plain = "&é\"'(-è_çà";
        int[] row = {'1', '2', '3', '4', '5', '6', '7', '8', '9', '0'};
        for (int i = 0; i < 10; i++) {
            l.put(plain.charAt(i), row[i]);
            l.shift((char) row[i], row[i]);
        }
        l.put(')', VK_OEM_MINUS);
        l.shift('°', VK_OEM_MINUS);
        l.put('=', VK_OEM_PLUS);
        l.shift('+', VK_OEM_PLUS);
        l.altGr('~', '2');
        l.altGr('#', '3');
        l.altGr('{', '4');
        l.altGr('[', '5');
        l.altGr('|', '6');
        l.altGr('`', '7');
        l.altGr('\\', '8');
        l.altGr('^', '9');
        l.altGr('@', '0');
        l.altGr(']', VK_OEM_MINUS);
        l.altGr('}', VK_OEM_PLUS);
        l.altGr('€', 'E');

        l.put('$', VK_OEM_6);
        l.shift('£', VK_OEM_6);
        l.put('ù', VK_OEM_7);
        l.shift('%', VK_OEM_7);
        l.put('*', VK_OEM_5);
        l.shift('µ', VK_OEM_5);
        l.put('<', VK_OEM_102);
        l.shift('>', VK_OEM_102);
        l.put(',', 'M');
        l.shift('?', 'M');
        l.put(';', VK_OEM_COMMA);
        l.shift('.', VK_OEM_COMMA);
        l.put(':', VK_OEM_PERIOD);
        l.shift('/', VK_OEM_PERIOD);
        l.put('!', VK_OEM_2);
        l.shift('§', VK_OEM_2);
        l.put('²', VK_OEM_3);
        return l;
    }

    // German QWERTZ (Linux "de")
    private static HostKeyboardLayout qwertz() {
        HostKeyboardLayout l = new HostKeyboardLayout();
        //              US: abcdefghijklmnopqrstuvwxyz
        l.letters(         "abcdefghijklmnopqrstuvwxzy");

        int[] row = {'1', '2', '3', '4', '5', '6', '7', '8', '9', '0'};
        String shifted = "!\"§$%&/()=";
        for (int i = 0; i < 10; i++) {
            l.put((char) row[i], row[i]);
            l.shift(shifted.charAt(i), row[i]);
        }
        l.put('ß', VK_OEM_MINUS);
        l.shift('?', VK_OEM_MINUS);
        l.altGr('\\', VK_OEM_MINUS);
        l.altGr('²', '2');
        l.altGr('³', '3');
        l.altGr('{', '7');
        l.altGr('[', '8');
        l.altGr(']', '9');
        l.altGr('}', '0');
        l.altGr('@', 'Q');
        l.altGr('€', 'E');
        l.put('ü', VK_OEM_4);
        l.shift('Ü', VK_OEM_4);
        l.put('+', VK_OEM_6);
        l.shift('*', VK_OEM_6);
        l.altGr('~', VK_OEM_6);
        l.put('ö', VK_OEM_1);
        l.shift('Ö', VK_OEM_1);
        l.put('ä', VK_OEM_7);
        l.shift('Ä', VK_OEM_7);
        l.put('#', VK_OEM_5);
        l.shift('\'', VK_OEM_5);
        l.put('<', VK_OEM_102);
        l.shift('>', VK_OEM_102);
        l.altGr('|', VK_OEM_102);
        l.put(',', VK_OEM_COMMA);
        l.shift(';', VK_OEM_COMMA);
        l.put('.', VK_OEM_PERIOD);
        l.shift(':', VK_OEM_PERIOD);
        l.put('-', VK_OEM_2);
        l.shift('_', VK_OEM_2);
        l.shift('°', VK_OEM_3);
        return l;
    }
}
