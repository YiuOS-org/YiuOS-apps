package org.yiuos.shared

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.remember
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

val CardShape = RoundedCornerShape(24.dp)
/** App icons everywhere: the soft shape of the shared design. */
val IconShape = RoundedCornerShape(31)

@Composable
fun Label(
    text: String, style: TextStyle = Yiu.body, color: Color = Yiu.colors.ink,
    modifier: Modifier = Modifier, lines: Int = Int.MAX_VALUE, align: TextAlign = TextAlign.Unspecified,
) = BasicText(
    text, modifier, style.copy(color = color, textAlign = align),
    maxLines = lines, overflow = TextOverflow.Ellipsis,
)

@Composable
fun Symbol(symbol: Symbols, size: Dp = 24.dp, color: Color = Yiu.colors.ink, modifier: Modifier = Modifier) {
    val paths = remember(symbol) {
        symbol.parts.map { it to PathParser().parsePathString(it.path).toPath() }
    }
    Canvas(modifier.size(size)) {
        scale(this.size.width / 24f, pivot = Offset.Zero) {
            for ((part, path) in paths) {
                if (part.fill) drawPath(path, color, style = Fill)
                if (part.stroke > 0) drawPath(
                    path, color, style = Stroke(part.stroke, cap = StrokeCap.Round, join = StrokeJoin.Round),
                )
            }
        }
    }
}

@Composable
fun YiuCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) =
    Column(
        modifier.fillMaxWidth().clip(CardShape).background(Yiu.colors.surface)
            .padding(horizontal = 16.dp, vertical = 4.dp),
        content = content,
    )

/** The thin line under every row of a card except the last. */
@Composable
fun Modifier.rowLine(last: Boolean): Modifier {
    val color = Yiu.colors.line
    return if (last) this else drawBehind {
        drawLine(color, Offset(0f, size.height), Offset(size.width, size.height), 1.dp.toPx())
    }
}

@Composable
fun SectionTitle(text: String) = Label(
    text, Yiu.section,
    modifier = Modifier.padding(start = 6.dp, end = 6.dp, top = 22.dp, bottom = 10.dp).semantics { heading() },
)

@Composable
fun ScreenTitle(text: String, end: @Composable RowScope.() -> Unit = {}) = Row(
    Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 14.dp).heightIn(min = 48.dp),
    horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
) {
    Label(text, Yiu.title, modifier = Modifier.weight(1f).padding(horizontal = 6.dp).semantics { heading() })
    end()
}

@Composable
fun BackLink(text: String, onClick: () -> Unit) = Row(
    Modifier.padding(top = 6.dp, bottom = 2.dp).clip(CircleShape)
        .clickable(role = Role.Button, onClickLabel = "Back", onClick = onClick)
        .height(48.dp).padding(end = 14.dp),
    horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically,
) {
    Symbol(Symbols.Back, color = Yiu.colors.accentInk)
    Label(text, Yiu.section, Yiu.colors.accentInk)
}

/** The small button at the end of a row. [name] tells people who listen to the screen which app it is for. */
@Composable
fun PillButton(text: String, name: String = "", main: Boolean = false, onClick: () -> Unit) = Box(
    Modifier.heightIn(min = 48.dp).widthIn(min = 76.dp).tapped(CircleShape, if (main) Yiu.colors.accent else Yiu.colors.control, onClick = onClick)
        .semantics { if (name.isNotEmpty()) contentDescription = "$text $name" }
        .padding(horizontal = 16.dp),
    contentAlignment = Alignment.Center,
) { Label(text, Yiu.button, if (main) Color.White else Yiu.colors.accentInk, lines = 1) }

/** The wide button for the one main action of a screen. */
@Composable
fun WideButton(
    text: String, modifier: Modifier = Modifier, main: Boolean = true, part: Float? = null, onClick: () -> Unit,
) {
    // How far a download is fills the button from the left.
    val filled = animateFloatAsState(part ?: 0f, Motion.soft(), label = "part")
    val fill = Yiu.colors.accent.copy(alpha = .28f)
    Box(
        modifier.fillMaxWidth().heightIn(min = 54.dp).tapped(CircleShape, if (main) Yiu.colors.accent else Yiu.colors.control, onClick = onClick)
            .then(if (part != null) Modifier.drawBehind { drawRect(fill, size = Size(size.width * filled.value, size.height)) } else Modifier)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) { Label(text, Yiu.row, if (main) Color.White else Yiu.colors.ink, align = TextAlign.Center) }
}

