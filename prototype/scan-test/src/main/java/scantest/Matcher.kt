package scantest

import kotlin.math.ln

/**
 * Tells which card fills the picture by comparing all the recognised text with every card's printed text.
 * The number only decides between cards the text cannot separate, or for cards that print almost no text.
 */
class Matcher(texts: Map<String, String>) {
    private val grams = texts.mapValues { grams(it.value) }
    private val cardsWith = HashMap<String, MutableList<String>>().also { index ->
        grams.forEach { (card, set) -> set.forEach { index.getOrPut(it) { mutableListOf() } += card } }
    }
    private val weight = cardsWith.mapValues { ln(texts.size.toDouble() / it.value.size) }
    private val total = grams.mapValues { (_, set) -> set.sumOf { weight.getValue(it) } }

    fun pick(text: String, numbers: List<String>): String? {
        val read = grams(text.replace(NUMBER_LIKE, "")).filter { it in weight }
        val readTotal = read.sumOf { weight.getValue(it) }
        val shared = HashMap<String, Double>()
        for (gram in read) for (card in cardsWith.getValue(gram)) shared.merge(card, weight.getValue(gram), Double::plus)
        val scores = shared.mapValues { (card, sum) -> 2 * sum / (total.getValue(card) + readTotal) }
        val best = scores.entries.sortedByDescending { it.value }.take(2)
        val top = best.getOrNull(0)?.value ?: 0.0
        if (text.length >= 80 && top >= 0.5 && top - (best.getOrNull(1)?.value ?: 0.0) >= 0.1) return best[0].key
        return numbers.filter { (scores[it] ?: 0.0) >= 0.3 || grams.getValue(it).size < 20 }.maxByOrNull { scores[it] ?: 0.0 }
    }

    private companion object {
        val NUMBER_LIKE = Regex("\\S+-\\S*\\d{2,3}\\S*")
        val OTHER = Regex("[^a-z0-9]")
        fun grams(s: String) = s.lowercase()
            .map { when (it) { '0' -> 'o'; '1' -> 'i'; '5' -> 's'; '8' -> 'b'; else -> it } }.joinToString("")
            .replace(OTHER, "").windowed(4).toSet()
    }
}
