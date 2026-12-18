package com.iloviewer.core;

import java.security.GeneralSecurityException;
import java.util.Arrays;

import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * 远程控制台外层协议（移植自 ilo-protocol lib/rc/telnet.ts）。
 * 负责 DVC 模式切换以及 RC4 / AES-OFB 流加密。
 */
public final class Telnet {
    public static final int ENC_NONE = 0;
    public static final int ENC_RC4 = 1;
    public static final int ENC_AES128 = 2;
    public static final int ENC_AES256 = 3;

    private final byte[] key;
    private final StreamCipher[] decrypters = new StreamCipher[4];
    private final StreamCipher[] encrypters = new StreamCipher[4];

    private int cipher = ENC_NONE;
    private boolean dvcMode = true;
    private boolean encryption = false;
    private int ctr1 = 0;

    public Telnet(byte[] key) {
        if (key.length != 16) throw new IllegalArgumentException("密钥长度必须为 16 字节");
        this.key = key.clone();
        setDvcWithEncryption(ENC_NONE);
    }

    /** 处理服务器发来的一个字节。处于 DVC 模式时返回解密后的字节（0-255），否则返回 -1。 */
    public synchronized int receive(int b) {
        b &= 0xFF;
        if (dvcMode) {
            if (encryption) b = decrypters[cipher].update(b);
            return b;
        }
        if (ctr1 == 0 && b == 0x1B) {
            ctr1 = 1;
        } else if (ctr1 == 1 && b == 0x5B) { // '['
            ctr1 = 2;
        } else if (ctr1 == 2 && b == 0x52) { // 'R'
            dvcMode = true;
            encryption = true;
            ctr1 = 0;
        } else if (ctr1 == 2 && b == 0x72) { // 'r'
            dvcMode = true;
            encryption = false;
            ctr1 = 0;
        } else {
            ctr1 = 0;
        }
        return -1;
    }

    /** 发送 DVC 数据（按当前加密状态加密）。 */
    public synchronized byte[] encryptDvc(byte[] data) {
        if (!dvcMode) throw new IllegalStateException("当前不处于 DVC 模式");
        if (encryption) return encrypters[cipher].update(data);
        return data;
    }

    public synchronized void setDvcWithEncryption(int enc) {
        if (enc < 0 || enc > 3) throw new IllegalArgumentException("未知加密算法 " + enc);
        ensureCipher(enc);
        cipher = enc;
        dvcMode = true;
        encryption = enc != ENC_NONE;
    }

    public synchronized void exitDvc() {
        dvcMode = false;
        ctr1 = 0;
    }

    public synchronized int getCipher() {
        return cipher;
    }

    private void ensureCipher(int enc) {
        if (encrypters[enc] != null) return;
        switch (enc) {
            case ENC_NONE:
                decrypters[enc] = new IdentityCipher();
                encrypters[enc] = new IdentityCipher();
                break;
            case ENC_RC4:
                decrypters[enc] = new Rc4Cipher(key);
                encrypters[enc] = new Rc4Cipher(key);
                break;
            case ENC_AES128:
                decrypters[enc] = new AesOfbCipher(key, 16);
                encrypters[enc] = new AesOfbCipher(key, 16);
                break;
            case ENC_AES256:
                decrypters[enc] = new AesOfbCipher(key, 32);
                encrypters[enc] = new AesOfbCipher(key, 32);
                break;
            default:
                throw new IllegalArgumentException("不支持的加密算法 " + enc);
        }
    }

    private interface StreamCipher {
        int update(int b);

        byte[] update(byte[] data);
    }

    private static final class IdentityCipher implements StreamCipher {
        @Override
        public int update(int b) {
            return b & 0xFF;
        }

        @Override
        public byte[] update(byte[] data) {
            return data;
        }
    }

    private static final class Rc4Cipher implements StreamCipher {
        private final int[] s = new int[256];
        private int i, j;

        Rc4Cipher(byte[] key) {
            for (int k = 0; k < 256; k++) s[k] = k;
            int b = 0;
            for (int k = 0; k < 256; k++) {
                b = (b + s[k] + (key[k % key.length] & 0xFF)) & 0xFF;
                int t = s[b];
                s[b] = s[k];
                s[k] = t;
            }
        }

        private int nextByte() {
            i = (i + 1) & 0xFF;
            j = (j + s[i]) & 0xFF;
            int t = s[j];
            s[j] = s[i];
            s[i] = t;
            return s[(s[i] + s[j]) & 0xFF];
        }

        @Override
        public int update(int b) {
            return (b ^ nextByte()) & 0xFF;
        }

        @Override
        public byte[] update(byte[] data) {
            byte[] out = new byte[data.length];
            for (int k = 0; k < data.length; k++) out[k] = (byte) (data[k] ^ nextByte());
            return out;
        }
    }

    /** AES 以 OFB 模式作为流密码使用，IV 全零；密钥不足时补零、过长时截断。 */
    private static final class AesOfbCipher implements StreamCipher {
        private final Cipher cipher;

        AesOfbCipher(byte[] key, int keyLen) {
            try {
                byte[] k = Arrays.copyOf(key, keyLen);
                cipher = Cipher.getInstance("AES/OFB/NoPadding");
                cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(k, "AES"), new IvParameterSpec(new byte[16]));
            } catch (GeneralSecurityException e) {
                throw new RuntimeException("初始化 AES 失败", e);
            }
        }

        @Override
        public int update(int b) {
            try {
                byte[] in = new byte[]{(byte) b};
                byte[] out = cipher.update(in);
                return out[0] & 0xFF;
            } catch (Exception e) {
                throw new RuntimeException("AES 解密失败", e);
            }
        }

        @Override
        public byte[] update(byte[] data) {
            try {
                byte[] out = cipher.update(data);
                if (out == null || out.length != data.length) {
                    throw new IllegalStateException("AES 输出长度异常");
                }
                return out;
            } catch (IllegalStateException e) {
                throw e;
            } catch (Exception e) {
                throw new RuntimeException("AES 加密失败", e);
            }
        }
    }
}
