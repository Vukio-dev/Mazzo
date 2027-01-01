package dev.vukio.mazzo

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import coil3.compose.setSingletonImageLoaderFactory
import dev.vukio.mazzo.resources.Res
import dev.vukio.mazzo.resources.added
import dev.vukio.mazzo.resources.back
import dev.vukio.mazzo.resources.cards_on_the_way
import dev.vukio.mazzo.resources.close
import dev.vukio.mazzo.resources.discarded
import dev.vukio.mazzo.resources.more_actions
import dev.vukio.mazzo.resources.see_large
import dev.vukio.mazzo.resources.undo
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

@Composable
fun App(mazzo: Mazzo) {
    setSingletonImageLoaderFactory { pictureLoader(it) }
    val navigation by mazzo.navigation.collectAsState()
    val chosenToKeep by mazzo.chosenToKeep.collectAsState()
    val tray by mazzo.tray.collectAsState()
    val news by mazzo.friendNews.collectAsState()
    // Keeps how far each screen was scrolled while another one is showing.
    val screenStates = rememberSaveableStateHolder()

    NavigationBackHandler(
        state = rememberNavigationEventState(NavigationEventInfo.None),
        isBackEnabled = navigation.canGoBack || chosenToKeep != null,
        onBackCompleted = mazzo::goBack,
    )

    val messages = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val showMessage: (String) -> Unit = { scope.launch { messages.showSnackbar(it, duration = SnackbarDuration.Long) } }
    val keyboard = WindowInsets.ime
    val density = LocalDensity.current
    // Derived, because the keyboard moves on every frame.
    val hasKeyboard by remember(keyboard, density) { derivedStateOf { keyboard.getBottom(density) > 0 } }

    MazzoTheme {
        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = {
                TrayMessage(mazzo, messages)
                SnackbarHost(messages) { Snackbar(it, shape = RoundedCornerShape(12.dp)) }
            },
            bottomBar = {
                // It too would cover the results.
                if (navigation.isAdding && !hasKeyboard) TrayActions(mazzo)
                // It leaves at once, so that the screen that covers it has all its height from the start. While the player
                // types, it would cover the results.
                AnimatedVisibility(navigation.hasBar && !hasKeyboard, enter = fadeIn(tween(120)), exit = ExitTransition.None) {
                    Bar(navigation.tab, onTab = mazzo::selectTab, waiting = tray.sumOf { it.quantity }, news = news.badge, onAdd = mazzo::startAdding)
                }
            },
        ) { padding ->
            // Another tab starts from scratch, so that moving between tabs has no transition.
            key(navigation.tab) {
                AnimatedContent(
                    navigation,
                    transitionSpec = { screenChange() },
                    contentKey = { if (it.isAdding) null else it.screen },
                ) { shown ->
                    Box(Modifier.ignoreTouches(transition.targetState != EnterExitState.Visible)) {
                        if (shown.isAdding) {
                            AddScreen(mazzo, padding)
                            return@Box
                        }
                        val tab = shown.tab
                        val screen = shown.screen
                        screenStates.SaveableStateProvider("$tab/$screen") {
                            DisposableEffect(screen) {
                                // A screen that was closed opens again from the start.
                                onDispose {
                                    if (screen !is Tab && !mazzo.navigation.value.isOpen(screen)) screenStates.removeState("$tab/$screen")
                                }
                            }
                            when (screen) {
                                Tab.Collection -> CollectionScreen(mazzo, padding)
                                OpenOnTheWay -> OnTheWayScreen(mazzo, padding)
                                Tab.Decks -> DecksScreen(mazzo, padding)
                                is OpenDeck -> DeckScreen(mazzo, screen.id, padding, showMessage)
                                is OpenAsked -> AskedScreen(mazzo, screen, padding)
                                is OpenDeckOnTheWay -> DeckOnTheWayScreen(mazzo, screen.deck, padding)
                                is OpenBuy -> BuyScreen(mazzo, screen.deck, padding)
                                is OpenBoosters -> BoostersScreen(mazzo, screen.deck, padding)
                                is OpenUnreleased -> UnreleasedScreen(mazzo, screen.deck, padding)
                                OpenTournamentDecks -> TournamentDecksScreen(mazzo, padding)
                                is OpenTournamentDeck -> TournamentDeckScreen(mazzo, screen, padding)
                                Tab.Friends -> FriendsScreen(mazzo, padding, showMessage)
                                is OpenFriend -> FriendCollectionScreen(mazzo, screen.player, padding)
                                is OpenTrade -> TradeScreen(mazzo, screen.friend, padding)
                                Tab.Profile -> ProfileScreen(mazzo, padding, showMessage)
                                is OpenCommunity -> CommunityScreen(mazzo, screen.id, padding, showMessage)
                                is OpenMember -> MemberScreen(mazzo, screen.player, padding)
                                OpenBlocked -> BlockedScreen(mazzo, padding)
                                else -> error("Nothing shows $screen")
                            }
                        }
                    }
                }
            }
        }
        val termsToAccept by mazzo.termsToAccept.collectAsState()
        val isAccountDeleted by mazzo.isAccountDeleted.collectAsState()
        // Nothing else may cover these two.
        if (isAccountDeleted) {
            DeletedAccountDialog(mazzo)
        } else if (termsToAccept != null) {
            TermsDialog(mazzo)
        } else {
            if (navigation.isNamingDeck && !navigation.isAdding) NewDeckDialog(mazzo)
            LargeCardDialog(mazzo)
            WhatsNewDialog(mazzo)
            GoneNewsDialog(mazzo)
            TurnedNewsDialog(mazzo)
            JoinDialog(mazzo)
            RejectionDialog(mazzo)
            ReportOutcomeDialog(mazzo)
            CommunityNewsDialog(mazzo)
            ImportDialog(mazzo)
            LinkDialog(mazzo)
        }
        val isTimeForNotifications by mazzo.isTimeForNotifications.collectAsState()
        // Always here: if it left while Android's dialog is open, the answer would be lost and the phone not registered.
        AskForNotifications(isTimeForNotifications, onAllowed = mazzo::registerOrRemovePhone)
        LifecycleStartEffect(mazzo) {
            mazzo.opened()
            onStopOrDispose { mazzo.closed() }
        }
    }
}

