package com.nexora.vpn

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import android.util.Log
import io.nekohasekai.libbox.BoxService
import io.nekohasekai.libbox.InterfaceUpdateListener
import io.nekohasekai.libbox.Libbox
import io.nekohasekai.libbox.NetworkInterfaceIterator
import io.nekohasekai.libbox.PlatformInterface
import io.nekohasekai.libbox.SetupOptions
import io.nekohasekai.libbox.StringIterator
import io.nekohasekai.libbox.TunOptions
import io.nekohasekai.libbox.WIFIState
import java.io.File
import java.net.Inet6Address
import java.util.Collections
import java.util.concurrent.Executors
import io.nekohasekai.libbox.NetworkInterface as BoxNetworkInterface
import io.nekohasekai.libbox.Notification as BoxNotification
import java.net.NetworkInterface as JavaNetworkInterface

class NexoraVpnService : VpnService(), PlatformInterface {

    companion object {
        const val ACTION_START = "com.nexora.vpn.START"
        const val ACTION_STOP = "com.nexora.vpn.STOP"

        private const val CHANNEL_ID = "nexora_vpn"
        private const val NOTIFICATION_ID = 7
        private const val TAG = "NexoraVpn"

        private val executor = Executors.newSingleThreadExecutor()
        private val setupLock = Any()

        @Volatile
        private var libboxReady = false
    }

    private var box: BoxService? = null
    private var tunDescriptor: ParcelFileDescriptor? = null

    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private var monitorListener: InterfaceUpdateListener? = null

