package com.shieldstream.desktop.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asComposeImageBitmap
import org.bytedeco.ffmpeg.global.avutil
import org.bytedeco.javacv.FFmpegFrameGrabber
import org.bytedeco.javacv.FrameGrabber
import org.jetbrains.skia.Bitmap as SkiaBitmap
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.ImageInfo
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.ShortBuffer
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.locks.LockSupport
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioSystem
import javax.sound.sampled.DataLine
import javax.sound.sampled.SourceDataLine
import kotlin.concurrent.thread
import kotlin.math.roundToInt

private class VideoPacket(
    val pixels: ByteArray,
    val width: Int,
    val height: Int,
    val stride: Int,
    val ptsUs: Long,
)

private class AudioPacket(
    val samples: ShortArray,
    val channels: Int,
    val sampleRate: Int,
    val ptsUs: Long,
)

/**
 * Multi-threaded FFmpeg desktop media player:
 * - Multi-thread video decode (`threads=auto`)
 * - Dedicated decoder thread -> bounded video/audio buffers (absorbs network/decode jitter)
 * - Dedicated audio thread pacing a hardware PCM clock (`audioClockUs`)
 * - Dedicated video render thread using LockSupport.parkNanos + pooled pixel buffers (zero GC)
 * - Isolated `currentFrame` Compose state read inside Draw-only Canvas (zero UI recompositions)
 */
@Stable
class DesktopVideoPlayerState {
    var currentFrame by mutableStateOf<ImageBitmap?>(null)
        private set
    var isPlaying by mutableStateOf(false)
        private set
    var isLoading by mutableStateOf(false)
        private set
    var isCompleted by mutableStateOf(false)
        private set
    var errorMessage by mutableStateOf<String?>(null)
        private set
    var durationMs by mutableLongStateOf(0L)
        private set
    var positionMs by mutableLongStateOf(0L)
        private set
    var videoWidth by mutableIntStateOf(0)
        private set
    var videoHeight by mutableIntStateOf(0)
        private set

    var volume by mutableFloatStateOf(0.85f)
    var playbackSpeed by mutableFloatStateOf(1.0f)

    private val disposed = AtomicBoolean(false)
    private val stopped = AtomicBoolean(true)
    private val paused = AtomicBoolean(false)
    private val decodeFinished = AtomicBoolean(false)
    private val pendingSeekMs = AtomicLong(-1L)

    // Master media clock updated by audio thread (or render thread if audio-less)
    private val clockLock = Any()
    @Volatile private var clockAnchorMediaUs = 0L
    @Volatile private var clockAnchorWallNs = 0L
    @Volatile private var clockHasAnchor = false

    @Volatile private var decoderThread: Thread? = null
    @Volatile private var audioThread: Thread? = null
    @Volatile private var renderThread: Thread? = null

    fun openUri(rawUrl: String) {
        stop()
        if (rawUrl.isBlank() || disposed.get()) return
        errorMessage = null
        isLoading = true
        isCompleted = false
        isPlaying = true
        paused.set(false)
        stopped.set(false)
        decodeFinished.set(false)
        positionMs = 0L
        durationMs = 0L
        pendingSeekMs.set(-1L)
        clockHasAnchor = false

        val playUrl = DesktopHlsProxy.proxyUrl(rawUrl)
        startSession(playUrl)
    }

    fun play() {
        synchronized(clockLock) {
            clockHasAnchor = false
        }
        paused.set(false)
        isPlaying = true
    }

    fun pause() {
        paused.set(true)
        isPlaying = false
    }

    fun seekToMs(targetMs: Long) {
        val clamped = if (durationMs > 0L) targetMs.coerceIn(0L, durationMs) else targetMs.coerceAtLeast(0L)
        positionMs = clamped
        pendingSeekMs.set(clamped)
    }

    fun clearError() {
        errorMessage = null
    }

