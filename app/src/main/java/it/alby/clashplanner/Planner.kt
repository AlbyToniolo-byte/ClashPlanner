package it.alby.clashplanner

import android.content.Context
import org.json.JSONObject
import java.time.Instant
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId

data class Step(val level: Int, val cost: Long, val seconds: Long, val townHall: Int, val building: Int)
class Upgradable(val kind: String, val resource: String, val steps: List<Step>)

class GameData(json: String) {
    private val items: Map<Int, Upgradable>
    val gear: Map<Int, Gear>
    /** Truppe da cui prendono il livello le super truppe e le squadre. */
    val bases: Map<Int, List<Int>>
    /** Municipio richiesto da ogni livello delle mura: non occupano costruttori, quindi non stanno tra i miglioramenti. */
    private val walls: Map<Int, Int>

    init {
        val root = JSONObject(json).getJSONObject("items")
        items = root.keys().asSequence().mapNotNull { id ->
            val o = root.getJSONObject(id)
            // Equipaggiamenti (minerali) e aiutanti (gemme) non occupano costruttori né laboratorio.
            if (o.getString("village") != "home" || o.getString("kind") in setOf("equipment", "helpers")) return@mapNotNull null
            val steps = o.getJSONObject("steps")
            id.toInt() to Upgradable(o.getString("kind"), o.optString("resource"), steps.keys().asSequence().map { level ->
                val s = steps.getJSONObject(level)
                Step(level.toInt(), s.optLong("cost"), s.optLong("seconds"), s.optInt("townHall"), s.optInt("building"))
            }.filter { it.seconds > 0 }.sortedBy { it.level }.toList()) // durata zero: mura e super truppe
        }.toMap()
        bases = root.keys().asSequence().mapNotNull { id ->
            root.getJSONObject(id).optJSONArray("bases")?.let { a -> id.toInt() to List(a.length()) { a.getInt(it) } }
        }.toMap()
        walls = root.getJSONObject("$WALL").getJSONObject("steps").let { steps -> steps.keys().asSequence().associate { it.toInt() to steps.getJSONObject(it).getInt("townHall") } }
        gear = root.keys().asSequence().filter { root.getJSONObject(it).getString("kind") == "equipment" }.associate { id ->
            val o = root.getJSONObject(id)
            val steps = o.getJSONObject("steps")
            id.toInt() to Gear(o.optInt("hero"), steps.keys().asSequence().map { level ->
                val s = steps.getJSONObject(level)
                val c = s.getJSONObject("cost")
                GearStep(level.toInt(), Ores(c.optLong("shiny_ore"), c.optLong("glowy_ore"), c.optLong("starry_ore")), s.optInt("townHall"), s.optInt("building"))
            }.sortedBy { it.level }.toList())
        }
    }

    operator fun get(id: Int) = items[id]

    /** Livello massimo a quel municipio. */
    fun level(id: Int, townHall: Int) = when (id) {
        TOWN_HALL -> townHall
        WALL -> walls.filterValues { it <= townHall }.keys.maxOrNull()
        else -> items[id]?.steps?.filter { it.townHall <= townHall }?.maxOfOrNull { it.level }
    } ?: 1

    companion object {
        fun load(context: Context) = GameData(context.assets.open("upgrades.json").bufferedReader().use { it.readText() })
    }
}

/**
 * [passMonths] sono i mesi con il Pass Oro, acquistato o previsto; [discount] è la percentuale già sbloccata nel mese corrente.
 * [freeInLeague] tiene gli eroi disponibili nei giorni della lega tra clan.
 * [onlyActive] fa partire i lavori solo tra [activeFrom] e [activeTo], esclusa; se la fine precede l'inizio la fascia passa la mezzanotte.
 */
data class PlanSettings(
    val passMonths: Set<YearMonth> = emptySet(),
    val discount: Int = 0,
    val maxHeroes: Int = 2,
    val favourites: Set<Int> = emptySet(),
    val freeInLeague: Boolean = false,
    val onlyActive: Boolean = false,
    val activeFrom: LocalTime = LocalTime.of(8, 0),
    val activeTo: LocalTime = LocalTime.of(23, 0),
)

