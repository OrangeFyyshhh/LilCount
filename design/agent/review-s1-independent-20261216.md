# S3 独立复核 · S1（数据层 `localStorage` → SQLite）

> 2026-12-16 · Codex **新会话**，只读 · 对象：`main` @ `685e865`（`9dfa351` 合并 + 上一份评审），实现提交 `e6626e9`；均未 push
> 合同 `design/agent/spec-s1-data.md`；边界 `docs/agent/split/20261216-s1-data.md`；对照 `design/agent/review-s1-20261216.md`
> 工作树里 pi 未提交的 `.gitignore`（+`.kotlin/`）、`PROJECT.md §12.13/§12.19` 与新增 `docs/agent/split/20261216-s2-runtime.md`
> **不是评审对象**，只进 §7 脱敏核查。

## 结论

**changes-required**：2 条阻塞（B1 只读 SQL 边界可绕过、B2 导入原型键导致内存/库/镜像不一致），
外加 3 条随修复补的验收缺口（G-1..G-3）。与上一份评审（`approve`）的分歧只有这一处，但属硬分歧：
`sqlQuery` 是 agent 唯一的账本入口（`AGENTS.md §1`），B1 让它可读全库 schema、库文件绝对路径与内部 `meta`。
上一份评审的 56 条探针没有「单引号表源 + 别名」形态，属覆盖缺口而非判断失误。

本评审在 `main` 上独立重跑 `node --check` / 20 个单测 / `build.ps1`；把 `SqlTool.kt`+`Schema.kt` 单独编译后调用
**真实** `staticCheck()`；并在 API 36 模拟器上用已装的 0.40.0 APK（`lastUpdateTime` 与上轮一致）经 WebView DevTools
直打 `Native.*` 桥复现。§1–§5 均为原始输出。

## 1. 独立重跑

```
$ node --check app/assets/app.js
node_exit=0

$ .\gradlew.bat testDebugUnitTest --no-daemon --offline --rerun-tasks
> Task :app:testDebugUnitTest
BUILD SUCCESSFUL in 41s
30 actionable tasks: 30 executed
S1DataStoreTest: tests=13 failures=0 errors=0 time=7.853
S1SqlToolExecTest: tests=4 failures=0 errors=0 time=5.405
SqlToolStaticTest: tests=3 failures=0 errors=0 time=0.004
system-out: "S1 FTS 探测（Robolectric SDK 34）: icu…" / "S1 超时实测: 5007 ms…"

$ .\build.ps1 -Version 0.40.0
SDK      36.0.0 / android-36
JDK      <jdk>
KEYSTORE <toolchain>\<keystore> (alias lilcount)
package: name='com.orangefish.lilcount' versionCode='42' versionName='0.40.0' ... compileSdkVersion='36'
application-label:'LilCount'
OK  <repo>\out\LilCount-0.40.0.apk  (945 KB)
BUILD SUCCESSFUL in 13s
Signer #1 certificate SHA-256 digest: 255f63d8c75e579c6c23258b86f475b636aae192449ad1abff8363f328033d28
```

全绿，但两条缺陷都在现有断言之外——单测通过不构成 S1 可用。

## 2. 只读 SQL 边界（阻塞 B1）

### 2.1 真实 `staticCheck()` 探针

`Schema.kt`+`SqlTool.kt` 用 kotlinc 2.3.20 对 `android-36/android.jar` 编译，调用未改动的 `SqlTool.staticCheck`
（`out/indep/Probe.kt`，不入库；`PASS` = 返回 `null` 即放行）：

```
PASS SELECT * FROM 'sqlite_master' ledger  => null
PASS SELECT * FROM 'pragma_database_list' ledger  => null
PASS SELECT * FROM 'pragma_table_info'('ledger')  => null
PASS SELECT * FROM ledger, 'meta' ledger  => null
PASS SELECT * FROM 'sqlite_temp_master' ledger  => null
DENY SELECT * FROM sqlite_master ledger  => 拒绝系统表 sqlite_master
DENY SELECT * FROM sqlite_master  => 拒绝系统表 sqlite_master
DENY SELECT * FROM "sqlite_master"  => 表源只允许裸标识符或 (SELECT …)
PASS SELECT * FROM 'meta'  => null
PASS SELECT * FROM ledger  => null
```

根因：`staticCheck` 的单引号分支只当字符串字面量跳过，**从不检查 `expectSource[depth]`/`sourceDone[depth]`**；
SQLite 允许字符串字面量出现在 `FROM`/`JOIN` 的表名位置，于是第 2 层 `EXPLAIN QUERY PLAN` 只看到别名。
`python sqlite3 3.50.4` 侧确认语法合法且计划显示别名：

