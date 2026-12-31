package com.vukio.mazzo

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.vukio.mazzo.resources.Res
import com.vukio.mazzo.resources.about_cost
import com.vukio.mazzo.resources.about_prices
import com.vukio.mazzo.resources.add_cards_to_be_close
import com.vukio.mazzo.resources.almost_build
import com.vukio.mazzo.resources.cheapest_to_finish
import com.vukio.mazzo.resources.copies
import com.vukio.mazzo.resources.fewest_lacking
import com.vukio.mazzo.resources.language
import com.vukio.mazzo.resources.looking_for_tournament_decks
import com.vukio.mazzo.resources.more_with_this_leader
import com.vukio.mazzo.resources.no_tournament_decks
import com.vukio.mazzo.resources.no_tournament_decks_of_colour
import com.vukio.mazzo.resources.nothing_is_close
import com.vukio.mazzo.resources.nothing_missing
import com.vukio.mazzo.resources.save
import com.vukio.mazzo.resources.save_deck
import com.vukio.mazzo.resources.sort_by
import com.vukio.mazzo.resources.tournament_credit
import com.vukio.mazzo.resources.tournament_decks_unreachable
import com.vukio.mazzo.resources.try_again
import com.vukio.mazzo.resources.you_lack
import com.vukio.mazzo.resources.you_lack_with_on_the_way
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/** The Tournament Decks that the player is closest to: the best one of each Leader, with the rest behind a button. */
@Composable
fun TournamentDecksScreen(mazzo: Mazzo, padding: PaddingValues) {
    val decks by mazzo.tournamentDecks.collectAsState()
    val browsing by mazzo.tournamentBrowsing.collectAsState()
    /** The numbers of the Leaders with all their lists in sight. */
    var expanded by rememberSaveable { mutableStateOf(emptyList<String>()) }
    val gridState = rememberLazyGridState()
    val title = stringResource(Res.string.almost_build)
    val credit = (decks as? TournamentDecks.Ready)?.let { stringResource(Res.string.tournament_credit, it.source.name) }

    Column(Modifier.padding(top = padding.calculateTopPadding())) {
        BackRow(mazzo::goBack, emptyList(), title, credit.orEmpty(), gridState.isTitleGone())
        LazyVerticalGrid(GridCells.Fixed(1), Modifier.fillMaxSize(), gridState, contentPadding = padding.forGrid()) {
            fullWidth { PageTitle(title) }
            when (val decks = decks) {
                TournamentDecks.Loading -> fullWidth { SecondaryText(stringResource(Res.string.looking_for_tournament_decks)) }
                TournamentDecks.None -> fullWidth { SecondaryText(stringResource(Res.string.no_tournament_decks)) }
                TournamentDecks.Unreachable -> fullWidth {
                    Problem(stringResource(Res.string.tournament_decks_unreachable))
                    MainButton(
                        stringResource(Res.string.try_again), mainButtonPlace, isEnabled = true, onClick = mazzo::downloadTournamentDecksAgain,
                    )
                }
                is TournamentDecks.Ready -> {
                    fullWidth {
                        Credit(decks.source)
                        BrowsingChoices(browsing, decks, mazzo::browseTournamentDecks)
                        when {
                            decks.leaders.isEmpty() -> SecondaryText(stringResource(Res.string.no_tournament_decks_of_colour))
                            decks.isCollectionEmpty -> SecondaryText(stringResource(Res.string.add_cards_to_be_close))
                            decks.isFar -> SecondaryText(stringResource(Res.string.nothing_is_close))
                        }
                    }
                    fun open(result: TournamentResult) = mazzo.open(OpenTournamentDeck(result.deck, decks.source, decks.prices))
                    fullWidthItems(decks.leaders, key = { it.first().leader.number }) { ofLeader ->
                        val best = ofLeader.first()
                        val number = best.leader.number
                        BestResult(best, onClick = { open(best) })
                        val others = ofLeader.size - 1
                        if (number in expanded) {
                            ofLeader.drop(1).forEach { OtherResult(it, mazzo, onClick = { open(it) }) }
                        } else if (others > 0) {
                            ButtonLine(Modifier.padding(horizontal = 20.dp)) {
                                RowButton(stringResource(Res.string.more_with_this_leader, others)) { expanded = expanded + number }
                            }
                        }
                    }
                }
            }
        }
    }
}

private val orderNames = mapOf(
    TournamentOrder.FewestLacking to Res.string.fewest_lacking,
    TournamentOrder.Cheapest to Res.string.cheapest_to_finish,
)

/** The order and the colours of the Leaders. Without prices, there is no order by cost. */
@Composable
private fun BrowsingChoices(browsing: TournamentBrowsing, decks: TournamentDecks.Ready, browse: (TournamentBrowsing) -> Unit) {
    Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 12.dp)) {
        Choices(
            Res.string.sort_by,
            orderNames.keys,
            setOf(decks.order),
            { stringResource(orderNames.getValue(it)) },
            isEnabled = { it != TournamentOrder.Cheapest || decks.prices.isNotEmpty() },
        ) {
            browse(browsing.copy(order = it))
        }
        if (decks.prices.isNotEmpty()) SmallText(stringResource(Res.string.about_prices))
        ColourChoices(browsing.colours) { browse(browsing.copy(colours = it)) }
    }
}

