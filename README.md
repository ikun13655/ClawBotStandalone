# ClawBot 独立版 v2.1.0（ClawBotStandalone）

**完全独立的 Android App**：不依赖 DSH Go、不打开 DSH Go、不检测 /proc 里的 proot 进程。
App 自带 proot + 精简 rootfs（Ubuntu 24.04 arm64 + Node 24 + 微信桥接），对话引擎改为 **bot.mjs 直连模型 API**（Node 24 原生 `fetch`），支持多轮上下文、联网搜索（百度 + Bing + 热点榜单直连）、定时主动推送、控制接口 token 鉴权。

- 新包名：`com.clawbot.standalone`（**v2.1.0 / versionCode 12**，可与旧版 `com.clawbot.console` 共存；与 v2.0.0~v2.0.9 同 keystore 签名，可直接覆盖安装、保留数据）
- 适用：Android 8.0+（minSdk 26）、**arm64-v8a / aarch64** 设备，已 root（Magisk / KernelSU / APatch 任一，`su -c` 可用）
- **v2.1.0 已把 rootfs v4 直接内置进 APK（约 84.4 MB）**：首次使用点「② 安装 rootfs」直接从 APK 读取并校验，不再依赖 CDN 短链，断网也能装好。
- 历史版本与回滚说明见 §9；Git 源码仓库不包含 APK 安装包、85MB rootfs 归档和签名 keystore，发布包从 GitHub Releases 获取或按 §6.2 / §7 自行构建。

## ⭐ 第三方开源项目与致谢

ClawBot 独立版使用了以下第三方开源项目与基础组件，感谢原作者和社区的无私分享！完整版本、许可证说明见 [`THIRD_PARTY.md`](THIRD_PARTY.md)。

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

> 本仓库自有代码（Android App Java 源码、`bot.mjs`、root 脚本等）未附带额外开源许可证；使用/再分发时请同时遵守上述第三方组件各自的许可证，尤其是 PRoot 的 GPL-2.0、talloc 的 LGPL-3.0-or-later 与 libandroid-shmem 的 BSD-3-Clause。

### v2.1.0 变更摘要（内置 rootfs v4，离线也能完成第 ② 步）

- **APK 内置 rootfs v4**：`app/assets/rootfs-arm64-24.04-v4.tar.gz`（88,268,514 字节，sha256 `9776bd33cc6da253a19f8347252321c887804b55aa214f9f5911e3c495b4660c`）随 APK 打包（B 方案）；首次使用点「② 安装 rootfs」直接从 APK assets 读取并校验 sha256，不再依赖 CDN 短链。
- **版本**：App `2.1.0` / versionCode `12`；包名、签名 keystore 不变（证书 SHA-256 仍为 `b9650640…`），可直接覆盖升级 v2.0.9，数据保留。
- **rootfs 内容不变**：仍为 v4（`bot.mjs` 2.0.6、Termux proot 5.1.107.105 + loader/loader32、Ubuntu Base 24.04.5 arm64、Node v24.22.3）；v2.0.9 的启动锁、30 秒等待、`/proc` 补扫 proot 等 root 脚本全部保留。
- **App 界面**：状态页按钮改为「② 安装 rootfs」，并提示 APK 已内置、无需联网；弹窗/进度显示「正在读取 APK 内置 rootfs」；安装前仍必须先通过 sha256 校验，异常会拒绝解压；原 CDN 下载地址保留作备用。
- **代价**：APK 约 84.4 MB（88,455,234 字节，rootfs 在 APK 内以 stored 方式存放，不二次压缩）；安装后解压仍需 App 私有目录预留 ≥1.2GB 空间。
- **构建**：先把 `rootfs/dist/rootfs-arm64-24.04-v4.tar.gz` 复制到 `app/assets/rootfs-arm64-24.04-v4.tar.gz`（或 `./rootfs/build-rootfs.sh --embed-apk`），再用 `KS_PASS=... ./build.sh` 打包；该归档不提交 Git，由 Release 的 APK 携带。

### v2.0.9 变更摘要（真机 02:19–02:20 诊断：旧残留清掉了，但启动被「慢启动 + 并发互杀」卡住）

**真机日志还原**：
- v2.0.8 的 `stop.sh` 已经生效，旧 rootfs 残留被清掉（`TERM -> 11718 guardian`、`TERM/KILL -> 15963 proot`）。
- 真机上 **proot 从启动到 guardian 就绪约需 11 秒**：`guardian.log` 里 `18:20:02 前台 exec guardian.sh` → `18:20:13 guardian started (pid=15970)`；加上 bot/node 启动，15 秒等待非常紧。
- **toybox `ps` 截断长命令行** → 诊断里 `proot=0` 是常态；旧 `start.sh` 等待循环里「`proot=0` 且 `proot_pid_alive` 失败就提前 break」导致 proot 还没启动完就误报失败（02:20:20 启动 → 02:20:27 就报「等待 15 秒仍未就绪」）。
- 日志里出现 **3 次 `launching proot`（02:19:49 / 02:20:02 / 02:20:20）**，多个 `start.sh` 并发/连续重试；v2.0.8 的残留识别把另一个正在启动、还没写好 pid 文件的 guardian 当旧残留，执行 `KILL -9 -> 23511 (guardian)`，proot 跟着 `terminated with signal 9`——越点越起不来。

**修复（App 2.0.9 / versionCode 11 + root 脚本；`bot.mjs` 仍 2.0.6，rootfs 仍 v4 不用重下）**：
- **`start.sh` 启动锁**：用 `mkdir /data/adb/clawbot/.start.lock`（写 pid+时间戳，120 秒陈旧锁自动清）串行启动；第二个 `start.sh` 会等前一个结束，成功就直接 `already running`，**不再重复拉起，也不会把正在启动的实例当残留杀掉**。
- **等待 30 秒 + 去掉提前 break**：不再依据「ps 扫不到 proot / proot.pid 不在了」提前判失败；真机 11–15 秒的启动有充足余量，只有 guardian/bot 出现且 18022 监听才算成功。
- **`/proc` 补扫 proot**：`start.sh` 启动前/结束后与 `diag.sh` 在 ps 没扫到 proot 时，用 `/proc/[0-9]*/cmdline` 精确补扫，诊断里能看到真实 `proot=1`。
- **App 超时与文案**：`RootHelper.start()` 100 秒、`restart()` 90 秒；重启后 `/status` 等待 12 秒；进度提示更新为 15–45 秒。
- **升级方式**：装 `ClawBotStandalone-v2.0.9.apk` → 状态页点「① 一键安装 root 脚本」→ 点一次「启动」或「重启」，**耐心等 15–45 秒不要连续点**；rootfs v4 不用重下。

### v2.0.8 变更摘要（真机诊断确认：旧 rootfs 残留 guardian/bot 占着 18022）

**真机诊断**：`proot=0 guardian=1 bot=1 port=1`；`15828 sh /opt/clawbot/app/guardian.sh` 与 `19648 node /opt/clawbot/app/bot.mjs` 还在跑，但三个 pid 文件全空、当前 rootfs 里没有 `bot.log` / `guardian.log`。时间线显示：01:32 启动的旧进程在 01:54、01:58 两次覆盖安装 rootfs 时没有被停掉；旧 rootfs 已被替换，旧进程失去 pid 文件，而 `start.sh` 只看 guardian/bot/18022 还在就返回 `already running`，一直跑着旧 rootfs 的代码。

**修复（App 2.0.8 / versionCode 10 + root 脚本；`bot.mjs` 仍 2.0.6，rootfs 仍 v4 不用重下）**：
- **`stop.sh`**：`/proc` 与 `ps` 快照**并集**扫描并加 `ps -ww` 防截断；扫描命中的 pid 已按 cmdline 精确分类，直接发 TERM/KILL，不再二次依赖 `/proc/<pid>/cmdline` 可读（兼容 SELinux 限制）；pid 文件里的 pid 先校验 cmdline 再入列，防陈旧 pid 误杀。
- **`start.sh`**：新增「旧 rootfs 残留」识别——guardian/bot 在跑，但当前 rootfs 的 `guardian.pid` / `bot.pid` 为空或与扫描到的 pid 对不上时，不再误报 `already running`，而是先自动调用 `stop.sh` 清理再启动当前 rootfs 的新进程。
- **`diag.sh`**：pid 文件缺失/不一致时直接提示「⚠ 疑似旧 rootfs 残留进程」；guardian/bot 在跑但当前 rootfs 没有 `bot.log` 时也给出提示。
- **升级方式**：装 `ClawBotStandalone-v2.0.8.apk` → 状态页点「① 一键安装 root 脚本」→ 点「重启」（或直接点「启动」）；当前是旧 rootfs 残留进程的话会被自动清掉并用 rootfs v4 的 bot 2.0.6 重启，**无需重下 rootfs**。

### v2.0.7 变更摘要（真机反馈：v2.0.6 点「停止」关不掉桥接，点「重启」也没反应）

**根因**：v2.0.6 的 `stop.sh` 只信 rootfs 里的 `guardian.pid` / `bot.pid`，并且只在 cmdline 匹配时才杀；覆盖升级 rootfs（或旧进程残留）后 pid 文件丢失/失效，它会跳过旧 guardian/bot，只尝试收 proot 外壳，而且**无论是否真的停掉最后都打印 `OK: stopped`**。旧 bot 还占着 18022，`start.sh` 一看端口/进程还在就返回 `already running`；所以用户看到「停止成功」但桥接还在，点「重启」也像没反应。另外自动守护 `KeepAliveService` 和手动停止/重启没有串行锁，存在刚停掉又被 `start.sh` 拉起的竞态。

**修复（App 2.0.7 / versionCode 9 + 新版 root 脚本；`bot.mjs` 仍 2.0.6，rootfs 仍 v4 不用重下）**：
- **重写 `root/stop.sh`（核心修复）**：不再只读 pid 文件——直接扫描 `/proc/[0-9]*/cmdline`（ps 兜底），精确匹配 `guardian.sh`、`bot.mjs`、`proot ... -r <本 rootfs>`（兼容 proot 内 `/opt/clawbot/app/...` 与宿主 `$APP_DIR/...` 路径，不宽匹配误杀别的进程）；顺序为 **guardian → 残留 bot → proot**，每步 TERM 等待 1s 后 KILL -9；最后复核进程与 18022 端口（`/proc/net/tcp` 状态 0A），**没清干净或端口仍占用就返回 `ERR:` + 退出码 1**，不再假报 `OK: stopped`。
- **`restart.sh`**：`stop.sh` 非 0 直接中止并报错，不再假装重启成功；`stop` 成功才 `start.sh`，并透传退出码。
- **`install-rootfs.sh`**：替换 rootfs 前自己再调用一次 `stop.sh`，停不干净就取消替换（退出码 9）；App 的 `doRootfsInstall` 在安装期间置 `userStopped=true`，防止解压过程中被自动守护拉起。
- **自动守护竞态修复**：`RootHelper` 用全局 `OP_LOCK` 把所有 su 操作串行；新增 `RootHelper.startAuto(Context)` 在锁内再次检查 `userStopped / autoStart`，刚点停止后自动守护不会再拉起。
- **App 状态页交互**：
  - `opBusy` 防连点（上一个操作没结束会 toast 提示）；
  - 「停止」确认后弹进度「正在停止桥接（约 4–8 秒）」→ 停完再探一次 `/status`：确实离线才弹 **「已停止 ✅」**；没停干净弹 **「停止未完成 ❌」** 并附 stop.sh 输出 + `diagQuick` 进程/端口；
  - 「重启」弹进度并实际等 18022 恢复：成功弹 **「重启成功 ✅ · 当前 bot.mjs 版本 · PID · 在线状态」**；失败弹 **「重启未完成 ❌」** 并附 restart.sh 输出和完整启动诊断；
  - 「启动」成功也弹确认框（含当前 bot 版本/PID）；关闭「自动启动」开关的 toast 改为「已关闭自动启动（要停桥接请点上方「停止」）」，避免把开关当成桥接开关；
  - 停止按钮超时 15s→25s，重启 45s→60s；所有操作结束后自动刷新状态与环境。
- **安全约定不变**：root 脚本仍不 source/eval，`config.data` 纯数据白名单，proot 位置参数不变，控制接口只认 `X-Clawbot-Token`，APK keystore 不变。

### v2.0.6 变更摘要（历史：AI 搜出来的全是门户首页/百科词条，挑不出具体趣闻）

**根因**：App 本身能联网，问题在内置搜索源与查询策略——v2.0.5 的 Bing 网页抓取对泛化中文查询（如「科技 最新 趣闻 新鲜事」）只返回新浪科技、央视网科技、中国科技网、百度百科、科技部首页等首页/词条；Bing 国内页的 `qft` 新鲜度/新闻页参数也不稳定，所以模型只能看到「栏目介绍」。

**修复（`bot.mjs` v2.0.6，打进 rootfs v4）**：
- **新增「热点源直连」**：直接解析 **百度热搜**（top.baidu.com JSON）、**头条热榜**（toutiao.com JSON）、**B站热搜**（s.search.bilibili.com JSON），以及 **IT之家**、**爱范儿**、**少数派** RSS；新闻/趣闻/热搜/「随便搜/什么都搜一下」类提问优先直接读这些热点源（内存缓存 5 分钟），不再只拿门户首页。
- **新增百度网页搜索结果解析**：从百度移动版结果页的 `data-log` 里取真实文章 URL（`mu`）+ 标题 + 摘要，作为内置网页搜索首选（中文结果更准）；失败或被安全验证时自动回退 Bing；并自动过滤**根路径/频道目录/百科词条/官网首页**（问「什么是…」这类定义题时保留百科）。
- **普通聊天新增 `[HOT: 主题]` 指令**（兼容 `[SEARCH: 关键词]` / `[搜索: …]`）：模型可以主动查热点；自动识别「热点/热搜/趣闻/新鲜事/再来点」等请求；追问「再搜一下 / 什么都搜一下」会结合上一轮用户消息主题（如「热点 科技」），避免用「再搜一下」本身当搜索词。
- **搜索参考带来源**：热点条目每条带 `[来源]` 标签（IT之家 / 爱范儿 / 少数派 / B站热搜 / 百度热搜 / 头条热榜），仍最多 10 条；定时趣事/闲聊也优先从热点源挑，热点源为空才回退网页搜索。
- **默认人设 / CHAT_SEARCH_HINT / 微信 AI 页文案同步**：明确告诉模型有双引擎网页搜索 + 热点榜单，并提醒只按参考里的标题/摘要聊、优先挑有趣轻松非政治内容。
- **rootfs 升为 `rootfs-24.04-arm64-v4`**（`rootfs-arm64-24.04-v4.tar.gz`）：内置 `bot.mjs` v2.0.6（manifest `bot=2.0.6`），proot/loader/启动脚本原样保留；**必须重新下载安装 rootfs v4**（旧 v3 会被 App 标为旧版并拦下）。
- **App 2.0.6 / versionCode 8**：`RootfsInfo` 切到 v4 新地址/sha256/大小；状态页更新提示同步（必须 ① + ② 两步都做）。

