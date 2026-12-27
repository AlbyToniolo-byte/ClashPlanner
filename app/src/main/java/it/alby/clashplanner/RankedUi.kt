package it.alby.clashplanner

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val DAY = DateTimeFormatter.ofPattern("d MMM", Locale.ITALIAN)
private fun signed(n: Int) = if (n > 0) "+$n" else "$n"

/** Dalla domanda più urgente al dettaglio: cosa resta da fare, dove finirei, com'è andata. */
fun LazyGridScope.ranked(ranked: Ranked, leagues: Leagues, now: Long, trail: List<Trace> = emptyList()) {
    wide { Summary(ranked, leagues, now) }
    if (ranked.attacks != null) {
        if (ranked.season > 0) wide { Week(ranked, leagues, now, trail) }
        item { Stats("Attacchi", ranked.attackLog, "Media distruzione") }
        item { Stats("Difese", ranked.defenseLog, "Media subita") }
        wide { Standings(ranked, leagues) }
        if (ranked.attackLog.isNotEmpty()) item { Battles("Ultimi attacchi", ranked.attackLog) }
        if (ranked.defenseLog.isNotEmpty()) item { Battles("Ultime difese", ranked.defenseLog) }
    }
    if (ranked.history.isNotEmpty()) wide { History(ranked.history, leagues) }
}

@Composable
private fun Summary(ranked: Ranked, leagues: Leagues, now: Long) = Panel {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Picture(ranked.leagueId, R.drawable.ic_trophy, Slot.BUILDER.tint(), 56)
        Column(Modifier.weight(1f)) {
            Text(leagues.name(ranked.leagueId), style = MaterialTheme.typography.titleMedium)
            Soft(ranked.rank?.let { "Posizione $it su ${ranked.standings.size}" } ?: "Nessun gruppo questa settimana")
        }
        Column(horizontalAlignment = Alignment.End) {
            Text("${ranked.trophies}", style = MaterialTheme.typography.titleLarge)
            Soft("trofei")
        }
    }
    if (ranked.attacks == null) return@Panel
    val total = leagues.attacks(ranked.leagueId)
    if (total == 0) Text("Attacchi fatti: ${ranked.attacks}", style = MaterialTheme.typography.labelLarge)
    else {
        val left = (total - ranked.attacks).coerceAtLeast(0)
        Bar(1f - left.toFloat() / total)
        Text(if (left == 0) "Attacchi della settimana completati" else "Attacchi da fare: $left su $total", style = MaterialTheme.typography.labelLarge)
    }
    // L'API dà solo l'inizio della settimana: finisce sette giorni dopo, di lunedì mattina.
    val end = ranked.season + WEEK
    if (ranked.season > 0) Soft(if (end > now) "La settimana finisce tra ${remaining(end - now)}, ${clock(end)}" else "Settimana finita: in attesa di quella nuova")
    val zone = ranked.zone(leagues) ?: return@Panel
    HorizontalDivider(Modifier.padding(vertical = 4.dp))
    val (title, color) = when (zone.place) {
        Place.UP -> "In zona promozione" to Slot.PET.tint()
        Place.STAY -> "Per ora resti in questa lega" to MaterialTheme.colorScheme.onSurface
        Place.DOWN -> "In zona retrocessione" to MaterialTheme.colorScheme.error
    }
    Text(title, style = MaterialTheme.typography.titleMedium, color = color)
    Soft(zone.distances())
    Soft("Salgono i primi ${zone.up}, scendono gli ultimi ${zone.down}")
}

private val WEEKDAY = DateTimeFormatter.ofPattern("EEE", Locale.ITALIAN)

