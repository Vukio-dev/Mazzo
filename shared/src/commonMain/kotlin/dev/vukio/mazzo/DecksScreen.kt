package dev.vukio.mazzo

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SecondaryScrollableTabRow
import androidx.compose.material3.SecondaryTabRow
import androidx.compose.material3.Tab as TopTab
import androidx.compose.material3.TabIndicatorScope
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import dev.vukio.mazzo.resources.Res
import dev.vukio.mazzo.resources.about_prices
import dev.vukio.mazzo.resources.almost_build
import dev.vukio.mazzo.resources.also_in
import dev.vukio.mazzo.resources.banned
import dev.vukio.mazzo.resources.banned_pair
import dev.vukio.mazzo.resources.build
import dev.vukio.mazzo.resources.buy
import dev.vukio.mazzo.resources.buy_copies
import dev.vukio.mazzo.resources.by_name
import dev.vukio.mazzo.resources.card_gone
import dev.vukio.mazzo.resources.cards_without_price
import dev.vukio.mazzo.resources.cheapest_to_finish
import dev.vukio.mazzo.resources.clear_filters
import dev.vukio.mazzo.resources.copies
import dev.vukio.mazzo.resources.copy_list
import dev.vukio.mazzo.resources.copy_list_explained
import dev.vukio.mazzo.resources.create
import dev.vukio.mazzo.resources.deck_is_empty
import dev.vukio.mazzo.resources.deck_name
import dev.vukio.mazzo.resources.decks
import dev.vukio.mazzo.resources.delete
import dev.vukio.mazzo.resources.delete_deck_explained
import dev.vukio.mazzo.resources.delete_deck_title
import dev.vukio.mazzo.resources.done
import dev.vukio.mazzo.resources.euros
import dev.vukio.mazzo.resources.export
import dev.vukio.mazzo.resources.fewest_cards_left
import dev.vukio.mazzo.resources.filter
import dev.vukio.mazzo.resources.filter_on
import dev.vukio.mazzo.resources.friend_copies
import dev.vukio.mazzo.resources.from_day
import dev.vukio.mazzo.resources.get
import dev.vukio.mazzo.resources.hide_not_legal
import dev.vukio.mazzo.resources.language
import dev.vukio.mazzo.resources.list_copied
import dev.vukio.mazzo.resources.missing
import dev.vukio.mazzo.resources.new_deck
import dev.vukio.mazzo.resources.newest
import dev.vukio.mazzo.resources.no_cards_found
import dev.vukio.mazzo.resources.no_decks
import dev.vukio.mazzo.resources.not_in_standard
import dev.vukio.mazzo.resources.not_released_yet
import dev.vukio.mazzo.resources.nothing_missing
import dev.vukio.mazzo.resources.number_on_the_way
import dev.vukio.mazzo.resources.only_not_legal
import dev.vukio.mazzo.resources.open_in_oplaytcg
import dev.vukio.mazzo.resources.open_in_oplaytcg_explained
import dev.vukio.mazzo.resources.over_copy_limit
import dev.vukio.mazzo.resources.own_deck_rule
import dev.vukio.mazzo.resources.paste_deck
import dev.vukio.mazzo.resources.play_in
import dev.vukio.mazzo.resources.prices_need_connection
import dev.vukio.mazzo.resources.problems
import dev.vukio.mazzo.resources.problems_title
import dev.vukio.mazzo.resources.rename
import dev.vukio.mazzo.resources.restricted
import dev.vukio.mazzo.resources.rule_changes
import dev.vukio.mazzo.resources.rule_changes_soon
import dev.vukio.mazzo.resources.save
import dev.vukio.mazzo.resources.search_to_add
import dev.vukio.mazzo.resources.see_as_grid
import dev.vukio.mazzo.resources.see_as_list
import dev.vukio.mazzo.resources.see_problems
import dev.vukio.mazzo.resources.show_not_legal
import dev.vukio.mazzo.resources.sort_by
import dev.vukio.mazzo.resources.too_many_cards
import dev.vukio.mazzo.resources.whole_euros
import dev.vukio.mazzo.resources.wrong_colour
import dev.vukio.mazzo.resources.you_have
import kotlinx.coroutines.flow.first
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/** Far below the size of a Deck that the server accepts. */
private const val LONGEST_DECK_NAME = 100

