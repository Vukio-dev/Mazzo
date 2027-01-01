package dev.vukio.mazzo

import kotlin.time.Instant
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import kotlinx.serialization.json.Json

@Serializable
data class Card(
    val number: String,
    val name: String,
    /** Null for a Card that a Deck may contain without limit. */
    @SerialName("copyLimit") val playset: Int?,
    /** Leader, Character, Event or Stage. */
    @SerialName("category") val type: String,
    @SerialName("colors") val colours: List<String>,
    /** The source writes a Leader's life here. */
    @SerialName("cost") private val costOrLife: Int?,
    val effect: String? = null,
    val trigger: String? = null,
    /** Such as Straw Hat Crew. */
    @SerialName("types") val traits: List<String> = emptyList(),
    val power: Int? = null,
    val counter: Int? = null,
    /** Whether the official card list lacks it. Its one Printing is made up by the [Catalogue] that has it. */
    @SerialName("unreleased") val isUnreleased: Boolean = false,
    /** Whether the Catalogue does not have it, so that only its [number] is known. */
    @Transient val isGone: Boolean = false,
) {
    val set get() = number.substringBefore("-")

    /** Where it goes in a Deck. */
    val section get() = if (type == "Leader") Section.Leader else Section.Main

    /** Null for a Leader and for the few Cards printed without one. */
    val cost get() = costOrLife.takeIf { type != "Leader" }

    /** Only a Leader has it. */
    val life get() = costOrLife.takeIf { type == "Leader" }

    /** What the card says, except for its number and its figures. */
    val printedText get() = listOfNotNull(effect, trigger, name, traits.joinToString("/")).joinToString(" ")

    /** [copies] against the Playset, such as `3/4`, or alone if the Card has none. */
    fun total(copies: Int) = if (playset == null) "$copies" else "$copies/$playset"
}

/** What stands in for a Card that the Catalogue does not have, whose Section only a Deck knows. */
private fun goneCard(number: String, section: Section = Section.Main) = Card(
    number,
    name = number,
    playset = null,
    type = if (section == Section.Leader) "Leader" else "",
    colours = emptyList(),
    costOrLife = null,
    isGone = true,
)

/** What tells a Printing from any other, even when the rest of its data changes. */
data class PrintingId(val language: String, val id: String)

@Serializable
data class Printing(
    val language: String,
    val id: String,
    @SerialName("card") val cardNumber: String,
    /** What it was sold in. */
    val product: String,
    val rarity: String,
    /** Where its picture is on the internet, 600 px wide. */
    val picture: String,
    /** No longer in the official card list. */
    @SerialName("retired") val isRetired: Boolean,
    /** Null if it has none, which Standard always allows. */
    val block: Int? = null,
    /** Worked out by the Catalogue that has it. */
    @Transient val nameTie: NameTie = NameTie.None,
    /** Whether it is the made-up one of an Unreleased card. */
    @Transient val isUnreleased: Boolean = false,
) {
    val identity get() = PrintingId(language, id)
}

/** A Printing together with its Card. */
data class CardPrinting(val card: Card, val printing: Printing)

/** How many Copies of [printing] its player owns, and whether they keep it. 0 for one just removed or that they still keep. */
data class PrintingCopies(
    val printing: Printing,
    val quantity: Int,
    val isKept: Boolean = false,
    /** The Friends that have it, those with the most Copies first. Empty unless the player asked to see them. */
    val friends: List<CopiesOfFriend> = emptyList(),
    /** Whether it is there only because of the [friends], and not because the player owns it or has just corrected it. */
    val isOnlyOfFriends: Boolean = false,
    /** Whether the player has just removed the last Copy, which can still be undone. */
    val isJustRemoved: Boolean = false,
) {
    val friendCopies get() = friends.sumOf { it.quantity }
}

/** How many Copies of a Printing a [friend] owns, and whether they keep it. */
data class CopiesOfFriend(val friend: Friend, val quantity: Int, val isKept: Boolean)

private val mostCopiesFirst = compareByDescending<CopiesOfFriend> { it.quantity }.thenBy { it.friend.name.lowercase() }

/** What the [friends] have of each Printing, also what they keep. */
internal fun copiesOfFriends(friends: List<FriendWithCopies>): Map<PrintingId, List<CopiesOfFriend>> =
    friends.flatMap { (friend, copies, marks) ->
        val kept = marks.map { it.identity }.toSet()
        copies.map { row -> PrintingId(row.language, row.printing).let { it to CopiesOfFriend(friend, row.quantity, it in kept) } }
    }.groupBy({ it.first }, { it.second }).mapValues { (_, copies) -> copies.sortedWith(mostCopiesFirst) }

