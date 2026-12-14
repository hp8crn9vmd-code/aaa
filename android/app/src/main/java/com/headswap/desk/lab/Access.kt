// SPDX-License-Identifier: GPL-3.0
package com.headswap.desk.lab

import android.content.Context
import android.os.Build
import android.os.SystemClock
import android.os.Handler
import android.os.Looper
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties.*
import carlinkpro.*
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.spec.ECGenParameterSpec
import javax.crypto.KeyGenerator

/** Installed by the owning application, never through an exported intent or a network request. */
interface Access : AutoCloseable {
    fun authorize(context: Context, route: Route): Grant?
    fun bootstrap(): Grant?
    fun approveLife(): Boolean
}

object AccessWindow {
    private var current: Access? = null
    @Synchronized fun replace(value: Access?) {
        current?.close()
        current = value
    }
    @Synchronized fun take(): Access? = current.also { current = null }
}

/** A lab-local signing identity and operator-provided credentials for an approved receiver.
 * No OEM certificate or vendor service is asserted. The UI does not persist the PIN. */
class BenchAccess(private val receiver: String, private val client: ByteArray,
                  private val pin: ByteArray) : Access {
    private val deadline = SystemClock.elapsedRealtime() + 120_000L
    private var closed = false
    private val main = Handler(Looper.getMainLooper())
    private val expiry = Runnable { close() }
    init {
        require(receiver.isNotBlank() && receiver.length <= 128 && client.size in 1..64)
        require(pin.isEmpty() || pin.size == 6 && pin.all { it in 48..57 })
        main.postDelayed(expiry, 120_000L)
    }
    private fun remaining() = if (closed) 0 else deadline - SystemClock.elapsedRealtime()

    @Synchronized override fun authorize(context: Context, route: Route): Grant? {
        if (remaining() <= 0) return null
        val keys = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        if (!keys.containsAlias(RECORD)) {
            KeyGenerator.getInstance(KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
                init(KeyGenParameterSpec.Builder(RECORD, PURPOSE_ENCRYPT or PURPOSE_DECRYPT)
                    .setKeySize(256).setBlockModes(BLOCK_MODE_GCM)
                    .setEncryptionPaddings(ENCRYPTION_PADDING_NONE).build())
            }.generateKey()
        }
        if (!keys.containsAlias(SIGN)) {
            KeyPairGenerator.getInstance(KEY_ALGORITHM_EC, "AndroidKeyStore").apply {
                initialize(KeyGenParameterSpec.Builder(SIGN, PURPOSE_SIGN)
                    .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
                    .setDigests(DIGEST_SHA256).build())
            }.generateKeyPair()
        }
        return AndroidTrust(context, RECORD).authorize(receiver, route, SIGN) { request, handle ->
            val resume = request.authorization == Authorization.RESUME_USB
            val ttl = remaining()
            if (ttl <= 0 || !resume && pin.isEmpty()) null
            else Provision(handle, client.copyOf(), Build.MODEL, if (resume) null else pin.copyOf(),
                System.currentTimeMillis() + ttl)
        }
    }
    @Synchronized override fun bootstrap() =
        if (remaining() > 0 && pin.size == 6) Grant(pin.copyOf(), client.copyOf(), Build.MODEL) else null

    override fun approveLife() = false
    @Synchronized override fun close() {
        main.removeCallbacks(expiry)
        closed = true
        client.fill(0)
        pin.fill(0)
    }
    companion object {
        private const val RECORD = "drivebridge.lab.trust.v1"
        private const val SIGN = "drivebridge.lab.sign.v1"
    }
}
