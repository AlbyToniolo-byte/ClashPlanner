package it.alby.clashplanner

import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.text.NumberFormat
import java.time.Instant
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
    )

    fun save(s: PlanSettings) = prefs.edit()
        .putStringSet("months", s.passMonths.map { it.toString() }.toSet())
        .putInt("discount", s.discount).putString("discountMonth", YearMonth.now().toString())
        .putInt("heroes", s.maxHeroes)
        .putStringSet("favourites", s.favourites.map { it.toString() }.toSet())
        .apply()
}

private val MONTH = DateTimeFormatter.ofPattern("MMM yy", Locale.ITALIAN)
private val DATE = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ITALIAN)
private val NUMBER = NumberFormat.getIntegerInstance(Locale.ITALIAN)
private val RESOURCES = mapOf("Gold" to "oro", "Elixir" to "elisir", "Dark Elixir" to "elisir nero")
private fun date(seconds: Long) = DATE.format(Instant.ofEpochSecond(seconds).atZone(ZoneId.systemDefault()))

@Composable
fun PlanTab(village: Village, names: Names, data: GameData, settings: PlanSettings, onChange: (PlanSettings) -> Unit) {
    val now = remember(village, settings) { now() }
    val jobs = remember(village, settings) { plan(village, data, settings, now) }
    val heroesOut = village.timers.filter { it.endsAt > now && data[it.id]?.kind == "heroes" }
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            Card(Modifier.padding(16.dp).fillMaxWidth()) {
                Column(Modifier.padding(16.dp), Arrangement.spacedBy(4.dp)) {
                    Text(
                        if (heroesOut.isEmpty()) "Guerra: nessun eroe in miglioramento"
                        else "Guerra sconsigliata fino al ${clock(heroesOut.maxOf { it.endsAt })}: ${heroesOut.joinToString { names[it.id] }} in miglioramento",
                        style = MaterialTheme.typography.titleSmall,
                    )
                    for (slot in listOf(Slot.BUILDER, Slot.LAB, Slot.PET)) {
                        jobs.filter { it.slot == slot }.maxOfOrNull { it.end }?.let { Text("${slot.label}: al massimo il ${date(it)}") }
                    }
                    Text(
                        "Date teoriche: suppongono risorse sempre sufficienti e nessuna pausa. Tocca un lavoro per dargli la precedenza (★).",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }
        item {
            Row(Modifier.padding(horizontal = 16.dp).horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
                Text("Eroi insieme", Modifier.padding(top = 14.dp))
                for (n in 0..6) FilterChip(settings.maxHeroes == n, { onChange(settings.copy(maxHeroes = n)) }, { Text("$n") })
            }
        }
        item { PassBonus(settings, onChange) }
        for (slot in listOf(Slot.BUILDER, Slot.LAB, Slot.PET)) {
            // Oltre i prossimi lavori il piano cambierà comunque a ogni esportazione.
            val next = jobs.filter { it.slot == slot }.take(if (slot == Slot.BUILDER) 24 else 12)
            if (next.isEmpty()) continue
            item { Header("${slot.label}: prossimi lavori") }
            items(next) { job ->
                val star = job.id in settings.favourites
                ListItem(
                    modifier = Modifier.clickable {
                        onChange(settings.copy(favourites = if (star) settings.favourites - job.id else settings.favourites + job.id))
                    },
                    headlineContent = { Text((if (star) "★ " else "") + "${names[job.id]} → ${job.level}") },
                    supportingContent = {
                        val discount = if (job.discount > 0) " · Pass −${job.discount}%" else ""
                        Text("${if (job.start <= now) "Ora" else clock(job.start)} · ${NUMBER.format(job.cost)} ${RESOURCES[job.resource] ?: job.resource}$discount")
                    },
                    trailingContent = { Text(remaining(job.end - job.start)) },
                )
            }
        }
    }
}

@Composable
private fun PassBonus(settings: PlanSettings, onChange: (PlanSettings) -> Unit) {
    val month = YearMonth.now()
    Column(Modifier.padding(horizontal = 16.dp)) {
        Text("Pass Oro: mesi in cui ce l'hai o pensi di prenderlo", Modifier.padding(top = 8.dp))
        Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
            for (m in (0L..5L).map(month::plusMonths)) {
                val on = m in settings.passMonths
                FilterChip(on, { onChange(settings.copy(passMonths = if (on) settings.passMonths - m else settings.passMonths + m)) }, { Text(MONTH.format(m)) })
            }
        }
        if (month in settings.passMonths) {
            Text("Bonus costruttori e ricerca attivo adesso")
            Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
                for (p in listOf(0, 10, 15, 20)) FilterChip(settings.discount == p, { onChange(settings.copy(discount = p)) }, { Text("$p%") })
            }
        }
        if (settings.passMonths.any { it > month }) {
            Text("Mesi futuri: stima del $FULL_DISCOUNT% dal giorno $FULL_DISCOUNT_DAY.", style = MaterialTheme.typography.bodySmall)
        }
    }
}
