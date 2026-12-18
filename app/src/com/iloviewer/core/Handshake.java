package com.iloviewer.core;

import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

/** 远程控制台端口上的握手协商（移植自 ilo-protocol lib/rc/handshake.ts）。 */
public final class Handshake {
    public static final int HELLO = 80;        // 'P'
    public static final int ACCESS_DENIED = 81; // 'Q'
    public static final int OK = 82;           // 'R'
    public static final int BUSY_1 = 83;       // 'S'
    public static final int NO_LICENSE = 87;   // 'W'
    public static final int NO_FREE_SESSIONS = 88; // 'X'
    public static final int BUSY_2 = 89;       // 'Y'

    public static final int BUSY_DISCONNECT = 0;
    public static final int BUSY_SHARE = 1;
    public static final int BUSY_SEIZE = 2;

    public interface BusyHandler {
        /** 返回 BUSY_SHARE / BUSY_SEIZE / BUSY_DISCONNECT */
        int onBusy() throws IOException;
    }

    private Handshake() {
    }

    /**
     * @param cmd        true 表示协商命令通道，false 表示协商远程控制台通道
     * @param sessionKey 登录得到的 16 字节 session_key
     */
    public static void negotiate(boolean cmd, InputStream in, OutputStream out,
                                 byte[] sessionKey, RcInfo info, BusyHandler busyHandler) throws IOException {
        int hello = readByte(in);
        if (hello != HELLO) throw new IOException("服务器未发送 hello（收到 " + hello + "）");

        int command = cmd ? Command.CMD_CONNECT : Command.RC_CONNECT;

        // session_key 的十六进制文本（32 个 ASCII 字符）
        byte[] keyHex = hexLower(sessionKey).getBytes(StandardCharsets.US_ASCII);
        if (info.has(RcInfo.FEATURE_ENCRYPT_KEY)) {
            for (int i = 0; i < keyHex.length; i++) {
                keyHex[i] = (byte) (keyHex[i] ^ (info.encKey.charAt(i % info.encKey.length()) & 0xFF));
            }
            command |= info.has(RcInfo.FEATURE_ENCRYPT_VMKEY) ? 0x4000 : 0x8000;
        }

        out.write(Command.format(command, keyHex));
        out.flush();

        int response = readByte(in);
        if (response == OK) {
            return;
        }
        if (cmd) {
            throw new IOException("命令通道握手失败，响应码 " + response);
        }
        if (response == BUSY_1 || response == BUSY_2) {
            int decision = busyHandler == null ? BUSY_DISCONNECT : busyHandler.onBusy();
            if (decision == BUSY_SEIZE) {
                out.write(Command.format(Command.SEIZE_CONNECTION, null));
                out.flush();
                int seizeResponse = readByte(in);
                if (seizeResponse == OK) return;
                if (seizeResponse == ACCESS_DENIED) throw new IOException("无法抢占远程控制台会话");
                throw new IOException("抢占会话时收到意外响应 " + seizeResponse);
            } else if (decision == BUSY_SHARE) {
                out.write(Command.format(Command.SHARE_CONNECTION, null));
                out.flush();
                return;
            } else {
                throw new IOException("远程控制台已被占用，已取消连接");
            }
        } else if (response == ACCESS_DENIED) {
            throw new IOException("访问被拒绝（ACCESS_DENIED）");
        } else if (response == NO_FREE_SESSIONS) {
            throw new IOException("没有空闲的远程控制台会话");
        } else if (response == NO_LICENSE) {
            throw new IOException("iLO 未授权远程控制台（缺少 license）");
        }
        throw new IOException("握手时收到意外响应 " + response);
    }

    private static int readByte(InputStream in) throws IOException {
        int b = in.read();
        if (b < 0) throw new EOFException("握手期间连接被关闭");
        return b;
    }

    public static String hexLower(byte[] data) {
        StringBuilder sb = new StringBuilder(data.length * 2);
        for (byte b : data) sb.append(Character.forDigit((b >>> 4) & 0xF, 16)).append(Character.forDigit(b & 0xF, 16));
        return sb.toString();
    }

    public static byte[] hexToBytes(String hex) {
        int n = hex.length() / 2;
        byte[] out = new byte[n];
        for (int i = 0; i < n; i++) {
            out[i] = (byte) Integer.parseInt(hex.substring(i * 2, i * 2 + 2), 16);
        }
        return out;
    }
}
