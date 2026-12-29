package org.yiuos.browser

import android.content.ContentResolver
import android.net.Uri
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.io.IOException

/** Files that a person gives to a page. */
@RunWith(RobolectricTestRunner::class) @Config(application = android.app.Application::class)
class LentTest {
    @get:Rule val box = TemporaryFolder(); private val files: ContentResolver = RuntimeEnvironment.getApplication().contentResolver; private val lent by lazy { Lent(files, File(box.root, "lent")) }
    private fun has(link: String, text: String) = Uri.parse(link).also { shadowOf(files).registerInputStream(it, text.byteInputStream()) }

    @Test fun givesThePageItsOwnCopy() { val all = lent.take(listOf(has("content://docs/1/plan.txt", "one"), has("content://docs/2/plan.txt", "two")), false); assertEquals(listOf("file", "file"), all.map { it.scheme }); assertEquals(listOf("one", "two"), all.map { File(it.path!!).readText() }); assertEquals(listOf("plan.txt", "plan.txt"), all.map { it.lastPathSegment }) }
    @Test fun leavesOutWhatCannotBeRead() { val bad = Uri.parse("content://docs/3/x"); shadowOf(files).registerInputStreamSupplier(bad) { throw IOException("gone") }; assertEquals(1, lent.take(listOf(bad, has("content://docs/4/y", "y")), false).size) }
    @Test fun forgetsPrivateOnesAlone() { val open = File(lent.take(listOf(has("content://docs/5/a", "a")), false)[0].path!!); val secret = File(lent.take(listOf(has("content://docs/6/b", "b")), true)[0].path!!); lent.forget(true); assertEquals("a", open.readText()); assertFalse(secret.exists()); lent.forget(false); assertFalse(open.exists()) }
}
