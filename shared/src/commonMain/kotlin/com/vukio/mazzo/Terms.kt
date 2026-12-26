package com.vukio.mazzo

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import com.vukio.mazzo.resources.Res
import com.vukio.mazzo.resources.accept
import com.vukio.mazzo.resources.accept_terms
import com.vukio.mazzo.resources.privacy_policy
import com.vukio.mazzo.resources.sign_out
import com.vukio.mazzo.resources.terms_not_accepted
import com.vukio.mazzo.resources.terms_of_use
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

/** Asks to accept the terms of use, over everything else. Only its buttons close it, so that nobody skips it. */
@Composable
fun TermsDialog(mazzo: Mazzo) {
    val account by mazzo.account.collectAsState()
    val scope = rememberCoroutineScope()
    var isAccepting by remember { mutableStateOf(false) }
    FullScreenDialog(onClose = {}) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.safeDrawingPadding().verticalScroll(rememberScrollState())) {
                PageTitle(stringResource(Res.string.terms_of_use))
                LegalLinks()
                Text(
                    stringResource(Res.string.accept_terms),
                    Modifier.padding(start = 20.dp, top = 24.dp, end = 20.dp),
                    style = MaterialTheme.typography.bodyLarge,
                )
                MainButton(stringResource(Res.string.accept), mainButtonPlace, isEnabled = !isAccepting) {
                    isAccepting = true
                    scope.launch {
                        mazzo.acceptTerms()
                        isAccepting = false
                    }
                }
                if (account?.stage == Stage.Joined) {
                    SignOut(mazzo)
                } else {
                    // Nothing on the phone is part of the account yet, so nothing is lost and there is nothing to ask.
                    SecondaryText(stringResource(Res.string.terms_not_accepted))
                    Column(Modifier.padding(horizontal = 20.dp, vertical = 12.dp)) {
                        RowButton(stringResource(Res.string.sign_out), mazzo::cancelSignIn)
                    }
                }
                DeleteAccount(mazzo)
            }
        }
    }
}

/** The pages that say what players agree to and what Mazzo does with their data. They open in the browser. */
@Composable
fun LegalLinks() {
    val browser = LocalUriHandler.current
    Column {
        CardRow(stringResource(Res.string.terms_of_use), details = null, onClick = { browser.openUri("https://mazzo.vukio.dev/terms.html") }) {}
        CardRow(stringResource(Res.string.privacy_policy), details = null, onClick = { browser.openUri("https://mazzo.vukio.dev/privacy.html") }) {}
    }
}
