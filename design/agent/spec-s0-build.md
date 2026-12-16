# S0 · Gradle + Kotlin + AGP 骨架（复刻 0.40 等价功能）

> 阶段：S1 设计（Codex） · 任务 `agent-001/w1` · 日期 2026-12-15
> 唯一需求源：`PROJECT.md §12.1`（形态与工程）、`§12.11`（S0 定义）、`§12.13`（已拍板）。
> 本 spec 是 S2 实现的唯一依据；`app/**`、`build.ps1`、`AGENTS.md`、`PROJECT.md` 均由 pi 在 S2 改。

## 0. 边界（硬约束）

1. **唯一构建入口仍是 `build.ps1`**：参数、输出名（`out/LilCount-<ver>.apk`）、收尾自检保留；内部改为调 Gradle（§6）。
2. **`-Version` 语义不变**：只决定输出文件名。版本号唯一来源仍是 `app/AndroidManifest.xml`（`AGENTS.md §5`）。
3. **`app/assets/**`、`app/src/**`、`app/res/**` 一个字节不改**。只改 `app/AndroidManifest.xml` 两处（§5）。
4. 不换包名、不换签名 key、不改 `versionCode`/`versionName`（仍 42 / 0.40.0）。
5. **S0 不保留旧链路**（理由见 §6.4）：`aapt → javac → d8 → apksigner` 从 `build.ps1` 移除，只存在于 0.40.0 的提交里；回退靠 git（§11）。
6. 不做：AndroidX / Compose / R8 规则 / 单元测试框架 / CI / 多渠道 / 数据迁移（localStorage 键一个不动）。
7. 零第三方运行时依赖（§3.4）；不写任何 `.kt`（Kotlin 只挂插件与编译器对齐，S0 不产 Kotlin 源）。

## 1. 入口与产物

- 入口：`.\build.ps1 -Version 0.40.0`（keystore 走 `LILCOUNT_KEYSTORE` / `LILCOUNT_KS_PASS`，与今天一致）。
- 产物：`out/LilCount-0.40.0.apk`。
- APK 字节与 0.40.0 必然不同（打包器不同），**等价只看**：包名、显示名、versionCode/versionName、签名证书 SHA-256、真机行为（§9）。
- 签名基线（已在本机 0.40.0 正式包上核对）：证书 SHA-256 = `255f63d8c75e579c6c23258b86f475b636aae192449ad1abff8363f328033d28`。不等 = 换 key = 直接判失败。

## 2. 目录结构（最小改动版）

**不搬源码**。用 `sourceSets` 把既有目录接进 AGP，路径与所有权（`AGENTS.md §7`）不变。

```
<repo>/
  settings.gradle.kts          # 新增：pluginManagement / dependencyResolutionManagement / include(":app")
  build.gradle.kts             # 新增：插件版本（apply false）
  gradle.properties            # 新增：jvmargs + 关 Kotlin 默认 stdlib
  gradlew / gradlew.bat        # 新增：wrapper 脚本
  gradle/wrapper/…             # 新增：gradle-wrapper.properties + gradle-wrapper.jar（Q11）
  local.properties             # 本机生成，已 gitignore（sdk.dir，由 build.ps1 写）
  build.ps1                    # 改：保留参数与自检，内部改为调 gradlew（§6）
  .gitignore                   # 改：追加 `.gradle/` 与 `build/` 两行
  app/
    build.gradle.kts           # 新增：android {} + sourceSets 重映射 + signingConfigs（§3）
    AndroidManifest.xml        # 改：删 package 属性与 <uses-sdk>（§5）
    src/**                     # 不动（9 个 .java）
    res/**                     # 不动
    assets/**                  # 不动（app.js / index.html / fonts）
```

`sourceSets` 重映射（**必须照抄**，否则 R 为空、assets 404）：

```kotlin
sourceSets["main"].apply {
    manifest.srcFile("AndroidManifest.xml")
    java.srcDirs("src")
    res.srcDirs("res")
    assets.srcDirs("assets")
}
```

`app/src` 下是 `com/orangefish/lilcount/*.java`，与包名目录一致；`app/assets` 打进 APK 的 `assets/` 根，
`MainActivity` 的 `getAssets().open(name)`（`https://appassets.local/` 拦截）行为不变。

