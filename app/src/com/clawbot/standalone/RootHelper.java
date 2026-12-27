package com.clawbot.standalone;

import android.content.Context;
import android.os.PowerManager;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;

/**
 * root 侧固定脚本的调用入口（ClawBot 独立版）。
 * 安全约定：
 *   - App 只会通过 su 执行 /data/adb/clawbot/ 下的固定脚本（或本 App 私有缓存里的安装脚本）；
 *   - 不把任何用户输入拼进 su 命令；没有「自由编辑 shell 配置」入口，config.data 只读展示；
 *   - 不再读写 /data/adb/clawbot/env.conf（v1.0 的 source 方式已废除），也不再检测 proot 进程。
 */
public final class RootHelper {
    public static final String DIR = "/data/adb/clawbot";

    public static class Result {
        public int code;
        public String out;

        public Result(int code, String out) {
            this.code = code;
            this.out = out == null ? "" : out;
        }

        public boolean ok() { return code == 0; }

        public String oneLine() {
            String s = out.replace("\r", "").trim();
            int i = s.indexOf('\n');
            if (i >= 0) s = s.substring(0, i);
            if (s.length() > 200) s = s.substring(0, 200) + "…";
            return s;
        }
    }

    /** 安装到 /data/adb/clawbot/ 的固定文件清单（和 app/assets/root/ 一一对应） */
    public static final String[] ROOT_ASSETS = {
            "install.sh", "start.sh", "stop.sh", "restart.sh",
            "apply-config.sh", "install-rootfs.sh", "diag.sh", "config.data", "wechat-clawbot.sh"
    };

    private RootHelper() {}

    /** v2.0.7：所有 su 操作串行执行，避免「自动守护 start.sh」和用户点「停止/重启」并发打架 */
    private static final Object OP_LOCK = new Object();

    public static Result run(String command, int timeoutSec) {
        synchronized (OP_LOCK) {
            return runLocked(command, timeoutSec);
        }
    }

    private static Result runLocked(String command, int timeoutSec) {
        Process p = null;
        try {
            ProcessBuilder pb = new ProcessBuilder("su", "-c", command);
            pb.redirectErrorStream(true);
            p = pb.start();
            final Process proc = p;
            final ByteArrayOutputStream bos = new ByteArrayOutputStream();
            Thread reader = new Thread(() -> {
                try (InputStream in = proc.getInputStream()) {
                    byte[] b = new byte[4096];
                    int n;
                    while ((n = in.read(b)) > 0) bos.write(b, 0, n);
                } catch (Exception ignored) {}
            }, "su-reader");
            reader.setDaemon(true);
            reader.start();
            boolean finished = p.waitFor(timeoutSec, TimeUnit.SECONDS);
            if (!finished) {
                try { p.destroy(); } catch (Exception ignored) {}
                try { reader.join(400); } catch (Exception ignored) {}
                return new Result(-1, new String(bos.toByteArray(), StandardCharsets.UTF_8) + "\n[超时 " + timeoutSec + "s]");
            }
            try { reader.join(800); } catch (Exception ignored) {}
            int code = 0;
            try { code = p.exitValue(); } catch (Exception ignored) {}
            return new Result(code, new String(bos.toByteArray(), StandardCharsets.UTF_8));
        } catch (Exception e) {
            if (p != null) {
                try { p.destroy(); } catch (Exception ignored) {}
            }
            return new Result(-2, "无法执行 su：" + e.getMessage());
        }
    }

    // ---------------- 固定操作 ----------------
    public static Result isRoot() { return run("id", 8); }

    public static boolean rootGranted() {
        Result r = isRoot();
        return r.out.contains("uid=0");
    }

    /** 启动：v2.0.9 起 start.sh 自己会等最多约 30 秒（30×1s 单次快照；真机 proot 启动约 11–15 秒）检查 guardian/bot/18022 端口，这里超时放宽到 100 秒留足余量 */
    public static Result start() { return run("sh " + DIR + "/start.sh", 100); }

    /**
     * v2.0.7：只给 KeepAliveService 自动守护用。
     * 在 OP_LOCK 内再检查一次「用户是否刚点了停止」，避免停止操作和自动守护检查并发时把刚停掉的桥接又拉起来。
     */
    public static Result startAuto(Context c) {
        synchronized (OP_LOCK) {
            Context app = c.getApplicationContext();
            if (Prefs.userStopped(app) || !Prefs.autoStart(app)) {
                return new Result(0, "SKIP: 用户已停止桥接或关闭了自动启动");
            }
            return runLocked("sh " + DIR + "/start.sh", 100);
        }
    }

    /** stop.sh v2.0.7+ 扫描 /proc+ps 清掉残留 guardian/bot/proot 并复核 18022，约 4–8 秒，超时放宽到 25 秒 */
    public static Result stop() { return run("sh " + DIR + "/stop.sh", 25); }
    /** 重启 = stop（约 4–8 秒）+ start（v2.0.9 最多约 30 秒），超时放宽到 90 秒 */
    public static Result restart() { return run("sh " + DIR + "/restart.sh", 90); }
    public static Result applyConfig() { return run("sh " + DIR + "/apply-config.sh", 15); }
    /** 解压安装 rootfs（rootfs/install-rootfs.sh，最多约 3 分钟） */
    public static Result installRootfs() { return run("sh " + DIR + "/install-rootfs.sh", 300); }

    public static Result hasScripts() {
        return run("[ -f " + DIR + "/start.sh ] && [ -f " + DIR + "/config.data ] && [ -f " + DIR + "/apply-config.sh ] && [ -f " + DIR + "/install-rootfs.sh ] && [ -f " + DIR + "/diag.sh ] && echo YES || echo NO", 8);
    }

    /** 完整启动诊断（只读，固定脚本 /data/adb/clawbot/diag.sh：config.data、进程、端口、start.log/bot.log/guardian.log 尾部） */
    public static Result diag() { return run("sh " + DIR + "/diag.sh", 45); }

    /** 单行摘要：proot=N guardian=N bot=N port=0/1 */
    public static Result diagQuick() { return run("sh " + DIR + "/diag.sh quick", 25); }

    public static Result addBatteryWhitelist(String pkg) {
        return run("dumpsys deviceidle whitelist +" + pkg, 12);
    }

    public static boolean isBatteryWhitelisted(Context c) {
        try {
            PowerManager pm = (PowerManager) c.getApplicationContext().getSystemService(Context.POWER_SERVICE);
            return pm != null && pm.isIgnoringBatteryOptimizations(c.getPackageName());
        } catch (Exception e) {
            return false;
        }
    }

    /** 把 assets/root 下的脚本解压到 App 私有缓存，再执行里面的 install.sh 安装到 /data/adb/clawbot */
    public static Result installRootScripts(Context c) {
        try {
            Context app = c.getApplicationContext();
            File dir = new File(app.getCacheDir(), "rootinstall");
            if (!dir.exists()) dir.mkdirs();
            for (String name : ROOT_ASSETS) {
                String content = ConfigStore.readAsset(app, "root/" + name);
                if (content == null) continue;
                File f = new File(dir, name);
                try (FileOutputStream fo = new FileOutputStream(f)) {
                    fo.write(content.getBytes(StandardCharsets.UTF_8));
                }
            }
            return run("sh " + dir.getAbsolutePath() + "/install.sh", 30);
        } catch (Exception e) {
            return new Result(-3, "解压脚本失败：" + e.getMessage());
        }
    }
}
