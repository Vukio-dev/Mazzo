package com.vukio.mazzo

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.vukio.mazzo.resources.Res
import com.vukio.mazzo.resources.add_cards
import com.vukio.mazzo.resources.add_to_collection
import com.vukio.mazzo.resources.after_adding
import com.vukio.mazzo.resources.change_version
import com.vukio.mazzo.resources.choose_version
import com.vukio.mazzo.resources.choose_versions_first
import com.vukio.mazzo.resources.close
import com.vukio.mazzo.resources.complete_playset
import com.vukio.mazzo.resources.copies_of_this_version
import com.vukio.mazzo.resources.discard
import com.vukio.mazzo.resources.in_tray
import com.vukio.mazzo.resources.lower_to_split
import com.vukio.mazzo.resources.more_than_a_playset
import com.vukio.mazzo.resources.name_or_number
import com.vukio.mazzo.resources.no_cards_found
import com.vukio.mazzo.resources.not_sure
import com.vukio.mazzo.resources.one_less
import com.vukio.mazzo.resources.one_more
import com.vukio.mazzo.resources.put_in_tray
import com.vukio.mazzo.resources.tray
import com.vukio.mazzo.resources.versions
import com.vukio.mazzo.resources.which_version
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/** The search and, while nothing is typed, the tray. */
@Composable
fun AddScreen(mazzo: Mazzo, padding: PaddingValues) {
    var query by rememberSaveable { mutableStateOf("") }
    val tray by mazzo.tray.collectAsState()
    // Null until the first search ends. While typing, the last results stay until the next ones arrive.
    val results by produceState<List<CardPrinting>?>(null, query) {
        value = if (query.isBlank()) null else mazzo.search(query)
    }
    var choosing by remember { mutableStateOf<List<String>?>(null) }
    val listState = rememberLazyListState()
    LaunchedEffect(results) { listState.scrollToItem(0) }

    Column(Modifier.fillMaxSize().padding(padding)) {
        IconButton(mazzo::goBack, Modifier.padding(start = 8.dp)) {
            Icon(MazzoIcons.Close.outline, contentDescription = stringResource(Res.string.close))
        }
        PageTitle(stringResource(Res.string.add_cards))
        SearchField(query, onQuery = { query = it })
        LazyColumn(Modifier.fillMaxSize(), listState) {
            if (query.isNotBlank()) {
                if (results?.isEmpty() == true) item { SecondaryText(stringResource(Res.string.no_cards_found)) }
                items(results.orEmpty(), key = { it.printing.key }) { printing ->
                    PrintingRow(
                        printing,
                        inTray = tray.find { it.printing == printing.printing }?.quantity ?: 0,
                        mazzo,
                    )
                }
            } else if (tray.isNotEmpty()) {
                item {
                    Text(
                        stringResource(Res.string.tray),
                        Modifier.padding(start = 20.dp, top = 22.dp, end = 20.dp, bottom = 6.dp).semantics { heading() },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                }
                items(tray, key = { it.key.toString() }) { row ->
                    WaitingRow(row, mazzo, onChoose = { choosing = row.key })
                }
            }
        }
    }
    tray.find { it.key == choosing }?.let { row ->
        PrintingPicker(row, mazzo, onClose = { choosing = null })
    }
}

val Printing.key get() = "$language/$id"
private val TrayRow.key get() = listOf(card.number, printing?.language.orEmpty(), printing?.id.orEmpty())

@Composable
fun SearchField(query: String, onQuery: (String) -> Unit) {
    val background = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.07f)
    TextField(
        value = query,
        onValueChange = onQuery,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp),
        label = { Text(stringResource(Res.string.name_or_number)) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Search),
        shape = RoundedCornerShape(12.dp),
        colors = TextFieldDefaults.colors(
            focusedContainerColor = background,
            unfocusedContainerColor = background,
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent,
            focusedLabelColor = MaterialTheme.colorScheme.onSurfaceVariant,
            cursorColor = MaterialTheme.colorScheme.onSurface,
        ),
    )
}

@Composable
private fun PrintingRow(cardPrinting: CardPrinting, inTray: Int, mazzo: Mazzo) {
    val (card, printing) = cardPrinting
    val inTrayLabel = stringResource(Res.string.in_tray, inTray)
    CardRow(
        name = card.name,
        details = "${printing.id} · ${printing.details}",
        picture = cardPrinting,
        onEnlarge = mazzo::enlarge,
        onClickLabel = stringResource(Res.string.put_in_tray),
        onClick = { mazzo.putInTray(cardPrinting) },
    ) {
        if (inTray > 0) RowNumber("$inTray", Modifier.semantics { contentDescription = inTrayLabel })
    }
}

val Printing.details get() = "${rarity.replace(wordStart, " ")} · $product"

/** The source writes `SuperRare`. */
private val wordStart = Regex("(?<=[a-z])(?=[A-Z])")

