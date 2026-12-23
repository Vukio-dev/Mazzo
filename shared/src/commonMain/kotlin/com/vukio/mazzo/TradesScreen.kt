package com.vukio.mazzo

import androidx.compose.foundation.layout.Column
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
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import com.vukio.mazzo.resources.Res
import com.vukio.mazzo.resources.add_cards
import com.vukio.mazzo.resources.close
import com.vukio.mazzo.resources.collection_had
import com.vukio.mazzo.resources.copies
import com.vukio.mazzo.resources.delete
import com.vukio.mazzo.resources.delete_trade_explained
import com.vukio.mazzo.resources.delete_trade_title
import com.vukio.mazzo.resources.done
import com.vukio.mazzo.resources.duplicate_explained
import com.vukio.mazzo.resources.duplicate_title
import com.vukio.mazzo.resources.giver_has_fewer
import com.vukio.mazzo.resources.language
import com.vukio.mazzo.resources.no_cards_found
import com.vukio.mazzo.resources.no_trades
import com.vukio.mazzo.resources.not_sent
import com.vukio.mazzo.resources.record_trade
import com.vukio.mazzo.resources.recorded_by
import com.vukio.mazzo.resources.recorded_by_you
import com.vukio.mazzo.resources.same_trade
import com.vukio.mazzo.resources.trade_rejected_explained
import com.vukio.mazzo.resources.trade_rejected_title
import com.vukio.mazzo.resources.trade_with
import com.vukio.mazzo.resources.two_trades
import com.vukio.mazzo.resources.undo
import com.vukio.mazzo.resources.undo_rejected_explained
import com.vukio.mazzo.resources.undo_rejected_title
import com.vukio.mazzo.resources.undo_trade_explained
import com.vukio.mazzo.resources.undo_trade_title
import com.vukio.mazzo.resources.undone_by
import com.vukio.mazzo.resources.undone_by_you
import com.vukio.mazzo.resources.which_friend
import com.vukio.mazzo.resources.you_gave
import com.vukio.mazzo.resources.you_give
import com.vukio.mazzo.resources.you_got
import com.vukio.mazzo.resources.you_receive
import org.jetbrains.compose.resources.stringResource

/** Fills in a Trade: what each one gives, and a search to put more in either side. */
@Composable
fun TradeScreen(mazzo: Mazzo, padding: PaddingValues) {
    val draft = mazzo.tradeDraft.collectAsState().value ?: return
    /** The side that the search is for, or null while it is closed. */
    var isAddingToGiven by rememberSaveable { mutableStateOf<Boolean?>(null) }
    NavigationBackHandler(
        state = rememberNavigationEventState(NavigationEventInfo.None),
        isBackEnabled = isAddingToGiven != null,
        onBackCompleted = { isAddingToGiven = null },
    )

    Column(Modifier.fillMaxSize().padding(padding)) {
        val side = isAddingToGiven
        if (side != null) {
            TradeSearch(mazzo, isGiven = side, Modifier.weight(1f))
            MainButton(stringResource(Res.string.done), mainButtonPlace, isEnabled = true) { isAddingToGiven = null }
            return@Column
        }
        IconButton(mazzo::goBack, Modifier.padding(start = 8.dp)) {
            Icon(MazzoIcons.Close.outline, contentDescription = stringResource(Res.string.close))
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
            item { PageTitle(stringResource(Res.string.trade_with, draft.friend.name)) }
            for (isGiven in listOf(true, false)) {
                item {
                    SectionTitle(stringResource(if (isGiven) Res.string.you_give else Res.string.you_receive))
                    Column(Modifier.padding(horizontal = 20.dp)) {
                        RowButton(stringResource(Res.string.add_cards)) { isAddingToGiven = isGiven }
                    }
                }
                items(if (isGiven) draft.given else draft.received, key = { "$isGiven ${it.printing.key}" }) {
                    DraftRow(it, isGiven, mazzo)
                }
            }
        }
        MainButton(
            stringResource(Res.string.record_trade), mainButtonPlace, isEnabled = draft.canBeRecorded, onClick = mazzo::recordTrade,
        )
    }
}

@Composable
private fun TradeSearch(mazzo: Mazzo, isGiven: Boolean, modifier: Modifier) {
    var query by rememberSaveable { mutableStateOf("") }
    // Null until the first search ends. While typing, the last results stay until the next ones arrive.
    val results by produceState<List<TradedCopies>?>(null, query, isGiven) {
        mazzo.searchForTrade(query, isGiven).collect { value = it }
    }
    val listState = rememberLazyListState()
    Column(modifier) {
        PageTitle(stringResource(if (isGiven) Res.string.you_give else Res.string.you_receive))
        SearchField(query, onQuery = {
            query = it
            listState.requestScrollToItem(0)
        })
        LazyColumn(Modifier.fillMaxSize(), listState) {
            if (results?.isEmpty() == true) item { SecondaryText(stringResource(Res.string.no_cards_found)) }
            items(results.orEmpty(), key = { it.printing.key }) { DraftRow(it, isGiven, mazzo, isInSearch = true) }
        }
    }
}

