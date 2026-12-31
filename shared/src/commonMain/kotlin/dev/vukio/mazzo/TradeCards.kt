package dev.vukio.mazzo

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.vukio.mazzo.resources.Res
import dev.vukio.mazzo.resources.cards_count
import dev.vukio.mazzo.resources.changed_new
import dev.vukio.mazzo.resources.changed_quantity
import dev.vukio.mazzo.resources.changed_taken_out
import dev.vukio.mazzo.resources.collection_had
import dev.vukio.mazzo.resources.copies
import dev.vukio.mazzo.resources.copies_added
import dev.vukio.mazzo.resources.copies_before
import dev.vukio.mazzo.resources.copies_left_out
import dev.vukio.mazzo.resources.it_has_changed
import dev.vukio.mazzo.resources.see_less
import dev.vukio.mazzo.resources.see_more
import dev.vukio.mazzo.resources.unreleased
import dev.vukio.mazzo.resources.you_have_only
import dev.vukio.mazzo.resources.you_lack_copies
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

private val pictureWidth = 48.dp
private val pictureGap = 6.dp
private val sideGap = 16.dp

/** One side of a Trade: what it has now and what the version before had of which there is none left. */
private class Side(val title: String, val copies: List<TradedCopies>, val noLonger: List<TradedCopies>)

/**
 * The cards of a [trade]: small pictures of each side or, after "See more", the list in their place. Below, what must not stay
 * hidden.
 */
@Composable
fun TradeCards(trade: Trade, mazzo: Mazzo) {
    // In a lazy list it is kept by the key of its item, so by Trade.
    var isOpen by rememberSaveable { mutableStateOf(false) }
    val sides = listOf(
        Side(givenTitle(trade), trade.given, trade.noLongerGiven),
        Side(receivedTitle(trade), trade.received, trade.noLongerReceived),
    )
    if (isOpen) sides.forEach { SideList(it.title, it.copies + it.noLonger, mazzo) }
    else SidePictures(sides.filter { it.copies.isNotEmpty() }) { isOpen = true }
    Column(Modifier.padding(horizontal = 20.dp)) {
        val lacking = trade.given.filter { it.onlyHas != null }.map { it.card.name }.distinct()
        val changes = trade.changes
        val parts = listOf(
            Res.plurals.changed_new to changes.new,
            Res.plurals.changed_quantity to changes.otherQuantity,
            Res.plurals.changed_taken_out to changes.takenOut,
        ).filter { it.second > 0 }.map { (text, count) -> pluralStringResource(text, count, count) }
        // Clear of the pictures.
        if (lacking.isNotEmpty() || parts.isNotEmpty()) Spacer(Modifier.height(8.dp))
        lacking.forEach {
            StateText(MazzoIcons.Warning, stringResource(Res.string.you_lack_copies, it), MaterialTheme.colorScheme.error)
        }
        if (parts.isNotEmpty()) StateText(MazzoIcons.Info, stringResource(Res.string.it_has_changed, parts.joinToString()))
        TextButton({ isOpen = !isOpen }, contentPadding = PaddingValues(0.dp)) {
            Text(
                stringResource(if (isOpen) Res.string.see_less else Res.string.see_more),
                color = MaterialTheme.colorScheme.onSurface,
                fontWeight = FontWeight.Bold,
                textDecoration = TextDecoration.Underline,
            )
        }
    }
}

/** Next to each other when the pictures and the title of each fit in half the width, and otherwise one below the other. */
@Composable
private fun SidePictures(sides: List<Side>, onOpen: () -> Unit) {
    val titles = sides.map { side ->
        val count = side.copies.sumOf { it.quantity }
        "${side.title} · ${pluralStringResource(Res.plurals.cards_count, count, count)}"
    }
    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
        val style = MaterialTheme.typography.titleSmall
        val measurer = rememberTextMeasurer()
        val density = LocalDensity.current
        val half = (maxWidth - sideGap) / 2
        fun fits(side: Int) = (pictureWidth + pictureGap) * sides[side].copies.size - pictureGap <= half &&
            with(density) { measurer.measure(titles[side], style, softWrap = false).size.width.toDp() } <= half
        // Large text takes the whole width.
        val isBeside = sides.size == 2 && density.fontScale < 1.3f && fits(0) && fits(1)
        if (isBeside) {
            Row(horizontalArrangement = Arrangement.spacedBy(sideGap)) {
                sides.forEachIndexed { index, side -> SideStrip(titles[index], side.copies, half, onOpen, Modifier.weight(1f)) }
            }
        } else {
            val width = maxWidth
            Column { sides.forEachIndexed { index, side -> SideStrip(titles[index], side.copies, width, onOpen) } }
        }
    }
}