### v2.0.5 变更摘要（历史：普通聊天里让 AI 搜，AI 说「连不了网 / 没有联网搜索工具」）

**原因**：v2.0.0 起 `bot.mjs` 只在**定时推送 / `/trigger`** 里调用 `webSearch()`，普通聊天 `chatWithModel()` 直接把用户消息交给模型，既没执行搜索也没有告诉模型它能搜索；默认人设里还写着「你只能靠自己的知识和我给的『搜索参考』了解外面的世界」，所以模型如实回答「没有联网搜索工具」。

**修复（`bot.mjs` v2.0.5，打进 rootfs v3）**：
- **普通聊天两条搜索通道**：
  1. **自动识别搜索/查最新信息**：消息里出现「搜一下 / 搜一搜 / 搜索 / 查一下 / 查查 / 帮我查 / 联网 / 核实 / 求证」，或带「最新 / 实时 / 最近 / 近期 / 今天 / 今日 / 本周 / 热点 / 热搜 / 新闻 / 快讯 / 天气 / 股价 / 价格 / 多少钱 …」且是提问句时，bot 先调用 `webSearch()`（内置 Bing 网页抓取；配了 Bing API / SearXNG 则优先用，失败自动回退内置抓取），把结果拼成「【搜索参考】来源/搜索词/标题/摘要/链接」附在发给模型的 user 消息末尾（最多 10 条）。
  2. **模型主动调用搜索工具**：system 提示词（含用户自定义人设后动态追加的 `CHAT_SEARCH_HINT`）告诉模型它拥有内置联网搜索；模型需要搜索时单独输出 `[SEARCH: 关键词]`（兼容 `[搜索: 关键词]`），bot 解析后真正执行搜索，再把「搜索参考」回传给模型让它整理最终回答，并把 `[SEARCH: …]` 指令从回复里剥掉，不会原样发给用户。
- **每次生成最多搜 2 次**（自动搜索 1 次 + 模型请求最多补 1 次；没触发自动搜索则模型最多请求 2 次），单次最多取 6 条、合并去重最多 10 条；自定义搜索失败自动回退内置 Bing；搜索失败时明确告诉模型「没拿到可用结果，查不到就如实说」，不编造。
- **默认人设更新**：`DEFAULT_SYSTEM_PROMPT`（`proot/bot.mjs` + `proot/config.default.json` + `app/assets/config.default.json`）改成明确说明有内置联网搜索能力；老用户已有 `systemPrompt` 不受影响（动态追加的 `CHAT_SEARCH_HINT` 每次都会带）。
- **上下文干净**：`sessions.json` 只存原始用户消息与最终回答，不把临时「搜索参考」写进多轮历史；`bot.log` 新增 `[search] 普通聊天搜索完成：「关键词」查到 N 条 / 没查到（原因）` 方便排查。
- **rootfs 升为 `rootfs-24.04-arm64-v3`**（`rootfs-arm64-24.04-v3.tar.gz`）：内置新版 `bot.mjs`（VERSION 2.0.5，manifest `bot=2.0.5`），proot/loader/启动脚本原样保留；**必须重新下载安装 rootfs v3**（旧 v2 会被 App 标为旧版并拦下）。
- **App 2.0.5 / versionCode 7**：`RootfsInfo` 切到 v3 新地址/sha256/大小；微信 AI 页「联网搜索」说明文案同步为普通聊天 + 定时生成均支持；状态页更新提示同步（必须 ① + ② 两步都做）。

### v2.0.4 变更摘要（真机反馈：loader 已生效，但 guest 内 `sh: cannot open …/rootfs/opt/clawbot/app/proot-start-inner.sh: No such file`）

真机 v2.0.3 日志：`install-rootfs: OK: rootfs 已安装到 …/files/rootfs` → `start: launching proot (… scan=ps)` → `sh: 0: cannot open /data/user/0/com.clawbot.standalone/files/rootfs/opt/clawbot/app/proot-start-inner.sh: No such file`（不再有 proot ENOENT / Termux tmp warning，说明 `proot-loader` 已生效）。**根因**：`start.sh` 调起 proot 时把**宿主路径** `$APP_DIR/proot-start-inner.sh`（`/data/user/0/.../files/rootfs/opt/clawbot/app/...`）当成参数传给了 guest `/bin/sh`；guest 里 proot 的根是 `$ROOTFS`，正确路径应是 `/opt/clawbot/app/proot-start-inner.sh`，宿主路径在 guest 里不存在，所以 `/bin/sh` 打不开脚本。**v2.0.3 之前 proot 卡在 loader 阶段，没走到这一步，这个路径 bug 才被遮住**。

- **`start.sh` 修复**：启动命令改为 `/bin/sh /opt/clawbot/app/proot-start-inner.sh`（guest 绝对路径），不再把 `$APP_DIR` 宿主机路径传进 guest；`-r "$ROOTFS"` 等 proot 自身参数仍用宿主路径（本来就是给 proot 宿主进程解析的）。
- **rootfs 不变**：`proot-start-inner.sh` / `guardian.sh` / `bot.mjs` 都没有问题，rootfs 仍是 **`rootfs-24.04-arm64-v2`**（sha256 `ed192cb7…`），**不需要重新下载**；已装 v2.0.3 + rootfs v2 的用户覆盖装 v2.0.4 后点一次「① 一键安装 root 脚本」即可（若还没装过 v2 rootfs，仍需 ①+②）。
- App 版本升 `2.0.4` / `versionCode 6`；状态页底部提示文案同步为 v2.0.4 说明。

### v2.0.3 变更摘要（真机反馈：`proot error: execve("/usr/bin/env"): No such file or directory` 根因修复）

真机 v2.0.2 启动日志：`start: launching proot (rootfs=…/files/rootfs, scan=ps)` → `proot warning: can't canonicalize /data/data/com.termux/files/usr/tmp/: No such file or directory` → `proot warning: Unable to create temp directory for f2fs bug probe: No such file or directory` → `proot error: execve("/usr/bin/env"): No such file or directory` → `proot info: possible causes: … the loader was not found or doesn't work.`。rootfs 本身完整（`usr/bin/env`、`usr/bin/sh`、`ld-linux-aarch64.so.1` 都在），**根因**是：

- Termux 版 proot 二进制把配套的 **loader** 路径硬编码成 `/data/data/com.termux/files/usr/libexec/proot/loader`（及 `loader32`），临时目录默认也是 Termux 的 `/data/data/com.termux/files/usr/tmp/`；独立版 App 里根本没有 Termux 的目录 → proot 找不到 loader，执行任何 guest 程序（包括 `/usr/bin/env`）都报 `No such file or directory`；f2fs 探针也因为找不到可写 tmp 报两条 warning。
- 之前 `build-rootfs.sh` 只从 Termux proot deb 里拷了 `bin/proot`，漏掉了同包的 `libexec/proot/loader` 与 `loader32`。

**修复内容（v2.0.3）**：

- **rootfs 升为 `rootfs-24.04-arm64-v2`（归档名 `rootfs-arm64-24.04-v2.tar.gz`）**：`build-rootfs.sh` 从 proot deb 一并提取 `libexec/proot/loader`（ELF64 aarch64 静态，18,136 字节，sha256 `1da54355…`）与 `libexec/proot/loader32`（ELF32 ARM 静态，6,244 字节，sha256 `c429996f…`），以 `proot-loader` / `proot-loader32` 放在归档顶层（755）；并自检 proot 二进制确实含 `PROOT_LOADER` 与 `PROOT_TMP_DIR` 环境变量支持（`strings` 验证）。
- **`install-rootfs.sh`**：校验归档必须含 `proot-loader` / `proot-loader32`（旧 v1 归档直接拒绝，报「归档不完整：缺少 proot-loader…」）；安装时把两个 loader 与 `proot` 一起原子替换到 `files/`（755，属主 App uid）。
- **`start.sh`**：启动前校验 `files/proot-loader`（存在且可执行）和 `files/proot-loader32`，缺失时明确提示「这是旧版 rootfs；请点②下载并安装 rootfs」；export `PROOT_LOADER=$APP_FILES/proot-loader`、`PROOT_LOADER_32=$APP_FILES/proot-loader32`、`PROOT_TMP_DIR=$APP_FILES/.proot-tmp`（启动前 `mkdir -p` 并 chmod 700 + chown 给 App uid）——把 loader 和临时目录都指到 App 私有目录，不再依赖 `/data/data/com.termux/...`。
- **`diag.sh`**：完整诊断新增一行 `loader : proot-loader=存在/缺失 proot-loader32=存在/缺失 PROOT_TMP_DIR=…`，以后排错一眼看见 loader 状态。
- **App `RootfsManager`**：`prootReady` 现在要求 `files/proot + files/proot-loader + files/proot-loader32 + libtalloc.so.2 + libandroid-shmem.so` 齐全；`inspect()` 校验 manifest 的 `version` 必须等于 `RootfsInfo.VERSION`（`rootfs-24.04-arm64-v2`），**旧 v1 rootfs 会被标成「已安装旧版 rootfs」并视为未就绪**，提醒  ② 覆盖安装（不会再让旧 rootfs 糊弄过去）。
- **App `RootfsInfo`**：版本/归档名/默认 URL/sha256/大小全部切到 v2（见 §1 / §6.1）；状态页 proot 就绪文案与 v2.0.3 更新提示同步（提示必须 ① + ② 两步都做）。
- **升级必须重装 rootfs**：v2.0.3 的 `start.sh` 强制要求 loader，**从任何旧版本升上来都要：覆盖安装 v2.0.3 APK → 点「① 一键安装 root 脚本」→ 点「② 下载并安装 rootfs」（覆盖成 v2，约 84.2MB）→「③ 启动」**。若本地 `files/rootfs.tar.gz` 还是旧 v1，sha256 对不上会自动重新下载 v2。
- 安全约定不变：`config.data` 只读白名单解析、不 source/eval；su 只跑固定脚本；控制接口只认 `X-Clawbot-Token` 头；apiKey/搜索 key/ctl token 不进 `/status`、`/logs`、错误文案；`root/` 与 `app/assets/root/` 逐字节一致。

### v2.0.2 变更摘要（真机反馈：start.sh 超时 45s、diag.sh 超时 15s、bot.pid 报错噪音）

真机报错：`/data/adb/clawbot/start.sh[127]: can't open .../bot.pid: No such file or directory` → `start: launching proot (...)` → `[超时 45s]` → `【启动诊断】[超时 15s]`。
**根因**：v2.0.1 的 `start.sh`/`diag.sh`/`stop.sh` 每次检查都遍历 `/proc/[0-9]*/cmdline` 并对每个进程 fork 一个 `tr`；安卓几百个进程 × 等待循环 28 次 × 每次 3~4 轮全量扫描 → 脚本本身要跑几十秒，撞上 App 超时被掐掉。

- **一次进程快照取代逐 pid 扫描**：优先 `ps -A -o PID,ARGS`（Android toybox 一条命令出全量快照）→ 纯 shell `while read` + `case` 固定字符串匹配（零额外 fork）同时得出 proot 外壳 / guardian / bot.mjs 的 pid；`ps -o` 不可用时退回 `pgrep -f`（转义 `.` 为 `[.]` 等价固定串，候选 pid 再用 `/proc/<pid>/cmdline` 复核一次）；两者都没有才退回单次 `/proc` 快照。
- **匹配收紧**：bot 只认「第一个参数 basename 是 node 且参数含 `/opt/clawbot/app/bot.mjs` 或 `$APP_DIR/bot.mjs`」的进程，guardian 只认 `sh|/bin/sh|/usr/bin/sh` + 宿主/guest guardian 路径（带参数或不带参数都认），避免把 shell 文本里出现同样字样的进程误算进来。
- **`start.sh` 等待循环缩短**：15 次 × 1s（最多约 15 秒）；每次迭代只取 1 次进程快照，只有 guardian/bot 出现后才读一次 `/proc/net/tcp(tcp6)` 看 18022；启动时把 proot pid 记到 `/data/adb/clawbot/proot.pid`，用 shell 内建 `kill -0` 做低成本存活快检（proot 确实没了会在约 3 秒内提前结束并报 ERR）；启动成功/失败输出格式与 v2.0.1 一致（`OK: started (proot_pid=… guardian=… bot_pid=… port=18022 listening)` / `ERR: 启动后等待约 15 秒仍未就绪（…）`+日志尾 10 行 exit 5）。
- **`diag.sh` 同样单次快照**：完整诊断只读 1 次进程快照 + 1 次 `/proc/net/tcp(tcp6)`，相关进程行直接取自同一份快照（按已匹配 pid 过滤，不再出现无关的 shell 文本行）；`quick` 只输出一行 `proot=N guardian=N bot=N port=0/1`；只读、不杀进程、不改文件。
- **`stop.sh` 同步优化**：pid 文件先判存在，兜底找 proot 外壳也改为单次快照（ps -o / pgrep / 单次 /proc），清理 `proot.pid`。
- **修掉 `bot.pid` 报错噪音**：所有读 pid 文件的地方（`start.sh`/`diag.sh`/`stop.sh`，含日志里的 `say ... bot.pid=$(...)`）都先 `[ -f ... ]` 判断再 `tr`，`bot.pid`/`guardian.pid` 不存在时不再打印 `can't open ...: No such file or directory`。
- **App 超时放宽（保险）**：`RootHelper.start()` 45s → **75s**、`restart()` 32s → **45s**、`diag()` 15s → **45s**、`diagQuick()` 10s → **25s**；点启动后 App 轮询逻辑不变（启动后再轮询约 10 秒）。
- **rootfs 无需重下**：本轮只改 `/data/adb/clawbot/` 里的 root 脚本（`start.sh`/`stop.sh`/`diag.sh`，已打进 APK assets）；rootfs 内的 `bot.mjs`/`guardian.sh`/`proot-start-inner.sh` 未动，沿用 v2.0.1 那份（sha256 `9c12921f…` / URL `RyVmimtwH3` 不变）。**从 v2.0.1 升级：装 v2.0.2 APK → 点「① 一键安装 root 脚本」即可（不用再下 rootfs）；从 v2.0.0 或更早升级则仍需 ② 覆盖安装新 rootfs。**
- 安全约定不变：不 source/eval、su 只跑固定脚本、控制接口只认 `X-Clawbot-Token` 请求头、密钥不进日志/status。

