package com.clawbot.standalone;

import android.content.Context;
import android.content.SharedPreferences;

/** 轻量偏好（与业务配置 config.json 分开） */
public final class Prefs {
    private static final String NAME = "clawbot_prefs";

    private Prefs() {}

    private static SharedPreferences sp(Context c) {
        return c.getApplicationContext().getSharedPreferences(NAME, Context.MODE_PRIVATE);
    }

    public static boolean autoStart(Context c) { return sp(c).getBoolean("autoStart", true); }
    public static void setAutoStart(Context c, boolean v) { sp(c).edit().putBoolean("autoStart", v).apply(); }

    public static boolean userStopped(Context c) { return sp(c).getBoolean("userStopped", false); }
    public static void setUserStopped(Context c, boolean v) { sp(c).edit().putBoolean("userStopped", v).apply(); }

    public static String lastAutoStartAt(Context c) { return sp(c).getString("lastAutoStartAt", ""); }
    public static String lastAutoStartResult(Context c) { return sp(c).getString("lastAutoStartResult", ""); }
    public static void setLastAutoStart(Context c, String at, String res) {
        sp(c).edit().putString("lastAutoStartAt", at).putString("lastAutoStartResult", res).apply();
    }

    public static boolean notifAsked(Context c) { return sp(c).getBoolean("notifAsked", false); }
    public static void setNotifAsked(Context c) { sp(c).edit().putBoolean("notifAsked", true).apply(); }

    // ---------- rootfs 下载地址（可改；空 = 用 RootfsInfo.DEFAULT_URL / DEFAULT_SHA256）----------
    public static String rootfsUrl(Context c) {
        String v = sp(c).getString("rootfsUrl", "").trim();
        return v.isEmpty() ? RootfsInfo.DEFAULT_URL : v;
    }
    public static String rootfsSha256(Context c) {
        String v = sp(c).getString("rootfsSha256", "").trim();
        return v.isEmpty() ? RootfsInfo.DEFAULT_SHA256 : v;
    }
    public static long rootfsSize(Context c) {
        if (sp(c).contains("rootfsSize")) return sp(c).getLong("rootfsSize", 0);
        return RootfsInfo.DEFAULT_SIZE;
    }
    public static void setRootfsSource(Context c, String url, String sha256, long size) {
        SharedPreferences.Editor e = sp(c).edit();
        if (url == null || url.trim().isEmpty()) e.remove("rootfsUrl"); else e.putString("rootfsUrl", url.trim());
        if (sha256 == null || sha256.trim().isEmpty()) e.remove("rootfsSha256"); else e.putString("rootfsSha256", sha256.trim().toLowerCase());
        if (size <= 0) e.remove("rootfsSize"); else e.putLong("rootfsSize", size);
        e.apply();
    }
    public static void resetRootfsSource(Context c) {
        sp(c).edit().remove("rootfsUrl").remove("rootfsSha256").remove("rootfsSize").apply();
    }
    public static boolean rootfsSourceIsDefault(Context c) {
        return sp(c).getString("rootfsUrl", "").trim().isEmpty() && sp(c).getString("rootfsSha256", "").trim().isEmpty() && !sp(c).contains("rootfsSize");
    }
}
