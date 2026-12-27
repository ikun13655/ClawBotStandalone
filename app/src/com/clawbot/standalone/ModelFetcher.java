package com.clawbot.standalone;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.ConnectException;
import java.net.HttpURLConnection;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.net.URLEncoder;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 「获取模型列表」：用表单里当前填的 Base URL + API Key 请求对应协议的 /models，解析成 ModelInfo。
 * 只发往用户填的 baseURL；API Key 只放在请求头（或 Google 的 ?key=），不进日志、不回显在错误文案里（scrub）。
 * 超时约 15 秒；错误全部翻成中文。
 */
public final class ModelFetcher {
    public static final int CONNECT_TIMEOUT_MS = 8000;
    public static final int READ_TIMEOUT_MS = 15000;

    public static class ModelInfo {
        public String id = "";
        public String name = "";
        public long contextWindow;   // 0 = 未知
        public long maxTokens;       // 0 = 未知
        public List<String> input = new ArrayList<>(); // 默认 ["text"]
    }

    public static class Result {
        public boolean ok;
        public List<ModelInfo> models = new ArrayList<>();
        public String error = "";
        public int httpCode;
    }

    private ModelFetcher() {}

    /** 协议归一化（与 bot.mjs / DirectTester 一致；openai-responses 也按 openai 处理） */
    public static String normProtocol(String raw) {
        String p = raw == null ? "" : raw.trim().toLowerCase(Locale.US);
        if (p.equals("anthropic") || p.equals("anthropic-messages")) return "anthropic-messages";
        if (p.equals("gemini") || p.equals("google") || p.equals("google-generative-ai") || p.equals("google-generative-language")) return "google-generative-ai";
        if (p.isEmpty() || p.equals("openai") || p.equals("openai-completions") || p.equals("openai-responses")) return "openai-completions";
        return p;
    }

    public static ModelFetcher.Result fetch(String rawProtocol, String rawBase, String rawKey) {
        Result r = new Result();
        String key = rawKey == null ? "" : rawKey.trim();
        try {
            String protocol = normProtocol(rawProtocol);
            String base = rawBase == null ? "" : rawBase.trim();
            while (base.endsWith("/")) base = base.substring(0, base.length() - 1);
            if (base.isEmpty()) { r.error = "Base URL 为空"; return r; }
            if (!(base.startsWith("http://") || base.startsWith("https://"))) { r.error = "Base URL 需以 http:// 或 https:// 开头"; return r; }
            if (key.isEmpty()) { r.error = "请先填写 API Key"; return r; }
            if (!(protocol.equals("openai-completions") || protocol.equals("anthropic-messages") || protocol.equals("google-generative-ai"))) {
                r.error = "当前协议「" + rawProtocol + "」不支持自动获取模型列表，请手动添加";
                return r;
            }

            String url;
            String h1 = null, v1 = null, h2 = null, v2 = null;
            if (protocol.equals("openai-completions")) {
                url = base + "/models";
                h1 = "Authorization"; v1 = "Bearer " + key;
            } else if (protocol.equals("anthropic-messages")) {
                url = base + "/models";
                h1 = "x-api-key"; v1 = key;
                h2 = "anthropic-version"; v2 = "2023-06-01";
            } else {
                url = base + "/models?key=" + URLEncoder.encode(key, "UTF-8");
            }

            HttpRes hr = get(url, h1, v1, h2, v2);
            r.httpCode = hr.code;
            if (hr.code < 200 || hr.code >= 300) {
                r.error = httpError(hr.code, hr.body, key);
                return r;
            }
            String body = hr.body == null ? "" : hr.body.trim();
            if (body.isEmpty()) {
                r.error = "该接口不支持自动获取模型列表，请手动添加（返回内容为空）";
                return r;
            }
            try {
                if (protocol.equals("openai-completions")) parseOpenAi(body, r.models);
                else if (protocol.equals("anthropic-messages")) parseAnthropic(body, r.models);
                else parseGoogle(body, r.models);
            } catch (Exception pe) {
                r.models.clear();
                r.error = "该接口不支持自动获取模型列表，请手动添加（返回的不是预期的 JSON）";
                return r;
            }
            // 去重 & 补默认输入类型
            List<ModelInfo> clean = new ArrayList<>();
            Set<String> seen = new HashSet<>();
            for (ModelInfo m : r.models) {
                if (m == null || m.id == null) continue;
                m.id = m.id.trim();
                if (m.id.isEmpty() || seen.contains(m.id)) continue;
                if (m.name == null || m.name.trim().isEmpty()) m.name = m.id;
                if (m.input == null || m.input.isEmpty()) m.input.add("text");
                seen.add(m.id);
                clean.add(m);
                if (clean.size() >= 500) break;
            }
            r.models = clean;
            if (r.models.isEmpty()) {
                r.error = "接口返回了 0 个可用模型（Google 只保留支持 generateContent 的），请手动添加";
                return r;
            }
            r.ok = true;
            return r;
        } catch (SocketTimeoutException e) {
            r.error = "请求超时（15 秒内没有响应）：检查网络或 Base URL 是否可达";
            return r;
        } catch (UnknownHostException e) {
            r.error = "域名解析失败：检查 Base URL 或网络连接";
            return r;
        } catch (ConnectException e) {
            r.error = "连接失败：检查 Base URL 或网络连接";
            return r;
        } catch (Exception e) {
            String msg = e.getMessage();
            r.error = scrub("请求出错：" + (msg == null ? e.getClass().getSimpleName() : msg), key);
            return r;
        }
    }

