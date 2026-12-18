package com.orangefish.lilcount.agent

import java.net.URL

/** 五档思考强度（spec ascii-core §3.1）。 */
enum class EffortLevel(val key: String, val label: String) {
    LOW("low", "低"), MEDIUM("medium", "中"), HIGH("high", "高"),
    XHIGH("xhigh", "极高"), MAX("max", "最大");

    companion object {
        val DEFAULT = MEDIUM
        val ORDER = listOf(LOW, MEDIUM, HIGH, XHIGH, MAX)
        fun parse(s: String?): EffortLevel? = ORDER.firstOrNull { it.key == s?.trim()?.lowercase() }
        fun keyOr(s: String?, def: String = DEFAULT.key): String = parse(s)?.key ?: parse(def)?.key ?: DEFAULT.key
        fun labelOf(key: String): String = parse(key)?.label ?: DEFAULT.label
    }
}

/** 三协议思考字段映射与官方 host 白名单（spec ascii-core §3.2 / §3.3）。 */
object Reasoning {
    fun supported(proto: String, baseUrl: String, model: String): Boolean {
        val host = try { URL(baseUrl).host?.lowercase() } catch (_: Exception) { null } ?: return false
        return when (proto) {
            "anthropic" -> host == "api.anthropic.com" || host.endsWith(".anthropic.com")
            "chat", "responses" ->
                host == "api.openai.com" || host.endsWith(".openai.com") || host.endsWith(".openai.azure.com")
            else -> false
        }
    }
    fun chatEffort(key: String): String? = when (EffortLevel.parse(key)) {
        EffortLevel.LOW -> "low"; EffortLevel.MEDIUM -> "medium"
        EffortLevel.HIGH, EffortLevel.XHIGH, EffortLevel.MAX -> "high"; null -> null
    }
    fun responsesEffort(key: String): String? = chatEffort(key)
    fun anthropicBudget(key: String): Int? = when (EffortLevel.parse(key)) {
        EffortLevel.LOW -> 1024; EffortLevel.MEDIUM -> 4096; EffortLevel.HIGH -> 8192
        EffortLevel.XHIGH -> 16384; EffortLevel.MAX -> 32768; null -> null
    }
    fun anthropicMaxTokens(key: String, configured: Int): Int =
        anthropicBudget(key)?.let { maxOf(configured, it + 1024) } ?: configured
}
