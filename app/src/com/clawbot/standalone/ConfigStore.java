package com.clawbot.standalone;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/**
 * App 私有目录里的 config.json 读写。
 * 路径：/data/user/0/com.clawbot.standalone/files/clawbot/config.json（App 私有，权限 600）。
 * 同时保存控制接口 token（ctl.token）：首次生成随机 48 位十六进制串，随配置一起同步进 rootfs。
 * 结构见 assets/config.default.json（与 bot.mjs 的 DEFAULT_CONFIG 一致）。
 */
public final class ConfigStore {
    private static JSONObject sConfig;
    private static final Object LOCK = new Object();

    private ConfigStore() {}

    public static File configFile(Context c) {
        File d = new File(c.getApplicationContext().getFilesDir(), "clawbot");
        if (!d.exists()) d.mkdirs();
        return new File(d, "config.json");
    }

    public static String readAsset(Context c, String name) {
        try (InputStream in = c.getApplicationContext().getAssets().open(name)) {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] b = new byte[8192];
            int n;
            while ((n = in.read(b)) > 0) bos.write(b, 0, n);
            return new String(bos.toByteArray(), StandardCharsets.UTF_8);
        } catch (Exception e) {
            return null;
        }
    }

    public static JSONObject defaults(Context c) {
        String s = readAsset(c, "config.default.json");
        try {
            if (s != null) return new JSONObject(s);
        } catch (Exception ignored) {}
        return new JSONObject();
    }

    public static JSONObject get(Context c) {
        synchronized (LOCK) {
            if (sConfig == null) load(c);
            return sConfig;
        }
    }

    private static byte[] readAll(File f) throws Exception {
        try (FileInputStream in = new FileInputStream(f)) {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] b = new byte[8192];
            int n;
            while ((n = in.read(b)) > 0) bos.write(b, 0, n);
            return bos.toByteArray();
        }
    }

    public static void load(Context c) {
        synchronized (LOCK) {
            Context app = c.getApplicationContext();
            JSONObject def = defaults(app);
            JSONObject loaded = null;
            try {
                File f = configFile(app);
                if (f.exists()) {
                    loaded = new JSONObject(new String(readAll(f), StandardCharsets.UTF_8));
                }
            } catch (Exception ignored) {}
            if (loaded == null) loaded = new JSONObject();
            fillDefaults(loaded, def);
            sConfig = loaded;
            boolean dirty = !configFile(app).exists();
            JSONObject ctl = obj(sConfig, "ctl");
            if (ctl.optString("token", "").trim().isEmpty()) {
                put(ctl, "token", randomToken());
                dirty = true;
            }
            if (dirty) save(app);
        }
    }

    /** 用默认值补齐缺失的字段（递归补 JSONObject；数组不合并） */
    public static void fillDefaults(JSONObject target, JSONObject def) {
        if (target == null || def == null) return;
        JSONArray names = def.names();
        if (names == null) return;
        for (int i = 0; i < names.length(); i++) {
            String k = names.optString(i);
            try {
                if (!target.has(k) || target.isNull(k)) {
                    Object v = def.opt(k);
                    if (v instanceof JSONObject) target.put(k, copyJson((JSONObject) v));
                    else if (v instanceof JSONArray) target.put(k, copyArr((JSONArray) v));
                    else target.put(k, v);
                } else {
                    Object tv = target.opt(k);
                    Object dv = def.opt(k);
                    if (tv instanceof JSONObject && dv instanceof JSONObject) {
                        fillDefaults((JSONObject) tv, (JSONObject) dv);
                    }
                }
            } catch (Exception ignored) {}
        }
    }

    public static boolean save(Context c) {
        synchronized (LOCK) {
            Context app = c.getApplicationContext();
            try {
                if (sConfig == null) load(app);
                File f = configFile(app);
                byte[] data = sConfig.toString(2).getBytes(StandardCharsets.UTF_8);
                File tmp = new File(f.getParentFile(), "config.json.tmp");
                try (FileOutputStream fo = new FileOutputStream(tmp)) {
                    fo.write(data);
                    fo.getFD().sync();
                }
                if (!tmp.renameTo(f)) {
                    try (FileOutputStream fo = new FileOutputStream(f)) {
                        fo.write(data);
                    }
                    //noinspection ResultOfMethodCallIgnored
                    tmp.delete();
                }
                try {
                    // 尽量收紧成 600（仅属主可读写）
                    f.setReadable(false, false);
                    f.setReadable(true, true);
                    f.setWritable(false, false);
                    f.setWritable(true, true);
                    f.setExecutable(false, false);
                } catch (Exception ignored) {}
                return true;
            } catch (Exception e) {
                return false;
            }
        }
    }

    /** 生成 48 位十六进制随机 token（24 字节 SecureRandom） */
    public static String randomToken() {
        byte[] b = new byte[24];
        new java.security.SecureRandom().nextBytes(b);
        StringBuilder sb = new StringBuilder();
        for (byte x : b) sb.append(String.format(java.util.Locale.US, "%02x", x));
        return sb.toString();
    }

    /** 读控制接口 token（没有就生成一个并保存） */
    public static String ensureCtlToken(Context c) {
        synchronized (LOCK) {
            JSONObject cfg = get(c);
            JSONObject ctl = obj(cfg, "ctl");
            String t = ctl.optString("token", "").trim();
            if (t.isEmpty()) {
                t = randomToken();
                put(ctl, "token", t);
                save(c);
            }
            return t;
        }
    }

    public static String ctlToken(Context c) {
        JSONObject ctl = obj(get(c), "ctl");
        String t = ctl.optString("token", "").trim();
        return t.isEmpty() ? ensureCtlToken(c) : t;
    }

    public static JSONObject searchCfg(Context c) { return obj(get(c), "search"); }

    /** 读一个文本文件（限制最大字节数，给 manifest.json 之类的小文件用） */
    public static String readFileText(java.io.File f, int maxBytes) throws Exception {
        byte[] all = readAll(f);
        int len = Math.min(all.length, Math.max(1, maxBytes));
        return new String(all, 0, len, StandardCharsets.UTF_8);
    }

    public static JSONObject copyJson(JSONObject o) {
        try { return new JSONObject(o.toString()); } catch (Exception e) { return new JSONObject(); }
    }

    public static JSONArray copyArr(JSONArray a) {
        try { return new JSONArray(a.toString()); } catch (Exception e) { return new JSONArray(); }
    }

    public static void put(JSONObject o, String k, Object v) {
        try { o.put(k, v); } catch (Exception ignored) {}
    }

    public static JSONObject obj(JSONObject parent, String key) {
        JSONObject o = parent == null ? null : parent.optJSONObject(key);
        if (o == null) {
            o = new JSONObject();
            if (parent != null) put(parent, key, o);
        }
        return o;
    }

    public static JSONObject api(Context c) { return obj(get(c), "api"); }

    public static JSONArray providers(Context c) {
        JSONObject api = api(c);
        JSONArray arr = api.optJSONArray("providers");
        if (arr == null) {
            arr = new JSONArray();
            put(api, "providers", arr);
        }
        return arr;
    }

    public static JSONObject wechat(Context c) { return obj(get(c), "wechat"); }
    public static JSONObject scheduled(Context c) { return obj(wechat(c), "scheduled"); }
    public static JSONObject contextCfg(Context c) { return obj(wechat(c), "context"); }

    public static String activeId(Context c) { return api(c).optString("active", ""); }

    public static JSONObject activeProvider(Context c) {
        JSONArray arr = providers(c);
        JSONObject first = null;
        String active = activeId(c);
        for (int i = 0; i < arr.length(); i++) {
            JSONObject p = arr.optJSONObject(i);
            if (p == null) continue;
            if (first == null) first = p;
            if (active.equals(p.optString("id", ""))) return p;
        }
        return first;
    }

    public static JSONObject findProvider(Context c, String id) {
        JSONArray arr = providers(c);
        for (int i = 0; i < arr.length(); i++) {
            JSONObject p = arr.optJSONObject(i);
            if (p != null && id.equals(p.optString("id", ""))) return p;
        }
        return null;
    }

    public static int findProviderIndex(Context c, String id) {
        JSONArray arr = providers(c);
        for (int i = 0; i < arr.length(); i++) {
            JSONObject p = arr.optJSONObject(i);
            if (p != null && id.equals(p.optString("id", ""))) return i;
        }
        return -1;
    }

    public static String newProviderId(Context c) {
        JSONArray arr = providers(c);
        int max = 0;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject p = arr.optJSONObject(i);
            if (p == null) continue;
            String id = p.optString("id", "");
            if (id.startsWith("custom-")) {
                try { max = Math.max(max, Integer.parseInt(id.substring("custom-".length()))); } catch (Exception ignored) {}
            }
        }
        String id = "custom-" + (max + 1);
        while (findProvider(c, id) != null) {
            max++;
            id = "custom-" + (max + 1);
        }
        return id;
    }
}