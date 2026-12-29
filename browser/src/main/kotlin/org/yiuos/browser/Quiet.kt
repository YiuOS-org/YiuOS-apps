package org.yiuos.browser

import org.mozilla.geckoview.ContentBlocking

/** What the engine would otherwise fetch or send by itself. The list is in README too. */
object Quiet {
    private val off = linkedMapOf<String, Any>("toolkit.telemetry.enabled" to false, "toolkit.telemetry.unified" to false, "toolkit.telemetry.server" to "", "datareporting.policy.dataSubmissionEnabled" to false, "datareporting.healthreport.uploadEnabled" to false, "app.normandy.enabled" to false,
        "network.connectivity-service.enabled" to false, "network.captive-portal-service.enabled" to false, "browser.region.network.url" to "", "browser.region.update.enabled" to false, "geo.provider.network.url" to "", "dom.push.connection.enabled" to false, "extensions.systemAddon.update.enabled" to false, "extensions.getAddons.cache.enabled" to false,
        "network.prefetch-next" to false, "network.dns.disablePrefetch" to true, "network.http.speculative-parallel-limit" to 0, "media.peerconnection.ice.default_address_only" to true,
        // Google's lists of dangerous sites. They would tell Google when Browser is used, and parts of addresses.
        "browser.safebrowsing.downloads.enabled" to false, "browser.safebrowsing.downloads.remote.enabled" to false, "browser.safebrowsing.downloads.remote.url" to "", "browser.safebrowsing.features.malware.update" to false, "browser.safebrowsing.features.phishing.update" to false,
        "browser.safebrowsing.provider.google.updateURL" to "", "browser.safebrowsing.provider.google.gethashURL" to "", "browser.safebrowsing.provider.google4.updateURL" to "", "browser.safebrowsing.provider.google4.gethashURL" to "", "browser.safebrowsing.provider.google5.updateURL" to "", "browser.safebrowsing.provider.google5.gethashURL" to "", "browser.safebrowsing.provider.google5.enabled" to false,
        // Passkeys would go through Google's library, which is left out. A page is told that there are none.
        "security.webauth.webauthn" to false,
        // What was typed into forms is not written down. Passwords and the address go through the vault, cards do not exist.
        "browser.formfill.enable" to false, "signon.firefoxRelay.feature" to "disabled", "extensions.formautofill.addresses.supported" to "on", "extensions.formautofill.addresses.capture.enabled" to false, "extensions.formautofill.creditCards.supported" to "off", "extensions.formautofill.creditCards.enabled" to false)
    fun text() = "prefs:\n" + off.entries.joinToString("") { (k, v) -> "  $k: ${if (v is String) "\"$v\"" else v}\n" }

    fun blocking(): ContentBlocking.Settings.Builder = ContentBlocking.Settings.Builder().safeBrowsing(ContentBlocking.SafeBrowsing.NONE).safeBrowsingProviders().safeBrowsingMalwareTable(emptyArray()).safeBrowsingPhishingTable(emptyArray()).safeBrowsingRealTimeEnabled(false).safeBrowsingRealTimeSimulationEnabled(false).safeBrowsingGlobalCacheEnabled(false)
        .cookieBehavior(ContentBlocking.CookieBehavior.ACCEPT_FIRST_PARTY_AND_ISOLATE_OTHERS).cookieBehaviorPrivateMode(ContentBlocking.CookieBehavior.ACCEPT_FIRST_PARTY_AND_ISOLATE_OTHERS).antiTracking(Gecko.FOLLOWERS)
}
