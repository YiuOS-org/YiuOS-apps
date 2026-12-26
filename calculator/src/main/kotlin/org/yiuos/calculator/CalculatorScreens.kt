package org.yiuos.calculator

import android.view.HapticFeedbackConstants
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.yiuos.shared.*
import java.time.Instant

/** What the screens need from Android. */
interface Outside {
    /** Whether there are copied words that were not pasted yet. It does not read them. */
    fun copied(): Boolean
    fun paste(): String?
    fun copy(text: String)
    fun toNotes(text: String)
    fun say(text: String)
}

@Composable
fun CalculatorScreens(model: CalculatorModel, outside: Outside) {
    var history by rememberSaveable { mutableStateOf(false) }
    BackHandler(history) { history = false }
    Box(Modifier.fillMaxSize().background(Yiu.colors.background)) {
        AnimatedContent(history, Modifier.fillMaxSize(), transitionSpec = { Motion.screenIn(targetState) togetherWith Motion.screenOut(targetState) using null }, label = "screen") { shown ->
            Box(Modifier.fillMaxSize().background(Yiu.colors.background).onlyWhile { history == shown }) {
                if (shown) HistoryScreen(model, outside) { history = false } else MainScreen(model, outside) { model.settle(); history = true }
            }
        }
    }
}

/** Keys are already large, so very large text grows them only a little. Otherwise they would not fit on the screen. */
@Composable
private fun Keys(content: @Composable () -> Unit) {
    val now = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides Density(now.density, now.fontScale.coerceAtMost(1.15f)), content = content)
}

/** Whether there is so little height that things stand beside each other, and how much height is left for the parts. */
private class Room(val wide: Boolean, val height: Dp)

@Composable
private fun MainScreen(model: CalculatorModel, outside: Outside, history: () -> Unit) = BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding(), Alignment.TopCenter) {
    val wide = maxWidth > maxHeight && maxHeight < 480.dp
    val room = Room(wide, maxHeight)
    val top: @Composable () -> Unit = { Top(model, history) }
    Box(Modifier.widthIn(max = if (wide) 1000.dp else 520.dp).fillMaxSize().padding(horizontal = if (wide) 28.dp else 16.dp)) {
        // The three parts lie beside each other, so nothing slides in from the side.
        val shown = model.tab
        AnimatedContent(shown, Modifier.fillMaxSize(), transitionSpec = { Motion.tabIn togetherWith Motion.tabOut using null }, label = "tab") { tab ->
            Box(Modifier.fillMaxSize().onlyWhile { model.tab == tab }) {
                when (tab) {
                    Tab.Calculate -> Calculate(model, outside, room, top)
                    Tab.Convert -> Convert(model, room, top)
                    Tab.Bill -> BillPart(model, room, top)
                }
            }
        }
        // While the parts change, the row above them stays where it is.
        if (!wide) Box(Modifier.padding(top = 8.dp).background(Yiu.colors.background)) { top() }
    }
}

/** Above the parts there is a free place of this height, unless the phone is turned sideways. */
private val TOP = 60.dp

@Composable
private fun Top(model: CalculatorModel, history: () -> Unit) = Keys {
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        Row(Modifier.clip(CircleShape).background(Yiu.colors.control)) {
            for (tab in Tab.entries) {
                val on = model.tab == tab
                val color by animateColorAsState(if (on) Yiu.colors.accent else Yiu.colors.accent.copy(alpha = 0f), tween(Motion.QUICK), label = "tab")
                Box(Modifier.height(48.dp).clip(CircleShape).background(color).selectable(on, role = Role.Tab) { model.go(tab) }.padding(horizontal = 15.dp), Alignment.Center) { Label(tab.name, Yiu.button, if (on) Color.White else Yiu.colors.ink, lines = 1) }
            }
        }
        if (model.tab == Tab.Convert) RoundButton(Symbols.Swap, "Swap the two units") { model.turn(model.turn.copy(from = model.turn.to, to = model.turn.from)) }
        else RoundButton(Symbols.Clock, "History", onClick = history)
    }
}