private fun PlanSettings.active(at: Long, zone: ZoneId): Boolean {
    val time = Instant.ofEpochSecond(at).atZone(zone).toLocalTime()
    return when {
        !onlyActive || activeFrom == activeTo -> true
        activeFrom < activeTo -> time >= activeFrom && time < activeTo
        else -> time >= activeFrom || time < activeTo
    }
}

/** Primo momento, da [at] in poi, in cui si può avviare un lavoro: [at] stesso se si è già nella fascia. */
fun PlanSettings.opening(at: Long, zone: ZoneId): Long {
    if (active(at, zone)) return at
    val today = Instant.ofEpochSecond(at).atZone(zone).toLocalDate()
    val openings = (0L..2L).flatMap { day ->
        val local = today.plusDays(day).atTime(activeFrom)
        zone.rules.getValidOffsets(local).map { local.toEpochSecond(it) } // due quando l'ora si ripete, nessuno quando si salta
    }
    // Al cambio dell'ora l'orologio può entrare nella fascia senza passare dall'inizio.
    val change = zone.rules.nextTransition(Instant.ofEpochSecond(at))?.toEpochSecond()
    return (openings + listOfNotNull(change)).filter { it > at && active(it, zone) }.min()
}

/**
 * Giorni del mese in cui si può attaccare in lega. Ogni clan parte quando si iscrive: le iscrizioni aprono il 1° e durano due giorni,
 * poi uno di preparazione e sette di battaglia. L'app non sa quando partirà il clan, quindi vale l'intervallo che copre tutti i casi.
 */
val LEAGUE_DAYS = 2..11

/** Fine della prima lega che cade tra [start] e [end]; null se non ce n'è. */
fun leagueEnd(start: Long, end: Long, zone: ZoneId): Long? {
    fun day(month: YearMonth, day: Int) = month.atDay(day).atStartOfDay(zone).toEpochSecond()
    var month = YearMonth.from(Instant.ofEpochSecond(start).atZone(zone))
    while (day(month, LEAGUE_DAYS.first) < end) {
        val over = day(month, LEAGUE_DAYS.last + 1)
        if (over > start) return over
        month = month.plusMonths(1)
    }
    return null
}

/** Costo, per risorsa, dei lavori che partono nei prossimi [days] giorni. */
fun needed(jobs: List<Job>, now: Long, days: Int): Map<String, Long> =
    jobs.filter { it.start < now + days * 86400L }.groupBy { it.resource }.mapValues { (_, same) -> same.sumOf { it.cost } }

/**
 * Lavori da mostrare come prossima mossa. Fuori dalle ore attive niente parte adesso: valgono quelli della riapertura
 * o, se allora sono ancora tutti occupati, i primi a partire dopo.
 */
fun nextMoves(jobs: List<Job>, now: Long, opening: Long): List<Job> {
    val until = if (opening <= now) now else maxOf(opening, jobs.minOfOrNull { it.start } ?: opening)
    return jobs.filter { it.start <= until }
}

data class Job(
    val slot: Slot, val lane: Int, val id: Int, val level: Int, val start: Long, val end: Long,
    val cost: Long, val resource: String, val discount: Int, val helped: Boolean = false,
)

const val TOWN_HALL = 1000001
private const val LABORATORY = 1000007
/** Sconto del pass dal giorno indicato: il 5% è subito attivo, il resto si sblocca con i punti. I giorni dopo il primo sono stime, non dati di gioco. */
val DISCOUNTS = listOf(1 to 5, 4 to 10, 7 to 15, 10 to 20)

/** Pausa più breve tra due leghe, a febbraio: dal 12 al 1° marzo. */
private const val LEAGUE_GAP = 17 * 86400L

private val ARMY = setOf(
    LABORATORY, 1000071, 1000000, 1000014, 1000006, 1000026, 1000020, 1000029, 1000059, 1000068, 1000070, 1000106,
)
private val STORAGES = setOf(1000003, 1000005, 1000024)
private val COLLECTORS = setOf(1000002, 1000004, 1000023)

/** Offensiva prima di tutto; i depositi precedono le difese perché alzano il limite di risorse. */
private fun tier(id: Int, kind: String) = when {
    id in ARMY -> 0
    kind == "heroes" -> 1
    id in STORAGES -> 2
    kind == "traps" || id in COLLECTORS -> 4
    else -> 3
}

