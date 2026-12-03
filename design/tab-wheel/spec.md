# spec · 底部横置导航轮盘（tab-wheel）· LilCount 0.39

> 依据：`design/tab-wheel/mock/tab-wheel.html` + `mock/tab-wheel.js`（可直接拖动、浅深双色、含拖动中与吸附后状态）。
> 本 spec 只改**底部导航的形态与交互**；四个 tab 的名字、顺序、对应页面（`p-ledger` / `p-stats` / `p-fund` / `p-me`）都不变。
> 截图仅本地留存，不入公开仓库。

---

## 0. 硬约束（先读这条）

1. 基准视口 **390×844**；**360×800 下 4 项必须全部完整可见**，不得横向滚动、不得裁切、不得需要滑动才看见首尾项。
2. **深浅双份**：`html[data-scheme="light"]`（默认素纸）与 `html[data-scheme="dark"]`（墨夜）结构完全一致，只换 token 值。
3. 动效 **160–320ms**：松手吸附 ≈275ms；按下反馈 120ms；**不允许**逐项入场动画。
4. **不新增依赖**：不加字体、图标库、CSS 框架、构建步骤。
5. **不新增色值**：只用 `index.html` 第 13–38 行既有 token（`--bg --bg-elev2 --bg-elev3 --label --label2 --label3 --sep --hairline --green --blue --serif --sans --spring`）。轮盘不引入任何新变量。
6. 保留既有 `audio.key()` + `haptic(6)` 反馈语义；拖动中限流，**不得连发**（见 §3.5）。
7. **无圆角、无投影**：轮盘不是 iOS 胶囊滑块；选中态用 1px 实线，不用发光圆底。
8. 不动 `S` / `save()` / `localStorage` 键 / 导入导出结构。
9. 版本：本版总版本 **0.39（versionCode 40）**，已获用户同意；`AndroidManifest.xml` 的版本行由 pi 按 §8.6 修改。

---

## 1. 入口与页面

| 项 | 内容 |
|---|---|
| 位置 | 底部常驻，占据原 `.tabbar` 的位置：`position:fixed; left:0; right:0; bottom:0; z-index:40` |
| 常驻 | 不折叠、不点开才出现、不随页面滚动隐藏；四页都显示 |
| 内容 | 图标 + 文字，顺序固定 `账本 → 统计 → 查询 → 我的`（`data-tab` = `ledger / stats / fund / me`） |
| 默认 | 进 App 落在「账本」（`ledger`） |
| 返回键 | `window.__back()` 语义不变：先关弹层 → 回到账本（`switchTab("ledger")`）→ 由壳退出 |
| 不新增 | 第 5 个 tab、折叠把手、手势唤出、二级菜单 |

轮盘只决定「当前是哪一页」，不引入新的页面层级；四页内容、页内滚动、翻月、记一笔 sheet 全部保持既有行为。

---

## 2. 结构

### 2.1 DOM 骨架（替换 `index.html` 第 492–509 行整段）

