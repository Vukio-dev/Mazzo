package com.vukio.mazzo

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import com.vukio.mazzo.resources.Res
import com.vukio.mazzo.resources.accept
import com.vukio.mazzo.resources.accept_proposed_explained
import com.vukio.mazzo.resources.accept_trade_explained
import com.vukio.mazzo.resources.accept_trade_title
import com.vukio.mazzo.resources.accept_undo_explained
import com.vukio.mazzo.resources.account_expired
import com.vukio.mazzo.resources.add_cards
import com.vukio.mazzo.resources.agree_trade_explained
import com.vukio.mazzo.resources.agree_trade_title
import com.vukio.mazzo.resources.agreed
import com.vukio.mazzo.resources.ask_undo
import com.vukio.mazzo.resources.ask_undo_changed
import com.vukio.mazzo.resources.ask_undo_explained
import com.vukio.mazzo.resources.block
import com.vukio.mazzo.resources.cancel
import com.vukio.mazzo.resources.cancel_trade
import com.vukio.mazzo.resources.cancel_trade_changed
import com.vukio.mazzo.resources.cancel_trade_explained
import com.vukio.mazzo.resources.cancel_trade_title
import com.vukio.mazzo.resources.change
import com.vukio.mazzo.resources.change_too_late
import com.vukio.mazzo.resources.checking_trade
import com.vukio.mazzo.resources.close
import com.vukio.mazzo.resources.collection_had
import com.vukio.mazzo.resources.copies
import com.vukio.mazzo.resources.copies_added
import com.vukio.mazzo.resources.copies_before
import com.vukio.mazzo.resources.copies_left_out
import com.vukio.mazzo.resources.decline
import com.vukio.mazzo.resources.decline_trade_explained
import com.vukio.mazzo.resources.decline_trade_title
import com.vukio.mazzo.resources.decline_undo_explained
import com.vukio.mazzo.resources.decline_undo_title
import com.vukio.mazzo.resources.declined_by
import com.vukio.mazzo.resources.delete
import com.vukio.mazzo.resources.delete_declined_explained
import com.vukio.mazzo.resources.delete_trade_explained
import com.vukio.mazzo.resources.delete_trade_title
import com.vukio.mazzo.resources.delete_undone_explained
import com.vukio.mazzo.resources.discard
import com.vukio.mazzo.resources.discard_trade_title
import com.vukio.mazzo.resources.done
import com.vukio.mazzo.resources.friend_has_to_update
import com.vukio.mazzo.resources.friend_keeps_now
import com.vukio.mazzo.resources.friend_lacks_copies
import com.vukio.mazzo.resources.friend_uses_in_deck
import com.vukio.mazzo.resources.friends_turn
import com.vukio.mazzo.resources.giver_has_fewer
import com.vukio.mazzo.resources.giver_has_only
import com.vukio.mazzo.resources.go_on_anyway
import com.vukio.mazzo.resources.language
import com.vukio.mazzo.resources.no_cards_found
import com.vukio.mazzo.resources.no_trades
import com.vukio.mazzo.resources.not_sent
import com.vukio.mazzo.resources.only_can_be_given
import com.vukio.mazzo.resources.players_turn
import com.vukio.mazzo.resources.propose_already_asked
import com.vukio.mazzo.resources.propose_not_friends
import com.vukio.mazzo.resources.propose_too_many
import com.vukio.mazzo.resources.propose_unavailable
import com.vukio.mazzo.resources.propose_trade
import com.vukio.mazzo.resources.proposed_by
import com.vukio.mazzo.resources.proposed_by_you
import com.vukio.mazzo.resources.record_trade
import com.vukio.mazzo.resources.recorded_by
import com.vukio.mazzo.resources.recorded_by_you
import com.vukio.mazzo.resources.report
import com.vukio.mazzo.resources.send_change
import com.vukio.mazzo.resources.shared_communities
import com.vukio.mazzo.resources.sounds_good
import com.vukio.mazzo.resources.trade_agreed
import com.vukio.mazzo.resources.trade_cancelled_explained
import com.vukio.mazzo.resources.trade_cancelled_title
import com.vukio.mazzo.resources.trade_changed_explained
import com.vukio.mazzo.resources.trade_changed_title
import com.vukio.mazzo.resources.trade_history
import com.vukio.mazzo.resources.trade_may_be_duplicate
import com.vukio.mazzo.resources.trade_needs_connection
import com.vukio.mazzo.resources.trade_rejected_explained
import com.vukio.mazzo.resources.trade_rejected_title
import com.vukio.mazzo.resources.trade_waits_for
import com.vukio.mazzo.resources.trade_waits_for_you
import com.vukio.mazzo.resources.trade_with
import com.vukio.mazzo.resources.undo_asked_by
import com.vukio.mazzo.resources.undo_declined_by
import com.vukio.mazzo.resources.undo_rejected_explained
import com.vukio.mazzo.resources.undo_rejected_title
import com.vukio.mazzo.resources.undo_trade_title
import com.vukio.mazzo.resources.undo_waits_for
import com.vukio.mazzo.resources.undone_by
import com.vukio.mazzo.resources.undone_by_you
import com.vukio.mazzo.resources.up_to
import com.vukio.mazzo.resources.which_friend
import com.vukio.mazzo.resources.withdraw_undo
import com.vukio.mazzo.resources.withdraw_undo_changed
import com.vukio.mazzo.resources.withdraw_undo_explained
import com.vukio.mazzo.resources.withdraw_undo_title
import com.vukio.mazzo.resources.you_gave
import com.vukio.mazzo.resources.you_give
import com.vukio.mazzo.resources.you_got
import com.vukio.mazzo.resources.you_keep_now
import com.vukio.mazzo.resources.you_lack_copies
import com.vukio.mazzo.resources.you_receive
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/** Fills in a Trade with that [friend], to record it, to propose it or to change it: what each one gives, and a search to put more in either side. */
@Composable
fun TradeScreen(mazzo: Mazzo, friend: String, padding: PaddingValues) {
    // While this one leaves, the next one may be there already.
    val draft = mazzo.tradeDraft.collectAsState().value?.takeIf { it.other.player == friend } ?: return
    /** The side that the search is for, or null while it is closed. */
    var isAddingToGiven by rememberSaveable { mutableStateOf<Boolean?>(null) }
    val scope = rememberCoroutineScope()
    val isSending by mazzo.isSending.collectAsState()
    val problem by mazzo.sendProblem.collectAsState()
    var isAskingToDiscard by rememberSaveable { mutableStateOf(false) }
    val leave = { if (draft.isWorthAsking) isAskingToDiscard = true else mazzo.goBack() }
    NavigationBackHandler(
        state = rememberNavigationEventState(NavigationEventInfo.None),
        isBackEnabled = isAddingToGiven != null || draft.isWorthAsking,
        onBackCompleted = { if (isAddingToGiven != null) isAddingToGiven = null else leave() },
    )
    if (isAskingToDiscard) {
        Question(stringResource(Res.string.discard_trade_title), onCancel = { isAskingToDiscard = false }, content = {}) {
            DialogButton(stringResource(Res.string.discard), isDestructive = true) {
                isAskingToDiscard = false
                mazzo.goBack()
            }
        }
    }

    Column(Modifier.fillMaxSize().padding(padding)) {
        val side = isAddingToGiven
        if (side != null) {
            TradeSearch(mazzo, draft, isGiven = side, Modifier.weight(1f)) { isAddingToGiven = null }
            MainButton(stringResource(Res.string.done), mainButtonPlace, isEnabled = true) { isAddingToGiven = null }
            return@Column
        }
        CloseRow(stringResource(Res.string.trade_with, shownName(draft.other.name)), leave) { Avatar(draft.other.player) }
        LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
            for (isGiven in listOf(true, false)) {
                item {
                    SectionTitle(stringResource(if (isGiven) Res.string.you_give else Res.string.you_receive))
                    Column(Modifier.padding(horizontal = 20.dp)) {
                        RowButton(stringResource(Res.string.add_cards), { isAddingToGiven = isGiven }.takeUnless { isSending })
                    }
                }
                items(if (isGiven) draft.given else draft.received, key = { "$isGiven ${it.printing.key}" }) {
                    DraftRow(it, isGiven, draft, mazzo, isEnabled = !isSending)
                }
            }
        }
        if (!draft.isProposed && draft.changing == null) {
            MainButton(stringResource(Res.string.record_trade), mainButtonPlace, isEnabled = draft.canBeSent, onClick = mazzo::recordTrade)
            return@Column
        }
        problem?.let { ProposeProblem(it, draft.other, mazzo) }
        val send = if (draft.changing == null) Res.string.propose_trade else Res.string.send_change
        MainButton(stringResource(send), mainButtonPlace, isEnabled = draft.canBeSent && !isSending) {
            scope.launch { mazzo.proposeTrade() }
        }
    }
}

