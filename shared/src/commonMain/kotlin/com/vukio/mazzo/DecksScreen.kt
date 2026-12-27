package com.vukio.mazzo

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SecondaryScrollableTabRow
import androidx.compose.material3.SecondaryTabRow
import androidx.compose.material3.Tab as TopTab
import androidx.compose.material3.TabIndicatorScope
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import com.vukio.mazzo.resources.Res
import com.vukio.mazzo.resources.about_prices
import com.vukio.mazzo.resources.almost_build
import com.vukio.mazzo.resources.also_in
import com.vukio.mazzo.resources.ask_friend
import com.vukio.mazzo.resources.banned
import com.vukio.mazzo.resources.banned_pair
import com.vukio.mazzo.resources.build
import com.vukio.mazzo.resources.buy
import com.vukio.mazzo.resources.buy_copies
import com.vukio.mazzo.resources.buy_instead
import com.vukio.mazzo.resources.buy_on_cardmarket
import com.vukio.mazzo.resources.buy_total
import com.vukio.mazzo.resources.card_gone
import com.vukio.mazzo.resources.cards_without_price
import com.vukio.mazzo.resources.copies
import com.vukio.mazzo.resources.copy_list
import com.vukio.mazzo.resources.copy_list_explained
import com.vukio.mazzo.resources.create
import com.vukio.mazzo.resources.deck_is_empty
import com.vukio.mazzo.resources.deck_name
import com.vukio.mazzo.resources.decks
import com.vukio.mazzo.resources.delete
import com.vukio.mazzo.resources.delete_deck_explained
import com.vukio.mazzo.resources.delete_deck_title
import com.vukio.mazzo.resources.done
import com.vukio.mazzo.resources.euros
import com.vukio.mazzo.resources.export
import com.vukio.mazzo.resources.friend_copies
import com.vukio.mazzo.resources.friend_uses_in_deck
import com.vukio.mazzo.resources.from_day
import com.vukio.mazzo.resources.get
import com.vukio.mazzo.resources.got_it
import com.vukio.mazzo.resources.hide_not_legal
import com.vukio.mazzo.resources.language
import com.vukio.mazzo.resources.list_copied
import com.vukio.mazzo.resources.missing
import com.vukio.mazzo.resources.new_deck
import com.vukio.mazzo.resources.no_cards_found
import com.vukio.mazzo.resources.no_decks
import com.vukio.mazzo.resources.no_price
import com.vukio.mazzo.resources.not_in_standard
import com.vukio.mazzo.resources.nothing_missing
import com.vukio.mazzo.resources.only_not_legal
import com.vukio.mazzo.resources.open_in_oplaytcg
import com.vukio.mazzo.resources.open_in_oplaytcg_explained
import com.vukio.mazzo.resources.over_copy_limit
import com.vukio.mazzo.resources.own_deck_rule
import com.vukio.mazzo.resources.paste_deck
import com.vukio.mazzo.resources.play_in
import com.vukio.mazzo.resources.price_from
import com.vukio.mazzo.resources.problems
import com.vukio.mazzo.resources.problems_title
import com.vukio.mazzo.resources.rename
import com.vukio.mazzo.resources.proposal_agreed
import com.vukio.mazzo.resources.proposal_declined
import com.vukio.mazzo.resources.proposal_proposed
import com.vukio.mazzo.resources.propose_to_all
import com.vukio.mazzo.resources.propose_trade
import com.vukio.mazzo.resources.restricted
import com.vukio.mazzo.resources.rule_changes
import com.vukio.mazzo.resources.rule_changes_soon
import com.vukio.mazzo.resources.save
import com.vukio.mazzo.resources.search_to_add
import com.vukio.mazzo.resources.see_as_grid
import com.vukio.mazzo.resources.see_as_list
import com.vukio.mazzo.resources.see_problems
import com.vukio.mazzo.resources.share_list
import com.vukio.mazzo.resources.show_not_legal
import com.vukio.mazzo.resources.too_many_cards
import com.vukio.mazzo.resources.updated_on
import com.vukio.mazzo.resources.whole_euros
import com.vukio.mazzo.resources.wrong_colour
import com.vukio.mazzo.resources.you_have
import kotlinx.coroutines.flow.first
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/** Far below the size of a Deck that the server accepts. */
private const val LONGEST_DECK_NAME = 100

