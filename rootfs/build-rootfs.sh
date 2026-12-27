#!/usr/bin/env bash
# ============================================================================
# ClawBot 独立版 · rootfs 构建脚本（在 x86_64 Linux 主机上运行，不需要 root / 不需要 qemu）
# ----------------------------------------------------------------------------
# 产出（默认写到本脚本同级的 dist/ 目录）：
#   rootfs-arm64-24.04-v4.tar.gz      约 100+ MB，归档顶层：rootfs/  proot  proot-loader  proot-loader32  libtalloc.so.2  libandroid-shmem.so
#   rootfs-arm64-24.04-v4.tar.gz.sha256
#   （v4：更新 bot.mjs v2.0.6 —— 百度+Bing 双引擎 + 热点源直连；v3：普通聊天接入内置 Bing 搜索；v2：新增 proot-loader）
#   （v2：新增 proot-loader / proot-loader32 —— Termux proot 默认 loader 路径 /data/data/com.termux/files/usr/libexec/proot/loader
#     在独立版 App 里不存在，不补 loader 会报 execve("/usr/bin/env"): No such file or directory）
#
# 归档里的 rootfs/ 包含：
#   ubuntu-base-24.04.5-base-arm64（Ubuntu 24.04 LTS 最小根文件系统）
#   /opt/node/                        Node.js v24.22.3 linux-arm64（官方二进制）
#   /opt/clawbot/app/                 bot.mjs(v2.0.6，百度+Bing+热点源) guardian.sh proot-start-inner.sh package.json package-lock.json
#                                     node_modules/（weixin-agent-sdk@0.7.0 + qrcode@1.5.4，纯 JS，无原生模块）
#   /opt/clawbot/manifest.json        版本清单（App 的 RootfsManager 读它判断「rootfs 已就绪」）
#   /etc/resolv.conf /etc/hosts       DNS 兜底（223.5.5.5 / 8.8.8.8 / 1.1.1.1）
#   /root/.clawbot /root/.openclaw    运行期数据目录（700）
# 顶层 proot / proot-loader / proot-loader32 / libtalloc.so.2 / libandroid-shmem.so 来自 Termux 官方 aarch64 包（proot 用 patchelf 把 RUNPATH 改成 $ORIGIN）
#
# 依赖（构建机上要有）：bash curl tar xz sha256sum patchelf ar（或 dpkg-deb）node(>=18) npm
# 用法：
#   ./build-rootfs.sh                # 完整构建
#   ./build-rootfs.sh --embed-apk    # 构建完顺便把 tar.gz 拷到 ../app/assets/（APK 内置 rootfs 的 B 方案）
#   KEEP_WORK=1 ./build-rootfs.sh    # 保留中间目录 /tmp/clawbot-rootfs-build 方便排查
# 可用环境变量覆盖：UBUNTU_URL UBUNTU_SHA256 NODE_VERSION NODE_URL NODE_SHA256 TERMUX_BASE OUT_DIR WORK_DIR
# ============================================================================
set -euo pipefail

HERE="$(cd "$(dirname "$0")" && pwd)"
PROJ="$(cd "$HERE/.." && pwd)"
APP_SRC="$PROJ/proot"
OUT_DIR="${OUT_DIR:-$HERE/dist}"
WORK_DIR="${WORK_DIR:-${TMPDIR:-/tmp}/clawbot-rootfs-build}"
EMBED_APK=0
for a in "$@"; do
  case "$a" in
    --embed-apk) EMBED_APK=1 ;;
    -h|--help) sed -n '2,30p' "$0"; exit 0 ;;
    *) echo "未知参数: $a" >&2; exit 2 ;;
  esac
done

# ------------------------------ 版本与校验值 --------------------------------
UBUNTU_URL="${UBUNTU_URL:-https://mirrors.aliyun.com/ubuntu-cdimage/ubuntu-base/releases/24.04/release/ubuntu-base-24.04.5-base-arm64.tar.gz}"
UBUNTU_SHA256="${UBUNTU_SHA256:-a91d5a93010193712d346d761372b7c9db6dfcf093893161c64ca107f05914f2}"
NODE_VERSION="${NODE_VERSION:-v24.22.3}"
NODE_URL="${NODE_URL:-https://nodejs.org/dist/${NODE_VERSION}/node-${NODE_VERSION}-linux-arm64.tar.xz}"
NODE_URL_FALLBACK="https://npmmirror.com/mirrors/node/${NODE_VERSION}/node-${NODE_VERSION}-linux-arm64.tar.xz"
NODE_SHASUMS_URL="https://nodejs.org/dist/${NODE_VERSION}/SHASUMS256.txt"
NODE_SHASUMS_FALLBACK="https://npmmirror.com/mirrors/node/${NODE_VERSION}/SHASUMS256.txt"
NODE_SHA256="${NODE_SHA256:-}"   # 留空则从 SHASUMS256.txt 里查

