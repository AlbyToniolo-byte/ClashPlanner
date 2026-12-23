package it.alby.clashplanner

import android.content.Context
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import java.text.NumberFormat
import java.time.Instant
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

class PlanStore(context: Context) {
    private val prefs = context.getSharedPreferences("plan", Context.MODE_PRIVATE)

    fun load() = PlanSettings(
        passMonths = prefs.getStringSet("months", emptySet())!!.map(YearMonth::parse).toSet(),
        // Lo sconto vale solo per il mese in cui è stato inserito: il 1° il Pass riparte da zero.
        discount = if (prefs.getString("discountMonth", "") == YearMonth.now().toString()) prefs.getInt("discount", 0) else 0,
        maxHeroes = prefs.getInt("heroes", 2),
        favourites = prefs.getStringSet("favourites", emptySet())!!.map { it.toInt() }.toSet(),
        freeInLeague = prefs.getBoolean("freeInLeague", true),
        onlyActive = prefs.getBoolean("onlyActive", false),
        activeFrom = LocalTime.ofSecondOfDay(prefs.getInt("activeFrom", 8 * 3600).toLong()),
        activeTo = LocalTime.ofSecondOfDay(prefs.getInt("activeTo", 23 * 3600).toLong()),
    )

    fun save(s: PlanSettings) = prefs.edit()
        .putStringSet("months", s.passMonths.map { it.toString() }.toSet())
        .putInt("discount", s.discount).putString("discountMonth", YearMonth.now().toString())
        .putInt("heroes", s.maxHeroes)
        .putStringSet("favourites", s.favourites.map { it.toString() }.toSet())
        .putBoolean("freeInLeague", s.freeInLeague)
        .putBoolean("onlyActive", s.onlyActive).putInt("activeFrom", s.activeFrom.toSecondOfDay()).putInt("activeTo", s.activeTo.toSecondOfDay())
        .apply()
}

private val MONTH = DateTimeFormatter.ofPattern("MMM yy", Locale.ITALIAN)
private val DATE = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ITALIAN)
val NUMBER = NumberFormat.getIntegerInstance(Locale.ITALIAN)
private val RESOURCES = mapOf("Gold" to "oro", "Elixir" to "elisir", "Dark Elixir" to "elisir nero")
private fun date(seconds: Long) = DATE.format(Instant.ofEpochSecond(seconds).atZone(ZoneId.systemDefault()))

private const val GEAR = "Equipaggiamenti"

