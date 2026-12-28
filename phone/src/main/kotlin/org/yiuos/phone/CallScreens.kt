package org.yiuos.phone

import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import org.yiuos.shared.*

enum class Talk { Rings, Dials, Live, Held, Over }
/** One call that is on now. [since] is when somebody answered, or 0. [failed] says why it never worked. */
data class Live(val id: String, val number: String, val talk: Talk, val since: Long = 0, val sim: Int = 0, val out: Boolean = false, val canHold: Boolean = true, val canMerge: Boolean = false, val group: Int = 0, val over: Long = 0, val failed: String = "", val missed: Boolean = false, /** Android asks for the SIM card. */ val choose: Boolean = false)
/** Where the sound goes. */
enum class Sound(val title: String) { Ear("Phone"), Speaker("Speaker"), Wire("Headset"), Air("Bluetooth") }

/** Steers the real calls. */
interface Exchange {
    val calls: List<Live>
    val muted: Boolean
    val sound: Sound
    val sounds: List<Sound>
    val recording: Boolean
    val canRecord: Boolean
    fun answer(id: String)
    /** With [text], also writes this message. */ fun decline(id: String, text: String? = null)
    fun end(id: String)
    fun hold(id: String, on: Boolean)
    fun swap()
    fun merge()
    fun mute(on: Boolean)
    fun sound(to: Sound)
    fun tone(id: String, key: Char)
    fun silence()
    fun record(on: Boolean)
    fun another()
    /** The SIM for a call that another app began. 0 stops the call. */ fun choose(id: String, sim: Int)
    fun write(number: String)
    /** The person looked at the ended call. */ fun close()
    fun again(number: String)
}
object Clock { fun of(seconds: Long) = if (seconds < 3600) "%02d:%02d".format(seconds / 60, seconds % 60) else "%d:%02d:%02d".format(seconds / 3600, seconds / 60 % 60, seconds % 60) }

private fun TextStyle.shaded() = copy(shadow = Shadow(Color.Black.copy(alpha = .75f), Offset(0f, 2f), 14f))
private val Red = Color(0xFFC9253A)
private val Shade = Color(0xFF180E24).copy(alpha = .92f)

/** All that shows while there is a call. It is always dark, to be kind at night and at the ear. */
@Composable
fun CallScreen(model: PhoneModel, exchange: Exchange, outside: Outside) = CompositionLocalProvider(LocalStage provides Stage(model, outside, {}, {}, {})) {
    YiuTheme(true) {
        val calls = exchange.calls; val rings = calls.find { it.talk == Talk.Rings }; val others = calls.filter { it !== rings }
        // The last call stays on the screen while it closes.
        var last by remember { mutableStateOf(rings) }; if (rings != null) last = rings
        Box(Modifier.fillMaxSize().background(Yiu.colors.background)) {
            if (rings != null) IncomingScreen(rings, others.any { it.talk != Talk.Over }, exchange)
            else others.maxByOrNull { when (it.talk) { Talk.Live, Talk.Dials -> 2; Talk.Held -> 1; else -> 0 } }?.let { TalkScreen(it, others - it, exchange) }
        }
    }
}
private fun simName(call: Live, model: PhoneModel, outside: Outside) = if (outside.sims > 1 && call.sim in 1..2) model.state.options.sims[call.sim - 1] else ""

