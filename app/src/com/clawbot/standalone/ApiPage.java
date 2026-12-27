package com.clawbot.standalone;

import android.app.AlertDialog;
import android.content.Intent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

/** 第 2 页：API 配置列表 */
public class ApiPage {
    private final MainActivity act;
    public final View view;
    private final LinearLayout listBox;
    private final TextView tvActive;

    public ApiPage(MainActivity act) {
        this.act = act;
        ScrollView sv = new ScrollView(act);
        sv.setFillViewport(true);
        LinearLayout box = Ui.vertical(act);
        int pad = Ui.dp(act, 12);
        box.setPadding(pad, pad, pad, Ui.dp(act, 28));
        sv.addView(box, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        this.view = sv;

        box.addView(Ui.section(act, "当前生效"));
        LinearLayout c0 = Ui.card(act);
        tvActive = Ui.tv(act, "—", 14f, Ui.TEXT, true);
        c0.addView(tvActive);
        TextView tip = Ui.hint(act, "对话引擎直连模型 API（不再依赖 DSH Go / headless）：保存后会写入 App 私有配置、同步进 rootfs 的 /root/.clawbot/config.json，并让 bot.mjs 重新加载。\n「测试连接」优先走桥接的 /test（和真实聊天同一条直连请求）；桥接没运行时退回 App 直连测试。\nAPI Key 只存在 App 私有目录（权限 600），同步进 rootfs 后同样 600；不会写进日志，也不会出现在控制接口的返回值里。");
        tip.setPadding(0, Ui.dp(act, 6), 0, 0);
        c0.addView(tip);
        box.addView(c0);

        box.addView(Ui.section(act, "API 列表"));
        listBox = Ui.vertical(act);
        box.addView(listBox);

        Button btnAdd = Ui.btn(act, "＋ 添加 API", true);
        box.addView(btnAdd, Ui.margins(act, Ui.matchWrap(), 0, 10, 0, 0));
        btnAdd.setOnClickListener(v -> {
            Intent i = new Intent(act, ProviderEditActivity.class);
            i.putExtra("index", -1);
            act.startActivity(i);
        });

        TextView foot = Ui.hint(act, "最多可配多套 API；聊天和定时消息都用「默认」那一套。切换默认后建议直接「重启」桥接一次。");
        foot.setPadding(Ui.dp(act, 6), Ui.dp(act, 12), Ui.dp(act, 6), 0);
        box.addView(foot);
    }

    public void onShow() { renderList(); }
    public void onHide() {}

    private static String maskKey(String k) {
        if (k == null) return "";
        k = k.trim();
        if (k.isEmpty()) return "未填写";
        if (k.length() <= 4) return "已填写（••••）";
        return "已填写（••••" + k.substring(k.length() - 4) + "）";
    }

    private static String effortLabel(JSONObject p) {
        String eff = p.optString("reasoningEffort", "").trim();
        boolean send = p.optBoolean("sendReasoningEffort", false);
        String base = "思考强度：" + (eff.isEmpty() ? "不指定" : eff);
        if (send && !eff.isEmpty()) return base + "（随请求发送 reasoning_effort）";
        return base + "（请求里不发 reasoning_effort）";
    }

    private static String shortUrl(String u) {
        if (u == null) return "";
        return u.length() > 56 ? u.substring(0, 56) + "…" : u;
    }

    private void renderList() {
        listBox.removeAllViews();
        JSONArray arr = ConfigStore.providers(act);
        String active = ConfigStore.activeId(act);
        JSONObject ap = ConfigStore.activeProvider(act);
        if (ap == null) {
            tvActive.setText("还没有 API 配置（去下面点「添加 API」新建一套，对话引擎会直连模型 API）");
        } else {
            tvActive.setText(ap.optString("name", ap.optString("id", "")) + " · " + ap.optString("protocol", "openai-completions") + " · " + ap.optString("defaultModel", "（未选模型）") + " · " + effortLabel(ap));
        }
        if (arr.length() == 0) {
            TextView empty = Ui.hint(act, "还没有 API 配置。点下面「添加 API」新建一套吧～");
            empty.setPadding(Ui.dp(act, 8), 0, Ui.dp(act, 8), 0);
            listBox.addView(empty);
            return;
        }
        for (int i = 0; i < arr.length(); i++) {
            final int idx = i;
            final JSONObject p = arr.optJSONObject(i);
            if (p == null) continue;
            final String id = p.optString("id", "");
            final String name = p.optString("name", id);
            boolean isActive = id.equals(active) || (active.isEmpty() && i == 0);

            LinearLayout card = Ui.card(act);
            LinearLayout head = Ui.horizontal(act);
            head.addView(Ui.tv(act, name, 16f, Ui.TEXT, true));
            if (isActive) {
                TextView chip = Ui.chip(act, "默认", Ui.PRIMARY_DARK, Ui.CHIP_BG);
                head.addView(chip, Ui.margins(act, Ui.wrapWrap(), 8, 0, 0, 0));
            }
            card.addView(head);

            TextView l1 = Ui.tv(act, p.optString("protocol", "openai-completions") + " · " + shortUrl(p.optString("baseURL", "")), 12f, Ui.SUB, false);
            l1.setPadding(0, Ui.dp(act, 3), 0, 0);
            card.addView(l1);

            TextView l2 = Ui.tv(act, "模型：" + (p.optString("defaultModel", "").isEmpty() ? "（未选）" : p.optString("defaultModel", "")) + " · " + effortLabel(p), 13f, Ui.TEXT, false);
            l2.setPadding(0, Ui.dp(act, 5), 0, 0);
            card.addView(l2);

            TextView l3 = Ui.tv(act, "API Key：" + maskKey(p.optString("apiKey", "")), 12f, Ui.SUB, false);
            l3.setPadding(0, Ui.dp(act, 3), 0, 0);
            card.addView(l3);

            JSONArray ms = p.optJSONArray("models");
            TextView l4 = Ui.tv(act, "共 " + (ms == null ? 0 : ms.length()) + " 个模型 · id: " + id, 12f, Ui.SUB, false);
            l4.setPadding(0, Ui.dp(act, 3), 0, Ui.dp(act, 8));
            card.addView(l4);

            LinearLayout btns = Ui.horizontal(act);
            Button bEdit = Ui.btnSmall(act, "编辑", true);
            Button bTest = Ui.btnSmall(act, "测试连接", false);
            Button bDefault = Ui.btnSmall(act, isActive ? "已是默认" : "设为默认", false);
            Button bDel = Ui.btnSmall(act, "删除", false);
            bDefault.setEnabled(!isActive);
            bDefault.setAlpha(isActive ? 0.45f : 1f);
            btns.addView(bEdit, Ui.margins(act, Ui.weight1(), 0, 0, 2, 0));
            btns.addView(bTest, Ui.margins(act, Ui.weight1(), 2, 0, 2, 0));
            btns.addView(bDefault, Ui.margins(act, Ui.weight1(), 2, 0, 2, 0));
            btns.addView(bDel, Ui.margins(act, Ui.weight1(), 2, 0, 0, 0));
            card.addView(btns);
            Button bModels = Ui.btnSmall(act, "刷新模型（自动拉取 /models）", false);
            card.addView(bModels, Ui.margins(act, Ui.matchWrap(), 0, Ui.dp(act, 6), 0, 0));
            bModels.setOnClickListener(v -> onRefreshModels(idx, name));
            listBox.addView(card);

            bEdit.setOnClickListener(v -> {
                Intent it = new Intent(act, ProviderEditActivity.class);
                it.putExtra("index", idx);
                act.startActivity(it);
            });
            bTest.setOnClickListener(v -> doTest(id, name));
            bDefault.setOnClickListener(v -> {
                ConfigStore.put(ConfigStore.api(act), "active", id);
                applyAsync();
            });
            bDel.setOnClickListener(v -> new AlertDialog.Builder(act)
                    .setTitle("删除 API")
                    .setMessage("确定删除「" + name + "」吗？")
                    .setNegativeButton("取消", null)
                    .setPositiveButton("删除", (d, w) -> {
                        JSONArray cur = ConfigStore.providers(act);
                        JSONArray out = new JSONArray();
                        for (int k = 0; k < cur.length(); k++) {
                            if (k == idx) continue;
                            JSONObject o = cur.optJSONObject(k);
                            if (o != null) out.put(o);
                        }
                        ConfigStore.put(ConfigStore.api(act), "providers", out);
                        String curActive = ConfigStore.activeId(act);
                        if (curActive.equals(id) || curActive.isEmpty()) {
                            String nextId = "";
                            if (out.length() > 0) {
                                JSONObject first = out.optJSONObject(0);
                                if (first != null) nextId = first.optString("id", "");
                            }
                            ConfigStore.put(ConfigStore.api(act), "active", nextId);
                        }
                        applyAsync();
                    })
                    .show());
        }
    }

    private void applyAsync() {
        act.bg(() -> {
            Actions.ApplyResult r = Actions.saveAndApplySync(act);
            act.ui(() -> {
                Ui.toast(act, r.message);
                renderList();
            });
        });
    }

    private void onRefreshModels(final int idx, final String name) {
        JSONArray arr = ConfigStore.providers(act);
        JSONObject p = (idx >= 0 && idx < arr.length()) ? arr.optJSONObject(idx) : null;
        if (p == null) { Ui.toast(act, "找不到这个 API 配置"); return; }
        final String protocol = ModelFetcher.normProtocol(p.optString("protocol", "openai-completions"));
        final String base = p.optString("baseURL", "").trim();
        final String key = p.optString("apiKey", "").trim();
        if (base.isEmpty() || key.isEmpty()) { Ui.toast(act, "先点「编辑」补全 Base URL 和 API Key 再刷新"); return; }
        final AlertDialog pd = Ui.progress(act, "正在刷新「" + name + "」的模型列表…\n最多约 15 秒（GET {Base URL}/models）");
        act.bg(() -> {
            final ModelFetcher.Result res = ModelFetcher.fetch(protocol, base, key);
            if (!res.ok) {
                final String err = res.error;
                act.ui(() -> {
                    try { pd.dismiss(); } catch (Exception ignored) {}
                    Ui.alertScroll(act, "刷新模型列表失败", err, false);
                });
                return;
            }
            JSONArray curArr = ConfigStore.providers(act);
            JSONObject curP = (idx < curArr.length()) ? curArr.optJSONObject(idx) : null;
            if (curP == null) {
                act.ui(() -> { try { pd.dismiss(); } catch (Exception ignored) {} Ui.toast(act, "配置已被删除"); });
                return;
            }
            String oldDefault = curP.optString("defaultModel", "");
            int added = ModelFetcher.mergeModels(curP, res.models, null);
            String newDefault = ModelFetcher.fixDefaultModel(curP);
            ConfigStore.put(ConfigStore.api(act), "providers", curArr);
            final Actions.ApplyResult ar = Actions.saveAndApplySync(act);
            final int fadded = added;
            final boolean defChanged = !oldDefault.equals(newDefault);
            final String fdef = newDefault;
            act.ui(() -> {
                try { pd.dismiss(); } catch (Exception ignored) {}
                String extra = fadded > 0 ? ("新增 " + fadded + " 个模型") : "没有新模型（已有的都保留了）";
                if (defChanged) extra += " · 默认模型自动设为 " + fdef;
                Ui.toast(act, "模型列表已刷新：" + extra + " · " + ar.message);
                renderList();
            });
        });
    }

    private void doTest(final String id, final String name) {
        final AlertDialog pd = Ui.progress(act, "正在测试「" + name + "」…\n最多约 90 秒（桥接直连模型 / App 直连）");
        Actions.testProvider(act, id, res -> act.ui(() -> {
            try { pd.dismiss(); } catch (Exception ignored) {}
            Ui.alertScroll(act, "测试连接 · " + name, Actions.testResultMessage(res), false);
        }));
    }
}