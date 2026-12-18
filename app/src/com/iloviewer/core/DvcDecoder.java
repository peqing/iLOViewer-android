package com.iloviewer.core;

import java.util.Arrays;

/**
 * DVC 视频流状态机（逐行移植自 ilo-protocol lib/rc/video.ts，协议由 mildsunrise/ilo-protocol 逆向）。
 * 输入为解密后的字节流，输出为 16x16（或 16x8）像素块的 RGB 颜色。
 */
public final class DvcDecoder {
    // 状态
    private static final int RESET = 0, BEGIN = 1, PIXEL_BEGIN = 2, PIXCODE_1 = 3, PIXCODE_0 = 4, PIXCODE_1B = 5,
            PIXCODE_2B = 6, PIXCODE_3B = 7, SET_GRAYSCALE = 8, SET_RED = 9, AFTER_COLOR = 10, PIXEL_FILL = 11,
            PIXEL_FILL2 = 12, PIXEL_FILL_PLUS8 = 13, PIXEL_FILL_N = 14, OTHER = 15, OTHER1 = 16, SET_POSITION = 17,
            OTHER2 = 18, SET_X = 19, SET_X_RELATIVE = 20, SET_X_ABSOLUTE = 21, ADVANCE_BLOCKS = 22, OTHER3 = 23,
            COMMAND_READ = 24, OTHER4 = 25, SET_WIDTH = 26, N_27 = 27, ADVANCE_BLOCKS2 = 28, ADVANCE_BLOCKS_PLUS2 = 29,
            ADVANCE_BLOCKS_N = 30, PIXCODE_OR_RGB = 31, PIXCODE_4B = 32, PIXEL_FILL_1 = 33, ADVANCE_BLOCKS_1 = 34,
            BEGIN_RGB = 36, N_37 = 37, FATAL_ERROR = 38, SET_POSITION_Y = 39, SET_HEIGHT = 40, SET_GREEN = 41,
            SET_BLUE = 42, RESYNCING = 43, STRING_START = 44, STRING_READ = 45, COMMAND_MORE = 46, SET_YCLIPPED = 47;

    private static final int[] STATE_BITS = new int[48];
    private static final int[] STATE_NEXT = new int[48];
    private static final int[] STATE_NEXT0 = new int[48];

