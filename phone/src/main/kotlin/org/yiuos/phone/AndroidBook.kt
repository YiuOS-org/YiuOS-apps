package org.yiuos.phone

import org.yiuos.shared.Numbers
import android.Manifest.permission.READ_CALL_LOG
import android.Manifest.permission.READ_CONTACTS
import android.content.ContentProviderOperation
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.OperationApplicationException
import android.content.pm.PackageManager
import android.database.Cursor
import android.net.Uri
import android.os.RemoteException
import android.provider.CallLog.Calls
import android.provider.ContactsContract
import android.provider.ContactsContract.CommonDataKinds.Email
import android.provider.ContactsContract.CommonDataKinds.Event
import android.provider.ContactsContract.CommonDataKinds.GroupMembership
import android.provider.ContactsContract.CommonDataKinds.Note
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.provider.ContactsContract.CommonDataKinds.Photo
import android.provider.ContactsContract.CommonDataKinds.StructuredName
import android.provider.ContactsContract.CommonDataKinds.StructuredPostal
import android.provider.ContactsContract.CommonDataKinds.Website
import android.provider.ContactsContract.Data
import android.provider.ContactsContract.RawContacts

/** Contacts, calls and SIM cards, as Android keeps them. */
class AndroidBook(private val context: Context, /** Names of the SIM cards for Android, SIM 1 first. */ private val sims: () -> List<String>) : Book {
    private val home get() = context.contentResolver
    private fun may(what: String) = context.checkSelfPermission(what) == PackageManager.PERMISSION_GRANTED
    private fun <T> ask(link: Uri, columns: Array<String>?, where: String? = null, with: List<String>? = null, order: String? = null, row: (Cursor) -> T): List<T> = try {
        home.query(link, columns, where, with?.toTypedArray(), order)?.use { c -> ArrayList<T>(c.count).also { while (c.moveToNext()) it += row(c) } }.orEmpty()
    } catch (_: RuntimeException) { emptyList() }

    /** One piece of a contact. [raw] is the part of the contact it belongs to. */
    private class Piece(val id: Long, val person: Long, val raw: Long, val kind: String, val text: String, val type: Int, val label: String, val shown: String, val star: Boolean, val photo: String, val tone: String)
    private val kinds = listOf(StructuredName.CONTENT_ITEM_TYPE, Phone.CONTENT_ITEM_TYPE, Email.CONTENT_ITEM_TYPE, StructuredPostal.CONTENT_ITEM_TYPE, Event.CONTENT_ITEM_TYPE, Website.CONTENT_ITEM_TYPE, Note.CONTENT_ITEM_TYPE, GroupMembership.CONTENT_ITEM_TYPE)
    private fun pieces(person: Long? = null) = ask(Data.CONTENT_URI, arrayOf(Data._ID, Data.CONTACT_ID, Data.RAW_CONTACT_ID, Data.MIMETYPE, Data.DATA1, Data.DATA2, Data.DATA3, Data.DISPLAY_NAME_PRIMARY, Data.STARRED, Data.PHOTO_URI, Data.CUSTOM_RINGTONE),
        "${Data.MIMETYPE} IN (${kinds.joinToString { "?" }})" + if (person != null) " AND ${Data.CONTACT_ID}=?" else "", kinds + listOfNotNull(person?.toString()), Data._ID) {
        Piece(it.getLong(0), it.getLong(1), it.getLong(2), it.getString(3), it.getString(4).orEmpty(), if (it.isNull(5)) 0 else it.getString(5).toIntOrNull() ?: 0, it.getString(6).orEmpty(), it.getString(7).orEmpty(), it.getInt(8) == 1, it.getString(9).orEmpty(), it.getString(10).orEmpty())
    }
    private fun groups() = ask(ContactsContract.Groups.CONTENT_URI, arrayOf(ContactsContract.Groups._ID, ContactsContract.Groups.TITLE, ContactsContract.Groups.AUTO_ADD, ContactsContract.Groups.FAVORITES), "${ContactsContract.Groups.DELETED}=0") { Triple(it.getLong(0), it.getString(1).orEmpty().removePrefix("System Group: "), it.getInt(2) == 0 && it.getInt(3) == 0) }.filter { it.third && it.second != "My Contacts" }.associate { it.first to it.second }
    private fun line(piece: Piece): Line = Line(piece.text, if (piece.kind == Email.CONTENT_ITEM_TYPE) when (piece.type) { Email.TYPE_HOME -> "Home"; Email.TYPE_WORK -> "Work"; Email.TYPE_CUSTOM -> piece.label.ifEmpty { "Other" }; else -> "Other" }
        else when (piece.type) { Phone.TYPE_MOBILE -> "Mobile"; Phone.TYPE_HOME -> "Home"; Phone.TYPE_WORK -> "Work"; Phone.TYPE_CUSTOM -> piece.label.ifEmpty { "Other" }; Phone.TYPE_FAX_HOME, Phone.TYPE_FAX_WORK, Phone.TYPE_OTHER_FAX -> "Fax"; else -> "Other" })
    private fun isNameDay(piece: Piece) = piece.type == Event.TYPE_CUSTOM && (piece.label.equals("Name day", true) || piece.label.equals("Nameday", true))