```
FROM 'sqlite_master' ledger            => ['SCAN ledger']
FROM 'pragma_database_list' ledger     => ['SCAN ledger VIRTUAL TABLE INDEX 0:']
FROM 'pragma_table_info'('ledger')     => ['SCAN pragma_table_info VIRTUAL TABLE INDEX 0:']
FROM ledger, 'meta' ledger             => ['SCAN ledger', 'SCAN ledger']
```

### 2.2 设备直打桥（`Native.sqlQuery`，已装 0.40.0）

```
>>> Native.dataMode()
"sqlite"
>>> Native.sqlQuery("SELECT * FROM 'sqlite_master' ledger")
{"ok":true,"columns":["type","name","tbl_name","rootpage","sql"],"rows":[["table","ledger","ledger",3,
"CREATE TABLE ledger (...)"],["index","sqlite_autoindex_ledger_1",...],["table","portfolio",...],
["table","pref",...],["table","meta","meta",11,"CREATE TABLE meta (...)"],["view","v_month",...],
["view","v_cat",...]],"rows_returned":14,"truncated":false}
>>> Native.sqlQuery("SELECT * FROM 'pragma_database_list' ledger")
{"ok":true,"columns":["seq","name","file"],"rows":[[0,"main","/data/data/<pkg>/files/lilcount.db"]],...}
>>> Native.sqlQuery("SELECT * FROM 'meta' ledger")
{"ok":true,"columns":["key","value"],"rows":[["migrate_skipped","0"],["fts_tokenizer","icu"]],...}
>>> Native.sqlQuery("SELECT * FROM ledger, 'meta' ledger")
{"ok":true,"columns":["id",...,"key","value"],"rows":[4 行（账本 × meta 交叉）],...}
>>> Native.sqlQuery("SELECT * FROM (SELECT * FROM 'sqlite_master' ledger)")
{"ok":true,...,"rows":[14 行全部 schema],...}
>>> Native.sqlQuery("SELECT * FROM ledger WHERE id IN (SELECT name FROM 'sqlite_master' ledger)")
{"ok":true,...,"rows":[],"rows_returned":0}
>>> Native.sqlQuery("SELECT * FROM ledger WHERE EXISTS (SELECT 1 FROM 'pragma_database_list' ledger)")
{"ok":true,...,"rows":[2 行账本],"rows_returned":2}
>>> Native.sqlQuery("SELECT * FROM 'pragma_database_list' ledger LIMIT 1")
{"ok":true,"columns":["seq","name","file"],"rows":[[0,"main","/data/data/<pkg>/files/lilcount.db"]],...}
```

**成立**：schema、库绝对路径、`meta` 内部状态全部可读，子查询/`IN`/`EXISTS` 位置同样可绕过。
不带单引号的写法仍被挡（防线本身有效，只漏一个状态位）：`FROM sqlite_master ledger` → `拒绝系统表`；
`FROM 'sqlite_master'`（无别名）→ 计划层 `sqlite_master`；`FROM "sqlite_master"` → `表源只允许裸标识符`；
`FROM 'meta' AS t` / `FROM 'sqlite_master' m` → `E_DENY`；`NATURAL JOIN 'meta'` / `FROM (SELECT * FROM 'meta')` → 计划层；
`'pragma_table_info'('ledger') ledger` → `表别名不支持`；`'pragma_journal_mode'('delete')` → 计划层；`'ledger'` 合法。

### 2.3 资源边界（独立复跑，通过）

```
>>> Native.dataApply(import 300 行，含 1 条 9000 字备注) → "ok"
>>> Native.sqlQuery('SELECT id FROM ledger ORDER BY ts')
{"rows_returned":200,"truncated":true,"first":"r1","last":"r200","has201":false}
>>> Native.sqlQuery("SELECT note FROM ledger WHERE id='r7'")
{"ends":"备…[truncated]","bytes":8204}
>>> Native.sqlQuery('SELECT count(*) FROM ledger, ledger, ledger, ledger, ledger')
{"ms":5003,"out":"ERROR E_SQL: interrupted (code 9 SQLITE_INTERRUPT)"}
>>> Native.sqlQuery('SELECT nope FROM ledger')
"ERROR E_SQL: no such column: nope (code 1 SQLITE_ERROR): , while compiling: EXPLAIN QUERY PLAN ...\nhint: ..."
>>> Native.sqlQuery('SELECT count(*) AS n FROM ledger')      // 拒绝/超时后仍可用
{"ok":true,"columns":["n"],"rows":[[300]],"rows_returned":1,"truncated":false}
```

## 3. 导出 / 导入（阻塞 B2）

### 3.1 原型键导致三方不一致（设备复现）

