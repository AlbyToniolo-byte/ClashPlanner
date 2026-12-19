package it.alby.clashplanner

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter
import java.util.Base64
import kotlin.concurrent.thread

/** [attacksLeft] è null se non partecipi. Con [state] "preparation" gli attacchi non sono ancora aperti. */
data class War(
    val league: Boolean, val state: String, val opponent: String, val stars: Int, val theirStars: Int,
    val start: Long, val end: Long, val attacksLeft: Int?,
)

/** [attacks] e [rank] sono null quando questa settimana non sei in un gruppo classificato. */
data class Ranked(val leagueId: Int, val trophies: Int, val attacks: Int?, val rank: Int?)

data class OnlineState(val ranked: Ranked, val war: War?, val warPrivate: Boolean, val fetchedAt: Long, val levels: Map<Int, Int> = emptyMap())

/** Toglie ciò che si copia per sbaglio insieme alla chiave: a capo, spazi e prefisso. */
fun cleanKey(text: String) = text.filterNot { it.isWhitespace() || it == '"' }.removePrefix("Bearer")

/**
 * Cerca nella chiave, che è un JWT leggibile senza rete, gli errori che il servizio riporta tutti come "accesso negato".
 * Restituisce null se non trova problemi: può comunque essere stata revocata.
 */
fun keyProblem(key: String, ip: String): String? {
    val parts = key.split('.')
    val body = parts.getOrNull(1)?.let { runCatching { JSONObject(String(Base64.getUrlDecoder().decode(it))) }.getOrNull() }
    if (parts.size != 3 || body == null) return "Chiave incompleta o non riconosciuta: nel portale aprila e copia tutto il testo lungo sotto Token"
    val scopes = body.optJSONArray("scopes")?.toString().orEmpty()
    if (scopes.isNotEmpty() && "clash" !in scopes) return "Questa chiave è di un altro gioco: creala su developer.clashofclans.com"
    val ips = body.optJSONArray("limits").objects().flatMap { l -> l.optJSONArray("cidrs").let { a -> (0 until (a?.length() ?: 0)).map { a!!.getString(it) } } }
    if (ips.isNotEmpty() && ips.none { it.substringBefore('/') == ip || it == "0.0.0.0/0" })
        return "La chiave consente l'IP ${ips.joinToString()} invece di $ip: creane una nuova con quell'indirizzo"
    return null
}

class ApiException(val code: Int, val reason: String) : IOException("$code $reason")

/** Preavviso sugli attacchi di guerra non ancora fatti. */
const val WAR_NOTICE = 4 * 3600L

private val API_TIME = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss.SSSX")
private fun JSONObject.time(key: String) = runCatching { OffsetDateTime.parse(getString(key), API_TIME).toEpochSecond() }.getOrDefault(0L)
private fun JSONArray?.objects() = if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }

/** Restituisce null se la guerra non riguarda il clan o non è attiva. Nella lega il clan può stare su entrambi i lati. */
fun parseWar(json: JSONObject, clanTag: String, playerTag: String, league: Boolean): War? {
    val state = json.optString("state")
    if (state != "preparation" && state != "inWar") return null
    val sides = listOf(json.optJSONObject("clan"), json.optJSONObject("opponent"))
    val index = sides.indexOfFirst { it?.optString("tag") == clanTag }
    if (index < 0) return null
    val ours = sides[index]!!
    val theirs = sides[1 - index] ?: return null
    val me = ours.optJSONArray("members").objects().firstOrNull { it.optString("tag") == playerTag }
    val allowed = json.optInt("attacksPerMember", 1) // assente nella lega tra clan, dove l'attacco è uno
    return War(
        league, state, theirs.optString("name"), ours.optInt("stars"), theirs.optInt("stars"),
        json.time("startTime"), json.time("endTime"),
        me?.let { (allowed - it.optJSONArray("attacks").objects().size).coerceAtLeast(0) },
    )
}

/** Il gruppo non contiene la posizione: si ricava da quanti hanno più trofei. */
fun parseRanked(player: JSONObject, group: JSONObject?): Ranked {
    val members = group?.optJSONArray("members").objects()
    val me = members.firstOrNull { it.optString("playerTag") == player.optString("tag") }
    val trophies = me?.optInt("leagueTrophies") ?: player.optInt("trophies")
    return Ranked(
        player.optJSONObject("leagueTier")?.optInt("id") ?: 0, trophies,
        me?.let { it.optInt("attackWinCount") + it.optInt("attackLoseCount") },
        me?.let { 1 + members.count { m -> m.optInt("leagueTrophies") > trophies } },
    )
}

/**
 * Livelli del villaggio principale. [ids] associa i nomi inglesi dell'API agli identificatori dell'esportazione;
 * se un nome ne ha più d'uno vale quello posseduto, e nel dubbio si ignora.
 */
