# reader-auto-chapter · 阅读器自动切换章节 + 相邻章预加载（R2）

> 阶段：S1 设计（Codex） · 2026-12-22
> 需求源：`PROJECT.md §12.31 R2`（用户逐条确认）。
> 本 spec 是 R2 的唯一实现合同。R2 与 R3 / R4 / R5 共享 `app/src/com/orangefish/lilcount/ui/ReaderScreen.kt`，
> **实现必须串行**（先 5 份 spec 定稿，再按合并基线依次派 pi worker）。
> 本项**不新增任何视觉元素 / 色值 / 字体 / 依赖**，因此不出 OpenMotion 视觉稿与截图；§5 只记录「零视觉变化 + 既有动效」。

## 0. 硬约束

1. **基准视口 390×844**，360dp 宽与刘海 / 挖孔沿用既有布局；本项不改任何 View 的尺寸、内边距与文案位置。
2. **双主题**：只经既有 `T.color.*` / `T.font.*` 取色取字；**零新增色值 / token / 字体 / 依赖**。
3. **不改范围**：`versionCode` / `versionName`、`package`、R8、Gradle、`AndroidManifest.xml`、`app/assets/**`、
   `docs/**`、`design/**`（本 spec 除外）、`PROJECT.md`、`AGENTS.md`、`MainActivity.java`。
4. **不动数据层**：`book_progress` 表列与 `ReaderProgress` 读写格式不变；不新增 SharedPreferences / DB 列 / 文件；不删旧键。
5. **只改 §8.1 白名单文件**；新增测试断言必须在旧代码上失败（红），在新代码上通过（绿）。
6. **不是定时自动翻页**：本项没有任何定时器 / 自动滚动；切章只由用户翻页动作（翻页到边界、滚动到边界、目录点击）触发。
7. **脱敏**：spec / 派单 / 消息 / 提交不含本机绝对路径、用户名、密钥（`AGENTS.md §10`）。

### 0.1 基线现状与设计定稿（必读）

基线 `ui/ReaderScreen.kt` 现状（行号按 `0bf6e5e`）：

- 左右翻页已有「章末 → 下一章」「章首 → 上一章」的雏形：`nextPage()`（:804）在 `pages.last().end >= chars` 时
  `chapter++` 再 `loadChapter(0, false)`；`prevPage()`（:825）在 `pageIndex == 0 && segmentStart == 0` 时 `chapter--`
  再 `loadChapter(0, false)`。
- **缺口**：① 每次切章都重新 `readChapter` + 解析 + 分页，期间 `stateHost` 显示加载态，1.5s 后 `bigRun` 弹
  「这本书有点大，再等等」；② 往回翻落到上一章**章首**；③ 加载中重复翻页无保护（会把 `chapter` 推过头）；
  ④ 分段（`MAX_CHAPTER`）页偏移在 `RdHtml.parse` 里从 0 起算，>200k 字章切换/进度/落位会错。

**设计定稿（本 spec 裁决，实现照此）**：

| # | 裁决 | 理由 |
|---|---|---|
| D1 | 往回翻到第 1 页 → 进入上一章的**最后一页**（不是章首） | 成熟阅读器（Legado / KOReader / ReadEra）的统一行为：往回翻是连续阅读；落到章首会让「上一页」变「上一章开头」的跳变 |
| D2 | 预取范围 = 前后各 1 章（`chapter-1` / `chapter+1`）；缓存上限 **3 章**（LRU） | 与「当前 ± 1」匹配；3 章约 ≤ 600KB 文本；更多无收益 |
| D3 | 缓存内容 = **已分页结果**（`blocks` + `imageDims` + 当前排版几何下的 `pages`），读盘 / 解析 / 分页全在后台线程 | 命中即同步切章：零加载遮罩、零白屏；后台分页避免主线程 100k 字重排掉帧 |
| D4 | 缓存生命周期跟「排版几何」：字号 / 尺寸变化 → 清空缓存 → 重排当前章 → 重新预取 | 页几何变了旧 `pages` 不可复用；清空最简单、不存在脏缓存 |
| D5 | 切章统一入口 `goToChapter(target, landAtEnd)`，翻页边界 / 目录 / R5 滚动边界都走它 | 一个入口、一套缓存/取消/进度逻辑，R3/R4/R5 直接复用 |
| D6 | `loading` 或 `stateHost` 可见（空态/错误/加载）时忽略翻页输入 | 防快速连点把 `chapter` 推过头，防在错误态上翻旧页 |
| D7 | 分段加载（`MAX_CHAPTER`）：页偏移改为**章内绝对偏移**（`RdPaginator.paginate` 增默认参数 `base`），`segmentStart` 取 `readChapter` 回传的 `start` | 偏移归零会让「章末→下一章」「进度条」「恢复进度」在 >200k 字 EPUB 章上全错；默认参数让旧调用零改动 |
| D8 | 预取失败 / 空 href **静默**（不入缓存、不弹错），按需加载时才走既有空态 / 错误态 | 后台任务不打扰当前阅读 |

## 1. 入口与页面

