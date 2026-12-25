package org.yiuos.store.core

import org.yiuos.shared.Symbols

class Fact(val symbol: Symbols, val title: String, val second: String)

/** Permissions and warnings in plain words. */
object Words {
    private const val P = "android.permission."
    private val known = listOf(
        setOf("CAMERA") to Fact(Symbols.Camera, "Camera", "Takes photos or video when you allow it"),
        setOf("RECORD_AUDIO") to Fact(Symbols.Mic, "Microphone", "Records sound when you allow it"),
        setOf("ACCESS_FINE_LOCATION", "ACCESS_COARSE_LOCATION", "ACCESS_BACKGROUND_LOCATION") to Fact(Symbols.Pin, "Location", "Sees where you are when you allow it"),
        setOf("READ_CONTACTS", "WRITE_CONTACTS", "GET_ACCOUNTS") to Fact(Symbols.User, "Contacts", "Sees your contacts when you allow it"),
        setOf("READ_CALENDAR", "WRITE_CALENDAR") to Fact(Symbols.Calendar, "Calendar", "Sees your events when you allow it"),
        setOf("SEND_SMS", "READ_SMS", "RECEIVE_SMS") to Fact(Symbols.Message, "Text messages", "Reads or sends messages when you allow it"),
        setOf("CALL_PHONE", "READ_PHONE_STATE", "READ_CALL_LOG", "ANSWER_PHONE_CALLS") to Fact(Symbols.Phone, "Phone", "Makes calls or sees them when you allow it"),
        setOf("READ_EXTERNAL_STORAGE", "WRITE_EXTERNAL_STORAGE", "MANAGE_EXTERNAL_STORAGE", "READ_MEDIA_IMAGES", "READ_MEDIA_VIDEO", "READ_MEDIA_AUDIO") to
            Fact(Symbols.File, "Your files", "Opens or saves files when you allow it"),
        setOf("SYSTEM_ALERT_WINDOW") to Fact(Symbols.Tabs, "Other apps", "Shows itself on top of other apps when you allow it"),
        setOf("REQUEST_INSTALL_PACKAGES", "INSTALL_PACKAGES") to Fact(Symbols.Down, "Installing apps", "Installs other apps when you allow it"),
        setOf("QUERY_ALL_PACKAGES") to Fact(Symbols.Grid, "Your apps", "Sees which apps you have"),
    )

    /** What an app can use. [own] holds the maker's explanations, which are more exact. */
    fun facts(permissions: List<String>, own: Map<String, String> = emptyMap()): List<Fact> = buildList {
        for ((names, fact) in known) {
            val asked = permissions.filter { it.removePrefix(P) in names }
            if (asked.isNotEmpty()) add(Fact(fact.symbol, fact.title, asked.firstNotNullOfOrNull(own::get) ?: fact.second))
        }
        if (P + "INTERNET" in permissions) add(Fact(Symbols.Browser, "Internet", own[P + "INTERNET"] ?: "Can send and receive data"))
        else add(Fact(Symbols.Lock, "No internet", "It cannot send anything anywhere"))
    }

    /** New things an update asks for, or null if there are none that matter. */
    fun newlyAsked(old: Set<String>, new: List<String>): String? {
        val added = facts(new.filter { it !in old } + (P + "INTERNET")).map { it.title }.filter { it != "Internet" }.toMutableList()
        if (P + "INTERNET" in new && P + "INTERNET" !in old) added += "Internet"
        val before = facts(old.toList()).map { it.title }.toSet()
        return added.filter { it !in before }.takeIf { it.isNotEmpty() }?.joinToString(", ") { it.lowercase() }
    }

    private val warnings = mapOf(
        "Tracking" to "It sends information about you or your phone to someone.",
        "Ads" to "It shows ads.",
        "KnownVuln" to "It has a known security hole.",
        "NonFreeNet" to "It depends on an online service that is not open source.",
        "TetheredNet" to "It works with only one online service, which you cannot replace.",
        "NonFreeAdd" to "It suggests other apps that are not open source.",
        "NonFreeDep" to "It needs another app that is not open source.",
        "NonFreeComp" to "Parts of it are not open source.",
        "UpstreamNonFree" to "The maker's own version is not fully open source.",
        "NoSourceSince" to "Its newest versions are no longer open source.",
        "SourceArchived" to "Its maker stopped working on it.",
        "ApplicationDebuggable" to "It is a test version, which is less protected.",
    )
    private val noted = mapOf(
        "moe.shizuku.privileged.api" to "An app you allow here can change system settings. Allow only apps you trust.",
        "com.aurora.store" to "Google sees which apps you search for and install here, and details of your phone.",
    )

    /** Warnings about an app, the most important first. */
    fun warnings(id: String, codes: Set<String>, own: String? = null): List<String> =
        listOfNotNull(own ?: noted[id]) + warnings.filterKeys { it in codes && !(id in noted && it in setOf("Tracking", "NonFreeNet", "UpstreamNonFree")) }.values

    /** The groups in Browse, and the lists' own categories that belong to each. */
    val groups = linkedMapOf(
        "Internet" to setOf("Internet", "Messaging", "News", "Social Network", "Cloud Storage & File Sync", "File Transfer", "Browser", "Email", "VPN & Proxy", "Phone & SMS", "Download"),
        "Media" to setOf("Multimedia", "Online Media Player", "Local Media Player", "Graphics", "Camera", "Recorder", "Gallery", "Podcast"),
        "Tools" to setOf("System", "Connectivity", "Security", "Password & 2FA", "Calculator", "App Manager", "Remote Controller", "Development", "Time", "Timer", "Clock", "Alarm Clock", "Weather", "Theming", "Automation"),
        "Travel" to setOf("Navigation", "Public Transport", "Location Tracker & Sharer"),
        "Writing" to setOf("Writing", "Note", "Task", "Calendar & Agenda", "Keyboard & IME", "Office"),
        "Reading" to setOf("Reading", "Ebook Reader", "News", "Translation & Dictionary", "Science & Education"),
        "Health" to setOf("Sports & Health", "Health Manager", "Workout", "Habit Tracker", "Food"),
        "Money" to setOf("Money", "Finance Manager", "Wallet", "Market & Price"),
        "Games" to setOf("Games", "Puzzle Game", "Board Game", "Casual Game", "Action Game", "Educational Game", "Game Helper"),
    )
}
