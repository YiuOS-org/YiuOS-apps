package org.yiuos.phone

import android.Manifest.permission.READ_CALL_LOG
import android.content.ContentValues
import android.content.Context
import android.provider.CallLog.Calls
import org.yiuos.shared.AddressBook
import org.yiuos.shared.Doors
import org.yiuos.shared.Person
import org.yiuos.shared.Told

/** Contacts, calls and SIM cards, as Android keeps them. */
class AndroidBook(context: Context, /** Names of the SIM cards for Android, SIM 1 first. */ sims: () -> List<String>) : AddressBook(context, sims), Book {
    override fun people(): List<Person> = super.people() + Told.people(context)
    override fun given() = Given(Doors.ask(context, Doors.CONTACTS, "loud").orEmpty().toSet(), Doors.ask(context, Doors.CONTACTS, "front").orEmpty())

    // Calls

    override fun calls(): List<Call> {
        if (!may(READ_CALL_LOG)) return emptyList()
        val sims = sims()
        return ask(Calls.CONTENT_URI.buildUpon().appendQueryParameter(Calls.LIMIT_PARAM_KEY, "3000").build(), arrayOf(Calls._ID, Calls.NUMBER, Calls.TYPE, Calls.DATE, Calls.DURATION, Calls.PHONE_ACCOUNT_ID, Calls.NUMBER_PRESENTATION), order = "${Calls.DATE} DESC") {
            Call(it.getLong(0), if (it.getInt(6) == Calls.PRESENTATION_ALLOWED || it.isNull(6)) it.getString(1).orEmpty().takeIf { n -> !n.startsWith("-") }.orEmpty() else "", when (it.getInt(2)) { Calls.OUTGOING_TYPE -> Way.Out; Calls.MISSED_TYPE, Calls.VOICEMAIL_TYPE -> Way.Missed; Calls.REJECTED_TYPE -> Way.Declined; Calls.BLOCKED_TYPE -> Way.Stopped; else -> Way.In }, it.getLong(3), it.getLong(4), sims.indexOf(it.getString(5).orEmpty()) + 1)
        }
    }
    override fun forget(calls: List<Call>): Boolean = try { calls.chunked(400).forEach { part -> home.delete(Calls.CONTENT_URI, "${Calls._ID} IN (${part.joinToString { "${it.id}" }})", null) }; true } catch (_: RuntimeException) { false }

    // The list of blocked numbers belongs to the whole phone, so Messages can use it too

    fun blocked(): Set<String>? = try { if (!android.provider.BlockedNumberContract.canCurrentUserBlockNumbers(context)) null else home.query(android.provider.BlockedNumberContract.BlockedNumbers.CONTENT_URI, arrayOf(android.provider.BlockedNumberContract.BlockedNumbers.COLUMN_ORIGINAL_NUMBER), null, null, null)?.use { c -> buildSet { while (c.moveToNext()) c.getString(0)?.let(::add) } } } catch (_: RuntimeException) { null }
    fun block(number: String, on: Boolean) { try { val values = ContentValues().apply { put(android.provider.BlockedNumberContract.BlockedNumbers.COLUMN_ORIGINAL_NUMBER, number) }; if (on) home.insert(android.provider.BlockedNumberContract.BlockedNumbers.CONTENT_URI, values) else android.provider.BlockedNumberContract.unblock(context, number) } catch (_: RuntimeException) { } }
}
