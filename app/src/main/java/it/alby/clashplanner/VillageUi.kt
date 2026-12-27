package it.alby.clashplanner

import androidx.compose.foundation.background
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp

private const val PROGRESS = "Progressi"
private const val ARMY_LINK = "Link esercito"
private const val ZAPQUAKE = "ZapQuake"
private const val EDITOR = "Editor basi"
private val GROUPS = linkedMapOf(
    PROGRESS to emptyList(),
    "Eroi" to listOf("heroes", "equipment", "pets", "guardians", "helpers"),
    "Esercito" to listOf("units", "spells", "siege_machines"),
    ARMY_LINK to emptyList(),
    ZAPQUAKE to emptyList(),
    "Edifici" to listOf("buildings", "traps"),
    "Base del costruttore" to listOf("heroes2", "units2", "buildings2", "traps2"),
)
val SECTIONS = mapOf(
    "heroes" to "Eroi", "equipment" to "Equipaggiamenti", "pets" to "Animali", "units" to "Truppe", "spells" to "Incantesimi",
    "siege_machines" to "Macchine d'assedio", "guardians" to "Guardiani", "helpers" to "Aiutanti", "buildings" to "Edifici", "traps" to "Trappole",
    "heroes2" to "Eroi", "units2" to "Truppe", "buildings2" to "Edifici", "traps2" to "Trappole",
)

/** Livello massimo al municipio attuale; null quando i dati non lo dicono (mura, equipaggiamenti, Base del costruttore). */
fun Village.maxLevel(data: GameData, item: Item): Int? {
    val townHall = sections["buildings"]?.firstOrNull { it.id == TOWN_HALL }?.level ?: return null
    if (item.id == TOWN_HALL) return null
    val top = data[item.id]?.steps?.filter { it.townHall <= townHall }?.maxOfOrNull { it.level } ?: return null
    return maxOf(top, item.level)
}

/** Quante voci sono già al massimo e quante in tutto; null se per nessuna si conosce il massimo. */
fun Village.maxed(data: GameData, keys: List<String>): Pair<Int, Int>? {
    val known = keys.flatMap { sections[it].orEmpty() }.mapNotNull { i -> maxLevel(data, i)?.let { i to it } }
    return if (known.isEmpty()) null else known.sumOf { (i, max) -> if (i.level >= max) i.count else 0 } to known.sumOf { it.first.count }
}

/** Con [group] nullo mostra tutte le voci insieme, senza file da scorrere; altrimenti la voce scelta, con il ritorno in alto. */
@Composable
fun Levels(village: Village, names: Names, data: GameData, group: String?, onGroup: (String?) -> Unit) {
    // Ogni voce ritrova scorrimento e scelte quando ci si torna.
    val pages = rememberSaveableStateHolder()
    BackHandler(group != null) { onGroup(null) }
    pages.SaveableStateProvider(group.orEmpty()) {
        if (group == null) Hub(village, data, onGroup)
        else Column {
            Row(Modifier.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton({ onGroup(null) }) { Icon(painterResource(R.drawable.ic_back), "Torna al villaggio") }
                Text(group, style = MaterialTheme.typography.titleLarge)
            }
            Group(group, village, names, data)
        }
    }
}

/** [picture] è una figura di gioco, con il livello che ne decide l'aspetto; senza, si usa [icon]. */
private class Tile(val group: String, val detail: String, val picture: Int? = null, val level: Int = 0, val icon: Int = R.drawable.ic_home, val progress: Float? = null)

