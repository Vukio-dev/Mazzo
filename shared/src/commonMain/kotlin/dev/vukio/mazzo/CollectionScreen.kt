package dev.vukio.mazzo

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.border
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
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import dev.vukio.mazzo.resources.Res
import dev.vukio.mazzo.resources.about_cost
import dev.vukio.mazzo.resources.accepted_requests
import dev.vukio.mazzo.resources.account_expired
import dev.vukio.mazzo.resources.add_cards
import dev.vukio.mazzo.resources.add_version
import dev.vukio.mazzo.resources.already_asked
import dev.vukio.mazzo.resources.and_more
import dev.vukio.mazzo.resources.ask_explained
import dev.vukio.mazzo.resources.ask_title
import dev.vukio.mazzo.resources.black
import dev.vukio.mazzo.resources.block
import dev.vukio.mazzo.resources.blue
import dev.vukio.mazzo.resources.buy_total
import dev.vukio.mazzo.resources.by_copies
import dev.vukio.mazzo.resources.by_cost
import dev.vukio.mazzo.resources.by_least_value
import dev.vukio.mazzo.resources.by_most_value
import dev.vukio.mazzo.resources.by_name
import dev.vukio.mazzo.resources.by_number
import dev.vukio.mazzo.resources.cancel
import dev.vukio.mazzo.resources.cardmarket_average
import dev.vukio.mazzo.resources.card_type
import dev.vukio.mazzo.resources.cards_on_the_way
import dev.vukio.mazzo.resources.choose_several
import dev.vukio.mazzo.resources.chosen
import dev.vukio.mazzo.resources.clear_filters
import dev.vukio.mazzo.resources.close
import dev.vukio.mazzo.resources.collection
import dev.vukio.mazzo.resources.collection_is_empty
import dev.vukio.mazzo.resources.colour
import dev.vukio.mazzo.resources.copies
import dev.vukio.mazzo.resources.copies_and_value
import dev.vukio.mazzo.resources.end_friendship
import dev.vukio.mazzo.resources.end_friendship_explained
import dev.vukio.mazzo.resources.end_friendship_title
import dev.vukio.mazzo.resources.explain_value
import dev.vukio.mazzo.resources.filter_and_sort
import dev.vukio.mazzo.resources.filters_on
import dev.vukio.mazzo.resources.friend_copies
import dev.vukio.mazzo.resources.friends
import dev.vukio.mazzo.resources.friends_failed
import dev.vukio.mazzo.resources.from_your_friends
import dev.vukio.mazzo.resources.green
import dev.vukio.mazzo.resources.hide_versions
import dev.vukio.mazzo.resources.keep
import dev.vukio.mazzo.resources.kept
import dev.vukio.mazzo.resources.language
import dev.vukio.mazzo.resources.more_than_a_playset
import dev.vukio.mazzo.resources.new_requests
import dev.vukio.mazzo.resources.new_trades
import dev.vukio.mazzo.resources.no_cards_found
import dev.vukio.mazzo.resources.no_price
import dev.vukio.mazzo.resources.not_a_member_any_more
import dev.vukio.mazzo.resources.number_on_the_way
import dev.vukio.mazzo.resources.open_collection_of
import dev.vukio.mazzo.resources.playset
import dev.vukio.mazzo.resources.playset_incomplete
import dev.vukio.mazzo.resources.price_from
import dev.vukio.mazzo.resources.prices_need_connection
import dev.vukio.mazzo.resources.propose
import dev.vukio.mazzo.resources.propose_trade
import dev.vukio.mazzo.resources.propose_trade_to
import dev.vukio.mazzo.resources.purple
import dev.vukio.mazzo.resources.record_trade
import dev.vukio.mazzo.resources.red
import dev.vukio.mazzo.resources.report
import dev.vukio.mazzo.resources.see_as_grid
import dev.vukio.mazzo.resources.see_as_list
import dev.vukio.mazzo.resources.send_friend_request
import dev.vukio.mazzo.resources.send_request
import dev.vukio.mazzo.resources.show_versions
import dev.vukio.mazzo.resources.sort_by
import dev.vukio.mazzo.resources.spares_offered
import dev.vukio.mazzo.resources.spares_value
import dev.vukio.mazzo.resources.stop_keeping
import dev.vukio.mazzo.resources.undo
import dev.vukio.mazzo.resources.up_to
import dev.vukio.mazzo.resources.updated_on
import dev.vukio.mazzo.resources.value_each
import dev.vukio.mazzo.resources.value_estimated
import dev.vukio.mazzo.resources.value_fees
import dev.vukio.mazzo.resources.value_from
import dev.vukio.mazzo.resources.value_source
import dev.vukio.mazzo.resources.value_spares
import dev.vukio.mazzo.resources.value_title
import dev.vukio.mazzo.resources.value_unknown
import dev.vukio.mazzo.resources.version
import dev.vukio.mazzo.resources.versions
import dev.vukio.mazzo.resources.which_version
import dev.vukio.mazzo.resources.with_friends_cards
import dev.vukio.mazzo.resources.yellow
import dev.vukio.mazzo.resources.you_have
import dev.vukio.mazzo.resources.you_still_need
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/** The player's Cards, to browse and correct. */
@Composable
fun CollectionScreen(mazzo: Mazzo, padding: PaddingValues) {
    val collection by mazzo.collection.collectAsState()
    val browsing by mazzo.browsing.collectAsState()
    val options by mazzo.ownedFilters.collectAsState(emptyList())
    val friends by mazzo.friendList.collectAsState()
    Cards(mazzo, padding, owner = null, collection, browsing, mazzo::browse, options, hasFriends = friends.isNotEmpty())
}