fun parseLevels(player: JSONObject, ids: Map<String, List<Int>>, owned: Set<Int>): Map<Int, Int> =
    listOf("troops", "heroes", "spells", "heroEquipment").flatMap { player.optJSONArray(it).objects() }
        .filter { it.optString("village") == "home" }
        .mapNotNull { o -> ids[o.optString("name")].orEmpty().filter { it in owned }.singleOrNull()?.let { it to o.optInt("level") } }
        .toMap()

/** [get] riceve un percorso come "/players/%23TAG": separato dalla rete per poterlo provare. */
fun fetchOnline(tag: String, now: Long, levels: (JSONObject) -> Map<Int, Int> = { emptyMap() }, get: (String) -> JSONObject): OnlineState {
    fun enc(t: String) = t.replace("#", "%23")
    fun optional(path: String) = try { get(path) } catch (e: ApiException) { if (e.code == 404) null else throw e }
    val player = get("/players/${enc(tag)}")

    val groupTag = player.optString("currentLeagueGroupTag")
    val group = if (groupTag.isEmpty()) null
    else optional("/leaguegroup/${enc(groupTag)}/${player.optLong("currentLeagueSeasonId")}?playerTag=${enc(tag)}")

    val clan = player.optJSONObject("clan")?.optString("tag").orEmpty()
    var war: War? = null
    var private = false
    if (clan.isNotEmpty()) {
        // Il giocatore è già stato letto, quindi la chiave è valida: qui un 403 significa registro guerre privato.
        // Può chiudere una lettura ma non l'altra: si provano entrambe.
        fun unlessPrivate(read: () -> War?) = try { read() } catch (e: ApiException) {
            if (e.code == 403) { private = true; null } else throw e
        }
        war = unlessPrivate { optional("/clans/${enc(clan)}/currentwar")?.let { parseWar(it, clan, tag, league = false) } }
            ?: unlessPrivate { leagueWar(clan, tag, ::enc, ::optional) }
    }
    return OnlineState(parseRanked(player, group), war, private && war == null, now, levels(player))
}

/** Nella lega il turno in corso è il penultimo estratto e l'ultimo è in preparazione: bastano quei due. */
private fun leagueWar(clan: String, tag: String, enc: (String) -> String, get: (String) -> JSONObject?): War? {
    val group = get("/clans/${enc(clan)}/currentwar/leaguegroup") ?: return null
    val rounds = group.optJSONArray("rounds").objects().mapNotNull { r ->
        val tags = r.optJSONArray("warTags") ?: return@mapNotNull null
        (0 until tags.length()).map { tags.getString(it) }.filter { it != "#0" }.ifEmpty { null }
    }
    val wars = rounds.takeLast(2).mapNotNull { tags ->
        tags.asSequence().mapNotNull { t -> get("/clanwarleagues/wars/${enc(t)}")?.let { parseWar(it, clan, tag, league = true) } }.firstOrNull()
    }
    return wars.firstOrNull { it.state == "inWar" } ?: wars.firstOrNull()
}

class OnlineStore(context: Context) {
    private val prefs = context.getSharedPreferences("online", Context.MODE_PRIVATE)
    val key get() = prefs.getString("key", "").orEmpty()
    val error get() = prefs.getString("error", "").orEmpty()

    fun setKey(value: String) = prefs.edit().clear().putString("key", cleanKey(value)).apply()
    fun setError(value: String) = prefs.edit().putString("error", value).apply()

    fun load(): OnlineState? = runCatching {
        val o = JSONObject(prefs.getString("state", null) ?: return null)
        fun JSONObject.int(k: String) = if (has(k)) getInt(k) else null
        val war = o.optJSONObject("war")?.let {
            War(it.getBoolean("league"), it.getString("state"), it.getString("opponent"), it.getInt("stars"), it.getInt("theirs"), it.getLong("start"), it.getLong("end"), it.int("left"))
        }
        OnlineState(Ranked(o.getInt("leagueId"), o.getInt("trophies"), o.int("attacks"), o.int("rank")), war, o.getBoolean("private"), o.getLong("at"))
    }.getOrNull()

    /** Livelli visti dall'API, solo se riguardano il giocatore [tag]. */
    fun levels(tag: String): Map<Int, ApiLevel> = runCatching {
        val o = JSONObject(prefs.getString("levels", null) ?: return emptyMap())
        if (o.getString("tag") != tag) return emptyMap()
        val items = o.getJSONObject("items")
        items.keys().asSequence().associate { id -> id.toInt() to items.getJSONArray(id).let { ApiLevel(it.getInt(0), it.getLong(1)) } }
    }.getOrDefault(emptyMap())

