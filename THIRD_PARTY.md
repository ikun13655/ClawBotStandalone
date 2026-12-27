# 第三方开源项目与致谢（Third-Party Notices）

ClawBot 独立版（ClawBotStandalone）建立在以下开源项目与社区成果之上。感谢所有原作者与贡献者！

本仓库不包含以下项目的源代码（通过 npm 安装的依赖除外），各项目遵循其自身许可证。本文件仅用于来源说明与致谢，不改变任何第三方项目的许可条款。

## 1. 运行时与系统组件

| 项目 | 本项目中的用途 / 版本 | 许可证 | 项目地址 |
|---|---|---|---|
| **PRoot（上游）** | proot 容器原理（ptrace 模拟 chroot） | GPL-2.0 | https://github.com/proot-me/proot |
| **Termux PRoot 分支** | 实际使用的 arm64 `proot` 5.1.107.105 与 `loader` / `loader32` 二进制来源 | 遵循上游 GPL-2.0，含 Termux 适配补丁 | https://github.com/termux/proot |
| **Termux packages** | `proot`、`libtalloc`、`libandroid-shmem` 的打包配方与 deb 软件源 | 各软件包各自许可证 | https://github.com/termux/termux-packages |
| **libandroid-shmem** | Android 共享内存兼容库 | BSD-3-Clause | https://github.com/termux/libandroid-shmem |
| **talloc** | `libtalloc.so.2`，层级内存分配库（Termux 包 `libtalloc 2.4.3`） | LGPL-3.0-or-later | https://github.com/samba-team/samba/tree/master/lib/talloc （官网 https://talloc.samba.org/ ） |
| **Node.js** | rootfs 内 JS 运行时，使用 v24.22.3 linux-arm64 | MIT | https://github.com/nodejs/node |
| **Ubuntu Base** | rootfs 内 Linux 用户态，使用 24.04.5 arm64 | Ubuntu 各组件各自许可证 | https://cdimage.ubuntu.com/ubuntu-base/releases/24.04/release/ （非 GitHub） |

## 2. npm 依赖

| 项目 | 版本 | 许可证 | 项目地址 |
|---|---|---|---|
| **weixin-agent-sdk** | 0.7.0 | MIT | https://github.com/wong2/weixin-agent-sdk |
| **node-qrcode** (`qrcode`) | 1.5.4 | MIT | https://github.com/soldair/node-qrcode |
| **其他传递依赖** | 与 `package-lock.json` 锁定版本一致（共约 31 个 npm 包） | 各包各自许可证 | 完整清单见 [`proot/package-lock.json`](proot/package-lock.json) |

## 3. 构建工具

| 工具 | 用途 | 来源 |
|---|---|---|
| **Android SDK / build-tools**（aapt2、d8、zipalign、apksigner） | 编译、打包与签名 APK | Android Open Source Project / Google：https://android.googlesource.com/ （非 GitHub） |
| **JDK / javac / keytool** | 编译 Java 源码与生成密钥库 | OpenJDK：https://openjdk.org/ （非 GitHub） |
| **Eclipse ECJ**（可选） | 没有 `javac` 时的备用 Java 编译器 | https://github.com/eclipse-jdt/eclipse.jdt.core |

## 4. 说明

- 本仓库自有代码（Android App Java 源码、`bot.mjs`、root 脚本、构建脚本及文档等）未附带额外开源许可证声明；如要使用或再分发，请同时遵守上述第三方组件各自的许可证。
- 其中 **PRoot 为 GPL-2.0**、**talloc 为 LGPL-3.0-or-later**、**libandroid-shmem 为 BSD-3-Clause**、**Node.js 为 MIT**、**weixin-agent-sdk 与 node-qrcode 为 MIT**；具体条款以各项目仓库中的 LICENSE 文件为准。
- 本仓库不包含任何第三方签名密钥库（keystore）、APK 构建产物或 rootfs 归档文件；v2.1.0 的 Release APK 已内置 rootfs v4 归档以便离线安装。