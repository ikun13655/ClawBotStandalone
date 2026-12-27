package com.clawbot.standalone;

import android.content.Context;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/**
 * 访问 bot.mjs 的本地控制接口（http://127.0.0.1:18022）。
 * 所有请求自动带 X-Clawbot-Token 头（token 由 ConfigStore 生成并保存在 App 私有 config.json 的 ctl.token；
 * bot.mjs 同步后要求每个接口都必须带对 token，否则返回 401）。
 */
public final class ApiClient {
    public static final String BASE = "http://127.0.0.1:18022";
    public static final int DEFAULT_TIMEOUT = 3000;
    public static final String TOKEN_HEADER = "X-Clawbot-Token";

    private ApiClient() {}

    public static JSONObject get(Context c, String path, int timeoutMs) throws Exception {
        return request(c, "GET", path, null, timeoutMs);
    }

    public static JSONObject post(Context c, String path, JSONObject body, int timeoutMs) throws Exception {
        return request(c, "POST", path, body == null ? new JSONObject() : body, timeoutMs);
    }

    private static JSONObject request(Context c, String method, String path, JSONObject body, int timeoutMs) throws Exception {
        HttpURLConnection conn = null;
        try {
            String token = "";
            try { token = ConfigStore.ensureCtlToken(c); } catch (Exception ignored) {}
            URL url = new URL(BASE + path);
            conn = (HttpURLConnection) url.openConnection();
            conn.setConnectTimeout(Math.min(2500, Math.max(800, timeoutMs)));
            conn.setReadTimeout(timeoutMs);
            conn.setRequestMethod(method);
            conn.setUseCaches(false);
            conn.setInstanceFollowRedirects(false);
            if (!token.isEmpty()) conn.setRequestProperty(TOKEN_HEADER, token);
            if (body != null) {
                conn.setDoOutput(true);
                conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                byte[] data = body.toString().getBytes(StandardCharsets.UTF_8);
                conn.setFixedLengthStreamingMode(data.length);
                try (OutputStream os = conn.getOutputStream()) {
                    os.write(data);
                }
            }
            int code = conn.getResponseCode();
            InputStream in = code >= 400 ? conn.getErrorStream() : conn.getInputStream();
            String text = in == null ? "" : readAll(in);
            try {
                return new JSONObject(text);
            } catch (Exception e) {
                throw new Exception("接口返回异常 (HTTP " + code + ")");
            }
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    public static String readAll(InputStream in) throws Exception {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] b = new byte[4096];
        int n;
        while ((n = in.read(b)) > 0) bos.write(b, 0, n);
        return new String(bos.toByteArray(), StandardCharsets.UTF_8);
    }

    public static boolean ping(Context c) {
        try {
            JSONObject r = get(c, "/status", 1200);
            return r.optBoolean("ok", false);
        } catch (Exception e) {
            return false;
        }
    }
}
