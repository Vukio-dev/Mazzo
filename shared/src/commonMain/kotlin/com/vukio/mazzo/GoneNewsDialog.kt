package com.vukio.mazzo

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.vukio.mazzo.resources.Res
import com.vukio.mazzo.resources.close
import com.vukio.mazzo.resources.gone_news
import com.vukio.mazzo.resources.gone_news_explained
import com.vukio.mazzo.resources.your_collection
import org.jetbrains.compose.resources.stringResource

/** A Card of a Deck, with the names of the Decks, or else a Printing of the Collection, that Mazzo no longer has. */
data class GoneNews(val language: String, val id: String, val decks: List<String>, val printing: Printing? = null)

/** Tells once what left Mazzo, which stays where the player had it. */
@Composable
fun GoneNewsDialog(mazzo: Mazzo) {
    val gone = mazzo.goneNews.collectAsState().value.ifEmpty { return }
    val collection = stringResource(Res.string.your_collection)
    AlertDialog(
        onDismissRequest = mazzo::closeGoneNews,
        title = { Text(stringResource(Res.string.gone_news)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(Res.string.gone_news_explained))
                gone.forEach {
                    val name = it.printing?.let { printing -> printingName(printing) } ?: it.id
                    Text("$name: ${it.decks.joinToString().ifEmpty { collection }}")
                }
            }
        },
        confirmButton = { DialogButton(stringResource(Res.string.close), onClick = mazzo::closeGoneNews) },
    )
}
