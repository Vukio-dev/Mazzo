package dev.vukio.mazzo

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.compose.AsyncImage
import coil3.disk.DiskCache
import coil3.map.Mapper
import dev.vukio.mazzo.resources.Res
import dev.vukio.mazzo.resources.card_cost
import dev.vukio.mazzo.resources.card_counter
import dev.vukio.mazzo.resources.card_life
import dev.vukio.mazzo.resources.card_power
import dev.vukio.mazzo.resources.close
import dev.vukio.mazzo.resources.counts_as_regular
import dev.vukio.mazzo.resources.next_version
import dev.vukio.mazzo.resources.number_on_the_way
import dev.vukio.mazzo.resources.no_leader
import dev.vukio.mazzo.resources.previous_version
import dev.vukio.mazzo.resources.see_large
import dev.vukio.mazzo.resources.unofficial_text
import dev.vukio.mazzo.resources.unreleased
import dev.vukio.mazzo.resources.you_have
import okio.FileSystem
import org.jetbrains.compose.resources.MissingResourceException
import org.jetbrains.compose.resources.stringResource

/** Loads the full-size picture of a [Printing] from the internet, and keeps up to 100 MB of them on the phone. */
fun pictureLoader(context: PlatformContext) = ImageLoader.Builder(context)
    .components { add(Mapper<Printing, String> { printing, _ -> printing.picture }) }
    .diskCache {
        DiskCache.Builder()
            .directory(FileSystem.SYSTEM_TEMPORARY_DIRECTORY / "pictures")
            .maxSizeBytes(100L * 1024 * 1024)
            .build()
    }
    .build()

/**
 * The small picture that the app ships with this [name], or null if it was built without it or before the Printing or
 * product came out. On iPhone it is never null, and a missing picture only fails when it loads.
 */
private fun shippedPicture(name: String) = try {
    Res.getUri("files/pictures/$name.jpg")
} catch (_: MissingResourceException) {
    null
}

/** The small picture of a Printing or, while there is none, words in the shape of a card. */
@Composable
fun CardPicture(
    cardPrinting: CardPrinting,
    modifier: Modifier = Modifier,
    onClickLabel: String = stringResource(Res.string.see_large),
    /** Also loads the full-size picture. */
    isLarge: Boolean = false,
    /** Too small for words: without a picture it only has its number. */
    isSmall: Boolean = false,
    /** Null for one that only shows, which lets touches through. */
    onClick: (() -> Unit)?,
) {
    val (card, printing) = cardPrinting
    // It has no picture to ask for.
    if (card.isUnreleased) return UnreleasedPicture(card, modifier, onClickLabel, isLarge, isSmall, onClick)
    CardShape("${card.name}, ${printing.idAndDetails}", modifier, onClickLabel, isLarge, onClick) {
        PictureOr(printing.shippedName, printing, isLarge) {
            if (isSmall) Box(Modifier.cardBorder().fillMaxSize().padding(4.dp), contentAlignment = Alignment.Center) { SmallNumber(card) }
            else Placeholder(cardPrinting, Modifier.cardBorder())
        }
    }
}

private val Printing.shippedName get() = "$language/$id"

internal val cardShape = RoundedCornerShape(percent = 5)

@Composable
private fun Modifier.cardBorder() = border(1.dp, MaterialTheme.colorScheme.outlineVariant, cardShape)

/** The outline of a card, which a screen reader reads as its [description]. */
@Composable
private fun CardShape(
    description: String, modifier: Modifier, onClickLabel: String, isLarge: Boolean, onClick: (() -> Unit)?, content: @Composable () -> Unit,
) {
    val touch = if (onClick == null) Modifier else {
        // The picture takes the touch from its row, so it answers to holding too.
        Modifier.combinedClickable(onClickLabel = onClickLabel, onLongClick = onClick.takeIf { !isLarge }, onClick = onClick)
    }
    Box(
        modifier
            .aspectRatio(600f / 838f)
            .clip(cardShape)
            .then(touch)
            .clearAndSetSemantics { contentDescription = description },
    ) { content() }
}

/** What an Unreleased [card] has in place of a picture. */
@Composable
private fun UnreleasedPicture(
    card: Card, modifier: Modifier, onClickLabel: String, isLarge: Boolean, isSmall: Boolean, onClick: (() -> Unit)?,
) {
    val mark = stringResource(Res.string.unreleased)
    CardShape("${card.name}, ${card.number}, $mark", modifier, onClickLabel, isLarge, onClick) {
        if (isSmall) {
            val colour = MaterialTheme.colorScheme.outline
            Box(Modifier.fillMaxSize().dashedBorder(colour).padding(4.dp), contentAlignment = Alignment.Center) { SmallNumber(card) }
        } else Column(
            Modifier.cardBorder().fillMaxSize().padding(4.dp),
            Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
            Alignment.CenterHorizontally,
        ) {
            PlaceholderText(card.number, weight = FontWeight.Medium)
            PlaceholderText(mark)
        }
    }
}

