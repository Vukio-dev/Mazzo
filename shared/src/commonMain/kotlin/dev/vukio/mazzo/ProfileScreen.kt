package dev.vukio.mazzo

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import dev.vukio.mazzo.resources.Res
import dev.vukio.mazzo.resources.account_deleted
import dev.vukio.mazzo.resources.account_expired
import dev.vukio.mazzo.resources.account_expired_here
import dev.vukio.mazzo.resources.account_unreachable
import dev.vukio.mazzo.resources.add_to_account
import dev.vukio.mazzo.resources.blocked_players
import dev.vukio.mazzo.resources.cancel
import dev.vukio.mazzo.resources.change
import dev.vukio.mazzo.resources.choose_display_name
import dev.vukio.mazzo.resources.delete_account
import dev.vukio.mazzo.resources.delete_account_explained
import dev.vukio.mazzo.resources.delete_account_failed
import dev.vukio.mazzo.resources.delete_account_suspended
import dev.vukio.mazzo.resources.delete_account_title
import dev.vukio.mazzo.resources.delete_account_unjoined
import dev.vukio.mazzo.resources.display_name
import dev.vukio.mazzo.resources.display_name_use
import dev.vukio.mazzo.resources.join_explained
import dev.vukio.mazzo.resources.join_title
import dev.vukio.mazzo.resources.keep_after_deletion
import dev.vukio.mazzo.resources.keep_only_account
import dev.vukio.mazzo.resources.name_not_allowed
import dev.vukio.mazzo.resources.name_not_saved
import dev.vukio.mazzo.resources.name_removed
import dev.vukio.mazzo.resources.new_code
import dev.vukio.mazzo.resources.new_code_explained
import dev.vukio.mazzo.resources.new_code_title
import dev.vukio.mazzo.resources.notifications
import dev.vukio.mazzo.resources.notifications_explained
import dev.vukio.mazzo.resources.other_account
import dev.vukio.mazzo.resources.profile
import dev.vukio.mazzo.resources.profile_needs_account
import dev.vukio.mazzo.resources.remove_after_deletion
import dev.vukio.mazzo.resources.save
import dev.vukio.mazzo.resources.send_suggestions
import dev.vukio.mazzo.resources.sign_in_failed
import dev.vukio.mazzo.resources.sign_in_with_google
import dev.vukio.mazzo.resources.sign_out
import dev.vukio.mazzo.resources.sign_out_explained
import dev.vukio.mazzo.resources.sign_out_title
import dev.vukio.mazzo.resources.sign_out_unjoined
import dev.vukio.mazzo.resources.suspended
import dev.vukio.mazzo.resources.suspended_appeal
import dev.vukio.mazzo.resources.suspended_reason
import dev.vukio.mazzo.resources.tray_will_be_lost
import dev.vukio.mazzo.resources.unofficial
import dev.vukio.mazzo.resources.unsynced_will_be_lost
import dev.vukio.mazzo.resources.whats_new
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/** The same limit as the server's, also for the name of a Community. */
internal const val LONGEST_NAME = 40

val mainButtonPlace = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp)

/** Leaves the last row at the bottom of the screen, or after the others if they do not fit. */
private object LastAtBottom : Arrangement.Vertical {
    override fun Density.arrange(totalSize: Int, sizes: IntArray, outPositions: IntArray) {
        with(Arrangement.Top) { arrange(totalSize, sizes, outPositions) }
        if (sizes.isNotEmpty()) outPositions[sizes.lastIndex] = totalSize - sizes.last()
    }
}

private const val SUGGESTIONS_FORM =
    "https://docs.google.com/forms/d/e/1FAIpQLSdAX0V30AuyYSSE5_fDSM4f4HuoJ3GoZoJjia7-qyprunoEeA/viewform"