@Composable
private fun ProposeProblem(problem: ProposeResult, friend: OtherPlayer, mazzo: Mazzo) {
    val syncState by mazzo.syncState.collectAsState()
    val text = when (problem) {
        ProposeResult.Done -> return
        ProposeResult.NotRelated -> Res.string.propose_not_friends
        ProposeResult.TooMany -> Res.string.propose_too_many
        ProposeResult.AlreadyAsked -> Res.string.propose_already_asked
        ProposeResult.Unavailable -> Res.string.propose_unavailable
        ProposeResult.Changed -> Res.string.change_too_late
        ProposeResult.Failed -> if (syncState == SyncState.Expired) Res.string.account_expired else Res.string.trade_needs_connection
    }
    Problem(stringResource(text, shownName(friend.name)))
}

@Composable
private fun TradeSearch(mazzo: Mazzo, draft: TradeDraft, isGiven: Boolean, modifier: Modifier, onClose: () -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    // Null until the first search ends. While typing, the last results stay until the next ones arrive.
    val results by produceState<List<TradedCopies>?>(null, query, isGiven) {
        mazzo.searchForTrade(query, isGiven).collect { value = it }
    }
    val listState = rememberLazyListState()
    Column(modifier) {
        CloseRow(stringResource(if (isGiven) Res.string.you_give else Res.string.you_receive), onClose)
        SearchField(query, onQuery = {
            query = it
            listState.requestScrollToItem(0)
        })
        LazyColumn(Modifier.fillMaxSize(), listState) {
            if (results?.isEmpty() == true) item { SecondaryText(stringResource(Res.string.no_cards_found)) }
            items(results.orEmpty(), key = { it.printing.key }) { DraftRow(it, isGiven, draft, mazzo, isInSearch = true) }
        }
    }
}

