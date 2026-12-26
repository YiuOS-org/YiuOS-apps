package org.yiuos.messages

import android.app.RemoteInput
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.IBinder
import android.provider.Telephony
import android.telephony.SmsManager
import android.telephony.SubscriptionManager
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private fun Intent.sub() = getIntExtra(SubscriptionManager.EXTRA_SUBSCRIPTION_INDEX, getIntExtra("subscription", -1))
/** Works on until everything is done, so Android does not stop us in the middle. */
private fun BroadcastReceiver.work(context: Context, run: suspend MessagesApp.() -> Unit) { val app = context.applicationContext as MessagesApp; val wait = goAsync(); app.scope.launch { try { app.run() } finally { wait?.finish() } } }

/** Android gives a text to the app for messages, and only to it. */
class TextCame : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_DELIVER_ACTION) return
        val parts = try { Telephony.Sms.Intents.getMessagesFromIntent(intent)?.filterNotNull().orEmpty() } catch (_: RuntimeException) { emptyList() }; val first = parts.firstOrNull() ?: return
        val text = parts.joinToString("") { it.displayMessageBody.orEmpty() }.replace('\u000C', '\n'); val number = first.displayOriginatingAddress.orEmpty().ifBlank { "Unknown" }; val sub = intent.sub()
        work(context) { textCame(number, text, first.timestampMillis, sub) }
    }
}
class PictureCame : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) { val bytes = intent.getByteArrayExtra("data") ?: return; val sub = intent.sub(); if (intent.action == Telephony.Sms.Intents.WAP_PUSH_DELIVER_ACTION) work(context) { pictureCame(bytes, sub) } }
}
/** What became of a message, buttons in notifications, and the time for later ones. */
class News : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val what = intent.data?.schemeSpecificPart.orEmpty(); val code = resultCode
        work(context) {
            when (intent.action) {
                Tower.SENT -> { withContext(disk) { tower.sent(what, code) }; model.load() }
                Tower.REACHED -> { withContext(disk) { tower.reached(what, intent) }; model.load() }
                Tower.GONE -> { withContext(disk) { tower.gone(what, code, intent.getByteArrayExtra(SmsManager.EXTRA_MMS_DATA)) }; model.load() }
                Tower.FETCHED -> pictureFetched(what, code, intent.getStringExtra("transaction").orEmpty(), intent.getIntExtra("sub", -1))
                MessagesApp.COPY -> { copy(what.substringAfter(' ')); ready(); model.read(what.substringBefore(' ').toLong()) }
                MessagesApp.READ -> { ready(); model.read(what.toLong()) }
                MessagesApp.NAG -> tell(what.toLong())
                MessagesApp.ANSWER -> RemoteInput.getResultsFromIntent(intent)?.getCharSequence(MessagesApp.WORDS)?.toString()?.takeIf { it.isNotBlank() }?.let { answer(what.toLong(), it) }
                MessagesApp.DUE, Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED, Intent.ACTION_TIME_CHANGED -> due()
            }
        }
    }
}
/** Someone declines a call with a message. */
class AnswerService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null
    override fun onStartCommand(intent: Intent?, flags: Int, id: Int): Int {
        val app = application as MessagesApp; val numbers = intent?.data?.schemeSpecificPart.orEmpty().substringBefore('?').split(',', ';').filter { it.isNotBlank() }; val text = intent?.getStringExtra(Intent.EXTRA_TEXT).orEmpty()
        if (numbers.isEmpty() || text.isBlank()) stopSelf(id) else app.scope.launch { app.ready(); app.model.send(numbers, text, sim = intent?.sub()?.takeIf { it >= 0 }?.let(app.tower::slot) ?: 0).join(); stopSelf(id) }
        return START_NOT_STICKY
    }
}