- **页面**：阅读器全屏层 `ReaderScreen`（`ui/ReaderScreen.kt`），**无新页面、无新入口、无新控件**。
- **触发入口（全部是既有动作）**：
  - 左右翻页：最后一页继续「下一页」→ 下一章第 1 页；第 1 页继续「上一页」→ 上一章最后一页（D1）；
  - 目录（`openToc()` 行点击）→ `goToChapter(i)`（改为走统一入口，行为同既有：关闭目录并进入该章第 1 页）；
  - 滚动模式（R5 提供）：滚到章末 / 章首时调用同一接缝（§3.5）。
- **返回**：不改 `onBack()` 顺序（看图 → 目录 → 控制层 → 关闭阅读器）。
- **章节内部的分段续读**（`end < chars`，同章下一段）仍走 `loadChapter(end, false)`，不属于「切章」。

## 2. 结构

无 View / DOM / 资源改动；只增 `ReaderScreen` 内部状态与 1 个数据类（全部在 `ui/ReaderScreen.kt`）。

### 2.1 新增字段 / 类型（命名是合同）

| 名称 | 类型 | 说明 |
|---|---|---|
| `RdCached` | 顶层 `internal class` | `(chapter: Int, chars: Int, blocks: List<RdBlock>, imageDims: Map<String, Pair<Int, Int>>, pages: List<RdPage>)` —— 一章的只读快照（`pages` 对应当前排版几何） |
| `chapterCache` | `LinkedHashMap<Int, RdCached>`（`accessOrder = true`，`removeEldestEntry` 判 `size > CACHE_MAX`） | LRU，最大 3 章；`get` 更新最近使用 |
| `prefetching` | `MutableSet<Int>` | 在途预取的章索引（去重） |
| `prefetchGen` | `Int` | 缓存代次；`show` / `close` / 字号 / 尺寸变化时自增，在途预取结果代次不符即丢弃 |
| `CACHE_MAX` | `companion object` 常量 `= 3` | 缓存章数上限 |

### 2.2 新增 / 改动的函数（命名与签名是合同，见 §8.2）

新增：`goToChapter`、`showCached`、`cachedChapter`、`prefetchAdjacent`、`cacheCurrent`、`clearChapterCache`、`canTurn`、
`renderFooter`、`picHeight`。

改动：`RdPaginator.paginate`（+`base: Int = 0`）、`loadChapter`（+`landAtEnd`）、`onChapter`（+`landAtEnd`，`segmentStart = start`）、
`repaginate`（传 `base`，结尾 `cacheCurrent()` + `prefetchAdjacent()`）、`refreshPage`（改用 `renderFooter`）、
`nextPage` / `prevPage`（守卫 + 走 `goToChapter`）、`cycleFont` / `onSizeChanged`（清缓存）、`show` / `close`（清缓存）、
`openToc` 行点击（走 `goToChapter`）。

## 3. 交互与状态

### 3.1 左右翻页状态机（`nextPage` / `prevPage`）

两个函数第一行都加守卫：`if (!canTurn() || pages.isEmpty()) return`，其中

```kotlin
private fun canTurn(): Boolean = !loading && stateHost.visibility != View.VISIBLE
```

| 当前状态 | 用户动作 | 结果 |
|---|---|---|
| `pageIndex < pages.size - 1` | 下一页 | `pageIndex++` → `refreshPage()` → `turnEffect(true)`（既有，不动） |
| 末页且 `pages.last().end < chars` | 下一页 | `loadChapter(end, false)`（同章下一段，既有，不动） |
| 末页且 `end >= chars` 且 `chapter < n-1` | 下一页 | `goToChapter(chapter + 1, landAtEnd = false)`；返回 `true`（缓存命中）时调用 `turnEffect(true)` |
| 末章末页 | 下一页 | `Toast.show(this, "已经是最后一页")`（既有文案，保留） |
| `pageIndex > 0` | 上一页 | `pageIndex--` → `refreshPage()` → `turnEffect(false)`（既有，不动） |
| 第 1 页且 `segmentStart > 0` | 上一页 | `loadChapter(max(0, segmentStart - MAX_CHAPTER), false)`（同章上一段，既有，不动） |
| 第 1 页且 `segmentStart == 0` 且 `chapter > 0` | 上一页 | `goToChapter(chapter - 1, landAtEnd = true)`；返回 `true` 时调用 `turnEffect(false)` |
| 首章第 1 页 | 上一页 | `Toast.show(this, "已经是第一页")`（既有文案，保留） |

**D1 落位**：回退进入的上一章，`pageIndex = pages.size - 1`（缓存命中）或 `repaginate(keepOff = chars)`（未命中，`pageOf` 取到末页）。
从上一章末页再点「下一页」→ `end >= chars` → 回到下一章第 1 页（与原有前进路线一致）。

### 3.2 切章统一入口 `goToChapter`

```kotlin
/** 返回 true = 同步就绪（缓存命中）；false = 已发起异步加载（未命中）。 */
private fun goToChapter(target: Int, landAtEnd: Boolean = false): Boolean {
    if (target < 0 || target >= chapters.length()) return false
    val cached = chapterCache[target]
    if (cached != null) { showCached(cached, landAtEnd); return true }
    chapter = target
    loadChapter(0, false, landAtEnd)
    return false
}
```

**缓存命中 `showCached(c, landAtEnd)`**（同步执行，同一帧换页，不出现 `stateHost`）：

