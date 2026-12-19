package it.alby.clashplanner

import android.annotation.SuppressLint
import android.app.Activity
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.widget.Toast

class ImportTile : TileService() {
    override fun onStartListening() {
        qsTile?.apply {
            state = Tile.STATE_INACTIVE
            updateTile()
        }
    }

    @SuppressLint("StartActivityAndCollapseDeprecated")
    override fun onClick() {
        val intent = Intent(this, ImportActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= 34) {
            startActivityAndCollapse(PendingIntent.getActivity(this, 2, intent, PendingIntent.FLAG_IMMUTABLE))
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }
}

/** Finestra trasparente: esiste solo per avere il focus necessario a leggere gli appunti, poi torna al gioco. */
class ImportActivity : Activity() {
    private val handler = Handler(Looper.getMainLooper())
    private var started = false

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus || started) return
        started = true
        attempt(left = 10)
    }

    // Mentre la tendina si chiude Android può negare ancora gli appunti: riprova per un secondo e mezzo.
    private fun attempt(left: Int) {
        val result = runCatching { Store(this).importClipboard() }
        if (result.getOrNull() == ImportResult.UNREADABLE && left > 0) {
            handler.postDelayed({ attempt(left - 1) }, 150)
            return
        }
        val message = result.fold({ it.message }, { "Importazione non riuscita: ${it.message}" })
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
        finish()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }
}
