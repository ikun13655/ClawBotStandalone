package com.clawbot.standalone;

import android.content.Context;
import android.os.StatFs;

import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.Locale;

/**
 * rootfs 的下载 / sha256 校验 / 解压安装（A 方案默认：首次下载；若 assets 里内置了同名归档则优先用内置的）。
 *
 * 流程（全部在 App 进程里做下载与校验，解压交给 root 侧的固定脚本 /data/adb/clawbot/install-rootfs.sh）：
 *   1) 找归档：assets 内置（B 方案）> $files/rootfs.tar.gz（已下载过且 sha 对）> 从 URL 下载到 rootfs.tar.gz.tmp（带进度）
 *   2) 边下边算 sha256；下完与期望值比对，不一致 → 删掉 .tmp，拒绝解压并报错
 *   3) 校验通过 → 原子改名为 rootfs.tar.gz → su -c "sh /data/adb/clawbot/install-rootfs.sh"
 *      （脚本自己会再检查归档成员名没有绝对路径 / ..，解到暂存目录校验完整后原子替换 rootfs）
 */
public final class RootfsManager {
    public static final int MIN_FREE_BYTES = 1200 * 1024 * 1024; // 解压时压缩包 + 解出的暂存目录 + 临时 tar（约 710MB）再留余量

    public static class Status {
        public boolean rootfsReady;      // rootfs 目录 + manifest + bot.mjs + node 都在
        public String version = "";
        public String node = "";
        public String bot = "";
        public String manifestError = "";
        public boolean prootReady;       // files/proot + proot-loader + proot-loader32 + libtalloc.so.2 + libandroid-shmem.so
        public boolean archiveExists;    // files/rootfs.tar.gz 在（已下载未解压 / 已解压保留）
        public long archiveBytes;
    }

    public interface ProgressCb {
        /** phase: checking | downloading | verifying | extracting | done | error；percent: 0–100，未知时 -1 */
        void onProgress(String phase, long done, long total, int percent);
    }

    public static class InstallResult {
        public boolean ok;
        public String message = "";
        public String sha256 = "";
        public long bytes;
        public String phase = "";
    }

    private RootfsManager() {}

    public static File filesDir(Context c) { return c.getApplicationContext().getFilesDir(); }
    public static File rootfsDir(Context c) { return new File(filesDir(c), "rootfs"); }
    public static File prootFile(Context c) { return new File(filesDir(c), "proot"); }
    public static File archiveFile(Context c) { return new File(filesDir(c), "rootfs.tar.gz"); }
    public static File tmpFile(Context c) { return new File(filesDir(c), "rootfs.tar.gz.tmp"); }
    public static File manifestFile(Context c) { return new File(rootfsDir(c), "opt/clawbot/manifest.json"); }

    public static Status inspect(Context c) {
        Status s = new Status();
        Context app = c.getApplicationContext();
        File rootfs = rootfsDir(app);
        File mf = manifestFile(app);
        s.rootfsReady = false;
        if (rootfs.isDirectory() && mf.isFile()
                && new File(rootfs, "opt/clawbot/app/bot.mjs").isFile()
                && new File(rootfs, "opt/clawbot/app/guardian.sh").isFile()
                && new File(rootfs, "opt/node/bin/node").isFile()) {
            try {
                JSONObject m = new JSONObject(ConfigStore.readFileText(mf, 65536));
                s.version = m.optString("version", "");
                s.node = m.optString("node", "");
                s.bot = m.optString("bot", "");
                s.rootfsReady = true;
                if (!RootfsInfo.VERSION.equals(s.version)) {
                    s.manifestError = "已安装旧版 rootfs（" + s.version + "），新版需要 " + RootfsInfo.VERSION + " → 请重新「下载并安装 rootfs」（内置 proot-loader）";
                    s.rootfsReady = false;
                }
            } catch (Exception e) {
                s.manifestError = "manifest.json 解析失败：" + e.getMessage();
            }
        }
        s.prootReady = prootFile(app).isFile()
                && new File(filesDir(app), "proot-loader").isFile()
                && new File(filesDir(app), "proot-loader32").isFile()
                && new File(filesDir(app), "libtalloc.so.2").isFile()
                && new File(filesDir(app), "libandroid-shmem.so").isFile();
        File ar = archiveFile(app);
        s.archiveExists = ar.isFile() && ar.length() > 0;
        s.archiveBytes = s.archiveExists ? ar.length() : 0;
        return s;
    }