## 3. Gradle 配置（必写项）

### 3.1 版本矩阵

| 项 | 值 | 理由 |
|---|---|---|
| Gradle | `8.13` | AGP 8.13 的最低/默认 Gradle；本机未装 Gradle，走 wrapper 自举 |
| AGP | `8.13.2` | 支持 compileSdk 36（最高 API 36.1）；支持 Kotlin 2.3 |
| Kotlin | `2.3.20` | 与 AGP 8.13 同代（兼容区间 AGP 8.2.2–9.0、Gradle 7.6.3–9.3）；**不用 2.2.x**（其支持上限是 AGP 8.10） |
| JDK | 17（`-Jdk` / `JAVA_HOME`） | AGP 8 要求 JDK 17；PATH 上的 `java` 是 8，**不许**用它 |
| compileSdk | **36** | 本机只装 `platforms/android-36`（实测），AGP 8.13 支持它 |
| buildToolsVersion | **36.0.0** | 本机只装 `build-tools/36.0.0`（实测）。不写会取 AGP 默认 35.0.0 并尝试联网下载 |
| targetSdk | **34** | 不变（`PROJECT.md §12.1`） |
| minSdk | **24** | 不变（`PROJECT.md §12.1`） |
| namespace / applicationId | `com.orangefish.lilcount` | 包名不变（换包名 = 换 App，`AGENTS.md §2.5`） |

compileSdk 36 + targetSdk 34 是允许组合；S0 不改 Java 源码，不引入 34 之后才有的 API。

### 3.2 根配置

- `settings.gradle.kts`：`pluginManagement { repositories { google(); mavenCentral(); gradlePluginPortal() } }`；
  `dependencyResolutionManagement { repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS); repositories { google(); mavenCentral() } }`；
  `rootProject.name = "LilCount"`；`include(":app")`。
- `build.gradle.kts`（根）：`plugins { id("com.android.application") version "8.13.2" apply false; id("org.jetbrains.kotlin.android") version "2.3.20" apply false }`。
- `gradle.properties`（只两行）：
  ```
  org.gradle.jvmargs=-Xmx2g -Dfile.encoding=UTF-8
  kotlin.stdlib.default.dependency=false
  ```
  - `jvmargs`：AGP 建议 ≥2G，避免默认堆下 OOM。
  - `kotlin.stdlib.default.dependency=false`：Kotlin 插件默认会往 APK 塞 `kotlin-stdlib`（1 MB 以上）；
    **S0 零 `.kt`、R8 关闭，塞进去就是纯死重**。S1 写第一个 `.kt` 时同一提交删掉这一行（恢复 stdlib）。

### 3.3 `app/build.gradle.kts`（完整骨架，必写项逐项有理由）

