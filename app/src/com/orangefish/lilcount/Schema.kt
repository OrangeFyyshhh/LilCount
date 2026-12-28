package com.orangefish.lilcount

/**
 * S1 数据层（spec-s1-data.md §2）：库结构、版本与只读白名单。
 *
 * 金额以整数分为唯一存储单位（amount_cents）；day/month 在写入/迁移那一刻按
 * 设备本地时区从 ts 计算并冻结（补零，不复制 0.40 的 dayKey() 不补零口径）。
 * meta 是内部表：不导出、不进 SQL 白名单。
 */
object Schema {
    /** S2：1 → 2 追加 agent / 记忆 / 知识库 / 方案 / 角标表（spec-s2-runtime.md §5.4 / §7.1 / §8.1 / §9 / §12）。
     *  S3：2 → 3 追加阅读进度表 book_progress（spec-s3-ui-sidebar.md §10，C4）。
     *  S4：3 → 4 记忆表补 updated_at（design/agent/spec-memory-updated-at.md）。
     *  ascii-core：4 → 5 追加会话 override 与队列表（design/ascii-core/spec.md §2.4）。
     *  agent-history：5 → 6 给 agent_run 补 session_id 与索引（design/agent-history/spec.md §2.1）。 */
    const val USER_VERSION = 7

    /** 白名单（spec-s1 §8.1 + spec-s2 §6）：裸标识符小写后必须命中这里。meta / sqlite_master /
     *  pragma_* / 表值函数 / load_extension / fts3_tokenizer 永不在白名单。
     *  S2 追加 memory / proposal / proposal_rev / book_chunk / book_fts / book_index；
     *  agent_run / agent_msg 不进白名单（spec-s2 §6：会话表不开放给模型）。 */
    val TABLES = listOf(
        "ledger", "portfolio", "pref", "v_ledger", "v_month", "v_cat", "v_portfolio",
        "memory", "proposal", "proposal_rev", "book_chunk", "book_fts", "book_index"
    )

    /** 写 meta / pref 用的 JSON key（稳定小写名，不依赖 R 字符串资源） */
    const val META_MIGRATE_SKIPPED = "migrate_skipped"
    const val META_FTS_TOKENIZER = "fts_tokenizer"

    /** 建库顺序固定：表 → 索引 → 视图。全部在同一个 BEGIN IMMEDIATE 事务里（§3.2）。 */
    val DDL = listOf(
        """CREATE TABLE IF NOT EXISTS ledger (
  id           TEXT PRIMARY KEY NOT NULL,
  ts           INTEGER NOT NULL,
  day          TEXT    NOT NULL,
  month        TEXT    NOT NULL,
  amount_cents INTEGER NOT NULL CHECK (amount_cents >= 0),
  kind         TEXT    NOT NULL CHECK (kind IN ('expense','income','save')),
  cat          TEXT    NOT NULL,
  note         TEXT    NOT NULL DEFAULT ''
)""",
        "CREATE INDEX IF NOT EXISTS idx_ledger_day   ON ledger(day)",
        "CREATE INDEX IF NOT EXISTS idx_ledger_month ON ledger(month, kind)",
        """CREATE TABLE IF NOT EXISTS portfolio (
  code       TEXT PRIMARY KEY NOT NULL,
  name       TEXT NOT NULL DEFAULT '',
  raw        TEXT NOT NULL,
  updated_at INTEGER NOT NULL DEFAULT 0
)""",
        """CREATE TABLE IF NOT EXISTS pref (
  key   TEXT PRIMARY KEY NOT NULL,
  value TEXT NOT NULL
)""",
        """CREATE TABLE IF NOT EXISTS meta (
  key   TEXT PRIMARY KEY NOT NULL,
  value TEXT NOT NULL
)""",
        "CREATE VIEW IF NOT EXISTS v_ledger AS " +
            "SELECT id, ts, day, month, kind, cat, note, amount_cents, " +
            "amount_cents / 100.0 AS amount_yuan FROM ledger",
        "CREATE VIEW IF NOT EXISTS v_month AS " +
            "SELECT month, " +
            "SUM(CASE WHEN kind='expense' THEN amount_cents ELSE 0 END) / 100.0 AS expense_yuan, " +
            "SUM(CASE WHEN kind='income'  THEN amount_cents ELSE 0 END) / 100.0 AS income_yuan, " +
            "SUM(CASE WHEN kind='save'    THEN amount_cents ELSE 0 END) / 100.0 AS save_yuan, " +
            "COUNT(*) AS n " +
            "FROM ledger GROUP BY month",
        "CREATE VIEW IF NOT EXISTS v_cat AS " +
            "SELECT month, kind, cat, SUM(amount_cents) / 100.0 AS amount_yuan, COUNT(*) AS n " +
            "FROM ledger GROUP BY month, kind, cat",
        "CREATE VIEW IF NOT EXISTS v_portfolio AS " +
            "SELECT code, name, raw, updated_at FROM portfolio"
    )

