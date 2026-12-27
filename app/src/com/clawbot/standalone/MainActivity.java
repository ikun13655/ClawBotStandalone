package com.clawbot.standalone;

import android.Manifest;
import android.app.Activity;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/** 主界面：顶栏 + 4 个底部 Tab（状态 / API / 微信 AI / 登录） */
public class MainActivity extends Activity {
    public static final String VERSION = "2.0.9";

    private static final String[] TAB_TITLES = {"状态", "API 配置", "微信 AI", "登录"};

    private final Handler uiHandler = new Handler(Looper.getMainLooper());
    private FrameLayout container;
    private final TextView[] tabs = new TextView[TAB_TITLES.length];
    private FrameLayout[] pageViews;
    private StatusPage statusPage;
    private ApiPage apiPage;
    private WechatPage wechatPage;
    private LoginPage loginPage;
    private int cur = -1;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        try { getWindow().setStatusBarColor(Ui.PRIMARY_DARK); } catch (Exception ignored) {}
        try { getWindow().setNavigationBarColor(0xFFFFFFFF); } catch (Exception ignored) {}

        LinearLayout root = Ui.vertical(this);
        root.setBackgroundColor(Ui.BG);

        // ---------- 顶栏 ----------
        LinearLayout top = Ui.horizontal(this);
        top.setBackgroundColor(Ui.PRIMARY_DARK);
        top.setGravity(Gravity.CENTER_VERTICAL);
        int hp = Ui.dp(this, 16);
        top.setPadding(hp, Ui.dp(this, 14), hp, Ui.dp(this, 14));
        TextView tvTitle = Ui.tv(this, "ClawBot 独立版", 19f, 0xFFFFFFFF, true);
        top.addView(tvTitle);
        TextView tvVer = Ui.tv(this, " v" + VERSION, 12f, 0xCCFFFFFF, false);
        top.addView(tvVer, Ui.margins(this, Ui.weight1(), 4, 0, 0, 0));
        TextView tvLocal = Ui.tv(this, "本地 127.0.0.1:18022", 11f, 0xCCFFFFFF, false);
        top.addView(tvLocal);
        root.addView(top, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // ---------- 页面容器 ----------
        container = new FrameLayout(this);
        root.addView(container, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        statusPage = new StatusPage(this);
        apiPage = new ApiPage(this);
        wechatPage = new WechatPage(this);
        loginPage = new LoginPage(this);
        View[] pages = {statusPage.view, apiPage.view, wechatPage.view, loginPage.view};
        pageViews = new FrameLayout[pages.length];
        for (int i = 0; i < pages.length; i++) {
            FrameLayout wrap = new FrameLayout(this);
            wrap.addView(pages[i], new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            wrap.setVisibility(View.GONE);
            pageViews[i] = wrap;
            container.addView(wrap, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        }

        // ---------- 底部 Tab ----------
        LinearLayout tabBar = Ui.horizontal(this);
        tabBar.setBackgroundColor(0xFFFFFFFF);
        int tp = Ui.dp(this, 6);
        tabBar.setPadding(tp, tp, tp, tp);
        try { tabBar.setElevation(Ui.dp(this, 10)); } catch (Exception ignored) {}
        for (int i = 0; i < TAB_TITLES.length; i++) {
            final int idx = i;
            TextView tab = new TextView(this);
            tab.setText(TAB_TITLES[i]);
            tab.setGravity(Gravity.CENTER);
            tab.setPadding(0, Ui.dp(this, 10), 0, Ui.dp(this, 10));
            tab.setOnClickListener(v -> showTab(idx));
            tabs[i] = tab;
            tabBar.addView(tab, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        }
        LinearLayout.LayoutParams tblp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        root.addView(tabBar, tblp);

        setContentView(root);
        showTab(0);

        // ---------- 权限 & 守护服务 ----------
        if (Build.VERSION.SDK_INT >= 33 && !Prefs.notifAsked(this)) {
            Prefs.setNotifAsked(this);
            try { requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1001); } catch (Exception ignored) {}
        }
        if (Prefs.autoStart(this)) {
            KeepAliveService.start(this);
        }
    }

    public void showTab(int idx) {
        if (idx < 0 || idx >= pageViews.length) return;
        if (cur == idx) return;
        if (cur >= 0) {
            if (cur == 0) statusPage.onHide();
            else if (cur == 1) apiPage.onHide();
            else if (cur == 2) wechatPage.onHide();
            else if (cur == 3) loginPage.onHide();
            pageViews[cur].setVisibility(View.GONE);
        }
        cur = idx;
        pageViews[idx].setVisibility(View.VISIBLE);
        for (int i = 0; i < tabs.length; i++) {
            if (i == idx) {
                tabs[i].setTextColor(Ui.PRIMARY_DARK);
                tabs[i].setTypeface(Typeface.DEFAULT_BOLD);
                tabs[i].setBackground(Ui.rounded(Ui.PRIMARY_SOFT, 12, this));
            } else {
                tabs[i].setTextColor(Ui.SUB);
                tabs[i].setTypeface(Typeface.DEFAULT);
                tabs[i].setBackgroundColor(0x00000000);
            }
        }
        if (idx == 0) statusPage.onShow();
        else if (idx == 1) apiPage.onShow();
        else if (idx == 2) wechatPage.onShow();
        else if (idx == 3) loginPage.onShow();
    }

    @Override
    protected void onResume() {
        super.onResume();
        // 从「编辑 API」页返回后列表可能变了
        if (cur == 1) apiPage.onShow();
    }

    @Override
    protected void onPause() {
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        try {
            if (statusPage != null) statusPage.onHide();
            if (apiPage != null) apiPage.onHide();
            if (wechatPage != null) wechatPage.onHide();
            if (loginPage != null) loginPage.onHide();
        } catch (Exception ignored) {}
    }

    /** 后台线程执行 */
    public void bg(Runnable r) {
        Thread t = new Thread(r, "clawbot-bg");
        t.setDaemon(true);
        t.start();
    }

    /** 回到主线程执行（Activity 已销毁则丢弃） */
    public void ui(Runnable r) {
        uiHandler.post(() -> {
            if (isFinishing() || isDestroyed()) return;
            try { r.run(); } catch (Exception ignored) {}
        });
    }
}