package com.vukio.mazzo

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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.vukio.mazzo.resources.Res
import com.vukio.mazzo.resources.cards_on_the_way
import com.vukio.mazzo.resources.number_on_the_way
import com.vukio.mazzo.resources.on_the_way
import com.vukio.mazzo.resources.remove_on_the_way
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/** What is on the way, by Printing, to lower or remove. */
@Composable
fun OnTheWayScreen(mazzo: Mazzo, padding: PaddingValues) {
    val cards by mazzo.onTheWay.collectAsState()
    val rows = cards.flatMap { row -> row.copiesByPrinting.map { row.card to it } }
    val title = stringResource(Res.string.on_the_way)
    val quantity = cards.sumOf { it.copies }
    val gridState = rememberLazyGridState()
    Column(Modifier.padding(top = padding.calculateTopPadding())) {
        val count = pluralStringResource(Res.plurals.cards_on_the_way, quantity, quantity)
        BackRow(mazzo::goBack, actions = emptyList(), title, count, gridState.isTitleGone())
        LazyVerticalGrid(GridCells.Fixed(1), Modifier.fillMaxSize(), gridState, contentPadding = padding.forGrid()) {
            fullWidth { PageTitle(title) }
            fullWidthItems(rows, key = { (_, copies) -> copies.printing.key }) { (card, copies) ->
                val (printing, quantity) = copies
                val name = "${card.name}, ${printing.idAndDetails}"
                CardRow(
                    name = card.name,
                    details = printing.idAndDetails,
                    picture = CardPrinting(card, printing),
                    onEnlarge = mazzo::enlarge,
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
}