/** The Cards of a Friend, to look at and to start a Trade, with how many of each the player has. */
@Composable
fun FriendCollectionScreen(mazzo: Mazzo, player: String, padding: PaddingValues) {
    val friends by mazzo.friendList.collectAsState()
    val friend = friends.find { it.player == player } ?: return
    val collection by remember(player) { mazzo.friendCollection(player) }.collectAsState(null)
    val browsing by mazzo.friendBrowsing.collectAsState()
    val options by remember(player) { mazzo.friendFilters(player) }.collectAsState(emptyList())
    Cards(mazzo, padding, CardsOwner(friend.player, shownName(friend.name), friend.updated, friend), collection, browsing, mazzo::browseFriend, options)
}

/** The Spares of a member of a Community who is not a Friend, to look at and to propose a Trade, with how many of each Card the player has. */
@Composable
fun MemberScreen(mazzo: Mazzo, player: String, padding: PaddingValues) {
    val communities by mazzo.communities.collectAsState()
    val member = communities?.communities.orEmpty().flatMap { it.members }.find { it.player == player } ?: return
    val updated = remember(player) { mazzo.sparesUpdated(player) }.collectAsState(null).value ?: return
    val spares by remember(player) { mazzo.memberSpares(player) }.collectAsState(null)
    val browsing by mazzo.friendBrowsing.collectAsState()
    val options by remember(player) { mazzo.memberFilters(player) }.collectAsState(emptyList())
    Cards(mazzo, padding, CardsOwner(player, shownName(member.name), updated, friend = null), spares, browsing, mazzo::browseFriend, options)
}

/** Another player whose cards show, as they were on the day of [updated]. Without a [friend], they are the Spares of a member. */
private data class CardsOwner(val player: String, val name: String, val updated: Long, val friend: Friend?)

/**
 * A [collection] as rows that open to each Printing or as a grid with every Printing. That of the player, without an
 * [owner], can be corrected.
 */
