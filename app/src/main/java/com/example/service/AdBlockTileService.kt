package com.example.service

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.VpnService
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.data.AdBlockRepository

/**
 * Quick Settings tile: one tap in the swipe-down panel toggles the
 * blocker. If VPN consent hasn't been granted yet, the tile opens the
 * app instead (only the app can show the system consent dialog).
 */
class AdBlockTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        refreshTile()
    }

    override fun onClick() {
        super.onClick()
        AdBlockRepository.init(applicationContext)
        val active = AdBlockRepository.state.value.isVpnActive
        when {
            active -> {
                val intent = Intent(this, AdBlockVpnService::class.java).apply {
                    action = AdBlockVpnService.ACTION_STOP
                }
                startService(intent)
            }
            VpnService.prepare(this) == null -> {
                val intent = Intent(this, AdBlockVpnService::class.java).apply {
                    action = AdBlockVpnService.ACTION_START
                }
                ContextCompat.startForegroundService(this, intent)
            }
            else -> {
                val launch = Intent(this, MainActivity::class.java).apply {
                    action = MainActivity.ACTION_TOGGLE
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK
                }
                @Suppress("DEPRECATION")
                unlockAndRun { startActivity(launch) }
            }
        }
        refreshTile()
    }

    private fun refreshTile() {
        val tile = qsTile ?: return
        val state = AdBlockRepository.state.value
        tile.state = if (state.isVpnActive) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = "AdBlock"
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
            tile.subtitle = when {
                !state.isVpnActive -> "Off"
                state.blockingEnabled -> "Blocking on"
                else -> "Blocking paused"
            }
        }
        tile.updateTile()
    }

    companion object {
        /** Asks the system to refresh the tile (no-op if the user hasn't added it). */
        fun requestUpdate(context: Context) {
            try {
                requestListeningState(
                    context,
                    ComponentName(context, AdBlockTileService::class.java)
                )
            } catch (e: Exception) {
                // Tile not placed yet — nothing to refresh.
            }
        }

        /** Refresh the main tile and all three favourite-profile tiles. */
        fun requestAllUpdates(context: Context) {
            requestUpdate(context)
            for (cls in listOf(
                Fav1TileService::class.java,
                Fav2TileService::class.java,
                Fav3TileService::class.java
            )) {
                try {
                    requestListeningState(context, ComponentName(context, cls))
                } catch (e: Exception) {
                    // Tile not placed yet — nothing to refresh.
                }
            }
        }
    }
}

/**
 * Quick Settings tiles for the three favourite DNS profiles. One tap in
 * the swipe-down panel switches the active profile — no need to open
 * the app. The tile for the profile currently in use shows as active.
 */
abstract class FavTileService : TileService() {

    abstract val slot: Int

    override fun onStartListening() {
        super.onStartListening()
        refreshTile()
    }

    override fun onClick() {
        super.onClick()
        AdBlockRepository.init(applicationContext)
        val favs = AdBlockRepository.state.value.favouriteProviderIds
        if (slot in favs.indices) {
            AdBlockRepository.setActiveProvider(favs[slot])
        }
        // If the VPN is running, its notification picks up the new profile.
        if (AdBlockRepository.state.value.isVpnActive) {
            val refresh = Intent(this, AdBlockVpnService::class.java).apply {
                action = AdBlockVpnService.ACTION_REFRESH_NOTIFICATION
            }
            startService(refresh)
        }
        AdBlockTileService.requestAllUpdates(applicationContext)
        refreshTile()
    }

    private fun refreshTile() {
        val tile = qsTile ?: return
        AdBlockRepository.init(applicationContext)
        val state = AdBlockRepository.state.value
        val favId = state.favouriteProviderIds.getOrElse(slot) { "" }
        val provider = AdBlockRepository.providerById(favId)
        tile.label = provider.shortName
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
            tile.subtitle = "Favourite ${slot + 1} · DNS"
        }
        tile.state = if (state.activeProviderId == favId && state.isVpnActive) {
            Tile.STATE_ACTIVE
        } else {
            Tile.STATE_INACTIVE
        }
        tile.updateTile()
    }
}

class Fav1TileService : FavTileService() {
    override val slot: Int = 0
}

class Fav2TileService : FavTileService() {
    override val slot: Int = 1
}

class Fav3TileService : FavTileService() {
    override val slot: Int = 2
}
