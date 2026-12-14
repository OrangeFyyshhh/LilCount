# reader-view · 书架 + 阅读页（C 块）

> 基线 0.39.1（`versionCode 41` / `versionName 0.39.1`）。本轮只出设计，不写生产代码；版本号不动（`AGENTS.md` §2.5）。
> 父契约 `docs/agent/split/20261214-reader.md`：本 spec 是 **C 块**，只消费 §2 的 `BookDoc`，不改它。
> 兄弟 spec：`design/reader-nav/spec.md`（A 块，5 格导航与 `#p-shelf` 容器 / `renderShelf()` 接线）、
> `design/reader-parse/spec.md`（B 块，原生解析与桥面；本 worktree 未见该文件，桥面以 §2.3 的 2026-12-14 冻结表为准）。
> 预览 `design/reader-view/mock/index.html`（可直接打开）；截图 `design/reader-view/shots/`（gitignored）。

## 0. 硬约束

1. 基准 390×844；360 宽不横向滚动、不裁切；`--safe-t` / `--safe-b` 由 `#reader` 与页脚各自吃。
2. 深浅双套：沿用 `html[data-scheme]`，手动切换与 `prefers-color-scheme` 同源；**零新增十六进制色值、零新增 token**。
3. 素纸风：无圆角、无投影、1px 细线；动效 160–320ms、曲线 `--spring`；列表不做逐条入场动画。
4. 零新依赖：不加字体文件、图标库、框架、解析库；图标进 `I` 表（线性 24 网格）。
5. 阅读页所有样式以 `#reader` / `.rd-*` 作用域收口，**不含任何全局元素选择器**，不污染既有页面。
6. 不动 `S` / `save()` / `lilcount.v1` / `migrateKey()` / 导入导出结构；进度只写**新键** `lilcount.reader`（§3.8）。
7. 不动 `TAB_ORDER` / `pages` / `cellOf()` / `place()` / `mountTabWheel()` 手势（A 块所有）。
8. 脱敏：示例书名一律虚构；不写本机路径、用户名、keystore、设备信息。

## 1. 入口与页面

| 项 | 内容 |
|---|---|
| 入口 | 底部第 5 格 `data-tab="shelf"`「书架」（A 块已定，图标/几何/动效归 A） |
| 书架页 | `#p-shelf`（`.page`），页内结构由本 spec 定义，`renderShelf()` 由本 spec 定义函数体 |
| 阅读页 | **全屏层** `#reader`：`position:fixed;inset:0;z-index:45`，`display:none` ↔ `.on` 时 `flex`（带 `rdIn` 入场） |
| 层级 | `45` = 压住 `.tabbar`(40)、被 `.backdrop`(50)/`.sheet`(51)/`.toast`(70) 压住——更新弹层仍能盖在阅读页上 |
| 返回键 | `__back()` 顺序：`sheetOpen`（目录）→ `R.open`（阅读页）→ 非账本回账本 → 退出。**不新增 history 条目** |
| 快捷方式 | `open=ledger` 冷启动走 `resetView()`；`resetView()` 增 1 行先关阅读页（§8） |
| 切 tab | 阅读页开着时点底部任意 tab：`switchTab()` 先 `rdClose()` 再切页，不留悬空全屏层 |

**为什么全屏层而不是弹层**（Q1 定稿）：`.sheet` 是 `max-height:92vh` + `translateY` 弹簧 + 背景遮罩，
长文滚动时遮罩内滚动、底部 8vh 露白、下拉还会触发弹层手势语境；全屏层 `inset:0` + 自带滚动容器滚动手感最好，
且完全不动既有 `.sheet` / `backdrop` / `history` 机制（目录弹层直接复用 `.sheet`）。

**Q2 定稿：滚动，不分页。** 分页要按字宽/行高/图片高度算断点，字号一改全部重算，出错面大一个量级；
滚动 + 章内偏移记忆已满足「完整功能」。
**Q3 定稿：不做第三种阅读底色。** 只有纸面 / 墨夜两套，走既有 token。
**Q4 定稿：书架不排序、不搜索。** 固定「最近阅读倒序，未读在后」，见 §3.1。

## 2. 结构

### 2.1 `index.html`：`#p-shelf`（替换 A 块的一行占位，A 的 `.large-title` 保留）

```html
<section class="page" id="p-shelf">
  <div class="large-title">书架</div>
  <button class="card-action" id="shelfAdd" type="button">
    <span class="ico" id="shelfAddIcon"></span>选文件<span class="chev">›</span>
  </button>
  <div class="listhead"><h2>最近在读</h2><em id="shelfCount"></em></div>
  <div id="shelfList">
    <div class="empty"><div class="glyph" id="shelfEmptyIcon"></div>
      <div class="empty-t">书架还是空的</div>
      <div>选一个 TXT 或 EPUB，只留在这台手机上</div></div>
  </div>
  <p class="hint" id="shelfHint" hidden>支持 TXT 与 EPUB。文件只留在这台手机上。</p>
</section>
```

