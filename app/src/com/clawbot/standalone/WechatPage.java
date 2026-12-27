package com.clawbot.standalone;

import android.app.AlertDialog;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** 第 3 页：微信 AI 配置（人设 / 回复 / 定时主动推送） */
public class WechatPage {
    private final MainActivity act;
    public final View view;

    private EditText etPrompt, etReplyMax, etTimeoutSec;
    private Switch swContext, swSchedEnabled, swEveryHalf, swRequireSources;
    private EditText etQuietStart, etQuietEnd, etFunSlots, etFunMin, etFunMax, etChatMin, etChatMax, etTopics;
    private RadioGroup rgSearch;
    private RadioButton rbSearchBuiltin, rbSearchBing, rbSearchSearx;
    private EditText etSearchEndpoint, etSearchKey;
    private CheckBox cbShowSearchKey;
    private static final String HINT_BING = "https://api.bing.microsoft.com/v7.0/search（可留空用默认）";
    private static final String HINT_SEARX = "https://你的 SearXNG 实例地址（如 https://searx.be）";

    public WechatPage(MainActivity act) {
        this.act = act;
        ScrollView sv = new ScrollView(act);
        sv.setFillViewport(true);
        LinearLayout box = Ui.vertical(act);
        int pad = Ui.dp(act, 12);
        box.setPadding(pad, pad, pad, Ui.dp(act, 28));
        sv.addView(box, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        this.view = sv;

        // ---------- 人设 ----------
        box.addView(Ui.section(act, "AI 人设（systemPrompt）"));
        LinearLayout c1 = Ui.card(act);
        etPrompt = Ui.etMultiline(act, "写给 AI 的人设与说话风格…", "");
        c1.addView(etPrompt);
        TextView tip1 = Ui.hint(act, "这段会作为 system 消息放在每次请求最前面（bot.mjs 的 systemPrompt）。留空 = 不注入人设。");
        tip1.setPadding(0, Ui.dp(act, 6), 0, Ui.dp(act, 6));
        c1.addView(tip1);
        Button btnResetPrompt = Ui.btn(act, "恢复默认人设", false);
        c1.addView(btnResetPrompt, Ui.margins(act, Ui.matchWrap(), 0, 0, 0, 0));
        btnResetPrompt.setOnClickListener(v -> {
            JSONObject dw = ConfigStore.defaults(act).optJSONObject("wechat");
            String dp = dw == null ? "" : dw.optString("systemPrompt", "");
            etPrompt.setText(dp);
            Ui.toast(act, "已填回默认人设（点保存才生效）");
        });
        box.addView(c1);

        // ---------- 回复与上下文 ----------
        box.addView(Ui.section(act, "回复与上下文"));
        LinearLayout c2 = Ui.card(act);
        c2.addView(fieldLabel("单条回复最长字数（replyMaxChars，200–20000）"));
        etReplyMax = Ui.etNumber(act, "3800", "");
        c2.addView(etReplyMax);
        c2.addView(fieldLabel("等 AI 回复的超时（秒，15–600）"));
        etTimeoutSec = Ui.etNumber(act, "240", "");
        c2.addView(etTimeoutSec);
        swContext = new Switch(act);
        swContext.setText("带上下文（context.enabled：同一会话续接，换模型自动新开会话）");
        swContext.setTextSize(13f);
        swContext.setTextColor(Ui.TEXT);
        swContext.setPadding(0, Ui.dp(act, 10), 0, 0);
        c2.addView(swContext);
        box.addView(c2);

        // ---------- 定时主动推送 ----------
        box.addView(Ui.section(act, "定时主动推送"));
        LinearLayout c3 = Ui.card(act);
        swSchedEnabled = new Switch(act);
        swSchedEnabled.setText("开启定时推送（scheduled.enabled）");
        swSchedEnabled.setTextSize(13f);
        swSchedEnabled.setTextColor(Ui.TEXT);
        c3.addView(swSchedEnabled);
        swEveryHalf = new Switch(act);
        swEveryHalf.setText("每半点发一条（everyHalfHour：比如 08:30、09:30…）");
        swEveryHalf.setTextSize(13f);
        swEveryHalf.setTextColor(Ui.TEXT);
        swEveryHalf.setPadding(0, Ui.dp(act, 6), 0, 0);
        c3.addView(swEveryHalf);

        c3.addView(fieldLabel("免打扰开始小时（0–23，此时段内不发）"));
        etQuietStart = Ui.etNumber(act, "0", "");
        c3.addView(etQuietStart);
        c3.addView(fieldLabel("免打扰结束小时（0–23，到这个整点后恢复）"));
        etQuietEnd = Ui.etNumber(act, "7", "");
        c3.addView(etQuietEnd);
        TextView tipQ = Ui.hint(act, "例：开始 0、结束 7 = 凌晨 0:00–7:00 不发；开始和结束填一样 = 不设免打扰。支持跨夜（如 23→7）。");
        tipQ.setPadding(0, Ui.dp(act, 4), 0, 0);
        c3.addView(tipQ);

        c3.addView(fieldLabel("趣事固定推送时间（HH:MM，逗号分隔；可留空）"));
        etFunSlots = Ui.etSingle(act, "07:00,19:00", "");
        etFunSlots.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        c3.addView(etFunSlots);
        TextView tipF = Ui.hint(act, "比如 07:00、19:00；留空表示只靠「每半点」推。格式 7:00 会自动补成 07:00。");
        tipF.setPadding(0, Ui.dp(act, 4), 0, 0);
        c3.addView(tipF);
        box.addView(c3);

        // ---------- 推送内容 ----------
        box.addView(Ui.section(act, "推送内容设置"));
        LinearLayout c4 = Ui.card(act);
        LinearLayout r1 = Ui.horizontal(act);
        LinearLayout col1 = Ui.vertical(act);
        col1.addView(fieldLabel("趣事每次生成条数·最少（1–5）"));
        etFunMin = Ui.etNumber(act, "2", "");
        col1.addView(etFunMin);
        LinearLayout col2 = Ui.vertical(act);
        col2.addView(fieldLabel("趣事条数·最多"));
        etFunMax = Ui.etNumber(act, "3", "");
        col2.addView(etFunMax);
        r1.addView(col1, Ui.margins(act, Ui.weight1(), 0, 0, 6, 0));
        r1.addView(col2, Ui.margins(act, Ui.weight1(), 6, 0, 0, 0));
        c4.addView(r1);

        LinearLayout r2 = Ui.horizontal(act);
        LinearLayout col3 = Ui.vertical(act);
        col3.addView(fieldLabel("闲聊条数·最少（1–5）"));
        etChatMin = Ui.etNumber(act, "1", "");
        col3.addView(etChatMin);
        LinearLayout col4 = Ui.vertical(act);
        col4.addView(fieldLabel("闲聊条数·最多"));
        etChatMax = Ui.etNumber(act, "2", "");
        col4.addView(etChatMax);
        r2.addView(col3, Ui.margins(act, Ui.weight1(), 0, Ui.dp(act, 6), 6, 0));
        r2.addView(col4, Ui.margins(act, Ui.weight1(), 6, Ui.dp(act, 6), 0, 0));
        c4.addView(r2);

        c4.addView(fieldLabel("关注方向（searchTopics，写给 AI 的选题说明）"));
        etTopics = Ui.etMultiline(act, "科技圈为主（AI、数码、硬件…）", "");
        c4.addView(etTopics);
        swRequireSources = new Switch(act);
        swRequireSources.setText("要求附信息来源链接（requireSources，只允许真实可查的链接）");
        swRequireSources.setTextSize(13f);
        swRequireSources.setTextColor(Ui.TEXT);
        swRequireSources.setPadding(0, Ui.dp(act, 8), 0, 0);
        c4.addView(swRequireSources);
        box.addView(c4);

        // ---------- 联网搜索（可选） ----------
        box.addView(Ui.section(act, "联网搜索（可选）"));
        LinearLayout c5 = Ui.card(act);
        rgSearch = new RadioGroup(act);
        rgSearch.setOrientation(RadioGroup.VERTICAL);
        rbSearchBuiltin = new RadioButton(act);
        rbSearchBuiltin.setText("内置联网搜索（百度 + Bing + 热点榜单，免配置默认）");
        rbSearchBing = new RadioButton(act);
        rbSearchBing.setText("Bing Web Search API（官方接口，填 Key）");
        rbSearchSearx = new RadioButton(act);
        rbSearchSearx.setText("SearXNG（自建/公共实例，填实例地址）");
        for (RadioButton rb : new RadioButton[]{rbSearchBuiltin, rbSearchBing, rbSearchSearx}) {
            rb.setTextSize(13f);
            rb.setTextColor(Ui.TEXT);
            rgSearch.addView(rb);
        }
        c5.addView(rgSearch);
        c5.addView(fieldLabel("接口地址（endpoint，可留空用默认）"));
        etSearchEndpoint = Ui.etSingle(act, HINT_BING, "");
        c5.addView(etSearchEndpoint);
        c5.addView(fieldLabel("API Key / Token（Bing API 必填；SearXNG 一般不用，内置抓取不需要）"));
        etSearchKey = Ui.et(act, "粘贴 Key / Token（可不填）", "", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        c5.addView(etSearchKey, Ui.margins(act, Ui.matchWrap(), 0, Ui.dp(act, 3), 0, 0));
        cbShowSearchKey = new CheckBox(act);
        cbShowSearchKey.setText("显示 Key");
        cbShowSearchKey.setTextSize(12f);
        cbShowSearchKey.setTextColor(Ui.SUB);
        c5.addView(cbShowSearchKey);
        TextView tipSearch = Ui.hint(act, "普通聊天里让 AI 搜/查最新信息，以及定时生成（趣事/闲聊）时，每次生成最多搜 2 次，把结果作为「搜索参考」交给模型；没结果就如实说查不到，不会编造链接。内置抓取受 Bing 页面变动影响；自定义搜索失败会自动退回内置抓取。");
        tipSearch.setPadding(0, Ui.dp(act, 4), 0, 0);
        c5.addView(tipSearch);
        box.addView(c5);

        rgSearch.setOnCheckedChangeListener((g, id) -> updateSearchHints());
        cbShowSearchKey.setOnCheckedChangeListener((b, checked) -> {
            if (checked) etSearchKey.setTransformationMethod(android.text.method.HideReturnsTransformationMethod.getInstance());
            else etSearchKey.setTransformationMethod(android.text.method.PasswordTransformationMethod.getInstance());
            etSearchKey.setSelection(etSearchKey.getText() == null ? 0 : etSearchKey.getText().length());
        });

        // ---------- 按钮 ----------
        LinearLayout btns = Ui.horizontal(act);
        btns.setPadding(0, Ui.dp(act, 14), 0, 0);
        Button bSave = Ui.btn(act, "保存并生效", true);
        Button bReload = Ui.btn(act, "重新载入", false);
        btns.addView(bSave, Ui.margins(act, Ui.weight1(), 0, 0, 4, 0));
        btns.addView(bReload, Ui.margins(act, Ui.weight1(), 4, 0, 0, 0));
        box.addView(btns);
        Button bResetAll = Ui.btn(act, "恢复默认微信配置", false);
        box.addView(bResetAll, Ui.margins(act, Ui.matchWrap(), 0, Ui.dp(act, 10), 0, 0));

        bSave.setOnClickListener(v -> onSave());
        bReload.setOnClickListener(v -> { loadFromConfig(); Ui.toast(act, "已重新载入"); });
        bResetAll.setOnClickListener(v -> new AlertDialog.Builder(act)
                .setTitle("恢复默认微信配置")
                .setMessage("会把「人设 / 回复与上下文 / 定时推送 / 推送内容」全部换回默认值（API 配置和上面的联网搜索设置不受影响）。继续？")
                .setNegativeButton("取消", null)
                .setPositiveButton("恢复默认", (d, w) -> {
                    JSONObject dw = ConfigStore.defaults(act).optJSONObject("wechat");
                    if (dw == null) return;
                    JSONObject wObj = ConfigStore.wechat(act);
                    JSONObject copy = ConfigStore.copyJson(dw);
                    java.util.Iterator<String> it = copy.keys();
                    while (it.hasNext()) {
                        String k = it.next();
                        ConfigStore.put(wObj, k, copy.opt(k));
                    }
                    loadFromConfig();
                    saveApply();
                })
                .show());
    }

    private TextView fieldLabel(String s) {
        TextView t = Ui.tv(act, s, 12.5f, Ui.SUB, false);
        t.setPadding(0, Ui.dp(act, 8), 0, Ui.dp(act, 3));
        return t;
    }

    public void onShow() { loadFromConfig(); }
    public void onHide() {}

    private void updateSearchHints() {
        if (rbSearchSearx.isChecked()) {
            etSearchEndpoint.setHint(HINT_SEARX);
            etSearchKey.setHint("SearXNG 需要认证时的 Bearer Token（可不填）");
        } else if (rbSearchBing.isChecked()) {
            etSearchEndpoint.setHint(HINT_BING);
            etSearchKey.setHint("Bing Web Search API Key（必填）");
        } else {
            etSearchEndpoint.setHint("内置抓取不需要填地址");
            etSearchKey.setHint("内置抓取不需要 Key");
        }
    }

    private static String arrToText(JSONArray a, String sep) {
        if (a == null) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < a.length(); i++) {
            if (i > 0) sb.append(sep);
            sb.append(a.optString(i, ""));
        }
        return sb.toString();
    }

    private void loadFromConfig() {
        JSONObject w = ConfigStore.wechat(act);
        JSONObject s = ConfigStore.scheduled(act);
        JSONObject c = ConfigStore.contextCfg(act);
        etPrompt.setText(w.optString("systemPrompt", ""));
        etReplyMax.setText(String.valueOf(w.optInt("replyMaxChars", 3800)));
        etTimeoutSec.setText(String.valueOf(Math.max(1, w.optInt("timeoutMs", 240000) / 1000)));
        swContext.setChecked(c.optBoolean("enabled", true));

        swSchedEnabled.setChecked(s.optBoolean("enabled", true));
        swEveryHalf.setChecked(s.optBoolean("everyHalfHour", true));
        etQuietStart.setText(String.valueOf(s.optInt("quietStart", 0)));
        etQuietEnd.setText(String.valueOf(s.optInt("quietEnd", 7)));
        etFunSlots.setText(arrToText(s.optJSONArray("funSlots"), ", "));
        JSONArray fc = s.optJSONArray("funCount");
        etFunMin.setText(String.valueOf(fc != null && fc.length() > 0 ? fc.optInt(0, 2) : 2));
        etFunMax.setText(String.valueOf(fc != null && fc.length() > 1 ? fc.optInt(1, 3) : 3));
        JSONArray cc = s.optJSONArray("chatCount");
        etChatMin.setText(String.valueOf(cc != null && cc.length() > 0 ? cc.optInt(0, 1) : 1));
        etChatMax.setText(String.valueOf(cc != null && cc.length() > 1 ? cc.optInt(1, 2) : 2));
        etTopics.setText(s.optString("searchTopics", ""));
        swRequireSources.setChecked(s.optBoolean("requireSources", true));

        JSONObject sr = ConfigStore.searchCfg(act);
        String sp = sr.optString("provider", "builtin");
        if ("bing-api".equals(sp)) rbSearchBing.setChecked(true);
        else if ("searxng".equals(sp)) rbSearchSearx.setChecked(true);
        else rbSearchBuiltin.setChecked(true);
        etSearchEndpoint.setText(sr.optString("endpoint", ""));
        etSearchKey.setText(sr.optString("apiKey", ""));
        etSearchKey.setTransformationMethod(android.text.method.PasswordTransformationMethod.getInstance());
        cbShowSearchKey.setChecked(false);
        updateSearchHints();
    }

    private static int parseIntOr(EditText et, String name, int min, int max, String errSuffix) {
        String s = Ui.str(et);
        if (s.isEmpty()) throw new IllegalArgumentException(name + " 不能为空" + errSuffix);
        try {
            int v = Integer.parseInt(s);
            if (v < min || v > max) throw new IllegalArgumentException(name + " 要在 " + min + "–" + max + " 之间" + errSuffix);
            return v;
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(name + " 要填整数" + errSuffix);
        }
    }

    private void onSave() {
        final int replyMax, timeoutSec, quietStart, quietEnd, funMin, funMax, chatMin, chatMax;
        final String prompt, topics;
        final String searchProvider, searchEndpoint, searchKey;
        final List<String> slots = new ArrayList<>();
        try {
            prompt = Ui.str(etPrompt);
            replyMax = parseIntOr(etReplyMax, "单条回复最长字数", 200, 20000, "");
            timeoutSec = parseIntOr(etTimeoutSec, "超时秒数", 15, 600, "");
            quietStart = parseIntOr(etQuietStart, "免打扰开始小时", 0, 23, "");
            quietEnd = parseIntOr(etQuietEnd, "免打扰结束小时", 0, 23, "");
            funMin = parseIntOr(etFunMin, "趣事最少条数", 1, 5, "");
            funMax = parseIntOr(etFunMax, "趣事最多条数", 1, 5, "");
            chatMin = parseIntOr(etChatMin, "闲聊最少条数", 1, 5, "");
            chatMax = parseIntOr(etChatMax, "闲聊最多条数", 1, 5, "");
            if (funMin > funMax) throw new IllegalArgumentException("趣事条数：最少不能大于最多");
            if (chatMin > chatMax) throw new IllegalArgumentException("闲聊条数：最少不能大于最多");

            String rawSlots = Ui.str(etFunSlots);
            if (!rawSlots.isEmpty()) {
                for (String tok : rawSlots.split("[,，、;；\\s]+")) {
                    if (tok.isEmpty()) continue;
                    String norm = normHHMM(tok);
                    if (norm == null) throw new IllegalArgumentException("固定推送时间「" + tok + "」格式不对，要像 07:00 / 19:30");
                    if (!slots.contains(norm)) slots.add(norm);
                }
            }

            topics = Ui.str(etTopics).replace('\n', ' ').trim();
            if (topics.isEmpty()) throw new IllegalArgumentException("关注方向不能为空（不想自定义可以直接点「恢复默认微信配置」）");

            if (rbSearchBing.isChecked()) searchProvider = "bing-api";
            else if (rbSearchSearx.isChecked()) searchProvider = "searxng";
            else searchProvider = "builtin";
            searchEndpoint = Ui.str(etSearchEndpoint);
            searchKey = Ui.str(etSearchKey);
            if (!searchEndpoint.isEmpty() && !(searchEndpoint.startsWith("http://") || searchEndpoint.startsWith("https://"))) {
                throw new IllegalArgumentException("搜索接口地址需以 http:// 或 https:// 开头（不需要就留空）");
            }
            if ("bing-api".equals(searchProvider) && searchKey.isEmpty()) {
                throw new IllegalArgumentException("Bing Web Search API 需要填 API Key（不想填就选「内置联网搜索」）");
            }
            if ("searxng".equals(searchProvider) && searchEndpoint.isEmpty()) {
                throw new IllegalArgumentException("SearXNG 需要填实例地址（http:// 或 https:// 开头）");
            }
        } catch (IllegalArgumentException e) {
            Ui.toast(act, e.getMessage());
            return;
        }

        JSONObject w = ConfigStore.wechat(act);
        JSONObject s = ConfigStore.scheduled(act);
        JSONObject c = ConfigStore.contextCfg(act);
        ConfigStore.put(w, "systemPrompt", prompt);
        ConfigStore.put(w, "replyMaxChars", replyMax);
        ConfigStore.put(w, "timeoutMs", timeoutSec * 1000);
        ConfigStore.put(c, "enabled", swContext.isChecked());
        ConfigStore.put(s, "enabled", swSchedEnabled.isChecked());
        ConfigStore.put(s, "everyHalfHour", swEveryHalf.isChecked());
        ConfigStore.put(s, "quietStart", quietStart);
        ConfigStore.put(s, "quietEnd", quietEnd);
        JSONArray arr = new JSONArray();
        for (String x : slots) arr.put(x);
        ConfigStore.put(s, "funSlots", arr);
        ConfigStore.put(s, "searchTopics", topics);
        ConfigStore.put(s, "requireSources", swRequireSources.isChecked());
        JSONArray fc = new JSONArray();
        fc.put(funMin);
        fc.put(funMax);
        ConfigStore.put(s, "funCount", fc);
        JSONArray cc = new JSONArray();
        cc.put(chatMin);
        cc.put(chatMax);
        ConfigStore.put(s, "chatCount", cc);

        JSONObject sr = ConfigStore.searchCfg(act);
        ConfigStore.put(sr, "provider", searchProvider);
        ConfigStore.put(sr, "endpoint", "builtin".equals(searchProvider) ? "" : searchEndpoint);
        ConfigStore.put(sr, "apiKey", "builtin".equals(searchProvider) ? "" : searchKey);

        saveApply();
    }

    /** "7:00" / "07:00" / "19:30" → "HH:MM"；不合法返回 null */
    static String normHHMM(String s) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("^(\\d{1,2}):(\\d{2})$").matcher(s.trim());
        if (!m.matches()) return null;
        int h = Integer.parseInt(m.group(1));
        int mi = Integer.parseInt(m.group(2));
        if (h < 0 || h > 23 || mi < 0 || mi > 59) return null;
        return String.format(java.util.Locale.US, "%02d:%02d", h, mi);
    }

    private void saveApply() {
        final AlertDialog pd = Ui.progress(act, "正在保存并下发…");
        act.bg(() -> {
            Actions.ApplyResult r = Actions.saveAndApplySync(act);
            act.ui(() -> {
                try { pd.dismiss(); } catch (Exception ignored) {}
                if (r.saved && r.synced && r.reloaded) Ui.toast(act, r.message);
                else Ui.alertScroll(act, "保存结果", r.message + (r.syncNote != null && !r.syncNote.isEmpty() ? "\n\n" + r.syncNote : ""), false);
            });
        });
    }
}