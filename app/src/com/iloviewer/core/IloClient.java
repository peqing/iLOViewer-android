package com.iloviewer.core;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.security.cert.X509Certificate;
import java.util.Map;

import javax.net.ssl.HostnameVerifier;
import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSession;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;

/**
 * iLO JSON 接口客户端（登录、概览、风扇、温度、电源控制、rc_info）。
 * 与参考项目 iLOViewer 的 iLOHttpClient / iLOConnection 行为保持一致。
 */
public final class IloClient {
    private final String host;
    private final int port;
    private final boolean https;
    private final SSLContext sslContext;
    private String sessionKey; // 32 位十六进制字符串

    public IloClient(String host, int port, boolean https) {
        this.host = host;
        this.port = port;
        this.https = https;
        SSLContext ctx = null;
        if (https) {
            try {
                ctx = SSLContext.getInstance("TLS");
                ctx.init(null, new TrustManager[]{new X509TrustManager() {
                    @Override
                    public void checkClientTrusted(X509Certificate[] chain, String authType) {
                    }

                    @Override
                    public void checkServerTrusted(X509Certificate[] chain, String authType) {
                    }

                    @Override
                    public X509Certificate[] getAcceptedIssuers() {
                        return new X509Certificate[0];
                    }
                }}, new SecureRandom());
            } catch (Exception e) {
                throw new RuntimeException("初始化 TLS 失败", e);
            }
        }
        this.sslContext = ctx;
    }

    public String baseUrl() {
        return (https ? "https" : "http") + "://" + host + ":" + port;
    }

    public String getSessionKey() {
        return sessionKey;
    }

    public Map<String, Object> login(String user, String password) throws IOException {
        String body = "{\"method\":\"login\",\"user_login\":" + Json.quote(user)
                + ",\"password\":" + Json.quote(password) + "}";
        String resp = request("POST", "json/login_session", body);
        Map<String, Object> m = Json.parseObject(resp);
        Object sk = m.get("session_key");
        if (!(sk instanceof String) || !((String) sk).matches("[0-9a-fA-F]{32}")) {
            throw new IOException("登录失败：未返回有效的 session_key");
        }
        this.sessionKey = ((String) sk).toLowerCase();
        return m;
    }

    public void logout() {
        if (sessionKey == null) return;
        try {
            request("POST", "json/login_session",
                    "{\"method\":\"logout\",\"session_key\":" + Json.quote(sessionKey) + "}");
        } catch (IOException ignored) {
        }
        sessionKey = null;
    }

    public Map<String, Object> get(String path) throws IOException {
        return Json.parseObject(request("GET", path, null));
    }

    public Map<String, Object> getOverview() throws IOException {
        return get("json/overview");
    }

    public Map<String, Object> getFans() throws IOException {
        return get("json/health_fans");
    }

    public Map<String, Object> getTemperatures() throws IOException {
        return get("json/health_temperature");
    }

    public Map<String, Object> getSessionInfo() throws IOException {
        return get("json/session_info");
    }

    public Map<String, Object> getVmStatus() throws IOException {
        return get("json/vm_status");
    }

    public RcInfo getRcInfo() throws IOException {
        return RcInfo.from(get("json/rc_info"));
    }

    /** 通过 REST 接口执行电源操作：press_power_button / hold_power_button / system_coldboot / system_reset */
    public void power(String method) throws IOException {
        request("POST", "json/host_power",
                "{\"method\":" + Json.quote(method) + ",\"session_key\":" + Json.quote(sessionKey) + "}");
    }

    private String request(String method, String path, String body) throws IOException {
        URL url = new URL(baseUrl() + "/" + path);
        HttpURLConnection c = (HttpURLConnection) url.openConnection();
        if (c instanceof HttpsURLConnection && sslContext != null) {
            HttpsURLConnection h = (HttpsURLConnection) c;
            h.setSSLSocketFactory(sslContext.getSocketFactory());
            h.setHostnameVerifier(new HostnameVerifier() {
                @Override
                public boolean verify(String hostname, SSLSession session) {
                    return true;
                }
            });
        }
        c.setConnectTimeout(8000);
        c.setReadTimeout(15000);
        c.setUseCaches(false);
        c.setRequestMethod(method);
        c.setRequestProperty("Accept", "application/json, */*");
        c.setRequestProperty("X-Requested-With", "XMLHttpRequest");
        c.setRequestProperty("User-Agent", "Mozilla/5.0 (Windows NT 6.1; WOW64; Trident/7.0; rv:11.0) like Gecko");
        if (sessionKey != null) c.setRequestProperty("Cookie", "sessionKey=" + sessionKey);
        try {
            if (body != null) {
                byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
                c.setDoOutput(true);
                c.setFixedLengthStreamingMode(bytes.length);
                c.setRequestProperty("Content-Type", "application/json");
                OutputStream os = c.getOutputStream();
                try {
                    os.write(bytes);
                } finally {
                    os.close();
                }
            }
            int code = c.getResponseCode();
            InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
            String resp = in == null ? "" : readAll(in);
            if (code >= 400) throw new IOException("HTTP " + code + " " + resp);
            return resp;
        } finally {
            c.disconnect();
        }
    }

    private static String readAll(InputStream in) throws IOException {
        try {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
            return new String(bos.toByteArray(), StandardCharsets.UTF_8);
        } finally {
            in.close();
        }
    }
}
