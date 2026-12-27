package it.alby.clashplanner

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.roundToInt

/** Trofei della settimana in un momento. */
data class Mark(val at: Long, val trophies: Int)

/**
 * Curva dei trofei della settimana ricostruita dai registri: ogni attacco e ogni difesa sposta i trofei di quanto riporta.
 * Si parte da ciò che resta togliendo tutte le battaglie, così la curva finisce sempre sui trofei attuali anche se l'API
 * non restituisse le battaglie più vecchie.
 */
fun Ranked.curve(now: Long): List<Mark> {
    if (season <= 0 || attacks == null) return emptyList()
    val battles = (attackLog + defenseLog).filter { it.at >= season }.sortedBy { it.at }
    var t = trophies - battles.sumOf { it.trophies }
    return listOf(Mark(season, t)) + battles.map { t += it.trophies; Mark(it.at, t) } + Mark(now.coerceIn(season, season + WEEK), trophies)
}

/** Forchetta di fine settimana: trofei dal ritmo più basso al più alto dei propri attacchi, posizione dal caso migliore al peggiore. */
data class Outlook(val low: Int, val high: Int, val best: Int?, val worst: Int?)

/** Servono almeno tre attacchi per un ritmo credibile, e un giorno di settimana per stimare quello degli altri. */
private const val MIN_ATTACKS = 3
private const val MIN_ELAPSED = 86400L

/**
 * Stima di come finisce la settimana. Gli attacchi rimasti valgono quanto il quarto più basso e il più alto di quelli fatti;
 * le difese continuano al ritmo avuto finora. La posizione migliore suppone che gli altri si fermino, la peggiore che continuino
 * al loro ritmo. Per quello si suppone che il gruppo parta dagli stessi trofei da cui parte la mia curva, cioè zero se,
 * come sembra, i trofei della settimana ricominciano per tutti.
 */
fun Ranked.outlook(total: Int, now: Long): Outlook? {
    if (attacks == null || season <= 0 || total == 0) return null
    val end = season + WEEK
    if (now >= end) return null
    val gains = attackLog.filter { it.at >= season }.map { it.trophies }.sorted()
    if (gains.size < MIN_ATTACKS) return null
    val left = (total - attacks).coerceAtLeast(0)
    val elapsed = (now - season).coerceAtLeast(1)
    val defense = (defenseLog.filter { it.at >= season }.sumOf { it.trophies }.toDouble() * (end - now) / elapsed).roundToInt()
    val low = trophies + left * gains[(gains.size - 1) / 4] + defense
    val high = trophies + left * gains[(gains.size - 1) * 3 / 4] + defense
    // Per la posizione conta il ritmo mediano: la forchetta dipende così solo da cosa fanno gli altri.
    val mid = trophies + left * gains[(gains.size - 1) / 2] + defense
    val rivals = standings.filter { !it.me }.map { it.trophies }
    if (rivals.isEmpty()) return Outlook(low, high, null, null)
    val best = 1 + rivals.count { it > mid }
    val start = curve(now).first().trophies
    val worst = if (elapsed < MIN_ELAPSED) null else 1 + rivals.count { it + (it - start).coerceAtLeast(0) * (end - now).toDouble() / elapsed > mid }
    return Outlook(low, high, best, worst?.coerceAtLeast(best))
}

/** Posizione e trofei salvati a ogni aggiornamento della settimana: l'API dà solo il presente. */
data class Trace(val at: Long, val rank: Int, val trophies: Int)

/** Il punto più vicino a un giorno fa, se ce n'è uno abbastanza vecchio. */
fun List<Trace>.dayBefore(now: Long): Trace? = lastOrNull { it.at <= now - 86400 }

/** Aggiunge il presente alla traccia della settimana: una settimana nuova o un altro giocatore la ricominciano. */
fun Trail?.add(tag: String, ranked: Ranked, at: Long): Trail? {
    val rank = ranked.rank ?: return this
    if (ranked.season <= 0) return this
    val kept = this?.takeIf { it.tag == tag && it.season == ranked.season }?.items.orEmpty()
    // Un punto ogni 20 minuti al massimo: l'aggiornamento orario e quelli a mano non devono gonfiare il file.
    if (kept.lastOrNull()?.let { at - it.at < 1200 } == true) return Trail(tag, ranked.season, kept.dropLast(1) + Trace(at, rank, ranked.trophies))
    return Trail(tag, ranked.season, (kept + Trace(at, rank, ranked.trophies)).takeLast(600))
}

data class Trail(val tag: String, val season: Long, val items: List<Trace>)

fun Trail.toJson(): JSONObject = JSONObject().put("tag", tag).put("season", season)
    .put("items", JSONArray().also { a -> for (t in items) a.put(JSONArray().put(t.at).put(t.rank).put(t.trophies)) })

fun trailOf(o: JSONObject): Trail {
    val a = o.getJSONArray("items")
    return Trail(o.getString("tag"), o.getLong("season"), List(a.length()) { a.getJSONArray(it).run { Trace(getLong(0), getInt(1), getInt(2)) } })
}