TERMUX_BASE="${TERMUX_BASE:-https://mirrors.ustc.edu.cn/termux/apt/termux-main}"
PROOT_PATH="pool/main/p/proot/proot_5.1.107.105_aarch64.deb"
PROOT_SHA256="da329490a50b9708d3be17357013cb3cd1c20b84c1849b51d437cb19ea2b1439"
TALLOC_PATH="pool/main/libt/libtalloc/libtalloc_2.6.0_aarch64.deb"
TALLOC_SHA256="9e1a28ccd53d96cf3f45ee51275f006f642cada4ee551dc38a1a96d4978d753d"
SHMEM_PATH="pool/main/liba/libandroid-shmem/libandroid-shmem_0.7_aarch64.deb"
SHMEM_SHA256="0da3a24d558b93c92bcf8d611e0826a99ff96e396b148e6cdf33b47c47c57ff6"

ROOTFS_VERSION="rootfs-24.04-arm64-v4"
ARCHIVE_NAME="rootfs-arm64-24.04-v4.tar.gz"
BOT_VERSION="$(sed -n 's/^const VERSION = "\([^"]*\)".*/\1/p' "$APP_SRC/bot.mjs" | head -1)"
[ -n "$BOT_VERSION" ] || { echo "ERR: 读不到 bot.mjs 的 VERSION" >&2; exit 1; }

UA="ClawBotRootfsBuilder/1.0"
say() { printf '\033[1;36m[rootfs]\033[0m %s\n' "$*"; }
die() { printf '\033[1;31m[ERR]\033[0m %s\n' "$*" >&2; exit 1; }
need() { command -v "$1" >/dev/null 2>&1 || die "缺少命令：$1（$2）"; }
need curl "apt install curl"; need tar "apt install tar"; need xz "apt install xz-utils"; need sha256sum "coreutils"; need patchelf "apt install patchelf（用来把 proot 的 RUNPATH 改成 \$ORIGIN）"
if ! command -v ar >/dev/null 2>&1 && ! command -v dpkg-deb >/dev/null 2>&1; then die "缺少 ar 或 dpkg-deb（apt install binutils 或 dpkg）"; fi
NODE_HOST="${NODE_HOST:-$(command -v node || true)}"
[ -n "$NODE_HOST" ] || die "缺少宿主机 node（>=18，用来跑 npm ci 产出 node_modules）"
[ -x "$(command -v npm || true)" ] || die "缺少宿主机 npm"

fetch() { # fetch <url> <out> [fallback_url]
  local url="$1" out="$2" fb="${3:-}"
  if [ -s "$out" ]; then return 0; fi
  mkdir -p "$(dirname "$out")"
  say "下载 $(basename "$out") ..."
  if ! curl -fL --retry 3 --retry-delay 2 --connect-timeout 20 -A "$UA" -o "$out.part" "$url"; then
    if [ -n "$fb" ]; then say "主源失败，改试备用源 $fb"; curl -fL --retry 3 --retry-delay 2 --connect-timeout 20 -A "$UA" -o "$out.part" "$fb" || die "下载失败：$url"; else die "下载失败：$url"; fi
  fi
  mv -f "$out.part" "$out"
}
verify_sha() { # verify_sha <file> <expected> <label>
  local got; got="$(sha256sum "$1" | awk '{print $1}')"
  [ "$got" = "$2" ] || die "$3 sha256 校验失败！期望 $2 实际 $got"
  say "sha256 OK: $3 ($(du -h "$1" | cut -f1))"
}

mkdir -p "$WORK_DIR/dl" "$OUT_DIR"
DL="$WORK_DIR/dl"

# 1) 资源下载 + 校验 ----------------------------------------------------------
UBUNTU_TGZ="$DL/ubuntu-base-24.04.5-base-arm64.tar.gz"
fetch "$UBUNTU_URL" "$UBUNTU_TGZ"
verify_sha "$UBUNTU_TGZ" "$UBUNTU_SHA256" "ubuntu-base-24.04.5-base-arm64"

NODE_TXZ="$DL/node-${NODE_VERSION}-linux-arm64.tar.xz"
fetch "$NODE_URL" "$NODE_TXZ" "$NODE_URL_FALLBACK"
if [ -z "$NODE_SHA256" ]; then
  SHASUMS="$DL/SHASUMS256-${NODE_VERSION}.txt"
  fetch "$NODE_SHASUMS_URL" "$SHASUMS" "$NODE_SHASUMS_FALLBACK"
  NODE_SHA256="$(awk -v f="node-${NODE_VERSION}-linux-arm64.tar.xz" '$2==f {print $1}' "$SHASUMS" | head -1)"
  [ -n "$NODE_SHA256" ] || die "SHASUMS256.txt 里没找到 node-${NODE_VERSION}-linux-arm64.tar.xz 的校验值"
fi
verify_sha "$NODE_TXZ" "$NODE_SHA256" "node-${NODE_VERSION}-linux-arm64"

fetch "$TERMUX_BASE/$PROOT_PATH" "$DL/proot.deb"; verify_sha "$DL/proot.deb" "$PROOT_SHA256" "proot deb"
fetch "$TERMUX_BASE/$TALLOC_PATH" "$DL/libtalloc.deb"; verify_sha "$DL/libtalloc.deb" "$TALLOC_SHA256" "libtalloc deb"
fetch "$TERMUX_BASE/$SHMEM_PATH" "$DL/libandroid-shmem.deb"; verify_sha "$DL/libandroid-shmem.deb" "$SHMEM_SHA256" "libandroid-shmem deb"

# 2) 解 deb（Termux 包内部路径是 /data/data/com.termux/files/usr/...）----------------
extract_deb() { # extract_deb <deb> <outdir>
  local deb="$1" out="$2"
  rm -rf "$out"; mkdir -p "$out"
  if command -v dpkg-deb >/dev/null 2>&1; then
    dpkg-deb -x "$deb" "$out"
  else
    local tmp; tmp="$(mktemp -d)"
    ( cd "$tmp" && ar x "$deb" && tar -xf data.tar.xz -C "$out" )
    rm -rf "$tmp"
  fi
}
TX="data/data/com.termux/files/usr"
extract_deb "$DL/proot.deb" "$WORK_DIR/ex_proot"
extract_deb "$DL/libtalloc.deb" "$WORK_DIR/ex_talloc"
extract_deb "$DL/libandroid-shmem.deb" "$WORK_DIR/ex_shmem"
PROOT_BIN="$WORK_DIR/ex_proot/$TX/bin/proot"
PROOT_LOADER_BIN="$WORK_DIR/ex_proot/$TX/libexec/proot/loader"
PROOT_LOADER32_BIN="$WORK_DIR/ex_proot/$TX/libexec/proot/loader32"
TALLOC_SO="$(find "$WORK_DIR/ex_talloc/$TX/lib" -name 'libtalloc.so.2*' -type f | head -1)"
SHMEM_SO="$(find "$WORK_DIR/ex_shmem/$TX/lib" -name 'libandroid-shmem.so*' -type f | head -1)"
[ -f "$PROOT_BIN" ] || die "proot.deb 里没找到 bin/proot"
[ -f "$PROOT_LOADER_BIN" ] || die "proot.deb 里没找到 libexec/proot/loader"
[ -f "$PROOT_LOADER32_BIN" ] || die "proot.deb 里没找到 libexec/proot/loader32"
[ -n "$TALLOC_SO" ] && [ -f "$TALLOC_SO" ] || die "libtalloc.deb 里没找到 libtalloc.so.2"
[ -n "$SHMEM_SO" ] && [ -f "$SHMEM_SO" ] || die "libandroid-shmem.deb 里没找到 libandroid-shmem.so"

# 3) 拼 stage -----------------------------------------------------------------
STAGE="$WORK_DIR/stage"
rm -rf "$STAGE"; mkdir -p "$STAGE/rootfs"

say "解压 Ubuntu base -> stage/rootfs"
tar -xzf "$UBUNTU_TGZ" -C "$STAGE/rootfs"

say "解压 Node ${NODE_VERSION} -> stage/rootfs/opt/node"
mkdir -p "$STAGE/rootfs/opt/node"
tar -xJf "$NODE_TXZ" -C "$STAGE/rootfs/opt/node" --strip-components=1
[ -x "$STAGE/rootfs/opt/node/bin/node" ] || die "Node 解压后没有 bin/node"
"$STAGE/rootfs/opt/node/bin/node" --version 2>/dev/null || true  # x86 主机跑不了 arm64 二进制，失败无所谓

say "拷贝 bot 运行时代码 -> stage/rootfs/opt/clawbot/app"
APP_DST="$STAGE/rootfs/opt/clawbot/app"
mkdir -p "$APP_DST"
for f in bot.mjs guardian.sh proot-start-inner.sh package.json package-lock.json .npmrc; do
  [ -f "$APP_SRC/$f" ] || die "缺少源文件 $APP_SRC/$f"
  cp -f "$APP_SRC/$f" "$APP_DST/$f"
done
chmod 755 "$APP_DST/bot.mjs" "$APP_DST/guardian.sh" "$APP_DST/proot-start-inner.sh"

# 4) 在宿主机跑 npm ci（两依赖都是纯 JS；--ignore-scripts 不跑安装脚本；bin-links=false 来自 .npmrc）-------
say "npm ci（weixin-agent-sdk + qrcode，纯 JS）..."
HOST_NODE_DIR="$(dirname "$NODE_HOST")"
( cd "$APP_DST" && rm -rf node_modules && PATH="$HOST_NODE_DIR:$PATH" \
    npm_config_cache="$WORK_DIR/npm-cache" npm_config_audit=false npm_config_fund=false \
    npm ci --omit=dev --ignore-scripts --no-audit --no-fund ) || die "npm ci 失败"
NATIVE_MODS="$(find "$APP_DST/node_modules" -name '*.node' -o -name 'binding.gyp' 2>/dev/null | head -5 || true)"
[ -z "$NATIVE_MODS" ] || die "node_modules 里出现原生模块，x86 主机产出的不能直接放进 arm64 rootfs：$NATIVE_MODS"
[ -f "$APP_DST/node_modules/weixin-agent-sdk/package.json" ] || die "node_modules 缺少 weixin-agent-sdk"
[ -f "$APP_DST/node_modules/qrcode/package.json" ] || die "node_modules 缺少 qrcode"

# 5) proot 二进制 + 依赖库 ----------------------------------------------------
say "准备 proot 二进制（patchelf RUNPATH=\$ORIGIN）"
cp -f "$PROOT_BIN" "$STAGE/proot"
patchelf --set-rpath '$ORIGIN' "$STAGE/proot"
chmod 755 "$STAGE/proot"
cp -f "$PROOT_LOADER_BIN" "$STAGE/proot-loader"
cp -f "$PROOT_LOADER32_BIN" "$STAGE/proot-loader32"
chmod 755 "$STAGE/proot-loader" "$STAGE/proot-loader32"
cp -f "$TALLOC_SO" "$STAGE/libtalloc.so.2"
cp -f "$SHMEM_SO" "$STAGE/libandroid-shmem.so"
chmod 644 "$STAGE/libtalloc.so.2" "$STAGE/libandroid-shmem.so"
# 自检：interpreter 必须是 Android 的 linker64，RUNPATH 必须是 $ORIGIN
INTERP="$(patchelf --print-interpreter "$STAGE/proot" 2>/dev/null || true)"
case "$INTERP" in */linker64*) : ;; *) die "proot 的 ELF interpreter 异常：$INTERP" ;; esac
RP="$(patchelf --print-rpath "$STAGE/proot" 2>/dev/null || true)"
[ "$RP" = '$ORIGIN' ] || die "patchelf 设置 RUNPATH 失败：$RP"
NEEDED="$(patchelf --print-needed "$STAGE/proot" | tr '\n' ' ')"
say "proot interpreter=$INTERP needed=$NEEDED rpath=$RP"
# 自检：loader 必须存在且 proot 支持 PROOT_LOADER 环境变量（缺失会导致 execve("/usr/bin/env") ENOENT）
[ -s "$STAGE/proot-loader" ] || die "proot-loader 为空"
[ -s "$STAGE/proot-loader32" ] || die "proot-loader32 为空"
strings "$STAGE/proot" | grep 'PROOT_LOADER' >/dev/null || die "proot 二进制里没有 PROOT_LOADER 环境变量支持"
strings "$STAGE/proot" | grep 'PROOT_TMP_DIR' >/dev/null || die "proot 二进制里没有 PROOT_TMP_DIR 环境变量支持"

