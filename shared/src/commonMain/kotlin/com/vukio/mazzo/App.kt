package com.vukio.mazzo

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import com.vukio.mazzo.resources.Res
import com.vukio.mazzo.resources.added
import com.vukio.mazzo.resources.collection
import com.vukio.mazzo.resources.copies
import com.vukio.mazzo.resources.decks
import com.vukio.mazzo.resources.friends
import com.vukio.mazzo.resources.friends_need_account
import com.vukio.mazzo.resources.profile
import com.vukio.mazzo.resources.profile_needs_account
import com.vukio.mazzo.resources.undo
import com.vukio.mazzo.resources.versions
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

@Composable
fun App(mazzo: Mazzo) {
    val navigation by mazzo.navigation.collectAsState()
    val tray by mazzo.tray.collectAsState()
    // Keeps how far each screen was scrolled while another one is showing.
    val screenStates = rememberSaveableStateHolder()

    NavigationBackHandler(
        state = rememberNavigationEventState(NavigationEventInfo.None),
        isBackEnabled = navigation.canGoBack,
        onBackCompleted = mazzo::goBack,
    )

    MazzoTheme {
        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { AddedMessage(mazzo) },
            bottomBar = {
                if (navigation.isAdding) TrayActions(mazzo)
                else Bar(navigation.tab, onTab = mazzo::selectTab, waiting = tray.sumOf { it.quantity }, onAdd = mazzo::startAdding)
            },
        ) { padding ->
            if (navigation.isAdding) {
                AddScreen(mazzo, padding)
            } else {
                screenStates.SaveableStateProvider("${navigation.tab}/${navigation.screen}") {
                    when (navigation.screen) {
                        Tab.Collection -> CollectionScreen(mazzo, padding)
                        Tab.Decks -> Page(stringResource(Res.string.decks), padding)
                        Tab.Friends -> Page(stringResource(Res.string.friends), padding) {
                            item { SecondaryText(stringResource(Res.string.friends_need_account)) }
                        }
                        Tab.Profile -> Page(stringResource(Res.string.profile), padding) {
                            item { SecondaryText(stringResource(Res.string.profile_needs_account)) }
                        }
                        else -> error("Nothing shows ${navigation.screen}")
                    }
                }
            }
        }
    }
}

/** Confirms that the tray was added and, for a while, offers to undo it. */
@Composable
private fun AddedMessage(mazzo: Mazzo) {
    val batch by mazzo.justAdded.collectAsState()
    val host = remember { SnackbarHostState() }
    val message = pluralStringResource(Res.plurals.added, batch?.copies ?: 0, batch?.copies ?: 0)
    val undo = stringResource(Res.string.undo)
    LaunchedEffect(batch) {
        if (batch == null) return@LaunchedEffect
        when (host.showSnackbar(message, undo, duration = SnackbarDuration.Long)) {
            SnackbarResult.ActionPerformed -> mazzo.undoAdding()
            SnackbarResult.Dismissed -> mazzo.forgetJustAdded()
        }
    }
    SnackbarHost(host)
}

@Composable
private fun CollectionScreen(mazzo: Mazzo, padding: PaddingValues) {
    val collection by mazzo.collection.collectAsState()
    Page(stringResource(Res.string.collection), padding) {
        collection?.let { cards ->
            item { SecondaryText(stringResource(Res.string.copies, cards.sumOf { it.copies })) }
            items(cards, key = { it.card.number }) {
                CardRow(
                    name = it.card.name,
                    details = "${it.card.number} · ${pluralStringResource(Res.plurals.versions, it.printings, it.printings)}",
                ) {
                    RowNumber(it.total)
                }
            }
        }
    }
}

/** A large title and its rows. [padding] is what the bar and the system cover, so the last row can scroll clear of them. */
@Composable
private fun Page(title: String, padding: PaddingValues, rows: LazyListScope.() -> Unit = {}) {
    val direction = LocalLayoutDirection.current
    LazyColumn(
        // The top is outside the list, so that rows never run under the clock.
        Modifier.fillMaxSize().padding(top = padding.calculateTopPadding()),
        contentPadding = PaddingValues(
            start = padding.calculateStartPadding(direction),
            end = padding.calculateEndPadding(direction),
            bottom = padding.calculateBottomPadding(),
        ),
    ) {
        item { PageTitle(title) }
        rows()
    }
}

@Composable
fun PageTitle(title: String) {
    Text(
        title,
        Modifier.padding(start = 20.dp, top = 22.dp, end = 20.dp, bottom = 8.dp).semantics { heading() },
        style = MaterialTheme.typography.headlineLarge,
    )
}

@Composable
fun SecondaryText(text: String) {
    Text(
        text,
        Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.bodyLarge,
    )
}

/** A card in any list, with a thin line below. */
@Composable
fun CardRow(
    name: String,
    details: String,
    modifier: Modifier = Modifier,
    below: @Composable () -> Unit = {},
    end: @Composable () -> Unit,
) {
    Row(
        // First the caller's click, so that the whole row answers to it.
        modifier.fillMaxWidth().semantics(mergeDescendants = true) {}.padding(horizontal = 20.dp, vertical = 11.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
            Text(
                details,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
            )
            below()
        }
        end()
    }
    HorizontalDivider()
}

@Composable
fun RowNumber(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
}
