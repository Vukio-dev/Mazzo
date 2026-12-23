package com.vukio.mazzo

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
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vukio.mazzo.resources.Res
import com.vukio.mazzo.resources.add_cards
import com.vukio.mazzo.resources.collection
import com.vukio.mazzo.resources.decks
import com.vukio.mazzo.resources.friends
import com.vukio.mazzo.resources.profile
import org.jetbrains.compose.resources.stringResource

private val unselectedColor = Color(0xFFE6CFC8)

/** The floating bar. */
@Composable
fun Bar(selected: Tab, onTab: (Tab) -> Unit, onAdd: () -> Unit) {
    Surface(
        modifier = Modifier
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))
            .padding(14.dp),
        shape = RoundedCornerShape(26.dp),
        color = MaterialTheme.colorScheme.inverseSurface,
        shadowElevation = 8.dp,
    ) {
        Row(Modifier.padding(6.dp).selectableGroup(), verticalAlignment = Alignment.CenterVertically) {
            BarTab(Tab.Collection, MazzoIcons.Collection, stringResource(Res.string.collection), selected, onTab)
            BarTab(Tab.Decks, MazzoIcons.Decks, stringResource(Res.string.decks), selected, onTab)
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                Box(
                    Modifier
                        .size(52.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary)
                        .clickable(role = Role.Button, onClick = onAdd),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        MazzoIcons.Plus.outline,
                        contentDescription = stringResource(Res.string.add_cards),
                        tint = MaterialTheme.colorScheme.onPrimary,
                    )
                }
            }
            BarTab(Tab.Friends, MazzoIcons.Friends, stringResource(Res.string.friends), selected, onTab)
            BarTab(Tab.Profile, MazzoIcons.Profile, stringResource(Res.string.profile), selected, onTab)
        }
    }
}

@Composable
private fun RowScope.BarTab(tab: Tab, icon: MazzoIcon, label: String, selected: Tab, onTab: (Tab) -> Unit) {
    val isSelected = tab == selected
    val color = if (isSelected) MaterialTheme.colorScheme.inverseOnSurface else unselectedColor
    Column(
        Modifier
            .weight(1f)
            .clip(RoundedCornerShape(20.dp))
            .selectable(selected = isSelected, role = Role.Tab) { onTab(tab) }
            .heightIn(min = 52.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(1.dp, Alignment.CenterVertically),
    ) {
        Icon(if (isSelected) icon.filled else icon.outline, contentDescription = null, tint = color)
        Text(
            label,
            color = color,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
            maxLines = 1,
            // Shrinks only when a large system font would cut the word.
            autoSize = TextAutoSize.StepBased(minFontSize = 6.sp, maxFontSize = 11.sp),
        )
    }
}
