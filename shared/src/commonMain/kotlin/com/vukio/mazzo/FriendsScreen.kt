package com.vukio.mazzo

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import com.vukio.mazzo.resources.Res
import com.vukio.mazzo.resources.accept
import com.vukio.mazzo.resources.accept_explained
import com.vukio.mazzo.resources.accept_title
import com.vukio.mazzo.resources.add_friend
import com.vukio.mazzo.resources.add_friend_explained
import com.vukio.mazzo.resources.ask_explained
import com.vukio.mazzo.resources.ask_title
import com.vukio.mazzo.resources.cancel_request
import com.vukio.mazzo.resources.cards_you_still_need
import com.vukio.mazzo.resources.decline
import com.vukio.mazzo.resources.find_player
import com.vukio.mazzo.resources.friend_code
import com.vukio.mazzo.resources.friends
import com.vukio.mazzo.resources.friends_failed
import com.vukio.mazzo.resources.friends_need_account
import com.vukio.mazzo.resources.no_friends
import com.vukio.mazzo.resources.nobody_with_code
import com.vukio.mazzo.resources.requests_received
import com.vukio.mazzo.resources.requests_sent
import com.vukio.mazzo.resources.see_collection
import com.vukio.mazzo.resources.send_request
import com.vukio.mazzo.resources.share_code
import com.vukio.mazzo.resources.share_code_text
import com.vukio.mazzo.resources.trades
import com.vukio.mazzo.resources.trades_need_friends
import com.vukio.mazzo.resources.try_again
import com.vukio.mazzo.resources.waiting_for_answer
import com.vukio.mazzo.resources.wants_to_be_friend
import com.vukio.mazzo.resources.your_code
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/** The player's Friends and requests, how to add more, and the Trades with them. Without an account, it explains what they are for. */
@Composable
fun FriendsScreen(mazzo: Mazzo, padding: PaddingValues) {
    val account by mazzo.account.collectAsState()
    val syncState by mazzo.syncState.collectAsState()
    val friends by mazzo.friends.collectAsState()
    val friendList by mazzo.friendList.collectAsState()
    val needed by mazzo.neededFromFriends.collectAsState(emptyMap())
    val actions = rememberFriendActions(mazzo)
    var accepting by rememberSaveable { mutableStateOf<String?>(null) }
    val trades by mazzo.trades.collectAsState()
    val isShowingTrades = mazzo.navigation.collectAsState().value.isShowingTrades
    var isChoosingFriend by rememberSaveable { mutableStateOf(false) }
    var answering by rememberSaveable { mutableStateOf<String?>(null) }
    var isAcceptingTrade by rememberSaveable { mutableStateOf(false) }
    var deleting by rememberSaveable { mutableStateOf<String?>(null) }
    var undoing by rememberSaveable { mutableStateOf<String?>(null) }
    val news by mazzo.friendNews.collectAsState()
    val hasName = account?.name != null
    if (hasName) RefreshFriends(actions, syncState)

    // Again if something arrives while the player is looking.
    LaunchedEffect(hasName, isShowingTrades, news, friends) {
        if (!hasName) return@LaunchedEffect
        if (isShowingTrades) mazzo.seeTrades()
        // Until then the requests are not on the screen.
        else if (friends != null) mazzo.seeRequests()
    }

    val refresh: suspend () -> Unit = if (isShowingTrades) mazzo::sync else actions::refresh
    Refreshable(isEnabled = hasName, refresh, Modifier.padding(top = padding.calculateTopPadding())) {
        Page(stringResource(Res.string.friends), padding.withoutTop()) {
            val player = account
            if (player == null) {
                item {
                    SecondaryText(stringResource(Res.string.friends_need_account))
                    SignInButton(mazzo)
                }
                return@Page
            }
            if (syncState == SyncState.Expired) {
                item {
                    SyncNotice(syncState, hasButton = true)
                    SignInButton(mazzo)
                }
            }
            if (player.name == null) {
                item { DisplayName(player, mazzo) }
                return@Page
            }
            item {
                TwoTabs(
                    stringResource(Res.string.friends), stringResource(Res.string.trades), isShowingTrades, onTab = mazzo::showTrades,
                    firstNews = news.requests, secondNews = news.trades,
                )
            }
            if (isShowingTrades) {
                // An expired session is above.
                if (syncState != SyncState.Expired) item { SyncNotice(syncState) }
                if (friendList.isEmpty()) item { SecondaryText(stringResource(Res.string.trades_need_friends)) }
                tradeHistory(
                    trades, mazzo, canRecord = friendList.isNotEmpty(), onRecord = { isChoosingFriend = true },
                    onAnswer = { trade, isAccepting ->
                        answering = trade.id
                        isAcceptingTrade = isAccepting
                    },
                    onDelete = { deleting = it.id }, onUndo = { undoing = it.id },
                )
                return@Page
            }
            item { FriendsProblem(actions, syncState) }
            val all = friends
            if (all != null && all.received.isNotEmpty()) {
                item(key = "received") { MovingRow { SectionTitle(stringResource(Res.string.requests_received)) } }
                items(all.received, key = { "received ${it.player}" }) { from ->
                    MovingRow {
                        CardRow(from.name, stringResource(Res.string.wants_to_be_friend), avatar = { Avatar(from.player) }, below = {
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                RowButton(stringResource(Res.string.accept)) { accepting = from.player }
                                RowButton(stringResource(Res.string.decline)) { actions.run { mazzo.declineRequest(from) } }
                            }
                        }) {}
                    }
                }
                item(key = "friends") { MovingRow { SectionTitle(stringResource(Res.string.friends)) } }
            }
            // Their Collection is on its way, or waits for a connection.
            val new = all?.friends.orEmpty().filter { friend -> friendList.none { it.player == friend.player } }
            if (all != null && new.isEmpty() && friendList.isEmpty()) item { SecondaryText(stringResource(Res.string.no_friends)) }
            items(friendList, key = { "friend ${it.player}" }) { friend ->
                MovingRow {
                    CardRow(
                        friend.name,
                        details = needed[friend.player]?.let { pluralStringResource(Res.plurals.cards_you_still_need, it, it) },
                        avatar = { Avatar(friend.player) },
                        onClickLabel = stringResource(Res.string.see_collection),
                        onClick = { mazzo.openFriend(friend) },
                    ) {}
                }
            }
            items(new, key = { "new ${it.player}" }) { MovingRow { CardRow(it.name, details = null, avatar = { Avatar(it.player) }) {} } }
            // The rest needs a connection.
            if (all == null) return@Page
            if (all.sent.isNotEmpty()) {
                item(key = "sent") { MovingRow { SectionTitle(stringResource(Res.string.requests_sent)) } }
                items(all.sent, key = { "sent ${it.player}" }) { to ->
                    MovingRow {
                        CardRow(to.name, stringResource(Res.string.waiting_for_answer), avatar = { Avatar(to.player) }) {
                            RowButton(stringResource(Res.string.cancel_request)) { actions.run { mazzo.cancelRequest(to) } }
                        }
                    }
                }
            }
            // With a key, so that what the player typed stays when the rows above change, but not for another account.
            item(key = "add ${player.player}") { MovingRow { AddFriend(mazzo, all.code) } }
        }
    }
    if (isChoosingFriend) FriendPicker(friendList, onChoose = { mazzo.startTrade(it) }, onClose = { isChoosingFriend = false })
    AnswerTradeQuestion(
        mazzo, trades?.find { it.id == answering && it.waitsForPlayer }, isAcceptingTrade, onClose = { answering = null },
    )
    trades?.find { it.id == deleting && !it.isSent }?.let { trade ->
        DeleteTradeQuestion(
            onDelete = {
                deleting = null
                mazzo.deleteTrade(trade)
            },
            onCancel = { deleting = null },
        )
    }
    trades?.find { it.id == undoing && it.canBeUndone }?.let { trade ->
        UndoTradeQuestion(
            trade.friendName,
            onUndo = {
                undoing = null
                mazzo.undoTrade(trade)
            },
            onCancel = { undoing = null },
        )
    }
    friends?.received?.find { it.player == accepting }?.let { from ->
        Question(
            title = stringResource(Res.string.accept_title, from.name),
            text = stringResource(Res.string.accept_explained, from.name),
            onCancel = { accepting = null },
        ) {
            DialogButton(stringResource(Res.string.accept)) {
                accepting = null
                actions.run { mazzo.acceptRequest(from) }
            }
        }
    }
}

