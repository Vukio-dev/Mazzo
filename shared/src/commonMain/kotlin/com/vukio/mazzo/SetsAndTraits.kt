package com.vukio.mazzo

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.InputChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import com.vukio.mazzo.resources.Res
import com.vukio.mazzo.resources.all
import com.vukio.mazzo.resources.back
import com.vukio.mazzo.resources.boosters
import com.vukio.mazzo.resources.card_set
import com.vukio.mazzo.resources.card_trait
import com.vukio.mazzo.resources.cards_count
import com.vukio.mazzo.resources.extra_boosters
import com.vukio.mazzo.resources.more_chosen
import com.vukio.mazzo.resources.no_set_matches
import com.vukio.mazzo.resources.no_trait_matches
import com.vukio.mazzo.resources.other_sets
import com.vukio.mazzo.resources.remove_filter
import com.vukio.mazzo.resources.search_set
import com.vukio.mazzo.resources.search_trait
import com.vukio.mazzo.resources.starter_decks
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/**
 * The panel of the filters: a first page with [content], which places the two rows that open the list of Traits and that of
 * Sets, each on a page of its own.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FilterPanel(
    browsing: Browsing,
    browse: (Browsing) -> Unit,
    options: List<FilterOption>,
    onClose: () -> Unit,
    content: @Composable ColumnScope.(traitAndSetRows: @Composable () -> Unit) -> Unit,
) {
    var page by rememberSaveable { mutableStateOf<FilterKind?>(null) }
    val scroll = rememberScrollState()
    // Never half open, because a list would first pull the sheet up, and its rows with it.
    ModalBottomSheet(onClose, sheetState = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded))) {
        val open = page
        if (open == null) {
            Column(Modifier.verticalScroll(scroll).padding(horizontal = 20.dp).padding(bottom = 20.dp)) {
                content { FilterKind.entries.forEach { kind -> FilterRow(kind, browsing, options) { page = kind } } }
            }
        } else {
            NavigationBackHandler(state = rememberNavigationEventState(NavigationEventInfo.None), onBackCompleted = { page = null })
            FilterPage(open, browsing, browse, options, onBack = { page = null })
        }
    }
}

private val FilterKind.title get() = if (this == FilterKind.Trait) Res.string.card_trait else Res.string.card_set

/** A chosen one that is no longer among the [options] has only its value. */
private fun List<FilterOption>.labelOf(kind: FilterKind, value: String) = find { it.kind == kind && it.value == value }?.label ?: value

