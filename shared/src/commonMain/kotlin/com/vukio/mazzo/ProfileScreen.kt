package com.vukio.mazzo

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.vukio.mazzo.resources.Res
import com.vukio.mazzo.resources.account_apart
import com.vukio.mazzo.resources.account_expired
import com.vukio.mazzo.resources.account_unreachable
import com.vukio.mazzo.resources.cancel
import com.vukio.mazzo.resources.change
import com.vukio.mazzo.resources.choose_display_name
import com.vukio.mazzo.resources.display_name
import com.vukio.mazzo.resources.display_name_use
import com.vukio.mazzo.resources.name_not_saved
import com.vukio.mazzo.resources.other_account
import com.vukio.mazzo.resources.profile
import com.vukio.mazzo.resources.profile_needs_account
import com.vukio.mazzo.resources.save
import com.vukio.mazzo.resources.sign_in_failed
import com.vukio.mazzo.resources.sign_in_with_google
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

/** The same limit as the server's. */
private const val LONGEST_NAME = 40

private val mainButtonPlace = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp)

@Composable
fun ProfileScreen(mazzo: Mazzo, padding: PaddingValues) {
    val account by mazzo.account.collectAsState()
    val syncState by mazzo.syncState.collectAsState()
    Page(stringResource(Res.string.profile), padding) {
        item {
            when (val account = account) {
                null -> {
                    SecondaryText(stringResource(Res.string.profile_needs_account))
                    SignInButton(mazzo)
                }
                else -> {
                    SyncNotice(syncState)
                    if (syncState == SyncState.Expired) SignInButton(mazzo)
                    DisplayName(account, mazzo)
                }
            }
        }
    }
}

/** Says why the Collection and the account may differ. Nothing if they are the same. */
@Composable
fun SyncNotice(state: SyncState?) {
    val text = when (state) {
        SyncState.Unreachable -> Res.string.account_unreachable
        SyncState.Expired -> Res.string.account_expired
        SyncState.Refused -> Res.string.account_apart
        SyncState.Synced, null -> return
    }
    SecondaryText(stringResource(text))
}

@Composable
private fun SignInButton(mazzo: Mazzo) {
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

/** The name that other players see, with a button to change it. Until there is one, it asks for it. */
@Composable
private fun DisplayName(account: Account, mazzo: Mazzo) {
    var isChanging by rememberSaveable { mutableStateOf(false) }
    val name = account.name
    SecondaryText(stringResource(if (name == null) Res.string.choose_display_name else Res.string.display_name_use))
    if (name != null && !isChanging) {
        CardRow(name, details = stringResource(Res.string.display_name)) {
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
    var hasFailed by remember { mutableStateOf(false) }
    MazzoTextField(name, onText = { name = it.take(LONGEST_NAME) }, label = stringResource(Res.string.display_name))
    MainButton(stringResource(Res.string.save), mainButtonPlace, isEnabled = name.isNotBlank() && !isSaving) {
        isSaving = true
        scope.launch {
            hasFailed = !mazzo.changeName(name)
            isSaving = false
            if (!hasFailed) onDone()
        }
    }
    if (canCancel) {
        Column(Modifier.padding(horizontal = 20.dp)) { RowButton(stringResource(Res.string.cancel), onDone) }
    }
    if (hasFailed) Problem(stringResource(Res.string.name_not_saved))
}

/** What went wrong, which screen readers say as it appears. */
@Composable
private fun Problem(text: String) {
    Column(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) { SecondaryText(text) }
}
