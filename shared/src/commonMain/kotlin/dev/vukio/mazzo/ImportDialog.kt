package dev.vukio.mazzo

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import dev.vukio.mazzo.resources.Res
import dev.vukio.mazzo.resources.cancel
import dev.vukio.mazzo.resources.continue_button
import dev.vukio.mazzo.resources.create
import dev.vukio.mazzo.resources.deck_list
import dev.vukio.mazzo.resources.edit_text
import dev.vukio.mazzo.resources.import_deck
import dev.vukio.mazzo.resources.looking_for_cards
import dev.vukio.mazzo.resources.new_deck
import dev.vukio.mazzo.resources.no_deck_here
import dev.vukio.mazzo.resources.no_deck_here_explained
import dev.vukio.mazzo.resources.no_leader
import dev.vukio.mazzo.resources.one_leader
import dev.vukio.mazzo.resources.paste_deck
import dev.vukio.mazzo.resources.unknown_cards
import dev.vukio.mazzo.resources.unread_lines
import dev.vukio.mazzo.resources.unreadable_link
import org.jetbrains.compose.resources.stringResource

/** Offers to create a Deck from the text that the player brought, over any screen, or says why it cannot. */
@Composable
fun ImportDialog(mazzo: Mazzo) {
    when (val read = mazzo.importing.collectAsState().value) {
        null -> {}
        DeckImport.LookingForCards -> Question(
            stringResource(Res.string.import_deck), stringResource(Res.string.looking_for_cards), onCancel = mazzo::closeImport,
        ) {}
        is DeckImport.Editing -> TextDialog(read, mazzo)
        is DeckImport.Ready -> ReadyDialog(read, mazzo)
    }
}

/** The text that the player brought, to correct it before it is read. */
@Composable
private fun TextDialog(editing: DeckImport.Editing, mazzo: Mazzo) {
    var text by rememberSaveable(editing) { mutableStateOf(editing.text) }
    val density = LocalDensity.current
    // On a phone on its side or with large text, the title and the buttons would leave no line of the text above the keyboard.
    val hasRoom = LocalWindowInfo.current.containerSize.height / (density.density * density.fontScale) >= 600
    // A window keeps how it treats the keyboard, so another one takes its place when the phone turns.
    key(hasRoom) {
        AlertDialog(
            onDismissRequest = mazzo::closeImport,
            modifier = if (hasRoom) Modifier.safeDrawingPadding() else Modifier,
            properties = if (hasRoom) aboveKeyboard else DialogProperties(),
            title = { Text(stringResource(Res.string.paste_deck)) },
            text = {
                Column {
                    // It takes what the rest leaves and scrolls inside, so a long list never pushes the buttons away.
                    MazzoTextField(
                        text,
                        onText = { text = it.take(LONGEST_TEXT + 1) },
                        label = stringResource(Res.string.deck_list),
                        modifier = Modifier.weight(1f, fill = false),
                        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false),
                        isSingleLine = false,
                    )
                    Column {
                        editing.reason?.let {
                            val reason = when (it) {
                                DeckImport.Reason.NoDeck -> Res.string.no_deck_here
                                DeckImport.Reason.UnreadableLink -> Res.string.unreadable_link
                            }
                            Problem(stringResource(reason))
                        }
                        if (text.isEmpty()) SmallText(stringResource(Res.string.no_deck_here_explained))
                    }
                }
            },
            confirmButton = {
                DialogButton(stringResource(Res.string.continue_button), isEnabled = text.isNotBlank()) { mazzo.importDeck(text) }
            },
            dismissButton = { DialogButton(stringResource(Res.string.cancel), onClick = mazzo::closeImport) },
        )
    }
}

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
                if (read.unread.isNotEmpty()) {
                    StateText(MazzoIcons.Info, stringResource(Res.string.unread_lines, read.unread.joinToString("\n")))
                }
            }
        },
    ) {
        DialogButton(stringResource(Res.string.create), isEnabled = name.isNotBlank()) { mazzo.createImported(name) }
        DialogButton(stringResource(Res.string.edit_text)) { mazzo.editDeckText(read.text) }
    }
}