/** Copies that can be changed, with a warning if the giver has fewer or the Friend uses them in a Deck. */
@Composable
private fun DraftRow(
    copies: TradedCopies, isGiven: Boolean, draft: TradeDraft, mazzo: Mazzo, isInSearch: Boolean = false, isEnabled: Boolean = true,
) {
    TradedRow(copies, mazzo, below = {
        val shortText = when {
            !draft.allows(copies, isGiven) -> stringResource(Res.string.only_can_be_given, draft.most(copies, isGiven))
            draft.changing != null -> stringResource(Res.string.giver_has_only, copies.inCollection)
            else -> stringResource(Res.string.giver_has_fewer, copies.inCollection)
        }
        if (draft.isShort(copies, isGiven)) StateText(MazzoIcons.Warning, shortText)
        else if (isInSearch) {
            SmallText(stringResource(if (draft.isWithMember && !isGiven) Res.string.up_to else Res.string.copies, copies.inCollection))
        }
        if (!isGiven && draft.leavesDeckShort(copies)) {
            StateText(MazzoIcons.Warning, stringResource(Res.string.friend_uses_in_deck, shownName(draft.other.name)))
        }
    }) {
        Stepper(
            "${copies.card.name}, ${copies.printing.idAndDetails}",
            copies.quantity,
            onLess = { mazzo.changeTrade(isGiven, copies.printing, -1) }.takeIf { isEnabled && copies.quantity > 0 },
            onMore = { mazzo.changeTrade(isGiven, copies.printing, 1) }.takeIf { isEnabled && draft.canAdd(copies, isGiven) },
        )
    }
}

@Composable
private fun TradedRow(copies: TradedCopies, mazzo: Mazzo, below: @Composable () -> Unit, end: @Composable () -> Unit) {
    CardRow(
        name = copies.card.name,
        details = copies.printing.idAndDetails,
        picture = CardPrinting(copies.card, copies.printing),
        onEnlarge = mazzo::enlarge,
        below = below,
        end = end,
    )
}

/**
 * The button to record a Trade, those that wait for an answer by [PendingGroup] and then the rest, with the last one first in each
 * part.
 */
