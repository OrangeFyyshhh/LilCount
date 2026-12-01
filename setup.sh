#!/usr/bin/env bash
# 运行时重建后，一条命令把打包链装回来（JDK + aapt + apksigner）
set -euo pipefail

echo "== 补 man 目录（否则 openjdk 的 dpkg 配置会中断）=="
mkdir -p /usr/share/man/man1
touch /usr/share/man/man1/java.1.gz /usr/share/man/man1/keytool.1.gz

echo "== apt 安装工具链 =="
export DEBIAN_FRONTEND=noninteractive
apt-get update -qq
apt-get install -y -qq openjdk-17-jdk-headless aapt apksigner unzip zip

echo "== 版本 =="
java -version 2>&1 | head -1
javac -version
aapt version

echo "== 检查 build-tools / android.jar 是否还在 =="
ls -1 dl/build-tools_r34.zip dl/platform-34.zip 2>/dev/null || echo "缺下载包，需要重新拉取"
echo "完成。下一步：./build.sh LilCount <版本号>"
