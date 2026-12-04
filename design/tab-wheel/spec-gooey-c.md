# spec 增补 · 底部导航改「Gooey Nav · 经典胶囊」（C 稿）

> 本文件是 `design/tab-wheel/spec.md` 的**增量覆盖**。原 spec 的 §0 硬约束、§2.1 DOM（四个 `data-tab` 按钮）、§3.1–3.7 的交互契约（拖动阈值、纵向交还、90ms 限流、键盘静音、pointercancel 不提交、返回键抢拖动、per-call silent）**全部继续有效**；本文件只替换「形态 / 几何 / 动效」这三块，冲突时以本文件为准。
>
> 交互原型：`gooey-nav-cnav-2f81.html`（聊天内可点、可横拖、可切深浅与 360）。用户已在三稿中选定 **C · 经典胶囊**。

---

## 1. 形态定稿

| 项 | 值 |
|---|---|
| 布局 | 底部常驻一条 62px 高的导航带（`--wc-h: 62px`），四等分，每格 25% |
| 选中标记 | 一枚**实心墨胶囊**在选中格下方横移，宽 = 格宽 × 0.62，高 38px，垂直居中（top 12px） |
| 胶囊圆角 | `19px`（= 高的一半，正圆端）。**本轮新增的唯一圆角**；其余卡片、弹层、气泡仍保持 `--radius: 0`。既有的 `.switch`（11px 胶囊 + 50% 圆钮，0.36 遗留）不属本轮，见 §9 |
| 图标 / 文字 | 图标 22×22、文字 11px；未选中 `--label3`，选中反白 `--bg` |
| 分隔 | 导航带上沿保留 1px `--sep`；格与格之间**不加**竖线 |
| 投影 | 无。胶囊是纯平面墨块，靠反白文字建立层级 |
| 破例说明 | 原 spec §0.7「无圆角、无投影」对导航轮盘作废；其余控件不受影响 |

---

## 2. 几何与布局

```
导航带：width 100%，height 62px
格子：cell = W / 4
胶囊：w = cell * 0.62，h = 38，top = 12
       left = cell * (index + 0.5) - w / 2
图标：格子内水平居中，icon 中心 y ≈ 22
文字：icon 下 3px，11px / 0.08em
```

- 390 宽：cell 97.5，胶囊 60.45；360 宽：cell 90，胶囊 55.8。四格全部完整可见，不滚动、不裁切。
- 胶囊不越出导航带：index=0 时左缘 = `cell*0.5 - w/2` ≥ 0；index=3 时右缘 ≤ W（360 下各留 17.1px）。

---

## 3. 动效

> **时长硬约束继承原 spec §0.3：整段 160–320ms，落位即切页。** 第一版草稿写过 240+360=600ms，实测点击后 687ms 才换页，手感明显发滞，已作废；以下为定稿数值。

| 阶段 | 时长 | 曲线 |
|---|---|---|
| 起步拉长（宽度 → `|cx-px|+0.62·cell`、`scaleY(.84)`、`skewX(∓4deg)`） | 90ms | 三次 ease-out |
| 收缩落位（宽度回 0.62·cell、`scaleY(1)`、`skewX(0)`） | 168ms（从 72ms 起） | 三次 ease-out |
| 总时长 | **240ms**（实测约 280ms，含 2 帧 rAF 粒度；为首次 AudioContext 预热留余量） | 一次连续时间线，不分段等待 |

- 用 `requestAnimationFrame` 单条时间线插值（不用 `setTimeout` 串联、不用 Web Animations）：老 WebView 上 `element.animate` 覆盖不全，且打断/取消路径复杂。
- 320ms 硬上限：`el >= 240` 即 `land()`，绝不超过 320ms（低帧率设备也兜住）。
- `prefers-reduced-motion: reduce` 或胶囊元素缺失时：跳过拉长，160ms 线性移到目标位。
- 文字颜色过渡 `90ms`，延迟 `30ms`（唯一数值；早先 §4 里那句 140/160ms 作废）。
- 点按迸射：**本轮不做**（可选装饰）。要加时再单独派单，不阻塞状态提交。

