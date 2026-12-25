package org.yiuos.store

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.net.ConnectivityManager
import android.os.Build
import android.net.Uri
import android.provider.Settings
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.yiuos.store.core.ApkFacts
import org.yiuos.store.core.Phone
import org.yiuos.store.core.sha256
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/** What the Store needs from Android. Tests use their own. */
interface Platform {
    val phone: Phone
    /** Whether apps can be updated while nobody is looking. */
    val silent: Boolean
    fun installed(id: String): ApkFacts?
    fun versionName(id: String): String
    fun inspect(file: File): ApkFacts?
    fun canOpen(id: String): Boolean
    fun paysForData(): Boolean
    /** Null when it worked, else the reason in plain words. An empty reason means the person said no. */
    suspend fun install(name: String, id: String, file: File): String?
    suspend fun remove(id: String): String?
}

class AndroidPlatform(private val context: Context) : Platform {
    private val packages = context.packageManager
    override val phone = Phone(Build.VERSION.SDK_INT, Build.SUPPORTED_ABIS.toList())
    private val trusted get() = context.checkSelfPermission(android.Manifest.permission.INSTALL_PACKAGES) == PackageManager.PERMISSION_GRANTED
    override val silent get() = trusted || Build.VERSION.SDK_INT >= 31 && packages.canRequestPackageInstalls()

    /** The person came back to the Store, for example from Android's settings. */
    private val back = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    fun cameBack() { back.tryEmit(Unit) }

    private val flags = PackageManager.GET_SIGNING_CERTIFICATES or PackageManager.GET_PERMISSIONS

    override fun installed(id: String) = info(id)?.facts()
    override fun versionName(id: String) = info(id)?.versionName.orEmpty()
    private fun info(id: String): PackageInfo? = try { packages.getPackageInfo(id, flags) } catch (_: PackageManager.NameNotFoundException) { null }

    // Android 10 reads the signature of a file only when it is also asked in the old way.
    @Suppress("DEPRECATION")
    override fun inspect(file: File) = packages.getPackageArchiveInfo(file.path, flags or PackageManager.GET_SIGNATURES)?.facts()

    private fun PackageInfo.facts() = ApkFacts(
        packageName, longVersionCode,
        signingInfo?.apkContentsSigners.orEmpty().map { sha256(it.toByteArray()) }.toSet(),
        requestedPermissions.orEmpty().toSet(),
    )

    override fun canOpen(id: String) = packages.getLaunchIntentForPackage(id) != null
    fun open(id: String) = packages.getLaunchIntentForPackage(id)?.let { context.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    fun icon(id: String): Drawable? = try { packages.getApplicationIcon(id) } catch (_: PackageManager.NameNotFoundException) { null }

    override fun paysForData() = context.getSystemService(ConnectivityManager::class.java).isActiveNetworkMetered

    override suspend fun install(name: String, id: String, file: File): String? {
        if (!trusted && !packages.canRequestPackageInstalls()) {
            // Android would ask this too, but then never says when the person leaves without an answer.
            context.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.fromParts("package", context.packageName, null)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            back.first()
            if (!packages.canRequestPackageInstalls()) return "Android must allow the Store to install apps. Tap Get to try again."
        }
        val installer = packages.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(id)
            setSize(file.length())
            setInstallReason(PackageManager.INSTALL_REASON_USER)
            if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        val number = installer.createSession(params)
        val answer = InstallAnswers.expect(number)
        try {
            installer.openSession(number).use { session ->
                session.openWrite("app", 0, file.length()).use { out ->
                    file.inputStream().use { it.copyTo(out) }
                    session.fsync(out)
                }
                session.commit(answers(number))
            }
        } catch (e: java.io.IOException) {
            runCatching { installer.abandonSession(number) }
            return "$name could not be installed. Check that there is enough space."
        }
        val said = coroutineScope {
            val tired = launch {
                back.first()
                delay(5 * 60_000L)
                // Android's question was left open and is gone. This ends the wait.
                runCatching { installer.abandonSession(number) }
                answer.complete("")
            }
            answer.await().also { tired.cancel() }
        }
        return said?.let { it.ifEmpty { null }?.let { reason -> explain(name, reason) } ?: "" }
    }

    override suspend fun remove(id: String): String? {
        val number = id.hashCode()
        val answer = InstallAnswers.expect(number)
        packages.packageInstaller.uninstall(id, answers(number))
        return answer.await()
    }

    private fun answers(number: Int) = PendingIntent.getBroadcast(
        context, number, Intent(context, InstallAnswers::class.java).putExtra(InstallAnswers.NUMBER, number),
        // Android adds the result, so it must be able to change this one.
        PendingIntent.FLAG_UPDATE_CURRENT or if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0,
    ).intentSender

    private fun explain(name: String, status: String) = when (status.toInt()) {
        PackageInstaller.STATUS_FAILURE_STORAGE -> "$name needs more space."
        PackageInstaller.STATUS_FAILURE_CONFLICT -> "Remove the installed $name first. Its data will be lost."
        PackageInstaller.STATUS_FAILURE_INCOMPATIBLE -> "$name does not work on this phone."
        PackageInstaller.STATUS_FAILURE_BLOCKED -> "This phone does not allow installing $name."
        else -> "Android could not install $name."
    }
}

/** Hears from Android how an installation went. */
class InstallAnswers : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val number = intent.getIntExtra(NUMBER, 0)
        when (val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION")
                val question = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return
                context.startActivity(question.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            PackageInstaller.STATUS_SUCCESS -> waiting.remove(number)?.complete(null)
            PackageInstaller.STATUS_FAILURE_ABORTED -> waiting.remove(number)?.complete("")
            else -> waiting.remove(number)?.complete("$status")
        }
    }

    companion object {
        const val NUMBER = "number"
        private val waiting = ConcurrentHashMap<Int, CompletableDeferred<String?>>()
        fun expect(number: Int) = CompletableDeferred<String?>().also { new -> waiting.put(number, new)?.complete("") }
    }
}
