package it.alby.clashplanner

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap

object Alarms {
    private const val CHANNEL = "timers"

    /** Un solo allarme, per la prossima scadenza tra timer, guerra e classificata: quando scatta prepara il successivo. */
    fun schedule(context: Context) {
        val store = Store(context)
        val manager = context.getSystemService(AlarmManager::class.java)
        val intent = PendingIntent.getBroadcast(
            context, 0, Intent(context, AlarmReceiver::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val online = OnlineStore(context).load()
        val notices = listOfNotNull(online?.war?.noticeAt(), online?.ranked?.run { noticeAt(Leagues(context).attacks(leagueId)) })
        val next = (notices.filter { it > store.notifiedUntil } + listOfNotNull(store.load()?.nextEnd(store.notifiedUntil))).minOrNull()
        if (next == null) manager.cancel(intent)
        else manager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next * 1000, intent)
    }

    fun notifyFinished(context: Context) {
        val store = Store(context)
        val now = now()
        val since = store.notifiedUntil
        val village = store.load()
        val done = village?.finishedBetween(since, now).orEmpty()
        store.notifiedUntil = now
        val online = OnlineStore(context).load()
        fun due(at: Long?) = at != null && at in (since + 1)..now
        online?.war?.takeIf { it.end > now && due(it.noticeAt()) }?.let { war ->
            notify(context, "WAR", war.end, "Guerra contro ${war.opponent}", warLine(war, now))
        }
        online?.ranked?.takeIf { it.season + WEEK > now }?.let { r ->
            val leagues = Leagues(context)
            val total = leagues.attacks(r.leagueId)
            if (!due(r.noticeAt(total))) return@let
            val left = total - (r.attacks ?: 0)
            val text = listOfNotNull("La settimana finisce ${clock(r.season + WEEK)}", r.zone(leagues)?.distances()).joinToString("\n")
            notify(context, "RANKED", r.season, "Classificata: $left ${if (left == 1) "attacco" else "attacchi"} da fare", text, Pictures.of(context, r.leagueId))
        }
        if (village == null || done.isEmpty()) return
        val names = Names(context)
        for ((slot, timers) in done.groupBy { it.slot }) {
            val helper = slot == Slot.HELPER
            val finished = timers.map { if (helper) names[it.id] else "${names[it.id]} → livello ${it.level + 1}" }
            val first = timers.first()
            notify(
                context, slot.name, first.endsAt, if (helper) "Aiutanti disponibili" else "${slot.label}: finito", finished.joinToString("\n"),
                Pictures.of(context, first.id, first.level + 1), finished.joinToString(", "),
            )
        }
    }

    /** Aprendo l'app si vede già tutto. Resta la notifica dell'importazione automatica, l'unica senza tag: Android la richiede. */
    fun clear(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java)
        for (n in manager.activeNotifications) if (n.tag != null) manager.cancel(n.tag, n.id)
    }

    /** [id] diverso per ogni istante, così un nuovo avviso non cancella quello non ancora letto. */
    private fun notify(context: Context, tag: String, id: Long, title: String, text: String, picture: Bitmap? = null, short: String = text.lines().last()) {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "Miglioramenti e battaglie", NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(context, 1, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        manager.notify(
            tag, id.toInt(),
            Notification.Builder(context, CHANNEL).setSmallIcon(R.drawable.ic_tile).setLargeIcon(picture).setContentTitle(title)
                .setContentText(short).setStyle(Notification.BigTextStyle().bigText(text)).setContentIntent(open).setAutoCancel(true).build(),
        )
    }
}

/** Riceve l'allarme e anche riavvio e aggiornamento dell'app, dopo i quali Android cancella gli allarmi. */
class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        Alarms.notifyFinished(context)
        Alarms.schedule(context)
        Widget.update(context)
        ExitWatcher.sync(context)
    }
}
