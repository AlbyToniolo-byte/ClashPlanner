package it.alby.clashplanner

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

private const val LIGHTNING = 26000000
private const val EARTHQUAKE = 26000010
private const val FIREBALL = 90000022

/** Freccia gigante e Zaino a razzo vicini, perché di solito si usano insieme. */
private val GEAR = listOf(90000017, 90000053, FIREBALL)

@Composable
fun ZapQuake(village: Village, names: Names) {
    val context = LocalContext.current
    val data = remember { ZapData.load(context) }
    fun mine(id: Int) = village.sections["spells"]?.firstOrNull { it.id == id }?.level ?: 0
    val home = village.sections["buildings"]?.firstOrNull { it.id == TOWN_HALL }?.level ?: data.townHalls.last

    var townHall by rememberSaveable { mutableIntStateOf(home.coerceIn(data.townHalls)) }
    var chosen by rememberSaveable { mutableIntStateOf(AIR_DEFENSE) }
    val present = data.defenses.filterValues { it.maxLevel(townHall) != null }.keys.sortedBy { names[it] }
    // Scendendo di municipio la difesa scelta può non esistere: si mostra un'altra, ma risalendo torna quella.
    val id = if (chosen in present) chosen else present.first()
    val defense = data.defenses.getValue(id)
    val top = defense.maxLevel(townHall)!!
    var level by rememberSaveable(townHall, id) { mutableIntStateOf(top) }
    var charge by rememberSaveable(townHall, id, level) { mutableIntStateOf(0) }
    var zap by rememberSaveable(mine(LIGHTNING)) { mutableIntStateOf(mine(LIGHTNING).coerceAtMost(data.lightning.size)) }
    var quake by rememberSaveable(mine(EARTHQUAKE)) { mutableIntStateOf(mine(EARTHQUAKE).coerceAtMost(data.earthquake.size)) }
    val hitpoints = defense.hitpoints(level, charge)
    fun owned(id: Int) = village.sections["equipment"]?.firstOrNull { it.id == id }?.level ?: 0
    // 0 = non usato. Freccia e zaino partono insieme, se ci sono; la Sfera infuocata è di solito un attacco a parte.
    val gear = GEAR.map { item ->
        val g = data.gear.getValue(item)
        val own = owned(item).coerceAtMost(g.damage.size)
        key(item) { Triple(item, g, rememberSaveable(own) { mutableIntStateOf(if (item == FIREBALL) 0 else own) }) }
    }
    val gearDamage = gear.sumOf { (_, g, used) -> g.on(id, used.intValue) }

    @Composable
    fun choices(modifier: Modifier) = Column(modifier, Arrangement.spacedBy(8.dp)) {
        Panel {
            Text("Difesa da distruggere", style = MaterialTheme.typography.titleMedium)
            Defenses(id, level, present, names) { chosen = it }
            Stepper("Municipio avversario", townHall, data.townHalls) { townHall = it }
            Stepper("Livello della difesa", level, 1..top, if (level == top) "Massimo per il municipio $townHall" else "Massimo: $top") { level = it }
            val charges = defense.maxCharge(level, townHall)
            if (charges > 0) Stepper("Supercarica", charge, 0..charges) { charge = it }
            Line("Punti vita", NUMBER.format(hitpoints))
            Soft("I livelli delle difese avversarie non sono pubblici: si parte dal massimo, correggi guardando la base nel gioco.")
        }
        Panel {
            Text("I tuoi equipaggiamenti", style = MaterialTheme.typography.titleMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for ((item, g, used) in gear) FilterChip(
                    used.intValue > 0,
                    { used.intValue = if (used.intValue > 0) 0 else owned(item).coerceAtMost(g.damage.size).takeIf { it > 0 } ?: g.damage.size },
                    { Text(names[item]) },
                )
            }
            for ((item, g, used) in gear) if (used.intValue > 0) {
                val own = owned(item)
                Stepper(
                    names[item], used.intValue, 1..g.damage.size,
                    "${NUMBER.format(g.on(id, used.intValue))} danni\n" + if (own == 0) "Non risulta nel villaggio" else "Tuo livello: $own", item,
                ) { used.intValue = it }
            }
            if (gearDamage > 0) Line("Punti vita da finire con gli incantesimi", NUMBER.format((hitpoints - gearDamage).coerceAtLeast(0)))
        }
        Panel {
            Text("I tuoi incantesimi", style = MaterialTheme.typography.titleMedium)
            for ((spell, value, set) in listOf(Triple(LIGHTNING, zap) { v: Int -> zap = v }, Triple(EARTHQUAKE, quake) { v: Int -> quake = v })) {
                val own = mine(spell)
                val last = (if (spell == LIGHTNING) data.lightning else data.earthquake).size
                Stepper(if (spell == LIGHTNING) "Fulmine" else "Terremoto", value, 0..last, if (own == 0) "Non risulta nel villaggio" else "Tuo livello: $own", spell, set)
            }
        }
    }

    @Composable
    fun results(modifier: Modifier) = Column(modifier.semantics { liveRegion = LiveRegionMode.Polite }, Arrangement.spacedBy(8.dp)) {
        val found = combos(hitpoints, data.lightning.getOrElse(zap - 1) { 0 }, data.earthquake.getOrElse(quake - 1) { 0 }, gearDamage, data.lightningSpace, data.earthquakeSpace)
        if (found.isEmpty()) Panel { Text("Così la difesa resta in piedi. Aggiungi il Fulmine o un equipaggiamento.", style = MaterialTheme.typography.bodyMedium) }
        for (c in found) Result(c, gear.filter { it.third.intValue > 0 }.map { names[it.first] })
        Panel {
            Soft(
                "Ogni equipaggiamento deve colpire la difesa una volta, gli incantesimi vanno tutti lì: i costruttori possono ripararla. " +
                    "Terremoti ripetuti valgono un terzo, un quinto, un settimo del primo.",
            )
        }
    }
    BoxWithConstraints {
        if (maxWidth >= 640.dp) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { choices(Modifier.weight(1f)); results(Modifier.weight(1f)) }
        else Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { choices(Modifier); results(Modifier) }
    }
}

