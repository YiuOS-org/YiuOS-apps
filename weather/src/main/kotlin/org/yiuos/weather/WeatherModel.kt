package org.yiuos.weather

import kotlin.math.cos
import kotlin.math.hypot
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.time.ZoneId

/** Where the app keeps texts between two starts. */
interface Shelf { fun load(name: String): String?; fun save(name: String, text: String?) }

/** The picture behind the weather. */
enum class Scene(val picture: Int) {
    Pines(R.drawable.scene_pines), Fog(R.drawable.scene_fog), Sea(R.drawable.scene_sea), Dunes(R.drawable.scene_dunes), Night(R.drawable.scene_night);
    companion object { fun of(now: Now?) = when { now == null -> Pines; !now.light -> Night; now.kind == Kind.Sun -> if (now.warm >= 30) Dunes else Sea; now.kind == Kind.Cloud || now.kind == Kind.Fog -> Fog; else -> Pines } }
}

/** All that Weather knows. Used on the main thread only. */
class WeatherModel(private val shelf: Shelf, val now: () -> Long, private val h24: () -> Boolean, private val zone: () -> ZoneId) {
    var places by mutableStateOf(emptyList<Place>()); private set
    var options by mutableStateOf(Options()); private set
    private var forecasts by mutableStateOf(emptyMap<String, Forecast>())
    private var chosen by mutableStateOf<String?>(null)
    private var told = emptyList<String>()
    /** The time on the screens. It moves on each minute while the app is open. */
    var clock by mutableStateOf(now())
    var busy by mutableStateOf(false)
    /** The last time nobody answered. */
    var failed by mutableStateOf(false)
    var said by mutableStateOf<Pair<String, (() -> Unit)?>?>(null)

    init {
        try {
            shelf.load("state")?.let { JSONObject(it) }?.let { all ->
                val list = all.getJSONArray("places").let { a -> (0 until a.length()).map { i -> a.getJSONObject(i).let { Place(it.getString("id"), it.getString("name"), it.getDouble("lat"), it.getDouble("lon"), it.optString("where"), if (it.has("high")) it.getInt("high") else null, it.optBoolean("here")) } } }
                all.optJSONObject("options")?.let { o -> options = Options(o.optBoolean("fahrenheit"), o.optString("wind", "km/h"), o.optBoolean("inches"), o.optBoolean("rain", true), o.optBoolean("morning"), o.optBoolean("strong", true), o.optBoolean("where", true), o.optInt("renew", 1)) }
                places = list; chosen = all.optString("shown"); told = all.optJSONArray("told")?.let { a -> (0 until a.length()).map(a::getString) }.orEmpty()
            }
        } catch (_: JSONException) { places = emptyList() }
        forecasts = places.mapNotNull { p -> shelf.load("forecast ${p.id}")?.let { text -> Service.read(text, shelf.load("time ${p.id}")?.toLongOrNull() ?: 0) }?.let { p.id to it.copy(air = shelf.load("air ${p.id}")?.let(Service::readAir)) } }.toMap()
    }

    private fun save() = shelf.save("state", JSONObject().put("shown", chosen).put("told", JSONArray(told))
        .put("options", options.run { JSONObject().put("fahrenheit", fahrenheit).put("wind", wind).put("inches", inches).put("rain", rain).put("morning", morning).put("strong", strong).put("where", where).put("renew", renew) })
        .put("places", JSONArray(places.map { JSONObject().put("id", it.id).put("name", it.name).put("lat", it.lat).put("lon", it.lon).put("where", it.where).put("high", it.high).put("here", it.here) })).toString())

    val say get() = Say(options, h24())
    val home: ZoneId get() = zone()
    val shown: Place? get() = places.find { it.id == chosen } ?: places.firstOrNull()
    /** The place that the notices are about. */
    val watched: Place? get() = places.find { it.here } ?: places.firstOrNull()
    /** What is known about a place, unless it is all in the past. */
    fun of(place: Place): Forecast? = forecasts[place.id]?.takeIf { !it.over(now()) }

    fun show(place: Place) { chosen = place.id; save() }
    fun change(new: Options) { options = new; if (!new.where) places.find { it.here }?.let { here -> places = places - here; forget(here) }; save() }
    fun add(place: Place) { if (places.none { it.id == place.id }) places = places + place; if (places.size == 1) chosen = place.id; save() }
    fun remove(place: Place) {
        val was = places; val shownBefore = chosen; places = places - place; if (chosen == place.id) chosen = places.firstOrNull()?.id; save()
        said = "${place.name} is taken out" to { places = was; chosen = shownBefore; save() }
    }
    private fun forget(place: Place) { forecasts = forecasts - place.id; for (name in listOf("forecast", "time", "air")) shelf.save("$name ${place.id}", null) }
    /** Throws away what is known about places that are gone for good. */
    fun tidy() { forecasts.keys.filter { id -> places.none { it.id == id } }.forEach { forget(Place(it, "", .0, .0)) } }

    /** Newer Android blurs a rough place a little differently each time. */
    private fun Place.near(lat: Double, lon: Double) = hypot(this.lat - lat, (this.lon - lon) * cos(Math.toRadians(lat))) * 111 < 7
    /** The phone is somewhere. True if that is another rough place than before, which needs a forecast. */
    fun here(lat: Double, lon: Double, name: String): Boolean {
        if (!options.where) return false
        val new = Place("here", name.ifEmpty { "Where you are" }, Service.rough(lat), Service.rough(lon), here = true); val old = places.find { it.here }
        if (old != null && old.near(lat, lon)) return false
        if (old != null) forget(old) else chosen = new.id
        places = listOf(new) + places.filter { !it.here }; save(); return true
    }

    /** The places whose forecast is older than [minutes], or older than the person wants. */
    fun stale(minutes: Int = maxOf(options.renew, 1) * 60 - 5): List<Place> = places.filter { p -> val read = forecasts[p.id]?.read; read == null || now() - read !in 0 until minutes * 60_000L }
    /** Takes an answer. False if it is none. */
    fun take(place: Place, forecast: String?, air: String?): Boolean {
        val time = now(); val new = forecast?.let { Service.read(it, time) } ?: return false; if (places.find { it.id == place.id }?.let { it.lat == place.lat && it.lon == place.lon } != true) return true
        forecasts = forecasts + (place.id to new.copy(air = air?.let(Service::readAir))); shelf.save("forecast ${place.id}", forecast); shelf.save("time ${place.id}", "$time"); shelf.save("air ${place.id}", air); return true
    }

    /** What to tell now. It is told only once. */
    fun due(): List<Notice> { val place = watched ?: return emptyList(); val f = of(place) ?: return emptyList(); val new = Notices.due(f, place.name, options, told.toSet(), now(), say); if (new.isNotEmpty()) { told = (told + new.map { it.key }).takeLast(30); save() }; return new }
    fun next(): Long? = watched?.let(::of)?.let { Notices.next(it, options, told.toSet(), now()) }
}
