import com.iloviewer.core.Handshake;
import com.iloviewer.core.IloClient;
import com.iloviewer.core.RcInfo;
import com.iloviewer.core.RemoteConsole;

import java.awt.image.BufferedImage;
import java.io.File;

import javax.imageio.ImageIO;

/** 桌面端输入验证：连接真实 iLO，发送鼠标移动/单击、Shift 键，比较前后画面变化。 */
public final class InputTest {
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
            public void onState(int state, String message) {
                System.out.println("[state=" + state + "] " + message);
            }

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
        System.out.println("初始块数=" + blocks + " 加密=" + console.getCurrentCipher());
        int[] a = snapshot("build/input_A.png");

        // 1) 鼠标移动
        console.sendMouse(0.25f, 0.25f, 0);
        Thread.sleep(60);
        console.sendMouse(0.30f, 0.30f, 0);
        Thread.sleep(60);
        console.sendMouse(0.35f, 0.35f, 0);
        Thread.sleep(1500);
        int[] b = snapshot("build/input_B.png");
        System.out.println("鼠标移动后 块数=" + blocks + " 画面变化像素=" + diff(a, b));

        // 2) 左键单击
        console.sendMouse(0.5f, 0.5f, 1);
        Thread.sleep(80);
        console.sendMouse(0.5f, 0.5f, 0);
        Thread.sleep(1500);
        int[] c = snapshot("build/input_C.png");
        System.out.println("左键单击后 块数=" + blocks + " 画面变化像素=" + diff(b, c));

        // 3) Shift 键（单独修饰键，不会输入字符）
        console.sendKeys(new int[]{0xE1});
        Thread.sleep(100);
        console.sendKeys(new int[]{});
        Thread.sleep(1200);
        int[] d = snapshot("build/input_D.png");
        System.out.println("Shift 键后 块数=" + blocks + " 画面变化像素=" + diff(c, d));

        // 4) 再移动鼠标看指针
        console.sendMouse(0.7f, 0.6f, 0);
        Thread.sleep(1200);
        int[] e = snapshot("build/input_E.png");
        System.out.println("再次移动鼠标后 块数=" + blocks + " 画面变化像素=" + diff(d, e));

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