/** The number of a [card] in two lines, such as "EB06" over "004". */
@Composable
private fun SmallNumber(card: Card) =
    // The shape does not grow with large text, so the text shrinks more.
    PlaceholderText(
        card.number.replace("-", "\n"), maxLines = 2, weight = FontWeight.Medium, textAlign = TextAlign.Center, smallest = 3.sp,
    )

private fun Modifier.dashedBorder(colour: Color) = drawBehind {
    val width = 1.5.dp.toPx()
    drawRoundRect(
        colour,
        Offset(width / 2, width / 2),
        Size(size.width - width, size.height - width),
        // The corners of the shape of a card.
        CornerRadius(size.minDimension * 0.05f),
        Stroke(width, pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx()))),
    )
}

/** A wide crop of the upper part of a [leader]. Without a picture, a plain band with its [name], if there is one. */
@Composable
fun LeaderArt(leader: CardPrinting?, name: String?, modifier: Modifier = Modifier) {
    val shownName = name ?: stringResource(Res.string.no_leader)
    Box(
        modifier
            .fillMaxWidth()
            .aspectRatio(16f / 7f)
            .clipToBounds()
            .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.07f))
            .clearAndSetSemantics { contentDescription = shownName },
    ) {
        val band = @Composable {
            Column(
                Modifier.fillMaxSize().padding(12.dp),
                Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
                Alignment.CenterHorizontally,
            ) {
                val color = MaterialTheme.colorScheme.onSurfaceVariant
                Icon(MazzoIcons.Decks.outline, contentDescription = null, tint = color)
                Text(shownName, color = color, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        if (leader == null || leader.card.isUnreleased) band() else PictureOr(leader.printing.shippedName, leader.printing, isLarge = true, isCropped = true, band)
    }
}

/**
 * The picture shipped with the name [shipped] or, without it, the [full] one, which is a [Printing] or an address. Over a
 * [placeholder] while there is none. [isCropped] fills the space from the top.
 */
@Composable
private fun PictureOr(shipped: String, full: Any, isLarge: Boolean, isCropped: Boolean = false, placeholder: @Composable () -> Unit) {
    var source by remember(full) { mutableStateOf(shippedPicture(shipped) ?: full) }
    val isShipped = source != full
    var hasPicture by remember(full) { mutableStateOf(isShipped) }
    var hasFull by remember(full) { mutableStateOf(false) }
    val alignment = if (isCropped) Alignment.TopCenter else Alignment.Center
    val scale = if (isCropped) ContentScale.Crop else ContentScale.Fit
    if (!hasPicture) placeholder()
    if (!hasFull) {
        AsyncImage(
            source,
            contentDescription = null,
            Modifier.fillMaxSize(),
            onSuccess = { hasPicture = true },
            onError = {
                hasPicture = false
                source = full
            },
            alignment = alignment,
            contentScale = scale,
        )
    }
    // Replaces the small one once it arrives, which would show through a transparent one. Offline it only does if it is
    // on the phone.
    if (isLarge && isShipped) {
        AsyncImage(
            full,
            contentDescription = null,
            Modifier.fillMaxSize(),
            onSuccess = {
                hasPicture = true
                hasFull = true
            },
            alignment = alignment,
            contentScale = scale,
        )
    }
}

@Composable
private fun Placeholder(cardPrinting: CardPrinting, modifier: Modifier) {
    val (card, printing) = cardPrinting
    Column(modifier.fillMaxSize().padding(4.dp)) {
        PlaceholderText(card.name, Modifier.weight(1f), maxLines = 4, FontWeight.Medium)
        PlaceholderText(card.colours.map { colourName(it) }.joinToString(" · "))
        // The card number and, after it, what tells its Printings apart.
        PlaceholderText(printingName(printing), maxLines = 2)
    }
}

/** The small picture of a [product], which opens the full one with [onClick], or its code and name while there is none. */
@Composable
fun ProductPicture(product: ProductToBuy, onClick: () -> Unit) {
    val modifier = Modifier.size(72.dp).clip(productShape)
    // The row that has it says the same as the label.
    if (product.picture == null) Box(modifier.clearAndSetSemantics {}) { ProductLabel(product) }
    else ProductPicture(product, product.picture, modifier, stringResource(Res.string.see_large), isLarge = false, onClick)
}

private val productShape = RoundedCornerShape(8.dp)

@Composable
private fun ProductPicture(
    product: ProductToBuy, address: String, modifier: Modifier, onClickLabel: String, isLarge: Boolean, onClick: () -> Unit,
) {
    Box(
        modifier
            // The full one is transparent around the product, and the small one is white.
            .background(Color.White)
            .combinedClickable(onClickLabel = onClickLabel, onLongClick = onClick.takeIf { !isLarge }, onClick = onClick)
            .clearAndSetSemantics { contentDescription = "${product.name}, ${product.code}" },
    ) {
        PictureOr("products/${product.code}", address, isLarge) { ProductLabel(product) }
    }
}

/** What stands for the picture of a [product]. */
@Composable
private fun ProductLabel(product: ProductToBuy) {
    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, productShape)
            .padding(6.dp),
    ) {
        PlaceholderText(product.code, weight = FontWeight.Bold)
        PlaceholderText(product.name, Modifier.weight(1f), maxLines = 4)
    }
}