@Composable
fun ProfileScreen(mazzo: Mazzo, padding: PaddingValues, onMessage: (String) -> Unit) {
    val account by mazzo.account.collectAsState()
    val syncState by mazzo.syncState.collectAsState()
    val browser = LocalUriHandler.current
    Page(stringResource(Res.string.profile), padding, LastAtBottom) {
        item {
            when (val account = account) {
                null -> {
                    SecondaryText(stringResource(Res.string.profile_needs_account))
                    SignInButton(mazzo)
                }
                else -> {
                    SyncNotice(syncState, hasButton = true)
                    if (syncState == SyncState.Expired) SignInButton(mazzo)
                    account.suspension?.let { SuspendedNotice(it) }
                    DisplayName(account, mazzo)
                    // Nobody finds a player without a name, or Suspended.
                    if (account.canHaveFriends) {
                        CodeSettings(mazzo, syncState, onMessage)
                        HorizontalDivider()
                        CardRow(stringResource(Res.string.blocked_players), details = null, onClick = mazzo::openBlocked, opensScreen = true) {}
                    }
                    if (mazzo.hasNotifications) {
                        CardRow(
                            stringResource(Res.string.notifications),
                            details = stringResource(Res.string.notifications_explained),
                            onClick = rememberNotificationSettings(),
                        ) {}
                    }
                    SignOut(mazzo)
                    DeleteAccount(mazzo)
                }
            }
        }
        item {
            HorizontalDivider()
            CardRow(stringResource(Res.string.whats_new), details = null, onClick = mazzo::showWhatsNew, opensScreen = true) {}
        }
        item { CardRow(stringResource(Res.string.send_suggestions), details = null, onClick = { browser.openUri(SUGGESTIONS_FORM) }) {} }
        item { LegalLinks() }
        item {
            Text(
                stringResource(Res.string.unofficial),
                Modifier.padding(start = 20.dp, top = 32.dp, end = 20.dp, bottom = 12.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

/** Says why the phone and the account may differ. Nothing if they are the same. [hasButton] is whether [SignInButton] is below. */
@Composable
fun SyncNotice(state: SyncState?, hasButton: Boolean = false) {
    val text = when (state) {
        SyncState.Unreachable -> Res.string.account_unreachable
        SyncState.Expired -> if (hasButton) Res.string.account_expired_here else Res.string.account_expired
        // A dialog asks what to do when the account refuses, or to accept the terms.
        SyncState.Refused, SyncState.TermsMissing, SyncState.Synced, null -> return
    }
    SecondaryText(stringResource(text))
}

@Composable
fun SignInButton(mazzo: Mazzo) {
    val askGoogle = rememberGoogleSignIn() ?: return
    val scope = rememberCoroutineScope()
    var isSigningIn by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<SignInResult?>(null) }
    MainButton(stringResource(Res.string.sign_in_with_google), mainButtonPlace, isEnabled = !isSigningIn) {
        isSigningIn = true
        result = null
        scope.launch {
            result = mazzo.signIn(askGoogle)
            isSigningIn = false
        }
    }
    when (result) {
        SignInResult.Failed -> Problem(stringResource(Res.string.sign_in_failed))
        SignInResult.OtherAccount -> Problem(stringResource(Res.string.other_account))
        SignInResult.Done, SignInResult.Cancelled, null -> {}
    }
}

/** Tells a Suspended player the [reason], what it changes and what they can do. */
@Composable
fun SuspendedNotice(reason: String) {
    // So that the player can copy the address.
    SelectionContainer {
        Column {
            Problem(stringResource(Res.string.suspended))
            SecondaryText(stringResource(Res.string.suspended_reason, reason))
            SecondaryText(stringResource(Res.string.suspended_appeal))
        }
    }
}

/** The name that other players see, with a button to change it. Until there is one, it asks for it. */
@Composable
fun DisplayName(account: Account, mazzo: Mazzo) {
    var isChanging by rememberSaveable { mutableStateOf(false) }
    val name = account.name
    val explanation = when {
        name != null -> Res.string.display_name_use
        account.isNameRemoved -> Res.string.name_removed
        else -> Res.string.choose_display_name
    }
    // Nobody sees a Suspended player, so only the removal of the name is still to be told.
    if (account.suspension == null || explanation == Res.string.name_removed) SecondaryText(stringResource(explanation))
    if (name != null && !isChanging) {
        CardRow(name, details = stringResource(Res.string.display_name), avatar = { Avatar(account.player, 64.dp, isMoving = true) }) {
            RowButton(stringResource(Res.string.change)) { isChanging = true }
        }
    } else {
        NameField(name ?: account.googleName.orEmpty(), mazzo, onDone = { isChanging = false }, canCancel = name != null)
    }
}

@Composable
private fun NameField(current: String, mazzo: Mazzo, onDone: () -> Unit, canCancel: Boolean) {
    val scope = rememberCoroutineScope()
    var name by rememberSaveable(current) { mutableStateOf(current.take(LONGEST_NAME)) }
    var isSaving by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<StringResource?>(null) }
    MazzoTextField(name, onText = { name = it.take(LONGEST_NAME) }, label = stringResource(Res.string.display_name), Modifier.padding(horizontal = 20.dp))
    MainButton(stringResource(Res.string.save), mainButtonPlace, isEnabled = name.isNotBlank() && !isSaving) {
        isSaving = true
        scope.launch {
            problem = when (mazzo.changeName(name)) {
                NameResult.Done -> null
                NameResult.NotAllowed -> Res.string.name_not_allowed
                NameResult.Failed -> Res.string.name_not_saved
            }
            isSaving = false
            if (problem == null) onDone()
        }
    }
    if (canCancel) {
        Column(Modifier.padding(horizontal = 20.dp)) { RowButton(stringResource(Res.string.cancel), onDone) }
    }
    problem?.let { Problem(stringResource(it)) }
    HorizontalDivider(Modifier.padding(top = 12.dp))
}

/** The player's code, with buttons to copy it, to share it and to replace it. */
@Composable
private fun CodeSettings(mazzo: Mazzo, syncState: SyncState?, onMessage: (String) -> Unit) {
    val friends by mazzo.friends.collectAsState()
    val actions = rememberFriendActions(mazzo)
    var isAsking by rememberSaveable { mutableStateOf(false) }
    RefreshFriends(actions, syncState)
    friends?.let {
        PersonalCode(it.code, onMessage)
        Column(Modifier.padding(horizontal = 20.dp, vertical = 12.dp)) {
            RowButton(stringResource(Res.string.new_code)) { isAsking = true }
        }
    }
    FriendsProblem(actions, syncState)
    if (!isAsking) return
    Question(
        title = stringResource(Res.string.new_code_title),
        text = stringResource(Res.string.new_code_explained),
        onCancel = { isAsking = false },
    ) {
        DialogButton(stringResource(Res.string.new_code)) {
            isAsking = false
            actions.run(mazzo::replaceCode)
        }
    }
}

@Composable
fun SignOut(mazzo: Mazzo) {
    val scope = rememberCoroutineScope()
    var isAsking by rememberSaveable { mutableStateOf(false) }
    var signingOut by remember { mutableStateOf<Job?>(null) }
    Column(Modifier.padding(start = 20.dp, top = 12.dp, end = 20.dp)) {
        RowButton(stringResource(Res.string.sign_out)) { isAsking = true }
    }
    if (!isAsking) return
    val account by mazzo.account.collectAsState()
    val tray by mazzo.tray.collectAsState()
    val hasUnsyncedChanges by mazzo.hasUnsyncedChanges.collectAsState()
    // What is not part of the account yet stays on the phone, so nothing is lost.
    val isJoined = account?.stage == Stage.Joined
    val waiting = tray.sumOf { it.quantity }
    Question(
        title = stringResource(Res.string.sign_out_title),
        text = listOfNotNull(
            stringResource(if (isJoined) Res.string.sign_out_explained else Res.string.sign_out_unjoined),
            if (isJoined && hasUnsyncedChanges) stringResource(Res.string.unsynced_will_be_lost) else null,
            if (isJoined && waiting > 0) stringResource(Res.string.tray_will_be_lost, waiting) else null,
        ).joinToString("\n\n"),
        onCancel = {
            signingOut?.cancel()
            signingOut = null
            isAsking = false
        },
    ) {
        // It may have to wait for a sync to end.
        DialogButton(stringResource(Res.string.sign_out), isEnabled = signingOut == null, isDestructive = true) {
            signingOut = scope.launch { mazzo.signOut() }
        }
    }
}

@Composable
fun DeleteAccount(mazzo: Mazzo) {
    val account by mazzo.account.collectAsState()
    val scope = rememberCoroutineScope()
    var isAsking by rememberSaveable { mutableStateOf(false) }
    var isDeleting by remember { mutableStateOf(false) }
    var hasFailed by remember { mutableStateOf(false) }
    Column(Modifier.padding(start = 20.dp, end = 20.dp, bottom = 12.dp)) {
        RowButton(stringResource(Res.string.delete_account)) { isAsking = true }
    }
    if (hasFailed) Problem(stringResource(Res.string.delete_account_failed))
    if (!isAsking) return
    val communities by mazzo.communities.collectAsState()
    val ownerChanges = communities?.communities.orEmpty().mapNotNull { ownerChange(it, account?.player) }
    Question(
        title = stringResource(Res.string.delete_account_title),
        text = (listOf(
            stringResource(if (account?.stage == Stage.Joined) Res.string.delete_account_explained else Res.string.delete_account_unjoined),
            account?.suspension?.let { stringResource(Res.string.delete_account_suspended) },
        ).filterNotNull() + ownerChanges).joinToString("\n\n"),
        // Once it starts, there is no way back.
        onCancel = { if (!isDeleting) isAsking = false },
    ) {
        DialogButton(stringResource(Res.string.delete_account), isEnabled = !isDeleting, isDestructive = true) {
            isDeleting = true
            scope.launch {
                hasFailed = !mazzo.deleteAccount()
                isDeleting = false
                isAsking = false
            }
        }
    }
}

/** Says that the account was deleted on another phone. Only its answers close it. */
@Composable
fun DeletedAccountDialog(mazzo: Mazzo) {
    AlertDialog(
        onDismissRequest = {},
        title = { Text(stringResource(Res.string.account_deleted)) },
        confirmButton = {
            Column(horizontalAlignment = Alignment.End) {
                DialogButton(stringResource(Res.string.keep_after_deletion), onClick = mazzo::keepAfterDeletion)
                DialogButton(stringResource(Res.string.remove_after_deletion), isDestructive = true, onClick = mazzo::removeAfterDeletion)
            }
        },
    )
}

/** Asks what to keep when both the phone and the account have Copies or Decks. */
@Composable
fun JoinDialog(mazzo: Mazzo) {
    val choice = mazzo.joinChoice.collectAsState().value ?: return
    Question(
        title = stringResource(Res.string.join_title),
        text = stringResource(
            Res.string.join_explained,
            choice.phone.copies, choice.phone.decks, choice.account.copies, choice.account.decks,
        ),
        onCancel = mazzo::cancelSignIn,
    ) {
        DialogButton(stringResource(Res.string.add_to_account), onClick = mazzo::addToAccount)
        DialogButton(stringResource(Res.string.keep_only_account), isDestructive = true, onClick = mazzo::keepOnlyAccount)
    }
}

/** A dialog with its [answers] one above the other, because they are long, and a way out. */
@Composable
fun Question(title: String, text: String, onCancel: () -> Unit, answers: @Composable () -> Unit) =
    Question(title, onCancel, content = { Text(text, Modifier.verticalScroll(rememberScrollState())) }, answers = answers)

@Composable
fun Question(
    title: String,
    onCancel: () -> Unit,
    content: @Composable () -> Unit,
    cancelText: String = stringResource(Res.string.cancel),
    answers: @Composable () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(title) },
        text = content,
        confirmButton = {
            Column(horizontalAlignment = Alignment.End) {
                answers()
                DialogButton(cancelText, onClick = onCancel)
            }
        },
    )
}

@Composable
fun DialogButton(text: String, isEnabled: Boolean = true, isDestructive: Boolean = false, onClick: () -> Unit) {
    val colour = if (isDestructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
    TextButton(onClick, enabled = isEnabled, colors = ButtonDefaults.textButtonColors(contentColor = colour)) {
        Text(text, textAlign = TextAlign.Center)
    }
}

/** What went wrong, which screen readers say as it appears. */
@Composable
fun Problem(text: String) {
    Column(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) { SecondaryText(text) }
}
