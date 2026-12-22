package scantest

/** Finds card numbers in recognised text, treating characters OCR confuses (O/0, I/1, S/5...) as the same. */
class Reader(numbers: Collection<String>) {
    private val byShape = numbers.associateBy { shape(it) }

    fun find(text: String): List<String> =
        PATTERN.findAll(shape(text)).mapNotNull { byShape[it.value.replace(Regex("\\s"), "")] }.distinct().toList()

    private companion object {
        // Prefixes after shape(): OP, ST, EB, PRB and the promo P.
        val PATTERN = Regex("(?:(?:0P|5T|E8|PR8)\\s?\\d\\s?\\d|(?<![A-Z0-9])P)\\s?-\\s?\\d\\s?\\d\\s?\\d")

        fun shape(s: String) = s.uppercase().map {
            when (it) {
                'O', 'Q', 'D' -> '0'
                'I', 'L', '|' -> '1'
                'Z' -> '2'
                'S' -> '5'
                'B' -> '8'
                '–', '—', '_', '~' -> '-'
                else -> it
            }
        }.joinToString("")
    }
}
