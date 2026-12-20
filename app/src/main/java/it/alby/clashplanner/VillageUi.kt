package it.alby.clashplanner

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

private val GROUPS = linkedMapOf(
    "Eroi" to listOf("heroes", "equipment", "pets", "guardians", "helpers"),
    "Esercito" to listOf("units", "spells", "siege_machines"),
    "Edifici" to listOf("buildings", "traps"),
    "Base del costruttore" to listOf("heroes2", "units2", "buildings2", "traps2"),
)
private val SECTIONS = mapOf(
    "heroes" to "Eroi", "equipment" to "Equipaggiamenti", "pets" to "Animali", "units" to "Truppe", "spells" to "Incantesimi",
    "siege_machines" to "Macchine d'assedio", "guardians" to "Guardiani", "helpers" to "Aiutanti", "buildings" to "Edifici", "traps" to "Trappole",
    "heroes2" to "Eroi", "units2" to "Truppe", "buildings2" to "Edifici", "traps2" to "Trappole",
)

/** Livello massimo al municipio attuale; null quando i dati non lo dicono (mura, equipaggiamenti, Base del costruttore). */
fun Village.maxLevel(data: GameData, item: Item): Int? {
    val townHall = sections["buildings"]?.firstOrNull { it.id == 1000001 }?.level ?: return null
    if (item.id == 1000001) return null
    val top = data[item.id]?.steps?.filter { it.townHall <= townHall }?.maxOfOrNull { it.level } ?: return null
    return maxOf(top, item.level)
}

@Composable
fun Levels(village: Village, names: Names, data: GameData) {
    var group by rememberSaveable { mutableStateOf("Eroi") }
    Columns {
        wide { Choice(GROUPS.keys.toList(), group, { it }) { group = it } }
        for (key in GROUPS.getValue(group)) {
            val list = village.sections[key] ?: continue
            wide { Header(SECTIONS.getValue(key)) }
            items(list) { i ->
                val max = village.maxLevel(data, i)
                Panel {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Picture(i.id, R.drawable.ic_home, MaterialTheme.colorScheme.onSurfaceVariant)
                        Column(Modifier.weight(1f), Arrangement.spacedBy(8.dp)) {
                            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(names[i.id] + if (i.count > 1) " ×${i.count}" else "", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                                Text("${i.level}", style = MaterialTheme.typography.titleMedium, color = if (i.level == max) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
                                if (max != null) Text("/ $max", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            if (max != null) Bar(i.level.toFloat() / max)
                        }
                    }
                }
            }
        }
        wide { Unofficial() }
    }
}

@Composable
fun Bar(progress: Float) = LinearProgressIndicator(
    { progress }, Modifier.fillMaxWidth().height(6.dp), color = MaterialTheme.colorScheme.primary,
    trackColor = MaterialTheme.colorScheme.surfaceContainerHighest, gapSize = 0.dp, drawStopIndicator = {},
)

@Composable
fun <T> Choice(options: List<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit) =
    Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
        for (o in options) FilterChip(o == selected, { onSelect(o) }, { Text(label(o)) })
    }
