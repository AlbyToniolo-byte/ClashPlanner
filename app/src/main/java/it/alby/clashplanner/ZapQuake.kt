package it.alby.clashplanner

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** [until] è l'ultimo municipio in cui la difesa esiste. [lightningProof] se il Fulmine non le toglie nulla. [charges] sono i punti vita aggiunti da ogni supercarica, solo all'ultimo livello. */
class Defense(val levels: List<Pair<Int, Int>>, private val until: Int, private val chargeTownHall: Int, private val charges: List<Int>, val lightningProof: Boolean = false) {
    /** Livello massimo a quel municipio; null se la difesa non c'è. */
    fun maxLevel(townHall: Int) = levels.indexOfLast { it.second <= townHall }.takeIf { it >= 0 && townHall <= until }?.plus(1)
    fun maxCharge(level: Int, townHall: Int) = if (level == levels.size && townHall >= chargeTownHall) charges.size else 0
    fun hitpoints(level: Int, charge: Int = 0) = levels[level - 1].first + if (charge > 0) charges[charge - 1] else 0
}

/** Danno dell'abilità a ogni livello e moltiplicatore sulla Difesa aerea. */
class Ability(val damage: List<Int>, private val airDefense: Int) {
    /** Livello 0 significa non usato. */
    fun on(defense: Int, level: Int) = damage.getOrElse(level - 1) { 0 } * if (defense == AIR_DEFENSE) airDefense else 1
}

const val AIR_DEFENSE = 1000012
const val CLAN_CASTLE = 1000014

class ZapData(json: String) {
    /** Danno di ogni livello del Fulmine e, in millesimi dei punti vita massimi, del Terremoto. */
    val lightning: List<Int>
    val earthquake: List<Int>
    val lightningSpace: Int
    val earthquakeSpace: Int
    val gear: Map<Int, Ability>
    val defenses: Map<Int, Defense>
    val townHalls: IntRange

    init {
        fun JSONArray.ints() = List(length()) { getInt(it) }
        val root = JSONObject(json)
        val zap = root.getJSONObject("lightning")
        val quake = root.getJSONObject("earthquake")
        lightning = zap.getJSONArray("damage").ints()
        lightningSpace = zap.getInt("space")
        earthquake = quake.getJSONArray("permille").ints()
        earthquakeSpace = quake.getInt("space")
        val equipment = root.getJSONObject("equipment")
        gear = equipment.keys().asSequence().associate { id ->
            equipment.getJSONObject(id).run { id.toInt() to Ability(getJSONArray("damage").ints(), optInt("airDefense", 1)) }
        }
        val all = root.getJSONObject("defenses")
        defenses = all.keys().asSequence().associate { id ->
            val o = all.getJSONObject(id)
            val levels = o.getJSONArray("levels")
            val charges = o.optJSONObject("charges")
            id.toInt() to Defense(
                List(levels.length()) { levels.getJSONArray(it).run { getInt(0) to getInt(1) } }, o.optInt("until", Int.MAX_VALUE),
                charges?.getInt("townHall") ?: 0, charges?.getJSONArray("extra")?.ints().orEmpty(), o.optBoolean("lightningProof"),
            )
        }
        val needed = defenses.values.flatMap { d -> d.levels.map { it.second } }
        townHalls = needed.min()..needed.max()
    }

    companion object {
        fun load(context: Context) = ZapData(context.assets.open("zapquake.json").bufferedReader().use { it.readText() })
    }
}

/** [spare] è il danno in più del necessario, [short] i punti vita che resterebbero con un fulmine in meno. */
data class Combo(val lightnings: Int, val earthquakes: Int, val space: Int, val spare: Int, val short: Int)

/**
 * Danno di più terremoti sulla stessa difesa: il primo pieno, poi un terzo, un quinto, un settimo… sempre dei punti vita massimi.
 * Ogni colpo è arrotondato per difetto: il gioco non pubblica il suo arrotondamento, e così il conto non promette mai un punto di troppo.
 */
fun quakeDamage(hitpoints: Int, permille: Int, count: Int) = (1..count).sumOf { hitpoints.toLong() * permille / (1000L * (2 * it - 1)) }.toInt()

/** Punti vita che restano dopo i danni [gear] degli equipaggiamenti e gli incantesimi; sotto zero è il danno in più. */
fun remaining(hitpoints: Int, lightning: Int, permille: Int, gear: Int, lightnings: Int, earthquakes: Int) =
    hitpoints - gear - lightnings * lightning - quakeDamage(hitpoints, permille, earthquakes)

/** Spazio per incantesimi al massimo: 11 dell'esercito e 4 del castello. Oltre, una combinazione non si può schierare. */
const val MAX_SPACE = 15

/**
 * Combinazioni di incantesimi che finiscono la difesa dopo i danni [gear] degli equipaggiamenti, dalla meno ingombrante.
 * L'ordine dei colpi non conta, perché il Terremoto si calcola sui punti vita massimi. Altri terremoti entrano solo se fanno
 * risparmiare fulmini senza occupare più spazio della combinazione precedente.
 */
fun combos(hitpoints: Int, lightning: Int, permille: Int, gear: Int = 0, lightningSpace: Int = 1, earthquakeSpace: Int = 1): List<Combo> {
    val found = mutableListOf<Combo>()
    var quakes = 0
    while (true) {
        val left = remaining(hitpoints, lightning, permille, gear, 0, quakes)
        // Senza Fulmine valgono solo le combinazioni in cui non resta nulla.
        if (left <= 0 || lightning > 0) {
            val zaps = if (left <= 0) 0 else (left + lightning - 1) / lightning
            val space = zaps * lightningSpace + quakes * earthquakeSpace
            if (found.isEmpty() || zaps < found.last().lightnings && space <= found.last().space)
                found += Combo(zaps, quakes, space, zaps * lightning - left, if (zaps > 0) left - (zaps - 1) * lightning else 0)
        }
        quakes++
        if (left <= 0 || permille <= 0 || quakes * earthquakeSpace >= (found.firstOrNull()?.space ?: (MAX_SPACE + 1))) break
    }
    return found.sortedWith(compareBy({ it.space }, { it.earthquakes }))
}

/** Dal sesto in poi un terremoto toglie meno del 3% dei punti vita: una combinazione che ne chiede tanti non serve a nessuno. */
private const val MAX_QUAKES = 5

/**
 * Per ogni gruppo di equipaggiamenti in [gear] (identificatore e danno), i terremoti che bastano a finire un edificio immune al Fulmine.
 * Si scarta un gruppo se ne basta una parte con gli stessi terremoti, o se ne servono più di [MAX_QUAKES].
 */
fun quakeCombos(hitpoints: Int, permille: Int, gear: Map<Int, Int>, earthquakeSpace: Int = 1): List<Pair<Set<Int>, Combo>> {
    val groups = gear.keys.fold(listOf(emptySet<Int>())) { all, id -> all + all.map { it + id } }
    val found = groups.mapNotNull { g -> combos(hitpoints, 0, permille, g.sumOf { gear.getValue(it) }, earthquakeSpace = earthquakeSpace).firstOrNull()?.takeIf { it.earthquakes <= MAX_QUAKES }?.let { g to it } }
    return found.filter { (g, c) -> found.none { (other, o) -> other != g && g.containsAll(other) && o.earthquakes <= c.earthquakes } }
        .sortedWith(compareBy({ it.second.earthquakes }, { it.first.size }))
}
