package com.clawbot.standalone;

import android.content.Context;

import org.json.JSONObject;

/** 「保存配置 → 同步到 rootfs → 通知 bot 重载」与「测试连接」的公共流程 */
public final class Actions {
    public static class ApplyResult {
        public boolean saved;
        public boolean synced;
        public boolean reloaded;
        public JSONObject reload;
        public String message = "";
        public String syncNote = "";
    }

    public static class TestResult {
        public boolean success;
        public String text = "";
        public String error = "";
        public long elapsedMs;
        public String via = "";   // bridge | direct
        public String note = "";
    }

    public interface TestCb {
        void onResult(TestResult r);
    }

    private Actions() {}

    /** 阻塞调用：保存 App 私有 config.json → apply-config.sh 同步进 rootfs → POST /reload（带 token） */
    public static ApplyResult saveAndApplySync(Context c) {
        Context app = c.getApplicationContext();
        ApplyResult r = new ApplyResult();
        try { ConfigStore.ensureCtlToken(app); } catch (Exception ignored) {}
        r.saved = ConfigStore.save(app);
        if (!r.saved) {
            r.message = "保存配置失败";
            return r;
        }
        RootHelper.Result ar = RootHelper.applyConfig();
        r.synced = ar.ok() && ar.out.contains("OK");
        if (!r.synced) {
            String o = ar.out.replace("\r", "").trim().replace("\n", " ");
            if (o.length() > 140) o = o.substring(0, 140) + "…";
            r.syncNote = o.isEmpty() ? ("apply-config 退出码 " + ar.code) : o;
        }
        try {
            JSONObject rr = ApiClient.post(app, "/reload", new JSONObject(), 4000);
            if (rr.optBoolean("ok", false)) {
                r.reloaded = true;
                r.reload = rr;
            }
        } catch (Exception ignored) {}
        r.message = buildMessage(r);
        return r;
    }

    private static String buildMessage(ApplyResult r) {
        String next = "";
        if (r.reload != null && r.reload.has("nextSlot") && !r.reload.isNull("nextSlot")) {
            next = " · 下一条定时 " + r.reload.optString("nextSlot", "");
        }
        if (r.synced && r.reloaded) return "已保存并生效" + next;
        if (r.synced) return "已保存并同步到 rootfs；桥接未运行，启动后生效" + next;
        if (r.reloaded) return "已重载，但同步到 rootfs 失败：" + r.syncNote;
        return "已保存到 App；未能同步到 rootfs（" + r.syncNote + "），也连不上桥接";
    }

    /**
     * 测试连接：桥接在运行（同步成功且 /reload 成功）→ 走 bot.mjs 的 POST /test（和真实聊天同一条直连模型的代码路径）；
     * 桥接没运行或配置没同步 → 退回 App 自己的 DirectTester 直连模型接口。
     */
    public static void testProvider(Context c, final String providerId, final TestCb cb) {
        final Context app = c.getApplicationContext();
        Thread t = new Thread(() -> {
            TestResult tr = new TestResult();
            try {
                ApplyResult ar = saveAndApplySync(app);
                boolean canUseBridge = ar.synced && ar.reloaded;
                if (canUseBridge) {
                    tr.via = "bridge";
                    try {
                        JSONObject body = new JSONObject();
                        ConfigStore.put(body, "providerId", providerId);
                        JSONObject r = ApiClient.post(app, "/test", body, 100000);
                        tr.success = r.optBoolean("success", false);
                        tr.text = r.optString("text", "");
                        tr.error = r.optString("error", "");
                        tr.elapsedMs = r.optLong("elapsedMs", 0);
                    } catch (Exception e) {
                        tr.success = false;
                        tr.error = "调用桥接测试接口失败：" + e.getMessage();
                    }
                } else {
                    tr.via = "direct";
                    JSONObject p = ConfigStore.findProvider(app, providerId);
                    if (p == null) {
                        tr.error = "找不到这个 API 配置";
                    } else {
                        DirectTester.Res dr = DirectTester.test(p);
                        tr.success = dr.success;
                        tr.text = dr.text;
                        tr.error = dr.error;
                        tr.elapsedMs = dr.elapsedMs;
                    }
                    if (!ar.synced) tr.note = "配置没能同步到 rootfs（" + ar.message + "），以上是 App 直连测试结果";
                    else tr.note = "桥接没在运行，以上是 App 直连测试结果；配置已同步，启动桥接后生效";
                }
            } catch (Exception e) {
                tr.success = false;
                tr.error = "测试异常：" + e.getMessage();
            }
            if (cb != null) cb.onResult(tr);
        }, "clawbot-test");
        t.setDaemon(true);
        t.start();
    }

    public static String testResultMessage(TestResult r) {
        StringBuilder sb = new StringBuilder();
        sb.append(r.success ? "✅ 连接成功\n" : "❌ 连接失败\n");
        if (r.success) {
            sb.append("模型回复：").append(r.text == null || r.text.isEmpty() ? "（空）" : r.text).append("\n");
        } else if (r.error != null && !r.error.isEmpty()) {
            sb.append("原因：").append(r.error).append("\n");
        }
        if (r.elapsedMs > 0) sb.append("耗时：").append(r.elapsedMs).append(" ms\n");
        sb.append("方式：").append("bridge".equals(r.via) ? "桥接 bot.mjs 直连模型（和真实聊天同一条路径）" : "App 直连模型").append("\n");
        if (r.note != null && !r.note.isEmpty()) sb.append("\n提示：").append(r.note);
        return sb.toString().trim();
    }
}
