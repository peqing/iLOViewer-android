package com.iloviewer.app;

import android.view.KeyEvent;

/**
 * Android 按键 / 字符 → USB HID 键码映射。
 * HID 键码：0x04-0x1D 字母 A-Z，0x1E-0x27 数字 1-0，0xE0-0xE7 修饰键。
 */
public final class Hid {
    public static final int MOD_LCTRL = 0x01;
    public static final int MOD_LSHIFT = 0x02;
    public static final int MOD_LALT = 0x04;
    public static final int MOD_LGUI = 0x08;

    private Hid() {
    }

    /** Android KeyEvent.keyCode → HID 键码；无法映射返回 0 */
    public static int keyCodeToHid(int keyCode) {
        if (keyCode >= KeyEvent.KEYCODE_A && keyCode <= KeyEvent.KEYCODE_Z) {
            return 0x04 + (keyCode - KeyEvent.KEYCODE_A);
        }
        if (keyCode >= KeyEvent.KEYCODE_1 && keyCode <= KeyEvent.KEYCODE_9) {
            return 0x1E + (keyCode - KeyEvent.KEYCODE_1);
        }
        if (keyCode >= KeyEvent.KEYCODE_F1 && keyCode <= KeyEvent.KEYCODE_F12) {
            return 0x3A + (keyCode - KeyEvent.KEYCODE_F1);
        }
        switch (keyCode) {
            case KeyEvent.KEYCODE_0: return 0x27;
            case KeyEvent.KEYCODE_ENTER: return 0x28;
            case KeyEvent.KEYCODE_ESCAPE: return 0x29;
            case KeyEvent.KEYCODE_DEL: return 0x2A;
            case KeyEvent.KEYCODE_TAB: return 0x2B;
            case KeyEvent.KEYCODE_SPACE: return 0x2C;
            case KeyEvent.KEYCODE_MINUS: return 0x2D;
            case KeyEvent.KEYCODE_EQUALS: return 0x2E;
            case KeyEvent.KEYCODE_LEFT_BRACKET: return 0x2F;
            case KeyEvent.KEYCODE_RIGHT_BRACKET: return 0x30;
            case KeyEvent.KEYCODE_BACKSLASH: return 0x31;
            case KeyEvent.KEYCODE_SEMICOLON: return 0x33;
            case KeyEvent.KEYCODE_APOSTROPHE: return 0x34;
            case KeyEvent.KEYCODE_GRAVE: return 0x35;
            case KeyEvent.KEYCODE_COMMA: return 0x36;
            case KeyEvent.KEYCODE_PERIOD: return 0x37;
            case KeyEvent.KEYCODE_SLASH: return 0x38;
            case KeyEvent.KEYCODE_CAPS_LOCK: return 0x39;
            case KeyEvent.KEYCODE_SYSRQ: return 0x46;
            case KeyEvent.KEYCODE_SCROLL_LOCK: return 0x47;
            case KeyEvent.KEYCODE_BREAK: return 0x48;
            case KeyEvent.KEYCODE_INSERT: return 0x49;
            case KeyEvent.KEYCODE_MOVE_HOME: return 0x4A;
            case KeyEvent.KEYCODE_PAGE_UP: return 0x4B;
            case KeyEvent.KEYCODE_FORWARD_DEL: return 0x4C;
            case KeyEvent.KEYCODE_MOVE_END: return 0x4D;
            case KeyEvent.KEYCODE_PAGE_DOWN: return 0x4E;
            case KeyEvent.KEYCODE_DPAD_RIGHT: return 0x4F;
            case KeyEvent.KEYCODE_DPAD_LEFT: return 0x50;
            case KeyEvent.KEYCODE_DPAD_DOWN: return 0x51;
            case KeyEvent.KEYCODE_DPAD_UP: return 0x52;
            case KeyEvent.KEYCODE_NUM_LOCK: return 0x53;
            case KeyEvent.KEYCODE_CTRL_LEFT: return 0xE0;
            case KeyEvent.KEYCODE_SHIFT_LEFT: return 0xE1;
            case KeyEvent.KEYCODE_ALT_LEFT: return 0xE2;
            case KeyEvent.KEYCODE_META_LEFT: return 0xE3;
            case KeyEvent.KEYCODE_CTRL_RIGHT: return 0xE4;
            case KeyEvent.KEYCODE_SHIFT_RIGHT: return 0xE5;
            case KeyEvent.KEYCODE_ALT_RIGHT: return 0xE6;
            case KeyEvent.KEYCODE_META_RIGHT: return 0xE7;
            default: return 0;
        }
    }

