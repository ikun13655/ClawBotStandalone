package com.clawbot.standalone;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/**
 * App 直连测试（桥接未运行时兜底）：直接向 baseURL 发一个最小请求。
 * 和 bot.mjs v2.0.0 的直连协议保持完全一致（URL 拼接规则、请求体字段、reasoning_effort 处理）：
 *   - openai-completions   : base + "/chat/completions"，Authorization: Bearer key，不发 max_tokens / stream
 *   - anthropic-messages   : base + "/messages"（不再自动补 /v1），x-api-key + anthropic-version
 *   - google-generative-ai : base + "/models/{model}:generateContent?key="
 * 只支持以上三种协议（旧版 DSH 凭据不复存在）。
 */
public final class DirectTester {
    public static class Res {
        public boolean success;
        public String text = "";
        public String error = "";
        public long elapsedMs;
    }

    private static class HttpRes {
        int code;
        String body;
    }

    private static final String TEST_PROMPT = "请只回复四个字：连接成功";
    private static final String SUPPORTED = "openai-completions / anthropic-messages / google-generative-ai";

    private DirectTester() {}

    public static Res test(JSONObject p) {
        Res r = new Res();
        long t0 = System.currentTimeMillis();
        try {
            String rawProtocol = p.optString("protocol", "openai-completions").trim();
            String protocol = normProtocol(rawProtocol);
            String base = p.optString("baseURL", "").trim();
            while (base.endsWith("/")) base = base.substring(0, base.length() - 1);
            if (base.isEmpty()) {
                r.error = "Base URL 为空";
                return r;
            }
            if (p.optBoolean("useDshCredentials", false)) {
                r.error = "独立版不支持沿用 DSH 凭据，请改填自定义 API Key";
                return r;
            }
            String apiKey = p.optString("apiKey", "").trim();
            if (apiKey.isEmpty()) {
                r.error = "还没有填写 API Key";
                return r;
            }
            String model = p.optString("defaultModel", "");
            JSONArray models = p.optJSONArray("models");
            JSONObject modelObj = null;
            if (models != null && models.length() > 0) {
                boolean found = false;
                for (int i = 0; i < models.length(); i++) {
                    JSONObject m = models.optJSONObject(i);
                    if (m != null && model.equals(m.optString("id", ""))) found = true;
                }
                if (!found) {
                    JSONObject m0 = models.optJSONObject(0);
                    if (m0 != null) model = m0.optString("id", "");
                }
            }
            if (models != null) {
                for (int i = 0; i < models.length(); i++) {
                    JSONObject m = models.optJSONObject(i);
                    if (m != null && model.equals(m.optString("id", ""))) { modelObj = m; break; }
                }
            }
            if (model.isEmpty()) {
                r.error = "还没有配置默认模型";
                return r;
            }
            int modelMaxTokens = modelObj != null ? modelObj.optInt("maxTokens", 0) : 0;

            HttpRes hr;
            String text = "";
            if (protocol.equals("openai-completions")) {
                JSONObject body = new JSONObject();
                ConfigStore.put(body, "model", model);
                JSONArray msgs = new JSONArray();
                JSONObject msg = new JSONObject();
                ConfigStore.put(msg, "role", "user");
                ConfigStore.put(msg, "content", TEST_PROMPT);
                msgs.put(msg);
                ConfigStore.put(body, "messages", msgs);
                String effort = p.optString("reasoningEffort", "").trim();
                boolean wantEffort = p.optBoolean("sendReasoningEffort", false) && isEffort(effort);
                if (wantEffort) ConfigStore.put(body, "reasoning_effort", effort);
                hr = post(base + "/chat/completions", "Authorization", "Bearer " + apiKey, null, null, body.toString(), 15000, 60000);
                if (hr.code == 400 && wantEffort) {
                    // 接口不认 reasoning_effort：和 bot.mjs 一样去掉该字段重试一次
                    body.remove("reasoning_effort");
                    hr = post(base + "/chat/completions", "Authorization", "Bearer " + apiKey, null, null, body.toString(), 15000, 60000);
                }
                if (hr.code >= 200 && hr.code < 300) text = extractOpenAiChat(hr.body);
            } else if (protocol.equals("anthropic-messages")) {
                // 不自动补 /v1：用户填的 baseURL 原样拼接（和 bot.mjs 一致）
                int maxTokens = modelMaxTokens > 0 ? Math.min(Math.max(modelMaxTokens, 1), 8192) : 4096;
                JSONObject body = new JSONObject();
                ConfigStore.put(body, "model", model);
                ConfigStore.put(body, "max_tokens", maxTokens);
                JSONArray msgs = new JSONArray();
                JSONObject msg = new JSONObject();
                ConfigStore.put(msg, "role", "user");
                ConfigStore.put(msg, "content", TEST_PROMPT);
                msgs.put(msg);
                ConfigStore.put(body, "messages", msgs);
                hr = post(base + "/messages", "x-api-key", apiKey, "anthropic-version", "2023-06-01", body.toString(), 15000, 60000);
                if (hr.code >= 200 && hr.code < 300) text = extractAnthropic(hr.body);
            } else if (protocol.equals("google-generative-ai")) {
                // 不自动补 /v1beta：用户填的 baseURL 原样拼接（和 bot.mjs 一致）
                JSONObject part = new JSONObject();
                ConfigStore.put(part, "text", TEST_PROMPT);
                JSONArray parts = new JSONArray();
                parts.put(part);
                JSONObject content = new JSONObject();
                ConfigStore.put(content, "parts", parts);
                JSONArray contents = new JSONArray();
                contents.put(content);
                JSONObject body = new JSONObject();
                ConfigStore.put(body, "contents", contents);
                if (modelMaxTokens > 0) {
                    JSONObject gc = new JSONObject();
                    ConfigStore.put(gc, "maxOutputTokens", modelMaxTokens);
                    ConfigStore.put(body, "generationConfig", gc);
                }
                hr = post(base + "/models/" + model + ":generateContent?key=" + apiKey, null, null, null, null, body.toString(), 15000, 60000);
                if (hr.code >= 200 && hr.code < 300) text = extractGoogle(hr.body);
            } else {
                r.error = "App 直连不支持协议「" + rawProtocol + "」，请改用 " + SUPPORTED;
                return r;
            }

            if (hr.code < 200 || hr.code >= 300) {
                String em = extractErrorMessage(hr.body);
                r.error = "HTTP " + hr.code + (em.isEmpty() ? "" : "：" + em);
                return r;
            }
            if (text == null || text.trim().isEmpty()) {
                r.error = "接口返回成功，但没有解析到文本：" + snippet(hr.body, 160);
                return r;
            }
            r.success = true;
            r.text = text.trim();
            if (r.text.length() > 120) r.text = r.text.substring(0, 120) + "…";
            return r;
        } catch (Exception e) {
            r.error = e.getClass().getSimpleName() + "：" + e.getMessage();
            return r;
        } finally {
            r.elapsedMs = System.currentTimeMillis() - t0;
        }
    }