/** Every Deck, with the art of its Leader. */
@Composable
fun DecksScreen(mazzo: Mazzo, padding: PaddingValues) {
    val decks by mazzo.decks.collectAsState()
    val paste = rememberPaste()
    Page(stringResource(Res.string.decks), padding) {
        item {
            // As tall as the taller one, if the text of the other needs fewer lines.
            Row(mainButtonPlace.height(IntrinsicSize.Min), Arrangement.spacedBy(8.dp)) {
                val half = Modifier.weight(1f).fillMaxHeight()
                MainButton(stringResource(Res.string.new_deck), half, isEnabled = true, onClick = mazzo::nameNewDeck)
                Box(half, propagateMinConstraints = true) {
                    RowButton(stringResource(Res.string.paste_deck)) { mazzo.importDeck(paste().orEmpty()) }
                }
            }
            // As tall as the ones above.
            Box(
                Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, bottom = 12.dp).heightIn(min = 52.dp),
                propagateMinConstraints = true,
            ) {
                RowButton(stringResource(Res.string.almost_build), mazzo::openTournamentDecks)
            }
        }
        if (decks?.isEmpty() == true) item { SecondaryText(stringResource(Res.string.no_decks)) }
        items(decks.orEmpty(), key = { it.id }) { deck ->
            Column(
                Modifier
                    .padding(horizontal = 20.dp, vertical = 12.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { mazzo.open(OpenDeck(deck.id)) }
                    .padding(bottom = 8.dp),
            ) {
                LeaderArt(deck.leader?.picture, deck.leader?.card?.name, Modifier.clip(RoundedCornerShape(12.dp)))
                Text(
                    deck.name,
                    Modifier.padding(top = 8.dp),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                )
                DeckSummary(deck)
            }
        }
    }
}

/** Asks for the name of a new Deck. */
@Composable
fun NewDeckDialog(mazzo: Mazzo) =
    NameDialog(Res.string.new_deck, Res.string.create, name = "", onName = mazzo::createDeck, onClose = mazzo::stopNamingDeck)

/** The Format, how far the Deck is from finished, what is missing and whether it breaks a rule or soon will. */
@Composable
private fun DeckSummary(deck: Deck) {
    States {
        Text(
            "${deck.format} · ${deck.counter}",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium,
        )
        when {
            deck.missing > 0 -> StateText(MazzoIcons.Info, stringResource(Res.string.missing, deck.missing))
            !deck.isEmpty -> StateText(MazzoIcons.Check, stringResource(Res.string.nothing_missing))
        }
        if (deck.problems.isNotEmpty()) StateText(MazzoIcons.Warning, stringResource(Res.string.problems, deck.problems.size))
        if (deck.notices.isNotEmpty()) StateText(MazzoIcons.Info, stringResource(Res.string.rule_changes_soon, deck.notices.size))
    }
}