```kotlin
import org.gradle.api.tasks.compile.JavaCompile
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")        // 打包 / aapt2 / R / 签名，替代旧 aapt+javac+d8+apksigner
    id("org.jetbrains.kotlin.android")   // S0 只对齐 jvmTarget；S1 起写 Kotlin
}

val ksPath = System.getenv("LILCOUNT_KEYSTORE").orEmpty()  // 见 §4
val ksPass = System.getenv("LILCOUNT_KS_PASS").orEmpty()
val ksAlias = (findProperty("ksAlias") as String?) ?: "lilcount"   // build.ps1 用 -PksAlias 传 -Alias

// 版本号唯一源是 AndroidManifest.xml（AGENTS.md §5）：这里读出来填进 DSL，避免 AGP 默认值（1 / null）把版本盖掉
val manifestXml = file("AndroidManifest.xml").readText()
val mfVersionCode = Regex("android:versionCode=\"(\\d+)\"").find(manifestXml)!!.groupValues[1].toInt()
val mfVersionName = Regex("android:versionName=\"([^\"]+)\"").find(manifestXml)!!.groupValues[1]

android {
    namespace = "com.orangefish.lilcount"          // AGP 8 必需，决定 R 的包名
    compileSdk = 36
    buildToolsVersion = "36.0.0"

    defaultConfig {
        applicationId = "com.orangefish.lilcount"  // 包名不变
        minSdk = 24
        targetSdk = 34
        versionCode = mfVersionCode               // 值来自 manifest，不是新来源（§6.3）
        versionName = mfVersionName
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_1_8   // 对齐旧链路 -source 8 -target 8
        targetCompatibility = JavaVersion.VERSION_1_8
    }

    sourceSets["main"].apply {                          // 见 §2
        manifest.srcFile("AndroidManifest.xml")
        java.srcDirs("src")
        res.srcDirs("res")
        assets.srcDirs("assets")
    }

    signingConfigs {
        create("release") {
            // 只赋值，不校验：校验放到 §4 的 taskGraph 钩子，编译类任务才能在无凭据时跑通
            storeFile = if (ksPath.isNotBlank()) file(ksPath) else null
            storePassword = ksPass.ifBlank { null }
            keyAlias = ksAlias
            keyPassword = ksPass.ifBlank { null }
            enableV1Signing = true      // 对齐旧链路 --v1-signing-enabled true
            enableV2Signing = true      // 对齐旧链路 --v2-signing-enabled true
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false     // 对齐旧链路 d8 --release：不跑 R8，不改字节码
            signingConfig = signingConfigs.getByName("release")
        }
    }

    lint { checkReleaseBuilds = false }   // 旧链路无 lint；避免 lintVital 把 release 构建拦下
}

// 签名校验只在实际要出包的调用上触发（§4）：编译 / 资源合并 / assets 合并等任务在无凭据时照常可跑
gradle.taskGraph.whenReady {
    val signing = allTasks.any { it.name == "packageRelease" || it.name.startsWith("signRelease") }
    if (signing) {
        require(ksPath.isNotBlank() && file(ksPath).exists()) { "缺少 LILCOUNT_KEYSTORE（需指向仓库外共享 keystore）" }
        require(ksPass.isNotBlank()) { "缺少 LILCOUNT_KS_PASS" }
    }
}

kotlin {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_1_8) }   // 与 Java 1.8 对齐，混编前提
}

tasks.withType<JavaCompile>().configureEach { options.encoding = "UTF-8" }   // 旧链路 -encoding UTF-8；Windows javac 默认 GBK
```

- 不写 `buildFeatures`：`app/src` 无 `BuildConfig` 引用（已核对），aidl / renderScript 未使用；即使 AGP 生成 `BuildConfig` 也无影响。
- 不写 `packaging.resources.excludes`：零依赖，无 `META-INF` 冲突。
- 不写 `kotlin.srcDirs`：S0 无 `.kt`；S1 第一个 `.kt` 落地时再决定源码根，不在 S0 猜。
- `versionCode` / `versionName` 由 `AndroidManifest.xml` 解析后填进 DSL：防止 AGP 用默认值（1 / null）覆盖 manifest，且单一来源不变。

### 3.4 依赖清单（逐项理由）

| 依赖 | 版本 | 理由 |
|---|---|---|
| `com.android.application`（插件） | 8.13.2 | AGP：aapt2 + R + 签名 + 打包，替代旧链路四步 |
| `org.jetbrains.kotlin.android`（插件） | 2.3.20 | S1 起写 Kotlin 的编译器入口；S0 只做 jvmTarget 对齐 |
| `kotlin-stdlib` | 不引入 | S0 无 `.kt`，且 `kotlin.stdlib.default.dependency=false`（§3.2） |
| AndroidX / Compose / 其它 | 不引入 | 9 个 Java 文件只用 `android.jar`（`android.*`、`org.json`、`org.xmlpull`）与 JDK 标准库，无第三方 import |

## 4. 签名：从环境变量读，绝不落盘、绝不进日志

- 只用 `LILCOUNT_KEYSTORE`（绝对路径，仓库外共享）与 `LILCOUNT_KS_PASS`（口令）；别名由 `-PksAlias`（默认 `lilcount`）传入。
  `-PksAlias` 不是秘密（旧链路日志里就打印 alias），**口令绝不允许走 `-P` 或任何命令行参数**（会进进程列表与日志）。
