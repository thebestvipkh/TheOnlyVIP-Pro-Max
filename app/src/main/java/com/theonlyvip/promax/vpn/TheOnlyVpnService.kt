package com.theonlyvip.promax.vpn

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import androidx.core.app.NotificationCompat
import com.theonlyvip.promax.MainActivity
import io.nekohasekai.libbox.BoxService
import io.nekohasekai.libbox.InterfaceUpdateListener
import io.nekohasekai.libbox.Libbox
import io.nekohasekai.libbox.LocalDNSTransport
import io.nekohasekai.libbox.NetworkInterfaceIterator
import io.nekohasekai.libbox.PlatformInterface
import io.nekohasekai.libbox.SetupOptions
import io.nekohasekai.libbox.StringIterator
import io.nekohasekai.libbox.TunOptions
import io.nekohasekai.libbox.WIFIState

class TheOnlyVpnService : VpnService(), PlatformInterface {

    companion object {
        const val ACTION_CONNECT = "com.theonlyvip.promax.ACTION_CONNECT"
        const val ACTION_DISCONNECT = "com.theonlyvip.promax.ACTION_DISCONNECT"
        const val EXTRA_CONFIG_URI = "EXTRA_CONFIG_URI"
        const val CHANNEL_ID = "theonlyvip_vpn_channel"
        const val NOTIF_ID = 1001

        @Volatile
        var isRunning = false

        var stateListener: ((state: String, message: String) -> Unit)? = null
    }

    private var vpnInterface: ParcelFileDescriptor? = null
    private var boxService: BoxService? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        try {
            when (intent?.action) {
                ACTION_CONNECT -> {
                    val uri = intent.getStringExtra(EXTRA_CONFIG_URI).orEmpty()
                    startRealVpn(uri)
                }
                ACTION_DISCONNECT -> {
                    stopRealVpn()
                }
            }
        } catch (e: Exception) {
            isRunning = false
            stateListener?.invoke("disconnected", "Service error: ${e.message ?: "unknown"}")
            stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun startRealVpn(configUri: String) {
        if (configUri.isBlank()) {
            stateListener?.invoke("disconnected", "Empty config URI")
            return
        }

        stateListener?.invoke("connecting", "Initializing sing-box core...")
        try {
            createNotificationChannel()
            startForeground(NOTIF_ID, buildNotification("Connecting VPN..."))
        } catch (_: Exception) {
        }

        Thread {
            try {
                stopBoxOnly()

                val baseDir = filesDir.absolutePath
                val workDir = cacheDir.absolutePath
                Libbox.setup(SetupOptions().apply {
                    basePath = baseDir
                    workingPath = workDir
                    tempPath = workDir
                })

                val jsonConfig = SingBoxConfigBuilder.buildConfigFromUri(configUri)
                val service = Libbox.newService(jsonConfig, this)
                service.start()
                boxService = service

                isRunning = true
                updateNotification("Connected (TheOnlyVIP Protected)")
                stateListener?.invoke("connected", "Connected with real sing-box core!")
            } catch (e: Exception) {
                isRunning = false
                stopBoxOnly()
                closeTun()
                stateListener?.invoke("disconnected", "VPN error: ${e.message ?: "failed"}")
                stopSelf()
            }
        }.start()
    }

    override fun openTun(options: TunOptions): Int {
        val builder = Builder()
            .setSession("TheOnlyVIP Pro Max")
            .setMtu(options.mtu)

        val inet4 = options.inet4Address
        while (inet4.hasNext()) {
            val prefix = inet4.next()
            builder.addAddress(prefix.address(), prefix.prefix())
        }

        builder.addRoute("0.0.0.0", 0)
        builder.addDnsServer("1.1.1.1")
        builder.addDnsServer("8.8.8.8")

        try {
            builder.addDisallowedApplication(packageName)
        } catch (_: Exception) {
        }

        val pfd = builder.establish() ?: throw IllegalStateException("Failed to establish TUN")
        vpnInterface = pfd
        return pfd.fd
    }

    override fun autoDetectInterfaceControl(fd: Int) {
        protect(fd)
    }

    override fun usePlatformAutoDetectInterfaceControl(): Boolean = true
    override fun useProcFS(): Boolean = false

    override fun findConnectionOwner(
        ipProtocol: Int,
        sourceAddress: String,
        sourcePort: Int,
        destinationAddress: String,
        destinationPort: Int
    ): Int = -1

    override fun packageNameByUid(uid: Int): String = ""
    override fun uidByPackageName(packageName: String): Int = -1
    override fun startDefaultInterfaceMonitor(listener: InterfaceUpdateListener) {}
    override fun closeDefaultInterfaceMonitor(listener: InterfaceUpdateListener) {}
    override fun getInterfaces(): NetworkInterfaceIterator? = null
    override fun underNetworkExtension(): Boolean = false
    override fun includeAllNetworks(): Boolean = false
    override fun readWIFIState(): WIFIState? = null
    override fun clearDNSCache() {}
    override fun sendNotification(notification: io.nekohasekai.libbox.Notification) {}
    override fun writeLog(message: String) {}
    override fun localDNSTransport(): LocalDNSTransport? = null
    override fun systemCertificates(): StringIterator? = null

    private fun stopBoxOnly() {
        try {
            boxService?.close()
        } catch (_: Exception) {
        }
        boxService = null
    }

    private fun closeTun() {
        try {
            vpnInterface?.close()
        } catch (_: Exception) {
        }
        vpnInterface = null
    }

    private fun stopRealVpn() {
        stopBoxOnly()
        closeTun()
        isRunning = false
        stateListener?.invoke("disconnected", "VpnService disconnected")
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                stopForeground(STOP_FOREGROUND_REMOVE)
            } else {
                @Suppress("DEPRECATION")
                stopForeground(true)
            }
        } catch (_: Exception) {
        }
        stopSelf()
    }

    override fun onDestroy() {
        stopRealVpn()
        super.onDestroy()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "TheOnlyVIP VPN Service",
                NotificationManager.IMPORTANCE_LOW
            )
            val manager = getSystemService(NotificationManager::class.java)
            manager?.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(text: String): Notification {
        val intent = Intent(this, MainActivity::class.java)
        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("TheOnlyVIP Pro Max")
            .setContentText(text)
            .setSmallIcon(android.R.drawable.ic_lock_idle_lock)
            .setContentIntent(pendingIntent)
            .setOngoing(true)
            .build()
    }

    private fun updateNotification(text: String) {
        try {
            val manager = getSystemService(NotificationManager::class.java)
            manager?.notify(NOTIF_ID, buildNotification(text))
        } catch (_: Exception) {
        }
    }
}
