package com.iloviewer.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.iloviewer.core.IloClient;
import com.iloviewer.core.Json;

import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** 服务器管理面板：概览、电源控制、风扇、温度，以及进入远程控制台入口。 */
public final class ServerActivity extends Activity {
    private int index;
    private ServerConfig cfg;
    private IloClient client;
    private boolean loggedIn;
    private boolean refreshing;
    private boolean resumed;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private ExecutorService exec;

    private TextView statusView;
    private TextView overviewView;
    private LinearLayout fansBox;
    private LinearLayout tempsBox;

    private final Runnable autoRefresh = new Runnable() {
        @Override
        public void run() {
            refresh();
            if (resumed) ui.postDelayed(this, 15000);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        index = getIntent().getIntExtra("index", -1);
        cfg = ConfigStore.get(this, index);
        if (cfg == null) {
            finish();
            return;
        }
        setContentView(R.layout.activity_server);
        exec = Executors.newSingleThreadExecutor();
        statusView = (TextView) findViewById(R.id.status);
        overviewView = (TextView) findViewById(R.id.overview);
        fansBox = (LinearLayout) findViewById(R.id.fansBox);
        tempsBox = (LinearLayout) findViewById(R.id.tempsBox);
        ((TextView) findViewById(R.id.title)).setText(cfg.name);

        findViewById(R.id.btnBack).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });
        findViewById(R.id.btnRefresh).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                refresh();
            }
        });
        findViewById(R.id.btnConsole).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Intent intent = new Intent(ServerActivity.this, ConsoleActivity.class);
                intent.putExtra("index", index);
                startActivity(intent);
            }
        });
        findViewById(R.id.btnPowerMenu).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showPowerMenu();
            }
        });
    }

    /** 电源操作收进二级菜单：先选具体操作，再二次确认，避免误触 */
    private void showPowerMenu() {
        final String[] labels = {"瞬时按下", "长按电源", "冷启动", "系统复位"};
        final String[] methods = {"press_power_button", "hold_power_button", "system_coldboot", "system_reset"};
        final String[] descs = {
                "相当于按一下电源键（开机/关机/休眠）",
                "按住电源键不放（强制关机）",
                "断电后重新上电（冷启动）",
                "强制重启系统（系统复位）"
        };
        final String[] items = new String[labels.length];
        for (int i = 0; i < labels.length; i++) {
            items[i] = labels[i] + " — " + descs[i];
        }
        new AlertDialog.Builder(this)
                .setTitle("选择电源操作")
                .setItems(items, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        confirmPower(methods[which], labels[which] + "（" + descs[which] + "）");
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    @Override
    protected void onResume() {
        super.onResume();
        resumed = true;
        ui.removeCallbacks(autoRefresh);
        ui.post(autoRefresh);
    }

    @Override
    protected void onPause() {
        super.onPause();
        resumed = false;
        ui.removeCallbacks(autoRefresh);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        ui.removeCallbacksAndMessages(null);
        final IloClient c = client;
        if (exec != null) {
            if (c != null) {
                try {
                    exec.execute(new Runnable() {
                        @Override
                        public void run() {
                            c.logout();
                        }
                    });
                } catch (Exception ignored) {
                }
            }
            exec.shutdown();
        }
    }

    private void confirmPower(final String method, final String label) {
        new AlertDialog.Builder(this)
                .setTitle("确认电源操作")
                .setMessage("确定要对「" + cfg.name + "」执行“" + label + "”吗？\n该操作会影响服务器运行状态。")
                .setPositiveButton("确定", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        doPower(method, label);
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void doPower(final String method, final String label) {
        if (exec == null || exec.isShutdown()) return;
        exec.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    ensureLogin();
                    client.power(method);
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            Toast.makeText(ServerActivity.this, label + " 指令已发送", Toast.LENGTH_SHORT).show();
                        }
                    });
                    refresh();
                } catch (final Exception e) {
                    loggedIn = false;
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            statusView.setText("电源操作失败: " + errorText(e));
                            statusView.setTextColor(getResources().getColor(R.color.danger));
                        }
                    });
                }
            }
        });
    }

    private void ensureLogin() throws IOException {
        if (client == null) client = new IloClient(cfg.host, cfg.port, cfg.https);
        if (!loggedIn) {
            client.login(cfg.user, cfg.password);
            loggedIn = true;
        }
    }

    private void refresh() {
        if (refreshing || exec == null || exec.isShutdown()) return;
        refreshing = true;
        exec.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    Map<String, Object> ov = null, fans = null, temps = null;
                    Exception last = null;
                    for (int attempt = 0; attempt < 2; attempt++) {
                        try {
                            ensureLogin();
                            ov = client.getOverview();
                            fans = client.getFans();
                            temps = client.getTemperatures();
                            last = null;
                            break;
                        } catch (Exception e) {
                            last = e;
                            loggedIn = false;
                            client = null;
                            if (attempt == 0 && errorText(e).contains("403")) continue;
                            break;
                        }
                    }
                    if (last != null) throw last;
                    final Map<String, Object> fov = ov, ffans = fans, ftemps = temps;
                    final String time = new SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(new Date());
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            if (!isFinishing()) render(fov, ffans, ftemps, time);
                        }
                    });
                } catch (final Exception e) {
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            if (isFinishing()) return;
                            statusView.setText("连接失败: " + errorText(e));
                            statusView.setTextColor(getResources().getColor(R.color.danger));
                        }
                    });
                } finally {
                    refreshing = false;
                }
            }
        });
    }

    private static String errorText(Throwable e) {
        String msg = e.getMessage();
        return msg == null || msg.isEmpty() ? e.getClass().getSimpleName() : msg;
    }

    private void render(Map<String, Object> ov, Map<String, Object> fans, Map<String, Object> temps, String time) {
        statusView.setText("已连接 · 最近刷新 " + time);
        statusView.setTextColor(getResources().getColor(R.color.ok));

        StringBuilder sb = new StringBuilder();
        sb.append("产品型号：").append(Json.str(ov.get("product_name"))).append('\n');
        sb.append("序列号：").append(Json.str(ov.get("serial_num")).trim()).append('\n');
        sb.append("iLO 固件：").append(Json.str(ov.get("ilo_fw_version"))).append('\n');
        sb.append("许可证：").append(Json.str(ov.get("license"))).append('\n');
        sb.append("电源状态：").append(powerText(Json.str(ov.get("power")))).append('\n');
        sb.append("系统健康：").append(statusText(Json.str(ov.get("system_health")))).append('\n');
        sb.append("iLO 名称：").append(Json.str(ov.get("ilo_name"))).append('\n');
        sb.append("iLO 地址：").append(Json.str(ov.get("ip_address"))).append('\n');
        sb.append("系统 ROM：").append(Json.str(ov.get("system_rom")));
        overviewView.setText(sb.toString());

        renderFans(fans);
        renderTemps(temps);
    }

    private static String powerText(String p) {
        if ("ON".equalsIgnoreCase(p)) return "开机 (ON)";
        if ("OFF".equalsIgnoreCase(p)) return "关机 (OFF)";
        return p;
    }

    private static String statusText(String s) {
        if (s == null) return "-";
        switch (s) {
            case "OP_STATUS_OK": return "正常";
            case "OP_STATUS_ABSENT": return "未安装";
            case "OP_STATUS_DEGRADED": return "降级";
            case "OP_STATUS_FAILED": return "故障";
            default: return s;
        }
    }

    private int statusColor(String s) {
        if ("OP_STATUS_OK".equals(s)) return getResources().getColor(R.color.ok);
        if ("OP_STATUS_ABSENT".equals(s)) return getResources().getColor(R.color.muted);
        if ("OP_STATUS_FAILED".equals(s)) return getResources().getColor(R.color.danger);
        return getResources().getColor(R.color.warn);
    }

    private void renderFans(Map<String, Object> fans) {
        fansBox.removeAllViews();
        List<Object> list = Json.asList(fans.get("fans"));
        if (list.isEmpty()) {
            fansBox.addView(simpleLine("无风扇数据", getResources().getColor(R.color.muted)));
            return;
        }
        for (Object o : list) {
            Map<String, Object> f = Json.asMap(o);
            String unit = Json.str(f.get("speed_unit"));
            if ("Percentage".equalsIgnoreCase(unit)) unit = "%";
            String status = Json.str(f.get("status"));
            String line = Json.str(f.get("label")) + "  ·  " + Json.str(f.get("location"))
                    + "  ·  " + Json.str(f.get("speed")) + unit + "  ·  " + statusText(status);
            TextView tv = simpleLine(line, statusColor(status));
            tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
            fansBox.addView(tv);
        }
    }

    private void renderTemps(Map<String, Object> temps) {
        tempsBox.removeAllViews();
        List<Object> list = Json.asList(temps.get("temperature"));
        if (list.isEmpty()) {
            tempsBox.addView(simpleLine("无温度数据", getResources().getColor(R.color.muted)));
            return;
        }
        float density = getResources().getDisplayMetrics().density;
        for (Object o : list) {
            Map<String, Object> t = Json.asMap(o);
            String status = Json.str(t.get("status"));
            int color = statusColor(status);
            int reading = Json.integer(t.get("currentreading"), 0);
            int caution = Json.integer(t.get("caution"), 0);
            int critical = Json.integer(t.get("critical"), 0);

            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setPadding(0, (int) (5 * density), 0, (int) (5 * density));

            LinearLayout left = new LinearLayout(this);
            left.setOrientation(LinearLayout.VERTICAL);
            left.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            TextView name = new TextView(this);
            name.setText(Json.str(t.get("label")));
            name.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
            name.setTextColor(getResources().getColor(R.color.text));
            left.addView(name);
            TextView detail = new TextView(this);
            detail.setText(Json.str(t.get("location")) + " · 警告 " + caution + "°C · 临界 " + critical + "°C · " + statusText(status));
            detail.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
            detail.setTextColor(getResources().getColor(R.color.muted));
            left.addView(detail);
            row.addView(left);

            TextView value = new TextView(this);
            value.setText(reading + " °C");
            value.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
            value.setTextColor(color);
            value.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
            row.addView(value);
            tempsBox.addView(row);
        }
    }

    private TextView simpleLine(String text, int color) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(color);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        tv.setPadding(0, (int) (5 * getResources().getDisplayMetrics().density), 0, (int) (5 * getResources().getDisplayMetrics().density));
        return tv;
    }
}