```
handler.removeCallbacks(bigRun)
generation++                  // 取消在途 loadChapter 的 onChapter 回调
loading = false
stateHost.visibility = View.GONE
chapter = c.chapter; chars = c.chars; lastBlocks = c.blocks; imageDims = c.imageDims; pages = c.pages
segmentStart = 0
pageIndex = if (landAtEnd) max(0, pages.size - 1) else RdPaginator.pageOf(pages, 0)
refreshPage()
prefetchAdjacent()
```

**缓存未命中**：`loadChapter(0, false, landAtEnd)` 沿用既有加载流程（`stateHost.showLoading()` + `bigRun` 1.5s 兜底），
`onChapter` 成功 → `repaginate(keepOff)` → 结尾 `cacheCurrent()` + `prefetchAdjacent()`。

`landAtEnd` 只影响落位：`onChapter` 里 `keepOff = if (resume) savedOff else if (landAtEnd) chars else startOff`。

**同章点击（目录点当前章）**：`goToChapter(chapter)` 不做 `target == chapter` 特判；命中缓存 → `pageIndex = 0`（回章首），
未命中 → `loadChapter(0)`（回章首），与既有行为一致。

### 3.3 预取与缓存（后台线程）

- **触发点**：`repaginate()` 结尾（章节内容就绪：首章加载、缓存未命中加载、字号变化、尺寸变化）与 `showCached()` 结尾。
- **`prefetchAdjacent()`**（主线程，轻量）：
  1. `if (!opened) return`；`val w = pageView.contentWidth; val h = pageView.contentHeight; if (w <= 1 || h <= 1) return`；
     捕获 `gen = prefetchGen`、`size = textPaint.textSize`、`lh = pageView.lineHeight`、`bid = bookId`。
  2. 对 `chapter - 1` 与 `chapter + 1`（在 `0 until chapters.length()` 内）：已缓存 / 已在 `prefetching` / `href` 为空 → 跳过；
     否则 `prefetching.add(target)`，起线程 `"lilcount-reader-prefetch"`。
  3. 后台线程：`readChapter(bid, href, 0, MAX_CHAPTER)` → 与 `onChapter` 同样的解析（`parseImages` + `RdHtml.parse`，
     空 `blocks` 回退 `[RdBlock.Text("这一章是空的", 0)]`）→ 用**私有 `Paint`**（`Paint(Paint.ANTI_ALIAS_FLAG)` + 相同
     `textSize` / `isSubpixelText = true`）和捕获的 `w` / `h` / `lh` 调 `RdPaginator.paginate(..., base = 0)`。
  4. 回主线程：`prefetching.remove(target)`；仅当 `gen == prefetchGen && opened && data != null` 才
     `chapterCache[target] = data`（LRU 逐出）。失败 / 解析异常 → 静默丢弃。
- **禁止**：预取不得改 `loading` / `generation` / `stateHost` / `chapter` / `chars` / `pages` / `lastBlocks` / `imageDims` /
  `pageView` / `imageCache`；不得调 `ensureImage`（不为不可见页解码图片）；不得调 `saveProgress`。
- **`cacheCurrent()`**：`if (segmentStart != 0) return`（分段章只缓存起点段的整章，不写分段结果）；
  `chapterCache[chapter] = RdCached(chapter, chars, lastBlocks, imageDims, pages)`。
- **`clearChapterCache()`**：`chapterCache.clear(); prefetching.clear(); prefetchGen++`。
- **失效点**：`show()`（换书 / 重开）、`close()`、`onDetachedFromWindow()`、`cycleFont()`（改字号）、`onSizeChanged()` 重排分支；
  均先 `clearChapterCache()` 再重排，`repaginate()` 结尾会重新预取。

### 3.4 进度 / 标题 / 页脚（唯一公式，分页与滚动共用）

```kotlin
/** fraction: 章内进度 0..1；pageText: 分页传 "${pageIndex+1}/${pages.size} 页"，滚动模式传 null */
private fun renderFooter(fraction: Float, pageText: String?) {
    val n = chapters.length()
    val f = fraction.coerceIn(0f, 1f)
    val pct = if (n > 0) (((chapter + f) / n) * 100).roundToInt().coerceIn(0, 100) else 0
    footerText.text = "第 ${chapter + 1} / $n 章 · $pct%" + (if (pageText != null) " · $pageText" else "")
    headerTitle.text = if (bookTitle.isEmpty()) chapterTitle() else "$bookTitle · ${chapterTitle()}"
    footerBarFill.layoutParams = FrameLayout.LayoutParams(
        (footerBar.width * f).roundToInt().coerceAtLeast(0), context.dp(T.size.meter)
    )
    footerBarFill.requestLayout()
}
```

- `refreshPage()` 计算 `f = if (chars > 0) (pg.start.toFloat() / chars).coerceIn(0f, 1f) else 0f`，然后
  `renderFooter(f, "${pageIndex + 1}/${pages.size} 页")`（文案与现状逐字一致）；其余逻辑（`pageView.page`、`invalidate`、
  `ensureImage`、`scheduleSave`）不变。
- 切章后（命中/未命中）都经 `refreshPage()` → 标题、页脚章号/百分比/页码、进度条、进度保存（400ms 去抖）自动正确。

### 3.5 R5 滚动模式接缝（合同）

R5 实现滚动模式时**必须**复用下列入口，不得另建章节缓存 / 预取线程 / 切章函数：

