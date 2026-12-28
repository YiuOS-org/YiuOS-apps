@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
package org.yiuos.music

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.view.KeyEvent
import androidx.compose.runtime.snapshotFlow
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.BitmapLoader
import androidx.media3.session.CommandButton
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaButtonReceiver
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** The notice, the lock screen and the buttons of earphones. */
class MusicService : MediaSessionService() {
    private val app get() = application as MusicApp; private val model get() = app.model; private var session: MediaSession? = null; private var look: Job? = null; private val hand = Handler(Looper.getMainLooper()); private var presses = 0
    private val like = SessionCommand("like", Bundle.EMPTY); private val pressed = Runnable { val n = presses; presses = 0; model.press(n) }

    override fun onCreate() {
        super.onCreate(); setMediaNotificationProvider(DefaultMediaNotificationProvider(this).apply { setSmallIcon(R.drawable.notification) })
        val made = MediaSession.Builder(this, Keys(app.deck.exo)).setCallback(Calls()).setBitmapLoader(Covers()).setSessionActivity(PendingIntent.getActivity(this, 0, Intent(this, MusicActivity::class.java).putExtra("open", "player").addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)).build(); session = made; addSession(made)
        look = app.scope.launch { snapshotFlow { model.liked }.collect { on -> made.setMediaButtonPreferences(listOf(CommandButton.Builder(if (on) CommandButton.ICON_HEART_FILLED else CommandButton.ICON_HEART_UNFILLED).setDisplayName(if (on) "Not a favourite any more" else "Favourite").setSessionCommand(like).build())) } }
        if (!model.ready) model.load()
    }
    override fun onGetSession(controller: MediaSession.ControllerInfo) = session
    override fun onDestroy() { hand.removeCallbacks(pressed); look?.cancel(); session?.release(); session = null; super.onDestroy() }

    /** Next and before know the order of Music. */
    private inner class Keys(exo: Player) : ForwardingPlayer(exo) { override fun seekToNext() = model.next(); override fun seekToNextMediaItem() = model.next(); override fun seekToPrevious() = model.before(); override fun seekToPreviousMediaItem() = model.goBack(); override fun seekTo(to: Long) = model.seek(to); override fun play() = app.deck.play() }
    private inner class Calls : MediaSession.Callback {
        override fun onConnect(session: MediaSession, by: MediaSession.ControllerInfo): MediaSession.ConnectionResult = MediaSession.ConnectionResult.AcceptedResultBuilder(session).setAvailableSessionCommands(MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS.buildUpon().add(like).build()).build()
        override fun onCustomCommand(session: MediaSession, by: MediaSession.ControllerInfo, command: SessionCommand, args: Bundle): ListenableFuture<SessionResult> { if (command.customAction == "like") model.now?.let(model::like); return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS)) }
        /** One, two or three presses. */
        override fun onMediaButtonEvent(session: MediaSession, by: MediaSession.ControllerInfo, intent: Intent): Boolean { val key = @Suppress("DEPRECATION") intent.getParcelableExtra<KeyEvent>(Intent.EXTRA_KEY_EVENT) ?: return false; if (key.keyCode != KeyEvent.KEYCODE_HEADSETHOOK && key.keyCode != KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE || model.now == null) return false; if (key.action == KeyEvent.ACTION_DOWN && key.repeatCount == 0) { presses++; hand.removeCallbacks(pressed); if (presses >= 3) pressed.run() else hand.postDelayed(pressed, 420) }; return true }
        /** Earphones or the phone ask for the last song after Music was closed. */
        override fun onPlaybackResumption(session: MediaSession, by: MediaSession.ControllerInfo, play: Boolean): ListenableFuture<MediaSession.MediaItemsWithStartPosition> { val later = SettableFuture.create<MediaSession.MediaItemsWithStartPosition>(); app.scope.launch { snapshotFlow { model.ready }.first { it }; if (model.now == null) model.flip(); val exo = app.deck.exo; val n = exo.mediaItemCount; if (n == 0) later.setException(IllegalStateException("nothing was played")) else later.set(MediaSession.MediaItemsWithStartPosition(List(n) { exo.getMediaItemAt(it) }, exo.currentMediaItemIndex, exo.currentPosition)) }; return later }
        override fun onAddMediaItems(session: MediaSession, by: MediaSession.ControllerInfo, items: MutableList<MediaItem>): ListenableFuture<MutableList<MediaItem>> = Futures.immediateFuture(items.filter { it.localConfiguration != null }.toMutableList())
    }
    /** For songs without a cover, so that the one before does not stay. */
    private val plain by lazy { val made = Bitmap.createBitmap(320, 320, Bitmap.Config.ARGB_8888); val on = android.graphics.Canvas(made); on.drawColor(0xFFB53E0C.toInt()); getDrawable(R.drawable.notification)?.apply { setBounds(90, 90, 230, 230); draw(on) }; made }
    private inner class Covers : BitmapLoader {
        override fun supportsMimeType(kind: String) = kind.startsWith("image/")
        override fun decodeBitmap(data: ByteArray): ListenableFuture<Bitmap> = BitmapFactory.decodeByteArray(data, 0, data.size)?.let { Futures.immediateFuture(it) } ?: Futures.immediateFailedFuture(IllegalArgumentException())
        override fun loadBitmap(link: Uri): ListenableFuture<Bitmap> { val later = SettableFuture.create<Bitmap>(); app.scope.launch { val key = Uri.decode(link.encodedSchemeSpecificPart.substringBefore('?')); val song = (listOfNotNull(model.now) + model.songs).firstOrNull { it.key == key }; later.set(song?.let { app.shelf.picture(it, true) } ?: plain) }; return later }
    }
}

/** The button of earphones when Music is closed. Android ends an app that starts and then has nothing to play. */
class Buttons : MediaButtonReceiver() {
    override fun shouldStartForegroundService(context: Context, intent: Intent) = canPlay(context)
}
/** Music may read songs, and there is at least one. */
fun canPlay(context: Context): Boolean = try { context.contentResolver.query(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, arrayOf("_id"), "is_music != 0", null, null)?.use { it.count > 0 } == true } catch (_: SecurityException) { false }