    /** 若 HID 键码为修饰键，返回对应修饰位；否则返回 0 */
    public static int modifierBit(int hid) {
        if (hid >= 0xE0 && hid <= 0xE7) return 1 << (hid - 0xE0);
        return 0;
    }

    /**
     * ASCII 字符 → {修饰位(0 或 MOD_LSHIFT), HID 键码}；不支持的字符返回 null。
     */
    public static int[] charToHid(char c) {
        if (c >= 'a' && c <= 'z') return new int[]{0, 0x04 + (c - 'a')};
        if (c >= 'A' && c <= 'Z') return new int[]{MOD_LSHIFT, 0x04 + (c - 'A')};
        if (c >= '1' && c <= '9') return new int[]{0, 0x1E + (c - '1')};
        if (c == '0') return new int[]{0, 0x27};
        if (c == ' ') return new int[]{0, 0x2C};
        if (c == '\n' || c == '\r') return new int[]{0, 0x28};
        if (c == '\t') return new int[]{0, 0x2B};
        if (c == '\b') return new int[]{0, 0x2A};
        switch (c) {
            case '!': return new int[]{MOD_LSHIFT, 0x1E};
            case '@': return new int[]{MOD_LSHIFT, 0x1F};
            case '#': return new int[]{MOD_LSHIFT, 0x20};
            case '$': return new int[]{MOD_LSHIFT, 0x21};
            case '%': return new int[]{MOD_LSHIFT, 0x22};
            case '^': return new int[]{MOD_LSHIFT, 0x23};
            case '&': return new int[]{MOD_LSHIFT, 0x24};
            case '*': return new int[]{MOD_LSHIFT, 0x25};
            case '(': return new int[]{MOD_LSHIFT, 0x26};
            case ')': return new int[]{MOD_LSHIFT, 0x27};
            case '_': return new int[]{MOD_LSHIFT, 0x2D};
            case '+': return new int[]{MOD_LSHIFT, 0x2E};
            case '{': return new int[]{MOD_LSHIFT, 0x2F};
            case '}': return new int[]{MOD_LSHIFT, 0x30};
            case '|': return new int[]{MOD_LSHIFT, 0x31};
            case ':': return new int[]{MOD_LSHIFT, 0x33};
            case '"': return new int[]{MOD_LSHIFT, 0x34};
            case '~': return new int[]{MOD_LSHIFT, 0x35};
            case '<': return new int[]{MOD_LSHIFT, 0x36};
            case '>': return new int[]{MOD_LSHIFT, 0x37};
            case '?': return new int[]{MOD_LSHIFT, 0x38};
            case '-': return new int[]{0, 0x2D};
            case '=': return new int[]{0, 0x2E};
            case '[': return new int[]{0, 0x2F};
            case ']': return new int[]{0, 0x30};
            case '\\': return new int[]{0, 0x31};
            case ';': return new int[]{0, 0x33};
            case '\'': return new int[]{0, 0x34};
            case '`': return new int[]{0, 0x35};
            case ',': return new int[]{0, 0x36};
            case '.': return new int[]{0, 0x37};
            case '/': return new int[]{0, 0x38};
            default: return null;
        }
    }
}
