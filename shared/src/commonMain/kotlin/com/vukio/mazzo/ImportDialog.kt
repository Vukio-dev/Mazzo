package com.vukio.mazzo

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.vukio.mazzo.resources.Res
import com.vukio.mazzo.resources.close
import com.vukio.mazzo.resources.create
import com.vukio.mazzo.resources.import_deck
import com.vukio.mazzo.resources.looking_for_cards
import com.vukio.mazzo.resources.new_deck
import com.vukio.mazzo.resources.no_deck_here
import com.vukio.mazzo.resources.no_deck_here_explained
import com.vukio.mazzo.resources.no_leader
import com.vukio.mazzo.resources.one_leader
import com.vukio.mazzo.resources.unknown_cards
import com.vukio.mazzo.resources.unreadable_link
import com.vukio.mazzo.resources.unreadable_link_explained
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/** Offers to create a Deck from the text that the player brought, over any screen, or says why it cannot. */
@Composable
fun ImportDialog(mazzo: Mazzo) {
    when (val read = mazzo.importing.collectAsState().value) {
        null -> {}
        DeckImport.LookingForCards -> Question(
            stringResource(Res.string.import_deck), stringResource(Res.string.looking_for_cards), onCancel = mazzo::closeImport,
        ) {}
        DeckImport.NoDeck -> NothingDialog(Res.string.no_deck_here, Res.string.no_deck_here_explained, mazzo)
        DeckImport.UnreadableLink -> NothingDialog(Res.string.unreadable_link, Res.string.unreadable_link_explained, mazzo)
        is DeckImport.Ready -> ReadyDialog(read, mazzo)
    }
}

@Composable
private fun NothingDialog(title: StringResource, explanation: StringResource, mazzo: Mazzo) = AlertDialog(
    onDismissRequest = mazzo::closeImport,
    title = { Text(stringResource(title)) },
    text = { Text(stringResource(explanation)) },
    confirmButton = { DialogButton(stringResource(Res.string.close), onClick = mazzo::closeImport) },
)

@Composable
private fun ReadyDialog(read: DeckImport.Ready, mazzo: Mazzo) {
    val firstName = read.leader?.name ?: stringResource(Res.string.new_deck)
    var name by rememberSaveable(read) { mutableStateOf(firstName) }
    Question(
        title = stringResource(Res.string.import_deck),
        onCancel = mazzo::closeImport,
        content = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                DeckNameField(name, onName = { name = it })
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    read.picture?.let { CardPicture(it, Modifier.width(56.dp), onClick = null) }
                    read.leader?.takeIf { it.isUnreleased }?.let { UnreleasedPicture(it, Modifier.width(56.dp), onClick = null) }
                    Column {
                        Text(
                            read.leader?.name ?: stringResource(Res.string.no_leader),
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.Medium,
                        )
                        SmallText(read.counter)
                    }
                }
                if (read.unknown.isNotEmpty()) {
                    val cards = read.unknown.entries.joinToString(", ") { (number, quantity) -> "${quantity}x $number" }
                    StateText(MazzoIcons.Info, stringResource(Res.string.unknown_cards, cards))
                }
                if (read.otherLeaders.isNotEmpty()) {
                    val leaders = read.otherLeaders.joinToString(", ") { "${it.name} (${it.number})" }
                    StateText(MazzoIcons.Info, stringResource(Res.string.one_leader, leaders))
                }
            }
        },
    ) {
        DialogButton(stringResource(Res.string.create), isEnabled = name.isNotBlank()) { mazzo.createImported(name) }
    }
}