/** What closes with a ✕ rises from the bottom and goes back there. The rest comes in from the side. */
private fun AnimatedContentTransitionScope<Navigation>.screenChange(): ContentTransform {
    val before = initialState.screen
    val isClosing =
        if (initialState.isAdding != targetState.isAdding) initialState.isAdding
        else before !is Tab && !targetState.isOpen(before)
    val moving = if (isClosing) initialState else targetState
    val fromBottom = moving.isAdding || moving.screen is OpenTrade
    val appear = fadeIn(tween(180, delayMillis = 40, easing = StrongEaseOut))
    val disappear = fadeOut(tween(80))
    // Without a size animation, because every screen fills the same space.
    return when {
        !fromBottom -> ContentTransform(
            appear + slideInHorizontally(tween(220, easing = StrongEaseOut)) { if (isClosing) -it / 10 else it / 10 },
            disappear,
            sizeTransform = null,
        )
        isClosing -> ContentTransform(
            appear,
            slideOutVertically(tween(160, easing = StrongEaseOut)) { it / 8 } + fadeOut(tween(120)),
            sizeTransform = null,
        )
        else -> ContentTransform(
            slideInVertically(tween(240, easing = EaseDrawer)) { it / 8 } + fadeIn(tween(150)),
            disappear,
            sizeTransform = null,
        )
    }
}

/** For a screen on its way out, where a second tap would open or close something twice. */
private fun Modifier.ignoreTouches(isIgnoring: Boolean) = pointerInput(isIgnoring) {
    if (!isIgnoring) return@pointerInput
    awaitPointerEventScope {
        while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
    }
}

/** Confirms that the tray was added or discarded and, for a while, offers to undo it. */
@Composable
private fun TrayMessage(mazzo: Mazzo, host: SnackbarHostState) {
    val batch by mazzo.justEmptied.collectAsState()
    val text = when (batch?.how) {
        Emptying.Discarded -> Res.plurals.discarded
        Emptying.OnTheWay -> Res.plurals.cards_on_the_way
        else -> Res.plurals.added
    }
    val message = pluralStringResource(text, batch?.copies ?: 0, batch?.copies ?: 0)
    val undo = stringResource(Res.string.undo)
    LaunchedEffect(batch) {
        if (batch == null) return@LaunchedEffect
        when (host.showSnackbar(message, undo, duration = SnackbarDuration.Long)) {
            SnackbarResult.ActionPerformed -> mazzo.undoEmptying()
            SnackbarResult.Dismissed -> mazzo.forgetJustEmptied()
        }
    }
}

