package org.yiuos.documents

import kotlin.math.abs
import kotlin.math.hypot
import org.yiuos.shared.fold

/** What a finger or a word meets on a page. All places are parts of the page. */
object Page {
    /** The rows of words between two points, as a marker colours them. A page without words gets a straight stroke. */
    fun over(spots: List<Spot>, from: Pair<Float, Float>, to: Pair<Float, Float>): List<List<Pair<Float, Float>>> {
        if (spots.isEmpty()) return listOf(listOf(minOf(from.first, to.first) to from.second - .011f, maxOf(from.first, to.first) to from.second + .011f))
        fun near(at: Pair<Float, Float>) = spots.indices.minBy { val it = spots[it]; val dx = maxOf(it.x - at.first, 0f, at.first - it.x - it.wide); val dy = maxOf(it.y - at.second, 0f, at.second - it.y - it.high); dx + dy * 6 }
        val a = near(from); val b = near(to); val rows = ArrayList<MutableList<Spot>>()
        for (spot in spots.subList(minOf(a, b), maxOf(a, b) + 1)) { val row = rows.lastOrNull(); if (row != null && abs(row.last().y + row.last().high / 2 - spot.y - spot.high / 2) < spot.high * .6f && spot.x >= row.last().x) row += spot else rows += mutableListOf(spot) }
        return rows.map { row -> listOf(row.minOf { it.x } to row.minOf { it.y }, row.maxOf { it.x + it.wide } to row.maxOf { it.y + it.high }) }
    }
    /** The words that say this, also over several of them. */
    fun matches(spots: List<Spot>, asked: String): List<List<Spot>> {
        val word = fold(asked.trim()); if (word.length < 2) return emptyList(); val text = StringBuilder(); val starts = spots.map { spot -> text.length.also { text.append(fold(spot.text)).append(' ') } }; val out = ArrayList<List<Spot>>(); var at = text.indexOf(word)
        while (at >= 0) { val first = starts.indexOfLast { it <= at }; val last = starts.indexOfLast { it < at + word.length }; out += spots.subList(first, last + 1); at = text.indexOf(word, at + word.length) }; return out
    }
    /** The mark at this point, the newest first. */
    fun under(marks: List<Mark>, page: Int, at: Pair<Float, Float>): Mark? = marks.lastOrNull { mark -> mark.page == page && when (mark.pen) {
        Pen.Marker -> mark.lines.any { (a, b) -> at.first in a.first - NEAR..b.first + NEAR && at.second in a.second - NEAR..b.second + NEAR }
        Pen.Note -> mark.lines[0][0].let { (x, y) -> at.first in x - NEAR..x + .1f && at.second in y - NEAR..y + .06f }
        Pen.Line -> mark.lines.any { line -> line.zipWithNext().ifEmpty { listOf(line[0] to line[0]) }.any { (a, b) -> val dx = b.first - a.first; val dy = b.second - a.second; val long = dx * dx + dy * dy; val t = if (long == 0f) 0f else (((at.first - a.first) * dx + (at.second - a.second) * dy) / long).coerceIn(0f, 1f); hypot(a.first + t * dx - at.first, a.second + t * dy - at.second) < NEAR } }
    } }
    private const val NEAR = .02f
}