    fun stop() {
        stopped.set(true)
        paused.set(false)
        isPlaying = false
        isLoading = false
        currentFrame = null
        listOf(decoderThread, audioThread, renderThread).forEach { t ->
            runCatching { t?.interrupt() }
        }
        listOf(decoderThread, audioThread, renderThread).forEach { t ->
            if (t != null && t !== Thread.currentThread()) {
                runCatching { t.join(800L) }
            }
        }
        decoderThread = null
        audioThread = null
        renderThread = null
    }

    fun dispose() {
        disposed.set(true)
        stop()
    }

    private fun startSession(playUrl: String) {
        val videoQueue = ArrayBlockingQueue<VideoPacket>(18)
        val audioQueue = ArrayBlockingQueue<AudioPacket>(120)
        val pixelPool = ArrayBlockingQueue<ByteArray>(22)

        fun acquirePixelBuffer(size: Int): ByteArray {
            while (true) {
                val polled = pixelPool.poll() ?: return ByteArray(size)
                if (polled.size == size) return polled
            }
        }

        fun releasePixelBuffer(buf: ByteArray) {
            pixelPool.offer(buf)
        }

        fun clearQueues() {
            while (true) {
                val v = videoQueue.poll() ?: break
                releasePixelBuffer(v.pixels)
            }
            audioQueue.clear()
        }

        decoderThread = thread(isDaemon = true, name = "meow-decoder") {
            avutil.av_log_set_level(avutil.AV_LOG_ERROR)
            var grabber: FFmpegFrameGrabber? = null
            try {
                val g = FFmpegFrameGrabber(playUrl).apply {
                    setOption("reconnect", "1")
                    setOption("reconnect_streamed", "1")
                    setOption("reconnect_delay_max", "3")
                    setOption("rw_timeout", "12000000")
                    setOption("probesize", "524288")
                    setOption("analyzeduration", "1000000")
                    setOption("user_agent", "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36")
                    setVideoOption("threads", "auto")
                    setAudioOption("threads", "auto")
                    pixelFormat = avutil.AV_PIX_FMT_BGR0
                    sampleMode = FrameGrabber.SampleMode.SHORT
                    sampleRate = 48000
                    audioChannels = 2
                }
                g.start()
                grabber = g

                val durMs = (g.lengthInTime / 1000L).coerceAtLeast(0L)
                durationMs = durMs
                videoWidth = g.imageWidth
                videoHeight = g.imageHeight
                val hasAudio = g.audioChannels > 0
                val sampleRate = if (g.sampleRate > 0) g.sampleRate else 48000
                val channels = g.audioChannels.coerceIn(1, 2)

                // Launch Audio Consumer Thread
                if (hasAudio) {
                    audioThread = thread(isDaemon = true, name = "meow-audio") {
                        runAudioLoop(audioQueue, sampleRate, channels)
                    }
                }

                // Launch Video Render Thread
                renderThread = thread(isDaemon = true, name = "meow-render") {
                    runRenderLoop(videoQueue, hasAudio, durMs, ::releasePixelBuffer)
                }

                while (!stopped.get() && !disposed.get()) {
                    val seekTarget = pendingSeekMs.getAndSet(-1L)
                    if (seekTarget >= 0L) {
                        clearQueues()
                        synchronized(clockLock) {
                            clockHasAnchor = false
                        }
                        runCatching { g.setTimestamp(seekTarget * 1000L) }
                        isLoading = true
                    }

                    val frame = g.grab() ?: break
                    val ptsUs = frame.timestamp.coerceAtLeast(0L)

                    if (frame.image != null && frame.image.isNotEmpty()) {
                        val w = frame.imageWidth
                        val h = frame.imageHeight
                        val stride = frame.imageStride
                        val buf = frame.image.firstOrNull() as? ByteBuffer
                        if (w > 0 && h > 0 && stride > 0 && buf != null) {
                            val needed = stride * h
                            val dup = buf.duplicate().order(ByteOrder.LITTLE_ENDIAN)
                            dup.clear()
                            if (dup.remaining() >= needed) {
                                val pixels = acquirePixelBuffer(needed)
                                dup.get(pixels)
                                val pkt = VideoPacket(pixels, w, h, stride, ptsUs)
                                var offered = false
                                while (!stopped.get() && !disposed.get() && pendingSeekMs.get() < 0L) {
                                    if (videoQueue.offer(pkt, 40, TimeUnit.MILLISECONDS)) {
                                        offered = true
                                        break
                                    }
                                }
                                if (!offered) releasePixelBuffer(pixels)
                            }
                        }
                    } else if (hasAudio && frame.samples != null && frame.samples.isNotEmpty()) {
                        val sb = frame.samples.firstOrNull() as? ShortBuffer
                        if (sb != null) {
                            sb.rewind()
                            val count = sb.remaining()
                            if (count > 0) {
                                val arr = ShortArray(count)
                                sb.get(arr)
                                val pkt = AudioPacket(arr, frame.audioChannels.coerceIn(1, 2), sampleRate, ptsUs)
                                while (!stopped.get() && !disposed.get() && pendingSeekMs.get() < 0L) {
                                    if (audioQueue.offer(pkt, 40, TimeUnit.MILLISECONDS)) break
                                }
                            }
                        }
                    }
                }
                decodeFinished.set(true)
            } catch (_: InterruptedException) {
                // Stopped
            } catch (t: Throwable) {
                if (!stopped.get() && !disposed.get()) {
                    isPlaying = false
                    isLoading = false
                    errorMessage = t.message ?: t.javaClass.simpleName
                }
            } finally {
                decodeFinished.set(true)
                runCatching { grabber?.stop() }
                runCatching { grabber?.release() }
            }
        }
    }

