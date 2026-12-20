package it.alby.clashplanner

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri

private const val WARDEN = 28000002

fun LazyGridScope.army(link: String, saved: List<SavedArmy>, village: Village, names: Names, onSaved: (List<SavedArmy>) -> Unit, onLink: (String) -> Unit) {
    val army = parseArmy(link)
    val levels = village.sections.values.flatten().associate { it.id to it.level }
    wide { LinkField(onLink) }
    if (saved.isNotEmpty()) wide {
        Column {
            Header("Salvati")
            Choice(saved, saved.find { it.url == army?.url }, { it?.name.orEmpty() }) { onLink(it!!.url) }
        }
    }
    if (army == null) return
    wide { Actions(army, saved, onSaved) }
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

/** Il campo si svuota appena il link è riconosciuto, così è sempre pronto per il prossimo. */
@Composable
private fun LinkField(onLink: (String) -> Unit) = Panel {
    val context = LocalContext.current
    var input by rememberSaveable { mutableStateOf("") }
    fun read(text: String) {
        val army = parseArmy(text)
        input = if (army == null) text else ""
        if (army != null) onLink(army.url)
    }
    val wrong = input.isNotBlank()
    OutlinedTextField(
        input, ::read, Modifier.fillMaxWidth(), label = { Text("Link dell'esercito") }, singleLine = true, isError = wrong,
        supportingText = { Text(if (wrong) "Non è un link «Copia esercito» valido" else "Nel gioco: condividi un esercito e copia il link") },
    )
    FilledTonalButton({
        val clip = context.getSystemService(ClipboardManager::class.java).primaryClip
        read(clip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty().trim())
    }) { Text("Incolla") }
}

@Composable
private fun Actions(army: Army, saved: List<SavedArmy>, onSaved: (List<SavedArmy>) -> Unit) = Panel {
    val context = LocalContext.current
    var editing by rememberSaveable(army.url) { mutableStateOf(false) } // cambiando esercito il nome in corso non vale più
    val known = saved.find { it.url == army.url }
    Text(known?.name ?: "Esercito non salvato", style = MaterialTheme.typography.titleMedium)
    if (editing) NameField(known, { editing = false }, { onSaved(saved - known!!) }) { onSaved(saved.with(SavedArmy(it, army.url))) }
    else FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilledTonalButton({ editing = true }) { Text(if (known == null) "Salva" else "Modifica") }
        // La conferma della copia la mostra Android.
        FilledTonalButton({ context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Link esercito", army.url)) }) { Text("Copia link") }
        OutlinedButton({
            runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, army.url.toUri())) }
                .onFailure { Toast.makeText(context, "Nessuna app può aprire il link", Toast.LENGTH_LONG).show() }
        }) { Text("Apri nel gioco") }
    }
}

/** Eliminare chiede conferma: un esercito cancellato si recupera solo ritrovando il link. */
@Composable
private fun NameField(known: SavedArmy?, onClose: () -> Unit, onDelete: () -> Unit, onSave: (String) -> Unit) {
    var name by rememberSaveable(known) { mutableStateOf(known?.name.orEmpty()) }
    var deleting by rememberSaveable(known) { mutableStateOf(false) }
    if (known != null && deleting) {
        Text("Eliminare «${known.name}»?", style = MaterialTheme.typography.titleMedium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton({ onDelete(); onClose() }) { Text("Sì, elimina", color = MaterialTheme.colorScheme.error) }
            TextButton({ deleting = false }) { Text("Annulla") }
        }
        return
    }
    OutlinedTextField(name, { name = it.take(30) }, Modifier.fillMaxWidth(), label = { Text("Nome dell'esercito") }, singleLine = true)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilledTonalButton({ onSave(name.trim()); onClose() }, enabled = name.isNotBlank()) { Text("Conferma") }
        TextButton(onClose) { Text("Annulla") }
        if (known != null) TextButton({ deleting = true }) { Text("Elimina", color = MaterialTheme.colorScheme.error) }
    }
}
