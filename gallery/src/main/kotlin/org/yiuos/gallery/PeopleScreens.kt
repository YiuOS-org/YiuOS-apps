package org.yiuos.gallery

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.yiuos.shared.*

/** The face with some room around it, as a square. */
fun around(face: Face, wide: Int, high: Int): android.graphics.Rect { val w = face.box.wide * wide; val h = face.box.high * high; val side = (maxOf(w, h) * 1.5f).toInt().coerceIn(1, minOf(wide, high)); val x = ((face.box.left + face.box.right) / 2 * wide - side / 2f).toInt().coerceIn(0, wide - side); val y = ((face.box.top + face.box.bottom) / 2 * high - side * .52f).toInt().coerceIn(0, high - side); return android.graphics.Rect(x, y, x + side, y + side) }
/** The clearest one: large, and from the front of the list when two are the same. */ private fun best(faces: List<Face>) = faces.maxBy { it.box.wide * it.box.high }

@Composable
fun FacePicture(face: Face, size: Dp, modifier: Modifier = Modifier) { val outside = LocalStage.current.outside; val picture by produceState<ImageBitmap?>(null, face.id, face.photo) { value = outside.picture(face.photo, if (face.box.wide < .12f) 1600 else 700)?.let { all -> val from = all.asAndroidBitmap(); val at = around(face, from.width, from.height); try { android.graphics.Bitmap.createBitmap(from, at.left, at.top, at.width(), at.height()).asImageBitmap() } catch (_: RuntimeException) { null } } }
    Box(modifier.size(size).clip(CircleShape).background(Yiu.colors.control), Alignment.Center) { val now = picture; if (now != null) Image(now, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) else Symbol(Symbols.Face, size * .4f, Yiu.colors.muted) } }
@Composable
fun PersonDot(person: Person, faces: List<Face>, size: Dp, onClick: () -> Unit) = Column(Modifier.width(size + 14.dp).clip(RoundedCornerShape(24.dp)).clickable(role = Role.Button, onClick = onClick).semantics(true) { contentDescription = person.name.ifEmpty { "Somebody without a name" } + if (faces.size > 1) ", ${count(faces.size)}" else "" }.padding(vertical = 4.dp), Arrangement.spacedBy(4.dp), Alignment.CenterHorizontally) { FacePicture(best(faces), size); Label(person.name.ifEmpty { "Who?" }, Yiu.text(14, 19, 600).capped(), if (person.name.isEmpty()) Yiu.colors.muted else Yiu.colors.ink, lines = 1) }

@Composable
internal fun PeopleScreen() {
    val stage = LocalStage.current; val model = stage.model; var hidden by rememberSaveable { mutableStateOf(false) }; var single by rememberSaveable { mutableStateOf(false) }
    Page(bottom = 40.dp) {
        item { BackLink("Back", stage.back); ScreenTitle("People") }
        if (!model.options.faces) item { Column(Modifier.padding(horizontal = 6.dp)) { Label("The phone can find faces on your photos and put photos of the same person together. You give them names, and connect them with your contacts.", color = Yiu.colors.muted); YiuCard(Modifier.padding(vertical = 16.dp)) { FactRow(Symbols.Shield, "Only on this phone", "Gallery has no internet permission"); FactRow(Symbols.Battery, "It takes a while", "It goes on while you use Gallery, and when the phone charges"); FactRow(Symbols.Delete, "You can turn it off", "Then everything about faces is deleted", true) }; WideButton("Find people", Modifier.fillMaxWidth()) { model.people(true) } } }
        else { val all = model.turn.let { model.faces.all() }; val shown = all.filter { it.first.hidden == hidden && (hidden || single || it.second.size > 1 || it.first.name.isNotEmpty()) }; val rest = all.count { !it.first.hidden && it.second.size == 1 && it.first.name.isEmpty() }
            item { Small(if (model.waiting > 0) "Still looking, ${count(model.waiting)} left" else if (all.isEmpty()) "Nobody found yet" else "Tap somebody to give a name. If one person is here twice, open one and tap Same person.", Modifier.padding(bottom = 14.dp)) }
            for (row in shown.chunked(3)) item(row[0].first.id) { Row(Modifier.fillMaxWidth().padding(bottom = 10.dp)) { for ((person, faces) in row) Box(Modifier.weight(1f), Alignment.Center) { PersonDot(person, faces, 88.dp) { stage.go("album *person ${person.id}") } }; repeat(3 - row.size) { Spacer(Modifier.weight(1f)) } } }
            item { YiuCard(Modifier.padding(top = 8.dp)) { val away = all.count { it.first.hidden }; SwitchRow("Show who is on one photo only", if (rest == 1) "1 person" else "$rest people", single, away == 0) { single = it }; if (away > 0) SwitchRow("Show who you hid", if (away == 1) "1 person" else "$away people", hidden, true) { hidden = it } } } }
    }
}