/** A Deck. Build has its Cards as rows or as a grid of pictures, and a search to add more. Get has those to ask Friends for and to buy. */
@Composable
fun DeckScreen(mazzo: Mazzo, id: String, padding: PaddingValues, onMessage: (String) -> Unit) {
    val decks by mazzo.decks.collectAsState()
    val deck = decks?.find { it.id == id } ?: return
    var query by rememberSaveable { mutableStateOf("") }
    var isGetting by rememberSaveable { mutableStateOf(false) }
    var choosing by rememberSaveable { mutableStateOf<String?>(null) }
    var isGrid by rememberSaveable { mutableStateOf(false) }
    var isRenaming by rememberSaveable { mutableStateOf(false) }
    var isDeleting by rememberSaveable { mutableStateOf(false) }
    var isExporting by rememberSaveable { mutableStateOf(false) }
    var isShowingProblems by rememberSaveable { mutableStateOf(false) }
    var isBuying by rememberSaveable { mutableStateOf(false) }
    var withIllegal by rememberSaveable { mutableStateOf(false) }
    val gridState = rememberLazyGridState()
    val isSearching = query.isNotBlank()
    val focus = LocalFocusManager.current
    /** Whether the search finds nothing only because it leaves out what is not Legal. */
    var hasHidden by remember { mutableStateOf(false) }
    // Null until the first search ends. While typing, the last results stay until the next ones arrive.
    val results by produceState<List<DeckCard>?>(null, query, withIllegal) {
        if (isSearching) mazzo.searchForDeck(id, query, withIllegal).collect {
            hasHidden = it.isEmpty() && !withIllegal && mazzo.searchForDeck(id, query, withIllegal = true).first().isNotEmpty()
            value = it
        } else value = null
    }
    // Only while the shopping list is open.
    val prices by produceState(emptyMap<String, Int?>(), id, isGetting) {
        if (isGetting) mazzo.buyPrices(id).collect { value = it } else value = emptyMap()
    }
    NavigationBackHandler(
        state = rememberNavigationEventState(NavigationEventInfo.None),
        isBackEnabled = isSearching,
        onBackCompleted = { query = "" },
    )

    Column(Modifier.padding(top = padding.calculateTopPadding())) {
        val formats = Format.entries.filter { it != deck.format }.map { other ->
            stringResource(Res.string.play_in, other.name) to { mazzo.changeFormat(id, other) }
        }
        BackRow(
            mazzo::goBack,
            formats +
                (stringResource(Res.string.rename) to { isRenaming = true }) +
                (stringResource(Res.string.delete) to { isDeleting = true }),
            deck.name,
            "${deck.format} · ${deck.counter}",
            gridState.isTitleGone(),
        ) {
            if (!deck.isEmpty) {
                IconButton({ isExporting = true }) {
                    Icon(MazzoIcons.Export.outline, contentDescription = stringResource(Res.string.export))
                }
            }
        }
        LazyVerticalGrid(
            GridCells.Adaptive(minSize = 104.dp),
            Modifier.fillMaxSize(),
            gridState,
            contentPadding = padding.forGrid(),
        ) {
            fullWidth {
                // Out of the way of the results.
                if (!isSearching) LeaderArt(deck.leader?.picture, deck.leader?.card?.name)
                PageTitle(deck.name)
            }
            fullWidth {
                Column {
                    Column(Modifier.padding(horizontal = 20.dp)) {
                        DeckSummary(deck)
                        if (deck.problems.isNotEmpty() || deck.notices.isNotEmpty()) {
                            RowButton(stringResource(Res.string.see_problems)) { isShowingProblems = true }
                        }
                    }
                    deck.leaderRule?.takeIf { !isSearching }?.let { rule ->
                        Column(Modifier.padding(start = 20.dp, top = 8.dp, end = 20.dp)) {
                            StateText(MazzoIcons.Info, stringResource(Res.string.own_deck_rule))
                        }
                        SecondaryText(rule)
                    }
                    if (!isSearching) {
                        TopTabs(
                            listOf(stringResource(Res.string.build), stringResource(Res.string.get)), if (isGetting) 1 else 0,
                            onTab = { isGetting = it == 1 },
                        )
                    }
                    if (isGetting) return@Column
                    SearchField(
                        query,
                        onQuery = {
                            query = it
                            gridState.requestScrollToItem(0)
                        },
                        label = stringResource(Res.string.search_to_add),
                    )
                    FlowRow(Modifier.padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (isSearching) {
                            RowButton(stringResource(Res.string.done)) {
                                focus.clearFocus()
                                query = ""
                            }
                            if (deck.leader != null) {
                                RowButton(stringResource(if (withIllegal) Res.string.hide_not_legal else Res.string.show_not_legal)) {
                                    withIllegal = !withIllegal
                                }
                            }
                        } else {
                            RowButton(stringResource(if (isGrid) Res.string.see_as_list else Res.string.see_as_grid)) {
                                isGrid = !isGrid
                            }
                        }
                    }
                }
            }
            if (isGetting) {
                missingCards(deck, prices, mazzo, onCardmarket = { isBuying = true }, onGotIt = { choosing = it.number })
            } else if (isSearching) {
                if (results?.isEmpty() == true) {
                    fullWidth { SecondaryText(stringResource(if (hasHidden) Res.string.only_not_legal else Res.string.no_cards_found)) }
                }
                rows(results.orEmpty(), id, mazzo)
            } else {
                if (deck.leaderRows.isEmpty() && deck.main.isEmpty()) fullWidth { SecondaryText(stringResource(Res.string.deck_is_empty)) }
                section(Section.Leader, deck.leaderRows, isGrid, id, mazzo)
                section(Section.Main, deck.main, isGrid, id, mazzo)
            }
        }
    }
    val chosenRow = deck.toBuy.find { it.card.number == choosing }
    // A sync may bring the Copies meanwhile. Otherwise the sheet would open again by itself if they are missing later.
    LaunchedEffect(chosenRow == null) { if (chosenRow == null) choosing = null }
    chosenRow?.let { row ->
        PrintingPicker(
            row.card,
            row.printings,
            row.toBuy,
            onEnlarge = mazzo::enlarge,
            onChoose = mazzo::addBought,
            onNotSure = { copies: Int -> mazzo.addBought(row.printings.first(), copies) }.takeIf { row.printings.size > 1 },
            onClose = { choosing = null },
        )
    }
    if (isExporting) ExportSheet(deck, onMessage, onClose = { isExporting = false })
    if (isShowingProblems) ProblemsSheet(deck, onClose = { isShowingProblems = false })
    if (isBuying) CardmarketDialog(deck, onClose = { isBuying = false })
    if (isRenaming) {
        NameDialog(
            Res.string.rename,
            Res.string.save,
            deck.name,
            onName = { mazzo.renameDeck(id, it) },
            onClose = { isRenaming = false },
        )
    }
    if (isDeleting) {
        Question(
            title = stringResource(Res.string.delete_deck_title, deck.name),
            text = stringResource(Res.string.delete_deck_explained),
            onCancel = { isDeleting = false },
        ) {
            DialogButton(stringResource(Res.string.delete), isDestructive = true) { mazzo.deleteDeck(id) }
        }
    }
}

