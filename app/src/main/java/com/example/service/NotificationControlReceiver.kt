package com.example.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.VpnService
import android.os.Build
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.data.AdBlockRepository

/**
 * Handles the buttons on the AdBlock notifications:
 *  - Turn the VPN on (from the "off" notification) / off
 *  - Turn blocking on/off while the VPN stays up (pass-through mode)
 *  - Switch the active DNS profile to one of the three favourites
 */
class NotificationControlReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        AdBlockRepository.init(context)
        when (intent.action) {
            ACTION_TURN_ON -> {
                if (VpnService.prepare(context) == null) {
                    val start = Intent(context, AdBlockVpnService::class.java).apply {
                        action = AdBlockVpnService.ACTION_START
                    }
                    ContextCompat.startForegroundService(context, start)
                } else {
                    // Consent not granted yet — only the app can show that dialog.
                    val launch = Intent(context, MainActivity::class.java).apply {
                        action = MainActivity.ACTION_TOGGLE
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK
                    }
                    context.startActivity(launch)
                }
            }
            ACTION_TURN_OFF -> {
                val stop = Intent(context, AdBlockVpnService::class.java).apply {
                    action = AdBlockVpnService.ACTION_STOP
                }
                context.startService(stop)
            }
            ACTION_TOGGLE_BLOCKING -> {
                AdBlockRepository.setBlockingEnabled(!AdBlockRepository.isBlockingEnabled())
                refreshRunningNotification(context)
                AdBlockTileService.requestAllUpdates(context)
            }
            ACTION_SET_FAVOURITE -> {
                val slot = intent.getIntExtra(EXTRA_SLOT, -1)
                val favs = AdBlockRepository.state.value.favouriteProviderIds
                if (slot in favs.indices) {
                    AdBlockRepository.setActiveProvider(favs[slot])
                }
                refreshRunningNotification(context)
                AdBlockTileService.requestAllUpdates(context)
            }
        }
    }

    private fun refreshRunningNotification(context: Context) {
        if (!AdBlockRepository.state.value.isVpnActive) return
        val refresh = Intent(context, AdBlockVpnService::class.java).apply {
            action = AdBlockVpnService.ACTION_REFRESH_NOTIFICATION
        }
        context.startService(refresh)
    }

    companion object {
        const val ACTION_TURN_ON = "com.aistudio.adblocker.shield.NOTIF_TURN_ON"
        const val ACTION_TURN_OFF = "com.aistudio.adblocker.shield.NOTIF_TURN_OFF"
        const val ACTION_TOGGLE_BLOCKING = "com.aistudio.adblocker.shield.NOTIF_TOGGLE_BLOCKING"
        const val ACTION_SET_FAVOURITE = "com.aistudio.adblocker.shield.NOTIF_SET_FAVOURITE"
        const val EXTRA_SLOT = "extra_slot"

        fun pendingIntent(context: Context, action: String, requestCode: Int, slot: Int = -1): PendingIntent {
            val intent = Intent(context, NotificationControlReceiver::class.java).apply {
                this.action = action
                if (slot >= 0) putExtra(EXTRA_SLOT, slot)
            }
            return PendingIntent.getBroadcast(
                context,
                requestCode,
                intent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
        }
    }
}

/**
 * The persistent "AdBlock is off" notification, posted when the VPN stops
 * so protection can be turned back on straight from the pull-down shade.
 */
object OffNotification {

    private const val CHANNEL_ID = "adblock_off_channel"
    const val NOTIFICATION_ID = 1002

    fun post(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "AdBlock Off Reminder",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Shown while AdBlock is off, with a button to turn it back on"
                setShowBadge(false)
            }
            manager.createNotificationChannel(channel)
        }

        val openApp = PendingIntent.getActivity(
            context,
            20,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
            },
            PendingIntent.FLAG_IMMUTABLE
        )
        val turnOn = NotificationControlReceiver.pendingIntent(
            context,
            NotificationControlReceiver.ACTION_TURN_ON,
            21
        )

        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(context, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(context)
        }
        val notification = builder
            .setContentTitle("AdBlock is off")
            .setContentText("Ads and trackers are not being blocked right now")
            .setSmallIcon(R.drawable.ic_tile_shield)
            .setContentIntent(openApp)
            .setOngoing(true)
            .addAction(
                Notification.Action.Builder(null, "Turn On", turnOn).build()
            )
            .build()
        try {
            manager.notify(NOTIFICATION_ID, notification)
        } catch (e: SecurityException) {
            // Notifications not permitted — nothing to post.
        }
    }

    fun cancel(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        manager.cancel(NOTIFICATION_ID)
    }
}
