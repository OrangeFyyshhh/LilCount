# LilCount

一台 Android 手机上的纯本地 App：记账 + 基金估值查询。
数据全部存在本机 localStorage，不联服务器（只有基金净值/估值查询会发网络请求）。

界面是 iOS 风格的单页 WebView，原生壳提供网络代理、相册写入、桌面小组件和快捷方式。

## 目录

| 路径 | 内容 |
|---|---|
| `app/assets/index.html` | 页面结构与全部样式 |
| `app/assets/app.js` | 全部前端逻辑（单个 IIFE） |
| `app/src/com/orangefish/lilcount/` | 原生壳：MainActivity、桌面小组件 |
| `app/res/` | 图标、widget 布局、shortcuts、主题 |
| `build.sh` | 一条命令出签名 APK（Linux / 手机 proot） |
| `build.ps1` | 同样一条命令出包，走 Windows 本机 Android SDK，不需要 `dl/` |
| `setup.sh` | 恢复构建工具链（JDK + aapt + apksigner） |
| `tools/zipalign.py` | 自写的 4 字节对齐脚本 |
| `PROJECT.md` | 详细工程说明、版本轨迹、踩坑记录 |
| `AGENTS.md` | 协作规则入口：角色、禁令、并发模型、交接协议 |
| `docs/agent/` | 细则：交接协议 / 设计规范 / 评审清单 / split 模板 |
| `design/` | Codex 的设计产物（spec + 评审结论；截图仅本地留存），pi 只读 |

## 构建

两条等价链路，产物一样：`out/LilCount-<ver>.apk`。

### A. Windows 本机（推荐，不依赖 `dl/`）

直接用本机 Android SDK + JDK 17：

```powershell
$env:LILCOUNT_KEYSTORE = "<共享 keystore 路径>"
$env:LILCOUNT_KS_PASS  = "<keystore 口令>"
.\build.ps1                    # 默认 LilCount 0.38
.\build.ps1 -Version 0.39
```

可覆盖的参数：`-AndroidSdk <SDK 目录>`、`-Jdk <JDK17>`、`-Keystore <keystore 路径>`、`-StorePass <口令>`。
需要 build-tools（`aapt` / `d8` / `zipalign` / `apksigner`）与 platform 的 `android.jar`。

- PATH 上的 `java` 可能是 Java 8（跑不了 `d8.jar`），脚本一律用 `$Jdk\bin\java.exe`。
- platform 优先选与 `targetSdkVersion` 对应的那份，没有才退到最新并给警告（编译面高过 targetSdk 容易误用新 API）。

### B. Linux / 手机 proot（`build.sh`）

需要 JDK 17 + `aapt` + `apksigner`，并把 build-tools / platform 解压到：

```
dl/bt/android-14/      # build-tools 解压后
dl/plat/android-34/    # platform 解压后，内含 android.jar
```

```bash
./setup.sh                     # 首次或环境被重建后：apt 装 JDK / aapt / apksigner
KS=/path/to/shared/release.keystore KSPASS='<keystore 口令>' ./build.sh LilCount 0.38
```

### 签名

仓库内不保存 keystore。**多 worktree 并行时必须让所有工作区指向同一份仓库外 keystore**，
否则每份各生成一把 key，同包名装不上第二份：

```bash
KS=/path/to/shared/release.keystore KSPASS='<keystore 口令>' ./build.sh LilCount 0.38
```

签名密钥和口令只从环境变量或命令行参数读取，仓库内不保存任何密钥文件。证书指纹
（SHA-256）：运行时 `apksigner verify --print-certs` 查看。

注意 `app/AndroidManifest.xml` 里的 `versionCode` / `versionName` 要同步手动改，
脚本参数只决定输出文件名。

## 已知限制

- 包名 `com.orangefish.lilcount`（0.35 从 `com.dsh.chishen` 改过来，**换包名后不能覆盖升级旧版**，需先导出 JSON 再在新版导入）
- 没有 Gradle 工程文件：这里走的是 aapt + javac + d8 + apksigner 的最简链路，
  想在 Android Studio 里直接打开需要自己补一套 Gradle 配置
- 基金估值数据来自东方财富与蛋卷的公开接口，非官方 API，可能随时变动

## 许可证

代码以 [MIT](LICENSE) 协议开源，可自由使用、修改、分发，包括商业用途，保留版权声明即可。

**名称与图标不在授权范围内**：`LilCount` 这个名字和 `app/res/mipmap-*/ic_launcher.png` 的图标
保留所有权利。你可以 fork 代码并发布自己的版本，但请换一个名字和图标，避免和本项目混淆。

`app/assets/fonts/grotesk.woff2` 是从外部字体截取的子集，仅为个人项目打包使用；
如果你要再分发，建议替换成可自由分发的字体（如 SIL OFL 授权的 Space Grotesk）。

## 免责

个人自用项目，不构成任何投资建议。基金数据来自东方财富与蛋卷的公开接口，
非官方 API，可能随时变更或失效，数据仅供参考。
