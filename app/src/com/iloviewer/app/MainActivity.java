package com.iloviewer.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.List;

/** 服务器列表：添加/编辑/删除 iLO 服务器，点击进入管理面板。 */
public final class MainActivity extends Activity {
    private ListView listView;
    private TextView emptyView;
    private ServerAdapter adapter;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        listView = (ListView) findViewById(R.id.list);
        emptyView = (TextView) findViewById(R.id.empty);
        adapter = new ServerAdapter();
        listView.setAdapter(adapter);
        listView.setEmptyView(emptyView);

        findViewById(R.id.btnAdd).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showEditDialog(-1);
            }
        });

        listView.setOnItemClickListener(new android.widget.AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(android.widget.AdapterView<?> parent, View view, int position, long id) {
                Intent intent = new Intent(MainActivity.this, ServerActivity.class);
                intent.putExtra("index", position);
                startActivity(intent);
            }
        });

        listView.setOnItemLongClickListener(new android.widget.AdapterView.OnItemLongClickListener() {
            @Override
            public boolean onItemLongClick(android.widget.AdapterView<?> parent, View view, int position, long id) {
                showItemMenu(position);
                return true;
            }
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        adapter.notifyDataSetChanged();
    }

    private void showItemMenu(final int position) {
        final ServerConfig cfg = ConfigStore.get(this, position);
        if (cfg == null) return;
        new AlertDialog.Builder(this)
                .setTitle(cfg.name)
                .setItems(new String[]{"编辑", "删除"}, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        if (which == 0) showEditDialog(position);
                        else confirmDelete(position, cfg.name);
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void confirmDelete(final int position, String name) {
        new AlertDialog.Builder(this)
                .setTitle("删除服务器")
                .setMessage("确定要删除「" + name + "」吗？")
                .setPositiveButton("删除", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        ConfigStore.remove(MainActivity.this, position);
                        adapter.notifyDataSetChanged();
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void showEditDialog(final int index) {
        View content = LayoutInflater.from(this).inflate(R.layout.dialog_server, null);
        final EditText etName = (EditText) content.findViewById(R.id.etName);
        final EditText etHost = (EditText) content.findViewById(R.id.etHost);
        final EditText etPort = (EditText) content.findViewById(R.id.etPort);
        final EditText etUser = (EditText) content.findViewById(R.id.etUser);
        final EditText etPassword = (EditText) content.findViewById(R.id.etPassword);
        final CheckBox cbHttps = (CheckBox) content.findViewById(R.id.cbHttps);

        if (index >= 0) {
            ServerConfig cfg = ConfigStore.get(this, index);
            if (cfg != null) {
                etName.setText(cfg.name);
                etHost.setText(cfg.host);
                etPort.setText(String.valueOf(cfg.port));
                etUser.setText(cfg.user);
                etPassword.setText(cfg.password);
                cbHttps.setChecked(cfg.https);
            }
        }

        final AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(index < 0 ? "添加服务器" : "编辑服务器")
                .setView(content)
                .setPositiveButton("保存", null)
                .setNegativeButton("取消", null)
                .create();
        dialog.setOnShowListener(new DialogInterface.OnShowListener() {
            @Override
            public void onShow(DialogInterface d) {
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        String name = etName.getText().toString().trim();
                        String host = etHost.getText().toString().trim();
                        String user = etUser.getText().toString().trim();
                        String password = etPassword.getText().toString();
                        if (name.isEmpty() || host.isEmpty() || user.isEmpty() || password.isEmpty()) {
                            Toast.makeText(MainActivity.this, "名称、主机、用户名、密码均不能为空", Toast.LENGTH_SHORT).show();
                            return;
                        }
                        int port;
                        try {
                            port = Integer.parseInt(etPort.getText().toString().trim());
                        } catch (NumberFormatException e) {
                            port = -1;
                        }
                        if (port < 1 || port > 65535) {
                            Toast.makeText(MainActivity.this, "端口必须在 1-65535 之间", Toast.LENGTH_SHORT).show();
                            return;
                        }
                        ServerConfig cfg = new ServerConfig();
                        cfg.name = name;
                        cfg.host = host;
                        cfg.port = port;
                        cfg.user = user;
                        cfg.password = password;
                        cfg.https = cbHttps.isChecked();
                        ConfigStore.put(MainActivity.this, index, cfg);
                        adapter.notifyDataSetChanged();
                        dialog.dismiss();
                    }
                });
            }
        });
        dialog.show();
    }

    private final class ServerAdapter extends BaseAdapter {
        @Override
        public int getCount() {
            List<ServerConfig> list = ConfigStore.list(MainActivity.this);
            return list.size();
        }

        @Override
        public Object getItem(int position) {
            return ConfigStore.list(MainActivity.this).get(position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            View v = convertView;
            if (v == null) {
                v = LayoutInflater.from(MainActivity.this).inflate(R.layout.item_server, parent, false);
            }
            ServerConfig cfg = ConfigStore.list(MainActivity.this).get(position);
            ((TextView) v.findViewById(R.id.name)).setText(cfg.name);
            ((TextView) v.findViewById(R.id.host)).setText((cfg.https ? "https://" : "http://") + cfg.host + ":" + cfg.port);
            ((TextView) v.findViewById(R.id.user)).setText("用户：" + cfg.user);
            return v;
        }
    }
}
