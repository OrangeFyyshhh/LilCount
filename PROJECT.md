# LilCount · 项目进度与关键信息

> 最后更新：2027-01-01 · 版本 0.41.3（已发版：聊天 Markdown 文档式渲染 + 阅读选中问 AI）
> 新会话接手：先读这份，再动代码。

---

## 1. 这是什么

`LilCount`——一台 Android 手机上的本地记账 + 基金估值 App。
纯本地数据，不联服务器（只有基金行情走一次网络）。风格照 iOS：深色/浅色自适应、系统字体、弹簧动效、合成音效与震动。

- 安装包在手机上显示名：**LilCount**（包名 `com.orangefish.lilcount`，targetSdk 34）
- 目标设备：Android 手机（minSdk 24 / targetSdk 34）

## 2. 位置

| 东西 | 路径 |
|---|---|
| 工程 | 仓库根目录 |
| 前端页面 | `app/assets/index.html`（结构+样式，约 570 行） |
| 前端逻辑 | `app/assets/app.js`（约 2380 行，一个 IIFE） |
| 原生 | `app/src/com/orangefish/lilcount/*.java` |
| 资源 | `app/res/`（图标、widget 布局、shortcuts、主题） |
| 出包脚本 | `build.ps1`（Windows，唯一入口） |
| 环境恢复 | 无需；`build.ps1` 直接使用本机 SDK + JDK17 |
| 产物 | `out/LilCount-<ver>.apk` |
| 无头测试 | 仓库外的 jsdom 脚本（见 `docs/agent/`） |

## 3. 打包

唯一构建入口是 `build.ps1`，产物 `out/LilCount-<ver>.apk`。项目没有 Linux 协作者，
`build.sh` / `setup.sh` / `dl/` 为历史遗留，不维护、不作为交付依据。

```powershell
$env:LILCOUNT_KEYSTORE = "<共享 keystore 路径>"
$env:LILCOUNT_KS_PASS   = "<keystore 口令>"
.\build.ps1 -Version 0.40.0
```

实测环境（S0 之后）：Gradle 8.13 + AGP 8.13.2 + Kotlin 2.3.20；Android SDK（build-tools 钉 36.0.0、`compileSdk 36`）
+ 仓库外共享的签名 keystore（别名 lilcount）+ JDK 17。
PATH 上的 `java` 可能是 Java 8（跑不了 AGP 8），脚本一律用 `$Jdk\bin\java.exe`。

签名：keystore 放在仓库外并长期固定（别名 `lilcount`），`build.ps1` 从
`LILCOUNT_KEYSTORE` / `LILCOUNT_KS_PASS` 读取。**多 worktree 必须指向同一份**，
否则每份各生成一把 key，同包名装不上第二份。
变量未设置时可直接到本机工具链目录读取（见 `AGENTS.md §5`；位置记在未跟踪的 `.local-toolchain`）。

构建顺序（S0 之后）：`build.ps1` 三段——写 `local.properties` → `gradlew.bat :app:assembleRelease`
（AGP 托管 aapt2 / javac / d8 / zipalign / apksigner）→ 拷产物到 `out/`；`JAVA_HOME` 与签名变量只在调 gradlew 期间注入，结束恢复。
版本号唯一源仍是 `app/AndroidManifest.xml`（`app/build.gradle.kts` 从 manifest 解析后填进 DSL）。
`build.ps1` 末尾仍会自己跑 `apksigner verify --print-certs` 与 `aapt dump badging` 核一下包名/显示名。

## 4. 架构

**原生壳**（MainActivity）
- WebView 加载 `https://appassets.local/index.html`，由 `shouldInterceptRequest` 从 assets 供应
  - 关键：不能用 `file://`，否则 localStorage 不生效、早期直接闪退
- `Native` 桥（`addJavascriptInterface`）：

| 方法 | 作用 |
|---|---|
| `httpGet(url)` | 代发网络请求（绕开 WebView 跨域），带 UA 与 Referer |
| `readText(path)` | 读 `/sdcard` 下文本文件（早期导入用，现在入口已撤） |
| `saveImage(dataUrl)` | 把 canvas 图写进相册 `Pictures/LilCount/` |
| `updateWidget(json)` | 把今日/本月支出推给桌面小组件 |
| `setScheme("light"/"dark")` | 同步状态栏/导航栏颜色与图标明暗 |
| `finishApp()` | 网页把返回键处理完后再真正退出 |

- 返回键全部交给网页：`window.__back()`，语义是「先关弹层 → 再回账本 → 最后退出」
- 静态快捷方式：长按桌面图标「记一笔」→ intent extra `open=ledger` → `window.__openLedger()`
- 桌面小组件：4×1，读 `SharedPreferences("widget")` 里的 JSON，点按进入记账

**前端**：无框架、无构建，单页三文件（html / js / 字体）。所有状态在 `localStorage`。

## 5. 功能清单

**账本**
- 三态记录：支出 / 收入 / 存钱（应急金、定投、其他存钱）
- 按金额换算成本：金额 − 盈亏 = 成本（持仓页用同一思路）
- 顶部默认「今日」：选中日的支出大字 + 收入 / 存钱 / 结余三格；分段按钮可切「本月」
- 柱形轮播：本月每天三色柱，选中日居中并放大金额；左右滑动或点某天切换日期，账本数字、分类、明细一起跟着换；点「今日」随时回到今天
- 月份：点顶部的月份，弹出年份 + 12 个月网格，可自由挑月份看（未来月禁用）；也可用左右箭头翻月
- 分类占比条、按日分组的记录列表、点记录可编辑/删除、补记任意日期（记一笔默认跟随选中日）

**统计**
- 近 7 / 30 天切换；**收支双线折线（双轴：左轴支出、右轴收入，各自 0 到本区间最大值，互不换算、不归一化）** + 日均 + 笔数 + 单笔最高 + 连续记账
- 分类占比；存入单列，不计入支出
- **指标行与分类占比只算支出**，按日折线画收支两条（2026-12-16 A5 定案，落地口径见 `design/agent/spec-s3-ui-sidebar.md`）

**持仓**
- 按金额录（金额 + 累计盈亏 → 自动算成本、收益率）或按份额录
- 金额模式保存时按当时净值折算份额（`shares`），之后市值 = 份额 × 最新净值/估值；净值刷新会重算市值与累计盈亏
- 编辑金额模式时，金额/盈亏预填当前市值和当前盈亏，保存后成本基础不变
- 成本 / 估算份额 / 单位成本 三处展示
- 数据源：东方财富 `fundmobapi` 批量接口（NAV 净值、GSZ 盘中估值、NAVCHGRT）
- 刷新时机：进页面、保存后、每 60 秒（页面在前台）、App 回前台
- 离线：行情缓存到 localStorage（`lilcount.quotes`），断网继续显示并标「离线 · 时间」

**我的**
- 声音 / 震动开关；外观：跟随系统 / 浅色 / 深色（强调色已移除，固定系统蓝）
- 记录：年度总结（12 月三色柱、总支出/存入/收入、天数、最贵一笔、日均）、分享卡（canvas 1080×1350 存相册）、桌面快捷方式说明
- 数据：导出 / 导入（整段 JSON 文本）、清空

**账本外延**
- 年度总结里收入也进图；分享卡有品牌字样与分类条

## 6. 数据结构（localStorage）

- `lilcount.v1`：
  ```js
  {
    ledger: [{ id, ts, amount, cat, kind: "expense"|"income"|"save", note }],
    portfolio: [{ code, name, mode: "amount"|"shares",
                  amount, pnl, cost,        // 金额模式（进入时的快照）
                  shares,                   // 份额模式；金额模式也用于按净值跟踪市值
                  updatedAt }],
    prefs: { sound, haptic, scheme: "auto"|"light"|"dark" },
    // 旧的 accent 字段仍在老数据里，但已不再读取
  }
  ```
- `lilcount.quotes`：`{ at: 时间戳, q: { 基金代码: 东财返回对象 } }`
- 旧键 `strangeluv.v1` / `strangeluv.fundLog` / `strangeluv.fundRecent` 在启动时被自动搬到新键，搬完保留不删
- 去掉了「吃什么」后，旧数据 / 旧备份里的 `foods` / `picks` / `lastPick` / `hits` 都直接忽略：不报错、不写回、不主动删

## 7. 设计规范（改样式先看这里）

- 深色 token：`--bg:#000` `--bg-elev:#1C1C1E` `--bg-elev2:#2C2C2E`；浅色：`--bg:#F2F2F7` `--bg-elev:#FFF`
- 语义色：`--green` 收入、`--pink` 亏损、`--teal` 存钱、`--blue` 强调色（固定 #0A84FF）
- 圆角 22 / 16；弹簧曲线 `cubic-bezier(.32,.72,0,1)`
- 图标是内联 SVG，全部集中在 `app.js` 顶部的 `I` 映射表——换贴图只改这里
- 音效是 Web Audio 实时合成，没有任何音频文件；分类各有音色（餐饮偏木、交通偏硬…）

## 8. 版本轨迹（要点）

- 0.1–0.3：壳与装机验证。踩坑：`file://` 加载闪退 → 改虚拟 https 源 + INTERNET 权限
- 0.4：改名 strangeluv（当时的占位名），iOS 风格重做，emoji 换线性图标
- 0.5–0.7：月度翻页、分类占比、编辑账单、分组摇签、统计页；修结果卡占位、启动页不固定
- 0.8：存钱类型、年度总结、分享卡、食物时间线、分类音色、快捷方式、小组件（原生）
- 0.9–0.10：修统计把存入算进支出、启动固定回账本
- 0.11：新增收入类型与三色柱
- 0.12–0.13：持仓页（东财接口、原生 httpGet）、金额/份额双模式、离线缓存
- 0.14–0.15：持仓成本/单位成本展示、负数金额格式、删除持仓
- 0.16：金额改系统键盘、主题配色、去掉截图同步、持仓定时刷新（**此版有脚本缺陷，勿用**）
- 0.17：修 0.16 的残留引用（`icoSync`/`holdSync` 已删仍被引用，会白屏）
- 0.18：去掉五种强调色，只留浅色/深色/跟随系统；首页柱形图改横向轮播（先做成整周滚动，未居中）
- 0.19：修轮播滚动容器用错（`scrollLeft` 设在非滚动元素上）导致不居中的问题
- 0.20：账本默认今日、今日/本月切换、月份选择弹层；去掉柱形图的逐条动画减少卡顿
- 0.21：柱形图换天同步账本（数字/分类/明细跟着选中日）；持仓市值随净值刷新重算
- 0.22：柱形图可点选某天直接居中；看别的日期时再点「今日」回到今天；微调图例间距
- 0.23：持仓统一份额口径（市值/今日收益/单位成本都用同一 shares，之前单位成本和今日用的是「金额÷最新价」）；持仓详情标题去掉「· 更新」；列表里显示份额与净值
- 0.24–0.34：记账主链路打磨与基金估值页（详见提交记录）
- 0.35：**改名 LilCount 并换包名**（`strangeluv` 只是占位名）。改动面：桌面/标题/品牌字、分享卡签名、相册目录 `Pictures/LilCount/`、日志 tag、快捷方式与小组件文案；包名 `com.dsh.chishen` → `com.orangefish.lilcount`（含 `shortcuts.xml` 的 targetPackage、签名别名、源码目录）；localStorage 键迁到 `lilcount.*`，旧 `strangeluv.*` 启动时自动搬。**换包名 = 全新 App**：旧版必须先导出 JSON，装完新版再导入，两版可共存
- 0.36：**素纸换肤（Direction A）**——纸面/墨夜双主题、宋体数字、印刷五色、细线无圆角无投影；账本周视图选中日恒居第 4 格；移除「吃什么」页并固定 4 个 tab。统计折线只保留支出单线（修收入虚线越界），空态与 360×800 首屏一并收紧。S3 复审 approve（0 blocker / 0 major）
- 0.37：**新应用图标**——纸面手账 + 钱袋/金币的 1:1 插画，补齐 mdpi/hdpi/xhdpi/xxhdpi/xxxhdpi 五套密度；切换到新的仓库外 release keystore（旧 0.36 安装需先导出数据、卸载后重装）
- 0.38：**账本三栏按月 + 5 天柱状图**——收入/存钱改为「当月 1 日至选中日」累计（本月模式为整月），修掉选中 11/28 却看到 11/29 存钱的串日问题；结余保持历史累计。周视图 7 格改 5 格、选中日居中第 3 格、箭头按 5 天翻页，柱宽与字号同步放大。S3 评审 approve（0 blocker / 0 major）
- 0.38.1：**应用内自动检查更新**——冷启动查一次 `update.json`，有新版弹应用内更新层；
  下载、SHA-256 校验、安装全在原生完成，失败态给 Gitee / GitHub 双来源按钮（文案按 URL 推导，不硬编码厂商名）。「本版本不再提醒」存
  `lilcount.updateIgnored`，不新增权限、不动 `lilcount.v1`。经过 3 轮评审（3 major → 1 blocker → 1 minor）
  全部修完，S3 终审 approve（0 blocker / 0 major / 0 minor）；更新源切换 Gitee 后 S3 复审 approve。
  真机已验证：冷启动弹新版本 → 应用内下载 100% → 系统安装器 → 装成 0.38.1 → 冷启动清理 `pending_v2` 与 APK。
- 0.39：**0.39 三件套**——①统计页折线时间轴拖拽：跟随气泡（日期 + 当日支出），拖动预览、松手即撤，点击钉住；
  7/30 天两档；只弹气泡，不动日均/总额；无记录显示「无记录」。②底部导航改 **Gooey 经典胶囊**（四格定格 + 墨胶囊两段式：
  90ms 拉长 / 168ms 收缩、总时长 240ms）：横向拖动 1:1 跟手、慢拖就近落位、快拖按甩动多走一格、90ms 反馈限流、纵向手势交还页面滚动；
  每跨一格 `audio.key()` + `haptic(6)`。③分享卡改 canvas 2D 折纸：点一下折两折 → 纸飞机 → 按住上滑 ≥46px 放飞 → 存相册；
  导出仍 1080×1350；素纸配色；卡面小标题改「本月收支」，主金额沿用 0.38.1 口径（支出 + 收入，存钱单列，未存钱时仍显示 `存入 ¥0.00`）。
  设计定稿 `design/tab-wheel/spec-gooey-c.md`。评审轨迹：S3 初评 `0 blocker / 1 major / 2 minor / 2 nit` → r2
  `1 blocker / 1 major / 2 minor / 2 nit`（新发现触摸隐式捕获转交的 `lostpointercapture`）→ r3
  `0 blocker / 1 major / 0 minor / 0 nit` → r4 `0/1/0/1` → r5 `0/1/0/0`，四轮都是同一条
  `spec §3.1`：预热点落在某条手势的 `pointerdown → pointerup` 里。最终收敛成单变量 `heldPtr`（39 增 / 46 删，
  删掉 2s 看门狗与全部时间启发式）。评审文件在 `design/tab-wheel/review-gooey-c-20261204*.md`。
- 0.40.0：**阅读器**（TXT / EPUB 解析 + 书架与全屏阅读页，底部第 5 格）首次发版。EPUB 正文图按 `?w=1280` 缩放、
  竖拍照片按 EXIF 转正（缓存键带代数 `-v2`，旧缓存不命中就重算），封面 `?w=240`。修掉大图采样只降不补（放大后画面糊）、
  0 尺寸图写坏宽高、章尾图片页读不到、首次导入误报空间不足、EPUB 封面 404、压缩炸弹可绕过上限、导入中退出崩溃。
  评审轨迹 S3 r1 `2 blocker / 4 major` → r2 `1 blocker` → r3 `approve`；图片缩放那轮 r1 `1 major`（`inSampleSize` 只降不补）→ r2 `approve`。
- 0.41.0（2026-12-20 已发版）：**agent 化 + 原生 View + 黑白单色双主题**。
- 0.41.1（2026-12-20 已发版）：修正 0.41.0 首包 `UiFlags` 默认全关导致新装回旧 WebView 的问题，原生页默认全开。
  - S0（2026-12-16）：构建链路换 Gradle + Kotlin + AGP；`review-s0-20261216.md` approve，用户在模拟器上验收通过。
  - S1（2026-12-16）：`localStorage` → SQLite（`DataStore` / `Schema` / `Migration` / `SqlTool` / `FtsTokenizer`）；
    独立复核 `review-s1-independent-20261216.md` changes-required → 修复 → `review-s1-fix3-20261217.md` approve。
  - S2（2026-12-17）：agent 运行时（三协议 / SSE / 单工具 run / 上下文 / 桥 / 对话页）+ 数据面（会话 / 记忆 / 知识库 / 方案 / 确认卡 / 主动指正）；
    `review-s2-20261217.md` changes-required（B1–B4）→ 修复 → `review-s2-fix-20261217.md` approve。
  - S3（2026-12-17 至 12-18）：UI 逐页换原生 View（账本 / agent 对话 / 侧边栏 9 入口 / 阅读器 / 分享卡，W1–W6）；
    `review-s3-20261217.md` changes-required（7 major）→ 修复 A/B → `review-s3-r2-20261218.md` changes-required（C1–C3）→
    修复 C → `review-s3-r3-20261218.md` changes-required（C4）→ 修复 D → **`review-s3-r4-20261218.md` approve（S3 可验收）**。
  - 阶段验收方式：用户定「一次性验收」（§12.20）；收尾记录与验收清单见 `design/agent/acceptance-20261218.md`。
  - 黑白单色双主题（2026-12-19，§12.29）：`design/bw-theme/spec.md` + `review-20261219.md` approve；全 app 零色相、墨黑 / 白 ↔ 纸白 / 黑两套反相单色主题，系统栏 light flags 同源。

## 9. 安装与验证

- 安装：文件管理 → 安装包 → 点 apk → **必须手动**勾「已了解应用的风险检测结果」再点「继续安装」。系统安装页对自动化是只读的，只能 handoff 给用户点
- 安装后首次打开若停在奇怪页面，多半是无障碍 id 过期导致的误点，不是 App bug
- 无头验证：
  ```bash
  cd <jsdom 测试目录> && node theme.js               # 主题 + 记账
  node hold2.js                                       # 持仓金额/份额与离线在线
  ```
  jsdom 里把 `HTMLCanvasElement.getContext` 打桩为 null，`window.Native` 按需伪造

## 10. 坑

- **构建环境**：只用 `build.ps1`（本机 SDK + JDK17）。`build.sh` / `setup.sh` / `dl/` 是历史遗留，不维护；
  若 `build.ps1` 报缺 SDK/JDK，按 `README.md` 的 `-AndroidSdk` / `-Jdk` 参数指过去
