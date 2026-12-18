package com.iloviewer.core;

/** 位队列：字节按低位在前推入，弹出时首个消费的位放在结果的最高位（移植自 ilo-protocol lib/utils.ts）。 */
final class BitQueue {
    private static final int[] REVERSAL = new int[256];

    static {
        for (int x = 0; x < 256; x++) {
            int result = 0;
            int v = x;
            for (int bit = 0; bit < 8; bit++, v >>= 1) {
                result = (result << 1) | (v & 1);
            }
            REVERSAL[x] = result;
        }
    }

    int bits;
    int nbits;

    void init() {
        bits = 0;
        nbits = 0;
    }

    /** 推入 8 位（bit0 先入队） */
    void push(int b) {
        bits |= ((b & 0xFF) << nbits);
        nbits += 8;
    }

    /** 弹出 n 位（0 <= n <= 8） */
    int pop(int n) {
        if (n < 0 || n > nbits) throw new IllegalStateException("请求的位数超过队列长度: " + n + " > " + nbits);
        int mask = (1 << n) - 1;
        int result = bits & mask;
        bits >>>= n;
        nbits -= n;
        return REVERSAL[result & 0xFF] >>> (8 - n);
    }
}
