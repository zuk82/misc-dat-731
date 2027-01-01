package com.example.asu.tile

import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.example.asu.core.DiagnosticLog as Log
import android.widget.Toast
import androidx.annotation.RequiresApi
import com.example.asu.R
import com.example.asu.accessibility.ASuAccessibilityService

@RequiresApi(Build.VERSION_CODES.N)
class AsuTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        updateTileState()
    }

    override fun onClick() {
        super.onClick()
        val svc = ASuAccessibilityService.instance
        if (svc == null) {
            Toast.makeText(this, "aSu: aksesibilitas belum aktif", Toast.LENGTH_SHORT).show()
            return
        }
        svc.toggleBubble()
        updateTileState()
    }

    private fun updateTileState() {
        val tile = qsTile ?: return
        val connected = ASuAccessibilityService.instance != null
        tile.state = if (connected) Tile.STATE_INACTIVE else Tile.STATE_UNAVAILABLE
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = if (connected) "siap" else "aksesibilitas mati"
        }
        tile.icon = Icon.createWithResource(this, R.drawable.ic_notification)
        tile.updateTile()
    }
}