/** One key. [held] is for a long press. */
@Composable
private fun Key(text: String, name: String, height: Dp, modifier: Modifier = Modifier, background: Color = Color.Transparent, ink: Color = Yiu.colors.ink, style: TextStyle = Yiu.text(26, 32, 500), symbol: Symbols? = null, buzz: Boolean = false, held: (() -> Unit)? = null, onClick: () -> Unit) {
    val touch = remember { MutableInteractionSource() }
    val view = LocalView.current
    fun feel() { if (buzz) view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP) }
    Box(
        modifier.height(height).bounce(touch, .92f).clip(RoundedCornerShape(26.dp)).background(background)
            .combinedClickable(touch, Press, role = Role.Button, onLongClick = held?.let { { feel(); it() } }, onLongClickLabel = held?.let { "Clear" }) { feel(); onClick() }.semantics { contentDescription = name },
        Alignment.Center,
    ) { if (symbol != null) Symbol(symbol, 26.dp, ink) else Label(text, style, ink, Modifier.clearAndSetSemantics { }, 1) }
}

private class Small(val text: String, val name: String = text, val put: String? = null, val act: (() -> Unit)? = null)

@Composable
private fun Calculate(model: CalculatorModel, outside: Outside, room: Room, top: @Composable () -> Unit) {
    val line = model.line
    val choices = model.choices
    fun put(key: String) = model.change(model.line.add(key))
    var second by rememberSaveable { mutableStateOf(false) }
    val more = choices.more || room.wide
    val first = listOf(Small("±", "Change the sign") { model.change(model.line.flip()) }, Small("√", "Square root", "√("), Small("x²", "Squared", "²"), Small("π", "Pi", "π"))
    val angle = if (choices.deg) Small("Deg", "Angles in degrees. Change to radians") { model.set { it.copy(deg = false) } } else Small("Rad", "Angles in radians. Change to degrees") { model.set { it.copy(deg = true) } }
    val rest = listOf(angle) + if (second) listOf(
        Small("sin⁻¹", put = "asin("), Small("cos⁻¹", put = "acos("), Small("tan⁻¹", put = "atan("), Small("sinh", put = "sinh("), Small("cosh", put = "cosh("), Small("tanh", put = "tanh("),
        Small("sinh⁻¹", put = "asinh("), Small("cosh⁻¹", put = "acosh("), Small("tanh⁻¹", put = "atanh("), Small("∛", "Cube root", "∛("), Small("x³", "Cubed", "³"), Small("2ˣ", "2 to the power of", "2^("), Small("n!", "Factorial", "!"),
    ) else listOf(
        Small("sin", put = "sin("), Small("cos", put = "cos("), Small("tan", put = "tan("), Small("ln", put = "ln("), Small("log", put = "log("), Small("1/x", "One divided by", "1÷"), Small("|x|", "Without the sign", "abs("),
        Small("xʸ", "To the power of", "^"), Small("e", put = "e"), Small("eˣ", "e to the power of", "e^("), Small("10ˣ", "10 to the power of", "10^("), Small("(", "Open bracket", "("), Small(")", "Close bracket", ")"),
    )
    val page = @Composable { modifier: Modifier, height: Dp ->
        Key("", "Second page of keys", height, modifier, if (second) Yiu.colors.accent else Yiu.colors.control, if (second) Color.White else Yiu.colors.ink, symbol = Symbols.Swap, buzz = choices.buzz) { second = !second }
    }
    val small = @Composable { one: Small, modifier: Modifier, height: Dp -> Key(one.text, one.name, height, modifier, style = Yiu.text(17, 22, 600), buzz = choices.buzz) { one.act?.invoke() ?: put(one.put ?: one.text) } }

    /** The rows of five keys that open above the main ones. */
    val science = @Composable { columns: Int, height: Dp, toggle: Boolean ->
        val keys = ArrayList<@Composable (Modifier) -> Unit>()
        for (one in first) keys += { small(one, it, height) }
        if (toggle) keys += { modifier ->
            val turn = animateFloatAsState(if (choices.more) 180f else 0f, Motion.soft(), label = "arrow")
            Key("", if (choices.more) "Fewer keys" else "More keys", height, modifier, Yiu.colors.control, buzz = choices.buzz, symbol = null) { model.set { it.copy(more = !it.more) } }
            Box(modifier.height(height), Alignment.Center) { Symbol(Symbols.Expand, 22.dp, modifier = Modifier.graphicsLayer { rotationZ = turn.value }) }
        }
        if (more) { keys += { page(it, height) }; for (one in rest) keys += { small(one, it, height) } }
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            keys.chunked(columns).forEachIndexed { r, row ->
                key(r) {
                    Row(if (r > 0 && toggle) Modifier.appear(r - 1) else Modifier, Arrangement.spacedBy(4.dp)) {
                        for (one in row) Box(Modifier.weight(1f)) { one(Modifier.fillMaxWidth()) }
                        repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
    }

    val main = @Composable { height: Dp, gap: Dp ->
        val (plain, quiet) = Yiu.colors.surface to Yiu.colors.control
        @Composable fun RowScope.one(text: String, name: String = text, color: Color = plain, key: String = text) = Key(text, name, height, Modifier.weight(1f), color, buzz = choices.buzz) { put(key) }
        Column(verticalArrangement = Arrangement.spacedBy(gap)) {
            Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                Key("C", "Clear", height, Modifier.weight(1f), quiet, buzz = choices.buzz) { model.change(Line()) }
                one("( )", "Brackets", quiet, "()"); one("%", "Percent", quiet); one("÷", "Divide", quiet)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(gap)) { one("7"); one("8"); one("9"); one("×", "Times", quiet) }
            Row(horizontalArrangement = Arrangement.spacedBy(gap)) { one("4"); one("5"); one("6"); one("−", "Minus", quiet) }
            Row(horizontalArrangement = Arrangement.spacedBy(gap)) { one("1"); one("2"); one("3"); one("+", "Plus", quiet) }
            Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                one("0"); one(".", "Point")
                Key("", "Delete the last one", height, Modifier.weight(1f), quiet, symbol = Symbols.Erase, buzz = choices.buzz, held = { model.change(Line()) }) { model.change(model.line.back()) }
                Key("=", "Equals", height, Modifier.weight(1f), Yiu.colors.accent, Color.White, buzz = choices.buzz) { model.equals() }
            }
        }
    }

    if (room.wide) Row(Modifier.fillMaxSize().padding(vertical = 8.dp), Arrangement.spacedBy(16.dp)) {
        Column(Modifier.weight(1.08f)) {
            top()
            Display(model, outside, Modifier.weight(1f), 44, small = true)
            Keys { science(7, 44.dp, false) }
        }
        val gap = 6.dp
        Box(Modifier.weight(1f)) { Keys { main((room.height - 16.dp - gap * 4) / 5, gap) } }
    } else {
        val high = room.height > 640.dp
        // The sum needs some height of its own. The keys share the rest.
        val rest2 = room.height - TOP - (if (high) 24.dp else 12.dp)
        val gap = if (more) (if (high) 8.dp else 4.dp) else if (high) 9.dp else 7.dp
        val smalls = if (more) ((rest2 - 112.dp) / 9.5f - 4.dp).coerceIn(38.dp, 44.dp) else 44.dp
        val rows = if (more) 4 else 1
        val left = rest2 - (smalls + 4.dp) * rows - gap * 4
        val mains = if (more) ((left - 110.dp) / 5).coerceIn(38.dp, 56.dp) else (left * .66f / 5).coerceIn(44.dp, 78.dp)
        Column(Modifier.fillMaxSize().padding(top = TOP, bottom = if (high) 16.dp else 8.dp)) {
            Display(model, outside, Modifier.weight(1f), if (high) 56 else if (more) 34 else 44, small = !high)
            Keys {
                science(5, smalls, true)
                Spacer(Modifier.height(if (high) 8.dp else 6.dp))
                main(mains, gap)
            }
        }
    }
}

/** The sum with its cursor, and what comes out. */
@Composable
private fun Display(model: CalculatorModel, outside: Outside, modifier: Modifier, size: Int, small: Boolean) = Column(modifier.fillMaxWidth()) {
    val line = model.line
    val shown = remember(line.text) { Shown.of(line.text) }
    val pasting = remember(model.looks, line.text.isEmpty()) { outside.copied() }
    var pasted by remember(model.looks) { mutableStateOf(false) }
    // On a low screen there is only room for this while nothing is typed.
    if (pasting && !pasted && (line.text.isEmpty() || !small)) Row(
        Modifier.appear().padding(top = 6.dp).height(44.dp).tapped(CircleShape, Yiu.colors.surface) {
            pasted = true
            val clean = Paste.clean(outside.paste().orEmpty())
            if (clean == null) outside.say("There is no number in what you copied.") else model.change(model.line.paste(clean))
        }.padding(start = 13.dp, end = 16.dp),
        Arrangement.spacedBy(8.dp), Alignment.CenterVertically,
    ) { Symbol(Symbols.Copy, 20.dp, Yiu.colors.accentInk); Label("Paste what you copied", Yiu.button, Yiu.colors.accentInk, lines = 1) }

    // The answer grows into the place of the sum.
    val grown = remember { Animatable(1f) }
    var before by remember { mutableStateOf(line.done) }
    LaunchedEffect(line.done) {
        if (line.done && !before) { grown.snapTo(0f); grown.animateTo(1f, Motion.soft()) }
        before = line.done
    }
    val scroll = rememberScrollState()
    LaunchedEffect(line.text, scroll.maxValue) { if (line.at == line.text.length) scroll.scrollTo(scroll.maxValue) }
    val letters = shown.text.length
    val now = if (letters > 17) minOf(size, if (small) 24 else 28) else if (letters > 10) minOf(size, if (small) 32 else 40) else size
    BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 8.dp).padding(bottom = if (small) 6.dp else 14.dp), Alignment.BottomEnd) {
        Column(Modifier.verticalScroll(scroll), horizontalAlignment = Alignment.End) {
            if (line.above.isNotEmpty()) Label(line.above, Yiu.text(17, 24), Yiu.colors.muted, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, 2, TextAlign.End)
            var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
            val caret = Yiu.colors.accentInk
            val said = shown.text.ifEmpty { "0" }
            BasicText(
                said,
                Modifier.graphicsLayer {
                    transformOrigin = TransformOrigin(1f, 1f)
                    val part = .72f + .28f * grown.value
                    scaleX = part; scaleY = part
                    translationY = (1f - grown.value) * 30.dp.toPx()
                }.pointerInput(shown) {
                    detectTapGestures(
                        onLongPress = { if (model.line.text.isNotEmpty()) outside.copy(model.line.text) },
                        onTap = { at -> layout?.let { model.change(model.line.moveTo(shown.raw(it.getOffsetForPosition(at)))) } },
                    )
                }.drawWithContent {
                    drawContent()
                    val text = layout
                    if (!line.done && text != null && text.layoutInput.text.text == said) {
                        val at = text.getCursorRect(if (line.text.isEmpty()) 1 else shown.place(line.at))
                        val high = at.height * .72f
                        drawRoundRect(caret, Offset(at.left.coerceIn(0f, this.size.width - 1) - 1.dp.toPx(), at.center.y - high / 2), Size(2.dp.toPx(), high), CornerRadius(1.dp.toPx()))
                    }
                }.clearAndSetSemantics {
                    contentDescription = said
                    liveRegion = LiveRegionMode.Polite
                    onLongClick("Copy") { outside.copy(model.line.text); true }
                },
                Yiu.text(now, (now * 1.15f).toInt(), 500, (-1).sp).copy(color = Yiu.colors.ink, textAlign = TextAlign.End), onTextLayout = { layout = it },
            )
            Label(line.live(model.choices.deg), Yiu.text(if (small) 20 else 23, if (small) 26 else 30, 500), Yiu.colors.muted, Modifier.heightIn(min = 26.dp), 1)
        }
    }
}

