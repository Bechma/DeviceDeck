package com.bechma.devicedeck

import android.Manifest
import android.appwidget.AppWidgetManager
import android.content.Intent
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.core.content.ContextCompat
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.bechma.devicedeck.widget.WakeWidgetService
import com.bechma.devicedeck.widget.WidgetConfigActivity
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class WakeWidgetFunctionalTest {

    @get:Rule
    val composeRule = createEmptyComposeRule()

    @Before
    fun setUp() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        if (LocalNetworkPermission.isRequired() && !LocalNetworkPermission.isGranted(context)) {
            instrumentation.uiAutomation.grantRuntimePermission(
                context.packageName,
                Manifest.permission.ACCESS_LOCAL_NETWORK,
            )
        }
        clearAllDevices()
    }

    @After
    fun tearDown() {
        clearAllDevices()
    }

    private fun clearAllDevices() {
        val repository = InstrumentationRegistry.getInstrumentation()
            .targetContext
            .appContainer
            .deviceRepository
        runBlocking {
            repository.getDevices().forEach { device ->
                repository.deleteDevice(device.id)
            }
        }
    }

    @Test
    fun widgetConfigActivityShowsEmptyStateWhenNoDevicesExist() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val intent = Intent(context, WidgetConfigActivity::class.java).apply {
            action = AppWidgetManager.ACTION_APPWIDGET_CONFIGURE
            putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, 4242)
        }

        ActivityScenario.launch<WidgetConfigActivity>(intent).use {
            composeRule.onNodeWithText("Choose 1×1 Wake target").assertIsDisplayed()
            composeRule.onNodeWithText("No Wake-on-LAN devices configured").assertIsDisplayed()
            composeRule.onNodeWithText("Open DeviceDeck").assertIsDisplayed()
        }
    }

    @Test
    fun widgetConfigActivityListsConfiguredDevices() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        runBlocking {
            context.appContainer.deviceRepository.addWakeOnLanDevice(
                name = "Studio Mac",
                macAddress = "11:22:33:44:55:66",
                broadcastAddress = "192.0.2.255",
                port = 9,
            )
        }

        val intent = Intent(context, WidgetConfigActivity::class.java).apply {
            action = AppWidgetManager.ACTION_APPWIDGET_CONFIGURE
            putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, 4243)
        }

        ActivityScenario.launch<WidgetConfigActivity>(intent).use {
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                composeRule.onAllNodes(hasText("Studio Mac")).fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithText("Studio Mac").assertIsDisplayed()
            composeRule.onNodeWithText("Wake on LAN · 11:22:33:44:55:66").assertIsDisplayed()
        }
    }

    @Test
    fun wakeWidgetShortForegroundServiceDeliversRealMagicPacket() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        UdpWakeTestServer().use { udpServer ->
            val device = runBlocking {
                context.appContainer.deviceRepository.addWakeOnLanDevice(
                    name = "Widget Target",
                    macAddress = "11:22:33:44:55:66",
                    broadcastAddress = "127.0.0.1",
                    port = udpServer.port,
                )
            }

            val wakeIntent = WakeWidgetService.createWakeIntent(
                context = context,
                appWidgetId = 9999,
                deviceId = device.id,
                requestId = device.primaryWakeOnLan?.id,
            )

            ContextCompat.startForegroundService(context, wakeIntent)

            val received = udpServer.awaitMagicPackets(
                expectedMac = "11:22:33:44:55:66",
                minCount = 3,
                timeoutMs = 6_000L,
            )
            assertTrue(
                "Expected WakeWidgetService to deliver >= 3 valid 102-byte WoL packets, got ${received.size}",
                received.size >= 3,
            )
            received.forEach { packet ->
                assertEquals(UdpWakeTestServer.MAGIC_PACKET_SIZE, packet.length)
                assertEquals("11:22:33:44:55:66", packet.normalizedMac)
            }
        }
    }
}