@Composable
private fun Cards(
    mazzo: Mazzo,
    padding: PaddingValues,
    owner: CardsOwner?,
    collection: List<OwnedCard>?,
    browsing: Browsing,
    onBrowse: (Browsing) -> Unit,
    options: List<FilterOption>,
    /** Whether the player can ask to see what their Friends have too. */
    hasFriends: Boolean = false,
) {
    val friend = owner?.friend
    // Kept here too, because a field that waits for the app to answer can lose letters.
    var text by remember { mutableStateOf(browsing.text) }
    var isGrid by rememberSaveable { mutableStateOf(false) }
    var opened by rememberSaveable { mutableStateOf(emptyList<String>()) }
    var inSheet by rememberSaveable { mutableStateOf<String?>(null) }
    var addingTo by rememberSaveable { mutableStateOf<String?>(null) }
    var isFiltering by rememberSaveable { mutableStateOf(false) }
    var isEnding by rememberSaveable { mutableStateOf(false) }
    var isBlocking by rememberSaveable { mutableStateOf(false) }
    var isReporting by rememberSaveable { mutableStateOf(false) }
    var isRequesting by rememberSaveable { mutableStateOf(false) }
    val friendActions = rememberFriendActions(mazzo)
    val gridState = rememberLazyGridState()
    val account by mazzo.account.collectAsState()
    val syncState by mazzo.syncState.collectAsState()
    // Never in the cards of another player.
    val chosen by mazzo.chosenToKeep.collectAsState()
    val value by mazzo.collectionValue.collectAsState()
    val hasKept by mazzo.hasKept.collectAsState(false)
    val lacksValues by mazzo.lacksValues.collectAsState(false)
    val recentValues by mazzo.recentValues.collectAsState()
    // Money shows only on the player's own cards, and only while they go by it.
    val values = recentValues.takeIf { owner == null && browsing.order.isByValue }

    fun browse(change: Browsing) {
        onBrowse(change)
        gridState.requestScrollToItem(0)
    }

    val suggested = options.suggested(text, browsing)

    val updated = owner?.let { stringResource(Res.string.updated_on, dateText(it.updated, stringResource(Res.string.language))) }
    Column(Modifier.padding(top = padding.calculateTopPadding())) {
        if (owner != null && updated != null) {
            BackRow(
                mazzo::goBack,
                listOfNotNull(
                    (stringResource(Res.string.end_friendship) to { isEnding = true }).takeIf { friend != null },
                    stringResource(Res.string.report) to { isReporting = true },
                    stringResource(Res.string.block) to { isBlocking = true },
                ),
                owner.name,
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
                    if (owner == null) {
                        NoticeCard(mazzo)
                        NewsStrip(mazzo)
                    }
                    PageTitle(owner?.name ?: stringResource(Res.string.collection)) {
                        if (owner != null) Avatar(owner.player, 64.dp, isMoving = true)
                    }
                    if (owner == null) OnTheWayLine(mazzo)
                    if (updated != null) SecondaryText(updated)
                    if (owner != null && friend == null) MemberRequest(mazzo, owner) { isRequesting = true }
                }
                // There is nothing to search yet.
                if (owner == null && collection?.isEmpty() == true && browsing == Browsing()) {
                    fullWidth {
                        SyncNotice(syncState)
                        SecondaryText(stringResource(Res.string.collection_is_empty))
                        MainButton(stringResource(Res.string.add_cards), mainButtonPlace, isEnabled = true, onClick = mazzo::startAdding)
                        // The only way to the Kept Printings without Copies, to remove their mark.
                        if (hasKept) {
                            Column(Modifier.padding(horizontal = 20.dp)) {
                                RowButton(stringResource(Res.string.filter_and_sort)) { isFiltering = true }
                            }
                        }
                    }
                    return@LazyVerticalGrid
                }
                // Stays at the top, over the rows.
                stickyHeader {
                    Surface(Modifier.overGridMargin(), color = MaterialTheme.colorScheme.background) {
                        Column {
                            SearchField(text, onQuery = {
                                text = it
                                browse(browsing.copy(text = it))
                            })
                            ChosenFilters(browsing, ::browse, onMore = { isFiltering = true })
                            // Here, so that the player can go on searching and scrolling and still have them at hand.
                            chosen?.let { ChosenActions(mazzo, it.size) }
                        }
                    }
                }
                fullWidth {
                    Suggestions(suggested) {
                        text = ""
                        browse(browsing.choose(it))
                    }
                    FlowRow(
                        Modifier.padding(horizontal = 20.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        RowButton(
                            if (browsing.filters == 0) stringResource(Res.string.filter_and_sort)
                            else stringResource(Res.string.filters_on, browsing.filters),
                        ) { isFiltering = true }
                        if (chosen == null) {
                            RowButton(stringResource(if (isGrid) Res.string.see_as_list else Res.string.see_as_grid)) {
                                isGrid = !isGrid
                            }
                            if (isGrid && owner == null) {
                                RowButton(stringResource(Res.string.choose_several), onClick = mazzo::startChoosingToKeep)
                            }
                        }
                    }
                    FriendsProblem(friendActions, syncState)
                    SyncNotice(syncState)
                    if (lacksValues && browsing.order.isByValue) SecondaryText(stringResource(Res.string.prices_need_connection))
                    // Cardmarket allows its prices only where the player is told where they are from.
                    if (values != null && !collection.isNullOrEmpty()) SecondaryText(stringResource(Res.string.cardmarket_average))
                    collection?.let { cards ->
                        val quantity = cards.sumOf { it.copies }
                        val copies =
                            if (owner != null && friend == null) pluralStringResource(Res.plurals.spares_offered, quantity, quantity)
                            else stringResource(Res.string.copies, quantity)
                        val worth = value
                        when {
                            cards.isEmpty() && browsing != Browsing() ->
                                if (suggested.isEmpty()) SecondaryText(stringResource(Res.string.no_cards_found))
                            owner != null || worth == null -> SecondaryText(copies)
                            else -> CopiesAndValue(copies, worth)
                        }
                        if (browsing.withFriends && cards.isNotEmpty()) {
                            FriendsText(
                                stringResource(Res.string.from_your_friends, cards.sumOf { it.friendCopies }),
                                Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                                MaterialTheme.typography.bodyLarge,
                            )
                        }
                    }
                }
                if (isGrid) {
                    val pictures = collection.orEmpty().flatMap { row -> row.copiesByPrinting.map { row.card to it } }
                    items(pictures, key = { (_, copies) -> copies.printing.key }) { (card, copies) ->
                        GridPrinting(
                            CardPrinting(card, copies.printing),
                            copies,
                            quantity = quantityText(copies, isMost = owner != null && friend == null),
                            isChosen = chosen?.let { copies.printing.identity in it },
                            mazzo::enlarge,
                            onOpen = { inSheet = card.number },
                            onChoose = { mazzo.chooseToKeep(copies.printing.identity) },
                            worth = values?.oneCopyText(card, copies),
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
                            worth = values?.ofRow(row, browsing),
                        )
                        AnimatedVisibility(
                            isOpen,
                            enter = expandVertically(tween(200, easing = StrongEaseOut), expandFrom = Alignment.Top) + fadeIn(tween(150)),
                            exit = shrinkVertically(tween(150, easing = StrongEaseOut), shrinkTowards = Alignment.Top) + fadeOut(tween(100)),
                        ) {
                            OwnedPrintings(row, mazzo, owner, values, onAddAnother = { addingTo = number })
                        }
                    }
                }
            }
        }
    }
    collection?.find { it.card.number == inSheet }?.let { row ->
        OwnedCardSheet(row, mazzo, owner, values, values?.ofRow(row, browsing), onAddAnother = { addingTo = row.card.number }, onClose = { inSheet = null })
    }
    collection?.find { it.card.number == addingTo }?.let { row ->
        OtherPrintingPicker(row, mazzo, onClose = { addingTo = null })
    }
    if (isEnding && friend != null) {
        Question(
            title = stringResource(Res.string.end_friendship_title, shownName(friend.name)),
            text = stringResource(Res.string.end_friendship_explained),
            onCancel = { isEnding = false },
        ) {
            DialogButton(stringResource(Res.string.end_friendship), isDestructive = true) {
                isEnding = false
                friendActions.run { mazzo.endFriendship(friend) }
            }
        }
    }
    if (isBlocking && owner != null) BlockQuestion(mazzo, OtherPlayer(owner.player, owner.name), onClose = { isBlocking = false })
    if (isReporting && owner != null) ReportDialog(mazzo, OtherPlayer(owner.player, owner.name), onClose = { isReporting = false })
    if (isRequesting && owner != null) RequestMemberQuestion(mazzo, OtherPlayer(owner.player, owner.name), onClose = { isRequesting = false })
    if (isFiltering) BrowsingSheet(browsing, ::browse, options, isOfAnother = owner != null, hasFriends, onClose = { isFiltering = false })
}

