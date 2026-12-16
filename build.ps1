# 纯本地打 APK（Windows 原生）：gradlew :app:assembleRelease
# AGP 托管 aapt2 / javac / d8 / zipalign / apksigner 五步，取代旧 aapt+javac+d8+apksigner 链路。
#
# 与 build.sh 等价的链路，区别是不依赖仓库里的 dl/：
# 直接用本机 Android SDK（build-tools / platforms）与 JDK 17。
# 产物：out\<Name>-<Version>.apk
#
# 用法：
#   .\build.ps1                     # 默认 LilCount 0.38.1
#   .\build.ps1 -Version 0.40.0
#   .\build.ps1 -Name test -Version 0.1 -Keystore <共享 keystore 路径>
#
# 注意：PATH 上的 java 可能是 Java 8（跑不了 AGP 8），本脚本一律用 $Jdk\bin\java.exe（JDK 17）。
# 签名：设置 LILCOUNT_KEYSTORE / LILCOUNT_KS_PASS，或用 -Keystore / -StorePass 传入；
#       两者都不提供时脚本直接报错，仓库内不保存任何密钥或口令。

[CmdletBinding()]
param(
    [string]$Name = "LilCount",
    [string]$Version = "0.38.1",
    [string]$AndroidSdk = $(if ($env:ANDROID_SDK_ROOT) { $env:ANDROID_SDK_ROOT } else { Join-Path $env:LOCALAPPDATA "Android\Sdk" }),
    [string]$Jdk = $(if ($env:JAVA_HOME) { $env:JAVA_HOME } else { "" }),
    [string]$Keystore = $env:LILCOUNT_KEYSTORE,
    [string]$Alias = "lilcount",
    [string]$StorePass = $env:LILCOUNT_KS_PASS
)

$ErrorActionPreference = "Stop"
if ([string]::IsNullOrWhiteSpace($Keystore) -or -not (Test-Path -LiteralPath $Keystore)) {
    throw "找不到 keystore: '$Keystore'`n请用 -Keystore 指定，或设置环境变量 LILCOUNT_KEYSTORE。"
}
if ([string]::IsNullOrWhiteSpace($StorePass)) {
    throw "缺少 keystore 密码：请设置环境变量 LILCOUNT_KS_PASS，或用 -StorePass 传入。"
}
if ([string]::IsNullOrWhiteSpace($Jdk)) {
    throw "缺少 JDK：请设置环境变量 JAVA_HOME，或用 -Jdk 传入。"
}
# 源码与日志都是 UTF-8；Windows 控制台默认 GBK，不设这里中文注释会被当成非法字符
[Console]::OutputEncoding = New-Object System.Text.UTF8Encoding $false
try { chcp 65001 | Out-Null } catch {}
$Root = Split-Path -Parent $MyInvocation.MyCommand.Path
$App = Join-Path $Root "app"
$Out = Join-Path $Root "out"

function Step([string]$n, [string]$msg) { Write-Host "== $n/3 $msg ==" }
function Assert([int]$code, [string]$what) {
    if ($code -ne 0) { throw "$what 失败（exit $code）" }
}

# ---------- 定位工具链 ----------
if (-not (Test-Path $AndroidSdk)) { throw "找不到 Android SDK: $AndroidSdk（用 -AndroidSdk 指定）" }
if (-not (Test-Path $Jdk)) { throw "找不到 JDK: $Jdk（用 -Jdk 指定）" }

# 收尾自检用的 build-tools（aapt / apksigner.jar）；编译面固定 36.0.0 / android-36（app/build.gradle.kts）
$Bt = Get-ChildItem (Join-Path $AndroidSdk "build-tools") -Directory |
    Sort-Object { [version]$_.Name } -Descending | Select-Object -First 1
if (-not $Bt) { throw "缺少 build-tools（sdkmanager `"build-tools;36.0.0`"）" }

$Aapt = Join-Path $Bt.FullName "aapt.exe"
$SignerJar = Join-Path $Bt.FullName "lib\apksigner.jar"
$Java = Join-Path $Jdk "bin\java.exe"

foreach ($t in @($Aapt, $SignerJar, $Java)) {
    if (-not (Test-Path $t)) { throw "缺少工具: $t" }
}

Write-Host "SDK      $($Bt.Name) / android-36"
# 日志会被贴进评审/交接消息；本机路径按 AGENTS.md §10 脱敏
Write-Host "JDK      <jdk>"
Write-Host "KEYSTORE <toolchain>\$(Split-Path -Leaf $Keystore) (alias $Alias)"
Write-Host ""

# ---------- 产物目录 ----------
New-Item -ItemType Directory -Force -Path $Out | Out-Null

# ---------- 1/3 写 local.properties ----------
Step 1 "写 local.properties（sdk.dir）"
# Properties 里反斜杠是转义符，必须用正斜杠；该文件已 gitignore，每次构建重写
$sdkDir = (Resolve-Path $AndroidSdk).Path -replace '\\', '/'
[IO.File]::WriteAllLines((Join-Path $Root "local.properties"), @("sdk.dir=$sdkDir"), (New-Object Text.UTF8Encoding($false)))

# ---------- 2/3 调 Gradle ----------
Step 2 "gradlew :app:assembleRelease"
# JAVA_HOME / 签名变量只在子进程调用期间注入，结束恢复原值（AGENTS.md §4）
$OldJdk = $env:JAVA_HOME; $OldKs = $env:LILCOUNT_KEYSTORE; $OldKsp = $env:LILCOUNT_KS_PASS
try {
    $env:JAVA_HOME = $Jdk
    $env:LILCOUNT_KEYSTORE = $Keystore
    $env:LILCOUNT_KS_PASS = $StorePass
    & "$Root\gradlew.bat" -p $Root :app:assembleRelease --no-daemon --console=plain "-PksAlias=$Alias"
    Assert $LASTEXITCODE "gradle assembleRelease"
} finally {
    $env:JAVA_HOME = $OldJdk
    $env:LILCOUNT_KEYSTORE = $OldKs
    $env:LILCOUNT_KS_PASS = $OldKsp
}

# ---------- 3/3 复制产物 ----------
Step 3 "复制产物"
$Built = Join-Path $App "build\outputs\apk\release\app-release.apk"
if (-not (Test-Path $Built)) { throw "未找到构建产物: $Built" }
$Apk = Join-Path $Out "$Name-$Version.apk"
Copy-Item $Built $Apk -Force

# 自检：签名证书（前 4 行）+ 包名 / 显示名核一眼（aapt dump badging 是纯文本）
& $Java -jar $SignerJar verify --print-certs $Apk | Select-Object -First 4
Assert $LASTEXITCODE "apksigner verify"

$Badging = & $Aapt dump badging $Apk
$pkg = ($Badging | Select-String -Pattern "^package:").Line
$label = ($Badging | Select-String -Pattern "^application-label:").Line
if (-not ($pkg -match "com\.orangefish\.lilcount") -or -not ($label -match "LilCount")) {
    Write-Warning "包名/显示名与预期不符，先查 AndroidManifest.xml / strings.xml"
}
Write-Host $pkg
Write-Host $label

Write-Host ""
Write-Host "OK  <repo>\out\$(Split-Path -Leaf $Apk)  ($([math]::Round((Get-Item $Apk).Length / 1KB)) KB)"