/** The top of the page of one person. */
@Composable
internal fun PersonCard(id: Long) { val stage = LocalStage.current; val model = stage.model; val person = model.turn.let { model.faces.people[id] } ?: return; val faces = model.faces.faces.filter { it.person == id }; if (faces.isEmpty()) return
    Row(Modifier.fillMaxWidth().padding(bottom = 12.dp).clip(RoundedCornerShape(28.dp)).background(Yiu.colors.surface).padding(14.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) { FacePicture(best(faces), 72.dp); Column(Modifier.weight(1f), Arrangement.spacedBy(8.dp)) { Label(if (person.link.isNotEmpty()) "In your contacts" else if (person.name.isEmpty()) "Do you know them?" else "Not connected with a contact", Yiu.text(15, 20), Yiu.colors.muted)
        if (person.link.isNotEmpty()) PillButton("Open contact") { stage.outside.openContact(person.link) } else PillButton("Choose from contacts", main = true) { stage.outside.contact { link, name -> model.name(id, name, link) } } } } }

@Composable
internal fun PersonSheets(id: Long, sheet: String?, to: (String?) -> Unit) {
    val stage = LocalStage.current; val model = stage.model; val person = model.turn.let { model.faces.people[id] } ?: Person(id); val faces = model.faces.faces.filter { it.person == id }
    Sheets(sheet, { to(null) }) { what -> when (what) {
        "more" -> { SheetTitle(person.name.ifEmpty { "Who is this?" }); MenuRow(Symbols.Edit, if (person.name.isEmpty()) "Give a name" else "Change the name") { to("name") }; MenuRow(Symbols.User, if (person.link.isEmpty()) "Connect with a contact" else "Connect with another contact") { to(null); stage.outside.contact { link, name -> model.name(id, name, link) } }
            if (person.link.isEmpty()) MenuRow(Symbols.Plus, "Make a new contact") { to(null); if (faces.isNotEmpty()) stage.outside.newContact(best(faces), person.name) } else { MenuRow(Symbols.Photo, "Use this face as the contact's picture") { to(null); if (faces.isNotEmpty()) stage.outside.facePicture(person.link, best(faces)) }; MenuRow(Symbols.Close, "Take the link to the contact away") { to(null); model.name(id, person.name, "") } }
            MenuRow(Symbols.Merge, "Same person as somebody else") { to("join") }; MenuRow(Symbols.Mask, if (person.hidden) "Show this person again" else "Hide this person", last = true) { to(null); model.hide(id, !person.hidden); stage.back() } }
        "name" -> NameSheet("What is their name?", person.name, "Save") { to(null); model.name(id, it) }
        "join" -> { SheetTitle("Who is the same person?"); val others = model.faces.all().filter { it.first.id != id && !it.first.hidden }; if (others.isEmpty()) Label("There is nobody else yet.", color = Yiu.colors.muted) else Column(Modifier.heightIn(max = 430.dp).verticalScroll(rememberScrollState())) { for (row in others.chunked(3)) Row(Modifier.fillMaxWidth()) { for ((other, theirs) in row) Box(Modifier.weight(1f), Alignment.Center) { PersonDot(other, theirs, 76.dp) { to(null); model.join(id, other.id) } }; repeat(3 - row.size) { Spacer(Modifier.weight(1f)) } } } }
    } }
}