/** A Card of a Collection, with the Copies that its player owns of each Printing. */
data class OwnedCard(
    val card: Card,
    val copiesByPrinting: List<PrintingCopies>,
    /** The rest of its Printings that can be added. */
    val otherPrintings: List<Printing>,
    /** In a Friend's Collection or a member's Spares, how many Copies the player has. Null in their own. */
    val playerCopies: Int? = null,
    /** Of any Printing, also when only the Kept ones show. */
    private val allCopies: Int = copiesByPrinting.sumOf { it.quantity },
    /**
     * In the Spares of a member, how many Copies they offer of any Printing, and then the quantity of each Printing is only the
     * most that can be of it. Null in a Collection.
     */
    val offered: Int? = null,
) {
    /** Those that somebody has, or that the player keeps without Copies. */
    val printings = copiesByPrinting.count { it.quantity > 0 || it.friends.isNotEmpty() || it.isKept }
    val copies = offered ?: copiesByPrinting.sumOf { it.quantity }
    val friendCopies = copiesByPrinting.sumOf { it.friendCopies }
    val isOnlyOfFriends get() = copiesByPrinting.all { it.isOnlyOfFriends }

    /** The Friends that have any of its Printings with how many Copies, those with the most first. */
    val friends: List<Pair<Friend, Int>> get() =
        copiesByPrinting.flatMap { it.friends }.groupBy { it.friend }
            .map { (friend, copies) -> CopiesOfFriend(friend, copies.sumOf { it.quantity }, isKept = false) }
            .sortedWith(mostCopiesFirst).map { it.friend to it.quantity }
    val total = offered?.toString() ?: card.total(allCopies)

    /** With other quantities in the Printings shown, which the Copies of any Printing follow. */
    fun withCopies(changed: List<PrintingCopies>) = copy(
        copiesByPrinting = changed,
        allCopies = allCopies + changed.sumOf { it.quantity } - copiesByPrinting.sumOf { it.quantity },
    )

    /** How many Spares are not Kept, so that they can be given away or sold. Only right when every Printing shows. */
    val sparesToGive get() =
        if (card.playset == null) 0
        else minOf(allCopies - card.playset, copiesByPrinting.sumOf { if (it.isKept) 0 else it.quantity }).coerceAtLeast(0)
}

/** A Printing open at full width. */
data class LargeCard(
    val card: Card,
    val printing: Printing,
    /** How many Copies of [printing] the player owns. */
    val quantity: Int,
    /** How many of [printing] are on the way. */
    val onTheWay: Int,
    /** The Card's other Printings that the arrows lead to, or null at the end. */
    val previous: Printing?,
    val next: Printing?,
)

/** Copies of one Printing of a Card in the tray. */
data class TrayRow(
    val card: Card,
    /** Null until the player chooses it. */
    val printing: Printing?,
    val quantity: Int,
    /** The Printings to choose from, the original first. */
    val printings: List<Printing>,
    /** Copies of the Card, of any Printing, in the whole tray. */
    val cardCopiesInTray: Int,
    /** Copies of the Card, of any Printing, that the player owns. */
    private val ownedCopies: Int,
) {
    private val copiesAfterAdding = ownedCopies + cardCopiesInTray
    val total = card.total(copiesAfterAdding)
    val isOverPlayset = card.playset != null && copiesAfterAdding > card.playset

    /** Whether the Copies of the Card that the camera counts go to this row, as [Mazzo.putInTray] decides. */
    val takesScanned = printing == printings.singleOrNull()

    /** Copies that would complete the Playset. */
    val lacking = if (card.playset == null) 0 else (card.playset - copiesAfterAdding).coerceAtLeast(0)
}

