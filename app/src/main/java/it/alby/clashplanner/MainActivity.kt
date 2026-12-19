package it.alby.clashplanner

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

class MainActivity : ComponentActivity() {
    private lateinit var store: Store
    private var village by mutableStateOf<Village?>(null)
    private var resumes by mutableIntStateOf(0)
    private val askNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        store = Store(this)
        village = store.load()
        if (savedInstanceState == null) askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        val names = Names(this)
        val data = GameData.load(this)
        val plans = PlanStore(this)
        setContent { App(village, names, data, plans, resumes, { village = store.load() }) { importClipboard(silent = false) } }
    }

    // I permessi si concedono nelle Impostazioni: al ritorno vanno ricontrollati.
    override fun onResume() {
        super.onResume()
        ExitWatcher.sync(this)
        resumes++
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus) return
        // Il riquadro rapido può aver importato mentre l'app era aperta: rileggi sempre.
        if (store.hasNewClip()) importClipboard(silent = true) else village = store.load()
    }

    private fun importClipboard(silent: Boolean) {
        val result = runCatching { store.importClipboard() }
        village = store.load()
        // All'apertura gli appunti contengono spesso altro: in quel caso non disturbare.
        if (!silent || result.isFailure || result.getOrNull() == ImportResult.IMPORTED) {
            val message = result.fold({ it.message }, { "Importazione non riuscita: ${it.message}" })
            Toast.makeText(this, message, Toast.LENGTH_LONG).show()
        }
    }
}

private val SECTIONS = linkedMapOf(
    "heroes" to "Eroi", "equipment" to "Equipaggiamenti", "pets" to "Animali", "units" to "Truppe", "spells" to "Incantesimi",
    "siege_machines" to "Macchine d'assedio", "guardians" to "Guardiani", "helpers" to "Aiutanti", "buildings" to "Edifici", "traps" to "Trappole",
    "heroes2" to "Base del costruttore: eroi", "units2" to "Base del costruttore: truppe",
    "buildings2" to "Base del costruttore: edifici", "traps2" to "Base del costruttore: trappole",
)
private val WHEN = DateTimeFormatter.ofPattern("EEE d MMM, HH:mm", Locale.ITALIAN)
fun clock(seconds: Long) = WHEN.format(Instant.ofEpochSecond(seconds).atZone(ZoneId.systemDefault()))

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun App(village: Village?, names: Names, data: GameData, plans: PlanStore, resumes: Int, onLevels: () -> Unit, onImport: () -> Unit) {
    val context = LocalContext.current
    MaterialTheme(if (isSystemInDarkTheme()) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)) {
        var tab by rememberSaveable { mutableIntStateOf(0) }
        var settings by remember { mutableStateOf(plans.load()) }
        val change = { s: PlanSettings -> settings = s; plans.save(s); Widget.update(context) }
        Scaffold(
            topBar = { TopAppBar(title = { Text("Clash Planner") }, actions = { TextButton(onImport) { Text("Importa") } }) },
        ) { padding ->
            Column(Modifier.padding(padding).fillMaxSize()) {
                if (village == null) {
                    Text(
                        "Nel gioco apri Impostazioni → Altre impostazioni → Esportazione dati e tocca Copia. " +
                            "Poi torna qui: l'importazione parte da sola. Puoi anche aggiungere il riquadro " +
                            "«Importa villaggio» alle Impostazioni rapide.",
                        Modifier.padding(24.dp),
                    )
                } else {
                    PrimaryTabRow(tab) {
                        listOf("In corso", "Piano", "Guerra", "Livelli").forEachIndexed { i, title ->
                            Tab(tab == i, { tab = i }, text = { Text(title) })
                        }
                    }
                    when (tab) {
                        0 -> Running(village, names, resumes)
                        1 -> PlanTab(village, names, data, settings, change)
                        2 -> OnlineTab(onLevels)
                        else -> Levels(village, names)
                    }
                }
            }
        }
    }
}

