# S1 设计 · R2 书架补齐 0.40 功能 + m11 多选删书（2026-12-18）

> 任务：`task_93e978667bed`（W1 书架）。需求源：`PROJECT.md §12.25` R2、`docs/agent/split/20261218-parity-fixes.md` W1。
> 事实源：0.40 `app/assets/app.js` 的 `renderShelf` / `dayLabel` / `rdPctOf`；`BookStore.listJson` / `BookParser`（`cover` 字段与 `books/<id>/res/cover`）。
> 本文是唯一实现依据；不重做视觉（不加色值/字号/圆角），不新增依赖。

## 0. 范围与硬约束

允许改动的文件：

- `app/src/com/orangefish/lilcount/ui/pages/BookshelfPage.kt`（主改动；可测的纯逻辑 helper 也放这个文件内，`internal` 供单测）
- `app/src/com/orangefish/lilcount/ui/Sidebar.kt`（**预期不需要改**：删书确认卡走全局 `ConfirmCenter`，不是 `Sidebar.confirmQueue`；确需改先 `escalation`）
- 新增 `app/src/test/java/com/orangefish/lilcount/S4BookshelfTest.kt`

禁止改动：`MainActivity.java`、`AgentScreen.kt`、`AgentUiState.kt`、`ConfirmCard.kt`、`CardRegistry.kt`、`Schema.kt` / `Migration.kt`、`T.kt`、`res/**`（含 `res/values*/tokens.xml`）、`app/assets/**`、`app/build.gradle.kts`、`AndroidManifest.xml` / 版本号 / 包名。不改 `book_progress` 表结构，不写 `book_progress`。

改动上限：`git diff --numstat` 新增 ≤ 350、删除 ≤ 120（含测试，不含 `design/`）；超了先 `escalation`。

## 1. 入口与页面

侧边栏 → 书架（`BookshelfPage`，`SidebarPageId.BOOKS`）：TopBar 返回 + 「书架」+ 右侧「导入」。页面骨架、四态、`T` token、行布局全部沿用现状。

## 2. R2-① 最近阅读排序 + 「最近阅读时间」

1. 每次 `load()` 只查**一次**进度表：`SELECT book_id, chapter, off, chars, at FROM book_progress`，得到 `Map<String, ShelfProgress>`。`store == null`、查询/解析异常 → 空表（不崩，退化为原顺序 / 0%）。
2. 排序（对照 0.40 `renderShelf`）：`at = progress[id]?.at`；`at > 0` 参与倒序；`at` 缺失或 `<= 0`（旧键导入 `ReaderProgress.importLegacy` 写的就是 `at=0`）一律视为 `-1`，排在所有 `at>0` 之后，且保持 `deps.listBooks()` 的原顺序；`at` 相同按原顺序（稳定）。即 `withIndex().sortedWith(compareByDescending<IndexedValue<JSONObject>> { atOf(...) }.thenBy { it.index })`。
3. 进度百分比公式不变（与现有 `progressOf` / 0.40 `rdPctOf` 同口径）：`n = chapters.length()`；`ch = p.chapter.coerceIn(0, n - 1)`；`chars = chapters[ch].chars`，当 `chars <= 0` 退回 `p.chars`；`f = if (chars > 0) (p.off.toFloat() / chars).coerceIn(0f, 1f) else 0f`；`Math.round((ch + f) / n * 100).coerceIn(0, 100)`。无进度 → 0。
4. 行副标题规则不变：有作者 `作者 · N%`，否则 `N 章 · N%`；`pct == 0` 写「未读」。
5. 行右侧显示最近阅读时间（0.40 `dayLabel`，review m1「行上没有最近阅读时间」）：`at > 0` 时在书名列之后、选择态勾选符之前加一段 `T.font.micro` / `T.color.ink3` 文本；`at <= 0` 不显示。规则：按本地时区日历日比较——同一天「今天」、前一天「昨天」、其余「M月D日」（`M`/`D` 不补零）。