/** A title and a line of pictures in [width], which a screen reader reads as one sentence with all the cards. */
@Composable
private fun SideStrip(title: String, side: List<TradedCopies>, width: Dp, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    val (shown, left) = side.pictures(((width + pictureGap) / (pictureWidth + pictureGap)).toInt())
    val sentence = "$title. " + side.pictures(side.size).shown.map { spoken(it) }.joinToString(". ")
    Column(modifier.padding(top = 12.dp).clearAndSetSemantics { contentDescription = sentence }) {
        Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
        Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(pictureGap)) {
            shown.forEach { SmallCopies(it) }
            if (left > 0) {
                Box(
                    Modifier
                        .width(pictureWidth)
                        .aspectRatio(600f / 838f)
                        .clip(cardShape)
                        .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.07f))
                        .clickable(onClickLabel = stringResource(Res.string.see_more), onClick = onOpen)
                        .padding(2.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("+$left", fontWeight = FontWeight.Bold, maxLines = 1, autoSize = TextAutoSize.StepBased(6.sp, 16.sp))
                }
            }
        }
    }
}

/** What a screen reader says of some [copies] among the pictures. */
@Composable
private fun spoken(copies: TradedCopies): String {
    val before = copies.before
    return listOfNotNull(
        "${copies.quantity} ${copies.card.name}",
        printingName(copies.printing),
        stringResource(Res.string.unreleased).takeIf { copies.printing.isUnreleased },
        copies.onlyHas?.let { stringResource(Res.string.you_have_only, it) },
        if (copies.isChanged && before != null) {
            stringResource(if (before == 0) Res.string.copies_added else Res.string.copies_before, before)
        } else null,
    ).joinToString()
}

/** A small picture with its quantity, and the marks of what is lacking and of what changed. */
@Composable
private fun SmallCopies(copies: TradedCopies) {
    val colours = MaterialTheme.colorScheme
    Box(Modifier.width(pictureWidth)) {
        CardPicture(CardPrinting(copies.card, copies.printing), Modifier.fillMaxWidth(), isSmall = true, onClick = null)
        if (copies.onlyHas != null) Box(Modifier.matchParentSize().border(2.dp, colours.error, cardShape))
        // One above the other, away from the quantity.
        Column {
            if (copies.onlyHas != null) Mark(MazzoIcons.Warning, colours.background, colours.error)
            if (copies.isChanged) Mark(MazzoIcons.Edit, colours.primary, colours.onPrimary)
        }
        Text(
            "${copies.quantity}",
            Modifier.align(Alignment.BottomEnd).background(colours.onSurface, CircleShape).widthIn(min = 18.dp).padding(horizontal = 5.dp),
            color = colours.background,
            textAlign = TextAlign.Center,
            fontWeight = FontWeight.Bold,
            style = MaterialTheme.typography.labelMedium,
        )
    }
}

/** A sign that grows with the text, but no more than what two of them take of a small picture. */
@Composable
private fun Mark(icon: MazzoIcon, background: Color, tint: Color) {
    val size = with(LocalDensity.current) { minOf(17.sp.toDp(), 20.dp) }
    Icon(icon.outline, contentDescription = null, Modifier.background(background, CircleShape).padding(2.dp).size(size), tint)
}

/** Every Printing of one side, with what "See more" says of each. */
@Composable
private fun SideList(title: String, side: List<TradedCopies>, mazzo: Mazzo) {
    if (side.isEmpty()) return
    SecondaryText(title)
    side.forEach { copies ->
        val quantityLabel = stringResource(Res.string.copies, copies.quantity)
        TradedRow(copies, mazzo, below = {
            WillHave(copies)
            copies.onlyHas?.let { StateText(MazzoIcons.Warning, stringResource(Res.string.you_have_only, it), MaterialTheme.colorScheme.error) }
            if (copies.isShort) StateText(MazzoIcons.Info, stringResource(Res.string.collection_had, copies.inCollection))
            val before = copies.before
            if (before != null && before != copies.quantity) {
                val difference = when {
                    before == 0 -> Res.string.copies_added
                    copies.quantity == 0 -> Res.string.copies_left_out
                    else -> Res.string.copies_before
                }
                StateText(MazzoIcons.Info, stringResource(difference, before))
            }
        }) {
            RowNumber("${copies.quantity}", Modifier.semantics { contentDescription = quantityLabel })
        }
    }
}
