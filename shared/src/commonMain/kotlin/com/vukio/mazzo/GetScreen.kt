package com.vukio.mazzo

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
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
import com.vukio.mazzo.resources.Res
import com.vukio.mazzo.resources.about_prices
import com.vukio.mazzo.resources.ask_friend
import com.vukio.mazzo.resources.buy
import com.vukio.mazzo.resources.buy_instead
import com.vukio.mazzo.resources.buy_on_cardmarket
import com.vukio.mazzo.resources.buy_total
import com.vukio.mazzo.resources.by_name
import com.vukio.mazzo.resources.by_number
import com.vukio.mazzo.resources.by_price
import com.vukio.mazzo.resources.cards_agreed
import com.vukio.mazzo.resources.cards_count
import com.vukio.mazzo.resources.copies
import com.vukio.mazzo.resources.decks
import com.vukio.mazzo.resources.euros
import com.vukio.mazzo.resources.friend_uses_in_deck
import com.vukio.mazzo.resources.got_it
import com.vukio.mazzo.resources.language
import com.vukio.mazzo.resources.missing
import com.vukio.mazzo.resources.no_price
import com.vukio.mazzo.resources.not_released_yet
import com.vukio.mazzo.resources.nothing_missing
import com.vukio.mazzo.resources.price_from
import com.vukio.mazzo.resources.problems
import com.vukio.mazzo.resources.proposal_agreed
import com.vukio.mazzo.resources.proposal_declined
import com.vukio.mazzo.resources.proposal_proposed
import com.vukio.mazzo.resources.propose_to_all
import com.vukio.mazzo.resources.propose_trade
import com.vukio.mazzo.resources.share_list
import com.vukio.mazzo.resources.sort_by
import com.vukio.mazzo.resources.updated_on
import com.vukio.mazzo.resources.which_boosters
import kotlinx.coroutines.flow.first
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/** The Get tab: a line for each part of what the Deck lacks, which opens its page, or the cards of the only part. */
fun LazyGridScope.missingCards(deck: Deck, buying: Buying, mazzo: Mazzo) {
    val parts = deck.parts
    if (parts.isEmpty()) return fullWidth { SecondaryText(stringResource(Res.string.nothing_missing)) }
    if (parts.size == 1) {
        deck.toAsk.forEach { toAsk ->
            fullWidth { SectionTitle(shownName(toAsk.friend.name), MaterialTheme.colorScheme.secondary) { Avatar(toAsk.friend.player) } }
            askedCards(deck.id, toAsk, mazzo)
        }
        if (deck.toBuy.isNotEmpty()) {
            fullWidth { SectionTitle(stringResource(Res.string.buy), MaterialTheme.colorScheme.tertiary) }
            shoppingList(deck, buying, mazzo)
        }
        if (deck.unreleased.isNotEmpty()) {
            fullWidth { SectionTitle(stringResource(Res.string.not_released_yet)) }
            unreleasedCards(deck, mazzo)
        }
        return
    }
    fullWidthItems(deck.toAsk, key = { "part ${it.friend.player}" }, isMoving = true) { toAsk ->
        val agreed = toAsk.agreed
        PartRow(
            shownName(toAsk.friend.name),
            if (agreed == 0) null else pluralStringResource(Res.plurals.cards_agreed, agreed, agreed),
            toAsk.cards.map { it.row },
            toAsk.copies,
            avatar = { Avatar(toAsk.friend.player) },
        ) { mazzo.open(OpenAsked(deck.id, toAsk.friend.player)) }
    }
    if (deck.toBuy.isNotEmpty()) {
        fullWidth(movingKey = "part buy") {
            PartRow(
                stringResource(Res.string.buy),
                deck.buyTotal(buying.prices)?.let { costText(it, Res.string.buy_total) },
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
                say = null,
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
    val proposals = deck.proposals
    if (proposals.size > 1) {
        fullWidth(movingKey = "propose to all") {
            MainButton(stringResource(Res.string.propose_to_all), mainButtonPlace, isEnabled = true) { mazzo.proposeTrades(proposals) }
        }
    }
}

/** As many as fit beside an avatar in a phone of the usual width. */
private const val SMALL_PICTURES = 5

/** The line of a part: its [name], how many [cards] and [copies] it has, and what else there is to [say] about it. */
@Composable
private fun PartRow(
    name: String, say: String?, cards: List<DeckCard>, copies: Int, avatar: @Composable () -> Unit, onOpen: () -> Unit,
) {
    val quantityLabel = stringResource(Res.string.copies, copies)
    CardRow(
        name,
        listOfNotNull(pluralStringResource(Res.plurals.cards_count, cards.size, cards.size), say).joinToString(" · "),
        avatar = avatar,
        onClick = onOpen,
        below = {
            val pictures = cards.filter { it.picture != null || it.card.isUnreleased }.take(SMALL_PICTURES)
            // Its page names them, so a screen reader does not read them all here.
            FlowRow(
                Modifier.padding(top = 8.dp).clearAndSetSemantics {},
                Arrangement.spacedBy(4.dp),
                Arrangement.spacedBy(4.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                pictures.forEach { row ->
                    val picture = row.picture
                    val width = Modifier.width(30.dp)
                    if (picture != null) CardPicture(picture, width, onClick = null) else UnreleasedPicture(row.card, width, onClick = null)
                }
                if (cards.size > pictures.size) SmallText("+${cards.size - pictures.size}")
            }
        },
    ) {
        RowNumber("$copies", Modifier.semantics { contentDescription = quantityLabel })
        Icon(MazzoIcons.Next.outline, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** What a Deck asks a Friend for, on its own page. */
@Composable
fun AskedScreen(mazzo: Mazzo, screen: OpenAsked, padding: PaddingValues) {
    val decks by mazzo.decks.collectAsState()
    val deck = decks?.find { it.id == screen.deck } ?: return
    val toAsk = deck.toAsk.find { it.friend.player == screen.player } ?: return
    PartPage(mazzo, deck, shownName(toAsk.friend.name), padding, avatar = { Avatar(screen.player) }) { askedCards(deck.id, toAsk, mazzo) }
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
    PartPage(mazzo, deck, stringResource(Res.string.not_released_yet), padding) { unreleasedCards(deck, mazzo) }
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
    BuyOrder.Number to Res.string.by_number,
    BuyOrder.Name to Res.string.by_name,
)

/** What the list to buy shows and has open, in the tab or on its page. */
class Buying(
    /** By number. Empty until they arrive. */
    val prices: Map<String, Int?>,
    order: MutableState<BuyOrder>,
    choosing: MutableState<String?>,
    isOnCardmarket: MutableState<Boolean>,
) {
    var order by order

    /** The number of the Card that the player already got, while they say which Printing it is. */
    var choosing by choosing

    /** Whether the steps to buy on Cardmarket are open. */
    var isOnCardmarket by isOnCardmarket
}

/** It only asks for prices while it [isOpen]. */
@Composable
fun rememberBuying(mazzo: Mazzo, deck: String, isOpen: Boolean): Buying {
    val prices by produceState(emptyMap<String, Int?>(), deck, isOpen) {
        if (isOpen) mazzo.buyPrices(deck).collect { value = it } else value = emptyMap()
    }
    return Buying(
        prices,
        rememberSaveable { mutableStateOf(BuyOrder.Price) },
        rememberSaveable { mutableStateOf<String?>(null) },
        rememberSaveable { mutableStateOf(false) },
    )
}

/** What [buying] has open over the list. */
@Composable
fun BuyingSheets(deck: Deck, buying: Buying, mazzo: Mazzo) {
    val chosenRow = deck.toBuy.find { it.card.number == buying.choosing }
    // A sync may bring the Copies meanwhile. Otherwise the sheet would open again by itself if they are missing later.
    LaunchedEffect(chosenRow == null) { if (chosenRow == null) buying.choosing = null }
    chosenRow?.let { row ->
        PrintingPicker(
            row.card,
            row.printings,
            row.toBuy,
            onEnlarge = mazzo::enlarge,
            onChoose = mazzo::addBought,
            onNotSure = { copies: Int -> mazzo.addBought(row.printings.first(), copies) }.takeIf { row.printings.size > 1 },
            onClose = { buying.choosing = null },
        )
    }
    if (buying.isOnCardmarket) CardmarketDialog(deck, onClose = { buying.isOnCardmarket = false })
}

/** What to ask a Friend for, who may not have it any more if their Collection was downloaded long ago. */
private fun LazyGridScope.askedCards(deck: String, toAsk: FriendToAsk, mazzo: Mazzo) {
    val friend = toAsk.friend
    fullWidth(movingKey = "ask ${friend.player}") {
        val share = rememberShare()
        Column(Modifier.padding(horizontal = 20.dp)) {
            SmallText(stringResource(Res.string.updated_on, dateText(friend.updated, stringResource(Res.string.language))))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                // Gone once everything is in a pending proposal, as the Cards say.
                toAsk.proposal?.let { proposal ->
                    RowButton(stringResource(Res.string.propose_trade)) { mazzo.proposeTrades(listOf(proposal)) }
                }
                RowButton(stringResource(Res.string.share_list)) { share(toAsk.text) }
            }
        }
    }
    fullWidthItems(toAsk.cards, key = { "${friend.player} ${it.row.card.number}" }, isMoving = true) { asked ->
        val card = asked.row.card
        val warning = if (asked.copies.leavesDeckShort) stringResource(Res.string.friend_uses_in_deck, shownName(friend.name)) else null
        MissingCard(asked.row, asked.copies.quantity, mazzo, warning = warning, proposal = asked.copies.proposal) {
            RowButton(stringResource(Res.string.buy_instead)) { mazzo.buyInstead(deck, card, friend) }
            asked.others.forEach { other ->
                RowButton(stringResource(Res.string.ask_friend, shownName(other.name))) { mazzo.switchFriend(deck, asked, other) }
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
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                RowButton(stringResource(Res.string.buy_on_cardmarket)) { buying.isOnCardmarket = true }
                RowButton(stringResource(Res.string.which_boosters)) { mazzo.open(OpenBoosters(deck.id)) }
                RowButton(stringResource(Res.string.share_list)) { share(deck.shoppingText) }
            }
            if (deck.toBuy.size > 1) {
                Choices(
                    Res.string.sort_by,
                    buyOrderNames.keys,
                    // What the list falls back to without prices.
                    setOf(if (total == null && buying.order == BuyOrder.Price) BuyOrder.Number else buying.order),
                    { stringResource(buyOrderNames.getValue(it)) },
                    isEnabled = { it != BuyOrder.Price || total != null },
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
            if (row.printings.isNotEmpty()) RowButton(stringResource(Res.string.got_it)) { buying.choosing = row.card.number }
            // Those that the player preferred not to ask.
            row.otherFriends.forEach { friend ->
                RowButton(stringResource(Res.string.ask_friend, shownName(friend.name))) { mazzo.askAgain(deck.id, row.card, friend) }
            }
        }
    }
}

/** What one Copy of [card] costs, or null while it is not known. */
@Composable
fun priceText(card: Card, prices: Map<String, Int?>) =
    if (card.number !in prices) null
    else prices[card.number]?.let { stringResource(Res.string.price_from, euros(it)) } ?: stringResource(Res.string.no_price)

/** What nobody can buy yet. */
private fun LazyGridScope.unreleasedCards(deck: Deck, mazzo: Mazzo) =
    fullWidthItems(deck.unreleased, key = { "unreleased ${it.card.number}" }, isMoving = true) { row ->
        MissingCard(row, row.unreleased, mazzo) {}
    }

/** Some [copies] of a Missing card, that all come from the same place. */
@Composable
fun MissingCard(
    row: DeckCard, copies: Int, mazzo: Mazzo, price: String? = null, warning: String? = null, proposal: ProposalState? = null,
    details: String = row.card.number, buttons: @Composable () -> Unit,
) {
    val quantityLabel = stringResource(Res.string.copies, copies)
    CardRow(
        name = row.card.name,
        details = details,
        picture = row.picture,
        avatar = { UnreleasedInRow(row, mazzo) },
        onEnlarge = mazzo::enlarge,
        below = {
            if (price != null) SmallText(price)
            row.problems.forEach { StateText(MazzoIcons.Warning, reason(it)) }
            if (warning != null) StateText(MazzoIcons.Warning, warning)
            when (proposal) {
                null -> {}
                ProposalState.Proposed -> StateText(MazzoIcons.Info, stringResource(Res.string.proposal_proposed))
                ProposalState.Agreed -> StateText(MazzoIcons.Check, stringResource(Res.string.proposal_agreed))
                ProposalState.Declined -> StateText(MazzoIcons.Info, stringResource(Res.string.proposal_declined))
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { buttons() }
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