## 3. R2-② 真实封面

- 判定（`book.json.cover` 为真）：`!doc.isNull("cover") && doc.optString("cover", "").isNotEmpty()`。注意 `org.json` 的 `optString` 对 `JSONObject.NULL` 会返回字符串 `"null"`，所以必须先 `isNull`；缺失 / `null` / 空串都算无封面。
- 文件：`File(context.filesDir, "books/<id>/res/cover")`；仅当 `id` 匹配 `^b[0-9a-f]{8,24}$` 且 `isFile` 时才读；不匹配一律不碰文件系统（防目录穿越）。
- 行封面区：把现有首字 `TextView` 换成一个同尺寸（`T.size.touch + T.space.m` 方形）的 `FrameLayout`：背景仍是 `rounded(surface2, radius.chip)`，`clipToOutline = true`；内含
  - 回退 `TextView`：书名首字，`T.font.title` / `T.color.ink2`，居中，默认可见；
  - `ImageView`：`MATCH_PARENT` + `CENTER_CROP`，初始 `GONE`；位图就绪后 `setImageBitmap` + `VISIBLE`（盖住首字），`contentDescription = null`（装饰，行本身已有书名）。
- 异步解码 + 内存缓存（不阻塞主线程，不新增依赖）：
  - 命中缓存 → 主线程同步 `setImageBitmap`；已标记失败或文件缺失 → 保持首字；
  - 未命中 → 后台线程用 `BitmapFactory` 解码（先 `inJustDecodeBounds` 量尺寸，`inSampleSize` 把长边降到约 240px，参照 0.40 `cover?w=240`；异常/失败 → null），完成后 `Handler(Looper.getMainLooper()).post` 回主线程写缓存与回填；
  - 同一 id 在途时复用一次解码（回调列表），不重复起线程；成功后缓存（进程内、`load()` 重建行及页面重开后仍命中；上限约 24 条，淘汰 eldest 即可，**不 recycle** 仍可能被显示的位图）；失败标记后不重复解码；
  - 页面重载后行会重建：在途解码完成时回调更新最新 ImageView（回调列表），缓存命中的直接同步显示；
  - 暴露测试可调用的重置入口（如 `clear()`）。

## 4. R2-③ 章节预览

- `openDetail` 中点击章节且阅读器开关关闭时：仍调 `deps.readChapter(id, href, 0, 1200)`（参数不变）；`JSONObject(...).optString("text")` 是原生净化后的 HTML，改为 `Html.fromHtml(text, Html.FROM_HTML_MODE_LEGACY)` 赋给 `preview.text`（`CharSequence`）。
- `text` 为空或 JSON 解析失败 → 仍显示「这一章读不出来」。
- 预览 `TextView` 的字体、颜色、行距、内边距不变；阅读器开关打开时点击章节仍关弹层并 `onOpenReader(id, i)`。

## 5. R2-④ 对照 0.40 书架 / 阅读行为（核对该表，全部保留）

| 0.40 行为 | 现状（保留，不改语义） |
|---|---|
| 导入 | TopBar「导入」→ `deps.onPickBook()` |
| 空态 | 「书架还是空的」+「选一个 TXT 或 EPUB，只留在这台手机上」+「导入」 |
| 列表读取失败 | 「书架读不出来，退出重进试试」+ 重试 |
| 进度百分比 | `book_progress` 换算（§2.3）；`lilcount.reader` 旧键由 `ReaderProgress.importLegacy` 迁入（已有） |
| 打开书 | 点行 → 详情弹层（`章节数 · 作者` / 继续阅读（仅 pct>0）/ 前 30 章） |
| 继续阅读 | 弹层「继续阅读」→ `onOpenReader(id, -1)` |
| 章节点击 | 阅读器开关开 → `onOpenReader(id, i)`；关 → 预览（§4） |
| 删除 | 长按进入选择态 → 「删除」→ `book_delete` 确认卡（本任务改为分批，§6） |
| 多选 | 选择态：`已选 N 本` / 取消 / 删除 / 行尾 ✓○ / 点行切换 |
| 返回 | 弹层开 → `onBackFromSheet()` 先关弹层 |