`#shelfList` 的静态子节点 = 空态：无 JS 时、以及 JS 首帧之前都是这块（不闪空白）。
`renderShelf()` 每次重写 `#shelfList.innerHTML`（空态 / 列表二选一）与 `#shelfCount.textContent`。
`#shelfHint` 只在**有书**时显示（`hidden = n === 0`）：空态两行字已说明支持格式与本地留存，不再重复。

**有书时 `#shelfList` 的内容**（`renderShelf()` 生成；`{…}` 为取值位，非字面量）：

```html
<ul class="list">
  <li class="row shelf-row" data-id="{id}" role="button" tabindex="0">
    <div class="shelf-cover">{title 首字 | <img src="https://appassets.local/book/{id}/cover?w=240" alt="">}</div>
    <div class="txt">
      <div class="t1">{title}</div>
      <div class="t2">{author} · {37% | 未读}</div>
    </div>
    <span class="shelf-when">{今天 | 昨天 | 11月28日}</span>
  </li>
</ul>
```

封面：`book.cover` 非空时输出 `<img src="https://appassets.local/book/{id}/cover?w=240">`（`object-fit:cover`）；
`null` 时直接输出首字。`#shelfList` 上的**捕获型** `error` 监听把失败的 `<img>` 换成首字（替换整个 `.shelf-cover` 内容）。
URL 与正文图片同一虚拟源前缀（单数 `book`），**不拼 `file://`、不读 base64**。
书名首字取 `title.charAt(0)`；全角/emoji 不做特殊处理（`overflow:hidden` 兜底）。

### 2.2 `index.html`：`#reader`（放在 `#sheetUpdate` 之后、`.toast` 之前；`#sheetToc` 紧随其后）

```html
<div id="reader" aria-hidden="true">
  <div class="rd-bar">
    <button class="rd-btn" id="rdBack" type="button" aria-label="返回"></button>
    <div class="rd-title" id="rdTitle"></div>
    <button class="rd-btn" id="rdToc" type="button" aria-label="目录"></button>
    <button class="rd-btn" id="rdType" type="button" aria-label="字号"></button>
  </div>
  <div class="rd-body" id="rdBody" tabindex="0"></div>
  <div class="rd-foot">
    <div class="rd-line"><i id="rdPct"></i></div>
    <div class="rd-pos" id="rdPos"></div>
  </div>
</div>
```

`#rdBody` 由 JS 写入若干 `<div class="rd-seg">`（§3.4）；异常态写 `.rd-note` / `.rd-retry`（§4）。
`#rdBody` 的 `tabindex="0"` 只为键盘滚动，不加键盘快捷键。

### 2.3 桥面（2026-12-14 协调者裁决冻结；C 只消费，不改名）

冻结源：`docs/agent/split/20261214-reader.md §2.1`。C 侧改动只有 4 处：`importBook` → `pickBook`、
`__readerImport` → `__bookImported`、失败字段 `code` → `error`、成功字段 `book` → `doc`。

| 调用 | 形式 | 返回 | 负责 |
|---|---|---|---|
| 书架列表 | `nativeCall("listBooks")` | `string`：`BookDoc[]` 的 JSON；失败 `""` | B |
| 选书 | `nativeCall("pickBook")` | 立即 `"__ASYNC__"`（同 `checkUpdate` 约定），结果经下条回推 | B |
| 导入回推 | `window.__bookImported(json)` | `{"ok":true,"doc":BookDoc}` / `{"ok":false,"error":"…","message":"中文"}` | B 调 / C 接 |
| 导入进度 | `window.__bookProgress(json)` | 第一版 C 不接（不显示进度） | B |
| 删除 | `nativeCall("deleteBook", id)` | 第一版 C 不接（§3.10） | B |
| 正文 | `window.Native.readChapter(id, href, offset, limit)` | `string`：`{"start":N,"text":"<html>","images":[{"name","w","h"}],"chars":N}`；失败 `null` | B |
| 图片 / 封面 | `https://appassets.local/book/<id>/<name>` | 二进制（`shouldInterceptRequest` 虚拟源，**禁 `file://`**）；`name` = `cover` 或以 `res/` 开头 | B |

`readChapter` 口径（C 的块加载、进度、落位全按此推导）：

- `offset` / `limit` 单位是**源字符**，与 `BookDoc.chapters[].chars` 同口径（去标签后的文本节点字符数，连续空白折叠为 1）。
- 返回体必含 `start`（实际起点）与 `chars`（本次实际消费的源字符数）；切点落在标签中间允许向后吸附，但 `start + chars ≤ 本章 chars`。
- `limit` 由 B 夹在 `1–200,000`；`offset < 0` 或 ≥ 本章 `chars` → `{"start":0,"text":"","images":[],"chars":0}`。
- 失败（文件被移走、zip 损坏）→ `null`（不是 `""`）；C 把 `null` / `""` / 解析异常都当失败。
- `text` 是**已净化**的 HTML 片段（白名单标签；`<script>/<style>/on*>` 已去；图片 URL 已改写）；C 整块 `innerHTML`，**不再 `esc()`**。
- C 用 `[start, start+chars)` 判重与前进，不靠 `text.length` 推断；`images` 第一版不消费（不预留高度）。

### 2.4 `index.html`：目录弹层（复用 `.sheet`，紧随 `#reader`，在 `.toast` 之前）

