package com.docnotes.soap

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

data class SoapNote(
    val title: String = "",
    val subjective: String = "",
    val objective: String = "",
    val assessment: String = "",
    val plan: String = "",
)

object SoapParser {
    private val json = Json { isLenient = true }

    /**
     * Parses model output into display text (one "- " bullet per item). Truncated output
     * (token limit or cancel) is repaired first, so finished sections are kept.
     */
    fun parse(raw: String): SoapNote {
        val obj = parseObject(raw) ?: return SoapNote()
        return SoapNote(
            title = (obj["title"] as? JsonPrimitive)?.content.orEmpty().trim().removeSuffix(".").take(80),
            subjective = bullets(obj["subjective"]),
            objective = bullets(obj["objective"]),
            assessment = bullets(obj["assessment"]),
            plan = bullets(obj["plan"]),
        )
    }

    /** Keys present so far in a (possibly truncated) JSON object, in order. */
    fun partialFields(raw: String): List<String> = parseObject(raw)?.keys?.toList().orEmpty()

    private fun parseObject(raw: String): JsonObject? {
        val text = raw.trim()
        if (text.isEmpty()) return null
        return runCatching { json.parseToJsonElement(text) as? JsonObject }.getOrNull()
            ?: runCatching { json.parseToJsonElement(repair(text)) as? JsonObject }.getOrNull()
    }

    private val placeholder = Regex(
        """(none|nil|n/?a|unknown|not (documented|mentioned|stated|provided|reported|recorded|given|specified|available))( (dictated|provided|mentioned|recorded))?\.?""",
        RegexOption.IGNORE_CASE,
    )

    /** "None", "Not provided", "Allergies: None", "No vital signs provided": filler, not findings. */
    internal fun isPlaceholder(item: String): Boolean {
        val t = item.trim()
        if (placeholder.matches(t)) return true
        val afterLabel = t.substringAfter(':', "").trim()
        if (afterLabel.isNotEmpty() && placeholder.matches(afterLabel)) return true
        return Regex("""no .{1,40} (provided|documented|mentioned|recorded|given|dictated)\.?""", RegexOption.IGNORE_CASE).matches(t)
    }

    private fun bullets(e: JsonElement?): String {
        val items = when (e) {
            is JsonArray -> e.mapNotNull { (it as? JsonPrimitive)?.content }
            is JsonPrimitive -> e.content.lines()
            else -> emptyList()
        }
        return items
            .map { it.trim().replace(Regex("^([-•*]|\\d+[.)])\\s*"), "") }
            .filter { it.isNotEmpty() && !isPlaceholder(it) }
            .distinctBy { it.lowercase().trimEnd('.') }
            .joinToString("\n") { "- $it" }
    }

    /**
     * Closes a JSON prefix: drops a dangling key or separator, closes an open string,
     * then closes open arrays/objects.
     */
    internal fun repair(prefix: String): String {
        val stack = ArrayDeque<Char>()
        var inString = false
        var escape = false
        var stringStart = -1
        var stringIsKey = false
        var expectKey = false
        prefix.forEachIndexed { i, ch ->
            if (inString) {
                when {
                    escape -> escape = false
                    ch == '\\' -> escape = true
                    ch == '"' -> inString = false
                }
                return@forEachIndexed
            }
            when (ch) {
                '"' -> { inString = true; stringStart = i; stringIsKey = expectKey; expectKey = false }
                '{' -> { stack.addLast('}'); expectKey = true }
                '[' -> stack.addLast(']')
                '}', ']' -> stack.removeLastOrNull()
                ',' -> expectKey = stack.lastOrNull() == '}'
                ':' -> expectKey = false
            }
        }
        var s = prefix
        if (inString) {
            s = if (stringIsKey) s.substring(0, stringStart) else (if (escape) s.dropLast(1) else s) + "\""
        }
        // Drop a trailing key without a value, then any trailing comma.
        s = s.trimEnd().replace(Regex(""",?\s*"[^"]*"\s*:\s*$"""), "")
        s = s.trimEnd().removeSuffix(",")
        return s + stack.reversed().joinToString("")
    }
}

object SoapFormatter {
    fun plainText(title: String, s: String, o: String, a: String, p: String): String = buildString {
        if (title.isNotBlank()) append(title.trim()).append("\n\n")
        append("SUBJECTIVE\n").append(s.ifBlank { "Not documented." }.trim()).append("\n\n")
        append("OBJECTIVE\n").append(o.ifBlank { "Not documented." }.trim()).append("\n\n")
        append("ASSESSMENT\n").append(a.ifBlank { "Not documented." }.trim()).append("\n\n")
        append("PLAN\n").append(p.ifBlank { "Not documented." }.trim())
    }
}
