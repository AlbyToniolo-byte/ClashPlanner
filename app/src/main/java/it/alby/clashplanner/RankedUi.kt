package it.alby.clashplanner

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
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
fun LazyGridScope.ranked(ranked: Ranked, leagues: Leagues, now: Long) {
    wide { Summary(ranked, leagues, now) }
    if (ranked.attacks != null) {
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
    val zone = zone(ranked.standings.map { it.trophies }, ranked.trophies, leagues.promote(ranked.leagueId), leagues.demote(ranked.leagueId)) ?: return@Panel
    HorizontalDivider(Modifier.padding(vertical = 4.dp))
    val (title, color) = when (zone.place) {
        Place.UP -> "In zona promozione" to Slot.PET.tint()
        Place.STAY -> "Per ora resti in questa lega" to MaterialTheme.colorScheme.onSurface
        Place.DOWN -> "In zona retrocessione" to MaterialTheme.colorScheme.error
    }
    Text(title, style = MaterialTheme.typography.titleMedium, color = color)
    val up = zone.toPromotion
    val down = zone.toDemotion
    Soft(
        listOfNotNull(
            up?.let { if (zone.place == Place.UP) "$it trofei di margine" else "$it trofei alla promozione" },
            down?.takeIf { zone.place != Place.UP }?.let { if (zone.place == Place.DOWN) "$it trofei per salvarti" else "$it di margine sulla retrocessione" },
        ).joinToString(" · "),
    )
    Soft("Salgono i primi ${zone.up}, scendono gli ultimi ${zone.down}")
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
                Text("★".repeat(b.stars) + "☆".repeat((3 - b.stars).coerceAtLeast(0)), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodyMedium)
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

@Composable
private fun Title(text: String, action: String, onClick: () -> Unit) = Row(verticalAlignment = Alignment.CenterVertically) {
    Text(text, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
    TextButton(onClick) { Text(action) }
}

@Composable
private fun Soft(text: String) = Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
