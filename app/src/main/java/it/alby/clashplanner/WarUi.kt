package it.alby.clashplanner

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.util.Locale

fun warLine(war: War, now: Long): String = when {
    war.end in 1..now -> "Guerra finita: in attesa di aggiornamento"
    war.attacksLeft == null -> "Non partecipi a questa guerra"
    war.state == "preparation" && war.start > now -> "Preparazione: attacchi dal ${clock(war.start)}"
    war.attacksLeft == 0 -> "Attacchi fatti"
    else -> "${if (war.attacksLeft == 1) "1 attacco" else "${war.attacksLeft} attacchi"} da fare entro ${clock(war.end)}"
}

/** Punteggio, poi ciò che serve per decidere: i tuoi attacchi, chi manca, quale base scegliere. */
fun LazyGridScope.war(state: OnlineState, now: Long) {
    val war = state.war
    wide { Header(if (war?.league == true) "Lega tra clan" else "Guerra tra clan") }
    if (war == null) return wide {
        Entry(
            R.drawable.ic_war, MaterialTheme.colorScheme.onSurfaceVariant, if (state.warPrivate) "Guerra non disponibile" else "Nessuna guerra in corso",
            if (state.warPrivate) "Il registro guerre del clan è privato. Un capo può renderlo pubblico." else "Quando il clan ne inizia una, la vedi qui.",
        )
    }
    val fighting = now >= war.start
    wide { Score(war, now, fighting) }
    if (war.bases.isEmpty()) return
    if (fighting) {
        if (war.hits.isNotEmpty()) item { Mine(war) }
        item { Missing(war) }
    }
    wide { Targets(war, fighting) }
}

@Composable
private fun Score(war: War, now: Long, fighting: Boolean) {
    val soft = Color.White.copy(alpha = 0.75f)
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(Violet).padding(24.dp), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("${war.stars}", color = Gold, style = MaterialTheme.typography.headlineMedium)
            Icon(painterResource(R.drawable.ic_star), "stelle", Modifier.size(24.dp), Gold)
            Text("${war.theirStars}", color = Color.White, style = MaterialTheme.typography.headlineMedium)
        }
        Text("Contro ${war.opponent}", color = Color.White, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        Text(warLine(war, now), color = if ((war.attacksLeft ?: 0) > 0) Gold else soft, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center)
        if (fighting && war.bases.isNotEmpty()) Column(Modifier.widthIn(max = 360.dp).padding(top = 8.dp), Arrangement.spacedBy(4.dp)) {
            fun percent(p: Double) = String.format(Locale.ITALIAN, "%.1f%%", p)
            Versus(percent(war.percent), "Distruzione", percent(war.theirPercent))
            Versus("${war.ours.sumOf { it.left }}", "Attacchi rimasti", "${war.theirLeft}")
        }
    }
}

@Composable
private fun Versus(ours: String, label: String, theirs: String) = Row(verticalAlignment = Alignment.CenterVertically) {
    Text(ours, Modifier.weight(1f), Gold, style = MaterialTheme.typography.labelLarge)
    Text(label, color = Color.White.copy(alpha = 0.75f), style = MaterialTheme.typography.bodyMedium)
    Text(theirs, Modifier.weight(1f), Color.White, textAlign = TextAlign.End, style = MaterialTheme.typography.labelLarge)
}

@Composable
private fun Mine(war: War) = Panel {
    Text("I tuoi attacchi", style = MaterialTheme.typography.titleMedium)
    for (h in war.hits) war.bases.firstOrNull { it.position == h.position }?.let { BaseRow(it, h.stars, h.percent) }
}

@Composable
private fun Missing(war: War) {
    var all by rememberSaveable { mutableStateOf(false) }
    val missing = war.ours.filter { it.left > 0 }
    Panel {
        val title = if (missing.isEmpty()) "Hanno attaccato tutti" else "Devono ancora attaccare: ${missing.size}"
        if (missing.size > 5) Title(title, if (all) "Riduci" else "Mostra tutto") { all = !all } else Text(title, style = MaterialTheme.typography.titleMedium)
        for (f in if (all) missing else missing.take(5)) Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            val color = if (f.me) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
            Text("${f.position}", Modifier.widthIn(min = 24.dp), MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelLarge)
            Text(if (f.me) "Tu" else f.name, Modifier.weight(1f), color, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
            Soft(if (f.left == 1) "1 attacco" else "${f.left} attacchi")
        }
    }
}

@Composable
private fun Targets(war: War, fighting: Boolean) {
    var all by rememberSaveable { mutableStateOf(false) }
    val targets = war.targets()
    val me = war.ours.firstOrNull { it.me }?.takeIf { it.left > 0 }
    Panel {
        val title = when { !fighting -> "Basi avversarie"; targets.isEmpty() -> "Tutte le basi hanno tre stelle"; else -> "Basi senza tre stelle: ${targets.size}" }
        if (targets.size > 6) Title(title, if (all) "Riduci" else "Mostra tutto") { all = !all } else Text(title, style = MaterialTheme.typography.titleMedium)
        if (me != null && targets.isNotEmpty()) Soft("Prima quelle con municipio pari o inferiore al tuo, poi per stelle ancora da prendere.")
        for (b in if (all) targets else targets.take(6)) BaseRow(
            b, b.stars.takeIf { fighting }, b.percent,
            when { b.mine -> "Già attaccata da te"; me != null && me.canTake(b) -> "Alla tua portata"; else -> "" },
        )
    }
}

@Composable
private fun BaseRow(base: Base, stars: Int?, percent: Int, note: String = "") = Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
    Picture(TOWN_HALL, R.drawable.ic_home, Color.Transparent, 40, base.townHall)
    Column(Modifier.weight(1f)) {
        Text("${base.position}. ${base.name}", maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelLarge)
        Soft("Municipio ${base.townHall}")
        if (note.isNotEmpty()) Text(note, color = if (base.mine) MaterialTheme.colorScheme.onSurfaceVariant else Slot.PET.tint(), style = MaterialTheme.typography.labelMedium)
    }
    if (stars != null) Column(horizontalAlignment = Alignment.End) {
        Text(starRow(stars), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodyMedium)
        Soft("$percent%")
    }
}
