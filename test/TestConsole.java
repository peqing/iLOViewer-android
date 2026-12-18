import com.iloviewer.core.Command;
import com.iloviewer.core.DvcDecoder;
import com.iloviewer.core.Handshake;
import com.iloviewer.core.IloClient;
import com.iloviewer.core.Json;
import com.iloviewer.core.RcInfo;
import com.iloviewer.core.RemoteConsole;

import java.awt.image.BufferedImage;
import java.io.File;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import javax.imageio.ImageIO;

/** 桌面端协议验证程序：连接真实 iLO，读取视频流并保存截图。 */
public final class TestConsole {
    private static final Object LOCK = new Object();
    private static int[] screen;
    private static int screenW, screenH;
    private static final AtomicInteger blockCount = new AtomicInteger();

    public static void main(String[] args) throws Exception {
        String host = args[0];
        int port = Integer.parseInt(args[1]);
        String user = args[2];
        String pass = args[3];
        String outFile = args.length > 4 ? args[4] : "snapshot.png";
        int seconds = args.length > 5 ? Integer.parseInt(args[5]) : 6;

        IloClient client = new IloClient(host, port, true);
        Map<String, Object> login = client.login(user, pass);
        System.out.println("登录成功: user=" + login.get("user_name") + " sessionKey=" + client.getSessionKey());

        Map<String, Object> ov = client.getOverview();
        System.out.println("概览: " + ov.get("product_name") + " | iLO " + ov.get("ilo_fw_version")
                + " | 电源=" + ov.get("power") + " | 健康=" + ov.get("system_health")
                + " | license=" + ov.get("license"));
        Map<String, Object> fans = client.getFans();
        System.out.println("风扇: " + fans.get("fans"));
        Map<String, Object> temps = client.getTemperatures();
        List<Object> list = Json.asList(temps.get("temperature"));
        System.out.println("温度传感器数量: " + list.size() + " 第一个: " + (list.isEmpty() ? "-" : list.get(0)));

        RcInfo rc = client.getRcInfo();
        System.out.println("rc_info: rcPort=" + rc.rcPort + " encType=" + rc.encType + " features=" + rc.optionalFeatures
                + " protocol=" + rc.protocolVersion);

        RemoteConsole console = new RemoteConsole(host, Handshake.hexToBytes(client.getSessionKey()), rc, new RemoteConsole.Callback() {
            @Override
            public void onState(int state, String message) {
                System.out.println("[state=" + state + "] " + message);
            }

            @Override
            public void onScreenDimensions(int width, int height) {
                synchronized (LOCK) {
                    screenW = width;
                    screenH = height;
                    screen = new int[width * height];
                    System.out.println("屏幕尺寸: " + width + "x" + height);
                }
            }

            @Override
            public void onRenderBlock(int[] block, int x, int y, int width, int height) {
                synchronized (LOCK) {
                    if (screen == null) return;
                    for (int row = 0; row < height; row++) {
                        int py = y + row;
                        if (py < 0 || py >= screenH) continue;
                        for (int col = 0; col < width; col++) {
                            int px = x + col;
                            if (px < 0 || px >= screenW) continue;
                            screen[py * screenW + px] = block[row * width + col] & 0xFFFFFF;
                        }
                    }
                }
                blockCount.incrementAndGet();
            }

            @Override
            public void onClearScreen() {
                synchronized (LOCK) {
                    if (screen != null) java.util.Arrays.fill(screen, 0);
                }
                System.out.println("清屏");
            }

            @Override
            public void onPowerStatus(boolean hasPower) {
                System.out.println("服务器电源状态: " + (hasPower ? "ON" : "OFF"));
            }

            @Override
            public void onVideoLost() {
                System.out.println("无视频信号");
            }

            @Override
            public void onSeize() {
                System.out.println("会话被抢占");
            }
        });

        console.connect();

        long deadline = System.currentTimeMillis() + seconds * 1000L;
        while (System.currentTimeMillis() < deadline) {
            Thread.sleep(200);
        }

        int blocks = blockCount.get();
        System.out.println("收到像素块数量: " + blocks + "，视频加密算法编号: " + console.getCurrentCipher());
        synchronized (LOCK) {
            if (screen != null && blocks > 0) {
                BufferedImage img = new BufferedImage(screenW, screenH, BufferedImage.TYPE_INT_RGB);
                img.setRGB(0, 0, screenW, screenH, screen, 0, screenW);
                File f = new File(outFile);
                ImageIO.write(img, "png", f);
                int nonBlack = 0;
                for (int i = 0; i < screen.length; i += 37) if ((screen[i] & 0xFFFFFF) != 0) nonBlack++;
                System.out.println("截图已保存: " + f.getAbsolutePath() + " 非黑像素采样=" + nonBlack);
            } else {
                System.out.println("未收到视频数据");
            }
        }

        // 命令编码自检
        System.out.println("KEYBOARD(a,shift)=" + hex(Command.keyboard(new int[]{0xE1, 0x04})));
        System.out.println("MOUSE(0.5,0.25,1)=" + hex(Command.mouse(0.5f, 0.25f, 1)));
        System.out.println("POWER(reset)=" + hex(Command.power(Command.POWER_SYSTEM_RESET)));

        console.close();
        client.logout();
        System.exit(0);
    }

    private static String hex(byte[] b) {
        StringBuilder sb = new StringBuilder();
        for (byte x : b) sb.append(String.format("%02x ", x & 0xFF));
        return sb.toString().trim();
    }
}