```html
<div class="sheet" id="sheetToc">
  <div class="grabber"></div>
  <h2>目录</h2>
  <p class="sub" id="tocSub"></p>
  <div id="tocList"></div>
  <button class="btn btn-secondary" id="tocClose" style="margin-top:12px">关闭</button>
</div>
```

`#tocList` 内容：`<ul class="list">` + 每章 `<li class="row toc-item" data-ch="{i}">`
（`.txt > .t1` = 章名，`.t2` = `{12,345 字}`，当前章再拼 ` · 当前`）。**一次 `innerHTML` 拼完**，不逐条 createElement。

### 2.5 新增 class / id 清单（本 spec 之后不再新增）

`#shelfAdd #shelfAddIcon #shelfCount #shelfList #shelfEmptyIcon #shelfHint`、`.shelf-row .shelf-when .shelf-cover .empty-t`；
`#reader #rdBack #rdTitle #rdToc #rdType #rdBody #rdPct #rdPos`、
`.rd-bar .rd-btn .rd-title .rd-body .rd-foot .rd-line .rd-pos .rd-seg .rd-note .rd-retry`；
`#sheetToc #tocSub #tocList #tocClose`、`.toc-item`。

## 3. 交互与状态

### 3.1 书架渲染

`renderShelf()`：`JSON.parse(nativeCall("listBooks"))` → 过滤 `id && title && chapters.length` → 排序
`pos[id].at` 降序、无 `pos` 的保持原生顺序排在后面 → 0 本写空态、`n` 本写列表、`#shelfCount` 写 `n 本`/空串。
`listBooks()` 返回 `""` 或解析失败 → `#shelfList` 写 `<ul class="list"><li class="row-empty">书架读不出来，退出重进试试</li></ul>`（不弹 toast）。
行点击（`click` + `keydown` Enter/Space，`data-id` 取 id）→ `rdOpen(book)`；`haptic(6)`。

### 3.2 选文件（导入）

点 `#shelfAdd` → `haptic(6)`；`nativeCall("pickBook")` 返回 `"__ASYNC__"` 就进入进行中态：
`#shelfAdd.disabled = true`、文案改成 `正在导入…`（`#shelfAdd` 的第一个文本节点替换，图标与箭头不动）。
`window.__bookImported(json)` 回来时 `JSON.parse` 并统一收尾（成功/失败/取消都复原按钮）：
`ok && doc` → `toast("已加入书架")` + `renderShelf()`；`error === "cancelled"` → 静默；其余失败 `message` 非空才 `toast(message)`
（B 已给中文，C 不把 `error` 映射成文案）。`pickBook` 未返回 `"__ASYNC__"`（桥没起来）→ 不进进行中态 + `toast("选文件没打开，再试一次")`。
**失败不产生半本书**：只有 `ok:true` 才进书架，因此书架里不存在「读不了的书」这种状态。

### 3.3 打开阅读页

`rdOpen(book)`：`pos[id]` 有值且 `ch` 在范围内就用它，否则 `ch=0, off=0`；然后
`R = {book, ch, off, chars: book.chapters[ch].chars, blocks: [], busy: false, open: true}`。
`#reader.classList.add("on")`、`aria-hidden="false"`、`#rdTitle` = 当前章名、`rdApplyType()`、`rdLoad()` 后
`requestAnimationFrame` 里按 `off` 落位；`#rdBody.scrollTop = 0` 先归零。

页脚进度（`#rdPos` / `#rdPct`）的唯一公式：`overall = (ch + min(1, off / chars)) / chapters.length`，
`#rdPct.style.width = round(overall × 100) + "%"`，文字 `第 {ch+1} / {n} 章 · {round(overall×100)}%`；
`chars = 0` 时按 `off = 0` 计。刷新点：`rdLoad` 完成后、滚动采样后、`rdGoto` 后。滚动中**每帧只改一次** CSS 变量/宽度，不重排文字。

### 3.4 正文分段（固定长度分块 + 双向补块，块数有上限）

- `RD_SEG = 12000` 源字符/块（≈ 18px 字号下 20 屏，远低于 B 的 `limit` 上限 200,000）；一次直调 `window.Native.readChapter(id, href, at, RD_SEG)` 并 `JSON.parse`。
- `R.blocks` = 已加载块数组（按 `start` 升序），每项 `{start, chars, el}`；`el` 是 `<div class="rd-seg" data-start="{start}" data-chars="{chars}">`，包住 `text`。
  块与块**紧邻**（后一块的 `start` = 前一块的 `start + chars`），所以正文连续、无缝。
- 打开（恢复进度）：`at = floor(off / RD_SEG) * RD_SEG`，**只取这一块**，不循环回溯；
  落位 `scrollTop = max(0, el.offsetTop − pad + (off − start) / chars × el.offsetHeight)`（一次读高度）。
  `.rd-body` 必须是 `position:relative`（`offsetTop` 与 `scrollTop` 才同源）；`pad` 是 `.rd-body` 的
  `padding-top`（从 `getComputedStyle` 读一次并缓存，不在 scroll 回调里读），
  减掉它才能让 `off = 0` 落在 `scrollTop === 0`（§7.16）。S4b 裁决：字面口径（不减 `pad`）会把 §7.16 打红，不采用。
