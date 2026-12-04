# paper-plane · 分享卡折成纸飞机

> 版本基线：0.38.1（`versionCode 39` / `versionName 0.38.1`）。本 feature 属于 0.39，
> 目标是 `versionCode 40` / `versionName 0.39`（用户已同意）。
> 预览：`design/paper-plane/mock/fold-preview-v3.html`（可交互，可切深浅色）

## 0. 硬约束（先读）

1. 基准视口 390×844；360 宽不得横向滚动、不得裁切。
2. 深浅双份：素纸为默认，墨夜由既有 `html[data-scheme="dark"]` 驱动。卡片内容、纸张颜色、印章、折痕阴影三处都要跟随。
3. 动效 160–320ms 单段；折纸总时长可到约 1.4s（分四段），但每段（折痕、第一折、第二折、展开）都必须落在 160–320ms。
4. 不新增依赖：不加字体、不加图标库、不加框架、不加 WebGL。
5. 现有 token 全部沿用 `app/assets/index.html` 第 13–38 行；禁止新增十六进制色值。
6. 素纸风：无圆角、无投影。折纸阴影只能作为 canvas 内的柔和暗部，不能用 `box-shadow`。
7. 金额/日期格式沿用 `money()` 与 `dayLabel()`，不改。
8. 导出尺寸固定 1080×1350，与现有 `buildShareCard()` 一致。
9. 不动 `S` / `save()` / `localStorage` 键 / 导入导出结构 / `I` 图标表。
10. 不引入 WebGL。原参考的全息箔方案已废弃，改为 canvas 2D 折纸。

## 1. 入口与页面

| 项 | 内容 |
|---|---|
| 入口 | 「我的」→「记录」→「分享卡」 |
| 现有行为 | `#rowShare` 点击后 `buildShareCard()` 出图，塞进 `#shareImg`，打开 `#sheetShare` |
| 新行为 | 打开 `#sheetShare` 后先显示可交互卡片（canvas）；点卡片 → 折叠 → 纸飞机 → 上滑 → 存相册 |
| 返回键 | `#sheetShare` 打开时 `window.__back()` 第一步仍关闭弹层（沿用 `dismiss()`），不新增返回语义 |
| 关闭弹层 | 未放飞时关闭 = 丢弃动画；已放飞（`done`）关闭 = 保留 toast，不重复存 |

## 2. 结构

### 2.1 index.html（#sheetShare 内部）

把现有 `<img id="shareImg">` 替换为：

```html
<div class="share-stage" id="shareStage">
  <canvas id="shareCanvas"></canvas>
</div>
<p class="share-tip" id="shareTip">点一下，折成纸飞机</p>
<button class="btn btn-primary" id="shareSave">折成纸飞机</button>
<button class="btn btn-secondary" id="shareClose">关闭</button>
```

`#shareSave` 的 id 保留（现有事件绑定在 `app.js:1333`），只改文案与行为分派，避免改两处绑定。

| 状态 | 主按钮文案 | 行为 |
|---|---|---|
| `card` | 折成纸飞机 | `foldCard()` |
| `plane` | 上滑放飞 | `flyPlane()` |
| `done` | 再来一次 | `resetShare()` |

### 2.2 app.js 新增函数（都在 IIFE 内，不导出）

| 函数 | 职责 |
|---|---|
| `renderShareSheet()` | 画 1080×1350 卡面到离屏 canvas，返回 `HTMLCanvasElement`（替换 `buildShareCard()` 的 dataURL 返回语义） |
| `mountShareStage()` | 卡面缩放到 `#shareCanvas` 的 CSS 尺寸；绑定 pointer 事件；只在首次打开时调用一次 |
| `foldCard()` | 折痕 → 第一折 → 第二折 → 展开成飞机；结束后 `state = "plane"` |
| `flyPlane()` | 上滑飞出；结束后 `state = "done"`、`toast("已存到相册")`、`nativeCall("saveImage", dataUrl)` |
| `resetShare()` | 回到 `card` 状态 |
| `shareHitTest(x, y)` | 判断触点是否落在卡片热区（点击 vs 拖动） |

### 2.3 卡片绘制的复用

现有 `buildShareCard()` 的绘制逻辑（纸纹、洒金、金额、分类条、印章）保留九成，只改三处：

