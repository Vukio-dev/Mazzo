package com.vukio.mazzo

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.vukio.mazzo.resources.Res
import com.vukio.mazzo.resources.accepted_requests
import com.vukio.mazzo.resources.add_cards
import com.vukio.mazzo.resources.add_version
import com.vukio.mazzo.resources.black
import com.vukio.mazzo.resources.blue
import com.vukio.mazzo.resources.by_copies
import com.vukio.mazzo.resources.by_cost
import com.vukio.mazzo.resources.by_name
import com.vukio.mazzo.resources.by_number
import com.vukio.mazzo.resources.card_set
import com.vukio.mazzo.resources.card_type
import com.vukio.mazzo.resources.clear_filters
import com.vukio.mazzo.resources.collection
import com.vukio.mazzo.resources.collection_is_empty
import com.vukio.mazzo.resources.colour
import com.vukio.mazzo.resources.copies
import com.vukio.mazzo.resources.end_friendship
import com.vukio.mazzo.resources.end_friendship_explained
import com.vukio.mazzo.resources.end_friendship_title
import com.vukio.mazzo.resources.filter_and_sort
import com.vukio.mazzo.resources.filters_on
import com.vukio.mazzo.resources.green
import com.vukio.mazzo.resources.hide_versions
import com.vukio.mazzo.resources.language
import com.vukio.mazzo.resources.more_than_a_playset
import com.vukio.mazzo.resources.new_requests
import com.vukio.mazzo.resources.new_trades
import com.vukio.mazzo.resources.no_cards_found
import com.vukio.mazzo.resources.playset
import com.vukio.mazzo.resources.playset_incomplete
import com.vukio.mazzo.resources.purple
import com.vukio.mazzo.resources.record_trade
import com.vukio.mazzo.resources.red
import com.vukio.mazzo.resources.see_as_grid
import com.vukio.mazzo.resources.see_as_list
import com.vukio.mazzo.resources.show_versions
import com.vukio.mazzo.resources.sort_by
import com.vukio.mazzo.resources.undo
import com.vukio.mazzo.resources.updated_on
import com.vukio.mazzo.resources.versions
import com.vukio.mazzo.resources.which_version
import com.vukio.mazzo.resources.yellow
import com.vukio.mazzo.resources.you_have
import com.vukio.mazzo.resources.you_still_need
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/** The player's Cards, to browse and correct. */
@Composable
fun CollectionScreen(mazzo: Mazzo, padding: PaddingValues) {
    val collection by mazzo.collection.collectAsState()
    val browsing by mazzo.browsing.collectAsState()
    val sets by mazzo.ownedSets.collectAsState(emptyList())
    Cards(mazzo, padding, friend = null, collection, browsing, mazzo::browse, sets)
}

/** The Cards of a Friend, to look at and to start a Trade, with how many of each the player has. */
@Composable
fun FriendCollectionScreen(mazzo: Mazzo, player: String, padding: PaddingValues) {
    val friends by mazzo.friendList.collectAsState()
    val friend = friends.find { it.player == player } ?: return
    val collection by remember(player) { mazzo.friendCollection(player) }.collectAsState(null)
    val browsing by mazzo.friendBrowsing.collectAsState()
    val sets by remember(player) { mazzo.friendSets(player) }.collectAsState(emptyList())
    Cards(mazzo, padding, friend, collection, browsing, mazzo::browseFriend, sets)
}

/**
 * A [collection] as rows that open to each Printing or as a grid with every Printing. That of the player, without a
 * [friend], can be corrected.
 */
