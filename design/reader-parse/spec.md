# reader-parse · TXT / EPUB 原生解析（保留排版与图片）

> 基线 0.39.1（`versionCode 41` / `versionName 0.39.1`）。**本轮只出设计，不写生产代码**，版本号不动（`AGENTS.md` §2.5）。
> 父契约 `docs/agent/split/20261214-reader.md`，本 spec 是 **B 块**；接缝是 §2 的 `BookDoc`：B 冻结、C 消费，任一方不得加字段。
> 预览：`design/reader-parse/mock/index.html`（可切深浅色 / 390·360，可翻章、看解析产物与失败态）。

## 0. 硬约束

1. 零新依赖：只用 `java.util.zip.*`、`org.xmlpull.v1.XmlPullParser`、`java.nio.charset.*`、`android.graphics.BitmapFactory`。
2. 视觉只引用 `app/assets/index.html:13–38` 的既有 token；不新增十六进制色值；素纸无圆角无投影。
3. 零参桥方法只能 `nativeCall("x")`；`nativeCall` 只转发**一个**实参（`PROJECT.md` §10）。
4. 不碰 `S`/`save()`/`lilcount.*`/`migrateKey()`/导入导出/`TAB_ORDER`/`mountTabWheel()`/`I` 表。
5. 不改 `versionCode`/`versionName`/`package`；不新增权限；不碰 `/sdcard`。
6. 正文只落 `filesDir`，按章取用；不整本进 `localStorage` 或 JS 字符串。
7. 脱敏：文档/日志/文案不出现本机路径、用户名、keystore、Key、设备序列号。
8. 参考 epub.js 思路可以但不得复制代码；foliate/KOReader 只参考公开格式知识；不做 MOBI/AZW3；不做任何 DRM 解密。

## 1. 入口与页面

**B 不产出 UI**：书架、导入按钮、阅读页属 C。B 只提供 4 个桥方法与 2 个回推钩子。

| 项 | 内容 |
|---|---|
| 触发 | 书架「导入」→ `nativeCall("pickBook")`（零参，立即返回 `"__ASYNC__"`） |
| 系统面板 | `ACTION_OPEN_DOCUMENT` + `CATEGORY_OPENABLE`，`type="*/*"`，`EXTRA_MIME_TYPES` = `text/plain`、`application/epub+zip`、`application/zip`、`application/octet-stream` |
| 带后两个的理由 | 多数文件管理器把 `.epub` 报成 `application/zip` / `octet-stream`；只列前两个会让书在面板里灰掉 |
| 回执 | `onActivityResult(REQ_PICK_BOOK=4301)` → `startImport(uri)`；不持久化 URI 权限（当次读完） |
| 回推 | 进度 `window.__bookProgress(jsonString)`；结束 `window.__bookImported(jsonString)`（成功/失败/取消同一入口） |

```
pickBook() → "__ASYNC__"（C 进 importing）
  → 面板取消 ─────────────────────────→ __bookImported({"ok":false,"error":"cancelled"})
  → 选中 → 拷到 .in/（0–30%）→ 指纹（30%）→ 解析（30–92%）→ 写 book.json（92–100%）
          → __bookImported({"ok":true,"doc":{…},"reused":false})
  任一步失败 → finally 删临时目录 → __bookImported({"ok":false,"error":"…","message":"中文"})
```

- 当导入未结束时再次 `pickBook()` → 返回 `"__ERR__busy"`，不开第二次面板。
- 回推参数是 **JSON 字符串**（`evaluateJavascript` 里 `JSONObject.quote`），C 必须 `JSON.parse`。
- 当失败时 → 不写 `books/<id>/`；`.in/` 残留由下次导入或冷启动清掉。

## 2. 结构

### 2.1 冻结的 `BookDoc`（照抄父契约 §2，逐字）

```
BookDoc = {
  id: "b1",                    // 稳定 id（文件指纹派生）
  title: "书名",
  author: "作者或空串",
  fmt: "txt" | "epub",
  cover: null | "cover",       // EPUB 封面资源名；TXT 恒为 null
  chapters: [ { title: "第一章", href: "c1", chars: 12345 } ],
  totalChars: 123456
}
// 正文按章取用，不整本进内存：
//   Native.readChapter(id, href, offset, limit) -> { start, text, images: [ { name, w, h } ], chars }
```

| 字段 | 类型 | 判真假 |
|---|---|---|
| `id` | string | `^b[0-9a-f]{8,24}$`；同文件同 id；不透明 |
| `title` | string | 非空；EPUB 取 `dc:title`，缺失用源文件名去扩展名 |
| `author` | string | 可为 `""`；多个 `dc:creator` 只取首个 |
| `fmt` | string | 只能 `"txt"` / `"epub"` |
| `cover` | null/string | 只能 `null` 或字面量 `"cover"`；不存文件名/URL |
| `chapters` | array | 阅读顺序；`href` 匹配 `^c[1-9][0-9]{0,4}$`；`chars` 为 int ≥ 0 |
| `totalChars` | int | `=== Σ chapters[].chars` |

