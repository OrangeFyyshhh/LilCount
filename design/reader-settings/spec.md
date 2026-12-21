# 阅读器设置：翻页格式（滚动 / 左右翻页）+ 翻页风格（仿真书卷 / 平滑）

> 阶段：S1 设计（Codex） · 2026-12-22
> 需求源：`PROJECT.md §12.31 R5`（用户逐条确认口径）。
> 实现串行：R2 / R3 / R4 / R5 共用 `ui/ReaderScreen.kt`，由协调者按合并基线串行派工；本 spec 同时给出与 R2 / R3 / R4 的接缝。
> 本项只组装既有原生组件（`BottomSheet`、`T.font.*` / `T.color.*` token、自绘正文），**不新增视觉语言、不出 OpenMotion 稿与截图**（沿用 `design/model-list-scroll/spec.md` 先例；视觉验收以真机双主题冒烟为准）。

## 0. 硬约束

1. 基准视口 390×844；360dp 宽下顶栏仍须放下「返回 · 标题 · 目录 · Aa · 设置」（标题 `ellipsize=END` 让位）；刘海 / 挖孔沿用既有 `safeTop` / `safeBottom` 与 `applyMetrics()` 内边距。
2. 两套 app 主题（`values` = ink 墨黑、`values-night` = paper 纸白）与 R4 阅读器白天 / 夜晚同时成立：**所有颜色只经 `T.color.*` 取色**（R4 合入后经其阅读器取色接缝）；不新增十六进制色值、ARGB 常量、color 资源或 `T.*` 字段。
3. 动效时长 160–320ms：`平滑` 完成 / 回弹 200ms（`T.motion.base`）；`仿真书卷` 完成 280ms（`T.motion.slow`）、回弹 200ms；曲线统一 `T.motion.ease`（`cubic-bezier(0.32,0.72,0,1)`）；`context.reducedMotion()` 为真时全部时长 0（直接落位）。**手指拖动跟手不受动画时长约束**。
4. **零新依赖**：仿真书卷用 `Canvas` 裁剪 + `Path` + `LinearGradient` 自绘，**不用第三方库、不用整页离屏 Bitmap**；不加字体、不加图标资源、不改 Gradle。
5. 不改 `versionCode` / `versionName` / `package` / R8 / `AndroidManifest.xml` / `app/assets/**` / `docs/**` / `PROJECT.md` / `AGENTS.md`；不碰 `agent/**`、`SettingsPage.kt`、`BottomSheet.kt`、`T.kt`、`tokens.xml`、`Schema.kt`、`DataStore.kt`、`MainActivity.java`、`BookStore.java`。
6. 设置全局生效（所有书）并存 `pref` 表既有通道（**不建新表、不改 schema**）：`reader.format`、`reader.style`；缺省 / 未知 / 损坏值回落默认；**不删任何旧键**；读写失败不崩（默认值兜底 + 提示）。
7. 阅读进度存储不变：仍写 `book_progress(chapter, off, chars, font, at)`，`off` 为**章内绝对字符偏移**（= 段起点 + 段内偏移，口径与 `BookStore.readChapterJson` 返回的 `start` / `chars` 一致）。
8. 脱敏：spec / 契约 / 消息 / 测试 / 截图不含本机绝对路径、用户名、密钥、设备序列号。

### 0.1 现状与方案摘要

基线（`0bf6e5e`）`ReaderScreen.kt`：`ReaderPageView` 自绘单页 `RdPage`（`RdPaginator` 按宽高断行分页），触摸在 `ACTION_UP` 判定横滑 / 左右 1/3 / 中央 / 图片，翻页用 `ReaderScreen.turnEffect()`（淡入 + 12dp 平移）；全章一次 `readChapter(..., MAX_CHAPTER=200000)` 分段，`book_progress` 记 `chapter/off/chars/font/at`；顶栏动作 `目录` / `Aa`；目录与阅读器共用 `sheet: BottomSheet?` + `tocOpen`。

**决策（为什么）**

- **滚动格式 = 新增 `ReaderScrollView`（单层自绘 `View` + `OverScroller`），不套 `ScrollView`、不堆页。**
  - 否决「`ScrollView` + 整章高自绘子 View」：硬件 display list 会把整章每行 `drawText` 都录进去并在滚动时逐帧回放；还得多写一层拦截处理横滑与点击分区。
  - 否决「`RdPaginator` 分页后竖向堆页」：分页在页尾留白，章内不连续，图片封顶 0.6 屏也不适合滚动。
  - `RdFlow` 只在**换章 / 换段 / 换字号 / 换尺寸**时排版一次（与现有 `RdPaginator` 同一 `breakText` 断行口径）；滚动帧 `onDraw` 只画视口内可见行（二分定位起点，O(可见行)），不重排。
- **章/段边界与左右翻页共用同一语义**（接 R2）：向下滚到内容底继续上滑 → 下一段 / 下一章（静默加载，不清空当前正文、不弹整屏加载遮罩）；在内容顶继续下拉 ≥ `T.space.xxl`(32dp) → 上一章 / 上一段并落位到其末尾。单次只驻留当前一段，内存与现状同量级。
- **翻页风格 = 两种 canvas 合成：**
  - `平滑`：整页左右滑入滑出——同屏画当前页与目标页，按 `p × width` 水平平移（不需要 bitmap）。
  - `仿真书卷`：纸页卷起——`Canvas` 裁剪当前页（折线左侧）+ 卷边带（`surface3→surface2` 渐变 + `sep` 细边）+ 投影（`scrim→透明` 渐变），折线是随进度扫过的二次曲线，鼓点跟随按下时的 Y。**不做整页 Bitmap 快照**：正文本来就是逐行 `drawText`（一页约 30–50 行），单帧只画两页可视内容 + 1 条 Path + 2 个渐变，成本低于分配 / 拷贝整页 bitmap（1080×2400 ARGB_8888 单张 ≈ 10MB，两张 ≈ 20MB，低端机有 GC/OOM 风险）；无 bitmap 回收问题，R4 换色后下一帧即生效。交互参考 Legado / KOReader 的「拖动跟手 + 阈值落位 / 回弹」。
  - 两种风格共用同一套手势：点按左右 1/3 翻页（带风格动效）；横向拖动实时跟手（`p = |dx| / 页宽`）；松手 `p ≥ 30%` 或同向甩速 ≥ `T.gesture.fling` 完成，否则回弹。
- **设置入口 = 顶栏文字动作 `设置`（最右）+ 复用 `BottomSheet`「阅读设置」**：`[R4 阅读模式组]` +「翻页格式」分段（`滚动` / `左右翻页`）+「翻页风格」分段（`仿真书卷` / `平滑`）。`Aa` 保持原位与行为，面板不重复放字号（避免两处入口状态不同步）。
- **默认值 = `左右翻页` + `平滑`**：两个默认都取与基线行为最接近的选项（基线为分页 + 轻过渡），老用户升级不突然变成卷页 / 滚动。
- **持久化 = `pref` 表**（`reader.format` / `reader.style`）：与 app 其它设置同一读写通道（`prefs.set` / `snapshot` / 导出导入 / 清空数据），无需迁移；`book_progress` 不动。

## 1. 入口与页面