@Composable
private fun Cards(
    mazzo: Mazzo,
    padding: PaddingValues,
    friend: Friend?,
    collection: List<OwnedCard>?,
    browsing: Browsing,
    onBrowse: (Browsing) -> Unit,
    sets: List<String>,
) {
    // Kept here too, because a field that waits for the app to answer can lose letters.
    var text by remember { mutableStateOf(browsing.text) }
    var isGrid by rememberSaveable { mutableStateOf(false) }
    var opened by rememberSaveable { mutableStateOf(emptyList<String>()) }
    var inSheet by rememberSaveable { mutableStateOf<String?>(null) }
    var addingTo by rememberSaveable { mutableStateOf<String?>(null) }
    var isFiltering by rememberSaveable { mutableStateOf(false) }
    var isEnding by rememberSaveable { mutableStateOf(false) }
    val friendActions = rememberFriendActions(mazzo)
    val gridState = rememberLazyGridState()
    val account by mazzo.account.collectAsState()
    val syncState by mazzo.syncState.collectAsState()

    fun browse(change: Browsing) {
        onBrowse(change)
        gridState.requestScrollToItem(0)
    }

    val updated = friend?.let { stringResource(Res.string.updated_on, dateText(it.updated, stringResource(Res.string.language))) }
    Column(Modifier.padding(top = padding.calculateTopPadding())) {
        if (friend != null && updated != null) {
            BackRow(
                mazzo::goBack,
                listOf(stringResource(Res.string.end_friendship) to { isEnding = true }),
                friend.name,
                updated,
                gridState.isTitleGone(),
            )
        }
        Refreshable(isEnabled = account != null, mazzo::sync, Modifier) {
            LazyVerticalGrid(
                GridCells.Adaptive(minSize = 104.dp),
                Modifier.fillMaxSize(),
                gridState,
                contentPadding = padding.forGrid(),
            ) {
                fullWidth {
                    if (friend == null) {
                        NoticeCard(mazzo)
                        NewsStrip(mazzo)
                    }
                    PageTitle(friend?.name ?: stringResource(Res.string.collection)) {
                        if (friend != null) Avatar(friend.player, 64.dp, isMoving = true)
                    }
                    if (updated != null) SecondaryText(updated)
                }
                // There is nothing to search yet.
                if (friend == null && collection?.isEmpty() == true && browsing == Browsing()) {
                    fullWidth {
                        SyncNotice(syncState)
                        SecondaryText(stringResource(Res.string.collection_is_empty))
                        MainButton(stringResource(Res.string.add_cards), mainButtonPlace, isEnabled = true, onClick = mazzo::startAdding)
                    }
                    return@LazyVerticalGrid
                }
                // Stays at the top, over the rows.
                stickyHeader {
                    Surface(Modifier.overGridMargin(), color = MaterialTheme.colorScheme.background) {
                        SearchField(text, onQuery = {
                            text = it
                            browse(browsing.copy(text = it))
                        })
                    }
                }
                fullWidth {
                    FlowRow(
                        Modifier.padding(horizontal = 20.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        RowButton(
                            if (browsing.filters == 0) stringResource(Res.string.filter_and_sort)
                            else stringResource(Res.string.filters_on, browsing.filters),
                        ) { isFiltering = true }
                        RowButton(stringResource(if (isGrid) Res.string.see_as_list else Res.string.see_as_grid)) {
                            isGrid = !isGrid
                        }
                    }
                    FriendsProblem(friendActions, syncState)
                    SyncNotice(syncState)
                    collection?.let { cards ->
                        SecondaryText(
                            if (cards.isEmpty() && browsing != Browsing()) stringResource(Res.string.no_cards_found)
                            else stringResource(Res.string.copies, cards.sumOf { it.copies })
                        )
                    }
                }
                if (isGrid) {
                    val pictures = collection.orEmpty().flatMap { row -> row.copiesByPrinting.map { row.card to it } }
                    items(pictures, key = { (_, copies) -> copies.printing.key }) { (card, copies) ->
                        GridPrinting(
                            CardPrinting(card, copies.printing),
                            copies.quantity,
                            mazzo::enlarge,
                            onOpen = { inSheet = card.number },
                        )
                    }
                } else {
                    fullWidthItems(collection.orEmpty(), key = { it.card.number }) { row ->
                        val number = row.card.number
                        val isOpen = number in opened
                        OwnedCardRow(
                            row,
                            mazzo::enlarge,
                            onClickLabel = stringResource(if (isOpen) Res.string.hide_versions else Res.string.show_versions),
                            onClick = { opened = if (isOpen) opened - number else opened + number },
                        )
                        AnimatedVisibility(
                            isOpen,
                            enter = expandVertically(tween(200, easing = StrongEaseOut), expandFrom = Alignment.Top) + fadeIn(tween(150)),
                            exit = shrinkVertically(tween(150, easing = StrongEaseOut), shrinkTowards = Alignment.Top) + fadeOut(tween(100)),
                        ) {
                            OwnedPrintings(row, mazzo, friend, onAddAnother = { addingTo = number })
                        }
                    }
                }
            }
        }
    }
    collection?.find { it.card.number == inSheet }?.let { row ->
        OwnedCardSheet(row, mazzo, friend, onAddAnother = { addingTo = row.card.number }, onClose = { inSheet = null })
    }
    collection?.find { it.card.number == addingTo }?.let { row ->
        OtherPrintingPicker(row, mazzo, onClose = { addingTo = null })
    }
    if (isEnding && friend != null) {
        Question(
            title = stringResource(Res.string.end_friendship_title, friend.name),
            text = stringResource(Res.string.end_friendship_explained),
            onCancel = { isEnding = false },
        ) {
            DialogButton(stringResource(Res.string.end_friendship), isDestructive = true) {
                isEnding = false
                friendActions.run { mazzo.endFriendship(friend) }
            }
        }
    }
    if (isFiltering) BrowsingSheet(browsing, ::browse, sets, isOfFriend = friend != null, onClose = { isFiltering = false })
}

/** Says what is new from Friends, and leads there. */
@Composable
private fun NewsStrip(mazzo: Mazzo) {
    val news by mazzo.friendNews.collectAsState()
    if (!news.hasUnseen) return
    Surface(
        onClick = mazzo::openFriends,
        Modifier.fillMaxWidth().padding(start = 20.dp, top = 16.dp, end = 20.dp),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.07f),
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Row(
            Modifier.heightIn(min = 48.dp).padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(MazzoIcons.Friends.outline, contentDescription = null)
            Column(Modifier.weight(1f)) {
                NewsLine(stringResource(Res.string.new_requests), news.newRequests)
                NewsLine(stringResource(Res.string.accepted_requests), news.accepted)
                NewsLine(stringResource(Res.string.new_trades), news.newTrades)
            }
            Icon(MazzoIcons.Next.outline, contentDescription = null)
        }
    }
}