    public static boolean isReady(Context c) {
        Status s = inspect(c);
        return s.rootfsReady && s.prootReady;
    }

    /** assets 里有没有内置 rootfs 归档（B 方案） */
    public static boolean hasEmbeddedArchive(Context c) {
        InputStream in = null;
        try {
            in = c.getApplicationContext().getAssets().open(RootfsInfo.ARCHIVE_NAME);
            return true;
        } catch (Exception e) {
            return false;
        } finally {
            if (in != null) try { in.close(); } catch (Exception ignored) {}
        }
    }

    public static String sha256Hex(File f) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        try (InputStream in = new FileInputStream(f)) {
            byte[] b = new byte[65536];
            int n;
            while ((n = in.read(b)) > 0) md.update(b, 0, n);
        }
        return hex(md.digest());
    }

    public static String hex(byte[] d) {
        StringBuilder sb = new StringBuilder();
        for (byte x : d) sb.append(String.format(Locale.US, "%02x", x));
        return sb.toString();
    }

    public static boolean looksLikeSha256(String s) {
        return s != null && s.trim().matches("[0-9a-fA-F]{64}");
    }

    /**
     * 下载（或内置 / 复用已下载）→ sha256 校验 → 调 root 脚本解压安装。
     * 注意：此函数会阻塞，必须在后台线程调用；失败不抛异常，看 InstallResult.ok / message。
     */
    public static InstallResult downloadAndInstall(Context c, String url, String expectedSha256, long expectedSize, ProgressCb cb) {
        final Context app = c.getApplicationContext();
        InstallResult r = new InstallResult();
        String wantSha = expectedSha256 == null ? "" : expectedSha256.trim().toLowerCase(Locale.US);
        try {
            if (!looksLikeSha256(wantSha)) {
                r.phase = "error";
                r.message = "缺少合法的 sha256 校验值（应为 64 位十六进制）。请在「下载地址与 sha256」里填写后再试；没有校验值不会解压任何东西。";
                emit(cb, "error", 0, 0, -1);
                return r;
            }
            if (url != null && !url.trim().isEmpty() && !(url.startsWith("http://") || url.startsWith("https://"))) {
                r.phase = "error";
                r.message = "下载地址必须以 http:// 或 https:// 开头";
                emit(cb, "error", 0, 0, -1);
                return r;
            }
            // 1) 空间检查
            try {
                StatFs sf = new StatFs(filesDir(app).getAbsolutePath());
                long free = sf.getAvailableBytes();
                if (free < MIN_FREE_BYTES) {
                    r.phase = "error";
                    r.message = "手机存储空间不够：App 私有目录只剩 " + fmtSize(free) + "，至少需要 " + fmtSize(MIN_FREE_BYTES) + "（下载 + 解压 + 替换旧 rootfs 的余量）。清理空间后再试。";
                    emit(cb, "error", 0, 0, -1);
                    return r;
                }
            } catch (Exception ignored) {}

            File archive = archiveFile(app);
            File tmp = tmpFile(app);
            String gotSha = "";

            // 2) 已有归档（上次下好但没解压 / 或已解压保留的同一份）且 sha 匹配 → 直接复用，不重复下载
            emit(cb, "checking", 0, 0, -1);
            if (archive.isFile() && archive.length() > 0) {
                gotSha = sha256Hex(archive);
                if (gotSha.equals(wantSha)) {
                    r.sha256 = gotSha;
                    r.bytes = archive.length();
                } else {
                    gotSha = "";
                }
            }

            if (gotSha.isEmpty()) {
                if (hasEmbeddedArchive(app)) {
                    // B 方案：APK 内置归档
                    emit(cb, "downloading", 0, -1, 0);
                    long total = expectedSize > 0 ? expectedSize : -1;
                    gotSha = copyAssetWithSha(app, tmp, total, cb);
                    r.bytes = tmp.length();
                } else {
                    if (url == null || url.trim().isEmpty()) {
                        r.phase = "error";
                        r.message = "没有下载地址：请点「下载地址与 sha256」填一个，或把 rootfs 归档内置进 APK（见 README 的 B 方案）";
                        emit(cb, "error", 0, 0, -1);
                        return r;
                    }
                    emit(cb, "downloading", 0, expectedSize > 0 ? expectedSize : -1, 0);
                    long dlSize = downloadWithSha(tmp, url.trim(), expectedSize, cb);
                    r.bytes = dlSize;
                    gotSha = sha256Hex(tmp);
                }
                emit(cb, "verifying", r.bytes, r.bytes, -1);
                if (!wantSha.equals(gotSha)) {
                    // 校验失败：拒绝解压，删掉临时文件
                    //noinspection ResultOfMethodCallIgnored
                    tmp.delete();
                    r.phase = "error";
                    r.sha256 = gotSha;
                    r.message = "sha256 校验失败，已删除下载文件并拒绝解压。\n期望：" + wantSha + "\n实际：" + gotSha + "\n\n可能是下载被劫持/截断、链接内容变了，或 sha256 填错了。请到「下载地址与 sha256」核对后重试。";
                    emit(cb, "error", 0, 0, -1);
                    return r;
                }
                if (archive.exists()) {
                    //noinspection ResultOfMethodCallIgnored
                    archive.delete();
                }
                if (!tmp.renameTo(archive)) {
                    // rename 失败就退化成流拷贝
                    try (InputStream in = new FileInputStream(tmp); FileOutputStream fo = new FileOutputStream(archive)) {
                        byte[] b = new byte[65536];
                        int n;
                        while ((n = in.read(b)) > 0) fo.write(b, 0, n);
                    }
                    //noinspection ResultOfMethodCallIgnored
                    tmp.delete();
                }
            }
            r.sha256 = gotSha;

            // 3) 交给 root 脚本解压安装
            emit(cb, "extracting", r.bytes, r.bytes, -1);
            RootHelper.Result rr = RootHelper.installRootfs();
            String out = rr.out == null ? "" : rr.out.trim();
            if (rr.ok() && out.contains("OK: rootfs")) {
                r.ok = true;
                r.phase = "done";
                r.message = "rootfs 安装成功 ✅\nsha256 校验通过：" + gotSha + "\n归档：" + fmtSize(r.bytes) + "\n\n" + out;
                emit(cb, "done", r.bytes, r.bytes, 100);
            } else {
                r.phase = "error";
                r.message = "解压/安装 rootfs 失败 ❌（退出码 " + rr.code + "）\n\n" + lastLines(out, 1200);
                emit(cb, "error", 0, 0, -1);
            }
            return r;
        } catch (Exception e) {
            r.phase = "error";
            r.message = "安装 rootfs 出错：" + e.getClass().getSimpleName() + "：" + e.getMessage();
            emit(cb, "error", 0, 0, -1);
            return r;
        }
    }

    /** 复用一个已经下载好、且已校验过的 rootfs.tar.gz，只做解压安装 */
    public static InstallResult installExistingArchive(Context c) {
        InstallResult r = new InstallResult();
        File ar = archiveFile(c.getApplicationContext());
        if (!ar.isFile() || ar.length() <= 0) {
            r.message = "还没有 rootfs.tar.gz，请先点「下载并安装 rootfs」";
            return r;
        }
        emit(null, "extracting", 0, 0, -1);
        RootHelper.Result rr = RootHelper.installRootfs();
        String out = rr.out == null ? "" : rr.out.trim();
        if (rr.ok() && out.contains("OK: rootfs")) {
            r.ok = true;
            r.message = "rootfs 解压安装成功 ✅\n\n" + out;
        } else {
            r.message = "解压/安装 rootfs 失败 ❌（退出码 " + rr.code + "）\n\n" + lastLines(out, 1200);
        }
        return r;
    }

    // ---------------------------------------------------------------- 下载 --
    private static long downloadWithSha(File tmp, String urlStr, long expectedSize, ProgressCb cb) throws Exception {
        HttpURLConnection conn = null;
        InputStream in = null;
        FileOutputStream fo = null;
        try {
            String cur = urlStr;
            int code = 0;
            for (int hop = 0; hop < 6; hop++) {
                URL u = new URL(cur);
                conn = (HttpURLConnection) u.openConnection();
                conn.setInstanceFollowRedirects(false);
                conn.setConnectTimeout(20000);
                conn.setReadTimeout(60000);
                conn.setRequestMethod("GET");
                conn.setRequestProperty("User-Agent", "ClawBotStandalone/" + MainActivity.VERSION);
                conn.setRequestProperty("Accept", "*/*");
                conn.setRequestProperty("Accept-Encoding", "identity");
                conn.connect();
                code = conn.getResponseCode();
                if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                    String loc = conn.getHeaderField("Location");
                    conn.disconnect();
                    conn = null;
                    if (loc == null || loc.trim().isEmpty()) throw new IOException("服务器返回重定向但没有 Location");
                    cur = new URL(new URL(cur), loc.trim()).toString();
                    continue;
                }
                break;
            }
            if (conn == null) throw new IOException("重定向次数过多");
            if (code != 200) {
                // 注意：CDN 的 HEAD 可能返回 404，这里只认 GET 的 200
                throw new IOException("下载服务器返回 HTTP " + code);
            }
            long total = conn.getContentLengthLong();
            if (total <= 0 && expectedSize > 0) total = expectedSize;
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            in = conn.getInputStream();
            fo = new FileOutputStream(tmp);
            byte[] buf = new byte[65536];
            long done = 0;
            long lastEmit = 0;
            int n;
            while ((n = in.read(buf)) > 0) {
                fo.write(buf, 0, n);
                md.update(buf, 0, n);
                done += n;
                long now = System.currentTimeMillis();
                if (now - lastEmit > 250) {
                    lastEmit = now;
                    int pct = total > 0 ? (int) Math.min(100, done * 100 / total) : -1;
                    emit(cb, "downloading", done, total, pct);
                }
            }
            fo.flush();
            fo.getFD().sync();
            emit(cb, "downloading", done, total > 0 ? total : done, 100);
            return done;
        } finally {
            if (fo != null) try { fo.close(); } catch (Exception ignored) {}
            if (in != null) try { in.close(); } catch (Exception ignored) {}
            if (conn != null) try { conn.disconnect(); } catch (Exception ignored) {}
        }
    }

    private static String copyAssetWithSha(Context app, File tmp, long totalHint, ProgressCb cb) throws Exception {
        try (InputStream in = app.getAssets().open(RootfsInfo.ARCHIVE_NAME); FileOutputStream fo = new FileOutputStream(tmp)) {
            byte[] buf = new byte[65536];
            long done = 0, lastEmit = 0;
            long total = totalHint > 0 ? totalHint : -1;
            int n;
            while ((n = in.read(buf)) > 0) {
                fo.write(buf, 0, n);
                done += n;
                long now = System.currentTimeMillis();
                if (now - lastEmit > 250) {
                    lastEmit = now;
                    int pct = total > 0 ? (int) Math.min(100, done * 100 / total) : -1;
                    emit(cb, "downloading", done, total, pct);
                }
            }
            fo.flush();
            fo.getFD().sync();
            emit(cb, "downloading", done, total > 0 ? total : done, 100);
            return ""; // 调用方会再算 sha
        }
    }

    private static void emit(ProgressCb cb, String phase, long done, long total, int pct) {
        if (cb == null) return;
        try { cb.onProgress(phase, done, total, pct); } catch (Exception ignored) {}
    }

    public static String fmtSize(long b) {
        if (b < 0) return "未知大小";
        if (b >= 1024L * 1024 * 1024) return String.format(Locale.US, "%.2f GB", b / (1024.0 * 1024 * 1024));
        if (b >= 1024L * 1024) return String.format(Locale.US, "%.1f MB", b / (1024.0 * 1024));
        if (b >= 1024) return String.format(Locale.US, "%.1f KB", b / 1024.0);
        return b + " B";
    }

    private static String lastLines(String s, int max) {
        if (s == null) return "";
        s = s.trim();
        if (s.length() <= max) return s;
        return "…" + s.substring(s.length() - max);
    }
}