/** Trofei della settimana giorno per giorno, con le soglie di adesso, la previsione e il confronto con ieri. */
@Composable
private fun Week(ranked: Ranked, leagues: Leagues, now: Long, trail: List<Trace>) = Panel {
    Text("La tua settimana", style = MaterialTheme.typography.titleMedium)
    val list = ranked.standings
    val up = leagues.promote(ranked.leagueId)?.let { Math.round(list.size * it / 100f) } ?: 0
    val down = leagues.demote(ranked.leagueId)?.let { Math.round(list.size * it / 100f) } ?: 0
    // Le soglie sono i trofei di chi oggi chiude la zona: l'ultimo che sale e il primo che scende.
    val promotion = list.getOrNull(up - 1)?.trophies?.takeIf { up > 0 }
    val demotion = list.getOrNull(list.size - down)?.trophies?.takeIf { down > 0 }
    val outlook = ranked.outlook(leagues.attacks(ranked.leagueId), now)
    Chart(ranked.curve(now), ranked.season, now, promotion, demotion, outlook)
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        if (promotion != null) Legend(Slot.PET.tint(), "Promozione ${NUMBER.format(promotion)}")
        if (demotion != null) Legend(MaterialTheme.colorScheme.error, "Retrocessione ${NUMBER.format(demotion)}")
    }
    trail.dayBefore(now)?.let { then ->
        val moved = then.rank - (ranked.rank ?: then.rank)
        val places = when { moved > 0 -> "salito di $moved ${if (moved == 1) "posizione" else "posizioni"}"; moved < 0 -> "sceso di ${-moved} ${if (moved == -1) "posizione" else "posizioni"}"; else -> "stessa posizione" }
        Fact("Da ieri", "$places, ${signed(ranked.trophies - then.trophies)} trofei")
    }
    if (outlook != null) {
        Fact("Trofei a fine settimana", "${NUMBER.format(outlook.low)}–${NUMBER.format(outlook.high)}")
        val best = outlook.best
        if (best != null) Fact("Posizione a fine settimana", if (outlook.worst == null || outlook.worst == best) "${best}°" else "dal ${best}° al ${outlook.worst}°")
        Soft("Stima dai tuoi attacchi e difese di questa settimana. La posizione va dal caso in cui gli altri si fermano a quello in cui continuano al loro ritmo.")
    } else Soft("La previsione compare dopo tre attacchi.")
}

@Composable
private fun Legend(color: Color, label: String) = Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
    Box(Modifier.size(width = 14.dp, height = 3.dp).background(color))
    Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun Chart(curve: List<Mark>, season: Long, now: Long, promotion: Int?, demotion: Int?, outlook: Outlook?) {
    if (curve.isEmpty()) return
    val scheme = MaterialTheme.colorScheme
    val green = Slot.PET.tint()
    val measurer = rememberTextMeasurer()
    val label = MaterialTheme.typography.labelSmall.copy(color = scheme.onSurfaceVariant)
    val values = curve.map { it.trophies } + listOfNotNull(promotion, demotion, outlook?.high, outlook?.low, 0)
    val top = values.max().coerceAtLeast(10) * 1.08f
    val bottom = values.min().toFloat()
    Canvas(Modifier.fillMaxWidth().height(180.dp).padding(vertical = 8.dp).semantics {
        contentDescription = "Grafico dei trofei della settimana, da ${curve.first().trophies} a ${curve.last().trophies}"
    }) {
        val left = 36.dp.toPx()
        val base = size.height - 16.dp.toPx()
        fun x(t: Long) = left + (size.width - left) * ((t - season).toFloat() / WEEK)
        fun y(v: Number) = base - base * ((v.toFloat() - bottom) / (top - bottom))
        // Righe dei giorni: la settimana inizia e finisce di lunedì mattina.
        for (d in 0..7) {
            val at = season + d * 86400L
            drawLine(scheme.outlineVariant, Offset(x(at), 0f), Offset(x(at), base), 1f)
            if (d < 7) {
                val text = measurer.measure(WEEKDAY.format(Instant.ofEpochSecond(at).atZone(ZoneId.systemDefault())).take(3), label)
                drawText(text, topLeft = Offset(x(at + 43200) - text.size.width / 2f, base + 2.dp.toPx()))
            }
        }
        for (v in listOf(0, ((top / 1.08f) / 2).toInt(), (top / 1.08f).toInt()).distinct()) {
            val text = measurer.measure(NUMBER.format(v), label)
            drawText(text, topLeft = Offset(left - text.size.width - 4.dp.toPx(), y(v) - text.size.height / 2f))
        }
        val dash = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx()))
        promotion?.let { drawLine(green, Offset(left, y(it)), Offset(size.width, y(it)), 1.5.dp.toPx(), pathEffect = dash) }
        demotion?.let { drawLine(scheme.error, Offset(left, y(it)), Offset(size.width, y(it)), 1.5.dp.toPx(), pathEffect = dash) }
        val last = curve.last()
        // La previsione si apre a ventaglio dal presente alla chiusura.
        outlook?.let { o ->
            val fan = Path().apply { moveTo(x(last.at), y(last.trophies)); lineTo(size.width, y(o.high)); lineTo(size.width, y(o.low)); close() }
            drawPath(fan, scheme.primary.copy(alpha = 0.15f))
        }
        // A gradini: i trofei cambiano solo a ogni battaglia.
        val line = Path().apply {
            moveTo(x(curve.first().at), y(curve.first().trophies))
            for ((a, b) in curve.zipWithNext()) { lineTo(x(b.at), y(a.trophies)); lineTo(x(b.at), y(b.trophies)) }
        }
        drawPath(line, scheme.primary, style = Stroke(2.dp.toPx(), join = StrokeJoin.Round))
        drawCircle(scheme.primary, 4.dp.toPx(), Offset(x(last.at), y(last.trophies)))
    }
}

