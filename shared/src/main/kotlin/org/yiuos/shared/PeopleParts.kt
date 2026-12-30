package org.yiuos.shared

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
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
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
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.MonthDay
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.delay
import org.json.JSONArray
import org.json.JSONObject

/** The picture of a person, or the first letter. */
@Composable
fun FaceOf(person: Person?, size: Dp, picture: ImageBitmap?, unknown: String = "?") = Box(Modifier.size(size).clip(CircleShape).background(if (person == null) Color(0xFF6C707C) else Color(person.color)).clearAndSetSemantics { }, Alignment.Center) {
    if (picture != null) Image(picture, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
    else { val big = size.value * .43f; Label(if (person == null) unknown else person.shown.trim().let { String(Character.toChars(it.codePointAt(0))) }.uppercase().let { if (it[0].isLetter() || it.length > 1) it else "#" }, Yiu.text(1, 1, 600).copy(fontSize = (big / androidx.compose.ui.platform.LocalDensity.current.fontScale).sp, lineHeight = (big * 1.2f / androidx.compose.ui.platform.LocalDensity.current.fontScale).sp), Color.White) }
}

/** A code from [Qr], always dark on white, so that every camera reads it. */
@Composable
fun QrPicture(code: Array<BooleanArray>, modifier: Modifier = Modifier) = Box(modifier.widthIn(max = 300.dp).fillMaxWidth().aspectRatio(1f).clip(CardShape).background(Color.White).padding(22.dp).semantics { contentDescription = "QR code of your card" }) { Canvas(Modifier.fillMaxSize()) { val side = kotlin.math.floor(size.width / code.size); val gap = (size.width - side * code.size) / 2; for (y in code.indices) for (x in code.indices) if (code[y][x]) drawRect(Color(0xFF17181D), Offset(gap + x * side, gap + y * side), Size(side, side)) } }

/** One line of a form in a card. */
@Composable
fun Write(name: String, value: String, kind: KeyboardType = KeyboardType.Text, last: Boolean = false, lines: Int = 1, change: (String) -> Unit) = Column(Modifier.fillMaxWidth().rowLine(last).padding(top = 8.dp, bottom = 4.dp)) {
    Label(name, Yiu.second, Yiu.colors.muted, Modifier.clearAndSetSemantics { })
    BasicTextField(value, { change(it.take(2000)) }, Modifier.fillMaxWidth().semantics { contentDescription = name }, textStyle = Yiu.text(18, 24).copy(color = Yiu.colors.ink), singleLine = lines == 1, cursorBrush = SolidColor(Yiu.colors.accentInk), keyboardOptions = KeyboardOptions(if (kind == KeyboardType.Text) KeyboardCapitalization.Words else KeyboardCapitalization.None, kind == KeyboardType.Text, kind), decorationBox = { field -> Box(Modifier.heightIn(min = 44.dp), Alignment.CenterStart) { field() } })
}

/** Buttons that stay at the bottom while the page scrolls under them. */
@Composable
fun BoxScope.SaveBar(save: String, cancel: () -> Unit, done: () -> Unit) = Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Brush.verticalGradient(0f to Color.Transparent, .34f to Yiu.colors.background)).imePadding().navigationBarsPadding().padding(start = 16.dp, end = 16.dp, top = 26.dp, bottom = 14.dp), Arrangement.spacedBy(10.dp)) { WideButton("Cancel", Modifier.weight(1f), main = false, onClick = cancel); WideButton(save, Modifier.weight(1.5f), onClick = done) }

/** A day of the year, with or without the year, as "1990-06-03" or "--06-03". */
@Composable
fun DaySheet(title: String, now: String, years: Boolean, today: ZonedDateTime, done: (String) -> Unit) {
    val start = Cards.day(now); var month by remember { mutableIntStateOf(start.takeIf { it.isNotEmpty() }?.takeLast(5)?.take(2)?.toInt() ?: today.monthValue) }; var date by remember { mutableIntStateOf(start.takeIf { it.isNotEmpty() }?.takeLast(2)?.toInt() ?: today.dayOfMonth) }
    var known by remember { mutableStateOf(years && start.isNotEmpty() && !start.startsWith("--")) }; var year by remember { mutableIntStateOf(if (known) start.take(4).toInt() else today.year - 30) }
    val most = if (known) java.time.YearMonth.of(year, month).lengthOfMonth() else java.time.Month.of(month).maxLength()
    SheetTitle(title)
    Row(Modifier.fillMaxWidth(), Arrangement.Center, Alignment.CenterVertically) {
        Wheel("Day", date - 1, most, 28, 64.dp, { "${it + 1}" }) { date = it + 1 }; Wheel("Month", month - 1, 12, 28, 100.dp, { java.time.Month.of(it + 1).getDisplayName(java.time.format.TextStyle.SHORT, java.util.Locale.ENGLISH) }) { month = it + 1 }
        if (known) Wheel("Year", year - 1900, today.year - 1899, 28, 96.dp, { "${it + 1900}" }) { year = it + 1900 }
    }
    if (years) SwitchRow("With the year", "", known, true) { known = it }
    WideButton("Set", Modifier.padding(top = 10.dp)) { val d = minOf(date, most); done(if (known) "%04d-%02d-%02d".format(year, month, d) else "--%02d-%02d".format(month, d)) }
    if (start.isNotEmpty()) WideButton("Take away", Modifier.padding(top = 8.dp), main = false) { done("") }
}
