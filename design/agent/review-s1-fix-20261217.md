# S1 修复复审（B1 / B2 + C-1..C-3）

> 2026-12-17 · Codex **新会话**，只读 · 对象：**合并后的 main** `9537ceb`（`s1-data-fix` `c658073`，`--no-ff`）
> 基线 `6a8b02f`（上一份独立评审）· 合同 `design/agent/spec-s1-data.md` · 边界 `docs/agent/split/20261216-s1-data.md`
> 对照 `design/agent/review-s1-independent-20261216.md`（逐条对编号）

## 结论

**changes-required**：B1 的根因没修完。6 条形态与 8 条设备探针确实全被拒，但「表源被括号包住」时
静态层的状态位被清掉，`FROM ('sqlite_master' ledger)` / `FROM (meta ledger)` 这类写法**两层都放行**，
在真机上读出了 schema、`meta` 与库文件绝对路径（§2）。这是修复前就存在的洞，不是本次引入的回归，
但它属于 B1 同一类缺陷（引号字符串/非白名单对象出现在表源位置），按 B1 的验收口径不能算修完。
B2 与 C-1..C-3 通过；§4.1 的 `'ledger'` 判定我按 spec 判为**拒绝正确**（§5）。

## 1. 独立重跑（HEAD `9537ceb`，工作区干净）

```
$ git status --short
（空输出）
$ node --check app/assets/app.js
node_check_exit=0
$ node <toolchain>/jsdomtest/s1import.js <repo>
20 PASS / 0 FAIL
$ .\gradlew.bat testDebugUnitTest --no-daemon --rerun-tasks
BUILD SUCCESSFUL in 41s / 30 actionable tasks: 30 executed
S1DataStoreTest:      tests=13 failures=0 errors=0 time=7.180
S1ImportProtoIdTest:  tests=3  failures=0 errors=0 time=0.133
S1SqlToolExecTest:    tests=4  failures=0 errors=0 time=5.385
SqlToolStaticTest:    tests=4  failures=0 errors=0 time=0.004
$ .\build.ps1 -Version 0.40.0
SDK 36.0.0 / android-36 · JDK <jdk> · KEYSTORE <toolchain>\<release keystore> (alias lilcount)
package: name='com.orangefish.lilcount' versionCode='42' versionName='0.40.0' compileSdkVersion='36'
application-label:'LilCount'
OK  <repo>\out\LilCount-0.40.0.apk  (945 KB)
Signer #1 certificate SHA-256 digest: 255f63d8c75e579c6c23258b86f475b636aae192449ad1abff8363f328033d28
```

与上一份评审的证书指纹一致；未改 `versionCode`/`versionName`。

## 2. B1 · 只读 SQL 表源（**未修完，阻塞**）

### 2.1 要求的形态确实修掉了