| 场景（滚动） | R5 调用 |
|---|---|
| 滚到章末（当前章内容末端） | `val instant = goToChapter(chapter + 1)`；`instant == true` 说明 `pages` / `lastBlocks` / `chars` 已换到新章，可直接用缓存的 `blocks` 渲染；`false` 时等 `onChapter → repaginate` 就绪（R5 在 `repaginate` / `refreshPage` 里接自己的滚动渲染） |
| 滚到章首（顶部） | `goToChapter(chapter - 1, landAtEnd = true)`；首章顶部不切章（保留既有「已经是第一页」或 R5 自己的顶部行为） |
| 页脚 / 百分比 | `renderFooter(fraction, null)`（`fraction` 由 R5 按滚动位置算 0..1）；文案落为 `第 3 / 12 章 · 37%` |
| 同容器连续追加下一章正文（可选） | `cachedChapter(chapter + 1)`（同步、可空）→ 取 `blocks` / `imageDims` / `chars`；未命中再走 `goToChapter` |
| 改行距 / 字号 / 版心 → 需重排 | `clearChapterCache()` → 重排当前章 → `prefetchAdjacent()` |
| 当前章内容是否就绪 | 既有字段 `chapter` / `chars` / `lastBlocks` / `pages` / `segmentStart` / `loading`（R2 与 R5 共用同一份状态，不复制） |

滚动模式的「底部加载下一页时不要闪加载遮罩」由 R2 的缓存保证：正常顺序阅读时 `chapter + 1` 已在缓存里，`goToChapter` 同步返回。

### 3.6 R3 / R4 接缝

- **R3（目录）**：重写 `openToc()` 的列表渲染时，行点击必须调用 `goToChapter(i)`（不再写 `chapter = i; loadChapter(0, false)`）；
  其余（关闭目录、当前章标识、滚动定位）归 R3。R2 先把现有行点击改成 `goToChapter(i)`，R3 在此基础上改 UI。
- **R4（阅读器白天/夜晚）**：只改颜色取值来源，不触碰 R2 的状态、缓存、切章逻辑。

### 3.7 分段加载（`MAX_CHAPTER`）与绝对偏移

- `RdPaginator.paginate` 增默认参数 `base: Int = 0`；`flush()` 里 `pages.add(RdPage(pageStart + base, pageEnd + base, items))`，
  空页兜底 `RdPage(base, base, ...)`。旧 5 参调用行为逐字不变（`base = 0`）。
- `onChapter` 里 `segmentStart = json.optInt("start", startOff)`（`readChapter` 回传的实际起点，可能因块边界吸附 ≤ 请求值）；
  `repaginate` 传 `base = segmentStart`。
- 因此 `pages[i].start/end`、`pageOf(pages, keepOff)`、`pages.last().end < chars`、`pg.start / chars`、`saveProgress`
  在单段与多段章上都用同一套**章内绝对偏移**，不需要额外分支。
- 缓存只覆盖整章起点段（`segmentStart == 0`）；段内翻页（`segmentStart > 0`）仍走 `loadChapter`，不进缓存。

## 4. 文案（定稿，零新增）

| 位置 | 文案（与现状逐字一致） |
|---|---|
| 末章末页再向后 | `已经是最后一页` |
| 首章第 1 页再向前 | `已经是第一页` |
| 页脚（分页） | `第 {ch+1} / {n} 章 · {pct}% · {pageIndex+1}/{pages.size} 页` |
| 页脚（滚动，R5 传 `pageText = null`） | `第 {ch+1} / {n} 章 · {pct}%` |
| 顶栏标题 | `{bookTitle} · {章名}`；书名为空时只显示章名；章名为空时 `第 {ch+1} 章` |
| 加载超时兜底 | `这本书有点大，再等等` / `正在排版…`（仅首章加载 `bigRun`，缓存命中不触发） |
| 空章 | `这一章是空的` / `换个章节试试` |
| 读失败 | `打不开` / `这一章读不出来` / `重试` |

**不新增、不改动任何文案。**

## 5. 视觉（零新增）

- 无新增 View、无颜色/圆角/间距/字号改动；不新增 token；不新增图标。
- 唯一既有动效：`turnEffect(forward)`（`ui/ReaderScreen.kt:797`，`alpha 0→1` + `translationX ±dp(T.space.m)`，
  `context.motionDuration(T.motion.fast)` = 140ms），缓存命中切章时按翻页方向调用，与页内翻页完全同源。
- 无「新增 token」节。

## 6. 空态 / 异常 / 边缘