| 项 | 内容 |
|---|---|
| 入口 | 阅读器控制层（点正文中央呼出）→ 顶栏最右文字动作 `设置` |
| 顶栏动作顺序 | 返回 `‹` · 标题（flex）· `目录` · `Aa` · `设置`（均在 `buildTopBar()`，样式沿用 `action()`） |
| 设置面板 | `BottomSheet(this, "阅读设置", buildSettingsContent())`，挂在 `ReaderScreen` 自身（与目录同一个 `sheet` 槽位，同一时刻只开一个） |
| `Aa` | 保留：点按循环 4 档字号（现有 `cycleFont()`），每次 toast `字号 N`；面板内不放字号 |
| 返回顺序 | `onBack()`：全屏看图 → 目录 / 设置弹层（`tocOpen` / `settingsOpen`）→ 控制层 → 关闭阅读器 |
| 关闭面板 | 系统返回 / 点遮罩 / 下拉关闭 → `sheet = null`、`settingsOpen = false`，阅读位置不变 |
| 生效方式 | 选即生效（立即改阅读器并写盘），无「确定 / 取消」；面板保持打开便于连调多项 |
| 范围 | 只影响阅读器（本页正文、顶栏、底栏、面板）；app 其它页面（书架 / 设置 / 外观 / 主界面）零改动 |

## 2. 结构

### 2.1 阅读器 View 层级（`ReaderScreen` 内）

```
ReaderScreen : FrameLayout（bg = T.color.bg）
├ pageView  : ReaderPageView    MATCH×MATCH（仅 format=page 时 VISIBLE）   ← 既有，扩展翻页风格
├ scrollView: ReaderScrollView  MATCH×MATCH（仅 format=scroll 时 VISIBLE） ← 新增
├ footer    : 底部 footerText + 进度条（两格式共用，位置/尺寸不变）
├ topBar    : 返回 / 标题 / 目录 / Aa / 设置（默认 INVISIBLE，中央点按切换）
├ stateHost : 加载 / 空 / 错误覆盖层（不变）
└ BottomSheet（目录或阅读设置，同一时刻最多一个）/ zoom 全屏看图（既有）
```

- `pageView` / `scrollView` 互斥显示，由 `showActiveView()` 按 `format` 切换 `visibility`；`stateHost` 覆盖在两视图之上（加载 / 空 / 错逻辑不变）。
- 删除 `turnEffect()`（原 `ReaderScreen.kt:797`）及其在 `nextPage()` / `prevPage()` 的调用；翻页过渡统一由 `ReaderPageView` 的两种风格完成。

### 2.2 设置面板（`buildSettingsContent()` 返回的 `LinearLayout`，vertical）

```
BottomSheet「阅读设置」（标题 T.font.title / T.color.ink，BottomSheet 既有渲染；内容左右 16dp 由 BottomSheet 既有 column 提供）
└ LinearLayout (vertical)
  ├ [R4 槽位] 阅读模式组（白天 / 夜晚）—— R4 spec 提供；基线含 R4 时由此处调用 R4 接缝（§8.3），否则不写占位
  ├ TextView 「翻页格式」  T.font.micro / T.color.ink3；topMargin T.space.s；bottomMargin T.space.s
  ├ LinearLayout 分段 [滚动 | 左右翻页]   两格等宽（weight=1）
  ├ TextView 「翻页风格」  T.font.micro / T.color.ink3；topMargin T.space.l；bottomMargin T.space.s
  ├ LinearLayout 分段 [仿真书卷 | 平滑]   两格等宽（weight=1；滚动格式下整组禁用态）
  └ TextView 「仅左右翻页时生效」  T.font.micro / T.color.ink3；topMargin T.space.xs（仅滚动格式 VISIBLE，否则 GONE）
```

**分段控件 `readerSeg(labels: List<String>, selected: Int, enabled: Boolean, onSelect: (Int) -> Unit)`（`ReaderScreen` 私有方法，样式与 `PageKit.segmented` 同源，不引用 PageKit）：**

- 容器：横向 `LinearLayout`，`T.color.surface2` 底，圆角 `T.radius.chip`(4dp)，内边距 `T.space.xs`(4dp)。
- 单元格：`TextView`，`T.font.caption`，`gravity = CENTER`，`minHeight = T.size.touch - T.space.s`（36dp），圆角 `T.radius.chip`，`contentDescription = 文案`。
- 选中：底 `T.color.accent`，字 `T.color.onAccent`；未选：底 `T.color.surface2`，字 `T.color.ink2`。
- 禁用（`enabled=false`，只用于滚动格式下的「翻页风格」）：
  - 选中格：底 `T.color.surface3`、字 `T.color.ink3`；未选格：底 `T.color.surface2`、字 `T.color.ink3`；
  - `isClickable = false`、`isEnabled = false`、`alpha = 1f`（用 token 表达禁用，不额外压暗）。
- 每次打开面板现建内容；选择后如需刷新选中 / 禁用态：`sheet?.setContent("阅读设置", buildSettingsContent())`（`BottomSheet` 既有方法）。

### 2.3 新增类型与签名（`ui/ReaderScreen.kt` 顶层；**即为 S2 契约**）

```kotlin
/** 阅读器全局设置（翻页格式 / 翻页风格）：pref 表两键，缺省与坏值回落默认，不删旧键。 */
object ReaderSettings {
    const val KEY_FORMAT = "reader.format"          // "page" | "scroll"
    const val KEY_STYLE = "reader.style"            // "smooth" | "paper"
    const val FORMAT_PAGE = "page"
    const val FORMAT_SCROLL = "scroll"
    const val STYLE_SMOOTH = "smooth"
    const val STYLE_PAPER = "paper"
    data class Prefs(val format: String = FORMAT_PAGE, val style: String = STYLE_SMOOTH)
    fun normFormat(raw: String?): String     // 仅 "scroll" → scroll；其余（null/未知/空）→ page
    fun normStyle(raw: String?): String      // 仅 "paper" → paper；其余（null/未知/空）→ smooth
    fun load(store: DataStore?): Prefs       // store=null / 读失败 / 无键 → 默认；不抛异常
    fun save(store: DataStore?, prefs: Prefs): Boolean   // dataApply(prefs.set) 返回 "ok"/"queued" 为 true
}

/** 翻页手势松手判定（纯函数，便于单测）。 */
object ReaderTurn {
    const val COMPLETE = 0.30f
    fun progress(dxPx: Float, widthPx: Int): Float = (abs(dxPx) / max(1, widthPx)).coerceIn(0f, 1f)
    /** dir=+1 下一页（向左拖/甩，vx<0 为同向）；dir=-1 上一页（向右拖/甩，vx>0 为同向）。 */
    fun shouldComplete(progress: Float, vx: Float, dir: Int, flingPx: Float): Boolean =
        progress >= COMPLETE || vx * dir <= -flingPx
}

/** 滚动格式的连续排版：行 / 图 + 顶部 y + 段内源偏移（与 RdPaginator 同断行口径，不持 Context）。 */
sealed class RdFlowItem {
    abstract val srcOff: Int
    abstract val y: Int
    abstract val h: Int
    class Line(val text: String, override val srcOff: Int, val srcLen: Int,
               override val y: Int, override val h: Int) : RdFlowItem()
    class Pic(val name: String, override val srcOff: Int,
              override val y: Int, override val h: Int) : RdFlowItem() {
        val srcLen: Int get() = 1
    }
}

class RdFlow(val items: List<RdFlowItem>, val height: Int) {
    fun indexAt(y: Int): Int                 // 最后一个 item.y <= y 的下标（无则 0；绘制起点用）
    fun yAt(off: Int): Int                   // 段内字符偏移 → 内容 y（0..height；行内按比例）
    fun offAt(y: Int): Int                   // 内容 y → 段内字符偏移（夹在首尾项内；行内按比例）
    companion object {
        fun layout(blocks: List<RdBlock>, width: Int, paint: Paint, lineHeight: Int,
                   picHeight: (String) -> Int): RdFlow   // 空 blocks → RdFlow(emptyList(), 0)
    }
}

/** 滚动格式正文：单层自绘 + OverScroller；只画视口内行；滚动不重排。 */
class ReaderScrollView(context: Context) : View(context) {
    var paint: Paint? = null
    var lineHeight: Int = 1
    var bitmapFor: (String) -> Bitmap? = { null }
    var isFailed: (String) -> Boolean = { false }
    val contentWidth: Int get() = max(1, width - paddingLeft - paddingRight)
    val contentHeight: Int get() = max(1, height - paddingTop - paddingBottom)
    var onNeedImage: (String) -> Unit = {}                  // 可视区图片缺 bitmap 且未失败 → 请求异步解码
    var onImageTap: (String, Boolean) -> Unit = { _, _ -> }
    var onToggleControls: () -> Unit = {}
    var onScroll: () -> Unit = {}                           // 位置变化（每帧；由 screen 节流刷 UI / 去抖存进度）
    var onNeedNext: () -> Unit = {}                         // 底部继续上滑（每手势 / 每次 setFlow 后至多一次）
    var onNeedPrev: () -> Unit = {}                         // 顶部下拉 ≥ T.space.xxl（同上）
    fun setFlow(flow: RdFlow, anchorOff: Int = 0)           // 换内容并按段内偏移定位（Int.MAX_VALUE = 底部）
    fun position(): Int                                      // 当前顶部（阅读位置）对应的段内字符偏移
    fun cancelMotion()                                       // 停止 fling / 屏滚动画（开弹层、切格式、切字号、关闭、尺寸变化时）
}
```

