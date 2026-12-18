# LilCount · 最终验收清单（S0–S3）

> 2026-12-18 · 由协调者（Codex）整理 · 全部合并在本地 `main`，**未 push**（用户要求）。
> 阶段方式：用户定「一次性验收」（`PROJECT.md §12.20`）。
> 版本：`versionCode 42` / `versionName 0.40.0`（未改版本号，见 `AGENTS.md §2.5`）。

## 1. 各阶段结论与评审

| 阶段 | 结论 | 评审文件 | G 项（§10.6 脱敏） |
|---|---|---|---|
| S0 构建链路（Gradle / Kotlin / AGP） | approve（用户已在模拟器验收） | `design/agent/review-s0-20261216.md` | 通过 |
| S1 数据层（SQLite） | 独立复核 changes-required → 修复 → approve | `review-s1-20261216.md`、`review-s1-independent-20261216.md`、`review-s1-fix-20261217.md`、`review-s1-fix2-20261217.md`、`review-s1-fix3-20261217.md` | 通过（fix3） |
| S2 agent 运行时 | changes-required（B1–B4）→ 修复 → approve | `review-s2-20261217.md`、`review-s2-fix-20261217.md` | 通过 |
| S3 原生 View | changes-required（7 major）→ 修复 A/B → changes-required（C1–C3）→ 修复 C → changes-required（C4）→ 修复 D → **approve** | `review-s3-20261217.md`、`review-s3-r2-20261218.md`、`review-s3-r3-20261218.md`、`review-s3-r4-20261218.md` | 通过（每轮） |

最终结论以 `design/agent/review-s3-r4-20261218.md` 为准：**approve，S3 可验收**。

## 2. 交付物清单

| 项 | 值 |
|---|---|
| APK | `out/LilCount-0.40.0.apk`（签名 release，约 1304 KB；最新一次构建 2026-12-18） |
| 证书 SHA-256 | `255f63d8c75e579c6c23258b86f475b636aae192449ad1abff8363f328033d28` |
| versionCode / versionName | `42` / `0.40.0` |
| 包名 / 显示名 | `com.orangefish.lilcount` / `LilCount` |
| 构建入口 | `build.ps1`（Windows，内部调 `gradlew.bat`；签名凭据经环境变量注入） |
| 单元测试 | `testDebugUnitTest` 196 例 0 失败（最后一次在 main 上重跑） |
| 关键源码（本轮新增 / 大改） | `app/src/com/orangefish/lilcount/`：`DataStore` `Schema` `Migration` `OpParser` `SqlTool` `FtsTokenizer` `agent/**` `ui/**`；`MainActivity.java` |
| 规格 | `design/agent/spec-s0-build.md`、`spec-s1-data.md`、`spec-s2-runtime.md`、`spec-s3-ui-{nav,core,sidebar}.md` |
| 拆分记录 | `docs/agent/split/20261216-s0-build.md`、`20261216-s1-data.md`、`20261216-s2-runtime.md`、`20261217-s3-native.md` |

## 3. 用户验收步骤（可直接复制）

前提：本机 SDK + JDK17，PowerShell；签名凭据按 `AGENTS.md §5` 注入（或用你已设置的环境变量）。

```powershell
# 1) 出签名包
.\build.ps1 -Version 0.40.0

# 2) 装到模拟器（debug 与 release 签名不同，先卸载）
adb uninstall com.orangefish.lilcount
adb install -r out\LilCount-0.40.0.apk
adb shell am start -n com.orangefish.lilcount/.MainActivity

# 3) 打开五个原生页开关（默认全关 = 旧 WebView；清空数据也会把它们归零）
adb shell run-as com.orangefish.lilcount mkdir -p shared_prefs
# 写入 shared_prefs/lilcount.ui.xml：
# <?xml version="1.0" encoding="utf-8" standalone="yes" ?><map>
# <boolean name="flag.ledger" value="true"/><boolean name="flag.agent" value="true"/>
# <boolean name="flag.sidebar" value="true"/><boolean name="flag.reader" value="true"/>
# <boolean name="flag.share" value="true"/></map>
adb shell am force-stop com.orangefish.lilcount
adb shell am start -n com.orangefish.lilcount/.MainActivity
```

逐项验：

