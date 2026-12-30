package com.israeliradio.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.israeliradio.app.R
import com.israeliradio.app.ui.theme.Spacing

/** A titled group of settings rows on a rounded card. */
@Composable
fun SettingsGroup(title: String?, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = Spacing.l)) {
        if (title != null) {
            Text(
                themedHeader(title), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(start = Spacing.l, top = Spacing.xl, bottom = Spacing.s),
            )
        }
        val style = com.israeliradio.app.ui.theme.LocalOnAirStyle.current
        val shape = MaterialTheme.shapes.large
        Surface(
            shape = shape, color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier.fillMaxWidth().padding(end = style.hardShadow, bottom = style.hardShadow).themedFrame(style, shape, if (style.glow) style.borderColor else null),
        ) {
            Column(Modifier.padding(vertical = Spacing.xs), content = content)
        }
    }
}

@Composable
private fun RowIcon(icon: Int?) {
    if (icon == null) return
    Box(Modifier.size(36.dp).clip(CircleShape).background(MaterialTheme.colorScheme.secondaryContainer), contentAlignment = Alignment.Center) {
        Icon(painterResource(icon), null, tint = MaterialTheme.colorScheme.onSecondaryContainer, modifier = Modifier.size(20.dp))
    }
    Spacer(Modifier.width(Spacing.l))
}

@Composable
private fun RowTexts(title: String, summary: String?, modifier: Modifier, danger: Boolean = false, /** advice, a little stronger than the description */ said: String? = null) {
    Column(modifier) {
        Text(title, style = MaterialTheme.typography.bodyLarge, color = if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
        if (!summary.isNullOrBlank()) {
            Text(summary, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 8, overflow = TextOverflow.Ellipsis)
        }
        if (said != null) Text(said, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface.copy(alpha = .9f), modifier = Modifier.padding(top = 4.dp))
    }
}

/** A row that opens something (a dialog or a sub-page); shows its current value under the title. */
@Composable
fun SettingsRow(title: String, summary: String? = null, icon: Int? = null, chevron: Boolean = false, danger: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    PressRow(RowAct.Open(onClick), enabled = enabled) {
        RowIcon(icon)
        RowTexts(title, summary, Modifier.weight(1f), danger)
        if (chevron) Icon(painterResource(R.drawable.ic_chevron_right), null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** A row that opens a choice: its name, and what is chosen now at the end (with large text under it). */
@Composable
fun SettingsValue(title: String, value: String, onClick: () -> Unit) {
    if (androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.25f || value.length > 26) { SettingsRow(title, value, null, chevron = true, onClick = onClick); return }
    PressRow(RowAct.Open(onClick)) {
        Text(title, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f)); Spacer(Modifier.width(Spacing.m))
        Text(value, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = androidx.compose.ui.text.style.TextAlign.End, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(4.dp)); Icon(painterResource(R.drawable.ic_chevron_right), null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** A row with a switch: the whole row toggles (one stop for TalkBack). */
@Composable
fun SettingsSwitch(title: String, summary: String? = null, icon: Int? = null, checked: Boolean, enabled: Boolean = true, /** which way is better for most people; null: a matter of taste */ best: Boolean? = null, /** when to do otherwise */ tip: Int? = null, onChange: (Boolean) -> Unit) {
    // One line and the mark; the rest on a press of the "i". (A remote has nothing to press inside a row: there it all stands.)
    val box = LocalBox.current; val (first, rest) = remember(summary) { firstSentence(summary) }
    val more = listOfNotNull(rest, tip?.let { stringResource(it) }).joinToString(" ").ifEmpty { null }; var all by androidx.compose.runtime.saveable.rememberSaveable(title) { androidx.compose.runtime.mutableStateOf(false) }
    PressRow(RowAct.Switch(checked) { onChange(!checked) }, enabled = enabled) {
        RowIcon(icon)
        Column(Modifier.weight(1f)) {
            RowTexts(title, if (box || all) summary else first, Modifier, said = if (box || all) tip?.let { stringResource(it) } else null)
            if (best != null) Text(stringResource(if (best) R.string.best_on else R.string.best_off).trimEnd('.'), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 2.dp))
        }
        if (more != null && !box) androidx.compose.material3.IconButton(onClick = { all = !all }) { Icon(painterResource(R.drawable.ic_info), stringResource(if (all) R.string.show_less else R.string.explain_fmt, title), Modifier.size(20.dp), tint = if (all) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant) }
        else Spacer(Modifier.width(Spacing.m))
        Switch(checked = checked, onCheckedChange = null, enabled = enabled)
    }
}

/** The first sentence, and what comes after it (null: nothing). */
internal fun firstSentence(s: String?): Pair<String?, String?> { val i = s?.let { Regex("[.!?] +(?=\\S)").find(it) } ?: return s to null; return s.substring(0, i.range.first + 1) to s.substring(i.range.last + 1).trim().ifEmpty { null } }

@Composable
fun SettingsDivider() = HorizontalDivider(Modifier.padding(start = 68.dp), color = MaterialTheme.colorScheme.surface)

/** A note inside a group (one short paragraph). */
@Composable
fun SettingsNote(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.fillMaxWidth().padding(horizontal = Spacing.l, vertical = Spacing.m))
}

/** @param best why this one is recommended; null: it isn't */
data class ChoiceOption<T>(val value: T, val label: String, val desc: String? = null, val best: String? = null)

/** The mark on the choice that is better for most people. The reason stands under it. */
@Composable
fun BestMark(modifier: Modifier = Modifier) {
    Text(stringResource(R.string.recommended), style = MaterialTheme.typography.labelMedium, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSecondaryContainer, maxLines = 1,
        modifier = modifier.clip(androidx.compose.foundation.shape.RoundedCornerShape(50)).background(MaterialTheme.colorScheme.secondaryContainer).padding(horizontal = 10.dp, vertical = 3.dp))
}

/** A choice's words: its name, what it does, and (on the recommended one) the mark with the reason. */
@Composable
fun ChoiceWords(label: String, desc: String?, best: String?) {
    Column {
        Text(label, style = MaterialTheme.typography.bodyLarge)
        if (best != null) BestMark(Modifier.padding(top = 4.dp, bottom = 2.dp))
        val soft = MaterialTheme.colorScheme.onSurfaceVariant
        best?.ifEmpty { null }?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface) }
        desc?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = soft) }
    }
}

