# LilCount · 项目进度与关键信息

> 最后更新：2026-12-04 · 版本 0.39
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
.\build.ps1 -Version 0.38
```

实测环境：Android SDK（build-tools 36.0.0、platforms android-36）+ 仓库外共享的签名 keystore（别名 lilcount）+ JDK 17。
没有 `platforms;android-34` 时脚本会警告后拿 36 的 `android.jar` 编译（能过，但别用 35/36 才有的 API）。
PATH 上的 `java` 是 Java 8，跑不了 d8.jar，脚本一律用 `$Jdk\bin\java.exe`。

签名：keystore 放在仓库外并长期固定（别名 `lilcount`），`build.ps1` 从
`LILCOUNT_KEYSTORE` / `LILCOUNT_KS_PASS` 读取。**多 worktree 必须指向同一份**，
否则每份各生成一把 key，同包名装不上第二份。

构建顺序：生成 R.java → javac → d8 → aapt 打包 → 塞 classes.dex → 对齐 → 签名；
`build.ps1` 末尾会自己跑 `aapt dump badging` 核一下包名/显示名。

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
- 近 7 / 30 天切换；支出折线（收入有绿色虚线）+ 日均 + 笔数 + 单笔最高 + 连续记账
- 分类占比；存入单列，不计入支出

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

### 素纸换肤（0.36）留下的尾巴（S4 评审归档）

- `.switch` 开关仍是 11px 胶囊 + 圆形钮，是全页唯一的非 0 圆角形状（spec §5 只豁免「头像 / tab 选中点」）
- 支出分类有 6 个，spec 五色表只有 5 个色：`好玩` 暂时回退三级墨 `--label3`；下一版补 `--c6`
- 分享卡已改 canvas 2D 折纸（0.39）：旧深色渐变 + iOS 色已随 `buildShareCard()` 一起删除，本轮销项；`CATS[].color` 字段现在没有任何渲染路径在用（先留在表里，删不删看下一版）
- **统计口径已改为「只算支出」**（日均 / 按日折线 / 花在哪占比）：旧口径把收入也算进分母，会让「日均支出」含工资、占比与构成条打架。超过纯换肤范围，记在这里备查
- 年度总结从「每月 3 根柱」改成「12 柱同色 + 当月绿」（spec §8），收入/存钱只在 `存下 ¥x · 收入 ¥y` 文字里

### 协作流程的前置（已定案）

- **构建与签名**：只用 Windows 本机 `build.ps1` + 仓库外共享 keystore，已解决。项目没有 Linux 协作者，
  `build.sh` / `setup.sh` / `dl/` 属历史遗留，不维护、不再列为待办，也不再讨论 proot/WSL。
- `app.js` 未拆模块：2400 行单 IIFE，两个 worker 同时改必冲突。拆成 `icons/state/ledger/stats/fund` 后，并行才从「理论上可以」变成「实际不冲突」
- `design/` 目前只有 README，第一个 feature 的 `spec.md` 尚未产出
- 无自动化测试：只有 `node --check` 与 jsdom 半手工脚本，评审要自己跑验证