    static {
        Arrays.fill(STATE_NEXT0, -1);
        def(RESET, 0, BEGIN, -1);
        def(BEGIN, 1, OTHER, PIXEL_BEGIN);
        def(PIXEL_BEGIN, 1, PIXCODE_1, PIXCODE_OR_RGB);
        def(PIXCODE_OR_RGB, 1, BEGIN_RGB, -1);
        def(PIXCODE_1, 0, AFTER_COLOR, -1);
        def(PIXCODE_0, 0, AFTER_COLOR, -1);
        def(PIXCODE_1B, 1, AFTER_COLOR, -1);
        def(PIXCODE_2B, 2, AFTER_COLOR, -1);
        def(PIXCODE_3B, 3, AFTER_COLOR, -1);
        def(PIXCODE_4B, 4, AFTER_COLOR, -1);
        def(BEGIN_RGB, 1, SET_RED, SET_GRAYSCALE);
        def(SET_RED, 5, SET_GREEN, -1);
        def(SET_GREEN, 5, SET_BLUE, -1);
        def(SET_BLUE, 5, AFTER_COLOR, -1);
        def(SET_GRAYSCALE, 5, AFTER_COLOR, -1);
        def(AFTER_COLOR, 1, PIXEL_FILL, PIXEL_BEGIN);
        def(PIXEL_FILL, 1, PIXEL_FILL2, PIXEL_FILL_1);
        def(PIXEL_FILL2, 3, PIXEL_BEGIN, -1);
        def(PIXEL_FILL_1, 0, PIXEL_BEGIN, -1);
        def(PIXEL_FILL_PLUS8, 3, PIXEL_BEGIN, -1);
        def(PIXEL_FILL_N, 8, PIXEL_BEGIN, -1);
        def(OTHER, 1, SET_POSITION, OTHER1);
        def(OTHER1, 1, OTHER2, SET_X);
        def(OTHER2, 1, OTHER3, ADVANCE_BLOCKS);
        def(OTHER3, 1, COMMAND_READ, OTHER4);
        def(OTHER4, 1, N_27, SET_WIDTH);
        def(SET_X, 1, SET_X_ABSOLUTE, SET_X_RELATIVE);
        def(SET_X_RELATIVE, 3, BEGIN, -1);
        def(SET_X_ABSOLUTE, 7, BEGIN, -1);
        def(SET_POSITION, 7, SET_POSITION_Y, -1);
        def(SET_POSITION_Y, 7, BEGIN, -1);
        def(SET_WIDTH, 7, SET_HEIGHT, -1);
        def(SET_HEIGHT, 7, SET_YCLIPPED, -1);
        def(SET_YCLIPPED, 4, BEGIN, -1);
        def(ADVANCE_BLOCKS, 1, ADVANCE_BLOCKS2, ADVANCE_BLOCKS_1);
        def(ADVANCE_BLOCKS2, 1, ADVANCE_BLOCKS_N, ADVANCE_BLOCKS_PLUS2);
        def(ADVANCE_BLOCKS_1, 0, BEGIN, -1);
        def(ADVANCE_BLOCKS_N, 7, BEGIN, -1);
        def(ADVANCE_BLOCKS_PLUS2, 3, BEGIN, -1);
        def(N_27, 0, BEGIN, -1);
        def(COMMAND_READ, 8, COMMAND_MORE, -1);
        def(COMMAND_MORE, 1, COMMAND_READ, BEGIN);
        def(STRING_START, 8, STRING_READ, -1);
        def(STRING_READ, 8, STRING_READ, BEGIN);
        def(FATAL_ERROR, 1, FATAL_ERROR, -1);
        def(RESYNCING, 1, RESET, RESYNCING);
        def(N_37, 0, N_37, -1);
    }

    private static void def(int state, int bits, int next, int next0) {
        STATE_BITS[state] = bits;
        STATE_NEXT[state] = next;
        STATE_NEXT0[state] = next0;
    }

    // 服务器命令
    private static final int SRV_GO_TO_N37 = 1;
    private static final int SRV_START_STRING = 2;
    private static final int SRV_SET_FRAMERATE = 3;
    private static final int SRV_POWER_ON = 4;
    private static final int SRV_POWER_OFF = 5;
    private static final int SRV_NO_VIDEO = 6;
    private static final int SRV_SET_TS_TYPE = 7;
    private static final int SRV_KEYCHG = 9;
    private static final int SRV_SEIZE = 10;
    private static final int SRV_SET_BITS_PER_COLOR = 11;
    private static final int SRV_SET_ENCRYPTION = 12;
    private static final int SRV_SET_INFO = 13;
    private static final int SRV_PING = 16;
    private static final int SRV_INVALIDATE_SCREEN = 128;

    private static final int[] RIGHT_ZEROS = new int[256];
    private static final int[] LEFT_ZEROS = new int[256];

    static {
        for (int x = 0; x < 256; x++) {
            int minBit = 8;
            int maxBit = -1;
            for (int bit = 0, v = x; bit < 8; bit++, v >>= 1) {
                if ((v & 1) != 0) {
                    minBit = Math.min(minBit, bit);
                    maxBit = Math.max(maxBit, bit);
                }
            }
            RIGHT_ZEROS[x] = minBit;
            LEFT_ZEROS[x] = 7 - maxBit;
        }
    }

    /** 解码事件回调（均在网络读取线程回调） */
    public static abstract class Listener {
        public void onSetVideoDecryption(int cipher) {
        }

        public void onFramerate(int n) {
        }

        public void onPowerStatus(boolean hasPower) {
        }

        public void onInfo(int licensed, int flags) {
        }

        public void onTsType(int t) {
        }

        public void onString(int channel, String data) {
        }

        public void onNoVideo() {
        }

        public void onSeize() {
        }

        public void onPing() {
        }

        public void onRequestResync() {
        }

