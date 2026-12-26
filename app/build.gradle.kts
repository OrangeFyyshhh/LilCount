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

    sourceSets["main"].apply {                          // 见 §2（S1：java 源根改 src/com，避免递归吞嵌套 src/test，协调者 2026-12-16 批准）
        manifest.srcFile("AndroidManifest.xml")
        java.srcDirs("src/com")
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

    testOptions {
        unitTests {
            isIncludeAndroidResources = true   // Robolectric 需要 manifest / 资源（S1 单测）
        }
    }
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

// S1 数据层单测（spec §7）：测试依赖不进运行时（协调者 2026-12-16 批准 stdlib 进 main：
// 根 gradle.properties 关了默认 stdlib 注入，S1 主代码起 Kotlin 必须有语言运行时；非第三方库）
dependencies {
    implementation(kotlin("stdlib"))
    implementation("org.commonmark:commonmark:0.21.0")                       // M1 聊天 Markdown（design/agent-markdown/spec.md §8.3）：0.21.0 是 Java 7 字节码，匹配本项目 jvmTarget 1.8 且不开 R8
    implementation("org.commonmark:commonmark-ext-gfm-tables:0.21.0")        // GFM 表格
    implementation("org.commonmark:commonmark-ext-gfm-strikethrough:0.21.0") // GFM 删除线
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.14.1")
}