`ReaderPageView` 新增（既有 `page` / `paint` / `lineHeight` / `bitmapFor` / `isFailed` / `onImageTap` / `onPrev` / `onNext` / `onToggleControls` 保留）：

```kotlin
var style: String = ReaderSettings.STYLE_SMOOTH      // 当前翻页风格
var neighbor: (Int) -> RdPage? = { null }            // dir=+1/-1 取相邻页（同 pages 内）；null = 段/章边界
fun setPage(pg: RdPage?)                              // 提交换页并清空过渡态（refreshPage 调它替代直接赋 page）
fun cancelTurn()                                      // 取消未完成的拖动 / 动画，停在已提交的当前 page（不提交）
```

### 2.4 数据（`pref` 表，无 schema 变更）

| key | 允许值 | 缺省 / 归一化 | 说明 |
|---|---|---|---|
| `reader.format` | `"page"` / `"scroll"` | 缺失 / 损坏 / 其它 → `"page"` | 默认左右翻页（与基线一致） |
| `reader.style` | `"smooth"` / `"paper"` | 缺失 / 损坏 / 其它 → `"smooth"` | 默认平滑（与基线轻过渡最接近） |

- 写：`store.dataApply({"op":"prefs.set","prefs":{"reader.format":…,"reader.style":…}})` 同步落库（`"ok"`；未就绪 `"queued"` 也视为已接受）。
- 读：`store.withDb { SELECT key, value FROM pref WHERE key IN (?,?) }`；值按 `pref` 表既有口径去 JSON 引号（`"\"scroll\""` → `scroll`；参考 `agent/AgentServicesImpl.kt` 的 `prefText`）；`store == null` 或异常 → 默认值。
- 不读不写 `book_progress` 以外的新列；不动 `lilcount.reader` 旧键（只读不删的既有约定不变）；R4 主题键归 R4 spec，R5 不碰。

## 3. 交互与状态

### 3.1 设置入口与面板

| 动作 | 规则 |
|---|---|
| 点顶栏 `设置` | 若 `tocOpen || settingsOpen || sheet != null` 忽略；否则 `settingsOpen = true`；`sheet = BottomSheet(this, "阅读设置", buildSettingsContent()) { sheet = null; settingsOpen = false }`；`sheet?.show()` |
| 点「滚动」/「左右翻页」 | 与当前值相同 → 忽略；否则 `ReaderSettings.save(store, Prefs(next, style))` → 失败 toast `设置写不进去`（仍在本次会话生效）→ `applyFormat(next)` → `sheet?.setContent("阅读设置", buildSettingsContent())` |
| 点「仿真书卷」/「平滑」 | 仅 `format == page` 可点；同上保存 + `applyStyle(next)`（只改 `style` 并 `invalidate()`，不重排、不改位置）+ 重建面板内容 |
| 滚动格式下点「翻页风格」 | 无效（禁用态，见 §2.2） |
| 返回键 / 遮罩 / 下拉 | 关闭弹层并复位 `settingsOpen`；位置不变 |
| 面板打开时滚动 / 翻页 | `BottomSheet` 遮罩 / 面板挡在上层，背后阅读器不响应触摸（既有行为）；打开前 `scrollView.cancelMotion()` |

### 3.2 翻页格式切换 `applyFormat(next: String)`

1. 取当前位置 `(chapter, off)`（`currentPosition()`，§3.5）。若翻页动画或拖动在跑 → 先 `pageView.cancelTurn()`（停在已提交的当前页，**不提交**未完成的翻页）。
2. `format = next`；`scrollView.cancelMotion()`。
3. 若已加载内容有效（`lastBlocks` 非空且未 `loading`；`off` 落在 `[segmentStart, segmentStart + segChars]`，正常恒成立）：
   - `next == scroll`：`flow = RdFlow.layout(lastBlocks, scrollView.contentWidth, textPaint, scrollView.lineHeight, picCap)`；`scrollView.setFlow(flow, (off - segmentStart).coerceIn(0, max(0, segChars)))`；`showActiveView()`。
   - `next == page`：`repaginate((off - segmentStart).coerceAtLeast(0))`（内部 `setPage` + `refreshPage`）；`showActiveView()`。
4. 若仍在加载（`lastBlocks` 为空 / `loading`）：只切状态；`onChapter()` 完成时按当前 `format` 呈现。
5. 刷新 footer / 标题 / 进度条（§3.5）。**不重读章节文件、不跳章首、不写 0 进度**。

### 3.3 滚动格式（`format == scroll`）

