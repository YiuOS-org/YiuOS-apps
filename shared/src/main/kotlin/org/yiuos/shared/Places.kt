package org.yiuos.shared

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.SaveableStateHolder
import androidx.compose.runtime.saveable.rememberSaveableStateHolder

/** Remembers what was typed and how far each screen on the [way] was scrolled, until you leave that screen for good. */
@Composable
fun rememberPlaces(way: List<String>): SaveableStateHolder {
    val kept = rememberSaveableStateHolder(); val seen = remember { HashSet<String>() }
    LaunchedEffect(way) { (seen - way.toSet()).forEach(kept::removeState); seen.retainAll(way.toSet()); seen += way }
    return kept
}
