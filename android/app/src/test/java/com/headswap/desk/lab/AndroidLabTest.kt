// SPDX-License-Identifier: GPL-3.0
package com.headswap.desk.lab

import android.content.Intent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Button
import android.widget.TextView
import com.headswap.desk.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AndroidLabTest {
    private fun walk(v: View): List<View> = listOf(v) + if (v is ViewGroup)
        (0 until v.childCount).flatMap { walk(v.getChildAt(it)) } else emptyList()

    @Test fun originalSetupOpensTheLabScreen() {
        val activity = Robolectric.buildActivity(com.headswap.desk.dex.DexSetupActivity::class.java).setup()
        try {
            val view = activity.get()
            val button = walk(view.window.decorView).filterIsInstance<TextView>()
                .single { it.text.contains("Protocols & diagnostics") }
            button.performClick()
            assertEquals(LabActivity::class.java.name, shadowOf(view).nextStartedActivity.component?.className)
        } finally { activity.pause().stop().destroy() }
    }

    @Test fun labOpensAndRequiresApproval() {
        val controller = Robolectric.buildActivity(LabActivity::class.java).setup()
        try {
            val activity = controller.get()
            assertEquals("lab.drivebridge.desktop",activity.packageName)
            assertTrue(activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0)
            val views = walk(activity.window.decorView)
            if (!BuildConfig.LIFE_ENGINE)
                assertTrue(views.filterIsInstance<TextView>().any { it.text.contains("only its adapter") })
            views.filterIsInstance<Button>().single { it.text=="Start projection" }.performClick()
            assertTrue(Report.text().contains("Receiver approval required"))
            assertNull(PendingStart.take())
            assertNull(Report.live)
        } finally { controller.pause().stop().destroy() }
    }

    @Test fun missingApprovalClosesServiceWithoutConnecting() {
        val controller = Robolectric.buildService(BridgeService::class.java).create()
        val service = controller.get()
        try {
            service.onStartCommand(Intent(service,BridgeService::class.java).setAction(BridgeService.ACTION_RUN),0,1)
            assertTrue(shadowOf(service).isStoppedBySelf)
            assertFalse(CarLifeState.running)
            assertNull(Report.live)
        } finally { controller.destroy() }
        assertFalse(BridgeService.alive)
    }

    @Test fun benchSecretsRetiredOnReplacement() {
        val first = ByteArray(6) { 48 }
        val second = ByteArray(6) { 49 }
        AccessWindow.replace(BenchAccess("disposable",byteArrayOf(1),first))
        AccessWindow.replace(BenchAccess("disposable",byteArrayOf(2),second))
        assertTrue(first.all { it.toInt()==0 })
        val grant = checkNotNull(AccessWindow.take())
        assertNull(AccessWindow.take())
        grant.close()
        assertTrue(second.all { it.toInt()==0 })
        assertNull(grant.bootstrap())
    }
}