1. 底色：`#0A0F14` 深色渐变 → `--bg`（素纸 `#F7F4EE` / 墨夜 `#15140F`）
2. 文字色：`#FFFFFF` / `#63E6BE` / `#30D158` → `--label` / `--green` / `--teal`
3. 分类条：`CATS[].color` → `--c1`–`--c5`

这三处正是 `PROJECT.md §11` 待办里「分享卡仍是旧深色渐变 + iOS 色」的收尾。

## 3. 交互与状态

### 3.1 状态机

```
card --点击/按钮--> folding --约1.4s--> plane --上滑>46px--> flying --0.62s--> done
  ^                    |                 |                                  |
  +---resetShare()-----+---resetShare()--+-----------resetShare()-----------+
```

| 状态 | 可交互 | 视觉 |
|---|---|---|
| `card` | 点击卡片任意位置 / 主按钮 | 完整卡片，轻微阴影 |
| `folding` | 忽略输入（防重复触发） | 折痕 → 第一折 → 第二折 |
| `plane` | 按住上滑 / 主按钮 | 纸飞机 + 提示「上滑放飞」 |
| `flying` | 忽略输入 | 飞机飞出屏幕顶部 |
| `done` | 主按钮「再来一次」 | toast + 提示「已存进相册」 |

### 3.2 折叠（四段，全部 canvas 2D）

| 段落 | 时长 | 内容 |
|---|---|---|
| 折痕 | 180ms | 中线上出现 1.6px 折痕，从中心向两端延伸 |
| 第一折 | 260ms | 下半张绕水平中线翻上去，投影高度 `(h/2)·cos θ`；过 90° 后显示纸背（纸色 + 13% 透印） |
| 第二折 | 240ms | 右半张绕竖中线翻到左边，宽度同理减半；最终剩左上四分之一 |
| 展开 | 300ms | 纸叠淡出，纸飞机从中心展开（scale 0.86→1，opacity 0→1） |

折叠中间帧必须用 `requestAnimationFrame` 逐帧重绘，不能用 CSS transform：
WebView 的 3D transform 在 `overflow:hidden` 容器里会撕裂（本项目实测，见 `design/paper-plane/mock` 早期版本）。

### 3.3 放飞

1. `pointerdown` 在飞机热区内 → `setPointerCapture`；
2. `pointermove` 向上位移实时跟手（`translateY(dy * 0.45)`，最多 `-40px`）；
3. `pointerup` 且 `dy < -46px` → `flyPlane()`；否则回弹原位；
4. `flyPlane()` 620ms 缓出，`translateY` 到 `-1.2 × 舞台高`，`translateX +54px`，带轻微旋转；
5. 到顶后：`state = "done"`、`toast("已存到相册")`、`nativeCall("saveImage", cardDataUrl)`。

### 3.4 存相册

- 传给原生的永远是原始 1080×1350 的 dataURL，不是屏幕上缩放后的 canvas；
- 调用时机：飞机飞出屏幕后（`done`），不是点击瞬间；
- 失败（`nativeCall` 返回非 `"ok"`）：`toast("存不进去，长按图片保存吧")`，保持 `done` 状态；
- 不弹系统权限对话框（沿用现有 `saveImage` 行为）。

## 4. 文案

| 位置 | 文案 |
|---|---|
| 弹层标题 | `分享卡` |
| 弹层副标题（`card`） | `2026 年 12 月账单 · 点一下折成纸飞机` |
| 卡面小标题（卡内主金额上方） | `本月收支` |
| 卡片下方提示（`card`） | `点一下，折成纸飞机` |
| 主按钮（`card`） | `折成纸飞机` |
| 折叠中提示 | `沿中线压一道折痕` → `下半张翻上去` → `再对折一次` |
| `plane` 提示 | `折好了 · 上滑放飞` |
| 主按钮（`plane`） | `上滑放飞` |
| 飞舞中提示 | `飞走了` |
| `done` 提示 | `已存进相册` |
| 主按钮（`done`） | `再来一次` |
| toast | `已存到相册` |
| 存失败 | `存不进去，长按图片保存吧` |
| 关闭按钮 | `关闭` |

「已存进相册」（提示行）与「已存到相册」（toast）故意不同：前者是状态描述，后者沿用既有 toast 文案，减少改动。

