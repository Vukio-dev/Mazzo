package com.vukio.mazzo

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import com.vukio.mazzo.resources.Res
import com.vukio.mazzo.resources.accept
import com.vukio.mazzo.resources.accept_explained
import com.vukio.mazzo.resources.accept_title
import com.vukio.mazzo.resources.account_expired_here
import com.vukio.mazzo.resources.add_friend
import com.vukio.mazzo.resources.add_friend_explained
import com.vukio.mazzo.resources.already_asked
import com.vukio.mazzo.resources.already_friends
import com.vukio.mazzo.resources.ask_explained
import com.vukio.mazzo.resources.ask_title
import com.vukio.mazzo.resources.block
import com.vukio.mazzo.resources.cancel
import com.vukio.mazzo.resources.cancel_request
import com.vukio.mazzo.resources.cards_you_still_need
import com.vukio.mazzo.resources.close
import com.vukio.mazzo.resources.code_copied
import com.vukio.mazzo.resources.communities
import com.vukio.mazzo.resources.copy_code
import com.vukio.mazzo.resources.decline
import com.vukio.mazzo.resources.find_player
import com.vukio.mazzo.resources.friend_code
import com.vukio.mazzo.resources.friends
import com.vukio.mazzo.resources.friends_failed
import com.vukio.mazzo.resources.friends_need_account
import com.vukio.mazzo.resources.link_needs_name
import com.vukio.mazzo.resources.link_needs_sign_in
import com.vukio.mazzo.resources.no_friends
import com.vukio.mazzo.resources.nobody_with_code
import com.vukio.mazzo.resources.own_code
import com.vukio.mazzo.resources.own_link
import com.vukio.mazzo.resources.player_without_name
import com.vukio.mazzo.resources.report
import com.vukio.mazzo.resources.request_sent
import com.vukio.mazzo.resources.requests_received
import com.vukio.mazzo.resources.requests_sent
import com.vukio.mazzo.resources.see_collection
import com.vukio.mazzo.resources.send_request
import com.vukio.mazzo.resources.share_code
import com.vukio.mazzo.resources.share_link_text
import com.vukio.mazzo.resources.too_many_codes
import com.vukio.mazzo.resources.trades
import com.vukio.mazzo.resources.trades_need_friends
import com.vukio.mazzo.resources.try_again
import com.vukio.mazzo.resources.unblock
import com.vukio.mazzo.resources.waiting_for_answer
import com.vukio.mazzo.resources.wants_to_be_friend
import com.vukio.mazzo.resources.you_blocked
import com.vukio.mazzo.resources.your_code
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/** The player's Friends and requests, how to add more, the Trades with them, and the Communities. Without an account, it explains what they are for. */
@Composable
fun FriendsScreen(mazzo: Mazzo, padding: PaddingValues, onMessage: (String) -> Unit) {
    val account by mazzo.account.collectAsState()
    val syncState by mazzo.syncState.collectAsState()
    val friends by mazzo.friends.collectAsState()
    val friendList by mazzo.friendList.collectAsState()
    val needed by mazzo.neededFromFriends.collectAsState(emptyMap())
    val actions = rememberFriendActions(mazzo)
    var accepting by rememberSaveable { mutableStateOf<String?>(null) }
    // Neither is for another account.
    // With key, because as an input the account, which is read after the screen opens, would clear what Android restores.
    var code by key(account?.player) { rememberSaveable { mutableStateOf("") } }
    var finding by key(account?.player) { rememberSaveable { mutableStateOf<String?>(null) } }
    val link by mazzo.link.collectAsState()
    val trades by mazzo.trades.collectAsState()
    val part = mazzo.navigation.collectAsState().value.friendsPart
    val isShowingTrades = part == FriendsPart.Trades
    var isChoosingFriend by rememberSaveable { mutableStateOf(false) }
    var answering by rememberSaveable { mutableStateOf<String?>(null) }
    /** The version that the player answers, so that the question goes away if another one takes its place. */
    var answeredVersion by rememberSaveable { mutableStateOf(0) }
    var tradeAction by rememberSaveable { mutableStateOf(TradeAction.Accept) }
    var deleting by rememberSaveable { mutableStateOf<String?>(null) }
    var blocking by rememberSaveable(stateSaver = otherPlayerSaver) { mutableStateOf<OtherPlayer?>(null) }
    var reporting by rememberSaveable(stateSaver = otherPlayerSaver) { mutableStateOf<OtherPlayer?>(null) }
    val news by mazzo.friendNews.collectAsState()
    val canHaveFriends = account?.canHaveFriends == true
    val isSuspended = account?.suspension != null
    if (canHaveFriends) RefreshFriends(actions, syncState)
    if (canHaveFriends && mazzo.hasNotifications && !syncState.needsPlayer) {
        AskForNotifications(onAllowed = mazzo::registerOrRemovePhone)
    }

    // Again if something arrives while the player is looking, and when they come back, for the notifications shown meanwhile.
    LifecycleStartEffect(canHaveFriends, part, news, friends) {
        if (canHaveFriends) {
            if (isShowingTrades) mazzo.seeTrades()
            else if (part == FriendsPart.Communities) mazzo.seeCommunities()
            // Until then the requests are not on the screen.
            else if (friends != null) mazzo.seeRequests()
        }
        onStopOrDispose {}
    }

    // A sync also brings whether they are still Suspended.
    val refresh: suspend () -> Unit = if (part == FriendsPart.Friends && !isSuspended) actions::refresh else mazzo::sync
    Refreshable(isEnabled = canHaveFriends || isSuspended, refresh, Modifier.padding(top = padding.calculateTopPadding())) {
        Page(stringResource(Res.string.friends), padding.withoutTop()) {
            val player = account
            if (link?.isWaiting == true && !isSuspended) {
                val needsOnlyName = player != null && player.name == null && syncState != SyncState.Expired
                item { SecondaryText(stringResource(if (needsOnlyName) Res.string.link_needs_name else Res.string.link_needs_sign_in)) }
            }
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
            player.suspension?.let { reason ->
                item { SuspendedNotice(reason) }
                return@Page
            }
            if (player.name == null) {
                item { DisplayName(player, mazzo) }
                return@Page
            }
            item {
                TopTabs(
                    listOf(Res.string.friends, Res.string.trades, Res.string.communities).map { stringResource(it) }, part.ordinal,
                    onTab = { mazzo.showInFriends(FriendsPart.entries[it]) },
                    news = listOf(news.requests, news.trades, news.joinRequests),
                )
            }
            if (part == FriendsPart.Communities) {
                // Neither its dialogs nor what is written there are for another account.
                item(key = "communities ${player.player}") { CommunitiesPart(mazzo) }
                return@Page
            }
            if (isShowingTrades) {
                // An expired session is above.
                if (syncState != SyncState.Expired) item { SyncNotice(syncState) }
                if (friendList.isEmpty()) item { SecondaryText(stringResource(Res.string.trades_need_friends)) }
                tradeHistory(
                    trades, mazzo, canRecord = friendList.isNotEmpty(), onRecord = { isChoosingFriend = true },
                    onAct = { trade, action ->
                        answering = trade.id
                        answeredVersion = trade.version
                        tradeAction = action
                    },
                    onDelete = { deleting = it.id },
                    onBlock = { blocking = it },
                    onReport = { reporting = it },
                )
                return@Page
            }
            item { FriendsProblem(actions, syncState) }
            val all = friends
            if (all != null && all.received.isNotEmpty()) {
                item(key = "received") { MovingRow { SectionTitle(stringResource(Res.string.requests_received)) } }
                items(all.received, key = { "received ${it.player}" }) { from ->
                    MovingRow {
                        CardRow(shownName(from.name), stringResource(Res.string.wants_to_be_friend), avatar = { Avatar(from.player) }, below = {
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                RowButton(stringResource(Res.string.accept)) { accepting = from.player }
                                RowButton(stringResource(Res.string.decline)) { actions.run { mazzo.declineRequest(from) } }
                            }
                        }) {
                            MoreMenu(
                                shownName(from.name),
                                listOf(
                                    stringResource(Res.string.report) to { reporting = from },
                                    stringResource(Res.string.block) to { blocking = from },
                                ),
                            )
                        }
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
                        shownName(friend.name),
                        details = needed[friend.player]?.let { pluralStringResource(Res.plurals.cards_you_still_need, it, it) },
                        avatar = { Avatar(friend.player) },
                        onClickLabel = stringResource(Res.string.see_collection),
                        onClick = { mazzo.openFriend(friend) },
                        opensScreen = true,
                    ) {}
                }
            }
            items(new, key = { "new ${it.player}" }) { MovingRow { CardRow(shownName(it.name), details = null, avatar = { Avatar(it.player) }) {} } }
            // The rest needs a connection.
            if (all == null) return@Page
            if (all.sent.isNotEmpty()) {
                item(key = "sent") { MovingRow { SectionTitle(stringResource(Res.string.requests_sent)) } }
                items(all.sent, key = { "sent ${it.player}" }) { to ->
                    MovingRow {
                        CardRow(shownName(to.name), stringResource(Res.string.waiting_for_answer), avatar = { Avatar(to.player) }) {
                            RowButton(stringResource(Res.string.cancel_request)) { actions.run { mazzo.cancelRequest(to) } }
                        }
                    }
                }
            }
            item(key = "add") {
                MovingRow {
                    AddFriend(all.code, onMessage, code, onCode = { code = it }, isFinding = finding != null, onFind = { finding = code })
                }
            }
        }
    }
    // Only over the Trades, because a Friend link that needs a sign-in goes to the other part, which they would cover.
    val shownTrades = trades.takeIf { isShowingTrades }
    if (isChoosingFriend && isShowingTrades) FriendPicker(friendList, onChoose = { mazzo.startTrade(it) }, onClose = { isChoosingFriend = false })
    val answered = shownTrades?.find { it.id == answering }
    AnswerTradeQuestion(
        mazzo, answered?.takeIf { it.version == answeredVersion && it.allows(tradeAction) }, tradeAction,
        hasNewVersion = answered != null && answered.version != answeredVersion,
        isCancelled = shownTrades != null && answering?.let(mazzo::isCancelled) == true,
        onClose = { answering = null },
    )
    shownTrades?.find { it.id == deleting && !it.isSent }?.let { trade ->
        DeleteTradeQuestion(
            onDelete = {
                deleting = null
                mazzo.deleteTrade(trade)
            },
            onCancel = { deleting = null },
        )
    }
    friends?.received?.find { it.player == accepting }?.let { from ->
        Question(
            title = stringResource(Res.string.accept_title, shownName(from.name)),
            text = stringResource(Res.string.accept_explained, shownName(from.name)),
            onCancel = { accepting = null },
        ) {
            DialogButton(stringResource(Res.string.accept)) {
                accepting = null
                actions.run { mazzo.acceptRequest(from) }
            }
        }
    }
    blocking?.let { BlockQuestion(mazzo, it, onClose = { blocking = null }) }
    reporting?.let { ReportDialog(mazzo, it, onClose = { reporting = null }) }
    // Outside the list, where the rows that a request adds could take it off the screen and close it.
    finding?.let { looked -> CodeDialog(mazzo, looked, isLink = false, onClose = { finding = null }, onSent = { code = "" }) }
}