### v2.0.1 变更摘要（按《更新需求-启动状态与自动获取模型》）

**① 修复「点启动后状态一直未运行」+ 启动诊断**
- **原因 A**：proot 的初始进程 `proot-start-inner.sh` 以前把 guardian 丢到后台后自己 `exit 0`，proot 主进程随之退出 → guardian 失去 proot 的路径翻译/pty 被杀，bot 起不来。**修复**：`proot-start-inner.sh` 改为前台 `exec sh "$DIR/guardian.sh"`（guardian 是死循环，proot 主进程一直活着）。宿主 `start.sh` 本来就 `setsid` 把 proot 放后台，不需要内层再后台化。
- **原因 B**：旧 `start.sh` 的 `guest_running` 把「带 `proot-start-inner.sh` 参数的 proot 父进程」当成 guardian 在跑，永远误报 `already running`。**修复**：只匹配真正的 guardian（宿主 `$APP_DIR/guardian.sh` 或 proot 内 guest argv `/opt/clawbot/app/guardian.sh`），再加两个「确实活着」判据：`bot.pid` 对应进程 cmdline 含 `bot.mjs`，或 `/proc/net/tcp(tcp6)` 里 18022（0x4666）处于 LISTEN。三个都不满足才启动；若只剩残留 proot 外壳会先调 `stop.sh` 清理。
- `start.sh` 不再「起完就报 OK」：启动后最多等约 15 秒轮询 proot / guardian / bot.pid / 18022 端口（v2.0.1 初版是 28×0.5s≈14s，v2.0.2 改为 15×1s 单次快照），成功输出 `OK: started (proot_pid=… guardian=… bot_pid=… port=18022 listening)`；失败输出 `ERR: 启动后等待约 15 秒仍未就绪（…）` + 中文可能原因 + `start.log` / `guardian.log` / `bot.log` 各尾 10 行，退出码 5（`KeepAliveService` 同步识别）。
- 新增 `root/diag.sh`（只读诊断，不改文件不杀进程）：`sh diag.sh` 输出 config.data、进程数（proot/guardian/bot.mjs）、18022 端口、pid 文件、`ps -A` 过滤结果、`start.log` 尾 40 行、`bot.log` 尾 40 行、`guardian.log` 尾 20 行；`sh diag.sh quick` 输出一行 `proot=N guardian=N bot=N port=0/1`（状态卡片用）。
- App 状态页：点「启动」后弹进度并轮询 `/status`（start.sh 等最多 ~15s + App 再轮询约 10s，**约 25 秒内不立刻判失败**）；状态细分「**● 未启动** / **● 启动失败 · 脚本报错**（显示 ERR 行）/ **● 脚本已执行，但 18022 接口没通**（显示 OK 行 + 进程摘要 + 原因）/ **● 进程在，但 18022 接口不通** / **● 接口 401 · token 不一致**（提示去任一配置页点一次保存同步 token）/ **● 接口通 · 微信未登录** / **● 运行中**」；失败自动弹 start.sh 输出 + diag.sh 完整诊断（可滚动复制）。
- 运行环境卡片原来的「只读查看 config.data / start.log」按钮改为 **「查看启动诊断」**：显示最近一次 start.sh 输出 + 进程摘要 + diag.sh 全文（含 config.data 只读、start.log 40 行、bot.log 40 行、guardian.log 20 行、proot/guardian/bot 进程与 18022 端口）。

**② API 编辑页「获取模型列表」自动拉取 `/models`**
- `ProviderEditActivity` 模型列表区新增 **「获取模型列表」** 按钮（与「＋ 添加模型」并排）：用当前表单**未保存**的协议 / Base URL / API Key（Base 已含 `/v1` 不重复拼，尾部 `/` 自动去掉）发 `GET`：
  - `openai-completions`（含 `openai-responses`）：`{base}/models`，头 `Authorization: Bearer <key>` + `Accept: application/json`；
  - `anthropic-messages`：`{base}/models`，头 `x-api-key: <key>` + `anthropic-version: 2023-06-01`；
  - `google-generative-ai`：`{base}/models?key=<key>`，只保留 `supportedGenerationMethods` 含 `generateContent` 的模型，`models/` 前缀去掉，取 `displayName`、`inputTokenLimit`→contextWindow、`outputTokenLimit`→maxTokens。
- 超时 15 秒（连接 8s / 读取 15s）；错误全中文：401「API Key 无效或没有权限（HTTP 401）」、403、404「接口地址不对（HTTP 404）：该接口不支持自动获取模型列表，请手动添加」、429、5xx、非 JSON/空响应「该接口不支持自动获取模型列表，请手动添加」、超时/域名解析/连接失败；API Key 不进日志/错误文案（`scrub()` 把返回体里出现的 key 替换成 `***`，401/403/404/429 直接给固定文案不回显返回体）。
- 结果弹窗：搜索框（按 id/名称实时过滤）+「全选 / 反选 / 清空」+ 每行勾选框与「仅此」（单选）。**已存在的模型标「已存在」禁勾、保留原字段不覆盖**；新模型加 `id / name / contextWindow(0) / maxTokens(0) / input ["text"]`（拉取到的上下文/最大输出/name 有值就填，否则 0 / 用 id 兜底）。确认后合并（无默认模型自动选第一个勾选的；默认模型失效自动改第一个模型）。
- 保存时 `defaultModel` 为空或不在模型列表里不再报错卡住，自动改成第一个模型（`fixDefaultModel`）。
- API 列表页每个 provider 卡片下新增 **「刷新模型（自动拉取 /models）」** 入口：全量合并（已有保留、只增不改）、自动修正默认模型、保存并同步生效，toast 报告新增数量。
- 新增 `ModelFetcher.java`（请求/解析/合并/脱敏纯逻辑）。

---

## 1. 交付物清单（项目根目录）

| 文件 | 说明 |
|---|---|
| `ClawBotStandalone-v2.1.0.apk` | **最新版（内置 rootfs v4，离线安装）**：88,455,234 字节（约 84.4 MB），已签名（v2+v3），sha256 `1d8f9fa259f43228f3eeca740e15ce7bbe2060b69ba8004d3902a1f97cb9203b`；内含 `assets/rootfs-arm64-24.04-v4.tar.gz`（sha256 `9776bd33…`），首次使用 ② 直接读取内置归档，无需联网；GitHub Release 资产 |
| `ClawBotStandalone-v2.0.9.apk` | 上一版（**修慢启动误报 + 并发/连续点击互相杀进程**：启动锁 + 30 秒等待 + /proc 补扫 proot）；已签名（APK Signature Scheme v2+v3）独立版 APK，186,353 字节（约 182 KB；不含 rootfs，A 方案）；sha256 `199c15c02e4a71b5ecfe705ba0622d89145fe898b32a01246a8392c9deb5dc0f` |
| `ClawBotStandalone-v2.0.8.apk` | 上一版（并集扫描 stop.sh + 残留自动清理 start.sh + 诊断残留提示；保留用于回滚对比）；sha256 `ecca865fca023a995469c80a113fbf88ab46d40b6aeabb143bdaacc66d4e487c` |
| `ClawBotStandalone-v2.0.7.apk` | 上一版（保留用于回滚对比；停止脚本扫描式重写 + 状态页停止/重启验证，rootfs 仍共用 v4）；sha256 `6dc2731b14e6e97179e24298adfafb2ee06a37198ccdef7ef96feff695cca48d` |
| `ClawBotStandalone-v2.0.6.apk` | 更早版本（保留用于回滚对比；修了搜索只出门户/百科的问题，rootfs 仍共用 v4） |
| `ClawBotStandalone-v2.0.5.apk` | 更早版本（保留用于回滚对比；修了搜索只出门户/百科的问题） |
| `ClawBotStandalone-v2.0.4.apk` | 更早版本（保留用于回滚对比） |
| `ClawBotStandalone-v2.0.3.apk` | 更早版本（保留用于回滚对比） |
| `ClawBotStandalone-v2.0.2.apk` | 更早版本（保留用于回滚对比） |
| `ClawBotStandalone-v2.0.1.apk` | 更早版本（保留用于回滚对比） |
| `wechat-clawbot-standalone-src.zip` | 完整源码（App Java 源码 + 资源 + assets + proot/bot.mjs + root 脚本 + rootfs 构建脚本 + 构建产物校验文件；不含 85MB rootfs 归档、不含 app/build） |
| `wechat-clawbot-standalone/` | 同上的展开目录：`app/`、`proot/`、`root/`、`rootfs/` |
| `wechat-clawbot-standalone/proot/bot.mjs` | 新版桥接（**v2.0.6：百度 + Bing 双引擎网页搜索 + 热点源直连 / `[SEARCH]` `[HOT]` 指令**；直连模型 API、只认 `X-Clawbot-Token` 头；已同步打进 rootfs v4 归档） |
| `wechat-clawbot-standalone/root/*.sh` + `config.data` | root 侧固定脚本（安全解析版 + 快照优化版 + v2.0.3 loader 校验/PROOT_LOADER + v2.0.4 guest 路径修复 + **v2.0.9 启动锁 + 30 秒等待 + /proc 补扫 start.sh / 并集扫描 stop.sh / 残留自动清理 / 诊断提示 diag.sh（兼容 v2.0.7 失败中止 restart.sh 与安装前停桥接 install-rootfs.sh）**，App assets 里同版） |
| `wechat-clawbot-standalone/rootfs/build-rootfs.sh` | rootfs 构建脚本（可重建/改源） |
| `ClawBotStandalone-v2.0.0.apk` | 更早版本（保留用于回滚对比；v2.0.1 修了启动状态 + 新增获取模型列表） |
| rootfs 归档（沿用 v2.0.6 的 v4，**v2.0.9 无需重下**） | `rootfs-arm64-24.04-v4.tar.gz`，**88,268,514 字节（约 84.2 MB）**，sha256 `9776bd33cc6da253a19f8347252321c887804b55aa214f9f5911e3c495b4660c`（内含 v2.0.6 `bot.mjs`（sha256 `a57d8735cbd360816dd8205f8836ec9137b7a1e92455311630141f2d97ed9cd5`）、proot-loader/loader32、前台 exec guardian 的 `proot-start-inner.sh` 与 `guardian.sh`）；**旧 v3（88,265,747 字节 / sha `5b98a4c4…`，bot.mjs 2.0.5 只有 Bing）已被 App 标为旧版并拦下** |
| rootfs 默认下载地址 | `https://aka.doubaocdn.com/s/Pfnve0cVnp`（sha256 文件：`https://aka.doubaocdn.com/s/VYIDpix0ZJ`）；v1/v2/v3 旧地址已弃用（缺 loader 或旧 bot.mjs，**必须换新**） |

> rootfs 归档本体不放进源码 zip / 项目根（太大），默认地址与 sha256 已硬编码进 APK（`RootfsInfo.java`），可在 App 里覆盖。
> 构建产物本地副本：`wechat-clawbot-standalone/rootfs/dist/rootfs-arm64-24.04-v4.tar.gz` 与 `.sha256`（未打进 zip）。

### 1.1 签名与 keystore

- 签名：`apksigner`（v2 + v3 校验通过，v1 关闭）。
- **公开源码仓库不包含任何签名密钥库（keystore）**；`app/keystore/` 已加入 `.gitignore`。
- 自己构建时请使用自己的 keystore，并通过环境变量传入口令：`KS_PASS='你的口令' ./build.sh`（可选 `KEYSTORE=/path/to/your.keystore`、`KEY_ALIAS=...`）。首次本地构建如果未指定 keystore，脚本会自动生成一份**仅供本地测试**的自签名密钥库并生成随机口令，请妥善保存；正式发布请使用自己长期保管的签名密钥。
- 已发布 APK 的签名证书 SHA-256：`b9650640f4b9bf85a4bfc528bb1825aa485246694ba6e148357171ab44410939`（仅用于核对已发布安装包的一致性）。

---

## 2. 需求文档第 9 节 5 个问题的默认答案（不阻塞交付，均可改）