```html
<nav class="tabbar" id="tabbar">
  <div class="wheel" id="tabWheel" role="tablist" aria-label="主导航">
    <button class="tab on" data-tab="ledger" type="button" aria-label="账本" aria-current="true">
      <span class="tab-ico">
        <svg width="26" height="26" viewBox="0 0 24 24" fill="none" stroke="currentColor"
             stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round">
          <path d="M5 4.5h13a1.5 1.5 0 0 1 1.5 1.5v13.5L17 18l-2.5 1.5L12 18l-2.5 1.5L7 18l-2.5 1.5V6A1.5 1.5 0 0 1 5 4.5z"/>
          <path d="M8.5 9h7M8.5 12.5h4"/>
        </svg>
      </span>
      <span class="tab-txt">账本</span>
      <span class="tab-mark" aria-hidden="true"></span>
    </button>

    <button class="tab" data-tab="stats" type="button" aria-label="统计" aria-current="false">
      <span class="tab-ico">
        <svg width="26" height="26" viewBox="0 0 24 24" fill="none" stroke="currentColor"
             stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round">
          <path d="M5 19V11M12 19V5M19 19v-6"/>
        </svg>
      </span>
      <span class="tab-txt">统计</span>
      <span class="tab-mark" aria-hidden="true"></span>
    </button>

    <button class="tab" data-tab="fund" type="button" aria-label="查询" aria-current="false">
      <span class="tab-ico">
        <svg width="26" height="26" viewBox="0 0 24 24" fill="none" stroke="currentColor"
             stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round">
          <circle cx="11" cy="11" r="6.5"/><path d="M16 16l4.5 4.5"/>
        </svg>
      </span>
      <span class="tab-txt">查询</span>
      <span class="tab-mark" aria-hidden="true"></span>
    </button>

    <button class="tab" data-tab="me" type="button" aria-label="我的" aria-current="false">
      <span class="tab-ico">
        <svg width="26" height="26" viewBox="0 0 24 24" fill="none" stroke="currentColor"
             stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round">
          <circle cx="12" cy="8.5" r="3.5"/>
          <path d="M4.5 20c1.2-3.6 4-5.5 7.5-5.5s6.3 1.9 7.5 5.5"/>
        </svg>
      </span>
      <span class="tab-txt">我的</span>
      <span class="tab-mark" aria-hidden="true"></span>
    </button>
  </div>
</nav>
```

### 2.2 节点约定

| 节点 | 说明 | 必须保留 |
|---|---|---|
| `#tabbar` | 外层固定条；背景 `--bar-bg`，顶部 1px `--sep` | id `tabbar` |
| `#tabWheel` | 轮盘轨道，`position:relative; overflow:hidden` | id `tabWheel` |
| `button.tab` | 一项；`data-tab` 取值不变 | **必须保留 `.tab` 与 `data-tab`** |
| `.tab.on` | 当前项（**`switchTab` / `resetView` / `__back` 依赖它**） | 必须保留 |
| `.tab-ico` | 图标容器（尺寸固定 25×25，内部 SVG 26×26 可溢出） | 新增 |
| `.tab-txt` | 文字，13px | 新增 |
| `.tab-mark` | 中间项下方 18×1px 实线，靠 CSS 变量 `--mk` 控透明度 | 新增 |

`aria-current="true"` 与 `.on` 同步；`role="tablist"` 只做语义标注，不实现 ARIA 键盘漫游（见 §3.7）。

---

## 3. 交互与状态

### 3.1 状态机

```
idle(整数 pos) ──pointerdown──> pending
pending ──|dx|>6 且 |dx|>1.15|dy|──> dragging
pending ──|dy|>8 且 |dy|>|dx|────> scrolling（本次手势放弃轮盘）
pending ──pointerup──────────────> 视为点击：若目标项 ≠ 当前项，滚到它
dragging ──pointermove───────────> pos = clamp(start − dx / s, 0, 3)
dragging ──pointerup/cancel──────> settle（吸附到最近整数，可加甩动一格）
settle ──|pos−target|<0.004──────> idle(commit)
```

- `pos` 是**连续浮点**（0…3），`target` 是吸附目标整数，`committed` 是已经生效的页索引。
- 选中项**恒居中**（`left:50%`），手指拖动的是虚拟位置；屏幕上永远没有「选中的项偏在一侧」的状态。

### 3.2 拖动换算

| 量 | 值 |
|---|---|
| 每前进一项所需横向位移 | `s = 0.14 × wheel.clientWidth`：390 → **54.60px**；360 → **50.40px** |
| 位置公式 | `pos = clamp(start − dx / s, 0, 3)` |
| 跟手 | **1:1 无缓动**（拖动中不做指数平滑，避免「黏手」） |
| 边界 | `pos` 夹在 `[0,3]`；到顶/到底后继续拖不给额外位移，也不回弹越界 |

### 3.3 点按 vs 拖动

- 指针按下后位移 **≤6px** 松手 = 点击；>6px 且横向占优 = 拖动。
- 点击**两侧项**：滚过去（`target = i`，走 275ms 吸附），**不瞬移**。
- 点击**当前项**：无动作、不发声。
- 点击的反馈在**落位时**触发 1 次 `audio.key() + haptic(6)`（与 §3.5 同一套限流）。