/** Copies that can be changed, with a warning if the giver has fewer. */
@Composable
private fun DraftRow(copies: TradedCopies, isGiven: Boolean, mazzo: Mazzo, isInSearch: Boolean = false) {
    TradedRow(copies, mazzo, below = {
        if (copies.isShort) StateText(MazzoIcons.Warning, stringResource(Res.string.giver_has_fewer, copies.inCollection))
        else if (isInSearch) SmallText(stringResource(Res.string.copies, copies.inCollection))
    }) {
        Stepper(
            copies.quantity,
            onLess = { mazzo.changeTrade(isGiven, copies.printing, -1) }.takeIf { copies.quantity > 0 },
            onMore = { mazzo.changeTrade(isGiven, copies.printing, 1) },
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

/** Every Trade, the last one first, and the button to record another. */
fun LazyListScope.tradeHistory(trades: List<Trade>?, mazzo: Mazzo, canRecord: Boolean, onRecord: () -> Unit, onDelete: (Trade) -> Unit, onUndo: (Trade) -> Unit) {
    item {
        MainButton(stringResource(Res.string.record_trade), mainButtonPlace, isEnabled = canRecord, onClick = onRecord)
        if (trades?.isEmpty() == true) SecondaryText(stringResource(Res.string.no_trades))
    }
    items(trades.orEmpty(), key = { "trade ${it.id}" }) { trade ->
        Column {
            SectionTitle(stringResource(Res.string.trade_with, trade.friendName))
            Column(Modifier.padding(horizontal = 20.dp)) {
                val by = if (trade.isMine) stringResource(Res.string.recorded_by_you) else stringResource(Res.string.recorded_by, trade.friendName)
                SmallText("${dateText(trade.date, stringResource(Res.string.language))} · $by")
                if (!trade.isSent) {
                    StateText(MazzoIcons.Info, stringResource(Res.string.not_sent))
                    RowButton(stringResource(Res.string.delete)) { onDelete(trade) }
                }
                trade.undone?.let {
                    val undoer = if (it == Undone.ByFriend) stringResource(Res.string.undone_by, trade.friendName) else stringResource(Res.string.undone_by_you)
                    StateText(MazzoIcons.Info, if (it == Undone.NotSent) "$undoer · ${stringResource(Res.string.not_sent)}" else undoer)
                }
                if (trade.canBeUndone) RowButton(stringResource(Res.string.undo)) { onUndo(trade) }
            }
            HistorySide(stringResource(Res.string.you_gave), trade.given, mazzo)
            HistorySide(stringResource(Res.string.you_got), trade.received, mazzo)
        }
    }
}

@Composable
private fun HistorySide(title: String, side: List<TradedCopies>, mazzo: Mazzo) {
    if (side.isEmpty()) return
    SecondaryText(title)
    side.forEach { copies ->
        val quantityLabel = stringResource(Res.string.copies, copies.quantity)
        TradedRow(copies, mazzo, below = {
            if (copies.isShort) StateText(MazzoIcons.Info, stringResource(Res.string.collection_had, copies.inCollection))
        }) {
            RowNumber("${copies.quantity}", Modifier.semantics { contentDescription = quantityLabel })
        }
    }
}

/** Asks which of the [friends] the Trade is with. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FriendPicker(friends: List<Friend>, onChoose: (Friend) -> Unit, onClose: () -> Unit) {
    ModalBottomSheet(onClose, containerColor = MaterialTheme.colorScheme.surface) {
        LazyColumn {
            item { PageTitle(stringResource(Res.string.which_friend)) }
            items(friends, key = { it.player }) { friend ->
                CardRow(friend.name, details = null, onClick = {
                    onClose()
                    onChoose(friend)
                }) {}
            }
        }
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

@Composable
fun UndoTradeQuestion(friendName: String, onUndo: () -> Unit, onCancel: () -> Unit) {
    Question(
        title = stringResource(Res.string.undo_trade_title),
        text = stringResource(Res.string.undo_trade_explained, friendName),
        onCancel = onCancel,
    ) {
        DialogButton(stringResource(Res.string.undo), isDestructive = true, onClick = onUndo)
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
                Text(stringResource(explanation, trade.friendName))
                DialogSides(trade)
            }
        },
        confirmButton = { DialogButton(stringResource(Res.string.close)) { mazzo.closeRejection(trade) } },
        containerColor = MaterialTheme.colorScheme.surface,
    )
}

/** Asks whether a Trade of the player is the same as one that their Friend recorded, and shows both. */
@Composable
fun DuplicateQuestion(mazzo: Mazzo) {
    val duplicate = mazzo.possibleDuplicate.collectAsState().value ?: return
    val (mine, other) = duplicate
    AlertDialog(
        // Only with an answer, because until then the Collection may count the Trade twice.
        onDismissRequest = {},
        title = { Text(stringResource(Res.string.duplicate_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(stringResource(Res.string.duplicate_explained, other.friendName))
                val language = stringResource(Res.string.language)
                DialogHeading("${stringResource(Res.string.recorded_by, other.friendName)} · ${dateText(other.date, language)}")
                DialogSides(other)
                DialogHeading("${stringResource(Res.string.recorded_by_you)} · ${dateText(mine.date, language)}")
                DialogSides(mine)
            }
        },
        confirmButton = {
            Column(horizontalAlignment = Alignment.End) {
                DialogButton(stringResource(Res.string.same_trade), isDestructive = true) { mazzo.discardDuplicate(duplicate) }
                DialogButton(stringResource(Res.string.two_trades)) { mazzo.keepBoth(duplicate) }
            }
        },
        containerColor = MaterialTheme.colorScheme.surface,
    )
}

@Composable
private fun DialogHeading(text: String) =
    Text(text, Modifier.padding(top = 20.dp).semantics { heading() }, style = MaterialTheme.typography.titleMedium)

@Composable
private fun DialogSides(trade: Trade) {
    DialogSide(stringResource(Res.string.you_gave), trade.given)
    DialogSide(stringResource(Res.string.you_got), trade.received)
}

@Composable
private fun DialogSide(title: String, side: List<TradedCopies>) {
    if (side.isEmpty()) return
    Text(title, Modifier.padding(top = 12.dp), fontWeight = FontWeight.Bold)
    side.forEach { Text("${it.quantity}x ${it.card.name} (${it.printing.idAndDetails})") }
}