@Serializable
class Catalogue(
    private val cards: List<Card>,
    @SerialName("printings") private val unnamed: List<Printing>,
    /** When its content last changed, in a form that sorts as text. Empty in a file from before there were dates. */
    val published: String = "",
    private val rules: Rules = Rules(),
    /** Empty in a file from before there were products. */
    private val products: List<Product> = emptyList(),
) {
    // ADR 0001: the Copies of an Unreleased card are of the regular Printing that it will have. Last, so that searches
    // show them after the released ones.
    @Transient private val printings = withNameTies(
        unnamed + cards.filter { card -> card.isUnreleased && unnamed.none { it.id == card.number && it.language == "en" } }
            .map { Printing("en", it.number, it.number, product = "", rarity = "", picture = "", isRetired = false, isUnreleased = true) },
    )

    init {
        // The search splits every number at its dash.
        val numbers = cards.map { it.number }.toSet()
        require(unnamed.isNotEmpty() && numbers.all { "-" in it } && printings.all { it.cardNumber in numbers }) {
            "Malformed Catalogue"
        }
    }

    private val byIdentity by lazy { printings.associateBy { it.identity } }

    fun printing(id: PrintingId) = byIdentity[id]

    /** Those of [held] that are not here. */
    fun lacking(held: Set<PrintingId>) = held - byIdentity.keys

    /** Those of [wanted] that are not here. */
    internal fun lacking(wanted: Wanted) = Wanted(lacking(wanted.printings), wanted.cards - cardsByNumber.keys)

    /** This Catalogue with something to show for each of the [unknown] Printings: its number. */
    fun withStandIns(unknown: Set<PrintingId>): Catalogue {
        if (unknown.isEmpty()) return this
        // As retired, because like those they show but are not offered.
        // Without what is not a card number, because another player's phone can send any text.
        val standIns = unknown.filter { printingId.matches(it.id) }.map { (language, id) ->
            val number = id.substringBefore("_")
            // The block of another Printing, because without one Standard would allow the Card.
            val block = printings.find { it.cardNumber == number }?.block
            Printing(language, id, number, product = "", rarity = "", picture = "", isRetired = true, block)
        }
        val unknownCards = standIns.map { it.cardNumber }.toSet() - cards.map { it.number }.toSet()
        return Catalogue(
            cards + unknownCards.map { goneCard(it) },
            printings + standIns,
            published,
            rules,
            products,
        )
    }

    private val cardsByNumber by lazy { cards.associateBy { it.number } }

    internal val unreleasedCards get() = cards.filter { it.isUnreleased }

    internal fun card(number: String) = cardsByNumber[number]

    /** The measure of the scanner over every Card, where those [withoutTrigger], by number, print none. */
    internal fun comparer(withoutTrigger: Set<String>) =
        Recogniser(cards.map { if (it.number in withoutTrigger) it.copy(trigger = null) else it })

    /** By Set, the earliest Product that has its code, also a joint one such as `OP14-EB04`. */
    private val productsBySet by lazy {
        products.sortedByDescending { it.released }
            .flatMap { product -> setInProduct.findAll(product.code).map { it.value.replace("-", "") to product } }
            .toMap()
    }

    /** The Traits and then the Sets of these [cards], in the order in which a list shows them. */
    fun filterOptions(cards: List<Card>): List<FilterOption> {
        val traits = cards.flatMap { it.traits }.groupingBy { it }.eachCount()
            .map { (trait, count) -> FilterOption(FilterKind.Trait, trait, trait, count) }
            .sortedWith(compareByDescending<FilterOption> { it.cards }.thenBy { it.name })
        val sets = cards.groupingBy { it.set }.eachCount()
            .map { (set, count) ->
                FilterOption(FilterKind.CardSet, set, if (set == "P") "Promos" else productsBySet[set]?.setName.orEmpty(), count)
            }
            // A Set without a Product has not come out yet, so it is the newest.
            .sortedWith(
                compareBy<FilterOption> { it.group }.thenByDescending { productsBySet[it.value]?.released ?: "9999" }
                    .thenByDescending { it.value },
            )
        return traits + sets
    }

    /** Those of every Card that the search of cards for a Deck can find. */
    val allFilters by lazy { filterOptions(cards.filter { offered(it).isNotEmpty() }) }

    private fun isGone(number: String) = cardsByNumber[number]?.isGone != false

    /** The Card with this [number] in a [section] of a Deck, even if it is gone. */
    private fun cardInDeck(number: String, section: Section) =
        if (isGone(number)) goneCard(number, section) else cardsByNumber.getValue(number)

    /** Whether every one of these [numbers] is here. */
    fun hasCards(numbers: Set<String>) = cardsByNumber.keys.containsAll(numbers)

    /** What a new Deck gets from a list with these [quantities], by number. */
    internal fun import(quantities: Map<String, Int>): DeckImport.Ready {
        val (known, unknown) = quantities.entries.partition { it.key in cardsByNumber }
        val (leaders, main) = known.partition { cardsByNumber.getValue(it.key).section == Section.Leader }
        val leader = leaders.firstOrNull()?.let { cardsByNumber.getValue(it.key) }
        return DeckImport.Ready(
            leader,
            leader?.let(::picture),
            main.associate { it.key to it.value },
            unknown.associate { it.key to it.value },
            leaders.drop(1).map { cardsByNumber.getValue(it.key) },
        )
    }

    private val cardPrintings by lazy {
        printings.map { CardPrinting(cardsByNumber.getValue(it.cardNumber), it) }
    }

    private val offeredByCard by lazy {
        // The original has the card number as its id.
        printings.filter { !it.isRetired }.sortedBy { it.id != it.cardNumber }.groupBy { it.cardNumber }
    }

    private val searchKeys by lazy { cards.associate { it.number to SearchKeys(it) } }

    private val checker by lazy { DeckChecker(rules, printings.groupBy({ it.cardNumber }, { it.block })) }

    private val recogniser by lazy { Recogniser(cards) }

    /** The Card that the camera sees, going by the [text] it read, or null if that is not clear or it cannot be added. */
    fun recognise(text: String): Card? = recogniser.recognise(text)?.takeIf { offered(it).isNotEmpty() }

    /** Every word of [query] has to match the Card's name, Set or number. */
    fun search(query: String): List<CardPrinting> {
        val words = words(query)
        if (words.isEmpty()) return emptyList()
        return cardPrintings.filter { (card, printing) -> !printing.isRetired && matches(card, words) }
    }

    private fun matches(card: Card, words: List<String>) = words.all(searchKeys.getValue(card.number)::match)

    /**
     * The rows of the Collection that [browsing] asks for. The Printings in [corrected] count there with the quantity
     * they had, so that no row moves or goes while the player corrects it. Those in [kept] are Kept. Those in [ofFriends] are
     * there too, but only what the player has counts for the Playset and for what is Kept.
     */
    fun browse(
        owned: List<OwnedPrinting>,
        kept: List<PrintingId>,
        corrected: Map<PrintingId, Int>,
        browsing: Browsing,
        ofFriends: Map<PrintingId, List<CopiesOfFriend>> = emptyMap(),
    ): List<OwnedCard> {
        val words = words(browsing.text)
        // A mark can outlive the Copies, and only the Kept filter still has to show it, to remove it.
        val shown = if (browsing.isKept) kept.associateWith { 0 } + corrected else corrected
        val cards = ownedCards(owned, shown, kept.toSet(), ofFriends)
        val copies = cards.associate { row ->
            row.card.number to row.copiesByPrinting.sumOf { corrected[it.printing.identity] ?: it.quantity }
        }
        val rows = cards.filter {
            val card = it.card
            val cardCopies = copies.getValue(card.number)
            matches(card, words) &&
                browsing.lets(card) &&
                when (browsing.playset) {
                    null -> true
                    PlaysetFilter.Incomplete -> card.playset != null && cardCopies < card.playset
                    PlaysetFilter.Exceeded -> card.playset != null && cardCopies > card.playset
                }
        }.mapNotNull { row ->
            if (!browsing.isKept) return@mapNotNull row
            // The one that the player just stopped keeping is still there, to correct a mistake.
            row.copiesByPrinting.filter { it.isKept || it.printing.identity in corrected }
                .takeIf { it.isNotEmpty() }?.let { row.copy(copiesByPrinting = it) }
        }
        // Those that tie stay by number.
        return when (browsing.order) {
            // The Values are not of the Catalogue, so those orders come after.
            Order.Number, Order.MostValuable, Order.LeastValuable -> rows
            Order.Name -> rows.sortedBy { it.card.name.lowercase() }
            Order.Cost -> rows.sortedBy { it.card.cost ?: Int.MAX_VALUE }
            Order.Copies ->
                rows.sortedWith(compareByDescending<OwnedCard> { copies.getValue(it.card.number) }.thenByDescending { it.friendCopies })
        }
    }

    /**
     * The rows of a Friend's Collection that [browsing] asks for, where an incomplete Playset is that of the player, who
     * has [owned]. The Friend keeps those in [kept].
     */
    fun browseFriend(
        ofFriend: List<OwnedPrinting>, kept: List<PrintingId>, owned: List<OwnedPrinting>, browsing: Browsing,
    ): List<OwnedCard> {
        val copies = ownedCopies(owned)
        return browse(ofFriend, kept, emptyMap(), browsing.copy(playset = null))
            .map { it to (copies[it.card.number] ?: 0) }
            .filter { (row, playerCopies) -> browsing.playset == null || playerCopies < (row.card.playset ?: 0) }
            .map { (row, playerCopies) -> row.copy(playerCopies = playerCopies) }
    }

    /** The rows of the [spares] of a member that [browsing] asks for, as [browseFriend] does. */
    fun browseSpares(spares: List<SavedSpares>, owned: List<OwnedPrinting>, browsing: Browsing): List<OwnedCard> {
        val offered = spares.associate { it.card to it.offered }
        val rows = browseFriend(spares.map { OwnedPrinting(it.language, it.printing, it.most) }, emptyList(), owned, browsing)
            .map { it.copy(offered = offered[it.card.number]) }
        // Which went by the most of each Printing.
        return if (browsing.order != Order.Copies) rows
        else rows.sortedWith(compareByDescending<OwnedCard> { it.copies }.thenBy(opFirst) { it.card.number })
    }

    /** How many Copies the owner of a Collection offers to the members of their Communities. */
    fun sparesToGive(owned: List<OwnedPrinting>, kept: List<PrintingId>) = ownedCards(owned, kept = kept.toSet()).sumOf { it.sparesToGive }

    /** The Copies in [quantities], by number, given from a Collection with [ofGiver]. */
    fun traded(quantities: Map<PrintingId, Int>, ofGiver: List<OwnedPrinting>, before: Map<PrintingId, Int>? = null): List<TradedCopies> {
        val inCollection = ofGiver.associate { it.identity to it.quantity }
        return cardPrintings.filter { it.printing.identity in quantities }
            .map { it.traded(quantities, inCollection, before) }
            .sortedBy { it.card.number }
    }

    private fun CardPrinting.traded(quantities: Map<PrintingId, Int>, inCollection: Map<PrintingId, Int>, before: Map<PrintingId, Int>?) =
        TradedCopies(
            card, printing, quantities[printing.identity] ?: 0, inCollection[printing.identity] ?: 0,
            before?.let { it[printing.identity] ?: 0 },
        )

    /**
     * What the owner of a Collection with [ofGiver] can give that matches [query], with the [quantities] so far. First what
     * they have, even if it is retired, and then the rest, because a Collection may lack Copies that its owner did have.
     * Without a query or with [isOnlyOwned], only what they have. The Trade being changed has those of [before], if any.
     */
    fun searchForTrade(
        query: String, quantities: Map<PrintingId, Int>, ofGiver: List<OwnedPrinting>, isOnlyOwned: Boolean, before: Map<PrintingId, Int>?,
    ): List<TradedCopies> {
        val words = words(query)
        val inCollection = ofGiver.associate { it.identity to it.quantity }
        return cardPrintings
            .filter { (card, printing) ->
                (printing.identity in inCollection || (!isOnlyOwned && words.isNotEmpty() && !printing.isRetired)) && matches(card, words)
            }
            .map { it.traded(quantities, inCollection, before) }
            .sortedWith(compareBy({ it.inCollection == 0 }, { it.card.number }))
    }

    /**
     * The [saved] Trades as the screens show them, where [friends] have the name of now. Of each member of a Community who is not
     * a Friend, by id, [shared] has the names of the Communities that they share with the player.
     */
    fun trades(saved: List<SavedTradeWithCopies>, friends: List<Friend>, shared: Map<String, List<String>>, mine: MyCopies): List<Trade> {
        val byId = friends.associateBy { it.player }
        return saved.map { (trade, copies, previous) ->
            val friend = byId[trade.friend]
            val undoable = if (friend != null) listOf(null, Undo.Declined, Undo.Ended) else listOf(null, Undo.Declined)
            // Once it is answered, what each one had asked for on the way says nothing.
            val isCompared = trade.state == TradeState.Pending && previous.isNotEmpty()
            fun before(isGiven: Boolean) = previous.filter { it.isGiven == isGiven }.associate { it.identity to it.quantity }
            fun quantities(isGiven: Boolean) = copies.filter { it.isGiven == isGiven }.associate { it.identity to it.quantity }
            fun side(isGiven: Boolean): List<TradedCopies> {
                val side = traded(
                    quantities(isGiven),
                    copies.filter { it.isGiven == isGiven }.map { OwnedPrinting(it.language, it.printing, it.removed ?: it.quantity) },
                    if (isCompared) before(isGiven) else null,
                )
                if (trade.state != TradeState.Pending) return side
                return mine.mark(side, isGiven, quantities(isGiven = true), quantities(isGiven = false))
            }
            fun noLonger(isGiven: Boolean): List<TradedCopies> {
                if (!isCompared) return emptyList()
                val now = copies.filter { it.isGiven == isGiven }.map { it.identity }.toSet()
                return traded((before(isGiven) - now).mapValues { 0 }, emptyList(), before(isGiven))
            }
            Trade(
                trade.id, trade.friend, friend?.name ?: trade.friendName, shared[trade.friend].orEmpty(), trade.date, trade.isMine, trade.isProposed, trade.version,
                trade.isTurn, trade.isAgreed && trade.state == TradeState.Pending, friendHasToUpdate = friend?.hasAcceptedTerms == false, trade.isSent,
                trade.state, side(isGiven = true), side(isGiven = false), noLonger(isGiven = true), noLonger(isGiven = false), trade.undo,
                canBeUndone = trade.state == TradeState.Accepted && trade.undo in undoable && (friend != null || trade.friend in shared),
            )
        }
    }

    /** The Printings of [card] that can be added, the original first. */
    fun offered(card: Card): List<Printing> = offeredByCard[card.number].orEmpty()

    /** [opened] at full width, among the Printings of its Card that can be added or that the player owns. */
    fun large(opened: Printing, owned: List<OwnedPrinting>, onTheWay: List<PrintingOnTheWay>): LargeCard? {
        // It may have been opened before a newer Catalogue changed its data.
        val printing = printings.find { it.identity == opened.identity } ?: return null
        val card = cards.find { it.number == printing.cardNumber } ?: return null
        val quantities = owned.associate { it.identity to it.quantity }
        val coming = onTheWay.associate { it.identity to it.quantity }
        fun quantity(of: Printing) = quantities[of.identity] ?: 0
        val retired = printings.filter {
            it.isRetired && it.cardNumber == card.number && (it == printing || quantity(it) > 0 || it.identity in coming)
        }
        val all = offered(card) + retired
        val position = all.indexOf(printing)
        return LargeCard(card, printing, quantity(printing), coming[printing.identity] ?: 0, all.getOrNull(position - 1), all.getOrNull(position + 1))
    }

    /** What the tray shows, in the order of [waiting]. */
    fun trayRows(waiting: List<WaitingCopies>, owned: List<OwnedPrinting>): List<TrayRow> {
        val ownedCopies = ownedCopies(owned)
        return waiting.groupBy { it.card }.flatMap { (number, rows) ->
            val card = cards.find { it.number == number } ?: return@flatMap emptyList()
            val cardCopiesInTray = rows.sumOf { it.quantity }
            rows.mapNotNull { row ->
                val printing = printings.find { it.identity == row.identity }
                // Not here for the moment that its stand-in takes to arrive.
                if (printing == null && row.printing.isNotEmpty()) return@mapNotNull null
                TrayRow(card, printing, row.quantity, offered(card), cardCopiesInTray, ownedCopies[number] ?: 0)
            }
        }
    }

    /**
     * The [saved] Decks as the screens show them, with the rules of [now]. The Cards in [kept], by Deck, are there even
     * without Copies.
     */
    internal fun decks(
        saved: List<SavedDeckWithCards>,
        holdings: Holdings,
        kept: Set<Pair<String, Card>>,
        now: Instant,
    ): List<Deck> =
        saved.map { open ->
            val (deck, deckCards) = open
            val sources = sources(open, holdings)
            val inDeck = deckCards.map { it.card }.toSet()
            val keptCards = kept.filter { it.first == deck.id }.map { cardInDeck(it.second.number, it.second.section) }
                .distinct().filter { it.number !in inDeck }
            val quantities = quantities(deckCards)
            val problems = checker.problems(quantities, deck.format, now)
            val rows = deckCards.map { row ->
                val card = cardInDeck(row.card, row.section)
                deckCard(card, row.section, deck.id, saved, holdings, sources, problems.filter { it.card == card })
            } + keptCards.map { deckCard(it, it.section, deck.id, saved, holdings, sources, emptyList()) }
            Deck(
                deck.id,
                deck.name,
                deck.format,
                deck.created,
                rows.sortedBy { it.card.number },
                problems.filterNot { it.isRepeated },
                checker.notices(quantities, deck.format, now).filterNot { it.problem.isRepeated },
                leaderRule = quantities.keys.find { it.section == Section.Leader && checker.hasOwnRule(it) }?.effect,
            )
        }

    /**
     * Those of [all] that are complete and Legal in Standard on the day of [now], by Leader. The [order] is that of the
     * lists of a Leader and that of the Leaders by their best list.
     */
    internal fun tournamentDecks(
        all: List<TournamentDeck>,
        prices: Map<String, Int>,
        order: TournamentOrder,
        holdings: Holdings,
        now: Instant,
    ): List<List<TournamentResult>> {
        // A total is enough here, and choosing whom to ask for hundreds of lists would take long.
        val ofFriends = holdings.friends.flatMap { it.copies.entries }
            .groupingBy { it.key }.fold(0) { sum, (_, copies) -> sum + copies.sumOf { it.quantity } }
        return all.mapNotNull { deck ->
            val leader = cardsByNumber[deck.leader]
            val main = deck.cards.entries.mapNotNull { (number, copies) -> cardsByNumber[number]?.let { it to copies } }.toMap()
            val isComplete = leader?.section == Section.Leader && main.size == deck.cards.size &&
                main.keys.all { it.section == Section.Main } && main.values.sum() == Section.Main.size
            if (leader == null || !isComplete) return@mapNotNull null
            val quantities = main + (leader to 1)
            if (checker.problems(quantities, Format.Standard, now).isNotEmpty()) return@mapNotNull null
            val lacking = quantities.map { (card, copies) -> card.number to (copies - (holdings.owned[card.number] ?: 0)).coerceAtLeast(0) }
            val toFind = lacking.map { (number, copies) -> number to (copies - holdings.copiesOnTheWay(number)).coerceAtLeast(0) }
            val toBuy = toFind.associate { (number, copies) -> number to copies - minOf(copies, ofFriends[number] ?: 0) }
                .filterValues { it > 0 }
            val copiesToBuy = toBuy.values.sum()
            val fromFriends = toFind.sumOf { it.second } - copiesToBuy
            val onTheWay = lacking.sumOf { it.second } - toFind.sumOf { it.second }
            TournamentResult(deck, leader, picture(leader), onTheWay, fromFriends, copiesToBuy, buyTotal(toBuy, prices))
        }
            .sortedWith(order.comparator)
            .groupBy { it.leader.number }.values.toList()
    }

    /** The whole list of [deck] as the screen of a Deck shows it, though it is not one of the player. */
    internal fun tournamentDeck(deck: TournamentDeck, holdings: Holdings, now: Instant): Deck =
        decks(listOf(deck.toSave(SavedDeck(id = "", name = cardsByNumber[deck.leader]?.name ?: deck.leader))), holdings, emptySet(), now)
            .single()

    /** What can bring the Cards [toBuy], going by the Printings of each product that are still in the official card list. */
    internal fun productsToBuy(toBuy: List<DeckCard>): ProductsToBuy {
        val rows = toBuy.associateBy { it.card.number }
        val sold = printings.filter { !it.isRetired && it.cardNumber in rows && (it.isInBooster || it.isInStarterDeck) }
        val listed = products.associateBy { it.code }
        val found = sold.filter { it.isInStarterDeck || it.isOrdinary }.groupBy { productCode(it.product) }.map { (code, inside) ->
            val cards = inside.sortedBy { it.id }.distinctBy { it.cardNumber }.associateBy { it.cardNumber }
            val brought = toBuy.mapNotNull { row -> cards[row.card.number]?.let { ProductCard(row, it) } }
            ProductToBuy(inside.first().product, listed[code]?.released, listed[code]?.picture, brought)
        }.sortedWith(bestFirst)
        val (starterDecks, boosters) = found.partition { it.isStarterDeck }
        val covered = found.flatMap { it.cards }.map { it.row }.toSet()
        val inNone = (toBuy - covered).map { row ->
            // Only boosters are left here, because every Printing of a starter deck counts.
            CardInNoProduct(row, sold.filter { it.cardNumber == row.card.number }.mapNotNull { productCode(it.product) }.distinct().sorted())
        }
        return ProductsToBuy(starterDecks, boosters, inNone)
    }

    private fun sources(deck: SavedDeckWithCards, holdings: Holdings): Map<String, Sources> {
        // Friends and members are asked only for what is neither owned nor on the way.
        val toFind = deck.cards.filterNot { isGone(it.card) }
            .associate { it.card to it.quantity - (holdings.owned[it.card] ?: 0) - holdings.copiesOnTheWay(it.card) }
            .filterValues { it > 0 }
        return sources(toFind, holdings.friends, holdings.members, deck.choices)
    }

    /**
     * What the player has [owned], what their [friends] have and do not keep, and what the [members] of their Communities offer,
     * to build Decks, with the [trades] of them all.
     */
    internal fun holdings(
        owned: List<OwnedPrinting>, onTheWay: List<PrintingOnTheWay>, friends: List<FriendWithCopies>, trades: List<Trade>, members: List<Pair<Member, List<SavedSpares>>>,
    ): Holdings {
        val byFriend = trades.groupBy { it.friend }
        val ofFriends = friends.map { (friend, copies, marks, inDecks) ->
            val kept = marks.map { it.identity }.toSet()
            val ofFriend = copies.map { OwnedPrinting(it.language, it.printing, it.quantity) }.filter { it.identity !in kept }
            GiverCards(
                friend,
                ownedCards(ofFriend).associate { it.card.number to it.copiesByPrinting },
                inDecks.associate { it.card to it.canGive },
                offered = null,
                byFriend[friend.player].orEmpty(),
            )
        }
        val friendIds = ofFriends.map { it.player }.toSet()
        // A Friend is always a Friend.
        val ofMembers = members.filter { (member) -> member.player !in friendIds }.map { (member, spares) ->
            GiverCards(
                member,
                ownedCards(spares.map { OwnedPrinting(it.language, it.printing, it.most) }).associate { it.card.number to it.copiesByPrinting },
                canGive = emptyMap(),
                spares.associate { it.card to it.offered },
                byFriend[member.player].orEmpty(),
            )
        }
        val coming = ownedCards(onTheWay.map { OwnedPrinting(it.language, it.printing, it.quantity) })
            .associate { it.card.number to it.copiesByPrinting }
        return Holdings(ownedCopies(owned), coming, ofFriends, ofMembers)
    }

    /** By number. */
    private fun quantities(deckCards: List<SavedDeckCard>) =
        deckCards.sortedBy { it.card }.associate { cardInDeck(it.card, it.section) to it.quantity }

    /**
     * The Cards that the text and the filters of [browsing] find, none without either, as they are in [deck], which is one of
     * the [saved], with the Unreleased ones last. Once it has a Leader, the other Leaders and those that would not be Legal in
     * it, for more than being Unreleased, are there only [withIllegal].
     */
    internal fun searchForDeck(
        browsing: Browsing,
        withIllegal: Boolean,
        deck: String,
        saved: List<SavedDeckWithCards>,
        holdings: Holdings,
        now: Instant,
    ): List<DeckCard> {
        val open = saved.find { it.deck.id == deck } ?: return emptyList()
        val sources = sources(open, holdings)
        val quantities = quantities(open.cards)
        val hasLeader = quantities.keys.any { it.section == Section.Leader }
        fun problems(card: Card, quantity: Int) = checker.problems(card, quantity, quantities.keys, open.deck.format, now)
        // With one Copy, so that a Card does not go when the player puts too many.
        fun fits(card: Card) = (card.section != Section.Leader || card in quantities) && problems(card, 1).all { it.reason == Reason.Unreleased }
        val words = words(browsing.text)
        if (words.isEmpty() && browsing.filters == 0) return emptyList()
        fun isFound(card: Card) = browsing.lets(card) && matches(card, words)
        return cardPrintings.filter { !it.printing.isRetired && isFound(it.card) }.map { it.card }.distinct()
            .filter { withIllegal || !hasLeader || fits(it) }
            .map { deckCard(it, it.section, deck, saved, holdings, sources, problems(it, quantities[it] ?: 1)) }
    }

    private fun deckCard(
        card: Card,
        section: Section,
        deck: String,
        saved: List<SavedDeckWithCards>,
        holdings: Holdings,
        sources: Map<String, Sources>,
        problems: List<DeckProblem>,
    ): DeckCard {
        val quantities = saved.associate { it.deck to it.cards.filter { row -> row.card == card.number }.sumOf { row -> row.quantity } }
        val quantity = quantities.entries.find { it.key.id == deck }?.value ?: 0
        val owned = holdings.owned[card.number] ?: 0
        val others = quantities.filter { (other, needed) -> other.id != deck && needed > 0 }.keys.map { it.name }
        val isShort = !card.isGone && quantity > 0 && quantities.values.sum() > owned
        val alsoIn = if (isShort) others else emptyList()
        val from = sources[card.number] ?: Sources()
        val onTheWay = holdings.onTheWay[card.number].orEmpty()
        return DeckCard(card, section, quantity, owned, onTheWay, alsoIn, picture(card), offered(card), problems, from.asked, from.others, from.offers)
    }

    private fun picture(card: Card) =
        (offered(card).firstOrNull() ?: printings.find { it.cardNumber == card.number })?.let { CardPrinting(card, it) }

    /** How many Copies of each Card, by its number, whatever their Printing. */
    private fun ownedCopies(owned: List<OwnedPrinting>) = ownedCards(owned).associate { it.card.number to it.copies }

    /**
     * One row per Card, by Set and number. The Printings in [corrected] and [ofFriends] are there even without Copies, and
     * those in [kept] are Kept.
     */
    fun ownedCards(
        owned: List<OwnedPrinting>,
        corrected: Map<PrintingId, Int> = emptyMap(),
        kept: Set<PrintingId> = emptySet(),
        ofFriends: Map<PrintingId, List<CopiesOfFriend>> = emptyMap(),
    ): List<OwnedCard> {
        val quantities = owned.associate { it.identity to it.quantity }
        return cardPrintings
            .filter { (_, printing) -> printing.identity.let { it in quantities || it in corrected || it in ofFriends } }
            .groupBy({ it.card }, { (_, printing) ->
                val id = printing.identity
                val isOnlyOfFriends = id !in quantities && id !in corrected
                // A mark can outlive the player's Copies.
                val quantity = quantities[id] ?: 0
                val isJustRemoved = quantity == 0 && (corrected[id] ?: 0) > 0
                PrintingCopies(printing, quantity, id in kept && !isOnlyOfFriends, ofFriends[id].orEmpty(), isOnlyOfFriends, isJustRemoved)
            })
            .map { (card, copies) -> OwnedCard(card, copies, offered(card) - copies.map { it.printing }.toSet()) }
            .sortedWith(compareBy(opFirst) { it.card.number })
    }
}