// Convert and Bill

/** The keys for a plain number. */
@Composable
private fun Pad(model: CalculatorModel, height: Dp, gap: Dp, put: (String) -> Unit) = Keys {
    val buzz = model.choices.buzz
    val keys = "123456789.0⌫".map { "$it" }
    Column(verticalArrangement = Arrangement.spacedBy(gap)) {
        for (row in keys.chunked(3)) Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
            for (key in row) {
                val back = key == "⌫"
                Key(key, if (back) "Delete the last one" else if (key == ".") "Point" else key, height, Modifier.weight(1f), if (back) Yiu.colors.control else Yiu.colors.surface, symbol = if (back) Symbols.Erase else null, buzz = buzz, held = if (back) ({ put("C") }) else null) { put(key) }
            }
        }
    }
}

/** The things to choose above, and the keys below or beside them. */
@Composable
private fun WithPad(model: CalculatorModel, room: Room, top: @Composable () -> Unit, put: (String) -> Unit, content: @Composable ColumnScope.() -> Unit) {
    if (room.wide) Row(Modifier.fillMaxSize().padding(vertical = 8.dp), Arrangement.spacedBy(16.dp)) {
        Column(Modifier.weight(1.3f)) { top(); Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(top = 6.dp), content = content) }
        Box(Modifier.weight(1f)) { Pad(model, (room.height - 16.dp - 18.dp) / 4, 6.dp, put) }
    } else {
        val high = room.height > 640.dp
        Column(Modifier.fillMaxSize().padding(top = TOP, bottom = if (high) 16.dp else 8.dp)) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), content = content)
            Pad(model, if (high) 60.dp else 48.dp, if (high) 8.dp else 6.dp, put)
        }
    }
}

