package com.moemoesecretary.overlay

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import com.moemoesecretary.core.Quote
import com.moemoesecretary.core.ShipData
import com.moemoesecretary.data.AssetSource
import com.moemoesecretary.data.ScraperError
import com.moemoesecretary.data.ShipCache
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Phát giọng nói của một câu thoại. Tải file về cache nếu chưa có (tra URL thật qua API, tải ở luồng nền), rồi phát bằng
 * MediaPlayer. Mỗi lần phát có một token: câu mới thay thế câu cũ; kết quả của câu cũ bị bỏ.
 */
internal class VoicePlayer(
    private val context: Context,
    private val scope: CoroutineScope,
    private val cache: ShipCache,
    private val source: AssetSource,
    private val onStarted: (token: Long, durationSeconds: Double?) -> Unit,
) {
    private var job: Job? = null
    private var player: MediaPlayer? = null
    private var focus: AudioFocusRequest? = null
    private val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    fun play(ship: ShipData, quote: Quote, token: Long, volume: Int) {
        stop()
        val url = quote.audioUrl
        if (url.isNullOrEmpty() || volume <= 0) { onStarted(token, null); return }
        job = scope.launch {
            val file = withContext(Dispatchers.IO) { ensureFile(ship, url) }
            if (file == null) { onStarted(token, null); return@launch }
            start(file, token, volume)
        }
    }

    private fun ensureFile(ship: ShipData, url: String): File? {
        val dest = cache.audioPath(ship, url)
        if (cache.audioReady(ship, url)) return dest
        return try {
            val real = source.resolveAudioUrls(listOf(url))[url] ?: return null
            source.download(real, dest)
            dest
        } catch (e: ScraperError) {
            null // mất mạng / Wiki từ chối: lần sau sẽ thử lại
        }
    }

    private fun start(file: File, token: Long, volume: Int) {
        val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(attributes())
            .build()
        audio.requestAudioFocus(request)
        focus = request
        val v = volume.coerceIn(0, 100) / 100f
        var reported = false
        val mp = MediaPlayer()
        player = mp
        try {
            mp.setAudioAttributes(attributes())
            mp.setDataSource(file.path)
            mp.setVolume(v, v)
            mp.setOnPreparedListener {
                it.start()
                reported = true
                onStarted(token, it.duration / 1000.0)
            }
            mp.setOnCompletionListener { release() }
            mp.setOnErrorListener { _, _, _ ->
                if (!reported) { reported = true; onStarted(token, null) }
                release()
                true
            }
            mp.prepareAsync()
        } catch (e: Exception) {
            release()
            onStarted(token, null)
        }
    }

    private fun attributes(): AudioAttributes =
        AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()

    private fun release() {
        player?.let { runCatching { it.release() } }
        player = null
        focus?.let { audio.abandonAudioFocusRequest(it) }
        focus = null
    }

    /** Dừng ngay (câu mới, thoát). */
    fun stop() {
        job?.cancel()
        job = null
        release()
    }
}
