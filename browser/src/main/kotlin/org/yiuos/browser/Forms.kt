package org.yiuos.browser

import org.mozilla.geckoview.Autocomplete
import org.mozilla.geckoview.GeckoResult

/** What the engine may know of the vault: names, and dots instead of passwords. */
class Forms(private val vault: () -> Vault) : Autocomplete.StorageDelegate {
    override fun onLoginFetch(owner: String): GeckoResult<Array<Autocomplete.LoginEntry>>? = GeckoResult.fromValue(vault().of(owner).map { entry(it, Vault.DOTS) }.toTypedArray())
    override fun onLoginFetch(): GeckoResult<Array<Autocomplete.LoginEntry>>? = GeckoResult.fromValue(emptyArray())
    /** Only for a password that Browser made: the others are saved where the person is asked. */
    override fun onLoginSave(e: Autocomplete.LoginEntry) { if (e.password != Vault.DOTS && vault().offer) vault().save(e.origin, e.username, e.password) }
    override fun onAddressFetch(): GeckoResult<Array<Autocomplete.Address>>? = GeckoResult.fromValue(listOfNotNull(vault().person).map(::address).toTypedArray())
    companion object {
        fun entry(e: Entry, word: String): Autocomplete.LoginEntry = Autocomplete.LoginEntry.Builder().guid(e.id).origin(e.site).formActionOrigin(e.site).username(e.name).password(word).build()
        fun address(p: Person): Autocomplete.Address { val first = p.name.substringBeforeLast(' ', ""); return Autocomplete.Address.Builder().guid("me").name(p.name).givenName(first).additionalName("").familyName(p.name.substringAfterLast(' ')).organization("").streetAddress(p.street).addressLevel1("").addressLevel2(p.city).addressLevel3("").postalCode(p.postal).country(p.code).tel(p.phone.filter { it.isDigit() || it == '+' }).email(p.mail).build() }
    }
}