fun LazyListScope.tradeHistory(
    trades: List<Trade>?,
    mazzo: Mazzo,
    canRecord: Boolean,
    onRecord: () -> Unit,
    onAct: (Trade, TradeAction) -> Unit,
    onDelete: (Trade) -> Unit,
    onBlock: (OtherPlayer) -> Unit,
    onReport: (OtherPlayer) -> Unit,
) {
    item {
        MainButton(stringResource(Res.string.record_trade), mainButtonPlace, isEnabled = canRecord, onClick = onRecord)
        if (trades?.isEmpty() == true) SecondaryText(stringResource(Res.string.no_trades))
    }
    val groups = trades.orEmpty().groupBy { it.pendingGroup }
    for (group in PendingGroup.entries + null) {
        val title = when (group) {
            PendingGroup.PlayersTurn -> Res.string.players_turn
            PendingGroup.Agreed -> Res.string.agreed
            PendingGroup.FriendsTurn -> Res.string.friends_turn
            null -> Res.string.trade_history
        }
        tradeGroup(title, groups[group].orEmpty(), mazzo, onAct, onDelete, onBlock, onReport)
    }
}

private fun LazyListScope.tradeGroup(
    title: StringResource, trades: List<Trade>, mazzo: Mazzo, onAct: (Trade, TradeAction) -> Unit, onDelete: (Trade) -> Unit,
    onBlock: (OtherPlayer) -> Unit,
    onReport: (OtherPlayer) -> Unit,
) {
    if (trades.isEmpty()) return
    item(key = title.key) { MovingRow { GroupTitle(stringResource(title)) } }
    items(trades, key = { "trade ${it.id}" }) { trade ->
        MovingRow {
            SectionTitle(
                stringResource(Res.string.trade_with, shownName(trade.friendName)),
                end = {
                    val friends by mazzo.friends.collectAsState()
                    val other = OtherPlayer(trade.friend, trade.friendName)
                    val isBlocked = friends?.blocked.orEmpty().any { it.player == other.player }
                    MoreMenu(
                        shownName(trade.friendName),
                        listOfNotNull(
                            stringResource(Res.string.report) to { onReport(other) },
                            if (isBlocked) null else stringResource(Res.string.block) to { onBlock(other) },
                        ),
                    )
                },
            ) { Avatar(trade.friend) }
            Column(Modifier.padding(horizontal = 20.dp)) {
                SmallText(dateAndRecorder(trade))
                if (trade.communities.isNotEmpty()) SmallText(stringResource(Res.string.shared_communities, trade.communities.map { shownCommunity(it) }.joinToString()))
                if (trade.isAgreed) StateText(MazzoIcons.Info, stringResource(Res.string.trade_agreed))
                if (!trade.isSent) {
                    StateText(MazzoIcons.Info, stringResource(Res.string.not_sent))
                    RowButton(stringResource(Res.string.delete)) { onDelete(trade) }
                } else if (trade.waitsForPlayer) {
                    StateText(MazzoIcons.Info, stringResource(Res.string.trade_waits_for_you))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        RowButton(stringResource(Res.string.accept)) { onAct(trade, TradeAction.Accept) }
                        if (trade.allows(TradeAction.Agree)) {
                            RowButton(stringResource(Res.string.sounds_good)) { onAct(trade, TradeAction.Agree) }
                        }
                        RowButton(stringResource(Res.string.change)) { mazzo.startChange(trade) }
                        RowButton(stringResource(Res.string.decline)) { onAct(trade, TradeAction.Decline) }
                    }
                } else if (trade.state == TradeState.Pending) {
                    val text = if (trade.friendHasToUpdate) Res.string.friend_has_to_update else Res.string.trade_waits_for
                    StateText(MazzoIcons.Info, stringResource(text, shownName(trade.friendName)))
                    RowButton(stringResource(Res.string.cancel_trade)) { onAct(trade, TradeAction.Cancel) }
                } else if (trade.state == TradeState.Declined) {
                    StateText(MazzoIcons.Info, stringResource(Res.string.declined_by, shownName(trade.friendName)))
                    RowButton(stringResource(Res.string.delete)) { onAct(trade, TradeAction.Delete) }
                }
                when (trade.undo) {
                    null -> {}
                    Undo.AskedByPlayer -> {
                        StateText(MazzoIcons.Info, stringResource(Res.string.undo_waits_for, shownName(trade.friendName)))
                        RowButton(stringResource(Res.string.withdraw_undo)) { onAct(trade, TradeAction.WithdrawUndo) }
                    }
                    Undo.AskedByFriend -> {
                        StateText(MazzoIcons.Info, stringResource(Res.string.undo_asked_by, shownName(trade.friendName)))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            RowButton(stringResource(Res.string.accept)) { onAct(trade, TradeAction.AcceptUndo) }
                            RowButton(stringResource(Res.string.decline)) { onAct(trade, TradeAction.DeclineUndo) }
                        }
                    }
                    // The buttons that are not there say enough.
                    Undo.Ended -> {}
                    Undo.Declined -> StateText(MazzoIcons.Info, stringResource(Res.string.undo_declined_by, shownName(trade.friendName)))
                    Undo.ByPlayer -> StateText(MazzoIcons.Info, stringResource(Res.string.undone_by_you))
                    Undo.ByFriend -> StateText(MazzoIcons.Info, stringResource(Res.string.undone_by, shownName(trade.friendName)))
                }
                if (trade.allows(TradeAction.DeleteUndone)) RowButton(stringResource(Res.string.delete)) { onAct(trade, TradeAction.DeleteUndone) }
                if (trade.canBeUndone) RowButton(stringResource(Res.string.ask_undo)) { onAct(trade, TradeAction.AskUndo) }
            }
            HistorySide(givenTitle(trade), trade.given + trade.noLongerGiven, mazzo)
            HistorySide(receivedTitle(trade), trade.received + trade.noLongerReceived, mazzo)
        }
    }
}

