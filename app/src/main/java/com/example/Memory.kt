package com.example

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class MemoryItem(
    val id: String,
    val text: String,
    val createdAt: Long,
)

sealed class MemoryActionResult {
    data class Added(val item: MemoryItem) : MemoryActionResult()
    data class RejectedSensitive(val reason: String) : MemoryActionResult()
    data class Forgot(val removedCount: Int, val query: String) : MemoryActionResult()
    data object None : MemoryActionResult()
}

/**
 * Local encrypted memory store holding up to 50 short non-sensitive facts.
 * Filters out passwords, PINs, card numbers, SSNs, API keys, and ID numbers.
 */
object MemoryStore {
    const val MAX_MEMORIES = 50
    private const val MAX_FACT_LENGTH = 140

    private val sensitiveKeywordRegex = Regex(
        """\b(password|passcode|passphrase|pin code|my pin|secret key|api key|access token|cvv|cvc|ssn|social security|passport|driver'?s?\s*license|license number|national id|tax id|id number|account number|routing number|iban|sort code|bank account|credit card|debit card|card number|otp|verification code|2fa)\b""",
        RegexOption.IGNORE_CASE,
    )

    private val apiKeyPattern = Regex("""\b(AIza[0-9A-Za-z\-_]{16,}|sk-[0-9A-Za-z]{16,})\b""")
    private val ssnPattern = Regex("""\b\d{3}-\d{2}-\d{4}\b""")
    private val cardNumberPattern = Regex("""\b(?:\d[ -]?){13,19}\b""")
    private val explicitIdDigitsPattern = Regex("""\b(?:id|pin|code|#)\s*[:=#]?\s*\d{4,}\b""", RegexOption.IGNORE_CASE)

    private val forgetRegex = Regex(
        """^(?:hey\s+nova[,\s]+|nova[,\s]+)?(?:please\s+)?forget(?:\s+about|\s+that|\s+my)?\s+(.+)$""",
        RegexOption.IGNORE_CASE,
    )

    private val explicitRememberRegex = Regex(
        """^(?:hey\s+nova[,\s]+|nova[,\s]+)?(?:please\s+)?(?:remember(?:\s+that)?|don'?t\s+forget(?:\s+that)?|keep\s+in\s+mind(?:\s+that)?|note\s+that)\s+(.+)$""",
        RegexOption.IGNORE_CASE,
    )

    private val naturalFactPatterns = listOf(
        Regex("""\b(my name is [a-z][a-z '\-]{1,30})""", RegexOption.IGNORE_CASE),
        Regex("""\b(call me [a-z][a-z '\-]{1,24})""", RegexOption.IGNORE_CASE),
        Regex("""\b(my favorite [a-z ]{2,25} is [^.!?\n]{1,45})""", RegexOption.IGNORE_CASE),
        Regex("""\b(i'?m allergic to [^.!?\n]{2,40})""", RegexOption.IGNORE_CASE),
        Regex("""\b(i live in [^.!?\n]{2,35})""", RegexOption.IGNORE_CASE),
        Regex("""\b(i work as (?:a |an )?[^.!?\n]{2,35})""", RegexOption.IGNORE_CASE),
        Regex("""\b(i really (?:like|love|enjoy) [^.!?\n]{2,40})""", RegexOption.IGNORE_CASE),
    )

    private val stopWords = setOf(
        "the", "and", "for", "that", "this", "with", "about", "from", "have", "what",
        "your", "mine", "my", "me", "you", "was", "are", "all", "everything",
    )

