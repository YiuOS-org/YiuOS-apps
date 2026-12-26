package org.yiuos.shared

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

/** Figtree has no Greek letters. The ones from Android must be as thick as the rest. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class GreekTest {
    @get:Rule val rule = createComposeRule()
    @Test fun greekGetsThickToo() {
        var weight by mutableIntStateOf(400)
        rule.setContent { Box(Modifier.size(200.dp, 60.dp).background(Color.White).testTag("box")) { Label("Μαρία", Yiu.text(32, 40, weight), Color.Black) } }
        fun ink(): Double { rule.waitForIdle(); val map = rule.onNodeWithTag("box").captureToImage().toPixelMap(); var sum = 0.0; for (x in 0 until map.width) for (y in 0 until map.height) sum += 1 - map[x, y].red; return sum }
        val thin = ink(); weight = 700; val thick = ink()
        assertTrue("$thin $thick", thick > thin * 1.15)
    }
}
