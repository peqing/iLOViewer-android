package com.iloviewer.app;

import org.json.JSONObject;

/** 单台 iLO 服务器的连接配置（对应参考项目 Config.json 中的 Servers 项）。 */
public final class ServerConfig {
    public String name = "";
    public boolean https = true;
    public String host = "";
    public int port = 443;
    public String user = "";
    public String password = "";

    public String address() {
        return host + ":" + port;
    }

    public JSONObject toJson() {
        try {
            JSONObject o = new JSONObject();
            o.put("name", name);
            o.put("https", https);
            o.put("host", host);
            o.put("port", port);
            o.put("user", user);
            o.put("password", password);
            return o;
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    public static ServerConfig fromJson(JSONObject o) {
        ServerConfig c = new ServerConfig();
        c.name = o.optString("name", "");
        c.https = o.optBoolean("https", true);
        c.host = o.optString("host", "");
        c.port = o.optInt("port", 443);
        c.user = o.optString("user", "");
        c.password = o.optString("password", "");
        return c;
    }
}