`readChapter` 的返回在父契约基础上**增补两个必填字段**（2026-12-14 协调者裁决，C 按此消费）：
`start`（实际起点，源字符）与 `chars`（本次消费的源字符数）。`text` 是**已净化的 HTML 片段**（非纯文本）；
`images[].name` 为书内相对名（`res/…`，**不含 `?w=` 等查询串**），`w`/`h` 为 **EXIF 转正后的显示尺寸**（与同一条 `img` 的 `width`/`height` 一致；未知 `0`）；失败返回 `null`。除 `start`/`chars` 外禁止增删字段。

### 2.2 落盘布局

```
filesDir/books/
  .in/<ts>.bin               导入临时文件
  <id>/
    book.json                BookDoc 原文（最后写，存在即完整）
    c1.html c2.html …        每章一个净化后片段（UTF-8）；TXT 也有
    c1.idx c2.idx …          每章的源字符→HTML 下标表（见 §3.9）；UTF-8
    res/<包内相对路径>         EPUB 图片原样
    res/cover                封面字节（仅 EPUB 且有封面）
    .t/<md5(name)>-<w>       按需缩放缓存（永不暴露为 URL）
```

- 当存正文时 → **按章一个文件**（单文件会让 `readChapter` 每次读整本，违反父契约性能红线）；同章配一个 `.idx` 侧表。
- 当存索引时 → 只有 `book.json`；不建库、不写 `SharedPreferences`、不进 `localStorage`。
- 当提交时 → 先写 `.in/<ts>/` 全部内容，再写 `book.json`，最后 `rename` 成 `<id>/`；目标已存在则丢弃临时目录。
- 当算 `id` 时 → `"b" + sha256(size ‖ 首 64KB ‖ 尾 64KB)` 取前 12 位小写 hex（`MessageDigest`）。
- 当抽封面时 → 只存 `res/cover`；书架请求 `?w=240`，阅读页按需取大图，不另存缩略图。

### 2.3 桥与回推

| 名字 | 实参 | 返回 | 线程 |
|---|---|---|---|
| `pickBook()` | **零参** | `"__ASYNC__"` / `"__ERR__busy"` | 立即返回，异步干活 |
| `listBooks()` | **零参** | `[BookDoc,…]`（空为 `[]`） | 桥线程，扫 `book.json` |
| `readChapter(id,href,offset,limit)` | 4 参 | `{"start":N,"text":"<html>","images":[…],"chars":N}` / `null` | 桥线程，读单章 |
| `deleteBook(id)` | 1 参 | `"ok"` / `"__ERR__badid"` / `"__ERR__io"` | 桥线程 |
| `window.__bookProgress(s)` | 1 参（JSON 字符串） | — | 主线程，≥200ms 节流 |
| `window.__bookImported(s)` | 1 参（JSON 字符串） | — | 主线程 |

`readChapter` 必须**直接调桥**：`window.Native.readChapter(id, href, offset, limit)`，不要走 `nativeCall`
（它只转发一个实参，`PROJECT.md` §10）。`pickBook` / `listBooks` 则必须走 `nativeCall`，且不带第二实参。
`deleteBook` 第一版 C **不接**，B 仍实现（§8.2）。

## 3. 交互与状态

### 3.1 导入状态机

`idle → picking → copying → parsing → committing → idle`；任何失败回 `idle`。原生只有 `volatile boolean importing`。进度：拷贝按字节 0–30，解析按 spine/行 30–92，提交 92–100；阶段切换或 ≥200ms 发一次，`pct=100` 必发。

### 3.2 选书入口

- 当面板返回文件时 → `openInputStream` 按 64KB 块拷到 `.in/<ts>.bin`，边拷边计数；`OpenableColumns.SIZE` 已知且超上限 → 不拷贝，直接 `too_large`。
- 当 `SIZE` 为 `-1` → 以流计数，超限即中断并删临时文件；**上限按扩展名取**（`.txt` = `MAX_TXT` 32MB，其余 = `MAX_EPUB` 80MB；S2 实测确认）；剩余空间 < `size × 2 + 32MB` → `nospace`，不开始拷贝。
- 当拷贝完成时 → 扩展名 `.epub`/`.txt` 定格式；不认识则嗅前 2 字节：`PK` → EPUB，否则 TXT。
- 当解析结束时 → `finally` 删 `.in/<ts>.bin`；冷启动或每次导入开始时删 `.in/*` 与无 `book.json` 的 `<id>/`。

### 3.3 大文件上限

| 格式 | 上限 | 超限文案 | 附加 |
|---|---|---|---|
| TXT | **32 MB** | 这本 TXT 超过 32 MB，暂不支持。 | 单行 2,000 字符；单章 100,000 字符 |
| EPUB | **80 MB** | 这本书超过 80 MB，暂不支持。 | 解压总量 ≤ 400 MB；单条目 ≤ 32 MB；条目 ≤ 10,000 |

- 当不在工作线程时 → `importBook` 断言 `Looper.myLooper() != Looper.getMainLooper()`，否则抛 `io`；总耗时 > 60s → `timeout` 并删临时目录。
- 当 `Σ entry.getSize() > 400MB` → `too_large`（防压缩炸弹）。

