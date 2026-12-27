package com.clawbot.standalone;

import android.app.AlertDialog;
import android.content.DialogInterface;
import android.os.Bundle;
import android.text.InputType;
import android.text.method.HideReturnsTransformationMethod;
import android.text.method.PasswordTransformationMethod;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.ArrayAdapter;
import android.widget.AutoCompleteTextView;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 添加 / 编辑一套 API 配置（provider） */
public class ProviderEditActivity extends android.app.Activity {
    private static final String[] EFFORT_LABELS = {"不指定（不写 reasoningEffort）", "off", "low", "medium", "high"};
    private static final String[] EFFORT_VALUES = {"", "off", "low", "medium", "high"};

    private int index = -1;
    private JSONObject prov;

    private EditText etName, etProtocol, etBase, etKey;
    private CheckBox cbShowKey, cbSendEffort;
    private Spinner spModel, spEffort;
    private LinearLayout modelsBox;
    private TextView tvModelsEmpty;
    private final List<String> modelIds = new ArrayList<>();
    private boolean loading = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        try { getWindow().setStatusBarColor(Ui.PRIMARY_DARK); } catch (Exception ignored) {}
        index = getIntent().getIntExtra("index", -1);
        JSONArray arr = ConfigStore.providers(this);
        if (index >= 0 && index < arr.length() && arr.optJSONObject(index) != null) {
            prov = ConfigStore.copyJson(arr.optJSONObject(index));
        } else {
            index = -1;
            prov = newProvider();
        }
        setContentView(buildUi());
        loadIntoUi();
    }

    private JSONObject newProvider() {
        JSONObject p = new JSONObject();
        ConfigStore.put(p, "id", ConfigStore.newProviderId(this));
        ConfigStore.put(p, "name", "");
        ConfigStore.put(p, "protocol", "openai-completions");
        ConfigStore.put(p, "baseURL", "");
        ConfigStore.put(p, "apiKey", "");
        ConfigStore.put(p, "defaultModel", "");
        ConfigStore.put(p, "reasoningEffort", "");
        ConfigStore.put(p, "sendReasoningEffort", false);
        ConfigStore.put(p, "models", new JSONArray());
        return p;
    }

    private View buildUi() {
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(Ui.BG);
        sv.setFillViewport(true);
        LinearLayout box = Ui.vertical(this);
        int pad = Ui.dp(this, 14);
        box.setPadding(pad, pad, pad, Ui.dp(this, 28));
        sv.addView(box, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView title = Ui.tv(this, (index >= 0 ? "编辑 API" : "添加 API"), 20f, Ui.TEXT, true);
        box.addView(title);
        TextView sub = Ui.hint(this, "配置会保存在 App 私有目录，并同步给 rootfs 里的 bot.mjs 使用（对话引擎直连模型 API，不依赖 DSH Go）。");
        sub.setPadding(0, Ui.dp(this, 3), 0, Ui.dp(this, 6));
        box.addView(sub);

        // ---------- 基本信息 ----------
        box.addView(Ui.section(this, "基本信息"));
        LinearLayout c1 = Ui.card(this);
        c1.addView(fieldLabel("名称"));
        etName = Ui.etSingle(this, "例如：我的 API", "");
        c1.addView(etName);
        c1.addView(fieldLabel("协议（api）"));
        AutoCompleteTextView ac = new AutoCompleteTextView(this);
        ac.setHint("openai-completions");
        ac.setThreshold(1);
        ac.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_dropdown_item_1line,
                new String[]{"openai-completions", "anthropic-messages", "google-generative-ai"}));
        ac.setTextSize(14f);
        ac.setTextColor(Ui.TEXT);
        ac.setHintTextColor(0xFF9CA3AF);
        ac.setBackground(Ui.roundedStroke(Ui.INPUT_BG, Ui.BORDER, 1, 10, this));
        ac.setPadding(Ui.dp(this, 10), Ui.dp(this, 8), Ui.dp(this, 10), Ui.dp(this, 8));
        ac.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        etProtocol = ac;
        c1.addView(etProtocol);
        TextView protoTip = Ui.hint(this, "只支持三种协议（URL 拼接规则和 bot.mjs 完全一致）：\n• openai-completions：Base URL 填 …/v1，请求 {base}/chat/completions\n• anthropic-messages：填 …/v1（如 https://api.anthropic.com/v1），请求 {base}/messages（不再自动补 /v1）\n• google-generative-ai：填 …/v1beta，请求 {base}/models/{模型}:generateContent?key=…");
        protoTip.setPadding(0, Ui.dp(this, 4), 0, 0);
        c1.addView(protoTip);
        c1.addView(fieldLabel("Base URL"));
        etBase = Ui.etSingle(this, "https://…（按上面协议说明填到 /v1 或 /v1beta）", "");
        c1.addView(etBase);
        box.addView(c1);

        // ---------- 凭据 ----------
        box.addView(Ui.section(this, "凭据"));
        LinearLayout c2 = Ui.card(this);
        c2.addView(fieldLabel("API Key（必填）"));
        etKey = Ui.et(this, "粘贴 API Key（sk-…）", "", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        c2.addView(etKey, Ui.margins(this, Ui.matchWrap(), 0, Ui.dp(this, 4), 0, 0));
        cbShowKey = new CheckBox(this);
        cbShowKey.setText("显示 Key");
        cbShowKey.setTextSize(12f);
        cbShowKey.setTextColor(Ui.SUB);
        c2.addView(cbShowKey);
        TextView keyTip = Ui.hint(this, "独立版没有「沿用 DSH 凭据」：Key 只保存在 App 私有目录（600），保存后同步进 rootfs 的 /root/.clawbot/config.json（同样 600），由 bot.mjs 直连模型时放在请求头里；不会写进日志，也不会出现在控制接口返回值里。");
        keyTip.setPadding(0, Ui.dp(this, 4), 0, 0);
        c2.addView(keyTip);
        box.addView(c2);

        cbShowKey.setOnCheckedChangeListener((b, checked) -> {
            if (checked) etKey.setTransformationMethod(HideReturnsTransformationMethod.getInstance());
            else etKey.setTransformationMethod(PasswordTransformationMethod.getInstance());
            etKey.setSelection(etKey.getText() == null ? 0 : etKey.getText().length());
        });

        // ---------- 默认模型 ----------
        box.addView(Ui.section(this, "默认模型"));
        LinearLayout c3 = Ui.card(this);
        c3.addView(fieldLabel("聊天 / 定时推送用哪个模型"));
        spModel = new Spinner(this);
        c3.addView(spModel);
        c3.addView(fieldLabel("思考强度（reasoningEffort）"));
        spEffort = new Spinner(this);
        ArrayAdapter<String> effAdapter = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, EFFORT_LABELS);
        effAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spEffort.setAdapter(effAdapter);
        c3.addView(spEffort);
        TextView effTip = Ui.hint(this, "默认不在请求里发送 reasoning_effort（很多模型/网关不支持，会报 400 或 UNSUPPORTED_REASONING_EFFORT）。只有确认你的模型接口支持时才勾选下面这项；接口若不认，会自动去掉该字段重试一次。");
        effTip.setPadding(0, Ui.dp(this, 4), 0, 0);
        c3.addView(effTip);
        cbSendEffort = new CheckBox(this);
        cbSendEffort.setText("在请求体发送 reasoning_effort（sendReasoningEffort）");
        cbSendEffort.setTextSize(13f);
        cbSendEffort.setTextColor(Ui.TEXT);
        c3.addView(cbSendEffort);
        TextView effTip2 = Ui.hint(this, "不勾（默认）：不发送该字段；勾上后才按上面的强度发 reasoning_effort（仅 openai-completions 生效）。");
        effTip2.setPadding(0, 0, 0, 0);
        c3.addView(effTip2);
        box.addView(c3);

        // ---------- 模型列表 ----------
        box.addView(Ui.section(this, "模型列表"));
        LinearLayout c4 = Ui.card(this);
        tvModelsEmpty = Ui.hint(this, "还没有模型，点下面「添加模型」或「获取模型列表」吧～");
        c4.addView(tvModelsEmpty);
        modelsBox = Ui.vertical(this);
        c4.addView(modelsBox);
        LinearLayout mBtns = Ui.horizontal(this);
        mBtns.setPadding(0, Ui.dp(this, 8), 0, 0);
        Button btnFetchModels = Ui.btn(this, "获取模型列表", true);
        Button btnAddModel = Ui.btn(this, "＋ 添加模型", false);
        mBtns.addView(btnFetchModels, Ui.margins(this, Ui.weight1(), 0, 0, 4, 0));
        mBtns.addView(btnAddModel, Ui.margins(this, Ui.weight1(), 4, 0, 0, 0));
        c4.addView(mBtns);
        TextView fetchTip = Ui.hint(this, "「获取模型列表」会用上面表单当前填的协议 / Base URL / API Key（未保存也会用当前输入值）请求 /models，勾选后合并进下面的模型列表；已存在的模型保留原字段不覆盖。");
        fetchTip.setPadding(0, Ui.dp(this, 4), 0, 0);
        c4.addView(fetchTip);
        btnAddModel.setOnClickListener(v -> showModelDialog(-1));
        btnFetchModels.setOnClickListener(v -> onFetchModels());
        box.addView(c4);

        // ---------- 底部按钮 ----------
        LinearLayout btns = Ui.horizontal(this);
        btns.setPadding(0, Ui.dp(this, 14), 0, 0);
        Button bSave = Ui.btn(this, "保存", true);
        Button bTest = Ui.btn(this, "保存并测试", true);
        Button bCancel = Ui.btn(this, "取消", false);
        btns.addView(bSave, Ui.margins(this, Ui.weight1(), 0, 0, 3, 0));
        btns.addView(bTest, Ui.margins(this, Ui.weight1(), 3, 0, 3, 0));
        btns.addView(bCancel, Ui.margins(this, Ui.weight1(), 3, 0, 0, 0));
        box.addView(btns);
        bSave.setOnClickListener(v -> onSave(false));
        bTest.setOnClickListener(v -> onSave(true));
        bCancel.setOnClickListener(v -> finish());

        return sv;
    }

    private TextView fieldLabel(String s) {
        TextView t = Ui.tv(this, s, 12.5f, Ui.SUB, false);
        t.setPadding(0, Ui.dp(this, 8), 0, Ui.dp(this, 3));
        return t;
    }

    private void loadIntoUi() {
        loading = true;
        etName.setText(prov.optString("name", ""));
        etProtocol.setText(prov.optString("protocol", "openai-completions"));
        etBase.setText(prov.optString("baseURL", ""));
        etKey.setText(prov.optString("apiKey", ""));
        etKey.setTransformationMethod(PasswordTransformationMethod.getInstance());
        cbShowKey.setChecked(false);
        refreshModelSpinner();
        cbSendEffort.setChecked(prov.optBoolean("sendReasoningEffort", false));
        String ef = prov.optString("reasoningEffort", "");
        int ep = 0;
        for (int i = 0; i < EFFORT_VALUES.length; i++) {
            if (EFFORT_VALUES[i].equals(ef)) { ep = i; break; }
        }
        spEffort.setSelection(ep);
        renderModels();
        loading = false;
    }

    private void refreshModelSpinner() {
        JSONArray arr = prov.optJSONArray("models");
        modelIds.clear();
        if (arr != null) {
            for (int i = 0; i < arr.length(); i++) {
                JSONObject m = arr.optJSONObject(i);
                if (m != null && !m.optString("id", "").isEmpty()) modelIds.add(m.optString("id", ""));
            }
        }
        ArrayAdapter<String> adapter = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, modelIds);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spModel.setAdapter(adapter);
        String def = prov.optString("defaultModel", "");
        int sel = modelIds.indexOf(def);
        if (sel >= 0) {
            spModel.setSelection(sel);
        } else if (!modelIds.isEmpty()) {
            spModel.setSelection(0);
            ConfigStore.put(prov, "defaultModel", modelIds.get(0));
        } else {
            ConfigStore.put(prov, "defaultModel", "");
        }
    }

    private void renderModels() {
        modelsBox.removeAllViews();
        JSONArray arr = prov.optJSONArray("models");
        int n = arr == null ? 0 : arr.length();
        tvModelsEmpty.setVisibility(n == 0 ? View.VISIBLE : View.GONE);
        for (int i = 0; i < n; i++) {
            final int idx = i;
            JSONObject m = arr.optJSONObject(i);
            if (m == null) continue;
            LinearLayout mbox = Ui.vertical(this);
            mbox.setBackground(Ui.roundedStroke(Ui.INPUT_BG, Ui.BORDER, 1, 12, this));
            int pd = Ui.dp(this, 10);
            mbox.setPadding(pd, pd, pd, pd);
            mbox.setLayoutParams(Ui.margins(this, Ui.matchWrap(), 0, 5, 0, 5));
            mbox.addView(Ui.tv(this, m.optString("id", ""), 14f, Ui.TEXT, true));
            String nm = m.optString("name", "");
            if (!nm.isEmpty() && !nm.equals(m.optString("id", ""))) {
                mbox.addView(Ui.tv(this, nm, 12f, Ui.SUB, false));
            }
            long ctx = m.optLong("contextWindow", 0);
            long max = m.optLong("maxTokens", 0);
            JSONArray in = m.optJSONArray("input");
            StringBuilder ins = new StringBuilder();
            if (in != null) {
                for (int k = 0; k < in.length(); k++) {
                    if (ins.length() > 0) ins.append("/");
                    ins.append("image".equals(in.optString(k)) ? "图片" : "文本");
                }
            }
            String meta = "上下文 " + (ctx > 0 ? String.valueOf(ctx) : "未填") + " · 最大输出 " + (max > 0 ? String.valueOf(max) : "未填")
                    + "\n输入：" + (ins.length() == 0 ? "文本" : ins);
            mbox.addView(Ui.tv(this, meta, 12f, Ui.SUB, false));

            LinearLayout br = Ui.horizontal(this);
            Button bE = Ui.btnSmall(this, "编辑", false);
            Button bD = Ui.btnSmall(this, "删除", false);
            br.addView(bE, Ui.margins(this, Ui.weight1(), 0, Ui.dp(this, 6), 3, 0));
            br.addView(bD, Ui.margins(this, Ui.weight1(), 3, 0, 0, 0));
            mbox.addView(br);
            modelsBox.addView(mbox);

            bE.setOnClickListener(v -> showModelDialog(idx));
            bD.setOnClickListener(v -> new AlertDialog.Builder(this)
                    .setTitle("删除模型")
                    .setMessage("确定删除模型「" + m.optString("id", "") + "」吗？")
                    .setNegativeButton("取消", null)
                    .setPositiveButton("删除", (d, w) -> {
                        JSONArray cur = prov.optJSONArray("models");
                        if (cur == null) return;
                        String delId = m.optString("id", "");
                        JSONArray out = new JSONArray();
                        for (int k = 0; k < cur.length(); k++) {
                            if (k == idx) continue;
                            out.put(cur.opt(k));
                        }
                        ConfigStore.put(prov, "models", out);
                        JSONObject first = out.length() > 0 ? out.optJSONObject(0) : null;
                        String def = prov.optString("defaultModel", "");
                        if (def.equals(delId) || def.isEmpty()) {
                            ConfigStore.put(prov, "defaultModel", first == null ? "" : first.optString("id", ""));
                        }
                        refreshModelSpinner();
                        renderModels();
                    })
                    .show());
        }
    }

    /** 添加（editIndex=-1）或编辑模型 */
    private void showModelDialog(final int editIndex) {
        final JSONArray arr = prov.optJSONArray("models");
        final JSONObject cur = (arr != null && editIndex >= 0 && editIndex < arr.length()) ? arr.optJSONObject(editIndex) : null;
        LinearLayout box = Ui.vertical(this);
        int pd = Ui.dp(this, 18);
        box.setPadding(pd, Ui.dp(this, 8), pd, 0);

        final EditText etId = Ui.etSingle(this, "模型 ID（必填，如 deepseek-v4.1-flash-1214）", cur == null ? "" : cur.optString("id", ""));
        box.addView(etId, Ui.margins(this, Ui.matchWrap(), 0, Ui.dp(this, 4), 0, 0));
        final EditText etName = Ui.etSingle(this, "显示名称（可不填）", cur == null ? "" : cur.optString("name", ""));
        box.addView(etName, Ui.margins(this, Ui.matchWrap(), 0, Ui.dp(this, 6), 0, 0));
        final EditText etCtx = Ui.etNumber(this, "contextWindow 上下文窗口（可不填）", cur != null && cur.optLong("contextWindow", 0) > 0 ? String.valueOf(cur.optLong("contextWindow", 0)) : "");
        box.addView(etCtx, Ui.margins(this, Ui.matchWrap(), 0, Ui.dp(this, 6), 0, 0));
        final EditText etMax = Ui.etNumber(this, "maxTokens 最大输出（可不填）", cur != null && cur.optLong("maxTokens", 0) > 0 ? String.valueOf(cur.optLong("maxTokens", 0)) : "");
        box.addView(etMax, Ui.margins(this, Ui.matchWrap(), 0, Ui.dp(this, 6), 0, 0));

        box.addView(Ui.tv(this, "输入类型（input）", 12.5f, Ui.SUB, false));
        LinearLayout inRow = Ui.horizontal(this);
        final CheckBox cbText = new CheckBox(this);
        cbText.setText("文本 text");
        cbText.setTextSize(13f);
        cbText.setTextColor(Ui.TEXT);
        final CheckBox cbImage = new CheckBox(this);
        cbImage.setText("图片 image");
        cbImage.setTextSize(13f);
        cbImage.setTextColor(Ui.TEXT);
        inRow.addView(cbText);
        inRow.addView(cbImage, Ui.margins(this, Ui.wrapWrap(), 12, 0, 0, 0));
        box.addView(inRow);

        JSONArray in = cur == null ? null : cur.optJSONArray("input");
        boolean hasText = in == null || in.length() == 0;
        boolean hasImage = false;
        if (in != null) {
            for (int i = 0; i < in.length(); i++) {
                String t = in.optString(i);
                if ("text".equals(t)) hasText = true;
                if ("image".equals(t)) hasImage = true;
            }
        }
        cbText.setChecked(hasText);
        cbImage.setChecked(hasImage);

        // 套一层 ScrollView，小屏手机上字段也不会被弹窗裁掉
        ScrollView dvScroll = new ScrollView(this);
        dvScroll.addView(box);
        final AlertDialog d = new AlertDialog.Builder(this)
                .setTitle(editIndex >= 0 ? "编辑模型" : "添加模型")
                .setView(dvScroll)
                .setPositiveButton("确定", null)
                .setNegativeButton("取消", null)
                .create();
        d.show();
        Ui.applyDialogWidth(d, this, 340);
        d.getButton(DialogInterface.BUTTON_POSITIVE).setOnClickListener(v -> {
            String id = Ui.str(etId);
            if (id.isEmpty()) { Ui.toast(this, "模型 ID 必填"); return; }
            if (!id.matches("[A-Za-z0-9._:/@-]+")) { Ui.toast(this, "模型 ID 里有不支持的字符"); return; }
            if (arr != null) {
                for (int i = 0; i < arr.length(); i++) {
                    if (i == editIndex) continue;
                    JSONObject o = arr.optJSONObject(i);
                    if (o != null && id.equals(o.optString("id", ""))) { Ui.toast(this, "模型 ID 已存在"); return; }
                }
            }
            long ctx = 0, max = 0;
            String cs = Ui.str(etCtx);
            if (!cs.isEmpty()) {
                try { ctx = Long.parseLong(cs); } catch (Exception e) { ctx = -1; }
                if (ctx <= 0) { Ui.toast(this, "contextWindow 要是正整数（或留空）"); return; }
            }
            String ms = Ui.str(etMax);
            if (!ms.isEmpty()) {
                try { max = Long.parseLong(ms); } catch (Exception e) { max = -1; }
                if (max <= 0) { Ui.toast(this, "maxTokens 要是正整数（或留空）"); return; }
            }
            if (!cbText.isChecked() && !cbImage.isChecked()) { Ui.toast(this, "至少选一种输入类型"); return; }

            JSONObject m = new JSONObject();
            ConfigStore.put(m, "id", id);
            ConfigStore.put(m, "name", Ui.str(etName).isEmpty() ? id : Ui.str(etName));
            if (ctx > 0) ConfigStore.put(m, "contextWindow", ctx);
            if (max > 0) ConfigStore.put(m, "maxTokens", max);
            JSONArray inputs = new JSONArray();
            if (cbText.isChecked()) inputs.put("text");
            if (cbImage.isChecked()) inputs.put("image");
            ConfigStore.put(m, "input", inputs);

            String oldId = cur == null ? null : cur.optString("id", "");
            JSONArray newArr = new JSONArray();
            JSONArray existing = prov.optJSONArray("models");
            if (existing != null) {
                for (int i = 0; i < existing.length(); i++) {
                    if (i == editIndex) newArr.put(m);
                    else newArr.put(existing.opt(i));
                }
            }
            if (editIndex < 0) newArr.put(m);
            ConfigStore.put(prov, "models", newArr);

            String def = prov.optString("defaultModel", "");
            if (def.isEmpty() || (oldId != null && def.equals(oldId))) {
                ConfigStore.put(prov, "defaultModel", id);
            }
            refreshModelSpinner();
            renderModels();
            d.dismiss();
        });
    }

    // ---------------- 获取模型列表（/models） ----------------
    private void onFetchModels() {
        final String protocol = ModelFetcher.normProtocol(Ui.str(etProtocol));
        if (!(protocol.equals("openai-completions") || protocol.equals("anthropic-messages") || protocol.equals("google-generative-ai"))) {
            Ui.toast(this, "当前协议不支持自动获取模型列表，请手动添加");
            return;
        }
        String base = Ui.str(etBase);
        while (base.endsWith("/")) base = base.substring(0, base.length() - 1);
        if (!(base.startsWith("http://") || base.startsWith("https://"))) {
            Ui.toast(this, "请先填好 Base URL（http:// 或 https:// 开头）");
            return;
        }
        final String key = Ui.str(etKey);
        if (key.isEmpty()) {
            Ui.toast(this, "请先填好 API Key");
            return;
        }
        final String fbase = base;
        final AlertDialog pd = Ui.progress(this, "正在获取模型列表…\n最多约 15 秒（GET {Base URL}/models）");
        new Thread(() -> {
            final ModelFetcher.Result res = ModelFetcher.fetch(protocol, fbase, key);
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                try { pd.dismiss(); } catch (Exception ignored) {}
                if (!res.ok) {
                    Ui.alertScroll(this, "获取模型列表失败", res.error, false);
                    return;
                }
                showModelPicker(res.models);
            });
        }, "clawbot-fetch-models").start();
    }

    private void showModelPicker(final List<ModelFetcher.ModelInfo> models) {
        final Set<String> existing = ModelFetcher.existingIds(prov.optJSONArray("models"));
        LinearLayout box = Ui.vertical(this);
        int pd = Ui.dp(this, 16);
        box.setPadding(pd, Ui.dp(this, 8), pd, 0);
        final EditText etSearch = Ui.etSingle(this, "搜索模型 id / 名称", "");
        box.addView(etSearch);
        LinearLayout tools = Ui.horizontal(this);
        tools.setPadding(0, Ui.dp(this, 6), 0, Ui.dp(this, 6));
        Button bAll = Ui.btnSmall(this, "全选", false);
        Button bInv = Ui.btnSmall(this, "反选", false);
        Button bNone = Ui.btnSmall(this, "清空", false);
        tools.addView(bAll, Ui.margins(this, Ui.weight1(), 0, 0, 3, 0));
        tools.addView(bInv, Ui.margins(this, Ui.weight1(), 3, 0, 3, 0));
        tools.addView(bNone, Ui.margins(this, Ui.weight1(), 3, 0, 0, 0));
        box.addView(tools);
        TextView tip = Ui.hint(this, "已存在的模型会标「已存在」（保留原字段不覆盖）；点某行的「仅此」= 只选这一个。");
        tip.setPadding(0, 0, 0, Ui.dp(this, 4));
        box.addView(tip);
        ScrollView sv = new ScrollView(this);
        final LinearLayout list = Ui.vertical(this);
        sv.addView(list);
        box.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 300)));

        final Map<String, CheckBox> checks = new LinkedHashMap<>();
        final Map<String, View> rows = new LinkedHashMap<>();
        final Map<String, String> searchText = new LinkedHashMap<>();
        for (final ModelFetcher.ModelInfo m : models) {
            final String id = m.id;
            final boolean ex = existing.contains(id);
            LinearLayout row = Ui.horizontal(this);
            row.setPadding(0, Ui.dp(this, 3), 0, Ui.dp(this, 3));
            row.setGravity(android.view.Gravity.CENTER_VERTICAL);
            final CheckBox cb = new CheckBox(this);
            String disp = (m.name != null && !m.name.trim().isEmpty() && !m.name.equals(id)) ? "（" + m.name + "）" : "";
            cb.setText(id + disp + (ex ? " · 已存在" : ""));
            cb.setTextSize(12.5f);
            cb.setTextColor(Ui.TEXT);
            cb.setChecked(ex);
            cb.setEnabled(!ex);
            cb.setAlpha(ex ? 0.55f : 1f);
            checks.put(id, cb);
            rows.put(id, row);
            searchText.put(id, (id + " " + (m.name == null ? "" : m.name)).toLowerCase(java.util.Locale.US));
            row.addView(cb, Ui.margins(this, Ui.weight1(), 0, 0, 0, 0));
            if (!ex) {
                TextView single = Ui.tv(this, "仅此", 12f, Ui.PRIMARY, true);
                single.setPadding(Ui.dp(this, 8), Ui.dp(this, 6), Ui.dp(this, 8), Ui.dp(this, 6));
                single.setOnClickListener(v -> {
                    for (Map.Entry<String, CheckBox> e : checks.entrySet()) {
                        if (e.getValue().isEnabled()) e.getValue().setChecked(false);
                    }
                    cb.setChecked(true);
                });
                row.addView(single);
            }
            list.addView(row);
        }
        etSearch.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void afterTextChanged(android.text.Editable s) {
                String q = s == null ? "" : s.toString().trim().toLowerCase(java.util.Locale.US);
                for (String id : rows.keySet()) {
                    View r = rows.get(id);
                    boolean show = q.isEmpty() || (searchText.get(id) != null && searchText.get(id).contains(q));
                    if (r != null) r.setVisibility(show ? View.VISIBLE : View.GONE);
                }
            }
        });
        bAll.setOnClickListener(v -> {
            for (Map.Entry<String, CheckBox> e : checks.entrySet()) {
                View r = rows.get(e.getKey());
                if (e.getValue().isEnabled() && r != null && r.getVisibility() == View.VISIBLE) e.getValue().setChecked(true);
            }
        });
        bInv.setOnClickListener(v -> {
            for (Map.Entry<String, CheckBox> e : checks.entrySet()) {
                View r = rows.get(e.getKey());
                if (e.getValue().isEnabled() && r != null && r.getVisibility() == View.VISIBLE) e.getValue().setChecked(!e.getValue().isChecked());
            }
        });
        bNone.setOnClickListener(v -> {
            for (CheckBox c : checks.values()) if (c.isEnabled()) c.setChecked(false);
        });

        final AlertDialog d = new AlertDialog.Builder(this)
                .setTitle("选择要添加的模型（共 " + models.size() + " 个）")
                .setView(box)
                .setNegativeButton("取消", null)
                .setPositiveButton("添加所选", null)
                .create();
        d.show();
        Ui.applyDialogWidth(d, this, 360);
        d.getButton(DialogInterface.BUTTON_POSITIVE).setOnClickListener(v -> {
            Set<String> chosen = new HashSet<>();
            for (Map.Entry<String, CheckBox> e : checks.entrySet()) {
                if (e.getValue().isEnabled() && e.getValue().isChecked()) chosen.add(e.getKey());
            }
            if (chosen.isEmpty()) {
                Ui.toast(this, "请先勾选至少一个模型（已存在的不用选）");
                return;
            }
            int added = ModelFetcher.mergeModels(prov, models, chosen);
            String def = prov.optString("defaultModel", "");
            if (def.isEmpty() || findModel(def) == null) {
                for (ModelFetcher.ModelInfo mi : models) {
                    if (chosen.contains(mi.id)) { ConfigStore.put(prov, "defaultModel", mi.id); break; }
                }
            }
            ModelFetcher.fixDefaultModel(prov);
            refreshModelSpinner();
            renderModels();
            d.dismiss();
            Ui.toast(this, "已添加 " + added + " 个模型（记得点「保存」）");
        });
    }

    private JSONObject findModel(String id) {
        JSONArray arr = prov.optJSONArray("models");
        if (arr == null) return null;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject m = arr.optJSONObject(i);
            if (m != null && id.equals(m.optString("id", ""))) return m;
        }
        return null;
    }

    private boolean collect() {
        String name = Ui.str(etName);
        if (name.isEmpty()) { Ui.toast(this, "请填写名称"); return false; }
        String protocol = Ui.str(etProtocol);
        if (protocol.isEmpty()) protocol = "openai-completions";
        protocol = protocol.trim().toLowerCase(java.util.Locale.US);
        if (protocol.equals("anthropic")) protocol = "anthropic-messages";
        if (protocol.equals("gemini") || protocol.equals("google")) protocol = "google-generative-ai";
        if (protocol.equals("openai")) protocol = "openai-completions";
        if (protocol.equals("openai-responses") || !(protocol.equals("openai-completions") || protocol.equals("anthropic-messages") || protocol.equals("google-generative-ai"))) {
            Ui.toast(this, "独立版只支持 openai-completions / anthropic-messages / google-generative-ai 三种协议");
            return false;
        }
        String base = Ui.str(etBase);
        if (!(base.startsWith("http://") || base.startsWith("https://"))) { Ui.toast(this, "Base URL 需以 http:// 或 https:// 开头"); return false; }
        while (base.endsWith("/")) base = base.substring(0, base.length() - 1);
        String key = Ui.str(etKey);
        if (key.isEmpty()) { Ui.toast(this, "请填写 API Key（独立版不支持沿用 DSH 凭据）"); return false; }

        JSONArray models = prov.optJSONArray("models");
        if (models == null || models.length() == 0) { Ui.toast(this, "请至少添加一个模型"); return false; }
        String model = spModel.getSelectedItem() == null ? "" : String.valueOf(spModel.getSelectedItem());
        // 保存时如果 defaultModel 为空或不在模型列表里，自动改成第一个模型（而不是报错卡住）
        if (model.isEmpty() || findModel(model) == null) {
            JSONObject first = models.optJSONObject(0);
            model = first == null ? "" : first.optString("id", "");
            if (model.isEmpty()) { Ui.toast(this, "请至少添加一个模型"); return false; }
        }

        int ep = spEffort.getSelectedItemPosition();
        if (ep < 0 || ep >= EFFORT_VALUES.length) ep = 0;
        String effort = EFFORT_VALUES[ep];
        boolean sendEffort = cbSendEffort.isChecked();
        if (sendEffort && effort.isEmpty()) {
            Ui.toast(this, "勾了「发送 reasoning_effort」就要选一个思考强度（off/low/medium/high），或取消勾选");
            return false;
        }

        ConfigStore.put(prov, "name", name);
        ConfigStore.put(prov, "protocol", protocol);
        ConfigStore.put(prov, "baseURL", base);
        ConfigStore.put(prov, "apiKey", key);
        prov.remove("useDshCredentials");
        prov.remove("dshCredentialEnv");
        ConfigStore.put(prov, "defaultModel", model);
        ConfigStore.put(prov, "reasoningEffort", effort);
        ConfigStore.put(prov, "sendReasoningEffort", sendEffort);
        return true;
    }

    private void commitToStore() {
        JSONObject api = ConfigStore.api(this);
        JSONArray arr = ConfigStore.providers(this);
        if (index >= 0 && index < arr.length()) {
            try { arr.put(index, prov); } catch (Exception e) { arr.put(prov); }
        } else {
            arr.put(prov);
            String active = ConfigStore.activeId(this);
            if (active.isEmpty() || ConfigStore.findProvider(this, active) == null) {
                ConfigStore.put(api, "active", prov.optString("id", ""));
            }
        }
        ConfigStore.put(api, "providers", arr);
    }

    private void onSave(final boolean thenTest) {
        if (!collect()) return;
        commitToStore();
        final String pid = prov.optString("id", "");
        final String pname = prov.optString("name", pid);
        if (!thenTest) {
            final AlertDialog pd = Ui.progress(this, "正在保存并下发…");
            new Thread(() -> {
                final Actions.ApplyResult r = Actions.saveAndApplySync(this);
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    try { pd.dismiss(); } catch (Exception ignored) {}
                    Ui.toast(this, r.message);
                    finish();
                });
            }, "clawbot-save").start();
        } else {
            final AlertDialog pd = Ui.progress(this, "正在保存并测试「" + pname + "」…\n最多约 90 秒");
            Actions.testProvider(this, pid, res -> runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                try { pd.dismiss(); } catch (Exception ignored) {}
                Ui.alertScroll(this, "测试连接 · " + pname, Actions.testResultMessage(res), false);
            }));
        }
    }
}