- 向下补：`scroll` 里判断「距底 < 1200px 且 `!R.busy` 且最后一块终点 < 章长」→ `rAF` 里 `at = 最后一块终点`。
- 向上补：`scrollTop < 600` 且第一块 `start > 0` → `at = max(0, first.start − RD_SEG)`，
  前插后按 `新 scrollHeight − 旧 scrollHeight` 补偿 `scrollTop`（一次测量）。
- 内存上限：块数 > 6 时丢弃离视口最远的一块（向下翻就丢最上面的），同样按高度差补偿 `scrollTop`；
  单章常驻 ≤ 72k 源字符，切章整组丢弃。**空响应判定 = `chars <= 0` 且 `text` 为空且 `images` 为空，三者皆空才算空**
  （S4b 裁决：纯图片章 `chars` 恒为 0 但有 `<img>`，不能当空章）；补块遇到空响应立即停（防 B 端 bug 死循环）；
  返回 `null` / `""` / 解析异常 → `.rd-retry`（§6）。
  这里的 `text` 按**字面**判（`""` 才算空）：只有空标签的章（`<p></p>`）`text` 非空、`chars === 0`、`images` 为空，
  页面显示空白而不是 `.rd-note`。极罕见，按 nit 保留现状，不为它加「剥标签看可见文本」的逻辑。
  - **块与块必须紧邻（S4b 裁决）**：B 只保证 `start <= offset`（切点落在块级边界上），所以补块拿到的尾部可能与已有块重叠。
    向上补：按源字符把 `text` 裁到「已有首块的 `start`」再插（裁剪口径与 B 的 `walk()/step()` 一致：
    `<…>` 不计数、`&…;` 算 1、代理对算 1，截断点只在标签外）；整块落在首块区间内则丢弃。
    向下补：`res.start < at`（回退）时丢弃，不重复追加。
- `scroll` 回调只做常数判断；`at` 的计算与写 DOM 全在 `rAF` / 去抖里。热路径不查 DOM、不做布局读取。
- **空章判定**：只有「本章第一块（`at=0`）返回 `{start:0,text:"",images:[],chars:0}`」才显示 `.rd-note`；
  后续补块遇到空只停止追加，不把已有正文替换成空态。

### 3.5 EPUB 排版与图片

正文 HTML 由 B 净化后给。C 只写**不触碰白名单属性**的样式（`#reader` 作用域）：
正文 `color:var(--label)` / `font-family:var(--serif)` / `font-size:var(--rd-fs)` / `line-height:1.75`；
`img{max-width:100%;height:auto;display:block}`；`blockquote{border-left:1px solid var(--sep)}`；
`hr{border:0;border-top:1px solid var(--sep)}`；`pre{overflow-x:auto;font-family:var(--sans)}`。
B 保留 12 个白名单内联属性（`font-style font-weight text-align text-indent text-decoration list-style-type margin-top margin-bottom margin-left margin-right padding-left break-before break-after`），
C **一律不声明、不覆盖**它们（段间距 / 首行缩进 / 对齐 / 列表符号随 B 的内联值或浏览器默认）；
C 只保证 `img` 不溢出容器、正文 token 不被覆盖（B 净化时丢掉 `color/background/font-family/line-height` 等非白名单属性）。
`ruby/rt`、表格 B 保留，C 不写样式、走浏览器默认；外链 CSS 与 `<style>` 块 B 整段丢弃（两侧一致）。
图片 URL 由 B 改写成虚拟源 `https://appassets.local/book/<id>/<name>`；C 不拼 `file://`、不读 base64。

### 3.6 字号

4 档：`16 / 18 / 20 / 22`px，默认 `18`；行高固定 `1.75`，左右边距 `20px`（360 宽 `18px`）；段间距 / 首行缩进随 B 的内联值，C 不声明。
点 `#rdType` → 下一档（22 后回 16）→ `rdApplyType()`：只写 `#reader.style.setProperty("--rd-fs", px)` + `toast("字号 18")`，
**不重渲染、不重取正文**；`scrollTop` 因重排会有小幅偏移，接受（不回写进度，等 600ms 去抖后自然采样）。
不做字体切换（只用 `--serif` 正文 / `--sans` 界面，不引字体文件）。

### 3.7 目录

`#rdToc` → `rdRenderToc()` + `openSheet("sheetToc")`（复用既有 backdrop / history：返回键先关它）。
`#tocSub.textContent` = `共 {chapters.length} 章`（文案表里的 `共 12 章` 是 12 章书的实例）；行点击 → `rdGoto(ch)`
（先存当前位置，再换章、`off=0`、`blocks=[]`）→ `dismiss()`；当前章 `li` 加 `.on`。
>500 章：单次 `innerHTML` 拼串 + `.toc-item{content-visibility:auto;contain-intrinsic-size:auto 44px}`（不支持的 WebView 退化为普通渲染，不报错）。
不做目录搜索、不做层级缩进（一律平铺，B 的 `title` 原样输出）。

### 3.8 进度记忆