private fun count(n: Int, one: String, many: String) = "$n ${if (n == 1) one else many}"

@Composable
private fun Result(c: Combo, gear: List<String>) = Panel {
    val parts = gear + listOfNotNull(
        if (c.lightnings > 0) count(c.lightnings, "fulmine", "fulmini") else null,
        if (c.earthquakes > 0) count(c.earthquakes, "terremoto", "terremoti") else null,
    )
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f)) {
            Text(parts.joinToString(" + "), style = MaterialTheme.typography.titleMedium)
            Soft("PV residui: 0, con ${NUMBER.format(c.spare)} di danno in più")
            if (c.lightnings > 0) Soft("Con un fulmine in meno: ${NUMBER.format(c.short)} PV residui")
        }
        Text(count(c.space, "spazio", "spazi"), style = MaterialTheme.typography.titleMedium, softWrap = false)
    }
}

@Composable
private fun Defenses(id: Int, level: Int, present: List<Int>, names: Names, onSelect: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        Row(
            Modifier.fillMaxWidth().clickable(onClickLabel = "Cambia difesa", role = Role.DropdownList) { open = true },
            Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
        ) {
            Picture(id, R.drawable.ic_home, Slot.BUILDER.tint(), level = level)
            Text(names[id], Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            Text("Cambia", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
        }
        DropdownMenu(open, { open = false }) {
            for (d in present) DropdownMenuItem({ Text(names[d]) }, { onSelect(d); open = false }, leadingIcon = { Picture(d, R.drawable.ic_home, Color.Transparent, 36, 99) })
        }
    }
}

/** Più comodo di una fila di livelli da scorrere: di solito ci si sposta di uno o due dal valore proposto. */
@Composable
private fun Stepper(label: String, value: Int, range: IntRange, note: String = "", picture: Int? = null, onChange: (Int) -> Unit) =
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        if (picture != null) Picture(picture, R.drawable.ic_lab, Slot.LAB.tint(), 40)
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.labelLarge)
            if (note.isNotEmpty()) Soft(note)
        }
        @Composable
        fun button(sign: String, description: String, to: Int) = FilledTonalIconButton({ onChange(to) }, enabled = to in range) {
            Text(sign, Modifier.semantics { contentDescription = "$label: $description" }, style = MaterialTheme.typography.titleMedium)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            button("−", "diminuisci", value - 1)
            Text(if (value == 0) "no" else "$value", Modifier.widthIn(min = 36.dp), textAlign = TextAlign.Center, style = MaterialTheme.typography.titleMedium)
            button("+", "aumenta", value + 1)
        }
    }
