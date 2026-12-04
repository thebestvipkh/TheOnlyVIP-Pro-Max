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
        when (intent?.action) {
            ACTION_CONNECT -> {
                val uri = intent.getStringExtra(EXTRA_CONFIG_URI).orEmpty()
                startVpnTunnel(uri)
            }
            ACTION_DISCONNECT -> {
                stopVpnTunnel()
            }
        }
        return START_STICKY
    }

    private fun startVpnTunnel(configUri: String) {
        if (configUri.isBlank()) {
            stateListener?.invoke("disconnected", "Config URI ទទេ មិនអាចភ្ជាប់បានទេ")
            return
        }

        stateListener?.invoke("connecting", "កំពុងបើក VpnService Tunnel...")
        createNotificationChannel()
        startForeground(NOTIF_ID, buildNotification("កំពុងភ្ជាប់ VPN..."))

        try {
            if (vpnInterface == null) {
                val builder = Builder()
                    .setSession("TheOnlyVIP Pro Max")
                    .addAddress("10.66.0.2", 32)
                    .addRoute("0.0.0.0", 0)
                    .addDnsServer("1.1.1.1")
                    .addDnsServer("8.8.8.8")
                    .setMtu(1400)

                builder.addDisallowedApplication(packageName)
                vpnInterface = builder.establish()
            }

            if (vpnInterface != null) {
                isRunning = true
                updateNotification("បានភ្ជាប់ (TheOnlyVIP Protected)")
                stateListener?.invoke("connected", "បានភ្ជាប់ VpnService ជោគជ័យ")
            } else {
                isRunning = false
                stateListener?.invoke("disconnected", "មិនអាចបង្កើត TUN interface បានទេ")
                stopSelf()
            }
        } catch (e: Exception) {
            isRunning = false
            stateListener?.invoke("disconnected", "បរាជ័យក្នុងការបើក VPN: ${e.message}")
            stopSelf()
        }
    }

    private fun stopVpnTunnel() {
        try {
            vpnInterface?.close()
            vpnInterface = null
        } catch (_: Exception) {
        }
        isRunning = false
        stateListener?.invoke("disconnected", "បានផ្តាច់ VpnService")
        stopForeground(STOP_FOREGROUND_REMOVE)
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
            manager.createNotificationChannel(channel)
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
        val manager = getSystemService(NotificationManager::class.java)
        manager.notify(NOTIF_ID, buildNotification(text))
    }
}
