# design/ —— 设计产物（Codex 产出，pi 只读）

```
design/
  <feature>/                 feature 用小写连字符：fund-cache、year-share
    spec.md                  实现依据（8 节，见 ../docs/agent/design-spec.md）
    review-YYYYMMDD.md       Codex 新会话的评审结论
```

## 规则

- **spec.md 是合同**：没有它就开工 = 违规（见 `AGENTS.md` §2 第 6 条）。
- 截图只在本地留存，不入公开仓库；spec 里用文字描述状态与验收点。
- 只引用既有 token，新增色值/字体/依赖要单列"新增 token"节并由用户点头。
- OpenMotion 工程本身不入库，只入 spec + 截图；单张图 ≤ 500KB。
- 评审结论由 Codex 写在这个目录，pi 不修改它（只能回执说明处理方式）。
- 本目录的写入权限：`design/**` 归 Codex；pi 仅读（改 spec 需求走 orchestration 消息请 Codex 改）。
