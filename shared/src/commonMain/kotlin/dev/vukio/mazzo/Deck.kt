package dev.vukio.mazzo

/** In English in every language. */
enum class Format { Standard, Extra }

/** The Sections of One Piece, with the Copies that a finished Deck has in each. */
enum class Section(val size: Int) { Leader(1), Main(50) }

/** How the player's Decks are ordered in their tab. Each one goes one way, and ties go by name. */
enum class DeckOrder { Name, Newest, FewestCardsLeft, Cheapest }

/** A Card in a Deck. It has no Copies there if the player just took the last one or if the search found it. */
data class DeckCard(
    val card: Card,
    val section: Section,
    val quantity: Int,
    /** Copies that the player owns, of any Printing. */
    val owned: Int,
    /** What is on the way of each Printing of the Card, which can be more than the Deck lacks. */
    val onTheWay: List<PrintingCopies>,
    /** The names of the other Decks with this Card, if the player owns too few Copies for all of them together. */
    val alsoIn: List<String>,
    /** The original, or null for a Card without Printings. */
    val picture: CardPrinting?,
    /** The Printings that can be added to the Collection, the original first. */
    val printings: List<Printing>,
    /** What is wrong with it in the Deck or, if it has no Copies there, what would be with one. */
    val problems: List<DeckProblem>,
    /** The Friends, and then the members of Communities that the player chose, that the Deck counts on for the Copies that they lack. */
    val asked: List<AskedCopies>,
    /** Those who have more Copies than they are asked for. While there are some [toBuy], only those the player does not count on. */
    val otherFriends: List<Friend>,
    /** The members who offer more Copies than they are asked for, in no order. [Deck.offersOf] has them in that of the list. */
    val offers: List<Offer>,
) {
    /** None of a Card that is gone, because nobody can get it. */
    val missing = if (card.isGone) 0 else (quantity - owned).coerceAtLeast(0)

    /** The [missing] Copies that are on the way. */
    val coming = minOf(missing, onTheWay.sumOf { it.quantity })

    private val uncovered = missing - coming - asked.sumOf { it.quantity }

    /** The [missing] Copies that are not on the way and that neither a Friend nor a chosen member covers, except those [unreleased]. */
    val toBuy = if (card.isUnreleased) 0 else uncovered

    /** The [missing] Copies that nobody can buy yet. */
    val unreleased = if (card.isUnreleased) uncovered else 0
}

/** What a Deck asks a [friend] for, who can be a member of a Community. */
data class GiverToAsk(val giver: Giver, val cards: List<AskedCard>) {
    val copies get() = cards.sumOf { it.copies.quantity }

    /** How many of the [cards] are in an Agreed Trade. */
    val agreed get() = cards.count { it.copies.askingState == AskingState.Agreed }

    /** What is left to propose of every Card together, for a single Trade, or null if nothing is. */
    val tradeToPropose get() = cards.flatMap { it.copies.toPropose }.takeIf { it.isNotEmpty() }?.let { TradeToPropose(giver, it) }

    /** To send in any chat. */
    val text get() = cards.joinToString("\n") { shoppingLine(it.copies.quantity, it.row.card) }
}

/** A [member] who offers [copies] of a Card, and how many [otherCards] of those left to buy they offer too. */
data class MemberOffer(val member: Member, val copies: Int, val otherCards: Int)

/** The part of a [row] that a Friend or a chosen member covers with their [copies]. */
data class AskedCard(val row: DeckCard, val copies: AskedCopies) {
    /** The other Friends that the player can switch to. */
    val others = row.otherFriends.filter { it.player != copies.giver.player }
}

/** Such as `2x Nico Robin (OP01-017)`. */
private fun shoppingLine(copies: Int, card: Card) = "${copies}x ${card.name} (${card.number})"

/** With the spaces around them, so that replacing them leaves no double ones. */
private val brackets = Regex("[()\\s]+")

