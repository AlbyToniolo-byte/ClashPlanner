package it.alby.clashplanner

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val MONTH = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ITALIAN)
private val DAY = DateTimeFormatter.ofPattern("d MMM", Locale.ITALIAN)
private val FULL_DAY = DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.ITALIAN)
private const val DAY_MILLIS = 86_400_000L
private fun date(seconds: Long): LocalDate = Instant.ofEpochSecond(seconds).atZone(ZoneId.systemDefault()).toLocalDate()
fun percent(thousandths: Int) = String.format(Locale.ITALIAN, "%.1f%%", thousandths / 10f)

fun LazyGridScope.progress(village: Village, data: GameData, names: Names, diary: Diary?, ranked: Ranked?, leagues: Leagues) {
    item { Completion(village, data, diary) }
    item { TownHallAge(village, diary) }
    item { Gained(diary) }
    val recent = diary?.gains.orEmpty().takeLast(10).reversed()
    if (recent.isNotEmpty()) wide { Recent(recent, names) }
    val weeks = ranked?.history.orEmpty()
    if (weeks.isNotEmpty()) wide { Trophies(weeks, leagues) }
}

@Composable
private fun Completion(village: Village, data: GameData, diary: Diary?) = Panel {
    Text("Completamento del municipio", style = MaterialTheme.typography.titleMedium)
    val done = completion(village, data)
    val today = LocalDate.now().toEpochDay()
    val before = diary?.comparison(today)
    val labels = LANES.map { it.label } + if (village.sections["equipment"].isNullOrEmpty()) emptyList() else listOf("Equipaggiamenti")
    labels.forEachIndexed { i, label ->
        Line(label, percent(done[i]))
        Bar(done[i] / 1000f)
        val change = before?.done?.getOrNull(i)?.let { done[i] - it } ?: 0
        if (before != null && change != 0) Soft("${if (change > 0) "+" else "−"}${percent(Math.abs(change))} dal ${DAY.format(LocalDate.ofEpochDay(before.day))}")
    }
    Soft("Calcolato sui tempi di miglioramento, mura escluse. Per gli equipaggiamenti valgono i minerali lucenti.")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TownHallAge(village: Village, diary: Diary?) {
    val level = village.sections["buildings"]?.firstOrNull { it.id == TOWN_HALL }?.level ?: return
    val context = LocalContext.current
    val store = remember { DiaryStore(context) }
    var chosen by remember(village.tag, level) { mutableStateOf(store.townHallDay(village.tag, level)) }
    var asking by remember { mutableStateOf(false) }
    val today = LocalDate.now().toEpochDay()
    val day = chosen ?: diary?.townHallDay(level)
    Panel(onClick = { asking = true }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Al municipio $level", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            if (day != null) Text(elapsed(today - day), style = MaterialTheme.typography.titleMedium)
        }
        Row {
            Box(Modifier.weight(1f)) { Soft(if (day == null) "Il gioco non dice da quando: indica tu la data." else "Dal ${FULL_DAY.format(LocalDate.ofEpochDay(day))}") }
            Text(if (day == null) "Indica" else "Modifica", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
        }
    }
    if (!asking) return
    // Il calendario lavora in millisecondi UTC, qui bastano i giorni.
    val picker = rememberDatePickerState((day ?: today) * DAY_MILLIS, selectableDates = object : SelectableDates {
        override fun isSelectableDate(utcTimeMillis: Long) = utcTimeMillis <= today * DAY_MILLIS
    })
    DatePickerDialog(
        onDismissRequest = { asking = false },
        confirmButton = {
            TextButton({
                picker.selectedDateMillis?.let { (it / DAY_MILLIS).let { d -> store.setTownHallDay(village.tag, level, d); chosen = d } }
                asking = false
            }) { Text("Salva") }
        },
        dismissButton = { TextButton({ asking = false }) { Text("Annulla") } },
    ) { DatePicker(picker, title = { Text("Da quando sei al municipio $level", Modifier.padding(24.dp, 16.dp, 12.dp, 0.dp)) }) }
}

internal fun elapsed(days: Long) = when {
    days <= 0 -> "da oggi"
    days == 1L -> "1 giorno"
    else -> "$days giorni"
}

@Composable
private fun Gained(diary: Diary?) = Panel {
    Text("Livelli guadagnati", style = MaterialTheme.typography.titleMedium)
    val months = diary?.gains.orEmpty().groupBy { YearMonth.from(date(it.at)) }.toSortedMap(reverseOrder())
    for ((month, gains) in months.entries.take(6)) {
        val walls = gains.filter { it.id == WALL }.sumOf { it.steps }
        Line(MONTH.format(month).replaceFirstChar { it.uppercase() }, "${gains.sumOf { it.steps } - walls}")
        if (walls > 0) Soft("più $walls di mura")
    }
    val since = diary?.let { DAY.format(date(it.since)) }
    Soft(
        when {
            since == null -> "Importa il villaggio per iniziare il diario."
            months.isEmpty() -> "Il diario parte dal $since: qui vedrai i livelli raggiunti da quel giorno."
            else -> "Conteggio dal $since."
        },
    )
}

@Composable
private fun Recent(gains: List<Gain>, names: Names) = Panel {
    Text("Ultimi livelli raggiunti", style = MaterialTheme.typography.titleMedium)
    for (g in gains) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Picture(g.id, R.drawable.ic_home, Color.Transparent, 40, g.level)
        Text(names[g.id] + if (g.count > 1) " ×${g.count}" else "", Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
        Column(horizontalAlignment = Alignment.End) {
            Text("${g.level}", style = MaterialTheme.typography.titleMedium)
            Soft(DAY.format(date(g.at)))
        }
    }
}

@Composable
private fun Trophies(history: List<Week>, leagues: Leagues) = Panel {
    Text("Trofei per settimana", style = MaterialTheme.typography.titleMedium)
    val weeks = history.take(6).reversed()
    val top = weeks.maxOf { it.trophies }.coerceAtLeast(1)
    Row(Modifier.fillMaxWidth().padding(top = 8.dp), Arrangement.spacedBy(8.dp), Alignment.Bottom) {
        for (w in weeks) Column(Modifier.weight(1f), Arrangement.spacedBy(4.dp), Alignment.CenterHorizontally) {
            Text("${w.trophies}", style = MaterialTheme.typography.labelLarge, softWrap = false)
            Box(Modifier.widthIn(max = 48.dp).fillMaxWidth().height((120f * w.trophies / top).coerceAtLeast(4f).dp).background(MaterialTheme.colorScheme.primary, RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp)))
            Picture(w.leagueId, R.drawable.ic_trophy, Color.Transparent, 36)
            Soft(DAY.format(date(w.season)))
        }
    }
    val same = weeks.map { it.leagueId }.distinct()
    Soft(if (same.size == 1) leagues.name(same[0]) else "Ogni lega ha avversari diversi: confronta solo settimane con lo stesso stemma.")
}

@Composable
fun Line(label: String, value: String) = Row {
    Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
    Text(value, style = MaterialTheme.typography.labelLarge)
}
