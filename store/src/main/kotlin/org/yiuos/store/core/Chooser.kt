package org.yiuos.store.core

class Phone(val sdk: Int, val abis: List<String>)

object Chooser {
    /** The newest version that works on this phone, or null.
     *
     * Android only accepts an update with the same key, so [installedSigner] limits the choice. */
    fun best(app: App, phone: Phone, installedSigner: String? = null): Version? {
        val working = app.versions.filter { !it.beta && fits(it, phone) && it.signers.size == 1 }
        val signer = installedSigner ?: app.preferredSigner ?: working.firstOrNull()?.signers?.first()
        val same = working.filter { signer in it.signers }
        val code = same.firstOrNull()?.code ?: return null
        // The same version can come as one file for each kind of processor: take the best kind.
        return same.filter { it.code == code }.minBy { v ->
            phone.abis.indexOfFirst(v.abis::contains).let { if (it < 0) phone.abis.size else it }
        }
    }

    fun fits(version: Version, phone: Phone) = phone.sdk in version.minSdk..version.maxSdk &&
        (version.abis.isEmpty() || version.abis.any(phone.abis::contains))
}