1. **账本**：冷启动落在账本页；记一笔 / 编辑 / 删除；今日 / 本月切换；柱形图。
2. **底部两 tab**：账本 ↔ agent 切换；agent 顶栏标题完整（不被 ≡ 压住）；返回键回账本。
3. **agent**：空态引导；「去设置」打开设置页；有模型 key 时可对话（本机无 key 时只验界面）。
4. **侧边栏 ≡**：统计 / 查询 / 书架 / 分享卡 / 方案 / 记忆 / 知识库 / 外观 / 设置 九个入口都能打开并有标题。
5. **查询**：输入 6 位基金代码 → 详情 + PE / PB / 盈利收益率；查询中可「取消」。
6. **书架 / 阅读器**：导入 TXT 或 EPUB → 打开 → 分页 / 翻页 / 改字号保持位置；退出再进回到进度（`book_progress`）。
7. **分享卡**：平铺 → 折纸 → 纸飞机 → 上滑放飞 → 存相册（1080×1350）。
8. **外观**：切浅 / 深 / 跟随系统 → 应立即换色（会重建 Activity，当前 tab 与侧边栏栈保留），状态栏 / 导航栏跟随。
9. **设置**：声音 / 震动开关；导出 / 导入账本与记忆；检查更新；危险区「清空所有数据」（两步确认 + 输入「清空」+ 按钮延迟 2 秒）→ 清空后回到账本空态、agent 页无旧对话。

## 4. 全部遗留待办

### 4.1 真机 / 设备复验（模拟器已覆盖的不重复列）

- 未知来源安装（应用内更新）、真实行情网络、帧率 / 性能、GPU 差异、权限弹窗时序（S0 遗留）。
- API 24–28：FTS4 ICU（未补验前**不得**宣布 minSdk 24 已验证）；API 24–28 导出需要运行时权限申请（当前无 `requestPermissions`，会恒失败）。
- 自动更新未覆盖的真机项：下载 / 取消 / 断网 / SHA 失败、装完重进 App 的清理、360×800 布局。
- 阅读器 / 分享卡合并后的整包冒烟（本轮已在模拟器验过主要路径，真机手感待验）。
- 浅色主题的观感未经用户肉眼验收。

### 4.2 需要用户拍板 / 取舍

- **R8**：暂不开（`isMinifyEnabled = false`）。开 R8 或只做 shrink 由用户定，建议独立分支实测。
- **桌面小组件占格**：模拟器 2×2，spec 4×1，provider 元数据 3×1；改 spec 还是改 provider 待定。
- **主题切换用 `recreate()`**：偏离 spec「不重启 Activity」，评审判可接受；如需严格按 spec，另派一次改造。
- **清空所有数据会归零 5 个 UiFlags**（下次冷启动回旧 WebView）：评审判可接受，如需保留开关另议。

### 4.3 已知未修（minor / nit，理由见评审 R4 §4）

- m1 书架章节预览显示 HTML 原文、列表未按最近阅读排序、封面未用真实封面。
- m2 分类名映射与 0.40 不一致（`fun`→娱乐 等）；m3 两套分享卡实现并存。
- m4 声音 / 震动开关在原生页无消费点；m5 更新页「忽略版本」无读取方、「检查中」不可取消。
- m6 API 24–28 导出权限；m8 部分页面仍在主线程发 SQL；m9 取消确认卡后未提示剩余数量。
- m10 统计分类条无百分比；m11 多选删书超过 3 张确认卡上限；m12 冷启动不读 `pref.scheme`。
- n1 仪表数值不变色；n3 `onBackPressed` 死分支。
- 观察项：原生确认卡未回写 WebView 镜像 `lilcount.v1`；确认卡遮罩不消费触摸；重建瞬间的 sink 窄窗口。

### 4.4 其它

- 记忆表无 `updated_at`（冲突检测用快照，已接受）；后续 schema v3 可补。
- 局域网端点：可用但本机未实测。
- 免费路由实现的波次：S3 W3 / W4 / W5 / W6（`subq-savant-1.4-free` 等），评审 approve、设备手测正常，未重做。
- 0.40.0 的发布包与本轮 0.41 开发包同版本号（未改 versionCode），发版前需用户同意升版本号。

## 5. 2026-12-18 追加：Phase 1 / Phase 2（Agent 模型配置 + 账本 0.40 复刻）

| 阶段 | 结论 | 评审文件 | 合并 commit |
|---|---|---|---|
| Phase 1 Agent 模型配置 + P1 修复 | approve（0 阻塞；12 条 minor 记录） | `design/agent/review-agent-model-config-20261218.md` | `79fd992`（实现 `80ce0ee`） |
| Phase 2 账本 0.40 复刻 | R1 changes-required（B1/M1/M2）→ 整改 → R2 approve | `design/agent/review-ledger-parity-20261218.md`、`design/agent/review-ledger-parity-r2-20261218.md` | `4a79670`（实现 `61d2a44`）、`9638375`（整改 `99a4e50`） |