    // ------------------------------------------------------------ HTTP --
    private static class HttpRes { int code; String body; }

    private static HttpRes get(String url, String h1, String v1, String h2, String v2) throws Exception {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(url).openConnection();
            conn.setRequestMethod("GET");
            conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
            conn.setReadTimeout(READ_TIMEOUT_MS);
            conn.setUseCaches(false);
            conn.setRequestProperty("Accept", "application/json");
            conn.setRequestProperty("User-Agent", "ClawBotStandalone/" + MainActivity.VERSION);
            if (h1 != null) conn.setRequestProperty(h1, v1 == null ? "" : v1);
            if (h2 != null) conn.setRequestProperty(h2, v2 == null ? "" : v2);
            HttpRes r = new HttpRes();
            r.code = conn.getResponseCode();
            InputStream in = r.code >= 400 ? conn.getErrorStream() : conn.getInputStream();
            r.body = in == null ? "" : readLimited(in, 4 * 1024 * 1024);
            return r;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private static String readLimited(InputStream in, int max) throws Exception {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] b = new byte[8192];
        int n, total = 0;
        while ((n = in.read(b)) > 0) {
            int take = Math.min(n, max - total);
            if (take > 0) { bos.write(b, 0, take); total += take; }
            if (total >= max) break;
        }
        return new String(bos.toByteArray(), StandardCharsets.UTF_8);
    }