/** The [name] of a player, or that they have none, because it was removed or the account is gone. */
@Composable
fun shownName(name: String): String = name.ifEmpty { stringResource(Res.string.player_without_name) }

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

/** The player's code, with buttons to copy it alone and to share its link. */
@Composable
fun PersonalCode(code: String, onMessage: (String) -> Unit, hasLine: Boolean = true) = CodeRow(
    code, details = stringResource(Res.string.your_code), stringResource(Res.string.share_link_text, FRIEND_LINK_START + code), onMessage, hasLine,
)

/** A [code], with buttons to copy it alone and to share the [text] that has it. */
@Composable
fun CodeRow(code: String, details: String, text: String, onMessage: (String) -> Unit, hasLine: Boolean = true) {
    val copy = rememberCopy()
    val share = rememberShare()
    val copied = stringResource(Res.string.code_copied)
    CardRow(code, details, hasLine = hasLine, below = {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            RowButton(stringResource(Res.string.copy_code)) {
                copy(code)
                onMessage(copied)
            }
            RowButton(stringResource(Res.string.share_code)) { share(text) }
        }
    }) {}
}

/** The player's own code and a field for another one, which [onFind] looks up. */
@Composable
private fun AddFriend(
    ownCode: String,
    onMessage: (String) -> Unit,
    code: String,
    onCode: (String) -> Unit,
    isFinding: Boolean,
    onFind: () -> Unit,
) {
    SectionTitle(stringResource(Res.string.add_friend))
    SecondaryText(stringResource(Res.string.add_friend_explained))
    // No line, which would cut the section in two.
    PersonalCode(ownCode, onMessage, hasLine = false)
    MazzoTextField(
        code,
        onText = onCode,
        label = stringResource(Res.string.friend_code),
        modifier = Modifier.padding(horizontal = 20.dp),
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, autoCorrectEnabled = false),
    )
    MainButton(stringResource(Res.string.find_player), mainButtonPlace, isEnabled = code.isNotBlank() && !isFinding, onClick = onFind)
}