/** Tabs with these [names] at the top of a screen, each with a badge if it has [news]. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TopTabs(names: List<String>, selected: Int, onTab: (Int) -> Unit, news: List<Int> = names.map { 0 }) {
    val modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
    val indicator: @Composable TabIndicatorScope.() -> Unit = {
        // The main colour hardly shows on the light page.
        TabRowDefaults.SecondaryIndicator(Modifier.tabIndicatorOffset(selected), color = MaterialTheme.colorScheme.onSurface)
    }
    val tabs = @Composable {
        names.forEachIndexed { index, name ->
            TopTab(
                index == selected,
                onClick = { onTab(index) },
                text = { TabText(name, news[index], index == selected) },
                unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    val (background, content) = Color.Transparent to MaterialTheme.colorScheme.onSurface
    if (names.size == 2) {
        SecondaryTabRow(selected, modifier, background, content, indicator, tabs = tabs)
    } else {
        // More do not fit side by side in a narrow screen or with large text.
        SecondaryScrollableTabRow(
            selected, modifier, containerColor = background, contentColor = content, edgePadding = 0.dp, indicator = indicator, tabs = tabs,
        )
    }
}

@Composable
private fun TabText(text: String, news: Int, isSelected: Boolean) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal)
        NewsBadge(news)
    }
}

/** Every Missing card: first what to ask each Friend for, and then what to buy with, if there are any [prices], what it costs. */
private fun LazyGridScope.missingCards(
    deck: Deck,
    prices: Map<String, Int?>,
    mazzo: Mazzo,
    onCardmarket: () -> Unit,
    onGotIt: (Card) -> Unit,
) {
    if (deck.missing == 0) return fullWidth { SecondaryText(stringResource(Res.string.nothing_missing)) }
    val proposals = deck.proposals
    if (proposals.size > 1) {
        fullWidth(movingKey = "propose to all") {
            Column(Modifier.padding(horizontal = 20.dp)) {
                RowButton(stringResource(Res.string.propose_to_all)) { mazzo.proposeTrades(proposals) }
            }
        }
    }
    deck.toAsk.forEach { askedCards(deck.id, it, mazzo) }
    if (deck.toBuy.isNotEmpty()) shoppingList(deck, prices, mazzo, onCardmarket, onGotIt)
}