/** Runs what needs a connection and remembers whether the last one failed. */
class FriendActions(private val mazzo: Mazzo, private val scope: CoroutineScope) {
    var hasFailed by mutableStateOf(false)
        private set

    /** What [retry] repeats, so that the problem never goes away without doing what the player asked. */
    private var last: suspend () -> Boolean = mazzo::refreshFriends

    fun run(action: suspend () -> Boolean) {
        last = action
        scope.launch { hasFailed = !action() }
    }

    fun retry() = run(last)

    suspend fun refresh() {
        last = mazzo::refreshFriends
        hasFailed = !mazzo.refreshFriends()
    }
}

@Composable
fun rememberFriendActions(mazzo: Mazzo): FriendActions {
    val scope = rememberCoroutineScope()
    return remember(mazzo, scope) { FriendActions(mazzo, scope) }
}

/**
 * Asks for the Friends when the screen opens and when the app comes back to it, as another player may have answered. Also
 * after signing in again.
 */
@Composable
fun RefreshFriends(actions: FriendActions, state: SyncState?) {
    val scope = rememberCoroutineScope()
    LifecycleStartEffect(actions, state == SyncState.Expired) {
        val refreshing = scope.launch { actions.refresh() }
        onStopOrDispose { refreshing.cancel() }
    }
}