@Composable
private fun NewsLine(text: String, count: Int) {
    if (count == 0) return
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, Modifier.weight(1f))
        NewsBadge(count)
    }
}

/** Pulling [content] down calls [onRefresh]. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Refreshable(isEnabled: Boolean, onRefresh: suspend () -> Unit, modifier: Modifier, content: @Composable () -> Unit) {
    if (!isEnabled) return Box(modifier) { content() }
    val scope = rememberCoroutineScope()
    var isRefreshing by remember { mutableStateOf(false) }
    PullToRefreshBox(
        isRefreshing,
        onRefresh = {
            isRefreshing = true
            scope.launch {
                onRefresh()
                isRefreshing = false
            }
        },
        modifier,
    ) { content() }
}

@Composable
private fun OwnedCardRow(
    row: OwnedCard,
    onEnlarge: (Printing) -> Unit,
    onClickLabel: String? = null,
    onClick: (() -> Unit)? = null,
) {
    CardRow(
        name = row.card.name,
        details = "${row.card.number} · ${pluralStringResource(Res.plurals.versions, row.printings, row.printings)}",
        picture = CardPrinting(row.card, row.copiesByPrinting.first().printing),
        onEnlarge = onEnlarge,
        onClickLabel = onClickLabel,
        onClick = onClick,
        below = {
            row.playerCopies?.let {
                SmallText(stringResource(Res.string.you_have, it))
            }
        },
    ) {
        RowNumber(row.total)
    }
}

/** Each Printing of a Card in the Collection, to correct in place, or to trade if it is that of a [friend]. */
@Composable
private fun OwnedPrintings(row: OwnedCard, mazzo: Mazzo, friend: Friend?, onAddAnother: () -> Unit) {
    Column(Modifier.padding(start = 20.dp)) {
        row.copiesByPrinting.forEach { copies ->
            CardRow(
                name = copies.printing.id,
                details = copies.printing.details,
                picture = CardPrinting(row.card, copies.printing),
                onEnlarge = mazzo::enlarge,
                below = {
                    if (friend != null) RowButton(stringResource(Res.string.record_trade)) { mazzo.startTrade(friend, copies.printing) }
                    else if (copies.quantity == 0) RowButton(stringResource(Res.string.undo)) { mazzo.undoRemoving(copies) }
                },
            ) {
                if (friend != null) {
                    RowNumber("${copies.quantity}")
                } else {
                    Stepper(
                        "${row.card.name}, ${copies.printing.id}",
                        copies.quantity,
                        onLess = { mazzo.removeOne(copies) }.takeIf { copies.quantity > 0 },
                        onMore = { mazzo.addOne(copies) },
                    )
                }
            }
        }
        if (friend == null && row.otherPrintings.isNotEmpty()) {
            Column(Modifier.padding(horizontal = 20.dp, vertical = 4.dp)) {
                RowButton(stringResource(Res.string.add_version), onAddAnother)
            }
        }
    }
}

