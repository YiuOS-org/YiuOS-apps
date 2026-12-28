@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
package org.yiuos.music

import android.content.Context
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.audiofx.Equalizer
import android.media.audiofx.LoudnessEnhancer
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import java.nio.ByteBuffer

/** Plays with what the phone has. */
class PhoneDeck(private val context: Context) : Deck {
    private val audio = context.getSystemService(AudioManager::class.java); private val one = OneSound(); private val session = audio.generateAudioSessionId()
    val exo: ExoPlayer = ExoPlayer.Builder(context, object : DefaultRenderersFactory(context) { override fun buildAudioSink(context: Context, float: Boolean, params: Boolean): AudioSink = DefaultAudioSink.Builder(context).setAudioProcessors(arrayOf<AudioProcessor>(one)).build() })
        .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), true).setHandleAudioBecomingNoisy(true).setWakeMode(C.WAKE_MODE_LOCAL).build().apply { audioSessionId = session }
    override var listener: DeckListener? = null; private var told = false; private var part = 1f; private var gain = 0f; private var options = Options(); private var tuned: Equalizer? = null; private var louder: LoudnessEnhancer? = null; private var cameOut = false; private var quiet = false
    override val at get() = exo.currentPosition; override val on get() = exo.playWhenReady && exo.playbackState != Player.STATE_ENDED && exo.playbackSuppressionReason == Player.PLAYBACK_SUPPRESSION_REASON_NONE
    init {
        exo.addListener(object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) { if (quiet) return; if (on != told) { told = on; listener?.playing(on) } }
            override fun onPlayWhenReadyChanged(yes: Boolean, reason: Int) { cameOut = !yes && reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY }
            override fun onMediaItemTransition(item: MediaItem?, reason: Int) { if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO || reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT) listener?.moved(exo.currentMediaItemIndex) }
            override fun onPlaybackStateChanged(state: Int) { if (state == Player.STATE_ENDED && exo.mediaItemCount > 0) { exo.playWhenReady = false; listener?.ended() } }
            override fun onPlayerError(error: PlaybackException) { listener?.failed() }
        })
        audio.registerAudioDeviceCallback(object : AudioDeviceCallback() { override fun onAudioDevicesAdded(added: Array<AudioDeviceInfo>) { if (options.goIn && cameOut && added.any { it.isSink && it.type in EARS }) { cameOut = false; play() } } }, Handler(Looper.getMainLooper()))
    }
    private fun item(s: Song) = MediaItem.Builder().setMediaId(s.key).setUri(s.link).setMediaMetadata(MediaMetadata.Builder().setTitle(s.name).setArtist(s.artist).setAlbumTitle(s.album.ifEmpty { null }).setArtworkUri(Uri.parse("cover:${Uri.encode(s.key)}?${Uri.encode(s.picture.orEmpty())}")).setIsPlayable(true).setIsBrowsable(false).build()).build()
    override fun load(songs: List<Song>, at: Int, from: Long, play: Boolean) { exo.setMediaItems(songs.map(::item), at, from); if (songs.isEmpty()) { exo.stop(); return }; exo.prepare(); exo.playWhenReady = play }
    override fun change(songs: List<Song>, at: Int) { val now = exo.currentMediaItemIndex; val new = songs.map(::item); if (now + 1 < exo.mediaItemCount) exo.removeMediaItems(now + 1, exo.mediaItemCount); if (now > 0) exo.removeMediaItems(0, now); if (exo.currentMediaItem?.mediaMetadata != new[at].mediaMetadata) exo.replaceMediaItem(0, new[at]); exo.addMediaItems(0, new.take(at)); exo.addMediaItems(new.drop(at + 1)) }
    override fun play() { cameOut = false; ready(); exo.playWhenReady = true }
    private fun ready() { if (exo.playbackState == Player.STATE_IDLE) exo.prepare() else if (exo.playbackState == Player.STATE_ENDED) exo.seekTo(exo.currentMediaItemIndex, 0) }
    override fun pause() { exo.playWhenReady = false }
    override fun seek(to: Long) { exo.seekTo(to); ready() }
    override fun go(place: Int, from: Long) { if (place in 0 until exo.mediaItemCount) { exo.seekTo(place, from); if (exo.playbackState == Player.STATE_IDLE) exo.prepare() } }
    override fun speed(times: Float) { exo.playbackParameters = PlaybackParameters(times) }
    override fun repeat(how: Repeat) { exo.repeatMode = when (how) { Repeat.Off -> Player.REPEAT_MODE_OFF; Repeat.All -> Player.REPEAT_MODE_ALL; Repeat.One -> Player.REPEAT_MODE_ONE } }
    override fun stopAfterThis(yes: Boolean) { exo.pauseAtEndOfMediaItems = yes }
    override fun volume(part: Float) { if (part != this.part) { this.part = part; level() } }
    override fun gain(db: Float) { if (db == gain) return; gain = db; level(); try { if (db > .5f || louder != null) { val l = louder ?: LoudnessEnhancer(session).also { louder = it }; l.setTargetGain((maxOf(0f, db) * 100).toInt()); l.enabled = db > .5f } } catch (_: RuntimeException) { louder = null } }
    private fun level() { exo.volume = part * Loud.level(minOf(0f, gain)) }
    override fun sound(options: Options) { this.options = options; one.on = options.mono; exo.setHandleAudioBecomingNoisy(options.stopOut)
        try { val flat = options.bands.all { it == 0 }; if (flat) { tuned?.enabled = false; return }; val e = tuned ?: Equalizer(0, session).also { tuned = it }; val n = e.numberOfBands.toInt(); val r = e.bandLevelRange; Sound.spread(options.bands.toIntArray(), List(n) { e.getCenterFreq(it.toShort()) / 1000 }, r[0]..r[1]).forEachIndexed { i, v -> e.setBandLevel(i.toShort(), v.toShort()) }; e.enabled = true } catch (_: RuntimeException) { tuned = null } }
    private companion object { val EARS = setOf(AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_USB_HEADSET, 26 /* Bluetooth LE */) }
}

/** The same sound in both ears. */
class OneSound : BaseAudioProcessor() {
    @Volatile var on = false
    override fun onConfigure(format: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat = if (format.encoding == C.ENCODING_PCM_16BIT && format.channelCount == 2) format else AudioProcessor.AudioFormat.NOT_SET
    override fun queueInput(input: ByteBuffer) { val n = input.remaining(); if (n == 0) return; val out = replaceOutputBuffer(n); if (on) while (input.remaining() >= 4) { val v = ((input.short + input.short) / 2).toShort(); out.putShort(v); out.putShort(v) } else out.put(input); out.flip() }
}