1. **设备架构 / Android 版本 / root 管理器？** → 默认按 **arm64-v8a（aarch64）+ Android 8.0+**；root 管理器 Magisk / KernelSU / APatch 均可（只依赖 `su -c` 执行 `/data/adb/` 下的固定脚本；开机兜底 `/data/adb/service.d/wechat-clawbot.sh` 是 Magisk/KernelSU 通用约定，没有 service.d 时靠 App 前台守护服务解锁/5 分钟兜底拉起）。**本版 rootfs 只支持 aarch64**，32 位或 x86 设备无法运行。
2. **rootfs 首次下载还是内置 APK？下载源？** → **v2.1.0 默认采用 B 方案：rootfs v4 已内置 APK**（APK 约 84.4MB），点「② 安装 rootfs」直接从内置归档读取，断网也能装；旧 CDN 地址保留作备用。如果重新构建不带内置归档的 APK，则自动回退 A 方案联网下载（APK 约 182KB）。
3. **对话引擎改直连模型 API？** → 已按推荐方案改为直连（不再用 `dsh headless`）。协议：`openai-completions`（默认）、`anthropic-messages`、`google-generative-ai`。不打包 DSH（557MB 省掉）。
4. **搜索用内置搜索还是自定义搜索 API？** → 默认 **内置联网搜索（免配置）：百度网页搜索 + Bing 网页搜索双引擎 + 热点源直连（百度热搜/头条热榜/B站热搜/IT之家/爱范儿/少数派 RSS）**，同时支持可选 **Bing Web Search API / SearXNG**（「微信 AI」页底部「联网搜索」卡片里切换，失败自动回退内置）。**普通聊天（v2.0.6 起）与定时生成都会用**：普通聊天支持自动识别搜/查/热点类请求，也支持模型输出 `[SEARCH: 关键词]` 或 `[HOT: 主题]`；每次生成最多搜 2 次；都失败时提示模型「查不到就别编」。
5. **新包名 `com.clawbot.standalone`？旧版是否卸载？** → 已用新包名，APK 可与旧版共存、App 数据互不影响；**但 root 侧脚本目录共用 `/data/adb/clawbot/` 和 `/data/adb/service.d/wechat-clawbot.sh`（只认一套）**：点了独立版「一键安装 root 脚本」后，旧版 ClawBotConsole 的启动/检测 proot/env.conf 按钮会失效（旧版脚本和 `env.conf` 被替换清理）。**建议先在真机验收新版，再卸载旧版；若回滚到旧版，需要在旧版 App 里重新点一次安装/检测 proot 恢复旧脚本**。

---

## 3. 安装与使用步骤（手机上）

1. **安装** `ClawBotStandalone-v2.0.7.apk`（允许「安装未知来源应用」；覆盖安装保留数据）。首次打开会申请通知权限。**从 v2.0.6（已装 rootfs v4）升级：只需覆盖安装 APK + 状态页点一次「① 一键安装 root 脚本」更新 `stop.sh`/`restart.sh`/`install-rootfs.sh`，不用重下 rootfs**；如果 rootfs 还是 v3/v2，则仍要先 ① 再 ② 装到 rootfs v4（sha `9776bd33…`，旧 v3 会被 App 标成旧版拦下）。
2. **状态页**：
   - 点 **「① 一键安装 root 脚本」** → root 管理器弹授权框，允许 → 输出 `OK: root 脚本已安装到 /data/adb/clawbot`（同时安装 `/data/adb/service.d/wechat-clawbot.sh` 开机兜底；**v2.0.7「①」必点**：修复后的停止/重启脚本就在 root 侧 `/data/adb/clawbot/`，不点 ① 装新 APK 仍会跑旧 `stop.sh`）。
   - 点 **「② 安装 rootfs」**（v2.1.0 已内置 rootfs v4，直接从 APK 读取，无需联网；仅 rootfs 版本不是 v4 时需要）→ 确认框会显示大小/来源/sha256 → 进度弹窗显示读取进度 & MB → 读取完本地校验 sha256（不一致立即删除并**拒绝解压**）→ 校验通过后 root 侧执行 `install-rootfs.sh`（v2.0.7 起会先自己停桥接并复核，停不干净直接中止替换）→ 解压、校验文件（含 `proot-loader`/`proot-loader32`）、原子替换。约 84.2MB，需 App 私有目录留 ≥1.2GB 空间；**rootfs 必须是 v4（sha `9776bd33…`，约 84.2MB）**。
   - 若显示「已下载未解压」，再点一次即可（sha 对得上会复用本地归档，不重复下载）。
   - 「更新 rootfs 下载地址 / sha256」可改成自己托管的地址（支持恢复内置默认；旧的自定义地址/sha 请点「恢复内置默认」用 `Pfnve0cVnp` / `9776bd33…`）。
3. **「③ 启动」**（状态卡片里的 启动）：自动先同步配置（含控制接口 token）→ `su -c sh /data/adb/clawbot/start.sh`（正常 1–3 秒就绪，最迟约 15 秒返回 OK 或 ERR）→ App 再轮询约 10 秒确认 `/status`（RootHelper.start 超时 75s、diag 45s、diagQuick 25s 兜底）。成功弹「启动成功 ✅ · 当前 bot.mjs 版本 · PID」，状态显示运行中；失败弹「启动结果」= start.sh 输出 + diag.sh 完整诊断；平时可随时点 **「查看启动诊断」**。
   - **停止/重启（v2.0.7 重点）**：点「停止」确认后弹进度，App 会跑新版 `stop.sh`（扫描 `/proc` 清 guardian/bot/proot + 复核 18022），真离线才弹「已停止 ✅」，没停干净弹「停止未完成 ❌」+ 进程/端口诊断；点「重启」会等 18022 恢复，成功弹「重启成功 ✅ · 当前 bot.mjs 版本 · PID · 在线状态」，失败弹「重启未完成 ❌」+ restart.sh 输出与启动诊断。操作期间按钮防连点。
4. **「登录」页**：点「获取登录二维码」→ 手机微信扫码 → 按提示确认，需要时填数字验证码 → 登录成功会自动启动桥接。
5. **「API 配置」页**：添加一套 API（协议 / Base URL / API Key）→ 填好协议/Base URL/Key 后点 **「获取模型列表」** 自动请求 `/models`（支持 openai-completions/openai-responses、anthropic-messages、google-generative-ai），在弹窗里搜索/全选/反选/单选勾选要加的模型 → 确认合并进模型列表（已存在的保留原字段不覆盖；默认模型为空/失效自动取第一个）→「保存并测试」。也可以仍用「＋ 添加模型」手动加；已保存的 provider 可在 API 列表页点「刷新模型（自动拉取 /models）」增量刷新。思考强度默认不发 `reasoning_effort`，确认模型支持才勾选 `sendReasoningEffort`。测试优先走桥接 `POST /test`（和聊天同一条直连请求），桥接没运行则 App 自己直连测试。
6. **「微信 AI」页**：人设 systemPrompt、上下文开关、定时推送、免打扰（默认 0–7 点）、趣事时间（默认 07:00/19:00）、条数、关注方向、来源要求、联网搜索方式。改完「保存并生效」。
7. **自动启动**：状态页开关默认开；解锁立即检查一次、之后每 5 分钟兜底；`rootfs 未就绪` 时会跳过并记录原因。建议把 App 加入电池优化白名单（按钮在状态页）。

### 3.1 协议 / Base URL 拼接规则（App 的 DirectTester 与 bot.mjs 完全一致）

| 协议 | Base URL 填法 | 实际请求 |
|---|---|---|
| `openai-completions`（默认） | `https://…/v1` | `POST {base}/chat/completions`，`Authorization: Bearer <key>`；不发 `max_tokens` / `stream`；带历史消息 |
| `anthropic-messages` | `https://api.anthropic.com/v1`（已含 /v1） | `POST {base}/messages`（**不再自动补 /v1**），`x-api-key` + `anthropic-version: 2023-06-01`，`max_tokens` = 模型 maxTokens 或 4096（上限 8192） |
| `google-generative-ai` | `https://generativelanguage.googleapis.com/v1beta` | `POST {base}/models/{model}:generateContent?key=<key>` |

- 思考强度 `reasoningEffort`（off/low/medium/high）：只有 provider 勾选 `sendReasoningEffort: true` 才在 openai 请求体带 `reasoning_effort`；若接口返回 HTTP 400，bot.mjs 自动去掉该字段重试一次并在日志提示（不再有 UNSUPPORTED_REASONING_EFFORT 死报错）。
- 多轮上下文：bot 在 rootfs 内 `sessions.json` 按会话存 user/assistant 文本（最多 20 条 / 约 6000 字，裁剪最早消息）；换 provider/协议/Base URL/模型签名变化自动重置；`/new` `/reset` 清空；关闭上下文开关则不带历史。

---

## 4. 启动链路与目录（独立版）

```
开机 BOOT_COMPLETED / 解锁 ACTION_USER_PRESENT（KeepAliveService，前台低优先级通知）
  → su -c "sh /data/adb/clawbot/start.sh"        （start.sh 先校验 config.data 路径、rootfs、proot、node，再按需 apply-config）
      · 幂等判据（v2.0.1）：真正的 guardian 进程（宿主路径 $APP_DIR/guardian.sh 或 proot 内 guest argv /opt/clawbot/app/guardian.sh）
        或 bot.pid 对应进程 cmdline 含 bot.mjs 或 18022 端口在 LISTEN —— 三者都不满足才启动；
        不再把带 proot-start-inner.sh 参数的 proot 父进程当成 guardian（v2.0.0 误报 already running 的根因）；
        只剩残留 proot 外壳时会先调 stop.sh 清理。
      · 启动后最多等 ~15 秒（15 次 × 1s；每次只做 1 次 ps/pgrep 快照 + 必要时读一次 /proc/net/tcp）轮询 proot / guardian / bot.mjs / 18022 端口：
        成功输出 "OK: started (proot_pid=… guardian=… bot_pid=… port=18022 listening)"；
        失败输出 "ERR: 启动后等待约 15 秒仍未就绪（…）"+ 可能原因 + start.log/guardian.log/bot.log 各尾 10 行，退出码 5。
  → 宿主先 export PROOT_LOADER=<files>/proot-loader、PROOT_LOADER_32=<files>/proot-loader32、PROOT_TMP_DIR=<files>/.proot-tmp（v2.0.3）
  → /data/data/com.clawbot.standalone/files/proot --link2symlink -0 -r <files>/rootfs -b /dev -b /proc -b /sys -w /root \
      /usr/bin/env -i HOME=/root PATH=/opt/node/bin:/usr/local/bin:/usr/bin:/bin TERM=dumb LANG=C.UTF-8 CLAWBOT_CONFIG=/root/.clawbot/config.json \
      /bin/sh /opt/clawbot/app/proot-start-inner.sh（v2.0.4：guest 路径，绝不能传宿主 $APP_DIR/...）
  → proot 内 proot-start-inner.sh → **前台** exec sh /opt/clawbot/app/guardian.sh（v2.0.1：guardian 就是 proot 初始进程，
      死循环保持 proot 主进程一直活着；每 15s 检查 node bot.mjs，死了 3s 后自动拉起）
  → /opt/node/bin/node /opt/clawbot/app/bot.mjs（监听 127.0.0.1:18022，所有接口要求 X-Clawbot-Token）
```

| 位置 | 内容 |
|---|---|
| `/data/adb/clawbot/` | `config.data`（纯数据 644：`APP_FILES=/data/user/0/com.clawbot.standalone/files`、`CONFIG_DST=/root/.clawbot/config.json`）、`install.sh`、`apply-config.sh`、`install-rootfs.sh`、`start.sh`、`stop.sh`、`restart.sh`、**`diag.sh`**、start.log、guardian/bot pid 文件 |
| `/data/adb/service.d/wechat-clawbot.sh` | 开机兜底：等 `sys.boot_completed` + 20s 后 `setsid` 调 start.sh（幂等） |
| `/data/data/com.clawbot.standalone/files/` | `clawbot/config.json`（App 600）、`rootfs.tar.gz`（v4）、`rootfs/`、`proot`、**`proot-loader`**、**`proot-loader32`**、`libtalloc.so.2`、`libandroid-shmem.so`、`.proot-tmp/`（700，proot 临时目录） |
| rootfs 内 `/opt/clawbot/app/` | **`bot.mjs` v2.0.6（百度+Bing 双引擎 + 热点源直连）**、`guardian.sh`、`proot-start-inner.sh`、`package.json`、`node_modules`（weixin-agent-sdk@0.7.0 + qrcode@1.5.4，纯 JS） |
| rootfs 内 `/opt/node/bin/node` | Node v24.22.3（linux-arm64） |
| rootfs 内 `/root/.clawbot/config.json` | App 配置同步落地（600，属主 = App uid）；`/root/.openclaw` 微信登录数据（700） |
| `/opt/clawbot/manifest.json` | rootfs 版本清单（App 要求 `version` 严格等于 `rootfs-24.04-arm64-v4`；旧版会提示重装） |

### 4.1 控制接口（全部要 token）

- `GET /status`、`GET /logs?lines=N`、`POST /reload`、`POST /send`、`POST /trigger`、`POST /test`、`POST/GET /login/qr`、`GET /login/status`、`POST /login/verify`、`POST /logout`。
- 鉴权：**只认请求头 `X-Clawbot-Token: <token>`**（不接受 `?token=` 查询参数，避免 token 进 URL / 本机访问日志）；缺失或不匹配一律 **401**（不暴露路由是否存在）；token 由 App 首次生成（24 字节 SecureRandom → 48 位 hex），存 App 私有 `config.json` 的 `ctl.token`，随配置同步到 rootfs `config.json`，bot 支持 `CLAWBOT_CTL_TOKEN` 环境变量覆盖。
- `/status`、`/reload`、`/logs` 返回里不出现任何 apiKey / search.apiKey / ctl.token（`redact()` 统一脱敏）。
- `/logout` 会清空 rootfs 内 ClawBot 保存的全部微信登录凭据（单账号无碍），App 退出登录弹窗已提示。

---

## 5. 安全设计与 v1.0 问题对照修复表