## 5. 视觉

### 5.1 卡片（1080×1350，导出即所见）

| 元素 | 值 |
|---|---|
| 底色 | 素纸 `#FAF7F1 → #F7F4EE → #F2EEE6`；墨夜 `#191710 → #15140F → #12110C` |
| 帘纹 | 每 34px 一条 1px 线；素纸 `rgba(28,27,24,.026)`，墨夜 `rgba(242,237,225,.030)` |
| 纤维颗粒 | 180×180 噪声瓦片平铺，alpha 2–16/255，种子固定 `20261204` |
| 洒金 | 86 片，1.6–8.8px，`--orange`（`#A1741F`），alpha 0.12–0.46，种子固定 `77123` |
| 四角压暗 | 径向渐变；素纸 `rgba(28,27,24,.05)`，墨夜 `rgba(0,0,0,.34)` |
| 印刷边线 | 内缩 48.75px，1.5px |
| 页边距 | 左 96px，右基线 984px |
| 品牌字 | `LILCOUNT` 30px 500，字距 9px，`--label2` |
| 月份 | `2026 · 12` 30px 衬线，`--orange` |
| 主金额 | 130px 衬线，`--label`，基线 440 |
| 存入 | `存入 ¥1,200.00` 36px 衬线，`--green` |
| 分割线 | 1px，y = 200 / 590 / 1150 |
| 分类行 | 分类名 40px sans + 金额 38px 衬线 + 5px 细轨道，起点 y = 750，行距 110 |
| 印章 | 84×84，`--pink`，旋转 -1.6 度，字「记」44px 衬线 |
| 页脚 | `共 42 笔 · 数据只在这台手机上` 26px sans，`--label3` |
| 页脚品牌 | `LILCOUNT · 2026` 20px 500，字距 6px，`--orange` |

### 5.2 折纸

| 元素 | 值 |
|---|---|
| 舞台 | 342×452 逻辑像素，CSS 宽高 100% |
| 卡片显示尺寸 | 300×375，垂直居中，顶部偏移 30px |
| 折痕 | 1.6px，`rgba(28,27,24,.26)` / `rgba(242,237,225,.26)` |
| 纸背 | 素纸 `#F2EDE1`，墨夜 `#1E1C16` |
| 纸背透印 | 正面内容 alpha 0.13 |
| 折线阴影 | 线性渐变 0 → 0.30 alpha，靠近折线一侧更深 |
| 卡片投影 | `shadowBlur 22`、`offsetY 8`、`rgba(28,27,24,.22)`，canvas 内绘制 |

### 5.3 纸飞机

| 元素 | 值 |
|---|---|
| 尺寸 | 250×170 逻辑路径，绘制缩放 `k = 0.80` |
| 机翼填充 | 素纸 `#FBF8F2 → #F2EDE1 → #E8E2D4`；墨夜 `#26231B → #1E1C16 → #2A2620` |
| 机身填充 | 素纸 `#E4DED0 → #F5F1E8`；墨夜 `#201E18 → #2B2721` |
| 纸纹贴图 | 纸纹 canvas 裁剪到机翼内，alpha 0.26 / 0.30 |
| 实线折痕 | `rgba(28,27,24,.34)`，1px |
| 虚线折痕 | `rgba(28,27,24,.20)`，`3 4` |
| 外轮廓 | `rgba(28,27,24,.42)`，1.2px |
| 投影 | 椭圆 76×12，blur 7px，alpha 0.16 |

## 6. 空态 / 异常 / 边缘

| 场景 | 行为 |
|---|---|
| 本月零支出 | 卡片正常出图，分类区显示「这个月还没花钱」，折纸与放飞不受影响 |
| 只有收入/存钱 | 同上；主金额按 0.38.1 既有口径 = 支出 + 收入（存钱不计入主金额），分类条同口径 |
| 超长金额（`¥1,234,567.89`） | 主金额字号降到 96px，仍不换行、不越出 984 基线 |
| 断网 | 分享卡不依赖网络，正常 |
| 无原生壳（`window.Native` 缺失） | `nativeCall("saveImage")` 返回 `null` → 走「存不进去」提示；折纸动画照常 |
| 折叠中关闭弹层 | `clearTimeout` + `cancelAnimationFrame`，`state` 回到 `card` |
| 折叠中切 tab | 同关闭弹层 |
| 连续点击卡片 | `state !== "card"` 时直接 return |
| 快速上滑两次 | `state !== "plane"` 时直接 return |
| 屏幕上滑后滑回 | 回弹原位，不触发放飞 |
| 深色模式中途切换 | 重新 `renderShareSheet()` 重绘卡面，当前状态保留 |
| 小屏 | 舞台 `height: min(452px, 52vh)`，卡片等比缩放，最小 260×325 |