- **Java 引用 R 类**：新增 res 后必须先 `aapt package -m -J out/gen` 生成 R.java 再 javac，否则 `package R does not exist`
- **删 UI 元素要清引用**：0.16 就栽在这里，`$("icoSync").innerHTML` 抛 null 让整个 IIFE 中断
- **版本号写在 AndroidManifest.xml**：`build.ps1 -Version 0.21` 只决定文件名，不会改内部 versionCode/versionName；每次发版先改 manifest，否则系统显示「已安装该版本」
- **WebView 请求外网**：浏览器侧 fetch 会被 CORS 挡，必须走 `Native.httpGet`
- **WebView 桥的零参方法**（2026-12-03）：`@JavascriptInterface` 是按**实参个数**反射匹配的，`Native.x(undefined)`
  会让零参方法抛 `Method not found`。`nativeCall` 必须按 `arguments.length` 分派（只传 method → 0 实参），
  且 catch 不得静默吞错（记进 `window.__nativeErrors` + `console.error`），否则版本号空白、安装/取消全部无声失效
- **应用内安装权限**（2026-12-03）：Android 8+ 必须声明 `REQUEST_INSTALL_PACKAGES`，否则
  `canRequestPackageInstalls()` 抛 `SecurityException`、`InstallStart` 直接拒绝拉起安装器；该检查本身也要在 `try` 内，
  抛错时按 `need_permission` 引导开权限
- **`date` 输入**：用原生 `<input type="date">`，WebView 自带的深色 picker 需要 `color-scheme: dark`
- **隐私脱敏**（2026-12-02）：`AGENTS.md §10` 定义出口规则（GitHub + OSS）。已处理：`build.ps1` 日志不再打印
  keystore / JDK 绝对路径；`.gitignore` 补上 `*.keystore` / `.env*` / `secrets*` 等；评审清单新增 H 节。
  历史 `4f20ab6` 已把评审报告里的 `<repo>` / `<toolchain>` 占位替换完成，`.orca-outbox/` 与 `out/` 未入库。
  **未发现已提交的真实 API Key**；后续任何 Key 泄露先吊销再清历史。提交前跑 `AGENTS.md §10.6` 三条扫描。
- **分享卡主金额口径**（2026-12-04）：卡面沿用 0.38.1 的「支出 + 收入」，不要顺手「对齐统计页」改成只算支出——
  改口径属于用户未要求的语义变更（S3 曾按 major 打回）。统计页仍是只算支出，两边口径不同是设计意图。
- **多入口共用的交互状态**（2026-12-04）：指针 / 点击 / 键盘 / `setIndex` 四条入口共用的东西不要放共享变量，
  改成单次调用的参数（例：`settleTo(t, { silent: true })`）。否则吸附被 `pointerdown` 打断后 `mute` 会留在 `true`，
  静默吞掉下一次落位的音（S3 r3 minor）。
- **触摸的隐式指针捕获**（2026-12-04）：手指按下时隐式捕获落在 svg / span 上，之后 `setPointerCapture(host)` 会让
  **旧目标**发一个 `lostpointercapture` 并冒泡到 host。若把它当成「host 丢捕获」就会当场取消拖动（胶囊不跟手、松手不切页）。
  判据要同时看 `drag.captured` 与 `e.target === host`，并且 `captured = true` 必须写在 `setPointerCapture()` **之前**。
  **这类问题鼠标测不出来**——鼠标没有隐式捕获，必须用 `Input.dispatchTouchEvent` 走真实触摸管线（r2 blocker）。
- **`AudioContext` 首次构造不能落在手势里**（2026-12-04）：首次 `new AudioContext()` 是新进程 80–170ms、后续 10–15ms 的长任务。
  放在 `pointerdown` 里会跨过快速点按的抬起，把 `pointerup` 排队（实测首帧 330–416ms）；放在 `pointermove` 的跨格反馈里
  同样是「手势窗口内构造」，会掉帧并触发 autoplay 警告。正确做法是手势期间完全不构造（`tone()` 遇到未建 context 直接返回，
  `warmAudio()` 见 `heldPtr !== null` 也返回），落位后 `setTimeout(0)` + `rAF` 再预热；
  代价是冷启动第一次手势没有声音，第二次起恢复（`spec-gooey-c` §3.1）。
- **别用「检测 + 修复机制」补状态**（2026-12-05）：r3–r5 连续三轮打回，都是同一个根因——用手势局部标记代表
  「手指还按着」，于是总有入口（跨格反馈、warmLater 重排、抢页 cancelDrag）漏掉。最后收敛成一个变量
  `heldPtr`：`pointerdown` 记下、`pointerup`/`pointercancel`/`endDrag` 清掉，所有预热路径只读它，
  逻辑从 123 增/5 删降到 39 增/46 删。中途还加过 2s 看门狗（`ptrHeldAt` + `blur`/`visibilitychange`），
  结果 3s 长拖动被误杀，又改成「最后活跃时刻续期」——全是给不可靠的检测打补丁。**优先让状态能被覆盖写自愈，
  而不是检测异常再修**；顺带：任何「顺带预热」的改动要检查所有调用点，曾把 `warmAudio()` 放进 `cancelDrag()`，
  导致启动时 `resetView()` 就建了 context（`probe-ctx-start.js` 抓到）。
- **全新进程第一个 target 的首帧会偏高**（2026-12-05）：`AudioContext` 冷构造 166–176ms 落在落位之后的 rAF 里，
  会把「落位后第一帧」推到 430–480ms，但 `#p-*.active`（落位帧、切页）本身仍是 260–275ms。
  测首帧指标要**每次开全新 Chrome 进程**并区分 `upToActive` 与 `firstFrame`；同进程后续 target 全部 259–284ms。
- **阅读器 `.idx` 同 `src` 重复条目会静默丢图**（2026-12-14）：零文本块（纯 `<img>` 段）不推进 `src`，`sanitize` 对每个块级
  开标签都记一条 → `.idx` 出现两条同 `src`，`srcAt` / `slice` 的「最后一个 `src ≤ offset`」取到后一条，前一条的 HTML 整段被跳过。
  症状是「纯图片页在阅读页里整页消失，但 `cN.html` 里确实有 `<img>`」——导入成功、落盘正确、读不出来，最难查的那类。
  修法：写 `.idx` 时同一 `src` 只留第一条（`sanitize` 与 `rebuildIdx` 两处同改）。
  **教训：fixture 必须覆盖「零文本块」，只测「每段都有文本」的章会全绿。**
- **阅读器 `slice` 的预算必须从 `offset` 计**（2026-12-14）：`start = marks[at][0] ≤ offset`，`start..offset` 这段本就属于
  本次请求；预算按 `limit` 计会少给 `offset − start` 个源字符，返回块停在 `offset` 之前，C 侧按「首块 `start` − `RD_SEG`」
  向上补就够不到首块起点，留**永久缺口**（实跑 500 字永远读不到）。修法：
  `walk(body, from, limit + (offset − marks[at][0]))`。
- **阅读器 `inSampleSize` 选反了方向**（2026-12-15）：`while (longest / sample > maxEdge) sample *= 2` 取的是
  「最小的 2 的幂使结果 ≤ 目标」，采样完已经小于目标，后面的 `createScaledBitmap` 永远不触发：
  3000×2000 只出 750×500、8000×8000 只出 1000×1000（真机实测）。修法是「取最大的 2 的幂使结果仍 ≥ 目标」
  （`while (longest / (sample * 2) >= maxEdge)`），差额交给 `createScaledBitmap` 精确缩。
  **教训：JVM 桩如果忽略 `inSampleSize`，所有缩放断言都会假绿——桩必须模拟它，或者只认真机像素。**
- **EXIF 方向与缩图/占位三处必须同源**（2026-12-15）：`BitmapFactory` 解码再用 `compress` 重编码**不写回**
  orientation，竖拍封面会被压成横躺；`inJustDecodeBounds` 拿的是原始像素，直接写 `img width/height` 会让
  Chromium 转正后横→竖跳变。三处一起改：URL 带 `?w=`、`scaled()` 先转正再缩、`bounds()` 对 5–8 交换宽高，
  且 `.t/` 缓存键要含 `-o<ori>` 与算法代数（`-v2`），否则旧的错向/低清产物会一直命中。

## 11. 待办 / 未定

- **账本页 UI 完整复刻 0.40（2026-12-18 用户定案，见 §12.22）**：S3 原生账本按新 token 重画，用户验收时判定偏离 0.40 经其调整的视觉与交互细节；保留原生性能（Android View + SQLite，不退回 WebView），原生 `LedgerScreen` 必须 1:1 复刻 0.40 WebView 账本（含记一笔 / 月份选择 / 分类条 / 5 天柱形窗口 / 字体配色间距圆角动效音效等全部细节）。**2026-12-18 用户追加指示：先不动 UI，优先功能完善；随后确认功能需求并要求恢复复刻。复刻口径补充：对照上一次发布版本（0.40）UI 复刻，唯一导航差异是主界面底部 tab 只能看见「账本」和「agent」，其它界面全部收进侧边栏（不复制 0.40 的多个底部 tab）。**
- **原生 UI 缺模型配置入口 + agent 配置功能完善（2026-12-18 用户拍板，见 §12.23）**：S3 设置页只有反馈 / 数据 / 更新 / 分享 / 危险区，没有 provider 配置；需按 §12.23 在侧边栏「设置」的 agent 类别中补齐模型配置（多套命名配置、key、模型选择/拉取、测试模型等）并一并修 P1 功能缺陷。
- **S3 之后（2026-12-18 收尾记录，完整清单见 `design/agent/acceptance-20261218.md`）**：
  - **R8 暂不开**（用户未拍板）：`isMinifyEnabled = false` 不变，留作独立可回退的小任务再评估。
  - **真机复验**：模拟器（`Orca_API_36`）已覆盖的写在验收清单里；未知来源安装、真实行情网络、帧率 / GPU、权限弹窗时序仍需真机。
  - **API 24–28**：FTS4 ICU **2026-12-18 用户定案：不再列为问题、不修复**（新系统可用即可；运行时自动切 bigram 兜底保留，旧系统不专门补验）；导出权限 m6 已在 Phase 1 修复。
  - **桌面小组件占格**：Pixel Launcher 模拟器上 2×2，spec 写 4×1，provider 元数据 target 3×1，待定改 spec 还是 provider。
  - **局域网端点**：agent 模型与 embedding 端点可用局域网地址，本机未实测；用户自有 baseUrl 由用户在设置里填。
  - **免费路由实现的波次**：S3 W3 / W4 / W5 / W6 在 deepseek 无额度时用了免费路由（`subq-savant-1.4-free` 等），
    评审已 approve、设备手测正常，未重做；之后的修复波次改用 `deepseek-v4.1-flash`。
  - **S3 剩余 minor / nit 与观察项**：见 `design/agent/review-s3-r4-20261218.md`（含 WebView 镜像不回写、遮罩触摸穿透等）。书架 m1/m11（最近阅读排序 / 真实封面 / 章节预览 HTML / 多选删书确认队列）已于 2026-12-18 修复（见 §12.26）。
  - **记忆表 `updated_at`**：2026-12-18 已完成（schema v4 迁移 + 写入/状态更新刷新 + 冲突检测改用 `updated_at`；见 §12.26）。
  - **主题切换用 `recreate()`**：偏离 spec「不重启 Activity」，已保留运行时与可见状态、评审判可接受，待用户复核。
- 浅色主题的观感还没经用户肉眼验收（对比度、灰阶层次可能要调）
- 柱形图目前只覆盖当前查看月份；跨月浏览要用月份选择器
- `app.js` 里仍有多段历史重复代码（持仓、外观各两份），改这些模块要两处都改；分享卡已在 0.39 收敛为单份 `renderShareSheet()`
- 桌面小组件需要用户自己在桌面长按 → 微件 → 拖出来；拖出后数据才会刷新
- 截图 OCR 同步方案已放弃（用户改为「金额 + 盈亏」手输，离线可用）；`readText`/导入入口仍在代码里但 UI 已撤
- 可继续做：快捷模板（早餐 8 元这类点一下就记）、预算与超支提醒、统计里加收入分类、分享卡多做几种版式
- **阅读器待办（S3 r2 评审留下，2026-12-14）**：`deleteBook` 对坏 id 仍返回 `__ERR__io`（spec 写 `__ERR__badid`）。
  不改的理由：C 第一版不调用它，在 `MainActivity` 里判 id 要么复制一份 `ID_RE`、要么超 60 行预算；
  等真要接「删除书」功能时，连同 `BookStore.delete` 的返回值一起改。
  另两条按 nit 保留：只有空标签的章（`<p></p>`）显示空白而非「这一章是空的」；单个块超过 72k 源字符时
  C 的常驻上限会被突破（不影响正确性，待真实书确认）。
  **r3 复审（approve）新增三条待办**：`badIdx` 只校验 `src` 严格递增，不校验 `html` 下标越界
  （严格递增但内容坏掉的 `.idx` 不会自愈，只可能来自外部篡改）；`cutUnclosedDrop` 对无 `>` 的畸形
  `<script` 只会转义、不会截断；只有空标签的章可在 C 侧改判「可见文本为空」。
  **图片缩放那轮（2026-12-15，approve）留下五条**：① EXIF APP1 落在文件前 64KB 之外时读不到方向
  （扫描/修图软件导出的大 EXIF 可能触发，表现为不转正而非崩溃）；② 同 id 的旧书 `reused` 不重解析，
  竖拍占位修正只对新导入生效，旧书要删掉重导；③ 章内 `<base href>` 未解析（基线 sanitizer 的边界）；
  ④ `.t/` 缓存的临时文件用固定 `cache+".tmp"`，并发写同一张图时最坏是重复计算，未见写坏；
  ⑤ `0x0112` 只接受 SHORT（type==3），LONG 型 orientation 按规范拒绝——宁可丢失方向也不误读。
- **发版默认双发（见 `AGENTS.md` §11）**：同一个 APK 同时发 GitHub Release（`v<ver>` 标签 + 安装包，归档用）与
  Gitee `master`（`update.json` + `dl/LilCount-<ver>.apk`，App 实际更新源）。`app.js` 的 `UPDATE_JSON_URL` 指向
  `https://gitee.com/<owner>/lil-count/raw/master/update.json`。先改 `AndroidManifest.xml` 版本号再用 `build.ps1` 出签名包，
  两边 `sha256` 必须一致。国内直连走 Gitee 已验证；阿里云 OSS 暂不上传。
- 自动更新未覆盖的真机项：下载/取消/断网/SHA 失败、装完重进 App 后 `pending_v2` 与 APK 的清理、360×800 布局。
  安装器拉起与权限引导的根因已修（`REQUEST_INSTALL_PACKAGES` + `install()` 的 `SecurityException` → `need_permission`），
  还差一次真机复验（需要真实的新版本包）。
- **0.39 收尾遗留**：
  - **已发布的 0.39 带 r6 的 2 个 major，0.39.1 已修**（代价不是「多静音一次」）：
    `M1R-4` 系统吞一次 `pointerup` 后 `drag` 残留，旧 `pointerdown` 的 `if (drag) return` 让新序列无法覆盖，
    整条底部导航点/拖都失效，直到返回或重进 App；`M1R-5` `pointerup`/`pointercancel` 不校验 `pointerId`，
    第二根手指抬起会清掉主指的 `heldPtr`，主指仍按住时跨格音会在手势窗口里构造 `AudioContext`。
    修法是两处都只补 pointerId 判定、不新增状态变量：`pointerdown` 只在同 id 时早退（不同 id 重建会话），
    两个 host listener 只清自己的 `heldPtr`。评审见 `design/tab-wheel/review-gooey-c-20261205-r6.md`（打回）
    与 `review-gooey-c-20261205-r7.md`（approve），增补 spec `design/tab-wheel/spec-gooey-c-addendum-20261205.md`。
  - **0.40.0 已出签名包并双发**：`out/LilCount-0.40.0.apk`（296,190 字节，versionCode 42 / versionName 0.40.0），
    `sha256=606c7d482aeb715ffafd17189bb9c75972170f0489f147cc3ca0bd24a5fc8053`；Gitee `master`（`update.json` +
    `dl/LilCount-0.40.0.apk`）与 GitHub Release `v0.40.0` 是同一份，两边回下载 sha256 / 大小一致。
    签名证书与 0.39.1 同一把（`SHA-256 255f63d8c75e579c6c23258b86f475b636aae192449ad1abff8363f328033d28`），可直接覆盖安装；
    `v0.39` / `v0.39.1` 标签未改写。
  - **0.39.1 已出签名包并双发**：`out/LilCount-0.39.1.apk`（267,518 字节，versionCode 41 / versionName 0.39.1），
    `sha256=f2b5b90c5628271b2e96ccef008a701d22fc13644c53f537cb07a21a89391196`；Gitee `master`（`update.json` +
    `dl/LilCount-0.39.1.apk`）与 GitHub Release `v0.39.1` 是同一份，两边回下载 sha256 一致；`v0.39` 标签未改写。
    真机待验（§7.10）：拖动中被系统吞一次抬手（如下拉通知栏）→ 抬手 → 再点 / 再拖应立即恢复，不需返回。
  - 0.39 已出签名包并双发：`out/LilCount-0.39.apk`（267,518 字节，versionCode 40 / versionName 0.39），
    `sha256=2a9c8dda29fadd00e0d8421d4a4cb594173d44ee68e3af97517f38ab6f2dd7ab`；
    Gitee `master`（`update.json` + `dl/`）与 GitHub Release `v0.39` 都是这一份，两边回下载校验一致
  - 真机待验：分享卡折叠四段手感、上滑放飞、胶囊两段式在低端机的帧率、Android 返回键与 `pointercancel` 的实际先后、
    首次 `AudioContext` 在真机的构造耗时与冷启动首击是否仍 ≤320ms
  - 冷启动后第一次手势没有落位音 / 跨格音（第二次起恢复），是 320ms 硬约束换来的代价，已与用户确认，记此备查
  - `.switch` 开关仍是 11px 胶囊 + 圆形钮，是底部导航之外唯一的非 0 圆角形状（spec §9 列为本轮已知例外，要收口需单独拍板）

- **S0（Gradle 骨架）遗留（2026-12-16 评审 `approve`）**：
  ① **真机复验**：自动更新的未知来源安装、真实行情网络、帧率 / 性能、GPU 差异、权限弹窗时序——
  S0 验收设备是 API 36 模拟器（`Orca_API_36`），这几项未在真机验证；
  ② **桌面小组件占格**：Pixel Launcher 在模拟器上把 widget 放成 2×2，而 spec 写 4×1、现有 provider 元数据是 target 3×1
  （`app/res` 未改）——需定是改 spec 还是改 provider；
  ③ 评审的 5 条非阻塞观察与 7 条偏离见 `design/agent/review-s0-20261216.md` §5。

### 素纸换肤（0.36）留下的尾巴（S4 评审归档）

