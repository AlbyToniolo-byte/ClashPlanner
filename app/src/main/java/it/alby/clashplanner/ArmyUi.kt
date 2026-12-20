package it.alby.clashplanner

import android.content.ClipboardManager
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri

private const val WARDEN = 28000002

fun LazyGridScope.army(link: String, village: Village, names: Names, onLink: (String) -> Unit) {
    val army = parseArmy(link)
    val levels = village.sections.values.flatten().associate { it.id to it.level }
    wide { LinkField(link, army, onLink) }
    if (army == null) return
    if (army.heroes.isNotEmpty()) wide { Header("Eroi") }
    items(army.heroes) { hero ->
        Panel {
            UnitRow(hero.id, names[hero.id] + if (hero.id == WARDEN && hero.air) " (aria)" else "", levels[hero.id].owned())
            for (id in hero.gear + listOfNotNull(hero.pet)) UnitRow(id, names[id], levels[id].owned(), 36)
        }
    }
    units("Truppe e macchine d'assedio", army.troops, levels, names)
    units("Incantesimi", army.spells, levels, names)
    units("Castello del clan", army.castleTroops + army.castleSpells, emptyMap(), names) // li dona il clan: i tuoi livelli non contano
}

private fun Int?.owned() = if (this == null) "Non ce l'hai" else "Tuo livello: $this"

private fun LazyGridScope.units(title: String, units: List<ArmyUnit>, levels: Map<Int, Int>, names: Names) {
    if (units.isEmpty()) return
    wide { Header(title) }
    // Senza livello non si scrive «non ce l'hai»: l'esportazione non elenca le super truppe e quelle temporanee.
    wide { Panel { for (u in units) UnitRow(u.id, names[u.id], levels[u.id]?.owned(), 40, "×${u.count}") } }
}

@Composable
private fun UnitRow(id: Int, name: String, note: String?, size: Int = 48, count: String = "") =
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Picture(id, R.drawable.ic_war, Slot.LAB.tint(), size)
        Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.titleMedium)
            if (note != null) Soft(note)
        }
        Text(count, style = MaterialTheme.typography.titleMedium)
    }

@Composable
private fun LinkField(link: String, army: Army?, onLink: (String) -> Unit) = Panel {
    val context = LocalContext.current
    val wrong = link.isNotBlank() && army == null
    OutlinedTextField(
        link, onLink, Modifier.fillMaxWidth(), label = { Text("Link dell'esercito") }, singleLine = true, isError = wrong,
        supportingText = { Text(if (wrong) "Non è un link «Copia esercito» valido" else "Nel gioco: condividi un esercito e copia il link") },
    )
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilledTonalButton({
            val clip = context.getSystemService(ClipboardManager::class.java).primaryClip
            onLink(clip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty().trim())
        }) { Text("Incolla") }
        if (army != null) OutlinedButton({
            runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, army.url.toUri())) }
                .onFailure { Toast.makeText(context, "Nessuna app può aprire il link", Toast.LENGTH_LONG).show() }
        }) { Text("Apri nel gioco") }
    }
}