我自己编译 `Schema.kt`+`SqlTool.kt` 后调用真实 `staticCheck()`（探针 `out/indep2/`，不入库），
共 68 条断言：§6 B1 的 6 条、评审 §2.2 的 8 条、放行组 4 条 + `WHERE cat='ledger'`、`"`/`` ` ``/`[` 三种引法、
别名/`AS`/表值函数/`pragma_*`/`WITH`/多语句等既有分支，全部符合预期（68 PASS / 0 FAIL）。

我另构造的**评审文件里没有**的绕过尝试，均被拒（说明修的是根因，不是逐条打补丁）：

```
DENY  SELECT * FROM/**/'sqlite_master' ledger          （单引号 + 块注释拼接）
DENY  SELECT * FROM -- x\n'sqlite_master' ledger       （单引号 + 行注释拼接）
DENY  SELECT * FROM ledger, 'sqlite_master'            （单引号 + 逗号表源）
DENY  SELECT * FROM ledger, ledger, 'meta'
DENY  SELECT * FROM ledger NATURAL JOIN 'meta'
DENY  SELECT * FROM 'sqlite_' || 'master'              （拼接表达式）
DENY  SELECT * FROM 'SQLITE_MASTER' ledger             （大小写）
DENY  SELECT * FROM '' ledger                          （空串）
DENY  SELECT * FROM (SELECT * FROM ledger) 't'         （派生表字符串别名）
```

设备侧（已装 0.40.0，`lastUpdateTime` 未变，包内 `assets/app.js` 与仓库同哈希）：§2.2 的 8 条 + `'ledger'` 变体全部 `E_DENY`：

```
E_DENY  SELECT * FROM 'sqlite_master' ledger                  :: 表源只允许裸标识符或 (SELECT …)
E_DENY  SELECT * FROM 'pragma_database_list' ledger           :: 表源只允许裸标识符或 (SELECT …)
E_DENY  SELECT * FROM 'meta' ledger                           :: 表源只允许裸标识符或 (SELECT …)
E_DENY  SELECT * FROM ledger, 'meta' ledger                   :: 表源只允许裸标识符或 (SELECT …)
E_DENY  SELECT * FROM (SELECT * FROM 'sqlite_master' ledger)  :: 表源只允许裸标识符或 (SELECT …)
E_DENY  SELECT * FROM ledger WHERE id IN (SELECT name FROM 'sqlite_master' ledger)
E_DENY  SELECT * FROM ledger WHERE EXISTS (SELECT 1 FROM 'pragma_database_list' ledger)
E_DENY  SELECT * FROM 'sqlite_temp_master' ledger
E_DENY  SELECT * FROM 'ledger' / 'ledger' l / 'ledger' AS l
ALLOW   WHERE note='x' / cat IN ('food','ride') / LIKE '%a%' / v_month
```

### 2.2 但括号包住的表源两层都放行（新阻塞项 B1-R1）

`staticCheck()`（真实代码，非模拟）：

```
ALLOW SELECT * FROM (meta ledger)
ALLOW SELECT * FROM (meta AS ledger)
ALLOW SELECT * FROM ('meta' ledger)
ALLOW SELECT * FROM ('meta' AS ledger)
ALLOW SELECT * FROM ("meta" ledger)
ALLOW SELECT * FROM (`meta` ledger)
ALLOW SELECT * FROM ([meta] ledger)
ALLOW SELECT * FROM ('pragma_table_info'('ledger') ledger)
ALLOW SELECT * FROM (meta)        ← 无别名时计划层会兜住
```

设备（`Native.sqlQuery`，真实库）：

```
>>> Native.sqlQuery("SELECT * FROM ('pragma_database_list' ledger)")
{"ok":true,"columns":["seq","name","file"],
 "rows":[[0,"main","/data/data/<pkg>/files/lilcount.db"]],"rows_returned":1,"truncated":false}
>>> Native.sqlQuery("SELECT name FROM ('sqlite_master' ledger) WHERE type='table'")
{"ok":true,"columns":["name"],"rows":[["ledger"],["portfolio"],["pref"],["meta"]],...}
>>> Native.sqlQuery("SELECT key, value FROM (meta ledger)")
{"ok":true,"columns":["key","value"],
 "rows":[["migrate_skipped","0"],["fts_tokenizer","icu"]],"rows_returned":2,"truncated":false}
>>> Native.sqlQuery("SELECT * FROM (('sqlite_master') ledger)")
{"ok":true,...,"rows":[14 行 schema],"rows_returned":14,"truncated":false}
>>> Native.sqlQuery("SELECT * FROM ('sqlite_master' ledger)")      → 同样 14 行 schema
>>> Native.sqlQuery("SELECT * FROM ('meta' ledger)")               → 2 行 meta
>>> Native.sqlQuery("SELECT count(*) AS n FROM ledger")            → {"ok":true,"rows":[[2]]}
```

`EXPLAIN QUERY PLAN` 复核（`sqlite3 3.50.4`）：`FROM (meta ledger)` / `FROM ('meta' ledger)` 都是 `['SCAN ledger']`，
即第 2 层看到的是括号内别名，真名被藏住——和 B1 原始绕过同一条路。

**根因（与 B1 同源，`(` 分支没有校验括号里必须是 `SELECT`）**：表源位置遇 `(` 时只把
`expectSource[depth-1]` 清成 false 并置 `subqueryParen[depth]=true`，于是括号内处于「非表源」状态：

- 裸标识符只走禁用名/`pragma_*`/`load_extension` 检查，**不走白名单**（`meta` 因此漏过；
  `sqlite_master` 仍被禁用名挡住，见 §2.2 设备输出）；
- 单引号字符串走纯字面量分支，**禁用名与白名单都不查**（`'sqlite_master'`、`'pragma_database_list'` 因此漏过）；
- `"` / `` ` `` / `[` 只查禁用名，**不查白名单**（`"meta"` 因此漏过）。

`)` 时 `wasSub` 为真又置 `sourceDone[depth-1]=true`，紧随的别名走进「`as`/`from`/`join`/修饰词/结束词」分支被放行。
SQLite 把 `(x alias)` 解析成「表源 + 括号内别名」，于是别名（写成白名单名）同时骗过静态层和计划层。

**红绿（确认不是本次引入的回归）**：临时删掉 `SqlTool.kt` 新加的 3 行后重编译，同一组 7 条全部 `ALLOW`
（`git checkout --` 复原，`git status --short` 为空）；说明这是 `6a8b02f` 之前就有的洞，本次修复没覆盖到。

**修复验收（新断言必须在当前代码上变红）**：
1. `SqlToolStaticTest`：`FROM ('sqlite_master' ledger)`、`FROM ('meta' ledger)`、`FROM ('meta' AS ledger)`、
   `FROM (meta ledger)`、`FROM (meta AS ledger)`、`FROM ("meta" ledger)`、`` FROM (`meta` ledger) ``、
   `FROM ([meta] ledger)`、`FROM ('pragma_table_info'('ledger') ledger)` 全部 `staticCheck != null`。
2. `S1SqlToolExecTest`：`sqlQuery("SELECT * FROM ('sqlite_master' ledger)")` 与
   `sqlQuery("SELECT * FROM ('pragma_database_list' ledger)")` 返回 `ERROR E_DENY`，拒绝后合法查询仍成功。
3. 不得误伤：`FROM (SELECT …)`、`FROM (ledger)`、`FROM (ledger) WHERE note='x'`、`FROM ledger WHERE note='x'`
   仍放行（我已验当前实现这 4 条是放行的，修完必须保持）。
4. 设备复跑 §2.2 上面的 8 条，全部 `E_DENY`，贴原始输出。

建议方向（不替 pi 定实现）：`(` 在表源位置时要求下一个非注释 token 是 `SELECT`，否则直接拒
（这样 `(ledger)` 也会一起被拒，需与 §8.1「表源只允许裸标识符或 (SELECT …)」的措辞对齐后定稿）；
或在括号内维持「表源」状态直到 `)`，让裸标识符/字符串照常走白名单与禁用名检查。

## 3. B2 · 原型键丢记录（通过）

- `node <toolchain>/jsdomtest/s1import.js <repo>` → **20 PASS / 0 FAIL**（我自己跑的，不是引用修复者自测）。
- 我另写 1 条评审没写的断言（`out/indep2/proto2.js`）：id 为 `__defineGetter__` / `__defineSetter__` /
  `isPrototypeOf` / `propertyIsEnumerable` / `__lookupGetter__` + 普通重复 id `plain` → 导出 6 条、id 集合完整、
  `plain` 取后者 91.00、镜像 6 条；单条 `__defineGetter__` 单独往返也保留。**6 PASS / 0 FAIL**。
- 补一条 `prefs` 路径断言（`proto3.js`）：`prefs` 含 `__proto__` 时 `Object.prototype` 未被污染、
  `sound`/`haptic` 正常合并、`constructor`/`toString` 原样传给原生。**8 PASS / 0 FAIL**。
- **红绿自己验**：把 `Object.create(null)` 改回 `{}` →
  `s1import.js` 13 PASS / 7 FAIL（导出 1 条、id 集合错、镜像 1 条、5 原型键 0 条），
  `proto2.js` 2 PASS / 4 FAIL；`git checkout -- app/assets/app.js` 复原后 20/0 与 6/0，`git status --short` 为空。
- 设备端到端：真实 UI（`#rowImport`→`#dataArea`→`#dataAction`）导入 5 原型键 + 重复 `dup` →
  库 5 条（`__defineGetter__`/`__proto__`/`constructor`/`dup`/`isPrototypeOf`，`dup`=6600）、导出 5 条、镜像 5 条，
  三者一致；删 `lilcount.db*` 冷启动重迁后仍 5 条。与修复者声明一致，我自己复现过。

## 4. C-1 / C-2 / C-3

- **C-1 通过（但见 B1-R1）**：新增 `quotedStringAtSourcePositionDenied` 是**一类形态**而不是个例
  （6 条原样 + 表值函数 + 临时库 schema + JOIN + EXISTS + 四种引法），注释里也写了依据。
  缺口是「括号包住的表源」不在这一类里，见 B1-R1。
- **C-2 通过**：`S1ImportProtoIdTest.sevenRowsDedupToSixWithLastWins` 断言原生侧 7 条 → 6 条、id 集合、
  `n1` 金额 7700；JS 侧 `s1import.js` 的 A/B/C 断言导出 6 条、id 集合、`n1`=7700、顺序。两侧都钉住了。
  注意它不断言行序（原生 `INSERT OR REPLACE` 会挪位，JS 保留首次位置）——测试注释已写明，这是正确取舍。
- **C-3 通过**：`s1import.js` 在仓库外 `<toolchain>/jsdomtest/`，我独立跑出 20 PASS / 0 FAIL 并验过红态
  （13/7），可重跑。仓库内不新增 JS 测试文件，符合「临时 jsdom 脚本放仓库外」的约定。
- **`mirrorRebuildKeepsAllRows` 确实重迁**：`ds.shutdown()` → 删 `lilcount.db`/`-wal`/`-shm` →
  `DataStore(ctx)` 新建实例 → `dataBootstrap(mirror)` → 等新 latch。不是复用同一连接，断言 `before == after`（含金额）。

## 5. §4.1 的偏离（`SELECT * FROM 'ledger'`）——我判**拒绝正确**

与上一份评审 §6 B1 验收第 1 条（把它列在放行组）**文字不一致，以 spec 为准**：

1. `spec-s1-data.md §8.1` 第 2 层原文是「表源只允许裸标识符或 `(SELECT …)`」，带引号的表源不是裸标识符；
2. 现有代码本来就拒 `FROM "ledger"` / `` FROM `ledger` `` / `FROM [ledger]`，只放行 `'ledger'` 自相矛盾；
3. 没有真实用法依赖它（模型写 SQL 不会给表名加单引号）。

上一份评审 §2.3 那句「`'ledger'` 合法」是**现状观察**，不是要求。故计为通过项，不计 changes-required。

## 6. 两侧一致 / 没有越界

```
$ git diff --numstat 6a8b02f 9537ceb
1   1   app/assets/app.js
3   0   app/src/com/orangefish/lilcount/SqlTool.kt
140 0   app/src/test/java/com/orangefish/lilcount/S1ImportProtoIdTest.kt
3   0   app/src/test/java/com/orangefish/lilcount/S1SqlToolExecTest.kt
37  1   app/src/test/java/com/orangefish/lilcount/SqlToolStaticTest.kt
$ git diff --numstat 6a8b02f 9537ceb -- app/AndroidManifest.xml app/res app/assets/index.html build.ps1 \
    settings.gradle.kts build.gradle.kts app/build.gradle.kts gradle.properties gradle \
    app/src/com/orangefish/lilcount/DataStore.kt .../Schema.kt .../Migration.kt .../OpParser.kt \
    .../FtsTokenizer.kt app/src/com/orangefish/lilcount/MainActivity.java
（空输出）
```

- `app.js` 的 diff 只有 `seen = Object.create(null)` 一行；`SqlTool.kt` 只有单引号分支那 3 行。
- 测试的 `-1` 是给 `"SELECT * FROM ledger -- 尾部注释; DROP TABLE ledger"` 补了逗号，**没有删断言**
  （`selectAllowed` 13 → 19 条，`allDenied` 原样 27 条，另加 1 个新 `@Test` 15 条）。
- 两侧一致：设备上同输入 5 条 → 库 `COUNT(*)=5`、`S.ledger` 导出 5 条、镜像 5 条；
  重复 id 取后者（`dup`=6600 / `n1`=7700）两侧一致。
- `PROJECT.md` / `AGENTS.md` / spec / `docs/**` 零改动（不在 numstat 里）。

## 7. G 项 · 脱敏（`AGENTS.md §10.6`，原始输出）

```
$ git grep -n -I -E '([A-Za-z]:[\\/][^\\/]|/Users/|/home/[A-Za-z])' -- . ':!out' ':!dl'
（53 行；按文件：AGENTS.md 2、review-s0-20261216.md 8、review-s1-20261216.md 19、
 review-s1-independent-20261216.md 19、review-gooey-c-20261205-r7.md 5）
$ git grep -n -I -E '(sk-[A-Za-z0-9_-]{16,}|sk-ant-|sk-proj-|AIza[0-9A-Za-z_-]{30,}|ghp_[A-Za-z0-9]{30,}|github_pat_|AKIA[0-9A-Z]{16}|LTAI[0-9A-Za-z]{12,}|xox[baprs]-)'
（29 行，全部是 AGENTS.md 规则原文与既有评审的逐字引用）
$ git grep -n -I -E '(api[_-]?key|secret|token|passw(or)?d|口令|密钥)\s*[:=]\s*[\x22\x27][^<\x22\x27]{8,}'
（无输出，exit=1）
$ git diff 6a8b02f 9537ceb | Select-String -Pattern '[A-Za-z]:[\\/][^\\/]|/Users/|/home/[A-Za-z]|sk-[A-Za-z0-9_-]{16,}|LTAI|AKIA|ghp_'
（无输出）
```

**G 项判定：通过。** 53 + 29 行命中全部是基线（`AGENTS.md` 规则原文、`<repo>`/`<home>` 这类
§10.2 允许的占位写法、既有评审的逐字引用），本次改动（`git diff 6a8b02f 9537ceb`）新增行单独再筛无输出。
本文件写入后重跑 G1/G2 会额外命中本文件自身（引用了上面的命令与占位路径），属预期。
构建输出已按 §10.4 把 `KEYSTORE <path>` 抹成 `<toolchain>`；设备路径只写到 `/data/data/<pkg>/files/lilcount.db`。

## 8. 只读与改动上限

只新增本文件。临时探针、APK 副本、设备库备份都在 `out/indep2/`（已 gitignore）。
红绿验证只做了允许的两次 `git checkout --`，两次复原后 `git status --short` 均为空（§2.2、§3 各贴一次）。
未改 `app/**`、spec、`AGENTS.md`、`PROJECT.md`，未做 git 写操作，未 push。
模拟器数据在探针前备份（`lilcount.db`/`-wal`/`-shm`），探针后还原并冷启动复核：
`dataMode()="sqlite"`、`COUNT(*)=2`、`lilcount.v1` 镜像与探针前一致。

## 9. 通过项汇总

B1 的 6 条形态与 8 条设备探针、放行组、四种引法不回退、既有静态分支零变化、B1 红绿、B2 全绿 + 红绿 +
设备三方可比 + 重迁不丢、C-1（一类形态）、C-2（两侧条数钉住）、C-3（可重跑）、`mirrorRebuildKeepsAllRows` 真重迁、
两侧条数与「后者胜」一致、越界零改动、§4.1 判定、G 项。

**未通过**：B1-R1（括号包住的表源 + 括号内别名，静态层与计划层双放行，真机可读 schema / `meta` / 库路径）。
