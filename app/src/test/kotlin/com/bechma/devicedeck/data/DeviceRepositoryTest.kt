package com.bechma.devicedeck.data

import androidx.datastore.core.DataStoreFactory
import com.bechma.devicedeck.domain.DeviceRequestDispatcher
import com.bechma.devicedeck.domain.RequestExecutionResult
import com.bechma.devicedeck.domain.WakeOnLanHandler
import java.io.File
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DeviceRepositoryTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun addLookupSendAndDeleteLifecycle() = runTest {
        var sentCount = 0
        val wolHandler = WakeOnLanHandler { _, _, _ -> sentCount++ }
        val dataStore = DataStoreFactory.create(
            serializer = DevicesCatalogSerializer,
            scope = backgroundScope,
            produceFile = { File(tempFolder.root, "catalog.json") },
        )
        val repository = DeviceRepository(
            dataStore = dataStore,
            wakeOnLanHandler = wolHandler,
            dispatcher = DeviceRequestDispatcher(listOf(wolHandler)),
        )

        val added = repository.addWakeOnLanDevice(
            name = "Workstation",
            macAddress = "aa-bb-cc-dd-ee-ff",
            broadcastAddress = "192.0.2.255",
            port = 9,
        )

        assertEquals("AA:BB:CC:DD:EE:FF", added.primaryWakeOnLan?.macAddress)
        assertNotNull(repository.findDeviceByIdOrName("workstation"))
        assertNotNull(repository.findDeviceByIdOrName(added.id))

        val result = repository.sendRequest(added.id)
        assertTrue(result is RequestExecutionResult.Success)
        assertEquals(1, sentCount)

        repository.deleteDevice(added.id)
        assertNull(repository.findDeviceById(added.id))
    }
}
