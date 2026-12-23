package com.vukio.mazzo

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.vukio.mazzo.resources.Res
import com.vukio.mazzo.resources.add_cards
import com.vukio.mazzo.resources.add_to_collection
import com.vukio.mazzo.resources.close
import com.vukio.mazzo.resources.discard
import com.vukio.mazzo.resources.in_tray
import com.vukio.mazzo.resources.name_or_number
import com.vukio.mazzo.resources.no_cards_found
import com.vukio.mazzo.resources.put_in_tray
import com.vukio.mazzo.resources.tray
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
                items(results.orEmpty(), key = { it.key }) { printing ->
                    PrintingRow(
                        printing,
                        inTray = tray[printing] ?: 0,
                        Modifier.clickable(onClickLabel = stringResource(Res.string.put_in_tray)) {
                            mazzo.putInTray(printing)
                        },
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
                items(tray.toList(), key = { (printing) -> printing.key }) { (printing, quantity) ->
                    PrintingRow(printing, inTray = quantity)
                }
            }
        }
    }
}

private val CardPrinting.key get() = "${printing.language}/${printing.id}"

@Composable
private fun SearchField(query: String, onQuery: (String) -> Unit) {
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
private fun PrintingRow(cardPrinting: CardPrinting, inTray: Int, modifier: Modifier = Modifier) {
    val (card, printing) = cardPrinting
    val inTrayLabel = stringResource(Res.string.in_tray, inTray)
    CardRow(
        name = card.name,
        details = "${printing.id} · ${printing.rarity.replace(wordStart, " ")} · ${printing.product}",
        modifier = modifier,
    ) {
        if (inTray > 0) RowNumber("$inTray", Modifier.semantics { contentDescription = inTrayLabel })
    }
}

/** The source writes `SuperRare`. */
private val wordStart = Regex("(?<=[a-z])(?=[A-Z])")

/** What to do with the tray, always at hand while it holds something. */
@Composable
fun TrayActions(mazzo: Mazzo) {
    val tray by mazzo.tray.collectAsState()
    if (tray.isEmpty()) return
    Row(
        Modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))
            .padding(horizontal = 20.dp, vertical = 10.dp),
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
        Button(mazzo::addTray, Modifier.weight(1f).heightIn(min = 52.dp), shape = RoundedCornerShape(12.dp)) {
            Text(stringResource(Res.string.add_to_collection, tray.values.sum()), fontWeight = FontWeight.Bold)
        }
    }
}
