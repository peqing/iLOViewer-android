package com.iloviewer.core;

import java.io.ByteArrayOutputStream;

/** 远程控制台协议命令编码（移植自 ilo-protocol lib/rc/command.ts）。 */
public final class Command {
    public static final int RC_CONNECT = 0x2001;
    public static final int CMD_CONNECT = 0x2002;
    public static final int SEIZE_CONNECTION = 0x0055;
    public static final int SHARE_CONNECTION = 0x0056;

    public static final int POWER_STATUS = 0x0000;
    public static final int KEYBOARD = 0x0001;
    public static final int MOUSE = 0x0002;
    public static final int REQUEST_RESYNC = 0x0005;
    public static final int ACK = 0x000c;

    public static final int POWER_MOMENTARY_PRESS = 0;
    public static final int POWER_PRESS_AND_HOLD = 1;
    public static final int POWER_CYCLE = 2;
    public static final int POWER_SYSTEM_RESET = 3;

    private Command() {
    }

    /** 16 位小端命令字 + 可选参数 */
    public static byte[] format(int command, byte[] args) {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        bos.write(command & 0xFF);
        bos.write((command >>> 8) & 0xFF);
        if (args != null) bos.write(args, 0, args.length);
        return bos.toByteArray();
    }

    public static byte[] power(int n) {
        return format(POWER_STATUS, new byte[]{(byte) (n & 0xFF), (byte) ((n >>> 8) & 0xFF)});
    }

    /**
     * 构造 8 字节 USB HID 键盘报告：byte0 修饰键位图，byte1 保留，byte2-7 最多 6 个键码。
     * hidCodes 中 0xE0-0xE7 为修饰键（LCtrl/LShift/LAlt/LGui/RCtrl/RShift/RAlt/RGui）。
     */
    public static byte[] keyboard(int[] hidCodes) {
        byte[] report = new byte[8];
        int pos = 2;
        for (int keycode : hidCodes) {
            if ((keycode & 0xFF) != keycode) throw new IllegalArgumentException("非法键码 " + keycode);
            if ((keycode & 0xF8) == 0xE0) {
                report[0] |= (byte) (1 << (keycode & 0x07));
            } else if (pos < 8) {
                report[pos++] = (byte) keycode;
            }
        }
        return format(KEYBOARD, report);
    }

    /**
     * 构造 8 字节绝对鼠标报告。x、y 为屏幕归一化坐标 [0,1]，buttons 位图：bit0 左键，bit1 右键，bit2 中键。
     */
    public static byte[] mouse(float x, float y, int buttons) {
        return mouseEx(x, y, 0, 0, buttons);
    }

    /**
     * 带相对位移的鼠标报告（与 HP 官方客户端一致）：
     * 字节布局 命令(2) + 绝对x(2) + 绝对y(2) + 相对dx(1) + 相对dy(1) + 按键(1) + 保留(1)。
     * dx、dy 为远程像素位移，范围 -127..127。
     */
    public static byte[] mouseEx(float x, float y, int dx, int dy, int buttons) {
        byte[] report = new byte[8];
        int cx = Math.round(3000f * Math.min(1f, Math.max(0f, x)));
        int cy = Math.round(3000f * Math.min(1f, Math.max(0f, y)));
        report[0] = (byte) (cx & 0xFF);
        report[1] = (byte) ((cx >>> 8) & 0xFF);
        report[2] = (byte) (cy & 0xFF);
        report[3] = (byte) ((cy >>> 8) & 0xFF);
        report[4] = (byte) Math.max(-127, Math.min(127, dx));
        report[5] = (byte) Math.max(-127, Math.min(127, dy));
        report[6] = (byte) (buttons & 0xFF);
        report[7] = 0;
        return format(MOUSE, report);
    }

    public static final byte[] CMD_ACK = format(ACK, null);
    public static final byte[] CMD_RESYNC = format(REQUEST_RESYNC, null);
}