| 需求文档第 5 节条目 | 本版实现 |
|---|---|
| **P1-1 禁止 source env.conf** | 删除 `env.conf` 以及 `readEnvConf/writeEnvConf/source/env.conf` 全套；root 侧改为纯数据 `config.data`（`KEY=值`，`#` 注释行），所有脚本用 `while IFS='=' read -r` 逐行解析、**不 source 不 eval**；值用 `valid_abs_path()` 白名单校验（必须 `/*`、不含 `..`/`//`/空白/引号/`$`/反引号/`;`，`tr -d 'A-Za-z0-9/._-'` 必须为空）；proot 启动用**位置参数数组** `set -- …; setsid "$@"` 经 `"$@"` 执行，不拼字符串过 shell；App 不提供自由编辑 shell 配置入口，状态页只有「查看启动诊断」（`diag.sh` 只读输出 config.data / 进程 / 端口 / 日志尾部）。 |
| **P1-2 不再依赖 /proc 探测 proot** | 删掉 `EnvDetector.java`、`detect proot 环境`、`查看 env.conf`；proot / rootfs 路径由 App 内部固定（v2.0.1 起 `/proc` 只用于确认「自己的 guardian/bot 是否活着 + 端口是否监听」做幂等/诊断，不再靠它猜 proot 路径或环境）；`start.sh` 启动前逐项校验 `$APP_FILES` 目录、`$ROOTFS`、`$PROOT` 可执行、`bot.mjs/guardian.sh/proot-start-inner.sh`、`$ROOTFS/opt/node/bin/node` 可执行，失败分别给出 `ERR:` 明确原因（错误码 2/3/4）；`stop.sh` 用 pid 文件 + `/proc/<pid>/cmdline` 精确匹配（`bot.mjs`、`guardian.sh`、proot 外壳前缀+`-r $ROOTFS `）杀进程，不用宽匹配 `pkill -f`。 |
| **P1-3 控制接口鉴权** | App/ bot 双向 token（见 4.1）；`ApiClient` 每个请求自动加 `X-Clawbot-Token` 请求头（不支持也不发送 `?token=`，token 不进 URL）；401 给出明确提示「token 不一致，去任一配置页点一次保存即可同步」；所有路由先鉴权后分发；`/status` 等不含敏感字段。 |
| P2 守护间隔 60s→5 分钟 | `KeepAliveService.WATCHDOG_MS = 300_000`；首次解锁（或首次处于解锁状态）立即触发一次；触发前检查 `RootfsManager.isReady()`，没装好就记「rootfs 未就绪，跳过」，不再空跑 su；启动前先 `apply-config` 同步 token。 |
| P2 service.d 用 setsid/nohup | `wechat-clawbot.sh` 用 `setsid sh -c '…' < /dev/null > /dev/null 2>&1 &`（无 setsid 退 `nohup`），等开机完成后 `exec sh /data/adb/clawbot/start.sh`；**v2.0.1 起 `proot-start-inner.sh` 不再后台化 guardian，而是前台 `exec sh guardian.sh`**（后台化会让 proot 初始进程退出、proot 主进程跟着结束，这是 v2.0.0 启动状态一直未运行的根因）。 |
| P2 stop.sh 用 pid 文件精确杀 | 见 P1-2：读 `bot.pid`/`guardian.pid` 校验 cmdline 后 TERM→1s→KILL，再兜底扫 proot 外壳；清理 pid/marker 文件。 |
| P2 rootfs 进度 + sha256 校验 | `RootfsManager`：流式下载带进度（百分比/MB）→ 边下边算 sha256（也在内存摘要校验一次）→ 不一致删除 `.tmp` 并拒绝解压 → 校验通过才改名 `rootfs.tar.gz` → `su` 调 `install-rootfs.sh`：归档成员名路径穿越检查（拒绝 `/` 开头或 `..`）→ 解到 `rootfs.stage` → 校验 `rootfs/`、`bot.mjs`、`guardian.sh`、`proot-start-inner.sh`、`node` 可执行、`proot`、`libtalloc.so.2`、`libandroid-shmem.so` → `chown -R` 为 App uid → 旧 rootfs 改名 `rootfs.old` 原子替换、失败回滚；并校验剩余空间（≥1.2GB）。`build-rootfs.sh` 产出 `.sha256`。 |
| P2 /logout 提示 | LoginPage 弹窗与说明已改为「会清掉 rootfs 内全部 ClawBot 登录凭据」，`/logout` 返回文案同步说明。 |
| P2 删除 detect-env.sh 那套 | `root/detect-env.sh`、`env.conf` 已不存在；旧版 `env.conf/detect-env.sh/write-env.sh` 会在 `install.sh` 时被清理。 |
| 其他 v1.0 挂起问题 | ① DSH 凭据分支全部移除（UI 无「沿用 DSH 凭据」，DirectTester 遇到旧字段直接报错）；② `anthropic` 不再自动补 `/v1`、`google` 不再自动补 `/v1beta`；③ `openai-completions` 不再发 `max_tokens`/`stream`；④ 模型级 `reasoningEfforts` 复选框与 `UNSUPPORTED_REASONING_EFFORT` 校验移除，改为 provider 级 `sendReasoningEffort`；⑤ 微信人设不再叫 personaPrefix/headless patch。 |

---

## 6. rootfs：下载 / 重建 / 内置 APK

### 6.1 默认分发（v2.1.0 采用 B 方案：已内置进 APK）

| 项 | 值 |
|---|---|
| 文件名 | `rootfs-arm64-24.04-v4.tar.gz` |
| 大小 | 88,268,514 字节（约 84.2 MB；解压后约 314 MB） |
| sha256 | `9776bd33cc6da253a19f8347252321c887804b55aa214f9f5911e3c495b4660c`（sha 文件 URL：`https://aka.doubaocdn.com/s/VYIDpix0ZJ`） |
| URL | `https://aka.doubaocdn.com/s/Pfnve0cVnp`（CDN 短链，GET 支持 Range；**HEAD 可能返回 404，App 下载只用 GET，不要用 HEAD 探测**） |
| 版本清单 | `/opt/clawbot/manifest.json`：`version=rootfs-24.04-arm64-v4`、`node=v24.22.3`、`bot=2.0.6`、`sdk=weixin-agent-sdk@0.7.0`、`qrcode=1.5.4` |
| 归档顶层 | `rootfs/`、`proot`（Termux arm64，patchelf RUNPATH=`$ORIGIN`）、**`proot-loader`**（18136B，sha256 `1da54355333cca3fb6ee10e3b82a24df24fb230c99241ce83809bf9e240609b5`）、**`proot-loader32`**（6244B，sha256 `c429996fee730e1a4fe12625b22dab5a5bc2847a4cae274d36fd4a19cd8299a8`）、`libtalloc.so.2`、`libandroid-shmem.so`，属主 0:0（proot / loader 755） |
| 内置系统 | ubuntu-base-24.04.5-base-arm64 + Node v24.22.3 + `/opt/clawbot/app`（**v2.0.6 bot.mjs（百度+Bing+热点源）**、guardian.sh、proot-start-inner.sh（前台 exec guardian）、顶层 proot-loader/loader32、package.json、node_modules 31 包）+ `/etc/resolv.conf`（223.5.5.5 / 8.8.8.8 / 1.1.1.1）+ `/root/.clawbot`、`/root/.openclaw`（700） |

App 状态页「更新 rootfs 下载地址 / sha256」可以替换 URL + sha256（只存本机 Prefs）；留空或点「恢复内置默认」还原。换了归档文件一定要同步更新 sha256，否则会被 App 拒绝。

- 默认地址是第三方 CDN 短链（已实测可用；失效/被限速时请自己换源）。自定义地址允许 `http://` 或 `https://`——完整性由 **sha256 校验兜底**：不一致就删除文件并拒绝解压，不依赖传输层加密。
- **CDN 失效时的离线办法**：如果手机上已有这份归档（例如你保存在 `Download/`、Lark 目录里的 `rootfs-arm64-24.04-v4.tar.gz`），用文件管理器/`adb` 把它拷到 App 私有目录：
  `/data/user/0/com.clawbot.standalone/files/rootfs.tar.gz`（root 下复制后 `chown` 成 App uid，或用 App 有权限的方式放进去），再点状态页「② 下载并安装 rootfs」：`RootfsManager` 发现本地已有 `rootfs.tar.gz` 且 **sha256 与期望值一致**就会复用本地文件（不联网下载）直接进解压安装；sha 对不上才会重新下载。

### 6.2 自己重建（x86_64 Linux 主机，无需 root/qemu）

依赖：`bash curl tar xz sha256sum patchelf ar`（或 `dpkg-deb`）+ 宿主 `node(>=18)` + `npm`（`npm ci` 装 weixin-agent-sdk/qrcode 时用）。

```bash
cd wechat-clawbot-standalone/rootfs
./build-rootfs.sh                # 产出 dist/rootfs-arm64-24.04-v4.tar.gz + .sha256（含 bot.mjs 2.0.6 + proot-loader / proot-loader32）
./build-rootfs.sh --embed-apk    # 构建后拷到 ../app/assets/rootfs-arm64-24.04-v4.tar.gz（B 方案）
KEEP_WORK=1 ./build-rootfs.sh    # 保留 /tmp/clawbot-rootfs-build 中间目录排查
```

- 源与校验值硬编码在脚本顶部：Ubuntu 阿里云镜像（ubuntu-base-24.04.5-base-arm64.tar.gz + sha256）、Node v24.22.3 linux-arm64（官方 + SHASUMS256）、Termux USTC 镜像的 proot / libtalloc / libandroid-shmem 三个 deb 的路径与 sha256；可用环境变量 `UBUNTU_URL/UBUNTU_SHA256/NODE_VERSION/NODE_URL/NODE_SHA256/TERMUX_BASE/OUT_DIR/WORK_DIR` 覆盖。
- 脚本会从 `../proot/` 同步最新的 `bot.mjs`、`guardian.sh`、`proot-start-inner.sh`、`config.default.json` 相关文件与 `package.json/package-lock.json` 到 `/opt/clawbot/app`；从 proot deb 提取 `bin/proot` 与 `libexec/proot/loader`、`loader32` 分别装成顶层 `proot`/`proot-loader`/`proot-loader32`（自检非空 + `strings proot` 必须含 `PROOT_LOADER`/`PROOT_TMP_DIR` 支持）；写入 manifest，最后打 tar.gz 并验证 sha256。
- 重建后把新的 URL + sha256 填进状态页「更新 rootfs 下载地址 / sha256」即可。

### 6.3 内置进 APK（B 方案）

```bash
cd wechat-clawbot-standalone/rootfs && ./build-rootfs.sh --embed-apk
cd ../app && ./build.sh          # aapt2 -A assets 会把归档打进 APK（APK 会 ~85MB+）
```
`RootfsManager` 检测 `assets/rootfs-arm64-24.04-v4.tar.gz` 存在时优先从 APK 内拷贝校验（校验 sha256 一致才解压）。B 方案下如果改过自定义 sha256 但没换内嵌归档会校验失败——改回默认即可。未内置归档时 APK 约 178KB。

---

## 7. 自己构建 App

```bash
export JAVA_HOME=/path/to/jdk17 PATH=$JAVA_HOME/bin:$PATH
cd wechat-clawbot-standalone/app
./build.sh            # 默认 release 自签；--debug / --no-sign 可选
# 产出 app/dist/ClawBotStandalone-v2.1.0.apk
```
- 依赖：Android SDK（build-tools 里 aapt2 / d8 / zipalign / apksigner + platforms/android-34~36/android.jar，脚本自动在 `$ANDROID_HOME`/`~/android-sdk` 等找）、JDK 17（`javac` 必需，缺的话脚本会退 ECJ）。
- 流程：aapt2 compile → aapt2 link（`-A assets`，manifest `package=com.clawbot.standalone`、versionCode 11、versionName 2.0.9）→ javac（source/target 8，带 core-lambda-stubs.jar）→ d8 `--min-api 26` → zip classes.dex → zipalign → apksigner v2+v3。
- 环境变量：`VERSION_NAME / VERSION_CODE / KEYSTORE / KS_PASS / KEY_ALIAS / ECJ_JAR / SDK_DIR`。
- 源码结构（`app/src/com/clawbot/standalone/`，19 个 Java 文件）：
  - `MainActivity`（4 Tab：状态 / API 配置 / 微信 AI / 登录，VERSION 2.0.9）
  - `StatusPage`（连通状态多状态展示 + 401 文案、启动/停止/重启（opBusy 防连点 + 停止/重启后探测 18022 验证并回报 bot 版本/PID/诊断）、启动后轮询约 10s 验证、**「查看启动诊断」**、日志、触发趣事、发测试消息、运行环境、root 脚本安装、rootfs 下载安装/进度/校验/下载源设置、电池白名单）
  - `ApiPage` + `ProviderEditActivity`（provider 增删改/默认/测试、**获取模型列表（搜索/全选/反选/单选）**、**API 列表「刷新模型」**、默认模型自动修正，协议/Base URL/Key/默认模型/模型列表/思考强度/`sendReasoningEffort`）
  - `ModelFetcher`（三协议 `/models` 拉取与解析、中文错误、key 脱敏、合并保留已有字段、fixDefaultModel）
  - `WechatPage`（人设/回复/上下文/定时/内容/联网搜索，文案说明普通聊天与定时均支持）
  - `LoginPage`（二维码 PNG 显示、轮询、数字验证码、退出登录）
  - `RootfsInfo`（内置 URL/sha256/大小/版本常量）
  - `RootfsManager`（状态检查：rootfs 版本必须等于 `RootfsInfo.VERSION`、proot 侧要求 `proot + proot-loader + proot-loader32 + libtalloc + libandroid-shmem`；assets 内嵌检测、流式下载 + SHA-256、校验失败拒绝、复用本地归档、调 root 解压）
  - `RootHelper`（只用 su 执行固定路径脚本/固定命令；安装 assets/root 9 个文件到 `/data/adb/clawbot`；**v2.0.7：全局 OP_LOCK 串行所有 su 操作，`startAuto(Context)` 锁内复查 `userStopped/autoStart` 防自动守护抢跑**；`start()` 75s、`stop()` 25s、`restart()` 60s、`diag()` 45s、`diagQuick()` 25s）
  - `ApiClient`（自动附带 `X-Clawbot-Token`）
  - `ConfigStore`（config.json 600 读写、默认合并、`ctl.token` 生成）
  - `Actions`（保存→同步→reload，测试连接桥接/直连兜底）
  - `DirectTester`（App 直连兜底测试，协议对齐 bot.mjs）
  - `KeepAliveService` / `BootReceiver` / `Prefs` / `Ui`

