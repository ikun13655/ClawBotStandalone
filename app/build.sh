#!/usr/bin/env bash
# ============================================================================
# ClawBot 独立版 · 纯命令行打包脚本（不依赖 Gradle / Android Studio）
#
# 流程：aapt2 compile → aapt2 link → javac(或 ECJ) → d8 → zip 加 classes.dex
#       → zipalign → apksigner 签名 → dist/ClawBotStandalone-<version>.apk
#
# 需要：
#   - Android SDK：build-tools（aapt2 / d8 / zipalign / apksigner）+ 一个 platforms/android-XX/android.jar
#     自动在 $ANDROID_HOME / $ANDROID_SDK_ROOT / ~/android-sdk / /opt/android-sdk 里找，
#     也可以手动指定：SDK_DIR=/path/to/android-sdk ./build.sh
#   - JDK：java + keytool（必需）；javac（没装 javac 时会自动用 ECJ_JAR 或 ~/.cache/clawbot/ecj.jar）
#     例如 Ubuntu/Debian：sudo apt-get install -y openjdk-17-jdk-headless
#
# 用法：
#   ./build.sh                 # 默认 release 签名（密钥库自动生成在 app/keystore/）
#   ./build.sh --debug         # 用 android debug 密钥库签名
#   ./build.sh --no-sign       # 只产出未签名 aligned APK（dist/*-unsigned.apk）
# 环境变量覆盖：VERSION_NAME / VERSION_CODE / KEYSTORE / KS_PASS / KEY_ALIAS / ECJ_JAR
# ============================================================================
set -euo pipefail

APP_DIR="$(cd "$(dirname "$0")" && pwd)"
cd "$APP_DIR"

VERSION_NAME="${VERSION_NAME:-2.1.1}"
VERSION_CODE="${VERSION_CODE:-13}"
MIN_SDK="${MIN_SDK:-26}"
TARGET_SDK="${TARGET_SDK:-34}"
OUT="$APP_DIR/build"
DIST="$APP_DIR/dist"
SIGN_MODE="release"   # release | debug | none

for a in "$@"; do
  case "$a" in
    --debug) SIGN_MODE="debug" ;;
    --no-sign) SIGN_MODE="none" ;;
    -h|--help) sed -n '2,22p' "$0"; exit 0 ;;
    *) echo "未知参数：$a（可用：--debug / --no-sign）" >&2; exit 2 ;;
  esac
done

say() { printf '\n\033[1;34m==>\033[0m %s\n' "$*"; }
die() { printf '\n\033[1;31m[错误]\033[0m %s\n' "$*" >&2; exit 1; }

# ---------------------------------------------------------------- 找 SDK ----
SDK_DIR="${SDK_DIR:-${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}}"
if [ -z "$SDK_DIR" ] || [ ! -d "$SDK_DIR" ]; then
  for c in "$HOME/android-sdk" "$HOME/Android/Sdk" "/opt/android-sdk" "/usr/local/lib/android/sdk" "/opt/android"; do
    if [ -d "$c" ] && [ -d "$c/build-tools" ]; then SDK_DIR="$c"; break; fi
  done
fi
[ -n "$SDK_DIR" ] && [ -d "$SDK_DIR" ] || die "找不到 Android SDK。请设置 SDK_DIR=/path/to/android-sdk 后重试。"
BT_DIR="$(ls -d "$SDK_DIR"/build-tools/*/ 2>/dev/null | sort -V | tail -1 || true)"
[ -n "$BT_DIR" ] && [ -x "$BT_DIR/aapt2" ] || die "在 $SDK_DIR/build-tools 里找不到 aapt2/d8。请用 sdkmanager 安装 build-tools（如 build-tools;34.0.0）"
AAPT2="$BT_DIR/aapt2"; D8="$BT_DIR/d8"; ZIPALIGN="$BT_DIR/zipalign"; APKSIGNER="$BT_DIR/apksigner"
ANDROID_JAR=""
for j in "$SDK_DIR"/platforms/android-36/android.jar "$SDK_DIR"/platforms/android-35/android.jar "$SDK_DIR"/platforms/android-34/android.jar "$SDK_DIR"/platforms/android-*/android.jar; do
  if [ -f "$j" ]; then ANDROID_JAR="$j"; break; fi
