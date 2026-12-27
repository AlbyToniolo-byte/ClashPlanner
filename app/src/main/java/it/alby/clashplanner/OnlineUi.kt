package it.alby.clashplanner

import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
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
    val trail = remember(s) { s?.let { Store(context).load()?.tag?.let { tag -> store.trail(tag, s.ranked.season) } }.orEmpty() }
    Columns {
        if (error.isNotEmpty()) wide { Text(error, color = MaterialTheme.colorScheme.error) }
        // Una guerra in corso scade prima della settimana classificata, quindi sta in cima.
        if (s?.war != null) war(s, now)
        if (s != null) {
            wide { Header("Classificata") }
            ranked(s.ranked, leagues, now, trail)
            if (s.war == null) war(s, now)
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
