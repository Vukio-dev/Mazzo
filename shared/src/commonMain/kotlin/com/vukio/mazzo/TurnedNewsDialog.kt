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
import com.vukio.mazzo.resources.turned_news
import com.vukio.mazzo.resources.turned_news_explained
import com.vukio.mazzo.resources.turned_news_line
import com.vukio.mazzo.resources.turned_news_same_name
import org.jetbrains.compose.resources.stringResource

/** An Unreleased card that was published as another one. */
data class TurnedNews(val number: String, val oldName: String, val newName: String)

/** Tells once which Unreleased cards of the player are not what Mazzo expected. Nothing is moved. */
@Composable
fun TurnedNewsDialog(mazzo: Mazzo) {
    val turned = mazzo.turnedNews.collectAsState().value.ifEmpty { return }
    AlertDialog(
        onDismissRequest = mazzo::closeTurnedNews,
        title = { Text(stringResource(Res.string.turned_news)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(Res.string.turned_news_explained))
                turned.forEach {
                    // Another card can keep the name, and then quoting both says nothing.
                    Text(
                        if (it.oldName == it.newName) stringResource(Res.string.turned_news_same_name, it.number, it.newName)
                        else stringResource(Res.string.turned_news_line, it.number, it.oldName, it.newName),
                    )
                }
            }
        },
        confirmButton = { DialogButton(stringResource(Res.string.close), onClick = mazzo::closeTurnedNews) },
    )
}