- 单测：220 例 0 失败（+`S4AgentConfigTest` 10、`S3LedgerParityTest` 14）。
- 签名包：`out/LilCount-0.41.0.apk`，1,375,223 字节，SHA-256 `5e276ee23db30f26352146baad2c20e7133569a42033c729f9a4f17b421a4969`。
- 设备实测（emulator-5554，mock HTTP `10.0.2.2:18080`，`agent.allowLan=true`）：设置 → agent → 模型配置 → 填 baseUrl/key → 拉取模型（GET /v1/models，Bearer）→ 选 mock-chat（ctxWindow 自动 64000）→ 测试模型（POST /v1/chat/completions，pong）→ 401 分类（鉴权失败(401)）→ 保存 → 占位符 `sk-****1234` → agent 页「当前模型：mock-chat」；账本 0.40 对照（浅/深、360×800 / 390×844 / 411×914）：hero-top 今日/本月/日期、5 天窗、分类条、列表、记一笔/详情/删除确认/月份选择、编辑器三段、月份模式。
- 未验（留给用户）：真实厂商 key 的三协议连通、API 24–28 导出权限真机路径、真机音效/震动、大于 411dp 屏宽的观感。
- 遗留 minor：Phase 1 12 条（含「清除 key 后输入新 key 时 editClear 未复位」）；Phase 2 11 条（见 R1 §5）。

### 5.1 底部 tab 复刻 0.40（2026-12-18 用户追加）

| 阶段 | 结论 | 评审文件 | 合并 / 修复 commit |
|---|---|---|---|
| 底部 tab 风格排版（仅 `ui/TabBar.kt`） | approve（0 阻塞；3 条 minor 记录，不阻塞） | `design/agent/review-tabbar-parity-20261218.md` | 实现 `ab84d72` → 合并 `45bb5af`；协调者修复 `1883eb1`、`c90017c` |

- 内容：只保留「账本 / agent」两项（各 50%），视觉按 0.40（`.tabbar/.wheel/.wheel-blob/.tab`）：纸色底 `#F7F4EE/#15140F` + 顶 hairline `sep`、内容 62dp + 底部安全区、22dp 0.40 原路径图标 + 11sp/0.08em 标签、gap 3dp、底 padding 4dp、38dp 墨色胶囊（0.62 格宽、top 12dp、圆角 19dp）、200ms spring 滑动、选中反色；`choose` 触感 6 + key、`handleBack` 触感 6、`selectSilently` 静默；`TabState/TabChrome/TabBarOverlay` 与 `choose/selectSilently/handleBack` 签名语义不变。
- 偏差（spec §3.5 已定）：不做跟手拖动 / 甩动 / Gooey 拉长形变 / 文字 90ms 颜色过渡；图标圆角用 `quadTo` 近似（误差 < 0.1 viewBox 单位）；标签文案沿用 `agent`（非 0.40 的「对话」）。
- 设备实测（emulator-5554，浅/深；0.40 基线经 `flag.ledger=false` WebView 抓图）：两项等分、图标+标签纵向居中、墨色胶囊落在选中格且图标/文字反色、点 agent 胶囊滑到右格并切换到 agent 页、返回键回账本；与 0.40 六项版对比图标/标签/胶囊/顶线风格一致。
- 单测：222 例 0 失败（`S3TabBarTest` +2 例：`TabBarGeom` 几何与 0.40 常量）；`node --check app/assets/app.js` exit 0；签名包 `out/LilCount-0.41.0.apk`（1,377,001 字节，SHA-256 `66bfb245242673dfdd9bcdbc89b824c27492ecb9ac15f6f6871d84c2e27db1ac`）。

## 6. 2026-12-18 追加修复：W1–W4（review approve）

| 需求 | 评审结论 | 评审文件 | main 合并 |
|---|---|---|---|
| R2 书架补齐 0.40 + m11 多选删书 | approve（0 阻塞） | `design/agent/review-parity-fixes-20261218.md` | `ea13dd6`（W1 `12e9004`） |
| R3 记忆表 `updated_at`（schema v4） | approve（0 阻塞） | 同上 | `9c9a2ba`（W2 `6382c8c`） |
| R4 知识库关键词+向量混合默认开 | approve（0 阻塞） | 同上 | `ba2e5e9`（W3 `8f546b2`） |
| R1 Agent 页返回自动刷新 + 阅读器关闭刷新书架 | approve（0 阻塞） | 同上 | `4b6c54f`（W4 `8642d1e`） |

- 评审：全新 Codex 只读会话，**approve**（0 blocker / 0 major；4 条 minor 记录在评审 §3）；§10.6 本轮 `2a14e4c..ea13dd6` 新增行 0 命中，G 项通过。
- 单测：**29 个测试文件 / 248 例 / 0 失败**（`S4BookshelfTest` 5、`S4MemoryV4Test` 8、`S4KbHybridTest` 10、`S4AgentRefreshTest` 3）；`node --check app/assets/app.js` exit 0。
- 签名包：`out/LilCount-0.41.0.apk`，1,385,132 字节，SHA-256 `d09567187c5d884754c69fac5c7a123eb848e64e84168ac7fba3095407f406cd`；已覆盖安装到 `emulator-5554` 并冷启动无崩溃（保留数据）。
- 待用户验收：模拟器/真机手测四项（书架排序/封面/预览、模型保存返回刷新与导入后提示、记忆编辑冲突、知识库默认混合与 embedding 降级）；真实厂商 key/embedding 端点；未 push。