| 场景 | 行为（可判定） |
|---|---|
| 首章第 1 页再向前 | Toast `已经是第一页`；`chapter` / `pageIndex` 不变；不调 `readChapter` |
| 末章末页再向后 | Toast `已经是最后一页`；不越界；不调 `readChapter` |
| 只有 1 章的书 | 前后边界都 Toast；无预取（`chapter±1` 均越界） |
| 第 1 章 / 最后 1 章 | 只预取存在的那一侧 |
| 缓存命中切章 | 同帧换页：不显示 `stateHost`、不触发 `bigRun`、不调 `readChapter` |
| 缓存未命中切章 | 既有加载态（`stateHost.showLoading()` 400ms 延迟出现、`bigRun` 1.5s 兜底）；成功后可入缓存并预取 |
| 加载中再次翻页 | `canTurn()` 为 false → 忽略；`chapter` 不被推过头；不会发起第二个 `loadChapter` |
| 状态层可见时翻页（加载 / 空章 / 读失败） | `canTurn()` 为 false → 忽略（点屏幕中央仍可呼出控制层 / 目录；错误态可点「重试」） |
| 快速连点 | 命中缓存的切章同步完成，连点逐章前进；未命中期间后续点击被忽略（行为同「加载中」） |
| 纯图片章（`chars == 0`，`text` 含 `<img>`） | `pages.last().end >= chars` → 正常 `goToChapter(chapter+1)`；空 `text` 但有图时不显示「这一章是空的」 |
| 空 href 章 | 预取跳过（不调 `readChapter`、不入缓存）；切入时既有空态 `这一章是空的 / 换个章节试试`；此时翻页被 `canTurn()` 拦住 |
| `readChapter` 返回 `null` / 非法 JSON（按需加载） | 既有错误态：`这一章读不出来` + `重试`（重试调 `loadChapter(0, false, landAtEnd)`）；`chapter` 停在目标章，`loading = false` |
| 预取遇到 `null` / 解析异常 | 静默丢弃（不入缓存、不弹错、不显示 `stateHost`）；下次切换到该章时重新按需加载 |
| 章节失效（文件被删 / 损坏） | 同「`readChapter` 返回 `null`」；用户可点重试或回目录 |
| 分段章（`chars > MAX_CHAPTER`） | 同章内 `end < chars` 先续下一段（既有）；`segmentStart > 0` 时不写/不用缓存；回退段用 `segmentStart - MAX_CHAPTER`；页偏移为章内绝对偏移（§3.7） |
| 字号变化（`cycleFont`） | `clearChapterCache()` → `repaginate(keep)`（新字号重排）→ `cacheCurrent()` + `prefetchAdjacent()` |
| 尺寸变化（`onSizeChanged` 重排分支） | 同字号变化：清缓存 → 重排 → 预取 |
| 关闭阅读器 / 换一本打开 | `clearChapterCache()`；在途预取结果代次不符被丢弃；`imageCache` 释放沿用既有 `close()` |
| 内存 | 缓存最多 3 章（`CACHE_MAX = 3`），LRU 逐出最久未用；仅存 `blocks`/`imageDims`/`pages`，不复制图片位图 |
| 预取不触发图片解码 | 预取不调 `ensureImage`；`imageCache` 只由可见页 `refreshPage()` 填充 |
| 360dp 宽 / 刘海 / 挖孔 | 与现状一致（无新 View；`contentWidth/Height` 由既有 `applyMetrics` 决定；尺寸变化走 `onSizeChanged` 清缓存重排） |
| 墨黑 / 纸白两主题 | 无影响（无颜色改动；缓存与主题无关） |
| 目录跳到当前章 | 回该章第 1 页（缓存命中：`pageIndex = pageOf(pages, 0)`） |
| 滚动模式（R5） | 章末 `goToChapter(chapter+1)` 同步命中（正常顺序阅读）；章首 `goToChapter(chapter-1, landAtEnd=true)`；页脚 `renderFooter(f, null)` |

## 7. 验收标准（可判定）

以下「旧代码红 / 新代码绿」以 `app/src/test/java/com/orangefish/lilcount/ReaderAutoChapterTest.kt` 为准（§8.4）。

1. **预取相邻章**：5 章书（每章 > 1 页），`show("b1", 0)` 并等待后台空闲后，`readChapter` 被调用的章集合 == `{1, 2, 3}`
   （当前 1 + 后 1）；未预取第 4、5 章。旧代码只调用第 1 章 → 红。
2. **缓存命中不重读**：接 1，点右 1/3 翻到第 2 章：第 2 章的 `readChapter` 调用次数仍为 1；页脚文本 == `第 2 / 5 章 · …% · 1/N 页`；
   切章期间 `stateHost.visibility` 从未变为 `VISIBLE`。旧代码第 2 章调用次数变成 2 且出现加载态 → 红。
3. **回退落到上一章最后一页（D1）**：3 章书，每章 3 页；进入第 2 章第 1 页后点左 1/3：页脚含 `第 1 / 3 章` 且为
   `3/3 页`（`pageIndex == pages.size - 1`），第 1 章 `readChapter` 调用次数不增加。旧代码落到 `1/3 页` → 红。
4. **边界提示保留**：第 1 章第 1 页再点左 1/3 → `chapter == 0`、`pageIndex == 0`、`readChapter` 调用数不变、根容器出现文本
   `已经是第一页`；末章末页点右 1/3 → 出现 `已经是最后一页`、不越界。
5. **缓存上限 3（LRU）**：6 章书（每章 1 页）连续向右翻到第 6 章：`chapterCache.size <= 3`（实现可 `internal` 暴露测试读点，
   或经 `readChapter` 调用次数断言：同章最多 1 次，被逐出的章再次进入会重新读盘）。
6. **加载中重复触发被忽略**：第 2 章 `readChapter` 用 latch 阻塞；在第 1 章（1 页）连续点两次右 1/3：
   第 3 章的 `readChapter` 调用次数为 0，最终加载的是第 2 章（`chapter == 1`）。旧代码会把 `chapter` 推到 2（跳过第 2 章）→ 红。
