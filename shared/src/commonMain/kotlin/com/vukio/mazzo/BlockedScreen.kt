package com.vukio.mazzo

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.vukio.mazzo.resources.Res
import com.vukio.mazzo.resources.account_expired
import com.vukio.mazzo.resources.block
import com.vukio.mazzo.resources.block_explained
import com.vukio.mazzo.resources.block_title
import com.vukio.mazzo.resources.blocked_players
import com.vukio.mazzo.resources.expel_too
import com.vukio.mazzo.resources.expel_too_explained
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

/**
 * Asks before blocking the [other] player, and says it if it did not work. It offers to expel them too from each Community where
 * the player can.
 */
@Composable
fun BlockQuestion(mazzo: Mazzo, other: OtherPlayer, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    val syncState by mazzo.syncState.collectAsState()
    var isBusy by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<CommunityResult?>(null) }
    val account by mazzo.account.collectAsState()
    val communities by mazzo.communities.collectAsState()
    val canExpel = communities?.communities.orEmpty().filter { it.canExpel(account?.player, other.player) }
    /** By id. */
    var expelling by rememberSaveable { mutableStateOf(emptyList<String>()) }
    Question(
        title = stringResource(Res.string.block_title, shownName(other.name)),
        onCancel = onClose,
        content = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                when (result) {
                    CommunityResult.Failed ->
                        Problem(stringResource(if (syncState == SyncState.Expired) Res.string.account_expired else Res.string.friends_failed))
                    else -> CommunityProblem(result, syncState)
                }
                Text(stringResource(Res.string.block_explained))
                for (community in canExpel) {
                    ExpelRow(shownCommunity(community.name), isChosen = community.id in expelling) {
                        expelling = if (it) expelling + community.id else expelling - community.id
                    }
                }
                if (canExpel.isNotEmpty()) Text(stringResource(Res.string.expel_too_explained))
            }
        },
    ) {
        DialogButton(stringResource(Res.string.block), isEnabled = !isBusy, isDestructive = true) {
            isBusy = true
            result = null
            scope.launch {
                result = mazzo.expelAndBlock(other, canExpel.filter { it.id in expelling })
                isBusy = false
                if (result == CommunityResult.Done) onClose()
            }
        }
    }
}

/** The box of a row that answers to the touch. Chosen, it is in the colour of the text, which stands out. */
@Composable
fun ChoiceCheckbox(isChosen: Boolean) = Checkbox(
    isChosen,
    onCheckedChange = null,
    colors = CheckboxDefaults.colors(
        checkedColor = MaterialTheme.colorScheme.onSurface,
        checkmarkColor = MaterialTheme.colorScheme.background,
    ),
)

@Composable
private fun ExpelRow(community: String, isChosen: Boolean, onChoose: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().toggleable(isChosen, role = Role.Checkbox, onValueChange = onChoose).heightIn(min = 48.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ChoiceCheckbox(isChosen)
        Text(stringResource(Res.string.expel_too, community))
    }
}