不做视觉重做：不改行高、字号、间距、颜色、控件样式；不加新组件。

## 6. R2-⑤ / m11 多选删书超 3 本丢卡

**根因**：`CardRegistry.MAX_PENDING = 3`、`ConfirmCenter` 队列上限 `AgentUiState.CONFIRM_MAX = 3`；现在「删除」对 `selected` 逐本同步调 `deps.onRequestBookDelete`，第 4 本起直接 `E_TOOMANY` / 被 `ConfirmCenter` 丢弃。且一张卡刚被结算时，`CardRegistry` 已移除该卡而 `ConfirmCenter` 的当前弹层尚未关闭（`onResult` 先于 `setDone`），该瞬间 `ConfirmCenter` 仍占 1 格。

**方案（最小改动，只改 `BookshelfPage.kt`）**：本地队列 + 按待确认卡数节流。

- `DeletePump(cap = 2)`：`drain(pendingCount, request)` 当「队列非空 && `pendingCount() < cap`」时取队首调 `request(id, title)`；若调用后 `pendingCount()` 没增加（卡没建出来：如 `agent == null`、被别处占满拒绝）→ 该条留在队首并**停止本轮**（不丢、不空转）；否则出队继续循环。上限取 **2**（不是 3）：保证「刚结算仍占位的那张 + 在途 2 张」= 3，不触 `ConfirmCenter` 上限。
- 点击「删除」：按选择顺序 `enqueue(id to (titles[id] ?: ""))` → `selected.clear()` → `load()`（重画无选择态列表；`load()` 末尾自动 drain）。
- `load()` 末尾（有列表时）也调 `drain(...)`：`MainActivity.onConfirmResult` 对 accept / cancel 都会 `sidebar.onContentChanged()` → 当前页 `reload()` → `load()`，于是每张卡结算后自动续发下一张直到队列清空；accept 的已删书自然从新列表消失，cancel 的保留。确认/取消后的列表刷新沿用既有 `onContentChanged`，不新增回调、不改 `MainActivity`。
- 待确认卡数从 `deps.pendingCards()` 取（默认 `CardRegistry.pendingJson()`，形如 `{"cards":[...],"n":N}`）：读 `n`（没有则 `cards.length()`）；解析失败按 0（下一发没增加会自动停下留队首）。
- 离开书架页（pop）时未发出的队列随页面实例丢弃；已发出的卡仍可逐张确认（`ConfirmCenter` / `CardRegistry` 独立于页面）。

## 7. 可测契约（`BookshelfPage.kt` 内 `internal`，单测直接引用）

```kotlin
internal data class ShelfProgress(val chapter: Int, val off: Int, val chars: Int, val at: Long)

internal object ShelfLogic {
    fun sortBooks(books: List<JSONObject>, progress: Map<String, ShelfProgress>): List<JSONObject>
    fun atOf(p: ShelfProgress?): Long
    fun pct(chapters: JSONArray, p: ShelfProgress?): Int
    fun hasCover(doc: JSONObject): Boolean
    fun coverFile(filesDir: File, id: String): File?
    fun dayLabel(at: Long, now: Long): String
    fun preview(html: String): CharSequence
}

internal class DeletePump(private val cap: Int = 2) {
    fun pending(): Int
    fun enqueue(items: List<Pair<String, String>>)
    fun drain(pendingCount: () -> Int, request: (String, String) -> Unit)
}
```

封面异步加载对象命名可自定（建议 `ShelfCovers`），需主线程回调 `load(id, file, onResult)`（命中缓存同步回调、失败/缺失回调 null）+ `clear()`，供单测验证异步与缓存。