    // ---------------------------------------------------------------- жизненный цикл

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopVpn()
            return START_NOT_STICKY
        }

        startForegroundCompat()

        val config = VpnRuntime.pendingConfig
        if (config == null) {
            VpnRuntime.fail("Нет конфигурации для запуска")
            stopForegroundAndSelf()
            return START_NOT_STICKY
        }
        VpnRuntime.pendingConfig = null

        executor.execute { startBox(config) }
        return START_NOT_STICKY
    }

    override fun onRevoke() {
        stopVpn()
    }

    override fun onDestroy() {
        closeBox()
        if (VpnRuntime.state.value.phase != Phase.Idle) VpnRuntime.setIdle()
        super.onDestroy()
    }

    private fun startBox(config: String) {
        try {
            if (box != null) return
            ensureSetup()
            val service = Libbox.newService(config, this)
            service.start()
            box = service
            VpnRuntime.setConnected()
        } catch (e: Throwable) {
            Log.e(TAG, "start failed", e)
            closeBox()
            VpnRuntime.fail(friendly(e))
            stopForegroundAndSelf()
        }
    }

    private fun stopVpn() {
        VpnRuntime.setDisconnecting()
        executor.execute {
            closeBox()
            VpnRuntime.setIdle()
            stopForegroundAndSelf()
        }
    }

    private fun closeBox() {
        try {
            box?.close()
        } catch (e: Throwable) {
            Log.w(TAG, "close failed", e)
        }
        box = null
        try {
            tunDescriptor?.close()
        } catch (e: Throwable) {
            // уже закрыт
        }
        tunDescriptor = null
    }

    private fun stopForegroundAndSelf() {
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun ensureSetup() {
        if (libboxReady) return
        synchronized(setupLock) {
            if (libboxReady) return
            val options = SetupOptions()
            options.setBasePath(filesDir.path)
            options.setWorkingPath(File(filesDir, "work").path)
            options.setTempPath(cacheDir.path)
            options.setFixAndroidStack(Build.VERSION.SDK_INT in 26..28)
            Libbox.setup(options)
            libboxReady = true
        }
    }

    private fun friendly(e: Throwable): String {
        val text = e.message ?: e.javaClass.simpleName
        return if (text.length > 220) text.take(220) + "…" else text
    }

    private fun startForegroundCompat() {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "VPN", NotificationManager.IMPORTANCE_LOW)
        )

        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        val stop = PendingIntent.getService(
            this, 1,
            Intent(this, NexoraVpnService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE
        )

        @Suppress("DEPRECATION")
        val notification = android.app.Notification.Builder(this, CHANNEL_ID)
            .setContentTitle("NEXORA")
            .setContentText("VPN работает")
            .setSmallIcon(android.R.drawable.ic_lock_lock)
            .setContentIntent(open)
            .setOngoing(true)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Отключить", stop)
            .build()

        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    // ---------------------------------------------------------------- PlatformInterface

    override fun usePlatformAutoDetectInterfaceControl(): Boolean = true

    override fun autoDetectInterfaceControl(fd: Int) {
        if (!protect(fd)) Log.w(TAG, "protect($fd) failed")
    }

    override fun openTun(options: TunOptions): Int {
        if (prepare(this) != null) throw IllegalStateException("android: missing vpn permission")

        val builder = Builder()
            .setSession("NEXORA")
            .setMtu(options.getMTU())

        val inet4 = options.getInet4Address()
        while (inet4.hasNext()) {
            val p = inet4.next()
            builder.addAddress(p.address(), p.prefix())
        }
        val inet6 = options.getInet6Address()
        while (inet6.hasNext()) {
            val p = inet6.next()
            builder.addAddress(p.address(), p.prefix())
        }

        if (options.getAutoRoute()) {
            builder.addDnsServer(options.getDNSServerAddress().getValue())

            val v4Address = options.getInet4RouteAddress()
            if (v4Address.hasNext()) {
                while (v4Address.hasNext()) {
                    val p = v4Address.next()
                    builder.addRoute(p.address(), p.prefix())
                }
            } else {
                val v4Range = options.getInet4RouteRange()
                while (v4Range.hasNext()) {
                    val p = v4Range.next()
                    builder.addRoute(p.address(), p.prefix())
                }
            }

            val v6Address = options.getInet6RouteAddress()
            if (v6Address.hasNext()) {
                while (v6Address.hasNext()) {
                    val p = v6Address.next()
                    builder.addRoute(p.address(), p.prefix())
                }
            } else {
                val v6Range = options.getInet6RouteRange()
                while (v6Range.hasNext()) {
                    val p = v6Range.next()
                    builder.addRoute(p.address(), p.prefix())
                }
            }

            val include = options.getIncludePackage()
            while (include.hasNext()) builder.addAllowedApplication(include.next())
            val exclude = options.getExcludePackage()
            while (exclude.hasNext()) builder.addDisallowedApplication(exclude.next())
        }

        val descriptor = builder.establish()
            ?: throw IllegalStateException("android: the application is not prepared or is revoked")
        tunDescriptor = descriptor
        return descriptor.fd
    }

    override fun writeLog(message: String) {
        Log.d(TAG, message)
    }

    override fun useProcFS(): Boolean = false

    override fun findConnectionOwner(
        ipProtocol: Int,
        sourceAddress: String,
        sourcePort: Int,
        destinationAddress: String,
        destinationPort: Int
    ): Int = throw UnsupportedOperationException("process rules are not supported")

    override fun packageNameByUid(uid: Int): String = ""

    override fun uidByPackageName(packageName: String): Int =
        throw UnsupportedOperationException("process rules are not supported")

    override fun usePlatformDefaultInterfaceMonitor(): Boolean = true

    override fun startDefaultInterfaceMonitor(listener: InterfaceUpdateListener) {
        monitorListener = listener
        val manager = getSystemService(ConnectivityManager::class.java)

        val request = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
            .build()

        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) = publishDefaultInterface()
            override fun onLost(network: Network) = publishDefaultInterface()
            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) =
                publishDefaultInterface()
        }
        networkCallback = callback
        manager.registerNetworkCallback(request, callback)
        publishDefaultInterface()
    }

    override fun closeDefaultInterfaceMonitor(listener: InterfaceUpdateListener) {
        networkCallback?.let {
            try {
                getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(it)
            } catch (e: Exception) {
                // уже снят
            }
        }
        networkCallback = null
        monitorListener = null
    }

    @Suppress("DEPRECATION")
    private fun publishDefaultInterface() {
        val listener = monitorListener ?: return
        val manager = getSystemService(ConnectivityManager::class.java)

        var best: Network? = null
        var bestScore = -1
        for (network in manager.allNetworks) {
            val caps = manager.getNetworkCapabilities(network) ?: continue
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) continue
            if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) continue

            var score = 0
            if (caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) score += 10
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) score += 3
            else if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) score += 2
            else if (caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) score += 1

            if (score > bestScore) {
                bestScore = score
                best = network
            }
        }

        val name = best?.let { manager.getLinkProperties(it)?.interfaceName }
        if (name == null) {
            listener.updateDefaultInterface("", -1)
            return
        }
        val index = try {
            JavaNetworkInterface.getByName(name)?.index ?: -1
        } catch (e: Exception) {
            -1
        }
        listener.updateDefaultInterface(name, index)
    }

    override fun usePlatformInterfaceGetter(): Boolean = true

    override fun getInterfaces(): NetworkInterfaceIterator {
        val result = ArrayList<BoxNetworkInterface>()
        val all = JavaNetworkInterface.getNetworkInterfaces()
        val list = if (all == null) emptyList() else Collections.list(all)

        for (ni in list) {
            val item = BoxNetworkInterface()
            item.setIndex(ni.index)
            item.setMTU(ni.mtu)
            item.setName(ni.name)

            val addresses = ArrayList<String>()
            for (address in ni.interfaceAddresses) {
                val ip = address.address ?: continue
                var host = ip.hostAddress ?: continue
                if (ip is Inet6Address) host = host.substringBefore('%')
                addresses.add(host + "/" + address.networkPrefixLength)
            }
            item.setAddresses(StringList(addresses))

            var flags = 0
            if (ni.isUp) flags = flags or 0x1 or 0x40          // IFF_UP | IFF_RUNNING
            if (ni.isLoopback) flags = flags or 0x8            // IFF_LOOPBACK
            if (ni.isPointToPoint) flags = flags or 0x10       // IFF_POINTOPOINT
            if (ni.supportsMulticast()) flags = flags or 0x1000 // IFF_MULTICAST
            if (!ni.isLoopback && !ni.isPointToPoint) flags = flags or 0x2 // IFF_BROADCAST
            item.setFlags(flags)

            result.add(item)
        }
        return InterfaceList(result)
    }

    override fun underNetworkExtension(): Boolean = false

    override fun includeAllNetworks(): Boolean = false

    override fun readWIFIState(): WIFIState? = null

    override fun clearDNSCache() {
        // На Android достаточно перезапуска соединений ядром.
    }

    override fun sendNotification(notification: BoxNotification) {
        // Уведомления ядра не используются.
    }

    private class InterfaceList(private val items: List<BoxNetworkInterface>) : NetworkInterfaceIterator {
        private var position = 0
        override fun hasNext(): Boolean = position < items.size
        override fun next(): BoxNetworkInterface = items[position++]
    }

    private class StringList(private val items: List<String>) : StringIterator {
        private var position = 0
        override fun len(): Int = items.size - position
        override fun hasNext(): Boolean = position < items.size
        override fun next(): String = items[position++]
    }
}
