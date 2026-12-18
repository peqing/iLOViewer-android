package com.iloviewer.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.iloviewer.core.Command;
import com.iloviewer.core.Handshake;
import com.iloviewer.core.IloClient;
import com.iloviewer.core.RcInfo;
import com.iloviewer.core.RemoteConsole;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/** 远程控制台（KVM）：显示 iLO 视频流，支持触摸鼠标、软键盘/功能键栏和电源控制。 */
public final class ConsoleActivity extends Activity implements ConsoleView.MouseListener {
    private ServerConfig cfg;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private ExecutorService exec;
    private volatile IloClient client;
    private volatile RemoteConsole console;
    private volatile boolean closed;

    private ConsoleView consoleView;
    private TextView statusView;
    private EditText imeInput;
    private LinearLayout keysPanel;
    private LinearLayout keysRow1;
    private LinearLayout keysRow2;
    private TextView btnKeys;
    private TextView btnIme;
    private TextView btnMode;

    private boolean keysVisible;
    private boolean imeVisible;
    private int stickyMods;
    private final LinkedHashSet<Integer> hwPressed = new LinkedHashSet<Integer>();
    private final Map<TextView, Integer> modButtons = new HashMap<TextView, Integer>();
    private boolean suppressImeWatcher;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        int index = getIntent().getIntExtra("index", -1);
        cfg = ConfigStore.get(this, index);
        if (cfg == null) {
            finish();
            return;
        }
        getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        setContentView(R.layout.activity_console);

        consoleView = (ConsoleView) findViewById(R.id.consoleView);
        statusView = (TextView) findViewById(R.id.consoleStatus);
        imeInput = (EditText) findViewById(R.id.imeInput);
        keysPanel = (LinearLayout) findViewById(R.id.keysPanel);
        keysRow1 = (LinearLayout) findViewById(R.id.keysRow1);
        keysRow2 = (LinearLayout) findViewById(R.id.keysRow2);
        btnKeys = (TextView) findViewById(R.id.btnKeys);
        btnIme = (TextView) findViewById(R.id.btnIme);
        btnMode = (TextView) findViewById(R.id.btnMode);
        consoleView.setMouseListener(this);