/** Whether its cards changed hands, as far as Mazzo knows. */
private val Trade.hasHappened get() = !isProposed || state == TradeState.Accepted

@Composable
private fun givenTitle(trade: Trade) = stringResource(if (trade.hasHappened) Res.string.you_gave else Res.string.you_give)

@Composable
private fun receivedTitle(trade: Trade) = stringResource(if (trade.hasHappened) Res.string.you_got else Res.string.you_receive)

@Composable
private fun dateAndRecorder(trade: Trade): String {
    val by = when {
        trade.isProposed && trade.isMine -> stringResource(Res.string.proposed_by_you)
        trade.isProposed -> stringResource(Res.string.proposed_by, shownName(trade.friendName))
        trade.isMine -> stringResource(Res.string.recorded_by_you)
        else -> stringResource(Res.string.recorded_by, shownName(trade.friendName))
    }
    return "${dateText(trade.date, stringResource(Res.string.language))} · $by"
}

@Composable
private fun HistorySide(title: String, side: List<TradedCopies>, mazzo: Mazzo) {
    if (side.isEmpty()) return
    SecondaryText(title)
    side.forEach { copies ->
        val quantityLabel = stringResource(Res.string.copies, copies.quantity)
        TradedRow(copies, mazzo, below = {
            if (copies.isShort) StateText(MazzoIcons.Info, stringResource(Res.string.collection_had, copies.inCollection))
            val before = copies.before
            if (before != null && before != copies.quantity) {
                val difference = when {
                    before == 0 -> Res.string.copies_added
                    copies.quantity == 0 -> Res.string.copies_left_out
                    else -> Res.string.copies_before
                }
                StateText(MazzoIcons.Info, stringResource(difference, before))
            }
        }) {
            RowNumber("${copies.quantity}", Modifier.semantics { contentDescription = quantityLabel })
        }
    }
}

/** Asks which of the [friends] the Trade is with. */
@Composable
fun FriendPicker(friends: List<Friend>, onChoose: (Friend) -> Unit, onClose: () -> Unit) {
    ChoiceSheet(onClose) { choose ->
        LazyColumn {
            item { PageTitle(stringResource(Res.string.which_friend)) }
            items(friends, key = { it.player }) { friend ->
                CardRow(shownName(friend.name), details = null, avatar = { Avatar(friend.player) }, onClick = { choose { onChoose(friend) } }, opensScreen = true) {}
            }
        }
    }
}

/**
 * Asks before the [action] on a [trade], unless it is null, and says it if it did not work, or if a newer version took the
 * place of the one asked about.
 */