### 3.1 冷启动首击：首帧必须 ≤320ms（r2 新增）

`AudioContext` 首次构造是 43–130ms 长任务。**不得在任何手势的 down→up 窗口内构造**：
快速点按（按住 2–45ms）时它会跨过抬起，把 `pointerup` 排队，实测首帧 330.9–416.1ms。

- `pointerdown` **不再**预热 `AudioContext`（撤销上一轮的 `audio.warm()`）。
- 落位音在 `commit()` 里照旧调用；但如果 `AudioContext` 尚未创建，**本次落位不出声**（跳过 `feedback`），
  并在落位帧绘制完成后（两层 `rAF` 之后）才创建。
- 说明：**冷启动后第一次切页没有落位音**，第二次起恢复。这是为 320ms 硬约束付的代价，已与产品侧确认可接受。
- 预热必须受 `S.prefs.sound` 门控：静音用户不为永不发声的 context 付 25–130ms。

---

## 4. 状态与提交时机

| 事件 | 胶囊 | 文字色 | 页面 |
|---|---|---|---|
| 静止 · 选中 | 停在选中格中心 | 选中格 `--bg`（反白），其余 `--label3` | 当前页 |
| 拖动中 | 跟着 `pos` 连续移动、不吸附 | 颜色不跟着手指跳，落位后才换 | **不切页** |
| 吸附中 | 收缩到目标格 | 同上 | 不切页 |
| 落位 | 静止 | 选中格反白 | `applyTab()` + 反馈 |

- **提交时机保持不变**：只在落位后 `applyTab()`；拖动中不渲染目标页。
- 文字反白有 90ms 过渡 + 30ms 延迟（见 §3），与胶囊到位同步；避免手指还在中途时文字先闪白。

---

## 5. 交互契约（继承原 spec，逐条重申）

1. **横向拖动**：`|dx| > 6 && |dx| > 1.15×|dy|` 才成拖动；跟手比例 1:1（`pos` 直接由 `dx/cell` 换算）。
2. **纵向手势**：`|dy| > 8 && |dy| > |dx|` 时放弃本次手势、**不 preventDefault**，页面照常滚动。`touch-action: pan-y`。
3. **点击**：`pointerdown` **不得**调用 `setPointerCapture`（否则按钮收不到 `click`，这是本轮修掉的真 bug）；只有确认成拖动后才捕获，`pointerup/cancel/lostpointercapture` 释放。
4. **拖动后抑制一次 click**：拖完松手浏览器可能补发 click，落地后 60ms 内的 click 一律吞掉。
5. **pointercancel**：只回位到 `committed`，**不切页、不发声**。
6. **返回键 / switchTab 抢页**：先 `cancelDrag()`，回位到当前页，随后松手不再提交。
7. **反馈限流**：跨格与落位共用 90ms 门；键盘（←/→ 与 Enter/Space 合成 click）`silent` 只切页不发声；`silent` 是**单次调用参数**，不做共享状态。
8. **甩动**：松手 `|v| > 0.45 px/ms` 额外走 1 格，仍夹在 `[0,3]`。
9. **无障碍**：容器 `role="tablist"`、按钮 `role="tab"` + `aria-selected` + `aria-current`；容器可 `tabindex="0"` 接 ←/→。

---

## 6. 需删除的旧轮盘视觉

| 旧 | 处理 |
|---|---|
| `.tab` 的弧线 `transform`（`translate3d(x,y) rotate scale`） | 删除。四项固定在各自格位，只改颜色 |
| `data-far` 模糊（`blur(.6/1/1.4px)`） | 删除，连同 `data-far` 属性与 `.wheel.dragging .tab{filter:none}` 一类的覆盖 |
| `.tab-mark`（18×1px 下划线） | 删除，反白文字 + 墨胶囊替代 |
| `.tab` 的 `--mk` / `--mk` opacity | 删除 |
| 吸附的 `τ=60ms` 指数逼近 + 320ms 上限 | 保留 `rAF` 驱动，但 `pos` 只用于胶囊平移；曲线改为 §3 的「拉长 → 落位」并保留 320ms 内落位 |