- 新键 `lilcount.reader`，结构 `{ v:1, type:1, pos:{ "<bookId>": { ch:2, off:12345, at:1712345678901 } } }`；
  `type` 是字号档下标（0–3），`at` 是最近阅读时间（书架排序与「今天/昨天」用它）。
- 粒度：章索引 + 章内源字符偏移（§3.4 的块内比例采样）。
- 保存时机：滚动停 600ms 去抖、`rdGoto` / `rdClose`、`document.visibilitychange` 转隐藏、`pagehide`、字号变更后。
  写入用 `try{}catch` 包住；**不写正文、不写 `lilcount.v1`**。读失败按 `{}` 处理（不迁移、不删除）。
- 采样实现：`#rdBody` 内每块有 `data-start` / `data-chars`；用 `R.blocks` 里的块（不查 DOM）二分找「包含 `scrollTop + 16`」的块，
  `off = start + (scrollTop + pad − el.offsetTop) / el.offsetHeight × chars`，取整并夹在 `[start, start+chars]`；
  这里的 `pad` 与落位用的是同一个值（§3.4），不写死 `16`。
- `type` 与 `pos` 独立更新：`rdApplyType()` 只写 `type`，`rdSample()/rdSave()` 只写 `pos[book.id]`；
  两者都走 `rdStore()` 的「读一次 JSON → 改一个字段 → 写回」最短路径，不做整棵对象重建。
- 恢复：`off` 落位到**块内比例**，不逐字精确；同一套采样/恢复公式保证来回切不漂移。

### 3.9 性能红线

`scroll` 回调只做常数判断；所有测量与写 DOM 在 `rAF` 或去抖里。章节正文**不整本进内存**、**不进 localStorage**。
切 tab 离开书架不预取；`#reader` 关闭时 `#rdBody.innerHTML=""`（释放当前章）。

### 3.10 本版不做（逐条理由）

| 不做 | 理由 |
|---|---|
| 分页 / 翻页动画 | Q2：断点计算与字号联动出错面大，滚动已满足 |
| 第三种阅读底色（护眼/羊皮纸） | Q3：要新增色值需用户点头，与「最少代码」冲突 |
| 书架排序 / 搜索 / 分组 | Q4：书量是个位数，最近阅读倒序够用 |
| 删除书 / 清进度 / 长按菜单 | 导入失败不落盘，书架里不存在坏书；管理动作等用户提 |
| 上一章 / 下一章按钮与「章节末尾自动续章」 | 目录两跳内可达，省两个节点、两处边界与一条自动跳转规则 |
| 书签 / 划线 / 笔记 / 分享书摘 | 用户没要求，涉及新结构与新键 |
| 字体切换 / 行距滑杆 | 不引字体文件；行距固定 1.75 |
| 图片点击放大 / 双指缩放 | `user-scalable` 由壳控制，放大层是新交互 |
| 章内目录 / 目录搜索 / 层级缩进 | 平铺列表 + 单次拼接已够 |
| 预取下一章 / 全本缓存 | 与「不整本进内存」冲突，收益仅在翻章快几百 ms |
| 阅读时长 / 阅读统计 | 用户没要求，且要新键 |
| MOBI / PDF / DRM | 契约 §3.8 明确不做 |
| 横屏双栏 / 桌面宽屏版式 | 目标是手机竖屏；360 宽只保证不裁切 |
| 进度百分比常驻顶部 | 底部页脚已有，顶部只留章名 |

## 4. 文案（定稿）

| 位置 | 文案 |
|---|---|
| 书架页标题 | `书架` |
| 选文件按钮 | `选文件`；导入中 `正在导入…` |
| 列表小标题 | `最近在读` |
| 书架数量 | `4 本`；0 本时为空串 |
| 空态 | `书架还是空的` / `选一个 TXT 或 EPUB，只留在这台手机上` |
| 书架底部提示 | `支持 TXT 与 EPUB。文件只留在这台手机上。` |
| 行副标题 | `陈小满 · 37%`；未读 `陈小满 · 未读`；无作者 `未知作者` |
| 行右侧时间 | `今天` / `昨天` / `11月28日`（沿用既有 `dayLabel()` 口径） |
| 书架读取失败 | `书架读不出来，退出重进试试` |
| 导入结果 toast | 成功 `已加入书架`；失败显示 B 的 `message` 原文（`error` 只用于识别 `cancelled`，不映射文案）；`error="cancelled"` 或 `message` 为空不弹；桥未就绪 `选文件没打开，再试一次` |
| 阅读页标题 | 当前章名；章名为空时 `第 3 章`（章序号从 1 起） |
| 页脚进度 | `第 3 / 12 章 · 37%`；章数未知时不出现（`listBooks` 已过滤无章节书，故恒有值） |
| 字号 toast | `字号 20` |
| 目录标题 / 副标题 | `目录` / `共 12 章` |
| 目录行副标题 | `12,345 字`；当前章 `12,345 字 · 当前` |
| 目录底按钮 | `关闭` |
| 空章 | `这一章是空的` |
| 章节读取失败 | `这一章读不出来，点这里重试` |
| 图片加载失败 | `图片加载失败`（`img` 的 `alt`，图框保留） |