@Composable
private fun Hub(village: Village, data: GameData, onGroup: (String?) -> Unit) {
    val context = LocalContext.current
    val townHall = village.sections["buildings"]?.firstOrNull { it.id == TOWN_HALL }?.level ?: 1
    val done = remember(village) { completion(village, data) }
    val saved = remember { Store(context).armies.size }
    fun levels(group: String, picture: Int, level: Int = 0): Tile? {
        val keys = GROUPS.getValue(group)
        if (keys.all { village.sections[it].isNullOrEmpty() }) return null
        val maxed = village.maxed(data, keys)
        return Tile(group, maxed?.let { (top, all) -> "$top su $all al massimo" } ?: "Livelli attuali", picture, level, progress = maxed?.let { (top, all) -> top.toFloat() / all })
    }
    Columns {
        wide {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Panel(onClick = { onGroup(PROGRESS) }) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Picture(TOWN_HALL, R.drawable.ic_home, MaterialTheme.colorScheme.primary, 56, townHall)
                        Column(Modifier.weight(1f)) {
                            Text(PROGRESS, style = MaterialTheme.typography.titleMedium)
                            Soft("Municipio $townHall, livelli guadagnati e trofei")
                        }
                    }
                    LANES.forEachIndexed { i, slot ->
                        Line(slot.label, percent(done[i]))
                        Bar(done[i] / 1000f)
                    }
                }
                Header("Per attaccare")
                Tiles(
                    listOf(
                        Tile(ZAPQUAKE, "Combo per castello e difese", CLAN_CASTLE, 99),
                        Tile(ARMY_LINK, when (saved) { 0 -> "Leggi e salva eserciti"; 1 -> "1 esercito salvato"; else -> "$saved eserciti salvati" }, icon = R.drawable.ic_war),
                    ), onGroup,
                )
                Header("Per difendere")
                Tiles(listOf(Tile(EDITOR, "Disegna una base, controlla raggi e danni, inviala", icon = R.drawable.ic_base_editor))) { context.startActivity(Intent(context, BaseActivity::class.java)) }
                Header("Livelli")
                Tiles(listOfNotNull(levels("Eroi", 28000000), levels("Esercito", 4000008), levels("Edifici", 1000009, 99), levels("Base del costruttore", 1000034, 99)), onGroup)
            }
        }
        wide { Unofficial() }
    }
}

/** Due riquadri per riga sul telefono chiuso, quattro sul pieghevole aperto; quelli della stessa riga hanno la stessa altezza. */
@Composable
private fun Tiles(tiles: List<Tile>, onGroup: (String) -> Unit) = BoxWithConstraints {
    val columns = if (maxWidth >= 600.dp) 4 else 2
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (row in tiles.chunked(columns)) Row(Modifier.height(IntrinsicSize.Min), Arrangement.spacedBy(8.dp)) {
            for (t in row) Panel(Modifier.weight(1f).fillMaxHeight(), { onGroup(t.group) }) {
                if (t.picture == null) Badge(t.icon, MaterialTheme.colorScheme.primary) else Picture(t.picture, t.icon, MaterialTheme.colorScheme.primary, 44, t.level)
                Text(t.group, style = MaterialTheme.typography.titleMedium)
                Soft(t.detail)
                if (t.progress != null) {
                    Spacer(Modifier.weight(1f)) // le barre della stessa riga restano allineate in basso
                    Bar(t.progress)
                }
            }
            repeat(columns - row.size) { if (tiles.size > 2) Spacer(Modifier.weight(1f)) }
        }
    }
}

@Composable
private fun Group(group: String, village: Village, names: Names, data: GameData) {
    val context = LocalContext.current
    val diary = remember(village) { DiaryStore(context).load() }
    val ranked = remember(village) { OnlineStore(context).load()?.ranked }
    val leagues = remember { Leagues(context) }
    val store = remember { Store(context) }
    var link by rememberSaveable { mutableStateOf(store.army) }
    var armies by remember { mutableStateOf(store.armies) }
    Columns {
        if (group == PROGRESS) progress(village, data, names, diary, ranked, leagues)
        if (group == ARMY_LINK) army(link, armies, village, names, { armies = it; store.armies = it }) {
            link = it
            store.army = it
        }
        if (group == ZAPQUAKE) wide { ZapQuake(village, names) }
        for (key in GROUPS.getValue(group)) {
            val list = village.sections[key] ?: continue
            wide { Header(SECTIONS.getValue(key)) }
            items(list) { i ->
                val max = village.maxLevel(data, i)
                Panel {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Picture(i.id, R.drawable.ic_home, MaterialTheme.colorScheme.onSurfaceVariant, level = i.level)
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

/** Barra dell'esperienza: ceralacca su pergamena di giorno, oro con un riflesso di sera. */
@Composable
fun Bar(progress: Float) {
    val fill = accent()
    Box(
        Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(2.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest)
            .semantics { progressBarRangeInfo = ProgressBarRangeInfo(progress.coerceIn(0f, 1f), 0f..1f) },
    ) {
        if (progress > 0f) Box(Modifier.fillMaxWidth(progress.coerceIn(0f, 1f)).fillMaxHeight().background(Brush.verticalGradient(listOf(lerp(fill, Color.White, 0.3f), fill)))) {
            Box(Modifier.fillMaxWidth().height(2.dp).padding(horizontal = 3.dp).offset(y = 1.dp).background(Color.White.copy(alpha = 0.35f)))
        }
    }
}

@Composable
fun <T> Choice(options: List<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit) =
    Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
        for (o in options) FilterChip(o == selected, { onSelect(o) }, { Text(label(o)) })
    }