@Composable
private fun IncomingScreen(call: Live, busy: Boolean, exchange: Exchange) {
    val stage = LocalStage.current; val model = stage.model; val options = model.state.options; val person = model.who(call.number); val name = model.name(call.number); var say by remember { mutableStateOf(false) }; var own by remember { mutableStateOf(false) }; var quiet by remember(call.id) { mutableStateOf(false) }
    // The screen may have jumped over something the person was tapping on.
    var ready by remember(call.id) { mutableStateOf(false) }; LaunchedEffect(call.id) { delay(600); ready = true }
    val photo by produceState<ImageBitmap?>(null, person?.photo) { value = person?.photo?.takeIf { it.isNotEmpty() && options.photo }?.let { stage.outside.picture(it) } }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val big = maxHeight > 700.dp; val picture = when (options.scene) { "Dunes" -> R.drawable.scene_dunes; "Night" -> R.drawable.scene_night; "None" -> null; else -> R.drawable.scene_sea }
        photo?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) } ?: picture?.let { Image(painterResource(it), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
        Box(Modifier.fillMaxWidth().fillMaxHeight(.62f).background(Brush.verticalGradient(0f to Color(0xB80A1022), .62f to Color(0xB80A1022), 1f to Color(0x000A1022))))
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(top = if (big) 46.dp else 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                if (photo == null) Face(person, if (big) 120.dp else 96.dp)
                Label(name, Yiu.text(if (name.length > 14) 32 else 44, if (name.length > 14) 40 else 50, 500, (-1.2).sp).shaded().capped(), Color.White, Modifier.padding(top = 14.dp).semantics { heading(); liveRegion = LiveRegionMode.Assertive }, 3, TextAlign.Center)
                val sim = simName(call, model, stage.outside); val kind = person?.numbers?.find { Numbers.same(it.text, call.number, model.code) }?.kind
                Label(listOfNotNull(kind ?: if (call.number.isEmpty()) null else if (Numbers.foreign(call.number, model.code)) "From another country" else "Not in Contacts", if (sim.isEmpty()) "is calling".takeIf { kind == null && call.number.isEmpty() } else "calling $sim").joinToString(", ").ifEmpty { "Calling" }, Yiu.text(17, 24, 600).shaded(), Color.White, Modifier.padding(top = 2.dp), align = TextAlign.Center)
                val before = model.calls.firstOrNull { Numbers.same(it.number, call.number, model.code) }
                val more = if (model.seller(call.number)) "Said to be a seller" else person?.note?.takeIf { it.isNotEmpty() }?.lineSequence()?.first() ?: before?.let { "Last call " + Say.at(it.at, model, stage.outside.h24).replaceFirstChar(Char::lowercase).replace(", ", " at ") }
                if (more != null) Label(more, Yiu.text(16, 23, 500).shaded(), Color.White, Modifier.padding(top = 2.dp), 2, TextAlign.Center)
                if (busy) Label("If you answer, the other call waits", Yiu.text(15, 21, 600).shaded(), Color.White, Modifier.padding(top = 8.dp), align = TextAlign.Center)
            }
            Row(Modifier.fillMaxWidth().padding(bottom = if (big) 30.dp else 20.dp), Arrangement.spacedBy(10.dp)) {
                @Composable fun small(symbol: Symbols, text: String, onClick: () -> Unit) = Row(Modifier.weight(1f).height(52.dp).tapped(CircleShape, Shade, onClick = onClick), Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) { Symbol(symbol, 21.dp, Color.White); Label(text, Yiu.text(16, 21, 600).capped(), Color.White, lines = 1) }
                if (!quiet) small(Symbols.Bell, "Silence") { quiet = true; exchange.silence() }
                if (call.number.isNotEmpty()) small(Symbols.Message, "Reply") { exchange.silence(); say = true }
            }
            Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = if (big) 30.dp else 18.dp), Arrangement.SpaceBetween) {
                @Composable fun round(symbol: Symbols, text: String, color: Color, onClick: () -> Unit) = Column(Modifier.widthIn(min = 96.dp), Arrangement.spacedBy(7.dp), Alignment.CenterHorizontally) { Box(Modifier.size(78.dp).tapped(CircleShape, color, onClick = onClick).semantics { contentDescription = text }, Alignment.Center) { Symbol(symbol, 34.dp, Color.White) }; Label(text, Yiu.text(16, 21, 600).shaded().capped(), Color.White, Modifier.clearAndSetSemantics { }) }
                round(Symbols.Close, "Decline", Red) { if (ready) exchange.decline(call.id) }; round(Symbols.Phone, "Answer", Green) { if (ready) exchange.answer(call.id) }
            }
        }
        YiuTheme(false) { Sheets(if (say) Unit else null, { say = false; own = false }) {
            SheetTitle("Decline and say")
            if (own) { var text by remember { mutableStateOf("") }; Field("Message", text, "Your message", 3) { text = it.take(300) }; WideButton("Decline and send", Modifier.padding(top = 12.dp)) { if (text.isNotBlank()) exchange.decline(call.id, text.trim()) } }
            else { for (text in options.quick) MenuRow(Symbols.Message, text) { exchange.decline(call.id, text) }; MenuRow(Symbols.Edit, "Write something else", true, Yiu.colors.accentInk) { own = true } }
        } }
    }
}