@Composable
private fun Stats(title: String, log: List<Battle>, average: String) = Panel {
    Text(title, style = MaterialTheme.typography.titleMedium)
    Fact("Battaglie", "${log.size}")
    Fact("Trofei", signed(log.sumOf { it.trophies }))
    if (log.isEmpty()) return@Panel
    Fact("Da tre stelle", "${log.count { it.stars == 3 }}")
    Fact(average, "${log.map { it.percent }.average().toInt()}%")
}

@Composable
private fun Fact(label: String, value: String) = Row {
    Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Text(value, style = MaterialTheme.typography.labelLarge)
}

@Composable
private fun Standings(ranked: Ranked, leagues: Leagues) {
    var all by rememberSaveable { mutableStateOf(false) }
    val list = ranked.standings
    val me = list.indexOfFirst { it.me }
    if (me < 0) return
    val shown = if (all) list.indices else (me - 3).coerceAtLeast(0)..(me + 3).coerceAtMost(list.lastIndex)
    val up = leagues.promote(ranked.leagueId)?.let { Math.round(list.size * it / 100f) } ?: 0
    val down = leagues.demote(ranked.leagueId)?.let { Math.round(list.size * it / 100f) } ?: 0
    Panel {
        Title(if (all) "Classifica del gruppo" else "Vicini in classifica", if (all) "Riduci" else "Mostra tutto") { all = !all }
        for (i in shown) Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            val r = list[i]
            val color = if (r.me) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
            val weight = if (r.me) FontWeight.SemiBold else FontWeight.Normal
            val place = when { i < up -> Slot.PET.tint(); i >= list.size - down -> MaterialTheme.colorScheme.error; else -> MaterialTheme.colorScheme.onSurfaceVariant }
            Text("${i + 1}", Modifier.widthIn(min = 32.dp), color = place, style = MaterialTheme.typography.labelLarge)
            Text(if (r.me) "Tu" else r.name, Modifier.weight(1f), color, fontWeight = weight, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
            Text("${r.trophies}", color = color, fontWeight = weight, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun Battles(title: String, log: List<Battle>) {
    var all by rememberSaveable(title) { mutableStateOf(false) }
    Panel {
        if (log.size > 5) Title(title, if (all) "Riduci" else "Mostra tutto") { all = !all } else Text(title, style = MaterialTheme.typography.titleMedium)
        for (b in if (all) log else log.take(5)) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f)) {
                Text(b.opponent, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelLarge)
                Soft(clock(b.at))
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(starRow(b.stars), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodyMedium)
                Soft("${b.percent}%")
            }
            Text(signed(b.trophies), Modifier.widthIn(min = 40.dp), style = MaterialTheme.typography.titleMedium, softWrap = false)
        }
    }
}

@Composable
private fun History(weeks: List<Week>, leagues: Leagues) = Panel {
    Text("Settimane precedenti", style = MaterialTheme.typography.titleMedium)
    for (w in weeks.take(8)) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Picture(w.leagueId, R.drawable.ic_trophy, Color.Transparent, 40)
        Column(Modifier.weight(1f)) {
            Text(leagues.name(w.leagueId), style = MaterialTheme.typography.labelLarge)
            Soft("Dal ${DAY.format(Instant.ofEpochSecond(w.season).atZone(ZoneId.systemDefault()))} · ${w.attacks} attacchi")
        }
        Column(horizontalAlignment = Alignment.End) {
            Text("${w.place}°", style = MaterialTheme.typography.titleMedium)
            Soft("${w.trophies} trofei")
        }
    }
}

fun starRow(stars: Int) = "★".repeat(stars) + "☆".repeat((3 - stars).coerceAtLeast(0))

@Composable
fun Title(text: String, action: String, onClick: () -> Unit) = Row(verticalAlignment = Alignment.CenterVertically) {
    Text(text, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
    TextButton(onClick) { Text(action) }
}

@Composable
fun Soft(text: String) = Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
