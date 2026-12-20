package it.alby.clashplanner

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.ZoneId

const val WALL = 1000010

/** [count] pezzi arrivati al livello [level], per [steps] livelli guadagnati in tutto. */
data class Gain(val at: Long, val id: Int, val level: Int, val count: Int, val steps: Int)

/** Percentuali di completamento di un giorno, in millesimi: [LANES] e poi equipaggiamenti, assenti nei giorni registrati prima della 0.9.0. */
data class Point(val day: Long, val done: List<Int>)

data class Diary(val tag: String, val since: Long, val levels: Map<Int, List<Int>>, val gains: List<Gain> = emptyList(), val points: List<Point> = emptyList())

val LANES = listOf(Slot.BUILDER, Slot.LAB, Slot.PET)

/**
 * Parte già fatta del lavoro possibile a questo municipio, in millesimi per [LANES] e infine per gli equipaggiamenti. Pesa i tempi, non i livelli:
 * gli ultimi livelli durano giorni e i primi minuti, quindi contarli allo stesso modo darebbe una percentuale troppo alta.
 * Gli equipaggiamenti non hanno tempi: valgono i minerali lucenti, gli unici richiesti a ogni livello.
 */
fun completion(village: Village, data: GameData): List<Int> {
    val townHall = village.sections["buildings"]?.firstOrNull { it.id == TOWN_HALL }?.level ?: 0
    val done = LongArray(LANES.size)
    val total = LongArray(LANES.size)
    for (item in village.sections.filterKeys { !it.endsWith("2") }.values.flatten()) {
        val info = data[item.id] ?: continue
        val lane = LANES.indexOf(slotOf(info.kind))
        if (item.id == TOWN_HALL || lane < 0) continue
        for (s in info.steps) if (s.townHall <= townHall || s.level <= item.level) {
            total[lane] += s.seconds * item.count
            if (s.level <= item.level) done[lane] += s.seconds * item.count
        }
    }
    var ores = 0L
    var allOres = 0L
    for (item in village.sections["equipment"].orEmpty()) for (s in data.gear[item.id]?.steps.orEmpty()) if (s.townHall <= townHall || s.level <= item.level) {
        allOres += s.cost.shiny
        if (s.level <= item.level) ores += s.cost.shiny
    }
    fun share(done: Long, total: Long) = if (total == 0L) 1000 else (done * 1000 / total).toInt()
    return LANES.indices.map { share(done[it], total[it]) } + share(ores, allOres)
}

/** La prima lettura fa solo da riferimento; le successive registrano ciò che è salito. */
fun Diary?.update(village: Village, done: List<Int>, now: Long, zone: ZoneId = ZoneId.systemDefault()): Diary {
    val current = village.sections.filterKeys { it in SECTIONS }.values.flatten().groupBy { it.id }
        .mapValues { (_, items) -> items.flatMap { i -> List(i.count) { i.level } }.sortedDescending() }
    val old = this?.takeIf { it.tag == village.tag } ?: Diary(village.tag, now, current)
    val gains = current.flatMap { (id, levels) ->
        val before = old.levels[id].orEmpty()
        levels.mapIndexedNotNull { i, level -> (level - before.getOrElse(i) { 0 }).takeIf { it > 0 }?.let { level to it } }
            .groupBy({ it.first }, { it.second }).map { (level, steps) -> Gain(now, id, level, steps.size, steps.sum()) }
    }
    val day = Instant.ofEpochSecond(now).atZone(zone).toLocalDate().toEpochDay()
    // Ciò che sparisce, come una truppa temporanea, resta noto: al ritorno non deve sembrare guadagnato.
    return old.copy(levels = old.levels + current, gains = old.gains + gains, points = old.points.filter { it.day != day } + Point(day, done))
}

/**
 * Il giorno con cui confrontare il completamento: trenta giorni fa, o il primo disponibile. Un nuovo municipio aggiunge
 * lavoro e fa scendere le percentuali, quindi i giorni precedenti non sono confrontabili.
 */
fun Diary.comparison(today: Long, zone: ZoneId = ZoneId.systemDefault()): Point? {
    val townHall = gains.lastOrNull { it.id == TOWN_HALL }?.let { Instant.ofEpochSecond(it.at).atZone(zone).toLocalDate().toEpochDay() } ?: 0
    val usable = points.filter { it.day in townHall until today }
    return usable.lastOrNull { it.day <= today - 30 } ?: usable.firstOrNull()
}

/** Giorno in cui il diario ha visto arrivare il municipio al livello [level]; null se c'era già dalla prima lettura. */
fun Diary.townHallDay(level: Int, zone: ZoneId = ZoneId.systemDefault()): Long? =
    gains.lastOrNull { it.id == TOWN_HALL && it.level == level }?.let { Instant.ofEpochSecond(it.at).atZone(zone).toLocalDate().toEpochDay() }

fun Diary.toJson(): JSONObject = JSONObject().put("tag", tag).put("since", since)
    .put("levels", JSONObject().also { o -> levels.forEach { (id, l) -> o.put("$id", JSONArray(l)) } })
    .put("gains", JSONArray().also { a -> gains.forEach { a.put(JSONArray(listOf(it.at, it.id, it.level, it.count, it.steps))) } })
    .put("points", JSONArray().also { a -> points.forEach { a.put(JSONArray(listOf(it.day) + it.done)) } })

fun diaryOf(o: JSONObject): Diary {
    fun JSONArray.arrays() = (0 until length()).map { getJSONArray(it) }
    fun JSONArray.ints(from: Int = 0) = (from until length()).map { getInt(it) }
    val levels = o.getJSONObject("levels")
    return Diary(
        o.getString("tag"), o.getLong("since"), levels.keys().asSequence().associate { it.toInt() to levels.getJSONArray(it).ints() },
        o.getJSONArray("gains").arrays().map { Gain(it.getLong(0), it.getInt(1), it.getInt(2), it.getInt(3), it.getInt(4)) },
        o.getJSONArray("points").arrays().map { Point(it.getLong(0), it.ints(1)) },
    )
}

class DiaryStore(context: Context) {
    private val prefs = context.getSharedPreferences("diary", Context.MODE_PRIVATE)
    fun load(): Diary? = runCatching { diaryOf(JSONObject(prefs.getString("diary", null) ?: return null)) }.getOrNull()
    fun save(d: Diary) = prefs.edit().putString("diary", d.toJson().toString()).apply()

    /** Data inserita a mano: né l'esportazione né l'API dicono quando è iniziato un municipio. Al livello successivo non vale più. */
    fun townHallDay(tag: String, level: Int): Long? = prefs.getLong("townHall $tag $level", 0).takeIf { it > 0 }
    fun setTownHallDay(tag: String, level: Int, day: Long) = prefs.edit().putLong("townHall $tag $level", day).apply()

    companion object {
        /** Da chiamare dopo ogni importazione o lettura dell'API: i livelli non hanno una data, vale quella in cui li vediamo. */
        @Synchronized
        fun record(context: Context) {
            val village = Store(context).load() ?: return
            val store = DiaryStore(context)
            store.save(store.load().update(village, completion(village, GameData.load(context)), now()))
        }
    }
}
