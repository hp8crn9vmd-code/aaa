// SPDX-License-Identifier: GPL-3.0
package com.headswap.desk.lab

import android.content.Context
import android.hardware.usb.UsbAccessory
import android.hardware.usb.UsbManager
import android.os.Build
import carlinkpro.SessionOptions
import carlinkpro.sdk.WirelessTarget
import com.headswap.desk.BuildConfig
import com.headswap.desk.aa.DesktopGeometryPolicy
import com.headswap.desk.dex.DexPrefs
import org.aionlink.projection.WfdFormats

data class RoutePlan(val protocol: Protocol, val path: Path, val accessory: UsbAccessory? = null,
                     val port: Int = 0, val local: String = "", val peer: String = "",
                     val bluetooth: WirelessTarget? = null) {
    fun connect(ctx: Context, access: Access, listener: Observer): Connection {
        if (protocol == Protocol.CARLIFE) {
            require(BuildConfig.LIFE_ENGINE && access.approveLife()) { "Authorized CarLife runtime required" }
            return LifeFactory.open(ctx, this, listener)
        }
        val selected = DexPrefs(ctx).desktopVideoSelection().initialGeometry()
        val preference = if (selected.outH >= 1080) WfdFormats.Preference.FULL_HD else WfdFormats.Preference.DEFAULT
        val routes = carlinkpro.sdk.Routes({ route -> access.authorize(ctx, route) }, SessionOptions(video = preference))
        val endpoint = when (path) {
            Path.USB_ONLY -> routes.usb(ctx.getSystemService(UsbManager::class.java), requireNotNull(accessory))
            Path.WIRELESS -> if (bluetooth != null) routes.wireless(ctx, bluetooth, bootstrap = access::bootstrap)
                else routes.wireless(Selection.address(peer))
            else -> routes.debug(carlinkpro.sdk.Mode.valueOf(path.name), port)
        }
        return LinkPort(endpoint, listener)
    }

    companion object {
        fun usb(manager: UsbManager): RoutePlan {
            fun identify(a: UsbAccessory) = Selection.usb(a.manufacturer, a.model, a.version)
            val selected = Selection.unique(manager.accessoryList.orEmpty().toList(), ::identify)
            if (!manager.hasPermission(selected)) throw SecurityException()
            return RoutePlan(requireNotNull(identify(selected)), Path.USB_ONLY, selected)
        }
    }
}

// Class isolation prevents the adapter-only installation from resolving a missing authorized engine.
private object LifeFactory {
    fun open(ctx: Context, plan: RoutePlan, listener: Observer): Connection {
        val device = carlife.phone.protocol.DeviceInfo(brand = Build.BRAND, model = Build.MODEL,
            manufacturer = Build.MANUFACTURER, device = Build.DEVICE, sdkInt = Build.VERSION.SDK_INT,
            sdk = Build.VERSION.SDK_INT.toString(), release = Build.VERSION.RELEASE)
        val selection = DexPrefs(ctx).desktopVideoSelection()
        val policy = carlife.phone.video.VideoSizePolicy { w, h, _, _ ->
            val geometry = if (DesktopGeometryPolicy.accepts(w, h)) selection.resolve(w, h) else selection.initialGeometry()
            geometry.outW to geometry.outH
        }
        val routes = carlife.phone.sdk.Routes(carlife.phone.session.SessionConfig(device, videoSize = policy))
        val endpoint = when (plan.path) {
            Path.USB_ONLY -> routes.usb(ctx.getSystemService(UsbManager::class.java), requireNotNull(plan.accessory))
            Path.WIRELESS -> {
                val local = Selection.address(plan.local)
                val approved = Selection.address(plan.peer)
                val lan = carlife.phone.transport.LanIface.scan().single { it.ip == local && it.contains(approved) }
                routes.wireless(lan) { it == approved }
            }
            else -> routes.debug(carlife.phone.sdk.Mode.valueOf(plan.path.name), plan.port)
        }
        return LifePort(endpoint, listener)
    }
}
