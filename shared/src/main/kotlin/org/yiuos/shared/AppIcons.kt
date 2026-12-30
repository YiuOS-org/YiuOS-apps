package org.yiuos.shared

/** YiuOS icons for the usual apps of Android, LineageOS and YiuOS. Other apps keep their own icon. */
enum class AppIcons(val picture: Int, vararg val packages: String) {
    Phone(R.drawable.icon_phone, "org.yiuos.phone", "com.android.dialer"),
    Contacts(R.drawable.icon_contacts, "org.yiuos.contacts", "com.android.contacts"),
    Documents(R.drawable.icon_documents, "org.yiuos.documents"),
    Messages(R.drawable.icon_messages, "org.yiuos.messages", "com.android.messaging", "com.android.mms"),
    Browser(R.drawable.icon_browser, "org.yiuos.browser", "org.lineageos.jelly", "com.android.browser"),
    Camera(R.drawable.icon_camera, "org.yiuos.camera", "com.android.camera2", "com.android.camera", "org.lineageos.snap", "org.lineageos.aperture"),
    Gallery(R.drawable.icon_gallery, "org.yiuos.gallery", "com.android.gallery3d", "org.lineageos.gallery3d", "org.lineageos.glimpse"),
    Files(R.drawable.icon_files, "org.yiuos.files", "com.android.documentsui"),
    Store(R.drawable.icon_store, "org.yiuos.store"),
    Themes(R.drawable.icon_themes, "org.lineageos.customization", "com.android.wallpaper"),
    Settings(R.drawable.icon_settings, "com.android.settings"),
    Calendar(R.drawable.icon_calendar, "org.yiuos.calendar", "com.android.calendar", "org.lineageos.etar"),
    Notes(R.drawable.icon_notes, "org.yiuos.notes"),
    Music(R.drawable.icon_music, "org.yiuos.music", "com.android.music", "org.lineageos.eleven", "org.lineageos.twelve"),
    Calculator(R.drawable.icon_calculator, "org.yiuos.calculator", "com.android.calculator2"),
    Clock(R.drawable.icon_clock, "org.yiuos.clock", "com.android.deskclock"),
    Recorder(R.drawable.icon_recorder, "org.yiuos.recorder", "org.lineageos.recorder", "com.android.soundrecorder"),
    Weather(R.drawable.icon_weather, "org.yiuos.weather");

    companion object {
        private val all = entries.flatMap { icon -> icon.packages.map { it to icon } }.toMap()
        fun forPackage(name: String): AppIcons? = all[name]
    }
}
