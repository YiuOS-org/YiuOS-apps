package org.yiuos.cgv

import android.content.ClipData
import android.content.ClipboardManager
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.webkit.WebView
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.yiuos.shared.*

/** Tries CGV: one browser on top of two engines. It shows on a real phone which of them is faster where. */
class CgvActivity : ComponentActivity() {
    private val store by lazy { getSharedPreferences("cgv", MODE_PRIVATE) }
    private val choice by lazy { Choice(store.getString("choice", "").orEmpty()) }
    private lateinit var room: FrameLayout; private var frame: Frame? = null; private var racing: Job? = null
    private var open by mutableStateOf(false); private var link by mutableStateOf(""); private var engine by mutableStateOf(Engine.Gecko); private var backs by mutableStateOf(false)
    private var working by mutableStateOf<String?>(null); private var result by mutableStateOf<List<Pair<String, String>>>(emptyList()); private var note by mutableStateOf<String?>(null)
    private var failed by mutableStateOf(false)
    private var blocker by mutableStateOf<Boolean?>(null)

    private inner class Watch : Told {
        /** Counts from here on. What a new, empty window did before does not matter. */
        private var began = SystemClock.elapsedRealtime(); fun go() { began = SystemClock.elapsedRealtime() }
        val ready = CompletableDeferred<Long?>(); val scores = CompletableDeferred<List<Long>>(); private fun now() = SystemClock.elapsedRealtime() - began
        override fun ready(well: Boolean) {  if (began0) ready.complete(if (well) now() else null) }
        override fun titled(title: String) { Race.scores(title)?.let(scores::complete) }
        override fun crashed() { ready.complete(null); scores.complete(emptyList()) }
        /** A new engine first shows an empty page. That one does not count. */
        private var began0 = false
        override fun moved(link: String) { if (link.isNotEmpty() && link != "about:blank") began0 = true }
    }
    private val browsing = object : Told {
        override fun moved(link: String) { if (link.isNotEmpty() && link != "about:blank") this@CgvActivity.link = link }
        override fun backs(can: Boolean) { backs = can }
        override fun crashed() { val site = hostOf(link); choice.crashed(site, engine); store.edit { putString("choice", choice.text()) }; note = "The page stopped in ${engine.title}. It opens again."; val again = link; room.post { go(again) } }
    }
    private inline fun android.content.SharedPreferences.edit(act: android.content.SharedPreferences.Editor.() -> Unit) = edit().apply(act).apply()

    private val stale by lazy { old(WebView.getCurrentWebViewPackage()?.versionName, org.mozilla.geckoview.BuildConfig.MOZILLA_VERSION) }
    private fun swap(new: Frame?) { frame?.close(); room.removeAllViews(); frame = new; new?.let { room.addView(it.view, ViewGroup.LayoutParams(-1, -1)) } }
    private fun make(of: Engine, told: Told) = if (of == Engine.Gecko) GeckoFrame(this, told) else ChromiumFrame(this, told)
    private fun go(to: String) { val of = choice.of(hostOf(to), stale); if (frame?.engine != of || note != null) swap(make(of, browsing)); engine = of; link = to; open = true; frame?.load(to) }
    private fun leave() { open = false; note = null; backs = false; swap(null) }