        public void onExitDvc() {
        }

        public void onScreenDimensions(int width, int height) {
        }

        /** block 前 width*height 个元素为 0xRRGGBB 颜色，回调返回后会被复用，需要保留请自行复制 */
        public void onRenderBlock(int[] block, int x, int y, int width, int height) {
        }

        public void onClearScreen() {
        }

        public void onRepaintScreen() {
        }

        public void onInvalidateScreen() {
        }
    }

    private final Listener listener;
    public boolean debug = false;

    private final BitQueue bitQueue = new BitQueue();
    private final PixelCache cache = new PixelCache();
    private int byteCount;
    private int zeroCount;
    private int fatalCount;
    private int timeoutCount;
    private int state;
    private int nextState;

    private boolean videoDetected;
    private int sizeX, sizeY;
    private int posX, posY;
    private int newX;
    private int bitsPerColor;
    private int pixcode;
    private int lastColor;
    private final int[] currentColor = new int[3];

    private final int[] block = new int[16 * 16];
    private final int blockWidth = 16;
    private int blockHeight;
    private int pixelCount;

    private final int[] commandBuf = new int[64];
    private int commandLen;
    private int stringChannel;
    private final StringBuilder stringData = new StringBuilder();

    public DvcDecoder(Listener listener) {
        this.listener = listener;
        init();
    }

    private void initQueue() {
        byteCount = 0;
        bitQueue.init();
        zeroCount = 0;
    }

    public void init() {
        initQueue();
        fatalCount = 0;
        timeoutCount = -1;
        state = nextState = RESET;
        videoDetected = false;
        sizeX = sizeY = 0;
        posX = posY = 0;
        newX = 0;
        bitsPerColor = 5;
        pixcode = FATAL_ERROR;
        lastColor = 0;
        currentColor[0] = currentColor[1] = currentColor[2] = 0;
        cache.init();
        blockHeight = 16;
        pixelCount = 0;
        commandLen = 0;
        stringData.setLength(0);
    }

    public void process(int byteValue) {
        consumeBits(byteValue & 0xFF);
    }

    public boolean isOk() {
        return state != FATAL_ERROR;
    }

    private void consumeBits(int b) {
        byteCount++;
        bitQueue.push(b);
        zeroCount += RIGHT_ZEROS[b];
        if (zeroCount > 30) {
            state = nextState = RESYNCING;
        }
        if (b != 0) zeroCount = LEFT_ZEROS[b];
        while (!processBits()) {
            // 持续消费位流直到需要更多数据或状态机停止
        }
    }

    private int getBitsToRead(int state, int n) {
        switch (state) {
            case SET_RED:
            case SET_GREEN:
            case SET_BLUE:
            case SET_GRAYSCALE:
                return bitsPerColor;
            case SET_X_ABSOLUTE:
            case SET_POSITION:
            case SET_POSITION_Y:
            case ADVANCE_BLOCKS_N:
                return blockHeight == 16 ? 7 : 8;
            default:
                return n;
        }
    }

