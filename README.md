# iLOViewer 安卓版（HPE iLO 服务器管理与远程控制台）

参考 Windows 版 `iLOViewer`（C# WinForms）实现的一款安卓应用：管理 HPE ProLiant 服务器的 iLO，
查看概览/风扇/温度、控制电源，并内置可直接使用的远程控制台（KVM）。

成品 APK：`dist/iLOViewer-android.apk`（约 0.12 MB，已签名，minSdk 21 / targetSdk 34，当前版本 1.0.4）

---

## 一、参考项目与开源来源

| 来源 | 用途 |
| --- | --- |
| `tonyshaoxu/iLOViewer`（GitHub，C#） | 参考项目。功能为：`/json/login_session` 登录、`/json/overview`、`/json/health_fans`、`/json/health_temperature` 展示、`/json/host_power` 电源控制、调用 `IRC.exe` 打开远程控制台 |
| `mildsunrise/ilo-protocol`（GitHub，TypeScript，AGPL-3.0） | 开源实现的 HPE iLO 4 远程控制台协议（握手、RC4/AES-OFB 加密、DVC 视频解码、键盘/鼠标/电源指令）。本项目的核心协议层 `app/src/com/iloviewer/core/*` 是对它的逐行 Java 移植 |

> 参考项目只负责调用惠普闭源的 `IRC.exe` 打开控制台，而 `ilo-protocol` 完整还原了 iLO 4 的远程控制台协议，
> 因此安卓端直接原生实现了协议，不依赖任何闭源组件。

## 二、功能对照

| 参考项目（Windows） | 安卓版 |
| --- | --- |
| 服务器列表（`Config.json`） | 服务器列表，本地持久化（添加/编辑/删除，支持 HTTPS/HTTP、自定义端口） |
| 登录并展示 overview / 风扇 / 温度 | 管理面板展示系统概览、风扇转速、全部温度传感器（含警告/临界值），15 秒自动刷新 |
| 电源按钮：瞬时按下、长按、冷启动、系统复位 | 收进「电源控制…」二级菜单：先选择具体操作，再二次确认；远程控制台工具栏「电源」同样是二级菜单 |
| 启动 `IRC.exe` 远程控制台 | 内置原生 KVM 远程控制台（视频解码 + 触摸鼠标 + 键盘/功能键栏 + 软键盘输入） |

## 三、安卓端功能说明

- **服务器列表**：首次使用点击「添加服务器」，填写名称、主机、端口（默认 443）、用户名、密码、是否 HTTPS。
- **管理面板**：系统概览（型号、序列号、iLO 固件、许可证、电源状态、健康状态）、电源控制（二级菜单 + 二次确认，防误触）、风扇、温度。
- **远程控制台（KVM）**（交互参考 Microsoft Remote Desktop 安卓版）
  - 画面：实时解码 iLO 视频流（DVC 协议），自动适配顶部工具栏以下的区域；支持**双指捏合缩放（1x–5x）与双指拖动平移**，「适应」按钮恢复全屏适配。
  - **指针模式（默认）**：像笔记本触控板——单指在屏幕上滑动即可相对移动远程鼠标指针（不用把手指压在小小的目标上）；
    轻点 = 左键单击；长按或双指轻点 = 右键单击；双击后不抬起并拖动 = 按住左键拖动；工具栏「右键」按钮也可直接右键。
  - **触摸模式**：点哪点哪（绝对坐标），轻点 = 左键，拖动 = 左键拖动，长按/双指轻点 = 右键。顶部「模式」按钮可在两种模式间切换。
  - 键盘：外接键盘直接输入（含修饰键）；「功能键」栏提供 Esc/Tab/Ctrl/Alt/Shift/Win/Del/Enter/方向键/Home/End/PgUp/PgDn/Ins/Caps/F1-F12/PrtSc/Pause（Ctrl/Alt/Shift/Win 为粘滞开关）；
    「键盘」按钮直接弹出系统软键盘输入英文、数字、符号（无可见输入框，字符自动发送到服务器，不支持中文）。
  - 工具栏：退出、重同步画面、电源菜单、模式切换、适应屏幕、右键、功能键栏、软键盘、状态提示。
  - 会话被占用时可选择「共享会话」或「抢占会话」。
- **关于 HTTPS 证书**：iLO 默认使用自签名证书，应用与参考项目一样忽略证书校验（仅适用于内网可信环境）。

## 四、目录结构

```
app/
  AndroidManifest.xml
  res/                         布局、颜色、样式、图标
  src/com/iloviewer/core/      纯 Java 协议层（不依赖 Android，可桌面 JVM 直接测试）
    Json.java                  极简 JSON 解析
    IloClient.java             iLO JSON 接口（登录/概览/风扇/温度/电源/rc_info）
    RcInfo.java                rc_info 响应模型
    Handshake.java             TCP 握手协商（会话密钥、忙时共享/抢占）
    Telnet.java                DVC 外层协议 + RC4 / AES-128-OFB / AES-256-OFB 流加密
    DvcDecoder.java            视频流状态机（像素块解码）
    BitQueue.java / PixelCache.java
    RemoteConsole.java         远程控制台会话编排（连接、读线程、指令发送）
    Command.java               键盘/鼠标/电源指令编码
  src/com/iloviewer/app/       安卓界面层
    MainActivity.java          服务器列表
    ServerActivity.java        管理面板
    ConsoleActivity.java       远程控制台
    ConsoleView.java           画面渲染与触摸手势
    Hid.java                   Android 按键/字符 → USB HID 键码映射
    ServerConfig.java / ConfigStore.java
test/
  TestConsole.java             桌面端协议实测程序（连接真实 iLO 并保存截图）
  HidTest.java                 HID 键码映射校验
build.py                       一键构建脚本（aapt2 → javac → d8 → zipalign → apksigner）
tools/                         本机构建工具（JDK 17、Android build-tools 34、platform 34）
dist/iLOViewer-android.apk     成品 APK
```