- `storePassword` / `keyPassword` 相同（旧链路 `--ks-pass` 与 `--key-pass` 同值）。
- 不写 `gradle.properties`、不写 `local.properties`、不打印、不把路径拼进异常信息。
- 报错文案固定为「缺少 LILCOUNT_KEYSTORE（需指向仓库外共享 keystore）」/「缺少 LILCOUNT_KS_PASS」，**不含路径与口令**。
- **执行期校验，不在配置期**（r2，2026-12-16）：`signingConfigs` 只赋值不 `require`；校验放 `gradle.taskGraph.whenReady`，
  仅当本次任务图含 `packageRelease` / `signRelease*` 时才 `require` 两个变量。这样
  `:app:compileReleaseJavaWithJavac`、`processReleaseResources`、`mergeReleaseAssets` 等**完全不涉及签名的任务在无凭据时也能跑**，
  编译面可以先行验收；「缺变量即失败」仍然成立，只是推迟到真正要出包的那一步。唯一入口 `build.ps1` 照旧每次注入；
  直接 `gradlew` 出包时必须先设好两个变量。
- 不用 `org.gradle.logging.level=info` 之类会打参数的配置；`build.ps1` 调 Gradle 时不加 `--info` / `--debug` / `--stacktrace`。
- 多 worktree 必须指向同一份 keystore（`AGENTS.md §4`），否则证书指纹对不上、无法覆盖安装。
- 不自动生成 key：旧脚本的 `keytool` 自动补别名段删除；keystore 缺失直接失败（避免静默换签名身份）。

## 5. `app/AndroidManifest.xml` 只改两处

| 改动 | 理由 |
|---|---|
| 删除 `package="com.orangefish.lilcount"` | AGP 8 硬错误：`Setting the namespace via the package attribute in the source AndroidManifest.xml is no longer supported` |
| 删除 `<uses-sdk android:minSdkVersion="24" android:targetSdkVersion="34" />` | minSdk/targetSdk 由 DSL 提供，避免两处漂移；`badging` 仍应显示 `sdkVersion:'24'`、`targetSdkVersion:'34'` |

其余逐字保留：`versionCode="42"`、`versionName="0.40.0"`、权限、`App`、`MainActivity`、`WidgetProvider`、
`CrashActivity`、`UpdateProvider`（`authorities="com.orangefish.lilcount.updates"`）、`shortcuts` meta-data。
`android:exported` 已齐（MainActivity/WidgetProvider=true，CrashActivity/UpdateProvider=false），AGP 8 不报缺项。

## 6. `build.ps1` 改造点（逐条）

### 6.1 保留不动

- 参数：`-Name`、`-Version`、`-AndroidSdk`、`-Jdk`、`-Keystore`、`-Alias`、`-StorePass`（含默认值来源 `$env:LILCOUNT_KEYSTORE` / `$env:LILCOUNT_KS_PASS`）。
- 前置校验：keystore 存在、口令非空、JDK 非空。
- `[Console]::OutputEncoding` 与 `chcp 65001`。
- 日志：`SDK <build-tools> / <platform>`、`JDK <jdk>`、`KEYSTORE <toolchain>\<文件名> (alias <alias>)`（脱敏后）。
- 收尾：`apksigner verify --print-certs`（前 4 行）+ `aapt dump badging` 核包名 `com.orangefish.lilcount` 与显示名 `LilCount`。
- 末行：`OK  <repo>\out\<Name>-<Version>.apk  (<n> KB)`。
- `$Version` 默认值 `0.38.1` 是历史遗留，S0 不动（改它属另一件事）。

### 6.2 改 / 删

1. **删**旧链路 0/6–6/6 全部步骤（`aapt -m`、`javac`、`d8`、`aapt package`、`aapt add`、`zipalign`、`apksigner sign`）、`out\classes|dex|gen` 清理、`keytool` 自动补别名段。
2. **加** 3 步（沿用 `Step` 风格，编号 `1/3`–`3/3`）：
   - `1/3` 写 `local.properties`：`sdk.dir=<AndroidSdk 把 \ 换成 />`（Properties 里反斜杠是转义符，必须用正斜杠；该文件已 gitignore）。
   - `2/3` 调 Gradle：`& "$Root\gradlew.bat" -p $Root :app:assembleRelease --no-daemon --console=plain "-PksAlias=$Alias"`。
     子进程环境**只在构建期间设置、结束恢复原值**（`JAVA_HOME` / `LILCOUNT_KEYSTORE` / `LILCOUNT_KS_PASS`）；失败不吞输出，Gradle 原始错误行照打，再 `throw "gradle assembleRelease 失败（exit N）"`。
   - `3/3` 复制产物：`app\build\outputs\apk\release\app-release.apk` → `out\$Name-$Version.apk`（**输出名不变**）；源文件不存在直接 `throw`。
