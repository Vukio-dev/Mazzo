package com.vukio.mazzo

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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.compose.AsyncImage
import coil3.disk.DiskCache
import coil3.map.Mapper
import com.vukio.mazzo.resources.Res
import com.vukio.mazzo.resources.card_cost
import com.vukio.mazzo.resources.card_counter
import com.vukio.mazzo.resources.card_life
import com.vukio.mazzo.resources.card_power
import com.vukio.mazzo.resources.close
import com.vukio.mazzo.resources.next_version
import com.vukio.mazzo.resources.no_leader
import com.vukio.mazzo.resources.previous_version
import com.vukio.mazzo.resources.see_large
import com.vukio.mazzo.resources.unofficial_text
import com.vukio.mazzo.resources.unreleased
import com.vukio.mazzo.resources.you_have
import okio.FileSystem
import org.jetbrains.compose.resources.MissingResourceException
import org.jetbrains.compose.resources.stringResource

/**
 * Loads the full-size picture of a [Printing] from the phone if [mazzo] has it there, or else from the internet, of which
 * it keeps up to 100 MB.
 */
fun pictureLoader(context: PlatformContext, mazzo: Mazzo) = ImageLoader.Builder(context)
    .components { add(Mapper<Printing, Any> { printing, _ -> mazzo.keptPicture(printing) ?: printing.picture }) }
    .diskCache {
        DiskCache.Builder()
            .directory(FileSystem.SYSTEM_TEMPORARY_DIRECTORY / "pictures")
            .maxSizeBytes(100L * 1024 * 1024)
            .build()
    }
    .build()

/**
 * The small picture that the app ships, or null if it was built without it or before the Printing came out. On iPhone
 * it is never null, and a missing picture only fails when it loads.
 */
private fun shippedPicture(printing: Printing) = try {
    Res.getUri("files/pictures/${printing.language}/${printing.id}.jpg")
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
    /** Null for one that only shows, which lets touches through. */
    onClick: (() -> Unit)?,
) {
    val (card, printing) = cardPrinting
    CardShape("${card.name}, ${printing.id}", modifier, onClickLabel, isLarge, onClick) {
        PictureOr(printing, isLarge) { Placeholder(cardPrinting, Modifier.cardBorder()) }
    }
}

private val cardShape = RoundedCornerShape(percent = 5)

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

/** What an Unreleased [card] has in place of a picture. A null [onClick] lets touches through. */
@Composable
fun UnreleasedPicture(card: Card, modifier: Modifier = Modifier, onClick: (() -> Unit)?) {
    val mark = stringResource(Res.string.unreleased)
    CardShape("${card.name}, ${card.number}, $mark", modifier, stringResource(Res.string.see_large), isLarge = false, onClick) {
        Column(
            Modifier.cardBorder().fillMaxSize().padding(4.dp),
            Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
            Alignment.CenterHorizontally,
        ) {
            PlaceholderText(card.number, weight = FontWeight.Medium)
            PlaceholderText(mark)
        }
    }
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
        if (leader == null) band() else PictureOr(leader.printing, isLarge = true, isCropped = true, band)
    }
}

/** The picture of [printing], over a [placeholder] while there is none. [isCropped] fills the space from the top. */
@Composable
private fun PictureOr(printing: Printing, isLarge: Boolean, isCropped: Boolean = false, placeholder: @Composable () -> Unit) {
    var source by remember(printing) { mutableStateOf(shippedPicture(printing) ?: printing) }
    val isShipped = source != printing
    var hasPicture by remember(printing) { mutableStateOf(isShipped) }
    val alignment = if (isCropped) Alignment.TopCenter else Alignment.Center
    val scale = if (isCropped) ContentScale.Crop else ContentScale.Fit
    if (!hasPicture) placeholder()
    AsyncImage(
        source,
        contentDescription = null,
        Modifier.fillMaxSize(),
        onSuccess = { hasPicture = true },
        onError = {
            hasPicture = false
            source = printing
        },
        alignment = alignment,
        contentScale = scale,
    )
    // Covers the small one once it arrives. Offline it only does if it is on the phone.
    if (isLarge && isShipped) {
        AsyncImage(
            printing,
            contentDescription = null,
            Modifier.fillMaxSize(),
            onSuccess = { hasPicture = true },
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
        PlaceholderText(printing.id)
    }
}

/** What stands for the picture of a [product]. The row that has it says the same. */
@Composable
fun ProductLabel(product: ProductToBuy) {
    Column(
        Modifier
            .size(72.dp)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(8.dp))
            .padding(6.dp)
            .clearAndSetSemantics {},
    ) {
        PlaceholderText(product.code, weight = FontWeight.Bold)
        PlaceholderText(product.name, Modifier.weight(1f), maxLines = 4)
    }
}

/** Shrinks to fit from the width of a screen to that of a row. */
@Composable
private fun PlaceholderText(text: String, modifier: Modifier = Modifier, maxLines: Int = 1, weight: FontWeight? = null) {
    Text(
        text,
        modifier,
        fontWeight = weight,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
        autoSize = TextAutoSize.StepBased(minFontSize = 6.sp, maxFontSize = 14.sp),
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
                    CardPicture(
                        CardPrinting(card, printing),
                        Modifier.fillMaxWidth(),
                        onClickLabel = stringResource(Res.string.close),
                        isLarge = true,
                        onClick = mazzo::closeLarge,
                    )
                    SecondaryText("${card.name} · ${printing.idAndDetails}")
                }
                Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Arrow(MazzoIcons.Previous, stringResource(Res.string.previous_version), shown.previous, mazzo::enlarge)
                    Text(
                        stringResource(Res.string.you_have, shown.quantity),
                        Modifier.weight(1f),
                        textAlign = TextAlign.Center,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                    )
                    Arrow(MazzoIcons.Next, stringResource(Res.string.next_version), shown.next, mazzo::enlarge)
                }
            }
        }
    }
}

/** The data of the Unreleased card that the player opened, over whatever was on the screen. */
@Composable
fun UnreleasedDialog(mazzo: Mazzo) {
    val large by mazzo.largeUnreleased.collectAsState()
    val card = large ?: return
    FullScreenDialog(mazzo::closeLarge) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.safeDrawingPadding()) {
                IconButton(mazzo::closeLarge, Modifier.padding(start = 8.dp)) {
                    Icon(MazzoIcons.Close.outline, contentDescription = stringResource(Res.string.close))
                }
                // As tall as its text needs, which may be more than a card.
                Column(
                    Modifier
                        .verticalScroll(rememberScrollState())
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
                }
            }
        }
    }
}

/** Off when there is nothing on that side. */
@Composable
private fun Arrow(icon: MazzoIcon, label: String, to: Printing?, onMove: (Printing) -> Unit) {
    IconButton({ to?.let(onMove) }, enabled = to != null) { Icon(icon.outline, contentDescription = label) }
}
