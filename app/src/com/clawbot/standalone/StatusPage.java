package com.clawbot.standalone;

import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.InputType;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import org.json.JSONObject;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 第 1 页：桥接状态 / 快捷操作 / 运行环境（root + 自带 rootfs，不再检测 proot 进程）
 * rootfs 由 App 自己下载（或 APK 内置）→ 本地 sha256 校验 → su 调固定脚本解压到 App 私有目录。
 */
public class StatusPage {
    private final MainActivity act;
    public final View view;

    private TextView tvBridge, tvBridgeSub, tvAccount, tvModel, tvNext, tvLast, tvConfig;
    private TextView tvRoot, tvScripts, tvRootfs, tvProot, tvBattery, tvService, tvAutoRes, tvRootfsSrc;
    private Button btnStart, btnStop, btnRestart;
    private Switch swAuto;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final AtomicBoolean polling = new AtomicBoolean(false);
    private final AtomicBoolean envBusy = new AtomicBoolean(false);
    private final AtomicBoolean rootfsBusy = new AtomicBoolean(false);
    private final AtomicBoolean opBusy = new AtomicBoolean(false);
    private boolean shown = false;
    private volatile String lastStartOut = "";
    private volatile long lastStartAt = 0;
    private volatile String lastDiagQuick = "";