@Composable
fun PlanTab(village: Village, jobs: List<Job>, names: Names, data: GameData, settings: PlanSettings, now: Long, uses: Map<Int, Int> = emptyMap(), onChange: (PlanSettings) -> Unit) {
    val heroesOut = village.timers.filter { it.endsAt > now && data[it.id]?.kind == "heroes" }
    val slots = listOf(Slot.BUILDER, Slot.LAB, Slot.PET).filter { s -> jobs.any { it.slot == s } }
    // Nome corto, così anche gli equipaggiamenti si vedono senza scorrere.
    fun short(s: Slot) = if (s == Slot.PET) "Animali" else s.label
    val choices = slots.map(::short) + if (village.sections["equipment"].isNullOrEmpty()) emptyList() else listOf(GEAR)
    var chosen by rememberSaveable { mutableStateOf(Slot.BUILDER.label) }
    val choice = if (chosen in choices) chosen else choices.firstOrNull()
    var all by rememberSaveable(choice) { mutableStateOf(false) }
    var timeline by rememberSaveable { mutableStateOf(false) }
    val tracks = remember(village, jobs) { tracks(village, jobs, now) }
    Columns {
        item {
            Panel {
                Text("Tutto al massimo entro", style = MaterialTheme.typography.titleMedium)
                for (s in slots) Row {
                    Text(s.label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(date(jobs.filter { it.slot == s }.maxOf { it.end }), style = MaterialTheme.typography.labelLarge)
                }
                Text(
                    when {
                        slots.isEmpty() -> "Non resta nulla da migliorare a questo municipio."
                        settings.onlyActive -> "Date teoriche: risorse sempre sufficienti e lavori avviati solo nelle ore attive."
                        else -> "Date teoriche: risorse sempre sufficienti e nessuna pausa."
                    },
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (jobs.isNotEmpty()) item { Needed(jobs, now) }
        wide {
            val free = heroesOut.isEmpty()
            Entry(
                R.drawable.ic_war, if (free) Slot.PET.tint() else MaterialTheme.colorScheme.error, if (free) "Eroi pronti per la guerra" else "Guerra sconsigliata",
                if (free) "Nessun eroe in miglioramento" else "${heroesOut.joinToString { names[it.id] }} fino a ${clock(heroesOut.maxOf { it.endsAt })}",
            )
        }
        wide { Options(settings, onChange) }
        if (tracks.isNotEmpty()) wide { Choice(listOf(false, true), timeline, { if (it) "Linea del tempo" else "Elenco" }) { timeline = it } }
        if (timeline && tracks.isNotEmpty()) {
            wide { TimelinePanel(tracks, settings, names, now) }
            wide { Unofficial() }
            return@Columns
        }
        if (choice != null) wide { Choice(choices, choice, { it }) { chosen = it } }
        if (choice == GEAR) gear(village, data, names, settings, uses, onChange)
        slots.firstOrNull { short(it) == choice }?.let { slot ->
            // I lavori lontani cambieranno a ogni esportazione, quindi partono nascosti. Vanno però annunciati: altrimenti sembrano dimenticati.
            val queue = jobs.filter { it.slot == slot }
            val first = if (slot == Slot.BUILDER) 26 else 13
            items(if (all) queue else queue.take(first)) { JobRow(it, now, names, settings, uses[it.id] ?: 0, onChange) }
            if (queue.size > first) wide {
                FilledTonalButton({ all = !all }) { Text(if (all) "Mostra solo i primi $first" else "Mostra tutti: altri ${queue.size - first}") }
            }
        }
        wide { Unofficial() }
    }
}

/** Quanto raccogliere per non lasciare fermi costruttori, laboratorio e animali. */
@Composable
private fun Needed(jobs: List<Job>, now: Long) = Panel {
    val week = needed(jobs, now, 7)
    val month = needed(jobs, now, 30)
    @Composable
    fun line(label: String, a: String, b: String) = Row {
        val soft = MaterialTheme.colorScheme.onSurfaceVariant
        Text(label, Modifier.weight(0.8f), style = MaterialTheme.typography.bodyMedium, color = soft)
        for (text in listOf(a, b)) Text(text, Modifier.weight(1f), if (label.isEmpty()) soft else Color.Unspecified, textAlign = TextAlign.End, style = MaterialTheme.typography.labelLarge)
    }
    Text("Risorse necessarie", style = MaterialTheme.typography.titleMedium)
    line("", "7 giorni", "30 giorni")
    for ((key, label) in RESOURCES) if (key in month) line(label.replaceFirstChar { it.uppercase() }, NUMBER.format(week[key] ?: 0), NUMBER.format(month[key]))
    Text("Per i lavori del piano che partono entro quei giorni, mura ed equipaggiamenti esclusi.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** Spazi non separabili: freccia e livello non restano soli a capo. */
fun target(name: String, level: Int) = "$name\u00A0→\u00A0$level"

fun inArmies(count: Int) = when (count) { 0 -> null; 1 -> "In 1 esercito"; else -> "In $count eserciti" }

fun price(job: Job) = "${NUMBER.format(job.cost)} ${RESOURCES[job.resource] ?: job.resource}"

@Composable
private fun JobRow(job: Job, now: Long, names: Names, settings: PlanSettings, armies: Int, onChange: (PlanSettings) -> Unit) {
    // L'assistente segue sempre il laboratorio: va indicato solo a chi dare l'apprendista.
    val notes = listOfNotNull(if (job.discount > 0) "Pass −${job.discount}%" else null, if (job.helped && job.slot == Slot.BUILDER) "Con apprendista" else null,
        inArmies(armies))
    Entry(
        job.slot.icon, job.slot.tint(), target(names[job.id], job.level),
        "${if (job.start <= now) "Adesso" else clock(job.start)}\n${price(job)}", remaining(job.end - job.start), notes.joinToString(" · "), job.id, job.level - 1,
    ) {
        Star(job.id, settings, onChange)
    }
}

@Composable
fun Star(id: Int, settings: PlanSettings, onChange: (PlanSettings) -> Unit) {
    val on = id in settings.favourites
    IconButton({ onChange(settings.copy(favourites = if (on) settings.favourites - id else settings.favourites + id)) }, Modifier.size(48.dp).offset(x = 12.dp)) {
        Icon(
            painterResource(if (on) R.drawable.ic_star else R.drawable.ic_star_off), if (on) "Togli la precedenza" else "Dai la precedenza",
            tint = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
        )
    }
}

/** Si cambiano di rado: chiuse mostrano solo le scelte attuali, per lasciare spazio ai lavori. */
@Composable
private fun Options(settings: PlanSettings, onChange: (PlanSettings) -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    val month = YearMonth.now()
    val pass = month in settings.passMonths
    val percents = DISCOUNTS.map { it.second }
    val discount = maxOf(settings.discount, percents.first())
    Panel(onClick = { open = !open }) {
        Row {
            Column(Modifier.weight(1f)) {
                Text("Regole del piano", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Eroi insieme: ${settings.maxHeroes} · Liberi in lega: ${if (settings.freeInLeague) "sì" else "no"} · Ore attive: ${if (settings.onlyActive) settings.hours() else "sempre"} · Pass Oro: ${if (pass) "−$discount%" else "no"}",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(if (open) "Chiudi" else "Modifica", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
        }
        if (!open) return@Panel
        Label("Eroi in miglioramento insieme, al massimo")
        Choice((0..6).toList(), settings.maxHeroes, { "$it" }) { onChange(settings.copy(maxHeroes = it)) }
        Rule(
            "Eroi liberi per la lega tra clan", "Non avvia eroi che sarebbero in miglioramento dal ${LEAGUE_DAYS.first} all'${LEAGUE_DAYS.last} del mese.",
            settings.freeInLeague,
        ) { onChange(settings.copy(freeInLeague = it)) }
        Rule("Solo nelle ore attive", "Avvia i lavori solo quando giochi. Possono finire a qualsiasi ora.", settings.onlyActive) { onChange(settings.copy(onlyActive = it)) }
        if (settings.onlyActive) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Hour("Inizio", settings.activeFrom) { onChange(settings.copy(activeFrom = it)) }
                Hour("Fine", settings.activeTo) { onChange(settings.copy(activeTo = it)) }
            }
            if (settings.activeFrom == settings.activeTo) Label("Inizio e fine uguali: sempre attivo.")
            if (settings.activeFrom > settings.activeTo) Label("La fascia finisce il giorno dopo.")
        }
        Label("Mesi in cui hai il Pass Oro o pensi di prenderlo")
        Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
            for (m in (0L..5L).map(month::plusMonths)) {
                val on = m in settings.passMonths
                FilterChip(on, { onChange(settings.copy(passMonths = if (on) settings.passMonths - m else settings.passMonths + m)) }, { Text(MONTH.format(m)) })
            }
        }
        if (pass) {
            Label("Bonus costruttori e ricerca attivo adesso")
            Choice(percents, discount, { "$it%" }) { onChange(settings.copy(discount = it)) }
        }
        if (settings.passMonths.any { it >= month }) Label("Stima per i giorni futuri: " + DISCOUNTS.joinToString { (day, percent) -> "$percent% dal $day" })
    }
}

private fun PlanSettings.hours() = if (activeFrom == activeTo) "sempre" else "$activeFrom–$activeTo"

@Composable
private fun Rule(title: String, detail: String, on: Boolean, onChange: (Boolean) -> Unit) =
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.labelLarge)
            Text(detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(on, onChange)
    }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Hour(label: String, time: LocalTime, onChange: (LocalTime) -> Unit) {
    var asking by rememberSaveable { mutableStateOf(false) }
    FilledTonalButton({ asking = true }) { Text("$label $time") }
    if (!asking) return
    val picker = rememberTimePickerState(time.hour, time.minute, is24Hour = true)
    AlertDialog(
        onDismissRequest = { asking = false },
        confirmButton = { TextButton({ onChange(LocalTime.of(picker.hour, picker.minute)); asking = false }) { Text("Salva") } },
        dismissButton = { TextButton({ asking = false }) { Text("Annulla") } },
        title = { Text("$label delle ore attive") },
        text = { TimeInput(picker) }, // le cifre entrano anche in orizzontale e con caratteri grandi, il quadrante no
    )
}

@Composable
private fun Label(text: String) =
    Text(text, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
