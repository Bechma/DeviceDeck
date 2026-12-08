package com.devicedeck.app

import android.app.Application
import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.DataStoreFactory
import androidx.datastore.dataStoreFile
import com.devicedeck.app.data.DeviceRepository
import com.devicedeck.app.data.DevicesCatalogSerializer
import com.devicedeck.app.domain.DeviceRequestDispatcher
import com.devicedeck.app.domain.DevicesCatalog
import com.devicedeck.app.domain.WakeOnLanHandler

class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    private val devicesDataStore: DataStore<DevicesCatalog> = DataStoreFactory.create(
        serializer = DevicesCatalogSerializer,
        produceFile = { appContext.dataStoreFile("devices_catalog.json") },
    )

    val wakeOnLanHandler: WakeOnLanHandler = WakeOnLanHandler()

    val requestDispatcher: DeviceRequestDispatcher = DeviceRequestDispatcher(
        handlers = listOf(wakeOnLanHandler),
    )

    val deviceRepository: DeviceRepository = DeviceRepository(
        dataStore = devicesDataStore,
        wakeOnLanHandler = wakeOnLanHandler,
        dispatcher = requestDispatcher,
    )
}

class DeviceDeckApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}

val Context.appContainer: AppContainer
    get() = (applicationContext as DeviceDeckApp).container