### 3.4 吸附（松手）

```
每帧：pos += (target − pos) × (1 − exp(−dt / 60))
      终止：|target − pos| < 0.004
```

- `dt` 取帧间隔并封顶 48ms（后台回来不会跳一大段）。
- 时间常数 `τ = 60ms` → 误差 <2px 约 **275ms**，落在 160–320ms 区间。
- 甩动：松手瞬时速度 `|v| > 0.45 px/ms` 时额外前进/后退 1 项（仍夹在 `[0,3]`）。
- **提交时机**：只在吸附**落位后**调 `switchTab(name)`；拖动过程中不切页、不渲染目标页。
- 吸附曲线用 `requestAnimationFrame` 指数逼近，不用 CSS `transition`（需要中途可被打断）。

### 3.5 声音与震动（限流）

| 时机 | 行为 |
|---|---|
| 拖动中每跨过一个整数格（`round(pos)` 变化） | 最多 1 次 `audio.key() + haptic(6)`，**90ms 内不重复** |
| 吸附落位 | 1 次（若 90ms 内刚响过则跳过） |
| 点击当前项 | 0 次 |
| 拖动中同一格来回抖 | 不重复（按整数格变化判定，不按像素） |

`audio.key()` 本身已受 `S.prefs.sound` 控制、`haptic()` 受 `S.prefs.haptic` 控制，**不要**在轮盘里再判断一次开关。

### 3.6 与页面纵向滚动的冲突

| 项 | 值 |
|---|---|
| `touch-action` | `pan-y`（轮盘只声明纵向交给浏览器；横向手势自己接管） |
| 成拖动条件 | `|dx| > 6 && |dx| > 1.15 × |dy|` |
| 成滚动条件 | `|dy| > 8 && |dy| > |dx|` → 放弃本次手势，**不 `preventDefault`** |
| 底部区域纵向滚动 | 允许：手指纵向划在轮盘上时页面照常滚；轮盘不拦截纵向 |
| 指针捕获 | `pointerdown` 时 `setPointerCapture(e.pointerId)`，`pointerup/cancel` 释放；不需要 `touchstart` 兜底 |

WebView（Android 7–14）支持 Pointer Events；**不要**再挂 `touchmove + preventDefault`，会与 `pan-y` 打架。

### 3.7 键盘

- `←` / `→` 在轮盘容器上切换 ±1 项并走同一套吸附；到达两端停止。
- 不实现 roving tabindex / 完整 ARIA tabs 键盘漫游：按钮本身可用 Tab 聚焦，Enter/Space 触发原生 click → §3.3。
- 键盘操作不触发声音（避免与「点击」重复），只提交页面。

### 3.8 状态清单（mock 已覆盖）

| 状态 | 表现 |
|---|---|
| 静止 · 选中项 | 100% 不透明、`--label`、scale 1、无模糊、下方 18×1px `--label` 实线 |
| 静止 · 相邻项 | 0.88×、80% 不透明、`--label3`、blur 0.6px、无实线 |
| 静止 · 次邻项 | 0.84×、58%、blur 1px |
| 静止 · 最远项 | 0.81×、42%、blur 1.4px |
| 拖动中 | 所有模糊关闭；下划线降到 22%；`pos` 为小数、相邻项按 `ad` 连续插值 |
| 吸附中 | 与拖动中同样式（模糊关闭），位置按指数逼近收拢 |
| 落位 | 恢复静止档位，`.on` 与页面同时切换 |

---

## 4. 文案

固定，不改写、不加标点：

| `data-tab` | 文字 | 对应页 |
|---|---|---|
| `ledger` | `账本` | `#p-ledger` |
| `stats` | `统计` | `#p-stats` |
| `fund` | `查询` | `#p-fund` |
| `me` | `我的` | `#p-me` |

（注意：`fund` 的中文是「查询」不是「基金」，与现有页面标题一致；**本轮不改**。）

---

## 5. 视觉

### 5.1 尺寸与高度（关键）