    private fun person(all: List<Piece>, groups: Map<Long, String>): Person {
        fun of(kind: String) = all.filter { it.kind == kind && it.text.isNotBlank() }
        val first = all.first(); val events = of(Event.CONTENT_ITEM_TYPE)
        // The name of the oldest part, for Android gives a number as the name when there is none.
        val named = of(StructuredName.CONTENT_ITEM_TYPE)
        return Person(first.person, "r${all.minOf { it.raw }}", if (named.isEmpty()) "" else if (named.any { it.text == first.shown }) first.shown else named[0].text, of(Phone.CONTENT_ITEM_TYPE).map(::line).distinctBy { Numbers.clean(it.text) }, of(Email.CONTENT_ITEM_TYPE).map(::line).distinctBy { it.text.lowercase() }, of(StructuredPostal.CONTENT_ITEM_TYPE).firstOrNull()?.text.orEmpty(),
            events.find { it.type == Event.TYPE_BIRTHDAY }?.text.orEmpty(), events.find(::isNameDay)?.text.orEmpty(), of(Website.CONTENT_ITEM_TYPE).firstOrNull()?.text.orEmpty(), of(Note.CONTENT_ITEM_TYPE).firstOrNull()?.text.orEmpty(), of(GroupMembership.CONTENT_ITEM_TYPE).firstNotNullOfOrNull { groups[it.text.toLongOrNull()] }.orEmpty(), first.star, first.photo, first.tone)
    }
    override fun people(): List<Person> {
        if (!may(READ_CONTACTS)) return emptyList()
        val groups = groups(); val saved = pieces().groupBy { it.person }.values.map { person(it, groups) }; val had = saved.flatMap { person -> person.numbers.map { Numbers.clean(it.text) } }.toSet()
        // People on a SIM card stand in the list too, unless their number is saved already.
        return saved + sims().indices.flatMap { at -> onSim(at).filter { person -> person.numbers.none { Numbers.clean(it.text) in had } } }
    }

    // A SIM card keeps a name and one number

    private fun simLink(at: Int): Uri { val id = subscriptions().getOrNull(at); return Uri.parse(if (id == null) "content://icc/adn" else "content://icc/adn/subId/$id") }
    private fun subscriptions(): List<Int> = try { context.getSystemService(android.telephony.SubscriptionManager::class.java)?.activeSubscriptionInfoList?.sortedBy { it.simSlotIndex }?.map { it.subscriptionId } } catch (_: SecurityException) { null }.orEmpty()
    fun onSim(at: Int): List<Person> {
        if (!may(READ_CONTACTS)) return emptyList()
        val all = ask(simLink(at), null) { c ->
            fun word(name: String) = c.getColumnIndex(name).let { if (it < 0) "" else c.getString(it).orEmpty() }
            Person(name = word("name").trim(), numbers = listOf(Line(word("number"))))
        }.filter { Numbers.clean(it.numbers[0].text).isNotEmpty() }
        return all.mapIndexed { i, person -> person.copy(id = -1L - at * 10_000 - i, key = "sim${at + 1}:${person.name}:${person.numbers[0].text}", store = "SIM ${at + 1}") }
    }
    private fun simName(name: String) = name.take(if (name.all { it.code < 128 }) 14 else 7)
    private fun saveOnSim(person: Person, old: Person?): Boolean = try {
        val link = simLink(person.store.last() - '1'); val number = Numbers.clean(person.numbers.firstOrNull()?.text.orEmpty()); val name = simName(person.name)
        if (number.isEmpty()) false else if (old == null) home.insert(link, ContentValues().apply { put("tag", name); put("number", number) }) != null
        else home.update(link, ContentValues().apply { put("tag", old.name); put("number", old.numbers[0].text); put("newTag", name); put("newNumber", number) }, null, null) > 0
    } catch (_: RuntimeException) { false }