`app.js:155` 用 `var seen = {}` 去重：`seen["constructor"]` 命中 `Object.prototype.constructor`（truthy），
首条即进「替换已有元素」分支而 `out` 无对应元素 → 整条丢弃。`node` 纯 JS 复现：

```
["constructor"] -> out=0 []        ["toString"] -> out=0 []
["hasOwnProperty"] -> out=0 []     ["valueOf"] -> out=0 []
["__proto__"] -> out=0 []          ["__proto__","__proto__"] -> out=0 []
["x","x"] -> out=1 [{"id":"x","ts":2,...}]      // 普通 id「后者胜」正常
```

设备走真实导入 UI（`#rowImport` → `#dataArea` → `#dataAction`）：

```
导入前库: [["1797424999797-m0n73",999],["bigcell",123]]
导入 {constructor 1.11, toString 2.22, normal-a 3.33}
库内: [["constructor","proto-ctor"],["toString","proto-tostr"],["normal-a","normal"]]   // 原生 3 条
导出: {"ledger":[{"id":"normal-a",...,"note":"normal"}],...}                            // 只剩 1 条
镜像: mirrorIds=["normal-a"]                                                           // 也被写成 1 条
```

进一步复现「镜像被写坏 → 重建时库也跟着丢」：

```
导入 {constructor, normal-z} 后: 库=["constructor","normal-z"] 镜像=["normal-z"]
删除 db 三件并冷启动重迁: 库=["normal-z"]           // 丢 1 条，且无任何提示
```

**成立**：原生 `INSERT OR REPLACE` 保留，内存 `S` 丢；导出以 `S` 为源（§3.5 已知偏差）→ 导出静默丢记录；
`save()` 又把 1 条写回 `lilcount.v1`，下一次 `user_version=0`/`dataEnable()`/删库重建时**库也被对齐成 1 条**。
触发条件是 id 恰为 `constructor`/`toString`/`hasOwnProperty`/`valueOf`/`__proto__` 等原型键（外部备份、手改、将来 agent 生成 id）。

### 3.2 其余导入导出项（设备复跑，通过）

0.40 式备份（缺 `portfolio`、含 `foods`、缺 `kind`/`cat`）导入成功且缺 `kind` 归 `expense`；负数金额整包拒绝
（`{ok1,bad(-5)}` → 库内仍 3 条，随后合法包才变 1 条）；`prefs` 只合并出现的键（`sound=false` 保留、
`haptic` 被覆盖为 false）；导出形状 `{ledger,portfolio,prefs}`、`amount` 为元、`ts ASC, id ASC`、不含 `meta`；
`dataDirty` 守卫有效（导入 1 笔后注入空快照，导出仍是该笔）。数值 id 两侧都转字符串（`{id:1}` → `"1"`），无分歧。

## 4. 迁移 / 回滚 / FTS（独立复跑）

**迁移**（9 键 fixture：`lilcount.v1` 6 条含缺 id、重复 id `m1`、`ts:"bad"`、负金额、`save`；+5 个 `lilcount.*`
旧键 +3 个 `strangeluv.*`；删库后冷启动）：

```
库: ["legacy-1-1735776000000",0,"expense","other","2025-01-02","2025-01"]
    ["m1",500,"income","other","2025-01-03","2025-01"]  ["m6",700,"save","emergency","2025-01-05","2025-01"]
meta: fts_tokenizer=icu, migrate_skipped=2   pref: haptic=true, scheme="dark", sound=false
portfolio: ["000001","x","{\"code\":\"000001\",\"name\":\"x\",\"extra\":\"keep\"}",0]
user_version=1；files/ 只有 lilcount.db/-wal/-shm；localStorage 9 键值一字不差
```

**幂等**：`user_version` 改回 0 再冷启动 → `user_version=1`、`COUNT=3`、`SUM=1200`、`migrate_skipped=2`（不翻倍）。

**回滚**：
```
dataRollback() -> "ok"; mode="local"; sqlQuery -> "ERROR E_DENY: 数据层未就绪（local 模式或迁移未完成）"
files/ 变空（db/-wal/-shm 全删）；localStorage 键不变；lilcount.data.xml mode=local
local 下 dataBootstrap(raw) -> mode 仍 local、files/ 仍空（不建库）
dataEnable(raw) -> "ok"，mode=sqlite，重建后 COUNT=1 与镜像一致
```
长按 1.2 s 门禁与两条确认框文案属触摸手势，本轮未做触摸注入（`bindRollbackGesture`/`Bridge.dataConfirm` 与上轮一致，未改动）。