| 量 | 390 宽 | 360 宽 | 说明 |
|---|---|---|---|
| `.wheel` 高度 | **70px** | 70px | 固定，不随视口 |
| `.tabbar` 顶部边框 | 1px `--sep` | 1px | |
| `.tabbar` 底部内边距 | `var(--safe-b)` | 同 | 与现有 tabbar 一致 |
| **底栏总高（不含 safe-b）** | **71px** | 71px | 70 + 1px 边框 |
| **底栏总高（含 safe-b）** | `71px + safe-b` | 同 | iPhone 类设备 safe-b = 34 → 105px |
| `#app` 的 `padding-bottom` | **`calc(80px + var(--safe-b))`** | 同 | 由 72 改 80，留 9px 呼吸；见 §8.4 |
| 每项宽度 | 46px | 46px | 固定，不按百分比（避免 360 下互相挤） |
| 每项高度 | 49px | 49px | 图标 26 + 间距 3 + 文字 16 + 间距 2 + 实线 1 = 48（盒子 49 含 1px 余量） |
| 选中图标 | 26×26（与现有 SVG 的 `width/height="26"` 一致） | 同 | |
| 选中文字 | 13px / `letter-spacing:.06em` | 同 | |
| 选中实线 | 18×1px `--label` | 同 | 各项底部 |

### 5.2 弧线几何（要 1:1 复现，必须按这个算）

设 `W = wheel.clientWidth`：

```
s = 0.14 × W                    // 相邻项弧长（390→54.60，360→50.40）
R = 1.85 × W                    // 弧半径（390→721.5，360→666.0）
θ_i = asin( (i − pos) × s / R ) // 弧度，i 为项索引
x_i = R × sin(θ_i)              // 横向位移（相对中心）
y_i = min(12, R × (1 − cos θ_i) × 0.55)   // 纵向下沉，px
tilt_i = sign(i − pos) × TILT(|i − pos|)
```

`TILT(ad)`（度，向外扇开，左负右正）：`ad=0 → 0`；`ad=1 → ±8`；`ad=2 → ±13`；`ad≥3 → ±18`；档间线性插值。

数值校验（静止在 `pos` 为整数时）：

| ad | x（390 / 360） | y（390 / 360） | tilt |
|---|---|---|---|
| 0 | 0 / 0 | 0 / 0 | 0° |
| 1 | 54.60 / 50.40 | 1.14 / 1.05 | ±8° |
| 2 | 109.20 / 100.80 | 4.57 / 4.22 | ±13° |
| 3 | 163.80 / 151.20 | 10.31 / 9.51 | ±18° |

边缘余量：最远项中心 `163.8`（390）/ `151.2`（360）。`transform-origin:50% 50%`，18° 旋转会让
46×49 的盒子外接矩形略胀（实测 +0.45px），因此以**实测**为准：

| 停靠 | 390 最外侧盒边余量 | 360 最外侧盒边余量 |
|---|---|---|
| pos=0（`me` 在右） | 7.35px | 5.80px |
| pos=3（`ledger` 在左） | 7.34px | 4.95px |

（headless Chrome 实测，`getBoundingClientRect()` 相对 `.wheel`；360 最紧的是 4.95px，仍 > 0，不裁切。）
故 **4 项在任何停靠位置都完整可见**；`padding` 之外不需要额外留白。

### 5.3 缩放 / 不透明度（按 ad 取档，档间线性插值）

| ad | scale | opacity | 颜色 |
|---|---|---|---|
| 0 | 1.00 | 1.00 | `--label` |
| 1 | 0.88 | 0.80 | `--label3` |
| 2 | 0.84 | 0.58 | `--label3` |
| ≥3 | 0.81 | 0.42 | `--label3` |

下划线透明度：`--mk = max(0, 1 − 2.2 × ad)`（ad 为浮点，连续过渡）。

### 5.4 模糊与 WebView 性能

| ad | blur |
|---|---|
| 0 | 0 |
| 1 | 0.6px |
| 2 | 1px |
| ≥3 | 1.4px |

