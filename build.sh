#!/usr/bin/env bash
# 纯本地打包 APK：aapt(arm64) + javac + d8(Java) + apksigner(arm64)
set -euo pipefail

ROOT="$(cd "$(dirname "$0")" && pwd)"
APP="$ROOT/app"
OUT="$ROOT/out"
BT="$(echo "$ROOT"/dl/bt/*)"
ANDROID_JAR="$(ls "$ROOT"/dl/plat/*/android.jar | head -1)"
NAME="${1:-LilCount}"
VERSION="${2:-0.1}"

rm -rf "$OUT/classes" "$OUT/dex" "$OUT/gen" "$OUT/base.apk" "$OUT/aligned.apk"
mkdir -p "$OUT/classes" "$OUT/dex" "$OUT/gen"

echo "== 0/6 生成 R.java =="
aapt package -f -m \
  -J "$OUT/gen" \
  -M "$APP/AndroidManifest.xml" \
  -S "$APP/res" \
  -I "$ANDROID_JAR"

echo "== 1/6 javac =="
javac -nowarn -source 8 -target 8 -bootclasspath "$ANDROID_JAR" \
  -d "$OUT/classes" $(find "$APP/src" "$OUT/gen" -name '*.java')

echo "== 2/6 d8 -> classes.dex =="
java -cp "$BT/lib/d8.jar" com.android.tools.r8.D8 \
  --release --min-api 24 --lib "$ANDROID_JAR" \
  --output "$OUT/dex" $(find "$OUT/classes" -name '*.class')

echo "== 3/6 aapt package =="
aapt package -f \
  -M "$APP/AndroidManifest.xml" \
  -S "$APP/res" \
  -A "$APP/assets" \
  -I "$ANDROID_JAR" \
  -F "$OUT/base.apk"

echo "== 4/6 塞入 classes.dex =="
cp "$OUT"/dex/classes.dex "$OUT/classes.dex"
(cd "$OUT" && aapt add -f base.apk classes.dex >/dev/null)

echo "== 5/6 对齐 =="
python3 "$ROOT/tools/zipalign.py" "$OUT/base.apk" "$OUT/aligned.apk"

echo "== 6/6 签名 =="
# 签名 keystore 必须放在仓库外：用 KS 指向共享的一份，KSPASS 传入口令；
# 仓库内不保存任何密钥或口令。
KS="${KS:-}"
KSPASS="${KSPASS:-}"
ALIAS="lilcount"
if [ -z "$KS" ] || [ ! -f "$KS" ]; then
  echo "缺少 keystore：请设置 KS=<共享 keystore 路径>" >&2
  exit 1
fi
if [ -z "$KSPASS" ]; then
  echo "缺少 keystore 口令：请设置 KSPASS=<口令>" >&2
  exit 1
fi
# 旧机器上可能还留着别名 chishen 的 debug.keystore：缺 lilcount 别名就补一个，不重建整个密钥库
if ! keytool -list -keystore "$KS" -storepass "$KSPASS" -alias "$ALIAS" >/dev/null 2>&1; then
  keytool -genkeypair -keystore "$KS" -alias "$ALIAS" -storepass "$KSPASS" \
    -keypass "$KSPASS" -dname "CN=LilCount Release, OU=Mobile, O=LilCount, C=CN" \
    -keyalg RSA -keysize 2048 -validity 10000 >/dev/null 2>&1
fi
apksigner sign \
  --ks "$KS" --ks-key-alias "$ALIAS" \
  --ks-pass "pass:$KSPASS" --key-pass "pass:$KSPASS" \
  --min-sdk-version 24 --v1-signing-enabled true --v2-signing-enabled true \
  --out "$OUT/$NAME-$VERSION.apk" "$OUT/aligned.apk"

apksigner verify --print-certs "$OUT/$NAME-$VERSION.apk" | head -5
ls -lh "$OUT/$NAME-$VERSION.apk"