/** A row of the tray, to check and correct before adding it. */
@Composable
private fun WaitingRow(row: TrayRow, mazzo: Mazzo, onChoose: () -> Unit) {
    val printings = row.printings.size
    CardRow(
        name = row.card.name,
        details = row.printing?.let { "${it.id} · ${it.details}" }
            ?: "${row.card.number} · ${pluralStringResource(Res.plurals.versions, printings, printings)}",
        // Without a Printing yet, the original stands for the Card.
        picture = (row.printing ?: row.printings.firstOrNull())?.let { CardPrinting(row.card, it) },
        onEnlarge = mazzo::enlarge,
        below = {
            val color = MaterialTheme.colorScheme.onSurfaceVariant
            val style = MaterialTheme.typography.bodyMedium
            Text(stringResource(Res.string.after_adding, row.total), color = color, style = style)
            if (row.isOverPlayset) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(MazzoIcons.Info.outline, contentDescription = null, Modifier.size(16.dp), tint = color)
                    Text(stringResource(Res.string.more_than_a_playset), color = color, style = style)
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (row.printing == null || printings > 1) {
                    RowButton(
                        stringResource(if (row.printing == null) Res.string.choose_version else Res.string.change_version),
                        onChoose,
                    )
                }
                if (row.lacking > 0) {
                    RowButton(stringResource(Res.string.complete_playset, row.lacking)) { mazzo.completePlayset(row) }
                }
            }
        },
    ) {
        Stepper(row.quantity, onLess = { mazzo.removeOne(row) }, onMore = { mazzo.addOne(row) })
    }
}

@Composable
fun RowButton(text: String, onClick: () -> Unit) {
    OutlinedButton(
        onClick,
        shape = RoundedCornerShape(12.dp),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.onSurface),
        contentPadding = PaddingValues(horizontal = 12.dp),
    ) {
        Text(text)
    }
}

/** A button is off when its action is null. */
@Composable
fun Stepper(quantity: Int, onLess: (() -> Unit)?, onMore: (() -> Unit)?) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton({ onLess?.invoke() }, enabled = onLess != null) {
            Icon(MazzoIcons.Minus.outline, contentDescription = stringResource(Res.string.one_less))
        }
        RowNumber("$quantity", Modifier.widthIn(min = 20.dp).wrapContentWidth())
        IconButton({ onMore?.invoke() }, enabled = onMore != null) {
            Icon(MazzoIcons.Plus.outline, contentDescription = stringResource(Res.string.one_more))
        }
    }
}

/** Gives a Printing to the Copies of [row]: all of them, or fewer to split them. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PrintingPicker(row: TrayRow, mazzo: Mazzo, onClose: () -> Unit) {
    var copies by remember { mutableStateOf(row.quantity) }
    ModalBottomSheet(onClose, containerColor = MaterialTheme.colorScheme.surface) {
        LazyColumn {
            item { PageTitle(stringResource(Res.string.which_version)) }
            item { SecondaryText("${row.card.name} · ${row.card.number}") }
            if (row.quantity > 1) {
                item {
                    CardRow(
                        name = stringResource(Res.string.copies_of_this_version),
                        details = stringResource(Res.string.lower_to_split),
                    ) {
                        Stepper(
                            copies,
                            onLess = { copies -= 1 }.takeIf { copies > 1 },
                            onMore = { copies += 1 }.takeIf { copies < row.quantity },
                        )
                    }
                }
            }
            if (row.printing == null) {
                item {
                    TextButton(
                        {
                            mazzo.chooseOriginal(row, copies)
                            onClose()
                        },
                        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp).heightIn(min = 52.dp),
                        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurface),
                    ) {
                        Text(stringResource(Res.string.not_sure))
                    }
                }
            }
            items(row.printings, key = { it.key }) { printing ->
                CardRow(
                    name = printing.id,
                    details = printing.details,
                    Modifier.semantics { selected = printing == row.printing },
                    picture = CardPrinting(row.card, printing),
                    onEnlarge = mazzo::enlarge,
                    onClick = {
                        if (printing != row.printing) mazzo.choose(row, printing, copies)
                        onClose()
                    },
                ) {
                    if (printing == row.printing) RowNumber("${row.quantity}")
                }
            }
        }
    }
}

/** What to do with the tray, always at hand while it holds something. */
@Composable
fun TrayActions(mazzo: Mazzo) {
    val tray by mazzo.tray.collectAsState()
    if (tray.isEmpty()) return
    val isReady = tray.all { it.printing != null }
    Column(
        Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))
    ) {
        if (!isReady) SecondaryText(stringResource(Res.string.choose_versions_first))
        TrayButtons(mazzo, copies = tray.sumOf { it.quantity }, isReady)
    }
}

@Composable
private fun TrayButtons(mazzo: Mazzo, copies: Int, isReady: Boolean) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TextButton(
            mazzo::discardTray,
            Modifier.heightIn(min = 52.dp),
            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurface),
        ) {
            Text(stringResource(Res.string.discard))
        }
        Button(
            mazzo::addTray,
            Modifier.weight(1f).heightIn(min = 52.dp),
            enabled = isReady,
            shape = RoundedCornerShape(12.dp),
        ) {
            Text(stringResource(Res.string.add_to_collection, copies), fontWeight = FontWeight.Bold)
        }
    }
}
