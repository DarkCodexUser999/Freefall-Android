package freefall.android

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

/** Opens the bar from Quick Settings, or the setup screen while Freefall is off. */
class StartTile : TileService() {
    override fun onStartListening() {
        qsTile?.apply {
            state = if (FreefallService.instance != null && !Settings(this@StartTile).off) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
            updateTile()
        }
    }

    override fun onClick() {
        val service = FreefallService.instance
        if (service == null || Settings(this).off) openSetup() else service.openFromTile()
    }

    @SuppressLint("StartActivityAndCollapseDeprecated") // The replacement only exists from Android 14.
    private fun openSetup() {
        val intent = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startActivityAndCollapse(PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE))
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }
}
