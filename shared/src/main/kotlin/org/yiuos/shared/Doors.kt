package org.yiuos.shared

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.database.MatrixCursor
import android.net.Uri
import android.os.Binder
import android.os.ParcelFileDescriptor
import android.os.Process
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.FileNotFoundException

/** What one app of YiuOS tells another. Every other app is sent away: only apps signed with the same key may ask. */
abstract class Door : ContentProvider() {
    /** The answer to [question], in rows. */ protected abstract fun tell(question: String): List<String>
    protected open fun file(name: String): File? = null
    private fun check() { if (!Doors.friend(context!!, Binder.getCallingUid())) throw SecurityException("Only for apps of YiuOS") }

    override fun onCreate() = true
    override fun query(link: Uri, columns: Array<out String>?, where: String?, with: Array<out String>?, order: String?) = MatrixCursor(arrayOf("text")).also { out -> check(); val was = Binder.clearCallingIdentity(); try { tell(link.path.orEmpty().removePrefix("/")).forEach { out.addRow(arrayOf(it)) } } finally { Binder.restoreCallingIdentity(was) } }
    override fun openFile(link: Uri, mode: String): ParcelFileDescriptor { check(); if (mode != "r") throw FileNotFoundException("Only for reading"); return ParcelFileDescriptor.open(file(link.lastPathSegment.orEmpty()) ?: throw FileNotFoundException("$link"), ParcelFileDescriptor.MODE_READ_ONLY) }
    override fun getType(link: Uri): String? = null
    override fun insert(link: Uri, values: ContentValues?): Uri? = null
    override fun update(link: Uri, values: ContentValues?, where: String?, with: Array<out String>?) = 0
    override fun delete(link: Uri, where: String?, with: Array<out String>?) = 0
}

object Doors {
    const val CONTACTS = "org.yiuos.contacts.door"
    const val GALLERY = "org.yiuos.gallery.door"

    fun friend(context: Context, uid: Int) = uid == Process.myUid() || context.packageManager.run { getPackagesForUid(uid)?.any { checkSignatures(it, context.packageName) == PackageManager.SIGNATURE_MATCH } == true }
    /** Null when the other app is not here or does not answer. The app has to name the door under queries in its manifest. */
    fun ask(context: Context, door: String, question: String): List<String>? = try { context.contentResolver.query(Uri.Builder().scheme("content").authority(door).path(question).build(), null, null, null, null)?.use { c -> List(c.count) { c.moveToPosition(it); c.getString(0).orEmpty() } } } catch (_: RuntimeException) { null }
    fun here(context: Context, door: String) = context.packageManager.resolveContentProvider(door, 0)?.let { friend(context, it.applicationInfo.uid) } == true
    fun watch(context: Context, door: String, watch: ContentObserver) { try { context.contentResolver.registerContentObserver(Uri.parse("content://$door"), true, watch) } catch (_: SecurityException) { } }
    fun changed(context: Context, door: String) = context.contentResolver.notifyChange(Uri.parse("content://$door"), null)
}

/** What Contacts tells the other apps of YiuOS: people that no other app may see, and who rings when it is quiet. */
object Told {
    /** Where a contact is kept that only YiuOS may see. */ const val STORE = "YiuOS"
    fun write(person: Person): String = JSONObject().put("card", Cards.write(listOf(person))).put("name", person.name).put("id", person.id).put("key", person.key).put("photo", person.photo).put("tone", person.tone).toString()
    fun read(text: String): Person? = try { JSONObject(text).run { (Cards.read(getString("card")).firstOrNull() ?: Person()).copy(id = getLong("id"), key = getString("key"), name = getString("name"), photo = getString("photo"), tone = getString("tone"), store = STORE) } } catch (_: JSONException) { null }
    fun people(context: Context): List<Person> = Doors.ask(context, Doors.CONTACTS, "people").orEmpty().mapNotNull(::read)
}
