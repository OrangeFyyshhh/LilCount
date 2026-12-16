package com.orangefish.lilcount

/**
 * S1 数据层（spec-s1-data.md §2）：库结构、版本与只读白名单。
 *
 * 金额以整数分为唯一存储单位（amount_cents）；day/month 在写入/迁移那一刻按
 * 设备本地时区从 ts 计算并冻结（补零，不复制 0.40 的 dayKey() 不补零口径）。
 * meta 是内部表：不导出、不进 SQL 白名单。
 */
object Schema {
    const val USER_VERSION = 1

    /** S1 白名单（spec §8.1）：裸标识符小写后必须命中这里。meta / sqlite_master /
     *  pragma_* / 表值函数 / load_extension / fts3_tokenizer 永不在白名单。 */
    val TABLES = listOf("ledger", "portfolio", "pref", "v_ledger", "v_month", "v_cat", "v_portfolio")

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
}