@Composable
fun RoundButton(symbol: Symbols, name: String, background: Color = Yiu.colors.control, ink: Color = Yiu.colors.ink, onClick: () -> Unit) = Box(
    Modifier.size(48.dp).tapped(CircleShape, background, onClick = onClick).semantics { contentDescription = name },
    contentAlignment = Alignment.Center,
) { Symbol(symbol, 22.dp, ink) }

@Composable
fun SwitchRow(title: String, second: String, on: Boolean, last: Boolean = false, onChange: (Boolean) -> Unit) = Row(
    Modifier.fillMaxWidth().rowLine(last)
        .toggleable(on, interactionSource = remember { MutableInteractionSource() }, indication = null, role = Role.Switch, onValueChange = onChange)
        .heightIn(min = 66.dp).padding(vertical = 6.dp),
    horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
) {
    Column(Modifier.weight(1f)) {
        Label(title, Yiu.row)
        if (second.isNotEmpty()) Label(second, Yiu.second, Yiu.colors.muted)
    }
    SwitchShape(on)
}

@Composable
private fun SwitchShape(on: Boolean) {
    val part = animateFloatAsState(if (on) 1f else 0f, Motion.soft(), label = "switch")
    val (accent, track) = Yiu.colors.accent to Yiu.colors.track
    Canvas(Modifier.size(52.dp, 32.dp)) {
        drawRoundRect(lerp(track, accent, part.value.coerceIn(0f, 1f)), cornerRadius = CornerRadius(size.height / 2))
        drawCircle(Color.White, 12.dp.toPx(), Offset((16 + 20 * part.value).dp.toPx(), size.height / 2))
    }
}

/** A switch that stands alone at the end of a row. [name] is what a screen reader says. */
@Composable
fun Switch(on: Boolean, name: String, onChange: (Boolean) -> Unit) = Box(
    Modifier.toggleable(on, interactionSource = remember { MutableInteractionSource() }, indication = null, role = Role.Switch, onValueChange = onChange)
        .semantics { contentDescription = name }.size(56.dp, 48.dp),
    contentAlignment = Alignment.Center,
) { SwitchShape(on) }

/** A row that leads somewhere. [end] is what is chosen there now. */
@Composable
fun LinkRow(title: String, second: String = "", end: String = "", symbol: Symbols? = null, last: Boolean = false, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().rowLine(last).clickable(role = Role.Button, onClick = onClick).heightIn(min = if (second.isEmpty()) 58.dp else 66.dp).padding(vertical = 5.dp),
    horizontalArrangement = Arrangement.spacedBy(13.dp), verticalAlignment = Alignment.CenterVertically,
) {
    if (symbol != null) Symbol(symbol)
    Column(Modifier.weight(1f)) { Label(title, Yiu.row); if (second.isNotEmpty()) Label(second, Yiu.second, Yiu.colors.muted) }
    if (end.isNotEmpty()) Label(end, Yiu.button, Yiu.colors.accentInk, Modifier.widthIn(max = 150.dp), 1)
    Symbol(Symbols.Forward, 18.dp, Yiu.colors.muted)
}

/** One of a few, as buttons under the question. */
@Composable
fun <T> Choices(title: String, second: String, all: List<Pair<String, T>>, chosen: T, last: Boolean = false, onPick: (T) -> Unit) = Column(Modifier.fillMaxWidth().rowLine(last).padding(top = 12.dp, bottom = 14.dp)) {
    if (title.isNotEmpty()) Label(title, Yiu.row)
    if (second.isNotEmpty()) Label(second, Yiu.second, Yiu.colors.muted)
    FlowRow(Modifier.padding(top = if (title.isEmpty()) 0.dp else 9.dp), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) { for ((name, value) in all) Chip(name, value == chosen, Yiu.colors.control) { onPick(value) } }
}

