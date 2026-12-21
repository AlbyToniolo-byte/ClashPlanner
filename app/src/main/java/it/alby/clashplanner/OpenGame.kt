package it.alby.clashplanner

import android.app.Activity
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Bundle

/**
 * Tocco su un avviso o sul widget: chiude tutti gli avvisi e apre il gioco, o Clash Planner se il gioco manca.
 * È un'activity invisibile perché da Android 12 un receiver avviato da una notifica non può aprire app.
 */
class OpenGameActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Alarms.clear(this)
        val game = packageManager.getLaunchIntentForPackage(GAME)?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        startActivity(game ?: Intent(this, MainActivity::class.java))
        finish()
    }

    companion object {
        fun pending(context: Context): PendingIntent =
            PendingIntent.getActivity(context, 5, Intent(context, OpenGameActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
    }
}