        // 画面适配时避开顶部工具栏
        final View topBar = findViewById(R.id.topBarContainer);
        topBar.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override
            public void onLayoutChange(View v, int l, int t, int r, int b, int ol, int ot, int or, int ob) {
                consoleView.setTopInset(b - t);
            }
        });

        findViewById(R.id.btnClose).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                closeAndFinish();
            }
        });
        findViewById(R.id.btnResync).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                RemoteConsole c = console;
                if (c != null) {
                    c.requestResync();
                    toast("已请求重新同步画面");
                }
            }
        });
        findViewById(R.id.btnPower).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showPowerMenu();
            }
        });
        btnMode.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                int next = consoleView.getInputMode() == ConsoleView.MODE_POINTER
                        ? ConsoleView.MODE_TOUCH : ConsoleView.MODE_POINTER;
                consoleView.setInputMode(next);
                updateModeButton();
                toast(next == ConsoleView.MODE_POINTER
                        ? "指针模式：滑动移动指针，轻点=左键"
                        : "触摸模式：点哪点哪（绝对坐标）");
            }
        });
        findViewById(R.id.btnFit).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                consoleView.resetZoom();
                toast("已恢复适应屏幕");
            }
        });
        findViewById(R.id.btnRight).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                consoleView.rightClick();
                toast("已发送右键");
            }
        });
        btnKeys.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                toggleKeys();
            }
        });
        btnIme.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                toggleIme();
            }
        });
        updateModeButton();

        buildKeysPanel();
        setupImeInput();
        connect();
    }

    private void updateModeButton() {
        btnMode.setText(consoleView.getInputMode() == ConsoleView.MODE_POINTER ? "模式:指针" : "模式:触摸");
    }

    // ---------------------------------------------------------------- 连接

    private void connect() {
        exec = Executors.newSingleThreadExecutor();
        exec.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    postStatus("正在登录...");
                    postMessage("正在登录 iLO...");
                    final IloClient c = new IloClient(cfg.host, cfg.port, cfg.https);
                    client = c;
                    c.login(cfg.user, cfg.password);
                    final RcInfo rc = c.getRcInfo();
                    byte[] key = Handshake.hexToBytes(c.getSessionKey());
                    final RemoteConsole rcConsole = new RemoteConsole(cfg.host, key, rc, new RemoteConsole.Callback() {
                        @Override
                        public void onState(final int state, final String message) {
                            ui.post(new Runnable() {
                                @Override
                                public void run() {
                                    handleState(state, message);
                                }
                            });
                        }

                        @Override
                        public void onScreenDimensions(final int width, final int height) {
                            ui.post(new Runnable() {
                                @Override
                                public void run() {
                                    consoleView.setScreenSize(width, height);
                                    if (!closed) statusView.setText(width + "×" + height + " · 已连接");
                                }
                            });
                        }

                        @Override
                        public void onRenderBlock(int[] block, int x, int y, int width, int height) {
                            consoleView.submitBlock(block, x, y, width, height);
                        }

                        @Override
                        public void onClearScreen() {
                            consoleView.clearScreen();
                        }

                        @Override
                        public void onPowerStatus(final boolean hasPower) {
                            ui.post(new Runnable() {
                                @Override
                                public void run() {
                                    toast(hasPower ? "服务器电源状态：开机" : "服务器电源状态：关机");
                                }
                            });
                        }

                        @Override
                        public void onVideoLost() {
                            ui.post(new Runnable() {
                                @Override
                                public void run() {
                                    consoleView.clearScreen();
                                    consoleView.showMessage("无视频信号");
                                    statusView.setText("无视频信号");
                                }
                            });
                        }

                        @Override
                        public void onSeize() {
                            ui.post(new Runnable() {
                                @Override
                                public void run() {
                                    toast("控制台会话已被其他用户抢占");
                                }
                            });
                        }

                        @Override
                        public void onError(final String message) {
                            ui.post(new Runnable() {
                                @Override
                                public void run() {
                                    if (!closed) {
                                        statusView.setText(message);
                                        toast(message);
                                    }
                                }
                            });
                        }
                    });
                    rcConsole.setBusyHandler(new Handshake.BusyHandler() {
                        @Override
                        public int onBusy() {
                            return askBusyDecision();
                        }
                    });
                    console = rcConsole;
                    rcConsole.connect();
                } catch (final Exception e) {
                    if (closed) return;
                    final String msg = e.getMessage() == null || e.getMessage().isEmpty() ? e.toString() : e.getMessage();
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            statusView.setText("连接失败");
                            consoleView.showMessage("连接失败：" + msg + "\n点击「退出」返回");
                        }
                    });
                }
            }
        });
    }

    private void handleState(int state, String message) {
        if (closed) return;
        switch (state) {
            case RemoteConsole.STATE_CONNECTING:
            case RemoteConsole.STATE_NEGOTIATING:
                statusView.setText(message);
                consoleView.showMessage(message);
                break;
            case RemoteConsole.STATE_CONNECTED:
                statusView.setText("已连接");
                break;
            case RemoteConsole.STATE_DISCONNECTED:
            case RemoteConsole.STATE_ERROR:
                statusView.setText(message);
                if (state == RemoteConsole.STATE_ERROR) {
                    consoleView.showMessage(message + "\n点击「退出」返回");
                } else {
                    consoleView.showMessage("连接已断开\n点击「退出」返回");
                }
                break;
            default:
                break;
        }
    }

    private int askBusyDecision() {
        final CountDownLatch latch = new CountDownLatch(1);
        final int[] result = new int[]{Handshake.BUSY_DISCONNECT};
        ui.post(new Runnable() {
            @Override
            public void run() {
                if (closed || isFinishing()) {
                    latch.countDown();
                    return;
                }
                new AlertDialog.Builder(ConsoleActivity.this)
                        .setTitle("远程控制台被占用")
                        .setMessage("已有其他用户打开了该服务器的远程控制台。\n可以共享会话，或抢占会话（会断开对方连接）。")
                        .setPositiveButton("共享会话", new DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(DialogInterface dialog, int which) {
                                result[0] = Handshake.BUSY_SHARE;
                                latch.countDown();
                            }
                        })
                        .setNegativeButton("抢占会话", new DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(DialogInterface dialog, int which) {
                                result[0] = Handshake.BUSY_SEIZE;
                                latch.countDown();
                            }
                        })
                        .setNeutralButton("取消", new DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(DialogInterface dialog, int which) {
                                result[0] = Handshake.BUSY_DISCONNECT;
                                latch.countDown();
                            }
                        })
                        .setCancelable(false)
                        .show();
            }
        });
        try {
            latch.await(60, TimeUnit.SECONDS);
        } catch (InterruptedException ignored) {
        }
        return result[0];
    }

    private void postStatus(final String text) {
        ui.post(new Runnable() {
            @Override
            public void run() {
                if (!closed) statusView.setText(text);
            }
        });
    }

    private void postMessage(final String text) {
        ui.post(new Runnable() {
            @Override
            public void run() {
                if (!closed) consoleView.showMessage(text);
            }
        });
    }

    // ---------------------------------------------------------------- 鼠标

    @Override
    public void onMouse(float nx, float ny, int dx, int dy, int buttons) {
        RemoteConsole c = console;
        if (c != null) c.sendMouse(nx, ny, dx, dy, buttons);
    }

    // ---------------------------------------------------------------- 键盘

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        int action = event.getAction();
        if ((action == KeyEvent.ACTION_DOWN || action == KeyEvent.ACTION_UP) && event.getDevice() != null) {
            int hid = Hid.keyCodeToHid(event.getKeyCode());
            if (hid != 0) {
                if (action == KeyEvent.ACTION_DOWN) {
                    if (event.getRepeatCount() == 0) hwPressed.add(hid);
                } else {
                    hwPressed.remove(hid);
                }
                sendKeyboardState();
                return true;
            }
        }
        return super.dispatchKeyEvent(event);
    }

    private void sendKeyboardState() {
        RemoteConsole c = console;
        if (c == null) return;
        int mods = stickyMods;
        List<Integer> normal = new ArrayList<Integer>();
        for (int hid : hwPressed) {
            int bit = Hid.modifierBit(hid);
            if (bit != 0) mods |= bit;
            else normal.add(hid);
        }
        List<Integer> codes = modCodes(mods);
        int count = Math.min(6, normal.size());
        for (int i = normal.size() - count; i < normal.size(); i++) codes.add(normal.get(i));
        c.sendKeys(toIntArray(codes));
    }

    private static List<Integer> modCodes(int mods) {
        List<Integer> codes = new ArrayList<Integer>();
        for (int i = 0; i < 8; i++) {
            if ((mods & (1 << i)) != 0) codes.add(0xE0 + i);
        }
        return codes;
    }

    private static int[] toIntArray(List<Integer> list) {
        int[] arr = new int[list.size()];
        for (int i = 0; i < arr.length; i++) arr[i] = list.get(i);
        return arr;
    }

    private void tapHid(int hid) {
        RemoteConsole c = console;
        if (c == null) return;
        List<Integer> down = modCodes(stickyMods);
        down.add(hid);
        c.sendKeys(toIntArray(down));
        c.sendKeys(toIntArray(modCodes(stickyMods)));
    }

    private void sendChar(char ch) {
        RemoteConsole c = console;
        if (c == null) return;
        int[] m = Hid.charToHid(ch);
        if (m == null) return;
        List<Integer> down = modCodes(stickyMods | m[0]);
        down.add(m[1]);
        c.sendKeys(toIntArray(down));
        c.sendKeys(toIntArray(modCodes(stickyMods)));
    }

    private void buildKeysPanel() {
        addKey(keysRow1, "Esc", 0x29);
        addKey(keysRow1, "Tab", 0x2B);
        addModKey(keysRow1, "Ctrl", Hid.MOD_LCTRL);
        addModKey(keysRow1, "Alt", Hid.MOD_LALT);
        addModKey(keysRow1, "Shift", Hid.MOD_LSHIFT);
        addModKey(keysRow1, "Win", Hid.MOD_LGUI);
        addKey(keysRow1, "Del", 0x4C);
        addKey(keysRow1, "⌫", 0x2A);
        addKey(keysRow1, "Enter", 0x28);
        addKey(keysRow1, "←", 0x50);
        addKey(keysRow1, "↑", 0x52);
        addKey(keysRow1, "↓", 0x51);
        addKey(keysRow1, "→", 0x4F);
        addKey(keysRow1, "Home", 0x4A);
        addKey(keysRow1, "End", 0x4D);
        addKey(keysRow1, "PgUp", 0x4B);
        addKey(keysRow1, "PgDn", 0x4E);
        addKey(keysRow1, "Ins", 0x49);
        addKey(keysRow1, "Caps", 0x39);
        for (int i = 1; i <= 12; i++) {
            addKey(keysRow2, "F" + i, 0x3A + (i - 1));
        }
        addKey(keysRow2, "PrtSc", 0x46);
        addKey(keysRow2, "Pause", 0x48);
    }

    private TextView makeBarKey(String label) {
        TextView tv = new TextView(this);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, (int) (34 * getResources().getDisplayMetrics().density));
        lp.rightMargin = (int) (4 * getResources().getDisplayMetrics().density);
        tv.setLayoutParams(lp);
        tv.setBackgroundResource(R.drawable.btn_bar);
        tv.setText(label);
        tv.setTextColor(0xFFFFFFFF);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        tv.setGravity(Gravity.CENTER);
        tv.setPadding((int) (10 * getResources().getDisplayMetrics().density), 0, (int) (10 * getResources().getDisplayMetrics().density), 0);
        tv.setClickable(true);
        tv.setFocusable(true);
        return tv;
    }

    private void addKey(LinearLayout row, String label, final int hid) {
        TextView tv = makeBarKey(label);
        tv.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                tapHid(hid);
            }
        });
        row.addView(tv);
    }

    private void addModKey(LinearLayout row, String label, final int bit) {
        final TextView tv = makeBarKey(label);
        modButtons.put(tv, bit);
        tv.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                stickyMods ^= bit;
                tv.setBackgroundResource((stickyMods & bit) != 0 ? R.drawable.btn_bar_active : R.drawable.btn_bar);
                sendKeyboardState();
            }
        });
        row.addView(tv);
    }

    private void toggleKeys() {
        keysVisible = !keysVisible;
        keysPanel.setVisibility(keysVisible ? View.VISIBLE : View.GONE);
        btnKeys.setBackgroundResource(keysVisible ? R.drawable.btn_bar_active : R.drawable.btn_bar);
    }

    private void toggleIme() {
        imeVisible = !imeVisible;
        btnIme.setBackgroundResource(imeVisible ? R.drawable.btn_bar_active : R.drawable.btn_bar);
        final InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (imeVisible) {
            imeInput.requestFocus();
            // 部分机型在控件刚获得焦点时立即 showSoftInput 无效，延迟一点再弹
            imeInput.postDelayed(new Runnable() {
                @Override
                public void run() {
                    if (imeVisible && imm != null) {
                        imm.showSoftInput(imeInput, InputMethodManager.SHOW_IMPLICIT);
                    }
                }
            }, 120);
        } else {
            if (imm != null) imm.hideSoftInputFromWindow(imeInput.getWindowToken(), 0);
            imeInput.clearFocus();
        }
    }

    private void setupImeInput() {
        imeInput.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                if (suppressImeWatcher) return;
                if (s.length() == 0) return;
                String text = s.toString();
                suppressImeWatcher = true;
                s.clear();
                suppressImeWatcher = false;
                for (int i = 0; i < text.length(); i++) {
                    sendChar(text.charAt(i));
                }
            }
        });
        imeInput.setOnKeyListener(new View.OnKeyListener() {
            @Override
            public boolean onKey(View v, int keyCode, KeyEvent event) {
                if (event.getAction() == KeyEvent.ACTION_DOWN) {
                    if (keyCode == KeyEvent.KEYCODE_DEL) {
                        tapHid(0x2A);
                        return true;
                    }
                    if (keyCode == KeyEvent.KEYCODE_ENTER) {
                        tapHid(0x28);
                        return true;
                    }
                }
                return false;
            }
        });
        imeInput.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            @Override
            public boolean onEditorAction(TextView v, int actionId, KeyEvent event) {
                if (actionId == EditorInfo.IME_ACTION_DONE || actionId == EditorInfo.IME_ACTION_SEND
                        || actionId == EditorInfo.IME_ACTION_GO || actionId == EditorInfo.IME_ACTION_NEXT) {
                    tapHid(0x28);
                    return true;
                }
                return false;
            }
        });
    }

    // ---------------------------------------------------------------- 电源菜单

    private void showPowerMenu() {
        final String[] labels = {"瞬时按下", "长按电源", "冷启动", "系统复位"};
        final int[] cmds = {Command.POWER_MOMENTARY_PRESS, Command.POWER_PRESS_AND_HOLD,
                Command.POWER_CYCLE, Command.POWER_SYSTEM_RESET};
        new AlertDialog.Builder(this)
                .setTitle("电源控制")
                .setItems(labels, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        final int cmd = cmds[which];
                        final String label = labels[which];
                        new AlertDialog.Builder(ConsoleActivity.this)
                                .setTitle("确认电源操作")
                                .setMessage("确定要执行“" + label + "”吗？")
                                .setPositiveButton("确定", new DialogInterface.OnClickListener() {
                                    @Override
                                    public void onClick(DialogInterface d, int w) {
                                        RemoteConsole c = console;
                                        if (c != null) {
                                            c.pressPower(cmd);
                                            toast(label + " 指令已发送");
                                        }
                                    }
                                })
                                .setNegativeButton("取消", null)
                                .show();
                    }
                })
                .show();
    }

    private void toast(String text) {
        Toast.makeText(this, text, Toast.LENGTH_SHORT).show();
    }

    // ---------------------------------------------------------------- 生命周期

    @Override
    public void onBackPressed() {
        closeAndFinish();
    }

    private void closeAndFinish() {
        closed = true;
        RemoteConsole c = console;
        if (c != null) c.close();
        logoutAsync();
        finish();
    }

    private void logoutAsync() {
        final IloClient c = client;
        if (c == null) return;
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                c.logout();
            }
        }, "ilo-logout");
        t.setDaemon(true);
        t.start();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        closed = true;
        RemoteConsole c = console;
        if (c != null) c.close();
        logoutAsync();
        ui.removeCallbacksAndMessages(null);
        if (exec != null) exec.shutdownNow();
    }
}