- **拖动中一律 `filter:none`**（`.wheel.dragging .tab`），吸附过程同样不模糊；只有在**落位静止**后才按档加 `blur`。
- 理由：`filter: blur()` 在 Android WebView 上会触发离屏合成（每帧重新光栅化），拖动时 4 项同时模糊在低端机上会掉帧。
- 用 CSS 属性选择器实现（`.tab[data-far="1|2|3"]`），由 JS 只在档位变化时写 `data-far`，不每帧改 `filter`。
- 若真机实测仍掉帧：允许整体把模糊档降为 `0 / 0 / 0.6 / 1`，或全关模糊（此时降档必须靠 opacity + scale，验收仍判通过）。**不准**改用 `backdrop-filter`。

### 5.5 结构与 token 使用

- 底栏背景 `--bar-bg`（= `--bg`），顶部 1px `--sep`，无阴影、无圆角。
- 选中项 `--label`；侧项 `--label3`。**不使用** `--blue` / `--green` / `--pink` 作为选中色——轮盘不带语义色。
- 图标继承 `currentColor`，与文字同色；图标粗细沿用现有 SVG 的 `stroke-width:1.8`。
- `.tab-mark` 是**方头实线**（`height:1px`，无 border-radius），与素纸的细线语言一致。

### 5.6 深浅两套

结构完全相同，仅 token 值切换（`html[data-scheme]`）。深色下底栏背景 `#15140F`、线 `rgba(242,237,225,.15)`、选中 `#F2EDE1`、侧项 `#847D6F`——全部来自既有 token，不需要额外规则。

---

## 6. 空态 / 异常 / 边缘

| 场景 | 规定 |
|---|---|
| 360×800 | 4 项全可见（最远项盒边余量 5.8px、着色余量 10.2px）；`.main` 底部让出 71px 给底栏 + 9px 呼吸，正文不被遮挡；无横向滚动 |
| 极窄（<340，如分屏） | `s` 按 0.14×W 缩小，4 项仍全可见；**不出现横向滚动条**（`overflow:hidden`） |
| 平板/横屏（宽 > 520） | `s` 按比例放大，项间距变大但 4 项仍居中；不额外加项 |
| `safe-b` = 0（多数 Android） | 底栏 71px；`safe-b` > 0 时整条上移，轮盘内容不压缩 |
| 拖动到首/末项继续拖 | `pos` 夹住不越界，无回弹动画；松手吸附回 0 / 3 |
| 拖动中触发返回键 | 视为 `pointercancel`：位置吸附回 `committed`（当前页），**不切页、不发声**；随后 `__back()` 正常执行 |
| 弹层打开时 | 轮盘仍显示（`z-index:40` < backdrop 50），被遮罩覆盖、不可点；关闭弹层后恢复 |
| 页面切换中 | 页面淡入 160ms（既有 `pageIn`）与轮盘吸附并行，互不阻塞 |
| 快速连点两个不同 tab | 后一次点击覆盖 `target`，只提交最后一次落位；不排队 |
| 拖动中切到后台再回来 | `requestAnimationFrame` 暂停后按 `dt` 封顶 48ms 继续收敛，不跳变 |
| 长按（>500ms） | 不特殊处理（无长按菜单、无拖拽排序），松手按普通拖动/点击判定 |
| 系统字号放大 | 文字 13px 固定，不随系统字号缩放（`-webkit-text-size-adjust` 保持既有）；超长不会出现（均为 2 字） |

---

## 7. 验收标准

