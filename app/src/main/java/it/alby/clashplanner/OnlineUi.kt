package it.alby.clashplanner

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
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
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), Arrangement.spacedBy(4.dp)) {
                    Text("Classificata", style = MaterialTheme.typography.titleMedium)
                    Text("${leagues.name(s.ranked.leagueId)} · ${s.ranked.trophies} trofei")
                    val total = leagues.attacks(s.ranked.leagueId)
                    if (s.ranked.attacks == null) Text("Non sei in un gruppo questa settimana")
                    else {
                        Text("Posizione nel gruppo: ${s.ranked.rank}")
                        Text(if (total > 0) "Attacchi da fare: ${(total - s.ranked.attacks).coerceAtLeast(0)} su $total" else "Attacchi fatti: ${s.ranked.attacks}")
                    }
                }
            }
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), Arrangement.spacedBy(4.dp)) {
                    val war = s.war
                    Text(if (war?.league == true) "Lega tra clan" else "Guerra", style = MaterialTheme.typography.titleMedium)
                    if (war == null) Text(if (s.warPrivate) "Guerra non disponibile: il registro guerre del clan è privato. Un capo può renderlo pubblico" else "Nessuna guerra in corso")
                    else {
                        Text("Contro ${war.opponent} · stelle ${war.stars} a ${war.theirStars}")
                        Text(warLine(war, now()))
                    }
                }
            }
            Text("Aggiornato ${clock(s.fetchedAt)}, con i livelli di eroi, animali, truppe, incantesimi ed equipaggiamenti", style = MaterialTheme.typography.bodySmall)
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
private fun Connect(onSave: (String) -> Unit) {
    var key by remember { mutableStateOf("") }
    Text("Collega guerra e trofei", style = MaterialTheme.typography.titleLarge)
    Text(
        "1. Accedi a developer.clashofclans.com\n2. Apri il tuo account e crea una nuova chiave\n" +
            "3. Come indirizzo IP consentito inserisci ${Online.PROXY_IP}\n4. Copia la chiave e incollala qui",
    )
    OutlinedTextField(key, { key = it }, Modifier.fillMaxWidth(), label = { Text("Chiave API") }, singleLine = true, visualTransformation = PasswordVisualTransformation())
    Button({ onSave(key) }, enabled = key.isNotBlank()) { Text("Collega") }
    Text(
        "La chiave resta su questo telefono e viene inviata, con i tag del giocatore e del clan, solo al proxy RoyaleAPI, " +
            "che inoltra le richieste a Supercell. Dà accesso in sola lettura a dati pubblici e puoi revocarla dal portale.",
        style = MaterialTheme.typography.bodySmall,
    )
}