/** The art of a Leader over its Deck, with the corners and the margin that it has in the list of Decks. */
val leaderArtPlace = Modifier.padding(horizontal = 20.dp).clip(RoundedCornerShape(12.dp))

/** Every Deck, with the art of its Leader. */
@Composable
fun DecksScreen(mazzo: Mazzo, padding: PaddingValues) {
    val list by mazzo.deckList.collectAsState()
    val decks = list?.decks
    val paste = rememberPaste()
    Page(stringResource(Res.string.decks), padding) {
        item {
            // As tall as the taller one, if the text of the other needs fewer lines.
            Row(mainButtonPlace.height(IntrinsicSize.Min), Arrangement.spacedBy(8.dp)) {
                val half = Modifier.weight(1f).fillMaxHeight()
                MainButton(stringResource(Res.string.new_deck), half, isEnabled = true, onClick = mazzo::nameNewDeck)
                Box(half, propagateMinConstraints = true) {
                    RowButton(stringResource(Res.string.paste_deck)) { mazzo.editDeckText(paste().orEmpty()) }
                }
            }
            // As tall as the ones above.
            Box(
                Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, bottom = 12.dp).heightIn(min = 52.dp),
                propagateMinConstraints = true,
            ) {
                RowButton(stringResource(Res.string.almost_build), mazzo::openTournamentDecks)
            }
        }
        list?.takeIf { it.decks.size > 1 }?.let { item { OrderChoices(it, mazzo::orderDecks) } }
        if (decks?.isEmpty() == true) item { SecondaryText(stringResource(Res.string.no_decks)) }
        items(decks.orEmpty(), key = { it.id }) { deck ->
            Column(
                Modifier
                    .padding(horizontal = 20.dp, vertical = 12.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { mazzo.open(OpenDeck(deck.id)) }
                    .padding(bottom = 8.dp),
            ) {
                LeaderArt(deck.leader?.picture, deck.leader?.card?.name, Modifier.clip(RoundedCornerShape(12.dp)))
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
}

private val orderNames = mapOf(
    DeckOrder.Name to Res.string.by_name,
    DeckOrder.Newest to Res.string.newest,
    DeckOrder.FewestCardsLeft to Res.string.fewest_cards_left,
    DeckOrder.Cheapest to Res.string.cheapest_to_finish,
)

/** The order of the Decks. By cost it says where the prices come from, or that they did not arrive. */
@Composable
private fun OrderChoices(list: DeckList, order: (DeckOrder) -> Unit) {
    Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 12.dp)) {
        Choices(Res.string.sort_by, orderNames.keys, setOf(list.order), { stringResource(orderNames.getValue(it)) }, onTap = order)
        if (list.order == DeckOrder.Cheapest) {
            SmallText(stringResource(if (list.lacksPrices) Res.string.prices_need_connection else Res.string.about_prices))
        }
    }
}

/** Asks for the name of a new Deck. */
@Composable
fun NewDeckDialog(mazzo: Mazzo) =
    NameDialog(Res.string.new_deck, Res.string.create, name = "", onName = mazzo::createDeck, onClose = mazzo::stopNamingDeck)

/** The Format, how far the Deck is from finished, what is missing and whether it breaks a rule or soon will. */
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
            deck.isReady -> StateText(MazzoIcons.Check, stringResource(Res.string.nothing_missing))
            !deck.isEmpty -> SmallText(stringResource(Res.string.nothing_missing))
        }
        deck.copiesOnTheWay.let { if (it > 0) StateText(MazzoIcons.Info, stringResource(Res.string.number_on_the_way, it)) }
        if (deck.problems.isNotEmpty()) StateText(MazzoIcons.Warning, stringResource(Res.string.problems, deck.problems.size))
        if (deck.notices.isNotEmpty()) StateText(MazzoIcons.Info, stringResource(Res.string.rule_changes_soon, deck.notices.size))
    }
}

