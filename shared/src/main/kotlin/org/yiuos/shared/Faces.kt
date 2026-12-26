package org.yiuos.shared

/** The colour and letter of someone without a picture. It is the same in every app. */
object Faces {
    val colors = listOf(0xFFB53E0C, 0xFF2F6FD6, 0xFF8A5BD1, 0xFF23895A, 0xFFD0394A, 0xFF8F660A, 0xFF46386F).map { it.toInt() }
    fun color(name: String) = colors[Math.floorMod(name.hashCode(), colors.size)]
    fun letter(name: String): String = name.trim().ifEmpty { "#" }.let { String(Character.toChars(it.codePointAt(0))) }.uppercase().let { if (it[0].isLetter() || it.length > 1) it else "#" }
}