1. 390×844 下底栏总高 = 71px（`safe-b` 另计）；`.wheel` 高 70px；不遮挡最后一条记录（`.main`/`#app` 留白按 §5.1）。
2. 360×800 下 4 个 tab **全部完整可见**：每个 `.tab` 的 `getBoundingClientRect()` 左右边缘都落在 `.wheel` 的 rect 内（实测最紧 4.95px，见 §5.2 表）；页面无横向滚动（`document.documentElement.scrollWidth === clientWidth`）。
3. 选中项中心 x 恒等于视口中心（误差 ≤1px），无论停在第 0/1/2/3 项。
4. 相邻项中心间距：390 宽 ≈54.6px、360 宽 ≈50.4px（误差 ≤1px）。
5. 选中项取色 `--label`、字号 13px；相邻项取色 `--label3`、`transform` scale ≈0.88、`opacity` ≈0.80。
6. 静止时相邻项 `filter` 为 `blur(0.6px)`；用 `getComputedStyle` 读取 `filter` 可判定。
7. 拖动过程中（`.wheel.dragging`）所有 `.tab` 的 `filter` 为 `none`，下划线 `opacity` ≤0.25。
8. 从第 0 项横向拖 54.6px（390）松手 → 落在第 1 项；拖 27px 松手 → 仍回第 0 项（吸附最近）。
9. 点「我的」→ 位置平滑滚到第 3 项（期间经过中间项），**不瞬移**；落位后 `#p-me` 才有 `.active`。
10. 一次从第 0 项拖到第 3 项：`audio.key()` 调用次数 ≤4（含落位那次），相邻两次间隔 ≥90ms。
11. 手指纵向划在轮盘上：页面正常纵向滚动，`switchTab` 不被调用。
12. `window.__back()` 在「我的」页按一次 → 回到账本，`.tab.on` 落在 `ledger` 且轮盘居中于第 0 项。
13. 冷启动 / 快捷方式 `__openLedger()` 后：`.tab.on` 在 `ledger`，轮盘 `pos = 0`，无跳变动画。
14. 深浅两套下 4 项都可切换；切主题不影响 `pos`、不重放吸附动画。
15. 代码里不出现新的十六进制色值（`git grep -n '#[0-9A-Fa-f]\{6\}' app/assets/index.html` 的新增行全部属于既有 token 定义）。
16. 全应用无 `box-shadow` 用于轮盘；`.tabbar` 无 `border-radius`。
17. `node --check app/assets/app.js` 退出码 0；`.\build.ps1 -Version 0.39` 出 APK（版本号见 §8.6）。

---

## 8. 影响面（接缝清单）

### 8.1 `app/assets/index.html`

| 位置 | 改动 |
|---|---|
| 第 48 行 | `#app{padding-bottom:calc(72px + var(--safe-b))}` → `calc(80px + var(--safe-b))` |
| 第 190–198 行 | **整段替换** `.tabbar` / `.tab` 样式为 §5 的 6 条规则（`.tabbar` / `.wheel` / `.tab` / `.tab-ico` / `.tab-txt` / `.tab-mark` + 三条模糊档 + `.dragging` 覆盖） |
| 第 492–509 行 | **整段替换**为 §2.1 的四项结构（保留 `id="tabbar"`、`.tab`、`data-tab`） |
| 新增 | `<script>` 里不需要；轮盘逻辑进 `app.js` |

**不改**：`#p-*` 四页、`.nav`、sheet、meta `theme-color`、`viewport`。

**必须删掉**：原第 197 行 `.tab.on::after` 的 4px 绿色圆点（`border-radius:50%`）。
素纸体系里唯一允许的圆形是头像；选中态改由 `.tab-mark` 的 1px 实线表达。
原第 194 行 `.tab svg{width:22px;height:22px}` 的尺寸也不要保留（会压过 §5 的 26px）。

### 8.2 `app/assets/app.js`：新增函数签名

放在现有「标签栏」段（第 251–267 行）位置，替换 `tabs` 变量与 click 绑定：

```js
/* ── 底部轮盘：唯一入口 ───────────────────────────────── */
var wheel = mountTabWheel();      // 返回 { setIndex(i, animate) } 或 null（结构缺失时降级）

function mountTabWheel() { ... }  // 见下
function wheelSetIndex(i, animate) { ... }   // 外部（switchTab / resetView / __back）用它同步
function wheelDragStart(e) { ... }
function wheelDragMove(e) { ... }
function wheelDragEnd(e, cancelled) { ... }
```

约束：

