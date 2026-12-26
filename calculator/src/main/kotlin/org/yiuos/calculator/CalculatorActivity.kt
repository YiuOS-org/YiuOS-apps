package org.yiuos.calculator

import android.app.Application
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import org.yiuos.shared.YiuTheme
import java.io.File

class CalculatorApp : Application() {
    val model by lazy { CalculatorModel(File(filesDir, "calculator.json"), MainScope(), Dispatchers.IO.limitedParallelism(1)) }
}

class CalculatorActivity : ComponentActivity(), Outside {
    private val model get() = (application as CalculatorApp).model
    private val clips get() = getSystemService(ClipboardManager::class.java)
    /** When the thing was copied that is pasted already, or that the Calculator copied itself. */
    private var used = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        used = savedInstanceState?.getLong("used") ?: 0
        setContent { YiuTheme { CalculatorScreens(model, this) } }
    }

    override fun onSaveInstanceState(outState: Bundle) { super.onSaveInstanceState(outState); outState.putLong("used", used) }
    override fun onWindowFocusChanged(hasFocus: Boolean) { super.onWindowFocusChanged(hasFocus); if (hasFocus) model.looked() }
    override fun onStop() { super.onStop(); model.settle(); model.save() }

    /** Looks only at what kind of thing it is and when it was copied. Its words are read in [paste]. */
    override fun copied(): Boolean {
        val about = clips.primaryClipDescription ?: return false
        return about.hasMimeType("text/*") && about.timestamp != used && System.currentTimeMillis() - about.timestamp < 10 * 60_000
    }
    override fun paste(): String? {
        used = clips.primaryClipDescription?.timestamp ?: 0
        return clips.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this)?.toString()
    }
    override fun copy(text: String) {
        clips.setPrimaryClip(ClipData(ClipDescription("Result", arrayOf(ClipDescription.MIMETYPE_TEXT_PLAIN)), ClipData.Item(text)))
        used = clips.primaryClipDescription?.timestamp ?: 0
        // Newer phones show by themselves that something was copied.
        if (Build.VERSION.SDK_INT < 33) say("Copied")
    }
    override fun toNotes(text: String) {
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
        try { startActivity(Intent(send).setPackage("org.yiuos.notes")) } catch (_: ActivityNotFoundException) { startActivity(Intent.createChooser(send, null)) }
    }
    override fun say(text: String) = Toast.makeText(this, text, Toast.LENGTH_SHORT).show()
}