/** A large title and its rows. [padding] is what the bar and the system cover, so the last row can scroll clear of them. */
@Composable
fun Page(
    title: String,
    padding: PaddingValues,
    arrangement: Arrangement.Vertical = Arrangement.Top,
    rows: LazyListScope.() -> Unit = {},
) {
    // The top is outside the list, so that rows never run under the clock.
    LazyColumn(
        Modifier.fillMaxSize().padding(top = padding.calculateTopPadding()),
        contentPadding = padding.withoutTop(),
        verticalArrangement = arrangement,
    ) {
        item { PageTitle(title) }
        rows()
    }
}

@Composable
fun PaddingValues.withoutTop(): PaddingValues {
    val direction = LocalLayoutDirection.current
    return PaddingValues(
        start = calculateStartPadding(direction),
        end = calculateEndPadding(direction),
        bottom = calculateBottomPadding(),
    )
}

@Composable
fun PageTitle(title: String, avatar: @Composable () -> Unit = {}) =
    TitleRow(avatar) { Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineLarge) }

/** Over several sections. */
@Composable
fun GroupTitle(title: String) =
    TitleRow({}) { Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall) }

@Composable
fun SectionTitle(
    title: String, color: Color = Color.Unspecified, end: @Composable () -> Unit = {}, avatar: @Composable () -> Unit = {},
) = TitleRow(avatar, end) {
    Text(
        title,
        Modifier.weight(1f).semantics { heading() },
        color = color,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.Bold,
    )
}

