package com.israeliradio.app.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import com.israeliradio.app.viz.Cover
import com.israeliradio.app.viz.Scene
import com.israeliradio.app.viz.Stage
import com.israeliradio.app.viz.VizSource

@Composable
internal fun ChipPicture(style: VisualizerStyle, make: (Stage) -> Scene, source: () -> VizSource, moving: Boolean, cover: Cover, modifier: Modifier, pixels: Int, rate: Int, guarded: Boolean, onFail: () -> Unit) {
    Image(painterResource(style.still), null, modifier.fillMaxSize(), contentScale = ContentScale.Crop)
}