## 五、构建方法

环境：Windows + Python 3（无需安装 Android Studio / Gradle）。`tools/` 下已备好：
- `jdk-17.0.21.1+2`（Microsoft OpenJDK 17）
- `android-14`（Android build-tools 34.0.0：aapt2、d8、zipalign、apksigner）
- `android-34-ext12`（platform 34 的 `android.jar`）

```bash
python build.py
```

脚本依次执行：`aapt2 compile/link` → `javac --release 8` → `d8` → 打包 → `zipalign` → `apksigner` 签名 → 校验，
输出 `dist/iLOViewer-android.apk`。签名密钥库为 `build/iloviewer.keystore`（口令 `iloviewer123`，仅供测试；如需正式分发请替换为自己的密钥）。

安装：将 APK 传到安卓设备（Android 5.0 及以上）点击安装，或用 `adb install dist/iLOViewer-android.apk`。

## 六、已完成的验证

1. **核心协议对真实设备实测通过**（`test/TestConsole.java`，桌面 JVM）
   - 目标：一台 HPE ProLiant 服务器（iLO 4，固件 2.55，与 `ilo-protocol` 支持的版本一致；iLO Advanced 许可）
   - 结果：登录成功 → `rc_info` 协商成功 → 握手成功 → 收到 1024×768 视频流，6 秒内解码 3072 个像素块，
     服务器协商的视频加密算法为 RC4（编号 1），解码截图正确显示服务器 Windows 锁屏画面
   - REST 接口：`login_session`、`overview`、`health_fans`、`health_temperature`、`rc_info` 均返回并解析正确
2. **HID 键码映射**：`HidTest` 校验字母、数字、功能键、修饰键、符号及键盘/鼠标报告字节全部通过
3. **APK 产物**：`apksigner verify` 通过（v1/v2/v3 签名），`zipalign -c 4` 通过，`aapt2 dump badging` 信息正常
   - 注意：`targetSdk 34` 时 Android 11+ 强制要求 `resources.arsc` 未压缩（STORED）且 4 字节对齐，打包脚本已保留 aapt2 的原始压缩方式（否则安装报 `INSTALL_PARSE_FAILED_RESOURCES_ARSC_COMPRESSED` / 解析包错误）

> 说明：核心协议（登录、握手、加密、视频解码、鼠标/键盘输入）已在桌面 JVM 上对真实 iLO 4 验证；
> 安卓端 APK 已在真机安装并实测通过（服务器列表、监控面板、电源控制、远程控制台画面与键鼠操作均可用）。

## 版本记录

- **1.0.4**：管理面板的四个电源按钮收进「电源控制…」二级菜单（先选操作、再二次确认），避免误触；控制台工具栏「电源」保持二级菜单。
- **1.0.3**：清理「添加服务器」弹窗中的示例占位文字（不再包含任何具体主机/用户名示例），更新说明文档；真机实测通过。
- **1.0.2**：按 Microsoft Remote Desktop 安卓版的交互重做控制台输入。
  - 新增「指针模式」（触控板式相对移动，滑动移动指针、轻点左键、长按/双指轻点右键、双击后拖动拖拽），适合小屏精确操作；
    原绝对坐标操作保留为「触摸模式」，「模式」按钮可切换。
  - 新增双指捏合缩放（1x–5x）与双指平移、「适应」按钮复位缩放；画面适配避开顶部工具栏。
  - 软键盘改为隐藏输入控件捕获（无可见输入框），字符直接发送；「右键」按钮可随时发送右键。
  - 鼠标报告同时携带绝对坐标与相对位移（byte6/byte7），与 HP 官方客户端格式一致。
- **1.0.1**：修复远程控制台无法操作（无鼠标指针、点击/输入无效）的问题。
  原因：触摸/键盘回调在 Android 主线程直接调用 `SocketOutputStream.write()`，系统抛出 `NetworkOnMainThreadException`，
  且被发送方法里的 `catch (Exception ignored)` 静默吞掉，导致视频正常但输入指令从未发出。
  修复：`RemoteConsole` 增加独立的发送线程与指令队列（所有写 Socket 的操作都在后台线程执行），
  发送异常通过回调显示到界面；软键盘弹出增加延迟兼容；长按右键阈值调整为 700ms。
  同时桌面端 `test/InputTest.java` / `test/InputTest2.java` 已对真实 iLO 4 验证鼠标移动、左键单击、字符输入均生效。

## 七、已知限制

- 仅支持 iLO 4（Gen8/Gen9，协议 1.1）的远程控制台；iLO 5 的 HTML5 控制台、iLO 3 的老协议未适配。
- 虚拟介质（挂载 ISO/软驱）未实现。
- 视频加密按协议支持 RC4 / AES-128-OFB / AES-256-OFB，实测设备协商为 RC4；AES 路径代码与 `ilo-protocol` 一致但未在真实设备上触发。
- 控制台暂不支持滚轮/中键专用手势（中键位已在协议层保留）。
- 软键盘仅发送 ASCII 字符。

## 八、许可

核心协议层移植自 `mildsunrise/ilo-protocol`（AGPL-3.0），整体按 AGPL-3.0 发布；参考项目 `tonyshaoxu/iLOViewer` 仅作功能参考。