---

## 8. 验证记录：已做过的验证 & 边界

### 8.1 在云主机上已自动验证 ✅

- **ModelFetcher JVM 实测（mock HTTP server，11 项全过）**：① openai-completions Base 带 `/v1/` 只请求 `/v1/models`、`Authorization: Bearer <key>`、解析 `data[]` 含 `deepseek-v4.1-flash-1214`；② openai-responses 归一为 openai 同上；③ 错误 key → 401 中文「API Key 无效或没有权限（HTTP 401）」，错误文案不含 key；④ 500 返回体里嵌入 key → 被替换成 `***`；⑤ 404 → 提示手动添加；⑥ 200 返回 HTML → 提示不支持自动获取；⑦ anthropic 带 `x-api-key` + `anthropic-version: 2023-06-01` 并取 `display_name`/`context_window`；⑧ google `?key=`、只保留 `generateContent`、去 `models/` 前缀、取 `displayName`/`inputTokenLimit`/`outputTokenLimit`；⑨ google 错误 key 回显的 key 被 `***` 脱敏；⑩ 合并：已存在模型保留我改过的 name 不覆盖、只加选中的新模型、新模型 JSON 带 `id/name/contextWindow/maxTokens/input`、`defaultModel` 失效自动改第一个；⑪ 空列表加首个勾选模型后默认模型=m2。
- **v2.0.6 搜索升级与热点源实测（云主机 Node v24 + 真实网络 + mock 模型）**：
  - 真实网络（2026-12-27 云主机）：`webSearch('AI 机器人 趣闻 翻车')` 百度返回 8 条具体文章（知乎专栏、游民星空、百家号、B站等，已过滤百度百科/新浪科技首页）；`loadHotItems()` 6 个热点源全部成功——百度热搜 50 条、头条热榜 46 条、B站热搜 30 条、IT之家 40 条、爱范儿 18 条、少数派 10 条（共 194 条，去重后缓存）；`hotFeedSearch('热点 科技 趣闻', {kind:'fun'})` 返回 10 条来自 IT之家/爱范儿/少数派/B站热搜；`searchForChat('AI 机器人 趣闻 翻车')` 合并后 10 条 = 热点源 6 条 + 百度具体文章 4 条（含「让人啼笑皆非的机器人翻车现场」「人形机器人首秀翻车」等）。
  - mock 测试 `/tmp/test-hot-search.mjs` 全部通过（`ALL_HOT_SEARCH_TESTS_PASSED`）：热搜/B站/RSS 解析；门户首页/频道目录/百科过滤（定义类问句保留百科）；百度 `data-log.mu` 解析；`[HOT: 科技]` → `热点 科技`；`[HOT:]` 空主题；追问「你再搜一下呗…什么都搜一下」结合历史主题解析为 `热点 科技`；热点缓存不重复请求；泛热点只走热点源不打网页搜索；`AI 机器人 趣闻 翻车` 热点+网页合并且 ≤10 条；定时趣事走热点源；热点源失败自动网页兜底。旧版 `/tmp/test-chat-search.mjs` 回归全部通过（10 次 mock Bing / 11 次 mock 模型调用）。
  - `rootfs v4` 构建验证：`./build-rootfs.sh` 产出 `rootfs-arm64-24.04-v4.tar.gz` **88,268,514 字节**，sha256 `9776bd33cc6da253a19f8347252321c887804b55aa214f9f5911e3c495b4660c`；归档内 `manifest.json` 为 `version=rootfs-24.04-arm64-v4`、`bot=2.0.6`，`bot.mjs` sha256 `a57d8735cbd360816dd8205f8836ec9137b7a1e92455311630141f2d97ed9cd5`（与 `proot/bot.mjs` 一致），顶层含 `proot-loader`/`proot-loader32`；上传 URL `https://aka.doubaocdn.com/s/Pfnve0cVnp`（sha 文件 `https://aka.doubaocdn.com/s/VYIDpix0ZJ`），`RootfsInfo.java` 已同步。
  - **未真机实测**：真机微信聊天与手机网络下 6 个热点源/百度的可达性、速度仍需按 8.2 验收（任意单个热点源超时/被墙会自动跳过，不影响其他源；全部失败会退回网页搜索并如实说查不到）。云主机已实测真实 HTTP 与解析链路。
- **v2.0.5 普通聊天搜索实测（云主机 Node v24 + mock 模型/HTTP + 从 rootfs 抽出的 node_modules）**：
  - 意图识别：`帮我搜一下今天的AI新闻` / `今天天气怎么样` → true；`你好呀` / `今天心情不好` / `/new` → false；`searchQueryFromText("帮我搜一下 今天的AI新闻？")` → `今天的AI新闻`；`extractSearchDirectives("[SEARCH: 苹果 发布会]\n[搜索：AI 新闻]")` → 两条；`stripSearchDirectives` 能剥掉指令不留 `[SEARCH`；`node --check proot/bot.mjs` 通过。
  - 自动搜索：mock 模型收到含 `【联网搜索说明】` 的 system 与含 `【搜索参考】…测试搜索结果标题…` 的 user 消息，回复正常；`sessions.json` 只保存原始用户消息（不含搜索参考）。
  - 模型主动调用：普通消息（不触发自动搜索）→ 模型第一轮输出 `[SEARCH: 冷知识 验证]` → bot 实际请求 Bing（mock 返回 2 条）→ 第二轮模型收到 `【搜索参考】` 并返回最终答案，最终回复无 `[SEARCH`。
  - 普通闲聊不搜索（0 次 Bing 调用、1 次模型调用）；搜索 HTTP 500 失败时仍如实让模型回答「没查到」，不报错不编造；**搜索次数上限**：自动搜索 + 模型指令共 2 次封顶（`查一下 预算测试` 实测只发 1 次自动 + 1 次指令搜索），无自动搜索时模型请求 2 条查询恰好搜 2 次；全部断言通过（`ALL_CHAT_SEARCH_TESTS_PASSED`，10 次 mock Bing / 11 次 mock 模型调用）。
  - `rootfs v3` 构建验证（云主机）：`./build-rootfs.sh` 成功产出 `rootfs-arm64-24.04-v3.tar.gz` **88,265,747 字节**、sha256 `5b98a4c4ef9b5fa46c19237959521b21e6a28910cc0f96c27070823cdb711ee9`；归档内 `manifest.json` 为 `version=rootfs-24.04-arm64-v3`、`bot=2.0.5`，`bot.mjs` sha256 `8adca055…`（与 `proot/bot.mjs` 一致），顶层仍含 `proot-loader`/`proot-loader32`；上传后 URL `https://aka.doubaocdn.com/s/NvSsw83FGB`（sha 文件 `https://aka.doubaocdn.com/s/NMUS51ff4l`），`RootfsInfo.java` 版本/文件名/URL/sha/size 已同步。
  - **未真机实测**：普通聊天搜索的真实 Bing 页面抓取与真机微信扫码聊天仍需按 8.2 验收（云主机只验证了 mock Bing HTML 解析与完整调用链；`parseBingHtml` 沿用 v2.0.0 的两种 Bing 布局兼容逻辑）；真实网络被 Bing 验证码/地区限制时 `bot.log` 会有 `[search] … 没查到（…）`，会如实回答查不到。
- **v2.0.4 guest 路径修复验证（云主机）**：用假 proot（记录收到的完整 argv，并把 `-r <rootfs>` + 最后一个参数按 guest 路径翻译后检查文件是否存在）在 `/tmp` 沙盒实跑 `start.sh`：日志显示 `FAKE_PROOT_ARGS: … CLAWBOT_CONFIG=/root/.clawbot/config.json /bin/sh /opt/clawbot/app/proot-start-inner.sh`，且 `FAKE_PROOT_OK: guest script exists at …/rootfs/opt/clawbot/app/proot-start-inner.sh`——确认传给 guest 的是 `/opt/clawbot/app/proot-start-inner.sh`（不再是宿主 `/data/user/0/.../rootfs/opt/...`）；`loader` 校验通过、`.proot-tmp` 目录创建成功；`sh -n root/start.sh` 通过，`root/` 与 `app/assets/root/` 一致。
- **v2.0.3 loader 修复验证（云主机）**：
  - 从 Termux USTC deb（`proot_5.1.107.105_aarch64.deb`，sha256 `da329490…`）解包确认存在 `libexec/proot/loader`（ELF64 aarch64 静态，18,136B，sha256 `1da54355…`）与 `libexec/proot/loader32`（ELF32 ARM 静态，6,244B，sha256 `c429996f…`）；`strings proot` 确认含 `PROOT_LOADER`、`PROOT_LOADER_32`、`PROOT_TMP_DIR`（原先只带了 `bin/proot`，loader 缺失即真机 ENOENT 根因）。
  - `build-rootfs.sh` 实跑成功产出 `rootfs-arm64-24.04-v2.tar.gz`：**88,244,629 字节**，sha256 `ed192cb76b1f3cd90a70829403cdea291151e850fc8e468043035d22f1a08b4e`；`tar -tzf` 顶层 6 项（`rootfs/ proot proot-loader proot-loader32 libtalloc.so.2 libandroid-shmem.so`），解包校验两个 loader sha256 与 deb 内原件一致、均 755；归档内 `manifest.json` 为 `version=rootfs-24.04-arm64-v2`；上传后 URL `https://aka.doubaocdn.com/s/RhfQywIbgs`（sha 文件 `https://aka.doubaocdn.com/s/mWUetSYGSH`），`RootfsInfo.java` 版本/文件名/URL/sha/size 已同步。
  - `install-rootfs.sh` 在 `/tmp` 沙盒（把 BASE 换到临时目录）用 v2 归档实跑成功：旧 `rootfs/` 被原子替换、顶层 `proot-loader`/`proot-loader32` 安装为 755（sha256 与 deb 原件一致）、`rootfs.tar.gz` 保留；`start.sh` 在缺 loader 的旧布局下直接报 `ERR: rootfs 不完整：找不到 …/proot-loader（这是旧版 rootfs；请点「② 下载并安装 rootfs」…）` exit 4（不启动 proot）；`sh -n` 全部脚本通过；`root/` 与 `app/assets/root/` `diff -r` 一致、APK 内 `assets/root` 与源码逐字节一致。
  - `RootfsManager` 新增版本严格校验与 `proot-loader`/`proot-loader32` 就绪检查（代码审查 + 编译通过）；`StatusPage` proot 文案与 v2.0.3 更新提示更新。
- **v2.0.7 停止/重启修复实测（云主机 Linux 沙盒，假进程树 + ELF 假 proot）**：
  - 用临时 `BASE=/tmp/stoptest2/base`、假 `guardian.sh`（带子 sleep）、假 node 跑 `bot.mjs`（SIGTERM 退出）、ELF 假 `proot --link2symlink -0 -r <rootfs> ...` 复现真机进程树；**删掉 rootfs 内 `guardian.pid`/`bot.pid` 并在 `guardian.pid` 里写无关进程 pid（模拟升级后 pid 文件丢失/陈旧）**：`stop.sh` 输出 `TERM -> guardian / bot / proot` + `OK: stopped (guardian/bot/proot 已停止，18022 已释放)`，exit 0，三个假进程全死；无关进程存活（确认不误杀）。
  - 二次运行 `stop.sh` 幂等 0 秒级 `OK: stopped`；用 Python 占用 `127.0.0.1:18022` 时 `stop.sh` 正确报 `ERR: 进程已清掉但 18022 端口仍被占用…` + exit 1（不再假报 OK）；释放端口后恢复 OK；mock `start.sh` 时 `restart.sh` 正确 stop→start 并透传 exit 0。
  - `sh -n` 检查全部 `root/*.sh`、`app/assets/root/*.sh`、`proot/*.sh` 通过；`root/` 与 `app/assets/root/` `diff -rq` 完全一致；APK 内 `assets/root/stop.sh`、`restart.sh`、`install-rootfs.sh`、`start.sh` 与源码 `cmp` 一致。
  - **未真机实测**：Android 真机 `/proc/<pid>/cmdline` 权限、toybox `ps` 输出、su 弹窗与真实 proot 进程退出时序仍需按 8.2 验收（云主机已用真实 `/proc` 扫描 + 假 proot 进程树验证逻辑）。
- **v2.0.8 旧 rootfs 残留修复实测（云主机 Linux 沙盒，`/tmp/test-v208.sh` 5 项全过）**：
  - 用例1：把 `tr` 置为失败模拟 `/proc/<pid>/cmdline` 不可读 → `stop.sh` 仍能靠 `ps` 并集快照找到并清理 guardian/bot/proot（`TERM -> guardian/bot/proot` + `OK: stopped`），无关 `sleep` 进程存活。
  - 用例2：**复刻真机状态**（guardian/bot 进程 cmdline 为 `sh /opt/clawbot/app/guardian.sh` / `node /opt/clawbot/app/bot.mjs`、无 pid 文件、无日志）→ `start.sh` 输出 `WARN: 发现旧 rootfs 残留 guardian/bot…先执行 stop.sh 清理`，旧进程被清掉后再 launch（假 proot 退出是预期，exit 5）。
  - 用例3：健康状态 pid 文件与扫描 pid 一致时 `start.sh` 直接 `OK: already running`，不误杀；用例4：18022 被 Python 占用时 `stop.sh` 输出 `ERR: …18022 端口仍被占用` + exit 1；用例5：`diag.sh` 输出两条「疑似旧 rootfs 残留 / 当前 rootfs 没有 bot.log」提示并列出 15828/19648 对应进程行。
  - `sh -n` 全部通过；`root/` 与 `app/assets/root/` 逐字节一致；APK 内 `assets/root/{stop,start,diag,restart,install-rootfs}.sh` 与源码 `cmp` 一致。