done
[ -n "$ANDROID_JAR" ] || die "在 $SDK_DIR/platforms 里找不到 android.jar。请用 sdkmanager 安装 platforms;android-34（或 35/36）。"

command -v java >/dev/null 2>&1 || die "找不到 java。请安装 JDK（如 sudo apt-get install -y openjdk-17-jdk-headless）。"
command -v keytool >/dev/null 2>&1 || true

JAVAC="$(command -v javac || true)"
ECJ_JAR="${ECJ_JAR:-$HOME/.cache/clawbot/ecj.jar}"
COMPILER="javac"
if [ -z "$JAVAC" ]; then
  COMPILER="ecj"
  if [ ! -f "$ECJ_JAR" ]; then
    say "没找到 javac，自动下载 Eclipse ECJ 编译器到 $ECJ_JAR"
    mkdir -p "$(dirname "$ECJ_JAR")"
    curl -fsSL -o "$ECJ_JAR" "https://repo1.maven.org/maven2/org/eclipse/jdt/ecj/3.33.0/ecj-3.33.0.jar" \
      || die "下载 ECJ 失败。请手动安装 JDK（带 javac）后重试。"
  fi
fi

echo "SDK_DIR      = $SDK_DIR"
echo "build-tools  = $BT_DIR"
echo "android.jar  = $ANDROID_JAR"
echo "编译器        = $COMPILER"
echo "版本          = $VERSION_NAME ($VERSION_CODE)  minSdk=$MIN_SDK targetSdk=$TARGET_SDK"

# ---------------------------------------------------------------- 清理 ------
say "1/7 清理 build 目录"
rm -rf "$OUT"
mkdir -p "$OUT/gen" "$OUT/classes" "$OUT/dex" "$OUT/apk" "$DIST"

# ---------------------------------------------------------------- aapt2 -----
say "2/7 aapt2 compile 资源"
"$AAPT2" compile --dir "$APP_DIR/res" -o "$OUT/res.zip"

say "3/7 aapt2 link（生成 R.java + 资源 APK + assets）"
"$AAPT2" link \
  -o "$OUT/base.apk" \
  -I "$ANDROID_JAR" \
  --manifest "$APP_DIR/AndroidManifest.xml" \
  -R "$OUT/res.zip" \
  --java "$OUT/gen" \
  -A "$APP_DIR/assets" \
  --min-sdk-version "$MIN_SDK" \
  --target-sdk-version "$TARGET_SDK" \
  --version-code "$VERSION_CODE" \
  --version-name "$VERSION_NAME" \
  --auto-add-overlay

# ---------------------------------------------------------------- javac -----
say "4/7 编译 Java 源码"
mkdir -p "$OUT/srcs"
find "$APP_DIR/src" "$OUT/gen" -name '*.java' > "$OUT/sources.txt"
echo "     $(wc -l < "$OUT/sources.txt") 个 java 文件"
if [ "$COMPILER" = "javac" ]; then
  # bootclasspath 要同时带上 build-tools 里的 core-lambda-stubs.jar（提供 LambdaMetafactory，
  # 否则 javac 编译 lambda 会报 "Unable to find method metafactory"）；d8 负责最终脱糖。
  "$JAVAC" -encoding UTF-8 -source 8 -target 8 -Xlint:-options -nowarn \
    -bootclasspath "$ANDROID_JAR:$BT_DIR/core-lambda-stubs.jar" -classpath "$ANDROID_JAR" \
    -d "$OUT/classes" @"$OUT/sources.txt"
else
  # 注意：ECJ 这里不能加 -bootclasspath android.jar（android.jar 里没有 LambdaMetafactory，lambda 会报错）；
  # 让它用当前 JRE 的引导类 + android.jar 做 classpath 就能正常编译（d8 会统一降级到 Android 字节码）。
  java -jar "$ECJ_JAR" -source 8 -target 8 -encoding UTF-8 -nowarn -proc:none \
    -classpath "$ANDROID_JAR" -d "$OUT/classes" @"$OUT/sources.txt"
fi
[ -f "$OUT/classes/com/clawbot/standalone/MainActivity.class" ] || die "编译没有产出 MainActivity.class"
echo "    class 数量：$(find "$OUT/classes" -name '*.class' | wc -l)"

