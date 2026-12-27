# ClawBot 独立版 v2.1.1（ClawBotStandalone）

**完全独立的 Android App**：自带 proot + 精简 rootfs（Ubuntu 24.04 arm64 + Node.js 24 + 微信桥接），对话引擎由 `bot.mjs` 直连模型 API（Node 原生 `fetch`），支持多轮上下文、联网搜索（百度 + Bing + 热点榜单）、定时主动推送、本地控制接口 token 鉴权。

- **包名**：`com.clawbot.standalone`
- **版本**：`2.1.1` / versionCode `13`
- **适用设备**：Android 8.0+（minSdk 26）、**arm64-v8a / aarch64**，已 root（Magisk / KernelSU / APatch 任一，`su -c` 可用）
- **v2.1.1 安装包**：**已内置 rootfs v4**（`rootfs-arm64-24.04-v4.tar.gz`，88,262,025 字节，sha256 `26100eb906e0b85fd09dc305bedeb5b2ecceb1d5c467e2fc260847305e747dd2`），安装 rootfs 这一步无需联网，不依赖 CDN 短链。
- APK 大小：88,447,042 字节（约 84.4 MB）；sha256 `472bd51a5f6a5ce06809062928fca06e952552131b3d2a4133cae1668d0380a0`
- 签名证书 SHA-256：`b9650640f4b9bf85a4bfc528bb1825aa485246694ba6e148357171ab44410939`（V2 + V3 签名，支持覆盖安装旧版并保留数据）

## 功能

- **微信桥接**：微信扫码登录，只回复绑定的微信号本人；支持多轮上下文、`/new` / `/reset` 清空上下文。
- **直连模型 API**：支持 `openai-completions`、`anthropic-messages`、`google-generative-ai` 三种协议；API Key 只保存在 App 私有目录与 rootfs 配置文件（权限 600），不写入日志和控制接口返回值。
- **联网搜索**：中文网页搜索优先百度 + Bing 兜底；支持热点源直连（百度热搜、头条热榜、B站热搜、IT之家、爱范儿、少数派 RSS）；可选配置 Bing Web Search API 或自建 SearXNG。
- **主动推送**：支持定时趣事/聊天推送、`/trigger`、`/send` 等控制接口。
- **本地控制接口**：监听 `127.0.0.1:18022`，全部接口只认请求头 `X-Clawbot-Token`。
- **自带运行环境**：APK 内置 rootfs 与 proot，不需要电脑协助，也不需要其他 App 配合运行。

## 安装与首次使用