private val json = Json { ignoreUnknownKeys = true }

fun parseCatalogue(text: String): Catalogue = json.decodeFromString(text)

/** The id of a Printing, such as `OP01-001_p1`. */
private val printingId = Regex("[A-Z]{1,4}[0-9]{0,2}-[0-9]{1,3}(_[a-z][0-9]+)?")

/** The codes of Sets in the code of a Product, `OP-01` or `OP14-EB04`. */
private val setInProduct = Regex("[A-Z]+-?[0-9]+")

enum class FilterKind { Trait, CardSet }

/** Where a Set goes in its list. */
enum class SetGroup { Boosters, ExtraBoosters, StarterDecks, Others }

/** A Trait or a Set that can be chosen, with how many Cards of what shows have it. */
data class FilterOption(
    val kind: FilterKind,
    /** The Trait itself, or the code of the Set. */
    val value: String,
    /** Empty for a Set that no Product names. */
    val name: String,
    val cards: Int,
) {
    val label get() = if (kind == FilterKind.Trait || name.isEmpty()) value else "$value · $name"

    val group get() = when (value.takeWhile { it.isLetter() }) {
        "OP" -> SetGroup.Boosters
        "EB" -> SetGroup.ExtraBoosters
        "ST" -> SetGroup.StarterDecks
        else -> SetGroup.Others
    }

    /** `OP05` is found by `op05`, `op5`, `05` and `5`, and by its name. */
    internal val words = words(name) + if (kind == FilterKind.Trait) emptyList() else value.lowercase().let { code ->
        val digits = code.dropWhile { it.isLetter() }
        listOf(code, withoutPadding(code), digits, withoutPadding(digits)).filter { it.isNotEmpty() }
    }
}

