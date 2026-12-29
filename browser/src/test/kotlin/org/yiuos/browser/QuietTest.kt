package org.yiuos.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The engine must not talk to Google, whatever its own settings say. */
@RunWith(RobolectricTestRunner::class) @Config(application = android.app.Application::class)
class QuietTest {
    @Test fun asksGoogleNothing() { val b = Quiet.blocking().build(); assertEquals(0, b.safeBrowsingProviders.size); assertEquals(0, b.safeBrowsingMalwareTable.count { it.isNotEmpty() }); assertEquals(0, b.safeBrowsingPhishingTable.count { it.isNotEmpty() }); assertFalse(b.safeBrowsingRealTimeEnabled); assertFalse(b.safeBrowsingGlobalCacheEnabled) }
    @Test fun turnsOffReports() { val t = Quiet.text(); for (n in listOf("toolkit.telemetry.enabled: false", "browser.safebrowsing.downloads.remote.url: \"\"", "browser.safebrowsing.downloads.enabled: false", "browser.region.network.url: \"\"")) assertEquals(n, 1, t.lines().count { it.trim() == n }); assertFalse("google" in t.replace("provider.google", "")) }
}