- `.switch` 开关仍是 11px 胶囊 + 圆形钮，是全页唯一的非 0 圆角形状（spec §5 只豁免「头像 / tab 选中点」）
- 支出分类有 6 个，spec 五色表只有 5 个色：`好玩` 暂时回退三级墨 `--label3`；下一版补 `--c6`
- 分享卡已改 canvas 2D 折纸（0.39）：旧深色渐变 + iOS 色已随 `buildShareCard()` 一起删除，本轮销项；`CATS[].color` 字段现在没有任何渲染路径在用（先留在表里，删不删看下一版）
- **统计口径已改为「只算支出」**（日均 / 花在哪占比 / 单笔最高 / 笔数）：旧口径把收入也算进分母，会让「日均支出」含工资、占比与构成条打架。超过纯换肤范围，记在这里备查
- **按日折线画收支两条（双轴）**（2026-12-16，A5 定案）：左轴支出、右轴收入，各自 0 到本区间最大值，互不换算、不归一化；与上一条不冲突——指标行与分类占比仍只算支出。落地口径见 `design/agent/spec-s3-ui-sidebar.md`
- 年度总结从「每月 3 根柱」改成「12 柱同色 + 当月绿」（spec §8），收入/存钱只在 `存下 ¥x · 收入 ¥y` 文字里

### 协作流程的前置（已定案）

- **构建与签名**：只用 Windows 本机 `build.ps1` + 仓库外共享 keystore，已解决。项目没有 Linux 协作者，
  `build.sh` / `setup.sh` / `dl/` 属历史遗留，不维护、不再列为待办，也不再讨论 proot/WSL。
- `app.js` 未拆模块：2400 行单 IIFE，两个 worker 同时改必冲突。拆成 `icons/state/ledger/stats/fund` 后，并行才从「理论上可以」变成「实际不冲突」
- `design/` 目前只有 README，第一个 feature 的 `spec.md` 尚未产出
- 无自动化测试：只有 `node --check` 与 jsdom 半手工脚本，评审要自己跑验证

---

### 2026-12-21 后续待办（用户确认先留待办，后续再取舍）

- **会话历史**：重命名、置顶、删除（本轮历史入口只做列表 + 打开/继续对话）。
- **阅读器必要能力缺口**（对照 Legado / KOReader / Librera / ReadEra / Moon+ Reader 等成熟项目，后续由用户取舍）：书签与划线/笔记、全书搜索、字号细分档/行距/段距/页边距/字体选择、目录展示每章进度/已读位置、TTS 朗读、定时自动翻页、云同步、导出笔记、独立亮度控制。本轮仅补「相邻章节预加载/缓存」（自动切章性能必需，不列待办）。

---

## 12. Agent 落地决策（2026-12-15 与用户确认，已定案）

> 这一节是 agent 化的全部已拍板结论。派单、设计、评审都以此为准；未定项见 §12.13。
> 设计稿由 Codex 产出（`design/agent/`），pi 只读不写。

### 12.1 形态与工程

- 定位：**面向个人财务的私人金融助手**，不做泛智能体。
- **纯端侧直连**：不部署任何后端/服务器。端侧跑 agent 循环（协议适配 / 流式解析 / 工具执行 / 记忆读写 /
  检索 / 上下文拼装）；**模型推理在云端**，端侧不跑 LLM 本体。
- **UI 换原生 Android View**（不用 Compose、不用 WebView）。原 WebView 前端（`app.js` 171 KB +
  `index.html` 45 KB）作废重写；`design/` 下既有 12 个 feature 的设计稿降级为参考图，Codex 需为新 UI 重新出设计。
- **语言与构建：Kotlin + Gradle**。`AGENTS.md §2.7`（禁 Gradle）与 `§5` 构建红线需同步修订（修订文本待用户过目）。
- **可保留的 Java 数据层**：`BookParser` / `BookStore` / `BookServer` / `UpdateManager` / `WidgetProvider` /
  `App` / `CrashActivity`（Kotlin 工程内可混编或逐步移植），阅读器的解析与排版数据层不重写。
- **导航**：只留两个 tab「账本」「agent」，其余全部收进隐藏侧边栏（统计 / 持仓 / 书架 / 方案 / 记忆 /
  知识库 / 外观 / 设置 / 分享卡 / 更新）。
- **minSdk 保持 24**（不砍老机型；代价是系统 SQLite 的 FTS5 不可假定可用，需实测，必要时退 FTS4 或自带 SQLite）。
- 性能目标：**最少的代码、最完整的实现**。性能杠杆按收益排序：原生 SSE 流式 → SQLite 索引 + 命中片段裁剪 →
  后台建索引 → 上下文裁剪与记忆分层 → 流式上屏节流。

### 12.2 模型与协议

- 三协议，各带预设 baseUrl 前缀，用户可改（只改 host/前缀，路径后缀由 app 拼）：
  OpenAI Chat Completions `https://api.openai.com/v1` → `/chat/completions`；
  OpenAI Responses `https://api.openai.com/v1` → `/responses`；
  Anthropic Messages `https://api.anthropic.com/v1` → `/messages`。
- **BYOK**：用户自填 key，存本机；用户喜欢哪家用哪家，我们只做好协议与填 key 的入口。
- **单模型**，不做多模型分工。
- **流式输出必须**（原生 SSE；现有 `Native.httpGet` 只有同步 GET，需新写）。
- baseUrl 通用 ⇒ **顺手支持 Ollama / LM Studio**（局域网/本机 OpenAI 兼容端点），需一个显式开关允许局域网明文 HTTP
  （Android 9+ 默认禁明文），不做全局放开。
- **超时**：默认 60s；模型可自设，不超过上限。
- **key 判定**：401/403 = 失效；429 = 限流，不判失效。
- **断网 / 超时 / key 失效降级**：只返回检索到的原文 / 数据片段，**不生成**（零幻觉）。
- 成本不在项目考虑范围（app 免费开源，用户自付模型费用）。

### 12.3 提示词：零约束