data class Deck(
    val id: String,
    val name: String,
    val format: Format,
    /** As in [SavedDeck]. */
    val created: Long?,
    /** By number. */
    private val cards: List<DeckCard>,
    /** What stops it from being Legal, except for what it still lacks. A banned pair counts once. */
    val problems: List<DeckProblem>,
    /** What rules about to start will add to [problems]. */
    val notices: List<ComingProblem>,
    /** The text of a Leader with its own deck rule, which Mazzo does not check. */
    val leaderRule: String?,
) {
    /** Null until the player chooses one. */
    val leader = cards.find { it.section == Section.Leader && it.quantity > 0 }

    /** The [leader], and any other that the player just took out. */
    val leaderRows = cards.filter { it.section == Section.Leader }
    val main = cards.filter { it.section == Section.Main }

    val isEmpty = cards.all { it.quantity == 0 }

    /** How many Copies its Sections still have no Card for. */
    val emptyPlaces = Section.entries.sumOf { section ->
        (section.size - cards.filter { it.section == section }.sumOf { it.quantity }).coerceAtLeast(0)
    }

    /** Copies that the player lacks, Leader included. */
    val missing = cards.sumOf { it.missing }

    /** The Cards with [missing] Copies on the way, the Leader first. */
    val onTheWay = (leaderRows + main).filter { it.coming > 0 }

    val copiesOnTheWay get() = onTheWay.sumOf { it.coming }

    /** Whether it has its Leader and all its cards, and none are missing. */
    val isReady get() = leader != null && main.sumOf { it.quantity } == Section.Main.size &&
        // Not [missing], which counts none of a Card that is gone.
        cards.all { it.owned >= it.quantity }

    /** What to ask each Friend and then each chosen member for, by their name and with the Leader first. */
    val toAsk = (leaderRows + main).flatMap { row -> row.asked.map { AskedCard(row, it) } }
        .groupBy { it.copies.giver }.map { (giver, cards) -> GiverToAsk(giver, cards) }
        .sortedWith(compareBy({ it.giver is Member }, { it.giver.name.lowercase() }))

    /** What is left to propose to each Friend and each chosen member. */
    val tradesToPropose get() = toAsk.mapNotNull { it.tradeToPropose }

    /** The Cards with Copies that are not on the way and that neither the player, their Friends nor the chosen members have, the Leader first. */
    val toBuy = (leaderRows + main).filter { it.toBuy > 0 }

    /** How many Cards [toBuy] some member offers. */
    val offeredToBuy get() = toBuy.count { it.offers.isNotEmpty() }

    /** The Cards [toBuy] that each member offers, by their id, with how many of the Copies to buy they would cover. */
    private val coveredBy by lazy {
        toBuy.flatMap { row -> row.offers.map { Triple(it.member.player, row.card, minOf(it.copies, row.toBuy)) } }.groupBy { it.first }
    }

    /** The members who offer the Card of a [row], first whoever covers the most of what is left to buy and then whoever offers more of it. */
    fun offersOf(row: DeckCard): List<MemberOffer> = row.offers
        .sortedWith(
            compareByDescending<Offer> { offer -> coveredBy[offer.member.player].orEmpty().sumOf { it.third } }
                .thenByDescending { it.copies }.thenBy { it.member.name.lowercase() }
        )
        .map { (member, copies) -> MemberOffer(member, copies, othersOf(member.player).count { it != row.card }) }

    /** The Cards [toBuy] that the member with that [player] offers. */
    fun othersOf(player: String): List<Card> = coveredBy[player].orEmpty().map { it.second }

    /** The Unreleased cards that it lacks, the Leader first. */
    val unreleased = (leaderRows + main).filter { it.unreleased > 0 }

    /**
     * The page of each part of what it lacks: one with what is on the way, one for each Friend or member to ask, one to buy and one
     * with what is Unreleased. With a single one there is no summary.
     */
    val parts: List<Screen> get() = listOfNotNull(OpenDeckOnTheWay(id).takeIf { onTheWay.isNotEmpty() }) +
        toAsk.map { OpenAsked(id, it.giver.player) } +
        listOfNotNull(OpenBuy(id).takeIf { toBuy.isNotEmpty() }, OpenUnreleased(id).takeIf { unreleased.isNotEmpty() })

    /** Every one that can be open while the Deck is as it is. */
    internal val screens get() = parts + OpenDeck(id) + listOfNotNull(OpenBoosters(id).takeIf { toBuy.isNotEmpty() })

    /** [toBuy] in an [order], with these [prices] by number. Without any, the orders by price are the same as [BuyOrder.Number]. */
    fun toBuy(order: BuyOrder, prices: Map<String, Int?>): List<DeckCard> {
        val byNumber = compareBy<DeckCard, String>(opFirst) { it.card.number }
        return toBuy.sortedWith(
            when (order) {
                BuyOrder.Price -> compareByDescending<DeckCard> { prices[it.card.number] ?: -1 }.then(byNumber)
                BuyOrder.Cheapest -> compareBy<DeckCard> { prices[it.card.number] ?: Int.MAX_VALUE }.then(byNumber)
                BuyOrder.Number -> byNumber
                BuyOrder.Name -> compareBy<DeckCard> { it.card.name.lowercase() }.then(byNumber)
            }
        )
    }

    /** What buying the Copies in [toBuy] costs with these [prices], by number, or null if none of its Cards has one. */
    fun buyTotal(prices: Map<String, Int?>) = buyTotal(toBuy.associate { it.card.number to it.toBuy }, prices)

    /** [toBuy] to send in any chat. */
    val shoppingText get() = toBuy.joinToString("\n") { shoppingLine(it.toBuy, it.card) }

    /** [toBuy] as Cardmarket reads it, which loses the rest of a line after a bracket. */
    val cardmarketText get() = toBuy.joinToString("\n") {
        "${it.toBuy}x ${it.card.name.replace(brackets, " ").trim()} ${it.card.number}"
    }

    val copiesToBuy get() = toBuy.sumOf { it.toBuy }

    val copiesUnreleased get() = unreleased.sumOf { it.unreleased }

    /**
     * Every Card, the Leader first, as simulators read them: `4xOP01-016`. More than 9 Copies take several lines, because
     * OPTCGSim reads a single digit and loses the rest of the Deck after a `10x`.
     */
    val list get() = (leaderRows + main).flatMap { row -> (1..row.quantity).chunked(9) { "${it.size}x${row.card.number}" } }
        .joinToString("\n")

    /** Opens the Deck in oplaytcg.com, or null if its code cannot hold it. */
    val link: String? get() {
        // Two phones without a connection can leave a Deck with two Leaders.
        val leaders = leaderRows.filter { it.quantity > 0 }.map { it.card.number }
        if (leaders.size > 1) return null
        val quantities = main.filter { it.quantity > 0 }.associate { it.card.number to it.quantity }
        return writeDeckCode(leaders.firstOrNull(), quantities)?.let(::deckLink)
    }

    /** How far Main is from finished, such as `32/50`. */
    val counter = "${main.sumOf { it.quantity }}/${Section.Main.size}"
}

