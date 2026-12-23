package it.alby.clashplanner

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.os.Bundle
import android.os.SystemClock
import android.util.SizeF
import android.view.View
import android.widget.RemoteViews
import java.util.Locale

/** Un widget del riepilogo; gli altri cambiano solo contenuto. Li ridisegnano importazione, allarmi e [tick]. */
open class Widget : AppWidgetProvider() {
    private val kind get() = Kind.entries.first { it.provider == javaClass }

    override fun onReceive(context: Context, intent: Intent) = if (intent.action == TICK) update(context) else super.onReceive(context, intent)

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        draw(context, kind, ids, WidgetData.load(context))
        tick(context)
    }

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) = draw(context, kind, intArrayOf(id), WidgetData.load(context))
    override fun onDeleted(context: Context, ids: IntArray) = WidgetStore(context).remove(ids)

    companion object {
        private const val TICK = "it.alby.clashplanner.WIDGET_TICK"

        fun update(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val placed = Kind.entries.associateWith { manager.getAppWidgetIds(ComponentName(context, it.provider)) }.filterValues { it.isNotEmpty() }
            if (placed.isEmpty()) return
            val data = WidgetData.load(context)
            for ((kind, ids) in placed) draw(context, kind, ids, data)
            tick(context)
        }

        private fun draw(context: Context, kind: Kind, ids: IntArray, data: WidgetData) {
            val manager = AppWidgetManager.getInstance(context)
            for (id in ids) {
                val settings = WidgetStore(context).load(id, kind)
                // Una versione per ogni misura: il pieghevole passa dall'una all'altra senza chiederne di nuove.
                val views = sizes(manager.getAppWidgetOptions(id), kind).associateWith { WidgetPainter(context, kind, settings, data).draw(it) }
                manager.updateAppWidget(id, if (views.size == 1) views.values.first() else RemoteViews(views))
            }
        }

        fun sizes(options: Bundle, kind: Kind): List<SizeF> =
            options.getParcelableArrayList(AppWidgetManager.OPTION_APPWIDGET_SIZES, SizeF::class.java)?.filter { it.width > 0 && it.height > 0 }?.distinct()?.take(16)
                ?.ifEmpty { null } ?: listOf(SizeF(kind.width.toFloat(), kind.height.toFloat()))

        /** I tempi oltre il giorno sono testo fisso: ogni mezz'ora si riscrivono, ma senza svegliare il telefono se è spento. */
        private fun tick(context: Context) = context.getSystemService(AlarmManager::class.java).set(
            AlarmManager.RTC, System.currentTimeMillis() + 30 * 60_000L,
            PendingIntent.getBroadcast(context, 6, Intent(context, Widget::class.java).setAction(TICK), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE),
        )
    }
}

class NextWidget : Widget()
class TimersWidget : Widget()
class MovesWidget : Widget()
class BattleWidget : Widget()

/** Usata sia dalla schermata Home sia dall'anteprima nella finestra di configurazione: ciò che si vede lì è il widget vero. */
class WidgetPainter(private val context: Context, private val kind: Kind, private val settings: WidgetSettings, private val data: WidgetData) {
    private val dynamic = settings.look == Look.DYNAMIC
    private val text = if (dynamic) R.color.dynamic_text else R.color.widget_text
    private val soft = if (dynamic) R.color.dynamic_soft else R.color.widget_soft
    private val accent = if (dynamic) R.color.dynamic_accent else R.color.widget_accent
    private val scale = context.resources.configuration.fontScale.coerceAtLeast(1f)

    /** Con un aspetto fisso si legge subito il colore giusto; altrimenti lo sceglie la Home, che segue tema e sfondo. */
    private val fixed: Context? = when (settings.look) {
        Look.LIGHT -> Configuration.UI_MODE_NIGHT_NO
        Look.DARK -> Configuration.UI_MODE_NIGHT_YES
        else -> null
    }?.let { night ->
        val c = Configuration(context.resources.configuration)
        c.uiMode = c.uiMode and Configuration.UI_MODE_NIGHT_MASK.inv() or night
        context.createConfigurationContext(c)
    }

    fun draw(size: SizeF): RemoteViews {
        val content = data.content(kind, settings.parts)
        val views = if (kind == Kind.NEXT) next(content, size) else list(content, size)
        views.color(R.id.bg, "setColorFilter", if (dynamic) R.color.dynamic_bg else R.color.widget_bg)
        views.setInt(R.id.bg, "setImageAlpha", settings.opacity * 255 / 100)
        // Senza villaggio o senza chiave il passo successivo è nell'app, non nel gioco.
        val ready = if (kind == Kind.BATTLE) data.hasKey else data.village != null
        views.setOnClickPendingIntent(android.R.id.background, if (settings.game && ready) OpenGameActivity.pending(context) else app())
        return views
    }

    private fun app() = PendingIntent.getActivity(context, 7, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE)

