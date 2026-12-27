package com.clawbot.standalone;

import android.app.AlertDialog;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.util.Base64;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONObject;

import java.util.concurrent.atomic.AtomicBoolean;

/** 第 4 页：微信扫码登录 */
public class LoginPage {
    private final MainActivity act;
    public final View view;

    private TextView tvState, tvHint, tvQrPlaceholder, tvVerifyLabel;
    private ImageView ivQr;
    private LinearLayout verifyRow;
    private EditText etCode;
    private Button btnGetQr, btnVerify, btnLogout;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final AtomicBoolean polling = new AtomicBoolean(false);
    private boolean shown = false;
    private int lastQrVersion = -1;
    private Bitmap qrBitmap;

    public LoginPage(MainActivity act) {
        this.act = act;
        ScrollView sv = new ScrollView(act);
        sv.setFillViewport(true);
        LinearLayout box = Ui.vertical(act);
        int pad = Ui.dp(act, 12);
        box.setPadding(pad, pad, pad, Ui.dp(act, 28));
        sv.addView(box, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        this.view = sv;

        // ---------- 状态 + 二维码 ----------
        box.addView(Ui.section(act, "微信 ClawBot 登录"));
        LinearLayout c1 = Ui.card(act);
        tvState = Ui.tv(act, "正在检查登录状态…", 18f, Ui.TEXT, true);
        c1.addView(tvState);
        tvHint = Ui.hint(act, " ");
        tvHint.setPadding(0, Ui.dp(act, 4), 0, Ui.dp(act, 8));
        c1.addView(tvHint);

        FrameLayout qrWrap = new FrameLayout(act);
        qrWrap.setBackground(Ui.roundedStroke(0xFFFFFFFF, Ui.BORDER, 1, 16, act));
        LinearLayout.LayoutParams qlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(act, 292));
        c1.addView(qrWrap, qlp);

        ivQr = new ImageView(act);
        ivQr.setScaleType(ImageView.ScaleType.FIT_CENTER);
        ivQr.setBackgroundColor(0xFFFFFFFF);
        ivQr.setPadding(Ui.dp(act, 10), Ui.dp(act, 10), Ui.dp(act, 10), Ui.dp(act, 10));
        ivQr.setVisibility(View.GONE);
        FrameLayout.LayoutParams ilp = new FrameLayout.LayoutParams(Ui.dp(act, 272), Ui.dp(act, 272), Gravity.CENTER);
        qrWrap.addView(ivQr, ilp);

        tvQrPlaceholder = Ui.hint(act, "还没有二维码\n\n点下面「获取登录二维码」");
        tvQrPlaceholder.setGravity(Gravity.CENTER);
        tvQrPlaceholder.setTextSize(13f);
        qrWrap.addView(tvQrPlaceholder, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        tvQrPlaceholder.setPadding(Ui.dp(act, 18), 0, Ui.dp(act, 18), 0);
        box.addView(c1);

        // ---------- 验证码 ----------
        verifyRow = Ui.vertical(act);
        verifyRow.setBackground(Ui.roundedStroke(Ui.PRIMARY_SOFT, Ui.PRIMARY, 1, 14, act));
        int vp = Ui.dp(act, 12);
        verifyRow.setPadding(vp, vp, vp, vp);
        verifyRow.setLayoutParams(Ui.margins(act, Ui.matchWrap(), 0, Ui.dp(act, 12), 0, 0));
        tvVerifyLabel = Ui.tv(act, "手机上微信显示了一串数字验证码，填在这里：", 13f, Ui.TEXT, true);
        verifyRow.addView(tvVerifyLabel);
        LinearLayout vrow = Ui.horizontal(act);
        vrow.setPadding(0, Ui.dp(act, 8), 0, 0);
        etCode = Ui.et(act, "数字验证码", "", InputType.TYPE_CLASS_NUMBER);
        btnVerify = Ui.btn(act, "提交验证码", true);
        vrow.addView(etCode, Ui.margins(act, Ui.weight1(), 0, 0, 8, 0));
        vrow.addView(btnVerify, Ui.margins(act, Ui.wrapWrap(), 0, 0, 0, 0));
        verifyRow.addView(vrow);
        verifyRow.setVisibility(View.GONE);
        box.addView(verifyRow);

        // ---------- 按钮 ----------
        LinearLayout btns = Ui.horizontal(act);
        btns.setPadding(0, Ui.dp(act, 14), 0, 0);
        btnGetQr = Ui.btn(act, "获取登录二维码", true);
        btnLogout = Ui.btn(act, "退出登录", false);
        btns.addView(btnGetQr, Ui.margins(act, Ui.weight1(), 0, 0, 4, 0));
        btns.addView(btnLogout, Ui.margins(act, Ui.weight1(), 4, 0, 0, 0));
        box.addView(btns);

        // ---------- 提示 ----------
        LinearLayout c3 = Ui.card(act);
        c3.setLayoutParams(Ui.margins(act, Ui.matchWrap(), 0, Ui.dp(act, 14), 0, 0));
        c3.addView(Ui.tv(act, "说明", 14f, Ui.TEXT, true));
        TextView tip = Ui.hint(act, "• 点「获取登录二维码」后用手机微信扫码，按手机提示确认；有时需要输入手机微信上显示的数字验证码。\n• 二维码约 1 分钟有效，过期会自动刷新，扫最新那张就行。\n• 登录成功会自动保存账号并启动桥接，不用手动重启。\n• 本 Bot 只回复你绑定的这个微信号本人，不会回复别人。\n• 微信的 context token 会过期：如果主动推送报「缺 context token / token 过期」，在微信里给 ClawBot 随便发一句消息就能刷新。\n• 「退出登录」会清掉本机（rootfs 内）保存的全部 ClawBot 登录凭据，之后要重新扫码。");
        tip.setPadding(0, Ui.dp(act, 6), 0, 0);
        c3.addView(tip);
        box.addView(c3);

        btnGetQr.setOnClickListener(v -> doGetQr());
        btnVerify.setOnClickListener(v -> doVerify());
        btnLogout.setOnClickListener(v -> doLogout());
    }

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            if (!shown) return;
            pollOnce();
            handler.postDelayed(this, 1500);
        }
    };

    public void onShow() {
        shown = true;
        handler.removeCallbacks(tick);
        handler.post(tick);
    }

    public void onHide() {
        shown = false;
        handler.removeCallbacks(tick);
    }

    private static Bitmap decodeQr(String b64) {
        try {
            byte[] bytes = Base64.decode(b64, Base64.DEFAULT);
            return BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
        } catch (Exception e) {
            return null;
        }
    }

    private static String sOr(JSONObject o, String k, String def) {
        if (o == null || o.isNull(k)) return def;
        String v = o.optString(k, def);
        return v == null ? def : v;
    }

    private void showQr(Bitmap bm) {
        if (bm == null) return;
        qrBitmap = bm;
        ivQr.setImageBitmap(bm);
        ivQr.setVisibility(View.VISIBLE);
        tvQrPlaceholder.setVisibility(View.GONE);
    }

    private void clearQr() {
        qrBitmap = null;
        ivQr.setImageDrawable(null);
        ivQr.setVisibility(View.GONE);
        tvQrPlaceholder.setVisibility(View.VISIBLE);
        tvQrPlaceholder.setText("二维码已失效\n\n点下面「获取登录二维码」刷新");
    }

    private void pollOnce() {
        if (polling.get()) return;
        polling.set(true);
        act.bg(() -> {
            JSONObject st = null;
            String err = null;
            try {
                st = ApiClient.get(act, "/login/status", 1600);
                if (st.optBoolean("ok", false) && st.optBoolean("hasQr", false) && st.optInt("qrVersion", 0) != lastQrVersion) {
                    JSONObject q = ApiClient.get(act, "/login/qr", 5000);
                    String png = q.isNull("qrPng") ? "" : q.optString("qrPng", "");
                    if (!png.isEmpty()) {
                        final Bitmap bm = decodeQr(png);
                        final int qv = q.optInt("qrVersion", st.optInt("qrVersion", 0));
                        act.ui(() -> {
                            lastQrVersion = qv;
                            if (shown) showQr(bm);
                        });
                    }
                }
            } catch (Exception e) {
                err = e.getMessage();
            }
            polling.set(false);
            final JSONObject fst = st;
            final String ferr = err;
            act.ui(() -> {
                if (shown) render(fst, ferr);
            });
        });
    }

    private void render(JSONObject st, String err) {
        if (st == null || !st.optBoolean("ok", false)) {
            tvState.setText("⚪ 连不上桥接进程");
            tvState.setTextColor(Ui.SUB);
            tvHint.setText("本地控制接口 127.0.0.1:18022 没响应（" + (err == null ? "无连接" : err) + "）。\n先到「状态」页点「启动」，再回来这里登录。");
            verifyRow.setVisibility(View.GONE);
            return;
        }
        String s = st.optString("status", "idle");
        String msg = st.optString("message", "");
        String acc = sOr(st, "account", "");
        boolean loggedIn = st.optBoolean("loggedIn", false);
        boolean hasQr = st.optBoolean("hasQr", false);

        switch (s) {
            case "wait":
                tvState.setText("📱 等待扫码");
                tvState.setTextColor(Ui.PRIMARY_DARK);
                tvHint.setText((msg.isEmpty() ? "请用手机微信扫描上面的二维码" : msg) + "\n二维码约 1 分钟有效，过期会自动刷新。");
                break;
            case "scaned":
                tvState.setText("👀 已扫码，请在手机上确认");
                tvState.setTextColor(Ui.WARN);
                tvHint.setText(msg.isEmpty() ? "在手机微信里点确认登录。" : msg);
                break;
            case "need_verifycode":
                tvState.setText("🔢 需要输入数字验证码");
                tvState.setTextColor(Ui.WARN);
                tvHint.setText(msg.isEmpty() ? "请输入手机微信上显示的数字验证码。" : msg);
                break;
            case "connected":
                tvState.setText("✅ 已连接" + (acc.isEmpty() ? "" : "：" + acc));
                tvState.setTextColor(Ui.OK);
                tvHint.setText((msg.isEmpty() ? "登录成功" : msg) + "\n已自动启动桥接，回「状态」页看看运行情况吧～");
                break;
            case "expired":
                tvState.setText("⌛ 二维码已过期");
                tvState.setTextColor(Ui.WARN);
                tvHint.setText(msg.isEmpty() ? "点「获取登录二维码」刷新。" : msg);
                break;
            case "error":
                tvState.setText("⚠ 登录出错");
                tvState.setTextColor(Ui.ERR);
                tvHint.setText((msg.isEmpty() ? "未知错误" : msg) + "\n再点一次「获取登录二维码」试试。");
                break;
            case "idle":
            default:
                if (loggedIn) {
                    tvState.setText("✅ 已登录" + (acc.isEmpty() ? "" : "：" + acc));
                    tvState.setTextColor(Ui.OK);
                    tvHint.setText("当前微信账号已保存，桥接进程在线时会自动收发消息。");
                } else {
                    tvState.setText("⚪ 未登录");
                    tvState.setTextColor(Ui.SUB);
                    tvHint.setText(msg.isEmpty() || "还没有登录微信 ClawBot".equals(msg) ? "点下面「获取登录二维码」，用手机微信扫码登录。" : msg);
                }
                break;
        }
        boolean showVerify = "need_verifycode".equals(s);
        verifyRow.setVisibility(showVerify ? View.VISIBLE : View.GONE);
        if (showVerify) {
            tvVerifyLabel.setText(msg.isEmpty() ? "手机上微信显示了一串数字验证码，填在这里：" : msg + "（填在下面）");
        }
        if (!hasQr && !"connected".equals(s) && !loggedIn) {
            if (qrBitmap != null) clearQr();
        }
        if ("connected".equals(s) || (loggedIn && !"wait".equals(s) && !"scaned".equals(s) && !"need_verifycode".equals(s))) {
            btnGetQr.setText("重新获取二维码");
        } else {
            btnGetQr.setText("获取登录二维码");
        }
    }

    private void doGetQr() {
        final AlertDialog pd = Ui.progress(act, "正在向微信请求登录二维码…");
        act.bg(() -> {
            JSONObject r = null;
            String err = null;
            Bitmap bm = null;
            try {
                JSONObject body = new JSONObject();
                r = ApiClient.post(act, "/login/qr", body, 20000);
                String png = r.isNull("qrPng") ? "" : r.optString("qrPng", "");
                if (!png.isEmpty()) bm = decodeQr(png);
            } catch (Exception e) {
                err = e.getMessage();
            }
            final JSONObject fr = r;
            final String ferr = err;
            final Bitmap fbm = bm;
            act.ui(() -> {
                try { pd.dismiss(); } catch (Exception ignored) {}
                if (fr == null) {
                    Ui.alert(act, "获取二维码失败", "连不上本地控制接口（" + ferr + "）。\n先到「状态」页启动桥接。");
                    return;
                }
                if (!fr.optBoolean("ok", false) && fr.has("error") && !fr.isNull("error")) {
                    Ui.alert(act, "获取二维码失败", fr.optString("error", "未知错误"));
                    return;
                }
                lastQrVersion = fr.optInt("qrVersion", 0);
                if (fbm != null) showQr(fbm);
                else if (!"connected".equals(fr.optString("status", ""))) {
                    Ui.toast(act, "二维码还没生成出来：看看状态提示，稍等会自动刷新");
                }
                render(fr, null);
            });
        });
    }

    private void doVerify() {
        final String code = Ui.str(etCode);
        if (!code.matches("\\d{1,12}")) {
            Ui.toast(act, "验证码应为纯数字");
            return;
        }
        final AlertDialog pd = Ui.progress(act, "正在提交验证码…");
        act.bg(() -> {
            JSONObject r = null;
            String err = null;
            try {
                JSONObject body = new JSONObject();
                body.put("code", code);
                r = ApiClient.post(act, "/login/verify", body, 10000);
            } catch (Exception e) {
                err = e.getMessage();
            }
            final JSONObject fr = r;
            final String ferr = err;
            act.ui(() -> {
                try { pd.dismiss(); } catch (Exception ignored) {}
                if (fr == null) { Ui.alert(act, "提交失败", "连不上本地控制接口：" + ferr); return; }
                if (fr.optBoolean("ok", false)) {
                    etCode.setText("");
                    Ui.toast(act, "验证码已提交，等手机确认…");
                    render(fr, null);
                } else {
                    Ui.alert(act, "验证码提交失败", fr.optString("error", "未知错误"));
                }
                pollOnce();
            });
        });
    }

    private void doLogout() {
        new AlertDialog.Builder(act)
                .setTitle("退出登录")
                .setMessage("会清掉 rootfs 内全部 ClawBot 登录凭据（本机保存的账号 / token / 登录状态）。下次需要重新扫码登录。继续？")
                .setNegativeButton("取消", null)
                .setPositiveButton("退出登录", (d, w) -> {
                    final AlertDialog pd = Ui.progress(act, "正在退出登录…");
                    act.bg(() -> {
                        JSONObject r = null;
                        String err = null;
                        try {
                            r = ApiClient.post(act, "/logout", new JSONObject(), 15000);
                        } catch (Exception e) {
                            err = e.getMessage();
                        }
                        final JSONObject fr = r;
                        final String ferr = err;
                        act.ui(() -> {
                            try { pd.dismiss(); } catch (Exception ignored) {}
                            if (fr == null) {
                                Ui.alert(act, "退出登录失败", "连不上本地控制接口：" + ferr);
                                return;
                            }
                            lastQrVersion = -1;
                            clearQr();
                            Ui.toast(act, fr.optBoolean("ok", false) ? "已退出登录" : "退出登录：" + fr.optString("error", "未知错误"));
                            render(fr, null);
                            pollOnce();
                        });
                    });
                })
                .show();
    }
}