/** The player's Decks in the chosen [order], or by name while it needs prices that are not there. */
data class DeckList(val decks: List<Deck>, val order: DeckOrder, val lacksPrices: Boolean)

/** [decks], which come by name, in an [order] with these [prices] by number. The sort is stable, so ties stay by name. */
internal fun sortDecks(decks: List<Deck>, order: DeckOrder, prices: Map<String, Int?>): List<Deck> = when (order) {
    DeckOrder.Name -> decks
    DeckOrder.Newest -> decks.sortedByDescending { it.created }
    DeckOrder.FewestCardsLeft -> decks.sortedBy { it.missing + it.emptyPlaces }
    DeckOrder.Cheapest -> {
        // What finishing a Deck with empty places costs is not known.
        val (full, unfinished) = decks.partition { it.emptyPlaces == 0 }
        // As in [TournamentOrder.Cheapest], a total that leaves Cards out goes after the others, because it says less than it costs.
        full.sortedWith(
            compareBy(
                { deck -> deck.toBuy.any { prices[it.card.number] == null } },
                { if (it.toBuy.isEmpty()) 0 else it.buyTotal(prices)?.cents ?: Int.MAX_VALUE },
            )
        ) + unfinished
    }
}

/** The [cents] of euro that a shopping list costs, without its Cards that have no price. */
data class BuyTotal(val cents: Int, val cardsWithoutPrice: Int)

/** What the Copies in [toBuy] cost with these [prices], both by number, or null if none of its Cards has one. */
internal fun buyTotal(toBuy: Map<String, Int>, prices: Map<String, Int?>): BuyTotal? {
    val costs = toBuy.mapNotNull { (number, copies) -> prices[number]?.let { it * copies } }
    return if (costs.isEmpty()) null else BuyTotal(costs.sum(), toBuy.size - costs.size)
}

/**
 * Of the Cards left to buy. [Price] puts the most expensive first, by one Copy, [Cheapest] the other way round, and
 * [Number] goes as in [opFirst].
 */
enum class BuyOrder { Price, Cheapest, Number, Name;
    val isByPrice get() = this == Price || this == Cheapest
}

/** The prices of the Cards on a shopping list in cents of euro and by number. */
data class BuyPrices(
    /** Those without a price have null, and those without an answer are not there. */
    val byNumber: Map<String, Int?> = emptyMap(),
    /** Whether asking for those that are not there failed. */
    val isUnreachable: Boolean = false,
)

/** The screen of a Deck. */
data class OpenDeck(val id: String) : Screen

/** The page with what a [deck] lacks that is on the way. */
data class OpenDeckOnTheWay(val deck: String) : Screen

/** The page with what a [deck] asks a Friend or a member for. */
data class OpenAsked(val deck: String, val player: String) : Screen

/** The page with what is left to buy for a [deck]. */
data class OpenBuy(val deck: String) : Screen

/** The page with the Unreleased cards that a [deck] lacks. */
data class OpenUnreleased(val deck: String) : Screen