fun slotOf(kind: String) = when (kind) {
    "troops", "spells" -> Slot.LAB
    "pets" -> Slot.PET
    else -> Slot.BUILDER
}

private class Chain(val id: Int, val item: Upgradable, val steps: List<Step>, var readyAt: Long) {
    var next = 0
    val slot = slotOf(item.kind)
    val step get() = steps.getOrNull(next)
    val left get() = steps.drop(next).sumOf { it.seconds }
}

fun PlanSettings.discountAt(at: Long, now: Long, zone: ZoneId): Int {
    val date = Instant.ofEpochSecond(at).atZone(zone)
    val month = YearMonth.from(date)
    if (month !in passMonths) return 0
    val today = Instant.ofEpochSecond(now).atZone(zone).toLocalDate()
    val expected = DISCOUNTS.last { (day, _) -> date.dayOfMonth >= day }.second
    val current = maxOf(discount, DISCOUNTS.first().second)
    return when {
        month != YearMonth.from(today) -> expected
        date.toLocalDate() == today -> current
        else -> maxOf(current, expected) // nel mese lo sconto può solo salire
    }
}

fun Village.builders(): Int {
    val buildings = sections["buildings"].orEmpty()
    return buildings.filter { it.id == 1000015 }.sumOf { it.count } + if (buildings.any { it.id == 1000064 }) 1 else 0
}

/** Chi lavora, con il lavoro in corso se c'è. */
data class Lane(val slot: Slot, val number: Int, val timer: Timer?)

/** Il costruttore goblin è temporaneo, quindi non conta tra quelli disponibili. */
fun Village.lanes(now: Long): List<Lane> = listOf(Slot.BUILDER to builders(), Slot.LAB to 1, Slot.PET to 1).flatMap { (slot, size) ->
    val busy = timers.filter { it.slot == slot && !it.extra && it.endsAt > now }
    List(maxOf(size, busy.size)) { Lane(slot, it, busy.getOrNull(it)) }
}

/**
 * Simula costruttori, laboratorio e casa degli animali finché il villaggio non è al massimo per il municipio attuale.
 * [uses] dice in quanti eserciti salvati compare ogni truppa: laboratorio e animali partono da quelle più usate.
 * Suppone che le risorse bastino sempre: l'esportazione non dice quante ne hai né quante ne raccogli.
 */