**FTS**：`meta.fts_tokenizer=icu`（API 36 落库）；单测 `ftsUnknownTokenizerFallsBackToBigramAndPersists` 证明只有
`unknown tokenizer` 落 `bigram`，其它语法异常返回 `null` 不静默切换。**API 24 未验证**，如实保留，不计通过。

## 5. 越界与契约变更

```
$ git diff --numstat ded8e12 9dfa351 -- app/AndroidManifest.xml app/res app/assets/index.html build.ps1 settings.gradle.kts build.gradle.kts
（空输出）
```

`Manifest`/`res/**`/`index.html`/`build.ps1`/`settings.gradle.kts`/根 `build.gradle.kts` 零改动。
`app.js` 的 143 行新增全在数据路径（`save(op)`、`dataBootstrap`、`__dataReady`、导入导出、清空、回滚手势），
未顺手改 `renderLedger`/`renderStats`/布局/token——但导入规范化辅助函数（`normRec`/`importNormalize`）正是 B2 所在。
契约变更 5 项均有批准记录（`ded8e12`、`0e0dab2`、派单原文、`worker_done` 声明的 `dataConfirm`），无超范围改动。

## 6. 结论（逐条编号）

### 阻塞项

**B1 · 只读 SQL 静态边界被单引号表源 + 别名绕过（安全，agent 唯一数据入口）**
`staticCheck` 的单引号分支未检查表源状态位；SQLite 允许字符串字面量当表名，别名让计划层失效。
**修复验收（新断言必须在旧代码上变红）**：
1. `SqlToolStaticTest`：`FROM 'sqlite_master' ledger`、`FROM 'pragma_database_list' ledger`、`FROM 'meta' ledger`、
   `FROM ledger, 'meta' ledger`、`FROM (SELECT * FROM 'sqlite_master' ledger)`、
   `... IN (SELECT name FROM 'sqlite_master' ledger)` 六条 `staticCheck != null`；而 `'ledger'`、
   `WHERE note='x'`、`WHERE cat IN ('food','ride')`、`LIKE '%a%'` 仍 `null`（非表源位置的字符串不受影响）。
2. `S1SqlToolExecTest`：`ds.sqlQuery("SELECT * FROM 'sqlite_master' ledger")` 与
   `ds.sqlQuery("SELECT * FROM 'pragma_database_list' ledger")` 返回 `ERROR E_DENY`，且拒绝后合法查询仍成功。
3. 设备复跑 §2.2 的 8 条探针全部 `E_DENY`，贴原始输出。

**B2 · 导入规范化用原型键做去重表，内存/库/镜像三方不一致**
`app.js:155` 的 `seen = {}` 对原型键 id 判真，整条丢弃；原生保留、导出丢、镜像被写坏、重建时库也跟着丢。
**修复验收（新断言必须在旧代码上变红）**：
1. 纯 JS 断言：id 分别为 `constructor/toString/hasOwnProperty/valueOf/__proto__` 的 5 条输入，
   `importNormalize` 输出长度 = 5；普通重复 id 仍「后者胜」且长度 1。
2. 端到端（设备或 jsdom）：导入这 5 条 → 库内 5 条、导出 5 条、`lilcount.v1` 镜像 5 条，三者相等；
   删库冷启动重迁后仍是 5 条。
3. 去重表改 `Object.create(null)` 或 `Map`；建议同时让 `save()` 检查 `dataApply` 返回值，避免再次静默。

### 随修复补的验收缺口

**G-1** 上轮 56 条探针无「单引号表源」形态，也未断言「引号字符串出现在表源位置」被拒——B1 由此漏网，修复时固化为断言。
**G-2** `importValid` 只校验「能否规范化」，不校验 JS 去重结果条数；补「`importNormalize(x).length` 与原生 `COUNT(*)` 相等」断言。
**G-3** 单测只覆盖原生侧，JS 侧 `normRec`/`importNormalize` 无任何自动化断言；B2 修复后至少把纯函数做成可在 `node` 直接测的形态。

### 通过项（独立确认）

迁移（条数/金额/坏行/缺字段/重复 id/时区补零/旧键保留/`filesDir` 干净/幂等）、导出形状与排序、0.40 旧备份兼容、
`prefs` 只合并出现键、负数整包拒绝且库不变、200 行 + `truncated` + 第 201 行不泄漏、单格 8 KB 截断、5 s 超时、
原始报错回传、被拒后合法查询可用、回滚删三件 + `E_DENY` + 重建条数一致、`dataDirty` 守卫、契约变更均有批准、
越界文件零改动、G 项通过。

## 7. G 项 · 脱敏核查（`AGENTS.md §10.6`，原始输出）

在 `main` @ `685e865`（含 pi 未提交改动）上执行。

### G1 本机绝对路径 / 用户名

