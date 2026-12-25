package org.yiuos.store

import android.content.ClipData
import android.content.ClipboardManager
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import org.yiuos.shared.YiuTheme

class StoreActivity : ComponentActivity() {
    private val asked = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) asked.value = intent.getStringExtra("screen")
        val app = application as StoreApp
        val outside = object : Outside {
            override fun open(id: String) { app.platform.open(id) }
            override fun browse(link: String) {
                try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link))) } catch (_: ActivityNotFoundException) { }
            }
            override fun copy(text: String) =
                getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Code", text))
            override fun planDaily(on: Boolean) = DailyCheck.plan(app, on)
        }
        setContent {
            YiuTheme {
                CompositionLocalProvider(LocalPictures provides app.pictures) {
                    StoreScreens(app.store, app.scope, outside, asked)
                }
                LaunchedEffect(Unit) {
                    app.store.show()
                    app.store.lookIfOld()
                }
            }
        }
        if (Build.VERSION.SDK_INT >= 33 && savedInstanceState == null && app.settings.automatic && !app.platform.silent) {
            requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 0)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        asked.value = intent.getStringExtra("screen")
    }

    override fun onResume() {
        super.onResume()
        // The person may have removed an app in the meantime.
        val app = application as StoreApp
        app.platform.cameBack()
        app.scope.launchShow(app.store)
    }
}