fun plan(village: Village, data: GameData, settings: PlanSettings, now: Long, zone: ZoneId = ZoneId.systemDefault(), uses: Map<Int, Int> = emptyMap()): List<Job> {
    val townHall = village.sections["buildings"]?.firstOrNull { it.id == TOWN_HALL }?.level ?: return emptyList()
    val running = village.timers.filter { it.endsAt > now && it.slot in setOf(Slot.BUILDER, Slot.LAB, Slot.PET) }

    val chains = mutableListOf<Chain>()
    for (item in village.sections.filterKeys { !it.endsWith("2") }.values.flatten()) {
        val info = data[item.id] ?: continue
        if (item.id == TOWN_HALL) continue
        // Un lavoro in corso, o già finito dopo l'esportazione, conta come livello raggiunto alla sua scadenza.
        val timers = village.timers.filter { it.id == item.id && it.level == item.level }
        repeat(item.count) { n ->
            val timer = timers.getOrNull(n)
            val from = if (timer != null) item.level + 1 else item.level
            chains += Chain(item.id, info, info.steps.filter { it.level > from && it.townHall <= townHall }, timer?.endsAt ?: now)
        }
    }

    // Da quando ogni livello degli edifici che fanno da requisito è disponibile.
    val reached = mutableMapOf<Int, MutableList<Pair<Int, Long>>>()
    for (i in village.sections["buildings"].orEmpty()) reached.getOrPut(i.id) { mutableListOf() } += i.level to now
    for (t in village.timers) reached.getOrPut(t.id) { mutableListOf() } += (t.level + 1) to t.endsAt
    fun allowed(chain: Chain, step: Step, at: Long): Boolean {
        val needs = when (chain.item.kind) {
            "troops", "spells" -> LABORATORY
            "heroes" -> 1000071
            "pets" -> 1000068
            else -> return true
        }
        return step.building == 0 || reached[needs].orEmpty().any { (level, from) -> level >= step.building && from <= at }
    }

    val heroes = running.filter { data[it.id]?.kind == "heroes" }.mapTo(mutableListOf()) { now to it.endsAt }
    fun helper(id: Int) = village.sections["helpers"]?.firstOrNull { it.id == id }?.level ?: 0
    val assistant = helper(ASSISTANT)
    val apprentice = helper(APPRENTICE)
    // L'apprendista segue un lavoro fino in fondo, poi passa al primo che parte.
    var apprenticeFree = running.firstOrNull { it.slot == Slot.BUILDER && it.helped }?.endsAt ?: now

    val lanes = village.lanes(now).mapTo(mutableListOf()) { Triple(it.slot, it.number, it.timer?.endsAt ?: now) }

    val jobs = mutableListOf<Job>()
    while (lanes.isNotEmpty()) {
        val lane = lanes.minWith(compareBy({ it.third }, { it.first }, { it.second }))
        lanes -= lane
        val (slot, number, at) = lane
        val open = chains.filter { it.slot == slot && it.step != null }
        if (open.isEmpty()) continue
        // Si rimanda la corsia, non il lavoro: la scelta va fatta con sconto, lega ed eroi liberi dell'ora di partenza vera.
        val opening = settings.opening(at, zone)
        if (opening > at) {
            lanes += Triple(slot, number, opening)
            continue
        }
        val discount = settings.discountAt(at, now, zone)
        // A ogni ciclo l'aiutante aggiunge tante ore quanto è il suo livello.
        val help = when {
            slot == Slot.LAB -> assistant
            slot == Slot.BUILDER && at >= apprenticeFree -> apprentice
            else -> 0
        }
        fun endOf(step: Step) = at + step.seconds * (100 - discount) / 100 * HELPER_CYCLE_HOURS / (HELPER_CYCLE_HOURS + help)
        val heroFree = heroes.count { (from, to) -> from <= at && to > at } < settings.maxHeroes
        val ready = open.filter { it.readyAt <= at && allowed(it, it.step!!, at) && (it.item.kind != "heroes" || heroFree) }
        // Un lavoro più lungo della pausa tra due leghe non troverebbe mai posto: in quel caso la regola non vale.
        val waits = ready.filter { settings.freeInLeague && it.item.kind == "heroes" && it.step!!.seconds <= LEAGUE_GAP }
            .mapNotNull { c -> leagueEnd(at, endOf(c.step!!), zone)?.let { c to it } }.toMap()
        val pick = ready.filter { it !in waits }
            .minWithOrNull(
                compareBy<Chain>({ if (it.id in settings.favourites) 0 else 1 }, { if (slot == Slot.BUILDER) tier(it.id, it.item.kind) else -(uses[it.id] ?: 0) })
                    // Costruttori: prima la serie più lunga, così nessuna resta sola alla fine. Laboratorio: prima i potenziamenti rapidi.
                    .thenBy { if (slot == Slot.BUILDER) -it.left else it.step!!.seconds }
                    .thenBy { it.id },
            )
        if (pick == null) {
            // Niente da avviare ora: riprova quando qualcosa si sblocca. Senza eventi futuri la corsia ha finito.
            val events = open.map { it.readyAt } + heroes.map { it.second } + reached.values.flatten().map { it.second } + lanes.map { it.third } + waits.values
            events.filter { it > at }.minOrNull()?.let { lanes += Triple(slot, number, it) }
            continue
        }
        val step = pick.step!!
        val end = endOf(step)
        if (slot == Slot.BUILDER && help > 0) apprenticeFree = end
        jobs += Job(slot, number, pick.id, step.level, at, end, step.cost * (100 - discount) / 100, pick.item.resource, discount, help > 0)
        if (pick.item.kind == "heroes") heroes += at to end
        if (pick.item.kind == "buildings") reached.getOrPut(pick.id) { mutableListOf() } += step.level to end
        pick.next++
        pick.readyAt = end
        lanes += Triple(slot, number, end)
    }
    return jobs.sortedWith(compareBy({ it.start }, { it.slot }, { it.lane }))
}
