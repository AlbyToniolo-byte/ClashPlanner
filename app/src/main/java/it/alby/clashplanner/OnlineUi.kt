package it.alby.clashplanner

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.LazyGridScope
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
    /** Percentuali del gruppo che salgono e scendono; null dove valgono regole diverse. */
    fun promote(id: Int) = json.optJSONObject("$id")?.let { if (it.has("promote")) it.getInt("promote") else null }
    fun demote(id: Int) = json.optJSONObject("$id")?.let { if (it.has("demote")) it.getInt("demote") else null }
}

fun warLine(war: War, now: Long): String = when {
    war.end in 1..now -> "Guerra finita: in attesa di aggiornamento"
    war.attacksLeft == null -> "Non partecipi a questa guerra"
    war.state == "preparation" && war.start > now -> "Preparazione: attacchi dal ${clock(war.start)}"
    war.attacksLeft == 0 -> "Attacchi fatti"
    else -> "${if (war.attacksLeft == 1) "1 attacco" else "${war.attacksLeft} attacchi"} da fare entro ${clock(war.end)}"
}

@Composable
fun OnlineTab(now: Long, onLevels: () -> Unit) {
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

    if (!connected) {
        Column(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(16.dp), Arrangement.spacedBy(12.dp)) {
            Connect { key ->
                store.setKey(key)
                OnlineJob.schedule(context, true)
                connected = true
            }
        }
        return
    }
    val s = state
    Columns {
        if (error.isNotEmpty()) wide { Text(error, color = MaterialTheme.colorScheme.error) }
        // Una guerra in corso scade prima della settimana classificata, quindi sta in cima.
        if (s?.war != null) war(s)
        if (s != null) {
            wide { Header("Classificata") }
            ranked(s.ranked, leagues, now)
            if (s.war == null) war(s)
        }
        wide {
            Row(Modifier.padding(top = 8.dp), Arrangement.spacedBy(8.dp)) {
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
        if (s != null) wide {
            Text(
                "Aggiornato ${clock(s.fetchedAt)}, con i livelli di eroi, animali, truppe, incantesimi ed equipaggiamenti",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        wide { Unofficial() }
    }
}

private fun LazyGridScope.war(state: OnlineState) {
    wide { Header(if (state.war?.league == true) "Lega tra clan" else "Guerra tra clan") }
    wide { WarPanel(state) }
}

@Composable
private fun WarPanel(state: OnlineState) {
    val war = state.war ?: return Entry(
        R.drawable.ic_war, MaterialTheme.colorScheme.onSurfaceVariant, if (state.warPrivate) "Guerra non disponibile" else "Nessuna guerra in corso",
        if (state.warPrivate) "Il registro guerre del clan è privato. Un capo può renderlo pubblico." else "Quando il clan ne inizia una, la vedi qui.",
    )
    val soft = Color.White.copy(alpha = 0.75f)
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(Violet).padding(24.dp), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) {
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