/** The Printings of a Card opened from the grid. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun OwnedCardSheet(row: OwnedCard, mazzo: Mazzo, friend: Friend?, onAddAnother: () -> Unit, onClose: () -> Unit) {
    ModalBottomSheet(onClose) {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            OwnedCardRow(row, mazzo::enlarge)
            OwnedPrintings(row, mazzo, friend, onAddAnother)
        }
    }
}

@Composable
private fun OtherPrintingPicker(row: OwnedCard, mazzo: Mazzo, onClose: () -> Unit) {
    ChoiceSheet(onClose) { choose ->
        LazyColumn {
            item { PageTitle(stringResource(Res.string.which_version)) }
            item { SecondaryText("${row.card.name} · ${row.card.number}") }
            items(row.otherPrintings, key = { it.key }) { printing ->
                CardRow(
                    name = printing.id,
                    details = printing.details,
                    picture = CardPrinting(row.card, printing),
                    onEnlarge = mazzo::enlarge,
                    onClick = { choose { mazzo.addPrinting(printing) } },
                ) {}
            }
        }
    }
}

/** A Printing in the grid. Its picture opens it large and the quantity below opens every one of its Card. */
@Composable
private fun GridPrinting(picture: CardPrinting, quantity: Int, onEnlarge: (Printing) -> Unit, onOpen: () -> Unit) {
    val quantityLabel = stringResource(Res.string.copies, quantity)
    Column(Modifier.padding(4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        CardPicture(picture, Modifier.fillMaxWidth(), onClick = { onEnlarge(picture.printing) })
        Box(
            Modifier
                .fillMaxWidth()
                .clickable(onClickLabel = stringResource(Res.string.show_versions), onClick = onOpen)
                .heightIn(min = 48.dp),
            contentAlignment = Alignment.Center,
        ) {
            RowNumber("$quantity", Modifier.semantics { contentDescription = quantityLabel })
        }
    }
}

private val colourNames = mapOf(
    "Red" to Res.string.red,
    "Green" to Res.string.green,
    "Blue" to Res.string.blue,
    "Purple" to Res.string.purple,
    "Black" to Res.string.black,
    "Yellow" to Res.string.yellow,
)

@Composable
fun colourName(colour: String) = colourNames[colour]?.let { stringResource(it) } ?: colour

/** In English in every language, as printed on the cards. */
private val cardTypes = listOf("Leader", "Character", "Event", "Stage")

private val orderNames = mapOf(
    Order.Number to Res.string.by_number,
    Order.Name to Res.string.by_name,
    Order.Cost to Res.string.by_cost,
    Order.Copies to Res.string.by_copies,
)

private val friendPlaysetFilterNames = mapOf(PlaysetFilter.Incomplete to Res.string.you_still_need)

private val playsetFilterNames = mapOf(
    PlaysetFilter.Incomplete to Res.string.playset_incomplete,
    PlaysetFilter.Exceeded to Res.string.more_than_a_playset,
)

/** Every order and filter. A tap applies at once to the list behind. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BrowsingSheet(
    browsing: Browsing,
    browse: (Browsing) -> Unit,
    sets: List<String>,
    isOfFriend: Boolean,
    onClose: () -> Unit,
) {
    val playsetNames = if (isOfFriend) friendPlaysetFilterNames else playsetFilterNames
    ModalBottomSheet(onClose) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 20.dp)) {
            Choices(Res.string.sort_by, orderNames.keys, setOf(browsing.order), { stringResource(orderNames.getValue(it)) }) {
                browse(browsing.copy(order = it))
            }
            ColourChoices(browsing.colours) { browse(browsing.copy(colours = it)) }
            Choices(Res.string.card_type, cardTypes, browsing.types, { it }) {
                browse(browsing.copy(types = browsing.types.toggle(it)))
            }
            Choices(
                Res.string.playset,
                playsetNames.keys,
                setOfNotNull(browsing.playset),
                { stringResource(playsetNames.getValue(it)) },
            ) {
                browse(browsing.copy(playset = it.takeIf { it != browsing.playset }))
            }
            // A chosen Set stays even without Copies, so that it can be turned off.
            Choices(Res.string.card_set, (sets + browsing.sets).distinct().sortedWith(opFirst), browsing.sets, { it }) {
                browse(browsing.copy(sets = browsing.sets.toggle(it)))
            }
            if (browsing.filters > 0) {
                RowButton(stringResource(Res.string.clear_filters)) {
                    browse(Browsing(text = browsing.text, order = browsing.order))
                }
            }
        }
    }
}

private fun Set<String>.toggle(value: String) = if (value in this) this - value else this + value

@Composable
fun ColourChoices(chosen: Set<String>, onChange: (Set<String>) -> Unit) =
    Choices(Res.string.colour, colourNames.keys, chosen, { colourName(it) }) { onChange(chosen.toggle(it)) }

@Composable
fun <T> Choices(
    title: StringResource,
    options: Collection<T>,
    chosen: Set<T>,
    name: @Composable (T) -> String,
    isEnabled: (T) -> Boolean = { true },
    onTap: (T) -> Unit,
) {
    if (options.isEmpty()) return
    Text(
        stringResource(title),
        Modifier.padding(top = 12.dp).semantics { heading() },
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.Bold,
    )
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { option -> ChoiceChip(name(option), isChosen = option in chosen, isEnabled(option)) { onTap(option) } }
    }
}

@Composable
fun ChoiceChip(name: String, isChosen: Boolean, isEnabled: Boolean = true, onTap: () -> Unit) {
    val text = MaterialTheme.colorScheme.onSurface
    FilterChip(
        selected = isChosen,
        onClick = onTap,
        enabled = isEnabled,
        label = { Text(name) },
        leadingIcon = if (isChosen) {
            { Icon(MazzoIcons.Check.outline, contentDescription = null, Modifier.size(FilterChipDefaults.IconSize)) }
        } else null,
        colors = FilterChipDefaults.filterChipColors(
            labelColor = text,
            selectedContainerColor = text.copy(alpha = 0.12f),
            selectedLabelColor = text,
            selectedLeadingIconColor = text,
        ),
    )
}