    private fun saveLevels(tag: String, s: OnlineState) {
        val before = levels(tag)
        val items = JSONObject()
        for ((id, level) in s.levels) {
            // La data resta quella della prima lettura, altrimenti ogni aggiornamento ripeterebbe l'avviso di fine lavoro.
            val since = before[id]?.takeIf { it.level == level }?.since ?: s.fetchedAt
            items.put("$id", JSONArray().put(level).put(since))
        }
        prefs.edit().putString("levels", JSONObject().put("tag", tag).put("items", items).toString()).apply()
    }

    fun save(tag: String, s: OnlineState) {
        saveLevels(tag, s)
        // put con null elimina il campo: al ricaricamento torna null.
        val war = s.war?.let {
            JSONObject().put("league", it.league).put("state", it.state).put("opponent", it.opponent).put("stars", it.stars)
                .put("theirs", it.theirStars).put("start", it.start).put("end", it.end).put("left", it.attacksLeft)
        }
        val json = JSONObject().put("leagueId", s.ranked.leagueId).put("trophies", s.ranked.trophies).put("attacks", s.ranked.attacks)
            .put("rank", s.ranked.rank).put("war", war).put("private", s.warPrivate).put("at", s.fetchedAt)
        prefs.edit().putString("state", json.toString()).putString("error", "").apply()
    }
}

fun apiIds(json: String): Map<String, List<Int>> = JSONObject(json).let { o ->
    o.keys().asSequence().associateWith { name -> o.getJSONArray(name).let { a -> (0 until a.length()).map { a.getInt(it) } } }
}

/** Quando avvisare che restano attacchi; null se non serve. */
fun War.noticeAt(): Long? = if ((attacksLeft ?: 0) > 0 && end > 0) end - WAR_NOTICE else null

object Online {
    /** Il proxy ha un IP fisso, richiesto dalle chiavi di Supercell. Riceve la chiave e i tag cercati. */
    private const val BASE = "https://cocproxy.royaleapi.dev/v1"
    const val PROXY_IP = "45.79.218.79"

    /** Da chiamare fuori dal thread principale. In caso di errore restano visibili gli ultimi dati validi. */
    @Synchronized
    fun refresh(context: Context) {
        val store = OnlineStore(context)
        val key = store.key
        val village = Store(context).load() ?: return
        if (key.isEmpty()) return
        try {
            val ids = apiIds(context.assets.open("api_names.json").bufferedReader().use { it.readText() })
            val owned = village.sections.values.flatten().mapTo(mutableSetOf()) { it.id }
            val state = fetchOnline(village.tag, now(), { parseLevels(it, ids, owned) }) { get(it, key) }
            if (store.key == key) store.save(village.tag, state) // la chiave può essere stata rimossa nel frattempo
        } catch (e: ApiException) {
            store.setError(explain(e, key))
        } catch (e: Exception) {
            store.setError("Connessione non riuscita")
        }
        Alarms.schedule(context)
        Widget.update(context)
    }

    private fun explain(e: ApiException, key: String) = when {
        e.code == 403 && "invalidIp" in e.reason -> "La chiave non consente l'IP $PROXY_IP: creane una nuova con quell'indirizzo"
        e.code == 403 -> keyProblem(key, PROXY_IP) ?: "La chiave sembra corretta ma è stata rifiutata (${e.reason}): forse è stata eliminata dal portale"
        e.code == 404 -> "Giocatore non trovato"
        e.code == 429 -> "Troppe richieste: riprova tra poco"
        e.code == 503 -> "Clash of Clans è in manutenzione"
        else -> "Il servizio ha risposto con l'errore ${e.code}"
    }

    private fun get(path: String, key: String): JSONObject {
        val connection = URL(BASE + path).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 10_000
            connection.readTimeout = 15_000
            connection.instanceFollowRedirects = false // la chiave non deve seguire un reindirizzamento altrove
            connection.setRequestProperty("Authorization", "Bearer $key")
            connection.setRequestProperty("Accept", "application/json")
            val code = connection.responseCode
            if (code != 200) {
                val body = connection.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
                throw ApiException(code, runCatching { JSONObject(body).optString("reason") }.getOrDefault(""))
            }
            return JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
        } finally {
            connection.disconnect()
        }
    }
}

/** Aggiorna ogni ora circa: decide Android quando, per risparmiare batteria. */
class OnlineJob : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        thread {
            runCatching { Online.refresh(applicationContext) }
            jobFinished(params, false)
        }
        return true
    }

    override fun onStopJob(params: JobParameters) = false

    companion object {
        fun schedule(context: Context, on: Boolean) {
            val scheduler = context.getSystemService(JobScheduler::class.java)
            if (!on) return scheduler.cancel(1)
            if (scheduler.getPendingJob(1) != null) return
            scheduler.schedule(
                JobInfo.Builder(1, ComponentName(context, OnlineJob::class.java))
                    .setPeriodic(3_600_000L).setPersisted(true).setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).build(),
            )
        }
    }
}