    // ------------------------------------------------------------ 解析 --
    private static void parseOpenAi(String body, List<ModelInfo> out) throws Exception {
        JSONArray arr;
        if (body.startsWith("[")) {
            arr = new JSONArray(body);
        } else {
            JSONObject root = new JSONObject(body);
            arr = root.optJSONArray("data");
            if (arr == null) arr = root.optJSONArray("models");
            if (arr == null) throw new Exception("no data[]");
        }
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            ModelInfo m = new ModelInfo();
            m.id = o.optString("id", o.optString("model", ""));
            if (m.id.isEmpty()) continue;
            String nm = o.optString("name", "");
            String owned = o.optString("owned_by", "");
            m.name = !nm.trim().isEmpty() ? nm : (!owned.trim().isEmpty() ? owned : m.id);
            m.contextWindow = firstPositive(o, "context_length", "context_window", "max_context_length");
            m.maxTokens = firstPositive(o, "max_tokens", "max_output_tokens");
            out.add(m);
        }
    }

    private static void parseAnthropic(String body, List<ModelInfo> out) throws Exception {
        JSONObject root = new JSONObject(body);
        JSONArray arr = root.optJSONArray("data");
        if (arr == null) throw new Exception("no data[]");
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            ModelInfo m = new ModelInfo();
            m.id = o.optString("id", "");
            if (m.id.isEmpty()) continue;
            String dn = o.optString("display_name", "");
            m.name = !dn.trim().isEmpty() ? dn : m.id;
            m.contextWindow = firstPositive(o, "context_window", "context_length");
            m.maxTokens = firstPositive(o, "max_tokens", "max_output_tokens");
            out.add(m);
        }
    }

    private static void parseGoogle(String body, List<ModelInfo> out) throws Exception {
        JSONObject root = new JSONObject(body);
        JSONArray arr = root.optJSONArray("models");
        if (arr == null) throw new Exception("no models[]");
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            JSONArray methods = o.optJSONArray("supportedGenerationMethods");
            boolean gen = false;
            if (methods != null) {
                for (int k = 0; k < methods.length(); k++) {
                    if ("generateContent".equals(methods.optString(k))) { gen = true; break; }
                }
            }
            if (!gen) continue;
            String full = o.optString("name", "");
            String id = full.startsWith("models/") ? full.substring("models/".length()) : full;
            if (id.isEmpty()) continue;
            ModelInfo m = new ModelInfo();
            m.id = id;
            String dn = o.optString("displayName", "");
            m.name = !dn.trim().isEmpty() ? dn : id;
            m.contextWindow = firstPositive(o, "inputTokenLimit", "contextWindow");
            m.maxTokens = firstPositive(o, "outputTokenLimit", "maxTokens");
            out.add(m);
        }
    }

    private static long firstPositive(JSONObject o, String... keys) {
        for (String k : keys) {
            long v = o.optLong(k, 0);
            if (v > 0) return v;
        }
        return 0;
    }

    // ------------------------------------------------------------ 错误 --
    private static String httpError(int code, String body, String key) {
        if (code == 401) return "API Key 无效或没有权限（HTTP 401）";
        if (code == 403) return "API Key 无权访问模型列表（HTTP 403）";
        if (code == 404) return "接口地址不对（HTTP 404）：该接口不支持自动获取模型列表，请手动添加";
        if (code == 429) return "请求太频繁或额度不足（HTTP 429），稍后再试";
        if (code >= 500) return "模型服务暂时不可用（HTTP " + code + "），稍后再试";
        String em = "";
        try {
            JSONObject o = new JSONObject(body);
            JSONObject err = o.optJSONObject("error");
            if (err != null) em = err.optString("message", "");
            if (em.isEmpty()) em = o.optString("message", "");
        } catch (Exception ignored) {}
        em = scrub(em.replace("\n", " ").trim(), key);
        if (em.length() > 120) em = em.substring(0, 120) + "…";
        return "获取模型列表失败（HTTP " + code + "）" + (em.isEmpty() ? "" : "：" + em);
    }

    static String scrub(String s, String key) {
        if (s == null) return "";
        if (key != null && !key.isEmpty()) s = s.replace(key, "***");
        return s;
    }

    // ------------------------------------------------------------ 合并 --
    public static JSONObject toModelJson(ModelInfo m) {
        JSONObject o = new JSONObject();
        ConfigStore.put(o, "id", m.id);
        ConfigStore.put(o, "name", (m.name == null || m.name.trim().isEmpty()) ? m.id : m.name.trim());
        // 按需求固定带上 contextWindow / maxTokens（未知 = 0）
        ConfigStore.put(o, "contextWindow", Math.max(0, m.contextWindow));
        ConfigStore.put(o, "maxTokens", Math.max(0, m.maxTokens));
        JSONArray in = new JSONArray();
        boolean hasText = false;
        if (m.input != null) {
            for (String s : m.input) {
                if ("image".equals(s) && !"image".equals(in.optString(0))) in.put("image");
            }
        }
        for (int i = 0; i < in.length(); i++) if ("text".equals(in.optString(i))) hasText = true;
        if (!hasText) {
            JSONArray out = new JSONArray();
            out.put("text");
            for (int i = 0; i < in.length(); i++) out.put(in.optString(i));
            in = out;
        }
        ConfigStore.put(o, "input", in);
        return o;
    }

    public static Set<String> existingIds(JSONArray models) {
        Set<String> set = new HashSet<>();
        if (models != null) {
            for (int i = 0; i < models.length(); i++) {
                JSONObject m = models.optJSONObject(i);
                if (m != null) set.add(m.optString("id", ""));
            }
        }
        return set;
    }

    /**
     * 把 fetched 合并进 prov.models：已存在的保留原字段（不覆盖）；新模型加入；onlyIds 非空时只加其中的。
     * 返回新增数量。
     */
    public static int mergeModels(JSONObject prov, List<ModelInfo> fetched, Set<String> onlyIds) {
        JSONArray cur = prov.optJSONArray("models");
        JSONArray out = new JSONArray();
        Set<String> have = new HashSet<>();
        if (cur != null) {
            for (int i = 0; i < cur.length(); i++) {
                out.put(cur.opt(i));
                JSONObject m = cur.optJSONObject(i);
                if (m != null) have.add(m.optString("id", ""));
            }
        }
        int added = 0;
        if (fetched != null) {
            for (ModelInfo mi : fetched) {
                if (mi == null || mi.id == null || mi.id.trim().isEmpty()) continue;
                String id = mi.id.trim();
                if (have.contains(id)) continue;
                if (onlyIds != null && !onlyIds.contains(id)) continue;
                out.put(toModelJson(mi));
                have.add(id);
                added++;
            }
        }
        ConfigStore.put(prov, "models", out);
        return added;
    }

    /** defaultModel 为空或不在模型列表里时改成第一个模型；返回最终的 defaultModel */
    public static String fixDefaultModel(JSONObject prov) {
        JSONArray arr = prov.optJSONArray("models");
        String cur = prov.optString("defaultModel", "");
        boolean ok = false;
        String first = "";
        if (arr != null) {
            for (int i = 0; i < arr.length(); i++) {
                JSONObject m = arr.optJSONObject(i);
                if (m == null) continue;
                String id = m.optString("id", "");
                if (first.isEmpty()) first = id;
                if (!cur.isEmpty() && cur.equals(id)) ok = true;
            }
        }
        if (!ok) {
            cur = first;
            ConfigStore.put(prov, "defaultModel", cur);
        }
        return cur;
    }
}
