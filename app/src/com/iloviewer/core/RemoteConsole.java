package com.iloviewer.core;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.concurrent.LinkedBlockingQueue;

/**
 * 远程控制台会话：TCP 握手 → Telnet 加密层 → DVC 视频解码，并提供键盘/鼠标/电源指令发送。
 * 用法：new RemoteConsole(...).connect()（在后台线程调用），随后读取线程会持续回调 Callback。
 */
public final class RemoteConsole {
    public static final int STATE_CONNECTING = 0;
    public static final int STATE_NEGOTIATING = 1;
    public static final int STATE_CONNECTED = 2;
    public static final int STATE_DISCONNECTED = 3;
    public static final int STATE_ERROR = 4;

    /** 回调均在网络线程触发，Android 端需要自行切回主线程 */
    public static abstract class Callback {
        public void onState(int state, String message) {
        }

        public void onScreenDimensions(int width, int height) {
        }

        public void onRenderBlock(int[] block, int x, int y, int width, int height) {
        }

        public void onClearScreen() {
        }

        public void onPowerStatus(boolean hasPower) {
        }

        public void onVideoLost() {
        }

        public void onSeize() {
        }

        public void onInvalidateScreen() {
        }

        /** 发送指令等出现异常时回调（例如网络断开） */
        public void onError(String message) {
        }
    }

    private final String host;
    private final RcInfo rcInfo;
    private final byte[] sessionKey;
    private final Callback callback;
    private final Object writeLock = new Object();
    /** 待发送指令队列：所有写 Socket 的操作都在独立发送线程中执行（Android 禁止在主线程做网络 I/O） */
    private final LinkedBlockingQueue<byte[]> sendQueue = new LinkedBlockingQueue<byte[]>();
    private volatile Handshake.BusyHandler busyHandler;
    private volatile boolean closed;
    private volatile boolean finishedNotified;
    private volatile Thread senderThread;

    private Socket rcSocket;
    private Socket cmdSocket;
    private volatile OutputStream rcOut;
    private volatile Telnet telnet;
    private DvcDecoder decoder;

    public RemoteConsole(String host, byte[] sessionKey, RcInfo rcInfo, Callback callback) {
        this.host = host;
        this.sessionKey = sessionKey;
        this.rcInfo = rcInfo;
        this.callback = callback;
    }

    public void setBusyHandler(Handshake.BusyHandler handler) {
        this.busyHandler = handler;
    }

    /**
     * 建立远程控制台连接（阻塞直到握手完成并启动读取线程）。应在后台线程调用。
     */
    public void connect() throws IOException {
        callback.onState(STATE_CONNECTING, "正在连接 " + host + ":" + rcInfo.rcPort + " ...");
        rcSocket = new Socket();
        rcSocket.connect(new InetSocketAddress(host, rcInfo.rcPort), 8000);
        rcSocket.setTcpNoDelay(true);
        rcSocket.setSoTimeout(15000);
        rcSocket.setSoLinger(false, 0);

        InputStream rcIn = rcSocket.getInputStream();
        rcOut = rcSocket.getOutputStream();

        callback.onState(STATE_NEGOTIATING, "正在协商远程控制台会话...");
        Handshake.negotiate(false, rcIn, rcOut, sessionKey, rcInfo, new Handshake.BusyHandler() {
            @Override
            public int onBusy() throws IOException {
                Handshake.BusyHandler h = busyHandler;
                return h == null ? Handshake.BUSY_DISCONNECT : h.onBusy();
            }
        });

        // 协商完成后建立命令通道（可选，失败不影响控制台）
        try {
            cmdSocket = new Socket();
            cmdSocket.connect(new InetSocketAddress(host, rcInfo.rcPort), 8000);
            cmdSocket.setTcpNoDelay(true);
            cmdSocket.setSoTimeout(15000);
            cmdSocket.setSoLinger(false, 0);
            Handshake.negotiate(true, cmdSocket.getInputStream(), cmdSocket.getOutputStream(),
                    sessionKey, rcInfo, null);
            cmdSocket.setSoTimeout(0);
            startDrainThread(cmdSocket);
        } catch (IOException e) {
            closeQuietly(cmdSocket);
            cmdSocket = null;
        }

        telnet = new Telnet(Handshake.hexToBytes(rcInfo.encKey));
        decoder = new DvcDecoder(new DecoderListener());
        startSenderThread();

        rcSocket.setSoTimeout(0);
        final InputStream in = rcIn;
        Thread reader = new Thread(new Runnable() {
            @Override
            public void run() {
                readLoop(in);
            }
        }, "ilo-rc-reader");
        reader.setDaemon(true);
        reader.start();

        callback.onState(STATE_CONNECTED, "远程控制台已连接");
    }

