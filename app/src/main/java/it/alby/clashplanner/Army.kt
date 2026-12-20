package it.alby.clashplanner

import org.json.JSONArray
import org.json.JSONObject

/** [air] vale per il Gran sorvegliante, l'unico che cambia tra terra e aria. */
data class ArmyHero(val id: Int, val air: Boolean, val pet: Int?, val gear: List<Int>)
data class ArmyUnit(val id: Int, val count: Int)
data class Army(val code: String, val heroes: List<ArmyHero>, val troops: List<ArmyUnit>, val spells: List<ArmyUnit>, val castleTroops: List<ArmyUnit>, val castleSpells: List<ArmyUnit>) {
    val url get() = "https://link.clashofclans.com/en?action=CopyArmy&army=$code"
}

data class SavedArmy(val name: String, val url: String)

/** Lo stesso esercito salvato di nuovo cambia nome e resta al suo posto, invece di comparire due volte. */
fun List<SavedArmy>.with(army: SavedArmy) = if (any { it.url == army.url }) map { if (it.url == army.url) army else it } else this + army

fun List<SavedArmy>.toJson() = JSONArray(map { JSONObject().put("name", it.name).put("url", it.url) }).toString()

fun savedArmies(json: String) = JSONArray(json).let { a -> List(a.length()) { a.getJSONObject(it).run { SavedArmy(getString("name"), getString("url")) } } }

/**
 * In quanti eserciti serve ogni truppa, incantesimo, animale o equipaggiamento, contando una volta sola chi compare più volte nello stesso.
 * Il castello è escluso: le sue truppe le dona il clan, al livello di chi dona.
 */
fun armyUses(armies: List<SavedArmy>, bases: Map<Int, List<Int>>): Map<Int, Int> = armies.mapNotNull { parseArmy(it.url) }.flatMap { army ->
    val ids = (army.troops + army.spells).map { it.id } + army.heroes.flatMap { it.gear + listOfNotNull(it.pet) }
    ids.flatMap { bases[it].orEmpty() + it }.toSet()
}.groupingBy { it }.eachCount()

private val LINK = Regex("""https?://link\.clashofclans\.com/\S*""", RegexOption.IGNORE_CASE)
private val CODE = Regex("""[?&]army=([^&#\s]+)""")
private val SECTION = Regex("""([hidus])([0-9xpem_-]+)""")
private val HERO = Regex("""(\d{1,5})(?:m(\d))?(?:p(\d{1,5}))?(?:e(\d{1,5}(?:_\d{1,5})*))?""")
private val UNIT = Regex("""(\d{1,3})x(\d{1,5})""")

/**
 * Legge un link «Copia esercito», anche in mezzo ad altro testo. Null se non lo è o se una parte non si capisce:
 * un esercito incompleto sembrerebbe giusto.
 *
 * Il codice ha sezioni h (eroi), i e d (truppe e incantesimi del castello), u (truppe), s (incantesimi).
 * Gli ID sono quelli dell'esportazione senza la base della categoria.
 */
fun parseArmy(text: String): Army? {
    val link = LINK.find(text)?.value?.takeIf { "action=copyarmy" in it.lowercase() } ?: return null
    val code = CODE.find(link)?.groupValues?.get(1) ?: return null
    val sections = SECTION.findAll(code).toList()
    if (sections.isEmpty() || sections.joinToString("") { it.value } != code) return null
    // Alcuni link chiudono una sezione con un trattino in più.
    fun parts(key: String) = sections.filter { it.groupValues[1] == key }.flatMap { it.groupValues[2].split('-') }.filter { it.isNotEmpty() }
    fun units(key: String, base: Int): List<ArmyUnit>? = parts(key).map { part ->
        val (count, id) = UNIT.matchEntire(part)?.destructured ?: return null
        ArmyUnit(base + id.toInt(), count.toInt())
    }.groupBy { it.id }.map { (id, same) -> ArmyUnit(id, same.sumOf { it.count }) }
    val heroes = parts("h").map { part ->
        val (id, mode, pet, gear) = HERO.matchEntire(part)?.destructured ?: return null
        ArmyHero(28000000 + id.toInt(), mode == "1", pet.toIntOrNull()?.plus(73000000), gear.split('_').mapNotNull { it.toIntOrNull()?.plus(90000000) })
    }
    return Army(code, heroes, units("u", 4000000) ?: return null, units("s", 26000000) ?: return null, units("i", 4000000) ?: return null, units("d", 26000000) ?: return null)
}
