package org.yiuos.shared

import java.text.Normalizer

/** Without accents and capitals, letter by letter, so that places stay the same. */
fun fold(text: String): String = String(CharArray(text.length) { i -> val c = text[i]; if (c < '\u0080') c.lowercaseChar() else Normalizer.normalize(c.toString(), Normalizer.Form.NFD)[0].lowercaseChar().let { when (it) { 'ς' -> 'σ'; /* the sign for micro */ '\u00B5' -> 'μ'; else -> it } } })