# ---------------------------------------------------------------- d8 --------
say "5/7 d8 转 dex（min-api $MIN_SDK）"
find "$OUT/classes" -name '*.class' > "$OUT/classes.txt"
"$D8" --release --lib "$ANDROID_JAR" --min-api "$MIN_SDK" --output "$OUT/dex" @"$OUT/classes.txt"
ls -la "$OUT/dex"

say "6/7 打包 + zipalign"
cp "$OUT/base.apk" "$OUT/unaligned.apk"
( cd "$OUT/dex" && zip -q -u "$OUT/unaligned.apk" classes.dex )
"$ZIPALIGN" -f 4 "$OUT/unaligned.apk" "$OUT/aligned.apk"

# ---------------------------------------------------------------- 签名 ------
APK_NAME="ClawBotStandalone-v${VERSION_NAME}.apk"
if [ "$SIGN_MODE" = "none" ]; then
  cp "$OUT/aligned.apk" "$DIST/ClawBotStandalone-v${VERSION_NAME}-unsigned.apk"
  say "跳过签名 → $DIST/ClawBotStandalone-v${VERSION_NAME}-unsigned.apk"
  exit 0
fi

if [ "$SIGN_MODE" = "debug" ]; then
  KEYSTORE="${KEYSTORE:-$HOME/.android/debug.keystore}"
  KS_PASS="${KS_PASS:-android}"; KEY_ALIAS="${KEY_ALIAS:-androiddebugkey}"
  KS_KEY_PASS="${KS_KEY_PASS:-android}"
  if [ ! -f "$KEYSTORE" ]; then
    mkdir -p "$(dirname "$KEYSTORE")"
    keytool -genkeypair -keystore "$KEYSTORE" -storepass android -keypass android -alias androiddebugkey \
      -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=Android Debug,O=Android,C=US" >/dev/null
  fi
else
  KEYSTORE="${KEYSTORE:-$APP_DIR/keystore/clawbot-standalone.keystore}"
  KS_KEY_PASS="${KS_KEY_PASS:-${KS_PASS:-}}"
  KEY_ALIAS="${KEY_ALIAS:-clawbot}"
  if [ -z "${KS_PASS:-}" ]; then
    if [ -f "$KEYSTORE" ]; then
      die "检测到已有签名密钥库 $KEYSTORE。请通过环境变量传入口令后重试：KS_PASS='你的口令' ./build.sh"
    fi
    KS_PASS="$(od -An -N16 -tx1 /dev/urandom | tr -d ' \n')"
    KS_KEY_PASS="${KS_KEY_PASS:-$KS_PASS}"
    say "首次打包：将生成自签名密钥库 $KEYSTORE（alias=$KEY_ALIAS）"
    say "随机口令：$KS_PASS（请妥善保存，下次打包用 KS_PASS='$KS_PASS' ./build.sh）"
  fi
  if [ ! -f "$KEYSTORE" ]; then
    mkdir -p "$(dirname "$KEYSTORE")"
    keytool -genkeypair -keystore "$KEYSTORE" -storetype PKCS12 -storepass "$KS_PASS" -keypass "$KS_KEY_PASS" \
      -alias "$KEY_ALIAS" -keyalg RSA -keysize 2048 -validity 10000 \
      -dname "CN=ClawBot Standalone, OU=ClawBot, O=ClawBot, C=CN" >/dev/null
  fi
fi

say "7/7 apksigner 签名 v1+v2+v3"
rm -f "$DIST/$APK_NAME"
"$APKSIGNER" sign \
  --ks "$KEYSTORE" --ks-pass "pass:$KS_PASS" --ks-key-alias "$KEY_ALIAS" --key-pass "pass:$KS_KEY_PASS" \
  --min-sdk-version "$MIN_SDK" \
  --out "$DIST/$APK_NAME" "$OUT/aligned.apk"

say "校验签名"
"$APKSIGNER" verify --verbose --print-certs "$DIST/$APK_NAME" | sed -n '1,12p'

say "校验 APK 信息（aapt2 dump badging）"
"$AAPT2" dump badging "$DIST/$APK_NAME" | sed -n '1,8p'

echo
echo "✅ 打包完成：$DIST/$APK_NAME  ($(du -h "$DIST/$APK_NAME" | cut -f1))"