@Composable
private fun TalkScreen(call: Live, others: List<Live>, exchange: Exchange) {
    val stage = LocalStage.current; val model = stage.model; val person = model.who(call.number); val name = if (call.group > 0) "Group call, ${call.group} people" else model.name(call.number)
    var pad by rememberSaveable { mutableStateOf(false) }; var typed by rememberSaveable(call.id) { mutableStateOf("") }; var sheet by remember { mutableStateOf<String?>(null) }; val over = call.talk == Talk.Over; if (over && pad) pad = false
    var now by remember { mutableLongStateOf(model.now().toInstant().toEpochMilli()) }
    LaunchedEffect(call.talk) { while (call.talk == Talk.Live) { now = model.now().toInstant().toEpochMilli(); delay(1000 - (now - call.since).mod(1000L)) } }
    val waiting = others.firstOrNull { it.talk == Talk.Held }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val big = maxHeight > 700.dp; val tile = if (big) 66.dp else 58.dp
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            if (waiting != null) Row(Modifier.fillMaxWidth().padding(top = 8.dp).tapped(CircleShape, Yiu.colors.surface) { exchange.swap() }.heightIn(min = 48.dp).padding(horizontal = 18.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) { Symbol(Symbols.Hold, 18.dp, Yiu.colors.muted); Label("${model.name(waiting.number)} waits", Yiu.button, modifier = Modifier.weight(1f), lines = 1); Label("Swap", Yiu.button, Yiu.colors.accentInk) }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(top = if (big) 30.dp else 14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                if (!pad) Face(person, if (big) 112.dp else 84.dp)
                Label(name, Yiu.text(if (name.length > 14) 28 else 38, if (name.length > 14) 34 else 44, 500, (-1).sp).capped(), modifier = Modifier.padding(top = if (big) 12.dp else 8.dp).semantics { heading() }, lines = 2, align = TextAlign.Center)
                val length = Clock.of(((if (over) call.over else now) - call.since).coerceAtLeast(0) / 1000)
                Label(when (call.talk) { Talk.Over -> if (call.failed.isNotEmpty()) call.failed else if (call.since == 0L) "Call ended" else "Call ended, $length"; Talk.Held -> "On hold"; Talk.Dials -> "Calling"; else -> length }, digits(19, 26), align = TextAlign.Center)
                Label(listOf(simName(call, model, stage.outside), if (person != null) model.nice(call.number) else "").filter { it.isNotEmpty() }.joinToString(", "), Yiu.body, Yiu.colors.muted, align = TextAlign.Center)
                if (exchange.recording && !over) Row(Modifier.padding(top = 8.dp).clip(CircleShape).background(Color(0xFF5B1420)).padding(horizontal = 14.dp, vertical = 6.dp), Arrangement.spacedBy(7.dp), Alignment.CenterVertically) { Symbol(Symbols.Record, 18.dp, Color.White); Label("Recording. Tell ${person?.shown?.substringBefore(' ') ?: "the other person"}", Yiu.button, Color.White) }
            }
            if (over) Column(Modifier.padding(bottom = 20.dp), Arrangement.spacedBy(10.dp)) { if (call.number.isNotEmpty()) { WideButton("Call again") { exchange.again(call.number) }; WideButton("Write a message", main = false) { exchange.write(call.number) } }; WideButton("Close", main = false) { exchange.close() } }
            else if (pad) { Label(typed.ifEmpty { "Type here" }, digits(26, 40), if (typed.isEmpty()) Yiu.colors.muted else Yiu.colors.ink, lines = 1); Pads(if (big) 54.dp else 46.dp, 8.dp, false, { typed = (typed + it).takeLast(14); exchange.tone(call.id, it) }) { if (it == '0') { typed = ("$typed+").takeLast(14) } }; Row(Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 14.dp), Arrangement.spacedBy(10.dp)) { WideButton("Hide the keypad", Modifier.weight(1.4f), main = false) { pad = false }; Box(Modifier.weight(1f).height(54.dp).tapped(CircleShape, Red) { exchange.end(call.id) }, Alignment.Center) { Label("End", Yiu.button, Color.White) } } }
            else {
                class Tile(val symbol: Symbols, val name: String, val on: Boolean, val can: Boolean = true, val tap: () -> Unit)
                val held = call.talk == Talk.Held; val live = call.talk != Talk.Dials
                val sounds = exchange.sounds; val more = sounds.any { it == Sound.Air || it == Sound.Wire }
                val tiles = listOfNotNull(Tile(Symbols.Mute, "Mute", exchange.muted) { exchange.mute(!exchange.muted) }, Tile(Symbols.Pads, "Keypad", false) { pad = true },
                    Tile(if (exchange.sound == Sound.Air) Symbols.Bluetooth else Symbols.Volume, if (more) exchange.sound.title else "Speaker", exchange.sound == Sound.Speaker || exchange.sound == Sound.Air) { if (more) sheet = "sound" else exchange.sound(if (exchange.sound == Sound.Speaker) sounds.find { it != Sound.Speaker } ?: Sound.Ear else Sound.Speaker) },
                    if (waiting != null && call.canMerge) Tile(Symbols.Merge, "Put together", false) { exchange.merge() } else Tile(Symbols.Plus, "Add a call", false, live && waiting == null) { exchange.another() }, Tile(Symbols.Hold, "Hold", held, live && call.canHold) { exchange.hold(call.id, !held) }, if (exchange.canRecord) Tile(Symbols.Record, "Record", exchange.recording, live) { exchange.record(!exchange.recording) } else Tile(Symbols.Edit, "Note", false) { sheet = "note" })
                for (line in tiles.chunked(3)) Row(Modifier.fillMaxWidth().padding(bottom = 14.dp), Arrangement.SpaceAround) { for (one in line) {
                    Column(Modifier.width(92.dp), Arrangement.spacedBy(4.dp), Alignment.CenterHorizontally) {
                        Box(Modifier.size(tile).then(if (one.can) Modifier.tapped(CircleShape, if (one.on) Color.White else Yiu.colors.control, onClick = one.tap) else Modifier.clip(CircleShape).background(Yiu.colors.surface)).semantics { contentDescription = one.name; if (one.name in listOf("Mute", "Hold", "Record", "Speaker")) toggleableState = androidx.compose.ui.state.ToggleableState(one.on); if (!one.can) disabled() }, Alignment.Center) { Symbol(one.symbol, 26.dp, if (one.on) Color(0xFF17181D) else if (one.can) Yiu.colors.ink else Yiu.colors.muted) }
                        Label(one.name, Yiu.text(14, 19, 600).capped(), if (one.can) Yiu.colors.ink else Yiu.colors.muted, Modifier.clearAndSetSemantics { }, 1)
                    }
                } }
                Row(Modifier.fillMaxWidth().padding(top = if (big) 10.dp else 0.dp, bottom = if (big) 24.dp else 14.dp), Arrangement.spacedBy(10.dp)) {
                    @Composable fun round(symbol: Symbols, name: String, onClick: () -> Unit) = Box(Modifier.size(tile).tapped(CircleShape, Yiu.colors.control, onClick = onClick).semantics { contentDescription = name }, Alignment.Center) { Symbol(symbol) }
                    if (call.number.isNotEmpty()) round(Symbols.Message, "Message $name") { exchange.write(call.number) }
                    Box(Modifier.weight(1f).height(tile).tapped(CircleShape, Red) { exchange.end(call.id) }, Alignment.Center) { Label("End", Yiu.text(20, 26, 600).capped(), Color.White) }
                    if (exchange.canRecord) round(Symbols.Edit, "Write a note") { sheet = "note" }
                }
            }
        }
        Sheets(if (call.choose) Unit else null, { exchange.choose(call.id, 0) }) { SheetTitle("Call $name with"); model.state.options.sims.forEachIndexed { at, sim -> MenuRow(Symbols.Sim, sim, at == 1, second = "SIM ${at + 1}") { exchange.choose(call.id, at + 1) } } }
        Sheets(sheet, { sheet = null }) { what ->
            if (what == "sound") { SheetTitle("Sound comes from"); exchange.sounds.forEachIndexed { at, one -> PickRow(one.title, exchange.sound == one, at == exchange.sounds.lastIndex) { exchange.sound(one); sheet = null } } }
            else { var text by remember { mutableStateOf("") }; SheetTitle("Note about this call"); Field("Note", text, "What to remember", 4) { text = it.take(2000) }; WideButton("Save", Modifier.padding(top = 12.dp)) { model.note(call.number, text); sheet = null } }
        }
    }
}

