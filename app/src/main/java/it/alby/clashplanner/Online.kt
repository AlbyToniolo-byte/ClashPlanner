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
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Base64
import kotlin.concurrent.thread

/** [attacksLeft] è null se non partecipi. Con [state] "preparation" gli attacchi non sono ancora aperti. */
data class War(
    val league: Boolean, val state: String, val opponent: String, val stars: Int, val theirStars: Int,
    val start: Long, val end: Long, val attacksLeft: Int?, val percent: Double = 0.0, val theirPercent: Double = 0.0, val theirLeft: Int = 0,
    val ours: List<Fighter> = emptyList(), val bases: List<Base> = emptyList(), val hits: List<Hit> = emptyList(),
)

data class Fighter(val position: Int, val name: String, val townHall: Int, val left: Int, val me: Boolean)

/** Base avversaria con il nostro attacco migliore; [mine] se l'ho già attaccata: in una guerra non si può rifarlo. */
data class Base(val position: Int, val name: String, val townHall: Int, val stars: Int, val percent: Int, val mine: Boolean)

/** Un mio attacco contro la base in [position]. */
data class Hit(val position: Int, val stars: Int, val percent: Int)

fun Fighter.canTake(base: Base) = !base.mine && base.townHall <= townHall

/** Basi senza tre stelle. Se mi restano attacchi, prima quelle alla mia portata, poi dove ci sono più stelle da prendere e più vicine a me. */
fun War.targets(): List<Base> {
    val open = bases.filter { it.stars < 3 }
    val me = ours.firstOrNull { it.me }?.takeIf { it.left > 0 } ?: return open
    return open.sortedWith(compareBy({ !me.canTake(it) }, { it.stars }, { Math.abs(it.position - me.position) }))
}

data class Battle(val opponent: String, val stars: Int, val percent: Int, val trophies: Int, val at: Long)
data class Rival(val name: String, val trophies: Int, val me: Boolean)
data class Week(val season: Long, val leagueId: Int, val trophies: Int, val place: Int, val attacks: Int)

/**
 * [attacks] e [rank] sono null quando questa settimana non sei in un gruppo classificato.
 * [season] è l'inizio della settimana; [standings] va dal primo all'ultimo; battaglie e settimane dalla più recente.
 */
data class Ranked(
    val leagueId: Int, val trophies: Int, val attacks: Int?, val rank: Int?, val season: Long = 0,
    val standings: List<Rival> = emptyList(), val attackLog: List<Battle> = emptyList(), val defenseLog: List<Battle> = emptyList(),
    val history: List<Week> = emptyList(),
)

const val WEEK = 7 * 86400L

enum class Place { UP, STAY, DOWN }

/** [up] e [down] sono quanti salgono e scendono. Le distanze sono in trofei: margine se già dentro la zona, altrimenti quanti ne mancano. */
data class Zone(val place: Place, val up: Int, val down: Int, val toPromotion: Int?, val toDemotion: Int?)

/**
 * Dove finirebbe chi ha [mine] trofei se la settimana si chiudesse adesso. [trophies] va dal più alto al più basso.
 * A pari trofei decide la distruzione, che l'API non riassume: per superare qualcuno si conta quindi un trofeo in più.
 */
fun zone(trophies: List<Int>, mine: Int, promote: Int?, demote: Int?): Zone? {
    if (trophies.isEmpty() || promote == null || demote == null) return null
    val size = trophies.size
    val up = Math.round(size * promote / 100f)
    val down = Math.round(size * demote / 100f)
    val rank = 1 + trophies.count { it > mine }
    val firstOut = trophies.getOrNull(up)
    val lastIn = trophies.getOrNull(up - 1)
    val lastSafe = trophies.getOrNull(size - down - 1)
    val firstDown = if (down > 0) trophies.getOrNull(size - down) else null
    return when {
        rank <= up -> Zone(Place.UP, up, down, firstOut?.let { mine - it }, null)
        down > 0 && rank > size - down -> Zone(Place.DOWN, up, down, lastIn?.let { it - mine + 1 }, lastSafe?.let { it - mine + 1 })
        else -> Zone(Place.STAY, up, down, lastIn?.let { it - mine + 1 }, firstDown?.let { mine - it })
    }
}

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
    // Nella lega tra clan mapPosition è la posizione nella rosa, con dei salti: conta solo l'ordine.
    val us = ours.optJSONArray("members").objects().sortedBy { it.optInt("mapPosition") }
    val them = theirs.optJSONArray("members").objects().sortedBy { it.optInt("mapPosition") }
    val allowed = json.optInt("attacksPerMember", 1) // assente nella lega tra clan, dove l'attacco è uno
    fun left(m: JSONObject) = (allowed - m.optJSONArray("attacks").objects().size).coerceAtLeast(0)
    val fighters = us.mapIndexed { i, m -> Fighter(i + 1, m.optString("name"), m.optInt("townhallLevel"), left(m), m.optString("tag") == playerTag) }
    val attacks = us.flatMap { it.optJSONArray("attacks").objects() }
    val byMe = attacks.filter { it.optString("attackerTag") == playerTag }
    val bases = them.mapIndexed { i, m ->
        val tag = m.optString("tag")
        val best = attacks.filter { it.optString("defenderTag") == tag }.maxWithOrNull(compareBy({ it.optInt("stars") }, { it.optInt("destructionPercentage") }))
        Base(i + 1, m.optString("name"), m.optInt("townhallLevel"), best?.optInt("stars") ?: 0, best?.optInt("destructionPercentage") ?: 0, byMe.any { it.optString("defenderTag") == tag })
    }
    val hits = byMe.map { a -> Hit(1 + them.indexOfFirst { it.optString("tag") == a.optString("defenderTag") }, a.optInt("stars"), a.optInt("destructionPercentage")) }
    return War(
        league, state, theirs.optString("name"), ours.optInt("stars"), theirs.optInt("stars"),
        json.time("startTime"), json.time("endTime"), fighters.firstOrNull { it.me }?.left,
        ours.optDouble("destructionPercentage", 0.0), theirs.optDouble("destructionPercentage", 0.0), them.sumOf(::left),
        fighters, bases, hits,
    )
}