7. **字号变化清缓存并重新预取**：加载完成后改一次字号（`cycleFont` 路径）：当前章 `pages` 用新字号重排（页数变化），
   相邻章 `readChapter` 再次被调用（缓存已清）。旧代码无预取 → 红。
8. **尺寸变化清缓存并重新预取**：布局尺寸改变触发 `onSizeChanged` 重排后，相邻章 `readChapter` 再次被调用。
9. **纯图片章可继续前进**：第 1 章 `chars == 0`、`text` 只含 `<img>`：唯一一页点右 1/3 → 进入第 2 章（`chapter == 1`）。
10. **空 href 章**：第 2 章 `href == ""`：预取不调 `readChapter`（该章 0 次）；点右 1/3 切入后 `stateHost` 可见且含
    `这一章是空的`；此时点左/右 1/3 不改变 `chapter`。
11. **读失败走既有错误态、预取失败静默**：第 2 章 `readChapter` 返回 `null`：打开第 1 章后不出现错误态（预取静默）；
    点右 1/3 后出现 `这一章读不出来` 与 `重试`；把假实现改成返回正常 JSON 后点重试 → 进入第 2 章。
12. **分段绝对偏移（纯函数）**：`RdPaginator.paginate(blocks, w, h, paint, lh, base = 5000) { 120 }` 的每一页
    `start >= 5000`、`end >= start`，且相对偏移与 `base = 0` 时逐页相等（`page.start - 5000`）。旧代码无 `base` 参数 → 红。
13. **`renderFooter` 公式**：`f = 0 / 0.5 / 1`、`pageText = null` 与 `"3/12 页"` 时：文本 == `第 {ch+1} / {n} 章 · {pct}%`（+ ` · 3/12 页`），
    `pct` 按四舍五入夹在 0–100；进度条宽度 == `footerBar.width * f`。滚动模式文案（`pageText = null`）不含「页」。
14. **既有行为零回归**：`S3ReaderTest` 全绿；`RdPaginator.paginate` 5 参调用签名与结果不变；页内翻页仍走 `turnEffect`。
15. **命令验收**（S2 交回贴原始输出）：
    - `.\gradlew.bat testDebugUnitTest --no-daemon` → `BUILD SUCCESSFUL`（既有 + `ReaderAutoChapterTest` 全过，0 failures）；
    - `node --check app/assets/app.js` → exit 0（文件未改，仍跑）；
    - `git diff --numstat` 只含 §8.1 两个文件且满足 §8.7；
    - `AGENTS.md §10.6` 三条 `git grep` 无输出。
16. **真机 / 模拟器冒烟（协调者 / 评审）**：读到章末继续翻无加载遮罩、无白屏直接进下一章；往回翻落到上一章最后一页；
    首章 / 末章边界提示仍在；字号切换后进度不丢、章末仍能直进下一章。

## 8. 影响面

### 8.1 文件所有权（单个 pi worker，独立 worktree，串行）

| 文件 | 改动 | 归属 |
|---|---|---|
| `app/src/com/orangefish/lilcount/ui/ReaderScreen.kt` | §2 / §3 / §8.2 列出的全部改动 | pi |
| `app/src/test/java/com/orangefish/lilcount/ReaderAutoChapterTest.kt`（新） | §8.4 的测试 | pi |

**明确不改**：`ui/T.kt`、`res/values*/tokens.xml`、`ui/StateView.kt`、`ui/Toast.kt`、`ui/BottomSheet.kt`、`ui/pages/**`、
`agent/**`、`MainActivity.java`（`ReaderScreen(...)` 构造签名不变）、`BookStore.java`、`BookParser.java`、`ReaderProgress`
（`ui/ReaderScreen.kt` 内对象本体一字不动）、`AndroidManifest.xml`、`build.gradle.kts`、`settings.gradle.kts`、
`gradle.properties`、`gradle/**`、`app/assets/**`、`docs/**`、`design/**`（本 spec 除外）、`PROJECT.md`、`AGENTS.md`。

**wiring**：无新增接线点。`MainActivity` 已构造并挂载 `ReaderScreen` 并传入 `readChapter` 回调；R2 不改任何构造参数、
不改 `UiFlags`、不改 `BookStore`。

### 8.2 接缝签名（合同；勿改名 / 勿改签名；实现细节可自由决定）

`app/src/com/orangefish/lilcount/ui/ReaderScreen.kt`（包 `com.orangefish.lilcount.ui`）：

```kotlin
/** 一章的只读快照（当前排版几何下已分页）。R5 滚动模式可直接读 blocks / imageDims。 */
internal class RdCached(
    val chapter: Int,
    val chars: Int,
    val blocks: List<RdBlock>,
    val imageDims: Map<String, Pair<Int, Int>>,
    val pages: List<RdPage>
)

// ReaderScreen 成员（R3 / R4 / R5 同文件复用，签名固定）
private fun goToChapter(target: Int, landAtEnd: Boolean = false): Boolean
private fun showCached(c: RdCached, landAtEnd: Boolean)
private fun cachedChapter(index: Int): RdCached?
private fun prefetchAdjacent()
private fun cacheCurrent()
private fun clearChapterCache()
private fun canTurn(): Boolean
/** fraction: 章内 0..1；pageText: 分页传 "${pageIndex+1}/${pages.size} 页"，滚动传 null */
private fun renderFooter(fraction: Float, pageText: String?)
private fun picHeight(name: String, dims: Map<String, Pair<Int, Int>>, width: Int): Int

// 既有签名扩展（带默认参数，旧调用零改动）
private fun loadChapter(startOff: Int = 0, resume: Boolean = false, landAtEnd: Boolean = false)
private fun onChapter(raw: String?, startOff: Int, resume: Boolean, landAtEnd: Boolean)
private fun repaginate(keepOff: Int)                 // 追加 base = segmentStart 的传递；结尾 cacheCurrent() + prefetchAdjacent()
private fun refreshPage()                            // 改调 renderFooter(f, "${pageIndex+1}/${pages.size} 页")

object RdPaginator {
    fun paginate(
        blocks: List<RdBlock>, width: Int, height: Int, paint: Paint, lineHeight: Int,
        base: Int = 0, picHeight: (String) -> Int
    ): List<RdPage>                                  // 每页 start/end 加 base
}
```