| 手势 / 状态 | 规则 |
|---|---|
| 单指上下拖动 | `ACTION_DOWN` 先 `scroller.forceFinished(true)` 抓住惯性；`scrollY` 跟手并夹在 `[0, maxScroll]`；`maxScroll = max(0, flow.height - contentHeight)` |
| 松手惯性 | `VelocityTracker` y 速度绝对值 > `dp(T.gesture.fling)` → `OverScroller.fling(…, 0, maxScroll)`；自然减速；过程中同样做边界判定 |
| 点击（位移 < `T.gesture.slop` 且未拖动） | 先判图片命中（当前可视 `hits`）→ `onImageTap`；否则左 1/3 = 上滚一屏、右 1/3 = 下滚一屏（`OverScroller.startScroll`，时长 `T.motion.base`，位移 = `0.85 × contentHeight`）、中央 1/3 = `onToggleControls()` |
| 横向滑动 | **不翻页、不滚动、不呼出控制层**（滚动格式无横滑翻页） |
| 向下滚到底后继续上滑 | 在 `scrollY == maxScroll` 后累计继续上滑 ≥ `T.space.l`(16dp) → 触发一次 `onNeedNext()`（每手势至多一次；`setFlow` 后重置）；触发后本次手势保持可继续（新内容就绪则从新内容顶部继续滚） |
| 惯性 / 屏滚动画到达底部 | 触底且仍有剩余滚动 → 触发一次 `onNeedNext()` 并 `forceFinished(true)`（防止一次 fling 连跳多章） |
| 顶部继续下拉 | 仅 `scrollY == 0` 时累计下拉；≥ `T.space.xxl`(32dp) → 触发一次 `onNeedPrev()`（每手势至多一次；`setFlow` 后重置）；内容不产生 overscroll 位移（不回弹、不露底）；`< 32dp` 松手无动作 |
| 非顶部下拉 / 非底部上滑 | = 普通滚动（回看上文 / 继续向下），不触发边界回调 |
| 图片 | 与翻页格式共用 `imageCache` / `imageLoading` / `failedImages` / `ensureImage()`；可视区图片缺 bitmap 且未失败 → `onNeedImage(name)`；占位样式与 `ReaderPageView` 相同（`surface2` 圆角块 + `ink3` 文案「图片加载中…」/「图片没加载出来 · 点一下重试」，失败点击重试） |
| 加载新章 / 新段期间 | 保持旧正文可见、不改 `scrollY`；新内容就绪后按 §3.4 落位（**不显示整屏加载遮罩、不清空正文**） |
| 滚动时 UI 刷新 | `onScroll` 只置脏并 `scheduleSave()`（既有 400ms 去抖）；footer 文案 / 进度条 / 标题用 `Handler` 节流 ≥ 100ms 刷一次，`onScroll` 停止 120ms 后补一次最终值（滚动期间不触发 `requestLayout` 风暴） |
| 多指 / `ACTION_CANCEL` | `ACTION_CANCEL` 只结束本次手势，不触发边界；多指按下按 CANCEL 处理（不新增缩放 / 手势） |

### 3.4 章 / 段边界（两格式共用语义，接 R2）

| 场景 | 行为 |
|---|---|
| 当前段还有后续（`segmentStart + segChars < chars`）向下越界 | 静默读下一段：`readChapter(bookId, href, segmentStart + segChars, MAX_CHAPTER)`；段起点取响应 `start`；完成后翻页格式 `repaginate(0)`（沿用现有分段），滚动格式 `setFlow(flow, 0)`（新段顶部） |
| 本章末且 `chapter < chapters.length() - 1` 向下越界 | `chapter++`；静默加载 `loadChapter(0, false, quiet = true)`；完成后翻页格式落在新章第 1 页（沿用 R2 的切章呈现），滚动格式 `setFlow(flow, 0)`（新章顶部） |
| 段首（`segmentStart > 0`）向上越界 | 静默读上一段：`readChapter(..., max(0, segmentStart - MAX_CHAPTER), MAX_CHAPTER)`；完成后滚动格式落位段末（锚 = 段末，`scrollY = maxScroll`）；翻页格式沿用 R2 / 现有 `prevPage` |
| 章首且 `chapter > 0` 向上越界 | `chapter--`；静默加载 `loadChapter(0, false, quiet = true, anchorEnd = true)`；完成后滚动格式落位上一章末尾（`setFlow(flow, Int.MAX_VALUE)`）；翻页格式沿用 R2 的「回上一章」 |
| 第一章向上越界 | 翻页格式：既有 toast `已经是第一页`；滚动格式：`onNeedPrev` 无上一章 → toast `已经是第一页`（每手势一次） |
| 最后一章向下越界 | 翻页格式：既有 toast `已经是最后一页`；滚动格式：`onNeedNext` 无下一章 → toast `已经是最后一页`（每手势一次） |
| 加载中再次越界 | `loading == true` 时忽略；`generation` 过期回调丢弃（既有机制） |
| 静默加载失败（`raw == null` / 坏 JSON） | 保留当前正文，toast `这一章读不出来`（不弹整屏错误、不清空）；再次触发边界会重试 |

**与 R2 的接缝**：翻页格式的边界完全沿用既有 `nextPage()` / `prevPage()`（R2 在其上改自动切章与预加载）；滚动格式的 `scrollNext()` / `scrollPrev()` 与 `nextPage()` / `prevPage()` 的章 / 段边界语义一致，合并基线若已提供 R2 的公共入口或预取缓存读取，直接调用之（S2 派单时按基线回填函数名）；**R5 不重复实现相邻章预取缓存**。

### 3.5 位置、页码与进度

- **统一位置** `currentPosition(): Pair<Int, Int>` = `(chapter, off)`，`off` 为章内**绝对**字符偏移 = `segmentStart + 视图内偏移`：
  - page：`segmentStart + (pages.getOrNull(pageIndex)?.start ?: 0)`；
  - scroll：`segmentStart + scrollView.position()`（视口顶部首行的字符位置）。
- **保存** `saveProgress()`：`ReaderProgress.save(store, bookId, Pos(chapter, off, chars, fontLevel, now))` —— 表 / 字段不变。触发：page 的 `refreshPage()` 之后经既有 400ms `scheduleSave()`；scroll 的 `onScroll` / `setFlow` / 切章之后同样 `scheduleSave()`；`close()`、切格式、`cycleFont()`、`onSizeChanged` 立即存一次（或沿用既有调用链）。
- **恢复**：`show(bookId, -1)` → 读 `book_progress` → `chapter` / `off` / `fontLevel`；`onChapter()` 后 page 用 `RdPaginator.pageOf(pages, off - segmentStart)` 定位所在页；scroll 用 `flow.yAt(off - segmentStart)` 定位（该字符所在行顶对齐视口）。`off` 越界夹在 `[0, chars]`。
- **footer 文案**（`footerText`）：
  - page（不变）：`第 ${chapter + 1} / $n 章 · $pct% · ${pageIndex + 1}/${pages.size} 页`；
  - scroll：`第 ${chapter + 1} / $n 章 · $pct%`（无页码）。
- **百分比唯一公式**（两格式一致）：`f = if (chars > 0) (off.toFloat() / chars).coerceIn(0f, 1f) else 0f`；`pct = (((chapter + f) / n) * 100).roundToInt().coerceIn(0, 100)`；进度条宽 = `footerBar.width * f`（现有实现）。
- 切格式 / 风格 / 字号 / 主题 / 尺寸后：`chapter` 不变、`off` 保持在所在页 / 行的字符位置（允许按页 / 行边界取整，不跳章首）；不写 0 进度。

### 3.6 翻页风格与手势（`format == page`）

| 项 | 规则 |
|---|---|
| 目标页 | `neighbor(dir)` = `pages.getOrNull(pageIndex + dir)`：同 `pages` 内相邻页才有；段 / 章边界为 `null`（若基线 R2 把相邻章页并入 `pages`，则自动跨章跟手，无需改动） |
| 点按左 / 右 1/3 | `neighbor(dir) != null` → 播放该风格动效（`平滑` 200ms / `仿真书卷` 280ms），结束提交 `onPrev()` / `onNext()`；`neighbor(dir) == null` → 不播本地动画，直接 `onPrev()` / `onNext()`（交 R2 切页 / 切章） |
| 点按中央 1/3 | `onToggleControls()`（不变） |
| 点按图片 | 先按 `imageHits`（当前页）命中 → `onImageTap(name, isFailed)`（不变，优先于三区） |
| 横向拖动（越过 `T.gesture.slop` 且 \|dx\| > \|dy\|） | 锁定方向 `dir = if (dx < 0) +1 else -1`；`neighbor(dir) != null` → 进入跟手：`p = ReaderTurn.progress(x - downX, width)`；`grabY = downY`；每帧重绘（不重排）。`neighbor(dir) == null` → 不跟手，仅记录位移；松手位移 > slop → 直接 `onNext()` / `onPrev()` |
| 跟手松手 | `dir` 已锁定；`vx` 取 `VelocityTracker`；`ReaderTurn.shouldComplete(p, vx, dir, dp(T.gesture.fling))` → 完成：从当前 `p` 动画到 1（`平滑` 200ms / `仿真书卷` 280ms）→ 提交 `onPrev()` / `onNext()`；否则回弹：从 `p` 动画到 0（200ms）→ 不翻页 |
| 动画中再次触摸 | `ACTION_DOWN` 时若有动画：**立即跳到终态**（完成型 → 提交该页；回弹型 → 停在当前页），并吞掉本次触摸剩余事件（不额外翻页）；`setPage` 后恢复 |
| `ACTION_CANCEL` / 第二指按下 | 取消拖动：直接复位到当前页（`turnP = 0`），不提交 |
| `context.reducedMotion()` | 动画时长取 0：点按直接提交；拖动仍跟手，松手后直接落位（完成或回弹无动画） |
| 竖滑为主（\|dy\| ≥ \|dx\|） | 不进入翻页拖动；维持现状（无动作） |

