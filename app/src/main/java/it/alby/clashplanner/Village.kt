package it.alby.clashplanner

import org.json.JSONArray
import org.json.JSONObject

enum class Slot(val label: String) {
    BUILDER("Costruttori"), LAB("Laboratorio"), PET("Casa degli animali"),
    BUILDER_BASE("Base del costruttore"), HELPER("Aiutanti"), OTHER("Altro")
}

data class Item(val id: Int, val level: Int, val count: Int)

/** [endsAt] è in secondi Unix: deriva dall'ora dell'esportazione, non da quella dell'importazione. [extra] indica il costruttore o ricercatore goblin, temporaneo. */
data class Timer(val slot: Slot, val id: Int, val level: Int, val endsAt: Long, val helped: Boolean, val extra: Boolean = false)

data class Village(val tag: String, val exportedAt: Long, val timers: List<Timer>, val sections: Map<String, List<Item>>)

private val SLOTS = mapOf(
    "buildings" to Slot.BUILDER, "traps" to Slot.BUILDER, "heroes" to Slot.BUILDER, "guardians" to Slot.BUILDER,
    "units" to Slot.LAB, "spells" to Slot.LAB, "siege_machines" to Slot.LAB, "pets" to Slot.PET,
    "buildings2" to Slot.BUILDER_BASE, "traps2" to Slot.BUILDER_BASE, "units2" to Slot.BUILDER_BASE, "heroes2" to Slot.BUILDER_BASE,
    "helpers" to Slot.HELPER,
)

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
        val items = array.objects().filter { it.has("data") && it.has("lvl") }
            .map { Item(it.getInt("data"), it.getInt("lvl"), it.optInt("cnt", 1)) }
        if (items.isNotEmpty()) sections[key] = items
            .groupBy { it.id to it.level }
            .map { (k, same) -> Item(k.first, k.second, same.sumOf { it.count }) }
            .sortedWith(compareBy({ it.id }, { -it.level }))
    }
    return Village(tag, at, timers.sortedBy { it.endsAt }, sections)
}

// Ricorsivo perché le difese artigianali annidano i moduli dentro "types".
private fun collectTimers(array: JSONArray, slot: Slot, at: Long, out: MutableList<Timer>) {
    for (o in array.objects()) {
        val seconds = o.optLong(if (slot == Slot.HELPER) "helper_cooldown" else "timer")
        if (seconds > 0) out += Timer(slot, o.optInt("data"), o.optInt("lvl"), at + seconds, o.optBoolean("helper_recurrent"), o.optBoolean("extra"))
        for (k in o.keys()) o.optJSONArray(k)?.let { collectTimers(it, slot, at, out) }
    }
}

private fun JSONArray.objects() = (0 until length()).mapNotNull { optJSONObject(it) }

/** Timer scaduti dopo l'ultimo avviso: così un riavvio o un allarme in ritardo non ne perde né ripete nessuno. */
fun Village.finishedBetween(after: Long, now: Long) = timers.filter { it.endsAt in (after + 1)..now }

fun Village.nextEnd(after: Long): Long? = timers.firstOrNull { it.endsAt > after }?.endsAt

fun remaining(seconds: Long): String {
    if (seconds <= 0) return "finito"
    val d = seconds / 86400
    val h = seconds % 86400 / 3600
    val m = seconds % 3600 / 60
    return when {
        d > 0 -> "${d}g ${h}h"
        h > 0 -> "${h}h ${m}m"
        else -> "${maxOf(m, 1)}m"
    }
}