数字格式：字数与章数用千分位（`12,345`），百分比四舍五入取整并夹在 `0–100`，`¥` 与本轮无关。

## 5. 视觉（只引用既有 token）

| 用途 | token |
|---|---|
| 页面 / 阅读底色 | `--bg` |
| 封面占位底、当前章行底 | `--bg-elev2` |
| 按压反馈 | `--bg-elev3` |
| 正文 | `--label` |
| 章名 / 按钮 / 副标题 | `--label2` |
| 时间、字数、页脚、提示 | `--label3` |
| 所有 1px 线（工具条上下沿、目录行、进度槽、引用左线、`hr`） | `--sep` |
| 正文与书名字体 | `--serif` |
| 界面/按钮/提示字体 | `--sans` |
| 弹簧曲线 | `--spring` |
| 安全区 | `--safe-t` / `--safe-b` |

**无「新增 token」节**：本 spec 不引入任何新色值、圆角、字体或依赖。`--rd-fs` 只是字号档位的运行值（16/18/20/22），不是调色板 token。

几何与字号（均为既有体系内的数值，不是新色值）：

- 阅读工具条高 `46px`，按钮命中 `34×34`，标题单行省略；页脚：1px 进度槽 + `10px` 进度文字，内边距 `8px 20px`。
- 正文：`16/18/20/22px` × 行高 `1.75`，左右 `20px`（≤380 宽 `18px`），上下 `16px / 28px`；段间距与首行缩进随 B 的内联 `margin-*` / `text-indent`。
- 封面 `44×60`，`object-fit:cover`，1px `--sep` 描边，无圆角；行高约 `84px`。
- 进度槽：底 `--sep` 1px，进度 `--label2` 1px，宽度 `transition:width .16s linear`（160ms，符合 160–320ms）。
- 阅读层入场：`#reader.on{display:flex;animation:rdIn .16s var(--spring)}` + `@keyframes rdIn{from{opacity:0}to{opacity:1}}`，
  与既有 `.page.active{animation:pageIn}` 同一写法（`display:none→flex` 同时切时 `transition` 不会触发，必须用 keyframes）。
  退出**不做动画**，直接 `display:none`——长文淡出会让手指停在半透明层上，且省一条定时器。
- 深色下正文 `--label`，对比度与既有 `#p-me` 列表一致；不使用纯白。

## 6. 空态 / 异常 / 边缘

| 情形 | 显示 |
|---|---|
| 书架零数据 | 空态块（glyph + 两行字），无 toast、无报错色、无按钮（入口在上面的 `.card-action`） |
| 选书取消（B 回 `error:"cancelled"`） | 什么都不显示，按钮复原 |
| 选书失败：非 TXT/EPUB | `toast(message)`（B 已给中文），书架保持不变 |
| 选书失败：复制/读取失败 | `toast(message)`（B 已给中文），书架保持不变 |
| 解析失败（损坏 / 加密 / 编码不可识别） | `toast(message)`（B 已给中文），**不落盘**，书架保持不变 |
| `listBooks()` 失败 | `书架读不出来，退出重进试试`（`.row-empty`），不弹 toast |
| 章节为空 | `.rd-note`「这一章是空的」，页脚仍显示 `第 3 / 12 章 · 0%` |
| 章节读取失败（`null` / `""` / 解析异常） | `.rd-retry` 块（整块可点 = 重试当前段），页脚保留 |
| 无图片 | 正文照常，无占位、无留白 |
| 图片加载失败 | 保留 `44px` 最小高度的 `1px --sep` 空框 + `alt="图片加载失败"` 文字 |
| 封面加载失败 | `44×60` 框内显示书名首字（捕获型 `error` 监听） |
| 超长书名 | 书架 `.t1` 单行省略；阅读页 `.rd-title` 单行省略；目录 `.t1` 单行省略 |
| 超长章节（>50 万字） | 分段加载，首屏只插 1 段；页脚百分比按 `off/chars` 夹到 100 |
| 超长目录（>500 章） | 单次拼接 + `content-visibility:auto`；滚动不卡 |
| 360 宽 | 正文左右 18px，工具条按钮 30px，标题仍单行省略；`scrollWidth === clientWidth` |
| 刘海 / 挖孔 | `#reader` 顶部 `padding-top:var(--safe-t)`，页脚 `padding-bottom:calc(10px + var(--safe-b))` |
| 后台 / 回前台 | `visibilitychange` 隐藏时存一次进度；回前台不自动重新取正文 |
| 字号到 16 / 22 | `#rdType` 不置灰，循环下一档；不出现横向滚动 |
| 阅读中收到更新弹层 | `.sheet`(51) 盖在 `#reader`(45) 上，返回键先关弹层再关阅读页 |

## 7. 验收标准（可判真假）