**`平滑` 绘制（整页左右滑入滑出）**

- 设 `w = width`：`dir=+1` 时当前页画在 `x = −p·w`、目标页画在 `x = (1 − p)·w`；`dir=−1` 镜像（当前页 `+p·w`、目标页 `−(1 − p)·w`）。`p=0` 仅当前页，`p=1` 仅目标页。
- 绘制顺序：先当前页、后目标页；`canvas.save(); canvas.translate(dx, 0f); drawPage(canvas, pg, recordHits = false); canvas.restore()`。
- 时长：完成 / 回弹均 200ms；`ValueAnimator.ofFloat(p, target)` + `PathInterpolator(T.motion.ease.x1, y1, x2, y2)`。

**`仿真书卷` 绘制（纸页卷起 + 卷边 + 阴影；Canvas 裁剪 + Path + 渐变，无 bitmap）**

- 内容区：`L = paddingLeft`、`R = width − paddingRight`、`T = paddingTop`、`B = height − paddingBottom`；`w = R − L`、`h = B − T`。
- 进度 `p ∈ [0,1]`；方向 `dir`。折线中心：`c = R − p·w`（`dir=+1`，右→左卷）；`c = L + p·w`（`dir=−1`，左→右卷，镜像）。
- 折线（二次贝塞尔，顶到底）：
  - `bow = h × 0.06f × sin(π·p)`；`grabY = downY.coerceIn(T, B)`（未触摸时 `(T+B)/2`）；
  - `dir=+1`：起点 `(c + 0.35·bow, T)`，控制点 `(c − 1.7·bow, grabY)`，终点 `(c − 0.35·bow, B)`（中段向翻页方向鼓出约 `bow`，鼓点靠近手指 Y）；
  - `dir=−1`：x 镜像（起点 `c − 0.35·bow`、控制点 `c + 1.7·bow`、终点 `c + 0.35·bow`）；
  - `p = 0/1` 时 `bow = 0`，退化为过 `c` 的直线。
- 绘制顺序（`dir=+1`；`dir=−1` 水平镜像）：
  1. **目标页**整页（`drawPage`，当前 clip 为整视口）；
  2. **当前页**裁到折线左侧：`Path` = `(L,T) → 折线顶 → quadTo(控制点, 折线底) → (L,B) → close`；`canvas.save(); clipPath(path); drawPage(current); restore()`；
  3. **卷边纸背**：沿折线**目标页一侧**，宽 `bw = w × 0.045f × sin(π·p)` 的带（Path 由折线与折线整条右移 `bw` 的曲线围成）：`LinearGradient` 从 `T.color.surface3`（外缘）→ `T.color.surface2`（近折线），再沿折线描 `T.color.sep` 细边（`context.hairline()` / 1dp）；
  4. **投影**：折线外侧宽 `w × 0.06f` 的带内，`LinearGradient` 从 `T.color.scrim`（紧贴折线，最浓）→ 全透明（同色 alpha 0），只落在目标页一侧；
  5. `p=1` 时折线到页边，裁剪区为空、卷边带宽 0、投影宽 0 → 只剩目标页（与 `平滑` 落点一致）；`p=0` 只剩当前页。
- 性能：`onDraw` 只画两页可视内容 + 1 条折线 Path + 2 条渐变带；**无整页 Bitmap、无离屏层、无文字重排、无文件 IO**。
- 颜色在 `onDraw` 时实时读取（R4 换色后下一帧即生效；不缓存 shader）。
- 时长：完成 280ms（`T.motion.slow`）、回弹 200ms（`T.motion.base`）、曲线 `T.motion.ease`；`reducedMotion` → 0ms。

### 3.7 字号（`Aa`）与尺寸变化

- `cycleFont()`（`ReaderScreen.kt:845`）：`keepOff = currentPosition().second`（绝对偏移）；`fontLevel = (fontLevel + 1) % 4`；`applyFont()`（刷新 `textPaint`、`pageView.lineHeight`、`scrollView.lineHeight`）；page → `repaginate(keepOff − segmentStart)`；scroll → `scrollView.cancelMotion()` + 重新 `RdFlow.layout(lastBlocks, scrollView.contentWidth, textPaint, scrollView.lineHeight, picCap)` + `setFlow(flow, keepOff − segmentStart)`；toast `字号 N` 不变；立即存一次进度。
- `onSizeChanged`（旋转 / 分屏，若系统不重建 Activity）：page 沿用现有 `repaginate(keep)`；scroll → 用新 `contentWidth` 重排 `lastBlocks` 并 `setFlow(flow, keepOff − segmentStart)`。`off` 保持不变。
- `applyMetrics()`：`scrollView` 与 `pageView` 设相同 padding（`h = T.space.l`；上 `safeTop + T.space.l`；下 `safeBottom + T.space.xxl + T.space.l`）。
- 图片解码宽度仍按当前 `contentWidth`（既有 `ensureImage`）；解码完成后的 `handler.post` 同时 `invalidate` 当前可见视图（page / scroll）。

### 3.8 主题切换（R4 接缝）

- 主题切换只换颜色：`ReaderPageView` / `ReaderScrollView` 重绘（`textPaint.color`、占位色、卷页渐变都实时取色），`footer` / `topBar` / 面板重建或重绘；**不重读正文、不重排 `RdFlow` / `RdPage`、不动 `chapter` / `off`**。
- 设置面板内切换主题（R4 选项在面板第一组）：R4 负责其状态与换色；R5 每次 `buildSettingsContent()` 现取当前色，R4 可在切换后调用 `sheet?.setContent("阅读设置", buildSettingsContent())` 或重建自己的行。

## 4. 文案（定稿）

| 位置 | 文案 |
|---|---|
| 顶栏入口按钮 | `设置`（`contentDescription` 同） |
| 面板标题（BottomSheet title） | `阅读设置` |
| 第一组（R4） | 由 R4 spec 定：标签 `阅读模式`、选项 `白天` / `夜晚`（以合并基线为准；R5 不自造） |
| 分组标签 | `翻页格式` / `翻页风格` |
| 翻页格式选项 | `滚动` / `左右翻页` |
| 翻页风格选项 | `仿真书卷` / `平滑` |
| 风格禁用提示 | `仅左右翻页时生效` |
| 设置写失败 toast | `设置写不进去` |
| 滚动格式 footer | `第 3 / 12 章 · 37%` |
| 翻页格式 footer（不变） | `第 3 / 12 章 · 37% · 2/9 页` |
| 静默续章失败 toast | `这一章读不出来`（复用既有文案；不弹整屏错误） |
| 首 / 末边界 toast | `已经是第一页` / `已经是最后一页`（复用既有） |