@Composable
private fun Running(village: Village, names: Names, resumes: Int) {
    val now by produceState(now()) {
        while (true) {
            delay(10_000)
            value = now()
        }
    }
    Columns {
        wide { Text("${village.tag} · esportato ${clock(village.exportedAt)}", Modifier.padding(16.dp), style = MaterialTheme.typography.bodySmall) }
        if (village.timers.isEmpty()) wide { Text("Nessun miglioramento in corso.", Modifier.padding(16.dp)) }
        for ((slot, timers) in village.timers.groupBy { it.slot }.toSortedMap()) {
            val helper = slot == Slot.HELPER
            wide { Header(if (helper) slot.label else "${slot.label} · ${timers.count { it.endsAt > now }} in corso") }
            items(timers) { t ->
                ListItem(
                    headlineContent = { Text(names[t.id]) },
                    supportingContent = {
                        val what = if (helper) "Livello ${t.level}" else "Livello ${t.level} → ${t.level + 1}"
                        // Con l'aiutante è una stima: il gioco mostra un tempo più lungo, senza i turni futuri.
                        Text("$what · ${if (t.helped) "circa " else ""}${clock(t.endsAt)}" + if (t.helped) " · con aiutante" else "")
                    },
                    trailingContent = {
                        Text(if (helper && t.endsAt <= now) "pronto" else remaining(t.endsAt - now), style = MaterialTheme.typography.titleMedium)
                    },
                )
            }
        }
        if (village.timers.any { it.endsAt <= now && it.slot != Slot.HELPER }) wide {
            Text("Qualcosa è finito: avvia i nuovi lavori nel gioco ed esporta di nuovo.", Modifier.padding(16.dp))
        }
        wide { AutoImport(resumes) }
    }
}

@Composable
private fun AutoImport(resumes: Int) {
    val context = LocalContext.current
    var on by remember { mutableStateOf(ExitWatcher.enabled(context)) }
    val seeApps = remember(resumes) { ExitWatcher.canSeeApps(context) }
    val open = remember(resumes) { ExitWatcher.canOpen(context) }
    Column {
        Header("Importazione automatica")
        ListItem(
            headlineContent = { Text("Importa quando esco dal gioco") },
            supportingContent = { Text("Nel gioco tocca Copia in Esportazione dati: al resto pensa l'app. Legge solo ciò che copi mentre giochi.") },
            trailingContent = { Switch(on, { on = it; ExitWatcher.enable(context, it) }) },
        )
        if (on && !seeApps) TextButton({ context.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) }, Modifier.padding(horizontal = 8.dp)) {
            Text("Manca: accesso ai dati di utilizzo")
        }
        if (on && !open) TextButton(
            { context.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}"))) },
            Modifier.padding(horizontal = 8.dp),
        ) { Text("Manca: mostra sopra altre app") }
    }
}

@Composable
private fun Levels(village: Village, names: Names) {
    Columns {
        for ((key, label) in SECTIONS) {
            val list = village.sections[key] ?: continue
            wide { Header(label) }
            items(list) { i ->
                ListItem(
                    headlineContent = { Text(names[i.id] + if (i.count > 1) " ×${i.count}" else "") },
                    trailingContent = { Text("liv. ${i.level}", style = MaterialTheme.typography.titleMedium) },
                )
            }
        }
    }
}

/** Una colonna sul telefono chiuso, due sul pieghevole aperto. */
@Composable
fun Columns(content: LazyGridScope.() -> Unit) = LazyVerticalGrid(GridCells.Adaptive(340.dp), Modifier.fillMaxSize(), content = content)

fun LazyGridScope.wide(content: @Composable () -> Unit) = item(span = { GridItemSpan(maxLineSpan) }) { content() }

@Composable
fun Header(text: String) =
    Text(text, Modifier.padding(16.dp, 16.dp, 16.dp, 4.dp), color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
