package com.vukio.mazzo

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import com.vukio.mazzo.resources.Res
import com.vukio.mazzo.resources.buy_on_cardmarket
import com.vukio.mazzo.resources.cardmarket_step_compare
import com.vukio.mazzo.resources.cardmarket_step_create
import com.vukio.mazzo.resources.cardmarket_step_deck_list
import com.vukio.mazzo.resources.cardmarket_step_language
import com.vukio.mazzo.resources.cardmarket_step_paste
import com.vukio.mazzo.resources.copy_and_open_cardmarket
import com.vukio.mazzo.resources.language
import org.jetbrains.compose.resources.stringResource

/** How to take what [deck] still needs to Cardmarket. It stays open behind the browser, to come back to the steps. */
@Suppress("DEPRECATION") // The new clipboard has no common way to write a text.
@Composable
fun CardmarketDialog(deck: Deck, onClose: () -> Unit) {
    val clipboard = LocalClipboardManager.current
    val browser = LocalUriHandler.current
    val page = "https://www.cardmarket.com/${stringResource(Res.string.language)}/OnePiece/Wants"
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(Res.string.buy_on_cardmarket)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
                listOf(
                    stringResource(Res.string.cardmarket_step_create),
                    stringResource(Res.string.cardmarket_step_deck_list),
                    stringResource(Res.string.cardmarket_step_paste),
                    stringResource(Res.string.cardmarket_step_compare, deck.toBuy.size, deck.copiesToBuy),
                    stringResource(Res.string.cardmarket_step_language),
                ).forEachIndexed { index, step -> Text("${index + 1}. $step") }
            }
        },
        confirmButton = {
            DialogButton(stringResource(Res.string.copy_and_open_cardmarket)) {
                clipboard.setText(AnnotatedString(deck.cardmarketText))
                browser.openUri(page)
            }
        },
    )
}
