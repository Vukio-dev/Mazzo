package com.vukio.mazzo

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import com.vukio.mazzo.resources.Res
import com.vukio.mazzo.resources.also_in
import com.vukio.mazzo.resources.back
import com.vukio.mazzo.resources.copies
import com.vukio.mazzo.resources.create
import com.vukio.mazzo.resources.deck_is_empty
import com.vukio.mazzo.resources.deck_name
import com.vukio.mazzo.resources.decks
import com.vukio.mazzo.resources.delete
import com.vukio.mazzo.resources.delete_deck_explained
import com.vukio.mazzo.resources.delete_deck_title
import com.vukio.mazzo.resources.done
import com.vukio.mazzo.resources.missing
import com.vukio.mazzo.resources.new_deck
import com.vukio.mazzo.resources.no_cards_found
import com.vukio.mazzo.resources.no_decks
import com.vukio.mazzo.resources.nothing_missing
import com.vukio.mazzo.resources.rename
import com.vukio.mazzo.resources.save
import com.vukio.mazzo.resources.search_to_add
import com.vukio.mazzo.resources.see_as_grid
import com.vukio.mazzo.resources.see_as_list
import com.vukio.mazzo.resources.you_have
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/** Every Deck, with the art of its Leader. */
@Composable
fun DecksScreen(mazzo: Mazzo, padding: PaddingValues) {
    val decks by mazzo.decks.collectAsState()
    var isCreating by rememberSaveable { mutableStateOf(false) }
    Page(stringResource(Res.string.decks), padding) {
        item { MainButton(stringResource(Res.string.new_deck), mainButtonPlace, isEnabled = true) { isCreating = true } }
        if (decks?.isEmpty() == true) item { SecondaryText(stringResource(Res.string.no_decks)) }
        items(decks.orEmpty(), key = { it.id }) { deck ->
            Column(
                Modifier
                    .padding(horizontal = 20.dp, vertical = 10.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { mazzo.open(OpenDeck(deck.id)) }
                    .padding(bottom = 6.dp),
            ) {
                LeaderArt(deck.leader?.picture, Modifier.clip(RoundedCornerShape(12.dp)))
                Text(
                    deck.name,
                    Modifier.padding(top = 8.dp),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                )
                DeckSummary(deck)
            }
        }
    }
    if (isCreating) {
        NameDialog(Res.string.new_deck, Res.string.create, name = "", onName = mazzo::createDeck, onClose = { isCreating = false })
    }
}

/** The Format, how far the Deck is from finished and what is missing. */
@Composable
private fun DeckSummary(deck: Deck) {
    States {
        Text(
            "${deck.format} · ${deck.counter}",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium,
        )
        when {
            deck.missing > 0 -> StateText(MazzoIcons.Info, stringResource(Res.string.missing, deck.missing))
            !deck.isEmpty -> StateText(MazzoIcons.Check, stringResource(Res.string.nothing_missing))
        }
    }
}

/** A Deck to build: its Cards as rows or as a grid of pictures, and a search to add more. */
@Composable
fun DeckScreen(mazzo: Mazzo, id: String, padding: PaddingValues) {
    val decks by mazzo.decks.collectAsState()
    val deck = decks?.find { it.id == id } ?: return
    var query by rememberSaveable { mutableStateOf("") }
    var isGrid by rememberSaveable { mutableStateOf(false) }
    var isRenaming by rememberSaveable { mutableStateOf(false) }
    var isDeleting by rememberSaveable { mutableStateOf(false) }
    val gridState = rememberLazyGridState()
    val isSearching = query.isNotBlank()
    // Null until the first search ends. While typing, the last results stay until the next ones arrive.
    val results by produceState<List<DeckCard>?>(null, query) {
        if (isSearching) mazzo.searchForDeck(id, query).collect { value = it } else value = null
    }
    NavigationBackHandler(
        state = rememberNavigationEventState(NavigationEventInfo.None),
        isBackEnabled = isSearching,
        onBackCompleted = { query = "" },
    )

    LazyVerticalGrid(
        GridCells.Adaptive(minSize = 104.dp),
        Modifier.fillMaxSize().padding(top = padding.calculateTopPadding()),
        gridState,
        contentPadding = padding.withoutTop(),
    ) {
        fullWidth {
            Column {
                IconButton(mazzo::goBack, Modifier.padding(start = 8.dp)) {
                    Icon(MazzoIcons.Previous.outline, contentDescription = stringResource(Res.string.back))
                }
                // Out of the way of the results.
                if (!isSearching) LeaderArt(deck.leader?.picture)
                PageTitle(deck.name)
                Column(Modifier.padding(horizontal = 20.dp)) { DeckSummary(deck) }
                SearchField(
                    query,
                    onQuery = {
                        query = it
                        gridState.requestScrollToItem(0)
                    },
                    label = stringResource(Res.string.search_to_add),
                )
                FlowRow(Modifier.padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (isSearching) {
                        RowButton(stringResource(Res.string.done)) { query = "" }
                    } else {
                        RowButton(stringResource(if (isGrid) Res.string.see_as_list else Res.string.see_as_grid)) {
                            isGrid = !isGrid
                        }
                        RowButton(stringResource(Res.string.rename)) { isRenaming = true }
                        RowButton(stringResource(Res.string.delete)) { isDeleting = true }
                    }
                }
            }
        }
        if (isSearching) {
            if (results?.isEmpty() == true) fullWidth { SecondaryText(stringResource(Res.string.no_cards_found)) }
            rows(results.orEmpty(), id, mazzo)
        } else {
            if (deck.leaderRows.isEmpty() && deck.main.isEmpty()) fullWidth { SecondaryText(stringResource(Res.string.deck_is_empty)) }
            section(Section.Leader, deck.leaderRows, isGrid, id, mazzo)
            section(Section.Main, deck.main, isGrid, id, mazzo)
        }
    }
    if (isRenaming) {
        NameDialog(
            Res.string.rename,
            Res.string.save,
            deck.name,
            onName = { mazzo.renameDeck(id, it) },
            onClose = { isRenaming = false },
        )
    }
    if (isDeleting) {
        Question(
            title = stringResource(Res.string.delete_deck_title, deck.name),
            text = stringResource(Res.string.delete_deck_explained),
            onCancel = { isDeleting = false },
        ) {
            DialogButton(stringResource(Res.string.delete), isDestructive = true) { mazzo.deleteDeck(id) }
        }
    }
}

private fun LazyGridScope.fullWidth(content: @Composable () -> Unit) =
    item(span = { GridItemSpan(maxLineSpan) }) { content() }

/** Nothing if the Section is empty. */
private fun LazyGridScope.section(section: Section, all: List<DeckCard>, isGrid: Boolean, deck: String, mazzo: Mazzo) {
    // Those without Copies stay only where − could hit another row.
    val cards = if (isGrid) all.filter { it.quantity > 0 } else all
    if (cards.isEmpty()) return
    fullWidth {
        Text(
            section.name,
            Modifier.padding(start = 20.dp, top = 22.dp, end = 20.dp, bottom = 6.dp).semantics { heading() },
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
        )
    }
    if (isGrid) items(cards, key = { it.card.number }) { GridCard(it, mazzo) } else rows(cards, deck, mazzo)
}

private fun LazyGridScope.rows(cards: List<DeckCard>, deck: String, mazzo: Mazzo) =
    items(cards, key = { it.card.number }, span = { GridItemSpan(maxLineSpan) }) { row ->
        // A grid places the parts of an item on top of each other.
        Column {
            CardRow(
                name = row.card.name,
                details = row.card.number,
                picture = row.picture,
                onEnlarge = mazzo::enlarge,
                below = { Ownership(row) },
            ) {
                Stepper(
                    row.quantity,
                    onLess = { mazzo.takeFromDeck(deck, row.card) }.takeIf { row.quantity > 0 },
                    // Another tap would only put the same Leader again.
                    onMore = { mazzo.putInDeck(deck, row.card) }.takeIf { row.section != Section.Leader || row.quantity == 0 },
                )
            }
        }
    }

/** A Card as its picture, with its quantity below. */
@Composable
private fun GridCard(row: DeckCard, mazzo: Mazzo) {
    val quantityLabel = stringResource(Res.string.copies, row.quantity)
    Column(Modifier.padding(4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        row.picture?.let { picture ->
            CardPicture(picture, Modifier.fillMaxWidth(), onClick = { mazzo.enlarge(picture.printing) })
        }
        RowNumber("${row.quantity}", Modifier.semantics { contentDescription = quantityLabel })
        Ownership(row)
    }
}

/** How many Copies the player owns and lacks, and which other Decks need them. */
@Composable
private fun Ownership(row: DeckCard) {
    States {
        StateText(if (row.owned > 0) MazzoIcons.Check else MazzoIcons.Close, stringResource(Res.string.you_have, row.owned))
        if (row.missing > 0) StateText(MazzoIcons.Info, stringResource(Res.string.missing, row.missing))
        if (row.alsoIn.isNotEmpty()) StateText(MazzoIcons.Decks, stringResource(Res.string.also_in, row.alsoIn.joinToString(", ")))
    }
}

@Composable
private fun States(states: @Composable () -> Unit) = FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) { states() }

/** Asks for the name of a Deck, which cannot be blank. */
@Composable
private fun NameDialog(title: StringResource, action: StringResource, name: String, onName: (String) -> Unit, onClose: () -> Unit) {
    var text by rememberSaveable { mutableStateOf(name) }
    Question(
        title = stringResource(title),
        onCancel = onClose,
        content = { MazzoTextField(text, onText = { text = it }, label = stringResource(Res.string.deck_name)) },
    ) {
        DialogButton(stringResource(action), isEnabled = text.isNotBlank()) {
            onName(text)
            onClose()
        }
    }
}
