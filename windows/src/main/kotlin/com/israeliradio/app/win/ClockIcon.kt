package com.israeliradio.app.win

import java.awt.EventQueue
import java.awt.MenuItem
import java.awt.PopupMenu
import java.awt.SystemTray
import java.awt.TrayIcon
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState

/** OnAir beside the clock while its window is closed: one click opens it, the right button shows what else it can do. */
@Composable
fun ClockIcon(tooltip: String, actions: List<Pair<String, () -> Unit>?>, onOpen: () -> Unit) {
    val open by rememberUpdatedState(onOpen); val acts by rememberUpdatedState(actions)
    val icon = remember { if (!SystemTray.isSupported()) null else TrayIcon(javax.imageio.ImageIO.read(WinCom::class.java.getResource("/icon.png")), tooltip).apply { isImageAutoSize = true; addMouseListener(object : MouseAdapter() { override fun mouseClicked(e: MouseEvent) { if (e.button == MouseEvent.BUTTON1) open() } }) } }
    DisposableEffect(icon) { if (icon == null) EventQueue.invokeLater { open() } else runCatching { SystemTray.getSystemTray().add(icon) }.onFailure { EventQueue.invokeLater { open() } }; onDispose { if (icon != null) SystemTray.getSystemTray().remove(icon) } }
    LaunchedEffect(tooltip, actions.map { it?.first }) { icon?.toolTip = tooltip.take(120); icon?.popupMenu = PopupMenu().apply { actions.forEachIndexed { i, a -> if (a == null) addSeparator() else add(MenuItem(a.first).apply { addActionListener { acts.getOrNull(i)?.second?.invoke() } }) } } }
}