    /**
     * S2 追加 DDL（`user_version` 1 → 2，只加不改；spec-s2-runtime.md §5.4 / §7.1 / §8.1 / §9 / §12）。
     * `book_fts` 不在这里：它的 tokenize 由 `FtsTokenizer` 的探测结果决定（§7.1 / S1 §8.2），
     * 由 `Migration.migrateV2InTx` 按探测值单独建。
     */
    val DDL_V2 = listOf(
        """CREATE TABLE IF NOT EXISTS agent_run (id TEXT PRIMARY KEY, started_at INTEGER NOT NULL, ended_at INTEGER,
  stop TEXT, in_tokens INTEGER, out_tokens INTEGER, ctx_tokens INTEGER, tools_json TEXT)""",
        """CREATE TABLE IF NOT EXISTS agent_msg (id INTEGER PRIMARY KEY AUTOINCREMENT, run_id TEXT NOT NULL,
  role TEXT NOT NULL, content TEXT NOT NULL, tool_json TEXT, created_at INTEGER NOT NULL)""",
        "CREATE INDEX IF NOT EXISTS idx_msg_run ON agent_msg(run_id, id)",
        """CREATE TABLE IF NOT EXISTS book_chunk (id INTEGER PRIMARY KEY AUTOINCREMENT,
  book_id TEXT NOT NULL, chapter INTEGER NOT NULL, ord INTEGER NOT NULL, text TEXT NOT NULL)""",
        "CREATE INDEX IF NOT EXISTS idx_chunk_book ON book_chunk(book_id, chapter, ord)",
        """CREATE TABLE IF NOT EXISTS book_index (book_id TEXT PRIMARY KEY,
  state TEXT NOT NULL CHECK (state IN ('pending','running','done','failed')),
  pct INTEGER NOT NULL DEFAULT 0, err TEXT, updated_at INTEGER NOT NULL)""",
        """CREATE TABLE IF NOT EXISTS book_vec (chunk_id INTEGER PRIMARY KEY, q BLOB NOT NULL,
  dim INTEGER NOT NULL, scale REAL NOT NULL, updated_at INTEGER NOT NULL)""",
        """CREATE TABLE IF NOT EXISTS memory (id TEXT PRIMARY KEY, text TEXT NOT NULL,
  state TEXT NOT NULL CHECK (state IN ('active','pending','archived')),
  source_run TEXT NOT NULL, source_turn INTEGER NOT NULL,
  created_at INTEGER NOT NULL, last_hit INTEGER, hit_count INTEGER NOT NULL DEFAULT 0, archived_at INTEGER,
  updated_at INTEGER NOT NULL DEFAULT 0)""",
        "CREATE INDEX IF NOT EXISTS idx_memory_state ON memory(state, created_at)",
        """CREATE TABLE IF NOT EXISTS proposal (id TEXT PRIMARY KEY, body TEXT NOT NULL,
  version INTEGER NOT NULL, updated_at INTEGER NOT NULL)""",
        """CREATE TABLE IF NOT EXISTS proposal_rev (id TEXT PRIMARY KEY, version INTEGER NOT NULL,
  body TEXT NOT NULL, reason TEXT NOT NULL, source_ref TEXT, created_at INTEGER NOT NULL)""",
        """CREATE TABLE IF NOT EXISTS agent_badge (id TEXT PRIMARY KEY, kind TEXT NOT NULL, text TEXT NOT NULL,
  created_at INTEGER NOT NULL, read INTEGER NOT NULL DEFAULT 0)"""
    )

    /**
     * S3 追加 DDL（`user_version` 2 → 3，只加表不改旧表；spec-s3-ui-sidebar.md §10）。
     * `book_progress` 是内部表：不进 SQL 白名单，也不导出；`lilcount.reader` 旧键保留不删。
     * off/chars 是章节内的源字符偏移与本章总字符数（与 BookStore 的 chars 同口径）。
     */
    val DDL_V3 = listOf(
        """CREATE TABLE IF NOT EXISTS book_progress (book_id TEXT PRIMARY KEY NOT NULL,
  chapter INTEGER NOT NULL DEFAULT 0, off INTEGER NOT NULL DEFAULT 0, chars INTEGER NOT NULL DEFAULT 0,
  font INTEGER NOT NULL DEFAULT 1, at INTEGER NOT NULL DEFAULT 0)"""
    )

    /** ascii-core v5：会话单行 override 与排队表；不进 TABLES（内部表，模型不可见）。 */
    val DDL_V5 = listOf(
        """CREATE TABLE IF NOT EXISTS agent_session (
  id         INTEGER PRIMARY KEY CHECK (id = 1),
  session_id TEXT    NOT NULL,
  profile_id TEXT    NOT NULL,
  model      TEXT,
  effort     TEXT,
  updated_at INTEGER NOT NULL
)""",
        """CREATE TABLE IF NOT EXISTS agent_queue (
  id         INTEGER PRIMARY KEY AUTOINCREMENT,
  text       TEXT    NOT NULL,
  created_at INTEGER NOT NULL
)"""
    )

    /** agent-history v6：agent_run 归属会话索引；列本身由 Migration.migrateV6InTx 幂等补。 */
    val DDL_V6 = listOf(
        "CREATE INDEX IF NOT EXISTS idx_run_session ON agent_run(session_id, started_at)"
    )

    /** reader-ask-ai v7：工作区会话索引；workspace 列由 migrateV7InTx 幂等补。 */
    val DDL_V7 = listOf(
        "CREATE INDEX IF NOT EXISTS idx_run_ws_session ON agent_run(workspace, session_id, started_at)"
    )
}
