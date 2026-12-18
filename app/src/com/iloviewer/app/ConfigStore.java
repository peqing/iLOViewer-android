package com.iloviewer.app;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;

import java.util.ArrayList;
import java.util.List;

/** 服务器配置的本地持久化（SharedPreferences 中保存 JSON 数组）。 */
public final class ConfigStore {
    private static final String PREFS = "ilo_viewer";
    private static final String KEY = "servers";
    private static ArrayList<ServerConfig> servers;

    private ConfigStore() {
    }

    private static void ensureLoaded(Context ctx) {
        if (servers != null) return;
        servers = new ArrayList<ServerConfig>();
        SharedPreferences sp = ctx.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String s = sp.getString(KEY, null);
        if (s != null) {
            try {
                JSONArray arr = new JSONArray(s);
                for (int i = 0; i < arr.length(); i++) {
                    servers.add(ServerConfig.fromJson(arr.getJSONObject(i)));
                }
            } catch (Exception ignored) {
            }
        }
    }

    private static void persist(Context ctx) {
        try {
            JSONArray arr = new JSONArray();
            for (ServerConfig c : servers) arr.put(c.toJson());
            ctx.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    .edit().putString(KEY, arr.toString()).apply();
        } catch (Exception ignored) {
        }
    }

    public static synchronized List<ServerConfig> list(Context ctx) {
        ensureLoaded(ctx);
        return servers;
    }

    public static synchronized ServerConfig get(Context ctx, int index) {
        ensureLoaded(ctx);
        if (index < 0 || index >= servers.size()) return null;
        return servers.get(index);
    }

    public static synchronized void put(Context ctx, int index, ServerConfig cfg) {
        ensureLoaded(ctx);
        if (index < 0 || index >= servers.size()) servers.add(cfg);
        else servers.set(index, cfg);
        persist(ctx);
    }

    public static synchronized void remove(Context ctx, int index) {
        ensureLoaded(ctx);
        if (index >= 0 && index < servers.size()) {
            servers.remove(index);
            persist(ctx);
        }
    }
}
