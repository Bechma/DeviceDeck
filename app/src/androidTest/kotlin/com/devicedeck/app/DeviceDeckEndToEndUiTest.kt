package com.devicedeck.app

import android.Manifest
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.devicedeck.app.ui.MainActivity
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DeviceDeckEndToEndUiTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Before
    fun setUp() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val targetContext = instrumentation.targetContext
        if (LocalNetworkPermission.isRequired() && !LocalNetworkPermission.isGranted(targetContext)) {
            instrumentation.uiAutomation.grantRuntimePermission(
                targetContext.packageName,
                Manifest.permission.ACCESS_LOCAL_NETWORK,
            )
        }
        clearAllDevices()
        composeRule.waitForIdle()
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
    fun emptyStateAndAgentCapabilitiesSheet() {
        composeRule.onNodeWithText("DeviceDeck").assertIsDisplayed()
        composeRule.onNodeWithText("No devices yet").assertIsDisplayed()
        composeRule.onNodeWithText("Add first device").assertIsDisplayed()

        composeRule.onNodeWithContentDescription("AI Agent / AppFunctions info").performClick()

        composeRule.onNodeWithText("On-Device AI Agent Tools").assertIsDisplayed()
        composeRule.onNodeWithText("listDevices").assertIsDisplayed()
        composeRule.onNodeWithText("wakeDevice").assertIsDisplayed()
        composeRule.onNodeWithText("sendWakeOnLanPacket").assertIsDisplayed()
        composeRule.onNodeWithText("addWakeOnLanDevice").assertIsDisplayed()
    }

    @Test
    fun addDeviceValidatesMacAndNormalizesFormat() {
        composeRule.onNodeWithText("Add device", useUnmergedTree = true).performClick()

        composeRule.onNodeWithText("Add Wake-on-LAN Device").assertIsDisplayed()
        composeRule.onNodeWithText("Save").assertIsNotEnabled()

        composeRule.onNode(hasText("Device name") and hasSetTextAction())
            .performTextInput("Lab Server")

        val macField = composeRule.onNode(hasText("MAC address") and hasSetTextAction())
        macField.performTextInput("ZZ:11:22")
        composeRule.onNodeWithText("Enter 12 hex digits (e.g. AA:BB:CC:DD:EE:FF)").assertIsDisplayed()
        composeRule.onNodeWithText("Save").assertIsNotEnabled()

        macField.performTextClearance()
        macField.performTextInput("aa-bb-cc-dd-ee-ff")
        composeRule.onNodeWithText("Normalized: AA:BB:CC:DD:EE:FF").assertIsDisplayed()

        composeRule.onNode(hasText("7") and !hasSetTextAction()).performScrollTo().performClick()
        composeRule.onNodeWithText("Save").performScrollTo().assertIsEnabled().performClick()

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodes(hasText("Lab Server")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Lab Server").assertIsDisplayed()
        composeRule.onNodeWithText("AA:BB:CC:DD:EE:FF").assertIsDisplayed()
        composeRule.onNodeWithText("255.255.255.255:7").assertIsDisplayed()
    }

    @Test
    fun addWakeRealUdpPacketEditPersistAndDeleteLifecycle() {
        UdpWakeTestServer().use { udpServer ->
            composeRule.onNodeWithText("Add first device").performClick()

            composeRule.onNode(hasText("Device name") and hasSetTextAction())
                .performTextInput("Emulator PC")
            composeRule.onNode(hasText("MAC address") and hasSetTextAction())
                .performTextInput("de:ad:be:ef:42:01")

            val hostField = composeRule.onNode(
                hasText("Broadcast address or host") and hasSetTextAction(),
            )
            hostField.performScrollTo()
            hostField.performTextClearance()
            hostField.performTextInput("127.0.0.1")

            val portField = composeRule.onNode(hasText("UDP port") and hasSetTextAction())
            portField.performScrollTo()
            portField.performTextClearance()
            portField.performTextInput(udpServer.port.toString())

            val labelField = composeRule.onNode(hasText("Action label") and hasSetTextAction())
            labelField.performScrollTo()
            labelField.performTextClearance()
            labelField.performTextInput("Power On")

            composeRule.onNodeWithText("Save").performScrollTo().performClick()

            composeRule.waitUntil(timeoutMillis = 5_000L) {
                composeRule.onAllNodes(hasText("Emulator PC")).fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithText("Power On").assertIsDisplayed()
            composeRule.onNodeWithText("DE:AD:BE:EF:42:01").assertIsDisplayed()
            composeRule.onNodeWithText("127.0.0.1:${udpServer.port}").assertIsDisplayed()

            // Trigger Wake from the real UI and verify actual UDP 102-byte magic packet delivery.
            composeRule.onNodeWithText("Wake").performClick()

            val received = udpServer.awaitMagicPackets(
                expectedMac = "DE:AD:BE:EF:42:01",
                minCount = 3,
                timeoutMs = 5_000L,
            )
            assertTrue(
                "Expected at least 3 valid 102-byte WoL packets, got ${received.size}",
                received.size >= 3,
            )
            received.forEach { packet ->
                assertEquals(UdpWakeTestServer.MAGIC_PACKET_SIZE, packet.length)
                assertEquals("DE:AD:BE:EF:42:01", packet.normalizedMac)
            }

            composeRule.waitUntil(timeoutMillis = 5_000L) {
                composeRule.onAllNodes(
                    hasText("Sent Wake-on-LAN packet to Emulator PC (DE:AD:BE:EF:42:01)", substring = true),
                ).fetchSemanticsNodes().isNotEmpty()
            }

            // Edit device and verify persistence across Activity recreation.
            composeRule.onNodeWithContentDescription("Edit Emulator PC").performClick()
            composeRule.onNodeWithText("Edit Device").assertIsDisplayed()

            val editNameField = composeRule.onNode(hasText("Device name") and hasSetTextAction())
            editNameField.performTextClearance()
            editNameField.performTextInput("Media Box")

            composeRule.onNodeWithText("Update").performScrollTo().performClick()

            composeRule.waitUntil(timeoutMillis = 5_000L) {
                composeRule.onAllNodes(hasText("Media Box")).fetchSemanticsNodes().isNotEmpty()
            }

            composeRule.activityRule.scenario.recreate()
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                composeRule.onAllNodes(hasText("Media Box")).fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithText("Media Box").assertIsDisplayed()
            composeRule.onNodeWithText("DE:AD:BE:EF:42:01").assertIsDisplayed()

            // Delete device and verify empty state returns.
            composeRule.onNodeWithContentDescription("Delete Media Box").performClick()
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                composeRule.onAllNodes(hasText("No devices yet")).fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithText("No devices yet").assertIsDisplayed()
        }
    }
}
