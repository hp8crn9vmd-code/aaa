// SPDX-License-Identifier: GPL-3.0
package com.headswap.desk.lab

import org.aionlink.iccoa.UsbAccessoryIdentity
import java.net.Inet4Address
import java.net.InetAddress
import java.util.concurrent.atomic.AtomicLong

enum class Protocol { CARLIFE, CARLINK }
enum class Path { USB_ONLY, USB_DEBUGGING, WIRELESS_DEBUGGING, WIRELESS }
enum class Sound { NONE, PCM16_LE, AAC_ADTS }

object Selection {
    // Identity is routing evidence only. Trust is always decided by the selected SDK.
    fun usb(manufacturer: String?, model: String?, version: String?): Protocol? = when {
        UsbAccessoryIdentity.isObservedIccoa(manufacturer, model, version) -> Protocol.CARLINK
        manufacturer == "Baidu" && model == "CarLife" -> Protocol.CARLIFE
        else -> null
    }
    fun <T> unique(candidates: List<T>, identify: (T) -> Protocol?): T {
        val eligible = candidates.filter { identify(it) != null }
        require(eligible.size == 1) { "Select one recognized USB accessory" }
        return eligible.single()
    }
    fun address(text: String): Inet4Address {
        val parts = text.split('.')
        require(parts.size == 4 && parts.all { it.toIntOrNull() in 0..255 && it == it.toInt().toString() })
        val ip = InetAddress.getByAddress(parts.map { it.toInt().toByte() }.toByteArray()) as Inet4Address
        require(!ip.isAnyLocalAddress && !ip.isLoopbackAddress && !ip.isMulticastAddress && ip.address[0].toInt() != -1)
        return ip
    }
}

data class Media(val width: Int, val height: Int, val fps: Int, val bitrate: Int,
                 val profile: String, val sound: Sound, val sampleRate: Int)

class Stream(val format: Media, private val valid: () -> Boolean,
             val configure: (ByteArray) -> Boolean,
             private val videoFrame: (ByteArray, Long, Boolean) -> Boolean,
             private val audioPacket: (ByteArray, Long) -> Boolean) {
    val active get() = valid()
    val videoCount = AtomicLong()
    val audioCount = AtomicLong()
    val dropped = AtomicLong()
    fun video(data: ByteArray, ptsUs: Long, key: Boolean): Boolean {
        val ok = active && data.isNotEmpty() && videoFrame(data, ptsUs, key)
        (if (ok) videoCount else dropped).incrementAndGet()
        return ok
    }
    fun audio(data: ByteArray, ptsUs: Long): Boolean {
        val ok = active && format.sound != Sound.NONE && data.isNotEmpty() && audioPacket(data, ptsUs)
        (if (ok) audioCount else dropped).incrementAndGet()
        return ok
    }
}
data class Pointer(val id: Int, val x: Int, val y: Int)
data class Input(val action: Int, val width: Int, val height: Int, val points: List<Pointer>, val gesture: Boolean = false)
interface Observer {
    fun event(phase: String, attempt: Int, elapsed: Long, reason: String?)
    fun stream(value: Stream)
    fun touch(value: Input)
    fun key(code: Int, action: Int?)
    fun idr()
}
interface Connection : AutoCloseable {
    fun start()
    fun awaitClosed(timeout: Long): Boolean
    fun summary(): String
}

/** Fit the negotiated viewport without stretching letterboxed input. */
fun mapTouch(input: Input, media: Media): List<Pointer>? {
    // CarLife click opcodes also use action 3. Only a raw action 3 represents CANCEL.
    val action = input.action and 255
    if (action !in 0..6 || action == 4 || (action == 3 && input.gesture)) return null
    if (input.points.isEmpty() || minOf(input.width, input.height, media.width, media.height) <= 0) return null
    val scale = minOf(input.width.toDouble() / media.width, input.height.toDouble() / media.height)
    val left = (input.width - scale * media.width) / 2
    val top = (input.height - scale * media.height) / 2
    return input.points.map {
        val x = (it.x - left) / scale
        val y = (it.y - top) / scale
        if (x < 0 || y < 0 || x >= media.width || y >= media.height) return null
        Pointer(it.id, x.toInt(), y.toInt())
    }
}