禁用词：界面与文案中不得出现「PPT」「PPT 式」「仿真」「卷纸」「翻书」等自造词；风格只叫 `仿真书卷` / `平滑`。数字格式沿用现有（章号从 1 起、百分比四舍五入取整 0–100）。

## 5. 视觉（只引用既有 token）

| 用途 | token |
|---|---|
| 阅读器 / 面板底、正文、次要文案 | `T.color.bg` / `T.color.ink` / `T.color.ink2` / `T.color.ink3`（既有） |
| 分段控件选中 | 底 `T.color.accent`、字 `T.color.onAccent` |
| 分段控件未选 / 容器 | 底 `T.color.surface2`、字 `T.color.ink2` |
| 分段控件禁用（滚动格式的风格组） | 选中底 `T.color.surface3`、字 `T.color.ink3`；未选字 `T.color.ink3` |
| 卷边纸背 | `LinearGradient(T.color.surface3 → T.color.surface2)` + `T.color.sep` 细边 |
| 卷页投影 | `LinearGradient(T.color.scrim → 同色 alpha 0)` |
| 图片占位 | 底 `T.color.surface2` + 字 `T.color.ink3`（沿用 `ReaderPageView` 既有） |
| 进度条 | `T.color.surface2` 轨道 + `T.color.accent` 填充（既有） |

- 字体：分组标签 / 提示 / 页脚 `T.font.micro`(11sp)；分段选项 `T.font.caption`(13sp)；顶栏动作 `T.font.body`(15sp)；正文档位沿用 `fonts`（T.font.body / read / title / num，`textPaint`）。
- 圆角：分段容器 / 格 `T.radius.chip`(4dp)；不新增圆角。
- 间距：分组标签 `topMargin T.space.s`（风格组 `T.space.l`）、`bottomMargin T.space.s`；分段容器内边距 `T.space.xs`；提示 `topMargin T.space.xs`；单元格 `minHeight = T.size.touch − T.space.s`。
- 动效：`T.motion.base`(200ms) 平滑完成 / 回弹、`T.motion.slow`(280ms) 仿真书卷完成、曲线 `T.motion.ease`；滚动一屏 `T.motion.base`；`reducedMotion` 0ms。
- 卷页比例常量（放 `ReaderPageView` companion，不新增 token）：`CURL_BOW = 0.06f`、`CURL_BAND = 0.045f`、`CURL_SHADOW = 0.06f`；卷边 / 投影宽度与 `sin(π·p)` 成正比。
- **无新增 token / 色值 / 字体 / 圆角 / 图标资源。**

## 6. 空态 / 异常 / 边缘

| 情况 | 行为 |
|---|---|
| `store == null` / DB 异常 / pref 缺键或坏值 | `ReaderSettings.load` 返回默认（`page` + `smooth`）；写入失败 → toast `设置写不进去`；阅读器照常工作 |
| 设置写入时 DB 未就绪（`dataApply` 返回 `queued`） | 视为已接受（就绪后落库），不提示失败 |
| 空章（`chars == 0` / `blocks` 空） | 既有兜底块 `这一章是空的` → page 一页 / scroll 一行；`f = 0`；边界按 §3.4 走（纯图片章 `chars == 0` 同理，图片正常显示） |
| 单页短章（`pages.size == 1`，`flow.height < contentHeight`） | `maxScroll = 0`；点右 1/3 / 横滑 / 底部继续上滑 → 下一章（R2）；顶部下拉 32dp → 上一章；不除零（`max(1, …)`、`chars == 0` 保护） |
| 图片页 / 图片失败 | 既有占位 + 点击重试（两格式一致）；滚动格式图片高度由 `RdFlow` 回调封顶 `min(自然高, contentHeight)`（超长图不独占多屏）；翻页格式仍封顶 `0.6 × contentHeight`（`RdPaginator` 现状） |
| 超大章（单章 > `MAX_CHAPTER = 200000` 源字符） | 段 = `[start, start + chars)`（`start` / `chars` 取 `readChapter` 响应）；`segmentStart = start`、`segChars = chars`；`segmentStart + segChars < chars` 时向下越界加载下一段（起点 `segmentStart + segChars`），向上越界加载上一段（起点 `max(0, segmentStart − MAX_CHAPTER)`）；同一时刻只驻留一段 |
| 滚动 / 翻页时数据未就绪 | `loading == true` 时边界请求忽略（R2 预取命中时由 R2 即时返回）；`generation` 丢弃过期回调 |
| 快速连续点按 / 滑动 | page：动画中按下 → 跳到终态并吞掉该次触摸（不丢页、不重页、不连跳）；scroll：fling 触底只触发一次边界并停止 fling；每手势边界回调至多一次 |
| 目录跳转（R3） | 目录项点击沿用 `chapter = i; loadChapter(0, false)`：page 从目标章第 1 页开始；scroll 由 `onChapter` 生成新流 `setFlow(flow, 0)`；`chapter` 同步 → R3 的当前章高亮 / 居中正确 |
| 打开目录 / 设置面板时 | `scrollView.cancelMotion()`（停止惯性）；弹层打开期间背后不响应滚动 / 翻页 |
| 切换格式 / 字号 / 尺寸时正在翻页或惯性滚动 | page 先 `cancelTurn()`（不提交未完成的翻页，用当前已提交页的 `off`）；scroll 先 `cancelMotion()` 再取 `position()` |
| 旋转 / 尺寸变化 | 同 §3.7：保持 `off`，page 重分页、scroll 重排并锚回原字符行 |
| 首 / 末章越界 | 两格式都 toast `已经是第一页` / `已经是最后一页`（每手势 / 每次点按一次）；翻页格式沿用现有 `nextPage` / `prevPage` |
| 关闭阅读器 / 视图 detach | `handler.removeCallbacksAndMessages(null)`（既有）+ `scrollView.cancelMotion()` + `pageView.cancelTurn()`（若有动画）；回收 `VelocityTracker`（每手势 UP / CANCEL 时 recycle） |
| 全屏看图（`ZoomView`） | 不变；覆盖层在最上，不穿透滚动 / 翻页 |
| 360dp 宽 / 1080×2400 设备 | 顶栏 5 项放得下（标题 ellipsize）；面板两格等宽、13sp 四字不换行；滚动正文行宽随 `contentWidth` 自适应 |

## 7. 验收标准（可判真假）

### 7.1 单测（新增 `app/src/test/java/com/orangefish/lilcount/ReaderSettingsTest.kt`，Robolectric `@Config(sdk=[34])`，风格同 `S3ReaderTest`）

