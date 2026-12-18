import com.iloviewer.app.Hid;
import com.iloviewer.core.Command;

/** 桌面端校验 HID 键码映射与报告编码（android.view.KeyEvent 常量已在编译期内联）。 */
public final class HidTest {
    public static void main(String[] args) {
        // KeyEvent 常量：A=29, Z=54, 0=7, 1=8, 9=16, ENTER=66, DEL=67, ESCAPE=111, F1=131, F12=142,
        // SHIFT_LEFT=59, CTRL_LEFT=113, DPAD_UP=19
        check("A", Hid.keyCodeToHid(29), 0x04);
        check("Z", Hid.keyCodeToHid(54), 0x1D);
        check("0", Hid.keyCodeToHid(7), 0x27);
        check("1", Hid.keyCodeToHid(8), 0x1E);
        check("9", Hid.keyCodeToHid(16), 0x26);
        check("ENTER", Hid.keyCodeToHid(66), 0x28);
        check("DEL", Hid.keyCodeToHid(67), 0x2A);
        check("ESCAPE", Hid.keyCodeToHid(111), 0x29);
        check("F1", Hid.keyCodeToHid(131), 0x3A);
        check("F12", Hid.keyCodeToHid(142), 0x45);
        check("SHIFT_LEFT", Hid.keyCodeToHid(59), 0xE1);
        check("CTRL_LEFT", Hid.keyCodeToHid(113), 0xE0);
        check("DPAD_UP", Hid.keyCodeToHid(19), 0x52);

        check("char 'a'", Hid.charToHid('a')[1], 0x04);
        check("char 'A' shift", Hid.charToHid('A')[0], Hid.MOD_LSHIFT);
        check("char '!' shift", Hid.charToHid('!')[0], Hid.MOD_LSHIFT);
        check("char '!' hid", Hid.charToHid('!')[1], 0x1E);
        check("char '?' hid", Hid.charToHid('?')[1], 0x38);
        check("char '\\n'", Hid.charToHid('\n')[1], 0x28);
        System.out.println("char '中' -> " + Hid.charToHid('中'));

        // 报告字节校验：Shift + a
        byte[] report = Command.keyboard(new int[]{0xE1, 0x04});
        System.out.println("Shift+a 报告: " + hex(report));
        byte[] mouse = Command.mouse(1.0f, 0.0f, 2);
        System.out.println("鼠标(1,0,右键) 报告: " + hex(mouse));
        System.out.println("HID 映射测试通过");
    }

    private static void check(String name, int actual, int expected) {
        if (actual != expected) throw new AssertionError(name + " 期望 " + expected + " 实际 " + actual);
        System.out.println("OK " + name + " = " + actual);
    }

    private static String hex(byte[] b) {
        StringBuilder sb = new StringBuilder();
        for (byte x : b) sb.append(String.format("%02x ", x & 0xFF));
        return sb.toString().trim();
    }
}
