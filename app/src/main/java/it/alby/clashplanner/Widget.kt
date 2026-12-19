package it.alby.clashplanner

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews

/** Mostra orari assoluti: così resta corretto senza aggiornarsi ogni minuto. Lo ridisegnano importazione e allarmi. */
class Widget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = update(context)

    companion object {
        fun update(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val widget = ComponentName(context, Widget::class.java)
            if (manager.getAppWidgetIds(widget).isEmpty()) return
            val lines = lines(context)
            val views = RemoteViews(context.packageName, R.layout.widget)
            listOf(R.id.builders, R.id.next, R.id.lab, R.id.then).forEachIndexed { i, id -> views.setTextViewText(id, lines[i]) }
            val war = OnlineStore(context).load()?.war?.takeIf { it.end > now() && (it.attacksLeft ?: 0) > 0 }
            views.setViewVisibility(R.id.war, if (war == null) View.GONE else View.VISIBLE)
            if (war != null) views.setTextViewText(R.id.war, "Guerra: ${warLine(war, now())}")
            views.setOnClickPendingIntent(
                R.id.root,
                PendingIntent.getActivity(context, 3, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE),
            )
            manager.updateAppWidget(widget, views)
        }

        private fun lines(context: Context): List<String> {
            val village = Store(context).load() ?: return listOf("Clash Planner", "Importa il villaggio per iniziare", "", "")
            val names = Names(context)
            val now = now()
            val active = village.timers.filter { it.endsAt > now }
            val builders = active.filter { it.slot == Slot.BUILDER }
            val free = (village.builders() - builders.count { !it.extra }).coerceAtLeast(0)
            val then = plan(village, GameData.load(context), PlanStore(context).load(), now).firstOrNull { it.slot == Slot.BUILDER }
            return listOf(
                "Costruttori liberi: $free su ${village.builders()}",
                builders.firstOrNull()?.let { "Prossimo: ${names[it.id]}, ${clock(it.endsAt)}" } ?: "Nessun costruttore al lavoro",
                active.firstOrNull { it.slot == Slot.LAB && !it.extra }?.let { "Laboratorio: ${names[it.id]}, ${clock(it.endsAt)}" } ?: "Laboratorio libero",
                then?.let { "Poi: ${names[it.id]} → ${it.level}" }.orEmpty(),
            )
        }
    }
}
