package org.yiuos.documents

/** How some letters look, from [from] up to [to]. */
data class Look(val from: Int, val to: Int, val bold: Boolean = false, val slant: Boolean = false)

/** One thing after the other in a text that flows: words, pictures and tables. */
sealed interface Piece
/** [level] is 1 to 6 for a heading. [bullet] stands in front of a row of a list. */
data class Words(val text: String, val level: Int = 0, val looks: List<Look> = emptyList(), val bullet: String = "") : Piece
data class Shown(val name: String, val about: String = "") : Piece
data class Table(val rows: List<List<String>>) : Piece

val Piece.long get() = when (this) { is Words -> text.length + 40; is Shown -> 500; is Table -> rows.sumOf { row -> row.sumOf { it.length } + 40 } }
val Piece.words get() = when (this) { is Words -> text; is Shown -> about; is Table -> rows.joinToString("\n") { it.joinToString("  ") } }

data class Chapter(val name: String, val piece: Int)

/** Word files, books and texts. [starts] are the first pieces of the pages, when the file has pages of its own. */
class Doc(val pieces: List<Piece>, val title: String = "", val by: String = "", val chapters: List<Chapter> = emptyList(), val cover: String? = null, private val starts: List<Int>? = null, private val open: (String) -> ByteArray? = { null }) {
    fun picture(name: String) = open(name)
    /** The page of each piece. */
    private val places: IntArray = if (starts != null) IntArray(pieces.size) { i -> starts.indexOfLast { it <= i }.coerceAtLeast(0) + 1 } else { var sum = 0; IntArray(pieces.size) { i -> (sum / PAGE + 1).also { sum += pieces[i].long } } }
    val pages = maxOf(starts?.size ?: 0, places.lastOrNull() ?: 1, 1)
    fun pageOf(piece: Int) = places.getOrElse(piece) { if (piece <= 0) 1 else pages }
    fun pieceOf(page: Int) = places.indexOfFirst { it >= page }.let { if (it < 0) maxOf(pieces.lastIndex, 0) else it }
    fun chapterOf(piece: Int) = chapters.lastOrNull { it.piece <= piece }
    /** Pages are divided by a form feed. */
    val text: String by lazy { buildString { pieces.forEachIndexed { i, piece -> if (i > 0) append(if (places[i] != places[i - 1]) "\u000C".repeat(places[i] - places[i - 1]) else "\n"); append(piece.words) } } }
    companion object { /** Letters on a page of a usual book. */ private const val PAGE = 1500 }
}

data class Cell(val text: String, val number: Double? = null, val formula: String = "")

class Sheet(val name: String, val rows: List<List<Cell>>) {
    val wide = rows.maxOfOrNull { it.size } ?: 0
    fun cell(row: Int, column: Int): Cell = rows.getOrNull(row)?.getOrNull(column) ?: EMPTY
    /** Rows on top that say what is below: words where the next row has numbers. */
    val heads = if (rows.size > 1 && rows[0].any { it.text.isNotEmpty() } && rows[0].all { it.number == null } && rows.drop(1).any { row -> row.any { it.number != null } }) 1 else 0
    /** Rows at the end that only count the ones above. */
    private val sums = rows.asReversed().takeWhile { row -> row.any { counts(it) } && row.all { it.number == null || it.formula.isNotEmpty() } }.size.coerceAtMost(maxOf(rows.size - heads - 1, 0))
    private fun counts(cell: Cell) = Regex("^(SUM|SUBTOTAL|AVERAGE|COUNT|MAX|MIN)\\(", RegexOption.IGNORE_CASE).containsMatchIn(cell.formula) && ':' in cell.formula
    val body get() = heads until rows.size - sums

    /** The rows in the order of a column. Numbers come before words, and empty places come last. */
    fun order(column: Int, down: Boolean): List<Int> {
        val (full, empty) = body.partition { cell(it, column).text.isNotEmpty() }; val (numbers, words) = full.partition { cell(it, column).number != null }
        val a = numbers.sortedWith(compareBy { cell(it, column).number }); val b = words.sortedWith(java.text.Collator.getInstance().let { by -> Comparator { x, y -> by.compare(cell(x, column).text, cell(y, column).text) } })
        return (0 until heads) + (if (down) b.stable(column) + a.stable(column) else a + b) + empty + (rows.size - sums until rows.size)
    }
    /** Turned around, with equal ones still in the order of the file. */
    private fun List<Int>.stable(column: Int) = groupBy { cell(it, column).number ?: cell(it, column).text }.values.reversed().flatten()

    /** The name of a cell, and what is known about it. */
    fun explain(row: Int, column: Int): Pair<String, String> {
        val cell = cell(row, column); val top = if (heads > 0 && row >= heads) cell(0, column).text else ""; val side = if (column > 0) cell(row, 0).takeIf { it.number == null }?.text.orEmpty() else ""
        val name = listOf(side, top).filter { it.isNotEmpty() }.joinToString(", ").ifEmpty { place(row, column) }; val sum = Regex("^(SUM|AVERAGE|MAX|MIN|COUNT)\\(\\$?([A-Z]+)\\$?(\\d+):\\$?([A-Z]+)\\$?(\\d+)\\)$").matchEntire(cell.formula)
        val all = body.mapNotNull { cell(it, column).number }; val number = cell.number
        val more = when {
            sum != null -> { val (what, a, b, c, d) = sum.destructured; ", ${mapOf("SUM" to "the sum", "AVERAGE" to "the average", "MAX" to "the most", "MIN" to "the least", "COUNT" to "how many there are")[what]} of $a$b to $c$d" }
            cell.formula.isNotEmpty() -> ", counted with ${cell.formula}"
            number != null && row in body && all.size > 2 && all.max() > all.min() && number == all.max() -> ", the most in this column"
            number != null && row in body && all.size > 2 && all.max() > all.min() && number == all.min() -> ", the least in this column"
            else -> ""
        }
        return name to cell.text.ifEmpty { "Empty" } + more
    }
    val text get() = rows.joinToString("\n") { row -> row.map { it.text }.filter { it.isNotEmpty() }.joinToString(", ") }

    companion object {
        private val EMPTY = Cell("")
        fun letters(column: Int): String { var left = column; var name = ""; do { name = 'A' + left % 26 + name; left = left / 26 - 1 } while (left >= 0); return name }
        private operator fun Char.plus(text: String) = this.toString() + text
        fun place(row: Int, column: Int) = letters(column) + (row + 1)
    }
}