/** What to ask a Friend for, who may not have it any more if their Collection was downloaded long ago. */
private fun LazyGridScope.askedCards(deck: String, toAsk: FriendToAsk, mazzo: Mazzo) {
    val friend = toAsk.friend
    fullWidth(movingKey = "ask ${friend.player}") {
        val share = rememberShare()
        Column {
            SectionTitle(shownName(friend.name), MaterialTheme.colorScheme.secondary) { Avatar(friend.player) }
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

private fun LazyGridScope.shoppingList(
    deck: Deck,
    prices: Map<String, Int?>,
    mazzo: Mazzo,
    onCardmarket: () -> Unit,
    onGotIt: (Card) -> Unit,
) {
    val total = deck.buyTotal(prices)
    fullWidth(movingKey = "buy") {
        val share = rememberShare()
        Column {
            SectionTitle(stringResource(Res.string.buy), MaterialTheme.colorScheme.tertiary)
            Column(Modifier.padding(horizontal = 20.dp)) {
                if (total != null) TotalText(total)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    RowButton(stringResource(Res.string.buy_on_cardmarket), onCardmarket)
                    RowButton(stringResource(Res.string.share_list)) { share(deck.shoppingText) }
                }
            }
        }
    }
    // Its own key, so that no row flies here from the Deck when the player moves from Build to Get.
    fullWidthItems(deck.toBuy, key = { "buy ${it.card.number}" }, isMoving = true) { row ->
        val number = row.card.number
        val price = if (total == null || number !in prices) null
        else prices[number]?.let { stringResource(Res.string.price_from, euros(it)) } ?: stringResource(Res.string.no_price)
        MissingCard(row, row.toBuy, mazzo, price) {
            // Without Printings, all are retired and none can be added.
            if (row.printings.isNotEmpty()) RowButton(stringResource(Res.string.got_it)) { onGotIt(row.card) }
            // Those that the player preferred not to ask.
            row.otherFriends.forEach { friend ->
                RowButton(stringResource(Res.string.ask_friend, shownName(friend.name))) { mazzo.askAgain(deck.id, row.card, friend) }
            }
        }
    }
}

/** Some [copies] of a Missing card, that all come from the same place. */
@Composable
private fun MissingCard(
    row: DeckCard, copies: Int, mazzo: Mazzo, price: String? = null, warning: String? = null, proposal: ProposalState? = null,
    buttons: @Composable () -> Unit,
) {
    val quantityLabel = stringResource(Res.string.copies, copies)
    CardRow(
        name = row.card.name,
        details = row.card.number,
        picture = row.picture,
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

/** The cost as [about] writes it, and how many Cards it leaves out. */
@Composable
fun costText(total: BuyTotal, about: StringResource): String {
    val cost = stringResource(about, euros(total.cents))
    val unpriced = total.cardsWithoutPrice
    return if (unpriced == 0) cost else "$cost · ${pluralStringResource(Res.plurals.cards_without_price, unpriced, unpriced)}"
}

@Composable
fun SmallText(text: String) =
    Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)

// shortcut: no thousands separator. Add one if lists of €1,000 or more turn out to be common.
/** As the language of the app writes them, such as `€0.40`. */
@Composable
private fun euros(cents: Int) = stringResource(Res.string.euros, cents / 100, "${cents % 100}".padStart(2, '0'))

/** For what is only an estimate: without cents from one euro on, such as `€340`. */
@Composable
fun roughEuros(cents: Long) =
    if (cents < 100) euros(cents.toInt()) else stringResource(Res.string.whole_euros, (cents + 50) / 100)

/** The ways to take [deck] out of Mazzo. */
@Composable
private fun ExportSheet(deck: Deck, onMessage: (String) -> Unit, onClose: () -> Unit) {
    val copy = rememberCopy()
    val browser = LocalUriHandler.current
    val copied = stringResource(Res.string.list_copied)
    ChoiceSheet(onClose) { choose ->
        PageTitle(stringResource(Res.string.export))
        CardRow(
            name = stringResource(Res.string.copy_list),
            details = stringResource(Res.string.copy_list_explained),
            avatar = { Icon(MazzoIcons.Copy.outline, contentDescription = null) },
            onClick = {
                choose {
                    copy(deck.list)
                    onMessage(copied)
                }
            },
        ) {}
        deck.link?.let { link ->
            CardRow(
                name = stringResource(Res.string.open_in_oplaytcg),
                details = stringResource(Res.string.open_in_oplaytcg_explained),
                avatar = { Icon(MazzoIcons.Browser.outline, contentDescription = null) },
                onClick = { choose { browser.openUri(link) } },
            ) {}
        }
    }
}

/** Everything that stops [deck] from being Legal and, apart, what will. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ProblemsSheet(deck: Deck, onClose: () -> Unit) {
    ModalBottomSheet(onClose) {
        LazyColumn {
            if (deck.problems.isNotEmpty()) item { PageTitle(stringResource(Res.string.problems_title, deck.format.name)) }
            items(deck.problems) { ProblemRow(it, MazzoIcons.Warning, reason(it)) }
            if (deck.notices.isNotEmpty()) item { PageTitle(stringResource(Res.string.rule_changes)) }
            items(deck.notices) { (problem, from) ->
                ProblemRow(problem, MazzoIcons.Info, stringResource(Res.string.from_day, from, reason(problem)))
            }
        }
    }
}

/** The Card, unless the [problem] is about the whole Deck, and what is wrong. */
@Composable
private fun ProblemRow(problem: DeckProblem, icon: MazzoIcon, text: String) {
    Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}.padding(horizontal = 20.dp, vertical = 12.dp)) {
        problem.card?.let {
            Text(if (it.isGone) it.number else "${it.name} · ${it.number}", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
        }
        StateText(icon, text)
    }
}

@Composable
private fun reason(problem: DeckProblem) = when (problem.reason) {
    Reason.TooManyCards -> stringResource(Res.string.too_many_cards, Section.Main.size)
    Reason.Colour -> stringResource(Res.string.wrong_colour)
    Reason.CopyLimit -> stringResource(Res.string.over_copy_limit, problem.card?.playset ?: 0)
    Reason.Banned -> stringResource(Res.string.banned)
    Reason.Restricted -> stringResource(Res.string.restricted)
    Reason.BannedPair -> stringResource(Res.string.banned_pair, problem.with?.let { "${it.name} (${it.number})" }.orEmpty())
    Reason.Block -> stringResource(Res.string.not_in_standard)
    Reason.Gone -> stringResource(Res.string.card_gone)
}

/** Nothing if the Section is empty. */
private fun LazyGridScope.section(section: Section, all: List<DeckCard>, isGrid: Boolean, deck: String, mazzo: Mazzo) {
    // Those without Copies stay only where − could hit another row.
    val cards = if (isGrid) all.filter { it.quantity > 0 } else all
    if (cards.isEmpty()) return
    fullWidth { SectionTitle(section.name) }
    if (isGrid) items(cards, key = { it.card.number }) { GridCard(it, mazzo) } else rows(cards, deck, mazzo)
}

private fun LazyGridScope.rows(cards: List<DeckCard>, deck: String, mazzo: Mazzo) =
    fullWidthItems(cards, key = { it.card.number }) { row ->
        CardRow(
            name = row.card.name,
            // The name of one that is gone is its number.
            details = row.card.number.takeIf { !row.card.isGone },
            picture = row.picture,
            onEnlarge = mazzo::enlarge,
            below = { CardStates(row) },
        ) {
            Stepper(
                if (row.card.isGone) row.card.number else "${row.card.name}, ${row.card.number}",
                row.quantity,
                onLess = { mazzo.takeFromDeck(deck, row.card) }.takeIf { row.quantity > 0 },
                // Another tap would only put the same Leader again.
                onMore = { mazzo.putInDeck(deck, row.card) }.takeIf { row.section != Section.Leader || row.quantity == 0 },
            )
        }
    }

/** A Card as its picture, with its quantity below. */
@Composable
private fun GridCard(row: DeckCard, mazzo: Mazzo) {
    val quantityLabel = stringResource(Res.string.copies, row.quantity)
    Column(Modifier.padding(4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        row.picture?.let { picture ->
            CardPicture(picture, Modifier.fillMaxWidth(), onClick = { mazzo.enlarge(picture.printing) })
        } ?: Text(row.card.name, fontWeight = FontWeight.Medium)
        RowNumber("${row.quantity}", Modifier.semantics { contentDescription = quantityLabel })
        CardStates(row)
    }
}

/** What is wrong with the Card in the Deck, how many Copies the player owns, where the rest come from, and which other Decks need them. */
@Composable
fun CardStates(row: DeckCard) {
    States {
        row.problems.forEach { StateText(MazzoIcons.Warning, reason(it)) }
        if (row.card.isGone) return@States
        StateText(if (row.owned > 0) MazzoIcons.Check else MazzoIcons.Close, stringResource(Res.string.you_have, row.owned))
        row.asked.forEach {
            StateText(MazzoIcons.Friends, stringResource(Res.string.friend_copies, shownName(it.friend.name), it.quantity), MaterialTheme.colorScheme.secondary)
        }
        if (row.toBuy > 0) StateText(MazzoIcons.Buy, stringResource(Res.string.buy_copies, row.toBuy), MaterialTheme.colorScheme.tertiary)
        if (row.alsoIn.isNotEmpty()) StateText(MazzoIcons.Decks, stringResource(Res.string.also_in, row.alsoIn.joinToString(", ")))
    }
}

@Composable
private fun States(states: @Composable () -> Unit) = FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) { states() }

@Composable
fun DeckNameField(name: String, onName: (String) -> Unit) =
    MazzoTextField(name, onText = { onName(it.take(LONGEST_DECK_NAME)) }, label = stringResource(Res.string.deck_name))

/** Asks for the name of a Deck, which cannot be blank. */
@Composable
fun NameDialog(title: StringResource, action: StringResource, name: String, onName: (String) -> Unit, onClose: () -> Unit) {
    var text by rememberSaveable { mutableStateOf(name) }
    Question(
        title = stringResource(title),
        onCancel = onClose,
        content = { DeckNameField(text, onName = { text = it }) },
    ) {
        DialogButton(stringResource(action), isEnabled = text.isNotBlank()) {
            onName(text)
            onClose()
        }
    }
}
