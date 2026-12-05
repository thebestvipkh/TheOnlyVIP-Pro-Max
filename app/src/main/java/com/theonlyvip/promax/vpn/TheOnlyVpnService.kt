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
import java.lang.reflect.Proxy

class TheOnlyVpnService : VpnService() {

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
    private var activeServiceInstance: Any? = null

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

    private fun createPlatformProxy(): Any {
        val platformClass = Class.forName("io.nekohasekai.libbox.PlatformInterface")
        return Proxy.newProxyInstance(platformClass.classLoader, arrayOf(platformClass)) { _, method, args ->
            when (method.name) {
                "openTun" -> {
                    val options = args?.firstOrNull()
                    openAndroidTun(options)
                }
                "autoDetectInterfaceControl" -> {
                    val fd = (args?.firstOrNull() as? Number)?.toInt() ?: -1
                    if (fd >= 0) {
                        try {
                            protect(fd)
                        } catch (_: Exception) {
                        }
                    }
                    Unit
                }
                "usePlatformAutoDetectInterfaceControl" -> true
                "useProcFS" -> false
                "underNetworkExtension" -> false
                "includeAllNetworks" -> false
                "findConnectionOwner" -> -1
                "uidByPackageName" -> -1
                "packageNameByUid" -> ""
                else -> {
                    when (method.returnType) {
                        java.lang.Boolean.TYPE -> false
                        java.lang.Integer.TYPE -> 0
                        java.lang.Long.TYPE -> 0L
                        String::class.java -> ""
                        else -> null
                    }
                }
            }
        }
    }

    private fun openAndroidTun(options: Any?): Int {
        var mtuVal = 1400
        if (options != null) {
            try {
                val mtuMethod = options.javaClass.getMethod("getMtu")
                val m = (mtuMethod.invoke(options) as? Number)?.toInt() ?: 1400
                if (m > 0) mtuVal = m
            } catch (_: Exception) {
            }
        }

        val builder = Builder()
            .setSession("TheOnlyVIP Pro Max")
            .setMtu(mtuVal)

        var addedAddress = false
        if (options != null) {
            try {
                val getInet4 = options.javaClass.getMethod("getInet4Address")
                val iter = getInet4.invoke(options)
                if (iter != null) {
                    val hasNextMethod = iter.javaClass.getMethod("hasNext")
                    val nextMethod = iter.javaClass.getMethod("next")
                    while (hasNextMethod.invoke(iter) == true) {
                        val prefix = nextMethod.invoke(iter)
                        if (prefix != null) {
                            val addr = prefix.javaClass.getMethod("address").invoke(prefix)?.toString()
                            val pfx = (prefix.javaClass.getMethod("prefix").invoke(prefix) as? Number)?.toInt()
                            if (!addr.isNullOrBlank() && pfx != null) {
                                builder.addAddress(addr, pfx)
                                addedAddress = true
                            }
                        }
                    }
                }
            } catch (_: Exception) {
            }
        }

        if (!addedAddress) {
            builder.addAddress("172.19.0.1", 30)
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

                val setupOptsClass = Class.forName("io.nekohasekai.libbox.SetupOptions")
                val setupOpts = setupOptsClass.getDeclaredConstructor().newInstance()
                setupOptsClass.getMethod("setBasePath", String::class.java).invoke(setupOpts, baseDir)
                setupOptsClass.getMethod("setWorkingPath", String::class.java).invoke(setupOpts, workDir)
                setupOptsClass.getMethod("setTempPath", String::class.java).invoke(setupOpts, workDir)

                val libboxClass = Class.forName("io.nekohasekai.libbox.Libbox")
                libboxClass.getMethod("setup", setupOptsClass).invoke(null, setupOpts)

                val jsonConfig = SingBoxConfigBuilder.buildConfigFromUri(configUri)
                val platformProxy = createPlatformProxy()
                val platformInterfaceClass = Class.forName("io.nekohasekai.libbox.PlatformInterface")

                val service = libboxClass
                    .getMethod("newService", String::class.java, platformInterfaceClass)
                    .invoke(null, jsonConfig, platformProxy)

                service.javaClass.getMethod("start").invoke(service)
                activeServiceInstance = service

                isRunning = true
                updateNotification("Connected (TheOnlyVIP Protected)")
                stateListener?.invoke("connected", "Connected with real sing-box core!")
            } catch (e: Exception) {
                val realCause = e.cause?.message ?: e.message ?: "failed"
                isRunning = false
                stopBoxOnly()
                closeTun()
                stateListener?.invoke("disconnected", "VPN error: $realCause")
                stopSelf()
            }
        }.start()
    }

    private fun stopBoxOnly() {
        val svc = activeServiceInstance
        activeServiceInstance = null
        if (svc != null) {
            try {
                svc.javaClass.getMethod("close").invoke(svc)
            } catch (_: Exception) {
            }
        }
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