/** A box with a tick. The row around it takes the tap. */
@Composable
fun TickBox(on: Boolean) {
    val part = animateFloatAsState(if (on) 1f else 0f, Motion.bouncy(), label = "tick")
    val shape = RoundedCornerShape(8.dp)
    Box(Modifier.size(24.dp).border(2.dp, if (on) Yiu.colors.accent else Yiu.colors.muted, shape)) {
        Box(Modifier.matchParentSize().graphicsLayer { scaleX = part.value; scaleY = part.value; alpha = part.value.coerceIn(0f, 1f) }.background(Yiu.colors.accent, shape), Alignment.Center) { Symbol(Symbols.Check, 17.dp, Color.White) }
    }
}

/** The parts of an app, in a bar that floats over the page. The page needs [TABS] of room at its end. */
@Composable
fun FloatingTabs(tabs: List<Tab>, selected: String, modifier: Modifier = Modifier, onSelect: (String) -> Unit) = Box(
    modifier.fillMaxWidth().background(Brush.verticalGradient(.15f to Yiu.colors.background.copy(alpha = 0f), .55f to Yiu.colors.background)).navigationBarsPadding().padding(start = 16.dp, end = 16.dp, top = 30.dp, bottom = 12.dp),
) {
    val at = animateFloatAsState(tabs.indexOfFirst { it.name == selected }.toFloat(), Motion.soft(), label = "tab")
    val accent = Yiu.colors.accent
    Row(
        Modifier.fillMaxWidth().shadow(8.dp, CircleShape).background(Yiu.colors.surface, CircleShape).padding(4.dp).drawBehind {
            val wide = size.width / tabs.size
            drawRoundRect(accent, Offset(wide * at.value, 0f), Size(wide, size.height), CornerRadius(size.height / 2))
        },
    ) {
        for (tab in tabs) {
            val on = tab.name == selected
            Box(Modifier.weight(1f).height(54.dp).clip(CircleShape).selectable(on, role = Role.Tab) { onSelect(tab.name) }, Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Symbol(tab.symbol, 23.dp, if (on) Color.White else Yiu.colors.ink)
                    Label(tab.name, Yiu.text(12, 16, 600).capped(1.1f), if (on) Color.White else Yiu.colors.ink, lines = 1)
                }
                if (tab.badge > 0) Badge(tab.badge, Modifier.align(Alignment.TopCenter).offset(17.dp, 2.dp))
            }
        }
    }
}
val TABS = 104.dp

/** A card that opens another screen. */
@Composable
fun LinkCard(title: String, second: String, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().tapped(CardShape, Yiu.colors.surface, onClick = onClick).padding(horizontal = 16.dp, vertical = 14.dp),
    horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
) {
    Column(Modifier.weight(1f)) {
        Label(title, Yiu.row)
        Label(second, Yiu.second, Yiu.colors.muted)
    }
    Symbol(Symbols.Forward, 20.dp)
}

/** A symbol with a fact beside it. */
@Composable
fun FactRow(symbol: Symbols, title: String, second: String, last: Boolean = false) = Row(
    Modifier.fillMaxWidth().rowLine(last).padding(vertical = 13.dp),
    horizontalArrangement = Arrangement.spacedBy(13.dp),
) {
    Symbol(symbol)
    Column {
        Label(title, Yiu.text(16, 21, 600))
        Label(second, Yiu.second, Yiu.colors.muted)
    }
}

@Composable
fun WarningCard(text: String) = Row(
    Modifier.fillMaxWidth().clip(CardShape).background(Yiu.colors.surface)
        .padding(horizontal = 16.dp, vertical = 15.dp),
    horizontalArrangement = Arrangement.spacedBy(12.dp),
) {
    Symbol(Symbols.Warning, color = Yiu.colors.danger)
    Label(text)
}

