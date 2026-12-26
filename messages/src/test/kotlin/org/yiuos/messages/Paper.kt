package org.yiuos.messages

/** Messages on paper instead of in a phone. */
class Paper(var all: List<Message> = emptyList(), var friends: List<Friend> = emptyList(), val threads: MutableMap<Long, List<String>> = mutableMapOf()) : Post, Sender {
    val stopped = mutableSetOf<String>(); val sent = ArrayList<String>(); private var next = 1000L
    private fun key(message: Message) = threads[message.thread] ?: listOf(message.number)
    override fun talks(gone: (String, Long, Long) -> Boolean) = all.filterNot { gone(it.key, it.thread, it.at) }.groupBy { it.thread }.map { (thread, list) -> val last = list.maxBy { it.at }; Talk(thread, key(last), last, list.count { !it.read }) }.sortedByDescending { it.last.at }
    override fun messages(thread: Long, most: Int) = all.filter { it.thread == thread }.sortedBy { it.at }.takeLast(most)
    override fun some(keys: Collection<String>) = all.filter { it.key in keys }
    override fun find(words: String, most: Int) = all.filter { org.yiuos.shared.plain(words) in org.yiuos.shared.plain(it.text) }.sortedByDescending { it.at }.take(most)
    override fun files(thread: Long, most: Int) = all.filter { it.parts.isNotEmpty() && (thread < 0 || it.thread == thread) }.sortedByDescending { it.at }.take(most)
    override fun came(from: Long, to: Long) = all.filter { !it.mine && it.at in from..to }
    override fun read(thread: Long, on: Boolean) { val last = all.filter { it.thread == thread && !it.mine }.maxByOrNull { it.at }; all = all.map { if (it.thread == thread && (on || it == last)) it.copy(read = on) else it } }
    override fun remove(keys: Collection<String>) { all = all.filterNot { it.key in keys } }
    override fun clear(thread: Long, until: Long) { all = all.filterNot { it.thread == thread && it.at <= until } }
    override fun thread(numbers: List<String>): Long = threads.entries.find { it.value.toSet() == numbers.toSet() }?.key ?: all.find { numbers.size == 1 && it.number == numbers[0] && threads[it.thread] == null }?.thread ?: (next++).also { threads[it] = numbers }
    override fun numbers(thread: Long) = threads[thread] ?: all.filter { it.thread == thread }.map { it.number }.distinct().take(1)
    override fun people() = friends
    override fun blocked() = stopped.toList()
    override fun block(number: String, on: Boolean) { if (on) stopped += number else stopped -= number }
    override fun send(thread: Long, numbers: List<String>, text: String, pieces: List<Piece>, sim: Int, alone: Boolean) { sent += "$numbers|$text|${pieces.joinToString { it.type }}|$sim|$alone"; all = all + Message("s${next++}", thread, numbers[0], text, 2_000_000_000_000 + next, true, Way.Sending, parts = pieces.map { Part(it.type, "") }) }
    override fun again(message: Message) { sent += "again ${message.key}" }
    override fun fetch(message: Message) { sent += "fetch ${message.key}" }
}
