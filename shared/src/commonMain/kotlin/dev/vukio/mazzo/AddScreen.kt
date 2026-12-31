package dev.vukio.mazzo

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.FlowRowScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.geometry.toRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import dev.vukio.mazzo.resources.Res
import dev.vukio.mazzo.resources.add_cards
import dev.vukio.mazzo.resources.add_to_collection
import dev.vukio.mazzo.resources.after_adding
import dev.vukio.mazzo.resources.all_copies
import dev.vukio.mazzo.resources.back_to_camera
import dev.vukio.mazzo.resources.camera_not_allowed
import dev.vukio.mazzo.resources.cancel
import dev.vukio.mazzo.resources.card_counted
import dev.vukio.mazzo.resources.card_not_recognised
import dev.vukio.mazzo.resources.card_of
import dev.vukio.mazzo.resources.change_version
import dev.vukio.mazzo.resources.choose_version
import dev.vukio.mazzo.resources.clear_search
import dev.vukio.mazzo.resources.complete_playset
import dev.vukio.mazzo.resources.copies
import dev.vukio.mazzo.resources.copies_left
import dev.vukio.mazzo.resources.copies_of_this_version
import dev.vukio.mazzo.resources.discard
import dev.vukio.mazzo.resources.done
import dev.vukio.mazzo.resources.how_many_same
import dev.vukio.mazzo.resources.how_to_scan
import dev.vukio.mazzo.resources.in_tray
import dev.vukio.mazzo.resources.instead_of
import dev.vukio.mazzo.resources.lower_to_split
import dev.vukio.mazzo.resources.more_than_a_playset
import dev.vukio.mazzo.resources.name_or_number
import dev.vukio.mazzo.resources.next
import dev.vukio.mazzo.resources.no_cards_found
import dev.vukio.mazzo.resources.not_sure
import dev.vukio.mazzo.resources.on_the_way
import dev.vukio.mazzo.resources.one_less
import dev.vukio.mazzo.resources.one_more
import dev.vukio.mazzo.resources.open_settings
import dev.vukio.mazzo.resources.previous
import dev.vukio.mazzo.resources.put_in_tray
import dev.vukio.mazzo.resources.start_again
import dev.vukio.mazzo.resources.tray
import dev.vukio.mazzo.resources.unreleased
import dev.vukio.mazzo.resources.use_this_card
import dev.vukio.mazzo.resources.versions
import dev.vukio.mazzo.resources.which_card
import dev.vukio.mazzo.resources.which_version
import dev.vukio.mazzo.resources.wrong_card
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/** The camera, where the phone can scan, and the tray. Typing hides the camera and shows the search. */
@Composable
fun AddScreen(mazzo: Mazzo, padding: PaddingValues) {
    var query by rememberSaveable { mutableStateOf("") }
    val tray by mazzo.tray.collectAsState()
    // Null until the first search ends. While typing, the last results stay until the next ones arrive.
    val results by produceState<List<CardPrinting>?>(null, query) {
        value = if (query.isBlank()) null else mazzo.search(query)
    }
    val choosing by mazzo.choosing.collectAsState()
    val listState = rememberLazyListState()
    LaunchedEffect(results) { listState.scrollToItem(0) }
    // Up to the card just scanned.
    LaunchedEffect(Unit) { mazzo.counted.collect { listState.scrollToItem(0) } }

    val scanner = rememberScanner()
    val cameraSettings = rememberCameraSettings()
    var isTyping by rememberSaveable { mutableStateOf(false) }
    // Saved with the search, so that rotating the phone does not turn replacing a card into adding one.
    var replacing by rememberSaveable { mutableStateOf<List<String>?>(null) }
    val wrong = tray.find { it.key == replacing }
    val searchFocus = remember { FocusRequester() }
    val focus = LocalFocusManager.current
    fun stopTyping() {
        focus.clearFocus()
        query = ""
        replacing = null
        isTyping = false
    }
    val canStopTyping = wrong != null || (scanner != null && isTyping)
    NavigationBackHandler(
        state = rememberNavigationEventState(NavigationEventInfo.None),
        isBackEnabled = canStopTyping,
        onBackCompleted = ::stopTyping,
    )

    // Where the picture of each row of the tray is, for the scanned card to fly to.
    val rowPictures = remember { mutableMapOf<List<String>, LayoutCoordinates>() }
    val camera = @Composable { modifier: Modifier ->
        if (scanner != null && !isTyping) {
            // Behind a version picker or a large card nothing counts.
            val onText = { text: String, time: Long ->
                if (choosing == null && mazzo.large.value == null) mazzo.read(text, time)
            }
            ScannerView(scanner, mazzo, onText, rowPicture = { rowPictures[it.key] }, modifier)
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize().padding(padding)) {
        // Beside the rest, because above it there would be no height left for either. Never on an upright phone, where large
        // text and the tray can leave less height than width.
        val isWide = maxWidth > maxHeight && maxWidth >= 480.dp
        Row {
            if (isWide) camera(Modifier.weight(1f).fillMaxHeight())
            // Always here, so that the search keeps the keyboard when the camera goes.
            Column(Modifier.weight(1f)) {
                CloseRow(stringResource(if (wrong == null) Res.string.add_cards else Res.string.which_card), mazzo::goBack)
                if (wrong != null) SecondaryText(stringResource(Res.string.instead_of, wrong.card.name, wrong.card.number))
                // Room for three lines of its hint and some of what it sees.
                val minCamera = 100.dp + with(LocalDensity.current) { MaterialTheme.typography.bodyMedium.lineHeight.toDp() } * 3
                CameraAndList(
                    minCamera,
                    minList = if (tray.isEmpty() && query.isBlank() && !canStopTyping) 0.dp else 120.dp,
                    Modifier.weight(1f),
                    camera = { if (!isWide) camera(Modifier) },
                    search = {
                        // Clear of the camera above it.
                        val gap = if (!isWide && scanner != null && !isTyping) 8.dp else 0.dp
                        SearchField(
                            query,
                            onQuery = { query = it },
                            Modifier.padding(top = gap).focusRequester(searchFocus).onFocusChanged { if (it.isFocused) isTyping = true },
                        )
                    },
                    list = {
                        LazyColumn(Modifier.fillMaxSize(), listState) {
                            // In the list, so that it scrolls away and leaves the height to the results.
                            if (canStopTyping) {
                                item {
                                    TextButton(
                                        ::stopTyping,
                                        Modifier.padding(horizontal = 8.dp),
                                        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurface),
                                    ) {
                                        val back = if (scanner == null) Res.string.cancel else Res.string.back_to_camera
                                        Text(stringResource(back), textAlign = TextAlign.Center)
                                    }
                                }
                            }
                            if (scanner == null && cameraSettings != null && query.isBlank()) {
                                item {
                                    SecondaryText(stringResource(Res.string.camera_not_allowed))
                                    Box(Modifier.padding(horizontal = 20.dp)) {
                                        // So that the camera is there on returning, and not behind "Back to camera".
                                        RowButton(stringResource(Res.string.open_settings)) {
                                            stopTyping()
                                            cameraSettings()
                                        }
                                    }
                                }
                            }
                            if (query.isNotBlank()) {
                                if (results?.isEmpty() == true) item { SecondaryText(stringResource(Res.string.no_cards_found)) }
                                items(results.orEmpty(), key = { it.printing.key }) { printing ->
                                    PrintingRow(
                                        printing,
                                        inTray = tray.find { it.printing == printing.printing },
                                        isReplacing = wrong != null,
                                        mazzo,
                                        onClickLabel = stringResource(if (wrong == null) Res.string.put_in_tray else Res.string.use_this_card),
                                        onClick = {
                                            if (wrong == null) {
                                                mazzo.putInTray(printing)
                                            } else {
                                                mazzo.replace(wrong, printing)
                                                stopTyping()
                                            }
                                        },
                                    )
                                }
                            } else if (tray.isNotEmpty() && wrong == null) {
                                item { SectionTitle(stringResource(Res.string.tray)) }
                                items(tray, key = { it.key.toString() }) { row ->
                                    MovingRow {
                                        WaitingRow(
                                            row,
                                            mazzo,
                                            Modifier.onGloballyPositioned { rowPictures[row.key] = it },
                                            onChoose = { mazzo.startChoosing(row) },
                                            onWrong = {
                                                replacing = row.key
                                                searchFocus.requestFocus()
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    },
                )
            }
        }
    }
    choosing?.let { TrayPicker(it, trayCopies = tray.sumOf { row -> row.quantity }, mazzo) }
}

/**
 * The camera, the search and the list, one above the other. The camera and the list share the height that the search
 * leaves. Where that is too little for [minCamera] or [minList], all of it scrolls.
 */
@Composable
private fun CameraAndList(
    minCamera: Dp,
    minList: Dp,
    modifier: Modifier,
    camera: @Composable () -> Unit,
    search: @Composable () -> Unit,
    list: @Composable () -> Unit,
) = BoxWithConstraints(modifier) {
    val height = constraints.maxHeight
    Layout(listOf(camera, search, list), Modifier.verticalScroll(rememberScrollState())) { (cameras, searches, lists), constraints ->
        val loose = constraints.copy(minHeight = 0)
        val searched = searches.map { it.measure(loose) }
        val free = (height - searched.sumOf { it.height }).coerceAtLeast(0)
        val cameraHeight = if (cameras.isEmpty()) 0 else maxOf(free / 2, minCamera.roundToPx())
        val listHeight = if (cameras.isEmpty()) free else maxOf(free - cameraHeight, minList.roundToPx())
        fun List<Measurable>.asTall(tall: Int) = map { it.measure(constraints.copy(minHeight = tall, maxHeight = tall)) }
        val placeables = cameras.asTall(cameraHeight) + searched + lists.asTall(listHeight)
        layout(constraints.maxWidth, placeables.sumOf { it.height }) {
            var y = 0
            placeables.forEach {
                it.place(0, y)
                y += it.height
            }
        }
    }
}

/** What the camera sees. Each card that goes to the tray gives a flash and a vibration, and flies to its [rowPicture]. */
@Composable
private fun ScannerView(
    scanner: Scanner,
    mazzo: Mazzo,
    onText: (String, Long) -> Unit,
    rowPicture: (TrayRow) -> LayoutCoordinates?,
    modifier: Modifier,
) {
    var last by remember { mutableStateOf<Card?>(null) }
    val isUnreadable by mazzo.isUnreadable.collectAsState()
    val flash = remember { Animatable(0f) }
    LaunchedEffect(scanner) {
        mazzo.counted.collectLatest { card ->
            last = card
            scanner.vibrate()
            flash.snapTo(0.8f)
            // So that it is seen even with the system animations off.
            delay(150)
            flash.animateTo(0f, tween(400))
        }
    }
    val flashColor = MaterialTheme.colorScheme.primary
    // Over the rest of the screen, which the card crosses.
    Box(modifier.zIndex(1f).fillMaxWidth()) {
        scanner.Camera(onText, Modifier.fillMaxSize().clipToBounds().drawWithContent {
            drawContent()
            drawRect(flashColor, alpha = flash.value)
        })
        ScannedCard(mazzo, rowPicture)
        val card = last
        Text(
            when {
                isUnreadable -> stringResource(Res.string.card_not_recognised)
                card != null -> stringResource(Res.string.card_counted, card.name, card.number)
                else -> stringResource(Res.string.how_to_scan)
            },
            Modifier
                .align(Alignment.BottomCenter)
                .padding(12.dp)
                .background(MaterialTheme.colorScheme.inverseSurface, RoundedCornerShape(12.dp))
                .padding(horizontal = 16.dp, vertical = 8.dp)
                .semantics { liveRegion = LiveRegionMode.Polite },
            color = MaterialTheme.colorScheme.inverseOnSurface,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

/** The last card scanned, large for a moment so that the player can check it, and then on its way to its [rowPicture]. */
@Composable
private fun BoxScope.ScannedCard(mazzo: Mazzo, rowPicture: (TrayRow) -> LayoutCoordinates?) {
    var row by remember { mutableStateOf<TrayRow?>(null) }
    val appearing = remember { Animatable(0f) }
    val flight = remember { Animatable(0f) }
    LaunchedEffect(mazzo) {
        val system = coroutineContext[MotionDurationScale]
        // The next card does not wait for this one to land.
        mazzo.counted.collectLatest { card ->
            row = null
            appearing.snapTo(0f)
            flight.snapTo(0f)
            // It may take a moment to get to the tray.
            row = mazzo.tray.first { tray -> tray.any { it.isFor(card) } }.first { it.isFor(card) }
            appearing.animateTo(1f, tween(150, easing = StrongEaseOut))
            delay(600)
            // Zero when the player turned the animations of the system off.
            if (system?.scaleFactor == 0f) delay(150) else flight.animateTo(1f, tween(550, easing = StrongEaseOut))
            row = null
        }
    }
    val shown = row ?: return
    // The original stands for the Card, as in its row.
    val printing = shown.printings.firstOrNull() ?: return
    var place by remember { mutableStateOf<LayoutCoordinates?>(null) }
    Box(Modifier.align(Alignment.Center).padding(12.dp).aspectRatio(600f / 838f).onGloballyPositioned { place = it }) {
        CardPicture(
            CardPrinting(shown.card, printing),
            Modifier.fillMaxSize().graphicsLayer {
                val start = size.toRect()
                // Asked on every frame, because the row may be moving too.
                val end = rowPicture(shown)?.takeIf { it.isAttached }
                    ?.let { place?.localBoundingBoxOf(it, clipBounds = false) }
                val now = lerp(start, end ?: start, flight.value)
                val scale = now.width / start.width * (0.9f + 0.1f * appearing.value)
                scaleX = scale
                scaleY = scale
                translationX = now.center.x - start.center.x
                translationY = now.center.y - start.center.y
                // Without a row in view to land on, it fades where it is.
                alpha = if (end == null) appearing.value * (1 - flight.value) else appearing.value
            }.clearAndSetSemantics {},
            isLarge = true,
            onClick = null,
        )
    }
}

private fun TrayRow.isFor(scanned: Card) = card.number == scanned.number && takesScanned

val Printing.key get() = "$language/$id"
private val TrayRow.key get() = listOf(card.number, printing?.language.orEmpty(), printing?.id.orEmpty())

@Composable
fun SearchField(
    query: String,
    onQuery: (String) -> Unit,
    modifier: Modifier = Modifier,
    label: String = stringResource(Res.string.name_or_number),
) = MazzoTextField(
    query,
    onQuery,
    label,
    modifier.padding(horizontal = 20.dp),
    KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Search),
    end = if (query.isEmpty()) null else {
        {
            IconButton({ onQuery("") }) {
                Icon(MazzoIcons.Close.outline, contentDescription = stringResource(Res.string.clear_search))
            }
        }
    },
)

@Composable
fun MazzoTextField(
    text: String,
    onText: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    isSingleLine: Boolean = true,
    end: (@Composable () -> Unit)? = null,
) {
    val background = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.07f)
    TextField(
        value = text,
        onValueChange = onText,
        // Without a margin at the sides, which a dialog has already.
        modifier = modifier.fillMaxWidth().padding(vertical = 8.dp),
        label = { Text(label) },
        trailingIcon = end,
        singleLine = isSingleLine,
        keyboardOptions = keyboardOptions,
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
private fun PrintingRow(
    cardPrinting: CardPrinting,
    inTray: TrayRow?,
    isReplacing: Boolean,
    mazzo: Mazzo,
    onClickLabel: String,
    onClick: () -> Unit,
) {
    val (card, printing) = cardPrinting
    val quantity = inTray?.quantity ?: 0
    val inTrayLabel = stringResource(Res.string.in_tray, quantity)
    CardRow(
        name = card.name,
        details = printing.idAndDetails,
        picture = cardPrinting,
        onEnlarge = mazzo::enlarge,
        onClickLabel = onClickLabel,
        onClick = onClick,
    ) {
        if (!isReplacing) {
            Stepper(
                "${card.name}, ${printing.idAndDetails}",
                quantity,
                onLess = inTray?.let { row -> { mazzo.removeOne(row) } },
                onMore = onClick,
            )
        } else if (quantity > 0) {
            RowNumber("$quantity", Modifier.semantics { contentDescription = inTrayLabel })
        }
    }
}

/** Empty while the Catalogue does not know the Printing. */
val Printing.details get() = if (rarity.isEmpty()) productName else "$rarityName · $productName"
/** [details], except for an Unreleased card, which has none. */
val Printing.shownDetails: String
    @Composable get() = if (isUnreleased) stringResource(Res.string.unreleased) else details

val Printing.idAndDetails: String
    @Composable get() {
        val name = printingName(this, withProduct = false)
        val more = shownDetails
        return if (more.isEmpty()) name else "$name · $more"
    }

val Printing.rarityName get() = rarity.replace(wordStart, " ")

/** The source writes `SuperRare`. */
private val wordStart = Regex("(?<=[a-z])(?=[A-Z])")

/** `Romance Dawn [OP-01]` where the source writes `BOOSTER PACK -ROMANCE DAWN- [OP-01]`. Any other text stays as it is. */
val Printing.productName get() = productName(product)

fun productName(product: String): String {
    val (name, code) = namedProduct.matchEntire(product)?.destructured ?: return product
    return "${calmed(name)} $code"
}

/** Without the capitals of the source. */
internal fun calmed(name: String) = name.replace(capitals) {
    val word = it.value.lowercase()
    if (word in smallWords && it.range.first > 0) word else word.replaceFirstChar(Char::uppercase)
}

internal val namedProduct = Regex(".+? -(.+)- (\\[.+])")
private val capitals = Regex("[A-Z][A-Z’']+")
private val smallWords = setOf("and", "in", "of", "on", "the")

/** A row of the tray, to check and correct before adding it. */
@Composable
private fun WaitingRow(
    row: TrayRow,
    mazzo: Mazzo,
    pictureModifier: Modifier,
    onChoose: () -> Unit,
    onWrong: () -> Unit,
) {
    val printings = row.printings.size
    CardRow(
        name = row.card.name,
        details = row.printing?.idAndDetails
            ?: "${row.card.number} · ${pluralStringResource(Res.plurals.versions, printings, printings)}",
        // Without a Printing yet, the original stands for the Card.
        picture = (row.printing ?: row.printings.firstOrNull())?.let { CardPrinting(row.card, it) },
        pictureModifier = pictureModifier,
        onEnlarge = mazzo::enlarge,
        below = {
            val color = MaterialTheme.colorScheme.onSurfaceVariant
            val style = MaterialTheme.typography.bodyMedium
            Text(stringResource(Res.string.after_adding, row.total), color = color, style = style)
            if (row.isOverPlayset) StateText(MazzoIcons.Info, stringResource(Res.string.more_than_a_playset))
            if (row.printing == null) ButtonLine { RowButton(stringResource(Res.string.choose_version), onChoose) }
        },
    ) {
        val name = "${row.card.name}, ${row.printing?.idAndDetails ?: row.card.number}"
        val changeVersion = stringResource(Res.string.change_version) to onChoose
        val completePlayset = stringResource(Res.string.complete_playset, row.lacking) to { mazzo.completePlayset(row) }
        Column(horizontalAlignment = Alignment.End) {
            MoreMenu(
                name,
                listOfNotNull(
                    changeVersion.takeIf { row.printing != null && printings > 1 },
                    completePlayset.takeIf { row.lacking > 0 },
                    stringResource(Res.string.wrong_card) to onWrong,
                )
            )
            Stepper(
                name,
                row.quantity,
                onLess = { mazzo.removeOne(row) },
                onMore = { mazzo.addOne(row) },
            )
        }
    }
}

/** A state, which is always an icon plus words. */
@Composable
fun StateText(icon: MazzoIcon, text: String, tint: Color = MaterialTheme.colorScheme.onSurfaceVariant) {
    val style = MaterialTheme.typography.bodyMedium
    val firstLine = with(LocalDensity.current) { style.lineHeight.toDp() }
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        val width = with(LocalDensity.current) { 16.sp.toDp() }
        Icon(icon.outline, contentDescription = null, Modifier.size(width, firstLine), tint = tint)
        Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, style = style)
    }
}

/** Off when [onClick] is null. */
@Composable
fun RowButton(text: String, onClick: (() -> Unit)?) = RowButton(text, Modifier, onClick)

@Composable
fun RowButton(text: String, modifier: Modifier, onClick: (() -> Unit)?) {
    OutlinedButton(
        { onClick?.invoke() },
        modifier.then(apartWhenTall),
        enabled = onClick != null,
        shape = RoundedCornerShape(12.dp),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.onSurface),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Text(text, textAlign = TextAlign.Center)
    }
}

/** Buttons under a text or a line, clear of it. Without any, it takes no height. */
@Composable
fun ButtonLine(modifier: Modifier = Modifier, buttons: @Composable FlowRowScope.() -> Unit) = FlowRow(
    modifier.layout { measurable, constraints ->
        val placeable = measurable.measure(constraints)
        val gap = if (placeable.height == 0) 0 else 8.dp.roundToPx()
        layout(placeable.width, placeable.height + gap) { placeable.place(0, gap) }
    },
    horizontalArrangement = Arrangement.spacedBy(8.dp),
    content = buttons,
)

/** Keeps a button or a chip that grew beyond its touch target clear of the next one. */
val apartWhenTall = Modifier.layout { measurable, constraints ->
    val placeable = measurable.measure(constraints)
    // One with a minimum height is as tall as what is beside it.
    val gap = if (constraints.minHeight == 0 && placeable.height > 48.dp.roundToPx()) 4.dp.roundToPx() else 0
    layout(placeable.width, placeable.height + 2 * gap) { placeable.place(0, gap) }
}

/** The text of a chip, clear of its outline also in two lines. */
@Composable
fun ChipLabel(text: String) = Text(text, Modifier.padding(vertical = 6.dp), textAlign = TextAlign.Center)

@Composable
fun MainButton(text: String, modifier: Modifier = Modifier, isEnabled: Boolean, onClick: () -> Unit) {
    Button(onClick, modifier.heightIn(min = 52.dp), enabled = isEnabled, shape = RoundedCornerShape(12.dp)) {
        Text(text, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
    }
}

/** Changes how many there are of [name]. A button is off when its action is null. */
@Composable
fun Stepper(
    name: String,
    quantity: Int,
    onLess: (() -> Unit)?,
    onMore: (() -> Unit)?,
    /** What screen readers say that the number is. */
    copies: String = stringResource(Res.string.copies, quantity),
) {
    // As a state of the buttons, screen readers say the new quantity after a tap.
    val state = Modifier.semantics { stateDescription = copies }
    Row(verticalAlignment = Alignment.CenterVertically) {
        // Off, it still keeps the tap from a row that answers to it.
        Box(Modifier.pointerInput(Unit) { detectTapGestures {} }) {
            IconButton({ onLess?.invoke() }, state, enabled = onLess != null) {
                Icon(MazzoIcons.Minus.outline, stringResource(Res.string.one_less, name), Modifier.sizeWithText())
            }
        }
        RowNumber("$quantity", Modifier.widthIn(min = 28.dp).wrapContentWidth())
        IconButton({ onMore?.invoke() }, state, enabled = onMore != null) {
            Icon(MazzoIcons.Plus.outline, stringResource(Res.string.one_more, name), Modifier.sizeWithText())
        }
    }
}

/**
 * A sheet to choose something in. What the [content] passes to `choose` runs once the sheet has gone down, because it
 * can take away what the sheet is about. It runs once and always, even if something interrupts the sheet.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChoiceSheet(
    onClose: () -> Unit,
    /** Whether it opens at half height when it is tall, which hides what is at its bottom. */
    opensHalfway: Boolean = true,
    content: @Composable ColumnScope.(choose: (() -> Unit) -> Unit) -> Unit,
) {
    val state = rememberBottomSheetState(
        SheetValue.Hidden,
        if (opensHalfway) SheetValue.entries.toSet() else setOf(SheetValue.Hidden, SheetValue.Expanded),
    )
    val scope = rememberCoroutineScope()
    var hasChosen by remember { mutableStateOf(false) }
    ModalBottomSheet(onClose, sheetState = state) {
        content { action ->
            if (hasChosen) return@content
            hasChosen = true
            scope.launch { state.hide() }.invokeOnCompletion {
                action()
                onClose()
            }
        }
    }
}

/** Gives one of the [printings] of [card] to [quantity] Copies: all of them, or fewer to split them. */
@Composable
fun PrintingPicker(
    card: Card,
    printings: List<Printing>,
    quantity: Int,
    onEnlarge: (Printing) -> Unit,
    onChoose: (Printing, copies: Int) -> Unit,
    /** Null when there is nothing to doubt. */
    onNotSure: ((copies: Int) -> Unit)?,
    onClose: () -> Unit,
) {
    // Starts again if a sync changes the quantity, so that it never gives more Copies than there are.
    var copies by remember(quantity) { mutableStateOf(quantity) }
    ChoiceSheet(onClose) { choose ->
        LazyColumn {
            item { PageTitle(stringResource(Res.string.which_version)) }
            item { SecondaryText("${card.name} · ${card.number}") }
            if (quantity > 1) {
                item {
                    CardRow(
                        name = stringResource(Res.string.copies_of_this_version),
                        details = stringResource(Res.string.lower_to_split),
                    ) {
                        Stepper(
                            "${card.name}, ${card.number}",
                            copies,
                            onLess = { copies -= 1 }.takeIf { copies > 1 },
                            onMore = { copies += 1 }.takeIf { copies < quantity },
                        )
                    }
                }
            }
            if (onNotSure != null) item { NotSureButton { choose { onNotSure(copies) } } }
            items(printings, key = { it.key }) { printing ->
                CardRow(
                    name = printingName(printing, withProduct = false),
                    details = printing.shownDetails,
                    picture = CardPrinting(card, printing),
                    onEnlarge = onEnlarge,
                    onClick = { choose { onChoose(printing, copies) } },
                ) {}
            }
        }
    }
}

@Composable
private fun NotSureButton(onClick: () -> Unit) {
    TextButton(
        onClick,
        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp).heightIn(min = 52.dp),
        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurface),
    ) {
        Text(stringResource(Res.string.not_sure), textAlign = TextAlign.Center)
    }
}

/** Asks of which Printing the Copies of each row in [choosing] are. Several Copies can be split among Printings. */
@Composable
private fun TrayPicker(choosing: Choosing, trayCopies: Int, mazzo: Mazzo) {
    val current = choosing.current
    val (row, given) = current
    val left = current.left
    // All of them again after each tap, because they are usually all the same.
    var copies by remember(choosing.position, left) { mutableStateOf(left) }
    ChoiceSheet(mazzo::stopChoosing, opensHalfway = false) { choose ->
        // What ends it waits for the sheet to go down.
        fun act(ends: Boolean, action: () -> Unit) = if (ends) choose(action) else action()
        val onPrinting = { printing: Printing ->
            act(ends = current.isSingle && choosing.isLast) { mazzo.choose(current, printing, copies) }
        }.takeIf { current.isSingle || left > 0 }
        // Each row starts from the top.
        val listState = remember(choosing.position) { LazyListState() }
        LazyColumn(Modifier.weight(1f, fill = false), listState) {
            item { PageTitle(stringResource(Res.string.which_version)) }
            item {
                Box(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
                    val card = "${row.card.name} · ${row.card.number}"
                    val place = stringResource(Res.string.card_of, choosing.position + 1, choosing.rows.size)
                    SecondaryText(if (choosing.rows.size > 1) "$place · $card" else card)
                }
            }
            if (!current.isSingle) {
                item {
                    CopiesToGive(current, copies, onCopies = { copies = it }, onStartAgain = { mazzo.startAgain(current) })
                }
            }
            val original = row.printings.firstOrNull()
            if (row.printing == null && original != null && onPrinting != null) {
                item { NotSureButton { onPrinting(original) } }
            }
            items(row.printings, key = { it.key }) { printing ->
                val ofThis = current.copiesOf(printing)
                val isChosen = printing in given || printing == row.printing && ofThis > 0
                val copiesLabel = stringResource(Res.string.copies, ofThis)
                CardRow(
                    name = printingName(printing, withProduct = false),
                    details = printing.shownDetails,
                    Modifier.semantics { selected = isChosen },
                    picture = CardPrinting(row.card, printing),
                    onEnlarge = mazzo::enlarge,
                    onClick = onPrinting?.let { { it(printing) } },
                ) {
                    if (isChosen) RowNumber("$ofThis", Modifier.semantics { contentDescription = copiesLabel })
                }
            }
        }
        if (choosing.position == 0 && !current.canGoOn) return@ChoiceSheet
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (choosing.position > 0) {
                TextButton(
                    { mazzo.previousRow(current) },
                    Modifier.heightIn(min = 52.dp),
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurface),
                ) {
                    Text(stringResource(Res.string.previous))
                }
            }
            if (current.canGoOn) {
                MainButton(
                    when {
                        !choosing.isLast -> stringResource(Res.string.next)
                        choosing.adding == Emptying.Added -> stringResource(Res.string.add_to_collection, trayCopies)
                        choosing.adding == Emptying.OnTheWay -> stringResource(Res.string.on_the_way)
                        else -> stringResource(Res.string.done)
                    },
                    Modifier.weight(1f),
                    isEnabled = true,
                ) {
                    act(ends = choosing.isLast) { mazzo.nextRow(current) }
                }
            }
        }
    }
}

/** How many of the Copies left the next tap on a Printing takes. Not a stepper, which seems to take Copies out of the tray. */
@Composable
private fun CopiesToGive(row: ChoosingRow, copies: Int, onCopies: (Int) -> Unit, onStartAgain: () -> Unit) {
    val left = row.left
    val hasStarted = row.given.isNotEmpty()
    Column {
        if (hasStarted && left > 0) SecondaryText(pluralStringResource(Res.plurals.copies_left, left, left, row.row.quantity))
        if (left > 1) {
            if (!hasStarted) SecondaryText(stringResource(Res.string.how_many_same, left))
            FlowRow(Modifier.padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (some in 1..left) {
                    val name = if (some == left) stringResource(Res.string.all_copies, left) else "$some"
                    ChoiceChip(name, isChosen = some == copies, onTap = { onCopies(some) })
                }
            }
        }
        if (hasStarted) {
            Box(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
                RowButton(stringResource(Res.string.start_again), onStartAgain)
            }
        }
    }
}

/** What to do with the tray, always at hand while it holds something. */
@Composable
fun TrayActions(mazzo: Mazzo) {
    val tray by mazzo.tray.collectAsState()
    if (tray.isEmpty()) return
    Column(
        Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))
    ) {
        TrayButtons(mazzo, copies = tray.sumOf { it.quantity })
    }
}

@Composable
private fun TrayButtons(mazzo: Mazzo, copies: Int) {
    // Where the three do not fit in a line, "Add" goes below.
    FlowRow(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        TextButton(
            mazzo::discardTray,
            Modifier.heightIn(min = 52.dp),
            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurface),
        ) {
            Text(stringResource(Res.string.discard), textAlign = TextAlign.Center)
        }
        OutlinedButton(
            mazzo::sendTrayOnTheWay,
            Modifier.heightIn(min = 52.dp),
            shape = RoundedCornerShape(12.dp),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.onSurface),
        ) {
            Text(stringResource(Res.string.on_the_way), textAlign = TextAlign.Center)
        }
        MainButton(
            stringResource(Res.string.add_to_collection, copies),
            Modifier.weight(1f).widthIn(min = 200.dp),
            isEnabled = true,
            onClick = mazzo::addTray,
        )
    }
}
