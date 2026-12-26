package org.yiuos.calculator

import android.util.AtomicFile
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.time.ZonedDateTime

enum class Tab { Calculate, Convert, Bill }

data class Choices(
    /** Whether results are kept for 30 days. */
    val keep: Boolean = true,
    val buzz: Boolean = false, val deg: Boolean = true, val more: Boolean = false,
)

data class Turn(val kind: String = "Length", val from: String = "km", val to: String = "mi", val number: String = "0") {
    val answer get() = Units.show(Units.turn(kind, from, to, number))
    fun kind(name: String) = Units.kind(name).let { Turn(it.name, it.from, it.to, number.trimStart('−')) }
}

enum class What { Split, Discount, VAT }
data class Money(val what: What = What.Split, val price: String = "0", val tip: Int = 0, val people: Int = 2, val off: Int = 20, val vat: Int = 24, val add: Boolean = true)

/** Everything the Calculator remembers. It stays in one file on this phone. */
class CalculatorModel(file: File, private val scope: CoroutineScope, private val io: CoroutineDispatcher, val now: () -> ZonedDateTime = ZonedDateTime::now) {
    private val file = AtomicFile(file)
    var choices by mutableStateOf(Choices())
        private set
    var history by mutableStateOf(emptyList<Entry>())
        private set
    var line by mutableStateOf(Line())
        private set
    var tab by mutableStateOf(Tab.Calculate)
        private set
    var turn by mutableStateOf(Turn())
        private set
    var money by mutableStateOf(Money())
        private set
    /** Grows when the person comes back, because something else may be copied now. */
    var looks by mutableStateOf(0)
        private set
    /** What was converted or shared since it was last written down. */
    private var fresh: (() -> Unit)? = null

    init { load() }

    private fun millis() = now().toInstant().toEpochMilli()
    fun looked() { looks++ }
    fun change(new: Line) { line = new }
    fun set(job: (Choices) -> Choices) {
        choices = job(choices)
        if (!choices.keep) history = emptyList()
        save()
    }

    fun equals() {
        val old = line
        line = old.equals(choices.deg)
        if (line.done && !old.done) record(line.above.removeSuffix(" ="), Shown.of(line.text).text, line.text)
    }

    /** Convert and Bill have no "=", so their result counts when the person goes on to something else. */
    fun go(to: Tab) { settle(); tab = to }
    fun settle() { fresh?.invoke(); fresh = null }

    fun turn(new: Turn) {
        if (new == turn) return
        turn = new
        fresh = { val now = turn; if (now.number.trimStart('−', '0', '.').isNotEmpty()) record("${plain(now.number)} ${now.from}", "${now.answer} ${now.to}", now.answer.filter { it != ',' && it != ' ' }) }
    }

    fun money(new: Money) {
        if (new == money) return
        money = new
        fresh = { val now = Result.of(money); if (now.price.signum() > 0) record(now.words, now.big + if (money.what == What.Split) " each" else "", now.big.filter { it.isDigit() || it == '.' }) }
    }

    fun record(sum: String, value: String, number: String) {
        if (!choices.keep || history.firstOrNull()?.let { it.sum == sum && it.value == value } == true) return
        history = (listOf(Entry((history.maxOfOrNull { it.id } ?: 0) + 1, millis(), sum, value, number)) + History.fresh(history, millis())).take(1000)
        save()
    }
    fun name(id: Long, name: String) { history = history.map { if (it.id == id) it.copy(name = name.trim()) else it }; save() }
    fun delete(id: Long) { history = history.filter { it.id != id }; save() }
    fun clear() { history = emptyList(); save() }
    /** The next digit starts anew, the next sign goes on with it. */
    fun use(entry: Entry) { line = Line(entry.number, done = true); tab = Tab.Calculate }

    fun save() {
        val json = JSONObject().put("keep", choices.keep).put("buzz", choices.buzz).put("deg", choices.deg).put("more", choices.more)
        // Without a history, nothing that was typed is written down.
        if (choices.keep) json.put("history", JSONArray(History.save(history))).put("line", line.text).put("done", line.done).put("tab", tab.name)
            .put("kind", turn.kind).put("from", turn.from).put("to", turn.to).put("number", turn.number)
        val text = json.toString().toByteArray()
        scope.launch(io) {
            val out = try { file.startWrite() } catch (_: IOException) { return@launch }
            try { out.write(text); file.finishWrite(out) } catch (_: IOException) { file.failWrite(out) }
        }
    }

    private fun load() {
        val json = try { JSONObject(String(file.readFully())) } catch (_: IOException) { return } catch (_: JSONException) { return }
        choices = Choices(json.optBoolean("keep", true), json.optBoolean("buzz"), json.optBoolean("deg", true), json.optBoolean("more"))
        history = History.fresh(History.load(json.optString("history")).orEmpty(), millis())
        line = Line(json.optString("line"), done = json.optBoolean("done"))
        tab = Tab.entries.find { it.name == json.optString("tab") } ?: Tab.Calculate
        val kind = Units.kind(json.optString("kind"))
        fun unit(key: String, other: String) = json.optString(key).takeIf { short -> kind.units.any { it.short == short } } ?: other
        turn = Turn(kind.name, unit("from", kind.from), unit("to", kind.to), json.optString("number").takeIf { it.replace('−', '-').toDoubleOrNull() != null } ?: "0")
    }

    companion object { fun plain(number: String) = if (number.startsWith("−")) "−" + Sum.commas(number.drop(1)) else Sum.commas(number) }
}

/** What Bill shows. */
class Result(val price: java.math.BigDecimal, val big: String, val name: String, val small: String, val words: String) {
    companion object {
        fun of(money: Money): Result {
            val price = java.math.BigDecimal(money.price.removeSuffix("."))
            val said = Bill.money(price)
            return when (money.what) {
                What.Split -> Bill.split(price, money.tip, money.people).let { (each, whole) ->
                    Result(price, Bill.money(each), "each", "${Bill.money(whole)} with tip", "Split $said, ${money.tip}% tip, ${people(money.people)}")
                }
                What.Discount -> Bill.discount(price, money.off).let { (new, less) -> Result(price, Bill.money(new), "to pay", "You save ${Bill.money(less)}", "$said with ${money.off}% off") }
                What.VAT -> Bill.vat(price, money.vat, money.add).let { (new, tax) -> (if (money.add) "with" else "without").let { Result(price, Bill.money(new), "$it VAT", "VAT ${Bill.money(tax)}", "$said $it ${money.vat}% VAT") } }
            }
        }
        fun people(count: Int) = if (count == 1) "1 person" else "$count people"
    }
}