/** How many cards are on the way, which leads to their list. Nothing without any. */
@Composable
private fun OnTheWayLine(mazzo: Mazzo) {
    val cards by mazzo.onTheWay.collectAsState()
    val quantity = cards.sumOf { it.copies }
    if (quantity == 0) return
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button) { mazzo.open(OpenOnTheWay) }
            .heightIn(min = 48.dp).padding(horizontal = 20.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(pluralStringResource(Res.plurals.cards_on_the_way, quantity, quantity), Modifier.weight(1f))
        Icon(MazzoIcons.Next.outline, contentDescription = null, Modifier.sizeWithText())
    }
}

/** A button to ask a [member] to be Friends, or that the player already did. */
@Composable
private fun MemberRequest(mazzo: Mazzo, member: CardsOwner, onRequest: () -> Unit) {
    val friends by mazzo.friends.collectAsState()
    if (friends?.sent.orEmpty().any { it.player == member.player }) {
        SecondaryText(stringResource(Res.string.already_asked, member.name))
    } else {
        Column(Modifier.padding(horizontal = 20.dp)) { RowButton(stringResource(Res.string.send_friend_request), onRequest) }
    }
}

/** Asks before sending a Friend request to a [member], and says it if it did not work. */
@Composable
private fun RequestMemberQuestion(mazzo: Mazzo, member: OtherPlayer, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    val syncState by mazzo.syncState.collectAsState()
    var isBusy by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<RequestResult?>(null) }
    Question(
        title = stringResource(Res.string.ask_title, member.name),
        onCancel = onClose,
        content = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                when (result) {
                    null, RequestResult.Done -> {}
                    RequestResult.Nobody -> Problem(stringResource(Res.string.not_a_member_any_more, member.name))
                    RequestResult.TooManyTries, RequestResult.Failed ->
                        Problem(stringResource(if (syncState == SyncState.Expired) Res.string.account_expired else Res.string.friends_failed))
                }
                Text(stringResource(Res.string.ask_explained))
            }
        },
    ) {
        DialogButton(stringResource(Res.string.send_request), isEnabled = !isBusy) {
            isBusy = true
            scope.launch {
                result = mazzo.requestFriend(member)
                isBusy = false
                if (result == RequestResult.Done) onClose()
            }
        }
    }
}