private fun next(old: String, key: String, decimals: Int = 11) = when (key) { "⌫" -> Plain.back(old); "C" -> "0"; else -> Plain.add(old, key, decimals) }

/** A row of round buttons that moves sideways, as far as the edge of the screen. */
@Composable
private fun <T> Strip(name: String, all: List<T>, chosen: T, text: (T) -> String, said: (T) -> String, edge: Dp, off: Color, on: Color, ink: Color, pick: (T) -> Unit) = Row(
    Modifier.layoutWider(edge).horizontalScroll(rememberScrollState()).padding(horizontal = edge).semantics { contentDescription = name; collectionInfo = CollectionInfo(1, all.size) }, Arrangement.spacedBy(6.dp),
) {
    for (one in all) {
        val picked = one == chosen
        val seen = remember { BringIntoViewRequester() }
        LaunchedEffect(picked) { if (picked) seen.bringIntoView() }
        val color by animateColorAsState(if (picked) on else off, tween(Motion.QUICK), label = "strip")
        Box(
            Modifier.bringIntoViewRequester(seen).heightIn(min = 44.dp).widthIn(min = 52.dp).clip(CircleShape).background(color).selectable(picked, role = Role.RadioButton) { pick(one) }
                .semantics { if (said(one) != text(one)) contentDescription = said(one) }.padding(horizontal = 13.dp),
            Alignment.Center,
        ) { Label(text(one), Yiu.button, if (picked) ink else Yiu.colors.ink, lines = 1) }
    }
}

