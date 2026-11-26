package com.docnotes.soap

/**
 * Finds words in a drafted note that have no support in the transcript, so the clinician can see
 * what the model added. Deliberately simple and conservative: a word counts as supported if the
 * transcript has the same word, the same stem ("pains" ~ "pain"), the same number ("three" ~ "3"),
 * or a common clinical abbreviation of it ("BP" ~ "blood pressure"). Numbers and sides (left/right)
 * must match exactly; those are the errors that matter most.
 */
object Grounding {
    private val token = Regex("""[A-Za-z]+|\d+(?:\.\d+)?""")

    /** Glue words and scribe phrasing that carry no clinical content of their own. */
    private val ignore = setOf(
        "the", "and", "for", "with", "from", "into", "onto", "over", "under", "per", "after", "before",
        "about", "around", "since", "then", "than", "that", "this", "these", "those", "has", "had", "have",
        "was", "were", "been", "being", "are", "his", "her", "hers", "their", "they", "she", "him", "its",
        "not", "but", "also", "any", "some", "very", "patient", "patients", "reports", "reported", "states",
        "complains", "complained", "presents", "presented", "noted", "diagnosis", "impression",
        "today", "currently", "ongoing", "needed", "required",
    )

    /** Abbreviation or rewording → transcript words, any of which supports it. */
    private val aliases: Map<String, List<String>> = mapOf(
        "bp" to listOf("blood", "pressure"), "hr" to listOf("heart", "pulse"), "pulse" to listOf("heart"),
        "temp" to listOf("temperature", "fever"), "temperature" to listOf("temp", "fever"),
        "sats" to listOf("saturation", "saturations", "oxygen", "spo"), "spo" to listOf("sats", "saturation", "oxygen"),
        "rr" to listOf("respiratory", "breathing"), "sob" to listOf("breath", "breathless"),
        "mg" to listOf("milligram", "milligrams"), "mcg" to listOf("microgram", "micrograms"),
        "kg" to listOf("kilo", "kilos", "kilogram", "kilograms"), "ml" to listOf("millilitre", "milliliter", "mls"),
        "hrs" to listOf("hours", "hour"), "mins" to listOf("minutes", "minute"), "yo" to listOf("year", "old"),
        "ecg" to listOf("ekg"), "ekg" to listOf("ecg"), "mi" to listOf("heart", "attack"),
        "follow" to listOf("review", "return", "see", "followup"), "review" to listOf("return", "see", "follow"),
        "return" to listOf("review", "see", "back", "come"), "lateral" to listOf("outer", "outside"),
        "medial" to listOf("inner", "inside"), "prescribed" to listOf("prescribe", "start", "started", "gave", "give"),
        "advised" to listOf("advise", "told", "call", "return"), "weeks" to listOf("week"), "days" to listOf("day"),
        "swelling" to listOf("swollen"), "swollen" to listOf("swelling"),
        // Irregular verbs: notes are written as instructions ("Give…"), dictation is past tense.
        "give" to listOf("gave", "given", "giving"), "gave" to listOf("give", "given"), "given" to listOf("gave", "give"),
        "tell" to listOf("told"), "told" to listOf("tell"), "take" to listOf("took", "taken", "taking"),
        "took" to listOf("take", "taken"), "see" to listOf("saw", "seen"), "come" to listOf("came"),
        "get" to listOf("got"), "send" to listOf("sent"), "begin" to listOf("began", "begun"),
    )

    private val units = listOf("zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine",
        "ten", "eleven", "twelve", "thirteen", "fourteen", "fifteen", "sixteen", "seventeen", "eighteen", "nineteen")
    private val tens = mapOf("twenty" to 20, "thirty" to 30, "forty" to 40, "fifty" to 50, "sixty" to 60,
        "seventy" to 70, "eighty" to 80, "ninety" to 90)

    private fun numberWord(w: String): Int? = units.indexOf(w).takeIf { it >= 0 } ?: tens[w]

    /** "38.0" → "38", "37.50" → "37.5"; whole numbers unchanged ("300" stays "300"). */
    private fun num(t: String) = if ('.' in t) t.trimEnd('0').trimEnd('.') else t

    private fun stem(w: String) = if (w.length >= 5) w.take(4) else w

    private class Vocab(val words: Set<String>, val stems: Set<String>, val numbers: Set<String>)

    private fun vocab(transcript: String): Vocab {
        val toks = token.findAll(transcript.lowercase()).map { it.value }.toList()
        val words = HashSet<String>(); val numbers = HashSet<String>()
        toks.forEachIndexed { i, t ->
            if (t[0].isDigit()) numbers += num(t)
            else {
                words += t
                numberWord(t)?.let { n ->
                    numbers += n.toString()
                    // "twenty five" → 25
                    val next = toks.getOrNull(i + 1)?.let { numberWord(it) }
                    if (n in 20..90 && next != null && next < 10) numbers += (n + next).toString()
                }
            }
        }
        return Vocab(words, words.mapTo(HashSet()) { stem(it) }, numbers)
    }

    private fun supported(w: String, v: Vocab): Boolean {
        if (w[0].isDigit()) return num(w) in v.numbers
        numberWord(w)?.let { return it.toString() in v.numbers || w in v.words }
        if (w in v.words) return true
        if (w == "left" || w == "right") return false // sides: exact only
        if (stem(w) in v.stems) return true
        // "ask" ~ "asked", "rest" ~ "resting": the transcript has a longer form of the same word.
        if (w.length >= 3 && v.words.any { it.length > w.length && it.startsWith(w) }) return true
        return aliases[w]?.any { it in v.words || stem(it) in v.stems } == true
    }

    /** Character ranges in [text] of words the transcript doesn't support. */
    fun ungrounded(text: String, transcript: String): List<IntRange> {
        if (text.isBlank() || transcript.isBlank()) return emptyList()
        val v = vocab(transcript)
        return token.findAll(text).mapNotNull { m ->
            val w = m.value.lowercase()
            // Short words are mostly glue; clinical abbreviations (BP, HR, mg) are still checked.
            val skip = !w[0].isDigit() && ((w.length < 3 && w !in aliases) || w in ignore)
            if (skip || supported(w, v)) null else m.range
        }.toList()
    }
}
