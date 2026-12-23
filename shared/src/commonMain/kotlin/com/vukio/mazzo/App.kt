package com.vukio.mazzo

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import com.vukio.mazzo.resources.Res
import com.vukio.mazzo.resources.add_cards
import com.vukio.mazzo.resources.close
import com.vukio.mazzo.resources.collection
import com.vukio.mazzo.resources.copies
import com.vukio.mazzo.resources.decks
import com.vukio.mazzo.resources.friends
import com.vukio.mazzo.resources.friends_need_account
import com.vukio.mazzo.resources.profile
import com.vukio.mazzo.resources.profile_needs_account
import org.jetbrains.compose.resources.stringResource

@Composable
fun App(mazzo: Mazzo) {
    val navigation by mazzo.navigation.collectAsState()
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
            bottomBar = {
                if (!navigation.isAdding) Bar(navigation.tab, onTab = mazzo::selectTab, onAdd = mazzo::startAdding)
            },
        ) { padding ->
            if (navigation.isAdding) {
                AddScreen(padding, onClose = mazzo::goBack)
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

@Composable
private fun CollectionScreen(mazzo: Mazzo, padding: PaddingValues) {
    val ownedCopyCount by mazzo.ownedCopyCount.collectAsState()
    Page(stringResource(Res.string.collection), padding) {
        item { SecondaryText(stringResource(Res.string.copies, ownedCopyCount)) }
    }
}

@Composable
private fun AddScreen(padding: PaddingValues, onClose: () -> Unit) {
    Page(
        title = stringResource(Res.string.add_cards),
        padding = padding,
        above = {
            IconButton(onClose, Modifier.padding(start = 8.dp)) {
                Icon(MazzoIcons.Close.outline, contentDescription = stringResource(Res.string.close))
            }
        },
    )
}

/** A large title and its rows. [padding] is what the bar and the system cover, so the last row can scroll clear of them. */
@Composable
private fun Page(
    title: String,
    padding: PaddingValues,
    above: @Composable () -> Unit = {},
    rows: LazyListScope.() -> Unit = {},
) {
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
        item {
            above()
            Text(
                title,
                Modifier.padding(start = 20.dp, top = 22.dp, end = 20.dp, bottom = 8.dp).semantics { heading() },
                style = MaterialTheme.typography.headlineLarge,
            )
        }
        rows()
    }
}

@Composable
private fun SecondaryText(text: String) {
    Text(
        text,
        Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.bodyLarge,
    )
}