> 注：`cachedChapter` / `clearChapterCache` / `renderFooter` 等为 R5 接缝，签名不可改；若 R5 spec 另起名字，由协调者在
> 派 R5 前裁决（R2 实现先按本表落盘）。

### 8.3 关键算法（合同，供实现对照）

**`prefetchAdjacent()`**（主线程）：

```
if (!opened) return
w = pageView.contentWidth; h = pageView.contentHeight; if (w <= 1 || h <= 1) return
gen = prefetchGen; size = textPaint.textSize; lh = pageView.lineHeight; bid = bookId
for (t in intArrayOf(chapter - 1, chapter + 1)):
    if (t !in 0 until chapters.length()) continue
    if (chapterCache.containsKey(t) || t in prefetching) continue
    href = chapters.optJSONObject(t)?.optString("href", "") ?: ""; if (href.isEmpty()) continue
    chChars = chapters.optJSONObject(t)?.optInt("chars", 0) ?: 0
    prefetching.add(t)
    Thread({
        raw = try { readChapter(bid, href, 0, MAX_CHAPTER) } catch (_: Throwable) { null }
        data = null
        if (raw != null) try {
            json = JSONObject(raw); dims = parseImages(json.optJSONArray("images"))
            blocks = RdHtml.parse(json.optString("text", ""))
            if (blocks.isEmpty()) blocks = listOf(RdBlock.Text("这一章是空的", 0))
            paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = size; isSubpixelText = true }
            pg = RdPaginator.paginate(blocks, w, h, paint, lh, 0) { name -> picHeight(name, dims, w) }
            data = RdCached(t, chChars, blocks, dims, pg)
        } catch (_: Throwable) { data = null }
        handler.post {
            prefetching.remove(t)
            if (data != null && gen == prefetchGen && opened) chapterCache[t] = data
        }
    }, "lilcount-reader-prefetch").start()
```

**`picHeight`**（`repaginate` 与预取共用，逐字等价于现状 lambda）：

```
d = dims[name]; iw = if (d == null || d.first <= 0) width else d.first
ih = if (d == null || d.second <= 0) width else d.second
return (width.toFloat() * ih / iw).roundToInt().coerceAtLeast(1)
```

**`repaginate(keepOff)`**：`pages = RdPaginator.paginate(lastBlocks, w, h, textPaint, pageView.lineHeight, segmentStart) { name -> picHeight(name, imageDims, w) }`；
`pageIndex = RdPaginator.pageOf(pages, keepOff).coerceIn(0, max(0, pages.size - 1))`；
`refreshPage()`；`cacheCurrent()`；`prefetchAdjacent()`。

**`nextPage()` / `prevPage()`**：见 §3.1（守卫、边界走 `goToChapter`、命中时补 `turnEffect`）。

**`cycleFont()`**：`val keep = pages.getOrNull(pageIndex)?.start ?: 0; fontLevel = ...; applyFont(); clearChapterCache(); repaginate(keep); Toast...`

**`onSizeChanged()`** 重排分支：`clearChapterCache()` 后 `repaginate(keep)`（`repaginate` 会重新预取）。

**`show()` / `close()` / `onDetachedFromWindow()`**：`show()` 开头（`close(silent = true)` 之后）、`close()` 末尾、
`onDetachedFromWindow()` 末尾各加 `clearChapterCache()`。

### 8.4 测试（新增 `ReaderAutoChapterTest.kt`；旧代码上必须红）

沿用既有 `@RunWith(RobolectricTestRunner::class) @Config(sdk = [34])` + `org.junit` + `RuntimeEnvironment.getApplication()`，
不新增测试依赖。夹具要点（与 `ModelListScrollTest` 同风格）：

- `listBooks` 假实现返回 `[{"id":"b1","title":"测试书","chapters":[{"title":"第1章","href":"c1","chars":N}, …]}]`；
- `readChapter` 假实现：记录 `(href, off, lim)` 调用，按 `href` 返回 `{"start":off,"text":"<p>…</p>","images":[],"chars":…}`；
  可对指定章阻塞（`CountDownLatch`）或返回 `null` 模拟失败；