3. **不抽公共函数**、不保留 `-Engine` 参数（理由 §6.4）。

### 6.3 `-Version` 语义（不变）

- `-Version 0.40.0` 只决定 `out\LilCount-0.40.0.apk` 这个文件名，**不写 manifest、不改 APK 内的版本号**。
- APK 内 versionCode/versionName 来自 `app/AndroidManifest.xml`：`app/build.gradle.kts` 从 manifest 解析后写入 DSL（§3.3），manifest 仍是唯一需要人改的地方。
- 验收第 4/5 条用 `aapt dump badging` 证明：`versionCode='42'`、`versionName='0.40.0'`。

### 6.4 为什么删掉旧链路，而不是 `-Engine legacy|gradle` 并存

- 旧链路 `aapt package -M AndroidManifest.xml` **要求 manifest 带 `package` 属性**（它据此确定包名与 `R.java` 的包）；
  AGP 8 又**硬禁止**该属性。两套链路不可能共用同一份 manifest。
- 若为旧链路另造一份 manifest（复制 + 注入 `package`），就多出第三个包名来源，且 `-Engine` 路径日常无人跑，属死代码。
- 结论：S0 分支上直接换链；`main` 在验收前一字不动（§11），旧链路由 git 历史完整保留。

## 7. Java 源码迁移清单（9 个文件，全部**原样不动**）

| 文件（`app/src/com/orangefish/lilcount/`） | 大小 | S0 动作 | 说明 |
|---|---|---|---|
| `App.java` | 1.5 KB | 编译，零修改 | 全局崩溃兜底，`android:name=".App"` 依赖它 |
| `MainActivity.java` | 17 KB | 编译，零修改 | WebView 壳 + `Native` 桥；19 处 `@JavascriptInterface` 原样有效（不跑 R8，无需 keep 规则）；`shouldInterceptRequest` 读 `assets/` |
| `BookParser.java` | 49 KB | 编译，零修改 | TXT/EPUB 解析 + 正文图路径（`https://appassets.local/book/...`） |
| `BookStore.java` | 25 KB | 编译，零修改 | 书架落盘与分章 |
| `BookServer.java` | 9.9 KB | 编译，零修改 | 阅读器图片服务（`?w=` 缩放 + EXIF） |
| `UpdateManager.java` | 21 KB | 编译，零修改 | `update.json` / 下载 / SHA-256 / 安装器；用 `getPackageName()` 运行时取值 |
| `UpdateProvider.java` | 2.0 KB | 编译，零修改 | `content://` 只读出口（任务单漏列，**必须保留**） |
| `WidgetProvider.java` | 2.0 KB | 编译，零修改 | 唯一引用 `R` 的类：`R.layout.widget`、`R.id.w_today`、`R.id.w_month`、`R.id.w_root`——namespace 与包名相同，`R` 解析不变 |
| `CrashActivity.java` | 1.7 KB | 编译，零修改 | 崩溃页，纯代码建 View，无 `R` |

要点：没有包名、`R` import、`@JavascriptInterface` 要改，也没有代码引用 `BuildConfig`（已 grep 确认）。
`R` 由 AGP 生成（包 `com.orangefish.lilcount.R`），不再需要 `aapt package -m -J out/gen`。

## 8. 现状事实（等价性以此为准，勿凭印象）

- **5 个 tab**：`app.js:290` `TAB_ORDER = ["ledger","stats","fund","me","shelf"]`；`index.html:616-640` 五个 `.tab`，
  文案依次 **账本 / 统计 / 查询 / 我的 / 书架**，`data-tab="fund"` 的 `aria-label` 是 **「查询」**（不是「持仓」）。
- **localStorage 键**（S0 不迁移、不改名、不删除）：
  - `lilcount.v1`（`app.js:77`，`S` 的 `save()` 写这里；`migrateKey` 从 `strangeluv.v1` 搬）
  - `lilcount.reader`（`app.js:2703`）
  - `lilcount.fundLog` / `lilcount.fundRecent`（`app.js:3363` / `:3379`；旧键 `strangeluv.fundLog` / `strangeluv.fundRecent` 兼容读）
  - `lilcount.updateIgnored`（`app.js:3510` / `:3532`）
  - `lilcount.quotes` **只有注释**（`app.js:1465`），无读写——不应存在该键
  - `strangeluv.*` 旧键**保留不删**（`app.js:80-89` `migrateKey`）