@Composable
private fun BestResult(result: TournamentResult, onClick: () -> Unit) {
    Column(
        Modifier
            .padding(horizontal = 20.dp, vertical = 12.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(bottom = 8.dp),
    ) {
        LeaderArt(result.picture, result.leader.name, Modifier.clip(RoundedCornerShape(12.dp)))
        Text(
            result.leader.name,
            Modifier.padding(top = 8.dp),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
        )
        Lacking(result.onTheWay, result.fromFriends, result.toBuy, result.cost)
        SmallText(result.deck.played())
    }
}

/** Another list of a Leader whose art is already above. */
@Composable
private fun OtherResult(result: TournamentResult, mazzo: Mazzo, onClick: () -> Unit) = CardRow(
    name = result.leader.name,
    details = result.deck.played(),
    picture = result.picture,
    onEnlarge = mazzo::enlarge,
    onClick = onClick,
    below = { Lacking(result.onTheWay, result.fromFriends, result.toBuy, result.cost) },
    opensScreen = true,
) {}

/** The whole list of a Tournament Deck, which can only be read or saved as a Deck. */
@Composable
fun TournamentDeckScreen(mazzo: Mazzo, screen: OpenTournamentDeck, padding: PaddingValues) {
    val (list, source, prices) = screen
    val shown by produceState<Deck?>(null, list) { mazzo.tournamentDeck(list).collect { value = it } }
    val deck = shown ?: return
    var isSaving by rememberSaveable { mutableStateOf(false) }
    val gridState = rememberLazyGridState()

    Column(Modifier.padding(top = padding.calculateTopPadding())) {
        BackRow(mazzo::goBack, emptyList(), deck.name, list.played(), gridState.isTitleGone())
        LazyVerticalGrid(GridCells.Fixed(1), Modifier.fillMaxSize(), gridState, contentPadding = padding.forGrid()) {
            fullWidth {
                LeaderArt(deck.leader?.picture, deck.name, leaderArtPlace)
                PageTitle(deck.name)
            }
            fullWidth {
                Column(Modifier.padding(horizontal = 20.dp)) {
                    SmallText(list.played())
                    val onTheWay = deck.copiesOnTheWay
                    Lacking(onTheWay, deck.missing - onTheWay - deck.copiesToBuy, deck.copiesToBuy, deck.buyTotal(prices))
                }
                Credit(source)
                MainButton(stringResource(Res.string.save_deck), mainButtonPlace, isEnabled = true, onClick = { isSaving = true })
            }
            for ((section, rows) in listOf(Section.Leader to deck.leaderRows, Section.Main to deck.main)) {
                fullWidth { SectionTitle(section.name) }
                fullWidthItems(rows, key = { it.card.number }) { ListedCard(it, mazzo) }
            }
        }
    }
    if (isSaving) {
        NameDialog(
            Res.string.save_deck,
            Res.string.save,
            deck.name,
            onName = { mazzo.saveTournamentDeck(list, it) },
            onClose = { isSaving = false },
        )
    }
}

@Composable
private fun ListedCard(row: DeckCard, mazzo: Mazzo) {
    val quantityLabel = stringResource(Res.string.copies, row.quantity)
    CardRow(
        name = row.card.name,
        details = row.card.number,
        picture = row.picture,
        onEnlarge = mazzo::enlarge,
        below = { CardStates(row) },
    ) {
        RowNumber("${row.quantity}", Modifier.semantics { contentDescription = quantityLabel })
    }
}

/** Who published the lists, which opens their page. */
@Composable
private fun Credit(source: TournamentSource) {
    val browser = LocalUriHandler.current
    Column(Modifier.padding(horizontal = 20.dp)) {
        RowButton(stringResource(Res.string.tournament_credit, source.name)) { browser.openUri(source.link) }
    }
}

/** How many Copies the player lacks, where they can come from and, if it is known, what buying the rest costs. */
@Composable
private fun Lacking(onTheWay: Int, fromFriends: Int, toBuy: Int, cost: BuyTotal?) {
    val lacking = onTheWay + fromFriends + toBuy
    if (lacking == 0) StateText(MazzoIcons.Check, stringResource(Res.string.nothing_missing))
    else {
        val copies =
            if (onTheWay == 0) pluralStringResource(Res.plurals.you_lack, lacking, lacking, fromFriends, toBuy)
            else pluralStringResource(Res.plurals.you_lack_with_on_the_way, lacking, lacking, onTheWay, fromFriends, toBuy)
        StateText(MazzoIcons.Info, if (cost == null) copies else "$copies, ${costText(cost, Res.string.about_cost)}")
    }
}

/** The event, the placing and the date. */
@Composable
private fun TournamentDeck.played() =
    listOf(event, placing, dateText(time, stringResource(Res.string.language))).filter { it.isNotBlank() }.joinToString(" · ")
