package io.github.haperwu.appstartconfirm.core

import org.json.JSONArray
import org.json.JSONObject

enum class JumpAction { ALLOW, DENY }

data class JumpRule(
    val source: String,  // 来源应用包名，或 "*"
    val target: String,  // 目标应用包名，或 "*"
    val action: JumpAction
) {
    val id: String get() = "$source|$target"
    companion object {
        const val WILDCARD = "*"
    }
}

/**
 * 规则 JSON 解析、序列化与匹配。
 *
 * JSON 用 Android 内置 org.json（framework 与模块 App 都有），不引入新依赖。
 */
object RuleMatcher {

    private const val WILDCARD = JumpRule.WILDCARD

    /**
     * 解析 JSON 数组：[{"source":"..","target":"..","action":"allow"|"deny"}]，
     * 坏数据跳过，重复 id 后者覆盖前者（覆盖时保持最后一次出现的位置）。
     */
    fun parse(json: String): List<JumpRule> {
        if (json.isBlank()) return emptyList()
        val array = try {
            JSONArray(json)
        } catch (_: Throwable) {
            return emptyList()
        }
        val out = ArrayList<JumpRule>(array.length())
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val sourceRaw = obj.opt("source") as? String ?: continue
            val targetRaw = obj.opt("target") as? String ?: continue
            val source = normalizePattern(sourceRaw)
            val target = normalizePattern(targetRaw)
            val action = parseAction(obj.opt("action")) ?: continue
            out.add(JumpRule(source, target, action))
        }
        return normalize(out)
    }

    /** 序列化为紧凑 JSON 数组。 */
    fun serialize(rules: List<JumpRule>): String {
        val array = JSONArray()
        for (rule in rules) {
            val obj = JSONObject()
            obj.put("source", rule.source)
            obj.put("target", rule.target)
            obj.put("action", actionName(rule.action))
            array.put(obj)
        }
        return array.toString()
    }

    /**
     * 返回命中的动作。
     *
     * score(source,target)：
     *  - 来源精确 + 目标精确 = 3
     *  - 来源精确 + target "*" = 2
     *  - source "*" + 目标精确 = 2
     *  - 都是 "*" = 1
     * 同分取列表靠前者（严格大于才替换）。返回 null 表示无规则。
     */
    fun find(rules: List<JumpRule>, sourcePkg: String, targetPkg: String): JumpAction? {
        val source = sourcePkg.trim()
        val target = targetPkg.trim()
        var bestScore = 0
        var best: JumpAction? = null
        for (rule in rules) {
            val score = score(rule, source, target) ?: continue
            if (score > bestScore) {
                bestScore = score
                best = rule.action
            }
        }
        return best
    }

    /**
     * 规范化：去空白、star 输入（空串、"*"、"any"/"ANY"、"全部" 等）转 "*"，
     * 去重（同 id 后者覆盖），保持顺序。
     */
    fun normalize(rules: List<JumpRule>): List<JumpRule> {
        val byId = LinkedHashMap<String, JumpRule>()
        for (rule in rules) {
            val source = normalizePattern(rule.source)
            val target = normalizePattern(rule.target)
            val normalized = JumpRule(source, target, rule.action)
            // 后者覆盖前者，但保持第一次出现的位置（LinkedHashMap.put 不改变已有键的顺序）。
            byId[normalized.id] = normalized
        }
        return byId.values.toList()
    }

    /** 规范化一段包名 / 通配符匹配文本（用于 source / target）。空串与 star 输入都归一为 "*"。 */
    fun normalizePattern(raw: String?): String {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty()) return WILDCARD
        val lower = text.lowercase()
        if (text == WILDCARD || lower == "any" || text == "全部" || text == "任意" ||
            text == "任意应用" || lower == "all" || text == "所有"
        ) {
            return WILDCARD
        }
        return text
    }

    private fun parseAction(value: Any?): JumpAction? {
        val text = value?.toString()?.trim()?.lowercase() ?: return null
        return when (text) {
            "allow" -> JumpAction.ALLOW
            "deny" -> JumpAction.DENY
            else -> null
        }
    }

    private fun actionName(action: JumpAction): String = when (action) {
        JumpAction.ALLOW -> "allow"
        JumpAction.DENY -> "deny"
    }

    private fun score(rule: JumpRule, source: String, target: String): Int? {
        val ruleSource = rule.source
        val ruleTarget = rule.target
        val sourceExact = ruleSource != WILDCARD && ruleSource == source
        val targetExact = ruleTarget != WILDCARD && ruleTarget == target
        val sourceWild = ruleSource == WILDCARD
        val targetWild = ruleTarget == WILDCARD
        return when {
            sourceExact && targetExact -> 3
            sourceExact && targetWild -> 2
            sourceWild && targetExact -> 2
            sourceWild && targetWild -> 1
            else -> null
        }
    }
}