    private fun next(content: WidgetContent, size: SizeF): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.widget_next)
        // Nome, tempo e data vengono prima della figura.
        fill(views, content.rows.first(), size.height >= 24 + 62 + 66 * scale)
        if (size.height < 24 + 66 * scale) views.setViewVisibility(R.id.detail, View.GONE)
        return views
    }

    private fun list(content: WidgetContent, size: SizeF): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.widget)
        var room = size.height - 24 - 22 * scale
        views.setTextViewText(R.id.title, content.title)
        views.color(R.id.title, "setTextColor", accent)
        views.removeAllViews(R.id.pips)
        views.removeAllViews(R.id.rows)
        val pips = content.pips?.takeIf { it.second > 0 }
        views.setViewVisibility(R.id.pips, if (pips == null) View.GONE else View.VISIBLE)
        if (pips != null) {
            room -= 12
            repeat(pips.second) { n ->
                val pip = RemoteViews(context.packageName, R.layout.widget_pip)
                pip.color(R.id.pip, "setColorFilter", if (n < pips.first) accent else soft)
                pip.setInt(R.id.pip, "setImageAlpha", if (n < pips.first) 255 else 70)
                views.addView(R.id.pips, pip)
            }
        }
        val score = 4 + 48 * scale
        if (content.war != null && room >= score) {
            room -= score
            views.addView(R.id.rows, score(content.war))
        }
        val tall = 8 + maxOf(36f, 36 * scale)
        val short = 4 + maxOf(20f, 18 * scale)
        // Nel riepilogo ogni riga dice una cosa diversa: meglio stringerle che perderne una.
        val compact = settings.compact || (kind == Kind.SUMMARY || kind == Kind.BATTLE) && content.rows.size * tall > room || room < tall
        val fits = (room / if (compact) short else tall).toInt().coerceAtLeast(if (content.war == null) 1 else 0)
        for (row in content.rows.take(fits)) {
            val line = RemoteViews(context.packageName, if (compact) R.layout.widget_row_compact else R.layout.widget_row)
            fill(line, row, settings.pictures, compact)
            views.addView(R.id.rows, line)
        }
        return views
    }

    private fun score(war: War) = RemoteViews(context.packageName, R.layout.widget_score).apply {
        fun percent(v: Double) = String.format(Locale.ITALIAN, "%.1f%%", v)
        setTextViewText(R.id.ours, "${war.stars}")
        setTextViewText(R.id.theirs, "${war.theirStars}")
        setTextViewText(R.id.ours_percent, "Noi ${percent(war.percent)}")
        setTextViewText(R.id.theirs_percent, "Loro ${percent(war.theirPercent)}")
        for (id in listOf(R.id.ours, R.id.theirs)) color(id, "setTextColor", text)
        for (id in listOf(R.id.ours_percent, R.id.theirs_percent)) color(id, "setTextColor", soft)
        color(R.id.star, "setColorFilter", accent)
    }

    private fun fill(views: RemoteViews, row: WidgetRow, picture: Boolean, compact: Boolean = false) {
        views.setTextViewText(R.id.name, row.title)
        views.color(R.id.name, "setTextColor", text)
        if (!compact) {
            views.setTextViewText(R.id.detail, row.detail)
            views.color(R.id.detail, "setTextColor", soft)
            views.setViewVisibility(R.id.detail, if (row.detail.isEmpty()) View.GONE else View.VISIBLE)
        }
        time(views, row, compact)
        views.setViewVisibility(R.id.picture, if (picture && settings.pictures) View.VISIBLE else View.GONE)
        if (!picture || !settings.pictures) return
        val tint = when (row.slot) {
            Slot.BUILDER -> R.color.widget_builder
            Slot.LAB -> R.color.widget_lab
            Slot.PET -> R.color.widget_pet
            Slot.HELPER -> R.color.widget_helper
            Slot.BUILDER_BASE, Slot.OTHER -> R.color.widget_other
            null -> accent
        }
        if (!compact) {
            views.color(R.id.tile, "setColorFilter", tint)
            views.setInt(R.id.tile, "setImageAlpha", 41) // 16%, come nell'app
        }
        val image = row.id?.let { Pictures.of(context, it, row.level) }
        if (image != null) views.setImageViewBitmap(R.id.image, image)
        else {
            views.setImageViewResource(R.id.image, row.icon)
            views.color(R.id.image, "setColorFilter", tint)
            val pad = ((if (compact) 1 else if (kind == Kind.NEXT) 14 else 8) * context.resources.displayMetrics.density).toInt()
            views.setViewPadding(R.id.image, pad, pad, pad, pad)
        }
    }

    /** Sotto il giorno il conto alla rovescia scorre da solo, senza che l'app ridisegni il widget. */
    private fun time(views: RemoteViews, row: WidgetRow, compact: Boolean) {
        val left = row.end?.minus(data.now)
        val running = settings.countdown && left != null && left in 1 until 86400
        val still = when {
            running -> ""
            row.value.isNotEmpty() -> row.value
            left == null -> ""
            settings.countdown -> remaining(left)
            // Senza conto alla rovescia la data è già nel dettaglio, che però le righe strette non hanno.
            else -> if (compact) clock(row.end) else ""
        }
        views.setViewVisibility(R.id.countdown, if (running) View.VISIBLE else View.GONE)
        views.setViewVisibility(R.id.value, if (still.isEmpty()) View.GONE else View.VISIBLE)
        views.setTextViewText(R.id.value, still)
        if (running) views.setChronometer(R.id.countdown, SystemClock.elapsedRealtime() + row.end!! * 1000 - System.currentTimeMillis(), null, true)
        for (id in listOf(R.id.countdown, R.id.value)) views.color(id, "setTextColor", if (kind == Kind.NEXT) accent else text)
    }

    private fun RemoteViews.color(view: Int, method: String, color: Int) = if (fixed != null) setInt(view, method, fixed.getColor(color)) else setColor(view, method, color)
}
