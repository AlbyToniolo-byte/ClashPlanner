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
        val store = Store(this)
        val since = intent.getLongExtra(SINCE, 0)
        val copied = store.clipTime()
        if (copied == null && left > 0) {
            handler.postDelayed({ attempt(left - 1) }, 150)
            return
        }
        // Aperta da sola: legge solo ciò che è stato copiato durante il gioco, mai il resto degli appunti.
        if (since > 0 && (copied == null || copied < since || !store.hasNewClip())) return finish()
        val result = runCatching { store.importClipboard() }
        if (since > 0 && result.getOrNull() in SILENT) return finish()
        val message = result.fold({ it.message }, { "Importazione non riuscita: ${it.message}" })
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
        finish()
    }

    // Se qualcosa la copre prima che abbia finito non deve restare aperta in attesa.
    override fun onStop() {
        super.onStop()
        finish()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    companion object {
        /** Inizio della visita al gioco, in millisecondi: presente solo quando la apre [ExitWatcher]. */
        const val SINCE = "since"
        private val SILENT = setOf(ImportResult.OLD, ImportResult.UNREADABLE, ImportResult.IMAGE, ImportResult.NOT_AN_EXPORT)
    }
}