    private fun runAudioLoop(
        audioQueue: ArrayBlockingQueue<AudioPacket>,
        sampleRate: Int,
        channels: Int,
    ) {
        var line: SourceDataLine? = null
        try {
            line = openAudioLine(sampleRate, channels)
            var lastSpeed = playbackSpeed
            var pcmReusable = ByteArray(16384)
            var writtenSinceFlush = 0L

            while (!stopped.get() && !disposed.get()) {
                if (paused.get()) {
                    line?.flush()
                    writtenSinceFlush = 0L
                    synchronized(clockLock) { clockHasAnchor = false }
                    Thread.sleep(25L)
                    continue
                }

                if (pendingSeekMs.get() >= 0L) {
                    line?.flush()
                    writtenSinceFlush = 0L
                    synchronized(clockLock) { clockHasAnchor = false }
                    Thread.sleep(10L)
                    continue
                }

                val pkt = audioQueue.poll(40, TimeUnit.MILLISECONDS)
                if (pkt == null) {
                    if (decodeFinished.get()) break
                    continue
                }

                val curSpeed = playbackSpeed.coerceIn(0.5f, 2.0f)
                if (curSpeed != lastSpeed) {
                    synchronized(clockLock) { clockHasAnchor = false }
                    lastSpeed = curSpeed
                }

                val vol = volume.coerceIn(0f, 1f)
                val ch = pkt.channels.coerceIn(1, 2)
                val samplesPerChannel = pkt.samples.size / ch
                if (samplesPerChannel <= 0) continue

                val outFrames = (samplesPerChannel / curSpeed).roundToInt().coerceAtLeast(1)
                val byteLen = outFrames * ch * 2
                if (pcmReusable.size < byteLen) {
                    pcmReusable = ByteArray(byteLen)
                }

                var byteIdx = 0
                if (kotlin.math.abs(curSpeed - 1.0f) < 0.001f && vol >= 0.99f) {
                    for (i in 0 until samplesPerChannel * ch) {
                        val s = pkt.samples[i].toInt()
                        pcmReusable[byteIdx++] = (s and 0xFF).toByte()
                        pcmReusable[byteIdx++] = ((s ushr 8) and 0xFF).toByte()
                    }
                } else {
                    for (i in 0 until outFrames) {
                        val srcFrame = (i * curSpeed).toInt().coerceIn(0, samplesPerChannel - 1)
                        val base = srcFrame * ch
                        for (c in 0 until ch) {
                            val sample = pkt.samples[base + c]
                            val scaled = (sample * vol).roundToInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                            pcmReusable[byteIdx++] = (scaled and 0xFF).toByte()
                            pcmReusable[byteIdx++] = ((scaled ushr 8) and 0xFF).toByte()
                        }
                    }
                }

                // Update master clock using actual unplayed hardware buffer latency
                val nowNs = System.nanoTime()
                if (pkt.ptsUs > 0L) {
                    val activeLine = line
                    val bufferedLatencyUs = if (activeLine != null && activeLine.bufferSize > 0) {
                        val queuedBytes = (activeLine.bufferSize - activeLine.available()).coerceAtLeast(0)
                        val queuedFrames = queuedBytes / (ch * 2)
                        (queuedFrames * 1_000_000L) / sampleRate.coerceAtLeast(1)
                    } else {
                        0L
                    }
                    val actualMediaUs = (pkt.ptsUs - bufferedLatencyUs).coerceAtLeast(0L)
                    synchronized(clockLock) {
                        if (!clockHasAnchor) {
                            clockAnchorMediaUs = actualMediaUs
                            clockAnchorWallNs = nowNs
                            clockHasAnchor = true
                        } else {
                            val expectedUs = clockAnchorMediaUs + (((nowNs - clockAnchorWallNs) / 1000.0) * curSpeed).toLong()
                            val driftUs = actualMediaUs - expectedUs
                            when {
                                kotlin.math.abs(driftUs) > 300_000L -> {
                                    clockAnchorMediaUs = actualMediaUs
                                    clockAnchorWallNs = nowNs
                                }
                                kotlin.math.abs(driftUs) > 25_000L -> {
                                    clockAnchorMediaUs += driftUs / 6L
                                }
                            }
                        }
                    }
                }

                line?.write(pcmReusable, 0, byteLen)
                writtenSinceFlush += outFrames
            }
        } catch (_: InterruptedException) {
            // Stopped
        } finally {
            runCatching { line?.drain() }
            runCatching { line?.stop() }
            runCatching { line?.close() }
        }
    }

