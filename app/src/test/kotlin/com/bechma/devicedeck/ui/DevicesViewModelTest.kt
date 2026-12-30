package com.bechma.devicedeck.ui

import androidx.datastore.core.DataStoreFactory
import androidx.lifecycle.SavedStateHandle
import com.bechma.devicedeck.data.DeviceRepository
import com.bechma.devicedeck.data.DevicesCatalogSerializer
import com.bechma.devicedeck.domain.DeviceRequestDispatcher
import com.bechma.devicedeck.domain.WakeOnLanHandler
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class DevicesViewModelTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun createRepository(scope: kotlinx.coroutines.CoroutineScope): DeviceRepository {
        val wolHandler = WakeOnLanHandler { _, _, _ -> }
        val dataStore = DataStoreFactory.create(
            serializer = DevicesCatalogSerializer,
            scope = scope,
            produceFile = { File(tempFolder.root, "catalog.json") },
        )
        return DeviceRepository(
            dataStore = dataStore,
            wakeOnLanHandler = wolHandler,
            dispatcher = DeviceRequestDispatcher(listOf(wolHandler)),
        )
    }

    @Test
    fun editorDraftSurvivesProcessDeathViaSavedStateHandle() = runTest(testDispatcher) {
        val repository = createRepository(backgroundScope)
        val firstHandle = SavedStateHandle()
        val firstVm = DevicesViewModel(repository, firstHandle)

        firstVm.openAddDeviceEditor()
        firstVm.updateEditorDraft {
            it.copy(
                name = "Office PC",
                macAddress = "de:ad:be:ef:10:20",
                broadcastAddress = "192.0.2.255",
                portText = "7",
                requestLabel = "Boot Office",
            )
        }

        // Simulate Android saving SavedStateHandle contents and recreating the ViewModel in a new process.
        val persistedEntries = firstHandle.keys().associateWith { key -> firstHandle.get<Any?>(key) }
        val restoredVm = DevicesViewModel(repository, SavedStateHandle(persistedEntries))

        val restoredDraft = restoredVm.editorDraft.value
        assertNotNull(restoredDraft)
        assertEquals("Office PC", restoredDraft?.name)
        assertEquals("de:ad:be:ef:10:20", restoredDraft?.macAddress)
        assertEquals("192.0.2.255", restoredDraft?.broadcastAddress)
        assertEquals("7", restoredDraft?.portText)
        assertEquals("Boot Office", restoredDraft?.requestLabel)

        // Saving the restored draft persists the device and clears SavedStateHandle.
        restoredVm.saveEditorDraft()
        advanceUntilIdle()

        assertNull(restoredVm.editorDraft.value)
        val savedDevices = repository.getDevices()
        assertEquals(1, savedDevices.size)
        assertEquals("Office PC", savedDevices.single().name)
        assertEquals("DE:AD:BE:EF:10:20", savedDevices.single().primaryWakeOnLan?.macAddress)
        assertEquals("192.0.2.255", savedDevices.single().primaryWakeOnLan?.broadcastAddress)
        assertEquals(7, savedDevices.single().primaryWakeOnLan?.port)
        assertEquals("Boot Office", savedDevices.single().primaryWakeOnLan?.label)
    }

    @Test
    fun editDraftSurvivesRecreationAndDismissClearsState() = runTest(testDispatcher) {
        val repository = createRepository(backgroundScope)
        val original = repository.addWakeOnLanDevice(
            name = "NAS",
            macAddress = "00:11:22:33:44:55",
            broadcastAddress = "192.0.2.255",
            port = 9,
        )

        val handle = SavedStateHandle()
        val vm = DevicesViewModel(repository, handle)
        vm.openEditDeviceEditor(original)
        vm.updateEditorDraft { it.copy(name = "NAS Updated", portText = "7") }

        val restored = DevicesViewModel(
            repository,
            SavedStateHandle(handle.keys().associateWith { handle.get<Any?>(it) }),
        )
        assertEquals(original.id, restored.editorDraft.value?.editingDeviceId)
        assertEquals("NAS Updated", restored.editorDraft.value?.name)
        assertEquals("7", restored.editorDraft.value?.portText)

        restored.dismissEditor()
        assertNull(restored.editorDraft.value)
    }
}
