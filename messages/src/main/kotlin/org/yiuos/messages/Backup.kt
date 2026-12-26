package org.yiuos.messages

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/** All messages in one stream: for each its words about it, then its pictures and files. */
object Backup {
    fun write(to: OutputStream, all: Sequence<Message>, numbers: (Message) -> List<String>, bytes: (Part) -> ByteArray): Int {
        val out = DataOutputStream(to); var count = 0
        for (message in all) {
            if (message.way == Way.Waiting) continue
            val files = message.parts.map(bytes); val parts = JSONArray(message.parts.mapIndexed { at, part -> JSONObject().put("type", part.type).put("name", part.name).put("size", files[at].size) })
            val head = JSONObject().put("numbers", JSONArray(numbers(message))).put("from", message.number).put("text", message.text).put("at", message.at).put("mine", message.mine).put("failed", message.way == Way.Failed).put("read", message.read).put("big", message.key.startsWith("m")).put("parts", parts).toString().toByteArray()
            out.writeInt(head.size); out.write(head); files.forEach(out::write); count++
        }
        out.writeInt(0); out.flush(); return count
    }
    /** Gives every message with its people and files. A damaged file throws an [IOException]. */
    fun read(from: InputStream, each: (List<String>, Message, List<Piece>) -> Unit) {
        val data = DataInputStream(from)
        fun bytes(size: Int, most: Int): ByteArray { if (size !in 0..most) throw IOException("damaged"); return ByteArray(size).also(data::readFully) }
        while (true) {
            val size = data.readInt(); if (size == 0) return
            try {
                val head = JSONObject(String(bytes(size, 20_000_000))); val parts = head.getJSONArray("parts"); val pieces = List(parts.length()) { val part = parts.getJSONObject(it); Piece(part.getString("type"), part.optString("name"), bytes(part.getInt("size"), 100_000_000)) }; val numbers = head.getJSONArray("numbers").let { all -> List(all.length()) { all.getString(it) } }
                each(numbers, Message(if (head.optBoolean("big")) "m0" else "s0", -1, head.getString("from"), head.getString("text"), head.getLong("at"), head.getBoolean("mine"), if (head.optBoolean("failed")) Way.Failed else Way.Done, head.optBoolean("read", true)), pieces)
            } catch (e: JSONException) { throw IOException("damaged", e) }
        }
    }
    /** One conversation as text that every app can open. */
    fun text(all: List<Message>, name: (String) -> String, time: (Long) -> String) = all.joinToString("\n") { "${time(it.at)}  ${if (it.mine) "Me" else name(it.number)}: ${it.words}" + if (it.parts.isNotEmpty() && it.text.isNotBlank()) " (${it.copy(text = "").words})" else "" } + "\n"
}
