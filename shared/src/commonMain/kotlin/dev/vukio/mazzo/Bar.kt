package dev.vukio.mazzo

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.vukio.mazzo.resources.Res
import dev.vukio.mazzo.resources.add_cards
import dev.vukio.mazzo.resources.collection
import dev.vukio.mazzo.resources.decks
import dev.vukio.mazzo.resources.friends
import dev.vukio.mazzo.resources.in_tray
import dev.vukio.mazzo.resources.profile
import dev.vukio.mazzo.resources.waiting_for_you
import org.jetbrains.compose.resources.stringResource

private val unselectedColor = Color(0xFFE6CFC8)

/** The floating bar. [waiting] is how many Copies are in the tray, and [news] what the badge of Friends says. */
@Composable
fun Bar(selected: Tab, onTab: (Tab) -> Unit, waiting: Int, news: Int, onAdd: () -> Unit) {
    val inTray = stringResource(Res.string.in_tray, waiting)
    val page = MaterialTheme.colorScheme.background
    Surface(
        modifier = Modifier
            // The rows fade out before they reach the bar, so that none shows below it.
            .background(Brush.verticalGradient(0f to page.copy(alpha = 0f), 0.5f to page))
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))
            .padding(16.dp),
        shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.inverseSurface,
        shadowElevation = 8.dp,
    ) {
        Row(Modifier.padding(8.dp).selectableGroup(), verticalAlignment = Alignment.CenterVertically) {
            BarTab(Tab.Collection, MazzoIcons.Collection, stringResource(Res.string.collection), selected, onTab)
            BarTab(Tab.Decks, MazzoIcons.Decks, stringResource(Res.string.decks), selected, onTab)
            BadgedBox(
                badge = { TrayBadge(waiting) },
                Modifier.weight(1f).wrapContentWidth(),
            ) {
                Box(
                    Modifier
                        .size(52.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary)
                        .clickable(role = Role.Button, onClick = onAdd)
                        .semantics { if (waiting > 0) stateDescription = inTray },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        MazzoIcons.Plus.outline,
                        contentDescription = stringResource(Res.string.add_cards),
                        tint = MaterialTheme.colorScheme.onPrimary,
                    )
                }
            }
            BarTab(Tab.Friends, MazzoIcons.Friends, stringResource(Res.string.friends), selected, onTab, news)
            BarTab(Tab.Profile, MazzoIcons.Profile, stringResource(Res.string.profile), selected, onTab)
        }
    }
}

/** For the badges: the bar cuts those that grow with the system font, and elsewhere only their number would grow. */
@Composable
private fun WithoutLargeText(content: @Composable () -> Unit) {
    val density = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides Density(density.density, minOf(density.fontScale, 1f)), content = content)
}

/** Pops up when Undo brings the Copies back to the tray. */
@Composable
private fun TrayBadge(waiting: Int) {
    AnimatedVisibility(
        waiting > 0,
        enter = scaleIn(spring(dampingRatio = 0.7f, Spring.StiffnessMedium), initialScale = 0.6f) + fadeIn(tween(100)),
        exit = ExitTransition.None,
    ) {
        // The button says it.
        if (waiting > 0) CountBadge(waiting, Modifier.clearAndSetSemantics {}, MaterialTheme.colorScheme.inverseOnSurface)
    }
}

@Composable
private fun CountBadge(count: Int, modifier: Modifier, colour: Color) {
    WithoutLargeText {
        Badge(modifier, containerColor = colour, contentColor = MaterialTheme.colorScheme.onPrimary) {
            Text("$count", fontWeight = FontWeight.Bold)
        }
    }
}

/** How many things wait for the player in a tab. Nothing if there are none. */
@Composable
fun NewsBadge(count: Int) {
    if (count == 0) return
    val label = stringResource(Res.string.waiting_for_you, count)
    CountBadge(count, Modifier.clearAndSetSemantics { contentDescription = label }, MaterialTheme.colorScheme.primary)
}

@Composable
private fun RowScope.BarTab(tab: Tab, icon: MazzoIcon, label: String, selected: Tab, onTab: (Tab) -> Unit, news: Int = 0) {
    val isSelected = tab == selected
    val color = if (isSelected) MaterialTheme.colorScheme.inverseOnSurface else unselectedColor
    Column(
        Modifier
            .weight(1f)
            .clip(RoundedCornerShape(20.dp))
            .selectable(selected = isSelected, role = Role.Tab) { onTab(tab) }
            .heightIn(min = 52.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
    ) {
        BadgedBox(badge = { NewsBadge(news) }) {
            Icon(if (isSelected) icon.filled else icon.outline, contentDescription = null, tint = color)
        }
        // Up to 13 dp every word fits, so a large system font leaves them all the same size.
        val size = with(LocalDensity.current) { minOf(11.sp.toDp(), 13.dp).toSp() }
        val smallest = with(LocalDensity.current) { 6.dp.toSp() }
        Text(
            label,
            // The rounded corners of the tab would cut a word as wide as it.
            Modifier.padding(horizontal = 4.dp),
            color = color,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
            // A taller line would push the badge above the icon out of the tab, which cuts it.
            lineHeight = with(LocalDensity.current) { 16.dp.toSp() },
            maxLines = 1,
            // Shrinks only where the screen is too narrow for the word.
            autoSize = TextAutoSize.StepBased(minFontSize = smallest, maxFontSize = size),
        )
    }
}