- `mountTabWheel()` 自己读 `#tabWheel` 下所有 `.tab`，**不再用全局 `tabs` 变量**；若找不到 `#tabWheel`（老结构）返回 `null` 并退回旧的 click 绑定（防御式降级，避免白屏）。
- `wheel` 内部持有 `pos / target / committed / raf`，**不写进 `S`、不落 `localStorage`**。
- `wheelSetIndex(i, animate)`：`animate=false` 时直接 `pos = target = i`；`animate=true` 时只设 `target` 并启动逼近。**不调 `switchTab`**。
- `switchTab(name)` 保持签名不变，内部改为：
  1. 若 `name === currentTab` 直接 return（既有语义）；
  2. 更新 `currentTab`、`.tab.on`、`aria-current`、页面 `.active`（既有逻辑保留）；
  3. 末尾调 `wheelSetIndex(indexOfTab(name), false)` —— **仅在外部调用时同步轮盘位置**；由轮盘自身发起的切换不要再回写（用一个 `fromWheel` 标记，或让轮盘在自己的 `commit()` 里先设好 `currentTab` 再调一个不触发回写的内部 `applyTab(name)`）。

  推荐做法：把现有 `switchTab` 拆成

  ```js
  function applyTab(name) {         // 纯渲染：currentTab / .on / .active / render
    if (name === currentTab) return false;
    currentTab = name;
    /* …既有 258–263 行… */
    return true;
  }
  function switchTab(name) {        // 外部入口：渲染 + 同步轮盘
    if (!applyTab(name)) return;
    wheelSetIndex(TAB_ORDER.indexOf(name), true);
  }
  ```

  轮盘的 `commit()` 只调 `applyTab(name)` + 反馈音，**不调 `switchTab`**，避免回环。

- `TAB_ORDER = ["ledger","stats","fund","me"]` 用一份常量，`indexOf` 两处共用。

### 8.3 `app.js`：`resetView()` 与 `__back()`

| 行 | 现状 | 改成 |
|---|---|---|
| 1406–1411 `resetView()` | 遍历 `tabs` 切 `.on` | 保留 `.on`/`.active` 逻辑；末尾加 `wheelSetIndex(0, false)`（无动画） |
| 1418–1426 `window.__back()` | `if (currentTab !== "ledger") switchTab("ledger")` | **不改**。`switchTab` 已带轮盘同步（`animate=true`），返回账本时轮盘会滑回去，符合「有过程感」 |
| 1412–1417 `__openLedger()` | 调 `resetView()` | 不改（`resetView` 已同步轮盘） |

### 8.4 `#app` 留白

底栏 71px（+safe-b）→ `padding-bottom: calc(80px + var(--safe-b))`。
390×844 下账本首屏内容不变（多 8px 留白），360×800 下最后一行仍可滚到轮盘上方 9px 处。

### 8.5 事件与清理

| 事件 | 绑定位置 | 处理 |
|---|---|---|
| `pointerdown` | `#tabWheel` | `setPointerCapture`；记录起点、起始 `pos`；不 `preventDefault`（保住纵向滚动） |
| `pointermove` | `#tabWheel` | 先做 6px / 1.15 倍方向判定；成拖动后 1:1 改 `pos`，每整数格发一次反馈 |
| `pointerup` / `pointercancel` | `#tabWheel` | `releasePointerCapture`；`pointercancel` 按「回 `committed`、不切页、不发声」处理 |
| `dragstart` | `#tabWheel` | `preventDefault()`（WebView 里防图片/文字拖拽） |
| `keydown` | `#tabWheel` | `←`/`→` → ±1 项（见 §3.7） |
| `resize` / `orientationchange` | `window` | 重算 `s`、`R` 并 `place()`；**不要**重建 DOM |
| `click` | `.tab` | 指针点击**不单独处理**（统一走 pointer 判定）；只接键盘合成 click（`e.detail === 0`）→ `settleTo(idx)`，避免与拖动重复触发 |

内存：所有监听器在 IIFE 生命周期内，无需解绑；`requestAnimationFrame` 句柄保存在轮盘闭包里，吸附结束时置 0。

### 8.6 版本与构建

- `app/AndroidManifest.xml`：`versionCode` → **40**，`versionName` → **0.39**（用户已同意）。
- 不改 `package`、不改签名配置、不加权限。
- 构建仍只用 `build.ps1 -Version 0.39`（产物 `out/LilCount-0.39.apk`）。