    private void startDrainThread(final Socket socket) {
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    InputStream in = socket.getInputStream();
                    byte[] buf = new byte[4096];
                    while (!closed && in.read(buf) >= 0) {
                        // 命令通道数据暂不处理，仅保持连接
                    }
                } catch (IOException ignored) {
                }
            }
        }, "ilo-cmd-reader");
        t.setDaemon(true);
        t.start();
    }

    private void readLoop(InputStream in) {
        byte[] buf = new byte[16384];
        try {
            while (!closed) {
                int n = in.read(buf);
                if (n < 0) break;
                for (int i = 0; i < n; i++) {
                    int dvcByte = telnet.receive(buf[i] & 0xFF);
                    if (dvcByte >= 0) decoder.process(dvcByte);
                }
            }
            notifyFinished(STATE_DISCONNECTED, closed ? "已断开连接" : "服务器关闭了连接");
        } catch (Throwable t) {
            if (!closed) {
                String msg = t.getMessage();
                notifyFinished(STATE_ERROR, "控制台连接中断: " + (msg == null ? t.getClass().getSimpleName() : msg));
            } else {
                notifyFinished(STATE_DISCONNECTED, "已断开连接");
            }
        }
    }

    private void notifyFinished(int state, String message) {
        if (finishedNotified) return;
        finishedNotified = true;
        callback.onState(state, message);
    }

    private final class DecoderListener extends DvcDecoder.Listener {
        @Override
        public void onSetVideoDecryption(int cipher) {
            if (telnet != null) telnet.setDvcWithEncryption(cipher);
        }

        @Override
        public void onPowerStatus(boolean hasPower) {
            callback.onPowerStatus(hasPower);
        }

        @Override
        public void onNoVideo() {
            callback.onVideoLost();
        }

        @Override
        public void onSeize() {
            callback.onSeize();
        }

        @Override
        public void onPing() {
            sendDvc(Command.CMD_ACK);
        }

        @Override
        public void onRequestResync() {
            sendDvc(Command.CMD_RESYNC);
        }

        @Override
        public void onExitDvc() {
            if (telnet != null) telnet.exitDvc();
        }

        @Override
        public void onScreenDimensions(int width, int height) {
            callback.onScreenDimensions(width, height);
        }

        @Override
        public void onRenderBlock(int[] block, int x, int y, int width, int height) {
            callback.onRenderBlock(block, x, y, width, height);
        }

        @Override
        public void onClearScreen() {
            callback.onClearScreen();
        }

        @Override
        public void onInvalidateScreen() {
            callback.onInvalidateScreen();
        }
    }

    /** 启动独立发送线程：保证任何调用线程（包括 Android 主线程）都不会直接写 Socket */
    private void startSenderThread() {
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                while (true) {
                    byte[] command;
                    try {
                        command = sendQueue.take();
                    } catch (InterruptedException e) {
                        break;
                    }
                    if (closed) break;
                    try {
                        synchronized (writeLock) {
                            OutputStream out = rcOut;
                            Telnet tn = telnet;
                            if (out == null || tn == null) continue;
                            byte[] data = tn.encryptDvc(command);
                            out.write(data);
                            out.flush();
                        }
                    } catch (Throwable t) {
                        if (!closed) {
                            String msg = t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage();
                            callback.onError("发送控制指令失败: " + msg);
                        }
                    }
                }
            }
        }, "ilo-rc-sender");
        t.setDaemon(true);
        senderThread = t;
        t.start();
    }

    private void sendDvc(byte[] command) {
        if (closed || telnet == null) return;
        sendQueue.offer(command);
    }

    public void pressPower(int powerCommand) {
        sendDvc(Command.power(powerCommand));
    }

    public void sendKeys(int[] hidCodes) {
        sendDvc(Command.keyboard(hidCodes));
    }

    public void sendMouse(float x, float y, int buttons) {
        sendMouse(x, y, 0, 0, buttons);
    }

    /** dx、dy 为相对位移（远程像素，-127..127），与绝对坐标一起发送 */
    public void sendMouse(float x, float y, int dx, int dy, int buttons) {
        sendDvc(Command.mouseEx(x, y, dx, dy, buttons));
    }

    public void requestResync() {
        sendDvc(Command.CMD_RESYNC);
    }

    /** 当前视频流加密算法（0 无，1 RC4，2 AES128，3 AES256） */
    public int getCurrentCipher() {
        Telnet t = telnet;
        return t == null ? 0 : t.getCipher();
    }

    public void close() {
        closed = true;
        sendQueue.clear();
        closeQuietly(rcSocket);
        closeQuietly(cmdSocket);
        Thread t = senderThread;
        if (t != null) t.interrupt();
    }

    private static void closeQuietly(Socket s) {
        if (s == null) return;
        try {
            s.close();
        } catch (IOException ignored) {
        }
    }
}