    /** 状态机单步；返回 true 表示停止本轮处理 */
    private boolean processBits() {
        int bitsWanted = getBitsToRead(state, STATE_BITS[state]);
        if (bitQueue.nbits < bitsWanted) return true;
        int code = bitQueue.pop(bitsWanted);
        nextState = (code == 0 && STATE_NEXT0[state] != -1) ? STATE_NEXT0[state] : STATE_NEXT[state];

        switch (state) {
            case PIXCODE_1:
            case PIXCODE_0:
            case PIXCODE_1B:
            case PIXCODE_2B:
            case PIXCODE_3B:
            case PIXCODE_4B: {
                if (cache.nentries == 1) {
                    code = cache.lastUsed[0];
                } else if (state == PIXCODE_0) {
                    code = 0;
                } else if (state == PIXCODE_1) {
                    code = 1;
                } else if (code != 0) {
                    code++;
                }
                int col = cache.find(code);
                if (col == -1) {
                    nextState = FATAL_ERROR;
                    break;
                }
                lastColor = col;
                addPixel();
                break;
            }
            case PIXEL_FILL_1:
                addPixel();
                break;
            case PIXEL_FILL2:
                if (code == 7) {
                    nextState = PIXEL_FILL_N;
                    break;
                }
                if (code == 6) {
                    nextState = PIXEL_FILL_PLUS8;
                    break;
                }
                code += 2;
                for (int i = 0; i < code; i++) {
                    if (addPixel()) break;
                }
                break;
            case PIXEL_FILL_PLUS8:
                code += 8;
                // fallthrough
            case PIXEL_FILL_N:
                for (int i = 0; i < code; i++) {
                    if (addPixel()) break;
                }
                break;
            case PIXCODE_OR_RGB:
                if (code != 0) nextState = pixcode;
                break;
            case SET_RED:
                currentColor[0] = code << (8 - bitsPerColor);
                break;
            case SET_GREEN:
                currentColor[1] = code << (8 - bitsPerColor);
                break;
            case SET_GRAYSCALE:
                currentColor[0] = code << (8 - bitsPerColor);
                currentColor[1] = code << (8 - bitsPerColor);
                // fallthrough
            case SET_BLUE: {
                currentColor[2] = code << (8 - bitsPerColor);
                lastColor = (currentColor[0] << 16) | (currentColor[1] << 8) | currentColor[2];
                boolean alreadyThere = cache.add(lastColor);
                setPixcodeFromCacheEntries();
                if (alreadyThere) {
                    nextState = FATAL_ERROR;
                    break;
                }
                addPixel();
                break;
            }
            case SET_POSITION:
                if (code > sizeX) code = 0;
                newX = code;
                break;
            case SET_POSITION_Y:
                posX = newX;
                posY = code;
                if (blockHeight == 16) posY &= 0x7F;
                listener.onRepaintScreen();
                break;
            case SET_X_RELATIVE:
                code += posX + 1;
                // fallthrough
            case SET_X_ABSOLUTE:
                posX = code;
                if (blockHeight == 16) posX &= 0x7F;
                break;
            case N_27: {
                if (timeoutCount == byteCount - 1) nextState = FATAL_ERROR;
                int nb = bitQueue.nbits % 8;
                if (nb != 0) code = bitQueue.pop(nb);
                timeoutCount = byteCount;
                listener.onRepaintScreen();
                break;
            }
            case COMMAND_READ:
                if (commandLen < commandBuf.length) commandBuf[commandLen++] = code;
                break;
            case COMMAND_MORE:
                if (code == 0) {
                    int len = commandLen;
                    commandLen = 0;
                    if (len > 0) processCommand(commandBuf, len);
                }
                break;
            case STRING_START:
                stringChannel = code;
                stringData.setLength(0);
                break;
            case STRING_READ:
                if (code != 0) {
                    stringData.append((char) code);
                } else {
                    listener.onString(stringChannel, stringData.toString());
                }
                break;
            case RESET:
                cache.init();
                pixelCount = 0;
                posX = posY = 0;
                currentColor[0] = currentColor[1] = currentColor[2] = 0;
                lastColor = 0;
                fatalCount = 0;
                timeoutCount = -1;
                commandLen = 0;
                break;
            case FATAL_ERROR:
                if (fatalCount == 40) listener.onRequestResync();
                if (fatalCount == 11680) listener.onRequestResync();
                fatalCount++;
                if (fatalCount == 120000) listener.onRequestResync();
                if (fatalCount == 12000000) {
                    listener.onRequestResync();
                    fatalCount = 41;
                }
                break;
            case ADVANCE_BLOCKS_1:
                nextBlock(1);
                break;
            case ADVANCE_BLOCKS_PLUS2:
                code += 2;
                // fallthrough
            case ADVANCE_BLOCKS_N:
                nextBlock(code);
                break;
            case SET_WIDTH:
                newX = code;
                break;
            case SET_HEIGHT:
                sizeX = newX;
                sizeY = code;
                break;
            case SET_YCLIPPED:
                posX = posY = 0;
                pixelCount = 0;
                cache.init();
                videoDetected = (sizeX != 0 && sizeY != 0);
                if (videoDetected) {
                    int width = sizeX * blockWidth;
                    int height = sizeY * 16 + code;
                    listener.onScreenDimensions(width, height);
                    blockHeight = sizeY > 101 ? 8 : 16;
                } else {
                    listener.onNoVideo();
                }
                break;
            case RESYNCING:
                if (code != 0) initQueue();
                break;
            case N_37:
                return true;
            default:
                break;
        }

        if (nextState == PIXEL_BEGIN && pixelCount == blockHeight * blockWidth) {
            nextBlock(1);
            cache.prune();
            setPixcodeFromCacheEntries();
        }

        if (state == nextState && state != STRING_READ && state != FATAL_ERROR && state != RESYNCING) {
            return true; // 状态机卡住
        }

        state = nextState;
        return false;
    }