/** Those where every word of [query] is the beginning of a word of the name or of the code. All without a query. */
fun List<FilterOption>.matching(query: String): List<FilterOption> {
    val typed = words(query)
    return filter { option -> typed.all { word -> option.words.any { it.startsWith(word) } } }
}

/** The three that the search field suggests for [query], none before typing and none that [browsing] already has chosen. */
fun List<FilterOption>.suggested(query: String, browsing: Browsing): List<FilterOption> {
    val typed = words(query).joinToString(" ")
    if (typed.isEmpty()) return emptyList()
    fun begins(text: String) = words(text).joinToString(" ").startsWith(typed)
    return matching(query)
        .filter { it.value !in browsing.chosen(it.kind) }
        .sortedWith(compareByDescending<FilterOption> { begins(it.name) || begins(it.value) }.thenByDescending { it.cards })
        .take(3)
}

/** What a player may type to find a Card. `OP01-016` is found by `op`, `op01`, `op1`, `016`, `16`, `op01016` and `op1016`. */
private class SearchKeys(card: Card) {
    // `T-Bone` is found by `bone` and by `tbone`.
    private val nameWords = words(card.name) + words(card.name.replace("-", ""))
    private val numberParts = card.number.lowercase().split("-").let { (set, position) ->
        setOf(set.trimEnd { it.isDigit() }, withoutPadding(set), withoutPadding(position), withoutPadding(set + position))
    }

    fun match(word: String) = withoutPadding(word) in numberParts || nameWords.any { it.startsWith(word) }
}

/** What separates a Set's letters from its digits in `OP-01` and, when the position follows, in `OP 01 016`. */
private val gapInSet = Regex("(?<=[a-z])(-(?=[0-9])|[ -]+(?=[0-9]+[ -]+[0-9]))")
private val apostrophe = Regex("['’]")
private val padding = Regex("(?<![0-9])0+(?=[0-9])")

/** Lowercase words, with no accents. A Set is one word, however it is written. */
private fun words(text: String) =
    text.lowercase().replace(apostrophe, "").replace('è', 'e').replace('é', 'e').replace(gapInSet, "")
        .map { if (it.isLetterOrDigit()) it else ' ' }.joinToString("")
        .split(' ').filter { it.isNotEmpty() }

private fun withoutPadding(text: String) = text.replace(padding, "")
