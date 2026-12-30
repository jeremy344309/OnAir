package com.israeliradio.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

// Web channels are in the phone's and the TV box's app only.
@Composable fun WebEntry(@Suppress("UNUSED_PARAMETER") modifier: Modifier = Modifier) = Unit
@Composable fun WebSettings() = Unit
fun openWebList(@Suppress("UNUSED_PARAMETER") ctx: android.content.Context, @Suppress("UNUSED_PARAMETER") file: android.net.Uri) = Unit
