package com.vukio.mazzo

/** Which Cards of the Collection to show and in what order. An empty filter lets every Card through. */
data class Browsing(
    val text: String = "",
    val colours: Set<String> = emptySet(),
    val types: Set<String> = emptySet(),
    val sets: Set<String> = emptySet(),
    val playset: PlaysetFilter? = null,
    val order: Order = Order.Number,
) {
    val filters = colours.size + types.size + sets.size + if (playset == null) 0 else 1
}

enum class PlaysetFilter { Incomplete, Exceeded }

/** [Copies] puts the most first. */
enum class Order { Number, Name, Cost, Copies }
