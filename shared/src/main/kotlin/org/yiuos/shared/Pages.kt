package org.yiuos.shared

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

@Composable
fun Modifier.inCard(first: Boolean, last: Boolean) = this.clip(RoundedCornerShape(if (first) 24.dp else 0.dp, if (first) 24.dp else 0.dp, if (last) 24.dp else 0.dp, if (last) 24.dp else 0.dp)).background(Yiu.colors.surface)
@Composable
fun Page(modifier: Modifier = Modifier, bottom: Dp = 120.dp, content: LazyListScope.() -> Unit) = LazyColumn(modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)).imePadding(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = bottom + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()), content = content)
@Composable
fun BoxScope.Below(high: Dp, content: @Composable BoxScope.() -> Unit) = Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Brush.verticalGradient(0f to Yiu.colors.background.copy(alpha = 0f), .55f to Yiu.colors.background)).navigationBarsPadding().height(high), Alignment.BottomCenter, content = content)
@Composable fun Small(text: String, modifier: Modifier = Modifier) = Label(text, Yiu.text(14, 20), Yiu.colors.muted, modifier.padding(horizontal = 6.dp))
@Composable fun Nothing(text: String) = Label(text, color = Yiu.colors.muted, modifier = Modifier.fillMaxWidth().padding(vertical = 70.dp, horizontal = 20.dp), align = TextAlign.Center)
@Composable fun Act(symbol: Symbols, name: String, scope: RowScope, color: Color = Yiu.colors.ink, onClick: () -> Unit) = with(scope) { Column(Modifier.weight(1f).height(54.dp).tapped(RoundedCornerShape(27.dp), Color.Transparent, onClick = onClick), Arrangement.Center, Alignment.CenterHorizontally) { Symbol(symbol, 23.dp, color); Label(name, Yiu.text(12, 16, 600).capped(), color, lines = 1) } }
@Composable fun Tick() = Box(Modifier.size(26.dp).pop().clip(CircleShape).background(Color(0xFFB53E0C)), Alignment.Center) { Symbol(Symbols.Check, 16.dp, Color.White) }
@Composable
fun ColumnScope.NameSheet(title: String, old: String, button: String, done: (String) -> Unit) { var typed by rememberSaveable { mutableStateOf(old) }; SheetTitle(title); Field("Name", typed, "Name") { typed = it }; Spacer(Modifier.height(14.dp)); WideButton(button, Modifier.fillMaxWidth()) { if (typed.isNotBlank()) done(typed) } }

/** What the app is busy with, above the tabs. [part] is from 0 to 1. */
@Composable
fun BoxScope.TaskBar(title: String, part: Float, stop: () -> Unit) = Row(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(start = 16.dp, end = 16.dp, bottom = 104.dp).fillMaxWidth().clip(RoundedCornerShape(26.dp)).background(Yiu.colors.ink).padding(start = 18.dp, end = 6.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
    Column(Modifier.weight(1f)) {
        Label(title, Yiu.text(15, 20, 600), Yiu.colors.background, lines = 1)
        Box(Modifier.padding(top = 5.dp, end = 12.dp).fillMaxWidth().height(4.dp).clip(CircleShape).background(Yiu.colors.background.copy(alpha = .25f)).semantics { progressBarRangeInfo = if (part > 0) ProgressBarRangeInfo(part, 0f..1f) else ProgressBarRangeInfo.Indeterminate }) { Box(Modifier.fillMaxWidth(part.coerceIn(0f, 1f)).fillMaxHeight().clip(CircleShape).background(Color(0xFFE8642C))) }
    }
    TextButton("Stop", Yiu.colors.background, onClick = stop)
}
