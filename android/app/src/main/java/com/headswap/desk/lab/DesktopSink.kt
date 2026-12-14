// SPDX-License-Identifier: GPL-3.0
package com.headswap.desk.lab

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.os.SystemClock
import com.headswap.desk.AnnexB
import com.headswap.desk.CarLifeState
import com.headswap.desk.aa.*
import com.headswap.desk.dex.DesktopVideoDelivery
import org.aionlink.projection.TsRtpStreamer

/** The inherited bridge owns the display and encoder. Only the SDK owns framing and transport. */
internal class DesktopSink(
    val stream: Stream, override val isAir: Boolean,
    private val bitrateLimit: Int, private val home: () -> Unit, private val fail: (String) -> Unit
) : CarlifeLink, AutoCloseable {
    val delivery = DesktopVideoDelivery()
    private val format = stream.format
    private var aac: AacEncoder? = null
    @Volatile private var closed = false
    private val active get() = !closed && stream.active
    private fun now() = SystemClock.elapsedRealtimeNanos() / 1000
    override fun showPlaceholder(text: String) { if (active) CarLifeState.status = text }
    override fun hidePlaceholder() { if (active) CarLifeState.status = "PLAYING" }
    override fun goToDesktop() = home()
    override fun sendVideo(payload: ByteArray) = sendVideoAt(payload, null)
    override fun sendVideoTakeoverAt(payload: ByteArray, presentationUs: Long?) = sendVideoAt(payload, presentationUs)
    override fun sendVideoAt(payload: ByteArray, presentationUs: Long?): Boolean {
        if (!active) return false
        // HeadSwap packages SPS+PPS with the IDR. Forward exactly one copy.
        val sent = stream.video(payload, presentationUs?.takeIf { it >= 0 } ?: now(), 5 in AnnexB.nalTypes(payload))
        if (sent) delivery.accepted(payload.size, SystemClock.elapsedRealtime())
        return sent
    }
    override fun sendModuleStatus(module: Int, status: Int) = false // no SDK method
    @Synchronized override fun beginAudio(channel: Int, type: Int, rate: Int, channels: Int, bits: Int): Boolean {
        if (!active || channel != CarlifeAudio.CH_MEDIA || type != CarlifeAudio.MEDIA_INIT ||
            rate != format.sampleRate || channels != 2 || bits != 16 || format.sound == Sound.NONE) return false
        return try {
            if (format.sound == Sound.AAC_ADTS && aac == null) aac = AacEncoder(stream)
            true
        } catch (e: Exception) { fail("Audio " + e.javaClass.simpleName); false }
    }
    override fun sendAudio(channel: Int, type: Int, payload: ByteArray) = sendAudioAt(channel, type, payload, now())
    @Synchronized override fun sendAudioAt(channel: Int, type: Int, payload: ByteArray, capturedAtUs: Long): Boolean {
        if (!active || channel != CarlifeAudio.CH_MEDIA || format.sound == Sound.NONE) return false
        return try {
            when (type) {
                CarlifeAudio.MEDIA_DATA -> if (format.sound == Sound.PCM16_LE) stream.audio(payload, capturedAtUs)
                    else aac?.feed(payload, capturedAtUs) == true
                CarlifeAudio.MEDIA_STOP -> { aac?.close(); aac = null; true }
                else -> false
            }
        } catch (e: Exception) { fail("Audio " + e.javaClass.simpleName); false }
    }

    override fun createTranscoder(out: TranscodeOutput) = encoder(out, false)
    override fun createSurfaceEncoder(out: TranscodeOutput) = encoder(out, true)
    private fun encoder(out: TranscodeOutput, direct: Boolean): VideoTranscoder? {
        if (!active) return null
        return try {
            AaTranscoder(format.width, format.height, format.fps, minOf(bitrateLimit, format.bitrate),
                out, directSurface = direct, negotiatedProfile = when (format.profile) {
                    "CONSTRAINED_BASELINE" -> MediaCodecInfo.CodecProfileLevel.AVCProfileConstrainedBaseline
                    "CONSTRAINED_HIGH" -> MediaCodecInfo.CodecProfileLevel.AVCProfileConstrainedHigh
                    else -> MediaCodecInfo.CodecProfileLevel.AVCProfileBaseline
                }).also { it.start() }
        } catch (e: Exception) { fail("Video " + e.javaClass.simpleName); null }
    }
    @Synchronized override fun close() {
        closed = true
        delivery.close()
        aac?.close()
        aac = null
    }
}

private class AacEncoder(private val target: Stream) : AutoCloseable {
    private val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
    private val info = MediaCodec.BufferInfo()
    init {
        try {
            require(target.format.sampleRate == 48000)
            val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, 48000, 2).apply {
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                setInteger(MediaFormat.KEY_BIT_RATE, 128000)
            }
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            codec.start()
        } catch (e: Exception) { codec.release(); throw e }
    }
    fun feed(bytes: ByteArray, timeUs: Long): Boolean {
        require(bytes.size % 4 == 0)
        var offset = 0
        while (offset < bytes.size) {
            drain()
            val index = codec.dequeueInputBuffer(10000)
            if (index < 0) return false
            val input = checkNotNull(codec.getInputBuffer(index))
            input.clear()
            val length = minOf(bytes.size - offset, input.remaining() / 4 * 4)
            check(length > 0)
            input.put(bytes, offset, length)
            codec.queueInputBuffer(index, 0, length, timeUs + offset * 1000000L / 192000, 0)
            offset += length
        }
        drain()
        return true
    }
    private fun drain() {
        while (true) {
            val index = codec.dequeueOutputBuffer(info, 0)
            if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) continue
            if (index < 0) return
            try {
                if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                    val data = ByteArray(info.size)
                    checkNotNull(codec.getOutputBuffer(index)).apply { position(info.offset); get(data) }
                    target.audio(TsRtpStreamer.adtsHeader(data.size) + data, info.presentationTimeUs.coerceAtLeast(0))
                }
            } finally { codec.releaseOutputBuffer(index, false) }
        }
    }
    override fun close() { codec.release() }
}
