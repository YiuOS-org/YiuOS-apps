package org.yiuos.camera

import android.app.Application
import android.content.Context
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import kotlinx.coroutines.MainScope

class CameraApp : Application() {
    val scope = MainScope(); val keep by lazy { PhoneKeep(this) }; private val eye by lazy { PhoneEye(this, keep) }; private val notes by lazy { getSharedPreferences("camera", Context.MODE_PRIVATE) }
    val model by lazy { val person = Person(assets); CameraModel(scope, filesDir, eye, keep, { notes.getString("options", "").orEmpty() }, { notes.edit().putString("options", it).apply() }, person::find).also { it.phone = Settings.Global.getString(contentResolver, Settings.Global.DEVICE_NAME)?.takeIf(String::isNotBlank) ?: Build.MODEL } }
    /** Which of the windows has the camera. */ var holder: CameraActivity? = null
    fun say(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()
}
