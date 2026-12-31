package dev.vukio.mazzo

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.vukio.mazzo.resources.Res
import dev.vukio.mazzo.resources.about_prices
import dev.vukio.mazzo.resources.add_other_cards
import dev.vukio.mazzo.resources.ask_friend
import dev.vukio.mazzo.resources.ask_someone_else
import dev.vukio.mazzo.resources.asking_agreed
import dev.vukio.mazzo.resources.asking_declined
import dev.vukio.mazzo.resources.asking_proposed
import dev.vukio.mazzo.resources.buy
import dev.vukio.mazzo.resources.buy_instead
import dev.vukio.mazzo.resources.buy_on_cardmarket
import dev.vukio.mazzo.resources.buy_total
import dev.vukio.mazzo.resources.by_cheapest
import dev.vukio.mazzo.resources.by_name
import dev.vukio.mazzo.resources.by_number
import dev.vukio.mazzo.resources.by_price
import dev.vukio.mazzo.resources.cards_agreed
import dev.vukio.mazzo.resources.cards_count
import dev.vukio.mazzo.resources.cards_offered
import dev.vukio.mazzo.resources.copies
import dev.vukio.mazzo.resources.decks
import dev.vukio.mazzo.resources.euros
import dev.vukio.mazzo.resources.friend_uses_in_deck
import dev.vukio.mazzo.resources.got_it
import dev.vukio.mazzo.resources.language
import dev.vukio.mazzo.resources.members_offer
import dev.vukio.mazzo.resources.missing
import dev.vukio.mazzo.resources.more_of_your_cards
import dev.vukio.mazzo.resources.no_price
import dev.vukio.mazzo.resources.not_released_yet
import dev.vukio.mazzo.resources.number_on_the_way
import dev.vukio.mazzo.resources.nothing_missing
import dev.vukio.mazzo.resources.offers_copies
import dev.vukio.mazzo.resources.on_the_way
import dev.vukio.mazzo.resources.price_from
import dev.vukio.mazzo.resources.prices_need_connection
import dev.vukio.mazzo.resources.problems
import dev.vukio.mazzo.resources.propose_to_all
import dev.vukio.mazzo.resources.propose_trade
import dev.vukio.mazzo.resources.share_list
import dev.vukio.mazzo.resources.shared_communities
import dev.vukio.mazzo.resources.sort_by
import dev.vukio.mazzo.resources.updated_on
import dev.vukio.mazzo.resources.which_boosters
import dev.vukio.mazzo.resources.whom_to_ask
import kotlinx.coroutines.flow.first
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/** The Get tab: a line for each part of what the Deck lacks, which opens its page, or the cards of the only part. */
fun LazyGridScope.missingCards(deck: Deck, buying: Buying, mazzo: Mazzo) {
    val parts = deck.parts
    if (parts.isEmpty()) {
        if (!deck.isEmpty) fullWidth { SecondaryText(stringResource(Res.string.nothing_missing)) }
        return
    }
    if (parts.size == 1) {
        if (deck.onTheWay.isNotEmpty()) {
            fullWidth { SectionTitle(stringResource(Res.string.on_the_way)) }
            onTheWayCards(deck, mazzo)
        }
        deck.toAsk.forEach { toAsk ->
            fullWidth { SectionTitle(shownName(toAsk.giver.name), MaterialTheme.colorScheme.secondary) { Avatar(toAsk.giver.player) } }
            askedCards(deck, toAsk, mazzo)
        }
        if (deck.toBuy.isNotEmpty()) {
            fullWidth { SectionTitle(stringResource(Res.string.buy), MaterialTheme.colorScheme.tertiary) }
            shoppingList(deck, buying, mazzo)
        }
        if (deck.unreleased.isNotEmpty()) {
            fullWidth { SectionTitle(stringResource(Res.string.not_released_yet)) }
            unreleasedCards(deck, buying, mazzo)
        }
        return
    }
    if (deck.onTheWay.isNotEmpty()) {
        fullWidth(movingKey = "part on the way") {
            PartRow(
                stringResource(Res.string.on_the_way),
                say = emptyList(),
                deck.onTheWay,
                deck.copiesOnTheWay,
                quantityLabel = stringResource(Res.string.number_on_the_way, deck.copiesOnTheWay),
                avatar = {
                    Icon(
                        MazzoIcons.Info.outline,
                        contentDescription = null,
                        Modifier.size(40.dp).padding(6.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                },
            ) { mazzo.open(OpenDeckOnTheWay(deck.id)) }
        }
    }
    fullWidthItems(deck.toAsk, key = { "part ${it.giver.player}" }, isMoving = true) { toAsk ->
        val agreed = toAsk.agreed
        PartRow(
            shownName(toAsk.giver.name),
            listOfNotNull(
                (toAsk.giver as? Member)?.communities?.map { shownCommunity(it) }?.joinToString(),
                if (agreed == 0) null else pluralStringResource(Res.plurals.cards_agreed, agreed, agreed),
            ),
            toAsk.cards.map { it.row },
            toAsk.copies,
            avatar = { Avatar(toAsk.giver.player) },
        ) { mazzo.open(OpenAsked(deck.id, toAsk.giver.player)) }
    }
    if (deck.toBuy.isNotEmpty()) {
        fullWidth(movingKey = "part buy") {
            PartRow(
                stringResource(Res.string.buy),
                listOfNotNull(
                    deck.buyTotal(buying.prices)?.let { costText(it, Res.string.buy_total) },
                    deck.offeredToBuy.let { if (it == 0) null else pluralStringResource(Res.plurals.cards_offered, it, it) },
                ),
                deck.toBuy(BuyOrder.Price, buying.prices),
                deck.copiesToBuy,
                avatar = {
                    // As wide as an avatar.
                    Icon(
                        MazzoIcons.Buy.outline,
                        contentDescription = null,
                        Modifier.size(40.dp).padding(6.dp),
                        tint = MaterialTheme.colorScheme.tertiary,
                    )
                },
            ) { mazzo.open(OpenBuy(deck.id)) }
        }
    }
    if (deck.unreleased.isNotEmpty()) {
        fullWidth(movingKey = "part unreleased") {
            PartRow(
                stringResource(Res.string.not_released_yet),
                say = emptyList(),
                deck.unreleased,
                deck.copiesUnreleased,
                avatar = {
                    Icon(
                        MazzoIcons.Info.outline,
                        contentDescription = null,
                        Modifier.size(40.dp).padding(6.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                },
            ) { mazzo.open(OpenUnreleased(deck.id)) }
        }
    }
    val tradesToPropose = deck.tradesToPropose
    if (tradesToPropose.size > 1) {
        fullWidth(movingKey = "propose to all") {
            MainButton(stringResource(Res.string.propose_to_all), mainButtonPlace, isEnabled = true) { mazzo.proposeTrades(tradesToPropose) }
        }
    }
}

/** As many as fit beside an avatar in a phone of the usual width. */
private const val SMALL_PICTURES = 5

/** The line of a part: its [name], how many [cards] and [copies] it has, and what else there is to [say] about it. */
@Composable
private fun PartRow(
    name: String, say: List<String>, cards: List<DeckCard>, copies: Int, avatar: @Composable () -> Unit,
    quantityLabel: String = stringResource(Res.string.copies, copies), onOpen: () -> Unit,
) {
    CardRow(
        name,
        (listOf(pluralStringResource(Res.plurals.cards_count, cards.size, cards.size)) + say).joinToString(" · "),
        avatar = avatar,
        onClick = onOpen,
        opensScreen = true,
        below = {
            val pictures = cards.mapNotNull { it.picture }.take(SMALL_PICTURES)
            // Its page names them, so a screen reader does not read them all here.
            FlowRow(
                Modifier.padding(top = 8.dp).clearAndSetSemantics {},
                Arrangement.spacedBy(4.dp),
                Arrangement.spacedBy(4.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                pictures.forEach { CardPicture(it, Modifier.width(30.dp), isSmall = true, onClick = null) }
                if (cards.size > pictures.size) SmallText("+${cards.size - pictures.size}")
            }
        },
    ) {
        RowNumber("$copies", Modifier.semantics { contentDescription = quantityLabel })
    }
}

/** What a Deck lacks that is on the way, on its own page. */
@Composable
fun DeckOnTheWayScreen(mazzo: Mazzo, id: String, padding: PaddingValues) {
    val decks by mazzo.decks.collectAsState()
    val deck = decks?.find { it.id == id } ?: return
    PartPage(mazzo, deck, stringResource(Res.string.on_the_way), padding) { onTheWayCards(deck, mazzo) }
}

/** What a Deck asks a Friend or a member for, on its own page. */
@Composable
fun AskedScreen(mazzo: Mazzo, screen: OpenAsked, padding: PaddingValues) {
    val decks by mazzo.decks.collectAsState()
    val deck = decks?.find { it.id == screen.deck } ?: return
    val toAsk = deck.toAsk.find { it.giver.player == screen.player } ?: return
    PartPage(mazzo, deck, shownName(toAsk.giver.name), padding, avatar = { Avatar(screen.player) }) { askedCards(deck, toAsk, mazzo) }
}

/** What is left to buy for a Deck, on its own page. */
@Composable
fun BuyScreen(mazzo: Mazzo, id: String, padding: PaddingValues) {
    val decks by mazzo.decks.collectAsState()
    val deck = decks?.find { it.id == id } ?: return
    val buying = rememberBuying(mazzo, id, isOpen = true)
    PartPage(mazzo, deck, stringResource(Res.string.buy), padding) { shoppingList(deck, buying, mazzo) }
    BuyingSheets(deck, buying, mazzo)
}

/** The Unreleased cards that a Deck lacks, on their own page. */
@Composable
fun UnreleasedScreen(mazzo: Mazzo, id: String, padding: PaddingValues) {
    val decks by mazzo.decks.collectAsState()
    val deck = decks?.find { it.id == id } ?: return
    // Closed, because nothing here has a price.
    val buying = rememberBuying(mazzo, id, isOpen = false)
    PartPage(mazzo, deck, stringResource(Res.string.not_released_yet), padding) { unreleasedCards(deck, buying, mazzo) }
    BuyingSheets(deck, buying, mazzo)
}

/** The page of a part of what a [deck] lacks. */
@Composable
fun PartPage(
    mazzo: Mazzo, deck: Deck, title: String, padding: PaddingValues, avatar: @Composable () -> Unit = {}, cards: LazyGridScope.() -> Unit,
) {
    val gridState = rememberLazyGridState()
    Column(Modifier.padding(top = padding.calculateTopPadding())) {
        BackRow(mazzo::goBack, actions = emptyList(), title, deck.name, gridState.isTitleGone())
        LazyVerticalGrid(GridCells.Adaptive(minSize = 104.dp), Modifier.fillMaxSize(), gridState, contentPadding = padding.forGrid()) {
            fullWidth { PageTitle(title, avatar) }
            cards()
        }
    }
}

private val buyOrderNames = mapOf(
    BuyOrder.Price to Res.string.by_price,
    BuyOrder.Cheapest to Res.string.by_cheapest,
    BuyOrder.Number to Res.string.by_number,
    BuyOrder.Name to Res.string.by_name,
)

/** What the list to buy shows and has open, in the tab or on its page. */
class Buying(
    /** By number. Empty until they arrive. */
    val prices: Map<String, Int?>,
    val lacksPrices: Boolean,
    order: MutableState<BuyOrder>,
    choosing: MutableState<String?>,
    isOnTheWay: MutableState<Boolean>,
    isOnCardmarket: MutableState<Boolean>,
) {
    var order by order

    /** The number of the Card that the player got or marked as on the way, while they say which Printing it is. */
    var choosing by choosing

    /** Whether that Card is on the way, and not yet in the Collection. */
    var isOnTheWay by isOnTheWay

    /** Whether the steps to buy on Cardmarket are open. */
    var isOnCardmarket by isOnCardmarket
}

/** It only asks for prices while it [isOpen]. */
@Composable
fun rememberBuying(mazzo: Mazzo, deck: String, isOpen: Boolean): Buying {
    val prices by produceState(BuyPrices(), deck, isOpen) {
        if (isOpen) mazzo.buyPrices(deck).collect { value = it } else value = BuyPrices()
    }
    return Buying(
        prices.byNumber,
        prices.isUnreachable,
        rememberSaveable { mutableStateOf(BuyOrder.Price) },
        rememberSaveable { mutableStateOf<String?>(null) },
        rememberSaveable { mutableStateOf(false) },
        rememberSaveable { mutableStateOf(false) },
    )
}

/** What [buying] has open over the list. */
@Composable
fun BuyingSheets(deck: Deck, buying: Buying, mazzo: Mazzo) {
    val chosenRow = (deck.toBuy + deck.unreleased).find { it.card.number == buying.choosing }
    // A sync may bring the Copies meanwhile. Otherwise the sheet would open again by itself if they are missing later.
    LaunchedEffect(chosenRow == null) { if (chosenRow == null) buying.choosing = null }
    chosenRow?.let { row ->
        val choose = if (buying.isOnTheWay) mazzo::changeOnTheWay else mazzo::addBought
        PrintingPicker(
            row.card,
            row.printings,
            row.toBuy + row.unreleased,
            onEnlarge = mazzo::enlarge,
            onChoose = choose,
            onNotSure = { copies: Int -> choose(row.printings.first(), copies) }.takeIf { row.printings.size > 1 },
            onClose = { buying.choosing = null },
        )
    }
    if (buying.isOnCardmarket) CardmarketDialog(deck, onClose = { buying.isOnCardmarket = false })
}

/** What to ask a Friend or a member for, who may not have it any more if what they have was downloaded long ago. */
private fun LazyGridScope.askedCards(deck: Deck, toAsk: GiverToAsk, mazzo: Mazzo) {
    val giver = toAsk.giver
    fullWidth(movingKey = "ask ${giver.player}") {
        val share = rememberShare()
        Column(Modifier.padding(horizontal = 20.dp)) {
            if (giver is Member) SmallText(stringResource(Res.string.shared_communities, giver.communities.map { shownCommunity(it) }.joinToString()))
            SmallText(stringResource(Res.string.updated_on, dateText(giver.updated, stringResource(Res.string.language))))
            ButtonLine {
                // Gone once everything is in a pending proposal, as the Cards say.
                toAsk.tradeToPropose?.let { tradeToPropose ->
                    RowButton(stringResource(Res.string.propose_trade)) { mazzo.proposeTrades(listOf(tradeToPropose)) }
                }
                val others = deck.othersOf(giver.player)
                if (giver is Member && others.isNotEmpty()) {
                    RowButton(pluralStringResource(Res.plurals.add_other_cards, others.size, others.size)) { mazzo.chooseMember(deck.id, giver, others) }
                }
                RowButton(stringResource(Res.string.share_list)) { share(toAsk.text) }
            }
        }
    }
    fullWidthItems(toAsk.cards, key = { "${giver.player} ${it.row.card.number}" }, isMoving = true) { asked ->
        val card = asked.row.card
        val warning = if (asked.copies.leavesDeckShort) stringResource(Res.string.friend_uses_in_deck, shownName(giver.name)) else null
        MissingCard(asked.row, asked.copies.quantity, mazzo, warning = warning, askingState = asked.copies.askingState) {
            RowButton(stringResource(Res.string.buy_instead)) { mazzo.buyInstead(deck.id, card, giver) }
            val offers = deck.offersOf(asked.row).filter { it.member.player != giver.player }
            if (offers.isEmpty()) {
                asked.others.forEach { other ->
                    RowButton(stringResource(Res.string.ask_friend, shownName(other.name))) { mazzo.switchGiver(deck.id, asked, other) }
                }
            } else {
                // There can be hundreds of members.
                AskButton(stringResource(Res.string.ask_someone_else), card, asked.others, offers) { mazzo.switchGiver(deck.id, asked, it) }
            }
        }
    }
}

/** What is left to buy and, if there are any prices, what it costs. */
private fun LazyGridScope.shoppingList(deck: Deck, buying: Buying, mazzo: Mazzo) {
    val prices = buying.prices
    val total = deck.buyTotal(prices)
    fullWidth(movingKey = "buy") {
        val share = rememberShare()
        Column(Modifier.padding(horizontal = 20.dp)) {
            if (total != null) TotalText(total)
            if (buying.lacksPrices) SmallText(stringResource(Res.string.prices_need_connection))
            ButtonLine {
                RowButton(stringResource(Res.string.buy_on_cardmarket)) { buying.isOnCardmarket = true }
                RowButton(stringResource(Res.string.which_boosters)) { mazzo.open(OpenBoosters(deck.id)) }
                RowButton(stringResource(Res.string.share_list)) { share(deck.shoppingText) }
            }
            if (deck.toBuy.size > 1) {
                Choices(
                    Res.string.sort_by,
                    buyOrderNames.keys,
                    // What the list falls back to without prices.
                    setOf(if (total == null && buying.order.isByPrice) BuyOrder.Number else buying.order),
                    { stringResource(buyOrderNames.getValue(it)) },
                    isEnabled = { !it.isByPrice || total != null },
                ) {
                    buying.order = it
                }
            }
        }
    }
    // Its own key, so that no row flies here from the Deck when the player moves from Build to Get.
    fullWidthItems(deck.toBuy(buying.order, prices), key = { "buy ${it.card.number}" }, isMoving = true) { row ->
        MissingCard(row, row.toBuy, mazzo, if (total == null) null else priceText(row.card, prices)) {
            // Without Printings, all are retired and none can be added.
            if (row.printings.isNotEmpty()) GotItButtons(buying, row.card.number)
            val offers = deck.offersOf(row)
            if (offers.isNotEmpty()) {
                AskButton(pluralStringResource(Res.plurals.members_offer, offers.size, offers.size), row.card, friends = emptyList(), offers) {
                    mazzo.chooseMember(deck.id, it as Member, listOf(row.card))
                }
            }
            // Those that the player preferred not to ask.
            row.otherFriends.forEach { friend ->
                RowButton(stringResource(Res.string.ask_friend, shownName(friend.name))) { mazzo.askAgain(deck.id, row.card, friend) }
            }
        }
    }
}

/** "Got it" and "On the way", which ask in [BuyingSheets] for the Printing of the Card with that [number]. */
@Composable
private fun GotItButtons(buying: Buying, number: String) {
    fun choose(isOnTheWay: Boolean) {
        buying.isOnTheWay = isOnTheWay
        buying.choosing = number
    }
    RowButton(stringResource(Res.string.got_it)) { choose(isOnTheWay = false) }
    RowButton(stringResource(Res.string.on_the_way)) { choose(isOnTheWay = true) }
}

/** A row for each Printing on the way of the Cards that a Deck lacks, to say that they arrived. */
private fun LazyGridScope.onTheWayCards(deck: Deck, mazzo: Mazzo) =
    fullWidthItems(
        deck.onTheWay.flatMap { row -> row.onTheWay.map { row to it } },
        key = { (_, copies) -> "on the way ${copies.printing.key}" },
        isMoving = true,
    ) { (row, copies) ->
        val (printing, quantity) = copies
        val name = "${row.card.name}, ${printing.idAndDetails}"
        val quantityLabel = stringResource(Res.string.number_on_the_way, quantity)
        CardRow(
            name = row.card.name,
            details = printing.idAndDetails,
            picture = CardPrinting(row.card, printing),
            onEnlarge = mazzo::enlarge,
            below = {
                row.problems.forEach { StateText(MazzoIcons.Warning, reason(it)) }
                TheyHaveArrived(mazzo, name, printing, quantity)
            },
        ) {
            RowNumber("$quantity", Modifier.semantics { contentDescription = quantityLabel })
        }
    }

/** A button that opens the list of whom to ask for a [card]: the [friends] and then the members with their [offers]. */
@Composable
private fun AskButton(text: String, card: Card, friends: List<Friend>, offers: List<MemberOffer>, onAsk: (Giver) -> Unit) {
    var isOpen by rememberSaveable { mutableStateOf(false) }
    RowButton(text) { isOpen = true }
    if (!isOpen) return
    ChoiceSheet(onClose = { isOpen = false }) { choose ->
        LazyColumn {
            item { PageTitle(stringResource(Res.string.whom_to_ask)) }
            item { SecondaryText("${card.name} · ${card.number}") }
            items(friends, key = { it.player }) { friend ->
                val name = shownName(friend.name)
                CardRow(
                    name,
                    details = null,
                    avatar = { Avatar(friend.player) },
                    onClickLabel = stringResource(Res.string.ask_friend, name),
                    onClick = { choose { onAsk(friend) } },
                ) {}
            }
            items(offers, key = { it.member.player }) { (member, copies, others) ->
                val name = shownName(member.name)
                CardRow(
                    name,
                    details = listOfNotNull(
                        stringResource(Res.string.offers_copies, copies),
                        if (others == 0) null else pluralStringResource(Res.plurals.more_of_your_cards, others, others),
                    ).joinToString(" · "),
                    avatar = { Avatar(member.player) },
                    onClickLabel = stringResource(Res.string.ask_friend, name),
                    onClick = { choose { onAsk(member) } },
                    below = { SmallText(stringResource(Res.string.shared_communities, member.communities.map { shownCommunity(it) }.joinToString())) },
                ) {}
            }
        }
    }
}

/** What one Copy of [card] costs, or null while it is not known. */
@Composable
fun priceText(card: Card, prices: Map<String, Int?>) =
    if (card.number !in prices) null
    else prices[card.number]?.let { stringResource(Res.string.price_from, euros(it)) } ?: stringResource(Res.string.no_price)

/** What nobody can buy yet, but the player may have. */
private fun LazyGridScope.unreleasedCards(deck: Deck, buying: Buying, mazzo: Mazzo) =
    fullWidthItems(deck.unreleased, key = { "unreleased ${it.card.number}" }, isMoving = true) { row ->
        MissingCard(row, row.unreleased, mazzo) { GotItButtons(buying, row.card.number) }
    }

/** Some [copies] of a Missing card, that all come from the same place. */
@Composable
fun MissingCard(
    row: DeckCard, copies: Int, mazzo: Mazzo, price: String? = null, warning: String? = null, askingState: AskingState? = null,
    details: String = row.card.number, buttons: @Composable () -> Unit,
) {
    val quantityLabel = stringResource(Res.string.copies, copies)
    CardRow(
        name = row.card.name,
        details = details,
        picture = row.picture,
        onEnlarge = mazzo::enlarge,
        below = {
            if (price != null) SmallText(price)
            row.problems.forEach { StateText(MazzoIcons.Warning, reason(it)) }
            if (warning != null) StateText(MazzoIcons.Warning, warning)
            when (askingState) {
                null -> {}
                AskingState.Proposed -> StateText(MazzoIcons.Info, stringResource(Res.string.asking_proposed))
                AskingState.Agreed -> StateText(MazzoIcons.Check, stringResource(Res.string.asking_agreed))
                AskingState.Declined -> StateText(MazzoIcons.Info, stringResource(Res.string.asking_declined))
            }
            ButtonLine { buttons() }
        },
    ) {
        RowNumber("$copies", Modifier.semantics { contentDescription = quantityLabel })
    }
}

@Composable
private fun TotalText(total: BuyTotal) {
    Text(
        costText(total, Res.string.buy_total),
        style = MaterialTheme.typography.bodyLarge,
        fontWeight = FontWeight.Medium,
    )
    SmallText(stringResource(Res.string.about_prices))
}