/** A Deck. Build has its Cards as rows or as a grid of pictures, and a search to add more. Get has those to ask Friends for and to buy. */
@Composable
fun DeckScreen(mazzo: Mazzo, id: String, padding: PaddingValues, onMessage: (String) -> Unit) {
    val decks by mazzo.decks.collectAsState()
    val deck = decks?.find { it.id == id } ?: return
    /** The text and the filters of the search of cards to add. */
    var search by rememberSaveable(stateSaver = searchSaver) { mutableStateOf(Browsing()) }
    var isFiltering by rememberSaveable { mutableStateOf(false) }
    val options by mazzo.catalogueFilters.collectAsState(emptyList())
    var isGetting by rememberSaveable { mutableStateOf(false) }
    var isGrid by rememberSaveable { mutableStateOf(false) }
    var isRenaming by rememberSaveable { mutableStateOf(false) }
    var isDeleting by rememberSaveable { mutableStateOf(false) }
    var isExporting by rememberSaveable { mutableStateOf(false) }
    var isShowingProblems by rememberSaveable { mutableStateOf(false) }
    var withIllegal by rememberSaveable { mutableStateOf(false) }
    val gridState = rememberLazyGridState()
    val isSearching = search.text.isNotBlank() || search.filters > 0
    val suggested = options.suggested(search.text, search)

    fun browse(change: Browsing) {
        search = change
        gridState.requestScrollToItem(0)
    }
    val focus = LocalFocusManager.current
    /** Whether the search finds nothing only because it leaves out what is not Legal. */
    var hasHidden by remember { mutableStateOf(false) }
    // Null until the first search ends. While typing, the last results stay until the next ones arrive.
    val results by produceState<List<DeckCard>?>(null, search, withIllegal) {
        if (isSearching) mazzo.searchForDeck(id, search, withIllegal).collect {
            hasHidden = it.isEmpty() && !withIllegal && mazzo.searchForDeck(id, search, withIllegal = true).first().isNotEmpty()
            value = it
        } else value = null
    }
    val buying = rememberBuying(mazzo, id, isOpen = isGetting)
    NavigationBackHandler(
        state = rememberNavigationEventState(NavigationEventInfo.None),
        isBackEnabled = isSearching,
        onBackCompleted = { search = Browsing() },
    )

    Column(Modifier.padding(top = padding.calculateTopPadding())) {
        val formats = Format.entries.filter { it != deck.format }.map { other ->
            stringResource(Res.string.play_in, other.name) to { mazzo.changeFormat(id, other) }
        }
        BackRow(
            mazzo::goBack,
            formats +
                (stringResource(Res.string.rename) to { isRenaming = true }) +
                (stringResource(Res.string.delete) to { isDeleting = true }),
            deck.name,
            "${deck.format} · ${deck.counter}",
            gridState.isTitleGone(),
        ) {
            if (!deck.isEmpty) {
                IconButton({ isExporting = true }) {
                    Icon(MazzoIcons.Export.outline, contentDescription = stringResource(Res.string.export))
                }
            }
        }
        LazyVerticalGrid(
            GridCells.Adaptive(minSize = 104.dp),
            Modifier.fillMaxSize(),
            gridState,
            contentPadding = padding.forGrid(),
        ) {
            fullWidth {
                // Out of the way of the results.
                if (!isSearching) LeaderArt(deck.leader?.picture, deck.leader?.card?.name, leaderArtPlace)
                PageTitle(deck.name)
            }
            fullWidth {
                Column {
                    Column(Modifier.padding(horizontal = 20.dp)) {
                        DeckSummary(deck)
                        if (deck.problems.isNotEmpty() || deck.notices.isNotEmpty()) {
                            ButtonLine { RowButton(stringResource(Res.string.see_problems)) { isShowingProblems = true } }
                        }
                    }
                    deck.leaderRule?.takeIf { !isSearching }?.let { rule ->
                        Column(Modifier.padding(start = 20.dp, top = 8.dp, end = 20.dp)) {
                            StateText(MazzoIcons.Info, stringResource(Res.string.own_deck_rule))
                        }
                        SecondaryText(rule)
                    }
                    if (!isSearching) {
                        TopTabs(
                            listOf(stringResource(Res.string.build), stringResource(Res.string.get)), if (isGetting) 1 else 0,
                            onTab = { isGetting = it == 1 },
                        )
                    }
                    if (isGetting) return@Column
                    SearchField(
                        search.text,
                        onQuery = { browse(search.copy(text = it)) },
                        label = stringResource(Res.string.search_to_add),
                    )
                    ChosenFilters(search, ::browse, onMore = { isFiltering = true })
                    Suggestions(suggested) { browse(search.choose(it)) }
                    FlowRow(Modifier.padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        RowButton(
                            if (search.filters == 0) stringResource(Res.string.filter)
                            else stringResource(Res.string.filter_on, search.filters),
                        ) { isFiltering = true }
                        if (isSearching) {
                            RowButton(stringResource(Res.string.done)) {
                                focus.clearFocus()
                                search = Browsing()
                            }
                            if (deck.leader != null) {
                                RowButton(stringResource(if (withIllegal) Res.string.hide_not_legal else Res.string.show_not_legal)) {
                                    withIllegal = !withIllegal
                                }
                            }
                        } else {
                            RowButton(stringResource(if (isGrid) Res.string.see_as_list else Res.string.see_as_grid)) {
                                isGrid = !isGrid
                            }
                        }
                    }
                }
            }
            if (isGetting) {
                missingCards(deck, buying, mazzo)
            } else if (isSearching) {
                if (results?.isEmpty() == true && suggested.isEmpty()) {
                    fullWidth { SecondaryText(stringResource(if (hasHidden) Res.string.only_not_legal else Res.string.no_cards_found)) }
                }
                rows(results.orEmpty(), id, mazzo)
            } else {
                if (deck.leaderRows.isEmpty() && deck.main.isEmpty()) fullWidth { SecondaryText(stringResource(Res.string.deck_is_empty)) }
                section(Section.Leader, deck.leaderRows, isGrid, id, mazzo)
                section(Section.Main, deck.main, isGrid, id, mazzo)
            }
        }
    }
    BuyingSheets(deck, buying, mazzo)
    if (isFiltering) {
        FilterPanel(search, ::browse, options, onClose = { isFiltering = false }) { traitAndSetRows ->
            traitAndSetRows()
            ColourAndTypeChoices(search, ::browse)
            if (search.filters > 0) RowButton(stringResource(Res.string.clear_filters)) { browse(Browsing(text = search.text)) }
        }
    }
    if (isExporting) ExportSheet(deck, onMessage, onClose = { isExporting = false })
    if (isShowingProblems) ProblemsSheet(deck, onClose = { isShowingProblems = false })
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

private val searchSaver = listSaver<Browsing, Any>(
    save = { listOf(it.text, ArrayList(it.colours), ArrayList(it.types), ArrayList(it.sets), ArrayList(it.traits)) },
    restore = { saved ->
        fun set(index: Int) = (saved[index] as List<*>).filterIsInstance<String>().toSet()
        Browsing(saved[0] as String, set(1), set(2), set(3), set(4))
    },
)

/** Tabs with these [names] at the top of a screen, each with a badge if it has [news]. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TopTabs(names: List<String>, selected: Int, onTab: (Int) -> Unit, news: List<Int> = names.map { 0 }) {
    val measurer = rememberTextMeasurer()
    val style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
    val indicator: @Composable TabIndicatorScope.() -> Unit = {
        // The main colour hardly shows on the light page.
        TabRowDefaults.SecondaryIndicator(Modifier.tabIndicatorOffset(selected), color = MaterialTheme.colorScheme.onSurface)
    }
    val tabs = @Composable {
        names.forEachIndexed { index, name ->
            TopTab(
                index == selected,
                onClick = { onTab(index) },
                text = { TabText(name, news[index], index == selected) },
                unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    val (background, content) = Color.Transparent to MaterialTheme.colorScheme.onSurface
    BoxWithConstraints {
        // What a tab of two leaves to its name, inside the margins of the screen and its own.
        val half = with(LocalDensity.current) { ((maxWidth - 40.dp) / 2 - 32.dp).roundToPx() }
        val fitsHalves = names.size == 2 && names.all { measurer.measure(it, style).size.width <= half }
        // Two that have to scroll take almost all the width, so that both are still seen whole.
        val margin = if (names.size == 2 && !fitsHalves) 4.dp else 20.dp
        val modifier = Modifier.padding(horizontal = margin, vertical = 8.dp)
        if (fitsHalves) {
            SecondaryTabRow(selected, modifier, background, content, indicator, tabs = tabs)
        } else {
            // More do not fit side by side in a narrow screen or with large text.
            SecondaryScrollableTabRow(
                selected, modifier, containerColor = background, contentColor = content, edgePadding = 0.dp, indicator = indicator,
                tabs = tabs,
            )
        }
    }
}

@Composable
private fun TabText(text: String, news: Int, isSelected: Boolean) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal)
        NewsBadge(news)
    }
}

/** The cost as [about] writes it with its [cents], and how many Cards it leaves out. */
@Composable
fun costText(total: BuyTotal, about: StringResource, cents: String = euros(total.cents)): String {
    val cost = stringResource(about, cents)
    val unpriced = total.cardsWithoutPrice
    return if (unpriced == 0) cost else "$cost · ${pluralStringResource(Res.plurals.cards_without_price, unpriced, unpriced)}"
}

@Composable
fun SmallText(text: String) =
    Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)