### 3.4 TXT 编码（顺序与回退）

1. 当以 `EF BB BF` / `FF FE` / `FE FF` 开头 → 分别按 UTF-8（跳 3）/ UTF-16LE（跳 2）/ UTF-16BE（跳 2）。
4. 当无 BOM → 先做一遍**只校验不落盘**的严格 UTF-8 解码（`REPORT`）；遇非法序列 → 从头用 **GB18030** 重解（`REPLACE`），只判一次（32MB 多一遍约 0.3–0.6s）；GB18030 也抛异常 → `io`。
5. 当字节非法 → 替换 `U+FFFD`，不中断、不删行；行为 `\r\n`/`\r` → 统一 `\n`；去行尾空白、去文首 `U+FEFF`。
6. 当单行 > **2,000 字符** → 在最后的 `。！？；…` 处切（找不到硬切），每段独立 `<p>`。

### 3.5 TXT 章节切分

- 当某行 `trim` 后 ≤ 60 字符且匹配下式 → 标题，开新章（`CASE_INSENSITIVE | UNICODE_CASE`）：
  ```
  ^(?:第[0-9零一二三四五六七八九十百千万两]+[章节回卷集部篇]|Chapter\s+[0-9IVXLC]+|楔子|引子|序章|序言|前言|序|尾声|后记|番外)(?:[\s:：·\-—].{0,38})?$
  ```
  标题取 `trim` 原文，> 40 字符截断加 `…`。
- 当首个标题前有正文 → 单独成章「开篇」；全空白则丢。
- 当全无标题 → 每 **20,000 字符**在最近换行处切块，标题「第 N 部分」。
- 当标题章 > **100,000 字符** → 在最近块级闭合标签处切开，标题「原标题（续）」「原标题（续 2）」…
- 当标题匹配累计 > **2,000ms** → 停止正则（每 1,024 行查一次 `SystemClock.uptimeMillis()`），余下按 20,000 兜底。
  一旦停止匹配，**全书统一切 20,000（含超时点之前已识别的标题章）**——`limit` 是全局的，
  不按「超时点之前 / 之后」分别取值。方向是章节粒度变碎，不丢字、不改标题优先级（S4d 裁决，与 r2 评审一致）。
- 当计数时 → `chars` = 全部文本节点去标签后的字符数（连续空白折叠为 1）。

### 3.6 EPUB 解析步骤

用 **`ZipFile`** 不用 `ZipInputStream`：要随机回读 `container.xml → OPF → NCX → 各章 → 图片`，
顺序流会重复解压；文件已在 `filesDir`，`ZipFile` 可直接开。

1. 当 `mimetype` 缺失或内容（去空白/BOM）≠ `application/epub+zip` → `not_epub`。
2. 当存在 `META-INF/encryption.xml`（不论内容）→ 立即 `drm`；不解密、不试字体混淆。
3. 当 `META-INF/container.xml` 缺失或无 `rootfile@full-path` → `bad_zip`。
4. 当解析 OPF → 取首个 `dc:title`/`dc:creator`；`manifest` 建 `id → {href,media-type,properties}`；
   `spine` 按 `itemref` 顺序取 `idref`，跳过 `linear="no"`（全被跳过则不过滤）。
5. 当 `spine@toc` 指向 NCX → 递归 `navMap/navPoint` 成 `规范化href → navLabel`；
   当无 NCX 但 manifest 有 `properties~=nav` → 解析该 XHTML 的 `nav a@href` 与文本。
6. 当 `href` 带 `#frag` / `%xx` → 去 fragment、百分号解码后再比对；大小写不符用小写表回退。
7. 当解析章路径 → 相对 OPF 目录；不在 manifest 或不在包内 → 跳过。
8. 当 spine 项 `media-type` 非 `application/xhtml+xml`/`text/html` → 跳过（不把 SVG 当正文）。
9. 当定章标题 → NCX/nav → 首个 `h1`/`h2` 文本 → `title` 文本 → 「第 N 节」。
10. 当定封面 → EPUB2 `meta[name=cover]@content` 指向的 manifest 项；EPUB3 `properties~=cover-image`；
    都没有则 `null`。封面 > 8MB 或边长 > 8,192 → 不抽，`null`。
11. 当章写完 → `chars` 按净化后文本节点计；`totalChars` 最后求和。
12. 当任一 `ZipEntry` 抛 `ZipException`/`EOFException` → `bad_zip`，整本失败，不留半本。

### 3.7 排版与图片（保留什么、丢什么）

**标签白名单**：`p div br hr h1 h2 h3 h4 h5 h6 em i strong b u s del ins sub sup small span blockquote
ul ol li dl dt dd figure figcaption img a ruby rt rp table thead tbody tr td th caption`。

- 当标签不在白名单 → 保留子节点、丢标签；当属于 `script style iframe object embed form input button select textarea
  svg math video audio canvas noscript template link meta` → 连内容一起丢（`script` 文本不得出现在页面上）。
