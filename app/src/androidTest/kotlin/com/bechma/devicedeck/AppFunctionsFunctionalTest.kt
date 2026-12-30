package com.bechma.devicedeck

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.CancellationSignal
import androidx.appfunctions.AppFunctionElementNotFoundException
import androidx.appfunctions.AppFunctionInvalidArgumentException
import androidx.appfunctions.ExecuteAppFunctionRequest
import androidx.appfunctions.ExecuteAppFunctionResponse
import androidx.appfunctions.metadata.AppFunctionMetadata
import java.util.function.Consumer
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.bechma.devicedeck.appfunctions.BaseDeviceDeckAppFunctionService
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AppFunctionsFunctionalTest {

    private class TestableAppFunctionService(base: Context) : BaseDeviceDeckAppFunctionService() {
        init {
            attachBaseContext(base)
        }

        override fun onExecuteFunction(
            request: ExecuteAppFunctionRequest,
            metadata: AppFunctionMetadata,
            cancellationSignal: CancellationSignal,
            callback: Consumer<ExecuteAppFunctionResponse>,
        ) {
            throw UnsupportedOperationException("Direct method invocation used in functional test")
        }
    }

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
    fun generatedAppFunctionServiceAndXmlMetadataAreRegistered() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val pm = context.packageManager

        val serviceComponent = ComponentName(
            context.packageName,
            "com.bechma.devicedeck.appfunctions.DeviceDeckAppFunctionService",
        )
        val serviceInfo = pm.getServiceInfo(serviceComponent, PackageManager.GET_META_DATA)
        assertTrue("AppFunctionService must be exported", serviceInfo.exported)
        assertEquals(
            "android.permission.BIND_APP_FUNCTION_SERVICE",
            serviceInfo.permission,
        )

        val resolved = pm.queryIntentServices(
            Intent("android.app.appfunctions.AppFunctionService").setPackage(context.packageName),
            0,
        )
        assertTrue(
            "Expected DeviceDeckAppFunctionService to handle AppFunctionService intent",
            resolved.any { it.serviceInfo.name == serviceComponent.className },
        )

        val generatedXml = context.assets.open("devicedeck_app_functions.xml")
            .bufferedReader()
            .use { it.readText() }
        assertTrue(generatedXml.contains("listDevices"))
        assertTrue(generatedXml.contains("wakeDevice"))
        assertTrue(generatedXml.contains("sendWakeOnLanPacket"))
        assertTrue(generatedXml.contains("addWakeOnLanDevice"))
    }

    @Test
    fun appFunctionsAddListWakeAndSendRawPacketsEndToEnd() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val service = TestableAppFunctionService(context)

        assertTrue(service.listDevices().isEmpty())

        UdpWakeTestServer().use { udpServer ->
            val added = service.addWakeOnLanDevice(
                name = "NAS Server",
                macAddress = "aa-11-bb-22-cc-33",
                broadcastAddress = "127.0.0.1",
                port = udpServer.port,
            )
            assertEquals("NAS Server", added.name)
            assertEquals("AA:11:BB:22:CC:33", added.wakeOnLanRequests.single().macAddress)

            val listed = service.listDevices()
            assertEquals(1, listed.size)
            assertEquals(added.deviceId, listed.single().deviceId)

            val wakeResult = service.wakeDevice("nas server")
            assertEquals("NAS Server", wakeResult.deviceName)
            assertEquals("AA:11:BB:22:CC:33", wakeResult.macAddress)

            val wakePackets = udpServer.awaitMagicPackets("AA:11:BB:22:CC:33", minCount = 3)
            assertTrue(wakePackets.size >= 3)

            val rawResult = service.sendWakeOnLanPacket(
                macAddress = "00:AA:11:BB:22:CC",
                broadcastAddress = "127.0.0.1",
                port = udpServer.port,
            )
            assertEquals("00:AA:11:BB:22:CC", rawResult.macAddress)

            val rawPackets = udpServer.awaitMagicPackets("00:AA:11:BB:22:CC", minCount = 3)
            assertTrue(rawPackets.size >= 3)
        }

        // Verify error handling for invalid inputs and unknown devices.
        try {
            service.wakeDevice("non-existent-host")
            fail("Expected AppFunctionElementNotFoundException")
        } catch (expected: AppFunctionElementNotFoundException) {
            assertNotNull(expected.message)
        }

        try {
            service.sendWakeOnLanPacket(macAddress = "not-a-mac")
            fail("Expected AppFunctionInvalidArgumentException")
        } catch (expected: AppFunctionInvalidArgumentException) {
            assertNotNull(expected.message)
        }
    }
}