- **v2.0.9 慢启动/并发修复实测（云主机 Linux 沙盒，`/tmp/test-v209.sh` 3 项全过；编译 C 假 proot 模拟「延迟 6 秒后才起 guardian/bot + 监听 18022」）**：
  - 用例A（并发启动）：两个 `start.sh` 相隔 0.6 秒同时起，第一个 6 秒后 `OK: started (proot_pid=… guardian=1 bot_pid=… port=18022 listening)`，第二个等锁结束后直接 `OK: already running (guardian=… bot=… proot=…)`，`FAKE_LAUNCH_LOG` 只有 **1 次 launch**，没有误杀、没有残留 WARN。
  - 用例B（ps 截断）：用只输出前 55 列的假 `ps` 模拟 toybox 截断长命令行 → `diag.sh` 通过 `/proc` 补扫仍输出 `proot : 1 个`、`guardian: 1`、`bot.mjs: 1`、`18022 已监听`。
  - 用例C（复刻真机残留+慢启动）：预先伪造 `sh /opt/clawbot/app/guardian.sh` 与 `node /opt/clawbot/app/bot.mjs` 残留、无 pid/日志；`start.sh` 先输出 WARN → stop 清掉旧进程（`OK: stopped`）→ 4 秒慢启动假 proot 后输出 `OK: started`，旧进程已死、18022 监听。
  - `sh -n` 全部通过；`root/` 与 `app/assets/root/` 逐字节一致；APK 内 `assets/root/{stop,start,diag,restart,install-rootfs}.sh` 与源码 `cmp` 一致。
- **v2.1.0 内置 rootfs 验证（云主机）**：`KS_PASS=... ./build.sh` 全流程通过；APK `88,455,234` 字节，sha256 `1d8f9fa259f43228f3eeca740e15ce7bbe2060b69ba8004d3902a1f97cb9203b`；`aapt2 dump badging` 显示 `versionCode=12 versionName=2.1.0`；`apksigner` v2+v3 验证通过，证书 SHA-256 `b9650640…` 与旧版一致；`unzip -l` 显示 `assets/rootfs-arm64-24.04-v4.tar.gz`（stored，88,268,514 字节），从 APK 提取后 sha256 为 `9776bd33cc6da253a19f8347252321c887804b55aa214f9f5911e3c495b4660c`，与 v4 源归档逐字节一致；`unzip -tq` 无错误。
- **App v2.0.9**：`./build.sh` 全流程通过（19 个 Java 文件；aapt2 → javac → d8 → zipalign → apksigner v2+v3 验签通过，证书 SHA-256 `b9650640…` 与 v2.0.0~v2.0.8 相同）；`aapt2 dump badging`：`package=com.clawbot.standalone versionCode=11 versionName=2.0.9 minSdk=26 targetSdk=34`；APK 186,353 字节，sha256 `199c15c02e4a71b5ecfe705ba0622d89145fe898b32a01246a8392c9deb5dc0f`；APK assets 内含 `assets/root/` 9 个文件（v2.0.9 启动锁/30 秒等待 start.sh、proc 补扫 diag.sh）与 v2.0.6 `config.default.json`（与源码逐字节一致）；`RootfsInfo` 仍为 rootfs v4（`Pfnve0cVnp` / `9776bd33…` / 88,268,514 字节，未改动）。
- **启动/诊断脚本 v2.0.2 沙盒端到端实测（x86_64 Linux 上用假 proot（C 程序保持 proot 命令行并经 proot-start-inner→guardian→假 node bot.mjs 监听 127.0.0.1:18022）完整模拟真机进程树与 `/proc/net/tcp`）**：
  - `ps` 快照模式（`ps -A -o pid,args`）：干净首次启动 **1.05 秒** 输出 `OK: started (proot_pid=2050 guardian=1 bot_pid=2145 port=18022 listening)`、exit 0、stderr 0 行；二次启动 **30ms** 输出 `OK: already running (guardian=1105 bot=1198 proot=1103)`；`diag.sh quick` 28ms 输出 `proot=1 guardian=1 bot=1 port=1`；完整 `diag.sh` 36~43ms（含 config.data、进程数/pid、18022 已监听、3 行相关进程、start.log 40 行 / bot.log 40 行 / guardian.log 20 行）；
  - `pgrep` 快照模式（强制关闭 `ps -o` 探测）：幂等检测 39ms 识别 `guardian=… bot=… proot=…`，`diag quick` 32ms / 完整 38ms，结果一致；
  - `kill -9` 杀掉假 bot 后：`diag quick` 立即 `bot=0 port=0`，**12 秒**后 guardian 自动拉起新 bot（pid 变化）恢复 `bot=1 port=1`；
  - `stop.sh`：TERM→bot/guardian/proot 全部清理，`diag quick` 回到 `proot=0 guardian=0 bot=0 port=0`；
  - 失败路径（假 proot 存活但不起 guardian/bot）：**15.2 秒** 后输出 `ERR: 启动后等待约 15 秒仍未就绪（proot=2627 guardian=0 bot=0 port18022=0）` + `bot.mjs 没有运行…` + 三份日志尾 10 行，exit 5；全程输出 **0 行 `No such file` 噪音**（含 bot.pid/guardian.pid 不存在场景）；
  - 匹配回归：测试脚本命令行文本里含 `bot.mjs`/`guardian.sh`/node 路径时不会被误判（bot 要求首参 basename 为 node 且参数含实际 bot.mjs 路径；guardian 要求 `sh` 前缀+完整路径；ps 快照末尾无空格也能匹配 guardian）；
  - `root/` 与 `app/assets/root/` `diff -r` 完全一致（9 个文件），`sh -n` 全部通过；APK 内 assets/root 的 start.sh/stop.sh/diag.sh 与源码逐字节一致（`cmp`）。
- **启动脚本链（v2.0.1 设计保留）**：`proot/proot-start-inner.sh` 前台 `exec sh "$DIR/guardian.sh"`；`root/start.sh` 幂等只认真正的 guardian（宿主/guest 路径）+ node bot.mjs 进程 + 18022 端口 LISTEN，不匹配 `proot-start-inner.sh` 参数，残留 proot 先 `stop.sh`；`root/diag.sh` 提供完整/quick 两模式；`install.sh` 拷贝列表含 `diag.sh`。
- **v2.0.1/v2.0.2 保留验证**：`proot-start-inner.sh` 前台 `exec sh "$DIR/guardian.sh"`、`guardian.sh` 与 `proot/guardian.sh` sha256 一致（`aff017bf…`）；`bot.mjs` 未改（sha256 `442bf778…`，`node --check` 通过），v2.0.0 的 bot 冒烟测试（无 token/`?token=`/错 header 均 401，正确 header 200）继续有效。
- **未在真机实测的部分（诚实说明）**：云主机是 x86_64 Linux，没有 arm64 Android 运行时/真实 proot；上述 v2.0.3 的 loader 安装/脚本校验是在 Linux 沙盒和文件级验证的，**真机 Android 上 Termux proot 配合 `PROOT_LOADER`/`PROOT_TMP_DIR` 实际能否成功 exec `/usr/bin/env` 还没实测**（Termux 这个方案属官方机制，但不同厂商 SELinux/内核仍可能影响，请按 8.2 验收）；v2.0.2 的进程快照/超时测试也是假 proot/假 bot 模拟的，真机 toybox `ps -A -o PID,ARGS` 输出与耗时仍请按 8.2 验收。

### 8.2 需要你在真机上验收（必测清单，按需求文档 1.4 / 2 节）⚠️

**安装顺序（v2.1.0 全新安装，内置 rootfs）**：装 `ClawBotStandalone-v2.1.0.apk`（与旧版同签名，可直接覆盖安装保留数据）→ 状态页点 **「① 一键安装 root 脚本」** → 点 **「② 安装 rootfs」**（本版 APK 已内置 rootfs v4，无需联网下载，约 84.2MB；会自动校验 sha256 并解压）→ 点一次「启动」，**耐心等 15–45 秒（真机 proot 启动本身约 11–15 秒）不要连续点**。**若手机里还残留旧 rootfs 的 guardian/bot：新版 `start.sh` 在启动时会自动先 `stop.sh` 清理再启动，无需手动杀进程。** 从 v2.0.9 升级且已装 rootfs v4 的用户，只需覆盖安装 + 点一次「① 一键安装 root 脚本」更新脚本即可，不用重装 rootfs；如果 rootfs 还不是 v4（还是 v3/v2），再点「② 安装 rootfs」用 APK 内置 v4 覆盖安装 →「③ 启动」。

1. **启动成功（v2.0.4 已修，继续回归）**：装 v2.1.0 → ①（rootfs 不是 v4 再 ② 安装内置 rootfs）→ ③ 启动并等 15–45 秒；若旧 rootfs 有残留进程，start.log 会先出现 `WARN: 发现旧 rootfs 残留 guardian/bot…` + `OK: stopped` 再 `OK: started`；`start.log` 不应再有 `sh: 0: cannot open …/rootfs/opt/clawbot/app/proot-start-inner.sh: No such file`（也不应有 v2.0.2 的 proot loader ENOENT / Termux tmp warning）；能在 ≤30s 内看到 `OK: started (proot_pid=… guardian=… bot_pid=… port=18022 listening)`，成功弹窗显示「启动成功 ✅ · bot.mjs v2.0.6 · PID …」，状态变「● 运行中 · PID …」；若仍失败，把「查看启动诊断」发回，诊断里应有 `loader : proot-loader=存在 proot-loader32=存在`（若显示缺失说明 ② 没装成功/装的是旧归档）。
1.2. **停止桥接（继续回归）**：桥接运行中点「停止」→ 确认 → 进度「正在停止桥接…（约 4–8 秒）」→ 成功弹「已停止 ✅」；同时确认：状态变「● 未启动」、微信发消息不再回复、锁屏/解锁等 1 分钟不会被自动拉起（开关「自动启动」仍可保持开启，但 userStopped 生效）；再点一次「停止」应很快提示已停止。若弹「停止未完成 ❌」，把弹窗里的 stop.sh 输出/实时进程发给助手（说明仍有残留或 18022 被别的程序占用）。
1.3. **重启桥接（v2.0.9 重点）**：停止状态下点「重启」（或运行中直接点「重启」）→ 进度弹窗「正在重启桥接…（约 15–45 秒）」→ 成功弹 **「重启成功 ✅ · 当前 bot.mjs v2.0.6 · PID … · 桥接在线/已登录启动中/微信未登录」**，状态恢复「● 运行中 · PID …」，微信发消息能回；若 45 秒还没恢复应弹「重启未完成 ❌」+ restart.sh 输出 + 启动诊断；连续快速点两次应被防连点拦住（toast「上一个操作还在进行…」）。
1.4. **自动守护不抢跑（v2.0.7）**：保持「开机/解锁后自动启动桥接」开关开启 → 点「停止」→ 锁屏再解锁，等 >5 分钟 → 状态仍应为「未启动」，微信不回（不会刚停掉又被自动拉起）；再点「启动」或「重启」后恢复，且之后自动守护照常工作。
1.5. **搜索/热点源质量（v2.0.6 起）**：微信里发「最近科技圈有什么趣闻」或「你再搜一下呗 什么都搜一下」→ `bot.log` 应出现 `[search] 普通聊天搜索完成：「热点 科技」热点源 10 条`（或类似），回复里出现 IT之家/爱范儿/少数派/B站热搜的具体标题，**不再**只列新浪科技/央视科技/中国科技网/百度百科等首页与词条；发「帮我搜一下 AI 机器人 翻车」→ `bot.log` 应出现热点源 + `网页搜索 8 条`（或百度网页搜索），回复能提到具体翻车文章；发「最近有什么热点」→ 多源热榜混合；发普通闲聊（如「早上好」）→ 不触发搜索；发「你能联网搜索吗」→ 应回答可以联网搜索。若手机网络下某个源慢/失败会自动跳过或回退网页搜索，仍失败应如实说查不到，不能编造链接。
2. **启动诊断**：点「查看启动诊断」→ 应看到「start.sh 最近一次输出」、进程摘要、config.data（只读）、proot/guardian/bot 进程、18022 端口、start.log 40 行、bot.log 40 行、guardian.log 20 行；可长按复制发回来。
3. **幂等不重复起 proot**：启动成功后锁屏→解锁、等 5 分钟自动兜底 → `sh /data/adb/clawbot/diag.sh quick` 里 `proot=1 guardian=1 bot=1` 不变、start.log 是 `OK: already running`（不再每次多起一个 proot）。
4. **bot 自动拉起**：`su -c "kill $(cat /data/user/0/com.clawbot.standalone/files/rootfs/opt/clawbot/app/bot.pid)"` → 15–20 秒内（guardian 3+12s 循环）状态恢复「● 运行中」/ 微信能回。
5. **重启自启**：重启手机不打开 DSH Go（也没装也没事）→ 等开机 20s+ 后看状态页「上次自动启动」与运行状态，或微信发消息应能回。
6. **获取模型列表**：「API 配置」→ 添加 API → 协议 `openai-completions`、Base URL `https://maas-api.antdigital.com/v1`、填好 Key → 点「获取模型列表」→ 弹窗应列出模型且至少包含 `deepseek-v4.1-flash-1214`；随便勾几个 → 确认合并 → 无默认模型时自动选第一个 → 保存并测试能通。
7. **错误提示**：把 Key 改错一个字符再点「获取模型列表」→ 应弹「API Key 无效或没有权限（HTTP 401）」中文提示，且提示/日志里不出现你的 Key；再随便填个不存在的 Base URL → 应提示「接口地址不对（HTTP 404）：该接口不支持自动获取模型列表，请手动添加」。
8. **手动添加旧流程**：`＋ 添加模型` 填 id/name/contextWindow/maxTokens → 保存 → 测试仍正常；API 列表点「刷新模型（自动拉取 /models）」→ 已有模型保留、新模型追加、toast 报告新增数量。
9. **登录/聊天/定时/搜索**（沿用 v2.0.0 验收）：登录页扫码、退出登录清凭据；微信发消息能回、多轮上下文、`/new`；「立即触发趣事」/定时；守护「停止」后解锁/5 分钟不再自动拉起。
10. **若启动失败**：状态页「查看启动诊断」把内容发给助手；常见原因：root 未永久授权、没点 ① 更新 root 脚本（`diag.sh` 无输出）、没换 rootfs v4（v3 会被 App 标成旧版并拦住）、缺 `proot-loader`（start.sh 报 ERR；诊断 `loader` 行显示缺失）、没装 v2.0.4+ 的 `start.sh`（旧版会报 `sh: cannot open …/files/rootfs/opt/...`，回状态页重新点 ①）、旧自定义 rootfs 下载地址（点「恢复内置默认」再 ②）、proot 被 SELinux/厂商限制（换 Magisk 官方 su / KernelSU 再试）、App 私有目录空间不足。