    // Saving

    /** Where Android's own sheet offers to save: accounts that take contacts. */
    fun accounts(): List<Pair<String, String>> = ask(ContactsContract.Settings.CONTENT_URI, arrayOf(ContactsContract.Settings.ACCOUNT_NAME, ContactsContract.Settings.ACCOUNT_TYPE)) { it.getString(0).orEmpty() to it.getString(1).orEmpty() }.filter { it.first.isNotEmpty() && it.second.isNotEmpty() && "sim" !in it.second.lowercase() }.distinct()

    private fun row(raw: Long?, kind: String) = ContentProviderOperation.newInsert(Data.CONTENT_URI).run { if (raw == null) withValueBackReference(Data.RAW_CONTACT_ID, 0) else withValue(Data.RAW_CONTACT_ID, raw) }.withValue(Data.MIMETYPE, kind)
    private fun phone(raw: Long?, line: Line) = row(raw, Phone.CONTENT_ITEM_TYPE).withValue(Phone.NUMBER, line.text).run { when (line.kind) { "Mobile" -> withValue(Phone.TYPE, Phone.TYPE_MOBILE); "Home" -> withValue(Phone.TYPE, Phone.TYPE_HOME); "Work" -> withValue(Phone.TYPE, Phone.TYPE_WORK); "Other" -> withValue(Phone.TYPE, Phone.TYPE_OTHER); else -> withValue(Phone.TYPE, Phone.TYPE_CUSTOM).withValue(Phone.LABEL, line.kind) } }.build()
    private fun mail(raw: Long?, line: Line) = row(raw, Email.CONTENT_ITEM_TYPE).withValue(Email.ADDRESS, line.text).run { when (line.kind) { "Home" -> withValue(Email.TYPE, Email.TYPE_HOME); "Work" -> withValue(Email.TYPE, Email.TYPE_WORK); "Other", "Mobile" -> withValue(Email.TYPE, Email.TYPE_OTHER); else -> withValue(Email.TYPE, Email.TYPE_CUSTOM).withValue(Email.LABEL, line.kind) } }.build()
    private fun birthday(raw: Long?, day: String) = row(raw, Event.CONTENT_ITEM_TYPE).withValue(Event.TYPE, Event.TYPE_BIRTHDAY).withValue(Event.START_DATE, day).build()
    private fun nameDay(raw: Long?, day: String) = row(raw, Event.CONTENT_ITEM_TYPE).withValue(Event.TYPE, Event.TYPE_CUSTOM).withValue(Event.LABEL, "Name day").withValue(Event.START_DATE, day).build()

    private fun group(title: String, account: Pair<String, String>?): Long? {
        val (where, with) = if (account == null) "${ContactsContract.Groups.ACCOUNT_NAME} IS NULL" to emptyList() else "${ContactsContract.Groups.ACCOUNT_NAME}=? AND ${ContactsContract.Groups.ACCOUNT_TYPE}=?" to listOf(account.first, account.second)
        ask(ContactsContract.Groups.CONTENT_URI, arrayOf(ContactsContract.Groups._ID, ContactsContract.Groups.TITLE), "$where AND ${ContactsContract.Groups.DELETED}=0", with) { it.getLong(0) to it.getString(1).orEmpty().removePrefix("System Group: ") }.find { it.second == title }?.let { return it.first }
        return home.insert(ContactsContract.Groups.CONTENT_URI, ContentValues().apply { put(ContactsContract.Groups.TITLE, title); put(ContactsContract.Groups.GROUP_VISIBLE, 1); if (account != null) { put(ContactsContract.Groups.ACCOUNT_NAME, account.first); put(ContactsContract.Groups.ACCOUNT_TYPE, account.second) } })?.let(ContentUris::parseId)
    }
    private fun run(work: ArrayList<ContentProviderOperation>): Boolean = work.isEmpty() || try { home.applyBatch(ContactsContract.AUTHORITY, work); true } catch (_: OperationApplicationException) { false } catch (_: RemoteException) { false }