/** Il gruppo non contiene la posizione: si ricava da quanti hanno più trofei. */
fun parseRanked(player: JSONObject, group: JSONObject?, history: JSONObject? = null): Ranked {
    val members = group?.optJSONArray("members").objects()
    val tag = player.optString("tag")
    val me = members.firstOrNull { it.optString("playerTag") == tag }
    val trophies = me?.optInt("leagueTrophies") ?: player.optInt("trophies")
    val season = if (me == null) 0 else player.optLong("currentLeagueSeasonId")
    fun log(key: String) = group?.optJSONArray(key).objects().map {
        val at = runCatching { Instant.parse(it.getString("creationTime")).epochSecond }.getOrDefault(0L)
        Battle(it.optString("opponentName"), it.optInt("stars"), it.optInt("destructionPercentage"), it.optInt("trophies"), at)
    }.sortedByDescending { it.at }
    return Ranked(
        player.optJSONObject("leagueTier")?.optInt("id") ?: 0, trophies,
        me?.let { it.optInt("attackWinCount") + it.optInt("attackLoseCount") },
        me?.let { 1 + members.count { m -> m.optInt("leagueTrophies") > trophies } },
        season,
        members.map { Rival(it.optString("playerName"), it.optInt("leagueTrophies"), it.optString("playerTag") == tag) }
            .sortedWith(compareBy({ -it.trophies }, { !it.me })),
        log("attackLogs"), log("defenseLogs"),
        history?.optJSONArray("items").objects()
            .map { Week(it.optLong("leagueSeasonId"), it.optInt("leagueTierId"), it.optInt("leagueTrophies"), it.optInt("placement"), it.optInt("attackWins") + it.optInt("attackLosses")) }
            .filter { it.season != season }.sortedByDescending { it.season },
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

    // Le settimane passate sono un di più: se non arrivano, il resto si vede comunque.
    val history = try { get("/players/${enc(tag)}/leaguehistory") } catch (e: ApiException) { null }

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
    return OnlineState(parseRanked(player, group, history), war, private && war == null, now, levels(player))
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

private fun <T> List<T>.json(fields: (T) -> List<Any>) = JSONArray().also { out -> forEach { out.put(JSONArray(fields(it))) } }
private fun <T> JSONObject.list(key: String, read: (JSONArray) -> T) = 
    optJSONArray(key)?.let { a -> (0 until a.length()).map { read(a.getJSONArray(it)) } }.orEmpty() // un elenco nuovo manca nei dati salvati dalla versione precedente

fun Ranked.toJson(): JSONObject {
    fun battles(log: List<Battle>) = log.json { listOf(it.opponent, it.stars, it.percent, it.trophies, it.at) }
    return JSONObject().put("league", leagueId).put("trophies", trophies).put("attacks", attacks).put("rank", rank).put("season", season)
        .put("standings", standings.json { listOf(it.name, it.trophies, it.me) })
        .put("attackLog", battles(attackLog)).put("defenseLog", battles(defenseLog))
        .put("history", history.json { listOf(it.season, it.leagueId, it.trophies, it.place, it.attacks) })
}

fun rankedOf(o: JSONObject): Ranked {
    fun battles(key: String) = o.list(key) { Battle(it.getString(0), it.getInt(1), it.getInt(2), it.getInt(3), it.getLong(4)) }
    fun int(key: String) = if (o.has(key)) o.getInt(key) else null
    return Ranked(
        o.getInt("league"), o.getInt("trophies"), int("attacks"), int("rank"), o.getLong("season"),
        o.list("standings") { Rival(it.getString(0), it.getInt(1), it.getBoolean(2)) }, battles("attackLog"), battles("defenseLog"),
        o.list("history") { Week(it.getLong(0), it.getInt(1), it.getInt(2), it.getInt(3), it.getInt(4)) },
    )
}

/** put con null elimina il campo: al ricaricamento torna null. */
fun War.toJson(): JSONObject = JSONObject().put("league", league).put("state", state).put("opponent", opponent).put("stars", stars)
    .put("theirs", theirStars).put("start", start).put("end", end).put("left", attacksLeft)
    .put("percent", percent).put("theirPercent", theirPercent).put("theirLeft", theirLeft)
    .put("ours", ours.json { listOf(it.position, it.name, it.townHall, it.left, it.me) })
    .put("bases", bases.json { listOf(it.position, it.name, it.townHall, it.stars, it.percent, it.mine) })
    .put("hits", hits.json { listOf(it.position, it.stars, it.percent) })

fun warOf(o: JSONObject) = War(
    o.getBoolean("league"), o.getString("state"), o.getString("opponent"), o.getInt("stars"), o.getInt("theirs"), o.getLong("start"), o.getLong("end"),
    if (o.has("left")) o.getInt("left") else null, o.optDouble("percent", 0.0), o.optDouble("theirPercent", 0.0), o.optInt("theirLeft"),
    o.list("ours") { Fighter(it.getInt(0), it.getString(1), it.getInt(2), it.getInt(3), it.getBoolean(4)) },
    o.list("bases") { Base(it.getInt(0), it.getString(1), it.getInt(2), it.getInt(3), it.getInt(4), it.getBoolean(5)) },
    o.list("hits") { Hit(it.getInt(0), it.getInt(1), it.getInt(2)) },
)

class OnlineStore(context: Context) {
    private val prefs = context.getSharedPreferences("online", Context.MODE_PRIVATE)
    val key get() = prefs.getString("key", "").orEmpty()
    val error get() = prefs.getString("error", "").orEmpty()

    fun setKey(value: String) = prefs.edit().clear().putString("key", cleanKey(value)).apply()
    fun setError(value: String) = prefs.edit().putString("error", value).apply()

    fun load(): OnlineState? = runCatching {
        val o = JSONObject(prefs.getString("state", null) ?: return null)
        OnlineState(rankedOf(o.getJSONObject("ranked")), o.optJSONObject("war")?.let(::warOf), o.getBoolean("private"), o.getLong("at"))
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

    /** Posizioni della settimana viste finora; vuota se riguarda un altro giocatore o un'altra settimana. */
    fun trail(tag: String, season: Long): List<Trace> = runCatching {
        trailOf(JSONObject(prefs.getString("trail", null) ?: return emptyList())).takeIf { it.tag == tag && it.season == season }?.items
    }.getOrNull().orEmpty()

    fun save(tag: String, s: OnlineState) {
        saveLevels(tag, s)
        val trail = runCatching { prefs.getString("trail", null)?.let { trailOf(JSONObject(it)) } }.getOrNull()
        trail.add(tag, s.ranked, s.fetchedAt)?.let { prefs.edit().putString("trail", it.toJson().toString()).apply() }
        val json = JSONObject().put("ranked", s.ranked.toJson()).put("war", s.war?.toJson()).put("private", s.warPrivate).put("at", s.fetchedAt)
        prefs.edit().putString("state", json.toString()).putString("error", "").apply()
    }
}

fun apiIds(json: String): Map<String, List<Int>> = JSONObject(json).let { o ->
    o.keys().asSequence().associateWith { name -> o.getJSONArray(name).let { a -> (0 until a.length()).map { a.getInt(it) } } }
}

/** Quando avvisare che restano attacchi; null se non serve. */
fun War.noticeAt(): Long? = if ((attacksLeft ?: 0) > 0 && end > 0) end - WAR_NOTICE else null

fun Ranked.zone(leagues: Leagues) = zone(standings.map { it.trophies }, trophies, leagues.promote(leagueId), leagues.demote(leagueId))

fun Zone.distances() = listOfNotNull(
    toPromotion?.let { if (place == Place.UP) "$it trofei di margine" else "$it trofei alla promozione" },
    toDemotion?.takeIf { place != Place.UP }?.let { if (place == Place.DOWN) "$it trofei per salvarti" else "$it di margine sulla retrocessione" },
).joinToString(" · ")

/**
 * Le 20 dell'ultima sera prima della chiusura, se restano attacchi; null altrimenti. La settimana chiude di lunedì
 * mattina presto: un preavviso fisso come quello di guerra arriverebbe di notte. [total] è 0 quando non è noto.
 */
fun Ranked.noticeAt(total: Int, zone: ZoneId = ZoneId.systemDefault()): Long? {
    if (attacks == null || season <= 0 || attacks >= total) return null
    val end = Instant.ofEpochSecond(season + WEEK).atZone(zone)
    val evening = end.toLocalDate().atTime(20, 0).atZone(zone)
    return (if (evening < end) evening else evening.minusDays(1)).toEpochSecond()
}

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
            if (store.key == key) { // la chiave può essere stata rimossa nel frattempo
                store.save(village.tag, state)
                DiaryStore.record(context)
            }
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