@Composable
fun AnswerTradeQuestion(
    mazzo: Mazzo, trade: Trade?, action: TradeAction, hasNewVersion: Boolean, isCancelled: Boolean, onClose: () -> Unit,
) {
    // Here and not in the question, which goes as soon as the Trade changes.
    val scope = rememberCoroutineScope()
    var isBusy by remember { mutableStateOf(false) }
    var hasFailed by remember(trade?.id, action) { mutableStateOf(false) }
    /** [AnswerResult.Changed] or [AnswerResult.Cancelled] once that has to be said. */
    var news by remember { mutableStateOf<AnswerResult?>(null) }
    fun tell(result: AnswerResult) {
        if (result == AnswerResult.Changed || result == AnswerResult.Cancelled) {
            news = result
            onClose()
        }
    }
    /** What there is to know before going on, or null until the server says it. */
    var check by remember(trade?.id, trade?.version, action) { mutableStateOf<TradeCheck?>(null) }
    var checking by remember { mutableStateOf<Job?>(null) }
    suspend fun runCheck(asked: Trade): TradeCheck {
        val found = mazzo.checkTrade(asked)
        hasFailed = found.result == AnswerResult.Failed
        tell(found.result)
        if (found.result == AnswerResult.Done) check = found
        return found
    }
    LaunchedEffect(trade?.id, trade?.version, action) {
        // Apart, because the Trade goes if it changed meanwhile, and the player has to know.
        if (trade != null && action.needsCheck) checking = scope.launch { runCheck(trade) }
    }
    LaunchedEffect(hasNewVersion) {
        if (hasNewVersion) tell(AnswerResult.Changed)
    }
    // While it is busy the answer says it, and the Trade may be gone because of it.
    LaunchedEffect(isCancelled, isBusy) {
        if (isCancelled && !isBusy && action.needsCheck) tell(AnswerResult.Cancelled)
    }
    news?.let { told ->
        val isGone = told == AnswerResult.Cancelled
        AlertDialog(
            onDismissRequest = { news = null },
            title = { Text(stringResource(if (isGone) Res.string.trade_cancelled_title else Res.string.trade_changed_title)) },
            text = {
                val explanation = if (isGone) Res.string.trade_cancelled_explained else when (action) {
                    TradeAction.Cancel -> Res.string.cancel_trade_changed
                    TradeAction.AskUndo -> Res.string.ask_undo_changed
                    TradeAction.WithdrawUndo -> Res.string.withdraw_undo_changed
                    else -> Res.string.trade_changed_explained
                }
                Text(stringResource(explanation))
            },
            confirmButton = { DialogButton(stringResource(Res.string.close)) { news = null } },
        )
    }
    if (trade == null) return
    val syncState by mazzo.syncState.collectAsState()
    val (title, explanation, answer) = when (action) {
        TradeAction.Accept -> Triple(
            Res.string.accept_trade_title,
            if (trade.isProposed) Res.string.accept_proposed_explained else Res.string.accept_trade_explained,
            Res.string.accept,
        )
        TradeAction.Agree -> Triple(Res.string.agree_trade_title, Res.string.agree_trade_explained, Res.string.sounds_good)
        TradeAction.Decline -> Triple(Res.string.decline_trade_title, Res.string.decline_trade_explained, Res.string.decline)
        TradeAction.Cancel -> Triple(Res.string.cancel_trade_title, Res.string.cancel_trade_explained, Res.string.cancel_trade)
        TradeAction.Delete -> Triple(Res.string.delete_trade_title, Res.string.delete_declined_explained, Res.string.delete)
        TradeAction.AskUndo -> Triple(Res.string.undo_trade_title, Res.string.ask_undo_explained, Res.string.ask_undo)
        TradeAction.WithdrawUndo -> Triple(Res.string.withdraw_undo_title, Res.string.withdraw_undo_explained, Res.string.withdraw_undo)
        TradeAction.AcceptUndo -> Triple(Res.string.undo_trade_title, Res.string.accept_undo_explained, Res.string.accept)
        TradeAction.DeclineUndo -> Triple(Res.string.decline_undo_title, Res.string.decline_undo_explained, Res.string.decline)
        TradeAction.DeleteUndone -> Triple(Res.string.delete_trade_title, Res.string.delete_undone_explained, Res.string.delete)
    }
    val trades by mazzo.trades.collectAsState()
    val duplicates = if (action == TradeAction.Accept) remember(trades, trade) { mazzo.duplicatesOf(trade) } else emptyList()
    Question(
        title = stringResource(title),
        onCancel = {
            checking?.cancel()
            onClose()
        },
        // Next to "Cancel Trade", "Cancel" would not say which of them it is.
        cancelText = stringResource(if (action == TradeAction.Cancel) Res.string.close else Res.string.cancel),
        content = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (hasFailed) {
                    Problem(stringResource(if (syncState == SyncState.Expired) Res.string.account_expired else Res.string.trade_needs_connection))
                }
                Text(stringResource(explanation, shownName(trade.friendName)))
                if (action.needsCheck && !hasFailed) CheckResult(check, shownName(trade.friendName))
                if (duplicates.isNotEmpty()) StateText(MazzoIcons.Warning, stringResource(Res.string.trade_may_be_duplicate))
                DialogSides(trade)
                duplicates.forEach {
                    HorizontalDivider(Modifier.padding(top = 12.dp))
                    Text(dateAndRecorder(it), Modifier.padding(top = 12.dp))
                    DialogSides(it)
                }
            }
        },
    ) {
        val isReady = !isBusy && (!action.needsCheck || check != null || hasFailed)
        DialogButton(stringResource(answer), isReady, isDestructive = !action.needsCheck) {
            isBusy = true
            hasFailed = false
            scope.launch {
                // It could not be checked before. If something is wrong, the player sees it first.
                if (action.needsCheck && check == null && runCheck(trade).let { it.result != AnswerResult.Done || it.problems.isNotEmpty() }) {
                    isBusy = false
                    return@launch
                }
                val result = mazzo.act(trade, action)
                isBusy = false
                hasFailed = result == AnswerResult.Failed
                tell(result)
                if (result == AnswerResult.Done) onClose()
            }
        }
    }
}