- `ReaderScreen(appCtx, null, { books }, { _, href, off, lim -> fake(...) }, { _, _ -> null }, { true }, {}, {})`；
- `measure` / `layout` 为 390dp × 844dp（px 换算），保证 `pageView.contentWidth/Height > 1`；
- `show("b1", 0)` 后循环 `Thread.sleep(10); shadowOf(Looper.getMainLooper()).idle()` 直到条件满足（超时 3s 失败）；
- 翻页：`reader.dispatchTouchEvent(MotionEvent.obtain(t, t, ACTION_DOWN, x, y, 0))` + `ACTION_UP`，右侧 `x = width * 0.9`、左侧 `x = width * 0.1`、`y = height * 0.5`
  （`ReaderPageView` 的 1/3 分区，`pageView` 是 `ReaderScreen` 的第 0 个子 View）；
- 读页脚 / toast：递归遍历 `ReaderScreen` 子树找 `TextView`（页脚以 `第 ` 开头并含 ` 章 · `；toast 文本为 `已经是第一页` / `已经是最后一页`）。

至少覆盖 §7 第 1–13 条（每条一个测试；第 5、6、7 条可各用 1 个测试）。

**写入式验证**：§7 第 1、2、3、6、12 条在旧实现上必须失败（旧代码无预取 / 重复读盘 / 落到章首 / 连点跳章 / 无 `base` 参数），
交回时贴出旧代码跑红、新代码跑绿的原始输出。

### 8.5 假设（错了就停手，先 `escalation`）

1. 基线 main 为 `0bf6e5e` + 本 spec 提交；工作区干净；既有 334 例单测全绿。
2. `readChapter(bookId, href, 0, MAX_CHAPTER)` 对 `chars <= 200_000` 的章一次返回整章（`BookParser` 把 TXT 章上限设为
   100_000 字）；> 200k 字只可能是 EPUB 单章，走既有分段续读 + §3.7 的绝对偏移。
3. `RdPaginator.paginate` 只读传入的 `Paint`（`textSize` / `breakText` / `measureText`），可在后台线程用私有 `Paint` 实例调用。
4. 预取捕获的 `contentWidth` / `contentHeight` / `lineHeight` / `textSize` 在缓存生命周期内不变；变化（字号 / 尺寸）都经
   `clearChapterCache()` 失效。
5. `BookStore.readChapterJson` 可并发调用（只读文件 + 局部变量）；现有代码已在后台线程调它，无新增共享可变状态。
6. Robolectric（sdk 34，`isIncludeAndroidResources = true`）能构造并布局 `ReaderScreen`（`StateView` / `Toast` 的既有资源可用）；后台线程是真实线程，需轮询 + `idle()`。
7. `stateHost`（`StateView`）不消费触摸，点击会穿透到下层 `pageView` —— 因此需要 `canTurn()` 守卫（D6）。
8. R3 / R4 / R5 的实现会在 R2 之后串行合入；它们消费 §8.2 的接缝名（若 R3/R5 spec 命名不同，协调者在派单前裁决）。
9. `turnEffect`（`T.motion.fast` = 140ms）与 `StateView` 400ms 加载延迟、`bigRun` 1.5s 兜底均不改。
10. `ReaderProgress` 数据层（`book_progress` 列 / `load` / `save` / `importLegacy`）与 `MainActivity` 构造调用零改动。

### 8.6 未决问题

无阻塞项。已在本 spec 定稿：D1（回退落上一章最后一页）、D2（±1 章 / 缓存 3 章）、D3（缓存已分页结果）、D4（几何变化清缓存）、
D5（`goToChapter` 统一入口）、D6（`canTurn()` 守卫）、D7（分段绝对偏移 `base`）、D8（预取失败静默）。

若用户对 D1 另有口径（要求「回到上一章章首」），改 `prevPage` 的 `landAtEnd = true` → `false` 并把 §7 第 3 条改成「落到第 1 页」，其余不变。

### 8.7 改动上限

- `git diff --numstat`：**生产代码新增 ≤ 180 行 / 删除 ≤ 60 行；含测试总新增 ≤ 350 行**。
  只允许改 §8.1 两个文件；改其它文件即越界。
- 超限必须在 `worker_done` 逐项解释；无法归因 → 先 `escalation`。
- 建议预算（供对照）：`RdCached` + 缓存字段/函数 ≈ 30；`prefetchAdjacent` + `picHeight` ≈ 55；`showCached` + `goToChapter` ≈ 35；
  `renderFooter` 抽取 + `refreshPage` ≈ 25；`nextPage`/`prevPage`/`canTurn` ≈ 25；生命周期清缓存（show/close/cycleFont/onSizeChanged）≈ 10；
  `RdPaginator.base` + `segmentStart = start` ≈ 10。

### 8.8 期望对方产出（S2 worker）

1. 独立 worktree（基于含本 spec 的 main）中只改 §8.1 两个文件；冻结，不做任何 git 写操作。
2. `worker_done`：`--files-modified` + 原始自测输出（`.\gradlew.bat testDebugUnitTest --no-daemon` 用例数摘要、
   `node --check app/assets/app.js` exit 0、`git diff --numstat`、`AGENTS.md §10.6` 三条 `git grep` 输出、新增文件 `rg` 核对）、
   改动超限逐项解释、实际使用的模型；随后发 `merge_ready`。
3. 自测要求：先在旧实现上跑新增测试确认变红（§8.4 写入式验证），再跑全套 `testDebugUnitTest`；不跑签名构建（协调者 / 评审合并后做）。
4. 有阻塞 / 越界 / 假设被推翻 → 向协调者（Codex 设计者会话）`escalation`，不自行改合同。
