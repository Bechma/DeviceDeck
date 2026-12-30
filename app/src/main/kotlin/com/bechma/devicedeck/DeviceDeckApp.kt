package com.bechma.devicedeck

import android.app.Application
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.util.Log
import androidx.datastore.core.DataStore
import androidx.datastore.core.DataStoreFactory
import androidx.datastore.dataStoreFile
import com.bechma.devicedeck.data.DeviceRepository
import com.bechma.devicedeck.data.DevicesCatalogSerializer
import com.bechma.devicedeck.domain.DefaultUdpPacketSender
import com.bechma.devicedeck.domain.DeviceRequestDispatcher
import com.bechma.devicedeck.domain.DevicesCatalog
import com.bechma.devicedeck.domain.LocalIpv4Subnet
import com.bechma.devicedeck.domain.WakeOnLanHandler
import java.net.Inet4Address

class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    private val devicesDataStore: DataStore<DevicesCatalog> = DataStoreFactory.create(
        serializer = DevicesCatalogSerializer,
        produceFile = { appContext.dataStoreFile("devices_catalog.json") },
    )

    val wakeOnLanHandler: WakeOnLanHandler = WakeOnLanHandler(
        udpPacketSender = DefaultUdpPacketSender(
            bindLocalSocket = { socket ->
                findActiveLanNetwork(appContext)?.bindSocket(socket)
            },
            localSubnetsProvider = {
                discoverAndroidLanSubnets(appContext)
            },
            logger = if (BuildConfig.DEBUG) {
                { message -> Log.i("DeviceDeckWoL", message) }
            } else {
                null
            },
        ),
    )

    companion object {
        private fun findActiveLanNetwork(context: Context): Network? {
            val cm = context.getSystemService(ConnectivityManager::class.java) ?: return null
            val active = cm.activeNetwork
            if (active != null && isLanNetwork(cm, active)) {
                return active
            }
            @Suppress("DEPRECATION")
            return cm.allNetworks.firstOrNull { isLanNetwork(cm, it) }
        }

        private fun isLanNetwork(cm: ConnectivityManager, network: Network): Boolean {
            val caps = cm.getNetworkCapabilities(network) ?: return false
            return !caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) &&
                (
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                        caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
                    )
        }

        private fun discoverAndroidLanSubnets(context: Context): List<LocalIpv4Subnet> {
            val cm = context.getSystemService(ConnectivityManager::class.java) ?: return emptyList()
            val candidates = LinkedHashSet<Network>()
            cm.activeNetwork?.let { if (isLanNetwork(cm, it)) candidates.add(it) }
            @Suppress("DEPRECATION")
            cm.allNetworks.forEach { if (isLanNetwork(cm, it)) candidates.add(it) }

            val subnets = mutableListOf<LocalIpv4Subnet>()
            for (network in candidates) {
                val linkProps = cm.getLinkProperties(network) ?: continue
                for (linkAddr in linkProps.linkAddresses) {
                    val ipv4 = linkAddr.address as? Inet4Address ?: continue
                    if (ipv4.isLoopbackAddress) continue
                    LocalIpv4Subnet.fromAddressAndPrefix(ipv4, linkAddr.prefixLength)
                        ?.let(subnets::add)
                }
            }
            return subnets
        }
    }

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
