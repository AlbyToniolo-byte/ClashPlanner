package it.alby.clashplanner

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

object Alarms {
    private const val CHANNEL = "timers"

    /** Un solo allarme, per la prossima scadenza, timer o guerra: quando scatta prepara il successivo. */
    fun schedule(context: Context) {
        val store = Store(context)
        val manager = context.getSystemService(AlarmManager::class.java)
        val intent = PendingIntent.getBroadcast(
            context, 0, Intent(context, AlarmReceiver::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val war = OnlineStore(context).load()?.war?.noticeAt()?.takeIf { it > store.notifiedUntil }
        val next = listOfNotNull(store.load()?.nextEnd(store.notifiedUntil), war).minOrNull()
        if (next == null) manager.cancel(intent)
        else manager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next * 1000, intent)
    }

    fun notifyFinished(context: Context) {
        val store = Store(context)
        val now = now()
        val since = store.notifiedUntil
        val done = store.load()?.finishedBetween(since, now).orEmpty()
        store.notifiedUntil = now
        val war = OnlineStore(context).load()?.war?.takeIf { w -> w.end > now && w.noticeAt()?.let { it in (since + 1)..now } == true }
        if (done.isEmpty() && war == null) return
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "Miglioramenti e guerra", NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(context, 1, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        if (war != null) {
            val text = warLine(war, now)
            manager.notify(
                "WAR", war.end.toInt(),
                Notification.Builder(context, CHANNEL).setSmallIcon(R.drawable.ic_tile).setContentTitle("Guerra contro ${war.opponent}")
                    .setContentText(text).setContentIntent(open).setAutoCancel(true).build(),
            )
        }
        if (done.isEmpty()) return
        val names = Names(context)
        val ready = plan(store.load()!!, GameData.load(context), PlanStore(context).load(), now).filter { it.start <= now }
        for ((slot, timers) in done.groupBy { it.slot }) {
            val helper = slot == Slot.HELPER
            val finished = timers.map { if (helper) names[it.id] else "${names[it.id]} → livello ${it.level + 1}" }
            val next = ready.filter { it.slot == slot }.take(timers.size).map { "Ora avvia: ${names[it.id]} → ${it.level} (${price(it)})" }
            val text = (finished + next).joinToString("\n")
            // ID diverso per ogni istante, così un nuovo avviso non cancella quello non ancora letto.
            manager.notify(
                slot.name, timers.first().endsAt.toInt(),
                Notification.Builder(context, CHANNEL)
                    .setSmallIcon(R.drawable.ic_tile)
                    .setContentTitle(if (helper) "Aiutanti disponibili" else "${slot.label}: finito")
                    .setContentText((next + finished).first())
                    .setStyle(Notification.BigTextStyle().bigText(text))
                    .setContentIntent(open)
                    .setAutoCancel(true)
                    .build(),
            )
        }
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
