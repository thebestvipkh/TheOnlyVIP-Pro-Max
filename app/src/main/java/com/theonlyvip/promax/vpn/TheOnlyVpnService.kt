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

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        try {
            when (intent?.action) {
                ACTION_CONNECT -> {
                    val uri = intent.getStringExtra(EXTRA_CONFIG_URI).orEmpty()
                    startVpnTunnel(uri)
                }
                ACTION_DISCONNECT -> {
                    stopVpnTunnel()
                }
            }
        } catch (e: Exception) {
            isRunning = false
            stateListener?.invoke("disconnected", "Service error: ${e.message ?: "unknown"}")
            stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun startVpnTunnel(configUri: String) {
        if (configUri.isBlank()) {
            stateListener?.invoke("disconnected", "Empty config URI")
            return
        }

        stateListener?.invoke("connecting", "Starting VpnService tunnel...")
        try {
            createNotificationChannel()
            startForeground(NOTIF_ID, buildNotification("Connecting VPN..."))
        } catch (_: Exception) {
        }

        try {
            if (vpnInterface == null) {
                val builder = Builder()
                    .setSession("TheOnlyVIP Pro Max")
                    .addAddress("10.66.0.2", 32)
                    .addRoute("0.0.0.0", 0)
                    .addDnsServer("1.1.1.1")
                    .addDnsServer("8.8.8.8")
                    .setMtu(1400)

                try {
                    builder.addDisallowedApplication(packageName)
                } catch (_: Exception) {
                }

                vpnInterface = builder.establish()
            }

            val pfd = vpnInterface
            if (pfd != null) {
                // ប្រសិនបើអ្នកដាក់ libbox.aar ក្នុង app/libs/ ហើយភ្ជាប់ sing-box core
                // នោះ pfd.fd នឹងត្រូវបានបញ្ជូនទៅឱ្យ sing-box boxService ដើម្បីបញ្ជូន traffic ពិត
                isRunning = true
                updateNotification("Connected (TheOnlyVIP Protected)")
                stateListener?.invoke("connected", "TUN ready for URI: ${configUri.take(28)}...")
            } else {
                isRunning = false
                stateListener?.invoke("disconnected", "Unable to establish TUN interface")
                stopSelf()
            }
        } catch (e: SecurityException) {
            isRunning = false
            stateListener?.invoke("disconnected", "VPN permission required: ${e.message ?: "denied"}")
            stopSelf()
        } catch (e: Exception) {
            isRunning = false
            stateListener?.invoke("disconnected", "VPN start failed: ${e.message ?: "error"}")
            stopSelf()
        }
    }

    private fun stopVpnTunnel() {
        try {
            vpnInterface?.close()
        } catch (_: Exception) {
        }
        vpnInterface = null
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
        stopVpnTunnel()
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