## 8. 假设

1. `BookStore.listJson` 的每本书 `book.json` 含 `cover` 字段（`"cover"` 或 `null`）；封面文件固定在 `filesDir/books/<id>/res/cover`（`BookParser.copyCover`）。
2. `book_progress` 表已有 `at` 列（`Schema.DDL_V3`，`ReaderScreen` 保存时写入）。
3. `deps.pendingCards()` 返回 `CardRegistry.pendingJson()`（`SidebarDeps` 默认值），能反映全部待确认卡数；`bookDeleteCard` 同步登记并同步推给 `ConfirmCenter`。
4. `Sidebar.onAgentConfirm` / `deps.onConfirmAgent` 当前不在删书路径上（确认卡走全局 `ConfirmCenter`），因此无需改 `Sidebar.kt`。
5. 书架页每次 `load()` 都重建行视图（现有结构），封面缓存需跨 `load()` / 页面重建复用。
6. 从阅读器返回书架页不会自动 `reload()`（`MainActivity` 阅读器关闭回调未调 `sidebar.onContentChanged()`；本任务不改 `MainActivity`）——见 §11。

## 9. 未决问题

无。发现假设不成立或需求矛盾 → `escalation`，不擅自扩改。

## 10. 验收

逐条可判定：

1. **排序**：`listBooks()` 返回 B1/无进度、B2 at=100、B3 at=300、B4 at=0、B5/无进度 → 显示顺序 B3, B2, B1, B4, B5；同 `at` 保持原序。
2. **时间**：`at > 0` 的行右侧出现 今天 / 昨天 / M月D日；`at <= 0` 不出现。
3. **进度**：公式与现状一致（0%、50%、100% 与 clamp 边界），副标题「作者 · N%」/「N 章 · N%」/「未读」不变。
4. **封面**：`cover` 为真且 `books/<id>/res/cover` 存在 → 异步解码显示（解码不在主线程；命中缓存不起线程）；`cover` 为 `null`/空、文件缺失、解码失败 → 首字；`id` 不合法 → 不访问文件。
5. **预览**：`deps.readChapter` 返回 `<p>你好<b>世界</b></p>` → 预览为富文本且不含 `<p>`/`<b>` 原文；空/失败 → 「这一章读不出来」；传参仍是 `(id, href, 0, 1200)`。
6. **0.40 功能**：§5 核对表逐项仍在。
7. **多选删书**：选 5 本点「删除」后任意时刻待确认卡 ≤ 2、在途 ≤ 2；每结算一张（accept 或 cancel）自动补发下一张，5 本各请求一次；`request` 未增加待确认数时该条留队首不丢；已删书消失、取消的书保留。
8. **边界**：`listBooks()` 非法 JSON / 空列表行为不变；`store == null` 或查询异常按无进度处理不崩。
9. **红线**：未改禁止文件；无新依赖；无新视觉值；§10.6 三条脱敏命令在本分支无输出。

自测命令与期望：

```powershell
.\gradlew.bat testDebugUnitTest --no-daemon   # 全绿（0 failed；222 + 新增用例）
node --check app/assets/app.js                # exit 0
git diff --numstat -- app/src                 # 新增 ≤350 / 删除 ≤120
git status --short                            # 只允许 §0 的文件
```

新增断言必须在旧代码上为红（编译失败也算红）：交回前用 `git stash` / 临时备份验证并贴原始输出；恢复后全绿。

## 11. 未做项 / 已知遗留

- 不改 `MainActivity.java`：从阅读器返回时书架页不会自动 `reload()`（排序 / 进度 / 时间在下一次 `load()` 才更新，见 §8.6）。是否做即时刷新由协调者交 W4 / 后续任务决定。
- 不重做视觉；不补 0.40 其它细节（如章节字数）；不动 `Sidebar.kt` 里已不在链路上的 `confirmQueue`。
- m1 之外的 minor 不在 W1 范围。
