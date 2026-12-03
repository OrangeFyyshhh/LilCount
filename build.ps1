# 纯本地打 APK（Windows 原生）：aapt + javac + d8 + zipalign + apksigner
#
# 与 build.sh 等价的链路，区别是不依赖仓库里的 dl/：
# 直接用本机 Android SDK（build-tools / platforms）与 JDK 17。
# 产物：out\<Name>-<Version>.apk
#
# 用法：
#   .\build.ps1                     # 默认 LilCount 0.38.1
#   .\build.ps1 -Version 0.38.1
#   .\build.ps1 -Name test -Version 0.1 -Keystore <共享 keystore 路径>
#
# 注意：PATH 上的 java 可能是 Java 8（跑不了 d8.jar），本脚本一律用 $Jdk\bin\java.exe。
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

function Step([string]$n, [string]$msg) { Write-Host "== $n/6 $msg ==" }
function Assert([int]$code, [string]$what) {
    if ($code -ne 0) { throw "$what 失败（exit $code）" }
}

# ---------- 定位工具链 ----------
if (-not (Test-Path $AndroidSdk)) { throw "找不到 Android SDK: $AndroidSdk（用 -AndroidSdk 指定）" }
if (-not (Test-Path $Jdk)) { throw "找不到 JDK: $Jdk（用 -Jdk 指定）" }

$Bt = Get-ChildItem (Join-Path $AndroidSdk "build-tools") -Directory |
    Sort-Object { [version]$_.Name } -Descending | Select-Object -First 1
