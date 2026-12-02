# 追加：真机验收发现（native-bridge-fix）

日期：2026-12-03。基线：S3 已 `approve` 的 `app/assets/app.js` 修复（0.38）。
本文件不修改主 spec 的验收条款，只记录真机阶段发现的**契约冲突**与决策结果。
**与主 spec §0.3 / §7.15 / §8.1 的「不改 Manifest / 不新增权限」冲突处以本文件 §3 为准**（已由协调者批准）。

## 1. 桥修复本身：真机四项已通过

在模拟器（Android 14 / API 36）用演示构建（仅把 `UPDATE_JSON_URL` 指向本机 8778、Manifest 开 cleartext）
逐项验证：

| 项 | 结果 | 证据 |
|---|---|---|
| 版本号显示 0.38 | 通过 | 「我的」副标题 `当前 0.38`，底部 `LilCount 0.38 · 记账` |
| 点「安装」拉起系统安装器 | 通过 | `topResumedActivity=com.google.android.packageinstaller/...PackageInstallerActivity`，弹「Do you want to update this app?」；确认后 `versionCode=39`，重进 App 待安装记录清空、`filesDir/update/` 为空 |
| 下载中「取消下载」 | 通过 | 15% 时点击，临时 APK 立即删除；5 秒后仍未重新下载；界面回 `下载并安装` |
| 冷启动恢复待安装包 | 通过 | 冷启动后「我的」显示 `待安装 0.39/0.40`；打开弹层直接 `100%` + `安装` |

桥修复同时消除了旧症状：点击「安装」不再静默（`installApk` 真被调用），「取消下载」真生效，
`downloadState` 能同步待安装包，`finishApp` 不再误走 `history.back()`。

## 2. 新发现的阻断（与既有硬约束冲突）

**现象**：在**未声明** `android.permission.REQUEST_INSTALL_PACKAGES` 的构建上，点「安装」仍然不会拉起安装器。

**根因（logcat 实证）**：

```
E InstallStart: Requesting uid 10222 needs to declare permission android.permission.REQUEST_INSTALL_PACKAGES
W System.err: java.lang.SecurityException: Need to declare android.permission.REQUEST_INSTALL_PACKAGES
    at ...UpdateManager.install(UpdateManager.java:290)
```

- `PackageManager.canRequestPackageInstalls()`（API 26+）要求宿主声明该权限；未声明时**直接抛 `SecurityException`**。
- 该调用目前位于 `UpdateManager.install()` 的 `try` **之外**，异常穿透到 WebView，被 `nativeCall` 记录并返回 `null`；
  `doInstall()` 把 `null` 当成功分支，界面停在「安装」，用户看到的是「点了没反应」——与被修复的 bug 症状相同。
- 即使绕过预检直接 `ACTION_VIEW` + `content://`，系统 `InstallStart` 也会因缺少该权限拒绝，安装器不出现（已实测）。

**结论**：Android 8.0+ 的应用内安装**必须**在 Manifest 声明 `REQUEST_INSTALL_PACKAGES`。
这不是「可选权限」，而是安装器入口的准入条件。用户给出的硬约束「不新增权限」与本 feature 的验收目标
（点「安装」能拉起系统安装器）在平台层面互斥。

## 3. 建议的最小补丁（待用户拍板）

> **已由协调者批准，2026-12-03。** 决策：选项一——`AndroidManifest.xml` 加
> `<uses-permission android:name="android.permission.REQUEST_INSTALL_PACKAGES" />` 一行，
> 并把 `canRequestPackageInstalls()` 前置检查移进 `try`（异常按 `need_permission` 处理，不得崩）。
> 依据：Android 8+ 无此声明系统必然拒绝安装，功能不可用，不是可选项。
> 决策门：`gate_d285975ac490`（已 resolved）。

1. `app/AndroidManifest.xml` 增加一行（唯一必要改动）：

```xml
<uses-permission android:name="android.permission.REQUEST_INSTALL_PACKAGES" />
```

   该权限为普通声明式权限，安装时自动授予，**不会**弹运行时授权框；用户首次安装时仍需在系统页手动打开
   「安装未知应用」开关（这是 Android 的设计，不是 App 能绕过的）。

2. `UpdateManager.install()` 防御性调整（无新权限时也不静默）：
   把 `canRequestPackageInstalls()` 挪进 `try`，捕获 `SecurityException` 时返回 `need_permission`，
   让界面显示「需要允许安装应用 / 去开启」，而不是停在「安装」无反应。

两处都不改包名、版本号、`@JavascriptInterface` 签名、`S` / `save()` / `lilcount.v1`，也不引入依赖。

## 4. 若用户坚持「零新增权限」

则本 feature 的「点安装拉起安装器」在 Android 8+ 上无法达成，只能退化为：

- 下载完成后提示用户到文件管理器手动找到 `filesDir` 的包（普通用户不可达），或
- 改为导出 APK 到公共下载目录后让用户手动点（需要存储权限/MediaStore，且仍是「用户手动安装」），

两者都偏离 `design/auto-update/spec.md` §3.5 的交互契约，需要单独立项，不建议在本版做。
