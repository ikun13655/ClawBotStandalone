package com.clawbot.standalone;

/**
 * rootfs 分发信息（A 方案：首次下载；B 方案：把同名文件放进 app/assets/ 随 APK 内置）。
 * 默认 URL / SHA-256 / 大小由 rootfs/build-rootfs.sh 的产出决定；
 * 用户也可以在 App「状态 → 下载地址与 sha256」里改成自己托管或重新构建的地址（改动只保存在本机 Prefs）。
 */
public final class RootfsInfo {
    public static final String VERSION = "rootfs-24.04-arm64-v4";
    /** 归档文件名：assets 内置（B 方案）与下载落盘（A 方案）都用这个名字 */
    public static final String ARCHIVE_NAME = "rootfs-arm64-24.04-v4.tar.gz";
    /** 默认下载地址（来自本仓库构建脚本产出的 rootfs-arm64-24.04-v4.tar.gz） */
    public static final String DEFAULT_URL = "https://aka.doubaocdn.com/s/Pfnve0cVnp";
    /** 默认归档 sha256（rootfs-arm64-24.04-v4.tar.gz.sha256） */
    public static final String DEFAULT_SHA256 = "26100eb906e0b85fd09dc305bedeb5b2ecceb1d5c467e2fc260847305e747dd2";
    /** 默认归档大小（字节），只用来给下载进度显示总量 / 校验提示，不作为硬性拒绝条件 */
    public static final long DEFAULT_SIZE = 88262025L;

    private RootfsInfo() {}
}