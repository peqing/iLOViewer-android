import com.iloviewer.core.Handshake;
import com.iloviewer.core.IloClient;
import com.iloviewer.core.RcInfo;
import com.iloviewer.core.RemoteConsole;

import java.awt.image.BufferedImage;
import java.io.File;

import javax.imageio.ImageIO;

/** 对照实验：0ms 间隔 vs 80ms 间隔的点击/按键在真实 iLO 上的效果。 */
public final class InputTest2 {
    private static final Object LOCK = new Object();
    private static int[] screen;
    private static int screenW, screenH;
    private static int blocks;

    public static void main(String[] args) throws Exception {
        String host = args[0];
        int port = Integer.parseInt(args[1]);
        String user = args[2];
        String pass = args[3];

        IloClient client = new IloClient(host, port, true);
        client.login(user, pass);
        RcInfo rc = client.getRcInfo();
        RemoteConsole console = new RemoteConsole(host, Handshake.hexToBytes(client.getSessionKey()), rc, new RemoteConsole.Callback() {
            @Override
            public void onScreenDimensions(int width, int height) {
                synchronized (LOCK) {
                    screenW = width;
                    screenH = height;
                    screen = new int[width * height];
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
                blocks++;
            }
        });
        console.connect();
        Thread.sleep(2500);
        int[] a = snapshot("build/in2_A.png");
        System.out.println("A 初始 块数=" + blocks);

        // 1) 鼠标移动到 (0.2, 0.2)
        console.sendMouse(0.2f, 0.2f, 0);
        Thread.sleep(1000);
        int[] b = snapshot("build/in2_B.png");
        System.out.println("B 鼠标移动(0.2,0.2) 变化=" + diff(a, b));

        // 2) 点击密码框：按下/抬起 0ms 间隔
        float fx = 0.45f, fy = 0.607f;
        console.sendMouse(fx, fy, 0);
        console.sendMouse(fx, fy, 1);
        console.sendMouse(fx, fy, 0);
        Thread.sleep(1000);
        int[] c = snapshot("build/in2_C.png");
        System.out.println("C 密码框点击(0ms间隔) 变化=" + diff(b, c));

        // 3) 点击密码框：按下/抬起 80ms 间隔
        console.sendMouse(fx, fy, 0);
        console.sendMouse(fx, fy, 1);
        Thread.sleep(80);
        console.sendMouse(fx, fy, 0);
        Thread.sleep(1000);
        int[] d = snapshot("build/in2_D.png");
        System.out.println("D 密码框点击(80ms间隔) 变化=" + diff(c, d));

        // 4) 输入字符 'a'：按下/抬起 0ms 间隔
        console.sendKeys(new int[]{0x04});
        console.sendKeys(new int[]{});
        Thread.sleep(800);
        int[] e = snapshot("build/in2_E.png");
        System.out.println("E 字符a(0ms间隔) 变化=" + diff(d, e));

        // 5) 输入字符 'b'：按下/抬起 80ms 间隔
        console.sendKeys(new int[]{0x05});
        Thread.sleep(80);
        console.sendKeys(new int[]{});
        Thread.sleep(800);
        int[] f = snapshot("build/in2_F.png");
        System.out.println("F 字符b(80ms间隔) 变化=" + diff(e, f));

        // 清理：退格两次
        for (int i = 0; i < 2; i++) {
            console.sendKeys(new int[]{0x2A});
            Thread.sleep(80);
            console.sendKeys(new int[]{});
            Thread.sleep(150);
        }
        Thread.sleep(500);
        snapshot("build/in2_G.png");
        System.out.println("G 清理完成 块数=" + blocks);

        console.close();
        client.logout();
        System.exit(0);
    }

    private static int[] snapshot(String path) throws Exception {
        synchronized (LOCK) {
            if (screen == null) return null;
            int[] copy = screen.clone();
            BufferedImage img = new BufferedImage(screenW, screenH, BufferedImage.TYPE_INT_RGB);
            img.setRGB(0, 0, screenW, screenH, copy, 0, screenW);
            ImageIO.write(img, "png", new File(path));
            return copy;
        }
    }

    private static int diff(int[] a, int[] b) {
        if (a == null || b == null) return -1;
        int n = 0;
        for (int i = 0; i < a.length; i++) if (a[i] != b[i]) n++;
        return n;
    }
}