    override fun save(person: Person, old: Person?, picture: ByteArray?): Boolean = try { if (person.store.startsWith("SIM ")) saveOnSim(person, old) else if (old == null || old.id <= 0) add(person, picture) else change(person, old, picture) } catch (_: RuntimeException) { false }
    private fun add(person: Person, picture: ByteArray?): Boolean {
        val account = person.store.split('\n').takeIf { it.size == 2 }?.let { it[0] to it[1] }; val work = ArrayList<ContentProviderOperation>()
        work += ContentProviderOperation.newInsert(RawContacts.CONTENT_URI).withValue(RawContacts.ACCOUNT_NAME, account?.first).withValue(RawContacts.ACCOUNT_TYPE, account?.second).withValue(RawContacts.STARRED, if (person.star) 1 else 0).withValue(RawContacts.CUSTOM_RINGTONE, person.tone.ifEmpty { null }).build()
        if (person.name.isNotEmpty()) work += row(null, StructuredName.CONTENT_ITEM_TYPE).withValue(StructuredName.DISPLAY_NAME, person.name).build()
        person.numbers.forEach { work += phone(null, it) }; person.mails.forEach { work += mail(null, it) }
        if (person.address.isNotEmpty()) work += row(null, StructuredPostal.CONTENT_ITEM_TYPE).withValue(StructuredPostal.FORMATTED_ADDRESS, person.address).build()
        if (person.birthday.isNotEmpty()) work += birthday(null, person.birthday); if (person.nameDay.isNotEmpty()) work += nameDay(null, person.nameDay)
        if (person.site.isNotEmpty()) work += row(null, Website.CONTENT_ITEM_TYPE).withValue(Website.URL, person.site).build()
        if (person.note.isNotEmpty()) work += row(null, Note.CONTENT_ITEM_TYPE).withValue(Note.NOTE, person.note).build()
        if (person.group.isNotEmpty()) group(person.group, account)?.let { work += row(null, GroupMembership.CONTENT_ITEM_TYPE).withValue(GroupMembership.GROUP_ROW_ID, it).build() }
        if (picture?.isNotEmpty() == true) work += row(null, Photo.CONTENT_ITEM_TYPE).withValue(Photo.PHOTO, picture).build()
        return run(work)
    }
    /** Touches only what was changed, so nothing that another app keeps here is lost. */
    private fun change(person: Person, old: Person, picture: ByteArray?): Boolean {
        val had = pieces(old.id); if (had.isEmpty()) return false
        val raw = had.minOf { it.raw }; val work = ArrayList<ContentProviderOperation>()
        fun gone(piece: Piece) { work += ContentProviderOperation.newDelete(ContentUris.withAppendedId(Data.CONTENT_URI, piece.id)).build() }
        fun of(kind: String) = had.filter { it.kind == kind }
        if (person.name != old.name) of(StructuredName.CONTENT_ITEM_TYPE).let { all -> if (all.isEmpty()) work += row(raw, StructuredName.CONTENT_ITEM_TYPE).withValue(StructuredName.DISPLAY_NAME, person.name).build() else all.forEach { if (person.name.isEmpty()) gone(it) else work += ContentProviderOperation.newUpdate(ContentUris.withAppendedId(Data.CONTENT_URI, it.id)).withValue(StructuredName.DISPLAY_NAME, person.name).build() } }
        fun lines(kind: String, before: List<Line>, after: List<Line>, same: (String) -> String, add: (Line) -> ContentProviderOperation) {
            val away = before - after.toSet(); val fresh = after - before.toSet()
            of(kind).filter { piece -> away.any { same(it.text) == same(piece.text) } }.forEach(::gone); fresh.distinct().forEach { work += add(it) }
        }
        lines(Phone.CONTENT_ITEM_TYPE, old.numbers, person.numbers, Numbers::clean) { phone(raw, it) }; lines(Email.CONTENT_ITEM_TYPE, old.mails, person.mails, String::lowercase) { mail(raw, it) }
        fun one(kind: String, before: String, after: String, fits: (Piece) -> Boolean = { true }, add: () -> ContentProviderOperation) { if (before == after) return; of(kind).filter { fits(it) && it.text == before }.forEach(::gone); if (after.isNotEmpty()) work += add() }
        one(StructuredPostal.CONTENT_ITEM_TYPE, old.address, person.address) { row(raw, StructuredPostal.CONTENT_ITEM_TYPE).withValue(StructuredPostal.FORMATTED_ADDRESS, person.address).build() }
        one(Event.CONTENT_ITEM_TYPE, old.birthday, person.birthday, { it.type == Event.TYPE_BIRTHDAY }) { birthday(raw, person.birthday) }; one(Event.CONTENT_ITEM_TYPE, old.nameDay, person.nameDay, ::isNameDay) { nameDay(raw, person.nameDay) }
        one(Website.CONTENT_ITEM_TYPE, old.site, person.site) { row(raw, Website.CONTENT_ITEM_TYPE).withValue(Website.URL, person.site).build() }; one(Note.CONTENT_ITEM_TYPE, old.note, person.note) { row(raw, Note.CONTENT_ITEM_TYPE).withValue(Note.NOTE, person.note).build() }
        if (person.group != old.group) {
            val groups = groups(); of(GroupMembership.CONTENT_ITEM_TYPE).filter { groups[it.text.toLongOrNull()] == old.group && old.group.isNotEmpty() }.forEach(::gone)
            val account = ask(ContentUris.withAppendedId(RawContacts.CONTENT_URI, raw), arrayOf(RawContacts.ACCOUNT_NAME, RawContacts.ACCOUNT_TYPE)) { if (it.isNull(0)) null else it.getString(0) to it.getString(1) }.firstOrNull()
            if (person.group.isNotEmpty()) group(person.group, account)?.let { work += row(raw, GroupMembership.CONTENT_ITEM_TYPE).withValue(GroupMembership.GROUP_ROW_ID, it).build() }
        }
        if (picture != null) { work += ContentProviderOperation.newDelete(Data.CONTENT_URI).withSelection("${Data.CONTACT_ID}=? AND ${Data.MIMETYPE}=?", arrayOf("${old.id}", Photo.CONTENT_ITEM_TYPE)).build(); if (picture.isNotEmpty()) work += row(raw, Photo.CONTENT_ITEM_TYPE).withValue(Photo.PHOTO, picture).withValue(Photo.IS_SUPER_PRIMARY, 1).build() }
        if (person.star != old.star || person.tone != old.tone) work += ContentProviderOperation.newUpdate(ContentUris.withAppendedId(ContactsContract.Contacts.CONTENT_URI, old.id)).withValue(ContactsContract.Contacts.STARRED, if (person.star) 1 else 0).withValue(ContactsContract.Contacts.CUSTOM_RINGTONE, person.tone.ifEmpty { null }).build()
        return run(work)
    }
    override fun remove(people: List<Person>): Boolean = try {
        val (sim, saved) = people.partition { it.id < 0 }
        sim.all { home.delete(simLink(it.store.last() - '1'), "tag='${it.name.replace("'", "''")}' AND number='${Numbers.clean(it.numbers[0].text)}'", null) > 0 } && run(ArrayList(saved.map { ContentProviderOperation.newDelete(RawContacts.CONTENT_URI).withSelection("${RawContacts.CONTACT_ID}=?", arrayOf("${it.id}")).build() }))
    } catch (_: RuntimeException) { false }
    override fun join(people: List<Person>): Boolean = try {
        val parts = people.filter { it.id > 0 }.flatMap { person -> ask(RawContacts.CONTENT_URI, arrayOf(RawContacts._ID), "${RawContacts.CONTACT_ID}=? AND ${RawContacts.DELETED}=0", listOf("${person.id}")) { it.getLong(0) } }.distinct()
        // Android wants every pair.
        val work = ArrayList<ContentProviderOperation>(); for (a in parts) for (b in parts) if (a < b) work += ContentProviderOperation.newUpdate(ContactsContract.AggregationExceptions.CONTENT_URI).withValue(ContactsContract.AggregationExceptions.TYPE, ContactsContract.AggregationExceptions.TYPE_KEEP_TOGETHER).withValue(ContactsContract.AggregationExceptions.RAW_CONTACT_ID1, a).withValue(ContactsContract.AggregationExceptions.RAW_CONTACT_ID2, b).build()
        work.chunked(400).all { run(ArrayList(it)) }
    } catch (_: RuntimeException) { false }

    // Calls

    override fun calls(): List<Call> {
        if (!may(READ_CALL_LOG)) return emptyList()
        val sims = sims()
        return ask(Calls.CONTENT_URI.buildUpon().appendQueryParameter(Calls.LIMIT_PARAM_KEY, "3000").build(), arrayOf(Calls._ID, Calls.NUMBER, Calls.TYPE, Calls.DATE, Calls.DURATION, Calls.PHONE_ACCOUNT_ID, Calls.NUMBER_PRESENTATION), order = "${Calls.DATE} DESC") {
            Call(it.getLong(0), if (it.getInt(6) == Calls.PRESENTATION_ALLOWED || it.isNull(6)) it.getString(1).orEmpty().takeIf { n -> !n.startsWith("-") }.orEmpty() else "", when (it.getInt(2)) { Calls.OUTGOING_TYPE -> Way.Out; Calls.MISSED_TYPE, Calls.VOICEMAIL_TYPE -> Way.Missed; Calls.REJECTED_TYPE -> Way.Declined; Calls.BLOCKED_TYPE -> Way.Stopped; else -> Way.In }, it.getLong(3), it.getLong(4), sims.indexOf(it.getString(5).orEmpty()) + 1)
        }
    }
    override fun forget(calls: List<Call>): Boolean = try { calls.chunked(400).forEach { part -> home.delete(Calls.CONTENT_URI, "${Calls._ID} IN (${part.joinToString { "${it.id}" }})", null) }; true } catch (_: RuntimeException) { false }

    // Fast questions while the phone rings

    /** Somebody in Contacts has this number, or nobody may look. */
    fun knows(number: String): Boolean = !may(READ_CONTACTS) || ask(Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number)), arrayOf(ContactsContract.PhoneLookup._ID)) { it.getLong(0) }.isNotEmpty()
    /** The contact behind a link from another app. */
    fun behind(link: Uri): Long? = ask(link, arrayOf(if (link.path.orEmpty().startsWith("/data") || link.path.orEmpty().startsWith("/raw")) Data.CONTACT_ID else "_id")) { it.getLong(0) }.firstOrNull()
    /** Android's link to one number or address of [person]. */
    fun link(person: Person, text: String, mail: Boolean): Uri? = pieces(person.id).find { it.kind == (if (mail) Email.CONTENT_ITEM_TYPE else Phone.CONTENT_ITEM_TYPE) && it.text == text }?.let { ContentUris.withAppendedId(Data.CONTENT_URI, it.id) }

    // The list of blocked numbers belongs to the whole phone, so Messages can use it too

    fun blocked(): Set<String>? = try { if (!android.provider.BlockedNumberContract.canCurrentUserBlockNumbers(context)) null else home.query(android.provider.BlockedNumberContract.BlockedNumbers.CONTENT_URI, arrayOf(android.provider.BlockedNumberContract.BlockedNumbers.COLUMN_ORIGINAL_NUMBER), null, null, null)?.use { c -> buildSet { while (c.moveToNext()) c.getString(0)?.let(::add) } } } catch (_: RuntimeException) { null }
    fun block(number: String, on: Boolean) { try { val values = ContentValues().apply { put(android.provider.BlockedNumberContract.BlockedNumbers.COLUMN_ORIGINAL_NUMBER, number) }; if (on) home.insert(android.provider.BlockedNumberContract.BlockedNumbers.CONTENT_URI, values) else android.provider.BlockedNumberContract.unblock(context, number) } catch (_: RuntimeException) { } }
}
