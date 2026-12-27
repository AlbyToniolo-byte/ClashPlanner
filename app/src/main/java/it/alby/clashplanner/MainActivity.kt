package it.alby.clashplanner

import android.Manifest
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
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
        if (DiaryStore(this).load() == null) DiaryStore.record(this) // primo avvio con il diario: fissa il punto di partenza
        if (savedInstanceState == null) askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        runCatching { offerReading(this) } // Android limita quante volte si può aggiornare: non deve impedire l'avvio
        val names = Names(this)
        val data = GameData.load(this)
        val plans = PlanStore(this)
        setContent { App(village, names, data, plans, resumes, { village = store.load() }) { importClipboard(silent = false) } }
    }

    // I permessi si concedono nelle Impostazioni: al ritorno vanno ricontrollati.
    override fun onResume() {
        super.onResume()
        ExitWatcher.sync(this)
        Alarms.clear(this)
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

private val WHEN = DateTimeFormatter.ofPattern("EEE d MMM, HH:mm", Locale.ITALIAN)
fun clock(seconds: Long) = WHEN.format(Instant.ofEpochSecond(seconds).atZone(ZoneId.systemDefault()))

private enum class Page(val label: String, val icon: Int) {
    HOME("In corso", R.drawable.ic_clock), PLAN("Piano", R.drawable.ic_plan), WAR("Battaglie", R.drawable.ic_war), VILLAGE("Villaggio", R.drawable.ic_home)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun App(village: Village?, names: Names, data: GameData, plans: PlanStore, resumes: Int, onLevels: () -> Unit, onImport: () -> Unit) {
    val context = LocalContext.current
    ClashTheme {
        var page by rememberSaveable { mutableStateOf(Page.HOME) }
        var group by rememberSaveable { mutableStateOf<String?>(null) }
        // Toccare la scheda in cui si è già riporta al suo inizio.
        val go = { p: Page -> if (p == page) group = null else page = p }
        var settings by remember { mutableStateOf(plans.load()) }
        val now by produceState(now()) {
            while (true) {
                delay(10_000)
                value = now()
            }
        }
        // Il piano si ricalcola anche quando un lavoro finisce mentre l'app è aperta.
        val finished = village?.timers?.count { it.endsAt <= now }
        // Gli eserciti si salvano in un'altra pagina: basta rileggerli quando si cambia pagina.
        val uses = remember(page) { armyUses(Store(context).armies, data.bases) }
        // Anche quando le ore attive finiscono o ricominciano: un lavoro non avviato in tempo va rimandato.
        val opening = settings.opening(now, ZoneId.systemDefault())
        val jobs = remember(village, settings, finished, uses, opening.takeIf { it > now }) { village?.let { plan(it, data, settings, now, uses = uses) }.orEmpty() }
        // La carta (o il cielo) sta dietro a tutto: barre e pagine sono trasparenti per lasciarla vedere.
        BoxWithConstraints(Modifier.backdrop()) {
            // Sul pieghevole aperto la navigazione passa di lato, dove arrivano i pollici.
            val side = maxWidth >= 600.dp && village != null
            val rule = ink()
            Scaffold(
                containerColor = Color.Transparent,
                // Con il fondo trasparente Material non sa che colore dare al testo: va indicato, o resta nero anche di sera.
                contentColor = MaterialTheme.colorScheme.onBackground,
                topBar = {
                    TopAppBar(
                        colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
                        title = {
                            Column {
                                Text(if (village == null) "Clash Planner" else page.label, color = rule, style = MaterialTheme.typography.titleLarge)
                                if (village != null) Text("Esportato ${clock(village.exportedAt)}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        },
                        actions = {
                            if (village != null) FilledTonalButton(onImport, Modifier.padding(end = 12.dp)) {
                                Icon(painterResource(R.drawable.ic_import), null, Modifier.padding(end = 8.dp).size(18.dp))
                                Text("Importa")
                            }
                        },
                    )
                },
                bottomBar = {
                    // Una riga d'inchiostro separa la barra dalla pagina, come il margine di un foglio.
                    if (village != null && !side) NavigationBar(Modifier.drawWithContent { drawContent(); drawLine(rule, Offset.Zero, Offset(size.width, 0f), 1.5f * density) }) {
                        for (p in Page.entries) NavigationBarItem(page == p, { go(p) }, { Icon(painterResource(p.icon), null) }, label = { Text(p.label) })
                    }
                },
            ) { padding ->
                Row(Modifier.padding(padding).fillMaxSize()) {
                    if (side) NavigationRail(Modifier.drawWithContent { drawContent(); drawLine(rule, Offset(size.width, 0f), Offset(size.width, size.height), 1.5f * density) }, containerColor = MaterialTheme.colorScheme.surfaceContainer) {
                        for (p in Page.entries) NavigationRailItem(page == p, { go(p) }, { Icon(painterResource(p.icon), null) }, label = { Text(p.label) })
                    }
                    if (village == null) Welcome(onImport)
                    else when (page) {
                        Page.HOME -> Running(village, jobs, names, now, opening, resumes)
                        Page.PLAN -> PlanTab(village, jobs, names, data, settings, now, uses) { settings = it; plans.save(it); Widget.update(context) }
                        Page.WAR -> OnlineTab(now, onLevels)
                        Page.VILLAGE -> Levels(village, names, data, group) { group = it }
                    }
                }
            }
        }
    }
}
