package it.alby.clashplanner

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

data class Ores(val shiny: Long = 0, val glowy: Long = 0, val starry: Long = 0) {
    operator fun plus(o: Ores) = Ores(shiny + o.shiny, glowy + o.glowy, starry + o.starry)
}

data class GearStep(val level: Int, val cost: Ores, val townHall: Int, val smithy: Int)
class Gear(val hero: Int, val steps: List<GearStep>)

/** [next] è il costo del prossimo livello, [total] quello fino a [max], il livello più alto consentito ora dal fabbro. */
data class GearJob(val id: Int, val hero: Int, val level: Int, val max: Int, val next: Ores, val total: Ores)

private const val SMITHY = 1000070

/**
 * Prima i preferiti, perché solo chi gioca sa quali usa, poi quelli presenti in più eserciti salvati ([uses]). Poi i più avanzati: sono quelli su cui hai già speso.
 * Gli equipaggiamenti si migliorano all'istante, quindi contano i minerali e non il tempo.
 */
fun gearPlan(village: Village, data: GameData, favourites: Set<Int>, uses: Map<Int, Int> = emptyMap()): List<GearJob> {
    val buildings = village.sections["buildings"].orEmpty()
    fun level(id: Int) = buildings.filter { it.id == id }.maxOfOrNull { it.level } ?: 0
    val smithy = level(SMITHY)
    val townHall = level(TOWN_HALL)
    return village.sections["equipment"].orEmpty().mapNotNull { item ->
        val gear = data.gear[item.id] ?: return@mapNotNull null
        val steps = gear.steps.filter { it.level > item.level && it.smithy <= smithy && it.townHall <= townHall }
        if (steps.isEmpty()) return@mapNotNull null
        GearJob(item.id, gear.hero, item.level, steps.last().level, steps.first().cost, steps.fold(Ores()) { sum, s -> sum + s.cost })
    }.sortedWith(compareBy({ it.id !in favourites }, { -(uses[it.id] ?: 0) }, { -it.level }, { it.id }))
}

fun LazyGridScope.gear(village: Village, data: GameData, names: Names, settings: PlanSettings, uses: Map<Int, Int>, onChange: (PlanSettings) -> Unit) {
    val jobs = gearPlan(village, data, settings.favourites, uses)
    val starred = jobs.filter { it.id in settings.favourites }
    // Senza stelle, quelli degli eserciti salvati dicono già che cosa usi.
    val mine = starred.ifEmpty { jobs.filter { it.id in uses } }
    if (village.sections["equipment"].orEmpty().isNotEmpty()) wide {
        Panel {
            val done = completion(village, data).last()
            Line("Completamento per il tuo municipio", percent(done))
            Bar(done / 1000f)
        }
    }
    wide {
        Panel {
            Text(
                when { jobs.isEmpty() -> "Equipaggiamenti già al massimo"; mine.isEmpty() -> "Per portare tutto al massimo"; starred.isEmpty() -> "Per portare al massimo quelli dei tuoi eserciti"; else -> "Per portare al massimo i preferiti" },
                style = MaterialTheme.typography.titleMedium,
            )
            if (jobs.isNotEmpty()) OreRow(mine.ifEmpty { jobs }.fold(Ores()) { sum, j -> sum + j.total })
            Text(
                when {
                    jobs.isEmpty() -> "Il fabbro a questo livello non permette altro."
                    mine.isEmpty() -> "Segna con la stella quelli che usi: passano in cima e il totale conta solo loro."
                    else -> "Il massimo dipende dal livello del fabbro."
                },
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    items(jobs) { GearRow(it, names, settings, uses[it.id] ?: 0, onChange) }
}

@Composable
private fun GearRow(job: GearJob, names: Names, settings: PlanSettings, armies: Int, onChange: (PlanSettings) -> Unit) = Panel {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Picture(job.id, R.drawable.ic_build, Slot.LAB.tint())
        Column(Modifier.weight(1f)) {
            Text(names[job.id], style = MaterialTheme.typography.titleMedium)
            Text("${names[job.hero]} · liv. ${job.level} su ${job.max}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            inArmies(armies)?.let { Text(it, style = MaterialTheme.typography.labelLarge, color = Slot.LAB.tint()) }
        }
        Star(job.id, settings, onChange)
    }
    Cost("Livello ${job.level + 1}", job.next)
    if (job.max > job.level + 1) Cost("Fino al ${job.max}", job.total)
}

@Composable
private fun Cost(label: String, ores: Ores) = Column {
    Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    OreRow(ores)
}

@Composable
private fun OreRow(ores: Ores) = Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
    for ((name, label, amount) in listOf(Triple("shiny_ore", "lucenti", ores.shiny), Triple("glowy_ore", "raffinati", ores.glowy), Triple("starry_ore", "stellari", ores.starry))) {
        if (amount > 0) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            SmallPicture(name, "Minerali $label")
            Text(NUMBER.format(amount), style = MaterialTheme.typography.labelLarge, softWrap = false)
        }
    }
}