```
$ git grep -n -I -E '([A-Za-z]:[\\/][^\\/]|/Users/|/home/[A-Za-z])' -- . ':!out' ':!dl'
AGENTS.md:197:| 本机指纹 | 绝对路径（`D:\RuoYi\…`、`C:\Users\<name>\…`、`/home/<name>/…`）、用户名、机器名、hostname、内网 IP、MAC 地址、ADB 设备序列号、剪贴板内容、浏览器 profile 路径 |
AGENTS.md:240:git grep -n -I -E '([A-Za-z]:[\\/][^\\/]|/Users/|/home/[A-Za-z])' -- . ':!out' ':!dl'
design/agent/review-s0-20261216.md:138:$ git grep -n -I -E '([A-Za-z]:[\\/][^\\/]|/Users/|/home/[A-Za-z])' -- . ':!out' ':!dl'
design/agent/review-s0-20261216.md:139:AGENTS.md:194:| 本机指纹 | 绝对路径（`D:\RuoYi\…`、`C:\Users\<name>\…`、`/home/<name>/…`）、用户名、机器名、hostname、内网 IP、MAC 地址、ADB 设备序列号、剪贴板内容、浏览器 profile 路径 |
design/agent/review-s0-20261216.md:140:AGENTS.md:237:git grep -n -I -E '([A-Za-z]:[\\/][^\\/]|/Users/|/home/[A-Za-z])' -- . ':!out' ':!dl'
design/agent/review-s0-20261216.md:141:design/tab-wheel/review-gooey-c-20261205-r7.md:81:$ git grep -n -I -E '([A-Za-z]:[\\/][^\\/]|/Users/|/home/[A-Za-z])' e1b8353 -- . ':!out' ':!dl'
design/agent/review-s0-20261216.md:142:design/tab-wheel/review-gooey-c-20261205-r7.md:82:e1b8353:AGENTS.md:172:| 本机指纹 | 绝对路径（`D:\RuoYi\…`、`C:\Users\<name>\…`、`/home/<name>/…`）…
design/agent/review-s0-20261216.md:143:design/tab-wheel/review-gooey-c-20261205-r7.md:83:e1b8353:AGENTS.md:215:git grep -n -I -E '([A-Za-z]:[\\/][^\\/]|/Users/|/home/[A-Za-z])' -- . ':!out' ':!dl'
design/agent/review-s0-20261216.md:144:前两条各 2 行命中全部是 `AGENTS.md` 自身的规则说明与命令原文（`D:\RuoYi\…` 是 §10.2 允许的占位写法），基线已有，非本次引入；第三条空。
design/agent/review-s0-20261216.md:145:对 `git diff 2c62a7b e1b8353` 的新增行再筛一遍（盘符路径 / `sk-` / `LTAI` / `AKIA` / `ghp_` / `/Users/` / `/home/`）：无输出。
design/agent/review-s1-20261216.md:190:均无本机绝对路径、用户名或仓库所在盘符（按 §10.1 的盘符路径 / `/Users/` / `/home/` / 用户名模式逐个匹配，命中 0）。
design/agent/review-s1-20261216.md:199:$ git grep -n -I -E '([A-Za-z]:[\\/][^\\/]|/Users/|/home/[A-Za-z])' -- . ':!out' ':!dl'
design/agent/review-s1-20261216.md:200:AGENTS.md:197:| 本机指纹 | 绝对路径（`D:\RuoYi\…`、`C:\Users\<name>\…`、`/home/<name>/…`）、用户名、机器名、hostname、内网 IP、MAC 地址、ADB 设备序列号、剪贴板内容、浏览器 profile 路径 |
design/agent/review-s1-20261216.md:201:AGENTS.md:240:git grep -n -I -E '([A-Za-z]:[\\/][^\\/]|/Users/|/home/[A-Za-z])' -- . ':!out' ':!dl'
design/agent/review-s1-20261216.md:202:design/agent/review-s0-20261216.md:138:$ git grep -n -I -E '([A-Za-z]:[\\/][^\\/]|/Users/|/home/[A-Za-z])' -- . ':!out' ':!dl'
design/agent/review-s1-20261216.md:203:design/agent/review-s0-20261216.md:139:AGENTS.md:194:| 本机指纹 | 绝对路径（`D:\RuoYi\…`、`C:\Users\<name>\…`、`/home/<name>/…`）、用户名、机器名、hostname、内网 IP、MAC 地址、ADB 设备序列号、剪贴板内容、浏览器 profile 路径 |
design/agent/review-s1-20261216.md:204:design/agent/review-s0-20261216.md:140:AGENTS.md:237:git grep -n -I -E '([A-Za-z]:[\\/][^\\/]|/Users/|/home/[A-Za-z])' -- . ':!out' ':!dl'
design/agent/review-s1-20261216.md:205:design/agent/review-s0-20261216.md:141:design/tab-wheel/review-gooey-c-20261205-r7.md:81:$ git grep -n -I -E '([A-Za-z]:[\\/][^\\/]|/Users/|/home/[A-Za-z])' e1b8353 -- . ':!out' ':!dl'
design/agent/review-s1-20261216.md:206:design/agent/review-s0-20261216.md:142:design/tab-wheel/review-gooey-c-20261205-r7.md:82:e1b8353:AGENTS.md:172:| 本机指纹 | 绝对路径（`D:\RuoYi\…`、`C:\Users\<name>\…`、`/home/<name>/…`）…
design/agent/review-s1-20261216.md:207:design/agent/review-s0-20261216.md:143:design/tab-wheel/review-gooey-c-20261205-r7.md:83:e1b8353:AGENTS.md:215:git grep -n -I -E '([A-Za-z]:[\\/][^\\/]|/Users/|/home/[A-Za-z])' -- . ':!out' ':!dl'
design/agent/review-s1-20261216.md:208:design/agent/review-s0-20261216.md:144:前两条各 2 行命中全部是 `AGENTS.md` 自身的规则说明与命令原文（`D:\RuoYi\…` 是 §10.2 允许的占位写法），基线已有，非本次引入；第三条空。
design/agent/review-s1-20261216.md:209:design/agent/review-s0-20261216.md:145:对 `git diff 2c62a7b e1b8353` 的新增行再筛一遍（盘符路径 / `sk-` / `LTAI` / `AKIA` / `ghp_` / `/Users/` / `/home/`）：无输出。
design/agent/review-s1-20261216.md:210:design/tab-wheel/review-gooey-c-20261205-r7.md:81:$ git grep -n -I -E '([A-Za-z]:[\\/][^\\/]|/Users/|/home/[A-Za-z])' e1b8353 -- . ':!out' ':!dl'
design/agent/review-s1-20261216.md:211:design/tab-wheel/review-gooey-c-20261205-r7.md:82:e1b8353:AGENTS.md:172:| 本机指纹 | 绝对路径（`D:\RuoYi\…`、`C:\Users\<name>\…`、`/home/<name>/…`）…
design/agent/review-s1-20261216.md:212:design/tab-wheel/review-gooey-c-20261205-r7.md:83:e1b8353:AGENTS.md:215:git grep -n -I -E '([A-Za-z]:[\\/][^\\/]|/Users/|/home/[A-Za-z])' -- . ':!out' ':!dl'
design/agent/review-s1-20261216.md:213:design/tab-wheel/review-gooey-c-20261205-r7.md:92:前两条各 2 行命中全部是 `AGENTS.md` 自身的规则说明与命令原文（`D:\RuoYi\…` 是 §10.2 允许的占位写法），基线已有，非本次引入；第三条空。
design/agent/review-s1-20261216.md:214:design/tab-wheel/review-gooey-c-20261205-r7.md:93:对 `git diff 2c62a7b e1b8353` 的新增行再筛一遍（盘符路径 / `sk-` / `LTAI` / `AKIA` / `ghp_` / `/Users/` / `/home/`）：无输出。
design/agent/review-s1-20261216.md:217:判定：15 行命中全部是 `AGENTS.md` 自身的规则说明 / 命令原文（§10.2 允许的 `D:\RuoYi\…`、`C:\Users\<name>\…` 占位写法）
design/agent/review-s1-20261216.md:219:（盘符路径 / `/Users/` / `/home/` / 密钥前缀）：**无输出**。
design/tab-wheel/review-gooey-c-20261205-r7.md:81:$ git grep -n -I -E '([A-Za-z]:[\\/][^\\/]|/Users/|/home/[A-Za-z])' e1b8353 -- . ':!out' ':!dl'
design/tab-wheel/review-gooey-c-20261205-r7.md:82:e1b8353:AGENTS.md:172:| 本机指纹 | 绝对路径（`D:\RuoYi\…`、`C:\Users\<name>\…`、`/home/<name>/…`）…
design/tab-wheel/review-gooey-c-20261205-r7.md:83:e1b8353:AGENTS.md:215:git grep -n -I -E '([A-Za-z]:[\\/][^\\/]|/Users/|/home/[A-Za-z])' -- . ':!out' ':!dl'
design/tab-wheel/review-gooey-c-20261205-r7.md:92:前两条各 2 行命中全部是 `AGENTS.md` 自身的规则说明与命令原文（`D:\RuoYi\…` 是 §10.2 允许的占位写法），基线已有，非本次引入；第三条空。
design/tab-wheel/review-gooey-c-20261205-r7.md:93:对 `git diff 2c62a7b e1b8353` 的新增行再筛一遍（盘符路径 / `sk-` / `LTAI` / `AKIA` / `ghp_` / `/Users/` / `/home/`）：无输出。
```

