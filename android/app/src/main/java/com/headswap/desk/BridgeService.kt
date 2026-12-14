// SPDX-License-Identifier: GPL-3.0
package com.headswap.desk

import android.app.*
import android.content.*
import android.content.pm.ServiceInfo
import android.hardware.usb.UsbManager
import android.os.*
import com.headswap.desk.aa.*
import com.headswap.desk.dex.*
import com.headswap.desk.lab.*
import com.headswap.desk.ui.Actions
import com.headswap.desk.ui.HeadswapNotification
import java.util.concurrent.Executors

/** Owns one selected SDK and the original HeadSwap display, capture and input hosts. */
class BridgeService : Service() {
    private val main = Handler(Looper.getMainLooper())
    private val scheduler = Executors.newSingleThreadScheduledExecutor()
    private var host: BridgeHost? = null
    private var retiring: BridgeHost? = null
    private var session: DesktopSink? = null
    private var connection: Connection? = null
    private var current: PendingStart.Request? = null
    private var generation = 0L
    private var stopping = false
    private val desktopAudio by lazy { DesktopAudioCapture(applicationContext) }
    private val desktopRecovery = DesktopRecoveryPolicy()
    private var idle: CarLifePhoneIdleTimer? = null
    private var wake: PowerManager.WakeLock? = null
    private var recovery: DesktopRecoveryPolicy.Attempt? = null
    private val detach = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val accessory = intent.getParcelableExtra(UsbManager.EXTRA_ACCESSORY, android.hardware.usb.UsbAccessory::class.java)
            if (accessory != null && runCatching { accessory == current?.plan?.accessory }.getOrDefault(current?.plan?.path == Path.USB_ONLY)) {
                DesktopMusicPlayback.physicalDetach(this@BridgeService)
                Actions.onUsbDetached()
                finish("USB detached")
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        AppLog.init(this)
        alive = true
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "DriveBridge LAB", NotificationManager.IMPORTANCE_LOW))
        registerReceiver(detach, IntentFilter(UsbManager.ACTION_USB_ACCESSORY_DETACHED), RECEIVER_NOT_EXPORTED)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> { finish("Stopped"); return START_NOT_STICKY }
            ACTION_DESKTOP_HOME, ACTION_PHONE_SCREEN_OFF, ACTION_PHONE_SCREEN_ON -> {
                if (intent.action == ACTION_DESKTOP_HOME) host?.showDesktop()
                else {
                    val off = intent.action == ACTION_PHONE_SCREEN_OFF
                    val prefs = DexPrefs(this)
                    if (!off || prefs.desktopPanelControl && prefs.phoneScreenMode == PhoneIdleMode.PANEL)
                        host?.setPhoneScreenOff(off)
                }
                if (current == null) stopSelf(startId)
                return START_NOT_STICKY
            }
        }
        try {
            startForeground(NOTIF_ID, HeadswapNotification.build(this, CHANNEL, NOTIF_ID),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
            if (current != null || stopping) {
                if (intent?.action == ACTION_RUN) PendingStart.take()?.access?.close()
                return START_NOT_STICKY
            }
            val request = if (intent?.action == ACTION_RUN) PendingStart.take() else null
            if (request == null) {
                finish("Select an approved receiver in Protocols & diagnostics")
                return START_NOT_STICKY
            }
            current = request
            val plan = request.plan
            if (plan.path == Path.USB_ONLY) require(plan == RoutePlan.usb(getSystemService(UsbManager::class.java)))
            CarLifeState.resetSession()
            CarLifeState.accessory = plan.path.name
            CarLifeState.protocol = plan.protocol.name
            CarLifeState.auth = "SDK managed"
            CarLifeState.wirelessSession = plan.path == Path.WIRELESS
            Report.log(plan.protocol.name + " / " + plan.path.name)
            val owner = ++generation
            val sdk = plan.connect(this, request.access, callbacks(owner))
            connection = sdk
            Report.live = sdk
            desktopRecovery.newConnection()
            CarLifeState.running = true
            if (plan.path == Path.USB_ONLY) Actions.onUsbSessionStarted()
            wake = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,
                "drivebridge:session").apply { acquire(4 * 3600_000L) }
            sdk.start()
        } catch (e: Exception) { finish("Unable to start " + e.javaClass.simpleName) }
        return START_NOT_STICKY
    }

    private fun callbacks(owner: Long) = object : Observer {
        private fun dispatch(action: () -> Unit) {
            main.post {
                if (owner == generation && !stopping) try { action() }
                catch (e: Exception) { finish("Desktop " + e.javaClass.simpleName) }
            }
        }
        override fun event(phase: String, attempt: Int, elapsed: Long, reason: String?) = dispatch {
            val state = listOfNotNull(phase, reason).joinToString(" / ")
            CarLifeState.status = state
            Report.log("+" + elapsed + " ms #" + attempt + " " + state)
            when (phase) {
                "CLOSED" -> finish(state)
                "RETRYING", "PAUSED" -> releaseDisplay()
            }
        }
        override fun stream(value: Stream) = dispatch { if (value.active) display(value) }
        override fun idr() = dispatch { host?.core?.onCarlifeKeyFrameRequest() }
        override fun key(code: Int, action: Int?) = dispatch {
            val core = host?.core
            if (session?.stream?.active == true) {
                if (current?.plan?.protocol == Protocol.CARLIFE) core?.onCarlifeHardKey(code)
                else if (action == 0) core?.peer?.sendKey(code)
            }
        }
        override fun touch(value: Input) = dispatch {
            val target = session?.stream ?: return@dispatch
            if (!target.active || value.points.isEmpty()) return@dispatch
            val core = host?.core ?: return@dispatch
            val points = mapTouch(value, target.format) ?: return@dispatch
            CarLifeState.touch = "action=" + value.action + " pointers=" + points.size
            if (current?.plan?.protocol == Protocol.CARLIFE) {
                val first = points.first()
                val other = points.getOrNull(1)
                core.onCarlifeTouch(value.action, first.x, first.y, other?.x ?: 0, other?.y ?: 0)
            } else {
                val index = (value.action ushr 8) and 255
                if (index < points.size) core.peer?.sendTouch(value.action and 255, index,
                    points.map { TouchPoint(it.id, it.x, it.y) })
            }
        }
    }

    private fun display(stream: Stream) {
        val format = stream.format
        val mode = NativeDesktopGeometry(format.width, format.height)
        val prefs = DexPrefs(this)
        val density = prefs.desktopVideoSelection().densityFor(mode)
        val previous = host ?: retiring
        releaseDisplay()
        val h = createHost(AaPrefs(this), mode, density, previous) ?: return finish("Display unavailable")
        host = h
        val sink = DesktopSink(stream, CarLifeState.wirelessSession, prefs.desktopBitrateMbps * 1000000,
            { main.post { if (host === h) h.showDesktop() } },
            { message -> main.post { if (session?.stream === stream) finish(message) } })
        session = sink
        CarLifeState.videoMode = mode
        CarLifeState.densityOverride = density
        CarLifeState.video = format.toString()
        Report.log(format.toString())
        h.core.musicRateProvider = { MusicRate.entries.firstOrNull { it.hz == format.sampleRate } ?: MusicRate.AUTO }
        h.core.attach(sink)
        sink.delivery.start(SystemClock.elapsedRealtime())
        DesktopConnectionState.attach(sink.delivery)
        val accepted = h.onUsbSessionStarted {
            main.post {
                if (host === h && session === sink && stream.active && !stopping) {
                    try { h.core.onCarlifeStart() }
                    catch (e: Exception) { finish("Encoder start " + e.javaClass.simpleName) }
                }
            }
        }
        if (!accepted) return finish("Desktop start failed")
        DesktopMusicPlayback.attach(applicationContext, this, sink, true,
            ready = { session === sink && DexState.running && sink.delivery.isFlowing(SystemClock.elapsedRealtime()) },
            audioReady = { !prefs.usbPlaybackAudio || !h.core.audioViaUsb || DesktopAudioState.running })
        desktopAudio.attach(h.core, format.sound != Sound.NONE) { session === sink && stream.active && sink.delivery.hasPicture() }
        idle = CarLifePhoneIdleTimer(this, sessionReady = { session === sink && DexState.running &&
            sink.delivery.isAliveForIdleTimer(SystemClock.elapsedRealtime()) },
            requestOff = { session === sink && host?.setPhoneScreenOff(true) == true }).also { it.start() }
    }
    private fun createHost(aaPrefs: AaPrefs, mode: VideoGeometry, densityOverride: Int, previous: BridgeHost?,
        recoveredCore: AaBridgeCore? = null): BridgeHost? {
        return try {
            AaState.setupError = null
            AaState.reset()
            AaState.cert = "не требуется (DeX)"
            AaState.status = "DeX: подключение"
            val log = { line: String, ui: Boolean -> AppLog.i(line, ui) }
            val core = recoveredCore ?: AaBridgeCore(
                log,
                clockUs = { SystemClock.elapsedRealtimeNanos() / 1_000 },
                connectingText = "Подключаю DeX…",
                waitingText = "DeX: жду кадр…",
                disconnectedText = "DeX отключился. Остановите и подключите заново.",
            )
            core.micModeProvider = { MicMode.CAR }
            core.phoneMic = null
            core.usbAudioEnabled = false
            core.mapHomeKey = true
            core.desktopInputEnabled = true
            core.touchDecimationProvider = { aaPrefs.touchDecimation }
            core.transcodeEnabled = true
            core.refDecoderFactory = { sink -> RefDecoder(sink) { AppLog.i(it, false) } }
            core.videoMode = mode
            core.densityOverride = densityOverride
            core.marginsAtBottom = false
            core.spliceMs = 0L
            core.expectFeatureConfig = false
            val ref = arrayOfNulls<BridgeHost>(1)
            val access = DexPrefs(applicationContext)
            val conn = when {
                access.useDelegated -> DelegatedDexConnector(applicationContext, core) { reason ->
                    val mapped = if (reason == DelegatedDexConnector.Failure.HELPER_UNAVAILABLE)
                        ShizukuDexConnector.Failure.HELPER_UNAVAILABLE else ShizukuDexConnector.Failure.OTHER
                    main.post { ref[0]?.let { onDesktopSourceFailed(it, mapped) } }
                }
                access.useShizuku -> ShizukuDexConnector(applicationContext, core) { reason ->
                    main.post { ref[0]?.let { onDesktopSourceFailed(it, reason) } }
                }
                else -> DexConnector(applicationContext, core)
            }
            AppLog.i("DEX: видео ${mode.outW}x${mode.outH} через CarLife; USB playback audio opt-in; микрофон CarLife не передаётся")
            val h = BridgeHost(core, conn, scheduler, log, previous = previous, onTornDown = {
                main.post {
                    ref[0]?.let(::onDesktopHostTornDown)
                }
            })
            ref[0] = h
            h
        } catch (e: Exception) {
            AppLog.e("DEX: мост не стартовал", e)
            DexState.error = "${e.javaClass.simpleName}: ${e.message}"
            AaState.setupError = DexState.error
            AaState.status = "ошибка: DeX не стартовал"
            null
        }
    }

    private fun eligible(sink: DesktopSink, isolated: Boolean): Boolean {
        val keys = getSystemService(KeyguardManager::class.java)
        val prefs = DexPrefs(this)
        if (!alive || stopping || session !== sink || !sink.stream.active || !prefs.useDesktopService ||
            !DesktopAccess.isReady(this) || !DesktopRecoveryPolicy.phoneStateEligible(
                getSystemService(PowerManager::class.java).isInteractive,
                keys.isDeviceLocked || keys.isKeyguardLocked, isolated)) return false
        if (isolated && !DesktopDisplayBackendPolicy.requiresVdm(Build.VERSION.SDK_INT, prefs.desktopMode)) return false
        val usb = current?.plan?.accessory ?: return true
        val manager = getSystemService(UsbManager::class.java)
        return !Actions.isUsbAutoStartStopped() && usb in manager.accessoryList.orEmpty() && manager.hasPermission(usb)
    }

    private fun onDesktopSourceFailed(owner: BridgeHost, reason: ShizukuDexConnector.Failure) {
        if (host !== owner) return owner.shutdown("Superseded")
        val sink = session ?: return
        val isolated = desktopRecovery.observeIsolation(owner.canRecoverWhilePhoneLocked)
        recovery = desktopRecovery.begin(reason == ShizukuDexConnector.Failure.HELPER_UNAVAILABLE &&
            runCatching { eligible(sink, isolated) }.getOrDefault(false))
        owner.shutdown("Desktop source failed")
    }
    private fun onDesktopHostTornDown(owner: BridgeHost) {
        if (retiring === owner) retiring = null
        if (host !== owner) return
        val retry = recovery ?: return finish("Desktop closed")
        val sink = session ?: return
        val isolated = desktopRecovery.observeIsolation(owner.canRecoverWhilePhoneLocked)
        main.postDelayed({
            if (host !== owner || !desktopRecovery.consume(retry)) return@postDelayed
            recovery = null
            val core = owner.core
            if (!runCatching { eligible(sink, isolated) && owner.isTornDown && core.rearmDesktopSurfaceAfterStop() }
                    .getOrDefault(false)) return@postDelayed finish("Desktop recovery cancelled")
            val next = createHost(AaPrefs(this), core.videoMode, core.densityOverride, owner, core)
                ?: return@postDelayed finish("Desktop unavailable")
            host = next
            Report.log("Desktop recovery #" + retry.number)
            if (!next.onUsbSessionStarted()) finish("Desktop recovery failed")
        }, retry.delayMs)
    }

    private fun releaseDisplay() {
        desktopRecovery.cancel()
        recovery = null
        idle?.stop()
        idle = null
        desktopAudio.detach()
        val old = session
        session = null
        val h = host
        host = null
        if (old != null) {
            DesktopConnectionState.detach(old.delivery)
            DesktopMusicPlayback.linkClosed(old)
            h?.core?.onCarlifeClosed(old)
            old.close()
        }
        if (h != null) retiring = h
        h?.shutdown("Stream retired")
    }

    private fun finish(detail: String) {
        if (stopping) return
        stopping = true
        generation++
        Report.log(detail)
        Report.live = null
        CarLifeState.status = detail
        CarLifeState.running = false
        CarLifeState.wirelessSession = false
        connection?.let { Report.log(it.summary()); it.close() }
        connection = null
        current?.access?.close()
        if (current?.plan?.path == Path.USB_ONLY) Actions.onUsbSessionClosed()
        else if (current == null) Actions.onUsbStartFailed(detail)
        current = null
        releaseDisplay()
        wake?.let { if (it.isHeld) it.release() }
        wake = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }
    override fun onDestroy() {
        finish("Service destroyed")
        alive = false
        unregisterReceiver(detach)
        desktopAudio.close()
        scheduler.shutdown()
        super.onDestroy()
    }
    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_STOP = "com.headswap.desk.STOP"
        const val ACTION_PHONE_SCREEN_OFF = "com.headswap.desk.PHONE_SCREEN_OFF"
        const val ACTION_PHONE_SCREEN_ON = "com.headswap.desk.PHONE_SCREEN_ON"
        const val ACTION_DESKTOP_HOME = "com.headswap.desk.DESKTOP_HOME"
        /** Беспровод (бета): ждать машину по Wi-Fi, ветка B (хотспот телефона + маяк). */
        const val ACTION_WIFI_B = "com.headswap.desk.WIFI_B"
        /** Выбранная машина подключилась по Bluetooth (ACL_CONNECTED): ждать по Wi-Fi, пока она рядом. */
        const val ACTION_WIFI_B_AUTO = "com.headswap.desk.WIFI_B_AUTO"
        /** Машина отключилась по Bluetooth (ACL_DISCONNECTED): через debounce снять ожидание. */
        const val ACTION_WIFI_B_AUTO_OFF = "com.headswap.desk.WIFI_B_AUTO_OFF"
        private const val CHANNEL = "bridge"
        private const val NOTIF_ID = 1
        const val ACTION_RUN = "lab.drivebridge.desktop.RUN"
        @Volatile var alive = false
            private set
    }
}