- 运行时描述控制在 **约 200 词，纯描述、零规则**；不注入行为约束、不写"你应该…"。
- **不内置投资建议口径**：概念与风险解释、资产配置比例、买卖方案都只在用户问到时才展开。
- 做法对标 [microsoft/FreeHand](https://github.com/microsoft/FreeHand)（AgentOpt 系列）：200 词运行时描述 +
  一个工具 + 模型自管上下文 + 每轮给模型看仪表（上下文占用 / token / 耗时）。论文报在 5 个 benchmark ×
  3 家前沿模型上分数最高、成本最低、最快；**但明确指出弱模型上结论反过来**（传统 harness 更好），
  且其战绩来自 bash/代码类任务，迁移到结构化财务数据 + 书文本**未经验证**。
- 照搬：零规则提示、工具极简、**模型自管上下文**（自动压缩默认关，仅在装不下时兜底；完整对话记录照样存盘给用户看）、
  每轮仪表、模型自设超时。
- **有意偏离 FreeHand 的三点**：① 工具不是 bash，而是封闭小命令语言（手机上无 shell，且不能给模型真 shell）；
  ② **写操作必须确认卡**（Freehand 无沙箱无审批，它跑在能 git 回滚的机器上，我们动的是用户的账本）；
  ③ 记忆仍走 §12.5 的三态治理（Freehand 让模型自己管记忆，我们不允许黑箱）——折中为**写入要审批、读取由模型自决**。

### 12.4 工具集（一个工具 + 封闭小命令语言）

不写业务语义工具（不写 `月度汇总` / `分类排行` / `持仓盈亏` 这类），只给数据原语 + 清晰环境描述：

| 命令 | 作用 |
|---|---|
| `sql "<查询>"` | 只读查账本 / 持仓 / 方案 / 记忆 / 书籍分块与 FTS 索引 |
| `book search "<词>" [--semantic]` | 检索书（关键词或向量） |
| `book read <书id> <章> <起-止>` | 读原文片段 |
| `http get <url>` | 联网（**已允许**） |
| `memory recall <id>` / `memory propose` | 记忆按需召回 / 提议写入 |
| `proposal show` / `proposal propose` | 方案查看 / 提议修改 |

- 关键洞察：**让模型写 SQL、让 SQLite 算**——财务场景最怕模型心算加减乘除，SQL 聚合是确定性的。
- 安全边界：只读连接、表白名单、强制行数上限、查询超时、执行失败把原始报错返回给模型让它自修。
- 权限：**可读可写；写和删一律出确认卡**（删除类永远要确认）。
- **已确认采用**（用户 2026-12-15 拍板）：单工具 + 模型自己写只读 SQL 查账本。注意该范式来自 Freehand 的 bash/代码类
  benchmark，迁移到财务数据场景未经验证，先只做单工具模式，弱模型翻车再加兜底开关。

### 12.5 记忆

- **不引入 hindsight / Mnemosyne**（都是 Python 服务端框架，依赖常驻进程与外部库，端侧跑不了）；做极简自研：
  SQLite 一张表 + 状态机 + 时间戳。
- 存储：本机 SQLite，**不加密**（数据全部在用户本地）；**导出 / 导入 JSON 单文件**，与账本导出并排。
- **三态**：在用 / 待处理 / 归档。模型抽取的记忆默认进「待处理」，由用户选择是否启用；长时间未处理、
  或超 1 个月命中度低 → 归档；归档后 1 个月未被用户主动取出则完全删除。
- **分类：只做「用户相关」，不做环境相关**（不做泛智能体）。
- **只存用户自述事实，不存模型对用户的评价或推断**（防"讨好用户"）；每条带来源对话 + 时间，注入时标注为「用户自述」。
- **检索：按需 `recall(id)`**，不每轮全量注入（这是"hermes 被自己记忆带偏"的根因）；另有一层**极小常驻档案**
  （称呼 / 时区 / 货币 / 常用账户，几十 token）不参与检索、永远注入，保证核心偏好不会召回失败。
- **完全公开**：记忆页可查看 / 编辑 / 删除每一条，不允许黑箱。

### 12.6 知识库（书架）

- 导入新书**静默后台建索引**，进度与状态在知识库界面可视化。
- 检索：**关键词（SQLite FTS）+ 向量（embedding）混合**；向量是**可选增强**，用户可关（省 API 费用）。
- 向量存储：**int8 量化**，约 0.75 MB/本，100 本 ≈ 75 MB（fp16 ≈ 150 MB，fp32 ≈ 300 MB）；可整体关闭退回纯关键词（0 MB）。
  **硬上限 150 MB**（留一倍余量；超出时提示用户关向量或删书）。
- embedding 端点：**允许单独配一个 OpenAI 兼容端点**（Anthropic 无 embedding 接口）；未配则自动降级纯关键词。
- 规模目标：**上百本书不影响性能**。
- 提问范围：**书 + 财务数据**，且不限制模型能力（不被财务数据和书内容拉低问答质量）。
- 「符合用户认知」：**混合**——隐式从书内容总结认知画像 + 用户确认 / 编辑。
- 版权：模型自由命中片段、拿多少进上下文由模型决定；app 内置免责声明（请支持正版书籍，
  所有用户行为均与本 app 及开发者无关）。

### 12.7 财务数据与外发

- 粒度：账本 / 持仓 / 方案 / 记忆 / 书籍分块都进同一个只读 SQLite 环境。
- **数据外发默认发送，给用户选择权**。新用户与升级用户各弹一次，提示是否介意把账单数据发给第三方模型
  用作个性化财务管理分析（文案与时机由 Codex 设计，见 §12.13）。

### 12.8 投资方案

- 侧边栏「方案」页：**单一方案对象 + 版本历史**（目标资产比例 / 买卖计划 / 定投规则 / 每版变更理由，
  理由引用哪本书哪个观点），可回看、可回滚。
- **agent 与用户对着同一份改**：agent 出建议 diff + 理由，用户点「接受」才写入；用户也可直接手改。

### 12.9 主动指正

- 纯端侧无后台常驻服务，触发方式：**写操作后静默评估**，攒到有话可说时在 agent tab 亮角标；可关。

### 12.10 数据迁移

- `localStorage` 的 `lilcount.v1` → SQLite（agent 查询需要）；导出 / 导入保持兼容旧备份。
- 若兼容代码复杂且影响性能，后续大版本把兼容相关代码删掉。

### 12.11 分阶段（每阶段可独立发版）

| 阶段 | 内容 | 目的 |
|---|---|---|
| S0 | Gradle + Kotlin 工程骨架，复刻出**功能等价的 0.40**（WebView 壳 + 现有 assets 不动），验证签名 / 更新 / widget / 阅读器全不坏 | 换构建链路的风险清零 |
| S1 | 数据层：`localStorage` → SQLite，agent 可查询 | agent 的数据基础 |
| S2 | agent 运行时：三协议 + SSE 流式 + 单工具 + 记忆 + 书籍索引 | agent 能用 |
| S3 | UI 逐页换原生 View：账本 → agent 对话 → 侧边栏（含方案 / 记忆 / 知识库）→ 阅读器 → 分享卡 | 换 UI 的风险可回退 |

### 12.12 用户明确留的代办

1. 数据外发授权弹窗（新用户 + 升级用户各一次，文案与时机）
2. 模型请求超时与 key 失效判定（默认值见 §12.2，待评审）
3. 记忆三态流转规则细化（"长时间未处理""命中度低"如何量化）
4. 书籍版权免责声明文案
5. 本地降级回答的体感（只返回检索片段、不生成）

### 12.13 已拍板（2026-12-15）

- **工具形态**：采用「单工具 + 模型自己写只读 SQL 查账本」（§12.4）。
- **APK 体积**：接受从 296 KB 涨到数 MB。S0 实测：合并后 **292,749 字节**（S0 包 292,673；0.40.0 基线 296,190）。
  S1 实测：**967,327 字节（945 KB）**，增长来自 Kotlin 标准库（`isMinifyEnabled = false`，未跑 R8）；是否开 R8 待用户拍板。
- **S1 迁移性能实测**：10k 条 924 ms、50k 条 2497 ms（单测，Robolectric NATIVE SQLite）；API 36 模拟器冷启动迁移在 fixture 规模下无感知。
- **向量索引体积**：int8 量化，硬上限 150 MB（100 本 ≈ 75 MB）。
- **`AGENTS.md` 修订**：已改（`§1` pi 产出路径、`§2.7`、`§4` 并行/串行、`§5` 构建链路与验证、`§7` 文件所有权）；
  原则是「S0 落地前旧链路仍是唯一可用链路，两套不得混用」。

### 12.14 下一步

- 由 pi 写设计派单 → Codex 出 `design/agent/` 下的 spec（S0 骨架 / S1 数据层 / S2 agent 运行时 / S3 UI），
  Codex 再按工作流下派实现任务。

### 12.15 设计阶段拍板（2026-12-15，用户）

六份 spec 已交回（`design/agent/`：s0-build 398 行 / s1-data 270 行 / s2-runtime 400 行 /
s3-ui-nav 250 行 / s3-ui-core 250 行 / s3-ui-sidebar 297 行）。用户拍板如下。

**A 组（影响架构与需求边界）**

| 编号 | 议题 | 决定 |
|---|---|
| A1 | agent 能不能记账 | **加 `ledger propose` 写命令**（命令表从 6 组变 7 组），写与删一律确认卡 |
| A2 | 模型自设超时 | **不做**；只做用户设置（10–300s） |
| A3 | 向量检索第一版 | **第一版就实现**（int8 量化 + 暴力点积），不再是“只留开关” |
| A4 | 「查询」页 | **保留但收起**：不再放底部 tab，移入侧边栏 |
| A5 | 统计页折线 | **双线：收入 + 支出**，取**双轴**（左轴支出、右轴收入，互不换算不归一化）；`PROJECT.md §5/§11` 已回改 |
| A6 | 运行时描述模板 | **通过**（约 185 词、零规则，全文见 `design/agent/spec-s2-runtime.md §5.1`） |
| A7 | token 表 | **批准**（`design/agent/spec-s3-ui-nav.md §2.1–2.6`，含新增 token） |
| A8 | S0 分支策略 | **已确认**：S0 走独立分支，分支由协调者（Codex）建与合；详见 §12.16 |

**其余 22 条：照 spec 默认走**（用户 2026-12-15 同意）

- 构建：`B1` S0 验收后 `AGENTS.md §5` 措辞按 spec 建议文本 · `B2` `gradle-wrapper.jar` 入库
- 数据层：`C1` API 24 的 FTS4 ICU 采用“运行时捕获 `unknown tokenizer` 自动切 bigram、上线后补验” ·
  `C2` 不建 `quote` 表 · `C3` 用户侧回滚入口 = 「我的」页版本提示 1.2 秒长按 + 原生确认框 ·
  `C4` `lilcount.reader` 搬进新表 `book_progress` · `C5` 150 MB 上限按“向量 + FTS 总量” · `C6` 记忆/方案 JSON 格式按 spec
- 记忆：`C7` 衰减 30/30/30 天 + `hit_count ≥ 3` · `C8` 记忆页默认“有待处理则停在待处理” · `C9` 「先放着」=「待处理」，不加第四态
- 导航与交互：`D1` 侧边栏 = 左抽屉 · `D2` 返回键五级顺序、生成中返回先取消 · `D3` 返回恢复来源页滚动位置 ·
  `D4` 底部 tab 保留胶囊滑动 · `D5` 音效继续实时合成
- 确认卡与降级：`D6` 确认卡 = 底部弹层 · `D7` 多张依次弹（上限 3 张）· `D8` 降级片段默认展开前 3 条
- 对话页：`D9` 空态示例按有无账本/书架动态取 · `D10` 账本引用只跳月份不定位单条 · `D11` 中断后「继续」带已出文本重发
- 文案：`D12` 数据外发授权弹窗 · `D13` 书籍版权免责声明（均按 spec 起草稿）

### 12.16 S0 分支策略（已确认）

AGP 8 硬禁 `AndroidManifest.xml` 的 `package` 属性，而旧 aapt 链路必须靠它，
所以**新旧两套构建链路不能在同一分支共存**（不是“先别混用”，是物理互斥）。

用户 2026-12-15 确认：

1. **S0 走独立分支**，主分支保持 0.40 的旧 aapt 链路原封不动；做成则合并，做砸则删分支，主分支零风险。
2. **分支由协调者（Codex）建与合**（`AGENTS.md §2.4`：git 写操作只属于协调者）；pi worker 只在 worktree 里改代码。

### 12.17 因拍板而需要修订的 spec

- `spec-s2-runtime.md`：A1 加 `ledger propose`（命令表 7 组）、A3 向量改为第一版实现、删除 Q16/Q17/Q18
- `spec-s3-ui-nav.md`：A4 查询页移入侧边栏
- `spec-s3-ui-sidebar.md`：A4、A5 统计双线（需定双轴/归一化方案）
- `PROJECT.md §5`：A5 回改统计页描述（删“收入绿色虚线”与“只算支出”口径中与双线矛盾的部分）

### 12.18 S0 验收与合并（2026-12-16）

**已合并到 main（`06722f2`，未 push）**；Codex 新会话只读评审 `approve`；**用户 2026-12-16 在 API 36 模拟器上亲自验收通过**（覆盖安装 + 5 tab + 冷启动 + widget + 书架 + 分享卡 + 快捷方式 + 检查更新，均无问题）。链路：Gradle 8.13 + AGP 8.13.2 + Kotlin 2.3.20，9 个 Java 文件零修改，
`build.ps1` 仍是唯一入口（内部调 `gradlew.bat`），签名仍读 `LILCOUNT_KEYSTORE` / `LILCOUNT_KS_PASS`。

验收（详见 `.orca-outbox/agent-001/11-s0-verify.md`）：

- 宿主面：签名构建 exit 0；`badging` 包名 / 显示名 / `versionCode 42` / `versionName 0.40.0` / `minSdk 24` / `targetSdk 34` 全匹配；
  证书 SHA-256 与基线**逐字符相同**；`git diff --numstat -- app/assets app/src app/res` 为空；`node --check` exit 0
- 回退演练：合并前在 main 上跑旧 aapt 链路 exit 0、证书相同，演练 worktree 已清理
- 合并后重跑 §9 第 1–7 条通过
- **设备是 API 36 模拟器（`Orca_API_36`），不是真机**：覆盖安装、5 tab、冷启动、localStorage 键全保留、widget、
  检查更新、TXT/EPUB 导入与切章、EXIF 转正、分享卡 1080×1350、快捷方式均通过

**S0 遗留待办**：

1. **真机复验**：自动更新的未知来源安装、真实行情网络、帧率 / 性能、GPU 差异、权限弹窗时序——模拟器未覆盖
2. **小组件占格**：Pixel Launcher 在模拟器上把 widget 放成 2×2，而 spec 写 4×1、现有 provider 元数据是 target 3×1
   （`app/res` 未改）；真机占格 / 尺寸待复验
3. **S3 评审**：已完成——`design/agent/review-s0-20261216.md` 结论 `approve`（无阻塞项；7 条偏离 D1–D7 与 5 条非阻塞观察见该文件 §5；G 项脱敏核查通过）
4. **本机授权改动已本地入库**（`6d58b2f`，**未 push**）：`AGENTS.md §5`（签名凭据可直接读本机工具链）+ `.gitignore`（`.local-toolchain`）；
   `.local-toolchain` 本身保持未跟踪（`git check-ignore` 已确认）
5. **Q10 已改**：`AGENTS.md §5` / `§2.7` 里「S0 落地并验收前，旧链路仍是唯一可用链路」的过期措辞已按 spec 建议文本替换并入库

### 12.19 S1 验收与合并（2026-12-16）

**已合并到 main（`9dfa351`，未 push）**：worker 提交 `e6626e9`（13 文件，+2211/−16）→ `git merge --no-ff s1-data` 无冲突。
评审 `design/agent/review-s1-20261216.md`（307 行）结论 `approve`，18 条复核清单全通过，G 项通过
（G1 15 行 / G2 9 行命中全为 `AGENTS.md` 规则原文与既有 S0 评审引用，S1 新增行零命中；G3 无输出）。

实现范围：`DataStore` / `Schema` / `Migration` / `OpParser` / `SqlTool` / `FtsTokenizer`（1199 行）+ 3 个单测类（743 行）+
`MainActivity.java`（+108，桥方法）+ `app.js`（+143/−14，写路径与回滚手势）。

合并后在 main 独立重跑：`node --check` exit 0 · 单测 20 tests / 0 failures · `build.ps1 -Version 0.40.0` exit 0
（versionCode 42 / 0.40.0，证书 `255f63d8…033d28` 与基线一致，945 KB）· API 36 模拟器重做覆盖安装、冷启动、
记账/编辑/删除、导入/导出/清空、1.2s 长按回滚与恢复、迁移幂等、56 条 SQL 探针、200 行上限、8 KB 截断、5 s 超时。

**S1 遗留待办**：

1. **API 24 的 FTS4 ICU 未验证**（本轮只有 API 36 模拟器 + Robolectric SDK 34）；实现已在运行时捕获
   `unknown tokenizer` 自动切 bigram，但「自动切」只在单测里注入验证过。按 C1 上线后补验，**未补验前不得宣布 minSdk 24 已验证**。
2. **APK 945 KB**：是否开 R8 待用户拍板（开 R8 能压体积，但改字节码，与旧链路「不跑 R8」的基线不同）。
3. **导出源**：导出以内存 `S.ledger` 为源，不是 spec 字面的「从 SQLite 组装」；镜像写失败（localStorage 配额约 4 MB）
   时无任何 UI 降级提示。建议 S2/S3 改成经桥读快照，或给镜像写失败加可观测信号。
4. **`needsReconcile` 端到端无测试**：只覆盖了 `dataApply` 返回 `error`，没断言「置位 → 重启 → 对齐」这一跳；S2 扩表前补一条。
5. **`dataConfirm` 的 `latch.await()` 无超时**：仅长按后调用、风险低；S3 换原生 View 后消失。
6. **`.kotlin/` 未进 `.gitignore`**（已由 pi 补上）。
7. **流程偏差**：本次合并与评审在**同一个 Codex 会话**完成，而 `AGENTS.md §1.1` 第 6 步要求评审用**新会话**；
   已另起独立 Codex 会话复核，结论见 `design/agent/review-s1-independent-20261216.md`。

### 12.20 验收方式与 R8（2026-12-16 用户定案）

- **一次性验收**：用户定：S1 / S2 / S3 **连续做完之后再一次性验收**。逐阶段的 Codex 评审门禁**照旧执行**
  （每阶段合并后另开新会话只读评审 + `§10.6` 脱敏核查），但**不再逐阶段停下来等用户点头**；
  遇真正需要拍板的点（会改需求边界 / 会改已验证行为）才走 `escalation` 找用户。
- **R8 暂不开**：APK 945 KB 的增长来自 Kotlin 标准库（`isMinifyEnabled = false`）。用户未拍板开 R8；
  按“先不开”处理，**留到 S3 做完、功能稳定后作为独立可回退的小任务**再评估（跟 S0 换构建链路同法：独立分支，失败 revert）。
  理由：400 多 KB 的体积收益对用户无感，而混淆会改字节码、可能悄悄改变已验证行为，且 S2/S3 还会大改代码。
  备选：只做代码精简（shrink）不做混淆，风险小得多，届时一并实测。

### 12.21 S2 / S3 落地记录（2026-12-17 至 12-18，代码阶段完成）

> 全部合并在本地 `main`，**未 push**（用户要求）。

**S2（agent 运行时）**

- 拆分：`docs/agent/split/20261216-s2-runtime.md`（运行时面 W1 + 数据面 W2，文件所有权 / 接缝签名 / wiring 归属 / 合并序）。
- 合并：`6d149cd merge(S2)`；评审 `review-s2-20261217.md` changes-required（B1–B4）→ 修复 `cb7eab5 merge(S2-fix)` →
  `review-s2-fix-20261217.md` approve（B1–B7 关闭，G 项通过）。
- 要点：三协议（OpenAI Chat Completions / OpenAI Responses / Anthropic Messages）、SSE 断流处理、`run` 单工具 7 组命令、
  只读 SQL 复用 S1 的 `SqlTool`、运行时描述模板（§12.15 A6）、上下文自管 + 85% 兜底压缩、记忆三态 / 衰减 / 常驻小档案、
  书籍分块 + FTS4 + 向量（int8）、确认卡、方案版本、主动指正、超时与 401/403/429 判读、降级为只返回检索片段。
- 模型：W1 / W2 用 `deepseek-v4.1-flash`；修复波次按当时可用额度派发。

**S3（UI 逐页换原生 View）**

- 拆分：`docs/agent/split/20261217-s3-native.md`（W1–W6 波次，执行记录见该文件 §9）。
- 合并：`9ae198f merge(S3)`（W1–W6）→ 评审 `review-s3-20261217.md` changes-required（7 major / 12 minor / 3 nit / 1 Q）→
  修复 A（M1/M5/M6/M7）+ 修复 B（M2/M3/M4）→ `review-s3-r2-20261218.md` changes-required（C1–C3）→ 修复 C →
  `review-s3-r3-20261218.md` changes-required（C4）→ 修复 D → `review-s3-r4-20261218.md` **approve（S3 可验收）**。
- 每轮评审都另开新会话、只读、含 `§10.6` 三条命令原始输出与 G 项，结论均为通过。
- 模型：W1 / W2 用 `deepseek-v4.1-flash`；W3 / W4 / W5 / W6 因额度用尽改用免费路由（`subq-savant-1.4-free` 等），
  评审 approve 且设备手测正常，**未重做**；之后的修复 A–D 与复审改用 `magpie/opendesign/deepseek-v4.1-flash-1214`。
- 设备：`Orca_API_36`（API 36 模拟器）。已验：冷启动账本、两 tab、顶栏、侧边栏 9 入口、M1 去设置、M4 清空流程、
  M5 主题切换（Activity 重建、栈与 tab 保留、系统栏跟随）、C1 清空回账本空态、C2 嵌套页重建返回有 TopBar、
  阅读器导入 / 分页 / 字号保持偏移 / `book_progress`、分享卡存相册、导入崩溃修复。未验：真机项与 API 24–28（见 §11）。
- **R8 仍不开**（§12.20）：`isMinifyEnabled = false` 保持不变。
- 验收：用户「一次性验收」，清单 `design/agent/acceptance-20261218.md`。

### 12.22 账本页 UI 完整复刻 0.40（2026-12-18 用户定案）

- **用户决定**：保留原生性能，完整复刻前一个版本（0.40 WebView）的账本 UI。用户此前对 0.40 账本调整过很多细节，必须完整复刻，不得按 S3 新设计 token 重画。
- **范围**：原生 `ui/LedgerScreen.kt` 及其账本内弹层（记一笔 / 编辑 / 删除确认 / 月份选择）的视觉与交互；参考源为仓库现存 0.40 实现 `app/assets/index.html` + `app/assets/app.js`（账本 CSS/JS，S3 未改）与既有设计文档 `design/paper-ledger/`、`design/ledger-week-center/`、`design/ledger-month-strip/`、`design/tab-wheel/` 等，以及旧版实机/模拟器截图。
- **冲突裁决**：与 `design/agent/spec-s3-ui-core.md §1`、`spec-s3-ui-nav.md §2` 冲突处一律以 0.40 为准（例如：宋体数字、`#F7F4EE` 纸面底色、5 天固定柱形窗口与箭头翻页、原布局/间距/圆角/动效/分类口径等）；Codex 出复刻对照 spec（含像素/量值对照与验收截图清单）覆盖旧 §1。
- **性能边界**：账本仍为原生 Android View + SQLite，不退回 WebView、不用 Compose；保留后台取数、单一 `LedgerUiState` 等既有原生性能设计。其它页面本轮不变。
- **流程**：Codex 设计复刻 spec + 对照截图 → Codex 派 pi worker 实现 → 合并后 Codex 新会话只读评审（含 §10.6 G 项与设备截图对照）→ 直至 approve；worker 禁止 git 写操作。
- **导航差异（2026-12-18 用户确认）**：对照最后一次发布的 0.40 UI 复刻账本，但主界面底部只能看见「账本」和「agent」两个 tab，其它界面（统计 / 查询 / 书架 / 分享卡 / 方案 / 记忆 / 知识库 / 外观 / 设置等）全部收进侧边栏，不复制 0.40 的多个底部 tab。
- **底部 tab 风格排版（2026-12-18 用户追加）**：虽然只保留「账本」「agent」两个 tab，但底部导航的风格与排版必须与 0.40 旧版一致（对照 `app/assets/index.html` 的 `.tabbar/.wheel/.wheel-blob/.tab/.tab-ico/.tab-txt` 与 `app.js mountTabWheel`、`design/tab-wheel/`）：纸色底 `#F7F4EE/#15140F`、顶部 1px 分隔线、栏高 62dp + 安全区、图标 22dp + 标签 11sp（字距 .08em）、纵向居中排列 gap 3dp、墨色胶囊高 38dp/顶距 12dp/圆角 19dp、选中项反色、两项各占 50% 等分；点按切换 + 胶囊滑动，保持旧版手感（跟手拖动/Gooey 形变如成本低可一并复刻，不为它扩范围或新增依赖）。

### 12.23 Agent 模型配置与功能完善（2026-12-18 用户拍板）

> **执行约束（2026-12-18 用户追加）**：严格走 `AGENTS.md` 流程；**用最少的代码实现完整功能**；**考虑模型额度有限**；**最短时间内完成**。具体要求：
> - 复用 S2 已有 `AgentPrefs` / `AgentHttp` / `Provider*` / `agentSettings*` 桥与 S3 页面/组件，不重写、不引入新框架、不新增 Gradle 依赖。
> - 每阶段尽量单 worker 一轮实现；spec 精简直接列文件与改动点；先自测/自查再送评审，避免多轮返工；评审门禁（新 Codex 会话只读 + §10.6 G 项）照走但不扩范围。
> - 只做本任务必需项；m1/m2/m9/m10/m11 等非阻塞 minor 不顺手扩做（除非零成本）；Phase 1 合并后立即做 Phase 2。
> - 模型选择以可用额度为先，`magpie/opendesign/deepseek-v4.1-flash-1214` 优先；若额度不可用，记录后改用可用路由，不多次重试同一失败路由。


用户答案（2026-12-18）：

| 议题 | 用户决定 |
|---|---|
| Q1 入口 | **侧边栏 → 设置 → agent 类别**（在设置页内新增 agent / 模型分组，agent 空态「去设置」直达） |
| Q2 配置模型 | **B：多套命名配置**（名称 + 协议 + baseUrl + key + 模型，可新增/删除/切换当前；模型与上下文窗口按配置记住；旧三协议配置自动迁移且不丢） |
| 拉取模型缓存 | **要**：按配置本地缓存上次拉取列表 |
| ctxWindow 自动填 | **自动填**：模型元数据返回 context length（如 OpenRouter）时自动填入该配置的 `ctxWindow`；无元数据保留原值/默认 |
| Q4 测试模型 | **只测连通性 + 模型有效**（最小请求，不写对话/run/工具/确认卡；显示耗时与失败分类；不要求工具调用测试） |
| Q5 配置项范围 | 按 pi 建议：必做协议 / baseUrl / key / 模型 / 拉取 / 测试；含超时 10–300s、ctxWindow、proactive、consent、maxTokens 等高级项；embedding 留在知识库页并加「测试 embedding」 |
| Q6 Key 安全 | **填写时可见，保存后不回填明文，只以占位符展示**（沿用只显示后 4 位 `sk-****abcd` 的口径，明文存 app 私有 SharedPreferences 且排除系统备份） |
| Q7 局域网 HTTP | **不做 Ollama / 局域网本地支持**，先只接入公网 API（https）；配置页不提供局域网明文开关，不要求改 `network_security_config.xml` |
| 测试方式 | 用户同意：本地 mock HTTP 服务器 + 模拟器验证；真实厂商 key 由用户自己填写（不贴对话） |

**必须满足的行为**：
- 拉取模型：OpenAI 兼容 / Responses 用 `GET {baseUrl}/models`（Bearer）；Anthropic 用 `GET {baseUrl}/models`（`x-api-key` + `anthropic-version`，分页取完或到上限）；支持手动输入模型名兜底；拉取/测试使用表单当前值（可未保存先测），错误分 401/403、404、429、超时、网络、解析失败并展示 provider 原文；后台线程可取消。
- 测试模型：对当前配置的最小非流式请求（各协议各自形态，`max_tokens` 很小），只验证连通与模型有效；401/403 同步置 `keyInvalid`（成功清除）；不产生会话消息/run/确认卡。
- 兼容：旧 WebView 设置面（`agentSettings` / `agentSettingsSave`）与现有三协议槽位数据迁移后仍可用；`AgentLoop`/Provider 读取当前激活配置。
- 原生设置保存后回到 agent 页立即刷新 configured / keyInvalid / 模型显示。

**本轮一并修的功能缺陷（非 UI 视觉）**：
1. API 24–28 导出缺运行时权限导致恒失败（m6）。
2. 外观 `pref.scheme` 冷启动不应用（m12，先核实再修）。
3. 更新页「忽略这个版本」写入但检查更新不读取；「检查中」不可取消（m5）。
4. 原生确认卡接受写库后未回写 WebView 镜像 `lilcount.v1`（混合开关数据不一致）。
5. 声音/震动开关在原生页无消费点（m4，可随账本 UI 复刻一起接或保持记录）。
6. 书架/统计等其它 minor（m1/m2/m10/m11/m9 等）视工程量顺带处理，不阻塞本轮。

### 12.24 2026-12-18 完成记录：Agent 模型配置（Phase 1）+ 账本 0.40 复刻（Phase 2）

- **Phase 1（Agent 模型配置 + P1 修复）**：实现 `80ce0ee` → 合并 `79fd992`；只读评审 `design/agent/review-agent-model-config-20261218.md` **approve**（0 阻塞，12 条 minor 记录）。
  - 内容：`AgentPrefs` 多 profile（旧三协议槽位迁移不丢、幂等）、key 只存 `SharedPreferences("agent")` 且对外仅 `sk-****后4位`、`AgentModels`（拉取模型 / 测试模型 / 测试 embedding / 错误分类 / 取消 / 超时 / Anthropic 分页 / ctxWindow 自动填）、`SettingsPage` agent 分组 + 模型配置弹层、`AgentScreen` 保存后刷新、`agentSettings*` 兼容；P1：m6 导出权限（API 24–28 申请 + 拒绝路径）、m12 外观 scheme 冷启动（`attachBaseContext` + `Scheme.schemeNightMode`）、m5 更新页忽略/恢复提醒/取消、B4 确认卡镜像回写 `lilcount.v1`、embedding 测试按钮。m4 声音/震动在 Phase 2 账本已接 `LedgerFx`。
  - 协调者补 1 处根因修复：`AgentHttp` 去掉 `setFixedLengthStreamingMode`（JDK 流式 POST 收到 401 时 `errorStream` 为 null → 401 被分类成 `network`）。
- **Phase 2（账本页 0.40 完整复刻）**：实现 `61d2a44` → 合并 `4a79670`；R1 `changes-required`（`design/agent/review-ledger-parity-20261218.md`：B1 seg 下划线 MATCH_PARENT 撑满、M1 hero-top 未避让 ≡、M2 day 模式缺 space-between）→ 整改 `99a4e50` → 合并 `9638375` → R2 **approve**（`design/agent/review-ledger-parity-r2-20261218.md`）。
  - 内容：`LedgerScreen` 重写（`LedgerPaper` 账本私有 token、5 天固定柱窗、分类构成条、按日分组列表、自有 `LedgerSheet` 编辑器/详情/月份选择、删除确认、`LedgerFx` 音效震动）、`LedgerUiState` 纯逻辑增补、`S3LedgerParityTest` 14 例；`flag.ledger` 默认 false 不变；其它页零 diff。
  - 设备对照（emulator-5554，浅/深、360×800 / 390×844 / 411×914；0.40 基线经 `flag.ledger=false` WebView 抓图）：hero-top / heroBig / 三栏 / 5 天柱窗 / 分类条 / 列表 / 记一笔 / 详情 / 删除确认 / 月份选择 / 月份模式 / 编辑器 kind 段均对齐；底部只保留「账本 / agent」两 tab。
- **Phase 2 追加（底部 tab 风格排版复刻 0.40，2026-12-18 用户追加）**：spec `design/agent/spec-tabbar-parity.md`；实现 `ab84d72` → 合并 `45bb5af`；协调者两处小修 `1883eb1`（`onSizeChanged` 内改子 View `lp.width` 不触达 ViewRoot → `post` 后落位，否则 0 宽胶囊要等首次点按才出现）、`c90017c`（图标描边按 viewBox 单位 1.8，`canvas.scale` 已放大）。只改 `ui/TabBar.kt`（+ `TabBarGeom` 纯几何常量）+ `S3TabBarTest.kt`（+2 例）+ `parity-table.md` 1 行：两项各 50%、纸色底 `LedgerPaper.bg` + 顶 `hairline` `sep`、22dp 0.40 原 SVG 路径图标（账本书本 / agent 气泡）、11sp/0.08em 标签、38dp 墨色胶囊（0.62 格宽、top 12dp、r19）、200ms spring 滑动、`choose` 触感 6 + key、`handleBack` 触感 6、`selectSilently` 静默；偏差：不做跟手拖动 / 甩动 / Gooey 形变 / 文字 90ms 颜色过渡。
  - 设备对照（emulator-5554，浅/深 + 0.40 WebView 6 项版截取对比）：两项等分、图标+标签纵向居中、胶囊在选中格且文字反色、点 agent 胶囊滑动且页面切换、返回键回账本；只读评审 `design/agent/review-tabbar-parity-20261218.md` **approve**（0 阻塞，3 条 minor 记录）。
- **当前状态**：`testDebugUnitTest` 222 例 0 失败；`node --check app/assets/app.js` exit 0；签名包 `out/LilCount-0.41.0.apk`（1,377,001 字节，SHA-256 `66bfb245242673dfdd9bcdbc89b824c27492ecb9ac15f6f6871d84c2e27db1ac`；versionCode 42 / versionName 0.40.0 未改）；**未 push**。
- **遗留**：Phase 1 的 12 条 minor（`review-agent-model-config-20261218.md §13`，最值得顺手修的是「清除 key 后输入新 key 时 editClear 未复位」）；Phase 2 的 11 条 minor（`review-ledger-parity-20261218.md §5`）；真机冒烟与真实厂商 key 验证留给用户。

### 12.25 2026-12-18 追加需求：刷新修复 / 书架补齐 / 记忆 updated_at / 知识库默认混合

> 执行约束延续 §12.23：最少代码、最好性能、最完整实现、控制额度与时间；每个需求各开一个 Codex 设计者派活，并行推进（pi worker 并发仍按 `AGENTS.md §4` 上限 2，分两波）。用户同时确认：`API 24–28 FTS4 ICU` 不再列为问题、不修复（见 §11）。

| 编号 | 需求 | 验收标准（可判定） | 主要文件（所有权见 split） |
|---|---|---|---|
| R1 | Agent 页返回后自动刷新（含此前「导入书后提示不刷新」） | ① agent tab → 侧边栏设置 → 模型配置保存 → 返回 agent 页，不切 tab 即显示新配置（configured/keyInvalid/模型/hint）；② agent tab → 侧边栏书架导入书 → 返回 agent 页（或导入完成时）底部提示不再误报「还没有导入书」，库状态更新；③ 不重载会话历史、不跳滚动位置 | `ui/AgentScreen.kt`、`MainActivity.java` |
| R2 | 书架补齐 0.40 功能 + 修已知问题 | ① 列表按最近阅读时间（`book_progress.at`）倒序，未读按原顺序排后；② `book.json.cover` 存在时显示真实封面（`books/<id>/res/cover`），缺失/解码失败回退书名首字，异步解码不卡主线程；③ 章节预览按可读文本/富文本渲染，不再显示 `<p>` 等 HTML 原文；④ 对照 0.40 `app.js` 书架/阅读行为，老版本已有功能（导入、进度、继续阅读/打开、删除等）都在，不重做视觉；⑤ 修书架已知问题含多选删书超过 3 本时确认卡队列丢失（m11） | `ui/pages/BookshelfPage.kt`、必要时 `ui/Sidebar.kt`、测试 |
| R3 | 记忆表补 `updated_at` | ① schema v4 迁移（旧库 `ALTER TABLE memory ADD COLUMN updated_at`，新库 DDL 同步，旧行回填 `created_at`，幂等）；② insert / 编辑 / 状态切换 / 回收更新 `updated_at`；③ 记忆详情冲突检测改用 `updated_at`（打开时快照 vs 当前值），冲突提示不变；④ 旧库升级不丢数据，单测覆盖迁移与冲突 | `Schema.kt`、`Migration.kt`、`agent/MemoryStore.kt`、`ui/pages/MemoryPage.kt`、测试 |
| R4 | 知识库：关键词 + 向量/语义混合且默认开 | ① `agent.vector` 缺省为 true（显式 false 仍尊重）；知识库页开关默认开；② 配了 embedding 端点：导入/重建默认建向量，`book search` 默认走关键词+语义混合（`--semantic` 兼容），结果可同时含两类命中；③ 未配端点或 embedding 失败：自动降级只做关键词，不报错、不把整本书标 `failed`，开关仍默认开；④ 保留用户关闭向量的能力；测试覆盖默认开、混合、降级、显式关闭 | `agent/AgentPrefs.kt`、`agent/LibraryStore.kt`、`agent/ToolRunner.kt`、`agent/CmdParser.kt`（如需）、`ui/pages/LibraryPage.kt`、测试 |

- **Embedding 咨询（非本轮实现）**：DeepSeek 官方 API 目前不提供 embeddings；国内常见可用 OpenAI 兼容 `/embeddings` 的服务如硅基流动 SiliconFlow、智谱 BigModel、阿里云百炼 DashScope、火山方舟等（按厂商实际开通为准，key 由用户在知识库页自填）。端侧 embedding 当前版本未实现，属另立项：推理不常驻、可要用再加载，冷启动有体感延时。
- **流程**：4 个需求各由一个 Codex 设计者出 spec 并派 pi worker（并发 2 波次）；worker 分支交回后统一整合到 main、跑全量单测/`node --check`、新 Codex 会话只读评审（含 §10.6 G 项），直至 approve；不 push。

### 12.26 2026-12-18 完成记录：W1–W4 追加修复（review approve）

- **分支与合并**：四个需求各由 Codex 设计者派 1 个 pi worker 实现，各自分支交付（未合 main、未 push）→ 统一整合 Codex 按 `W2 → W4 → W3 → W1` 零冲突合并到本地 main（merge commit 依次 `9c9a2ba`、`4b6c54f`、`ba2e5e9`、`ea13dd6`，基线 `2a14e4c`）。
  - W1 书架：`OrangeFyyshhh/req-bookshelf-designer` @ `12e9004`（spec + `BookshelfPage.kt` + `S4BookshelfTest.kt`；+347/−30 含测试）
  - W2 记忆 v4：`OrangeFyyshhh/req-memory-designer` @ `6382c8c`（spec + `Schema.kt`/`Migration.kt`/`MemoryStore.kt`/`MemoryPage.kt` + `S4MemoryV4Test.kt`；+247/−42 含测试；旧测试仅按授权最小同步版本断言 3→4 与 conflicts 用例）
  - W3 知识库默认混合：`OrangeFyyshhh/req-kb-designer` @ `8f546b2`（spec + `AgentPrefs.kt`/`CmdParser.kt`/`LibraryStore.kt`/`ToolRunner.kt`/`LibraryPage.kt` + `S4KbHybridTest.kt`；+293/−74 含测试）
  - W4 返回刷新：`OrangeFyyshhh/req-refresh-designer` @ `8642d1e`（spec + `AgentScreen.kt`/`MainActivity.java` + `S4AgentRefreshTest.kt`；+120/−11 含测试；含阅读器关闭回调 `sidebar.onContentChanged()`）
- **评审**：全新 Codex 会话只读评审 `design/agent/review-parity-fixes-20261218.md`，结论 **approve**（0 blocker / 0 major，4 条 minor 记录不阻塞）；§10.6 本轮新增行 0 命中，G 项通过。
- **验证**：`.\gradlew.bat testDebugUnitTest --no-daemon` **29 个测试文件 / 248 例 / 0 失败**（基线 222 + W1 5 + W2 8 + W3 10 + W4 3；评审另用 `--rerun-tasks` 强制重跑 2m46s 仍是 248/0）；`node --check app/assets/app.js` exit 0；工作区干净。
- **签名包与模拟器**：`out/LilCount-0.41.0.apk`（1,385,132 字节，SHA-256 `d09567187c5d884754c69fac5c7a123eb848e64e84168ac7fba3095407f406cd`；versionCode 42 / versionName 0.40.0 未改，签名证书指纹与基线一致）；已覆盖安装到 `emulator-5554` 并冷启动无崩溃，保留原数据。
- **未做 / 留待用户验收**：真机与真实厂商 key/embedding 端点实测；端侧 embedding 未实现（非本轮需求）；4 条评审 minor（导入完成瞬间状态刷新窄竞态、两处旧注释/测试名、UI/壳级自动断言可补强、spec 记忆 v4 一处措辞）不阻塞；**未 push**，发版前仍待用户同意升版本号。

### 12.27 2026-12-18 需求：ASCII 双主题 + 导航/菜单 + ThoughtLine + PromptBar + 排队（用户逐条确认，已定案）

> 执行约束延续 §12.23：最少代码、最好性能、最完整实现、控制额度与时间。本条只覆盖本需求；旧 §12.22（素纸账本视觉复刻）的视觉量值被新主题 token 覆盖，但账本页的功能、结构与交互口径保留。

**视觉预览（已给用户过目并确认）**：`.orca-outbox/ascii-theme-req/index.html`（OpenMotion 项目 `4f45d1bb-82df-4538-83fd-3e75a858c413`，8 屏、两套配色可切换）。

#### A. 主题：ASCII 风双配色（替换浅色/深色）

- 外观页的主题选择从「浅色 / 深色 / 跟随系统」改为**两套 ASCII 主题**：**琥珀橘/黑（amber）** 与 **电子蓝/黑（blue）**。两套都做、版式完全一致只换配色 token；**全 app 统一替换**（账本、智能体、菜单浮层、设置、各全屏页、弹层、tab 栏、扫描线/等宽字体等）。
- ASCII 视觉要素：等宽字体、`::` / `//` 终端小标、方括号芯片、字符进度条 `▓░`、分支树线、单色微光、低圆角（4–8dp）、扫描线纹理。细节以预览 HTML 的 token 与样式为准，Codex 设计时落成完整 token 表。
- 默认主题：**电子蓝/黑（blue）**（2026-12-18 用户确认；首装与未选过主题时使用蓝色，用户可在外观页切到琥珀橘/黑）。

#### B. 导航：三 tab + 菜单向上弹出分支浮层

- 底部 tab 从两项改为三项：**账本 / 智能体 / 菜单**（文案 `agent` → `智能体`）；底部 tab 样式随新主题重做，保留选中态胶囊滑动交互。
- **删掉顶栏左侧 `≡`**；智能体页顶栏标题显示 App 名 **`LilCount`**（账本页原有顶部/月份选择器功能保留）。
- **原侧边抽屉整体去掉**。点「菜单」tab：从 tab 位置**向上弹出**分支菜单浮层（BranchedMenu 样式：分组标题可展开折叠、弧线分支、选中项分支画亮、标记块滑动）。
- 浮层含原抽屉全部分组与菜单项不变：数据（统计 / 基金 / 书架 / 分享）、智能体（提案 / 记忆 / 知识库）、系统（外观 / 设置 / 更新）。
- 浮层打开时底部 tab 栏保留可见；点外部关闭；点菜单子项 → 打开全屏页盖在上面（tab 栏隐藏）；**返回时回到进入子页前的页面 tab，并重新打开菜单浮层**。

#### C. 流式输出：ThoughtLine（替换全部 run / 工具卡片）

- 一次运行 = 一个 ThoughtLine：折叠头 + 可展开步骤列表；**工具调用、工具返回卡片全部去掉**，其数据收进 ThoughtLine 步骤；消息正文只保留模型最终回答。
- 运行中：呼吸闪烁图标 + `思考中…` + 计时（0.1s 精度，>60s 显示 `X分 Y.Y秒`）；结束：`已思考 X.Xs`，图标定格半透明，默认折叠，可点击展开。
- 步骤：工具调用、工具返回各占一行，报错也作为一步；已完成打勾，进行中脉冲点。
- 仪表条（RoundMeter）、确认卡、降级条功能与结构不变（配色随新主题 token 更新）。

#### D. 输入框：PromptBar + 模型选择 + 思考强度

- 原生 Kotlin View 实现 PromptBar 效果：圆角卡片容器、多行自适应输入框、底部工具栏、发送/停止键形变与按压反馈（不用 WebGL）。
- 工具项：＋、@、/、模型选择、思考强度、麦克风、附件。**麦克风与附件先做 UI，点击 toast「即将支持」**。
- **模型选择**：从当前生效配置**已缓存**的模型列表选择（配置页拉取模型时缓存）；当前配置无缓存时下拉直接给「拉取模型」按钮；在输入框切模型**只影响当前会话**并随会话持久化（切 app 重开同一会话保持）；设置页新增「默认模型」，新会话使用默认模型。
- **思考强度**：五档 `低 / 中 / 高 / 极高 / 最大` 滑块；每个配置各存一份默认档位（设置/模型配置里）；输入框可改，**单会话内持续生效**并随会话持久化，新会话回默认档位；协议按当前生效配置**自动适配**（OpenAI Chat 兼容 `reasoning_effort`、Responses `reasoning.effort`、Anthropic `thinking.budget_tokens`；不支持的厂商忽略参数、UI 仍可调），用户不选协议；最大档发光用静态/简单渐变。
- **@**：列出知识库的书，选中插入 `@书名 `，发送时把该书作为引用/检索来源带上。
- **/**：先做 `/查账`、`/搜书`、`/记账`（`/记账` 走确认卡）；选中把 `/命令 ` 填进输入框，用户继续补参数后发送；暂不加别的命令。

#### E. 排队与打断

- 流式进行中**输入框不禁用**；输入为空时发送键=方形「停止」；用户输入文本后变回发送键；点击发送把消息加入队列（不打断当前）。
- 队列以**小卡片显示在输入框上方**，可追加多条；每条操作：**编辑**（内容放回输入框并移出队列）、**撤回**、**打断并发送**。
- 当前生成**自然结束自动**发第一条排队，发完依次发下一条；点「打断并发送」立即中断当前（保留已生成内容并标「已停止」）并发送该条。
- 排队消息**未发出前一直保留**（切页、重启 app 仍在）。

#### F. 验收口径（可判定）

1. 外观页只有 amber / blue 两套主题，切任一套全 app（账本、智能体、菜单、设置、弹层、tab）同步换肤且重启保持；无旧素纸浅色/深色残留。
2. 底部三 tab（账本 / 智能体 / 菜单）可切换；顶栏无 ≡；点菜单 tab 在其上方弹出分支浮层，三组十项齐全、分组可折叠、选中项分支画亮；点子项进全屏页后返回回到原 tab 并重新打开菜单浮层。
3. 对话中无 run/tool 卡片；ThoughtLine 运行态/完成态/折叠展开/计时格式符合 C；工具报错作为步骤显示；正文只有最终回答。
4. 输入框工具栏七项齐全；模型列表来自当前配置缓存（无缓存给拉取按钮）；切模型只影响当前会话且同会话重开保持；新会话用设置里的默认模型。
5. 五档思考强度可选；UI/会话持久化/新会话回默认符合 D；三协议请求体能按配置自动带对应强度参数（单测覆盖三协议 + 不支持厂商忽略）。
6. @ 列书、/ 三条命令可用；麦克风/附件点击 toast「即将支持」。
7. 流式时输入框可用；空输入发送键为停止、输入后为发送、发送后出现排队卡片；自然结束自动依次发送；编辑放回输入框、撤回移除；打断并发送保留已停止回复并立即发该条；重启后未发出的队列仍在。
8. 原有 248 例单测全绿 + 新增测试覆盖上述纯逻辑/协议/持久化；签名包可覆盖安装；仪表条、确认卡、降级条行为不回归。

### 12.28 2026-12-19 完成记录：ASCII 双主题与交互改版（S1 5 份 spec → S2 实现 → S3 评审 approve）

- **需求**：`PROJECT.md §12.27`（默认主题用户定为**电子蓝/黑 blue**；两套 ASCII 主题替换旧浅/深/跟随系统）。
- **S1 设计**：拆 5 个并行 Codex 任务（D1 theme / D2 nav / D3 core / D4 thoughtline / D5 promptbar），specs 收录提交 `9255505`；并行契约 `docs/agent/split/20261218-ascii-redesign.md`；视觉预览 OpenMotion 项目 `4f45d1bb-82df-4538-83fd-3e75a858c413` 与 `.orca-outbox/ascii-theme-req/index.html`。
- **S2 实现**：pi worker 并发 ≤2，分支按序合并入 main：`0c4e9dc` merge(D1)、`e8544d2` merge(D3)、`14c8a48` merge(D4)、`89cc165` merge(D2)、`b2b308f` merge(D5)。
- **S3 评审**：R1 `design/ascii-theme/review-20261219.md` changes-required（B1 选中 tab 被盖、M1 可见 agent 文案、M2 MIC/⎘、M3 弹层未隐藏底栏、M4 新会话未清队列、m1–m4）→ 修复 `d7948c3`；R2 `review-20261219-r2.md` changes-required（R2-B1 主题 recreate 崩溃、R2-M1 弹层 toast 被挡、R2-M2 清数据漏队列/会话、R2-M3 确认卡层级、r2-m1–m4）→ 修复 `92ef363`；R3 `review-20261219-r3.md` **approve**（0 blocker / 0 major；非阻塞 r3-m1–m4 记录不阻塞）；用户反馈「首次点击菜单 tab 不弹出」→ 修复 `2135d0a`（MenuPopover 初始/关闭可见性改 INVISIBLE 保持测量、open 时布局后重试 applyAnchor、open 前 syncAnchor），R4 `review-20261219-r4.md` **approve**（delta 复评，无新增阻塞）。§10.6 三条命令 G 项通过（排除 `AGENTS.md` / `design/**` 历史文本与测试假 key 后 0 命中）。
- **验证**：`\.\gradlew.bat testDebugUnitTest --no-daemon --max-workers=1` → **44 文件 / 324 例 / 0 失败**（基线 248 + 新增 76；已知本机 Gradle/Kotlin daemon 偶发 JVM 崩溃，重试即过）；签名包 `out/LilCount-0.41.0.apk`（最后一次重建于含首点修复的 `2135d0a`：1,459,747 字节，SHA-256 `4ec4312829a6dd2c355f1fb78bda1e48a423cf8630db36bbe97b68394d40d1f6`；versionCode 42 / versionName 0.40.0 未改；签名证书 SHA-256 `255f63d8c75e579c6c23258b86f475b636aae192449ad1abff8363f328033d28` 同基线）。
- **模拟器实测**（Orca emulator / `emulator-5554`，Android API 36，1080×2400）：双主题切换即时生效且重启保持，主题 recreate ×9 无崩溃；三 tab（账本/智能体/菜单）选中态 glyph+label 可见；菜单浮层 9 项（统计/查询/书架/分享卡、方案/记忆/知识库、外观/设置）首次点击 tab 即向上弹出（冷启动/关闭重开/返回/主题 recreate 后首点均实测）、子页返回回原 tab 并重开浮层；模型/强度弹层全窗遮罩 + 底栏隐藏 + 返回先关；弹层内拉取模型 toast「已拉取 19 个模型」可见且不挡按钮；PromptBar 七工具项（＋/模型/中⌄/@///MIC/ATT/↑）360/411dp 完整；`@` 书目、`/查账 /搜书 /记账`、快捷菜单；设置页默认模型/默认思考档位；`ClearDataOps` 清 `agent_queue`/`agent_session` 与切配置清队列均有单测。
- **未做 / 留待用户验收**：F7 真机队列流式冒烟（入队/编辑/撤回/打断并发送/自然结束自动发送）需真实模型流式，本轮未实机复现（`QueueEngineTest` / `PromptLogicTest` / `SessionQueueStoreTest` 覆盖）；非阻塞 minor：r3-m1 `deleteProfile` 换 active 时未清队列、r3-m2–m4 提示；真机与真实厂商 key 归用户验收；**未 push**，发版前仍待用户同意升版本号。

### 12.29 2026-12-19 需求：黑白色调（单色）主题改版（用户已确认预览）

**视觉预览（用户已过目并确认）**：`.orca-outbox/bw-preview/index.html`（单文件 HTML，5 屏：账本 / 智能体 / 菜单浮层 / 外观 / 记一笔；右上角与 `?theme=light` 可切换「墨黑 / 白」与「纸白 / 黑」）。用户原话：「这一版我喜欢，派下去实现」。

- **主题**：把当前 ASCII 双主题（blue 电子蓝/黑、amber 琥珀橘/黑）替换为**黑白单色双主题**：默认「墨黑 / 白」（近黑底 + 纯白强调 + 灰阶），第二套「纸白 / 黑」（反相：纸白底 + 墨黑强调）；两套版式完全一致，只换 token。**全 app 零色相**：只允许黑 / 白 / 灰阶（含 alpha 灰），不得出现任何彩色。
- **保留不变**：现有 ASCII 全部结构、交互、文案与功能口径（三 tab 账本/智能体/菜单、账本、智能体 ThoughtLine/PromptBar/排队、菜单浮层、全屏页、弹层、确认卡、仪表条、降级条、Toast、阅读器、分享卡、音效震动、状态栏/导航栏、扫描线与单色微光、等宽字体、低圆角、字符装饰 `::` `//` `[ ]` `▓░` `├└` `▮`）。只换 token 与颜色相关绘制，不改功能与交互。
- **单色语义**：`accent` = 纯白（纸白主题为纯黑）+ 微光；`expense / income / save` 用灰阶明度三阶（并保留既有柱形/位置/文字区分）；`warn / danger` 用最高对比/加粗区分，不用红色；`cat1..cat5` 用 5 级灰阶（保留圆点/芯片/字符进度条区分）；具体值以 Codex 的 spec token 表为准（预览 HTML 的 CSS 变量为基线）。
- **外观页**：两项文案改为「墨黑 / 白」「纸白 / 黑」（顺序固定，墨黑默认）；旧值（`blue` / `amber` / `light` / `dark` / `auto` / 缺失 / 未知）统一归一化为默认墨黑并幂等写回；切换即时全 app 生效（含系统栏）且重启保持。
- **验收（可判定）**：
  1. 全 app 无彩色：`res/values*/tokens.xml` 与 `ui/**`、`res/**` 中所有主题颜色均为灰阶（R=G=B 或纯黑/纯白 + alpha）；`rg` 检索无旧 blue/amber 色值或彩色 hex 残留（兼容层/注释除外，spec 列出清单）。
  2. 外观页只有「墨黑 / 白」「纸白 / 黑」两项；默认墨黑；切换即时生效且重启保持；旧主题值迁移幂等（不删 DB 旧键）。
  3. 墨黑 / 纸白 token 与预览一致（以 Codex spec §5 token 表为准）；两套主题版式一致仅换色。
  4. 所有页面与组件（账本、智能体、菜单浮层、设置与全部全屏页、弹层、确认卡、仪表条、降级条、Toast、阅读器、分享卡、tab 栏）只走 `T.*` token，无硬编码色值残留（Codex spec 逐项排查并列出）。
  5. 既有 324 例单测全绿 + 新增/更新主题测试（归一化/迁移幂等、灰阶断言）；签名包可覆盖安装；既有功能/交互/文案零回归。
  6. 桌面小组件 / CrashActivity 范围与上一轮主题一致（不改则 spec 写明）；不改版本号 / 包名 / R8 / Gradle 依赖。
  7. `AGENTS.md §10.6` 三条脱敏命令通过。
- **流程**：pi（需求）→ Codex 设计（`design/bw-theme/spec.md`，预览稿复制进 `design/bw-theme/mock/index.html`）→ Codex 派 pi worker 实现 → 合并后新 Codex 会话只读评审（含 §10.6 G 项）→ 修复直至 approve；不 push，发版前另经用户同意升版本号。

#### 完成记录（2026-12-19，评审 approve）

- **S1 设计（Codex）**：`design/bw-theme/spec.md` + `design/bw-theme/mock/index.html`（与 `.orca-outbox/bw-preview/index.html` 字节一致），提交 `9cdd8bd` / `bcaf42f`；设计者按契约派 pi worker（主路由 `magpie/workbuddy-ai/deepseek-v4.1-flash --effort high`，备选 `magpie/agnes-cn/agnes-3.0-flash`）。
- **S2 实现（pi worker）**：`OrangeFyyshhh/bw-theme`（`3d59a11`，8 文件 `+200 / −99`：两个 `tokens.xml` 灰阶值表、`Scheme.kt`（`THEME_INK` / `THEME_PAPER`，旧值归一化 `ink`）、`AppearancePage.kt`（「墨黑 / 白」「纸白 / 黑」）、`MainActivity.java`（系统栏按 uiMode 置/清 light flags）、`AsciiThemeTest` / `S4AgentConfigTest` 更新 + 新 `BwThemeTest.kt`）。
- **合并**：`9c904fb merge(bw-theme)`；合并后 `testDebugUnitTest` → **327 例 / 0 失败**；签名包 `out/LilCount-0.41.0.apk`（1,459,825 字节，SHA-256 `8970A708021FFCEB8F6AB39C8469A69CCCD6B165A2F3870265A906072C882883`；versionCode 42 / versionName 0.40.0 未改，签名证书 SHA-256 `255f63d8…033d28` 同基线）；`node --check app/assets/app.js` exit 0。
- **S3 评审（Codex 新会话只读）**：`design/bw-theme/review-20261219.md` **approve**（0 blocker / 0 major / 1 minor / 2 nit）；27 个 `t_*` 全灰阶且与 spec 逐项一致，旧 blue/amber 残留零命中，不改范围零 diff，包内 color 与源码 0 差异；§10.6 三条命令 G 项通过（本轮 diff 新增行 0 命中）。
- **非阻塞记录**：minor — spec 文本多处写「25 个 `t_*`」实为 27（实现/表/测试均为 27，仅叙述笔误）；nit — `AppearancePage.kt:21` 注释空格差异、`BwThemeTest` 对比度断言比 spec 更严。
- **遗留**：桌面小组件 / `CrashActivity` 按 spec 例外未改。

#### 发版记录（2026-12-20，0.41.0）

- 用户同意发版并升级版本号：`versionCode 43` / `versionName 0.41.0`；`build.ps1 -Version 0.41.0` 构建成功，`out/LilCount-0.41.0.apk`（1,459,837 字节，SHA-256 `f20ba10e29744ca71269ec363f9243138c4ffddf5a32e947144131bb74b47563`，证书 SHA-256 `255f63d8…033d28` 同基线）；`node --check app/assets/app.js` exit 0；模拟器覆盖安装并冷启动确认墨黑主题渲染正常。
- 双发：Gitee `master`（`update.json` + `dl/LilCount-0.41.0.apk`）与 GitHub Release `v0.41.0`（同一个 APK，同一 sha256）。
- **发错包修正（2026-12-20）**：首版 0.41.0 忘了把 `UiFlags` 五个原生页开关默认值翻成 `true`，新装设备回落到旧 WebView（开发中间态）。修正为默认全开（原生页为默认界面），单测 327 例全绿，重新构建 `out/LilCount-0.41.0.apk`（1,459,841 字节，SHA-256 `1ab5a69bc7dad1267a56769d407f77419145d2c4bf2eb7dc6ccaeda1369ad8f3`），模拟器全新安装确认原生墨黑主题。按 §11.4 覆盖 Gitee `dl/` + `update.json`，GitHub Release 删除旧资源后重传同一修正包（tag `v0.41.0` 不动）。

#### 发版记录（2026-12-20，0.41.1）

- 用户同意升版本号重发：`versionCode 44` / `versionName 0.41.1`（让已装错误 0.41.0 的设备可经应用内更新升级）；`build.ps1 -Version 0.41.1` 构建 `out/LilCount-0.41.1.apk`（1,459,833 字节，SHA-256 `f85ee28a86bd65de5a0c035cb5d7132ba0abcd2aaa2baeeb60ca38644471880f`，证书 SHA-256 `255f63d8…033d28` 同基线）；`node --check app/assets/app.js` exit 0；模拟器覆盖安装验证 versionCode 44、清数据后全新启动直接进入原生墨黑界面。
- 双发：Gitee `master`（`update.json` + `dl/LilCount-0.41.1.apk`，提交 `3c08ed9`）与 GitHub Release `v0.41.1`（同一个 APK，同一 sha256）；两边回下载 size/sha256 与 `update.json` 一致。

### 12.30 2026-12-20 需求：模型配置弹层模型列表可滚动 + 可见滚动条（用户已确认）

- **入口**：设置 → 智能体「模型配置」弹层 → 点「拉取模型」后的模型列表区域。
- **现状问题**：列表区域固定高度（约 240dp），只露出约 4–5 行，后面的模型被截断；列表没有可见滚动条，而且手势被外层弹层抢走无法滚动，用户看不到完整模型列表。
- **需求（用户逐条确认）**：
  1. 保持现有固定高度（约 240dp）的列表内滚区域，不改列表高度，也不改成整个弹层滚动；
  2. 列表内可上下滑动，能一路滚到末尾看到全部已渲染模型；现有条数上限保持不变（最多渲染前 100 条，超出仍提示「共 N 个，继续输入筛选」）；
  3. 列表内置**可见的垂直滚动条**（内容溢出时可见，两套黑白主题下都清晰可辨，只使用现有 token，不新增色值）；
  4. 在列表内滑动只滚动列表，不误拖整个弹层；在列表外滑动仍可滚动弹层；列表滚到边界后的行为不得妨碍列表滚到首尾。
- **不影响**：搜索筛选、点选模型回填模型名与 ctxWindow、拉取/测试/取消与缓存、保存/设为当前/删除、配置切换等现有行为不变；不改版本号、包名、R8、Gradle 依赖、Manifest；不引入新依赖。
- **验收（可判定）**：
  1. 拉取返回多于可见行数的模型（如 19 个）后，搜索结果下方列表区域显示可见滚动条；
  2. 在列表内上下滑动可滚到第一条和最后一条，已渲染条目均可点选，列表高度保持约 240dp；
  3. 列表内上下滑动不会拖动或关闭弹层；列表外滑动仍可滚弹层；
  4. 搜索过滤后列表与滚动条按过滤结果更新；点选任一模型仍正确回填模型名与 ctxWindow；
  5. 墨黑 / 纸白两套主题下滚动条样式一致且可辨识；
  6. 既有 327 例单测全绿 + 新增/更新的滚动相关测试通过；签名包在模拟器/真机实测通过；既有功能零回归。
- **流程**：pi（需求）→ Codex 设计（`design/model-list-scroll/spec.md`，按 `docs/agent/design-spec.md` 8 节；本项为既有界面小修，不要求 OpenMotion 视觉稿/截图，但 spec 须写清滚动容器结构、滚动条视觉（引用现有 token）、手势冲突规则、边界与验收）→ Codex 写实现契约并派 pi worker → 合并后新 Codex 会话只读评审（含 §10.6 G 项）→ 修复直至 approve；不 push，发版前另经用户同意升版本号。

#### 完成记录（2026-12-21，评审 approve）

- **S1 设计（Codex）**：`design/model-list-scroll/spec.md`（`c9dfc66`，1 文件 +404 行；不新增 token、不出 OpenMotion 稿）；根因：内层列表固定 240dp `ScrollView` 嵌在 `BottomSheet` 外层 `ScrollView` / `SheetPanel` 拖拽手势中，外层抢手势且滚动条被关闭。方案：`SettingsPage.kt` 新增 `ModelListScrollView`（`SheetIsolatedScroll`，DOWN 即 `requestDisallowInterceptTouchEvent(true)` + `dispatchDraw` 自绘 `T.color.sep` / `T.color.ink2` 滚动条），`BottomSheet.kt` 仅加标记接口并在 `SheetPanel.canScrollUp` 跳过。
- **S2 实现（pi worker，worktree `model-list-scroll` / 分支 `OrangeFyyshhh/model-list-scroll`，模型 `magpie/workbuddy-ai/deepseek-v4.1-flash --effort high`）**：`911393f`（3 文件 +284/−1：`BottomSheet.kt` +4/−0、`SettingsPage.kt` +56/−1、新 `ModelListScrollTest.kt` +224）→ 合并 `83ef716`；首次 `--no-daemon` 遇已知 Test Executor 偶发崩溃，`--max-workers=1` 重试后 46 suites / 332 tests 全绿；`node --check app/assets/app.js` exit 0。
- **S3 评审**：R1 `design/model-list-scroll/review-20261221.md` **changes-required**（1 major：缺 spec §8.4.3 真实嵌套列表内拖动行为测试；1 nit：恒真 `is SheetIsolatedScroll` 断言）→ S4 补测试 `a6fb1e7`（仅 `ModelListScrollTest.kt` +92/−2，删恒真断言）/ 合并 `737f4a4`；R2 `review-20261221-r2.md` **approve**（0 blocker / 0 major / 0 minor / 1 nit 非阻塞）`87eca0c`。
- **S4 R2 修复（模拟器冒烟发现的真实缺陷）**：协调者构建后在模拟器实测发现滚动态滚动条被额外平移 `-scrollY`（`View.draw` 在 `dispatchDraw` 前按 `(-scrollX,-scrollY)` 平移 canvas；`scrollY==0` 正常、滚动后滑块移出视口）。修复 `0823bad`：`ModelListScrollView.dispatchDraw` 用 `canvas.save(); canvas.translate(scrollX, scrollY); drawScrollbar(canvas); canvas.restore()` 抵消；新增回归用例 `scrollbarStaysInViewportAfterListScrolled`（旧实现红：`expected:<4.0> but was:<-348.0>`），仅改 `SettingsPage.kt` +3 与 `ModelListScrollTest.kt` +40/−1；合并 `f0ade6a`。
- **S3 R3 复审**：`design/model-list-scroll/review-20261221-r3.md` **approve**（0 blocker / 0 major / 0 minor / 1 nit：spec §8.2 伪代码未写 scroll 平移抵消，建议后续同步文档，不阻塞）；334/334 单测全绿（`ModelListScrollTest` 7/7），`node --check` exit 0；§10.6 三条命令复核，本轮 43 个新增行 0 命中，G 项通过。
- **验证与构建**：`.\gradlew.bat testDebugUnitTest --no-daemon --max-workers=1` → **46 suites / 334 tests / 0 failures / 0 errors / 0 skipped**；`.\build.ps1 -Version 0.41.1` 构建 `out/LilCount-0.41.1.apk`（1,461,040 字节，SHA-256 `f5a8160e4825a8057818bdbf89719cb829b2ae6dc6574ee3bc4e9bf3c8d03048`；versionCode 44 / versionName 0.41.1 未改，签名证书 SHA-256 `255f63d8c75e579c6c23258b86f475b636aae192449ad1abff8363f328033d28` 同基线）。模拟器（Android API 36，1080×2400，density 420）覆盖安装冷启动实测：墨黑 / 纸白两套主题下，列表首 / 中 / 末位置滚动条均固定贴列表右内缘、滑块随滚动移动且首尾对齐；列表内上下滑只滚列表、不拖弹层；列表外仍可滚 / 拖弹层；点选末尾模型 `muse-ember-1.1` 后默认模型输入框回填（未保存）；搜索过滤/拉取缓存/配置切换等零回归。
- **未做 / 留待用户验收**：真机实测由用户验收；非阻塞 nit（spec §8.2 伪代码补 scroll 平移抵消说明）留待后续文档同步；**未 push**，未改版本号。

### 12.31 2026-12-21 需求批次：Agent 会话历史 + 阅读器 4 项（用户逐条确认，已定案）

**工作约束（每个需求都适用）**：最少必要代码、最佳性能、最完整的功能实现；尽量参考成熟项目（Legado / KOReader / Librera / ReadEra / Moon+ Reader 等）与既有实现，避免重复造轮子；视觉只引用既有黑白灰 token，不新增色值/字体/依赖（阅读器仿真书卷优先项目内自绘；若确需第三方依赖，另开 pi 会话选 minimax m4 询问意见并经协调者/用户确认）；不改 `versionCode` / `versionName` / `package` / R8 / `AndroidManifest.xml` / `app/assets/**`，不 push；流程照旧：pi 需求 → 每个需求一个 Codex 设计（spec + 实现契约 + 派 pi worker）→ 合并 → 新 Codex 会话只读评审（含 §10.6 G 项）→ 修复直至 approve。

#### R1 Agent 会话历史与冷启动行为

- **现状**：智能体只有单个持久化当前会话（`agent_session id=1`），冷启动会恢复上次会话；历史消息表已有但无多会话切换入口。
- **需求（用户确认）**：
  1. 冷启动 app 后首次进入智能体 tab：显示**空白的新会话界面**；用户不发消息就不创建会话记录（历史里不出现空会话）；首次发送消息时才新建会话并落库。
  2. app 进程存活期间（切 tab、进设置/书架/阅读器等再返回）：回到上次的当前会话或未发送的新会话草稿。
  3. 顶部新增「历史」入口：列出过去有消息的会话（可判定顺序与标题规则由 spec 定，标题取首条用户消息摘要 + 时间等），可打开旧会话查看并继续对话；考虑长列表性能（分页/懒加载）。
  4. 现有「新对话」按钮：切到空白新会话草稿状态；旧会话保留进历史；只有发消息才创建新记录。
  5. 旧版本已有会话消息迁移为历史中的一条，不丢消息；模型/思考强度等会话级设置随会话保存与恢复。
  6. **重命名、置顶、删除先记入 §11 待办，不在本轮实现**。
- **验收方向**：冷启动显示空新会话且历史无新增空条目；发首条消息后生成会话并出现在历史；app 内切走再回保持当前会话；历史可打开并继续；旧数据迁移不丢；单测覆盖冷启动/草稿/历史切换/迁移。

#### R2 阅读器自动切换章节

- **需求（用户确认）**：读到当前章末尾自动进入下一章，往回翻到章首自动回到上一章；左右翻页与新增滚动模式都支持（滚动模式滚到章末自动续下一章，形成连续阅读）；不是定时自动翻页。
- **性能（用户约束）**：相邻章节预加载/缓存（避免章末切换卡顿、闪空白）；切换后进度、章节标题、页码/百分比正确；首章向前/末章向后保留既有边界提示；兼容既有分段加载（`MAX_CHAPTER`）。

#### R3 目录：当前章节居中 + 卡片颜色区分

- **需求（用户确认）**：打开目录时自动滚动到当前阅读章节，并让当前章节处在目录可视区域中间附近；当前章节卡片用不同底色/反色高亮与其它章节卡片明显区分，其余章节统一普通卡片样式；保留章节序号/标题与点击跳转；当前章点击跳转后目录关闭并加载目标章（既有行为）。

#### R4 阅读器内置白天 / 夜晚模式

- **需求（用户确认）**：阅读器内置独立「白天 / 夜晚」模式，可在阅读器设置中切换并持久化；**只影响阅读器页面**（正文、顶栏、底栏、目录/设置面板），不影响 app 其它板块主题；首次未选择默认跟随当前 app 主题（墨黑→夜晚、纸白→白天），用户手动选择后以阅读器设置为准；颜色只用现有黑白灰 token（纸白底黑字 / 墨黑底白字），不新增彩色/暖色护眼；切换不丢阅读位置。

#### R5 阅读器设置：翻页格式 + 翻页风格

- **需求（用户确认）**：阅读器内新增设置入口，至少包含：
  - **翻页格式**：`滚动` / `左右翻页`
  - **翻页风格**：`仿真书卷` / `平滑`（用户明确不叫 PPT 式）
- **口径**：
  - 滚动：竖向连续滚动阅读，到章末自动加载下一章；该模式下翻页风格不生效（置灰/隐藏）。
  - 左右翻页：保留点击/横向滑动翻页，章末自动下一章；风格二选一：`仿真书卷` = 拟真纸书翻页（优先手指拖动跟手卷页/翻页，参考成熟实现），`平滑` = 整页左右滑入滑出。
  - 切换翻页格式、风格、白天/夜晚、字号时保持当前章节与字符位置（不跳章首、不丢进度）；设置全局保存（所有书生效）并持久化；原有 `Aa` 字号调整保留可用。
  - 仿真书卷若确需第三方库，按工作约束先另开 pi 会话问 minimax m4 意见，未确认前不新增依赖。
- **验收方向**：设置入口可达；两格式/两风格可切换且持久化；滚动连续跨章；左右翻页两种风格可区分（仿真书卷跟手卷页 / 平滑整页滑入滑出）；跨模式位置保持；双主题下阅读器设置面板可用；性能达标。

**流程与并行约束**：5 个需求各由 1 个独立 Codex 设计会话负责（`design/agent-history/`、`design/reader-auto-chapter/`、`design/reader-toc/`、`design/reader-theme/`、`design/reader-settings/`）。R1 与阅读器可并行；R2–R5 共享 `ReaderScreen.kt`，**实现必须串行**（先 5 份 spec 定稿，再按合并基线依次派 pi worker/合并），不并行改同一文件。每个 Codex 先出 spec（按 `docs/agent/design-spec.md` 8 节 + 契约，含假设/未决/改动上限/验收命令），spec 阶段不做 git 写操作，由协调者统一提交。

#### 完成记录（2026-12-22，5 项全部评审 approve）

- **流程**：5 项各 1 个独立 Codex 设计会话（Run `run_a3cdc77e6c77`）→ spec + S2 契约 → 串行/并行 pi worker 实现 → 合并 → 新 Codex 会话只读评审（含 §10.6 G 项）；全部未 push、未改版本号/包名。
- **R1 Agent 会话历史（`design/agent-history/`）**：spec `0bf6e5e` 后并入 `d25aec8`/`24cc802`；实现分支 `9a64594` 合并 `312b9d9`，S4 修复 `17ae322` 合并 `43d7bf8`（`AgentScreen.resetAll` 调 `prefs.resetSession()`、`sessionTitle` 改 code point 截断、补冷启动旧指针/`openSession→send`/emoji 测试）。评审 `review-20261222.md` **changes-required**（1 major+2 minor+1 nit）→ `review-20261222-r2.md` **approve**（0/0/0/0）。生产 +395/−56、含测试共 +791/−78，超 spec 300/500 上限；评审逐文件核对确认均来自 spec 直接要求（历史弹层/分页/草稿状态机/会话聚合/迁移/测试），归因可接受并记录。冷启动空白新会话不落库、首次发送才建会话；app 内切页保持；历史入口列表/分页/打开续聊；旧数据归 `legacy` 迁移不丢。
- **R2 阅读器自动切章（`design/reader-auto-chapter/`）**：spec `62fad50`；实现 `211a45a` 合并 `cf7f531`（`ReaderScreen.kt` +126/−30、`ReaderAutoChapterTest.kt` 222 行）；评审 `review-20261222.md` **approve**（0/0/0/0）。`goToChapter` 唯一切章入口、相邻章后台预取 + LRU 3 章缓存（`RdCached`）、上一章回退末页、分段绝对偏移 `base`/`segChars`、字号/尺寸清缓存重预取；13/13 测试（旧代码 12 红）。
- **R3 目录居中 + 当前章高亮（`design/reader-toc/`）**：spec `d0f75c6` + 接缝更新 `d25aec8`；实现 `43a16fe` 合并 `1492b13`（`ReaderScreen.kt` +48/−12、`ReaderTocTest.kt` 201 行）；评审 `review-20261222.md` **approve**（0/0/0/0）。去掉无效内层 `ScrollView`，卡片式章节项（当前章 `accent` 底/`onAccent` 字、普通章 `surface2` 底/`ink` 字），打开自动居中 `tocCenterScroll`，点击 `goToChapter(i)`。
- **R4 阅读器白天/夜晚（`design/reader-theme/`）**：spec `b3bd0e4`；实现 `253ac79` 合并 `5656545`（`BottomSheet.kt` +17/−6、`ReaderScreen.kt` +110/−15、`StateView.kt` +12/−7、`ReaderThemeTest.kt` 127 行）；评审 `review-20261222.md` **approve**（0/0/1 minor/0；minor：StateView 已渲染态切模式只 invalidate 不重渲染，留 R5 接线/后续确认，不阻塞）。`ReaderTheme`（`lilcount.ui`/`reader.theme=day|night`，缺省跟随 app 主题）、`ReaderSkin` 复用既有 values/values-night token、`readerColor/readerMode/setReaderMode`，只换色不重排；`BottomSheet/StateView` 可选 `colorOf` 默认行为不变。
- **R5 阅读设置 + 滚动 + 仿真书卷/平滑（`design/reader-settings/`）**：spec 初版 `62fad50`，回填接缝 `156f724`、同步修复细节 `0a352fc`；实现 `e2a74f4` 合并 `2aab4c1`（`ReaderScreen.kt` +349/−120、`ReaderSettingsTest.kt` 191 行，总新增 540 ≤550；主路由 quota 429 后按预案用备选 `magpie/agnes-cn/agnes-3.0-flash` 完成定向修复）。评审 `review-20261222.md` **approve**（0 blocker / 0 major / 3 minor / 2 nit；非阻塞：高交互路径自动化覆盖有限、坏值用例未回查不删键/f-pct 公式测试内复写、R4 StateView 遗留；nit：局部单行压缩、`@JvmField`）。设置面板承载阅读模式（白天/夜晚）、翻页格式（滚动/左右翻页）、翻页风格（仿真书卷/平滑，滚动下置灰保留值）；默认左右翻页+平滑；持久化 `pref` `reader.format/reader.style`；滚动单层自绘只画视口、章末/章首越界手势经 `stale` 守卫不连跳；仿真书卷项目内 Canvas 自绘跟手卷页，无第三方依赖；切换保持章节与字符位置；`Aa` 保留。
- **验证与构建**：全量 `.\gradlew.bat testDebugUnitTest --no-daemon --max-workers=1`（临时会话 `JAVA_TOOL_OPTIONS=-XX:TieredStopAtLevel=1` 规避本机 JDK17 Robolectric SQLite C2 崩溃，不持久化）→ **51 suites / 378 tests / 0 failures / 0 errors / 0 skipped**（ReaderSettingsTest 7/7）；`node --check app/assets/app.js` exit 0；`git diff --check` 新增范围无输出；`AGENTS.md §10.6` 三条复核（G 项）：全仓命中均为 AGENTS/design 历史评审/S4AgentConfigTest 假值，本轮新增行 0 命中。`.\build.ps1 -Version 0.41.1` 构建 `out/LilCount-0.41.1.apk`（1,490,339 字节，SHA-256 `733f7f0a2b271a8f63d5fad7073e55a9d0c6d51346183185bdec86587431d3aa`；versionCode 44 / versionName 0.41.1 未改，签名证书 SHA-256 `255f63d8c75e579c6c23258b86f475b636aae192449ad1abff8363f328033d28` 同基线）。
- **模拟器冒烟（Android API 36，1080×2400，density 420）**：导入 12 章 TXT 测试书——① 冷启动智能体显示空白新会话，「历史」弹层空态「还没有历史对话」；② 目录卡片当前章整卡反色高亮，切到第 10 章后重开目录自动滚到该章并高亮；③ 阅读模式切白天仅阅读器变纸白（app 整体主题不受影响）；④ 设置面板默认「夜晚/左右翻页/平滑」，切「滚动」后翻页风格组置灰并显示「仅左右翻页时生效」，滚动模式 18 次上滑从第 10 章自动续到第 12 章（98%），页脚为「第 x / 12 章 · pct%」无页码；⑤ 切回「左右翻页」保持第 12 章 97% 位置（4/5 页），「仿真书卷」横滑翻到 3/5 页、「平滑」横滑回 4/5 页。
- **未做 / 留待用户验收**：真机实测与真实模型发送建会话/多会话列表（模拟器未配置可用 key，R1 仅冒烟空白新会话+历史空态；R1 历史列表/迁移/清数据由 13 例单测覆盖）；R5 评审 3 minor/2 nit 与 R4 StateView minor 记录不阻塞；**未 push**，未改版本号；用户验收后再决定发版。

#### 发版记录（2026-12-22，0.41.2）

- 用户同意发版：`versionCode 45` / `versionName 0.41.2`（`chore(release): 0.41.2`，`a4618d9`）；`node --check app/assets/app.js` exit 0；`testDebugUnitTest` 51 suites / 378 tests / 0 failures / 0 errors / 0 skipped；`build.ps1 -Version 0.41.2` 构建 `out/LilCount-0.41.2.apk`（1,490,342 字节，SHA-256 `bdc761a3cc9543437533c72fd4f5f562074aeba91c863a9552ab1206bf7c3d04`，证书 SHA-256 `255f63d8c75e579c6c23258b86f475b636aae192449ad1abff8363f328033d28` 同基线，versionCode 45 / versionName 0.41.2 已核）。
- 双发：Gitee `master`（`update.json` + `dl/LilCount-0.41.2.apk`，提交 `b159334`）与 GitHub Release `v0.41.2`（tag 指向 `a4618d9`，标题 `LilCount 0.41.2 - 会话历史与阅读器体验升级`）；两边回下载校验 size 1,490,342、SHA-256 `bdc761a3…7c3d04` 与 `update.json` 一致。

### 12.32 2026-12-23 需求批次：聊天 Markdown 文档式展示 + 阅读选中问 AI（用户逐条确认，已定案）

**工作约束（两项都适用）**：最少必要代码、最佳性能、最完整的功能实现；尽量参考成熟项目与既有实现，避免重复造轮子；视觉只引用既有黑白灰 token，不新增色值 / 字体；不改 `versionCode` / `versionName` / `package` / R8 / `AndroidManifest.xml`；不 push；流程照旧：pi 需求 → 每个需求一个 Codex 设计（spec + 实现契约 + 派 pi worker）→ 合并 → 新 Codex 会话只读评审（含 §10.6 G 项）→ 修复直至 approve。**用户已授权本批次可引入开源 Markdown 库**（见 M1-4）。

#### M1 智能体聊天改 Markdown 文档式展示

- **现状**：`ui/AgentScreen.kt` 的 `MarkdownMini` 只处理四种写法（`**加粗**`、`- ` / `* ` 列表、行内 `` ` ``、表格行——表格仅换等宽字体，竖线仍在）；标题 `#`、有序列表、引用 `>`、代码块、分割线、链接、嵌套列表全部原样吐符号；且流式输出阶段完全不渲染（`m.streaming` 时直接 `text = m.text`）。
- **需求（用户逐条确认）**：
  1. 常见 Markdown 语法全部渲染成文档式排版，不再出现原始符号：标题（多级）、有序 / 无序列表（含嵌套缩进）、引用块、代码块（含语言标记）、分割线、链接、行内代码、表格、加粗 / 斜体 / 删除线。
  2. **流式输出过程中也要实时渲染**（当前是纯文本直出）。
  3. 代码块**不需要**单独的「复制」按钮。
  4. **允许引入开源 Markdown 库**；具体库与版本、能否在本机拉取（只临时复用 `HTTP_PROXY` / `HTTPS_PROXY`，不新增环境变量）、拉不到时的自研兜底方案由 spec 定；新增依赖属 Gradle 配置改动，按 §4 必须串行且与 Manifest / 版本号同批。
- **不影响**：现有消息折叠 / 展开、已停止 / 未完成 / 未保存状态行、ThoughtLine、工具结果不进正文（防注入口径不变）、历史会话与排队行为。
- **验收方向**：给定一份覆盖上述语法的样例回复，聊天页不再出现原始符号且层级正确；流式过程中同样是渲染后的形态（未闭合语法不闪烁、不炸版）；长回复折叠 / 展开仍可用；墨黑 / 纸白双主题可读；单测覆盖渲染器（含未闭合语法、表格、嵌套列表）；既有单测全绿。

#### M2 阅读器选中文字问 AI（参考 Orca 批注浮层）

- **现状**：阅读页正文是自绘（`ui/ReaderScreen.kt` 的 `ReaderPageView` / `ReaderScrollView`，文字直接画在 Canvas 上），**目前没有任何文字选中能力，也没有批注 / 高亮存储**。
- **需求（用户逐条确认）**：
  1. 长按选中正文文字，可拖动调整选区；选区上出现操作条，**先只要「问 AI」一个按钮**。
  2. 点「问 AI」后，在**阅读页内**弹出小浮动框（不跳转到聊天页）。形态参考用户提供的 Orca 批注浮层：圆角小卡片，主体是多行输入框（可写批注 / 提问），底部左「取消」+ 右主按钮（图中为「添加」，本项目语义为提交提问；具体文案由 spec 定）。
  3. AI 回答就显示在阅读页的这个浮动框里。
  4. 批注 / 高亮**不持久化**：不存高亮、不存批注本体，重开书看不到。
  5. 问答**保留对话历史**，且与主页面聊天区分开：给 agent 增加**工作区**概念——主页面聊天在**默认工作区**，阅读问答在新增的**阅读工作区**；两个工作区的会话与历史互不干扰（主页面「历史」只看默认工作区；阅读工作区历史在哪里查看由 spec 定）。
- **验收方向**：长按可选中、选区可调、操作条只有「问 AI」；浮动框在阅读页内出现、可输入、可取消、可提交；回答在浮动框内展示；关书重开无高亮 / 批注残留；阅读问答进阅读工作区并留在历史里，主页面聊天与历史不受影响；滚动 / 左右翻页两种模式都可用；app 双主题与阅读器白天 / 夜晚都可用；单测覆盖选区计算、工作区隔离、旧数据迁移（旧会话归默认工作区不丢）；既有单测全绿。

**未决问题（Codex 设计时标 `Q` 交回，不自行拍板）**：`Q1` Markdown 库选型与本机可获取性；`Q2` 流式增量渲染策略（未闭合语法如何处理）；`Q3` 工作区数据模型、旧数据迁移口径、阅读工作区历史的查看入口；`Q4` 阅读问答是否携带书名 / 章节 / 选中原文作为上下文；`Q5` 选区是否允许跨段 / 跨页、图片是否不可选；`Q6` 浮动框文案与主按钮语义。

**流程与并行约束**：两个需求各 1 个独立 Codex 设计会话（`design/agent-markdown/`、`design/reader-ask-ai/`）。M1 与 M2（工作区改造）都会改 `ui/AgentScreen.kt` 与 agent 会话层，**实现必须串行**（先两份 spec 定稿，再按合并基线依次派 pi worker / 合并），不并行改同一文件。spec 阶段不做 git 写操作，由协调者统一提交。

#### 拍板更新（2026-12-26，用户逐条确认，覆盖上文相应口径）

- **M2 工作区模型改判**：工作区 = 一个文件夹，**一本书一个工作区**（`workspace` 一列取值 `book:<bookId>`，**不加 `book_id` 列、不建新表**）；同一本书的新旧会话都在该书工作区里，不同书互不串；进书提问时**可选「继续上次 / 新会话」**，无旧会话时直接新会话；书内浮动框保留「历史」面板（只列本书）。
- **主页面「历史」改判**：**能看到书的工作区文件夹**，名字为 `<书名> 工作区`（默认工作区仍是主聊天）；可自由切换，**默认停在上次选择的位置**（`pref` 持久化，不删旧键）；在书工作区里打开会话继续聊，归属仍是那本书的工作区。**不再采用上文「主页面历史只看默认工作区」的口径。**
- **Q4 定稿**：每轮注入「书名 + 章节名 + 选中原文（≤1200 码点）+ 问题」，只进当轮请求、不落 `agent_msg`，浮动框顶部保留引用卡。
- **Q5 / Q6 定稿**：选区限当前页 / 当前已加载 segment 内跨行跨段，不跨页不跨章，图片不可选；文案为顶部「问 AI」、占位「就选中内容提问…」、左下「取消」（生成中「停止」）、右下「提问」（生成中「思考中…」）。
- **Q7 改判为 B**：阅读问答走**独立运行通道**（`readerLoop`），与主聊天**真正并行**，不再用 `E_BUSY` 互相拦截；事件与取消严格隔离，阅读确认卡只进阅读确认 handler。
- **Q8（新增）**：阅读浮动框里的 AI 回答**复用 M1 的 `AgentMarkdown`**（不再用纯文本），链接点击统一先弹确认再交系统浏览器。
- **用户工作约束（写入 spec §0 硬约束）**：最佳性能、最少代码、最完整的功能实现；不为了解耦牺牲这三项，不顺手重构无关代码。
- **M1 流式口径改判（B 方案）**：取消「流式未闭合语法实时隐藏 / 收敛」与「解析前字符串转义」两套启发式；未闭合语法流式与终帧一致按字面量显示（不吞字、不反向闪动）；唯一后处理是 AST 层「数字两侧单 `*` 还原」。

#### M1 完成记录（2026-12-26，评审 approve）

- **S1 设计（Codex）**：`design/agent-markdown/spec.md`（8 节 + S2 契约）；选型 `org.commonmark:commonmark` + `commonmark-ext-gfm-tables` + `commonmark-ext-gfm-strikethrough` **0.21.0**（BSD-2-Clause、Java 7 字节码，匹配本项目 `jvmTarget 1.8` 且不开 R8；0.22+ 为 Java 11 字节码故不选）；3 行依赖由协调者加入 `app/build.gradle.kts`（`d727db0`）并实测 `:app:dependencies` 可解析。
- **S2 实现（pi worker）**：`AgentMarkdown.kt`（新建）+ `AgentScreen.kt`（删除旧 `object MarkdownMini`，`TAG_LIVE` 改挂 `LinearLayout` 并改调 `bindLive`）+ `AgentMarkdownTest.kt`（新建）；合并 `806ae3f`。
- **S3 评审 4 轮**：
  - R1 `review-20261226.md` **changes-required**（0 blocker / 5 major / 4 minor / 2 nit，G 项通过）→ S4 修复合并 `f07f6d5`。
  - R2 `review-20261226-r2.md` **changes-required**（2 major）→ S4 R2 合并 `efe01cf`；协调者自查发现解析前转义污染代码块与中文斜体，退回收窄后合并 `3615dc8`。
  - R3 `review-20261226-r3.md` **changes-required**（3 major）→ 根因是「解析前改原文」+「解析后未闭合收敛」两套启发式；**用户拍板 B 方案**，spec 改判 `4e0ba91`，S4 R3（删代码为主）合并 `d928d0e`。
  - R4 `review-20261226-r4.md` **approve**（0 blocker / 0 major / 0 minor，G 项通过）。
- **取舍**：AI 打字时已写完的段落照常实时排版；未闭合的 `**` / 半截表格 / 未写完的代码围栏会短暂原样显示，写完立刻变成排版（用户已确认接受）。
- **验证**：主分支全量 `testDebugUnitTest` → **52 个 XML / 396 tests / 0 failures / 0 errors / 0 skipped**；`AgentMarkdown.kt` 334 行（上限 430）、`AgentMarkdownTest.kt` 417 行（上限 420）、`AgentScreen.kt` 本轮零改动；`AgentMarkdown` 对外接缝签名（`parse` / `bind` / `bindLive` / `renderCollapsedText` / `isSafeLink`）自始未变。
- **未做 / 留待用户验收**：真机实测由用户验收；**未 push，未改版本号 / 包名**。

#### M2 进度（2026-12-26）

- **S1 设计（Codex）**：`design/reader-ask-ai/spec.md` 已按上述拍板定稿（提交 `7a5de86`），Q3–Q8 无未决项；视觉示意 `design/reader-ask-ai/mock/index.html`（用户已看过并认可造型）。
- **S2 实现（pi worker）**：M1 复审 approve 后已派发（单 worker 串行，不拆并行），基线 `4ad8160`；改动上限生产 ≤1354 行、测试 ≤900 行（spec §8.7）。
- **待办**：S2 交回 → 合并 → 新 Codex 会话只读评审（含 §10.6 G 项）→ 修复直至 approve → 用户验收。

#### M2 完成记录（2026-12-29，评审 approve）

- **S1 设计（Codex）**：`design/reader-ask-ai/spec.md`（8 节 + §8 S2 契约），视觉示意 `design/reader-ask-ai/mock/index.html`（用户已认可造型）；Q3–Q8 全部拍板后定稿，中途按用户拍板两次改判（默认新会话草稿 + 旧会话只能走「历史」）。
- **S2 实现（pi worker）**：`ReaderSelection.kt`（选区纯函数）、`ReaderAskState.kt`（纯 Kotlin 状态）、`ReaderScreen.kt`（自绘选区 / 手柄 / 操作条 / 浮动框 / 历史面板 / 键盘避让）、`Schema.kt` + `Migration.kt`（v6 → v7 只加 `workspace` 列）、`SessionStore.kt` / `AgentPrefs.kt` / `AgentLoop.kt` / `AgentWiring.kt` / `AgentServices(Impl).kt`（工作区、双通道、事件隔离）、`AgentScreen.kt`（历史文件夹胶囊 + 持久化）、`MainActivity.java`（3 处接线）、`AgentMarkdown.kt`（批准条件项：末尾默认 `colorOf` 配色参数）；合并 `a94e454`。
- **S3 评审 5 轮**：
  - R1 `review-20261226.md` **changes-required**（3 major）→ S4 R1 合并 `ca3623b`（直接提问会话一致 / 弹层遮罩可关 / 浮动框高度）。
  - R2 `review-20261226-r2.md` **changes-required**（2 major）→ S4 R2 合并 `eddbe16`（在途态防重入 / 真实布局高度约束）。
  - R3 `review-20261226-r3.md` **changes-required**（2 major）→ **用户拍板改判**：书内**默认新会话草稿**、**旧会话只能通过「历史」进入**，删除整套「继续上次 / 新会话」选择条与自动续接；spec 改判 `94cc35d`，S4 R3 合并 `013b19b`。
  - R4 `review-20261226-r4.md` **changes-required**（1 major：无键盘时浮动框溢出、按钮被压成 0 高）→ S4 R4 合并 `1d6a285`（压缩循环去掉 `isKb` 限制）。
  - R5 `review-20261226-r5.md` **approve**（0 blocker / 0 major，G 项通过）。
- **最终口径**：长按选中正文（选区限当前页 / 当前已加载 segment，图片不可选）→ 唯一「问 AI」按钮 → 阅读页内圆角浮动框（可输入 / 取消 / 提交，回答走 M1 `AgentMarkdown`）→ 批注 / 高亮不落库 → 每次打开浮动框为该书工作区新会话草稿（首次发送才落库，同次打开多轮同会话）→ 旧会话只能从顶栏「历史」进入（加载期间提交禁用、忽略改选、失败回滚并提示）→ 主页面「历史」可见 `默认工作区` 与 `<书名> 工作区` 文件夹、默认停在上次选择 → 阅读问答走独立 `readerLoop` 与主聊天真正并行、事件 / 取消 / 确认卡隔离。
- **验证**：主分支全量 `testDebugUnitTest --rerun-tasks` → **54 个 XML / 420 tests / 0 failures / 0 errors / 0 skipped**；生产累计新增 989 行（上限 1315）、`ReaderScreen.kt` 530 行（上限 555）、测试累计 1028 行（上限 1090）。
- **未做 / 留待用户验收**：真机 / 模拟器冒烟（真实 IME 高度与 adjust、长按与手柄手势、真实 `ConfirmCenter` 遮挡、四主题 × 360dp 可读性）待执行；**未 push，未改版本号 / 包名**。
- **本地验收包（2026-12-29）**：`build.ps1 -Version 0.41.2-m1m2` 构建成功，产物 `out/LilCount-0.41.2-m1m2.apk`（1560 KB；`versionCode 45` / `versionName 0.41.2` 未改，包名与显示名已核）；仅本地产物，**未发版、未上传**（已被 0.41.3 正式包取代）。

#### 发版记录（2027-01-01，0.41.3）

- 用户同意发版并升版本号（0.41.2 已于 2026-12-22 发过版，同版本号重发无法触达已装设备，故升版）：`versionCode 46` / `versionName 0.41.3`（`chore(release): 0.41.3`，`3a5a0ca`）。
- 验证：`node --check app/assets/app.js` exit 0；全量 `testDebugUnitTest --rerun-tasks` → **54 个 XML / 420 tests / 0 failures / 0 errors / 0 skipped**；`AGENTS.md §10.6` 三条复核：G1 全仓 2375 行全部位于 `design/**` 历史评审与 `AGENTS.md`（排除后 **0 行**）；G2 排除 `design/`、`AGENTS.md` 后仅 7 行，全部在既有测试夹具 `S4AgentConfigTest.kt`（假值，非真实凭据）；G3 **0 命中**。
- 构建：`build.ps1 -Version 0.41.3` → `out/LilCount-0.41.3.apk`（1,596,939 字节，SHA-256 `df7f10c0f10ae8ff4ec22fde9760b80cb295eae306883ff58e323fca248ee4b1`；签名证书 SHA-256 `255f63d8c75e579c6c23258b86f475b636aae192449ad1abff8363f328033d28` 同基线；包名 `com.orangefish.lilcount`、显示名 `LilCount`、versionCode 46 / versionName 0.41.3 已核）。
- 源码：main 推送至 GitHub（`e18a631..3a5a0ca`，含 M1 + M2 全部 41 个提交），tag `v0.41.3` 指向 `3a5a0ca`。
- 双发：Gitee `master`（`update.json` + `dl/LilCount-0.41.3.apk`，提交 `930d0fe`）与 GitHub Release `v0.41.3`（标题 `LilCount 0.41.3 - 聊天 Markdown 文档式渲染 + 阅读选中问 AI`）；两边回下载校验 size 1,596,939、SHA-256 `df7f10c0…8ee4b1`，与 `update.json` 完全一致。
- 用户验收：模拟器验收清单通过，AI 回答链路由用户实测确认无问题。
- 更新链路实测（模拟器，已装 45）：设置 → 更新 → 检查更新 → 显示「有新版本 v0.41.3」（包大小 1.5 MB · SHA `df7f10c0`）→ 下载完成并通过 SHA-256 校验（按钮转「安装」）；随后 `adb install -r` 覆盖安装 0.41.3 成功（versionCode 46 / versionName 0.41.3），冷启动无崩溃。
- **发版后发现的两条既有问题（不阻塞发版，记待办）**：① 原生壳**没有冷启动自动检查更新**（0.38.1 的自动检查只在旧 WebView 链路），现在只能手动「检查更新」；② 应用内安装需要系统「允许安装未知应用」，授权后更新页仍停在「去设置」，需重进更新页才刷新为「安装」。

### 12.33 2027-01-01 需求批次：更新链路两条修复（0.41.3 发版后实测发现，用户已同意修）

**背景**：0.41.3 发版后走了一遍应用内更新链路（手动检查 → 下载 → SHA-256 校验 → 安装），发现上面两条既有问题。用户已同意修，并授权派发。

**需求 1 · 冷启动自动检查更新**

- App 冷启动（进程首启）时后台查一次 `update.json`（复用既有 `UpdateManager.fetchJson` 与既有 `UPDATE_JSON_URL`，**不新增 URL、不新增环境变量**）。
- `versionCode` 大于已装版本、且该版本未被「忽略这个版本」时，给用户一个可判定的新版提示；提示形态由设计定（不新增色值 / 字体，只用既有 token）。
- **不自动下载、不自动安装**；下载与安装仍由用户在更新页点。
- 检查失败（断网 / 非 200 / JSON 坏 / 字段不完整）**全程静默**：不弹层、不 toast、不影响启动与当前操作。
- 不打断用户正在做的事：有弹层 / 键盘 / 输入在途时不抢焦点（延后或降级为入口标记，由设计定并写进验收）。
- 同一版本不重复骚扰：已忽略的版本不再提示；提示频次上限由设计定并写进验收。
- 手动「检查更新」行为与文案不变。

**需求 2 · 授权安装权限后更新页自动刷新**

- 从系统「允许安装未知应用」设置返回后，更新页重新判定授权状态：已授权且原生下载状态为 `ready` → 按钮回到「安装」（`phase=ready`）；未授权仍显示「去设置」。
- 不改下载 / SHA-256 校验 / 安装 / 清理逻辑，不改现有文案。

**不影响**：版本号与包名（本次**不改** `versionCode` / `versionName` / `package`）、手动检查更新、下载与安装逻辑、忽略语义、M1 / M2 产物与 `AgentMarkdown`。

**验收标准（可判定）**

- A1 冷启动且远端 `versionCode` > 已装、未忽略 → 用户能看到新版提示，且**没有**任何自动下载 / 自动安装动作。
- A2 远端版本 ≤ 已装 / 已被忽略 / 检查失败 → 冷启动**不出现**任何提示、不出现 toast、启动不受影响。
- A3 有弹层或键盘在途时冷启动检查不抢焦点（按设计定的降级口径判定）。
- A4 同一版本重复冷启动不重复骚扰（按设计定的频次口径判定）。
- A5 手动「检查更新」路径与文案零变化。
- A6 更新页处于「去设置」→ 授权后返回 → 按钮变「安装」；未授权返回仍为「去设置」。
- A7 全量 `testDebugUnitTest` 绿；新增断言先在未改生产代码上真实失败（行为级，非编译失败）。

**流程**：pi 需求（本节）→ Codex 设计（`design/update-coldstart/spec.md`）→ Codex 派 pi worker 实现 → 协调者合并 → Codex 新会话只读评审（含 §10.6 G 项）→ 用户验收。**本批次不发版**。

#### 完成记录（2027-01-01，R2 复审 approve）

- **S1 设计（Codex）**：`design/update-coldstart/spec.md`；R1 评审打回后按用户拍板出 **R2 修订版**（文首「R2 修订记录」+ 删除清单 + 净减测算 + §8 实现契约），合并 `2bae1b2`。
- **S2 实现（pi worker）**：R1 合并 `8d4ebb2`；R2 合并 `ad66628`（`1e4c556`）。
- **S3 评审**：
  - R1 `review-20270101.md` **changes-required**（B1 旧 WebView 双检 / 双存储；M1 压栈顺序与 `need_permission` 被覆盖；M2 未测真实接缝；N1 hint 无 TTL）。
  - R2 `review-20270101-r2.md` **approve**（B1 / M1 / M2 / N1 与 A1–A8 全部通过；G 项脱敏通过；仅两条非阻断 nit：N2 `coldStartRestore` 赋值时机由进程闸门兜底、N3 测试精简后少量旧断言未单列）。
- **用户拍板**：允许修改 `app/assets/app.js`；优先**删除**旧界面（WebView）更新逻辑而非打补丁；**总代码必须净减**。
- **最终口径**：旧 WebView 冷启动自动检查 / 自动弹层 / `#sheetUpdate` / `#rowUpdate` / 7 个更新桥接方法全部删除；`updateIgnored` 单一存储（`pref` 表），旧 `localStorage` 记录启动时幂等搬迁（pref 已有值不覆盖、写成功才清 localStorage、失败留键重试）；`updateHint` 7 天 TTL；`seedAvailable` 保护 `need_permission`；`openUpdateFromColdStart` 先预检、失败 `popPage()` 回退；`decide()` 统一判定（busy / 开页失败 → 只写 hint）。
- **验证（主分支，协调者复核）**：全量 `testDebugUnitTest --rerun-tasks` → **55 XML / 432 tests / 0 failures / 0 errors / 0 skipped**；`node --check app/assets/app.js` exit 0；`app/**` 相对基线 `5a475ed` **净减 −251 行**（ADDED 354 / DELETED 605）；本批 10 个改动文件 §10.6 三条均 0 命中；`UpdateManager.java`、`AndroidManifest.xml`（versionCode 46 / versionName 0.41.3 未改）、Gradle、`build.ps1` 零 diff。
- **已知口径**：关闭原生页开关（`UiFlags`，当前无界面入口）退回旧界面后，旧界面不再提供应用内更新 —— 用户已接受。
- **未做**：本批次原计划不发版；用户验收后已同意升版发布（见下方发版记录）。

#### 发版记录（2027-01-01，0.41.4）

- 用户同意发版并升版本号：`versionCode 47` / `versionName 0.41.4`（`chore(release): 0.41.4`，`624e31d`）。
- 验证：`node --check app/assets/app.js` exit 0；全量 `testDebugUnitTest --rerun-tasks` → **55 XML / 432 tests / 0 failures / 0 errors / 0 skipped**；`AGENTS.md §10.6` 三条：G1 排除 `design/`、`AGENTS.md` 后 **0 行**；G2 仅既有测试夹具 `S4AgentConfigTest.kt` 7 行假值；G3 **0 命中**。
- 构建：`build.ps1 -Version 0.41.4` → `out/LilCount-0.41.4.apk`（1,595,520 字节，SHA-256 `730e27168d58a123f89bdfe5cd5031ae3c9dce7b5a49d427c131e3fbcd104767`；签名证书 SHA-256 `255f63d8c75e579c6c23258b86f475b636aae192449ad1abff8363f328033d28` 同基线；包名 / 显示名 / versionCode 47 / versionName 0.41.4 已核）。
- 源码：main 推送至 GitHub（`364ffd4..624e31d`），tag `v0.41.4` 指向 `624e31d`。
- 双发：Gitee `master`（`update.json` + `dl/LilCount-0.41.4.apk`，提交 `a603d65`）与 GitHub Release `v0.41.4`（标题 `LilCount 0.41.4 - 冷启动自动检查更新 + 更新页权限返回刷新`）；两边回下载校验 size 1,595,520、SHA-256 `730e2716…d104767` 与 `update.json` 完全一致。
- **新功能实测（模拟器，已装 46）**：冷启动自动弹出「有新版本 v0.41.4」更新页（包大小 1.5 MB · SHA `730e2716`），**未自动下载 / 安装**；同版本再次冷启动**不再弹**（24 小时节流生效）。