判定：34 行命中全部是 `AGENTS.md` 规则原文 / 命令原文与既有评审的逐字引用（`D:\RuoYi\…`、`C:\Users\<name>\…`
是 §10.2 允许的占位写法），**基线已有，非 S1 引入**。S1 新增行与工作树未提交改动单独再筛：

```
$ git diff ded8e12 9dfa351 | Select-String -Pattern '[A-Za-z]:[\\/][^\\/]|/Users/|/home/[A-Za-z]'
（无输出）
$ rg -n -I -e '[A-Za-z]:[\\/][^\\/]' -e '/Users/' -e '/home/[A-Za-z]' .gitignore PROJECT.md docs/agent/split/20261216-s2-runtime.md
（无输出，exit=1）
```

### G2 常见密钥前缀

```
$ git grep -n -I -E '(sk-[A-Za-z0-9_-]{16,}|sk-ant-|sk-proj-|AIza[0-9A-Za-z_-]{30,}|ghp_[A-Za-z0-9]{30,}|github_pat_|AKIA[0-9A-Z]{16}|LTAI[0-9A-Za-z]{12,}|xox[baprs]-)'
AGENTS.md:195:| 代码托管凭据 | GitHub PAT（`ghp_…` / `github_pat_…`）、Gitee 私人令牌 / `checkGitee` 账号口令、`gh` 的 `hosts.yml`、SSH 私钥、`~/.git-credentials`、Windows `cmdkey` 里的 git 凭据 |
AGENTS.md:242:git grep -n -I -E '(sk-[A-Za-z0-9_-]{16,}|sk-ant-|sk-proj-|AIza[0-9A-Za-z_-]{30,}|ghp_[A-Za-z0-9]{30,}|github_pat_|AKIA[0-9A-Z]{16}|LTAI[0-9A-Za-z]{12,}|xox[baprs]-)'
design/agent/review-s0-20261216.md:154:$ git grep -n -I -E '(sk-[A-Za-z0-9_-]{16,}|sk-ant-|sk-proj-|AIza[0-9A-Za-z_-]{30,}|ghp_[A-Za-z0-9]{30,}|github_pat_|AKIA[0-9A-Z]{16}|LTAI[0-9A-Za-z]{12,}|xox[baprs]-)' -- . ':!out' ':!dl'
design/agent/review-s0-20261216.md:155:AGENTS.md:192:| 代码托管凭据 | GitHub PAT（`ghp_…` / `github_pat_…`）、Gitee 私人令牌 / `checkGitee` 账号口令、`gh` 的 `hosts.yml`、SSH 私钥、`~/.git-credentials`、Windows `cmdkey` 里的 git 凭据 |
design/agent/review-s0-20261216.md:156:AGENTS.md:239:git grep -n -I -E '(sk-[A-Za-z0-9_-]{16,}|sk-ant-|sk-proj-|AIza[0-9A-Za-z_-]{30,}|ghp_[A-Za-z0-9]{30,}|github_pat_|AKIA[0-9A-Z]{16}|LTAI[0-9A-Za-z]{12,}|xox[baprs]-)'
design/agent/review-s0-20261216.md:157:design/tab-wheel/review-gooey-c-20261205-r7.md:85:$ git grep -n -I -E '(sk-[A-Za-z0-9_-]{16,}|sk-ant-|…|xox[baprs]-)' e1b8353 -- . ':!out' ':!dl'
design/agent/review-s0-20261216.md:158:design/tab-wheel/review-gooey-c-20261205-r7.md:86:e1b8353:AGENTS.md:170:| 代码托管凭据 | GitHub PAT（`ghp_…` / `github_pat_…`）…
design/agent/review-s1-20261216.md:224:$ git grep -n -I -E '(sk-[A-Za-z0-9_-]{16,}|sk-ant-|sk-proj-|AIza[0-9A-Za-z_-]{30,}|ghp_[A-Za-z0-9]{30,}|github_pat_|AKIA[0-9A-Z]{16}|LTAI[0-9A-Za-z]{12,}|xox[baprs]-)'
design/agent/review-s1-20261216.md:225:AGENTS.md:195:| 代码托管凭据 | GitHub PAT（`ghp_…` / `github_pat_…`）、Gitee 私人令牌 / `checkGitee` 账号口令、`gh` 的 `hosts.yml`、SSH 私钥、`~/.git-credentials`、Windows `cmdkey` 里的 git 凭据 |
design/agent/review-s1-20261216.md:226:AGENTS.md:242:git grep -n -I -E '(sk-[A-Za-z0-9_-]{16,}|sk-ant-|sk-proj-|AIza[0-9A-Za-z_-]{30,}|ghp_[A-Za-z0-9]{30,}|github_pat_|AKIA[0-9A-Z]{16}|LTAI[0-9A-Za-z]{12,}|xox[baprs]-)'
design/agent/review-s1-20261216.md:227:design/agent/review-s0-20261216.md:154:$ git grep -n -I -E '(sk-[A-Za-z0-9_-]{16,}|sk-ant-|sk-proj-|AIza[0-9A-Za-z_-]{30,}|ghp_[A-Za-z0-9]{30,}|github_pat_|AKIA[0-9A-Z]{16}|LTAI[0-9A-Za-z]{12,}|xox[baprs]-)' -- . ':!out' ':!dl'
design/agent/review-s1-20261216.md:228:design/agent/review-s0-20261216.md:155:AGENTS.md:192:| 代码托管凭据 | GitHub PAT（`ghp_…` / `github_pat_…`）、Gitee 私人令牌 / `checkGitee` 账号口令、`gh` 的 `hosts.yml`、SSH 私钥、`~/.git-credentials`、Windows `cmdkey` 里的 git 凭据 |
design/agent/review-s1-20261216.md:229:design/agent/review-s0-20261216.md:156:AGENTS.md:239:git grep -n -I -E '(sk-[A-Za-z0-9_-]{16,}|sk-ant-|sk-proj-|AIza[0-9A-Za-z_-]{30,}|ghp_[A-Za-z0-9]{30,}|github_pat_|AKIA[0-9A-Z]{16}|LTAI[0-9A-Za-z]{12,}|xox[baprs]-)'
design/agent/review-s1-20261216.md:230:design/agent/review-s0-20261216.md:157:design/tab-wheel/review-gooey-c-20261205-r7.md:85:$ git grep -n -I -E '(sk-[A-Za-z0-9_-]{16,}|sk-ant-|…|xox[baprs]-)' e1b8353 -- . ':!out' ':!dl'
design/agent/review-s1-20261216.md:231:design/agent/review-s0-20261216.md:158:design/tab-wheel/review-gooey-c-20261205-r7.md:86:e1b8353:AGENTS.md:170:| 代码托管凭据 | GitHub PAT（`ghp_…` / `github_pat_…`）…
design/agent/review-s1-20261216.md:232:design/tab-wheel/review-gooey-c-20261205-r7.md:85:$ git grep -n -I -E '(sk-[A-Za-z0-9_-]{16,}|sk-ant-|…|xox[baprs]-)' e1b8353 -- . ':!out' ':!dl'
design/agent/review-s1-20261216.md:233:design/tab-wheel/review-gooey-c-20261205-r7.md:86:e1b8353:AGENTS.md:170:| 代码托管凭据 | GitHub PAT（`ghp_…` / `github_pat_…`）…
design/tab-wheel/review-gooey-c-20261205-r7.md:85:$ git grep -n -I -E '(sk-[A-Za-z0-9_-]{16,}|sk-ant-|…|xox[baprs]-)' e1b8353 -- . ':!out' ':!dl'
design/tab-wheel/review-gooey-c-20261205-r7.md:86:e1b8353:AGENTS.md:170:| 代码托管凭据 | GitHub PAT（`ghp_…` / `github_pat_…`）…
```

判定：19 行全部是规则里的前缀字面量与既有评审引用，**无真实凭据**。S1 新增行单独筛：无输出。

### G3 凭据字段被赋真值

```
$ git grep -n -I -E '(api[_-]?key|secret|token|passw(or)?d|口令|密钥)\s*[:=]\s*[\x22\x27][^<\x22\x27]{8,}'
（无输出，exit=1）
```

判定：**通过**。构建输出已按 §10.4 抹成 `<repo>`/`<toolchain>`/`<jdk>`；设备探针里的
`/data/data/<pkg>/files/lilcount.db` 已把包名后的路径段替换为占位。

> 本文件写入后重跑 G1/G2 会额外命中本文件自身（它引用了 `AGENTS.md` 规则原文与既有评审的同类行），
> 与 S0/S1 评审当时情况相同，均为 §10.2 允许的占位写法。

## 8. 只读与改动上限

只新增本文件；未改 `app/**`、spec、`AGENTS.md`、`PROJECT.md`，未做 git 写操作，未 push。
临时探针与库副本在 `out/indep/`（已 gitignore）。模拟器数据探针前备份、探针后还原，还原后复核
`dataMode()="sqlite"`、`COUNT(*)=2`，与探针前一致。