/** Says that there is no connection, if the last action failed. An expired session has its own notice. */
@Composable
fun FriendsProblem(actions: FriendActions, state: SyncState?) {
    if (!actions.hasFailed || state == SyncState.Expired) return
    Problem(stringResource(Res.string.friends_failed))
    Column(Modifier.padding(horizontal = 20.dp)) {
        RowButton(stringResource(Res.string.try_again), actions::retry)
    }
}

/** The player's code, with a button to share it. */
@Composable
fun PersonalCode(code: String) {
    val share = rememberShare()
    val text = stringResource(Res.string.share_code_text, code)
    CardRow(code, details = stringResource(Res.string.your_code)) {
        RowButton(stringResource(Res.string.share_code)) { share(text) }
    }
}

/** The player's own code and a field for another one, whose player's name shows before asking. */
@Composable
private fun AddFriend(mazzo: Mazzo, ownCode: String) {
    val scope = rememberCoroutineScope()
    var code by rememberSaveable { mutableStateOf("") }
    var found by rememberSaveable { mutableStateOf<String?>(null) }
    // The code of the player found, because the field can change meanwhile.
    var foundCode by rememberSaveable { mutableStateOf("") }
    var problem by remember { mutableStateOf<StringResource?>(null) }
    var isBusy by remember { mutableStateOf(false) }

    SectionTitle(stringResource(Res.string.add_friend))
    SecondaryText(stringResource(Res.string.add_friend_explained))
    PersonalCode(ownCode)
    MazzoTextField(
        code,
        onText = {
            code = it
            problem = null
        },
        label = stringResource(Res.string.friend_code),
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, autoCorrectEnabled = false),
    )
    MainButton(stringResource(Res.string.find_player), mainButtonPlace, isEnabled = code.isNotBlank() && !isBusy) {
        isBusy = true
        problem = null
        val looked = code
        scope.launch {
            when (val answer = mazzo.findPlayer(looked)) {
                is FoundPlayer.Named -> {
                    foundCode = looked
                    found = answer.name
                }
                FoundPlayer.Nobody -> problem = Res.string.nobody_with_code
                FoundPlayer.Unreachable -> problem = Res.string.friends_failed
            }
            isBusy = false
        }
    }
    problem?.let { Problem(stringResource(it)) }

    val name = found ?: return
    Question(
        title = stringResource(Res.string.ask_title, name),
        text = stringResource(Res.string.ask_explained),
        onCancel = { found = null },
    ) {
        DialogButton(stringResource(Res.string.send_request), isEnabled = !isBusy) {
            isBusy = true
            scope.launch {
                when (mazzo.requestFriend(foundCode)) {
                    RequestResult.Done -> code = ""
                    RequestResult.Nobody -> problem = Res.string.nobody_with_code
                    RequestResult.Failed -> problem = Res.string.friends_failed
                }
                found = null
                isBusy = false
            }
        }
    }
}
