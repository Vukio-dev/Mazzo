package com.vukio.mazzo

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.vukio.mazzo.resources.Res
import com.vukio.mazzo.resources.account_expired
import com.vukio.mazzo.resources.block
import com.vukio.mazzo.resources.block_explained
import com.vukio.mazzo.resources.block_title
import com.vukio.mazzo.resources.blocked_players
import com.vukio.mazzo.resources.friends_failed
import com.vukio.mazzo.resources.nobody_blocked
import com.vukio.mazzo.resources.unblock
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

/** Those that the player blocked, to take it back. */
@Composable
fun BlockedScreen(mazzo: Mazzo, padding: PaddingValues) {
    val friends by mazzo.friends.collectAsState()
    val syncState by mazzo.syncState.collectAsState()
    val actions = rememberFriendActions(mazzo)
    RefreshFriends(actions, syncState)
    val title = stringResource(Res.string.blocked_players)
    Column(Modifier.padding(top = padding.calculateTopPadding())) {
        BackRow(mazzo::goBack, emptyList(), title, details = "", isScrolled = false)
        LazyColumn(Modifier.fillMaxSize(), contentPadding = padding.withoutTop()) {
            item {
                PageTitle(title)
                SyncNotice(syncState)
                FriendsProblem(actions, syncState)
            }
            val blocked = friends?.blocked ?: return@LazyColumn
            if (blocked.isEmpty()) item { SecondaryText(stringResource(Res.string.nobody_blocked)) }
            items(blocked, key = { it.player }) { other ->
                CardRow(shownName(other.name), details = null, avatar = { Avatar(other.player) }) {
                    RowButton(stringResource(Res.string.unblock)) { actions.run { mazzo.unblock(other) } }
                }
            }
        }
    }
}

/** Asks before blocking the [other] player, and says it if it did not work. */
@Composable
fun BlockQuestion(mazzo: Mazzo, other: OtherPlayer, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    val syncState by mazzo.syncState.collectAsState()
    var isBusy by remember { mutableStateOf(false) }
    var hasFailed by remember { mutableStateOf(false) }
    Question(
        title = stringResource(Res.string.block_title, shownName(other.name)),
        onCancel = onClose,
        content = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (hasFailed) {
                    Problem(stringResource(if (syncState == SyncState.Expired) Res.string.account_expired else Res.string.friends_failed))
                }
                Text(stringResource(Res.string.block_explained))
            }
        },
    ) {
        DialogButton(stringResource(Res.string.block), isEnabled = !isBusy, isDestructive = true) {
            isBusy = true
            hasFailed = false
            scope.launch {
                hasFailed = !mazzo.block(other)
                isBusy = false
                if (!hasFailed) onClose()
            }
        }
    }
}