---

## 7. 命名与接缝（供实现）

```text
# index.html
nav.tabbar > div.wheel#tabWheel > (div.wheel-blob) + (button.tab × 4)
  button.tab > span.tab-ico > svg ; span.tab-txt
```

```js
mountTabWheel()
  place()              // 只写 wheel-blob 的 translate3d / width
  stretchTo(i, from)   // §3 两段式
  setIndex(i, animate)
  cancelDrag()
```
- `wheelBlob` 用 `host.querySelector(".wheel-blob")`，缺失时退化为纯换色（不抛错）。
- `paintTabState()` 继续负责 `.on` / `aria-current` / `#tabWheel[data-active]`，**不改签名**。
- 渐变/位移一律写 `transform` + `width`，不写 `left`（避免布局抖动）。

---

## 8. 验收（可判真假）

1. 360 / 390 两档：`#tabWheel` 内 4 个 `.tab` 全部可见，无横向滚动（`scrollWidth === clientWidth`）。
2. 胶囊在 index=0..3 时：左缘 ≥ 0、右缘 ≤ W，误差 ≤ 0.5px。
3. 点第 3 项：`on` / `aria-selected` / `#p-fund.active` 同时切换；胶囊落位误差 ≤ 1px；页面在落位那一刻才切。
4. 拖动 120px 后 `pointercancel`：页面不切、`.on` 不变、无新增 `audio.key()`。
5. 拖动中 `__back()`：立刻回账本，随后 `pointerup` 不再切回。
6. 键盘 → 键：吸附期含 `.settling`，落位后移除；`tones === 0`。
7. 纵向手势（`dy=60, dx=8`）：不切页、不产生胶囊位移。
8. `prefers-reduced-motion` 下无拉长动画，位置仍在 320ms 内落位。**常规路径同样不得超 320ms**：点击到 `p-*` 变 active 的实测值 ≤ 320ms。
9. `index.html` 十六进制色值数量仍为 43；`app.js` 新增行 0 个十六进制。
10. 深浅两套下胶囊分别为 `--label` 墨块 / 反白 `--bg` 文字，且 `html[data-scheme]` 切换后无需重绘 JS。
11. 触摸（`Input.dispatchTouchEvent`，真实输入管线）从左向右慢拖 / 快拖各一组：胶囊逐帧跟手（`38.02 → 57.52 → 77.02 → 96.53 → 116.03`），松手落位到预期项并切页。**不能用鼠标事件代替触摸验证**：触摸有隐式捕获，`lostpointercapture` 的冒泡会被误判成取消（r2 blocker）。
12. 冷启动（全新 target）快速点按（按住 ≤45ms）≥20 次：`pointerup.timeStamp` → `#p-*.active` 后第一个 `rAF` ≤ 320ms，且 `pointerup` 的 handler 延迟 ≤ 60ms。
13. 无 JS（屏蔽 `app.js`）时：选中项可读（不是纸色字压纸色底），且有静态选中标记（不依赖 JS）。

---

## 9. 已知例外（不在本轮范围）

| 项 | 说明 |
|---|---|
| `.switch` 11px / 50% 圆角 | 0.36 遗留，本轮未触碰。与「除 `.wheel-blob` 外无圆角」字面不符，记 `PROJECT.md §11` 待办；要收口需用户单独拍板 |
| 首次切页无落位音 | 见 §3.1；冷启动后第一次切页静音，第二次起恢复 |
| 真机 WebView | 触摸拖动、首次 `AudioContext` 耗时、落位音可闻性都需真机复验 |