## 9. 等价性验证清单（逐条可判定）

前置：先把 0.40.0 正式包另存为 `out/LilCount-0.40.0-baseline.apk`（`out/` 已 gitignore），记录其证书 SHA-256 = `255f63d8…033d28`。**任一条红 → S0 不算过，不许开 S1。**

| # | 检查 | 命令 / 动作 | 通过判据 |
|---|---|---|---|
| 1 | 构建 | `.\build.ps1 -Version 0.40.0` | exit 0；末行 `OK  <repo>\out\LilCount-0.40.0.apk  (<n> KB)` |
| 2 | 包名 | `aapt dump badging out\LilCount-0.40.0.apk` | `package: name='com.orangefish.lilcount'` |
| 3 | 显示名 | 同上 | `application-label:'LilCount'` |
| 4 | versionCode | 同上 | `versionCode='42'` |
| 5 | versionName | 同上 | `versionName='0.40.0'` |
| 6 | SDK 面 | 同上 | `sdkVersion:'24'` 且 `targetSdkVersion:'34'` |
| 7 | 签名不变 | `apksigner verify --print-certs out\LilCount-0.40.0.apk` | SHA-256 与基线**逐字符相同** |
| 8 | 可覆盖安装 0.40.0 | 真机先装 0.40.0 → `adb install -r` | `Success`；无 `INSTALL_FAILED_UPDATE_INCOMPATIBLE` |
| 9 | 5 个 tab | 冷启动后逐个点底部导航 | 顺序为 账本/统计/查询/我的/书架；`data-tab` 为 ledger/stats/fund/me/shelf；查询页标题「查询」；无白屏 |
| 10 | 冷启动 | 桌面点图标 | 直接进账本；不出现 `CrashActivity` |
| 11 | localStorage 键 | 升级后逐键检查 | `v1` 账目、`reader` 进度、`fundLog`/`fundRecent` 记录、`updateIgnored` 全在；`quotes` 不存在；`strangeluv.*` 未删 |
| 12 | widget | 长按桌面加 4×1 小组件 | 显示今日/本月金额；点按进记账层 |
| 13 | 自动更新 | 我的 → 检查更新（冷启动也查） | 能连 `UPDATE_JSON_URL`；同版给「已是最新版本」；断网有提示、不崩 |
| 14 | 阅读器·导入 | 书架 → 选文件 → 各导入 1 本 TXT、1 本 EPUB | 导入成功进书架；列表显示书名/作者/进度 |
| 15 | 阅读器·翻页 | 打开 TXT 翻章退出重进；打开 EPUB 翻章 | 分章正常、进度保存并恢复（`lilcount.reader`） |
| 16 | 阅读器·图片 | 打开带正文图的 EPUB 章节 | 图片正常显示、按 `?w=` 缩放、EXIF 方向正确 |
| 17 | 分享卡 | 我的 → 生成分享卡 → 折纸 → 保存 | 存到相册 `Pictures/LilCount/LilCount-*.png`；1080×1350 |
| 18 | 快捷方式 | 长按桌面图标「记一笔」 | 直接开记账层（`open=ledger`），不弹更新层 |
| 19 | 源码未动 | `git diff --numstat -- app/assets app/src app/res` | 输出为空 |
| 20 | 体积 | `(Get-Item out\LilCount-0.40.0.apk).Length` | 记录实测值，回填 `PROJECT.md §12.13`（预期几百 KB） |

第 8–18 条必须真机，不能只跑构建。

## 10. S0 验收命令（可复制执行）与失败判定