private fun Modifier.layoutWider(by: Dp) = layout { it, limits ->
    val more = by.roundToPx()
    val all = it.measure(limits.copy(minWidth = limits.maxWidth + 2 * more, maxWidth = limits.maxWidth + 2 * more))
    layout(limits.maxWidth, all.height) { all.place(-more, 0) }
}

@Composable
private fun Convert(model: CalculatorModel, room: Room, top: @Composable () -> Unit) = WithPad(model, room, top, { model.turn(model.turn.copy(number = next(model.turn.number, it))) }) {
    val turn = model.turn
    val kind = Units.kind(turn.kind)
    val high = room.height > 640.dp
    Strip("Kind", Units.all, kind, { it.name }, { it.name }, 16.dp, Color.Transparent, Yiu.colors.control, Yiu.colors.ink) { model.turn(model.turn.kind(it.name)) }
    @Composable fun card(from: Boolean) = Column(Modifier.padding(top = if (high) 10.dp else 6.dp).fillMaxWidth().clip(CardShape).background(Yiu.colors.surface).padding(horizontal = 16.dp, vertical = if (high) 12.dp else 5.dp)) {
        val unit = kind.unit(if (from) turn.from else turn.to)
        Row(Modifier.padding(bottom = if (high) 8.dp else 2.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            val number = if (from) CalculatorModel.plain(turn.number) else turn.answer
            val size = (if (high) 36 else 28).let { if (number.length > 11) it * 3 / 4 else it }
            Label(number, Yiu.text(size, size + 6, 500, (-.8).sp), modifier = Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite }, lines = 1)
            if (from && kind.name == Units.HEAT) Key("±", "Change the sign", 44.dp, Modifier.width(48.dp), Yiu.colors.control, style = Yiu.text(20, 26, 600), buzz = model.choices.buzz) { model.turn(model.turn.copy(number = Plain.flip(model.turn.number))) }
            Label(unit.name, Yiu.second, Yiu.colors.muted, lines = 1)
        }
        // The rows start anew for another kind.
        key(kind.name) {
            Strip(if (from) "From" else "To", kind.units.toList(), unit, { it.short }, { it.name }, 16.dp, Yiu.colors.control, Yiu.colors.accent, Color.White) { model.turn(if (from) model.turn.copy(from = it.short) else model.turn.copy(to = it.short)) }
        }
    }
    card(true)
    card(false)
}