    private static String normProtocol(String raw) {
        String p = raw == null ? "" : raw.trim().toLowerCase(java.util.Locale.US);
        if (p.equals("anthropic") || p.equals("anthropic-messages")) return "anthropic-messages";
        if (p.equals("gemini") || p.equals("google") || p.equals("google-generative-ai") || p.equals("google-generative-language")) return "google-generative-ai";
        if (p.isEmpty() || p.equals("openai-completions") || p.equals("openai")) return "openai-completions";
        return p;
    }

    private static boolean isEffort(String e) {
        return "off".equals(e) || "low".equals(e) || "medium".equals(e) || "high".equals(e);
    }

    private static HttpRes post(String url, String h1, String v1, String h2, String v2, String body, int connectMs, int readMs) throws Exception {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(url).openConnection();
            conn.setRequestMethod("POST");
            conn.setConnectTimeout(connectMs);
            conn.setReadTimeout(readMs);
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            if (h1 != null) conn.setRequestProperty(h1, v1 == null ? "" : v1);
            if (h2 != null) conn.setRequestProperty(h2, v2 == null ? "" : v2);
            byte[] data = body.getBytes(StandardCharsets.UTF_8);
            conn.setFixedLengthStreamingMode(data.length);
            try (OutputStream os = conn.getOutputStream()) {
                os.write(data);
            }
            HttpRes r = new HttpRes();
            r.code = conn.getResponseCode();
            InputStream in = r.code >= 400 ? conn.getErrorStream() : conn.getInputStream();
            r.body = in == null ? "" : ApiClient.readAll(in);
            return r;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private static String extractOpenAiChat(String body) {
        try {
            JSONObject o = new JSONObject(body);
            JSONArray ch = o.optJSONArray("choices");
            if (ch == null || ch.length() == 0) return "";
            JSONObject c0 = ch.optJSONObject(0);
            if (c0 == null) return "";
            JSONObject msg = c0.optJSONObject("message");
            if (msg != null) {
                Object content = msg.opt("content");
                if (content instanceof String) return (String) content;
                if (content instanceof JSONArray) {
                    JSONArray arr = (JSONArray) content;
                    StringBuilder sb = new StringBuilder();
                    for (int i = 0; i < arr.length(); i++) {
                        JSONObject part = arr.optJSONObject(i);
                        if (part != null && part.has("text")) sb.append(part.optString("text", ""));
                    }
                    return sb.toString();
                }
            }
            return c0.optString("text", "");
        } catch (Exception e) {
            return "";
        }
    }

    private static String extractAnthropic(String body) {
        try {
            JSONObject o = new JSONObject(body);
            JSONArray arr = o.optJSONArray("content");
            if (arr == null) return "";
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < arr.length(); i++) {
                JSONObject c = arr.optJSONObject(i);
                if (c != null && "text".equals(c.optString("type", ""))) sb.append(c.optString("text", ""));
            }
            return sb.toString();
        } catch (Exception e) {
            return "";
        }
    }

    private static String extractGoogle(String body) {
        try {
            JSONObject o = new JSONObject(body);
            JSONArray cands = o.optJSONArray("candidates");
            if (cands == null || cands.length() == 0) return "";
            JSONObject c0 = cands.optJSONObject(0);
            if (c0 == null) return "";
            JSONObject content = c0.optJSONObject("content");
            if (content == null) return "";
            JSONArray parts = content.optJSONArray("parts");
            if (parts == null) return "";
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < parts.length(); i++) {
                JSONObject p = parts.optJSONObject(i);
                if (p != null) sb.append(p.optString("text", ""));
            }
            return sb.toString();
        } catch (Exception e) {
            return "";
        }
    }

    private static String extractErrorMessage(String body) {
        try {
            JSONObject o = new JSONObject(body);
            JSONObject err = o.optJSONObject("error");
            if (err != null) {
                String m = err.optString("message", "");
                if (!m.isEmpty()) return snippet(m, 200);
            }
            String m = o.optString("message", "");
            if (!m.isEmpty()) return snippet(m, 200);
        } catch (Exception ignored) {}
        return snippet(body, 200);
    }

    private static String snippet(String s, int max) {
        if (s == null) return "";
        String t = s.replace("\n", " ").replace("\r", " ").trim();
        return t.length() > max ? t.substring(0, max) + "…" : t;
    }
}