    private fun runRenderLoop(
        videoQueue: ArrayBlockingQueue<VideoPacket>,
        hasAudio: Boolean,
        durMs: Long,
        releasePixelBuffer: (ByteArray) -> Unit,
    ) {
        var lastPositionUpdateNs = 0L
        var lastSpeed = playbackSpeed
        val recentBitmaps = java.util.ArrayDeque<SkiaBitmap>(10)

        fun pushFrame(pkt: VideoPacket) {
            renderPacket(pkt)?.let { skiaBmp ->
                recentBitmaps.addLast(skiaBmp)
                while (recentBitmaps.size > 6) {
                    runCatching { recentBitmaps.removeFirst().close() }
                }
            }
        }

        try {
            while (!stopped.get() && !disposed.get()) {
                if (paused.get()) {
                    Thread.sleep(25L)
                    continue
                }

                val pkt = videoQueue.poll(40, TimeUnit.MILLISECONDS)
                if (pkt == null) {
                    if (decodeFinished.get()) break
                    continue
                }

                try {
                    val curSpeed = playbackSpeed.coerceIn(0.5f, 2.0f)
                    if (curSpeed != lastSpeed) {
                        if (!hasAudio) {
                            synchronized(clockLock) { clockHasAnchor = false }
                        }
                        lastSpeed = curSpeed
                    }

                    if (!hasAudio && pkt.ptsUs > 0L) {
                        synchronized(clockLock) {
                            if (!clockHasAnchor) {
                                clockAnchorMediaUs = pkt.ptsUs
                                clockAnchorWallNs = System.nanoTime()
                                clockHasAnchor = true
                            }
                        }
                    }

                    // Pace against master clock using high-precision parkNanos
                    if (pkt.ptsUs > 0L && clockHasAnchor) {
                        while (!stopped.get() && !disposed.get() && !paused.get() && pendingSeekMs.get() < 0L) {
                            val nowNs = System.nanoTime()
                            val masterUs = synchronized(clockLock) {
                                clockAnchorMediaUs + (((nowNs - clockAnchorWallNs) / 1000.0) * curSpeed).toLong()
                            }
                            val waitUs = ((pkt.ptsUs - masterUs) / curSpeed).toLong()
                            if (waitUs <= 1_500L) {
                                // Drop stale frames only if severely behind (> 180ms) and more frames are waiting
                                if (waitUs < -180_000L && videoQueue.size >= 2) {
                                    break
                                }
                                // Render this frame now
                                pushFrame(pkt)
                                updatePositionThrottled(pkt.ptsUs, nowNs, lastPositionUpdateNs).also {
                                    if (it > 0L) lastPositionUpdateNs = it
                                }
                                break
                            }
                            val parkNs = (waitUs.coerceAtMost(40_000L)) * 1_000L
                            LockSupport.parkNanos(parkNs)
                        }
                    } else {
                        pushFrame(pkt)
                        val nowNs = System.nanoTime()
                        updatePositionThrottled(pkt.ptsUs, nowNs, lastPositionUpdateNs).also {
                            if (it > 0L) lastPositionUpdateNs = it
                        }
                    }
                } finally {
                    releasePixelBuffer(pkt.pixels)
                }
            }

            if (!stopped.get() && !disposed.get()) {
                isPlaying = false
                isLoading = false
                isCompleted = true
                if (durMs > 0L) positionMs = durMs
            }
        } catch (_: InterruptedException) {
            // Stopped
        } finally {
            if (stopped.get() || disposed.get()) {
                currentFrame = null
                while (recentBitmaps.isNotEmpty()) {
                    runCatching { recentBitmaps.removeFirst().close() }
                }
            }
        }
    }

