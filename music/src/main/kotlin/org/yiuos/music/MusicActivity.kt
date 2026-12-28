package org.yiuos.music

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.yiuos.shared.YiuTheme
import org.yiuos.shared.wholeScreen
import java.io.IOException

class MusicActivity : ComponentActivity(), Outside {
    private val app get() = application as MusicApp; private val model get() = app.model; private val open = mutableStateOf<String?>(null); override var allowed by mutableStateOf(false); private set
    private val needed = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE; private fun has() = checkSelfPermission(needed) == PackageManager.PERMISSION_GRANTED; private var ring: String? = null
    override fun onCreate(state: Bundle?) { wholeScreen(); super.onCreate(state); volumeControlStream = AudioManager.STREAM_MUSIC; allowed = has(); if (state == null) take(intent); setContent { YiuTheme { MusicScreens(model, this, open) } } }
    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); take(intent) }
    override fun onStart() { super.onStart(); allowed = has(); ring?.let { link -> ring = null; if (Settings.System.canWrite(this)) ringtone(link) } }
    private fun take(intent: Intent) { intent.getStringExtra("open")?.let { open.value = it }; val link = intent.data ?: return; if (intent.action != Intent.ACTION_VIEW) return
        app.scope.launch { val mine = if (link.authority == MediaStore.AUTHORITY) model.songs.firstOrNull { it.link.substringAfterLast('/') == link.lastPathSegment } else null; val song = mine ?: withContext(Dispatchers.IO) { app.shelf.guest(link, name(link) ?: "Sound") }; if (mine != null) model.play(listOf(mine), 0, "another app") else model.playFile(song); open.value = "player" } }
    private fun name(link: Uri): String? = try { contentResolver.query(link, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } } catch (_: RuntimeException) { null } ?: link.lastPathSegment?.substringAfterLast('/')

    private val permission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { allowed = it; if (!it && !shouldShowRequestPermissionRationale(needed)) go(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))) }
    override fun allow() = permission.launch(needed)
    override fun tell(text: String) = app.say(text)
    private fun go(intent: Intent) = try { startActivity(intent) } catch (_: ActivityNotFoundException) { app.say("No app on this phone can do that") } catch (_: SecurityException) { app.say("Android did not allow it") }
    override fun share(song: Song) { val link = Uri.parse(song.link); go(Intent.createChooser(Intent(Intent.ACTION_SEND).setType(contentResolver.getType(link) ?: "audio/*").putExtra(Intent.EXTRA_STREAM, link).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION).apply { clipData = ClipData.newRawUri(song.name, link) }, null)) }
    override fun ringtone(song: Song) { if (Settings.System.canWrite(this)) ringtone(song.link) else { ring = song.link; app.say("Allow Music to change the ringtone, then come back"); go(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.fromParts("package", packageName, null))) } }
    private fun ringtone(link: String) { try { RingtoneManager.setActualDefaultRingtoneUri(this, RingtoneManager.TYPE_RINGTONE, Uri.parse(link)); app.say("This song is the ringtone now") } catch (_: RuntimeException) { app.say("The phone did not take this song") } }

    private var chosen: (String?) -> Unit = {}
    private val picker = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { link -> val then = chosen; if (link != null) app.scope.launch { val kept = app.shelf.keepPicture(link.toString()); if (kept == null) app.say("This picture cannot be used") else then(kept) } }
    override fun picture(done: (String?) -> Unit) { chosen = done; try { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) } catch (_: ActivityNotFoundException) { app.say("No app on this phone can do that") } }

    private val into = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree -> if (tree != null) app.scope.launch { val all = model.book.lists.map { it.name to M3u.write(model.inList(it.name)) } + listOf("Favourites" to M3u.write(model.favourites)).filter { model.favourites.isNotEmpty() }
        val n = withContext(Dispatchers.IO) { val folder = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree)); all.count { (name, text) -> try { DocumentsContract.createDocument(contentResolver, folder, "application/octet-stream", name.replace(Regex("[/\\\\:*?\"<>|]"), "-") + ".m3u8")?.let { to -> contentResolver.openOutputStream(to)?.use { it.write(text.toByteArray()) } } != null } catch (_: IOException) { false } catch (_: RuntimeException) { false } } }; app.say(if (n == all.size) if (n == 1) "1 list is saved" else "$n lists are saved" else "Only $n of ${all.size} lists could be saved") } }
    override fun saveLists() { if (model.book.lists.isEmpty() && model.favourites.isEmpty()) app.say("There are no lists yet") else { app.say("Choose a folder for the lists"); try { into.launch(null) } catch (_: ActivityNotFoundException) { app.say("No app on this phone can do that") } } }
    private fun text(link: Uri): String? = try { contentResolver.openInputStream(link)?.use { from -> letters(from.readNBytesUpTo(4 shl 20)) } } catch (_: IOException) { null } catch (_: RuntimeException) { null }
    private fun java.io.InputStream.readNBytesUpTo(most: Int): ByteArray { val out = java.io.ByteArrayOutputStream(); val part = ByteArray(65536); while (out.size() < most) { val n = read(part); if (n < 0) break; out.write(part, 0, n) }; return out.toByteArray() }
    private val lists = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { links -> app.scope.launch { for (link in links) { val (name, text) = withContext(Dispatchers.IO) { (name(link) ?: "List").substringBeforeLast('.') to text(link) }; if (text == null) app.say("$name cannot be read") else model.bringList(name, text) } } }
    override fun bringLists() = try { lists.launch(arrayOf("*/*")) } catch (_: ActivityNotFoundException) { app.say("No app on this phone can do that") }
    private val words = registerForActivityResult(ActivityResultContracts.OpenDocument()) { link -> if (link != null) app.scope.launch { val text = withContext(Dispatchers.IO) { text(link) }; if (text == null || '\u0000' in text) app.say("There are no words in this file") else model.bringWords(text) } }
    override fun bringWords() = try { words.launch(arrayOf("*/*")) } catch (_: ActivityNotFoundException) { app.say("No app on this phone can do that") }
}