/** The emergency card, for whoever finds the phone. */
@Composable
fun HelpScreen(card: Card, nice: (String) -> String, call: () -> Unit, close: () -> Unit) = Column(Modifier.fillMaxSize().background(Yiu.colors.background).verticalScroll(rememberScrollState()).safeDrawingPadding().padding(16.dp)) {
    Label("Emergency card", Yiu.title, modifier = Modifier.padding(start = 6.dp, bottom = 12.dp).semantics { heading() })
    YiuCard { val all = listOf("Blood type" to card.blood, "Allergies" to card.allergies, "Medicine" to card.medicine).filter { it.second.isNotEmpty() }; all.forEachIndexed { at, (name, text) -> Column(Modifier.fillMaxWidth().rowLine(at == all.lastIndex).padding(vertical = 10.dp)) { Label(name, Yiu.second, Yiu.colors.muted); Label(text, Yiu.heading) } }; if (all.isEmpty()) Label("Nothing written yet", Yiu.body, modifier = Modifier.padding(vertical = 14.dp)) }
    if (card.helperNumber.isNotEmpty()) WideButton("Call ${card.helper.ifEmpty { nice(card.helperNumber) }}", Modifier.padding(top = 14.dp)) { call() }
    WideButton("Close", Modifier.padding(top = 8.dp), main = false) { close() }
}
