package it.alby.clashplanner

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** Nome italiano e attacchi settimanali di ogni lega classificata. */
class Leagues(context: Context) {
    private val json = JSONObject(context.assets.open("leagues.json").bufferedReader().use { it.readText() })
    fun name(id: Int) = json.optJSONObject("$id")?.optString("name") ?: "Nessuna lega"
    fun attacks(id: Int) = json.optJSONObject("$id")?.optInt("attacks") ?: 0
}

fun warLine(war: War, now: Long): String = when {
    war.end in 1..now -> "Guerra finita: in attesa di aggiornamento"
    war.attacksLeft == null -> "Non partecipi a questa guerra"
    war.state == "preparation" && war.start > now -> "Preparazione: attacchi dal ${clock(war.start)}"
    war.attacksLeft == 0 -> "Attacchi fatti"
    else -> "${if (war.attacksLeft == 1) "1 attacco" else "${war.attacksLeft} attacchi"} da fare entro ${clock(war.end)}"
}

@Composable
fun OnlineTab(onLevels: () -> Unit) {
    val context = LocalContext.current
    val store = remember { OnlineStore(context) }
    val leagues = remember { Leagues(context) }
    val scope = rememberCoroutineScope()
    var connected by remember { mutableStateOf(store.key.isNotEmpty()) }
    var state by remember { mutableStateOf(store.load()) }
    var error by remember { mutableStateOf(store.error) }
    var loading by remember { mutableStateOf(false) }

    suspend fun refresh() {
        loading = true
        withContext(Dispatchers.IO) { Online.refresh(context.applicationContext) }
        state = store.load()
        error = store.error
        loading = false
        onLevels()
    }
    // All'apertura aggiorna da sola, ma non a ogni cambio di scheda.
    LaunchedEffect(connected) { if (connected && now() - (state?.fetchedAt ?: 0) > 120) refresh() }

    Column(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(16.dp), Arrangement.spacedBy(12.dp)) {
        if (!connected) {
            Connect { key ->
                store.setKey(key)
                OnlineJob.schedule(context, true)
                connected = true
            }
            return@Column
        }
        if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
        state?.let { s ->
            RankedPanel(s.ranked, leagues)
            WarPanel(s)
            Text("Aggiornato ${clock(s.fetchedAt)}, con i livelli di eroi, animali, truppe, incantesimi ed equipaggiamenti", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button({ scope.launch { refresh() } }, enabled = !loading) { Text(if (loading) "Aggiorno…" else "Aggiorna") }
            TextButton({
                store.setKey("")
                OnlineJob.schedule(context, false)
                Alarms.schedule(context)
                Widget.update(context)
                state = null
                error = ""
                connected = false
            }) { Text("Rimuovi chiave") }
        }
    }
}

@Composable
private fun RankedPanel(ranked: Ranked, leagues: Leagues) = Panel {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Badge(R.drawable.ic_trophy, Slot.BUILDER.tint())
        Column(Modifier.weight(1f)) {
            Text(leagues.name(ranked.leagueId), style = MaterialTheme.typography.titleMedium)
            Text(
                ranked.rank?.let { "Posizione $it nel gruppo" } ?: "Nessun gruppo questa settimana",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Column(horizontalAlignment = Alignment.End) {
            Text("${ranked.trophies}", style = MaterialTheme.typography.titleLarge)
            Text("trofei", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    val total = leagues.attacks(ranked.leagueId)
    if (ranked.attacks == null) return@Panel
    if (total == 0) return@Panel Text("Attacchi fatti: ${ranked.attacks}", style = MaterialTheme.typography.labelLarge)
    val left = (total - ranked.attacks).coerceAtLeast(0)
    Bar(1f - left.toFloat() / total)
    Text(if (left == 0) "Attacchi della settimana completati" else "Attacchi da fare: $left su $total", style = MaterialTheme.typography.labelLarge)
}

@Composable
private fun WarPanel(state: OnlineState) {
    val war = state.war ?: return Entry(
        R.drawable.ic_war, MaterialTheme.colorScheme.onSurfaceVariant, if (state.warPrivate) "Guerra non disponibile" else "Nessuna guerra in corso",
        if (state.warPrivate) "Il registro guerre del clan è privato. Un capo può renderlo pubblico." else "Quando il clan ne inizia una, la vedi qui.",
    )
    val soft = Color.White.copy(alpha = 0.75f)
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(Violet).padding(24.dp), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) {
        Text(if (war.league) "Lega tra clan" else "Guerra tra clan", color = soft, style = MaterialTheme.typography.bodyMedium)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("${war.stars}", color = Gold, style = MaterialTheme.typography.headlineMedium)
            Icon(painterResource(R.drawable.ic_star), "stelle", Modifier.size(24.dp), Gold)
            Text("${war.theirStars}", color = Color.White, style = MaterialTheme.typography.headlineMedium)
        }
        Text("Contro ${war.opponent}", color = Color.White, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        Text(warLine(war, now()), color = if ((war.attacksLeft ?: 0) > 0) Gold else soft, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center)
    }
}

@Composable
private fun Connect(onSave: (String) -> Unit) {
    var key by remember { mutableStateOf("") }
    Text("Collega guerra e trofei", style = MaterialTheme.typography.titleLarge)
    Text(
        "1. Accedi a developer.clashofclans.com\n2. Apri il tuo account e crea una nuova chiave\n" +
            "3. Come indirizzo IP consentito inserisci ${Online.PROXY_IP}\n4. Copia la chiave e incollala qui",
    )
    OutlinedTextField(key, { key = it }, Modifier.fillMaxWidth(), label = { Text("Chiave API") }, singleLine = true, visualTransformation = PasswordVisualTransformation())
    Button({ onSave(key) }, Modifier.fillMaxWidth().height(56.dp), enabled = key.isNotBlank()) { Text("Collega") }
    Text(
        "La chiave resta su questo telefono e viene inviata, con i tag del giocatore e del clan, solo al proxy RoyaleAPI, " +
            "che inoltra le richieste a Supercell. Dà accesso in sola lettura a dati pubblici e puoi revocarla dal portale.",
        style = MaterialTheme.typography.bodyMedium,
    )
}
