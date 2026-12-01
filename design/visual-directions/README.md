# visual-directions · 三套视觉方向（选稿用）

> 状态：**预选稿**，不是实现契约。选定一套后，才按 `docs/agent/design-spec.md` 出正式
> `design/<feature>/spec.md`（含 token、结构与验收），再交 pi 实现。

| 方向 | 气质 | 主色 | 适合 |
|---|---|---|---|
| A · 素纸 `a-quiet.html` | 编辑感、留白、细线分隔 | 米白 / 墨黑 / 墨绿 | 想要「安静、不像工具」 |
| B · 层叠 `b-stack.html` | iOS 卡片、圆润、轻阴影 | 系统灰 / 白卡 / 系统蓝 | 想保留现在的熟悉感但更精致 |
| C · 仪表 `c-grid.html` | 数据面板、等宽数字、深色 | 近黑 / 石板 / 青绿 | 想要「专业、看得快」 |

每套都包含 **账本** 与 **统计** 两屏，同一天、同一批数据，便于横向比较。

## 打开方式

直接双击 `index.html`（纯静态，无依赖）；或用任意静态服务器：

```powershell
python -m http.server 8080 --directory design/visual-directions
```

## 说明

- A / C 的配色与字体是本轮**新增提案**，选中后会写入正式 spec 的「新增 token」节并请你确认；
  B 基本沿用现有 token。
- 三套都保持：4 个 tab（账本 / 统计 / 查询 / 我的）、今日/本月切换、7 天柱、分类、最近。
- 交互只是静态示意；真实动效统一 160–320ms、`cubic-bezier(.32,.72,0,1)`。