    fun loadMemories(context: Context): List<MemoryItem> {
        val raw = NovaPrefs.prefs(context).getString(NovaPrefs.KEY_MEMORIES_JSON, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val text = obj.optString("text").trim()
                    if (text.isNotEmpty() && !containsSensitiveData(text)) {
                        add(
                            MemoryItem(
                                id = obj.optString("id").ifBlank { UUID.randomUUID().toString() },
                                text = text,
                                createdAt = obj.optLong("createdAt", System.currentTimeMillis()),
                            )
                        )
                    }
                }
            }.takeLast(MAX_MEMORIES)
        }.getOrDefault(emptyList())
    }

    private fun saveMemories(context: Context, items: List<MemoryItem>) {
        val capped = items.takeLast(MAX_MEMORIES)
        val arr = JSONArray()
        capped.forEach { item ->
            arr.put(
                JSONObject()
                    .put("id", item.id)
                    .put("text", item.text)
                    .put("createdAt", item.createdAt)
            )
        }
        NovaPrefs.prefs(context).edit()
            .putString(NovaPrefs.KEY_MEMORIES_JSON, arr.toString())
            .apply()
        NovaState.updateMemories(capped)
    }

    fun containsSensitiveData(text: String): Boolean {
        return sensitiveKeywordRegex.containsMatchIn(text) ||
            apiKeyPattern.containsMatchIn(text) ||
            ssnPattern.containsMatchIn(text) ||
            cardNumberPattern.containsMatchIn(text) ||
            explicitIdDigitsPattern.containsMatchIn(text)
    }

    fun addMemory(context: Context, rawFact: String): MemoryActionResult {
        val cleaned = rawFact.trim().replace(Regex("""\s+"""), " ").trimEnd('.', '!', '?')
        if (cleaned.length < 3) return MemoryActionResult.None
        if (containsSensitiveData(cleaned)) {
            return MemoryActionResult.RejectedSensitive(
                "Skipped saving that so passwords, PINs, or ID numbers stay private."
            )
        }
        val clipped = if (cleaned.length > MAX_FACT_LENGTH) {
            cleaned.take(MAX_FACT_LENGTH - 1).trimEnd() + "…"
        } else {
            cleaned
        }

        val current = loadMemories(context).toMutableList()
        current.removeAll { it.text.equals(clipped, ignoreCase = true) }
        val newItem = MemoryItem(
            id = UUID.randomUUID().toString(),
            text = clipped,
            createdAt = System.currentTimeMillis(),
        )
        current.add(newItem)
        val trimmed = if (current.size > MAX_MEMORIES) {
            current.takeLast(MAX_MEMORIES)
        } else {
            current
        }
        saveMemories(context, trimmed)
        return MemoryActionResult.Added(newItem)
    }

    fun removeMemoryById(context: Context, id: String) {
        val updated = loadMemories(context).filterNot { it.id == id }
        saveMemories(context, updated)
    }

    fun forgetMatching(context: Context, query: String): Int {
        val cleaned = query.trim().trimEnd('.', '!', '?').lowercase()
        if (cleaned.isEmpty()) return 0
        val current = loadMemories(context)
        if (cleaned == "everything" || cleaned == "all" || cleaned == "all memories") {
            saveMemories(context, emptyList())
            return current.size
        }

        val tokens = cleaned.split(Regex("""[^a-z0-9]+"""))
            .filter { it.length >= 2 && it !in stopWords }
            .toSet()

        val remaining = current.filterNot { item ->
            val lower = item.text.lowercase()
            lower.contains(cleaned) || (tokens.isNotEmpty() && tokens.any { token -> lower.contains(token) })
        }
        val removed = current.size - remaining.size
        if (removed > 0) {
            saveMemories(context, remaining)
        }
        return removed
    }

    fun clearAll(context: Context) {
        saveMemories(context, emptyList())
    }

    /**
     * Inspects a user sentence (voice transcript or typed chat) for "forget ...",
     * explicit "remember ...", or short natural personal facts.
     */
    fun processUserUtterance(context: Context, utterance: String): MemoryActionResult {
        val trimmed = utterance.trim()
        if (trimmed.isEmpty()) return MemoryActionResult.None

        forgetRegex.find(trimmed)?.let { match ->
            val query = match.groupValues[1].trim()
            val removed = forgetMatching(context, query)
            return MemoryActionResult.Forgot(removedCount = removed, query = query)
        }

        explicitRememberRegex.find(trimmed)?.let { match ->
            val fact = match.groupValues[1].trim()
            return addMemory(context, fact)
        }

        if (containsSensitiveData(trimmed)) {
            return MemoryActionResult.None
        }

        for (pattern in naturalFactPatterns) {
            val match = pattern.find(trimmed)
            if (match != null) {
                val fact = match.groupValues[1].trim()
                if (fact.length in 6..MAX_FACT_LENGTH) {
                    return addMemory(context, fact)
                }
            }
        }
        return MemoryActionResult.None
    }
}