1. 从 [Releases](https://github.com/ikun13655/ClawBotStandalone/releases) 下载 `ClawBotStandalone-v2.1.1.apk` 并安装。
2. 打开 App，在状态页点 **「① 一键安装 root 脚本」**，按提示授予 root 权限。
3. 点 **「② 安装 rootfs」**：App 会从 APK 内置归档读取 rootfs v4，校验 sha256 后解压安装（约 1–2 分钟，请勿离开）。
4. 点 **「③ 启动」**，耐心等待 15–45 秒。
5. 到 **「登录」** 页扫码登录微信；到 **「API 配置」** 添加模型 API（可点「获取模型列表」自动拉取）。

> 安装 rootfs 前请确保 App 私有目录有 **≥1.2 GB** 可用空间。升级时直接覆盖安装新版 APK，再点一次「① 一键安装 root 脚本」即可；rootfs 版本未变化时无需重装。

## 项目结构

```text
wechat-clawbot-standalone/
├── app/
│   ├── AndroidManifest.xml
│   ├── build.sh                  # 纯命令行打包脚本（aapt2 / javac / d8 / zipalign / apksigner）
│   ├── assets/
│   │   ├── root/                 # 随 APK 分发的 root 脚本（与根目录 root/ 一致）
│   │   └── config.default.json   # 默认配置
│   ├── res/                      # 图标、字符串等 Android 资源
│   └── src/com/clawbot/standalone/   # 19 个 Java 源文件
├── proot/
│   ├── bot.mjs                   # 微信桥接 + 模型调用 + 搜索 + 控制接口
│   ├── config.default.json
│   ├── guardian.sh               # rootfs 内守护进程
│   ├── proot-start-inner.sh      # proot 内启动入口
│   └── package.json / package-lock.json
├── root/                         # 安装到 /data/adb/clawbot/ 的固定 root 脚本
│   ├── install.sh / start.sh / stop.sh / restart.sh
│   ├── diag.sh / install-rootfs.sh / apply-config.sh
│   ├── config.data / wechat-clawbot.sh
└── rootfs/
    └── build-rootfs.sh           # 重建 rootfs-arm64-24.04-v4.tar.gz
```

## 构建

### 构建 App

需要 **Android SDK**（build-tools 里的 `aapt2` / `d8` / `zipalign` / `apksigner` 与 `platforms/android-34`～`36` 的 `android.jar`）和 **JDK 17**。

```bash
cd app
KS_PASS='你的签名口令' ./build.sh
# 产出 app/dist/ClawBotStandalone-v2.1.1.apk
```

- 如需内置 rootfs（离线安装），先确保 `app/assets/rootfs-arm64-24.04-v4.tar.gz` 存在（可由 `rootfs/build-rootfs.sh --embed-apk` 生成，或从 Release 的 APK 中提取 `assets/rootfs-arm64-24.04-v4.tar.gz`）；大体积归档不提交到 Git 仓库。
- `app/keystore/` 与签名密钥不随仓库公开；首次本地构建若没有 keystore，会自动生成一份测试用密钥库并打印随机口令，请妥善保存；后续构建通过环境变量 `KS_PASS` 传入口令。
- 可选环境变量：`VERSION_NAME`、`VERSION_CODE`、`KEYSTORE`、`KEY_ALIAS`、`KS_PASS`、`SDK_DIR`、`ECJ_JAR`。
- 也支持 `./build.sh --debug`（debug 签名）与 `./build.sh --no-sign`（未签名包）。

### 重建 rootfs

在 x86_64 Linux 主机上运行（无需 root / qemu）：

```bash
cd rootfs
./build-rootfs.sh                # 产出 dist/rootfs-arm64-24.04-v4.tar.gz
./build-rootfs.sh --embed-apk    # 同时复制到 ../app/assets/rootfs-arm64-24.04-v4.tar.gz
```

脚本会拉取 Ubuntu Base 24.04.5 arm64、Node.js v24.22.3 linux-arm64，以及 Termux 的 proot / libtalloc / libandroid-shmem，组装成独立 rootfs 并生成 manifest 与 sha256。

## 运行与安全说明

- App 只通过 `su` 执行 `/data/adb/clawbot/` 下的固定脚本；不拼接用户输入，不提供自由编辑 shell 配置的入口。
- root 脚本不 `source` / `eval` 不可信内容；`config.data` 只读展示、按白名单解析。
- rootfs 解压由固定脚本 `install-rootfs.sh` 完成：先校验归档成员路径，再解压到暂存目录并原子替换；失败会自动回滚旧 rootfs。
- 控制接口只监听本机 `127.0.0.1:18022`，只接受 `X-Clawbot-Token` 请求头；token 由 App 首次随机生成。
- API Key、搜索 key、控制接口 token 不会出现在 `/status`、`/logs` 和错误提示中。

## 第三方开源项目与致谢

ClawBot 独立版使用了以下第三方开源项目与基础组件，感谢原作者和社区的分享！完整版本与许可证说明见 [`THIRD_PARTY.md`](THIRD_PARTY.md)。

| 项目 | 用途 / 使用版本 | GitHub 地址 |
|---|---|---|
| **PRoot（上游）** | proot 容器原理（ptrace 模拟 chroot） | https://github.com/proot-me/proot |
| **Termux 的 PRoot 分支** | 实际使用的 arm64 `proot` 5.1.107.105 + `loader` / `loader32` 二进制来源 | https://github.com/termux/proot |
| **Termux packages** | `proot` / `libtalloc` / `libandroid-shmem` 的打包配方与 deb 软件源 | https://github.com/termux/termux-packages |
| **libandroid-shmem** | Android 共享内存兼容库（BSD-3-Clause） | https://github.com/termux/libandroid-shmem |
| **talloc** | `libtalloc.so.2`，层级内存分配库（LGPL-3.0-or-later） | https://github.com/samba-team/samba/tree/master/lib/talloc （官网 https://talloc.samba.org/） |
| **Node.js** | JS 运行时，rootfs 内使用 v24.22.3（MIT） | https://github.com/nodejs/node |
| **weixin-agent-sdk** | 微信登录与消息桥接 SDK，使用 0.7.0（MIT） | https://github.com/wong2/weixin-agent-sdk |
| **node-qrcode** | 生成登录二维码，使用 1.5.4（MIT） | https://github.com/soldair/node-qrcode |

其他基础件（非 GitHub 仓库）：
- **Ubuntu Base 24.04.5 arm64**：rootfs 中的 Linux 用户态，来自 Ubuntu 官方发行页 https://cdimage.ubuntu.com/ubuntu-base/releases/24.04/release/
- **Android SDK / build-tools**（aapt2、d8、apksigner 等）与 **JDK**：用于编译 APK，来自 Android Open Source Project / Google（https://android.googlesource.com/ ）及 OpenJDK。
- **npm 传递依赖**：`qrcode` 与 `weixin-agent-sdk` 的传递依赖（共约 31 个 npm 包）完整清单见 [`proot/package-lock.json`](proot/package-lock.json)。

> 本仓库自有代码（Android App Java 源码、`bot.mjs`、root 脚本等）未附带额外开源许可证；使用或再分发时请同时遵守上述第三方组件各自的许可证，尤其是 PRoot 的 GPL-2.0、talloc 的 LGPL-3.0-or-later 与 libandroid-shmem 的 BSD-3-Clause。

## 已知限制

- 仅支持 **arm64-v8a** 与 **Android 8.0+**，需要 root。
- proot 提供的是伪 root 环境，部分依赖真实内核权限的程序不能运行（本桥接不需要）。
- 百度网页搜索解析依赖移动版结果页结构，可能受改版/安全验证影响；失败会自动回退 Bing。需要稳定接口可配置 Bing Web Search API 或自建 SearXNG。
- 热点源与 RSS 为尽力而为，单个源不可用时会自动跳过。
- 微信主动消息依赖 context token；过期时在微信里给 ClawBot 发一条消息即可刷新。

## 更新记录

### v2.1.1

- 精简文档与界面文案，移除早期版本的更新记录和无关引用。
- APK 继续内置 rootfs v4，离线即可完成「② 安装 rootfs」。
- 版本号 2.1.1 / versionCode 13，签名与包名保持不变，可直接覆盖安装。