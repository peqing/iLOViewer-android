package com.iloviewer.core;

/** 颜色 LRU 缓存（移植自 ilo-protocol lib/utils.ts 的 LRUCache）。 */
final class PixelCache {
    final int[] lastUsed = new int[17];
    final int[] value = new int[17];
    final int[] blockNumber = new int[17];
    int nentries;

    void init() {
        nentries = 0;
    }

    private void touch(int entry) {
        int usage = lastUsed[entry];
        for (int i = 0; i < nentries; i++) {
            if (lastUsed[i] < usage) lastUsed[i]++;
        }
        lastUsed[entry] = 0;
        blockNumber[entry] = 1;
    }

    /** 添加颜色；若已存在则返回 true */
    boolean add(int n) {
        int oldestEntry = 0;
        for (int i = 0; i < nentries; i++) {
            if (lastUsed[i] == nentries - 1) oldestEntry = i;
            if (value[i] != n) continue;
            touch(i);
            return true;
        }
        int idx = oldestEntry;
        if (nentries < value.length) {
            idx = nentries;
            lastUsed[idx] = nentries;
            nentries++;
        }
        value[idx] = n;
        touch(idx);
        return false;
    }

    /** 按使用顺序查找并返回颜色；找不到返回 -1 */
    int find(int usage) {
        for (int i = 0; i < nentries; i++) {
            if (lastUsed[i] != usage) continue;
            touch(i);
            return value[i];
        }
        return -1;
    }

    /** 删除最旧块（block 0）对应的条目 */
    void prune() {
        for (int i = 0; i < nentries; ) {
            if (blockNumber[i] > 0) {
                blockNumber[i]--;
                i++;
                continue;
            }
            nentries--;
            blockNumber[i] = blockNumber[nentries];
            lastUsed[i] = lastUsed[nentries];
            value[i] = value[nentries];
        }
    }
}