---

## 9. 回滚与卸载

- **从 v2.0.9 回滚到 v2.0.8**：直接装 `ClawBotStandalone-v2.0.8.apk` 覆盖安装（同 keystore、数据保留；rootfs 同为 v4，不用重下）；v2.0.9 的 root 脚本与 v2.0.8 App 完全兼容。
- **从 v2.0.8 回滚到 v2.0.7**：直接装 `ClawBotStandalone-v2.0.7.apk` 覆盖安装即可（同 keystore、数据保留；rootfs 同为 v4，不用重下）；已装 v2.0.8 的新 `stop.sh`/`start.sh` 与 v2.0.7 App 兼容，可继续使用。
- **从 v2.0.7 回滚到 v2.0.6**：直接装 `ClawBotStandalone-v2.0.6.apk` 覆盖安装即可（同 keystore、数据保留；rootfs 同为 v4，**不用重下 rootfs**）。若已点过 v2.0.7 的「① 一键安装 root 脚本」，留在 `/data/adb/clawbot/` 的新 `stop.sh/restart.sh/install-rootfs.sh` 与 v2.0.6 App 兼容（v2.0.6 的 RootHelper 调 fixed 脚本，仍然能用）；想完全回到旧脚本，可在 v2.0.6 里再点一次「① 一键安装 root 脚本」覆盖回旧版。回滚后只要不把 root 脚本覆盖回旧版，新 `stop.sh` 仍然生效；若在 v2.0.6 里再点一次「①」装回旧 root 脚本，v2.0.6 的「停止关不掉/重启没反应」问题就会回来。
- **从 v2.0.6 回滚到 v2.0.5**：装 `ClawBotStandalone-v2.0.5.apk` 覆盖安装（同 keystore、数据保留）；v2.0.5 的 `RootfsManager` 要求 rootfs v3（manifest `rootfs-24.04-arm64-v3`），当前 v4 rootfs 会被标为旧版——需在 v2.0.5 状态页「更新 rootfs 下载地址 / sha256」填 v3 旧值（URL `https://aka.doubaocdn.com/s/NvSsw83FGB`、sha256 `5b98a4c4ef9b5fa46c19237959521b21e6a28910cc0f96c27070823cdb711ee9`）→ 点② 覆盖安装 v3 rootfs，再点① 装回 v2.0.5 配套 root 脚本/旧 bot。回滚后搜索退回旧 Bing（只出门户/百科的体验会回来）。
- **从 v2.0.5 回滚到 v2.0.4**：直接装 `ClawBotStandalone-v2.0.4.apk` 覆盖安装（同 keystore、数据保留）；但 v2.0.4 的 `RootfsManager` 要求 rootfs v2（manifest `rootfs-24.04-arm64-v2`），当前 rootfs 会被标为旧版——需在 v2.0.4 状态页「更新 rootfs 下载地址 / sha256」填旧值（URL `https://aka.doubaocdn.com/s/RhfQywIbgs`、sha256 `ed192cb76b1f3cd90a70829403cdea291151e850fc8e468043035d22f1a08b4e`）→ 点② 覆盖安装 v2 rootfs，再点① 装回 v2.0.4 的 `start.sh`。回滚后普通聊天不再自动联网搜索。
- **从 v2.0.4 回滚到 v2.0.3**：可直接装 `ClawBotStandalone-v2.0.3.apk` 覆盖安装，但**不推荐**——v2.0.3 的 `start.sh` 仍把宿主路径传给 guest，会复现 `sh: cannot open …/rootfs/opt/...`；回滚后如需启动要回点一次 ① 装回 v2.0.3 的旧 `start.sh` 也仍然起不来，建议直接留在 v2.0.4 或回滚到 v2.0.2+旧 v1 rootfs。
- **从 v2.0.3 回滚到 v2.0.2**：直接装 `ClawBotStandalone-v2.0.2.apk` 覆盖安装（同 keystore、数据保留），但 **v2.0.2 的 start.sh 不认识 `PROOT_LOADER` 环境变量，配 v2 rootfs 会复现真机 ENOENT**——回滚时需同时把 rootfs 换回旧 v1：在 v2.0.2 状态页「更新 rootfs 下载地址 / sha256」填旧值（URL `https://aka.doubaocdn.com/s/RyVmimtwH3`、sha256 `9c12921f59fa9b36e6f241aef76b1300d4d80e07c427dddd3edafe57b55af059`）→ 点② 覆盖安装旧 rootfs（会提示 v1 旧版但 v2.0.2 不校验版本），再点① 装回旧 start.sh。
- **从 v2.0.2 回滚到 v2.0.1**：直接装项目根的 `ClawBotStandalone-v2.0.1.apk` 覆盖安装（同 keystore、数据保留）；root 侧快照版 start/stop/diag 脚本与 v2.0.1 App 兼容（输出格式一致：`OK: started`/`OK: already running`，diag quick 同格式），需配旧 v1 rootfs（同上，若当前已装 v2 rootfs 要换回 v1）；只是 v2.0.1 的 RootHelper 超时较短（start 45s / diag 15s），若真机脚本慢仍可能超时。
- **从 v2.0.3 回滚到 v2.0.0**：直接装项目根的 `ClawBotStandalone-v2.0.0.apk` 即可覆盖安装（同 keystore、数据保留）；但同样**不能配 v2 rootfs**（缺 loader 环境变量会报 `execve("/usr/bin/env")`），需在 v2.0.0 里点「更新 rootfs 下载地址 / sha256」→「恢复内置默认」（内置旧 URL `https://aka.doubaocdn.com/s/tzQ3hqrKn8` + sha `db3c98d5…`）后覆盖安装旧 rootfs。
- **回滚到旧版 v1.0.0**：`wechat-clawbot-console/` 源码 + `ClawBotConsole-v1.0.0.apk` + `README-v1.0.0.md` 都在项目根，直接装旧版 APK 即可（独立版是不同包名，不冲突；旧版仍需 DSH Go）。
  ⚠️ 注意：新旧版**共用 `/data/adb/clawbot/`**（以及 `/data/adb/service.d/wechat-clawbot.sh`）但脚本格式不兼容——装过独立版 root 脚本后旧版的 `env.conf`/`detect-env.sh`/`start.sh` 已被替换清理，旧版 App 的按钮会失效。回滚时：先在独立版点「停止」并卸载独立版 → 打开旧版 ClawBotConsole，重新点一次「安装 root 脚本」+「检测 proot 环境」恢复旧版脚本与 `env.conf` 即可（旧版源码在 `wechat-clawbot-console/root/`）。
- **彻底卸载独立版**：
  1. App 状态页点「停止」，退出 App、卸载 `ClawBot 独立版`；
  2. root 管理器里删 `/data/adb/clawbot/` 和 `/data/adb/service.d/wechat-clawbot.sh`（如果 service.d 脚本还在，重启会尝试调 start.sh 但因 App 已卸载直接失败，建议删掉）；
  3. 其他一切数据都在 App 私有目录（`files/rootfs`、`config.json`、微信登录态 `/root/.openclaw`），卸载即清空，重新装 = 重新扫码。
- **rootfs 更新失败自动回滚**：`install-rootfs.sh` 把旧 `files/rootfs` 改名 `files/rootfs.old`，新目录 `mv` 失败会 `mv` 回旧目录；成功后清理 `.old` 和 `.stage`。

---

## 10. 已知限制与说明

- 仅 **arm64-v8a**；仅 Android 8.0+（minSdk 26）。
- proot 伪 root（`-0`）：rootfs 内看到的 root 是假的，部分需要真 root 权限/内核能力的程序不能跑（本桥接不需要）。
- rootfs 解压需要 App 私有目录可写空间 ≥ 1.2GB（压缩包 85MB + 临时 tar 314MB + 暂存 rootfs 314MB + 旧 rootfs 备份余量）；空间不够会在下载前明确拒绝。
- 普通聊天联网搜索（v2.0.6）：① 消息含搜/查/最新/热点/趣闻/热搜类关键词或「再搜一下/什么都搜一下」时自动搜 1 次（泛热点走热点源，具体问题走百度→Bing 网页搜索）；② 模型可输出 `[SEARCH: 关键词]` 或 `[HOT: 主题]`；**每次生成合计最多 2 次搜索**，最多 10 条结果。模型/接口不支持也不会阻塞（失败就如实说没查到）。
- 热点源为**尽力而为**：百度热搜/头条热榜/B站热搜是公开 JSON 接口，IT之家/爱范儿/少数派是 RSS；某家改版/限流/超时只跳过该源，全部不可用会退回网页搜索。热点榜只有标题，RSS 才有摘要；模型被要求只按参考里的标题/摘要聊，不硬编细节。
- 百度网页搜索解析依赖移动版结果页 DOM（`data-log` 里的 `mu` + `h3` + 摘要），可能被安全验证/改版影响；失败会自动回退 Bing；Bing 结果会自动过滤门户首页/频道目录/百科词条（定义类问句例外）。需要稳定接口请配 Bing Web Search API 或自建 SearXNG。
- 搜索每次定时生成最多 2 次（`SEARCH_MAX_PER_GEN=2`），单次查询词最多 80 字；热点源内存缓存 5 分钟。
- 停止/重启（v2.0.7）：`stop.sh` 通过 `/proc/<pid>/cmdline` 精确匹配并先 TERM 再 KILL，需要 root（`su`）可读 `/proc`；失败时返回 `ERR:` 而不是假成功。重启耗时 = 停止（约 4–8 秒）+ 启动（1–15 秒），App 会再等最多 8 秒确认 18022；若超过 60 秒 `su` 无返回会超时报错。`install-rootfs.sh` 在替换 rootfs 前会强制调用 `stop.sh`，停不干净不会覆盖旧 rootfs。
- 主动消息依赖微信 context token，过期/缺失时需要用户在微信里给 ClawBot 发一句刷新（/send /trigger 报错会提示）。
- `/logout` 会清空 rootfs 内全部 ClawBot 微信登录凭据（单账号无碍）。
- App 不提供 shell 配置自由编辑；`config.data` 只读展示；root 脚本路径/命令全部写死，不接受用户输入拼接。
- 「获取模型列表」依赖服务商实现 `GET {base}/models`：不支持的接口（404/返回非 JSON/空列表）会明确提示改为手动添加；单次最多取 500 个模型；模型名为 id 兜底，contextWindow/maxTokens 拿不到时填 0（表示未知，不限制）。
- 进程匹配默认优先用一次 `ps -A -o PID,ARGS` 快照（纯 shell 解析）；Android 个别机型 toybox 若不支持该参数会自动退 `pgrep -f`（再不行退单次 `/proc` 扫描，仅此情况会慢一些）；诊断输出头「匹配方式=ps/pgrep/proc」可确认。
- v2.1.0 APK 已内置 rootfs v4，默认安装不依赖 CDN 短链；原 CDN 下载源仍保留在 App 里作备用（失效时也不影响内置 APK 的「② 安装 rootfs」）。如果自行重建了新版 rootfs，按 §6.2 构建后仍可用「更新 rootfs 下载地址 / sha256」覆盖或重新打包 APK。
- v2.0.3 起 proot 依赖 App 私有目录里的 `proot-loader` / `proot-loader32` 与可写的 `.proot-tmp`；这三样由「② 下载并安装 rootfs」安装，手动只拷 `rootfs/` 目录不拷顶层 loader 无法启动；`diag.sh` 的 `loader` 行可自检。
- 微信登录/二维码登录沿用 weixin-agent-sdk@0.7.0（与 v1.0/v1.1 相同），本版未改其登录逻辑。

---

## 11. QA 提示词（可复制到微信里发给 ClawBot 测）

- 状态页操作（v2.0.7，不在微信里）：装 v2.0.7 APK → 先点「① 一键安装 root 脚本」→ 在桥接运行中点「停止」→ 应弹「已停止 ✅」且状态变「● 未启动」、微信发消息不回；再点「重启」→ 应弹「重启成功 ✅ · 当前 bot.mjs v2.0.6 · PID …」且微信能回；开着自动启动时停止后锁屏解锁等 1 分钟也不应被自动拉起。
- 普通聊天：`你好呀，介绍一下你自己`（再追问一句看上下文是否生效）
- 清空上下文：`/new` 或 `/reset` → 回复「已开启新对话」
- 普通聊天联网搜索（v2.0.6）：`最近科技圈有什么趣闻` / `最近有什么热点` / `你再搜一下呗 什么都搜一下` → 应直连热点源（`bot.log` 出现 `[search] 普通聊天搜索完成：「热点 科技」热点源 N 条` 或类似），回复引用 IT之家/爱范儿/少数派/B站热搜等具体标题，不再全是门户首页/百科；`帮我搜一下 AI 机器人 翻车` → 应看到热点源 + `网页搜索 N 条`（百度具体文章），回复能说出具体事件；`你能联网搜索吗` → 应回答有内置联网搜索，不再说连不了网；普通闲聊不触发搜索。中文泛化查询若还是拿到门户首页，建议直接用「最近有什么热点/趣闻」触发热点源。
- 自动获取模型列表：API 配置 → 编辑/新增 → 填 `https://maas-api.antdigital.com/v1` + Key →「获取模型列表」→ 至少应看到 `deepseek-v4.1-flash-1214`；故意改错 Key 应中文提示 401。
- 主动消息：状态页「立即触发趣事」/「发测试消息」
