package com.israeliradio.app.ui

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.israeliradio.app.R

/** How many web channels there are, or what they are. */
@Composable
private fun webSummary(): String {
    val lists by webStore(LocalContext.current).lists.collectAsStateWithLifecycle(); val n = lists.orEmpty().sumOf { it.channels.size }
    return if (n > 0) pluralStringResource(R.plurals.channels_n, n, n) else stringResource(R.string.web_entry_desc)
}

/** The way to your web pages from the TV tab. */
@Composable
fun WebEntry(modifier: Modifier = Modifier) {
    val ctx = LocalContext.current; val cs = MaterialTheme.colorScheme
    Row(modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp).clip(RoundedCornerShape(18.dp)).background(cs.surfaceContainerHigh).clickable { WebChannelsActivity.open(ctx) }.heightIn(min = 60.dp).padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(cs.secondaryContainer), contentAlignment = Alignment.Center) { Icon(painterResource(R.drawable.ic_public), null, Modifier.size(22.dp), tint = cs.onSecondaryContainer) }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) { Text(stringResource(R.string.web_channels), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium); Text(webSummary(), style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant) }
        Icon(painterResource(R.drawable.ic_chevron_right), null, tint = cs.onSurfaceVariant)
    }
}

/** The same in the TV settings. */
@Composable
fun WebSettings() { val ctx = LocalContext.current; SettingsGroup(null) { SettingsRow(stringResource(R.string.web_import), stringResource(R.string.web_settings_desc), R.drawable.ic_public, chevron = true) { WebChannelsActivity.open(ctx) } } }

/** A TV box's button for it. */
@Composable
fun WebChip() { val ctx = LocalContext.current; BoxChip(stringResource(R.string.web_channels), false) { WebChannelsActivity.open(ctx) } }

/** A file that turned out to be a list of web pages goes to its own importer. */
fun openWebList(ctx: android.content.Context, file: Uri) = WebChannelsActivity.open(ctx, file)