1. 0 本书时 `#p-shelf` 显示空态块（glyph + `书架还是空的`），不显示 `.row`、不显示 `toast`。
2. `listBooks()` 返回 4 本时 `#shelfList` 有 4 个 `.row.shelf-row`，`#shelfCount` 文本为 `4 本`。
3. 4 本书按 `pos[id].at` 降序；无 `pos` 的书排在有 `pos` 的书之后。
4. 点击任一行 → `#reader` 有 `.on` 且 `aria-hidden="false"`，`#rdTitle` 等于该章章名。
5. 阅读页打开时按 Android 返回键：第 1 次关闭阅读页且 `#reader` 回到 `display:none`，**不**离开当前 tab。
6. 阅读页 + 目录同时开时，返回键第 1 次只关目录（`#sheetToc` 无 `.on`），`#reader` 仍 `.on`。
7. 打开一本书时 `readChapter` 恰好调用 **1** 次（不循环回溯），首帧 `#rdBody` 内 `.rd-seg` 数量为 1，且其 `data-start <= off`。
- 8. 滚到距底 <1200px 时向下补 1 块；补完 `#rdBody` 的 `scrollTop` 与补前相同（差值 ≤ 2px）。
- 8b. 从块 3 滚回顶（`scrollTop < 600`）时向上补 1 块，补完视口内文字与补前一致（`scrollTop` 变化 ≈ 新块高度，不跳字）。
- 8c. 同一章连续向下翻 7 块后，`#rdBody` 内 `.rd-seg` 数量 ≤ 6；`scrollTop` 不跳。
9. 章节 `chars` 为 0 **且** `text` 为空 **且** `images` 为空时 `#rdBody` 出现 `.rd-note`，文案为 `这一章是空的`；
   纯图片章（`chars === 0` 但 `text` 含 `<img>`）必须正常插块，页脚不出现「这一章是空的」。
   **章尾零文本块必须可达（S4d 裁决）**：B 侧把「切点之后只剩零文本块」并入上一块（见 `reader-parse/spec.md` §3.9），
   所以「首块 `chars === R.chars` 且正文之后还有图片」时，图片就在首块里，`#rdBody` 必须有该 `<img>`——
   不能因为「没有下一次补块」而丢图。
10. `readChapter` 返回 `null`（或 `""` / 解析异常）时 `#rdBody` 出现 `.rd-retry`，点击后重新发起同一段请求（调用次数 +1）。
11. `readChapter` 返回的 `text` 里 `<blockquote>` 保留左侧 1px `--sep` 竖线、`img` 宽度不超过容器；`<p style="text-indent:2em">` 的内联 `text-indent` 原样生效（C 样式表不声明该属性）。
12. `img` 的 `src` 以 `https://appassets.local/book/` 开头，页面内不存在 `file://`。
13. 点 `#rdType`：`--rd-fs` 依次为 `18 → 20 → 22 → 16 → 18`，`toast` 分别为 `字号 20 / 22 / 16 / 18`，`readChapter` 调用次数不变。
14. 字号切换后 `#rdBody` 的 `scrollWidth === clientWidth`（390 与 360 两档）。
15. 目录打开时 `#tocList` 的 `.toc-item` 数 = `chapters.length`，当前章恰好 1 个 `.on`。
16. 点目录第 `i+1` 行 → `#rdTitle` 等于该行 `.t1` 去掉 `第 {i} 章 · ` 前缀后的章名、`scrollTop === 0`、`#sheetToc` 无 `.on`。
17. 滚动停 600ms 后 `localStorage["lilcount.reader"].pos[id].off` 与滚动前的值不同（向下滚则增大）；`localStorage["lilcount.v1"]` 字符串与操作前逐字相同；`lilcount.v1` 内不存在 `books` / `pos` 字段。
18. 退出阅读页再点同一本书：`#rdBody.scrollTop` 与退出前沿用同一比例（误差 ≤ 1 屏）。
19. 导入中 `#shelfAdd.disabled === true` 且文本为 `正在导入…`；`__bookImported({"ok":false,"error":"not_epub","message":"只支持 TXT 与 EPUB"})` 后按钮复原、`toast` 为该 `message`、书架行数不变。
20. `__bookImported({"ok":true,"doc":…})` 后书架行数 +1、`toast` 为 `已加入书架`；`message` 为空的失败体只复原按钮、不弹 toast。
21. `index.html` 的十六进制色值数量与改动前相同；`#reader` 作用域内所有声明只引用 `var(--*)` 或既有数值。
22. 关闭阅读页后 `#rdBody.innerHTML === ""`（当前章内容不进常驻内存）。

## 8. 影响面

