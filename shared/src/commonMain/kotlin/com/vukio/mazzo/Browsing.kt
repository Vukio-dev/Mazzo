package com.vukio.mazzo

/** Which Cards of a Collection to show and in what order. An empty filter lets every Card through. */
data class Browsing(
    val text: String = "",
    val colours: Set<String> = emptySet(),
    val types: Set<String> = emptySet(),
    val sets: Set<String> = emptySet(),
    val playset: PlaysetFilter? = null,
    /** Only the Kept Printings. Never in a Friend's Collection. */
    val isKept: Boolean = false,
    /** Also what the Friends have. Never in a Friend's Collection. */
    val withFriends: Boolean = false,
    val order: Order = Order.Number,
) {
    val filters = colours.size + types.size + sets.size + (if (playset == null) 0 else 1) +
        (if (isKept) 1 else 0) + if (withFriends) 1 else 0
}

/** In a Friend's Collection there is only [Incomplete], which means that the player still needs the Card. */
enum class PlaysetFilter { Incomplete, Exceeded }

/** Of card numbers or of Sets: the main ones, OP, go before EB, P, PRB and ST. */
val opFirst = compareBy<String>({ !it.startsWith("OP") }, { it })

/** [Number] goes Set by Set, as in [opFirst], and [Copies] puts the most first. */
enum class Order { Number, Name, Cost, Copies, MostValuable, LeastValuable;
    val isByValue get() = this == MostValuable || this == LeastValuable
}
