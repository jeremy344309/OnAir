package com.israeliradio.app.ui

import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.ListItemColors
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.TextUnitType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.israeliradio.app.R
import com.israeliradio.app.ui.theme.LocalOnAirStyle
import com.israeliradio.app.ui.theme.Look

/** A screen's title in the look's own font and colour, the same on every tab. */
@Composable
fun ScreenTitle(text: String, main: Boolean = true) {
    val style = LocalOnAirStyle.current
    val plain = style.look == Look.RETRO || style.look == Look.BLOCKS
    Text(
        if (style.capsHeaders && main) text.uppercase() else text,
        // (One size on every page; a long title gets a smaller one rather than an end that is cut off.)
        style = MaterialTheme.typography.headlineSmall.copy(fontFamily = style.display, fontSize = if (text.length > 22) 20.sp else if (text.length > 16) 23.sp else 26.sp),
        fontWeight = if (plain) FontWeight.Normal else FontWeight.Bold,
        letterSpacing = if (style.capsHeaders && main) TextUnit(2f, TextUnitType.Sp) else TextUnit.Unspecified,
        color = when (style.look) {
            Look.RETRO -> Color(0xFFB8461F)
            Look.NEON -> Color(0xFFFF2BD6)
            else -> MaterialTheme.colorScheme.onSurface
        },
        maxLines = 1, overflow = TextOverflow.Ellipsis,
    )
}

/** Top bar without a box of its own: the screen's background continues behind the title. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OnAirTopBar(title: String, onBack: (() -> Unit)? = null, actions: @Composable RowScope.() -> Unit = {}) {
    TopAppBar(
        colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent, scrolledContainerColor = Color.Transparent),
        title = { ScreenTitle(title, main = onBack == null) },
        navigationIcon = { if (onBack != null && !LocalBox.current) IconButton(onClick = onBack) { Icon(painterResource(R.drawable.ic_arrow_back), stringResource(R.string.back)) } },
        actions = actions,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OnAirLargeTopBar(title: String, scroll: TopAppBarScrollBehavior, onBack: (() -> Unit)? = null) {
    LargeTopAppBar(
        colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent, scrolledContainerColor = Color.Transparent),
        title = { ScreenTitle(title) }, scrollBehavior = scroll,
        navigationIcon = { if (onBack != null && !LocalBox.current) IconButton(onClick = onBack) { Icon(painterResource(R.drawable.ic_arrow_back), stringResource(R.string.back)) } },
    )
}

/** A button of the top bar that says in words what it opens. */
@Composable
fun WordButton(text: String, icon: Int, onClick: () -> Unit) = CappedText(1.2f) {
    androidx.compose.material3.FilledTonalButton(onClick = onClick, modifier = Modifier.padding(end = 12.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 12.dp, end = 16.dp)) {
        Icon(painterResource(icon), null, Modifier.size(20.dp)); androidx.compose.foundation.layout.Spacer(Modifier.width(8.dp)); Text(text, maxLines = 1)
    }
}

/** List rows without their own background, so the look's background shows. */
@Composable
fun clearList(selected: Boolean = false): ListItemColors = ListItemDefaults.colors(
    containerColor = if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent,
)

/** The tabs at the bottom, in the look's colours and with its line, glow or cut-out edge. */
@Composable
fun OnAirNavigationBar(tabs: List<Tab>, current: Tab, onSelect: (Tab) -> Unit) {
    val style = LocalOnAirStyle.current
    val bar = style.bar
    val colors = if (bar == null) NavigationBarItemDefaults.colors() else NavigationBarItemDefaults.colors(
        selectedIconColor = bar.onSelected, selectedTextColor = bar.selectedText, indicatorColor = bar.selected,
        unselectedIconColor = bar.on.copy(alpha = .78f), unselectedTextColor = bar.on.copy(alpha = .78f),
    )
    NavigationBar(
        containerColor = bar?.container ?: androidx.compose.material3.NavigationBarDefaults.containerColor,
        modifier = Modifier.fillMaxWidth().then(
            if (bar?.line == null) Modifier else Modifier.drawBehind {
                val w = bar.lineWidth.toPx()
                if (style.glow) for (i in 1..4) drawLine(bar.line.copy(alpha = .10f), Offset(0f, 0f), Offset(size.width, 0f), w * (1 + i * 3))
                drawLine(bar.line, Offset(0f, -w / 2), Offset(size.width, -w / 2), w)
            },
        ),
    ) {
        tabs.forEach { t ->
            NavigationBarItem(
                selected = current == t, onClick = { onSelect(t) }, colors = colors,
                icon = { Icon(painterResource(t.icon), null) },
                label = { TabLabel(stringResource(t.label)) },
            )
        }
    }
}

/** A tab's name: one line that gets smaller instead of losing its end when the phone's text is large. */
@Composable
fun TabLabel(text: String, style: androidx.compose.ui.text.TextStyle = MaterialTheme.typography.labelMedium) {
    val density = androidx.compose.ui.platform.LocalDensity.current
    // Beyond 1.3× the five names can't fit side by side; the icons and TalkBack carry them from there.
    androidx.compose.runtime.CompositionLocalProvider(
        androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(density.density, density.fontScale.coerceAtMost(1.3f)),
    ) {
        androidx.compose.foundation.text.BasicText(
            text, maxLines = 1, overflow = TextOverflow.Ellipsis,
            style = style.copy(color = androidx.compose.material3.LocalContentColor.current),
            autoSize = androidx.compose.foundation.text.TextAutoSize.StepBased(minFontSize = 9.sp(), maxFontSize = style.fontSize, stepSize = 0.5.sp()),
        )
    }
}

private fun Int.sp() = TextUnit(toFloat(), TextUnitType.Sp)
private fun Double.sp() = TextUnit(toFloat(), TextUnitType.Sp)