1. **默认与归一化**：`ReaderSettings.normFormat(null / "" / "page" / "scroll" / "SCROLL" / "x")` 依次为 `page / page / page / scroll / page / page`；`normStyle(null / "" / "smooth" / "paper" / "PAPER" / "x")` 依次为 `smooth / smooth / smooth / paper / smooth / smooth`；`ReaderSettings.load(null)` == `Prefs("page", "smooth")`。
2. **存取往返 + 不破坏其它键**：`DataStore`（复用 `S3ReaderTest` 的 `openStore` 方式）先写 `sound=false`；`ReaderSettings.save(ds, Prefs("scroll", "paper"))` 为 true；`load(ds)` == `Prefs("scroll", "paper")`；`pref` 表 `reader.format` 原值为 JSON 字符串 `"\"scroll\""`；`sound` 值仍为 `false`。
3. **坏值 / 旧数据兼容**：向 `pref` 写 `reader.format="garbage"`、`reader.style="paper"` → `load` 得 `page/paper`；只有 `reader.format` 无 `reader.style` 得 `page/smooth`；无任何 `reader.*` 键得默认（升级不迁移、不删键）。
4. **`RdFlow.layout` 几何**：400 行文本 + 图片块 + 多个 `RdBlock.Text` → `items` 的 `y` 严格递增、`height == last.y + last.h`、行文本与 `RdPaginator.paginate` 同 paint / 宽度下的总行数一致；空 blocks → `items` 空、`height == 0`；`indexAt(y)` 在 `y < first.y`、中间、`y ≥ height` 时返回正确下标。
5. **`RdFlow` 偏移映射**：每行起点 `yAt(item.srcOff) == item.y`；对每行起点与行内偏移 `offAt(yAt(off)) == off`（整数比例容差 1 字符）；`yAt` / `offAt` 单调不减；`yAt(超大)` == `height`；`offAt(height)` ≥ 末项 `srcOff`；空 flow 两者返回 0；`width <= 0` / `lineHeight <= 0` 不抛、不除零。
6. **跨格式位置保持**：同一章 blocks 同时生成 `pages`（`RdPaginator`）与 `flow`（`RdFlow`）；对每页 `start` 及页内若干 `off`：`pageOf(pages, flow.offAt(flow.yAt(off))) == pageOf(pages, off)`（切换格式不跳页、不跳章首）；`f` / `pct` 公式对 `off = 0` 得章首比例、`off = chars` 得 1.0。
7. **松手阈值**：`ReaderTurn.shouldComplete(0.30f, 0f, 1, 900f) == true`；`(0.29f, 0f, 1, 900f) == false`；`(0.10f, -900f, 1, 900f) == true`；`(0.10f, +900f, 1, 900f) == false`（反甩）；`dir=-1` 镜像；`progress(120f, 400) == 0.3f`、`progress(-500f, 400) == 1f`、`progress(50f, 0)` 不除零。
8. **回归**：既有 `S3ReaderTest` 等 334 例全绿（不改旧断言）。

### 7.2 模拟器 / 真机冒烟（API 36 模拟器为主；深浅两主题各跑一遍；截图 / 录屏留证但不入库）

1. 点正文中央呼出控制层 → 顶栏为 `‹ 标题 目录 Aa 设置`（360dp 与 390dp 均不裁切）；点 `设置` → BottomSheet 标题 `阅读设置`，可见 `翻页格式`（`滚动` / `左右翻页`）与 `翻页风格`（`仿真书卷` / `平滑`）两组（R4 合入后首组为 `阅读模式`）；ink / paper 与 R4 白天 / 夜晚下文字可读。
2. 选 `滚动` → 面板背后正文变竖向滚动；关面板后单指上下拖动顺滑、松手有惯性；点左 / 右 1/3 分别上 / 下滚一屏，点中央呼出控制层；点图片打开全屏看图；到章末继续上滑自动进入下一章（无整屏加载遮罩 / 无白屏）；章首下拉 ≥ 32dp 松手回到上一章末尾；第一章顶部 / 最后一章底部各 toast 一次 `已经是第一页` / `已经是最后一页`；横向滑动无动作。
3. 选 `左右翻页` + `平滑`：点左 / 右 1/3 与横向滑动均为整页左右滑入滑出（约 200ms）；拖到 15% 松手回弹、拖到 60% 松手完成；快速连点 5 次每次只翻 1 页（不丢不重）。
4. 选 `仿真书卷`：横向拖动时纸页折线随手指移动、卷边纸背与投影可见；15% 松手回弹、60% 松手完成、快速轻甩完成（约 280ms 落位）；点按翻页同样走仿真动效；图片点击 / 中央控制层行为不受影响。
5. 禁用联动：滚动格式下「翻页风格」两格变灰、点击无响应、`仅左右翻页时生效` 可见；切回 `左右翻页` 后该组恢复可点、选中值仍是原风格（如 `仿真书卷`）。
6. 持久化 + 全局：选 `滚动` + `仿真书卷` → 杀进程冷启动 → 打开另一本书 → 格式仍 `滚动`；切回 `左右翻页` 后风格仍 `仿真书卷`；清空 app 数据后回默认 `左右翻页` + `平滑`。
7. 位置保持：在 3 章以上的书里停在第 2/3 章中段，依次切 格式 → 风格 → `Aa` 字号 → 主题（R4）：每次都留在同一章、同一段附近（不跳章首），footer 章号 / 百分比随之正确；杀进程重开仍回该位置。
8. 边缘：单页短章、空章、多图章、> 200k 字大章（构造数据）在两种格式 × 两种风格下不崩、不丢字、可继续翻 / 滚到下一段；360dp 宽与 1080×2400 设备上顶栏 / 面板 / 正文均不裁切。
9. 性能：滚动与仿真书卷拖动期间 `adb shell dumpsys gfxinfo <pkg> framestats` 帧时间未见持续 > 32ms；滚动帧无大对象分配（无整页 bitmap）。
10. 回归：R2 自动切章 / 预加载、R3 目录当前章高亮 / 居中 / 跳转、R4 白天夜晚、`Aa` 字号循环与 toast、图片查看、返回键顺序、书架进度写入全部正常；`git diff --stat` 仅 `ReaderScreen.kt` + 新测试。

### 7.3 命令验收（S2 worker 交回必须贴原始输出）

```powershell
.\gradlew.bat testDebugUnitTest --no-daemon --max-workers=1
# 期望：BUILD SUCCESSFUL；S3ReaderTest + ReaderSettingsTest 全绿（0 failures / 0 errors）
.\gradlew.bat compileDebugKotlin --no-daemon
# 期望：BUILD SUCCESSFUL
git diff --numstat <base> -- app/src/com/orangefish/lilcount/ui/ReaderScreen.kt app/src/test/java/com/orangefish/lilcount/ReaderSettingsTest.kt
# 期望：只列这两个文件；行数在 §8.6 预算内（超出逐项解释）
```

## 8. 影响面

### 8.1 文件所有权

| 文件 | 归属 | 改动 |
|---|---|---|
| `app/src/com/orangefish/lilcount/ui/ReaderScreen.kt` | R5 worker（串行） | 全部生产改动（§8.2） |
| `app/src/test/java/com/orangefish/lilcount/ReaderSettingsTest.kt` | R5 worker | 新增单测（§7.1） |
| 其它 `app/**`、`docs/**`、`design/**`（除本 spec）、Gradle / Manifest / `tokens.xml` | — | **不改** |

### 8.2 `ReaderScreen.kt` 修改点（逐函数）