/** How many [copies] there are of a Printing or, if [isMost], at most how many of those that a member offers can be of it. */
@Composable
private fun quantityText(copies: PrintingCopies, isMost: Boolean) =
    if (isMost) stringResource(Res.string.up_to, copies.quantity) else "${copies.quantity}"

/** What the Friends have, in their colour. */
@Composable
private fun FriendsText(text: String, modifier: Modifier = Modifier, style: TextStyle = MaterialTheme.typography.bodyMedium) =
    Text(text, modifier, MaterialTheme.colorScheme.secondary, fontWeight = FontWeight.Medium, style = style)

/** For the picture of what the player does not have. */
private fun Modifier.fadedIf(isFaded: Boolean) = if (isFaded) alpha(0.45f) else this

/** For the number of what the player does not have. */
@Composable
private fun numberColour(isFaded: Boolean) = if (isFaded) MaterialTheme.colorScheme.onSurfaceVariant else Color.Unspecified

/** As many Friends as a row names. */
private const val NAMED_FRIENDS = 3

/** How many [copies] show and what they roughly sell for, which a tap explains. */
@Composable
private fun CopiesAndValue(copies: String, value: CollectionValue) {
    var isExplaining by rememberSaveable { mutableStateOf(false) }
    val amount = roughEuros(value.cents)
    val worth = when {
        value.areSpares ->
            stringResource(Res.string.spares_value, stringResource(if (value.isAtLeast) Res.string.price_from else Res.string.about_cost, amount))
        else -> stringResource(if (value.isAtLeast) Res.string.value_from else Res.string.buy_total, amount)
    }
    Row(
        Modifier.fillMaxWidth()
            .clickable(onClickLabel = stringResource(Res.string.explain_value), role = Role.Button) { isExplaining = true }
            .heightIn(min = 48.dp).padding(horizontal = 20.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            stringResource(Res.string.copies_and_value, copies, worth),
            Modifier.weight(1f, fill = false),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyLarge,
        )
        Icon(MazzoIcons.Info.outline, contentDescription = null, Modifier.sizeWithText(20), tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (isExplaining) ValueDialog(value, onClose = { isExplaining = false })
}

@Composable
private fun ValueDialog(value: CollectionValue, onClose: () -> Unit) = AlertDialog(
    onDismissRequest = onClose,
    title = { Text(stringResource(Res.string.value_title)) },
    text = {
        Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
            Text(stringResource(Res.string.value_source, dateText(value.time, stringResource(Res.string.language))))
            Text(stringResource(Res.string.value_fees))
            if (value.areSpares) Text(stringResource(Res.string.value_spares))
            if (value.estimated > 0) Text(stringResource(Res.string.value_estimated, value.estimated))
            if (value.unknown > 0) Text(stringResource(Res.string.value_unknown, value.unknown))
        }
    },
    confirmButton = { DialogButton(stringResource(Res.string.close), onClick = onClose) },
)

/** What to do with as many Printings as the player has [chosen] in the grid. */
@Composable
private fun ChosenActions(mazzo: Mazzo, chosen: Int) {
    SecondaryText(stringResource(Res.string.chosen, chosen))
    FlowRow(Modifier.padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        RowButton(stringResource(Res.string.keep), { mazzo.keepChosen(true) }.takeIf { chosen > 0 })
        RowButton(stringResource(Res.string.stop_keeping), { mazzo.keepChosen(false) }.takeIf { chosen > 0 })
        RowButton(stringResource(Res.string.cancel), onClick = mazzo::stopChoosingToKeep)
    }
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
            Icon(MazzoIcons.Friends.outline, contentDescription = null, Modifier.sizeWithText())
            Column(Modifier.weight(1f)) {
                NewsLine(stringResource(Res.string.new_requests), news.newRequests)
                NewsLine(stringResource(Res.string.accepted_requests), news.accepted)
                NewsLine(stringResource(Res.string.new_trades), news.newTrades)
            }
            Icon(MazzoIcons.Next.outline, contentDescription = null, Modifier.sizeWithText())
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
    /** What the Copies that count sell for, under how many there are. */
    worth: RowValue? = null,
) {
    CardRow(
        name = row.card.name,
        details = "${row.card.number} · ${pluralStringResource(Res.plurals.versions, row.printings, row.printings)}",
        picture = CardPrinting(row.card, row.copiesByPrinting.first().printing),
        pictureModifier = Modifier.fadedIf(row.isOnlyOfFriends),
        onEnlarge = onEnlarge,
        onClickLabel = onClickLabel,
        onClick = onClick,
        below = {
            row.playerCopies?.let {
                SmallText(stringResource(Res.string.you_have, it))
            }
            val friends = row.friends
            if (friends.isNotEmpty()) {
                val named = friends.take(NAMED_FRIENDS)
                    .map { (friend, copies) -> stringResource(Res.string.friend_copies, shownName(friend.name), copies) }.joinToString(" · ")
                val others = friends.size - NAMED_FRIENDS
                FriendsText(if (others > 0) "$named ${stringResource(Res.string.and_more, others)}" else named)
            }
        },
    ) {
        Column(horizontalAlignment = Alignment.End) {
            RowNumber(row.total, color = numberColour(row.isOnlyOfFriends))
            worth?.let { SmallText(valueText(it.cents, it.isAtLeast)) }
        }
    }
}

/** What sells for [cents], or more if [isAtLeast]. */
@Composable
private fun valueText(cents: Long?, isAtLeast: Boolean): String {
    if (cents == null) return stringResource(Res.string.no_price)
    val amount = euros(cents.toInt())
    return if (isAtLeast) stringResource(Res.string.value_from, amount) else amount
}

/** What one Copy of a Printing sells for. Nothing for one that only Friends have. */
@Composable
private fun Values.oneCopyText(card: Card, copies: PrintingCopies): String? {
    if (copies.isOnlyOfFriends) return null
    val value = of(card, copies)
    val text = valueText(value.cents?.toLong(), isAtLeast = !value.isOwn)
    return if (value.cents == null) text else stringResource(Res.string.value_each, text)
}

/** Each Printing of a Card in the Collection, to correct in place or, if it is that of an [owner], to trade. */
@Composable
private fun OwnedPrintings(row: OwnedCard, mazzo: Mazzo, owner: CardsOwner?, values: Values?, onAddAnother: () -> Unit) {
    val friend = owner?.friend
    val onTheWay by mazzo.onTheWay.collectAsState()
    // Of the whole Card, because the player may not own that Printing yet.
    val coming = if (owner == null) onTheWay.find { it.card.number == row.card.number }?.copies ?: 0 else 0
    // Each row is indented and not the whole, so that the lines go across.
    val indent = Modifier.padding(start = 20.dp)
    val canAddAnother = owner == null && row.otherPrintings.isNotEmpty()
    Column {
        if (coming > 0) Column(indent) { SecondaryText(stringResource(Res.string.number_on_the_way, coming)) }
        row.copiesByPrinting.forEach { copies ->
            CardRow(
                name = printingName(copies.printing, withProduct = false),
                details = copies.printing.shownDetails,
                modifier = indent,
                picture = CardPrinting(row.card, copies.printing),
                pictureModifier = Modifier.fadedIf(copies.isOnlyOfFriends),
                onEnlarge = mazzo::enlarge,
                below = {
                    values?.oneCopyText(row.card, copies)?.let { SmallText(it) }
                    if (friend != null) {
                        if (copies.isKept) SmallText(stringResource(Res.string.kept))
                        ButtonLine {
                            if (!copies.isKept) {
                                RowButton(stringResource(Res.string.propose_trade)) {
                                    mazzo.startTrade(friend, copies.printing, isProposed = true)
                                }
                            }
                            RowButton(stringResource(Res.string.record_trade)) { mazzo.startTrade(friend, copies.printing) }
                        }
                    } else if (owner != null) {
                        ButtonLine {
                            RowButton(stringResource(Res.string.propose_trade)) {
                                mazzo.startTrade(OtherPlayer(owner.player, owner.name), copies.printing)
                            }
                        }
                    } else if (!copies.isOnlyOfFriends) {
                        ButtonLine {
                            ChoiceChip(stringResource(if (copies.isKept) Res.string.kept else Res.string.keep), copies.isKept) {
                                mazzo.keep(setOf(copies.printing.identity), !copies.isKept)
                            }
                            if (copies.isJustRemoved) RowButton(stringResource(Res.string.undo)) { mazzo.undoRemoving(copies) }
                        }
                    }
                },
            ) {
                if (owner != null) {
                    RowNumber(quantityText(copies, isMost = friend == null))
                } else {
                    Stepper(
                        "${row.card.name}, ${copies.printing.idAndDetails}",
                        copies.quantity,
                        onLess = { mazzo.removeOne(copies) }.takeIf { copies.quantity > 0 },
                        onMore = { mazzo.addOne(copies) },
                    )
                }
            }
            copies.friends.forEach { Column(indent) { FriendWithPrinting(row.card, copies.printing, it, mazzo) } }
        }
        if (canAddAnother) {
            Column(Modifier.padding(start = 40.dp, top = 4.dp, end = 20.dp, bottom = 4.dp)) {
                RowButton(stringResource(Res.string.add_version), onAddAnother)
            }
        }
        // The last CardRow has its own line, unless something comes after it.
        if (canAddAnother || row.copiesByPrinting.lastOrNull()?.friends?.isNotEmpty() == true) HorizontalDivider()
    }
}

/** A Friend who has a [printing] of a [card], to open their Collection or to propose a Trade to them. */
@Composable
private fun FriendWithPrinting(card: Card, printing: Printing, copies: CopiesOfFriend, mazzo: Mazzo) {
    val friend = copies.friend
    val proposing = stringResource(Res.string.propose_trade_to, shownName(friend.name))
    // With large text, the number and the button go below the name.
    FlowRow(Modifier.fillMaxWidth().padding(horizontal = 20.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        Row(
            Modifier.clickable(
                onClickLabel = stringResource(Res.string.open_collection_of, shownName(friend.name)),
                role = Role.Button,
            ) { mazzo.openFriend(friend, card) }.heightIn(min = 48.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Avatar(friend.player, 32.dp)
            Text(shownName(friend.name), textDecoration = TextDecoration.Underline)
        }
        Row(
            Modifier.heightIn(min = 48.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val quantity = stringResource(Res.string.friend_copies, shownName(friend.name), copies.quantity)
            RowNumber("${copies.quantity}", Modifier.semantics { contentDescription = quantity }, MaterialTheme.colorScheme.secondary)
            if (copies.isKept) {
                SmallText(stringResource(Res.string.kept))
            } else {
                RowButton(stringResource(Res.string.propose), Modifier.semantics { contentDescription = proposing }) {
                    mazzo.startTrade(friend, printing, isProposed = true)
                }
            }
        }
    }
}

/** The Printings of a Card opened from the grid. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun OwnedCardSheet(
    row: OwnedCard,
    mazzo: Mazzo,
    owner: CardsOwner?,
    values: Values?,
    worth: RowValue?,
    onAddAnother: () -> Unit,
    onClose: () -> Unit,
) {
    ModalBottomSheet(onClose) {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            OwnedCardRow(row, mazzo::enlarge, worth = worth)
            OwnedPrintings(row, mazzo, owner, values, onAddAnother)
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
                    name = printingName(printing, withProduct = false),
                    details = printing.shownDetails,
                    picture = CardPrinting(row.card, printing),
                    onEnlarge = mazzo::enlarge,
                    onClick = { choose { mazzo.addPrinting(printing) } },
                ) {}
            }
        }
    }
}

/**
 * A Printing in the grid. Its picture opens it large and the [quantity] below opens every one of its Card. While the player
 * chooses several, all of it is a single box to tick, which [isChosen] or not. Otherwise that is null. One that only Friends
 * have cannot be ticked.
 */
@Composable
private fun GridPrinting(
    picture: CardPrinting,
    copies: PrintingCopies,
    quantity: String,
    isChosen: Boolean?,
    onEnlarge: (Printing) -> Unit,
    onOpen: () -> Unit,
    onChoose: () -> Unit,
    /** What one Copy sells for, if it shows. */
    worth: String?,
) {
    // A number alone would not say of what.
    val spoken = if (quantity == "${copies.quantity}") stringResource(Res.string.copies, copies.quantity) else quantity
    val label = listOfNotNull(spoken, stringResource(Res.string.kept).takeIf { copies.isKept })
        .joinToString(", ")
    val choosing =
        if (isChosen == null) Modifier
        else Modifier.toggleable(isChosen, enabled = !copies.isOnlyOfFriends, role = Role.Checkbox) { onChoose() }
    val opening =
        if (isChosen == null) Modifier.clickable(onClickLabel = stringResource(Res.string.show_versions), onClick = onOpen) else Modifier
    Column(choosing.padding(4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box {
            CardPicture(
                picture,
                Modifier.fillMaxWidth().fadedIf(copies.isOnlyOfFriends),
                onClick = { onEnlarge(picture.printing) }.takeIf { isChosen == null },
            )
            if (copies.isKept) CornerMark(MazzoIcons.Kept.filled, Modifier.align(Alignment.TopEnd))
            if (isChosen != null && !copies.isOnlyOfFriends) {
                CornerMark(MazzoIcons.Check.outline.takeIf { isChosen }, Modifier.align(Alignment.TopStart))
            }
        }
        Box(
            Modifier.fillMaxWidth().then(opening).heightIn(min = 48.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally)) {
                    RowNumber(quantity, Modifier.semantics { contentDescription = label }, numberColour(copies.isOnlyOfFriends))
                    if (copies.friends.isNotEmpty()) {
                        val ofFriends = stringResource(Res.string.from_your_friends, copies.friendCopies)
                        FriendsText(
                            "+${copies.friendCopies}",
                            Modifier.align(Alignment.CenterVertically).semantics { contentDescription = ofFriends },
                            MaterialTheme.typography.titleMedium,
                        )
                    }
                }
                worth?.let {
                    Text(
                        it,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        }
    }
}

/** A small [icon] over a corner of a picture, or an empty circle. What it means is said elsewhere to screen readers. */
@Composable
private fun CornerMark(icon: ImageVector?, modifier: Modifier) {
    Surface(
        modifier.padding(4.dp).size(28.dp).border(1.dp, MaterialTheme.colorScheme.onSurface, CircleShape),
        shape = CircleShape,
        color = MaterialTheme.colorScheme.background,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        if (icon != null) Icon(icon, contentDescription = null, Modifier.padding(5.dp))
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
    Order.MostValuable to Res.string.by_most_value,
    Order.LeastValuable to Res.string.by_least_value,
)

private val friendPlaysetFilterNames = mapOf(PlaysetFilter.Incomplete to Res.string.you_still_need)

private val playsetFilterNames = mapOf(
    PlaysetFilter.Incomplete to Res.string.playset_incomplete,
    PlaysetFilter.Exceeded to Res.string.more_than_a_playset,
)

/** Every order and filter. A tap applies at once to the list behind. */
@Composable
private fun BrowsingSheet(
    browsing: Browsing,
    browse: (Browsing) -> Unit,
    options: List<FilterOption>,
    isOfAnother: Boolean,
    hasFriends: Boolean,
    onClose: () -> Unit,
) {
    val playsetNames = if (isOfAnother) friendPlaysetFilterNames else playsetFilterNames
    FilterPanel(browsing, browse, options, onClose) { traitAndSetRows ->
        // Nothing of another player goes by Value.
        val orders = orderNames.keys.filter { !isOfAnother || !it.isByValue }
        Choices(Res.string.sort_by, orders, setOf(browsing.order), { stringResource(orderNames.getValue(it)) }) {
            browse(browsing.copy(order = it))
        }
        traitAndSetRows()
        if (hasFriends) {
            Choices(Res.string.friends, listOf(true), setOf(browsing.withFriends), { stringResource(Res.string.with_friends_cards) }) {
                browse(browsing.copy(withFriends = !browsing.withFriends))
            }
        }
        ColourAndTypeChoices(browsing, browse)
        Choices(
            Res.string.playset,
            playsetNames.keys,
            setOfNotNull(browsing.playset),
            { stringResource(playsetNames.getValue(it)) },
        ) {
            browse(browsing.copy(playset = it.takeIf { it != browsing.playset }))
        }
        if (!isOfAnother) {
            Choices(Res.string.version, listOf(true), setOf(browsing.isKept), { stringResource(Res.string.kept) }) {
                browse(browsing.copy(isKept = !browsing.isKept))
            }
        }
        if (browsing.filters > 0) {
            RowButton(stringResource(Res.string.clear_filters)) {
                browse(Browsing(text = browsing.text, order = browsing.order))
            }
        }
    }
}

@Composable
fun ColourAndTypeChoices(browsing: Browsing, browse: (Browsing) -> Unit) {
    ColourChoices(browsing.colours) { browse(browsing.copy(colours = it)) }
    Choices(Res.string.card_type, cardTypes, browsing.types, { it }) {
        browse(browsing.copy(types = browsing.types.toggle(it)))
    }
}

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
        modifier = apartWhenTall,
        label = { ChipLabel(name) },
        leadingIcon = if (isChosen) {
            { Icon(MazzoIcons.Check.outline, contentDescription = null, Modifier.sizeWithText(18)) }
        } else null,
        colors = FilterChipDefaults.filterChipColors(
            labelColor = text,
            selectedContainerColor = text.copy(alpha = 0.12f),
            selectedLabelColor = text,
            selectedLeadingIconColor = text,
        ),
    )
}
