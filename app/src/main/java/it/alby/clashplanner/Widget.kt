package it.alby.clashplanner

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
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
            manager.updateAppWidget(widget, views(context))
        }

        fun views(context: Context): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.widget)
            val rows = listOf(0 to R.id.builders, R.id.next_icon to R.id.next, R.id.lab_icon to R.id.lab, R.id.then_icon to R.id.then)
            rows.zip(lines(context)) { (icon, text), line ->
                views.setTextViewText(text, line.text)
                if (icon == 0) return@zip
                val picture = line.id?.let { Pictures.of(context, it, line.level) }
                views.setImageViewBitmap(icon, picture)
                views.setViewVisibility(icon, if (picture == null) View.GONE else View.VISIBLE)
            }
            val war = OnlineStore(context).load()?.war?.takeIf { it.end > now() && (it.attacksLeft ?: 0) > 0 }
            views.setViewVisibility(R.id.war, if (war == null) View.GONE else View.VISIBLE)
            if (war != null) views.setTextViewText(R.id.war, "Guerra: ${warLine(war, now())}")
            views.setOnClickPendingIntent(R.id.root, OpenGameActivity.pending(context))
            return views
        }

        private class Line(val text: String, val id: Int? = null, val level: Int = 0)

        private fun lines(context: Context): List<Line> {
            val village = Store(context).load() ?: return listOf(Line("Clash Planner"), Line("Importa il villaggio per iniziare"), Line(""), Line(""))
            val names = Names(context)
            val now = now()
            val active = village.timers.filter { it.endsAt > now }
            val builders = active.filter { it.slot == Slot.BUILDER }
            val free = (village.builders() - builders.count { !it.extra }).coerceAtLeast(0)
            val settings = PlanStore(context).load()
            val then = plan(village, GameData.load(context), settings, now).firstOrNull { it.slot == Slot.BUILDER }
            return listOf(
                Line("Costruttori liberi: $free su ${village.builders()}"),
                builders.firstOrNull()?.let { Line("Prossimo: ${names[it.id]}, ${clock(it.endsAt)}", it.id, it.level) } ?: Line("Nessun costruttore al lavoro"),
                active.firstOrNull { it.slot == Slot.LAB && !it.extra }?.let { Line("Laboratorio: ${names[it.id]}, ${clock(it.endsAt)}", it.id, it.level) } ?: Line("Laboratorio libero"),
                // Con le ore attive il costruttore libero può dover aspettare: l'orario dice quando.
                then?.let { Line("Poi: ${names[it.id]} → ${it.level}" + if (settings.onlyActive && it.start > now) ", ${clock(it.start)}" else "", it.id, it.level - 1) } ?: Line(""),
            )
        }
    }
}