/** The Copies that something is wrong with, one by one, or that it is still being checked if [check] is null. */
@Composable
private fun CheckResult(check: TradeCheck?, friend: String) {
    Column(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
        if (check == null) SmallText(stringResource(Res.string.checking_trade))
        for (problem in check?.problems.orEmpty()) {
            val card = with(problem.copies) { "${card.name} (${printing.idAndDetails})" }
            if (problem.lacksCopies) {
                val text = if (problem.isGiven) stringResource(Res.string.you_lack_copies, card) else stringResource(Res.string.friend_lacks_copies, friend, card)
                StateText(MazzoIcons.Warning, text)
            }
            if (problem.isKept) {
                val text = if (problem.isGiven) stringResource(Res.string.you_keep_now, card) else stringResource(Res.string.friend_keeps_now, friend, card)
                StateText(MazzoIcons.Warning, text)
            }
        }
        if (!check?.problems.isNullOrEmpty()) Text(stringResource(Res.string.go_on_anyway))
    }
}

@Composable
fun DeleteTradeQuestion(onDelete: () -> Unit, onCancel: () -> Unit) {
    Question(
        title = stringResource(Res.string.delete_trade_title),
        text = stringResource(Res.string.delete_trade_explained),
        onCancel = onCancel,
    ) {
        DialogButton(stringResource(Res.string.delete), isDestructive = true, onClick = onDelete)
    }
}

/** Says why a Trade or an undo was rejected, and what the Trade moved, so that the player can correct their Collection by hand. */
@Composable
fun RejectionDialog(mazzo: Mazzo) {
    val trade = mazzo.rejection.collectAsState().value ?: return
    AlertDialog(
        // Only with the button, because the list does not come back.
        onDismissRequest = {},
        title = { Text(stringResource(if (trade.isSent) Res.string.undo_rejected_title else Res.string.trade_rejected_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                val explanation = if (trade.isSent) Res.string.undo_rejected_explained else Res.string.trade_rejected_explained
                Text(stringResource(explanation, shownName(trade.friendName)))
                DialogSides(trade)
            }
        },
        confirmButton = { DialogButton(stringResource(Res.string.close)) { mazzo.closeRejection(trade) } },
    )
}

@Composable
private fun DialogSides(trade: Trade) {
    DialogSide(givenTitle(trade), trade.given)
    DialogSide(receivedTitle(trade), trade.received)
}

@Composable
private fun DialogSide(title: String, side: List<TradedCopies>) {
    if (side.isEmpty()) return
    Text(title, Modifier.padding(top = 12.dp), fontWeight = FontWeight.Bold)
    side.forEach { Text("${it.quantity}x ${it.card.name} (${it.printing.idAndDetails})") }
}