/**
 * One choice from a list, in a dialog.
 * @param note what a change does, or that it is a matter of taste
 */
@Composable
fun <T> ChoiceDialog(title: String, options: List<ChoiceOption<T>>, selected: T, onDismiss: () -> Unit, note: String? = null, onPick: (T) -> Unit) {
    val long = options.size > 25
    var q by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf("") }
    @Composable fun row(i: Int, o: ChoiceOption<T>) = PressRow(
        RowAct.Choose(o.value == selected) { onPick(o.value); onDismiss() }, Modifier.clip(MaterialTheme.shapes.medium).boxFirst(o.value == selected || i == 0 && options.none { it.value == selected }),
        least = 48.dp, padding = androidx.compose.foundation.layout.PaddingValues(horizontal = if (LocalBox.current) 14.dp else 0.dp, vertical = Spacing.s),
    ) {
        RadioButton(selected = o.value == selected, onClick = null)
        Spacer(Modifier.width(Spacing.m))
        ChoiceWords(o.label, o.desc, o.best)
    }
    @Composable fun said() { note?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(bottom = Spacing.s)) } }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            // A long list (every country) is searched, and only the rows in sight are drawn.
            if (long) Column {
                said()
                val list = androidx.compose.runtime.remember(options, q) { if (q.isBlank()) options else options.filter { it.label.contains(q.trim(), true) } }
                if (!LocalBox.current) SearchField(q, { q = it }, stringResource(R.string.find_in_list), Modifier.padding(bottom = Spacing.s))
                val at = androidx.compose.foundation.lazy.rememberLazyListState((options.indexOfFirst { it.value == selected } - 2).coerceAtLeast(0))
                androidx.compose.foundation.lazy.LazyColumn(Modifier.selectableGroup().heightIn(max = 420.dp), at) { items(list.size) { i -> row(i, list[i]) } }
            } else Column(Modifier.selectableGroup().verticalScroll(rememberScrollState())) { said(); options.forEachIndexed { i, o -> row(i, o) } }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/** Buttons row inside a group. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun SettingsButtons(content: @Composable () -> Unit) {
    androidx.compose.foundation.layout.FlowRow(Modifier.fillMaxWidth().padding(horizontal = Spacing.l, vertical = Spacing.s), horizontalArrangement = Arrangement.spacedBy(Spacing.s)) { content() }
}

/** A question before something goes for good: what is lost, and a button that says what it does. */
@Composable
fun AskFirst(text: String, yes: String, onNo: () -> Unit, title: String? = null, extra: (@Composable () -> Unit)? = null, onYes: () -> Unit) = AlertDialog(
    onDismissRequest = onNo, title = title?.let { { Text(it) } }, text = { Column { Text(text); extra?.invoke() } },
    confirmButton = { TextButton(onClick = { onNo(); onYes() }) { Text(yes, color = MaterialTheme.colorScheme.error) } },
    dismissButton = { TextButton(onClick = onNo, modifier = Modifier.boxFirst()) { Text(stringResource(R.string.cancel)) } },
)