/** As the language of the app writes them, such as `€0.40`. */
@Composable
fun euros(cents: Int) =
    stringResource(Res.string.euros, numberText(cents / 100L, stringResource(Res.string.language)), "${cents % 100}".padStart(2, '0'))

/** For what is only an estimate: without cents from one euro on, such as `€340`. */
@Composable
fun roughEuros(cents: Long) =
    if (cents < 100) euros(cents.toInt()) else stringResource(Res.string.whole_euros, numberText((cents + 50) / 100, stringResource(Res.string.language)))

/** The ways to take [deck] out of Mazzo. */
@Composable
private fun ExportSheet(deck: Deck, onMessage: (String) -> Unit, onClose: () -> Unit) {
    val copy = rememberCopy()
    val browser = LocalUriHandler.current
    val copied = stringResource(Res.string.list_copied)
    ChoiceSheet(onClose) { choose ->
        PageTitle(stringResource(Res.string.export))
        CardRow(
            name = stringResource(Res.string.copy_list),
            details = stringResource(Res.string.copy_list_explained),
            avatar = { Icon(MazzoIcons.Copy.outline, contentDescription = null, Modifier.sizeWithText()) },
            onClick = {
                choose {
                    copy(deck.list)
                    onMessage(copied)
                }
            },
        ) {}
        deck.link?.let { link ->
            CardRow(
                name = stringResource(Res.string.open_in_oplaytcg),
                details = stringResource(Res.string.open_in_oplaytcg_explained),
                avatar = { Icon(MazzoIcons.Browser.outline, contentDescription = null, Modifier.sizeWithText()) },
                onClick = { choose { browser.openUri(link) } },
            ) {}
        }
    }
}