/** A row that says what is chosen of a [kind] and opens its page. */
@Composable
private fun FilterRow(kind: FilterKind, browsing: Browsing, options: List<FilterOption>, onOpen: () -> Unit) {
    val chosen = browsing.chosen(kind)
    if (chosen.isEmpty() && options.none { it.kind == kind }) return
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onOpen).heightIn(min = 48.dp).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(kind.title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text(
                if (chosen.isEmpty()) stringResource(Res.string.all) else chosen.joinToString { options.labelOf(kind, it) },
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Icon(MazzoIcons.Next.outline, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** A field to type in, what is chosen of the [kind] and the whole list. The keyboard waits for a tap on the field. */
@Composable
private fun FilterPage(
    kind: FilterKind, browsing: Browsing, browse: (Browsing) -> Unit, options: List<FilterOption>, onBack: () -> Unit,
) {
    var text by rememberSaveable { mutableStateOf("") }
    val list = rememberLazyListState()
    val chosen = browsing.chosen(kind)
    val found = options.filter { it.kind == kind }.matching(text)

    fun toggle(option: FilterOption) {
        browse(browsing.toggle(option))
        if (option.value !in chosen && text.isNotEmpty()) {
            text = ""
            list.requestScrollToItem(0)
        }
    }

    // Always as tall, or a shorter list would shrink the sheet and move its rows.
    Column(Modifier.fillMaxHeight(0.95f)) {
        Row(Modifier.padding(start = 8.dp, end = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onBack) { Icon(MazzoIcons.Previous.outline, contentDescription = stringResource(Res.string.back)) }
            Text(stringResource(kind.title), Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
        }
        SearchField(
            text,
            onQuery = {
                text = it
                list.requestScrollToItem(0)
            },
            label = stringResource(if (kind == FilterKind.Trait) Res.string.search_trait else Res.string.search_set),
        )
        // One line, there also while empty, so that choosing never pushes the rows down.
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp).horizontalScroll(rememberScrollState()).padding(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            chosen.forEach { value ->
                val label = options.labelOf(kind, value)
                RemovableChip(label) { browse(browsing.toggle(FilterOption(kind, value, "", 0))) }
            }
        }
        LazyColumn(Modifier.weight(1f), list) {
            if (found.isEmpty()) item {
                SecondaryText(stringResource(if (kind == FilterKind.Trait) Res.string.no_trait_matches else Res.string.no_set_matches))
            }
            if (kind == FilterKind.Trait) {
                items(found, key = { it.value }) { FilterOptionRow(it, it.value in chosen) { toggle(it) } }
            } else {
                found.groupBy { it.group }.forEach { (group, sets) ->
                    item(key = group.name) {
                        Text(
                            stringResource(groupNames.getValue(group)),
                            Modifier.padding(horizontal = 20.dp).padding(top = 12.dp).semantics { heading() },
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    items(sets, key = { it.value }) { FilterOptionRow(it, it.value in chosen) { toggle(it) } }
                }
            }
        }
    }
}

private val groupNames = mapOf(
    SetGroup.Boosters to Res.string.boosters,
    SetGroup.ExtraBoosters to Res.string.extra_boosters,
    SetGroup.StarterDecks to Res.string.starter_decks,
    SetGroup.Others to Res.string.other_sets,
)

/** What the search field suggests, above the cards. */
@Composable
fun Suggestions(suggested: List<FilterOption>, onChoose: (FilterOption) -> Unit) {
    Column(Modifier.background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f))) {
        suggested.forEach { option ->
            val count = pluralStringResource(Res.plurals.cards_count, option.cards, option.cards)
            Row(
                Modifier.fillMaxWidth().clickable(role = Role.Button) { onChoose(option) }
                    .heightIn(min = 48.dp).padding(horizontal = 20.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val icon = if (option.kind == FilterKind.Trait) MazzoIcons.Trait else MazzoIcons.Collection
                Icon(icon.outline, contentDescription = null, Modifier.size(20.dp))
                Text("${stringResource(option.kind.title)} · ${option.label}", Modifier.weight(1f))
                Text(
                    "${option.cards}",
                    Modifier.semantics { contentDescription = count },
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun FilterOptionRow(option: FilterOption, isChosen: Boolean, onToggle: () -> Unit) {
    val count = pluralStringResource(Res.plurals.cards_count, option.cards, option.cards)
    Row(
        Modifier.fillMaxWidth().toggleable(isChosen, role = Role.Checkbox) { onToggle() }
            .heightIn(min = 48.dp).padding(horizontal = 20.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(isChosen, onCheckedChange = null)
        Text(option.label, Modifier.weight(1f))
        Text(
            "${option.cards}",
            Modifier.semantics { contentDescription = count },
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** What is chosen, which one tap removes. */
@Composable
private fun RemovableChip(label: String, onRemove: () -> Unit) {
    val description = stringResource(Res.string.remove_filter, label)
    InputChip(
        selected = false,
        onClick = onRemove,
        label = { Text(label) },
        modifier = Modifier.semantics { contentDescription = description },
        trailingIcon = { Icon(MazzoIcons.Close.outline, contentDescription = null, Modifier.size(InputChipDefaults.IconSize)) },
    )
}

/** The Sets, by their code, and the Traits chosen, in two lines at most. What does not fit is a "+3" that calls [onMore]. */
@Composable
fun ChosenFilters(browsing: Browsing, browse: (Browsing) -> Unit, onMore: () -> Unit) {
    val chosen = browsing.sets.map { FilterKind.CardSet to it } + browsing.traits.map { FilterKind.Trait to it }
    if (chosen.isEmpty()) return
    SubcomposeLayout(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) { constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val gap = 8.dp.roundToPx()
        val chips = subcompose("chips") {
            chosen.forEach { (kind, value) -> RemovableChip(value) { browse(browsing.toggle(FilterOption(kind, value, "", 0))) } }
        }.map { it.measure(loose) }

        // Null if they take more than two lines.
        fun places(placeables: List<Placeable>): List<Pair<Int, Int>>? {
            var x = 0
            var y = 0
            var line = 0
            var height = 0
            return placeables.map {
                if (x > 0 && x + it.width > constraints.maxWidth) {
                    if (++line == 2) return null
                    x = 0
                    y += height
                }
                height = maxOf(height, it.height)
                val place = x to y
                x += it.width + gap
                place
            }
        }

        var hidden = 0
        var shown = chips
        var places = places(shown)
        while (places == null) {
            hidden++
            shown = chips.dropLast(hidden) + subcompose("more $hidden") { MoreChip(hidden, onMore) }.single().measure(loose)
            places = places(shown)
        }
        val height = shown.indices.maxOf { places[it].second + shown[it].height }
        layout(constraints.maxWidth, height) {
            shown.forEachIndexed { index, placeable -> placeable.placeRelative(places[index].first, places[index].second) }
        }
    }
}

@Composable
private fun MoreChip(count: Int, onMore: () -> Unit) {
    val description = stringResource(Res.string.more_chosen, count)
    InputChip(selected = false, onClick = onMore, label = { Text("+$count") }, modifier = Modifier.semantics { contentDescription = description })
}