# 6) rootfs 内的系统文件 / 目录 / 清单 ---------------------------------------
say "写 resolv.conf / hosts / manifest / 目录"
mkdir -p "$STAGE/rootfs/etc" "$STAGE/rootfs/root/.clawbot" "$STAGE/rootfs/root/.openclaw" "$STAGE/rootfs/opt/clawbot"
cat > "$STAGE/rootfs/etc/resolv.conf" <<'RESOLV'
nameserver 223.5.5.5
nameserver 8.8.8.8
nameserver 1.1.1.1
RESOLV
cat > "$STAGE/rootfs/etc/hosts" <<'HOSTS'
127.0.0.1 localhost
::1 localhost ip6-localhost ip6-loopback
HOSTS
chmod 644 "$STAGE/rootfs/etc/resolv.conf" "$STAGE/rootfs/etc/hosts"
chmod 700 "$STAGE/rootfs/root/.clawbot" "$STAGE/rootfs/root/.openclaw"
BUILT_AT="$(date -u '+%Y-%m-%dT%H:%M:%SZ')"
cat > "$STAGE/rootfs/opt/clawbot/manifest.json" <<MANIFEST
{
  "schema": 1,
  "version": "${ROOTFS_VERSION}",
  "builtAt": "${BUILT_AT}",
  "arch": "aarch64",
  "ubuntu": "24.04.5",
  "node": "${NODE_VERSION}",
  "bot": "${BOT_VERSION}",
  "sdk": "weixin-agent-sdk@0.7.0",
  "qrcode": "qrcode@1.5.4",
  "layout": {
    "app": "/opt/clawbot/app",
    "node": "/opt/node/bin/node",
    "config": "/root/.clawbot/config.json"
  }
}
MANIFEST
# rootfs 里放一份简短的版本说明（排错用）
cat > "$STAGE/rootfs/opt/clawbot/README.txt" <<TXT
ClawBot 独立版 rootfs ${ROOTFS_VERSION}
builtAt: ${BUILT_AT}
node: ${NODE_VERSION} (linux-arm64)
bot: ${BOT_VERSION}
app dir: /opt/clawbot/app （bot.mjs / guardian.sh / proot-start-inner.sh / node_modules）
config: /root/.clawbot/config.json
TXT

