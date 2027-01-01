package com.nextlayer.betweenly.ui

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable

/** Location tab. The map runs under the status bar and the dock; [insets] says how much they cover. */
@Composable
fun HomeScreen(insets: PaddingValues) {
    LocationPage(onBack = null, insets = insets)
}
