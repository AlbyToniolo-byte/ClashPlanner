package it.alby.clashplanner

import org.json.JSONArray
import org.json.JSONObject

enum class Slot(val label: String) {
    BUILDER("Costruttori"), LAB("Laboratorio"), PET("Casa degli animali"),
    BUILDER_BASE("Base del costruttore"), HELPER("Aiutanti"), OTHER("Altro")
}

data class Item(val id: Int, val level: Int, val count: Int)

/** [endsAt] è in secondi Unix: deriva dall'ora dell'esportazione, non da quella dell'importazione. [extra] indica il costruttore o ricercatore goblin, temporaneo; [session] i secondi rimasti all'aiutante se sta lavorando ora. */
data class Timer(val slot: Slot, val id: Int, val level: Int, val endsAt: Long, val helped: Boolean, val extra: Boolean = false, val session: Long = 0)

data class Village(val tag: String, val exportedAt: Long, val timers: List<Timer>, val sections: Map<String, List<Item>>)

private val SLOTS = mapOf(
    "buildings" to Slot.BUILDER, "traps" to Slot.BUILDER, "heroes" to Slot.BUILDER, "guardians" to Slot.BUILDER,
    "units" to Slot.LAB, "spells" to Slot.LAB, "siege_machines" to Slot.LAB, "pets" to Slot.PET,
    "buildings2" to Slot.BUILDER_BASE, "traps2" to Slot.BUILDER_BASE, "units2" to Slot.BUILDER_BASE, "heroes2" to Slot.BUILDER_BASE,
    "helpers" to Slot.HELPER,
)

/**
 * Equipaggiamenti non ancora annunciati, che l'esportazione elenca lo stesso a livello 1 (visto il 20/12/2026).
 * Un livello più alto significa che sono usciti davvero, e allora si mostrano.
 */
private val UNRELEASED = setOf(90000062)

/** Restituisce null se il testo non è un'esportazione: negli appunti può esserci qualsiasi cosa. */
fun parseVillage(text: String): Village? {
    // Il testo può avere un'intestazione prima del JSON, a seconda di come è stato copiato.
    val start = text.indexOf('{')
    if (start < 0) return null
    val root = runCatching { JSONObject(text.substring(start)) }.getOrNull() ?: return null
    val tag = root.optString("tag")
    val at = root.optLong("timestamp")
    if (!tag.startsWith("#") || at <= 0 || root.optJSONArray("buildings") == null) return null

    val timers = mutableListOf<Timer>()
    val sections = linkedMapOf<String, List<Item>>()
    for (key in root.keys()) {
        val array = root.optJSONArray(key) ?: continue
        collectTimers(array, SLOTS[key] ?: Slot.OTHER, at, timers)
        val items = array.objects().filter { it.has("data") && it.has("lvl") && !(it.getInt("data") in UNRELEASED && it.getInt("lvl") <= 1) }
            .map { Item(it.getInt("data"), it.getInt("lvl"), it.optInt("cnt", 1)) }
        if (items.isNotEmpty()) sections[key] = items
            .groupBy { it.id to it.level }
            .map { (k, same) -> Item(k.first, k.second, same.sumOf { it.count }) }
            .sortedWith(compareBy({ it.id }, { -it.level }))
    }
    val helpers = root.optJSONArray("helpers")?.objects().orEmpty().associateBy { it.optInt("data") }
    val real = timers.map { t ->
        val helper = helpers[when (t.slot) { Slot.BUILDER -> APPRENTICE; Slot.LAB -> ASSISTANT; else -> 0 }]
        if (!t.helped || helper == null) t
        else t.copy(endsAt = assistedEnd(at, t.endsAt - at, helper.optInt("lvl"), t.session, at + helper.optLong("helper_cooldown")))
    }
    return Village(tag, at, real.sortedBy { it.endsAt }, sections)
}

const val APPRENTICE = 93000000
const val ASSISTANT = 93000001
private const val SESSION = 3600L
/** Un turno di un'ora ogni 23. */
const val HELPER_CYCLE_HOURS = 23

/**
 * Il timer del gioco ignora i turni futuri dell'aiutante assegnato in modo ricorrente: qui vengono contati.
 * In un turno il lavoro avanza di 1 + [level] ore. [running] è il turno in corso, [next] l'inizio del prossimo.
 */
fun assistedEnd(from: Long, seconds: Long, level: Int, running: Long, next: Long): Long {
    var time = from
    var left = seconds
    var start = if (running > 0) from else next
    var length = if (running > 0) running else SESSION
    while (true) {
        if (left <= start - time) return time + left
        left -= start - time
        if (left <= length * (1 + level)) return start + (left + level) / (1 + level)
        left -= length * (1 + level)
        time = start + length
        start = if (start < next) maxOf(next, time) else start + HELPER_CYCLE_HOURS * 3600L
        length = SESSION
    }
}

// Ricorsivo perché le difese artigianali annidano i moduli dentro "types".
private fun collectTimers(array: JSONArray, slot: Slot, at: Long, out: MutableList<Timer>) {
    for (o in array.objects()) {
        val seconds = o.optLong(if (slot == Slot.HELPER) "helper_cooldown" else "timer")
        if (seconds > 0) out += Timer(slot, o.optInt("data"), o.optInt("lvl"), at + seconds, o.optBoolean("helper_recurrent"), o.optBoolean("extra"), o.optLong("helper_timer"))
        for (k in o.keys()) o.optJSONArray(k)?.let { collectTimers(it, slot, at, out) }
    }
}

private fun JSONArray.objects() = (0 until length()).mapNotNull { optJSONObject(it) }

/** [since] è la prima lettura dell'API che riportava questo livello. */
data class ApiLevel(val level: Int, val since: Long)

/**
 * Alza i livelli a quelli visti dall'API, mai il contrario: un'esportazione può essere più recente dell'ultima lettura.
 * Se un lavoro risulta finito prima del previsto, per esempio con un libro, il suo timer termina quando l'API l'ha mostrato.
 */
fun Village.withLevels(api: Map<Int, ApiLevel>) = if (api.isEmpty()) this else copy(
    sections = sections.mapValues { (_, items) -> items.map { i -> api[i.id]?.takeIf { it.level > i.level }?.let { i.copy(level = it.level) } ?: i } },
    timers = timers.map { t -> api[t.id]?.takeIf { it.level > t.level }?.let { t.copy(endsAt = minOf(t.endsAt, it.since)) } ?: t }.sortedBy { it.endsAt },
)

/** Timer scaduti dopo l'ultimo avviso: così un riavvio o un allarme in ritardo non ne perde né ripete nessuno. */
fun Village.finishedBetween(after: Long, now: Long) = timers.filter { it.endsAt in (after + 1)..now }

fun Village.nextEnd(after: Long): Long? = timers.firstOrNull { it.endsAt > after }?.endsAt

fun remaining(seconds: Long): String {
    if (seconds <= 0) return "finito"
    val d = seconds / 86400
    val h = seconds % 86400 / 3600
    val m = seconds % 3600 / 60
    return when {
        d > 0 -> if (h > 0) "${d}g ${h}h" else "${d}g"
        h > 0 -> "${h}h ${m}m"
        else -> "${maxOf(m, 1)}m"
    }
}