    private suspend fun once(run: Race.Run): Race.Time { val watch = Watch(); val new = make(run.engine, watch); swap(new); val clean = CompletableDeferred<Unit>(); new.forget { clean.complete(Unit) }; withTimeoutOrNull(4000) { clean.await() }; delay(1500)
        watch.go(); new.load(run.link); val ready = withTimeoutOrNull(45_000) { watch.ready.await() }; swap(null); return Race.Time(run, ready) }
    private suspend fun strength(of: Engine): List<Long>? { val watch = Watch(); val f = make(of, watch); swap(f); f.test(); val r = withTimeoutOrNull(90_000) { watch.scores.await() }; swap(null); return r?.takeIf { it.size == 3 } }
    private fun ms(t: Long?) = if (t == null) "–" else if (t < 10_000) "$t ms" else "${t / 1000} s"
    private fun race(sites: List<String>) { open = true; result = emptyList(); note = null; window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        racing = lifecycleScope.launch { val out = ArrayList<Pair<String, String>>()
            try {
                val power = Engine.entries.associateWith { working = "${it.title} works on the test page"; strength(it) }
                for ((i, name) in listOf("Counting", "Words and lists", "Drawing").withIndex()) { val g = power[Engine.Gecko]?.get(i); val c = power[Engine.Chromium]?.get(i); out += "$name: ${Race.told(g, c)}" to "GeckoView ${ms(g)}, Chromium ${ms(c)}" }
                val plan = Race.plan(sites, 4); val times = plan.mapIndexed { i, r -> working = "Page ${i + 1} of ${plan.size}, ${r.engine.title}"; once(r) }
                for (site in sites) { fun of(e: Engine) = Race.middle(times.filter { it.run.link == site && it.run.engine == e }.mapNotNull { it.ready })
                    val g = of(Engine.Gecko); val c = of(Engine.Chromium)
                    out += "${hostOf(site)}: ${Race.told(g, c)}" to "Loaded after: GeckoView ${ms(g)}, Chromium ${ms(c)}" }
                result = out
            } finally { working = null; open = false; swap(null); window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) } } }

    private fun about() = "${Build.MODEL}, Android ${Build.VERSION.RELEASE}, Chromium ${WebView.getCurrentWebViewPackage()?.versionName ?: "missing"}, GeckoView ${org.mozilla.geckoview.BuildConfig.MOZILLA_VERSION}${if (blocker == true) ", with uBlock Origin" else ""}"
    private fun copy() = getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("CGV", (listOf(about()) + result.map { "${it.first} (${it.second})" }).joinToString("\n")))

    override fun onCreate(state: Bundle?) { super.onCreate(state); wholeScreen(); room = FrameLayout(this); window.decorView.post { Gecko.blocker(this) { blocker = it != null } }
        setContent { YiuTheme { Box(Modifier.fillMaxSize().background(Yiu.colors.background).systemBarsPadding().imePadding()) { if (open) Pages() else Start() } } } }
    override fun onDestroy() { racing?.cancel(); swap(null); super.onDestroy() }

    @Composable private fun Start() { var typed by remember { mutableStateOf("") }; var sites by remember { mutableStateOf(store.getString("sites", null) ?: "en.wikipedia.org/wiki/Naxos\nwww.bbc.com\nwww.mozilla.org") }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 30.dp)) {
            ScreenTitle("CGV test"); Label("One browser, two engines. Browse a little, then let them race on this phone.", color = Yiu.colors.muted, modifier = Modifier.padding(horizontal = 6.dp))
            if (stale) Box(Modifier.padding(top = 10.dp)) { WarningCard("Chromium on this phone is ${WebView.getCurrentWebViewPackage()?.versionName?.substringBefore('.') ?: "missing"}, more than a year old, so it is not safe. CGV uses it only if you choose it. Do not sign in to anything with it.") }
            SectionTitle("Open a page"); Field("Address", typed, "news.example") { typed = it }
            WideButton("Open", Modifier.fillMaxWidth().padding(top = 10.dp)) { links(typed).firstOrNull()?.let(::go) }
            SectionTitle("Race"); Field("Sites, one on each line", sites, "", lines = 3) { sites = it }
            YiuCard(Modifier.padding(top = 10.dp)) { SwitchRow("uBlock Origin in GeckoView", if (blocker == null) "Working on it" else if (failed) "That did not work. Look at your connection and try again" else "A real extension, from addons.mozilla.org", blocker == true, true) { on -> if (blocker != null) { blocker = null; failed = false; Gecko.block(this@CgvActivity, on) { blocker = it; failed = it != on } } } }
            WideButton("Start the race", Modifier.fillMaxWidth().padding(top = 10.dp)) { val all = links(sites).take(5); if (all.isNotEmpty()) { store.edit { putString("sites", sites) }; race(all) } }
            Label("Takes a few minutes. Best on Wi-Fi, with the phone left alone. The saved copies of pages are cleared each time.", color = Yiu.colors.muted, modifier = Modifier.padding(6.dp))
            if (result.isNotEmpty()) { SectionTitle("Who was faster"); YiuCard { result.forEachIndexed { i, (a, b) -> Column(Modifier.fillMaxWidth().rowLine(i == result.lastIndex).padding(vertical = 10.dp)) { Label(a); Label(b, color = Yiu.colors.muted) } } }; WideButton("Copy the result", Modifier.fillMaxWidth().padding(top = 10.dp)) { copy() } }
            Label(about(), color = Yiu.colors.muted, modifier = Modifier.padding(6.dp))
        } }

    @Composable private fun Pages() { BackHandler { if (working != null) racing?.cancel() else if (backs) frame?.back() else leave() }
        Column(Modifier.fillMaxSize()) { AndroidView({ (room.parent as? ViewGroup)?.removeView(room); room }, Modifier.weight(1f).fillMaxWidth())
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) { val busy = working
                Label(busy ?: note ?: hostOf(link), lines = 1, modifier = Modifier.padding(bottom = 8.dp))
                if (busy != null) WideButton("Stop", Modifier.fillMaxWidth()) { racing?.cancel() }
                else Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { for (e in Engine.entries) Chip(e.title, engine == e, Yiu.colors.control) { note = null; choice.choose(hostOf(link), e); store.edit { putString("choice", choice.text()) }; go(link) }; Spacer(Modifier.weight(1f)); Chip("Close", false, Yiu.colors.control) { leave() } } } } }
}