    private void processCommand(int[] buf, int len) {
        int command = buf[len - 1];
        int argsLen = len - 1;
        switch (command) {
            case SRV_GO_TO_N37:
                nextState = N_37;
                break;
            case SRV_START_STRING:
                nextState = STRING_START;
                break;
            case SRV_SET_FRAMERATE:
                listener.onFramerate(argsLen >= 1 ? buf[0] : 0);
                break;
            case SRV_POWER_ON:
                listener.onPowerStatus(true);
                break;
            case SRV_POWER_OFF:
                listener.onPowerStatus(false);
                listener.onClearScreen();
                newX = 50;
                pixcode = FATAL_ERROR;
                break;
            case SRV_NO_VIDEO:
                listener.onNoVideo();
                break;
            case SRV_SET_TS_TYPE:
                if (argsLen < 1) throw new IllegalStateException("SET_TS_TYPE 缺少参数");
                listener.onTsType(buf[0]);
                break;
            case SRV_KEYCHG:
                bitQueue.pop(bitQueue.nbits % 8);
                break;
            case SRV_SEIZE:
                listener.onSeize();
                break;
            case SRV_SET_BITS_PER_COLOR:
                if (argsLen < 1) throw new IllegalStateException("SET_BITS_PER_COLOR 缺少参数");
                setBitsPerColor(buf[0]);
                break;
            case SRV_SET_ENCRYPTION:
                if (argsLen < 1) throw new IllegalStateException("SET_ENCRYPTION 缺少参数");
                listener.onSetVideoDecryption(buf[0]);
                break;
            case SRV_SET_INFO:
                if (argsLen < 4) throw new IllegalStateException("SET_INFO 缺少参数");
                setBitsPerColor(buf[0]);
                listener.onSetVideoDecryption(buf[1]);
                listener.onInfo(buf[2], buf[3]);
                break;
            case SRV_PING:
                listener.onPing();
                break;
            case SRV_INVALIDATE_SCREEN:
                listener.onInvalidateScreen();
                break;
            default:
                break;
        }
    }

    private void setPixcodeFromCacheEntries() {
        int entries = cache.nentries;
        if (entries < 2) {
            pixcode = FATAL_ERROR;
        } else if (entries == 2) {
            pixcode = PIXCODE_0;
        } else if (entries == 3) {
            pixcode = PIXCODE_1B;
        } else if (entries < 6) {
            pixcode = PIXCODE_2B;
        } else if (entries < 10) {
            pixcode = PIXCODE_3B;
        } else {
            pixcode = PIXCODE_4B;
        }
    }

    private void setBitsPerColor(int arg) {
        bitsPerColor = 5 - (arg & 3);
    }

    private boolean addPixel() {
        if (pixelCount >= blockHeight * blockWidth) {
            nextState = FATAL_ERROR;
            return true;
        }
        block[pixelCount++] = lastColor;
        return false;
    }

    private void nextBlock(int nblocks) {
        pixelCount = 0;
        nextState = BEGIN;
        for (int i = 0; i < nblocks; i++) {
            if (videoDetected) {
                listener.onRenderBlock(block, posX * blockWidth, posY * blockHeight, blockWidth, blockHeight);
            }
            posX++;
            if (posX >= sizeX) break;
        }
    }
}
