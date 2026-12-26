package org.yiuos.store.core

/** A signed app list. [fingerprint] is the SHA-256 of the key that must have signed it. */
class Source(val id: String, val name: String, val address: String, val fingerprint: String)

object Sources {
    const val MAKER = "maker"
    const val FDROID = "fdroid"
    const val IZZY = "izzy"
    const val GITHUB = "github"

    val fdroid = Source(
        FDROID, "F-Droid", "https://f-droid.org/repo",
        "43238d512c1e5eb2d6569f4a3afbf5523418b82e0a3ed1552770abb9a9c9ccab",
    )
    val izzy = Source(
        IZZY, "IzzyOnDroid", "https://apt.izzysoft.de/fdroid/repo",
        "3bf0d6abfeae2f401707b6d966be743bf0eee49c2561b9ba39073711f628937a",
    )

    /** The developer's list, once its key exists. In order: the first source that has an app wins. */
    fun all(makerFingerprint: String): List<Source> = listOfNotNull(
        Source(MAKER, "The developer of YiuOS", "https://yiuos-org.github.io/YiuOS-Store/fdroid/repo", makerFingerprint)
            .takeIf { Regex("[0-9a-f]{64}").matches(makerFingerprint) },
        fdroid, izzy,
    )
}