| 文件 | 位置 | 改动 |
|---|---|---|
| `app/assets/index.html` | `#p-shelf` 内部（A 的 `.large-title` 之后） | 按 §2.1 补 4 个节点 + 空态静态块 |
| `app/assets/index.html` | `<style>` 末尾（`@media (max-width:380px)` 之前/之内各一处） | 新增 `.shelf-*` / `.rd-*` / `.empty-t` / `.toc-item` 规则（§5） |
| `app/assets/index.html` | `#sheetUpdate` 之后、`.toast` 之前 | 新增 `#reader`、`#sheetToc`（§2.2 / §2.4） |
| `app/assets/app.js` | `I` 表 | **新增 3 个键**：`book`（书架/空态/选文件）、`toc`（目录）、`type`（字号）；线性 24 网格，内容见 §8.1 |
| `app/assets/app.js` | `window.__back()` | 在 `sheetOpen` 分支**之后**、`currentTab` 分支之前插入 `if (R.open) { rdClose(); return; }`（3 行） |
| `app/assets/app.js` | `switchTab()` / `resetView()` | 各自第一行插入 `if (R.open) rdClose();`（各 1 行；`switchTab` 在 `wheelCancelDrag()` 之后） |
| `app/assets/app.js` | 新代码段（放基金模块之前） | `R` 状态 + `RD_KEY / RD_SEG / RD_TYPES` 常量 + `rdStore` 读写 + `renderShelf` / `rdOpen` / `rdClose` / `rdLoad` / `rdGoto` / `rdRenderToc` / `rdApplyType` / `rdSample` / `rdSave` / `rdSeek` / `window.__bookImported` |
| `app/assets/app.js` | 事件绑定（既有 `$("rowShortcut")` 一带） | `#shelfAdd` 点击、`#shelfList` 委托点击、`#rdBack/#rdToc/#rdType`、`#rdBody` 的 `scroll` 与 `error`（捕获）委托、`#tocList` 委托、`#tocClose` |

### 8.1 新增图标（`I` 表，线性 24 网格，与既有 `stroke-width:1.7` 一致）

```js
book: '<path d="M5 4.5h5v15H5z"/><path d="M10.5 4.5h3v15h-3z"/><path d="M15.5 5.4l3.4.9-3.6 13.4-3.2-.9z"/>',
toc:  '<path d="M5 7h14M5 12h14M5 17h9"/>',
type: '<path d="M5 6.5V5h9v1.5M9.5 5v14M7.5 19h4"/><path d="M15 12h4M17 12v7"/>'
```

### 8.2 明确动 / 不动

| 对象 | 动? | 说明 |
|---|---|---|
| `S` | **不动** | 书架与进度都不进 `S` |
| `save()` | **不动** | 新键只走 `rdStore` 自己的读写 |
| `localStorage` 键 | **新增** `lilcount.reader` | `lilcount.v1` / `quotes` / `updateIgnored` 结构与读写不变；不新增迁移 |
| `I` 图标表 | **动（只增 3 键）** | 不删、不改既有键 |
| `TAB_ORDER` | **不动** | A 块已加 `"shelf"` |
| `pages` | **不动** | A 块已加 `shelf: $("p-shelf")` |
| `applyTab()` | **不动** | A 块已有 `if (name === "shelf") renderShelf();`，本 spec 只提供函数体 |
| `cellOf()` / `place()` / `mountTabWheel()` | **不动** | 手势与几何归 A |
| `openSheet()` / `dismiss()` / `closeSheets()` | **不动** | 目录直接复用 |
| `esc()` / `nativeCall()` / `haptic()` / `toast()` / `dayLabel()` / `money()` | **复用不改** | `text` 整块 `innerHTML`、不 `esc()`；只对书名/作者/章名/字数等动态字段 `esc()` |
| `.sheet` / `.backdrop` / `.tabbar` / 既有四页 | **不动** | 只新增 `z-index:45` 的 `#reader` |
| `AndroidManifest.xml` / `build.ps1` / `src/**` | **不动** | 解析与桥面归 B |

### 8.3 谁负责净化

两层：B 在原生侧净化 `text`（白名单标签与 12 个内联属性、去 `<script>/<style>/on*>`、图片 URL 改写、断链处理）；
C 插入时只把**动态字段**（章名、作者、书名、字数）过 `esc()`，`text` 本身视为已净化，整块 `innerHTML`，不再二次转义（二次转义会把 `<p>` 变文本）。
`text` 为空且 `chars===0` 是合法空响应（空章/越界），按 §3.4 判定；只有 `null` / `""` / 解析异常才是失败。
实现建议：插入前 `R.body.innerHTML = segHtml`（一次性），不给用户输入留任何拼接点。

## 9. 假设与未决问题

**假设**（错了就停手发消息）：

1. B 冻结的 `BookDoc` 与 split §2 逐字一致；`chapters` 至少 1 项、`chars` 是源字符数。
2. 桥面按 §2.3 冻结：`pickBook` / `listBooks` / `readChapter` / `__bookImported`；`start` / `chars` 必返、失败 `null`、单位源字符。再改名属新裁决，需协调者先改 split 再重派。
3. `listBooks()` 是同步、小体积（只读索引 JSON，不含正文），单次 < 16ms。
4. A 块按 `design/reader-nav/spec.md` 交付：`TAB_ORDER` 追加 `shelf`、`pages` 追加 `shelf`、`applyTab` 调 `renderShelf()`、`#p-shelf` 已有 `.large-title`。
5. 阅读层 `z-index:45` 与既有 40/50/51/70 不冲突（现有层级已在 `index.html` 固定）。
6. WebView 支持 `closest()` / `Element.hidden` / CSS 自定义属性（minSdk 24 的 WebView 均支持；本 spec 不用 `IntersectionObserver`）。

**未决问题**：无。Q1–Q4 与接缝（桥名、源字符口径、`/book/`、`innerHTML`、内联样式边界、封面）均已于 2026-12-14 裁决冻结，见 §2.3。
