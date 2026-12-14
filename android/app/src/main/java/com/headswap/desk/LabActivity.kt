// SPDX-License-Identifier: GPL-3.0
package com.headswap.desk

import android.Manifest.permission.*
import android.app.Activity
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.PackageManager.PERMISSION_GRANTED
import android.hardware.usb.UsbManager
import android.os.*
import android.text.InputType
import android.view.*
import android.widget.*
import carlinkpro.sdk.AutoDiscovery
import carlinkpro.sdk.DiscoveryListener
import carlinkpro.sdk.Mode
import carlinkpro.sdk.WirelessTarget
import com.headswap.desk.dex.DesktopAccess
import com.headswap.desk.lab.*

class LabActivity : Activity() {
    private lateinit var page: LinearLayout
    private lateinit var path: Spinner
    private lateinit var protocol: Spinner
    private lateinit var peers: Spinner
    private lateinit var status: TextView
    private lateinit var port: EditText
    private lateinit var local: EditText
    private lateinit var peer: EditText
    private lateinit var receiver: EditText
    private lateinit var client: EditText
    private lateinit var pin: EditText
    private lateinit var approval: CheckBox
    private val targets = mutableListOf<WirelessTarget>()
    private var discovery: AutoDiscovery? = null
    private val handler = Handler(Looper.getMainLooper())
    private val refresh = object : Runnable {
        override fun run() {
            status.text = Report.text()
            handler.postDelayed(this, 1000)
        }
    }
    private fun <T : View> add(view: T) = view.also { page.addView(it, LinearLayout.LayoutParams(-1, -2)) }
    private fun text(label: String, size: Float = 15f) = add(TextView(this).apply {
        text = label
        textSize = size
        setPadding(0, 18, 0, 12)
    })
    private fun field(label: String, type: Int = InputType.TYPE_CLASS_TEXT) = add(EditText(this).apply {
        hint = label
        inputType = type
        isSingleLine = true
        isSaveEnabled = false
        importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
    })
    private fun action(label: String, block: () -> Unit) = add(Button(this).apply {
        text = label
        isAllCaps = false
        setOnClickListener { try { block() } catch (e: Exception) { Report.log("Request failed " + e.javaClass.simpleName) } }
    })
    private fun options(names: List<String>) = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, names)
    private fun choose(names: List<String>) = add(Spinner(this).apply { adapter = options(names) })

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val inset = (20 * resources.displayMetrics.density).toInt()
            setPadding(inset, inset, inset, inset)
        }
        setContentView(ScrollView(this).apply {
            addView(page)
            setOnApplyWindowInsetsListener { view, insets ->
                val i = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.ime())
                view.setPadding(i.left, i.top, i.right, i.bottom)
                insets
            }
        })
        text("DriveBridge LAB", 26f)
        text("Experimental receiver session", 18f)
        if (!BuildConfig.LIFE_ENGINE) text("CarLife requires a separately authorized runtime. This installation includes only its adapter.")
        text("USB identifies the protocol from the accessory. Select the protocol for a pre-authorized loopback tunnel or an approved LAN peer. A BLE result selects CarLink.")
        path = choose(listOf("USB accessory · auto", "USB debugging · reverse tunnel", "Wireless debugging · reverse tunnel", "Native wireless"))
        protocol = choose(listOf("CarLinkPro", "CarLifePro"))
        port = field("Authorized local tunnel port", InputType.TYPE_CLASS_NUMBER)
        peer = field("Approved receiver IPv4 on the same LAN")
        local = field("CarLife local IPv4")
        peers = choose(listOf("Known peer IP"))
        action("Discover USB and nearby ICCOA receivers") { discover() }
        text("CarLink bench identity", 19f)
        text("Use an authorized receiver’s stable ID, client ID and active PIN. A blank PIN is accepted only for a previously paired USB receiver. Trust keys stay in Android Keystore.")
        receiver = field("Receiver ID")
        client = field("Client ID")
        pin = field("Receiver PIN", InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD)
        approval = add(CheckBox(this).apply { setText(R.string.lab_approve); isSaveEnabled = false })
        action("Start projection") { startProjection() }
        action("End session") {
            if (BridgeService.alive) startService(Intent(this, BridgeService::class.java).setAction(BridgeService.ACTION_STOP))
        }
        text("Session diagnostics", 19f)
        status = text("", 14f)
        if (intent.getBooleanExtra("wireless", false)) path.setSelection(Path.WIRELESS.ordinal)
        showUsb()
    }

    private fun showUsb() {
        val devices = getSystemService(UsbManager::class.java).accessoryList.orEmpty()
        val ids = devices.mapNotNull { Selection.usb(it.manufacturer, it.model, it.version) }
        Report.log("USB candidates " + ids.joinToString().ifEmpty { "none" })
        ids.singleOrNull()?.let { protocol.setSelection(if (it == Protocol.CARLINK) 0 else 1) }
    }
    private fun permissions(scan: Boolean): Boolean {
        val needed = buildList {
            if (Build.VERSION.SDK_INT >= 37) add("android.permission.ACCESS_LOCAL_NETWORK")
            if (scan) addAll(listOf(BLUETOOTH_SCAN, BLUETOOTH_CONNECT, ACCESS_FINE_LOCATION,
                ACCESS_COARSE_LOCATION, NEARBY_WIFI_DEVICES))
        }.filter { checkSelfPermission(it) != PERMISSION_GRANTED }
        if (needed.isEmpty()) return true
        requestPermissions(needed.toTypedArray(), 5)
        Report.log("Review permissions and retry")
        return false
    }

    private fun discover() {
        showUsb()
        if (!permissions(true)) return
        discovery?.close()
        targets.clear()
        peers.adapter = options(listOf("Known peer IP"))
        discovery = AutoDiscovery(this, object : DiscoveryListener {
            override fun onWireless(target: WirelessTarget) {
                targets.add(target)
                val position = peers.selectedItemPosition
                peers.adapter = options(listOf("Known peer IP") + targets.map { it.name })
                peers.setSelection(position.coerceAtLeast(0))
                Report.log("ICCOA candidates " + targets.size)
            }
            override fun onUnavailable(mode: Mode) = Report.log("Discovery unavailable " + mode.name)
        }).start()
        Report.log("Scanning nearby receivers")
    }

    private fun startProjection() {
        if (BridgeService.alive) return Report.log("End the active session first")
        if (!approval.isChecked) return Report.log("Receiver approval required")
        if (!DesktopAccess.isReadyForProjection(this)) return Report.log("Complete desktop activation on the home page")
        val mode = Path.entries[path.selectedItemPosition]
        val target = if (mode == Path.WIRELESS) targets.getOrNull(peers.selectedItemPosition - 1) else null
        val kind = if (target != null || protocol.selectedItemPosition == 0) Protocol.CARLINK else Protocol.CARLIFE
        val plan = when (mode) {
            Path.USB_ONLY -> {
                val usb = getSystemService(UsbManager::class.java)
                val item = Selection.unique(usb.accessoryList.orEmpty().toList()) { Selection.usb(it.manufacturer, it.model, it.version) }
                if (!usb.hasPermission(item)) {
                    val reply = PendingIntent.getBroadcast(this, 71,
                        Intent("lab.drivebridge.desktop.USB_GRANT").setPackage(packageName), PendingIntent.FLAG_IMMUTABLE)
                    usb.requestPermission(item, reply)
                    return Report.log("Grant USB permission, then press Start again")
                }
                RoutePlan.usb(usb)
            }
            Path.WIRELESS -> {
                if (!permissions(target != null)) return
                if (target == null) Selection.address(peer.text.toString())
                RoutePlan(kind, mode, local = local.text.toString(), peer = peer.text.toString(), bluetooth = target)
            }
            else -> RoutePlan(kind, mode, port = port.text.toString().toInt().also { require(it in 1..65535) })
        }
        if (plan.protocol == Protocol.CARLIFE && !BuildConfig.LIFE_ENGINE)
            return Report.log("CarLife engine authorization required")
        val access = AccessWindow.take() ?: if (plan.protocol == Protocol.CARLINK) {
            if (pin.text.any { it !in '0'..'9' }) {
                pin.text.clear()
                return Report.log("Use ASCII digits for the PIN")
            }
            val bytes = ByteArray(pin.length()) { pin.text[it].code.toByte() }
            pin.text.clear()
            try { BenchAccess(receiver.text.toString(), client.text.toString().toByteArray(), bytes) }
            catch (e: Exception) { bytes.fill(0); return Report.log("Check receiver ID, client ID and PIN") }
        } else return Report.log("Approved provider required")
        approval.isChecked = false
        discovery?.close()
        discovery = null
        PendingStart.offer(PendingStart.Request(plan, access))
        try { startForegroundService(Intent(this, BridgeService::class.java).setAction(BridgeService.ACTION_RUN)) }
        catch (e: Exception) { PendingStart.take()?.access?.close(); throw e }
    }
    override fun onStart() { super.onStart(); handler.post(refresh) }
    override fun onStop() {
        handler.removeCallbacks(refresh)
        discovery?.close()
        discovery = null
        pin.text.clear()
        super.onStop()
    }
}
