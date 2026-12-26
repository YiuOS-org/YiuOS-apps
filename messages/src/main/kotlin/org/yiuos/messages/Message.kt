package org.yiuos.messages

/** A picture, voice or file that lies in the store of the phone at [link]. */
data class Part(val type: String, val link: String, val name: String = "") { val picture get() = type.startsWith("image/"); val sound get() = type.startsWith("audio/"); val film get() = type.startsWith("video/") }
enum class Way { /** Fine, or it came from someone else. */ Done, Sending, Arrived, Failed, /** A picture message that was not fetched yet. */ Waiting }

/** [key] is "s12" for a text and "m12" for a picture message. [number] is who wrote it, or who it went to. */
data class Message(val key: String, val thread: Long, val number: String, val text: String, val at: Long, val mine: Boolean = false, val way: Way = Way.Done, val read: Boolean = true, val sim: Int = 0, val parts: List<Part> = emptyList()) {
    /** Never empty: what a list shows of it. */
    val words get() = text.trim().ifEmpty { if (way == Way.Waiting) "Picture message" else parts.firstOrNull()?.let { if (it.picture) "Photo" else if (it.sound) "Voice message" else if (it.film) "Video" else if ("vcard" in it.type) "Contact" else it.name.ifEmpty { "File" } } ?: "Empty message" }
}
/** A conversation. [last] is its newest message. */
data class Talk(val thread: Long, val numbers: List<String>, val last: Message, val unread: Int = 0) { val group get() = numbers.size > 1 }
/** Someone in Contacts. */
data class Friend(val name: String, val number: String, val photo: String = "", val key: String = "")
