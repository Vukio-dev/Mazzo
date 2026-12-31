package dev.vukio.mazzo

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.vukio.mazzo.resources.Res
import dev.vukio.mazzo.resources.cards_on_the_way
import dev.vukio.mazzo.resources.everything_has_arrived
import dev.vukio.mazzo.resources.everything_has_arrived_explained
import dev.vukio.mazzo.resources.number_on_the_way
import dev.vukio.mazzo.resources.on_the_way
import dev.vukio.mazzo.resources.remove_on_the_way
import dev.vukio.mazzo.resources.they_have_arrived
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/** What is on the way, by Printing, to move to the Collection when it arrives, to lower or to remove. */
@Composable
fun OnTheWayScreen(mazzo: Mazzo, padding: PaddingValues) {
    val cards by mazzo.onTheWay.collectAsState()
    val rows = cards.flatMap { row -> row.copiesByPrinting.map { row.card to it } }
    val title = stringResource(Res.string.on_the_way)
    val quantity = cards.sumOf { it.copies }
    val gridState = rememberLazyGridState()
    var isAskingAll by rememberSaveable { mutableStateOf(false) }
    val count = pluralStringResource(Res.plurals.cards_on_the_way, quantity, quantity)
    Column(Modifier.padding(top = padding.calculateTopPadding())) {
        BackRow(mazzo::goBack, actions = emptyList(), title, count, gridState.isTitleGone())
        LazyVerticalGrid(GridCells.Fixed(1), Modifier.fillMaxSize(), gridState, contentPadding = padding.forGrid()) {
            fullWidth { PageTitle(title) }
            if (rows.isNotEmpty()) {
                fullWidth {
                    ButtonLine(Modifier.padding(horizontal = 20.dp)) {
                        RowButton(stringResource(Res.string.everything_has_arrived)) { isAskingAll = true }
                    }
                }
            }
            fullWidthItems(rows, key = { (_, copies) -> copies.printing.key }) { (card, copies) ->
                val (printing, quantity) = copies
                val name = "${card.name}, ${printing.idAndDetails}"
                CardRow(
                    name = card.name,
                    details = printing.idAndDetails,
                    picture = CardPrinting(card, printing),
                    onEnlarge = mazzo::enlarge,
                    below = { TheyHaveArrived(mazzo, name, printing, quantity) },
                ) {
                    Column(horizontalAlignment = Alignment.End) {
                        MoreMenu(name, listOf(stringResource(Res.string.remove_on_the_way) to { mazzo.changeOnTheWay(printing, -quantity) }))
                        Stepper(
                            name,
                            quantity,
                            onLess = { mazzo.changeOnTheWay(printing, -1) },
                            onMore = { mazzo.changeOnTheWay(printing, 1) },
                            copies = stringResource(Res.string.number_on_the_way, quantity),
                        )
                    }
                }
            }
        }
    }
    if (isAskingAll) {
        // Nothing moves them back at once.
        val everything = stringResource(Res.string.everything_has_arrived)
        val explained = pluralStringResource(Res.plurals.everything_has_arrived_explained, quantity, quantity)
        Question(everything, explained, onCancel = { isAskingAll = false }) {
            DialogButton(everything) {
                isAskingAll = false
                mazzo.arriveAll()
            }
        }
    }
}

/** Asks how many of the [quantity] on the way arrived, all of them unless the player lowers it. */
@Composable
fun TheyHaveArrived(mazzo: Mazzo, name: String, printing: Printing, quantity: Int) {
    var isAsking by rememberSaveable(printing.key) { mutableStateOf(false) }
    val text = stringResource(Res.string.they_have_arrived)
    ButtonLine { RowButton(text) { isAsking = true } }
    if (!isAsking) return
    var arrived by rememberSaveable(printing.key) { mutableStateOf(quantity) }
    // Fewer can be left by now, after a sync.
    val copies = arrived.coerceAtMost(quantity)
    Question(
        text,
        onCancel = { isAsking = false },
        content = {
            Stepper(
                name,
                copies,
                onLess = { arrived = copies - 1 }.takeIf { copies > 1 },
                onMore = { arrived = copies + 1 }.takeIf { copies < quantity },
                copies = stringResource(Res.string.number_on_the_way, copies),
            )
        },
    ) {
        DialogButton(text) {
            isAsking = false
            mazzo.arrive(printing, copies)
        }
    }
}
