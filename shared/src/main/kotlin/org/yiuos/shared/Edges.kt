package org.yiuos.shared

import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge

/** Draws under the bars of Android, without the veil that newer versions put behind the buttons. */
fun ComponentActivity.wholeScreen() { enableEdgeToEdge(); window.isNavigationBarContrastEnforced = false }