    public StatusPage(MainActivity act) {
        this.act = act;
        ScrollView sv = new ScrollView(act);
        sv.setFillViewport(true);
        LinearLayout box = Ui.vertical(act);
        int pad = Ui.dp(act, 12);
        box.setPadding(pad, pad, pad, Ui.dp(act, 28));
        sv.addView(box, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        this.view = sv;

        // ---------- 桥接状态 ----------
        box.addView(Ui.section(act, "桥接状态"));
        LinearLayout c1 = Ui.card(act);
        tvBridge = Ui.tv(act, "● 正在检查…", 18f, Ui.SUB, true);
        c1.addView(tvBridge);
        tvBridgeSub = Ui.hint(act, "本地控制接口 127.0.0.1:18022 · bot.mjs 直连模型 API");
        tvBridgeSub.setPadding(0, Ui.dp(act, 3), 0, Ui.dp(act, 8));
        c1.addView(tvBridgeSub);
        tvAccount = Ui.kvRow(c1, act, "微信账号", "—");
        tvModel = Ui.kvRow(c1, act, "当前模型", "—");
        tvNext = Ui.kvRow(c1, act, "下一条定时", "—");
        tvLast = Ui.kvRow(c1, act, "最后消息", "—");
        tvConfig = Ui.kvRow(c1, act, "配置文件", "—");

        LinearLayout row1 = Ui.horizontal(act);
        row1.setPadding(0, Ui.dp(act, 10), 0, 0);
        btnStart = Ui.btn(act, "启动", true);
        btnStop = Ui.btn(act, "停止", false);
        btnRestart = Ui.btn(act, "重启", false);
        row1.addView(btnStart, Ui.margins(act, Ui.weight1(), 0, 0, 4, 0));
        row1.addView(btnStop, Ui.margins(act, Ui.weight1(), 4, 0, 4, 0));
        row1.addView(btnRestart, Ui.margins(act, Ui.weight1(), 4, 0, 0, 0));
        c1.addView(row1);
        box.addView(c1);

        // ---------- 快捷操作 ----------
        box.addView(Ui.section(act, "快捷操作"));
        LinearLayout c2 = Ui.card(act);
        LinearLayout r2a = Ui.horizontal(act);
        Button btnLogs = Ui.btn(act, "查看日志", false);
        Button btnFun = Ui.btn(act, "立即触发趣事", false);
        r2a.addView(btnLogs, Ui.margins(act, Ui.weight1(), 0, 0, 4, 0));
        r2a.addView(btnFun, Ui.margins(act, Ui.weight1(), 4, 0, 0, 0));
        c2.addView(r2a);
        LinearLayout r2b = Ui.horizontal(act);
        r2b.setPadding(0, Ui.dp(act, 8), 0, 0);
        Button btnSend = Ui.btn(act, "发测试消息", false);
        Button btnRefresh = Ui.btn(act, "刷新状态", false);
        r2b.addView(btnSend, Ui.margins(act, Ui.weight1(), 0, 0, 4, 0));
        r2b.addView(btnRefresh, Ui.margins(act, Ui.weight1(), 4, 0, 0, 0));
        c2.addView(r2b);
        TextView tip2 = Ui.hint(act, "「立即触发趣事」会调用一次模型（消耗 API 额度）并发送到微信。");
        tip2.setPadding(0, Ui.dp(act, 8), 0, 0);
        c2.addView(tip2);
        box.addView(c2);

        // ---------- 运行环境 ----------
        box.addView(Ui.section(act, "运行环境（root + 自带 rootfs）"));
        LinearLayout c3 = Ui.card(act);
        tvRoot = Ui.kvRow(c3, act, "Root 权限", "检测中…");
        tvScripts = Ui.kvRow(c3, act, "root 脚本", "检测中…");
        tvRootfs = Ui.kvRow(c3, act, "rootfs", "检测中…");
        tvProot = Ui.kvRow(c3, act, "proot 二进制", "检测中…");
        tvBattery = Ui.kvRow(c3, act, "电池白名单", "检测中…");
        tvService = Ui.kvRow(c3, act, "守护服务", KeepAliveService.running ? "运行中" : "未运行");

        LinearLayout r3a = Ui.horizontal(act);
        r3a.setPadding(0, Ui.dp(act, 6), 0, 0);
        Button btnInstall = Ui.btn(act, "① 一键安装 root 脚本", true);
        Button btnRootfs = Ui.btn(act, "② 安装 rootfs", true);
        r3a.addView(btnInstall, Ui.margins(act, Ui.weight1(), 0, 0, 4, 0));
        r3a.addView(btnRootfs, Ui.margins(act, Ui.weight1(), 4, 0, 0, 0));
        c3.addView(r3a);

        LinearLayout r3b = Ui.horizontal(act);
        r3b.setPadding(0, Ui.dp(act, 8), 0, 0);
        Button btnBattery = Ui.btn(act, "加入电池白名单", false);
        Button btnRootfsCfg = Ui.btn(act, "更新 rootfs 下载地址 / sha256", false);
        r3b.addView(btnBattery, Ui.margins(act, Ui.weight1(), 0, 0, 4, 0));
        r3b.addView(btnRootfsCfg, Ui.margins(act, Ui.weight1(), 4, 0, 0, 0));
        c3.addView(r3b);

        LinearLayout r3c = Ui.horizontal(act);
        r3c.setPadding(0, Ui.dp(act, 8), 0, 0);
        Button btnViewCfg = Ui.btn(act, "查看启动诊断", true);
        Button btnRedetect = Ui.btn(act, "重新检测", false);
        r3c.addView(btnViewCfg, Ui.margins(act, Ui.weight1(), 0, 0, 4, 0));
        r3c.addView(btnRedetect, Ui.margins(act, Ui.weight1(), 4, 0, 0, 0));
        c3.addView(r3c);

        tvRootfsSrc = Ui.hint(act, "rootfs 来源：—");
        tvRootfsSrc.setPadding(0, Ui.dp(act, 6), 0, 0);
        c3.addView(tvRootfsSrc);

        swAuto = new Switch(act);
        swAuto.setText("开机 / 解锁后自动启动桥接（守护服务，每 5 分钟兜底检查）");
        swAuto.setTextSize(13f);
        swAuto.setTextColor(Ui.TEXT);
        swAuto.setPadding(0, Ui.dp(act, 10), 0, Ui.dp(act, 4));
        c3.addView(swAuto);

        tvAutoRes = Ui.hint(act, "上次自动启动：—");
        c3.addView(tvAutoRes);
        box.addView(c3);

        TextView foot = Ui.hint(act, "首次使用顺序：① 授权 root + 「一键安装 root 脚本」→ ②「安装 rootfs」（本版 APK 已内置 rootfs v4，约 84.2MB，无需联网下载；安装前自动校验 sha256，校验不过拒绝解压）→ ③ 启动 → ④ 去「登录」页扫码 → ⑤ 到「API 配置」填模型 API（可点「获取模型列表」自动拉取）。\n启动后状态没变绿？点「查看启动诊断」：会显示 start.sh 最近输出、config.data、proot/guardian/bot 进程、18022 端口、start.log / bot.log / guardian.log 尾部。root 脚本固定在 /data/adb/clawbot/，不再需要 DSH Go。\n⚠ v2.1.0：rootfs v4 已内置进 APK，断网也能完成第 ② 步；旧的内置 CDN 地址仍保留作备用。v2.0.9 的启动锁、30 秒等待和 /proc 补扫 proot 逻辑不变。");
        foot.setPadding(Ui.dp(act, 6), Ui.dp(act, 8), Ui.dp(act, 6), 0);
        box.addView(foot);

        // ---------- 事件 ----------
        btnStart.setOnClickListener(v -> onStart());
        btnStop.setOnClickListener(v -> onStop());
        btnRestart.setOnClickListener(v -> onRestart());
        btnLogs.setOnClickListener(v -> onLogs());
        btnFun.setOnClickListener(v -> onTriggerFun());
        btnSend.setOnClickListener(v -> onSendTest());
        btnRefresh.setOnClickListener(v -> { triggerPoll(); refreshEnv(); Ui.toast(act, "已刷新"); });
        btnInstall.setOnClickListener(v -> onInstallScripts());
        btnRootfs.setOnClickListener(v -> onRootfsInstall());
        btnRootfsCfg.setOnClickListener(v -> onRootfsSettings());
        btnBattery.setOnClickListener(v -> onBattery());
        btnViewCfg.setOnClickListener(v -> onDiag());
        btnRedetect.setOnClickListener(v -> { refreshEnv(); Ui.toast(act, "正在重新检测…"); });
        swAuto.setOnCheckedChangeListener((b, checked) -> {
            Prefs.setAutoStart(act, checked);
            if (checked) {
                Prefs.setUserStopped(act, false);
                KeepAliveService.start(act);
            } else {
                KeepAliveService.stop(act);
            }
            Ui.toast(act, checked ? "已开启自动启动" : "已关闭自动启动（要停桥接请点上方「停止」）");
            refreshEnv();
        });
    }

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            if (!shown) return;
            triggerPoll();
            handler.postDelayed(this, 3000);
        }
    };

    public void onShow() {
        shown = true;
        handler.removeCallbacks(tick);
        handler.post(tick);
        refreshEnv();
    }

    public void onHide() {
        shown = false;
        handler.removeCallbacks(tick);
    }

    private void triggerPoll() {
        if (!shown || polling.get()) return;
        polling.set(true);
        act.bg(() -> {
            JSONObject st = null;
            String err = null;
            try {
                st = ApiClient.get(act, "/status", 1600);
            } catch (Exception e) {
                err = e.getMessage();
            }
            polling.set(false);
            final JSONObject fst = st;
            final String ferr = err;
            act.ui(() -> {
                if (shown) renderStatus(fst, ferr);
            });
        });
    }

    private static String sOr(JSONObject o, String k, String def) {
        if (o == null || o.isNull(k)) return def;
        String v = o.optString(k, def);
        return v == null ? def : v;
    }

    private void renderStatus(JSONObject st, String err) {
        if (st != null && st.optBoolean("ok", false)) {
            // 接口通了：清掉「最近一次 start.sh 输出」，以后若又连不上会按当前诊断展示而不是沿用旧输出
            lastStartOut = "";
        }
        if (st == null || !st.optBoolean("ok", false)) {
            String e = err == null ? "无响应" : err;
            tvBridge.setTextColor(Ui.ERR);
            if (e.contains("401")) {
                tvBridge.setText("● 接口 401 · token 不一致");
                tvBridgeSub.setText("控制接口返回 401：App 与 bot 的 token 不一致。去「API 配置」或「微信 AI」点一次「保存」重新同步 token，再点「刷新状态」。");
            } else if (lastStartOut != null && lastStartOut.contains("ERR:")) {
                tvBridge.setText("● 启动失败 · 脚本报错");
                String errLine = firstLineContaining(lastStartOut, "ERR:");
                tvBridgeSub.setText(errLine + "\n" + diagSummary() + "\n点「查看启动诊断」看 start.log / bot.log 尾部，按提示处理。");
            } else if (lastStartOut != null && !lastStartOut.isEmpty()) {
                String okLine = firstLineContaining(lastStartOut, "OK:");
                if (okLine.isEmpty()) okLine = lastStartOut.split("\n")[0];
                tvBridge.setText("● 脚本已执行，但 18022 接口没通");
                String diag = lastDiagQuick == null ? "" : lastDiagQuick;
                String extra;
                if (diag.contains("proot=0")) extra = "proot 进程不在：看诊断里的 start.log / 权限 / proot 是否可执行";
                else if (diag.contains("bot=0") || diag.contains("port=0")) extra = "进程在但 bot 还没监听：看诊断里的 bot.log（可能在初始化、报错退出或端口被占）";
                else extra = "可能还在初始化；稍等几秒点「刷新状态」";
                tvBridgeSub.setText(okLine + "\n" + diagSummary() + "\n" + extra + "。点「查看启动诊断」看完整日志。");
            } else if (lastDiagQuick != null && (lastDiagQuick.contains("proot=1") || lastDiagQuick.contains("bot=1") || lastDiagQuick.contains("port=1"))) {
                tvBridge.setText("● 进程在，但 18022 接口不通");
                tvBridgeSub.setText(diagSummary() + "\n点「查看启动诊断」看 bot.log 尾部（可能还在初始化、bot 报错退出、或 token 401）。");
            } else {
                tvBridge.setText("● 未启动");
                tvBridgeSub.setText("连不上本地控制接口 127.0.0.1:18022（" + e + "）。点「启动」；第一次用先完成下方 ① root 脚本 ② rootfs。");
            }
            tvAccount.setText("—");
            tvModel.setText("—");
            tvNext.setText("—");
            tvLast.setText("—");
            tvConfig.setText("—");
            tvService.setText(KeepAliveService.running ? "运行中" : "未运行");
            return;
        }
        boolean bridge = st.optBoolean("bridge", false);
        boolean loggedIn = st.optBoolean("loggedIn", false);
        long pid = st.optLong("pid", 0);
        String ver = sOr(st, "version", "");
        if (loggedIn && bridge) {
            tvBridge.setText("● 运行中 · PID " + pid);
            tvBridge.setTextColor(Ui.OK);
            tvBridgeSub.setText("桥接在线（bot.mjs " + ver + " · 直连模型 API），微信消息会被回复" + (sOr(st, "bridgeStartedAt", "").isEmpty() ? "" : " · 启动于 " + sOr(st, "bridgeStartedAt", "")));
        } else if (loggedIn && !bridge) {
            tvBridge.setText("● 已登录 · 桥接启动中…");
            tvBridge.setTextColor(Ui.WARN);
            tvBridgeSub.setText("如果一直停在这里，点「重启」试试。");
        } else {
            tvBridge.setText("● 接口通 · 微信未登录");
            tvBridge.setTextColor(Ui.WARN);
            tvBridgeSub.setText("去底部「登录」页扫码登录，成功后会自己启动桥接。");
        }
        String acc = sOr(st, "account", "");
        tvAccount.setText(acc.isEmpty() ? "未登录" : acc + (loggedIn ? "" : "（未登录）"));

        JSONObject ap = st.optJSONObject("activeProvider");
        if (ap != null) {
            String eff = ap.optString("reasoningEffort", "").trim();
            boolean send = ap.optBoolean("sendReasoningEffort", false);
            tvModel.setText(ap.optString("name", ap.optString("id", "")) + " · " + ap.optString("model", "")
                    + " · 思考:" + (eff.isEmpty() ? "不指定" : eff) + (send && !eff.isEmpty() ? "（发送）" : ""));
        } else {
            tvModel.setText("未配置（去「API」页添加）");
        }

        JSONObject sch = st.optJSONObject("scheduled");
        boolean schedOn = sch == null || sch.optBoolean("enabled", true);
        String ns = sOr(st, "nextSlot", "");
        if (!schedOn) {
            tvNext.setText("定时推送已关闭");
        } else if (ns.isEmpty()) {
            tvNext.setText("—");
        } else {
            String kind = "fun".equals(st.optString("nextSlotKind", "")) ? "今日趣事" : "闲聊";
            tvNext.setText(ns + "（" + kind + "）" + (loggedIn ? "" : " · 登录后生效"));
        }
        String lm = sOr(st, "lastMessageAt", "");
        tvLast.setText(lm.isEmpty() ? "—" : lm);

        String ce = sOr(st, "configError", "");
        if (!ce.isEmpty()) {
            tvConfig.setText("⚠ " + ce);
            tvConfig.setTextColor(Ui.WARN);
        } else if (!st.optBoolean("configFileExists", false)) {
            tvConfig.setText("还没同步到 rootfs（正用默认配置；去任一配置页点保存即可下发）");
            tvConfig.setTextColor(Ui.SUB);
        } else {
            tvConfig.setText("已加载 · " + sOr(st, "configPath", ""));
            tvConfig.setTextColor(Ui.TEXT);
        }
        tvService.setText(KeepAliveService.running ? "运行中" : "未运行");
    }

    // ---------------- 运行环境 ----------------
    private void refreshEnv() {
        if (!envBusy.compareAndSet(false, true)) return;
        act.bg(() -> {
            boolean root = RootHelper.rootGranted();
            RootHelper.Result sc = RootHelper.hasScripts();
            boolean scripts = sc.out.contains("YES");
            RootfsManager.Status fs = RootfsManager.inspect(act);
            boolean bat = RootHelper.isBatteryWhitelisted(act);
            RootHelper.Result dq = RootHelper.diagQuick();
            if (dq.out != null && dq.out.trim().contains("proot=")) lastDiagQuick = dq.out.trim();
            envBusy.set(false);
            act.ui(() -> {
                if (!shown) return;
                applyEnv(root, scripts, fs, bat);
            });
        });
    }

    private void applyEnv(boolean root, boolean scripts, RootfsManager.Status fs, boolean bat) {
        tvRoot.setText(root ? "✅ 已授权" : "❌ 未授权（点下方按钮时会弹 root 授权框）");
        tvRoot.setTextColor(root ? Ui.OK : Ui.ERR);
        tvScripts.setText(scripts ? "✅ 已安装（/data/adb/clawbot/，含 install-rootfs.sh）" : "❌ 未安装 → 点「① 一键安装 root 脚本」");
        tvScripts.setTextColor(scripts ? Ui.OK : Ui.WARN);

        if (fs.rootfsReady) {
            String extra = "";
            if (!fs.node.isEmpty()) extra += " · node " + fs.node;
            if (!fs.bot.isEmpty()) extra += " · bot " + fs.bot;
            tvRootfs.setText("✅ 已就绪 · " + fs.version + extra);
            tvRootfs.setTextColor(Ui.OK);
        } else if (!fs.manifestError.isEmpty()) {
            tvRootfs.setText("⚠ " + fs.manifestError + " → 重新「安装 rootfs」");
            tvRootfs.setTextColor(Ui.WARN);
        } else if (fs.archiveExists) {
            tvRootfs.setText("⚠ 已准备未解压（" + RootfsManager.fmtSize(fs.archiveBytes) + "）→ 点「② 安装 rootfs」（会先校验 sha256 再解压）");
            tvRootfs.setTextColor(Ui.WARN);
        } else {
            tvRootfs.setText("❌ 未安装 → 点「② 安装 rootfs」（" + (RootfsManager.hasEmbeddedArchive(act) ? "APK 已内置，约 " : "约 ") + RootfsManager.fmtSize(Prefs.rootfsSize(act)) + "，自动校验 sha256）");
            tvRootfs.setTextColor(Ui.ERR);
        }
        tvProot.setText(fs.prootReady ? "✅ 已就绪（files/proot + proot-loader + libtalloc.so.2 + libandroid-shmem.so）" : "❌ 缺失（缺 proot / proot-loader 或依赖库：请点「② 安装 rootfs」重装新版 rootfs）");
        tvProot.setTextColor(fs.prootReady ? Ui.OK : (fs.rootfsReady ? Ui.ERR : Ui.SUB));

        String sha = Prefs.rootfsSha256(act);
        String shortSha = sha.length() > 16 ? sha.substring(0, 12) + "…" + sha.substring(sha.length() - 6) : sha;
        tvRootfsSrc.setText("rootfs 来源：" + (RootfsManager.hasEmbeddedArchive(act) ? "APK 内置归档" : "联网下载") + " · " + (Prefs.rootfsSourceIsDefault(act) ? "备用源：内置默认" : "备用源：自定义") + " · " + shortSha);

        tvBattery.setText(bat ? "✅ 已加入白名单" : "❌ 未加入 → 点「加入电池白名单」");
        tvBattery.setTextColor(bat ? Ui.OK : Ui.WARN);

        swAuto.setOnCheckedChangeListener(null);
        swAuto.setChecked(Prefs.autoStart(act));
        swAuto.setOnCheckedChangeListener((b, checked) -> {
            Prefs.setAutoStart(act, checked);
            if (checked) {
                Prefs.setUserStopped(act, false);
                KeepAliveService.start(act);
            } else {
                KeepAliveService.stop(act);
            }
            Ui.toast(act, checked ? "已开启自动启动" : "已关闭自动启动（要停桥接请点上方「停止」）");
            refreshEnv();
        });
        tvService.setText(KeepAliveService.running ? "运行中" : "未运行");

        String at = Prefs.lastAutoStartAt(act);
        String res = Prefs.lastAutoStartResult(act);
        tvAutoRes.setText(at.isEmpty() ? "上次自动启动：暂无" : ("上次自动启动：" + at + " · " + res));
    }

    // ---------------- 操作 ----------------
    private interface Work {
        String run() throws Exception;
    }

    private void runOp(final String title, final String progressMsg, final Work work, final boolean refreshEnvAfter) {
        if (!opBusy.compareAndSet(false, true)) {
            Ui.toast(act, "上一个操作还在进行，稍等几秒再试～");
            return;
        }
        final AlertDialog pd = Ui.progress(act, progressMsg);
        act.bg(() -> {
            String msg;
            try {
                msg = work.run();
            } catch (Exception e) {
                msg = "出错：" + e.getMessage();
            }
            final String fmsg = msg;
            act.ui(() -> {
                opBusy.set(false);
                try { pd.dismiss(); } catch (Exception ignored) {}
                Ui.alertScroll(act, title, fmsg, false);
                triggerPoll();
                if (refreshEnvAfter) refreshEnv();
            });
        });
    }

    private static String firstLineContaining(String text, String key) {
        if (text == null) return "";
        for (String line : text.split("\n")) {
            String l = line.trim();
            if (!l.isEmpty() && l.contains(key)) return l;
        }
        return "";
    }

    private String diagSummary() {
        if (lastDiagQuick == null || lastDiagQuick.isEmpty()) return "进程：—（还没拿到诊断）";
        return "进程：" + lastDiagQuick
                .replace("proot=", "proot ").replace(" guardian=", " · guardian ")
                .replace(" bot=", " · bot ").replace(" port=", " · 18022端口 ");
    }

    private static String safeOut(String s) {
        return s == null || s.trim().isEmpty() ? "（无输出）" : s.trim();
    }

    /** 只查一次 18022：能拿到 ok=true 说明桥接接口还活着 */
    private boolean bridgeStatusOnline() {
        try {
            JSONObject r = ApiClient.get(act, "/status", 1200);
            return r != null && r.optBoolean("ok", false);
        } catch (Exception e) {
            return false;
        }
    }

    /** 在 maxMs 内轮询 /status，等到 ok=true 就返回状态对象，超时返回 null（仅后台线程调用） */
    private JSONObject waitBridgeStatus(long maxMs) {
        long deadline = System.currentTimeMillis() + maxMs;
        while (true) {
            try {
                JSONObject r = ApiClient.get(act, "/status", 1200);
                if (r != null && r.optBoolean("ok", false)) return r;
            } catch (Exception ignored) {}
            if (System.currentTimeMillis() >= deadline) return null;
            try { Thread.sleep(350); } catch (InterruptedException ignored) { return null; }
        }
    }

    private void finishBridgeOp(final AlertDialog pd, final String title, final String msg, final boolean mono, final boolean refreshEnvAfter) {
        act.ui(() -> {
            opBusy.set(false);
            try { pd.dismiss(); } catch (Exception ignored) {}
            Ui.alertScroll(act, title, msg, mono);
            triggerPoll();
            if (refreshEnvAfter) refreshEnv();
        });
    }

    private void onStart() {
        if (!opBusy.compareAndSet(false, true)) {
            Ui.toast(act, "上一个操作还在进行，稍等几秒再试～");
            return;
        }
        final AlertDialog pd = Ui.progress(act, "正在启动桥接…\n（真机 proot 启动约需 10–20 秒；start.sh 最多等约 30 秒看 guardian/bot/端口，App 再轮询约 10 秒，合计最多约 40 秒）");
        Prefs.setUserStopped(act.getApplicationContext(), false);
        lastStartOut = "";
        act.bg(() -> {
            String out;
            try {
                // 启动前先同步一次配置（含控制接口 token），避免 bot 先用默认空 token 起来导致 401
                try { RootHelper.applyConfig(); } catch (Exception ignored) {}
                RootHelper.Result r = RootHelper.start();
                out = safeOut(r.out);
            } catch (Exception e) {
                out = "ERR: 调用 start.sh 异常：" + e.getMessage();
            }
            final String fout = out;
            lastStartOut = out;
            lastStartAt = System.currentTimeMillis();
            JSONObject st = null;
            // 点启动后轮询 ~10 秒（叠加 start.sh 自带的最多 30 秒等待，不立刻判定失败）
            for (int i = 0; i < 8; i++) {
                try {
                    JSONObject r = ApiClient.get(act, "/status", 1500);
                    if (r != null && r.optBoolean("ok", false)) { st = r; break; }
                } catch (Exception ignored) {}
                try { Thread.sleep(1200); } catch (InterruptedException ignored) { break; }
            }
            final boolean ok = st != null;
            String diag = "";
            String quick = "";
            if (!ok) {
                RootHelper.Result d = RootHelper.diag();
                diag = safeOut(d.out);
                RootHelper.Result q = RootHelper.diagQuick();
                quick = safeOut(q.out);
            }
            if (!quick.isEmpty() && !quick.startsWith("（无输出")) lastDiagQuick = quick;
            if (ok) {
                String ver = st == null ? "?" : sOr(st, "version", "?");
                long pid = st == null ? 0 : st.optLong("pid", 0);
                finishBridgeOp(pd, "启动桥接", "启动成功 ✅\n当前 bot.mjs v" + ver + " · PID " + pid + "\n\n" + fout, false, true);
            } else {
                String full = "【start.sh 最近输出】\n" + fout + "\n\n【启动诊断】\n"
                        + (diag.startsWith("（无输出") ? "（diag.sh 无输出：还没安装新版 root 脚本？先点「① 一键安装 root 脚本」）" : diag);
                finishBridgeOp(pd, "启动结果", full, true, true);
            }
        });
    }

    private void onStop() {
        new AlertDialog.Builder(act)
                .setTitle("停止桥接")
                .setMessage("会停掉 guardian、bot.mjs 和残留 proot（微信不再自动回复）；自动守护也不会把它拉起来，直到你再次点「启动」或「重启」。")
                .setNegativeButton("取消", null)
                .setPositiveButton("停止", (d, w) -> doStop())
                .show();
    }

    private void doStop() {
        if (!opBusy.compareAndSet(false, true)) {
            Ui.toast(act, "上一个操作还在进行，稍等几秒再试～");
            return;
        }
        Prefs.setUserStopped(act.getApplicationContext(), true);
        final AlertDialog pd = Ui.progress(act, "正在停止桥接…\n（清理 guardian / bot / proot 并复核 18022 端口，约 4–8 秒）");
        act.bg(() -> {
            String title = "停止桥接";
            String msg;
            boolean mono = false;
            try {
                RootHelper.Result r = RootHelper.stop();
                boolean offline = !bridgeStatusOnline();
                if (!offline) {
                    // 给进程退出/端口释放留一点余量再判一次
                    offline = waitBridgeStatus(1500) == null;
                }
                if (r.ok() && offline) {
                    msg = "已停止 ✅\n\n桥接已关闭，微信不会再自动回复；自动守护也不会再把它拉起来，直到你点「启动」或「重启」。\n\n" + safeOut(r.out);
                } else {
                    title = "停止未完成 ❌";
                    mono = true;
                    RootHelper.Result dq = RootHelper.diagQuick();
                    msg = "退出码：" + r.code + "\n\n【stop.sh 输出】\n" + safeOut(r.out)
                            + "\n\n" + (offline ? "" : "⚠ 18022 控制接口仍有响应（旧 bot 可能还在跑）。\n\n")
                            + "【实时进程】\n" + safeOut(dq.out)
                            + "\n\n请再点一次「停止」；还不行就点「查看启动诊断」把内容发给助手。";
                }
            } catch (Exception e) {
                title = "停止出错 ❌";
                mono = true;
                msg = "异常：" + e.getMessage();
            }
            finishBridgeOp(pd, title, msg, mono, true);
        });
    }

    private void onRestart() {
        if (!opBusy.compareAndSet(false, true)) {
            Ui.toast(act, "上一个操作还在进行，稍等几秒再试～");
            return;
        }
        Prefs.setUserStopped(act.getApplicationContext(), false);
        final AlertDialog pd = Ui.progress(act, "正在重启桥接…\n先彻底停止旧进程，再拉起新进程（约 15–45 秒，别急别急～）");
        act.bg(() -> {
            String title = "重启桥接";
            String msg;
            boolean mono = false;
            try {
                try { RootHelper.applyConfig(); } catch (Exception ignored) {}
                RootHelper.Result r = RootHelper.restart();
                JSONObject st = r.ok() ? waitBridgeStatus(12000) : null;
                if (r.ok() && st != null) {
                    boolean loggedIn = st.optBoolean("loggedIn", false);
                    boolean bridge = st.optBoolean("bridge", false);
                    String state = !loggedIn ? "微信未登录（去「登录」页扫码）" : (bridge ? "桥接在线，微信消息会被回复" : "已登录，桥接启动中…");
                    msg = "重启成功 ✅\n当前 bot.mjs v" + sOr(st, "version", "?") + " · PID " + st.optLong("pid", 0)
                            + "\n" + state + "\n\n" + safeOut(r.out);
                } else {
                    title = "重启未完成 ❌";
                    mono = true;
                    RootHelper.Result d = RootHelper.diag();
                    msg = "退出码：" + r.code + "\n" + (st == null ? "18022 接口还没恢复响应。\n" : "")
                            + "\n【restart.sh 输出】\n" + safeOut(r.out)
                            + "\n\n【启动诊断】\n" + safeOut(d.out)
                            + "\n\n可以点「查看启动诊断」把完整内容发给助手。";
                }
            } catch (Exception e) {
                title = "重启出错 ❌";
                mono = true;
                msg = "异常：" + e.getMessage();
            }
            finishBridgeOp(pd, title, msg, mono, true);
        });
    }

    private void onLogs() {
        final AlertDialog pd = Ui.progress(act, "正在读取 bot.log…");
        act.bg(() -> {
            String text;
            try {
                JSONObject r = ApiClient.get(act, "/logs?lines=200", 5000);
                if (r.optBoolean("ok", false)) {
                    org.json.JSONArray arr = r.optJSONArray("lines");
                    StringBuilder sb = new StringBuilder();
                    if (arr != null) for (int i = 0; i < arr.length(); i++) sb.append(arr.optString(i, "")).append("\n");
                    text = sb.length() == 0 ? "（日志是空的）" : sb.toString();
                } else {
                    text = "读取失败：" + r.optString("error", "未知错误");
                }
            } catch (Exception e) {
                text = "桥接未运行，读不到 bot.log（" + e.getMessage() + "）\n\n（点「查看启动诊断」可以看 start.log / bot.log / guardian.log 尾部）";
            }
            final String ft = text;
            act.ui(() -> {
                try { pd.dismiss(); } catch (Exception ignored) {}
                Ui.alertScroll(act, "bot.log（最近 200 行）", ft, true);
            });
        });
    }

    private void onTriggerFun() {
        new AlertDialog.Builder(act)
                .setTitle("立即触发趣事")
                .setMessage("会调用一次模型（消耗 API 额度），用「今日趣事」的提示词生成并发送到微信。继续？")
                .setNegativeButton("取消", null)
                .setPositiveButton("发送", (d, w) -> {
                    final AlertDialog pd = Ui.progress(act, "正在生成今日趣事并发送…\n（最多约 3 分钟）");
                    act.bg(() -> {
                        String msg;
                        try {
                            JSONObject body = new JSONObject();
                            body.put("kind", "fun");
                            JSONObject r = ApiClient.post(act, "/trigger", body, 200000);
                            String text = r.optString("text", "");
                            if (r.optBoolean("ok", false)) {
                                msg = "已发送 ✅\n\n" + text;
                            } else {
                                msg = "没有发送成功 ❌\n原因：" + r.optString("error", "未知") + (text.isEmpty() ? "" : "\n\n生成的内容：\n" + text);
                            }
                        } catch (Exception e) {
                            msg = "请求失败：" + e.getMessage() + "\n（桥接没在运行？）";
                        }
                        final String fm = msg;
                        act.ui(() -> {
                            try { pd.dismiss(); } catch (Exception ignored) {}
                            Ui.alertScroll(act, "立即触发趣事", fm, false);
                            triggerPoll();
                        });
                    });
                })
                .show();
    }

    private void onSendTest() {
        final EditText et = Ui.etSingle(act, "要发送的文本", "这是一条来自 ClawBot 独立版的测试消息～");
        LinearLayout box = Ui.vertical(act);
        int p = Ui.dp(act, 18);
        box.setPadding(p, Ui.dp(act, 10), p, 0);
        box.addView(et);
        new AlertDialog.Builder(act)
                .setTitle("发送测试消息")
                .setView(box)
                .setNegativeButton("取消", null)
                .setPositiveButton("发送", (d, w) -> {
                    final String text = Ui.str(et);
                    if (text.isEmpty()) { Ui.toast(act, "内容为空"); return; }
                    final AlertDialog pd = Ui.progress(act, "发送中…");
                    act.bg(() -> {
                        String msg;
                        try {
                            JSONObject body = new JSONObject();
                            body.put("text", text);
                            JSONObject r = ApiClient.post(act, "/send", body, 20000);
                            if (r.optBoolean("ok", false)) msg = "已发送 ✅";
                            else msg = "发送失败 ❌\n" + r.optString("error", "未知错误") + "\n\n提示：主动消息需要 context token（先给 ClawBot 发过一条微信消息）；token 过期后在微信里随便发一句就能刷新。";
                        } catch (Exception e) {
                            msg = "请求失败：" + e.getMessage() + "\n（桥接没在运行？）";
                        }
                        final String fm = msg;
                        act.ui(() -> {
                            try { pd.dismiss(); } catch (Exception ignored) {}
                            Ui.alert(act, "发送测试消息", fm);
                        });
                    });
                })
                .show();
    }

    private void onBattery() {
        act.bg(() -> {
            boolean ok = RootHelper.isBatteryWhitelisted(act);
            if (!ok) {
                RootHelper.addBatteryWhitelist(act.getPackageName());
                ok = RootHelper.isBatteryWhitelisted(act);
            }
            final boolean fok = ok;
            act.ui(() -> {
                if (fok) {
                    Ui.toast(act, "已在电池优化白名单 ✅");
                } else {
                    try {
                        Intent i = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS);
                        i.setData(Uri.parse("package:" + act.getPackageName()));
                        act.startActivity(i);
                        Ui.toast(act, "请在系统弹窗里选择「允许」");
                    } catch (Exception e) {
                        Ui.alert(act, "加入白名单失败", "可以到 系统设置 → 电池 → 电池优化 里把「ClawBot 独立版」设为「不优化」。");
                    }
                }
                refreshEnv();
            });
        });
    }

    private void onInstallScripts() {
        runOp("安装 root 脚本", "正在安装到 /data/adb/clawbot/（首次会弹 root 授权框）…", () -> {
            RootHelper.Result r = RootHelper.installRootScripts(act);
            String out = r.out.trim();
            if (out.contains("OK: root")) {
                return "安装成功 ✅\n\n" + out + "\n\n接下来：点「② 安装 rootfs」。\n（重复点击可覆盖更新脚本；如已装过则无需重复）";
            }
            return "安装失败 ❌（退出码 " + r.code + "）\n\n" + out + "\n\n请确认 root 管理器（Magisk / KernelSU / APatch）已允许本 App 的 su 请求。";
        }, true);
    }

    // ---------------- rootfs 下载 / 安装 ----------------
    private void onRootfsInstall() {
        if (!rootfsBusy.compareAndSet(false, true)) {
            Ui.toast(act, "rootfs 正在处理中，稍等一下～");
            return;
        }
        final String url = Prefs.rootfsUrl(act);
        final String sha = Prefs.rootfsSha256(act);
        final long size = Prefs.rootfsSize(act);
        final boolean embedded = RootfsManager.hasEmbeddedArchive(act);
        RootfsManager.Status fs = RootfsManager.inspect(act);
        StringBuilder msg = new StringBuilder();
        if (!RootfsManager.looksLikeSha256(sha)) {
            msg.append("⚠ 当前 sha256 不是 64 位十六进制，会拒绝下载/解压。请先点「更新 rootfs 下载地址 / sha256」。\n\n");
        }
        if (fs.rootfsReady) {
            msg.append("当前已安装 rootfs（").append(fs.version).append("）。\n重新安装并覆盖？（会先停掉正在运行的桥接，旧 rootfs 在安装过程中会临时改名备份、失败自动回滚）\n\n");
        } else {
            msg.append(embedded ? "将安装 APK 内置的独立版 rootfs（Ubuntu 24.04 arm64 + Node + bot.mjs v2）：\n" : "将下载并安装独立版 rootfs（Ubuntu 24.04 arm64 + Node + bot.mjs v2）：\n");
        }
        msg.append("大小：约 ").append(RootfsManager.fmtSize(size > 0 ? size : RootfsInfo.DEFAULT_SIZE));
        if (embedded) msg.append("（APK 内置归档，无需联网下载）");
        msg.append("\nsha256：").append(sha);
        msg.append("\n\n流程：").append(embedded ? "读取 APK 内置归档（可看进度）" : "下载（可看进度）")
                .append(" → App 本地校验 sha256（不一致立即删除并拒绝解压）→ root 侧解压到 App 私有目录并校验文件完整性。继续？");

        new AlertDialog.Builder(act)
                .setTitle("安装 rootfs")
                .setMessage(msg.toString())
                .setNegativeButton("取消", (d, w) -> rootfsBusy.set(false))
                .setPositiveButton("开始", (d, w) -> doRootfsInstall(url, sha, size))
                .setOnCancelListener(dialog -> rootfsBusy.set(false))
                .show();
    }

    private void doRootfsInstall(final String url, final String sha, final long size) {
        final AlertDialog pd = Ui.progress(act, "准备安装 rootfs…");
        final boolean[] startedOk = {false};
        // 安装期间禁止自动守护拉起桥接（否则可能在解压替换 rootfs 时又被 start.sh 拉起）
        Prefs.setUserStopped(act.getApplicationContext(), true);
        act.bg(() -> {
            // 1) root 脚本没装的话先自动装一份（install-rootfs.sh 在 root 侧执行）
            String pre = "";
            RootHelper.Result sc = RootHelper.hasScripts();
            if (!sc.out.contains("YES")) {
                act.ui(() -> { try { pd.setMessage("先安装 root 脚本到 /data/adb/clawbot/…\n（会弹 root 授权框）"); } catch (Exception ignored) {} });
                RootHelper.Result ins = RootHelper.installRootScripts(act);
                if (!ins.out.contains("OK: root")) {
                    final String fail = "还没安装 root 脚本，自动安装也失败了 ❌（退出码 " + ins.code + "）\n\n" + ins.out.trim() + "\n\n请确认 root 已授权后再试。";
                    act.ui(() -> {
                        try { pd.dismiss(); } catch (Exception ignored) {}
                        rootfsBusy.set(false);
                        Ui.alertScroll(act, "rootfs 安装", fail, false);
                        refreshEnv();
                    });
                    return;
                }
                pre = "（已自动安装 root 脚本）\n";
            }
            // 2) rootfs 已就绪时先停掉正在跑的桥接，避免替换文件时被占用
            if (RootfsManager.isReady(act)) {
                act.ui(() -> { try { pd.setMessage("正在停掉运行中的桥接…"); } catch (Exception ignored) {} });
                RootHelper.stop();
            }
            final RootfsManager.InstallResult[] holder = new RootfsManager.InstallResult[1];
            RootfsManager.InstallResult r = RootfsManager.downloadAndInstall(act, url, sha, size,
                    (phase, done, total, pct) -> {
                        final String text;
                        if ("checking".equals(phase)) {
                            text = "检查本地是否已有可用归档…";
                        } else if ("downloading".equals(phase)) {
                            String mb = String.format(java.util.Locale.US, "%.1f / %.1f MB",
                                    done / 1048576.0, (total > 0 ? total : 0) / 1048576.0);
                            boolean builtIn = RootfsManager.hasEmbeddedArchive(act);
                            text = (builtIn ? "正在读取 APK 内置 rootfs…\n" : "正在下载 rootfs…\n")
                                    + (pct >= 0 ? pct + "% · " : "") + (total > 0 ? mb : String.format(java.util.Locale.US, "%.1f MB", done / 1048576.0))
                                    + (builtIn ? "\n（读取完成后会校验 sha256，校验不过会删除并拒绝解压）" : "\n（下载完成后会校验 sha256，校验不过会删除并拒绝解压）");
                        } else if ("verifying".equals(phase)) {
                            text = (RootfsManager.hasEmbeddedArchive(act) ? "读取完成（" : "下载完成（") + RootfsManager.fmtSize(done) + "）\n正在校验 sha256…";
                        } else if ("extracting".equals(phase)) {
                            text = "sha256 校验通过 ✅\n正在解压并安装 rootfs（约 1–2 分钟，请别离开）…";
                        } else if ("done".equals(phase)) {
                            text = "安装完成 ✅";
                        } else {
                            text = "出错了…";
                        }
                        act.ui(() -> { try { pd.setMessage(text); } catch (Exception ignored) {} });
                    });
            holder[0] = r;
            final RootfsManager.InstallResult fr = holder[0];
            final String fpre = pre;
            act.ui(() -> {
                try { pd.dismiss(); } catch (Exception ignored) {}
                rootfsBusy.set(false);
                Ui.alertScroll(act, fr.ok ? "rootfs 安装成功 ✅" : "rootfs 安装失败 ❌",
                        fpre + (fr.ok ? fr.message : (fr.message + "\n\n（如果一直失败，点「查看启动诊断」把诊断内容发给助手看）")), false);
                refreshEnv();
                triggerPoll();
            });
        });
    }

    private void onRootfsSettings() {
        LinearLayout box = Ui.vertical(act);
        int p = Ui.dp(act, 18);
        box.setPadding(p, Ui.dp(act, 8), p, 0);
        box.addView(Ui.hint(act, "默认使用内置的 rootfs 分发地址（见 README）。只有自己重新构建了 rootfs、换了托管地址或镜像时，才需要在这里改；改完只保存在本机。\n注意：sha256 必须和归档文件完全一致（64 位十六进制），否则会被拒绝解压。"));
        TextView l1 = Ui.tv(act, "rootfs 下载地址（URL）", 12.5f, Ui.SUB, false);
        l1.setPadding(0, Ui.dp(act, 8), 0, Ui.dp(act, 3));
        box.addView(l1);
        final EditText etUrl = Ui.etSingle(act, RootfsInfo.DEFAULT_URL, Prefs.rootfsUrl(act));
        etUrl.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        box.addView(etUrl);
        TextView l2 = Ui.tv(act, "sha256（64 位十六进制）", 12.5f, Ui.SUB, false);
        l2.setPadding(0, Ui.dp(act, 8), 0, Ui.dp(act, 3));
        box.addView(l2);
        final EditText etSha = Ui.etSingle(act, RootfsInfo.DEFAULT_SHA256, Prefs.rootfsSha256(act));
        etSha.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        box.addView(etSha);
        TextView tip = Ui.hint(act, "留空保存 = 恢复内置默认。内置默认：\n" + RootfsInfo.DEFAULT_URL + "\n" + RootfsInfo.DEFAULT_SHA256 + "\n大小：" + RootfsManager.fmtSize(RootfsInfo.DEFAULT_SIZE) + "（" + RootfsInfo.DEFAULT_SIZE + " 字节）");
        tip.setPadding(0, Ui.dp(act, 8), 0, Ui.dp(act, 6));
        tip.setTextIsSelectable(true);
        box.addView(tip);

        ScrollView dvScroll = new ScrollView(act);
        dvScroll.addView(box);
        final AlertDialog d = new AlertDialog.Builder(act)
                .setTitle("rootfs 下载地址 / sha256")
                .setView(dvScroll)
                .setNegativeButton("取消", null)
                .setNeutralButton("恢复内置默认", null)
                .setPositiveButton("保存", null)
                .create();
        d.show();
        Ui.applyDialogWidth(d, act, 340);
        d.getButton(DialogInterface.BUTTON_NEUTRAL).setOnClickListener(v -> {
            Prefs.resetRootfsSource(act);
            etUrl.setText(RootfsInfo.DEFAULT_URL);
            etSha.setText(RootfsInfo.DEFAULT_SHA256);
            Ui.toast(act, "已恢复内置默认（点保存后生效）");
        });
        d.getButton(DialogInterface.BUTTON_POSITIVE).setOnClickListener(v -> {
            String url = Ui.str(etUrl);
            String sha = Ui.str(etSha).toLowerCase(java.util.Locale.US);
            boolean urlDefault = url.isEmpty() || url.equals(RootfsInfo.DEFAULT_URL);
            boolean shaDefault = sha.isEmpty() || sha.equals(RootfsInfo.DEFAULT_SHA256);
            if (urlDefault && shaDefault) {
                Prefs.resetRootfsSource(act);
                Ui.toast(act, "已恢复内置默认地址 ✅");
                d.dismiss();
                refreshEnv();
                return;
            }
            if (!(url.startsWith("http://") || url.startsWith("https://"))) {
                Ui.toast(act, "地址需以 http:// 或 https:// 开头（留空 = 用内置默认）");
                return;
            }
            if (!RootfsManager.looksLikeSha256(sha)) {
                Ui.toast(act, "sha256 需为 64 位十六进制（留空 = 用内置默认）");
                return;
            }
            Prefs.setRootfsSource(act, url, sha, 0);
            Ui.toast(act, "已保存自定义 rootfs 下载源 ✅");
            d.dismiss();
            refreshEnv();
        });
    }

    private void onDiag() {
        final String startOut = lastStartOut;
        final AlertDialog pd = Ui.progress(act, "正在收集启动诊断…\n（start.sh 输出 / config.data / 进程 / 端口 / 日志尾部）");
        act.bg(() -> {
            RootHelper.Result d = RootHelper.diag();
            RootHelper.Result q = RootHelper.diagQuick();
            final String diag = d.out == null ? "" : d.out.trim();
            final String quick = q.out == null ? "" : q.out.trim();
            if (!quick.isEmpty()) lastDiagQuick = quick;
            act.ui(() -> {
                try { pd.dismiss(); } catch (Exception ignored) {}
                StringBuilder sb = new StringBuilder();
                sb.append("【start.sh 最近一次输出】\n").append(startOut == null || startOut.isEmpty() ? "（本次打开 App 后还没点过「启动」）" : startOut).append("\n\n");
                sb.append("【进程摘要】\n").append(quick.isEmpty() ? "（无输出：还没安装新版 root 脚本？先点「① 一键安装 root 脚本」）" : quick).append("\n\n");
                sb.append(diag.isEmpty() ? "（diag.sh 无输出：请先「① 一键安装 root 脚本」更新脚本）" : diag);
                Ui.alertScroll(act, "启动诊断", sb.toString(), true);
                refreshEnv();
            });
        });
    }
}