- **例外**：`head` / `title` 同样**连内容一起丢**（S2 实测踩到：`<head><title>一</title></head>` 会把「一」漏进正文）。
- 当有 `class`/`id`/`on*`/`data-*` → 全部丢弃；只保留 `href`（仅内部锚点）与 `img@src/alt/width/height`。
- 当内联 `style` → 只留 `font-style font-weight text-align text-indent text-decoration list-style-type
  margin-top margin-bottom margin-left margin-right padding-left break-before break-after`；
  值含 `url(`/`expression`/`@import`/`javascript`/`\`/`<`/`>` 或长度 > 120 → 整条声明丢弃。
- 当 `<style>` 块 / `<link rel=stylesheet>` / 外链 CSS → **整段丢弃**：没有 CSS 解析器与净化器，保留等于把 `@import`/`url(https://…)` 的联网与任意布局交给 WebView。
- 当声明是 `color`/`background*`/`position`/`float`/`width`/`height` → 丢弃；颜色只由 C 的 token 决定，否则深色主题黑底黑字。
- 当 `img@src` 能规范化为包内路径 → 改写为 `https://appassets.local/book/<id>/res/<路径>?w=1280`，补 `alt`（缺省「图片」）与 `width`/`height`（`inJustDecodeBounds`，未知写 `0`）。**基准是本章 XHTML 所在目录**（`img@src` 相对章文件解析，不是相对 OPF 目录；S2 实测确认）。**正文图必须带 `?w=1280`**：不带时 `shouldInterceptRequest` 拿不到 `w`，原图直出，`.t/` 永不生成（S3 真机实测）。
- 当写 `width`/`height` → 用 **EXIF 转正后**的显示尺寸：orientation 5–8 交换宽高。原始像素尺寸会让占位方向与显示方向相反，图片解码完成时整页跳动。
- 当尺寸未知（`inJustDecodeBounds` 取不到，如 SVG / WEBP / GIF / 损坏图）→ **`img` 不输出 `width`/`height` 属性**（`width="0" height="0"` 会被 Chromium 当成 0×0，永远不显示，也不会回退到内在尺寸）；`images[].w/h` 仍按 `0` 报。
- 当 `src` 是 `http(s)://`/`data:`/以 `/` 开头/规范化越界 → 丢该 `img`，不发任何网络请求。
- 当 C 渲染时 → 必须 `img{max-width:100%;height:auto}`；固定宽高只用于占位比例。
- 当 WebView 取图时 → **必须**经 `shouldInterceptRequest` 的 `https://appassets.local/book/...`，不能 `file://`。
- 当请求带 `?w=N`（默认 1280，夹 64–1280）且原图最长边 > N 或文件 > 512KB → 先按 EXIF orientation 1–8 转正/镜像，再 `inSampleSize` 采样到最长边 ≤ N，写 JPEG 82（有 alpha 用 PNG）进 `.t/`；失败/OOM 回退原文件。**输出像素必须已正立且不再带 orientation 元数据**，否则重编码会把竖拍图放倒（S3 真机实测）。`.t/` 缓存名必须含 orientation，旧版无后缀的错向缓存不得命中。
- 当原图无需缩放（最长边 ≤ N 且文件 ≤ 512KB）→ 直接回原文件：Chromium 自己尊重 EXIF，转正由浏览器完成。
- 当输出 `img` 时 → 加 `loading="lazy"` + 固定宽高占位（Q2），长章不会一次性解码全部图片。

### 3.8 资源名越界防护

- 当 `href` 含 `%xx` → 先解码一次；再去 `#…` 与 `?…`。
- 当以 `/` 开头、含盘符 `^[A-Za-z]:`、含 `\`、含 NUL/控制字符 → 拒绝。
- 当含 `..` → 按包根词法归并；仍以 `..` 开头或越出包根 → 拒绝；归并后仍在包内
  （如 `Text/../Images/a.png`）→ 允许（真实 EPUB 高频写法）。
- 当查 ZIP 条目 → 先精确，再小写表回退；都没有 → 视为缺资源，不猜。
- 当 `shouldInterceptRequest` 收到 `/book/<id>/<name>` → `id` 匹配 `^b[0-9a-f]{8,24}$`，`name` 只允许 `cover` 或以 `res/` 开头，`getCanonicalPath()` 必须仍在 `books/<id>/` 内；否则 404（`book.json`、`.t/`、`.` 开头一律 404）。
- 当判 MIME → 嗅前 12 字节：PNG/JPEG/GIF/RIFF…WEBP/SVG（`<svg` 或 `<?xml`）；否则 `application/octet-stream`。

### 3.9 `readChapter` 取用粒度（写死）

- `offset`/`limit` 单位是**源字符偏移**，与 `chapters[].chars` 同口径：去标签后的文本节点字符数，连续空白折叠为 1。
- 返回体固定 `{"start":N,"text":"<html>","images":[{"name":"…","w":N,"h":N}],"chars":N}`：
  `start` 是实际起点（源字符），`chars` 是本次实际消费的源字符数；**恒有 `start + chars ≤ 本章 chars`**。
- 当切点落在标签中间 → 向后吸附到标签结束（`>` 之后），`start` 如实回传吸附后的值（允许 `start ≥ offset`），不伪造请求值。
- 当 `limit` → 夹在 `1–200,000`；当 `offset < 0` 或 `≥ 本章 chars` →
  `{"start":0,"text":"","images":[],"chars":0}`（空章同此，不是 `null`）。
  **唯一例外**：`本章 chars == 0` 且 `offset == 0` 时继续往下读（S4b 裁决）——
  纯图片章 `chars` 恒为 0，`0 >= 0` 会让图片页永远读不出来；此时返回
  `{"start":0,"text":"<img …>","images":[…],"chars":0}`，`start + chars = 0 ≤ 0` 仍自洽。
  真·空章（HTML 为空）行为不变，仍是空对象。
- 当读失败（id/href 非法、文件缺失、IO、`.idx` 损坏）→ `null`（**不是** `""`），C 显示「这一章打不开了」。
- 当单章已 ≤ 100,000 → 常走 `offset=0, limit=200000` 一次取整章；C 按自己 ≤72k 源字符的常驻上限分块取，口径不变。
- 当 C 插入时 → 整块 `innerHTML`，**不得 `esc()`**（会把 `<p>` 变文本）；安全由原生 sanitizer 保证。

**实现代价（`.idx` sidecar）**：写 `cN.html` 时同写 `cN.idx`——每遇块级边界记一条 `{src, html}`（累计源字符数 / HTML 下标），
纯文本一行一条 `src\thtml`；**`src` 严格递增，同 `src` 只留第一条**（见 §3.9 的 S4c 裁决）。
体积取决于**块级边界密度**：TXT 逐行最密（约 1/8；S2 实测 96,756 字章 HTML 289,231 B / idx 38,974 B / 3,263 行），EPUB 较疏。

- 当 `readChapter` 收到请求 → 读 `cN.html` 与 `cN.idx`，在 `src` 上二分找**最后一个 `src ≤ offset` 的边界**，
  从它的 `html` 起切；当预算不足且该边界仍整块可达 → 少数一个边界，保证 `start ≤ offset`。
  再从 `html` 向后按标签边界累计源字符直到 `limit`，切在最近的块级边界（不足一个块则整块返回，允许略超 `limit`）。
- **`src` 必须严格递增（S4c 裁决）**：写入 `.idx` 时，**同一 `src` 只保留第一条**
  （`idx.get(idx.size()-1)[0] == src` 时不追加）。理由：零文本块（纯 `<img>` 段）不推进 `src`，
  与前一条同 `src`；若两条都留，`srcAt` / `slice` 的「最后一个 `src ≤ offset`」会取到**后一条**，
  前一条的 HTML 被整段跳过 → 静默丢图。
- **预算从 `offset` 计，不是从 `start` 计（S4c 裁决）**：`walk` 的预算是 `limit + (offset − start)`。
  理由：`start ≤ offset` 意味着 `start` 到 `offset` 之间已有 `offset − start` 个源字符属于本次请求；
  按 `limit` 计会让返回块停在 `offset` 之前，C 侧向上补块按「首块 start − RD_SEG」再取就够不到首块起点，
  留下**永久缺口**（实跑：首块 `[13000,25000)`、向上补 `[0,12500)`、缺口 500 字）。
  改后实跑首块 `[13000,36000)`、向上补 `[0,13000)`，紧邻。
- **切点之后若只剩零文本块，归入上一块（S4d 裁决）**：`walk()` 在 `count >= limit` 后只在下一个块级开标签处切；
  若切点之后到章尾**没有任何源字符**（`walk(body, end, 0)[1] == 0`，即只剩纯 `<img>` 段 / 空标签），
  则本次切片一直取到章尾（`end = -1`）。
  理由：章尾零文本块被排除在本次 `slice` 之外时，`start + chars` 已等于本章 `chars`，
  C 侧 `rdMore(true)` 因 `at >= R.chars` 不会再取，`offset == chapterChars` 又只回空对象 → 图片**永远读不到**。
  实跑（复刻 main 源码）：`13000字+img` / `6000+6000+img` / `12000+img` / `12000+img+img` 四例图片 0/1、0/2，
  修后全部 1/1、2/2 且拼接 == 整章；`chars` 不变，`start + chars` 仍等于本章 `chars`。
  **「图片后面还有正文」的章不受影响**（有后续正文时第二次取块会从图片块起点带回图片）。
- 当 **不得**在 `readChapter` 里重新解析整章 HTML（那是 O(章长) 的 DOM/正则重跑，正是父契约要避免的）。
- 当 `images` 组装时 → 只回本次 `text` 里真正出现的 `img`，顺序与出现顺序一致。
- 当 `.idx` 缺失（旧书）→ 退化：`start = offset`，从 HTML 开头扫到第一个块级边界后整体返回；只补一次 `.idx`，之后走快路径。

### 3.10 Q1–Q3 最终决定

- **Q1 = 不做样式开关**：只保留排版，不新增「纯文本模式」的 UI/状态/存储；开关会让 C 多一套 `localStorage` 设置与两倍验收面，违背「最少代码」。
- **Q2 = 做懒加载占位**：`<img loading="lazy" width height>` + C 的 `max-width:100%;height:auto`。
- **Q3 = 抽封面**：只抽到 `res/cover`，`cover:"cover"`；书架 `?w=240`、阅读页按需大图，不存第二份缩略图。

## 4. 文案

| `error` | `message`（逐字） |
|---|---|
| `cancelled` | （不展示，静默复位） |
| `too_large`（TXT） | 这本 TXT 超过 32 MB，暂不支持。 |
| `too_large`（EPUB） | 这本书超过 80 MB，暂不支持。 |
| `drm` | 这本书带版权保护（DRM），暂不支持。 |
| `not_epub` | 这个 EPUB 文件不完整（缺少 mimetype）。 |
| `bad_zip` | 这本书的压缩包已损坏。 |
| `nospace` | 手机空间不足，导入失败。 |
| `timeout` | 解析超时，请换一本或重试。 |
| `io` | 读取失败，请重试。 |
| 其余 | 解析失败，文件可能已损坏。 |

兜底（C 用，B 给口径）：无标题＝源文件名去扩展名、再空则「未命名」；TXT 无章节＝「第 N 部分」；
TXT 前置正文＝「开篇」；超长章＝「原标题（续）」「原标题（续 2）」；EPUB 无标题＝「第 N 节」；进度＝`第 X / Y 章`。

## 5. 视觉

**B 不产出任何颜色**：sanitizer 只留结构与 §3.7 的排版声明，颜色/字号/间距全部由 C 用既有 token 决定。

| 用途 | token |
|---|---|
| 页底 / 纸面 | `--bg` |
| 正文 | `--label`；图注/进度 `--label2` / `--label3` |
| 分隔线 / 图片描边 | `--sep` / `--hairline` |
| 正文族 | `--serif`；数字 `--serif` + `tabular-nums` |
| 动效 | `--spring`，160–320ms |

- 当渲染图片 → 圆角 0、投影 0，仅 1px `--hairline` 描边或留白；切深色只靠 `html[data-scheme]`，B 的输出不得残留颜色。
- mock 的色值逐字来自 `app/assets/index.html` 的 token 定义，不是新增色值。

## 6. 空态 / 异常 / 边缘

| 情况 | 行为 |
|---|---|
| 空 TXT（0 字节/全空白） | `io`，不留目录 |
| 空 EPUB（只有 mimetype） | 走「其余」文案，不留目录 |
| TXT 单行 5MB | 2,000 字符切段，再 100,000 切章（续） |
| 章节 XHTML 不良构 | 解析到失败处为止；一个文本节点都没拿到 → 去标签+转义+逐行 `<p>`，绝不把原文当 HTML 插 |
| EPUB 文件名大小写不一致 | 小写表回退 |
| `href` 带 `%20`/`#frag` | 解码 + 去 fragment 后匹配 |
| CSS 引远程图 / `img src="data:…"` | 整段 CSS 丢、不联网；`data:` 图丢 |
| 8000×8000 大图 | 供图缩到最长边 ≤1280；宽高仍写原尺寸给占位比例 |
| 图片 OOM | 回退原文件；再失败 404（`<img>` 显示 alt） |
| 重复导入同一文件 | `id` 相同 → 不重解析，`reused:true` |
| 导入中杀进程 | 冷启动清 `.in/*` 与无 `book.json` 的目录 |
| 存储写满 | `nospace`，删已写临时目录 |
| 桥未注入 / 返回 null | C 按「解析失败」降级；不改 `nativeCall` 的 catch |

## 7. 验收标准（可判真假）

1. 本文件 §1–§8 齐；§2.1 的 `BookDoc` 块与父契约 §2 逐字一致。
2. fixture 放 `.orca-outbox/reader-parse-fx/`（不入库）：`utf8bom.txt`、`utf16le.txt`、`gb18030.txt`、
   `noheading.txt`、`mini.epub`（2 章 + 1 图 + NCX）、`drm.epub`（含 `encryption.xml`）。
3. `mini.epub` → `fmt==="epub"`、`cover==="cover"`、`totalChars===Σchars`、`chapters.length===2`；
   `readChapter(id,"c1",0,200000)` 的 `text` 含 `<h1`/`<em`/`<figure`/`<img`，`images.length ≥ 1`，
   且 `start===0`、`chars===chapters[0].chars`。
4. `drm.epub` → `{"ok":false,"error":"drm"}`，`books/` 无新目录。
5. 32.1MB TXT → `too_large`，`books/.in/` 为空。
6. `readChapter` 收到 `href:"../../book.json"` → `null`；`/book/<id>/book.json` → 404；`/book/<id>/../x` → 404。
6a. 分块读取一致：同一章按 `limit=1000` 连续取到章尾，拼接后去标签文本 == 一次 `offset=0,limit=200000` 的文本；
    每次 `start+chars ≤ chapters[].chars`，用上次 `start+chars` 作下次 `offset` 时不丢字、不重字。
6b. `offset = chapters[].chars` 或为负 → `{"start":0,"text":"","images":[],"chars":0}`（不是 `null`）；
    `limit=0` / `limit=999999` → 分别按 1 / 200000 夹取。
6c. 纯图片章（`chapters[].chars === 0`）`readChapter(id,href,0,200000)` → `start===0`、`chars===0`、
    `text` 含 `<img`、`images.length >= 1`；同一章 `offset=1` / `offset=-1` 仍是 6b 的空对象。
6d. 零文本块不丢图：正文 12,000 字 + 一个纯 `<img>` 段（该段 `src` 与前一段相同）+ 后续正文，
    按 `limit=12000` 从 `offset=0` 连续取到章尾，拼接结果 == 整章 HTML，`<img` 出现次数与整章相同（不丢、不重）。
6e. 预算从 `offset` 计：同一章取首块（`at = floor(off/12000)*12000`）后再取 `at' = max(0, start − 12000)`，
    第二次返回的 `start + chars >= 第一次的 start`（C 侧才能裁到紧邻，不留缺口）。
6f. 章尾零文本块可达：章 = 12,000 字正文 + **章尾**纯 `<img>` 段（后面没有正文），
    按 `limit=12000` 从 `offset=0` 取到章尾，拼接结果 == 整章 HTML，`<img` 出现次数与整章相同。
6g. 连续章尾图片块：章 = 12,000 字 + 两个相邻章尾 `<img>` 段，断言同 6f（图片 2/2，不重不漏）。
6h. 损坏 / 旧版 `.idx` 自愈：`cN.idx` 被写成垃圾文本（非空）或含重复 `src` 时，`readChapter` 走与缺失相同的重建路径
    （`marks.length == 0` 或 `src` 非严格递增 → `rebuildIdx`），重建后分块拼接 == 整章。
6i. 不闭合的 DROP 标签不泄漏：`<body><script>LEAKTEXT`（未闭合）经 `sanitize()` 后输出不含 `LEAKTEXT`
    （正常闭合写法早已满足；兜底路径须先截断到第一个未闭合的 DROP 开标签）。
6j. 正文图元数据不带查询串：`images[].name` 匹配 `^res/`、不含 `?`，且 `w`/`h` 与同一 `img` 的 `width`/`height` 逐字相同（EXIF 竖拍时即转正后的 150/300）。
7. 3000×2000 原图经 `/book/<id>/res/…?w=1280` 返回的最长边 ≤1280；同 URL 第二次命中 `.t/` 缓存。
7a. EXIF 竖拍：orientation=6 的 300×150 封面经 `/cover?w=240` 输出像素正立（150×300）且无 orientation 元数据；正文 `img` 的 `width/height` 为转正后的 2000/3000，`?w=1280` 产物同样正立。
7b. 写入式验证：缩图退回「不读 EXIF、直接采样」→ 7a 必须变红（像素高度 = 宽度或方向倒置）。
8. `gb18030.txt` 无乱码（`�`）；`utf16le.txt` 正常；`utf8bom.txt` 首行无 `\uFEFF`。
9. `noheading.txt`（60,000 字符）→ 3 章「第 1/2/3 部分」，每章 ≤ 20,000。
10. 解析线程名 `lilcount-book-import`；主线程断言不触发。
11. `__bookProgress` 的 `pct` 单调不减、末帧 100；间隔 ≥200ms（阶段切换除外）。
12. 同文件导入两次 → 第二次 `reused:true`，`book.json` mtime 不变。
13. 写入式验证：删掉 `normalize()` 越界判断，第 6 条必须变红；关掉缩放缓存，第 7 条第二次请求必须变红。
13a. 写入式验证（源字符口径）：把 `sliceBySrc()` 的源字符累计改成 `String.length()`（UTF-16 单元）后第 6a 条必须变红——本裁决最易「看着对、实际漂」的一条。
14. `.\build.ps1 -Version 0.40-dev` 通过（javac/d8 不报 `package R does not exist`、不报 API >24）；
    文件名用 dev 后缀，**不得覆盖已双发的 `out/LilCount-0.39.1.apk`**（`AGENTS.md` §11.4）。`node --check app/assets/app.js` exit 0。
15. 真机：导入 20MB TXT 时书架仍可滚动；深色下正文/图注/描边全走 token，无黑底黑字。
16. 本轮 `git status --short` 只出现 `design/reader-parse/` 与 `.orca-outbox/`。

## 8. 影响面

### 8.1 新增文件

| 文件 | 职责 |
|---|---|
| `…/lilcount/BookParser.java` | TXT/EPUB → BookDoc + 章文件 + `.idx` + 资源 |
| `…/lilcount/BookStore.java` | 目录布局、指纹、规范化、列表/读章/删除/清理/MIME |
| `…/lilcount/BookServer.java` | `/book/…` 供应与按需缩放 |

### 8.2 函数签名（逐字）

```java
public final class BookParser {
  public interface Progress { void onProgress(String phase, int pct); }
  public static class ImportException extends Exception {
    public final String code;   // too_large|drm|not_epub|bad_zip|nospace|io|timeout
    public ImportException(String code, String message) { super(message); this.code = code; }
  }
  public static final long MAX_TXT = 32L << 20;
  public static final long MAX_EPUB = 80L << 20;
  public static final int  MAX_CHAPTER_CHARS = 100_000;
  public static final int  FALLBACK_CHUNK = 20_000;
  static org.json.JSONObject importBook(File src, String srcName, File booksDir, Progress cb)
      throws ImportException;
  private static void parseTxt(File src, File outDir, Progress cb, org.json.JSONObject doc)
      throws ImportException;
  private static void parseEpub(File src, File outDir, Progress cb, org.json.JSONObject doc)
      throws ImportException;
  /** 返回净化后 HTML，并写入 cN.idx；charsOut[0] = 本章源字符数 */
  private static String sanitize(String xhtml, String chapterDir, String bookId, java.util.zip.ZipFile zip,
      java.util.List<org.json.JSONObject> imgs, java.util.List<int[]> idx, int[] charsOut);
}

public final class BookStore {
  static File   dir(Context c);                                    // filesDir/books
  static String fingerprint(File f);                               // "b" + 12 hex
  static String normalize(String baseDir, String href);            // null = 拒绝
  static File   resolve(File bookDir, String name);                // null = 缺失/越界
  static String listJson(Context c);
  static String readChapterJson(Context c, String id, String href, int offset, int limit); // null = 失败
  static boolean delete(Context c, String id);
  static void   cleanup(Context c);
  static String mimeOf(File f);
  /** cN.idx：每行 "src\thtml"；返回 {start, end} 两个 HTML 下标（end=-1 表示到章尾） */
  static int[]  sliceBySrc(File idx, File html, int offset, int limit);
}

public final class BookServer {
  static android.webkit.WebResourceResponse serve(Context c, android.net.Uri url); // 非 /book/ → null
  private static File scaled(File src, int maxEdge);               // 命中/生成 .t/
}
```

### 8.3 `MainActivity.java` 改动

```java
static final int REQ_PICK_BOOK = 4301;
private volatile boolean importing;
private void startImport(android.net.Uri uri);                     // 线程 "lilcount-book-import"
private void postImport(String json);                              // __bookImported(JSONObject.quote(json))
private void postProgress(String phase, int pct);                  // __bookProgress(JSONObject.quote(json))

// Bridge 新增
@JavascriptInterface public String pickBook();                     // 零参
@JavascriptInterface public String listBooks();                    // 零参
@JavascriptInterface public String readChapter(String id, String href, int offset, int limit); // 4 参
@JavascriptInterface public String deleteBook(String id);           // 1 参

// shouldInterceptRequest 开头
WebResourceResponse book = BookServer.serve(this, req.getUrl());
if (book != null) return book;
```

`onActivityResult` 加 `REQ_PICK_BOOK` 分支（与 `REQ_INSTALL` 互不影响）。`WebChromeClient` 不改、`AndroidManifest.xml` 不改、不加权限。

### 8.4 返回 JSON（逐字）

```jsonc
// listBooks()
[{"id":"b3f9a1c07d2e","title":"…","author":"","fmt":"epub","cover":"cover",
  "chapters":[{"title":"第一章","href":"c1","chars":1860}],"totalChars":1860}]

// readChapter(id,href,offset,limit) —— 失败为 null；start/chars 单位=源字符
{"start":960,"text":"<h2>第一章</h2><p>…</p>","images":[{"name":"res/img/plate-01.jpg","w":3000,"h":2000}],"chars":900}
// offset 越界：{"start":0,"text":"","images":[],"chars":0}

// __bookImported（字符串，C 先 JSON.parse）
{"ok":true,"doc":{ …BookDoc… },"reused":false}
{"ok":false,"error":"drm","message":"这本书带版权保护（DRM），暂不支持。"}

// __bookProgress（字符串）
{"phase":"copy|parse|commit","pct":0}
```

### 8.5 明确不动

`app/assets/index.html`、`app/assets/app.js` 现有行；`S`/`save()`/`lilcount.*`/`migrateKey()`/导入导出；`I` 表；`TAB_ORDER`；`mountTabWheel()`；`UpdateManager`；`AndroidManifest.xml`；`build.ps1`；`design/reader-nav/**`；`design/reader-view/**`。

## 9. 假设与未决问题

**假设**（错了就停手发消息）：
1. `minSdk 24` / `targetSdk 34`，只编译 `platforms/android-36` 的 `android.jar`，故只用 API 24 必有的类（`ZipFile`、`XmlPullParser`、`BitmapFactory.Options.inJustDecodeBounds`、`WebResourceResponse`）。
2. WebView 仍是唯一渲染层；正文只经桥与 `shouldInterceptRequest` 进页面。书架/阅读页（C）只调 `listBooks()` / `readChapter()`，不自己读 `filesDir`。
3. C 给正文容器明确宽度；sanitizer 的宽高只作占位比例。保留下限：段落/标题/强调/列表/图片与图注；原书字体、分栏、颜色不保证。
4. 本 spec 比 S1 首版多 16 行：`start`/`chars`、`.idx` sidecar、分块验收与 `sliceBySrc()` 均来自 2026-12-14 接缝裁决，属新增要件，不是扩写。

**未决问题**：无（Q1–Q3 已在 §3.10 定案）。