/** The full picture of a [product], over whatever was on the screen. */
@Composable
fun LargeProductDialog(product: ProductToBuy, onClose: () -> Unit) {
    val address = product.picture ?: return
    FullScreenDialog(onClose) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.safeDrawingPadding()) {
                IconButton(onClose, Modifier.padding(start = 8.dp)) {
                    Icon(MazzoIcons.Close.outline, contentDescription = stringResource(Res.string.close))
                }
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    ProductPicture(
                        product, address, Modifier.fillMaxWidth().aspectRatio(1f), stringResource(Res.string.close), isLarge = true, onClose,
                    )
                    SecondaryText("${product.name} · ${product.code}")
                }
            }
        }
    }
}

/** Shrinks to fit from the width of a screen to that of a row. */
@Composable
private fun PlaceholderText(
    text: String, modifier: Modifier = Modifier, maxLines: Int = 1, weight: FontWeight? = null, textAlign: TextAlign? = null,
    smallest: TextUnit = 6.sp,
) {
    Text(
        text,
        modifier,
        fontWeight = weight,
        textAlign = textAlign,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
        // Shrinks with the text, or two lines would not fit in the smallest shapes.
        lineHeight = 1.2.em,
        autoSize = TextAutoSize.StepBased(minFontSize = smallest, maxFontSize = 14.sp),
    )
}

/** The card that the player opened, at full width, over whatever was on the screen. */
@Composable
fun LargeCardDialog(mazzo: Mazzo) {
    val large by mazzo.large.collectAsState()
    val shown = large ?: return
    val (card, printing) = shown
    FullScreenDialog(mazzo::closeLarge) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.safeDrawingPadding()) {
                IconButton(mazzo::closeLarge, Modifier.padding(start = 8.dp)) {
                    Icon(MazzoIcons.Close.outline, contentDescription = stringResource(Res.string.close))
                }
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                    if (card.isUnreleased) {
                        UnreleasedData(card)
                    } else {
                        CardPicture(
                            CardPrinting(card, printing),
                            Modifier.fillMaxWidth(),
                            onClickLabel = stringResource(Res.string.close),
                            isLarge = true,
                            onClick = mazzo::closeLarge,
                        )
                        SecondaryText("${card.name} · ${printing.idAndDetails}")
                    }
                }
                Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Arrow(MazzoIcons.Previous, stringResource(Res.string.previous_version), shown.previous, mazzo::enlarge)
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            stringResource(Res.string.you_have, shown.quantity),
                            textAlign = TextAlign.Center,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                        )
                        if (shown.onTheWay > 0) Text(stringResource(Res.string.number_on_the_way, shown.onTheWay))
                    }
                    Arrow(MazzoIcons.Next, stringResource(Res.string.next_version), shown.next, mazzo::enlarge)
                }
            }
        }
    }
}

/** What stands for the picture of an Unreleased [card] that is open: its data, as tall as its text needs. */
@Composable
private fun UnreleasedData(card: Card) {
    Column(
        Modifier
            .padding(horizontal = 20.dp, vertical = 8.dp)
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp))
            .padding(20.dp),
        Arrangement.spacedBy(12.dp),
    ) {
        SmallText("${card.number} · ${stringResource(Res.string.unreleased)}")
        Text(card.name, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
        Text((listOf(card.type) + card.colours.map { colourName(it) }).joinToString(" · "))
        val figures = listOfNotNull(
            card.cost?.let { stringResource(Res.string.card_cost, it) },
            card.life?.let { stringResource(Res.string.card_life, it) },
            card.power?.let { stringResource(Res.string.card_power, it) },
            card.counter?.let { stringResource(Res.string.card_counter, it) },
        )
        if (figures.isNotEmpty()) Text(figures.joinToString(" · "), fontWeight = FontWeight.Medium)
        card.effect?.let { Text(it) }
        card.trigger?.let { Text(it) }
        StateText(MazzoIcons.Info, stringResource(Res.string.unofficial_text))
        StateText(MazzoIcons.Info, stringResource(Res.string.counts_as_regular))
    }
}

/** Off when there is nothing on that side. */
@Composable
private fun Arrow(icon: MazzoIcon, label: String, to: Printing?, onMove: (Printing) -> Unit) {
    IconButton({ to?.let(onMove) }, enabled = to != null) { Icon(icon.outline, contentDescription = label) }
}