```powershell
# 前置（当前会话已设，勿打印）：LILCOUNT_KEYSTORE / LILCOUNT_KS_PASS
.\build.ps1 -Version 0.40.0
# 期望：exit 0；末行 OK  <repo>\out\LilCount-0.40.0.apk  (<n> KB)

$sdk = if ($env:ANDROID_SDK_ROOT) { $env:ANDROID_SDK_ROOT } else { Join-Path $env:LOCALAPPDATA "Android\Sdk" }
$bt  = Get-ChildItem (Join-Path $sdk "build-tools") -Directory | Sort-Object { [version]$_.Name } -Descending | Select-Object -First 1
$apk = "out\LilCount-0.40.0.apk"
& (Join-Path $bt.FullName "aapt.exe") dump badging $apk | Select-String -Pattern "^(package:|sdkVersion:|targetSdkVersion:|application-label:)"
& (Join-Path $env:JAVA_HOME "bin\java.exe") -jar (Join-Path $bt.FullName "lib\apksigner.jar") verify --print-certs $apk

adb install -r out\LilCount-0.40.0.apk
git diff --numstat -- app/assets app/src app/res
node --check app/assets/app.js
```

期望输出（逐条比对）：`package: name='com.orangefish.lilcount' versionCode='42' versionName='0.40.0' ...`；
`sdkVersion:'24'`、`targetSdkVersion:'34'`、`application-label:'LilCount'`；
`Signer #1 certificate SHA-256 digest: 255f63d8c75e579c6c23258b86f475b636aae192449ad1abff8363f328033d28`；`Success`；
`git diff` 无输出、`node --check` exit 0。

**失败判定（任一即 S0 不通过）**：

| 失败 | 判定 | 处置 |
|---|---|---|
| `build.ps1` 退出码 ≠ 0 | 红 | 贴 Gradle 原始错误行；先修构建，不降级验收 |
| badging 包名/显示名/版本/SDK 面不符 | 红 | 查 `namespace`/`applicationId`/manifest，禁止改 manifest 版本号绕过 |
| 证书 SHA-256 不等 | 红 | 先停手：多半是 `LILCOUNT_KEYSTORE` 指错；禁止换 key 重签 |
| `adb install -r` 失败（`INSTALL_FAILED_UPDATE_INCOMPATIBLE`） | 红 | 查签名与 versionCode，先核基线包再重试 |
| §9 第 9–18 条任一真机冒烟红 | 红 | 修完重跑该条；改到公共区（`build.ps1`/manifest）则重跑全表 |
| `app/assets`、`app/src`、`app/res` 的 `git diff --numstat` 非空 | 红 | 还原这些目录，S0 不许改它们 |

## 11. 回退方案（退回旧链路，不污染主分支）

1. **开发期**：S0 改动在独立分支（`s0-gradle`）上做；`main` 保持 0.40.0 一字不动，随时 `.\build.ps1 -Version 0.40.0` 就是旧链路（安全网）。
2. **未验收/做不下去**：直接丢弃该分支/worktree；`main` 零改动、零回退成本。
3. **合并后发现严重问题**：`git revert -m 1 <merge-sha>`（或 revert S0 提交集）→ `build.ps1` 与 `app/AndroidManifest.xml` 回到 0.40.0，新增 Gradle 文件随 revert 删除 → 旧链路恢复可用。
4. **回退演练（合并前做一次）**：`git worktree add <tmp> main`，在 `<tmp>` 里 `.\build.ps1 -Version 0.40.0` → 期望 exit 0。
5. 触发条件：Gradle 编不过 / 签名指纹不符 / 覆盖安装失败 / 任一条真机冒烟红 → 停手按 2 或 3 回退，不进 S1。

## 12. 空态 / 异常 / 边缘

- **没设 `LILCOUNT_KEYSTORE` / `LILCOUNT_KS_PASS`**：`build.ps1` 前置校验直接抛错；直接 `gradlew` 时配置期报中文错，
  不生成未签名包。报错文案不含路径/口令。
- **本机无 Gradle**：第一次 `gradlew.bat` 会下载 `gradle-8.13-bin.zip`（到 `<gradle-home>/wrapper/dists`）；
  之后走缓存离线可编。`gradle-wrapper.properties` 的 `distributionUrl` 写 `gradle-8.13-bin.zip`，
  并填官方发布页的 `distributionSha256Sum`（可从 `services.gradle.org` 核对）。