## 7. 验收标准

1. `#sheetShare` 打开后 300ms 内显示完整卡片，`#shareCanvas` 的 CSS 宽高比 = 1080:1350 = 0.8；
   位图按 `devicePixelRatio` 分配（≤2），不要求属性等于 1080×1350——导出走离屏 1080×1350 canvas。
2. 点击卡片任意位置 → 进入 `folding`，卡片开始折，不会直接存相册。
3. 折叠共四段，总时长 1.2–1.6s，每段都有可见中间帧（不是瞬切）。
4. 折叠完成后显示纸飞机：机翼、机身、虚线折痕、椭圆投影都在。
5. 按住飞机向上拖 ≥ 46px 后松手 → 620ms 内飞出舞台顶部，`state === "done"`。
6. 上滑 < 46px → 回弹原位，`state` 仍是 `plane`。
7. 放飞结束后 1 秒内出现 toast「已存到相册」，`nativeCall("saveImage")` 收到 1080×1350 的 dataURL（用桩验证）。
8. `done` 状态点「再来一次」→ 回到 `card`，卡片完整重绘。
9. 深浅两套：卡片底色、文字、分类条、印章、纸背、飞机填充全部跟随；`app.js` 与 `index.html` 不新增十六进制色值（对比改动前 `git grep`）。
10. 360 宽下 `document.documentElement.scrollWidth ≤ 360`，卡片不裁切，按钮文字不换行。
11. 390 与 360 两档，卡片四角都在舞台内，无溢出。
12. 折叠中关闭弹层 → 无残留定时器，再次打开仍是完整卡片。
13. 无 `window.Native` 时，完整走一遍折叠与放飞，toast 显示「存不进去」，页面不报错。
14. `node --check app/assets/app.js` 退出码 0。
15. `AndroidManifest.xml` 的 `versionCode=40`、`versionName=0.39`。
16. 「数据 → 导出 / 导入」完全不受影响；`#shareSave` id 仍存在且能响应。
17. 删掉 `#shareImg` 后 `app.js` 里没有 `$("shareImg")` 残留引用（否则整个 IIFE 中断）。

## 8. 影响面（实现接缝）

### 8.1 要改的文件

| 文件 | 改动 |
|---|---|
| `app/assets/index.html` | `#sheetShare` 结构；`.share-stage` / `.share-tip` 样式；删除 `#shareImg` |
| `app/assets/app.js` | `buildShareCard()` → `renderShareSheet()`；`#rowShare` 点击；`#shareSave` 事件；新增 `mountShareStage()` / `foldCard()` / `flyPlane()` / `resetShare()`；`dismiss()` 清理 |
| `app/AndroidManifest.xml` | `versionCode 40` / `versionName 0.39` |

### 8.2 不要碰

- `S` / `save()` / `migrateKey()` / `lilcount.*` 键 / 导入导出 JSON 结构
- `I` 图标表
- `.sheet` / `.backdrop` / `dismiss()` 的既有语义
- `nativeCall()` 的零参/带参分派规则
- 统计页、账本页、持仓页任何逻辑

### 8.3 事件与清理

| 事件 | 挂载点 | 清理 |
|---|---|---|
| `pointerdown/move/up/cancel` | `#shareCanvas` | `dismiss()` 里移除 |
| `#rowShare` click | 既有 | 改为 `mountShareStage()` + `resetShare()` |
| `#shareSave` click | 既有 | 按 `state` 分派三个动作 |

### 8.4 自测（pi 交回前）

```powershell
node --check app/assets/app.js
# jsdom：打开 → 折叠 → 上滑 → 断言 saveImage 收到 1080×1350
.\build.ps1 -Version 0.39
```

真机：点开分享卡 → 折 → 上滑 → 相册里出现一张 1080×1350 的素纸卡。
