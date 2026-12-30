package com.bechma.devicedeck

import android.Manifest
import android.content.Intent
import android.provider.Settings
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
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import com.bechma.devicedeck.ui.MainActivity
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
        composeRule.onNodeWithText("Add a device with Wake-on-LAN support.").assertIsDisplayed()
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
        composeRule.onNodeWithText("Save").assertIsEnabled().performClick()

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

            composeRule.onNodeWithText("Save").performClick()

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

            composeRule.onNodeWithText("Update").performClick()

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

    @Test
    fun addDeviceDraftSurvivesOrientationChangeAndActivityRecreation() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val uiDevice = UiDevice.getInstance(instrumentation)

        try {
            composeRule.onNodeWithText("Add device", useUnmergedTree = true).performClick()
            composeRule.onNodeWithText("Add Wake-on-LAN Device").assertIsDisplayed()

            composeRule.onNode(hasText("Device name") and hasSetTextAction())
                .performTextInput("Gaming Rig")
            composeRule.onNode(hasText("MAC address") and hasSetTextAction())
                .performTextInput("aa:bb:cc:dd:ee:99")

            val hostField = composeRule.onNode(
                hasText("Broadcast address or host") and hasSetTextAction(),
            )
            hostField.performScrollTo()
            hostField.performTextClearance()
            hostField.performTextInput("192.0.2.255")

            composeRule.onNode(hasText("7") and !hasSetTextAction())
                .performScrollTo()
                .performClick()

            val labelField = composeRule.onNode(hasText("Action label") and hasSetTextAction())
            labelField.performScrollTo()
            labelField.performTextClearance()
            labelField.performTextInput("Wake Rig")

            // Rotate to landscape and verify the editor sheet stays open with all typed values.
            uiDevice.setOrientationLeft()
            uiDevice.waitForIdle()
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                composeRule.onAllNodes(hasText("Add Wake-on-LAN Device")).fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNode(hasText("Gaming Rig") and hasSetTextAction()).performScrollTo().assertIsDisplayed()
            composeRule.onNode(hasText("aa:bb:cc:dd:ee:99") and hasSetTextAction()).performScrollTo().assertIsDisplayed()
            composeRule.onNode(hasText("192.0.2.255") and hasSetTextAction()).performScrollTo().assertIsDisplayed()
            composeRule.onNode(hasText("7") and hasSetTextAction()).performScrollTo().assertIsDisplayed()
            composeRule.onNode(hasText("Wake Rig") and hasSetTextAction()).performScrollTo().assertIsDisplayed()

            // Rotate back to portrait and also force Activity recreation.
            uiDevice.setOrientationNatural()
            uiDevice.waitForIdle()
            composeRule.activityRule.scenario.recreate()
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                composeRule.onAllNodes(hasText("Add Wake-on-LAN Device")).fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNode(hasText("Gaming Rig") and hasSetTextAction()).performScrollTo().assertIsDisplayed()
            composeRule.onNode(hasText("aa:bb:cc:dd:ee:99") and hasSetTextAction()).performScrollTo().assertIsDisplayed()
            composeRule.onNode(hasText("192.0.2.255") and hasSetTextAction()).performScrollTo().assertIsDisplayed()
            composeRule.onNode(hasText("7") and hasSetTextAction()).performScrollTo().assertIsDisplayed()
            composeRule.onNode(hasText("Wake Rig") and hasSetTextAction()).performScrollTo().assertIsDisplayed()

            // Save after rotation + recreation and verify persisted device card.
            composeRule.onNodeWithText("Save").assertIsEnabled().performClick()
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                composeRule.onAllNodes(hasText("Gaming Rig")).fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithText("Gaming Rig").assertIsDisplayed()
            composeRule.onNodeWithText("AA:BB:CC:DD:EE:99").assertIsDisplayed()
            composeRule.onNodeWithText("192.0.2.255:7").assertIsDisplayed()
            composeRule.onNodeWithText("Wake Rig").assertIsDisplayed()
        } finally {
            uiDevice.setOrientationNatural()
            uiDevice.unfreezeRotation()
            uiDevice.waitForIdle()
        }
    }

    @Test
    fun addDeviceDraftSurvivesSwitchingToAnotherAppAndReturning() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val uiDevice = UiDevice.getInstance(instrumentation)

        composeRule.onNodeWithText("Add device", useUnmergedTree = true).performClick()
        composeRule.onNodeWithText("Add Wake-on-LAN Device").assertIsDisplayed()

        composeRule.onNode(hasText("Device name") and hasSetTextAction())
            .performTextInput("Router Copy Test")
        composeRule.onNode(hasText("MAC address") and hasSetTextAction())
            .performTextInput("11:22:33")

        val hostField = composeRule.onNode(
            hasText("Broadcast address or host") and hasSetTextAction(),
        )
        hostField.performScrollTo()
        hostField.performTextClearance()
        hostField.performTextInput("192.0.2.50")

        // Switch away to Android Settings (simulating looking up / copying a MAC address).
        val settingsIntent = Intent(Settings.ACTION_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(settingsIntent)
        assertTrue(
            "Expected Android Settings to open",
            uiDevice.wait(Until.hasObject(By.pkg("com.android.settings").depth(0)), 5_000L),
        )
        uiDevice.waitForIdle()

        // Return to DeviceDeck via launcher intent (same as switching back to the app).
        val returnIntent = requireNotNull(
            context.packageManager.getLaunchIntentForPackage(context.packageName),
        ).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(returnIntent)
        assertTrue(
            "Expected DeviceDeck to return to foreground",
            uiDevice.wait(Until.hasObject(By.pkg(context.packageName).depth(0)), 5_000L),
        )

        // Editor must still be open with every partially typed value intact.
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodes(hasText("Add Wake-on-LAN Device")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNode(hasText("Router Copy Test") and hasSetTextAction()).performScrollTo().assertIsDisplayed()
        composeRule.onNode(hasText("11:22:33") and hasSetTextAction()).performScrollTo().assertIsDisplayed()
        composeRule.onNode(hasText("192.0.2.50") and hasSetTextAction()).performScrollTo().assertIsDisplayed()

        // Finish entering the MAC address and save.
        val macField = composeRule.onNode(hasText("MAC address") and hasSetTextAction())
        macField.performScrollTo()
        macField.performTextClearance()
        macField.performTextInput("11:22:33:44:55:66")

        composeRule.onNodeWithText("Save").assertIsEnabled().performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodes(hasText("Router Copy Test")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Router Copy Test").assertIsDisplayed()
        composeRule.onNodeWithText("11:22:33:44:55:66").assertIsDisplayed()
        composeRule.onNodeWithText("192.0.2.50:9").assertIsDisplayed()
    }

    @Test
    fun editDeviceDraftSurvivesOrientationChangeAndAppSwitch() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val uiDevice = UiDevice.getInstance(instrumentation)

        runBlocking {
            context.appContainer.deviceRepository.addWakeOnLanDevice(
                name = "Original NAS",
                macAddress = "00:11:22:33:44:55",
                broadcastAddress = "192.0.2.255",
                port = 9,
                requestLabel = "Wake on LAN",
            )
        }

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodes(hasText("Original NAS")).fetchSemanticsNodes().isNotEmpty()
        }

        try {
            composeRule.onNodeWithContentDescription("Edit Original NAS").performClick()
            composeRule.onNodeWithText("Edit Device").assertIsDisplayed()

            val nameField = composeRule.onNode(hasText("Device name") and hasSetTextAction())
            nameField.performTextClearance()
            nameField.performTextInput("Updated NAS")

            val macField = composeRule.onNode(hasText("MAC address") and hasSetTextAction())
            macField.performTextClearance()
            macField.performTextInput("aa:bb:cc")

            composeRule.onNode(hasText("7") and !hasSetTextAction())
                .performScrollTo()
                .performClick()

            // Switch to Android Settings and back to DeviceDeck.
            val settingsIntent = Intent(Settings.ACTION_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(settingsIntent)
            assertTrue(
                "Expected Android Settings to open",
                uiDevice.wait(Until.hasObject(By.pkg("com.android.settings").depth(0)), 5_000L),
            )
            uiDevice.waitForIdle()

            val returnIntent = requireNotNull(
                context.packageManager.getLaunchIntentForPackage(context.packageName),
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(returnIntent)
            assertTrue(
                "Expected DeviceDeck to return to foreground",
                uiDevice.wait(Until.hasObject(By.pkg(context.packageName).depth(0)), 5_000L),
            )

            // Rotate landscape -> portrait and force Activity recreation.
            uiDevice.setOrientationLeft()
            uiDevice.waitForIdle()
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                composeRule.onAllNodes(hasText("Edit Device")).fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNode(hasText("Updated NAS") and hasSetTextAction()).performScrollTo().assertIsDisplayed()
            composeRule.onNode(hasText("aa:bb:cc") and hasSetTextAction()).performScrollTo().assertIsDisplayed()

            uiDevice.setOrientationNatural()
            uiDevice.waitForIdle()
            composeRule.activityRule.scenario.recreate()
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                composeRule.onAllNodes(hasText("Edit Device")).fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNode(hasText("Updated NAS") and hasSetTextAction()).performScrollTo().assertIsDisplayed()
            composeRule.onNode(hasText("aa:bb:cc") and hasSetTextAction()).performScrollTo().assertIsDisplayed()
            composeRule.onNode(hasText("7") and hasSetTextAction()).performScrollTo().assertIsDisplayed()

            // Complete the edited MAC and save; confirm the existing device was updated in place.
            val restoredMacField = composeRule.onNode(hasText("MAC address") and hasSetTextAction())
            restoredMacField.performScrollTo()
            restoredMacField.performTextClearance()
            restoredMacField.performTextInput("aa:bb:cc:dd:ee:77")

            composeRule.onNodeWithText("Update").assertIsEnabled().performClick()
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                composeRule.onAllNodes(hasText("Updated NAS")).fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithText("Updated NAS").assertIsDisplayed()
            composeRule.onNodeWithText("AA:BB:CC:DD:EE:77").assertIsDisplayed()
            composeRule.onNodeWithText("192.0.2.255:7").assertIsDisplayed()
            assertEquals(1, runBlocking { context.appContainer.deviceRepository.getDevices().size })
        } finally {
            uiDevice.setOrientationNatural()
            uiDevice.unfreezeRotation()
            uiDevice.waitForIdle()
        }
    }

    @Test
    fun deviceEditorCannotBeDraggedToDismissAndCancelDiscardsChanges() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext

        // Open Add Device full-screen editor and confirm vertical swipe down does not dismiss it.
        composeRule.onNodeWithText("Add device", useUnmergedTree = true).performClick()
        composeRule.onNodeWithText("Add Wake-on-LAN Device").assertIsDisplayed()
        composeRule.onNodeWithText("Cancel").assertIsDisplayed()

        composeRule.onNode(hasText("Device name") and hasSetTextAction())
            .performTextInput("Unsaved PC")
        composeRule.onNode(hasText("MAC address") and hasSetTextAction())
            .performTextInput("11:22:33:44:55:66")

        composeRule.onNodeWithText("Add Wake-on-LAN Device").performTouchInput { swipeDown() }
        composeRule.onNodeWithText("Add Wake-on-LAN Device").assertIsDisplayed()
        composeRule.onNode(hasText("Unsaved PC") and hasSetTextAction()).assertIsDisplayed()

        // Tapping Cancel discards the draft and returns to the device list.
        composeRule.onNodeWithText("Cancel").performClick()
        composeRule.onNodeWithText("No devices yet").assertIsDisplayed()
        assertTrue(runBlocking { context.appContainer.deviceRepository.getDevices().isEmpty() })

        // Verify the same non-draggable + cancel behavior when editing an existing device.
        runBlocking {
            context.appContainer.deviceRepository.addWakeOnLanDevice(
                name = "Saved Server",
                macAddress = "AA:BB:CC:DD:EE:01",
                broadcastAddress = "192.0.2.255",
                port = 9,
            )
        }
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodes(hasText("Saved Server")).fetchSemanticsNodes().isNotEmpty()
        }

        composeRule.onNodeWithContentDescription("Edit Saved Server").performClick()
        composeRule.onNodeWithText("Edit Device").assertIsDisplayed()

        val nameField = composeRule.onNode(hasText("Device name") and hasSetTextAction())
        nameField.performTextClearance()
        nameField.performTextInput("Discarded Name")

        composeRule.onNodeWithText("Edit Device").performTouchInput { swipeDown() }
        composeRule.onNodeWithText("Edit Device").assertIsDisplayed()

        composeRule.onNodeWithText("Cancel").performClick()
        composeRule.onNodeWithText("Saved Server").assertIsDisplayed()
        assertEquals(
            "Saved Server",
            runBlocking { context.appContainer.deviceRepository.getDevices().single().name },
        )

        // Closing via the top bar close icon also discards unsaved edits.
        composeRule.onNodeWithContentDescription("Edit Saved Server").performClick()
        composeRule.onNodeWithText("Edit Device").assertIsDisplayed()
        val secondNameField = composeRule.onNode(hasText("Device name") and hasSetTextAction())
        secondNameField.performTextClearance()
        secondNameField.performTextInput("Another Discarded Name")
        composeRule.onNodeWithContentDescription("Close editor").performClick()
        composeRule.onNodeWithText("Saved Server").assertIsDisplayed()
        assertEquals(
            "Saved Server",
            runBlocking { context.appContainer.deviceRepository.getDevices().single().name },
        )
    }
}