    private fun updatePositionThrottled(ptsUs: Long, nowNs: Long, lastUpdateNs: Long): Long {
        if (ptsUs <= 0L) return 0L
        if (nowNs - lastUpdateNs >= 250_000_000L) {
            positionMs = ptsUs / 1000L
            return nowNs
        }
        return 0L
    }

    private fun renderPacket(pkt: VideoPacket): SkiaBitmap? {
        val info = ImageInfo(pkt.width, pkt.height, ColorType.BGRA_8888, ColorAlphaType.OPAQUE)
        val bmp = SkiaBitmap()
        val ok = runCatching {
            if (!bmp.allocPixels(info, pkt.stride)) return@runCatching false
            if (!bmp.installPixels(pkt.pixels)) return@runCatching false
            bmp.setImmutable()
            true
        }.getOrDefault(false)
        if (!ok) {
            runCatching { bmp.close() }
            return null
        }
        currentFrame = bmp.asComposeImageBitmap()
        if (isLoading) isLoading = false
        return bmp
    }

    private fun openAudioLine(sampleRate: Int, channels: Int): SourceDataLine? = runCatching {
        val format = AudioFormat(sampleRate.toFloat(), 16, channels, true, false)
        val info = DataLine.Info(SourceDataLine::class.java, format)
        (AudioSystem.getLine(info) as SourceDataLine).apply {
            open(format, 16384)
            start()
        }
    }.getOrNull()
}

@Composable
fun rememberDesktopVideoPlayerState(): DesktopVideoPlayerState {
    val state = remember { DesktopVideoPlayerState() }
    DisposableEffect(Unit) {
        onDispose { state.dispose() }
    }
    return state
}
