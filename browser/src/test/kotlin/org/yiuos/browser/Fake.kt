package org.yiuos.browser

import androidx.compose.ui.graphics.ImageBitmap

class FakeFrame(val page: Page) : Frame { val did = ArrayList<String>(); var article: Article? = null; var bytes = 1_200_000L
    override fun load(link: String) { did += "load $link" }
    override fun back() { did += "back" }
    override fun forward() { did += "forward" }
    override fun reload() { did += "reload" }
    override fun stop() { did += "stop" }
    override fun computer(on: Boolean) { did += "computer $on"; wide = on }
    override var wide = false; var wrong: String? = null
    override fun translate(from: String, to: String, alone: Boolean, done: (String?) -> Unit) { did += "translate $from $to"; done(wrong) }
    override fun bar(high: Int, away: Boolean) { if (high > 0) did += "bar $away" }
    override fun original() { did += "original" }
    override fun set(options: Options, block: Block, scripts: Boolean) { last = block to scripts }
    var last = Block.Normal to true
    override fun find(text: String) { did += "find $text" }
    override fun findNext(down: Boolean) { did += "next $down" }
    override fun findEnd() { did += "find end" }
    override fun read(done: (Article?) -> Unit) = done(article)
    override fun save(id: String, done: (Long) -> Unit) { did += "save"; done(bytes) }
    override fun open(kept: Kept) { did += "open ${kept.id}" }
    override fun picture(done: (ImageBitmap?) -> Unit) = done(null)
    override fun print() { did += "print" }
    override fun show(on: Boolean) {}
    override fun small() { did += "small" }
    override fun close(): String? { did += "close"; return "old" }
}