/** Asks what to do with the link that the player opened, over any screen, once they have signed in and have a name. */
@Composable
fun LinkDialog(mazzo: Mazzo) {
    val link = mazzo.link.collectAsState().value ?: return
    // With key, so that an answer to one link never closes the next one.
    if (link.isWaiting) return
    key(link) {
        if (link.isOfCommunity) JoinCommunityDialog(mazzo, link.code, onClose = mazzo::closeLink)
        else CodeDialog(mazzo, link.code, isLink = true, onClose = mazzo::closeLink)
    }
}

/**
 * Looks up whose [code] it is and, once it knows, says it or asks what to do. It fits over any screen, and nothing is sent
 * without an answer from the player. With [isLink] it comes from a Friend link that they opened, and not from the field.
 */
@Composable
fun CodeDialog(mazzo: Mazzo, code: String, isLink: Boolean, onClose: () -> Unit, onSent: () -> Unit = {}) {
    val scope = rememberCoroutineScope()
    val syncState by mazzo.syncState.collectAsState()
    val friendList by mazzo.friendList.collectAsState()
    var found by remember(code) { mutableStateOf<FoundPlayer?>(null) }
    var isSent by rememberSaveable(code) { mutableStateOf(false) }
    var isBusy by remember(code) { mutableStateOf(false) }
    LaunchedEffect(code) { found = mazzo.findPlayer(code) }

    fun ask(action: suspend () -> Unit) {
        isBusy = true
        scope.launch {
            action()
            isBusy = false
        }
    }

    val owner = found ?: return
    val question = when (owner) {
        is CodeOwner.Stranger -> stringResource(Res.string.ask_title, shownName(owner.name))
        is CodeOwner.HasAsked -> stringResource(Res.string.accept_title, shownName(owner.player.name))
        else -> null
    }
    val text = when (owner) {
        is CodeOwner.Stranger -> stringResource(Res.string.ask_explained)
        is CodeOwner.HasAsked -> stringResource(Res.string.accept_explained, shownName(owner.player.name))
        is CodeOwner.AlreadyFriend -> stringResource(Res.string.already_friends, shownName(owner.player.name))
        is CodeOwner.Asked -> stringResource(if (isSent) Res.string.request_sent else Res.string.already_asked, shownName(owner.player.name))
        is CodeOwner.Blocked -> stringResource(Res.string.you_blocked, shownName(owner.player.name))
        CodeOwner.Self -> stringResource(if (isLink) Res.string.own_link else Res.string.own_code)
        FoundPlayer.Nobody -> stringResource(Res.string.nobody_with_code)
        FoundPlayer.TooManyTries -> stringResource(Res.string.too_many_codes)
        FoundPlayer.Unreachable ->
            stringResource(if (syncState == SyncState.Expired) Res.string.account_expired_here else Res.string.friends_failed)
    }
    // Only one, whose content changes, so that it never closes and opens again between a question and its answer.
    AlertDialog(
        onDismissRequest = onClose,
        title = question?.let { { Text(it) } },
        text = { Text(text, Modifier.verticalScroll(rememberScrollState()).semantics { liveRegion = LiveRegionMode.Polite }) },
        confirmButton = {
            Column(horizontalAlignment = Alignment.End) {
                when (owner) {
                    is CodeOwner.Stranger -> DialogButton(stringResource(Res.string.send_request), isEnabled = !isBusy) {
                        ask {
                            val result = mazzo.requestFriend(code)
                            if (result == RequestResult.Done) {
                                isSent = true
                                onSent()
                            }
                            // Asks again, because they are Friends already if the other one asked meanwhile.
                            found = if (result == RequestResult.Failed) FoundPlayer.Unreachable else mazzo.findPlayer(code)
                        }
                    }
                    is CodeOwner.HasAsked -> DialogButton(stringResource(Res.string.accept), isEnabled = !isBusy) {
                        ask { if (mazzo.acceptRequest(owner.player)) onClose() else found = FoundPlayer.Unreachable }
                    }
                    is CodeOwner.Blocked -> DialogButton(stringResource(Res.string.unblock), isEnabled = !isBusy) {
                        // Then it asks whether to send them a request.
                        ask { found = if (mazzo.unblock(owner.player)) mazzo.findPlayer(code) else FoundPlayer.Unreachable }
                    }
                    // Until their Collection is on the phone there is nothing to see.
                    is CodeOwner.AlreadyFriend -> friendList.find { it.player == owner.player.player }?.let { friend ->
                        DialogButton(stringResource(Res.string.see_collection)) {
                            onClose()
                            mazzo.openFriend(friend)
                        }
                    }
                    FoundPlayer.Unreachable -> if (syncState != SyncState.Expired) {
                        DialogButton(stringResource(Res.string.try_again), isEnabled = !isBusy) { ask { found = mazzo.findPlayer(code) } }
                    }
                    is CodeOwner.Asked, CodeOwner.Self, FoundPlayer.Nobody, FoundPlayer.TooManyTries -> {}
                }
                DialogButton(stringResource(if (question == null) Res.string.close else Res.string.cancel), onClick = onClose)
            }
        },
    )
}