@Composable
fun SearchField(
    value: String, hint: String, onChange: (String) -> Unit, modifier: Modifier = Modifier,
    onSearch: () -> Unit = {},
) = BasicTextField(
    value, onChange, modifier.fillMaxWidth(),
    textStyle = Yiu.body.copy(color = Yiu.colors.ink), singleLine = true,
    cursorBrush = SolidColor(Yiu.colors.accentInk),
    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search, autoCorrectEnabled = false),
    keyboardActions = KeyboardActions(onSearch = { onSearch() }),
    decorationBox = { field ->
        Row(
            Modifier.clip(CircleShape).background(Yiu.colors.surface).heightIn(min = 50.dp)
                .padding(horizontal = 18.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            Symbol(Symbols.Search, 22.dp, Yiu.colors.muted)
            Box(Modifier.weight(1f)) {
                if (value.isEmpty()) Label(hint, Yiu.body, Yiu.colors.muted, lines = 1)
                field()
            }
        }
    },
)

@Composable
fun Chip(text: String, on: Boolean, off: Color = Yiu.colors.surface, onClick: () -> Unit) {
    val touch = remember { MutableInteractionSource() }
    val color = animateColorAsState(if (on) Yiu.colors.accent else off, tween(Motion.QUICK), label = "chip")
    Box(
        Modifier.heightIn(min = 48.dp).bounce(touch).clip(CircleShape).drawBehind { drawRect(color.value) }
            .selectable(on, touch, Press, role = Role.Tab, onClick = onClick).padding(horizontal = 18.dp),
        contentAlignment = Alignment.Center,
    ) { Label(text, Yiu.button, if (on) Color.White else Yiu.colors.ink, lines = 1) }
}

/** Two parts of one screen, side by side. */
@Composable
fun Segments(names: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    val at = animateFloatAsState(selected.toFloat(), Motion.soft(), label = "segment")
    val surface = Yiu.colors.surface
    Row(
        Modifier.fillMaxWidth().clip(CircleShape).background(Yiu.colors.control).padding(3.dp).drawBehind {
            val wide = size.width / names.size
            drawRoundRect(surface, Offset(wide * at.value, 0f), Size(wide, size.height), CornerRadius(size.height / 2))
        },
    ) {
    names.forEachIndexed { i, name ->
        Box(
            Modifier.weight(1f).heightIn(min = 44.dp).clip(CircleShape)
                .selectable(i == selected, role = Role.Tab) { onSelect(i) },
            contentAlignment = Alignment.Center,
        ) { Label(name, Yiu.button, if (i == selected) Yiu.colors.ink else Yiu.colors.muted) }
    }
    }
}

class Tab(val name: String, val symbol: Symbols, val badge: Int = 0)

@Composable
fun BottomTabs(tabs: List<Tab>, selected: String, modifier: Modifier = Modifier, onSelect: (String) -> Unit) = Column(modifier.fillMaxWidth().background(Yiu.colors.surface)) {
    Spacer(Modifier.fillMaxWidth().height(1.dp).background(Yiu.colors.line))
    Row(Modifier.padding(horizontal = 8.dp)) {
        for (tab in tabs) {
            val color = if (tab.name == selected) Yiu.colors.accentInk else Yiu.colors.muted
            Box(
                Modifier.weight(1f).height(62.dp).clip(RoundedCornerShape(16.dp))
                    .selectable(tab.name == selected, role = Role.Tab) { onSelect(tab.name) },
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    val size = animateFloatAsState(if (tab.name == selected) 1.12f else 1f, Motion.bouncy(), label = "tab")
                    Symbol(tab.symbol, 23.dp, color, Modifier.graphicsLayer { scaleX = size.value; scaleY = size.value })
                    Label(tab.name, Yiu.text(12, 16, 600), color, lines = 1)
                }
                if (tab.badge > 0) Badge(tab.badge, Modifier.align(Alignment.TopCenter).offset(17.dp, 4.dp))
            }
        }
    }
}

@Composable
fun Badge(count: Int, modifier: Modifier = Modifier, color: Color = Yiu.colors.badge) = Box(
    modifier.pop().heightIn(min = 19.dp).widthIn(min = 19.dp).background(color, CircleShape)
        .padding(horizontal = 4.dp),
    contentAlignment = Alignment.Center,
) { Label(if (count > 99) "99+" else "$count", Yiu.text(12, 17, 600), Color.White) }

@Composable
fun BoxScope.Scrim(onClose: () -> Unit) = Box(
    Modifier.matchParentSize().background(Color.Black.copy(alpha = .5f))
        .clickable(remember { MutableInteractionSource() }, null, onClickLabel = "Close", onClick = onClose),
)