@Composable
private fun TitleRow(avatar: @Composable () -> Unit, end: @Composable () -> Unit = {}, title: @Composable RowScope.() -> Unit) {
    Row(
        Modifier.padding(start = 20.dp, top = 24.dp, end = 20.dp, bottom = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        avatar()
        title()
        end()
    }
}

/** For an icon that goes with a text, which grows with it: [size] as sp. */
@Composable
fun Modifier.sizeWithText(size: Int = 24) = size(with(LocalDensity.current) { size.sp.toDp() })

@Composable
fun SecondaryText(text: String) {
    Text(
        text,
        Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.bodyLarge,
    )
}

/** A card or a player in any list, with a thin line below. Holding the row or tapping [picture] calls [onEnlarge]. */
@Composable
fun CardRow(
    name: String,
    details: String?,
    modifier: Modifier = Modifier,
    picture: CardPrinting? = null,
    pictureModifier: Modifier = Modifier,
    avatar: @Composable () -> Unit = {},
    onEnlarge: (Printing) -> Unit = {},
    onClickLabel: String? = null,
    onClick: (() -> Unit)? = null,
    below: @Composable () -> Unit = {},
    /** With an arrow at the end that says so. */
    opensScreen: Boolean = false,
    hasLine: Boolean = true,
    end: @Composable () -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    val touch = when {
        onClick != null -> Modifier.combinedClickable(
            onClickLabel = onClickLabel,
            onLongClickLabel = stringResource(Res.string.see_large).takeIf { picture != null },
            onLongClick = picture?.let { { onEnlarge(it.printing) } },
            onClick = onClick,
        )
        // Not clickable, so that screen readers do not offer a tap that does nothing.
        picture != null -> Modifier.pointerInput(picture) {
            detectTapGestures(onLongPress = {
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                onEnlarge(picture.printing)
            })
        }
        else -> Modifier
    }
    // What does not leave room for every word of the rest beside it goes below.
    FlowRow(
        // First the touch, so that the whole row answers to it.
        modifier.then(touch).fillMaxWidth().semantics(mergeDescendants = true) {}.padding(horizontal = 20.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier.weight(1f),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (picture != null) CardPicture(picture, pictureModifier.width(56.dp), onClick = { onEnlarge(picture.printing) })
            avatar()
            Column(Modifier.weight(1f)) {
                Text(name, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                if (details != null) {
                    Text(
                        details,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                below()
            }
        }
        if (opensScreen) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                end()
                Icon(MazzoIcons.Next.outline, null, Modifier.sizeWithText(), MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else {
            end()
        }
    }
    if (hasLine) HorizontalDivider()
}

/**
 * The way back and, at the other end, a menu with the [actions] that are seldom needed, if any. It goes above the list,
 * so that it is always at hand. Between them, the [title] and its [details] once the large ones have scrolled away, and
 * beside the menu the [button] that is needed more often.
 */
@Composable
fun BackRow(
    onBack: () -> Unit,
    actions: List<Pair<String, () -> Unit>>,
    title: String,
    details: String,
    isScrolled: Boolean,
    button: @Composable () -> Unit = {},
) {
    Row(
        Modifier
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
            .fillMaxWidth()
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onBack) { Icon(MazzoIcons.Previous.outline, contentDescription = stringResource(Res.string.back)) }
        Column(Modifier.weight(1f)) {
            AnimatedVisibility(isScrolled, enter = fadeIn(tween(150)), exit = fadeOut(tween(100))) {
                Column(Modifier.padding(horizontal = 4.dp).semantics(mergeDescendants = true) { heading() }) {
                    Text(
                        title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        details,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        button()
        if (actions.isNotEmpty()) MoreMenu(title, actions)
    }
}

/** A button that opens the [actions] that are seldom needed on [whose]. */
@Composable
fun MoreMenu(whose: String, actions: List<Pair<String, () -> Unit>>) {
    var isOpen by remember { mutableStateOf(false) }
    Box {
        IconButton({ isOpen = true }) {
            Icon(MazzoIcons.More.outline, stringResource(Res.string.more_actions, whose), Modifier.sizeWithText())
        }
        DropdownMenu(isOpen, onDismissRequest = { isOpen = false }, shape = RoundedCornerShape(12.dp)) {
            actions.forEach { (name, onChoose) ->
                DropdownMenuItem(
                    text = { Text(name, style = MaterialTheme.typography.bodyLarge) },
                    onClick = {
                        isOpen = false
                        onChoose()
                    },
                )
            }
        }
    }
}

/** The way out and the title of what covers the whole screen. */
@Composable
fun CloseRow(title: String, onClose: () -> Unit, avatar: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 20.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClose) { Icon(MazzoIcons.Close.outline, contentDescription = stringResource(Res.string.close)) }
        avatar()
        Text(title, Modifier.padding(start = 4.dp).semantics { heading() }, style = MaterialTheme.typography.headlineLarge)
    }
}

/** Whether the first item, which has the large title, is out of sight. */
@Composable
fun LazyGridState.isTitleGone() = remember(this) { derivedStateOf { firstVisibleItemIndex > 0 } }.value

/** How far the pictures of a grid are from the edges, counting the 4 dp around each one, is the same 20 dp as everything else. */
private val gridMargin = 16.dp

@Composable
fun PaddingValues.forGrid(): PaddingValues {
    val direction = LocalLayoutDirection.current
    return PaddingValues(
        start = calculateStartPadding(direction) + gridMargin,
        end = calculateEndPadding(direction) + gridMargin,
        bottom = calculateBottomPadding(),
    )
}

/** Takes back the margin of the grid, for what has its own. */
fun Modifier.overGridMargin() = layout { measurable, constraints ->
    val margin = gridMargin.roundToPx()
    val width = constraints.maxWidth + 2 * margin
    val placeable = measurable.measure(constraints.copy(minWidth = width, maxWidth = width))
    layout(constraints.maxWidth, placeable.height) { placeable.place(-margin, 0) }
}

private val rowAppears = tween<Float>(150)
private val rowMoves = spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMedium, IntOffset.VisibilityThreshold)

/**
 * A row, line below included, that moves to its new place when others come or go. It needs a key. It leaves at once, so
 * that it never shows through what takes its place.
 */
@Composable
fun LazyItemScope.MovingRow(content: @Composable () -> Unit) =
    Column(Modifier.animateItem(rowAppears, rowMoves, fadeOutSpec = null)) { content() }

/** Something as wide as the screen in a grid of pictures. With a [movingKey] it moves like a [MovingRow]. */
fun LazyGridScope.fullWidth(movingKey: Any? = null, content: @Composable () -> Unit) =
    item(movingKey, span = { GridItemSpan(maxLineSpan) }) {
        val motion = if (movingKey == null) Modifier else Modifier.animateItem(rowAppears, rowMoves, fadeOutSpec = null)
        Column(motion.overGridMargin()) { content() }
    }

/** With [isMoving], each one moves like a [MovingRow]. */
fun <T> LazyGridScope.fullWidthItems(items: List<T>, key: (T) -> Any, isMoving: Boolean = false, content: @Composable (T) -> Unit) =
    items(items, key, span = { GridItemSpan(maxLineSpan) }) {
        val motion = if (isMoving) Modifier.animateItem(rowAppears, rowMoves, fadeOutSpec = null) else Modifier
        Column(motion.overGridMargin()) { content(it) }
    }

@Composable
fun RowNumber(text: String, modifier: Modifier = Modifier, color: Color = Color.Unspecified) {
    // Digits of the same width, so that they line up between rows and stay in place when they change.
    val style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = "tnum")
    Text(text, modifier, color, style = style, fontWeight = FontWeight.Bold)
}