/** Everything that stops [deck] from being Legal and, apart, what will. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ProblemsSheet(deck: Deck, onClose: () -> Unit) {
    ModalBottomSheet(onClose) {
        LazyColumn {
            if (deck.problems.isNotEmpty()) item { PageTitle(stringResource(Res.string.problems_title, deck.format.name)) }
            items(deck.problems) { ProblemRow(it, MazzoIcons.Warning, reason(it)) }
            if (deck.notices.isNotEmpty()) item { PageTitle(stringResource(Res.string.rule_changes)) }
            items(deck.notices) { (problem, from) ->
                ProblemRow(problem, MazzoIcons.Info, stringResource(Res.string.from_day, dateText(dayTime(from), stringResource(Res.string.language)), reason(problem)))
            }
        }
    }
}

/** The Card, unless the [problem] is about the whole Deck, and what is wrong. */
@Composable
private fun ProblemRow(problem: DeckProblem, icon: MazzoIcon, text: String) {
    Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}.padding(horizontal = 20.dp, vertical = 12.dp)) {
        problem.card?.let {
            Text(if (it.isGone) it.number else "${it.name} · ${it.number}", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
        }
        StateText(icon, text)
    }
    HorizontalDivider()
}

@Composable
fun reason(problem: DeckProblem) = when (problem.reason) {
    Reason.TooManyCards -> stringResource(Res.string.too_many_cards, Section.Main.size)
    Reason.Colour -> stringResource(Res.string.wrong_colour)
    Reason.CopyLimit -> stringResource(Res.string.over_copy_limit, problem.card?.playset ?: 0)
    Reason.Banned -> stringResource(Res.string.banned)
    Reason.Restricted -> stringResource(Res.string.restricted)
    Reason.BannedPair -> stringResource(Res.string.banned_pair, problem.with?.let { "${it.name} (${it.number})" }.orEmpty())
    Reason.Block -> stringResource(Res.string.not_in_standard)
    Reason.Unreleased -> stringResource(Res.string.not_released_yet)
    Reason.Gone -> stringResource(Res.string.card_gone)
}