### 8.7 不动的部分

`S` / `save()` / `migrateKey()` / `lilcount.*` 键 / 导入导出 / `renderLedger*` / `renderStats` / `renderFundPage` / `I` 表 / `audio` / `haptic` / 弹层与 `history` 逻辑，全部不改。

---

## 9. 第 4 节 7 条判定（Codex 已定，pi 直接照做）

| # | 问题 | 判定 |
|---|---|---|
| 1 | 可见项数量与间距 | **4 项全部常驻可见**，不做「两侧只露半个」。`s = 0.14×W`（390→54.60，360→50.40），弧半径 `R = 1.85×W`，最大横向位移 **±163.8 / ±151.2px**（居中项 x=0）。 |
| 2 | 选中项是否居中 | **恒居中**。手指拖的是虚拟 `pos`；松手指数逼近 `τ=60ms`，误差 <2px 约 **275ms**；吸附到整数后提交。 |
| 3 | 拖动占比与限流 | **每 54.6px（390）/ 50.4px（360）前进一项**；反馈限流 **90ms**，按整数格变化触发。 |
| 4 | 点击两侧项 | **滚过去**（275ms 有过程感），不瞬移；声音在**落位时**触发一次，拖动过程中不额外响。 |
| 5 | 与纵向滚动冲突 | `touch-action:pan-y`；`|dx|>6 && |dx|>1.15|dy|` 才接管横向；纵向手势交还浏览器，底部区域**允许**页面继续纵向滚动；不加 `touchmove+preventDefault`。 |
| 6 | 图标渲染 | **保留 `index.html` 里的内联 SVG**（逐字不改）。理由：4 个图标已在该处、`I` 表里 `chart/receipt/search` 与现有 tab 图标不完全一致，换注入会改变视觉；轮盘只需要 `.tab-ico` 包裹层。`app.js` 的 `I` 表**不动**。 |
| 7 | 返回键与初始态 | 保留 **`.tab.on`** 作为唯一「当前项」查询点（`switchTab` 258 行、`resetView` 1408 行、`__back` 1421 行都依赖它），同时镜像写 `#tabWheel` 的 `data-active`（`ledger|stats|fund|me`）供 CSS/调试用；轮盘内部 `pos` 不参与判断。 |

---

## 10. 自查（对 `docs/agent/design-spec.md` §5）

- [x] 8 节齐（1 入口 / 2 结构 / 3 交互 / 4 文案 / 5 视觉 / 6 边缘 / 7 验收 / 8 影响面），第 7 节 17 条全部可判真假
- [x] 深色 + 浅色都有：mock 四块屏可逐块切主题；本仓库不提交 `shots/`（截图本地留存）
- [x] 无新色值 / 新字体 / 新依赖；轮盘只用既有 token
- [x] 第 8 节点名了 `index.html` 与 `app.js` 的具体行号与接缝函数（`mountTabWheel` / `wheelSetIndex` / `applyTab` / `switchTab` / `resetView`）
- [x] 文案定稿，无「待定」「参考竞品」
- [x] 第 4 节 7 条判定全部落实（§9）
- [x] 版本 0.39 / versionCode 40 已写明（§8.6）

---

## 11. 设计决定（2026-12-04，Codex 补记）

1. **模糊保留**：静止时相邻项 `blur(0.6px)` 保留；但只在 `.wheel:not(.dragging)` 上生效，拖动中一律 `filter: none`（spec §5.4 已写）。若真机掉帧，降级顺序是 `0.6px → 0.35px → 0`，由 pi 在真机自测时决定并把结论写回回执，不需要再问设计。
2. **360 下最外侧间距**：保持 `s = 0.14W`（最紧约 4.95px），不降到 0.135。理由：4.95px 已满足「完整可见」，再收会让四项挤在一起、失去轮盘的疏密节奏。
3. **版本号**：`versionCode 40` / `versionName 0.39`，用户已同意，写进 Manifest 是 S2 的一部分。
