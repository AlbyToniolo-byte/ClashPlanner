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
    var chosen by rememberSaveable { mutableIntStateOf(CLAN_CASTLE) }
    val present = data.defenses.filterValues { it.maxLevel(townHall) != null }.keys.sortedWith(compareBy({ it != CLAN_CASTLE }, { names[it] }))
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
    // Il Fulmine resta com'era scelto, ma qui non conta.
    val lightning = if (defense.lightningProof) 0 else data.lightning.getOrElse(zap - 1) { 0 }
    val permille = data.earthquake.getOrElse(quake - 1) { 0 }
    val gearDamage = gear.sumOf { (_, g, used) -> g.on(id, used.intValue) }

    val found = combos(hitpoints, lightning, permille, gearDamage, data.lightningSpace, data.earthquakeSpace)
    // Si propone la combinazione meno ingombrante. Le correzioni a mano valgono finché non cambia ciò da cui dipende.
    val best = found.firstOrNull()
    var zaps by rememberSaveable(id, hitpoints, lightning, permille, gearDamage) { mutableIntStateOf(best?.lightnings ?: 0) }
    var quakes by rememberSaveable(id, hitpoints, lightning, permille, gearDamage) { mutableIntStateOf(best?.earthquakes ?: 0) }

    @Composable
    fun choices(modifier: Modifier) = Column(modifier, Arrangement.spacedBy(8.dp)) {
        Panel {
            Text("Edificio da distruggere", style = MaterialTheme.typography.titleMedium)
            Defenses(id, level, present, names) { chosen = it }
            Stepper("Municipio avversario", townHall, data.townHalls) { townHall = it }
            Stepper("Livello dell'edificio", level, 1..top, if (level == top) "Massimo per il municipio $townHall" else "Massimo: $top") { level = it }
            val charges = defense.maxCharge(level, townHall)
            if (charges > 0) Stepper("Supercarica", charge, 0..charges) { charge = it }
            Line("Punti vita", NUMBER.format(hitpoints))
            Soft("I livelli degli edifici avversari non sono pubblici: si parte dal massimo, correggi guardando la base nel gioco.")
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
            Text("Livello dei tuoi incantesimi", style = MaterialTheme.typography.titleMedium)
            for ((spell, value, set) in listOf(Triple(LIGHTNING, zap) { v: Int -> zap = v }, Triple(EARTHQUAKE, quake) { v: Int -> quake = v })) {
                if (spell == LIGHTNING && defense.lightningProof) continue
                val own = mine(spell)
                val last = (if (spell == LIGHTNING) data.lightning else data.earthquake).size
                Stepper(if (spell == LIGHTNING) "Fulmine" else "Terremoto", value, 0..last, if (own == 0) "Non risulta nel villaggio" else "Tuo livello: $own", spell, onChange = set)
            }
            if (defense.lightningProof) Soft("Il Fulmine non danneggia questo edificio.")
        }
    }

    @Composable
    fun results(modifier: Modifier) = Column(modifier.semantics { liveRegion = LiveRegionMode.Polite }, Arrangement.spacedBy(8.dp)) {
        Panel {
            // Altezza fissa: quando compare «Ripristina» i pulsanti sotto non devono spostarsi mentre li si tocca.
            Row(Modifier.height(48.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Quanti incantesimi", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                if (best != null && (zaps != best.lightnings || quakes != best.earthquakes)) TextButton({ zaps = best.lightnings; quakes = best.earthquakes }) { Text("Ripristina") }
            }
            val left = remaining(hitpoints, lightning, permille, gearDamage, zaps, quakes)
            val space = zaps * data.lightningSpace + quakes * data.earthquakeSpace
            // Con incantesimi di livello basso la proposta può superare lo spazio disponibile.
            val most = 0..maxOf(MAX_SPACE, found.maxOfOrNull { maxOf(it.lightnings, it.earthquakes) } ?: 0)
            if (lightning > 0) Stepper("Fulmini", zaps, most, picture = LIGHTNING, zero = "0") { zaps = it }
            if (permille > 0) Stepper("Terremoti", quakes, most, picture = EARTHQUAKE, zero = "0") { quakes = it }
            Text(
                if (left <= 0) "Edificio distrutto" else "Restano ${NUMBER.format(left)} PV",
                color = if (left <= 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error, style = MaterialTheme.typography.titleMedium,
            )
            if (left <= 0) Soft("${NUMBER.format(-left)} di danno in più")
            if (left <= 0 && zaps > 0 && left + lightning > 0) Soft("Con un fulmine in meno: ${NUMBER.format(left + lightning)} PV residui")
            Line("Spazio occupato", count(space, "spazio", "spazi"))
            if (space > MAX_SPACE) Soft("Sono più dei $MAX_SPACE spazi disponibili al massimo tra esercito e castello.")
        }
        if (found.isEmpty()) Panel { Text(if (defense.lightningProof) "I soli terremoti non bastano: aggiungi un equipaggiamento." else "I soli terremoti non bastano: aggiungi il Fulmine o un equipaggiamento.", style = MaterialTheme.typography.bodyMedium) }
        val others = found.filter { it != best && (it.lightnings != zaps || it.earthquakes != quakes) }
        if (others.isNotEmpty()) Panel {
            Text("Altre proporzioni", style = MaterialTheme.typography.titleMedium)
            for (c in others) Option(spells(c), count(c.space, "spazio", "spazi")) { zaps = c.lightnings; quakes = c.earthquakes }
        }
        if (defense.lightningProof) Others(gear, id, hitpoints, permille, data.earthquakeSpace, village, names)
        Panel {
            Soft(
                "Ogni equipaggiamento deve colpire l'edificio una volta, gli incantesimi vanno tutti lì: i costruttori possono ripararlo. " +
                    "Terremoti ripetuti valgono un terzo, un quinto, un settimo del primo." +
                    if (id == CLAN_CASTLE) " La Sfera infuocata punta la difesa più vicina: il castello deve stare nell'area dell'esplosione." else "",
            )
        }
    }
    BoxWithConstraints {
        if (maxWidth >= 640.dp) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { choices(Modifier.weight(1f)); results(Modifier.weight(1f)) }
        else Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { choices(Modifier); results(Modifier) }
    }
}

/** Le altre strade con i propri livelli, senza dover accendere e spegnere gli equipaggiamenti uno alla volta. */
@Composable
private fun Others(gear: List<Triple<Int, Ability, MutableIntState>>, target: Int, hitpoints: Int, permille: Int, space: Int, village: Village, names: Names) {
    val levels = village.sections["equipment"].orEmpty().associate { it.id to it.level }
    // Vale il livello scelto sopra; per quelli spenti, il proprio.
    val damage = gear.associate { (item, g, used) -> item to g.on(target, if (used.intValue > 0) used.intValue else (levels[item] ?: 0).coerceAtMost(g.damage.size)) }.filterValues { it > 0 }
    val chosen = gear.filter { it.third.intValue > 0 }.mapTo(mutableSetOf()) { it.first }
    val others = quakeCombos(hitpoints, permille, damage, space).filter { it.first != chosen }
    if (others.isNotEmpty()) Panel {
        Text("Altre combinazioni con i tuoi livelli", style = MaterialTheme.typography.titleMedium)
        for ((items, c) in others) Option(gear.filter { it.first in items }.joinToString(" + ") { names[it.first] }, spells(c)) {
            // I terremoti si impostano da soli, perché dipendono dagli equipaggiamenti.
            for ((item, g, used) in gear) used.intValue = if (item !in items) 0 else if (used.intValue > 0) used.intValue else levels.getValue(item).coerceAtMost(g.damage.size)
        }
    }
}

private fun count(n: Int, one: String, many: String) = "$n ${if (n == 1) one else many}"

private fun spells(c: Combo) = listOfNotNull(
    if (c.lightnings > 0) count(c.lightnings, "fulmine", "fulmini") else null,
    if (c.earthquakes > 0) count(c.earthquakes, "terremoto", "terremoti") else null,
).joinToString(" + ").ifEmpty { "da soli" }

/** Una combinazione che, toccata, si imposta. */
@Composable
private fun Option(label: String, value: String, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(onClickLabel = "Imposta", role = Role.Button, onClick = onClick),
    Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
) {
    Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
    Text(value, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
}

@Composable
private fun Defenses(id: Int, level: Int, present: List<Int>, names: Names, onSelect: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        Row(
            Modifier.fillMaxWidth().clickable(onClickLabel = "Cambia edificio", role = Role.DropdownList) { open = true },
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
private fun Stepper(label: String, value: Int, range: IntRange, note: String = "", picture: Int? = null, zero: String = "no", onChange: (Int) -> Unit) =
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
            Text(if (value == 0) zero else "$value", Modifier.widthIn(min = 36.dp), textAlign = TextAlign.Center, style = MaterialTheme.typography.titleMedium)
            button("+", "aumenta", value + 1)
        }
    }