@Composable
private fun <T> Choose(all: List<Pair<String, T>>, chosen: T, pick: (T) -> Unit) = Row(Modifier.padding(top = 10.dp).horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
    for ((name, one) in all) Chip(name, one == chosen, Yiu.colors.control) { pick(one) }
}

@Composable
private fun BillPart(model: CalculatorModel, room: Room, top: @Composable () -> Unit) = WithPad(model, room, top, { model.money(model.money.copy(price = next(model.money.price, it, 2))) }) {
    val money = model.money
    val result = remember(money) { Result.of(money) }
    val high = room.height > 640.dp
    Row(Modifier.padding(bottom = if (high) 12.dp else 6.dp), Arrangement.spacedBy(8.dp)) { for (what in What.entries) Chip(what.name, money.what == what, Yiu.colors.control) { model.money(model.money.copy(what = what)) } }
    Column(Modifier.fillMaxWidth().clip(CardShape).background(Yiu.colors.surface).padding(horizontal = 16.dp, vertical = if (high) 14.dp else 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Label(when { money.what == What.Split -> "The bill"; money.what == What.Discount -> "Price before"; money.add -> "Price without VAT"; else -> "Price with VAT" }, Yiu.body, Yiu.colors.muted, Modifier.weight(1f))
            Label("€" + Sum.commas(money.price), Yiu.text(30, 38, 500, (-.6).sp), lines = 1)
        }
        when (money.what) {
            What.Split -> {
                Row(Modifier.padding(top = if (high) 8.dp else 0.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
                    Label("Tip ${money.tip}%", Yiu.row, modifier = Modifier.widthIn(min = 76.dp).clearAndSetSemantics { })
                    Slider(money.tip, 0..30, "Tip", Modifier.weight(1f), said = "${money.tip}%") { model.money(model.money.copy(tip = it)) }
                }
                Row(Modifier.padding(top = if (high) 4.dp else 0.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                    Label(Result.people(money.people), Yiu.row, modifier = Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite })
                    RoundButton(Symbols.Minus, "One person less") { model.money(model.money.copy(people = (model.money.people - 1).coerceAtLeast(1))) }
                    RoundButton(Symbols.Plus, "One person more") { model.money(model.money.copy(people = (model.money.people + 1).coerceAtMost(50))) }
                }
            }
            What.Discount -> Choose(listOf(10, 20, 30, 50).map { "$it%" to it }, money.off) { model.money(model.money.copy(off = it)) }
            What.VAT -> {
                Choose(listOf(24, 13, 6).map { "$it%" to it }, money.vat) { model.money(model.money.copy(vat = it)) }
                Choose(listOf("Add VAT" to true, "Take VAT off" to false), money.add) { model.money(model.money.copy(add = it)) }
            }
        }
    }
    Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, top = if (high) 14.dp else 6.dp).semantics(true) { liveRegion = LiveRegionMode.Polite }, Arrangement.spacedBy(8.dp)) {
        val size = if (result.big.length > 9) 28 else if (high) 40 else 34
        Label(result.big, Yiu.text(size, size + 6, 500, (-1).sp), modifier = Modifier.alignByBaseline(), lines = 1)
        Label(result.name, Yiu.section, modifier = Modifier.alignByBaseline())
        Label(result.small, Yiu.text(14, 18), Yiu.colors.muted, Modifier.weight(1f).alignByBaseline(), align = TextAlign.End)
    }
}

