package org.yiuos.store.core

/** What Android says about an app file or an installed app. */
class ApkFacts(val id: String, val version: Long, val signers: Set<String>, val permissions: Set<String>)

/** The last check before Android gets the file. */
object ApkCheck {
    /** The reason not to install [file], or null. [installed] is the copy on the phone now. */
    fun problem(name: String, file: ApkFacts?, installed: ApkFacts?, expected: Expected): String? = when {
        file == null || file.signers.isEmpty() -> Downloader.DAMAGED
        expected.id != null && file.id != expected.id -> Downloader.DAMAGED
        expected.version != null && file.version != expected.version -> Downloader.DAMAGED
        expected.signer != null && expected.signer !in file.signers -> if (expected.version == null) CHANGED_KEY else Downloader.DAMAGED
        installed != null && installed.signers != file.signers -> "Remove the installed $name first. Its data will be lost."
        installed != null && installed.version > file.version -> "A newer version of $name is already installed."
        else -> null
    }

    /** What is known before the download. Everything, for a signed list. Only the key of the last version, for GitHub. */
    class Expected(val id: String?, val version: Long?, val signer: String?)

    const val CHANGED_KEY = "This update comes from someone else, so it was not installed."
}
