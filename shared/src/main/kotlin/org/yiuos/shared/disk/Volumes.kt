package org.yiuos.shared.disk

import android.app.usage.StorageStatsManager
import android.content.Context
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.os.storage.StorageManager
import java.io.IOException

/** The storage of the phone, memory cards and sticks. */
fun phonePlaces(context: Context): List<Place> {
    @Suppress("DEPRECATION") val main = Environment.getExternalStorageDirectory().path
    val stats = context.getSystemService(StorageStatsManager::class.java); val storage = context.getSystemService(StorageManager::class.java)
    return storage.storageVolumes.mapNotNull { volume ->
        if (volume.state != Environment.MEDIA_MOUNTED && volume.state != Environment.MEDIA_MOUNTED_READ_ONLY) return@mapNotNull null
        if (volume.isPrimary) Place("This phone", main, try { stats.getFreeBytes(StorageManager.UUID_DEFAULT) } catch (_: IOException) { StatFs(main).availableBytes }, try { stats.getTotalBytes(StorageManager.UUID_DEFAULT) } catch (_: IOException) { StatFs(main).totalBytes }, true)
        else { val root = (if (Build.VERSION.SDK_INT >= 30) volume.directory?.path else null) ?: "/storage/${volume.uuid ?: return@mapNotNull null}"; val size = try { StatFs(root) } catch (_: IllegalArgumentException) { null }; Place(if (volume.getDescription(context).contains("USB", true)) "USB stick" else "Memory card", root, size?.availableBytes ?: 0, size?.totalBytes ?: 0, false) }
    }.sortedByDescending { it.main }
}