- **代理**：Gradle/JVM **不读** `HTTP_PROXY`/`HTTPS_PROXY`（JVM 标准行为）。首次联网时只在当前会话给 wrapper JVM 传系统属性：
  `$env:GRADLE_OPTS="-Dhttp.proxyHost=127.0.0.1 -Dhttp.proxyPort=7890 -Dhttps.proxyHost=127.0.0.1 -Dhttps.proxyPort=7890"`
  （Gradle 自带入口，不是新增变量名；不 `setx`、不写 `$PROFILE`、不写进仓库，下载完即删）。
- **只有 android-36 / build-tools 36.0.0**：compileSdk 与 `buildToolsVersion` 都写 36 / 36.0.0；不要为 34 装平台、也不要改回 34。
- **`local.properties` 缺失**：`build.ps1` 每次构建用 `sdk.dir=<正斜杠路径>` 重写（该文件已 gitignore）。
- **`out/` 已有同名包**：覆盖写，不报错（与今天一致）。
- **两个 worktree 同时构建**：统一加 `--no-daemon` 规避守护进程互抢；keystore 用同一份（环境变量）。
- **编译面**：compileSdk 36 仅用于编译；不写 34 之后才有的 API（S0 不改 Java，自动成立）。

## 13. 实施顺序（每步可单独回退）

1. 在独立分支开工；留一份 0.40.0 基线包（`out/LilCount-0.40.0-baseline.apk`）。
2. 下载 `gradle-8.13-bin.zip` 到仓库外 `<toolchain>`，解压后执行 `gradle.bat wrapper --gradle-version 8.13 --distribution-type bin` → 只产出 `gradlew`、`gradlew.bat`、`gradle/wrapper/*`；核对 `distributionSha256Sum`。
3. 写 `settings.gradle.kts` / `build.gradle.kts` / `gradle.properties` / `app/build.gradle.kts`；改 manifest 两处；
   `.gitignore` 加 `.gradle/`、`build/`。
4. 先跑 `.\gradlew.bat :app:assembleRelease --no-daemon`（环境变量已注入）→ 确认编过且出 `app-release.apk`；
   跑 §10 的 badging / apksigner 核对（第 2–7 条）。
5. 改 `build.ps1` 为唯一入口（§6），跑 `.\build.ps1 -Version 0.40.0`。
6. 真机跑 §9 第 8–18 条；回填体积到 `PROJECT.md §12.13`（由 pi 在 S2 改）。
7. 提交评审（Codex 新会话）；`approve` 后才算 S0 完成，之后由协调者合并 `main`，
   再按 Q10 过目的措辞改 `AGENTS.md §5`。

## 14. 假设

1. `LILCOUNT_KEYSTORE` 指向仓库外长期固定的 keystore，别名 `lilcount`，key 口令 = keystore 口令（与旧链路一致）。
2. 本机有 JDK 17、`platforms/android-36`、`build-tools/36.0.0`；真机可连 `adb` 且允许 `install -r`。
3. 首次构建允许联网下载 Gradle 发行包与 AGP/Kotlin 依赖；之后可离线构建。
4. 只有 Windows 本机 worker；`build.sh` / `setup.sh` / `dl/` 不参与 S0，也不验证（`AGENTS.md §4`）。
5. 0.40.0 基线包 `out/LilCount-0.40.0.apk`（证书 SHA-256 见 §1）可作为签名对照。

## 15. 未决问题（需用户拍板）

- **Q10** `AGENTS.md §5` 里「S0 落地并验收前，旧链路仍是唯一可用链路」这句，S0 验收后改成什么措辞（需用户过目）。
  建议替换为：
  > **S0 已验收（2026-12-XX）**：Gradle + Kotlin + AGP 是唯一构建链路；旧 `aapt → javac → d8 → apksigner`
  > 已从 `build.ps1` 移除，只存在于 0.40.0 及更早的提交里。`build.ps1` 仍是唯一入口（内部调 `gradlew.bat`），
  > `-Version` 仍只决定输出文件名。`R` 由 AGP 生成，新增 `res/` 不再需要 `aapt package -m -J`。
  （§5 里「新增 `res/` 资源」那句同理要删旧链路口径。）
- **Q11** `gradle/wrapper/gradle-wrapper.jar`（约 45 KB 二进制）是否入库。建议**入库**：
  本机未装 Gradle、多个 worktree 各自自举不现实；该 jar 是 Gradle 官方 wrapper 的固定引导件（可核对 sha256、非密钥），
  不到 100 KB，不触发「大二进制不入库」。