# 7) 打包 ---------------------------------------------------------------------
mkdir -p "$OUT_DIR"
OUT="$OUT_DIR/$ARCHIVE_NAME"
say "打包 $OUT ..."
rm -f "$OUT" "$OUT.sha256"
# --owner=0 --group=0 --numeric-owner：不管构建机是不是 root，归档里的属主都记成 0:0（装到手机后由 install-rootfs.sh chown 给 App uid）
tar --owner=0 --group=0 --numeric-owner -czf "$OUT" -C "$STAGE" rootfs proot proot-loader proot-loader32 libtalloc.so.2 libandroid-shmem.so
( cd "$OUT_DIR" && sha256sum "$ARCHIVE_NAME" > "$ARCHIVE_NAME.sha256" )
SHA="$(awk '{print $1}' "$OUT.sha256")"
SIZE_B="$(stat -c '%s' "$OUT")"
say "完成：$OUT"
say "大小：$(du -h "$OUT" | cut -f1)（${SIZE_B} 字节）"
say "sha256：$SHA"
say "清单：$OUT.sha256"
echo "---- 归档顶层 ----"
tar -tzf "$OUT" | awk -F/ '{print $1}' | sort -u | head -20

if [ "$EMBED_APK" = "1" ]; then
  cp -f "$OUT" "$PROJ/app/assets/$ARCHIVE_NAME"
  say "已拷贝到 app/assets/$ARCHIVE_NAME（B 方案：打进 APK 内置，首次启动无需联网下载）"
fi

if [ "${KEEP_WORK:-0}" != "1" ]; then
  rm -rf "$WORK_DIR"
else
  say "保留中间目录：$WORK_DIR"
fi