- **新增顶层**：`ReaderSettings`（~40 行）、`ReaderTurn`（~12 行）、`RdFlowItem` / `RdFlow`（~85 行）、`ReaderScrollView`（~150 行）。
- **`ReaderPageView`**（`ReaderScreen.kt:344`）：新增 `style` / `neighbor` / `setPage` / `cancelTurn` 与过渡态（`turnDir`、`turnP`、`grabY`、`anim`、`dragDir`、`VelocityTracker`）；`onDraw` 拆出 `drawPage(canvas, pg, recordHits)` 并新增 `drawTurn()`（`平滑` 平移 / `仿真书卷` 裁剪 + 卷边 + 投影）；`onTouchEvent` 改为「拖动跟手 / 点按带风格动画 / 边界直通」（保留图片点击命中与中央控制层），不再在 UP 即翻转（除边界直通）。
- **`ReaderScreen`**（`ReaderScreen.kt:437`）：
  - 字段：`scrollView`、`format`、`style`、`settingsOpen`、`flow`、`segChars`、`scrollUi` 节流 `Runnable`。
  - `init`：创建 `scrollView` 加入视图树（`pageView` 之后、`footer` 之前）、挂 `scrollView` 回调、`pageView.style / neighbor`。
  - `buildTopBar()`（:516）：`目录`、`Aa` 之后加 `action("设置") { openSettings() }`。
  - `show()`（:590）：`ReaderSettings.load(store)` → `format` / `style`；`pageView.style = style`；`showActiveView()`。
  - `close()`（:606）/ `onBack()`（:628）：`settingsOpen` 复位与 `onBack` 判定；`scrollView.cancelMotion()`、`pageView.cancelTurn()`。
  - `loadBook()`（:647）：错误 / 空书时同时隐藏两视图；成功时 `showActiveView()`。
  - `loadChapter(startOff, resume, quiet = false, anchorEnd = false)`（:691）：`quiet` 时不弹整屏 `stateHost.showLoading()`、不挂 `bigRun`；失败不整屏报错。
  - `onChapter(raw, startOff, resume, quiet, anchorEnd)`（:717）：`base = json.optInt("start", startOff)`、`segChars = json.optInt("chars", 0)`、`segmentStart = base`；`lastBlocks` 解析同现状；基准偏移 = `resume` → 已存 `off`；`anchorEnd` → 段末；否则 `startOff`；按 `format` 分支：page → `repaginate(keepLocal)`，scroll → `RdFlow.layout(...)` + `scrollView.setFlow(flow, keepLocal / Int.MAX_VALUE)` + `refreshChrome()`。
  - 新增：`openSettings()` / `buildSettingsContent()` / `readerSeg(...)`（~75 行）；`applyFormat(next)` / `applyStyle(next)`（~30 行）；`showActiveView()`；`currentPosition()` / `refreshChrome()` / `refreshPage()`（拆分既有 `refreshPage`，:772）；`scrollNext()` / `scrollPrev()` + `scrollUi` 节流刷新（~35 行）。
  - `nextPage()`（:804）/ `prevPage()`（:825）：删掉 `turnEffect(...)` 调用，其余保持（R2 在此之上扩展）；`pageView.setPage(pg)` 替代 `pageView.page = pg`（`refreshPage`）。
  - `cycleFont()`（:845）、`onSizeChanged()`（:976）、`applyMetrics()`（:572）、`applyFont()`（:579）：同步 `scrollView`（padding、lineHeight、重排 / 锚定）。
  - `ensureImage()`（:898）/ `retryImage()`（:924）：完成 / 重试后 `invalidate` 当前可见视图；`scrollView.onNeedImage = { ensureImage(it) }`。
  - 删除 `turnEffect()`（:797）及调用（约 8 行）。

### 8.3 跨 spec 接缝与 wiring 归属

| 相邻 spec | 各自拥有的 | R5 的依赖 / 提供 | 合并顺序处理 |
|---|---|---|---|
| **R2 自动切章 / 预加载** | 章 / 段推进入口、相邻章预取缓存、`loadChapter` / `nextPage` / `prevPage` | R5 依赖：静默加载入口（不闪整屏遮罩）与预取命中即回；R5 滚动 `scrollNext/scrollPrev` 复用同一边界语义，不重复实现预取缓存。翻页格式边界继续走 `nextPage/prevPage` | R2 先合入：R5 在 S2 派单前从基线取实际函数名并调用；R2 若后合入：R5 先用既有 `chapter ± 1 + loadChapter(0, false)`（与现有 `nextPage/prevPage` 同语义），R2 合并时改为调用其公共入口（由 R2 侧负责） |
| **R3 目录** | `openToc` 的布局、当前章居中、卡片高亮、目录文案 | R5 提供：`chapter` 在两种格式下始终是“当前阅读章”；目录点击 `chapter = i; loadChapter(0, false)` 在 scroll 下由 `onChapter` 重置为章首流；打开面板前 `scrollView.cancelMotion()`；`tocOpen` / `settingsOpen` 互斥共用 `sheet` | 无冲突：两者各有一个 BottomSheet 入口，共用 `sheet` 槽位，互斥打开 |
| **R4 白天 / 夜晚** | 阅读器主题状态、持久化键、取色函数、白天 / 夜晚选项行 | R5 提供：设置面板壳 `buildSettingsContent()`（每次重建）与 `sheet?.setContent(...)` 刷新；R5 依赖：R4 的取色入口（所有新增颜色读取走它）与其主题选项行构建函数 | **谁后合入谁接线**：R4 先合入 → R5 在 `buildSettingsContent()` 顶部调用 R4 的选项行构建器，并用 R4 取色入口；R5 先合入 → R5 面板只含翻页两组（不写占位 / 空 hook），R4 在其 S2 里于 `buildSettingsContent()` 顶部插入主题组并统一取色（R4 spec 负责写明） |

### 8.4 假设（错了就停手，先 escalation）

1. 协调者给出的合并基线已含 R2 / R3 / R4（按 SHA）；若某接缝命名与 §8.3 不同，以基线为准并回填 S2 契约函数名；若基线缺 R2 的静默加载 / 预取入口，先与协调者确认再调整（不自行扩范围重写 R2）。
2. `DataStore.dataApply("prefs.set")` 在就绪时同步落库并返回 `"ok"`；`store.withDb` 可同步读 `pref` 表（与 `ReaderProgress.load` 同一路径）；`pref` 表值按 JSON 文本存 / 去引号。
3. `readChapter` 响应 `start` 为该段首字符的章内绝对偏移、`chars` 为该段字符数；`book_progress.chars` 仍为整章总字符数（`chapters[].chars`）。
4. `ReaderPageView` 既有图片点击 / `ZoomView`、`BottomSheet`、`StateView`、`Toast`、`ensureImage` 解码路径行为不变。
5. 自绘卷页（Canvas 裁剪 + Path + 渐变，无 bitmap）在中低端机达标；若模拟器实测掉帧，先回报再评估「单张页快照」后备，不加依赖。
6. 系统禁用动画（`ANIMATOR_DURATION_SCALE == 0`）下所有翻页 / 滚动动画即时落位（`context.reducedMotion()` / `motionDuration()` 既有）。
7. 不改阅读器入口（`BookshelfPage` → `MainActivity` → `ReaderScreen.show`），不新增 Activity / 权限 / 资源 / 依赖。

### 8.5 未决问题

无阻塞项。以下已由本 spec 定稿（不再询问）：

- 默认 `左右翻页` + `平滑`（贴近基线行为）。
- 滚动格式下「翻页风格」**置灰**（不隐藏）并显示提示 `仅左右翻页时生效`，已选值保留。
- `仿真书卷` 用项目内 Canvas 自绘（无第三方依赖 → 不需要另开 pi 会话做依赖评估）。
- 滚动格式横向滑动不翻页；左右点按 1/3 为滚一屏；顶部下拉 32dp 回上一章；底部继续上滑 16dp 续下一章。

### 8.6 改动上限与验收命令

- **预算（硬上限，对应 §8.2）**：`ReaderScreen.kt` 新增 ≤ 350 行 / 删除 ≤ 120 行；`ReaderSettingsTest.kt` 新增 ≤ 200 行；合计新增（含测试）≤ 550 行。
  - 实现以最简可行为先，优先复用既有 `RdBlock` / `RdPaginator` / `BottomSheet` / 图片解码与 token，不写多余抽象。若实测确需突破上述任一上限，worker 必须先停手向协调者 escalation，按函数列出原因与差值，获批后才能继续。
- **验收命令**：见 §7.3；`build.ps1` 只由协调者 / 有签名环境执行（worker 以 `testDebugUnitTest` + `compileDebugKotlin` 为准），不改版本号。