if (-not $Bt) { throw "缺少 build-tools（sdkmanager `"build-tools;36.0.0`"）" }

$Manifest = Join-Path $App "AndroidManifest.xml"

# platform 优先用与 targetSdkVersion 对应的那份；没有才退到最新（编译面高过 targetSdk 容易误用新 API）
$TargetSdk = $null
if ((Get-Content $Manifest -Raw) -match 'targetSdkVersion="(\d+)"') { $TargetSdk = [int]$Matches[1] }
$WantPlat = if ($TargetSdk) { Join-Path (Join-Path $AndroidSdk "platforms") "android-$TargetSdk" } else { $null }
if ($WantPlat -and (Test-Path $WantPlat)) {
    $Plat = Get-Item $WantPlat
} else {
    $Plat = Get-ChildItem (Join-Path $AndroidSdk "platforms") -Directory |
        Sort-Object { [int]($_.Name -replace '\D', '') } -Descending | Select-Object -First 1
    if ($TargetSdk) {
        Write-Warning "没有 platforms\android-$TargetSdk，改用 $($Plat.Name) 编译（注意别用 targetSdk $TargetSdk 之后才有的 API）"
    }
}
if (-not $Plat) { throw "缺少 platforms（sdkmanager `"platforms;android-34`"）" }

$Aapt = Join-Path $Bt.FullName "aapt.exe"
$ZipAlign = Join-Path $Bt.FullName "zipalign.exe"
$D8Jar = Join-Path $Bt.FullName "lib\d8.jar"
$SignerJar = Join-Path $Bt.FullName "lib\apksigner.jar"
$AndroidJar = Join-Path $Plat.FullName "android.jar"
$Java = Join-Path $Jdk "bin\java.exe"
$Javac = Join-Path $Jdk "bin\javac.exe"
$Keytool = Join-Path $Jdk "bin\keytool.exe"

foreach ($t in @($Aapt, $ZipAlign, $D8Jar, $SignerJar, $AndroidJar, $Java, $Javac, $Keytool)) {
    if (-not (Test-Path $t)) { throw "缺少工具: $t" }
}

Write-Host "SDK      $($Bt.Name) / $($Plat.Name)"
# 日志会被贴进评审/交接消息；本机路径按 AGENTS.md §10 脱敏
Write-Host "JDK      <jdk>"
Write-Host "KEYSTORE <toolchain>\$(Split-Path -Leaf $Keystore) (alias $Alias)"
Write-Host ""

# ---------- 清理 ----------
New-Item -ItemType Directory -Force -Path $Out | Out-Null
foreach ($d in @("classes", "dex", "gen")) {
    $p = Join-Path $Out $d
    if (Test-Path $p) { Remove-Item -Recurse -Force $p }
    New-Item -ItemType Directory -Force -Path $p | Out-Null
}
foreach ($f in @("base.apk", "aligned.apk")) {
    $p = Join-Path $Out $f
    if (Test-Path $p) { Remove-Item -Force $p }
}

$Gen = Join-Path $Out "gen"
$Classes = Join-Path $Out "classes"
$Dex = Join-Path $Out "dex"

# ---------- 0/6 生成 R.java ----------
Step 0 "生成 R.java"
& $Aapt package -f -m `
    -J $Gen `
    -M $Manifest `
    -S (Join-Path $App "res") `
    -I $AndroidJar
Assert $LASTEXITCODE "aapt -m"

# ---------- 1/6 javac ----------
Step 1 "javac"
$Sources = @(Get-ChildItem (Join-Path $App "src"), $Gen -Recurse -Filter *.java |
    ForEach-Object { $_.FullName })
$JavacArgs = @(
    "-encoding", "UTF-8",
    "-J-Duser.language=en", "-J-Duser.country=US",
    "-nowarn", "-source", "8", "-target", "8",
    "-bootclasspath", $AndroidJar, "-d", $Classes
) + $Sources
& $Javac @JavacArgs
Assert $LASTEXITCODE "javac"

# ---------- 2/6 d8 -> classes.dex ----------
Step 2 "d8 -> classes.dex"
$ClassFiles = @(Get-ChildItem $Classes -Recurse -Filter *.class | ForEach-Object { $_.FullName })
& $Java -cp $D8Jar com.android.tools.r8.D8 --release --min-api 24 --lib $AndroidJar `
    --output $Dex @ClassFiles
Assert $LASTEXITCODE "d8"

# ---------- 3/6 aapt package ----------
Step 3 "aapt package（含 assets）"
$BaseApk = Join-Path $Out "base.apk"
& $Aapt package -f `
    -M $Manifest `
    -S (Join-Path $App "res") `
    -A (Join-Path $App "assets") `
    -I $AndroidJar `
    -F $BaseApk
Assert $LASTEXITCODE "aapt package"

# ---------- 4/6 塞入 classes.dex ----------
Step 4 "塞入 classes.dex"
Copy-Item (Join-Path $Dex "classes.dex") (Join-Path $Out "classes.dex") -Force
Push-Location $Out
try {
    & $Aapt add -f "base.apk" "classes.dex" | Out-Null
    Assert $LASTEXITCODE "aapt add"
} finally { Pop-Location }

# ---------- 5/6 对齐 ----------
Step 5 "对齐（4 字节）"
$Aligned = Join-Path $Out "aligned.apk"
& $ZipAlign -f 4 $BaseApk $Aligned
Assert $LASTEXITCODE "zipalign"

# ---------- 6/6 签名 ----------
Step 6 "签名"
$KsDir = Split-Path -Parent $Keystore
if (-not (Test-Path $KsDir)) { New-Item -ItemType Directory -Force -Path $KsDir | Out-Null }

# 密钥库/别名不存在就补一个（不重建整个密钥库，避免新旧签名身份混淆）
    & $Keytool -list -keystore $Keystore -storepass $StorePass -alias $Alias *> $null
if ($LASTEXITCODE -ne 0) {
    Write-Host "  生成密钥库别名 $Alias"
    & $Keytool -genkeypair -keystore $Keystore -alias $Alias -storepass $StorePass `
        -keypass $StorePass -dname "CN=LilCount Release, OU=Mobile, O=LilCount, C=CN" `
        -keyalg RSA -keysize 2048 -validity 10000 *> $null
    Assert $LASTEXITCODE "keytool -genkeypair"
}

$Apk = Join-Path $Out "$Name-$Version.apk"
& $Java -jar $SignerJar sign `
    --ks $Keystore --ks-key-alias $Alias `
    --ks-pass "pass:$StorePass" --key-pass "pass:$StorePass" `
    --min-sdk-version 24 --v1-signing-enabled true --v2-signing-enabled true `
    --out $Apk $Aligned
Assert $LASTEXITCODE "apksigner sign"

& $Java -jar $SignerJar verify --print-certs $Apk | Select-Object -First 4
Assert $LASTEXITCODE "apksigner verify"

# 自检：包名 / 显示名核一眼（aapt 1 的 dump badging 是纯文本）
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