/** Nothing if the Section is empty. */
private fun LazyGridScope.section(section: Section, all: List<DeckCard>, isGrid: Boolean, deck: String, mazzo: Mazzo) {
    // Those without Copies stay only where − could hit another row.
    val cards = if (isGrid) all.filter { it.quantity > 0 } else all
    if (cards.isEmpty()) return
    fullWidth { SectionTitle(section.name) }
    if (isGrid) items(cards, key = { it.card.number }) { GridCard(it, mazzo) } else rows(cards, deck, mazzo)
}

private fun LazyGridScope.rows(cards: List<DeckCard>, deck: String, mazzo: Mazzo) =
    fullWidthItems(cards, key = { it.card.number }) { row ->
        CardRow(
            name = row.card.name,
            // The name of one that is gone is its number.
            details = row.card.number.takeIf { !row.card.isGone },
            picture = row.picture,
            onEnlarge = mazzo::enlarge,
            below = { CardStates(row) },
        ) {
            Stepper(
                if (row.card.isGone) row.card.number else "${row.card.name}, ${row.card.number}",
                row.quantity,
                onLess = { mazzo.takeFromDeck(deck, row.card) }.takeIf { row.quantity > 0 },
                // Another tap would only put the same Leader again.
                onMore = { mazzo.putInDeck(deck, row.card) }.takeIf { row.section != Section.Leader || row.quantity == 0 },
            )
        }
    }

/** A Card as its picture, with its quantity below. */
@Composable
private fun GridCard(row: DeckCard, mazzo: Mazzo) {
    val quantityLabel = stringResource(Res.string.copies, row.quantity)
    Column(Modifier.padding(4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        val picture = row.picture
        when {
            picture != null -> CardPicture(picture, Modifier.fillMaxWidth(), onClick = { mazzo.enlarge(picture.printing) })
            else -> Text(row.card.name, fontWeight = FontWeight.Medium)
        }
        RowNumber("${row.quantity}", Modifier.semantics { contentDescription = quantityLabel })
        CardStates(row)
    }
}

/** What is wrong with the Card in the Deck, how many Copies the player owns, where the rest come from, and which other Decks need them. */
@Composable
fun CardStates(row: DeckCard) {
    States {
        row.problems.forEach { StateText(MazzoIcons.Warning, reason(it)) }
        if (row.card.isGone) return@States
        StateText(if (row.owned > 0) MazzoIcons.Check else MazzoIcons.Close, stringResource(Res.string.you_have, row.owned))
        if (row.coming > 0) StateText(MazzoIcons.Info, stringResource(Res.string.number_on_the_way, row.coming))
        row.asked.forEach {
            StateText(MazzoIcons.Friends, stringResource(Res.string.friend_copies, shownName(it.giver.name), it.quantity), MaterialTheme.colorScheme.secondary)
        }
        if (row.toBuy > 0) StateText(MazzoIcons.Buy, stringResource(Res.string.buy_copies, row.toBuy), MaterialTheme.colorScheme.tertiary)
        if (row.alsoIn.isNotEmpty()) StateText(MazzoIcons.Decks, stringResource(Res.string.also_in, row.alsoIn.joinToString(", ")))
    }
}

@Composable
private fun States(states: @Composable () -> Unit) = FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) { states() }

@Composable
fun DeckNameField(name: String, onName: (String) -> Unit) =
    MazzoTextField(name, onText = { onName(it.take(LONGEST_DECK_NAME)) }, label = stringResource(Res.string.deck_name))

/** Asks for the name of a Deck, which cannot be blank. */
@Composable
fun NameDialog(title: StringResource, action: StringResource, name: String, onName: (String) -> Unit, onClose: () -> Unit) {
    var text by rememberSaveable { mutableStateOf(name) }
    Question(
        title = stringResource(title),
        onCancel = onClose,
        content = { DeckNameField(text, onName = { text = it }) },
    ) {
        DialogButton(stringResource(action), isEnabled = text.isNotBlank()) {
            onName(text)
            onClose()
        }
    }
}
