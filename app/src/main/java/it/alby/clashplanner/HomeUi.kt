package it.alby.clashplanner

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp

/** Risponde alle due domande per cui si apre l'app: cosa avvio adesso e cosa finisce dopo. */
@Composable
fun Running(village: Village, jobs: List<Job>, names: Names, now: Long, opening: Long, resumes: Int) {
    val ready = nextMoves(jobs, now, opening)
    Columns {
        wide { Hero(village, names, now) }
        if (village.timers.any { it.endsAt in (village.exportedAt + 1)..now && it.slot != Slot.HELPER }) wide {
            Panel { Text("Qualcosa è finito: avvia i nuovi lavori nel gioco ed esporta di nuovo.", style = MaterialTheme.typography.bodyMedium) }
        }
        if (ready.isNotEmpty()) {
            // Fuori dalle ore attive si vede comunque cosa fare alla riapertura.
            wide { if (opening <= now) Header("Da avviare adesso") else Header("Prossima mossa", "da ${clock(ready.maxOf { it.start })}") }
            items(ready) {
                Entry(it.slot.icon, it.slot.tint(), target(names[it.id], it.level), price(it), remaining(it.end - it.start), if (it.helped && it.slot == Slot.BUILDER) "Con apprendista" else "", it.id, it.level - 1)
            }
        }
        for ((slot, timers) in village.timers.groupBy { it.slot }.toSortedMap()) {
            val helper = slot == Slot.HELPER
            wide { Header(slot.label, if (helper) "" else "${timers.count { it.endsAt > now }} in corso") }
            items(timers) { t ->
                val done = t.endsAt <= now
                Entry(
                    slot.icon, slot.tint(), names[t.id],
                    // Con l'aiutante è una stima: il gioco mostra un tempo più lungo, senza i turni futuri.
                    if (helper) "Livello ${t.level}" else "Liv. ${t.level} → ${t.level + 1} · ${if (t.helped) "circa " else ""}${clock(t.endsAt)}",
                    if (helper && done) "pronto" else remaining(t.endsAt - now),
                    if (t.helped) "Con aiutante" else "", t.id, t.level,
                )
            }
        }
        wide { AutoImport(resumes) }
        wide { Unofficial() }
    }
}

@Composable
private fun Hero(village: Village, names: Names, now: Long) {
    val active = village.timers.filter { it.endsAt > now && it.slot != Slot.HELPER }
    val busy = active.count { it.slot == Slot.BUILDER && !it.extra }
    val total = maxOf(village.builders(), busy)
    val next = active.firstOrNull()
    val soft = Color.White.copy(alpha = 0.75f)
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(Ink).padding(24.dp)) {
        Text(if (next == null) "Nessun miglioramento in corso" else "Prossimo a finire", color = soft, style = MaterialTheme.typography.bodyMedium)
        if (next != null) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(names[next.id], color = Color.White, style = MaterialTheme.typography.titleLarge)
                    Text(remaining(next.endsAt - now), Modifier.padding(top = 8.dp), color = Gold, style = MaterialTheme.typography.headlineMedium)
                    Text((if (next.helped) "circa " else "") + clock(next.endsAt), color = soft, style = MaterialTheme.typography.bodyMedium)
                }
                Picture(next.id, next.slot.icon, Color.White, 88, next.level)
            }
        }
        Row(Modifier.padding(top = 24.dp), Arrangement.spacedBy(4.dp)) {
            repeat(total) { Box(Modifier.weight(1f).height(8.dp).background(if (it < busy) Gold else Color.White.copy(alpha = 0.2f), CircleShape)) }
        }
        val free = total - busy
        Text(
            when (free) { 0 -> "Tutti i $total costruttori al lavoro"; 1 -> "1 costruttore libero su $total"; else -> "$free costruttori liberi su $total" },
            Modifier.padding(top = 8.dp), color = Color.White, style = MaterialTheme.typography.labelLarge,
        )
    }
}

@Composable
private fun AutoImport(resumes: Int) {
    val context = LocalContext.current
    var on by remember { mutableStateOf(ExitWatcher.enabled(context)) }
    val seeApps = remember(resumes) { ExitWatcher.canSeeApps(context) }
    val open = remember(resumes) { ExitWatcher.canOpen(context) }
    Panel(Modifier.padding(top = 16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f)) {
                Text("Importa quando esco dal gioco", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Nel gioco tocca Copia in Esportazione dati: al resto pensa l'app. Legge solo ciò che copi mentre giochi.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(on, { on = it; ExitWatcher.enable(context, it) })
        }
        if (on && !seeApps) FilledTonalButton({ context.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) }) { Text("Concedi accesso ai dati di utilizzo") }
        if (on && !open) FilledTonalButton({
            context.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}")))
        }) { Text("Concedi mostra sopra altre app") }
    }
}

/** Primo avvio: spiega i tre passaggi e mette il pulsante subito sotto. */
@Composable
fun Welcome(onImport: () -> Unit) = Column(Modifier.fillMaxSize().padding(24.dp), Arrangement.spacedBy(16.dp, Alignment.CenterVertically)) {
    Text("Porta qui il tuo villaggio", style = MaterialTheme.typography.headlineMedium)
    listOf(
        "Nel gioco apri Impostazioni → Altre impostazioni", "In Esportazione dati tocca Copia", "Torna qui: l'importazione parte da sola",
    ).forEachIndexed { i, step ->
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(32.dp).background(Ink, CircleShape), Alignment.Center) { Text("${i + 1}", color = Gold, style = MaterialTheme.typography.labelLarge) }
            Text(step, style = MaterialTheme.typography.bodyLarge)
        }
    }
    Button(onImport, Modifier.padding(top = 8.dp).fillMaxWidth().height(56.dp)) {
        Icon(painterResource(R.drawable.ic_import), null, Modifier.padding(end = 8.dp).size(20.dp))
        Text("Importa dagli appunti", style = MaterialTheme.typography.titleMedium)
    }
}
