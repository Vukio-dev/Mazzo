package com.vukio.mazzo

/** The digits of a code, for the values 0 to 63. */
private const val ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"

/** The only version of the code that Mazzo knows. */
private const val VERSION = '2'

/** The start of a card number, by the value that stands for it. */
private val families = listOf("OP", "ST", "EB", "PRB", "P")

/** Instead of a family, for a Card with its number written in full, which leaves more room for the quantity. */
private const val IN_FULL = 15

private const val PAGE = "https://oplaytcg.com/deck-builder"

private val link = Regex("""${Regex.escape(PAGE)}\?([^\s#"<>]*)""")

private val codedNumber = Regex("(?:(OP|ST|EB|PRB)([0-9]{2})|P)-([0-9]{3})")
private val fullNumber = Regex("[A-Z]+[0-9]*-[0-9]{3}")

/** The codes in the first link to a Deck of oplaytcg.com in [text]. There are none without a link, and a good one has one. */
internal fun deckCodesIn(text: String): List<String> =
    link.find(text)?.groupValues?.get(1).orEmpty().split("&").filter { it.startsWith("d=") }
        // The text may go on right after the link, such as with a full stop.
        .map { field -> field.removePrefix("d=").trimEnd { it !in ALPHABET } }

internal fun deckLink(code: String) = "$PAGE?d=$code"

/** The quantities, by number and with the Leader first, of the Cards in a [code], or null if anything in it is wrong. */
internal fun readDeckCode(code: String): Map<String, Int>? {
    if (code.length < 3 || code.first() != VERSION || code.any { it !in ALPHABET }) return null
    val payload = code.substring(1, code.lastIndex)
    if (code.last() != checkCharacter(payload)) return null
    val bits = payload.map { ALPHABET.indexOf(it).inBits(6) }.joinToString("")
    var position = 0
    // Past the end there are zeros, and the last check refuses the code.
    fun read(size: Int) = (1..size).fold(0) { value, _ -> value * 2 + if (bits.getOrNull(position++) == '1') 1 else 0 }

    val quantities = mutableMapOf<String, Int>()
    var set: Int? = null
    if (read(1) == 1) {
        set = read(11)
        quantities[cardNumber(set, read(10)) ?: return null] = 1
    }
    repeat(read(7)) {
        val isSameSet = read(1) == 1
        val family = if (isSameSet) null else read(4)
        val number: String
        val quantity: Int
        if (family == IN_FULL) {
            number = (0..read(5)).map { read(7).toChar() }.joinToString("")
            if (!fullNumber.matches(number)) return null
            quantity = read(7)
            // Nobody has seen which set the next Card would share if this one is of another.
            if (inBits(number)?.first != set) set = null
        } else {
            if (family != null) set = family * 128 + read(7)
            number = cardNumber(set ?: return null, read(10)) ?: return null
            quantity = read(2) + 1
        }
        if (quantity == 0) return null
        quantities[number] = (quantities[number] ?: 0) + quantity
    }
    val isWhole = bits.length - position in 0..5 && '1' !in bits.substring(position)
    return quantities.takeIf { isWhole && it.isNotEmpty() }
}

/** The code of a Deck with the quantities of [main] by number, or null if it does not fit in one. */
internal fun writeDeckCode(leader: String?, main: Map<String, Int>): String? {
    if (main.size > 127 || main.values.any { it > 127 }) return null
    val bits = StringBuilder()
    var set: Int? = null
    if (leader == null) {
        bits.append('0')
    } else {
        val (leaderSet, number) = inBits(leader) ?: return null
        bits.append('1').append(leaderSet.inBits(11)).append(number.inBits(10))
        set = leaderSet
    }
    bits.append(main.size.inBits(7))
    for ((cardNumber, quantity) in main.entries.sortedBy { it.key }) {
        val (cardSet, number) = inBits(cardNumber) ?: return null
        if (quantity > 4) {
            bits.append('0').append(IN_FULL.inBits(4)).append((cardNumber.length - 1).inBits(5))
            cardNumber.forEach { bits.append(it.code.inBits(7)) }
            bits.append(quantity.inBits(7))
            // So the next Card says its own.
            set = null
        } else {
            if (cardSet == set) bits.append('1') else bits.append('0').append(cardSet.inBits(11))
            bits.append(number.inBits(10)).append((quantity - 1).inBits(2))
            set = cardSet
        }
    }
    val payload = bits.chunked(6).map { ALPHABET[it.padEnd(6, '0').toInt(2)] }.joinToString("")
    return "$VERSION$payload${checkCharacter(payload)}"
}

private fun checkCharacter(payload: String) = ALPHABET[payload.fold(7) { sum, it -> (31 * sum + it.code) % 4093 } % 64]

private fun Int.inBits(size: Int) = toString(2).padStart(size, '0')

/** The family and set of a card number together, and the rest of it, or null if a code has no family for it. */
private fun inBits(cardNumber: String): Pair<Int, Int>? {
    val (family, set, number) = codedNumber.matchEntire(cardNumber)?.destructured ?: return null
    return families.indexOf(family.ifEmpty { "P" }) * 128 + (set.toIntOrNull() ?: 0) to number.toInt()
}

/** The opposite of [inBits], or null if no Card can have that number. */
private fun cardNumber(set: Int, number: Int): String? {
    val family = families.getOrNull(set / 128) ?: return null
    val digits = if (family == "P" && set % 128 == 0) "" else "${set % 128}".padStart(2, '0')
    return "$family$digits-${"$number".padStart(3, '0')}".takeIf(codedNumber::matches)
}
