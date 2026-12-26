package org.yiuos.store

import androidx.annotation.DrawableRes
import org.yiuos.store.core.Repo

/** One of the developer's own apps, shown from GitHub until the signed list has it.
 * Only a file with this [id] that is signed with this [signer] will install. Without a [signer], the first file decides. */
data class Own(val id: String, val name: String, val summary: String, val about: String, val repo: Repo, val signer: String?, @param:DrawableRes val picture: Int) {
    companion object {
        val all = listOf(
            Own(
                "com.scansfer.app", "Scansfer", "Send files between phones with QR codes",
                "Sends a photo, video or any other file to another Android phone with only a screen and a camera. One phone shows a stream of QR codes, and the other one films them. It needs no internet, Wi-Fi, Bluetooth, cable or account.",
                Repo("Ellosan", "scansfer"), "1807c730fd1b0a84c26f73c8e2d26317c0b3bc87e78539a76dd518d1cb19d952", R.drawable.own_scansfer,
            ),
            Own(
                "com.whatabrowser.wat.webview", "What-A-Browser", "Open-source browser with Tor",
                "A web browser for everyday use. It can also open pages through the Tor network.",
                Repo("Ellosan", "what-a-browser"), "6d310d7bd47b22f2f5e7288764d06bf0d444ce4a119259e3a36a487e3da4cac6", R.drawable.own_what_a_browser,
            ),
            Own(
                "com.pylo.yoinker", "Yoinker", "Save a link as MP3 or MP4",
                "Share a link and save it as music or video on your phone. You can choose the quality and queue several links. Yoinker contacts the site you shared, and updates its download engine from the internet once a day.",
                Repo("Ellosan", "yoinker-android"), null, R.drawable.own_yoinker,
            ),
            Own(
                "com.premiumenglish.keyboard", "Premium English", "A keyboard that upgrades your English",
                "Type as usual, then tap the star key to turn your sentence into more refined English. It has no internet access, so what you type stays on your phone.",
                Repo("Ellosan", "premium-english-keyboard"), null, R.drawable.own_premium_english,
            ),
        )
        /** Had nothing to download when this Store was made. */
        val soon = setOf("Ellosan/yoinker-android", "Ellosan/premium-english-keyboard")
    }
}