// History

private sealed interface Sheet {
    data class Tapped(val id: Long) : Sheet
    data class Name(val id: Long) : Sheet
    data object Clear : Sheet
}

@Composable
private fun HistoryScreen(model: CalculatorModel, outside: Outside, back: () -> Unit) {
    var sheet by remember { mutableStateOf<Sheet?>(null) }
    val now = remember(model.history) { model.now() }
    val days = remember(model.history) { model.history.groupBy { Instant.ofEpochMilli(it.time).atZone(now.zone).toLocalDate() } }
    Box(Modifier.fillMaxSize(), Alignment.TopCenter) {
        LazyColumn(Modifier.widthIn(max = 600.dp).fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)).padding(horizontal = 16.dp), contentPadding = PaddingValues(bottom = 24.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding())) {
            item("top") {
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        BackLink("Calculator", back)
                        Spacer(Modifier.weight(1f))
                        if (model.history.isNotEmpty()) Box(Modifier.clip(CircleShape).clickable(role = Role.Button) { sheet = Sheet.Clear }.heightIn(min = 48.dp).padding(horizontal = 12.dp), Alignment.Center) { Label("Clear", Yiu.section, Yiu.colors.danger) }
                    }
                    Label("History", Yiu.title, modifier = Modifier.padding(start = 6.dp, top = 8.dp).semantics { heading() })
                    if (model.history.isEmpty()) Label(if (model.choices.keep) "Your results will be here." else "The history is off.", Yiu.body, Yiu.colors.muted, Modifier.padding(start = 6.dp, top = 12.dp))
                }
            }
            for ((day, entries) in days) item(day.toString()) {
                Column(Modifier.animateItem()) {
                    SectionTitle(History.day(day, now.toLocalDate()))
                    YiuCard {
                        entries.forEachIndexed { i, entry ->
                            key(entry.id) {
                                Column(Modifier.fillMaxWidth().rowLine(i == entries.lastIndex).clickable(role = Role.Button) { sheet = Sheet.Tapped(entry.id) }.padding(top = 11.dp, bottom = 9.dp)) {
                                    Label(entry.sum, Yiu.text(15, 20), Yiu.colors.muted, lines = 2)
                                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        Label(entry.value, Yiu.text(23, 30, 500), modifier = Modifier.weight(1f).alignByBaseline())
                                        if (entry.name.isNotEmpty()) Label(entry.name, Yiu.text(14, 19, 600), Yiu.colors.accentInk, Modifier.widthIn(max = 140.dp).alignByBaseline(), 1)
                                    }
                                }
                            }
                        }
                    }
                }
            }
            item("choices") {
                Column {
                    SectionTitle("Choices")
                    YiuCard {
                        SwitchRow("Keep history", "30 days, only on this phone", model.choices.keep) { on -> model.set { it.copy(keep = on) } }
                        SwitchRow("Small buzz on each key", "Also needs touch vibration in the phone's settings", model.choices.buzz, true) { on -> model.set { it.copy(buzz = on) } }
                    }
                }
            }
        }
    }
    val close = { sheet = null }
    Sheets(sheet, close) { shown ->
        when (shown) {
            is Sheet.Tapped -> {
                // The sheet keeps its words while it moves away, even if the result is deleted.
                val entry = remember { model.history.find { it.id == shown.id } } ?: return@Sheets
                Label(entry.sum, Yiu.body, Yiu.colors.muted)
                Label(entry.value, Yiu.text(30, 38, 500), modifier = Modifier.padding(bottom = 8.dp))
                MenuRow(Symbols.Undo, "Use in a new sum") { close(); model.use(entry); back() }
                MenuRow(Symbols.Copy, "Copy") { close(); outside.copy(entry.value.filter { it != ',' }) }
                MenuRow(Symbols.Tag, "Change the name") { sheet = Sheet.Name(entry.id) }
                MenuRow(Symbols.Page, "Save to Notes") { close(); outside.toNotes((if (entry.name.isEmpty()) "" else entry.name + "\n") + "${entry.sum} = ${entry.value}") }
                MenuRow(Symbols.Delete, "Delete", true, Yiu.colors.danger) { close(); model.delete(entry.id) }
            }
            is Sheet.Name -> {
                var name by remember { mutableStateOf(model.history.find { it.id == shown.id }?.name.orEmpty().let { androidx.compose.ui.text.input.TextFieldValue(it, TextRange(it.length)) }) }
                fun save() { model.name(shown.id, name.text); close() }
                val focus = remember { FocusRequester() }
                LaunchedEffect(Unit) { focus.requestFocus() }
                SheetTitle("What is it for?")
                BasicTextField(
                    name, { if (it.text.length <= 40) name = it }, Modifier.fillMaxWidth().focusRequester(focus).semantics { contentDescription = "Name" }, textStyle = Yiu.text(17, 22, 500).copy(color = Yiu.colors.ink),
                    keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences, imeAction = ImeAction.Done), keyboardActions = KeyboardActions { save() }, singleLine = true, cursorBrush = SolidColor(Yiu.colors.accentInk),
                    decorationBox = { field -> Box(Modifier.clip(CardShape).background(Yiu.colors.control).padding(horizontal = 18.dp, vertical = 15.dp)) { if (name.text.isEmpty()) Label("For example, Paint", Yiu.text(17, 22, 500), Yiu.colors.muted); field() } },
                )
                Row(Modifier.padding(top = 16.dp), Arrangement.spacedBy(10.dp)) {
                    WideButton("Cancel", Modifier.weight(1f), main = false, onClick = close)
                    WideButton("Save", Modifier.weight(1.5f)) { save() }
                }
            }
            Sheet.Clear -> {
                SheetTitle("Clear the history?")
                Label("All results go away. This cannot be undone.", Yiu.body, Yiu.colors.muted)
                Row(Modifier.padding(top = 18.dp), Arrangement.spacedBy(10.dp)) {
                    WideButton("Keep it", Modifier.weight(1f), main = false, onClick = close)
                    WideButton("Clear history", Modifier.weight(1.5f)) { close(); model.clear() }
                }
            }
        }
    }
}
