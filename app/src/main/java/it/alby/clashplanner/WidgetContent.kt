package it.alby.clashplanner

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** Ciò che un widget può mostrare; quelli con [slot] sono timer. */
enum class Part(val label: String, val slot: Slot? = null) {
    BUILDER("Costruttori", Slot.BUILDER), LAB("Laboratorio", Slot.LAB), PET("Animali", Slot.PET),
    BUILDER_BASE("Base del costruttore", Slot.BUILDER_BASE), HELPER("Aiutanti", Slot.HELPER),
    MOVE("Prossima mossa"), WAR("Guerra"), RANKED("Classificata"),
}

/** [width] e [height] in dp servono all'anteprima finché la schermata Home non dice le misure vere. */
enum class Kind(val provider: Class<out Widget>, val title: Int, val width: Int, val height: Int, val parts: List<Part>, val initial: Set<Part>) {
    SUMMARY(Widget::class.java, R.string.widget_summary, 320, 170, listOf(Part.BUILDER, Part.LAB, Part.PET, Part.MOVE, Part.WAR), setOf(Part.BUILDER, Part.LAB, Part.MOVE, Part.WAR)),
    NEXT(NextWidget::class.java, R.string.widget_next, 160, 170, WORK, setOf(Part.BUILDER, Part.LAB, Part.PET)),
    TIMERS(TimersWidget::class.java, R.string.widget_timers, 320, 260, WORK, setOf(Part.BUILDER, Part.LAB, Part.PET)),
    MOVES(MovesWidget::class.java, R.string.widget_moves, 320, 170, listOf(Part.BUILDER, Part.LAB, Part.PET), setOf(Part.BUILDER, Part.LAB, Part.PET)),
    BATTLE(BattleWidget::class.java, R.string.widget_battle, 320, 170, listOf(Part.WAR, Part.RANKED), setOf(Part.WAR, Part.RANKED)),
}

private val WORK get() = listOf(Part.BUILDER, Part.LAB, Part.PET, Part.BUILDER_BASE, Part.HELPER)

enum class Look(val label: String) { SYSTEM("Automatico"), LIGHT("Chiaro"), DARK("Scuro"), DYNAMIC("Colori del telefono") }

/** Scelte di un singolo widget. [opacity] è la percentuale di sfondo; [game] dice se il tocco apre il gioco o Clash Planner. */
data class WidgetSettings(
    val parts: Set<Part>, val look: Look = Look.SYSTEM, val opacity: Int = 100,
    val countdown: Boolean = true, val pictures: Boolean = true, val compact: Boolean = false, val game: Boolean = true,
)

fun WidgetSettings.toJson(): String = JSONObject().put("parts", JSONArray(parts.map { it.name })).put("look", look.name).put("opacity", opacity)
    .put("countdown", countdown).put("pictures", pictures).put("compact", compact).put("game", game).toString()

/** Un valore mancante o di un'altra versione prende quello di partenza, così un widget già sulla Home non si rompe mai. */
fun widgetSettings(json: String?, kind: Kind): WidgetSettings {
    val base = WidgetSettings(kind.initial)
    val o = runCatching { JSONObject(json.orEmpty()) }.getOrNull() ?: return base
    val names = o.optJSONArray("parts")?.let { a -> List(a.length()) { a.optString(it) } }.orEmpty()
    return WidgetSettings(
        kind.parts.filter { it.name in names }.toSet().ifEmpty { base.parts },
        Look.entries.firstOrNull { it.name == o.optString("look") } ?: base.look,
        o.optInt("opacity", base.opacity).coerceIn(0, 100),
        o.optBoolean("countdown", base.countdown), o.optBoolean("pictures", base.pictures),
        o.optBoolean("compact", base.compact), o.optBoolean("game", base.game),
    )
}

class WidgetStore(context: Context) {
    private val prefs = context.getSharedPreferences("widgets", Context.MODE_PRIVATE)
    fun load(id: Int, kind: Kind) = widgetSettings(prefs.getString("$id", null), kind)
    fun save(id: Int, s: WidgetSettings) = prefs.edit().putString("$id", s.toJson()).apply()
    fun remove(ids: IntArray) = prefs.edit().apply { ids.forEach { remove("$it") } }.apply()
}

/**
 * [end] diventa un conto alla rovescia, [value] un testo fisso al suo posto. [id] è la figura di gioco; senza, resta [icon].
 */
data class WidgetRow(
    val title: String, val detail: String = "", val end: Long? = null, val value: String = "",
    val id: Int? = null, val level: Int = 0, val slot: Slot? = null, val icon: Int = slot?.icon ?: R.drawable.ic_clock,
)

/** [pips] sono i costruttori: quanti al lavoro e quanti in tutto. */
data class WidgetContent(val title: String, val rows: List<WidgetRow>, val pips: Pair<Int, Int>? = null, val war: War? = null)

/** Dati letti una volta sola per tutti i widget. Il piano è lungo da calcolare: solo se un widget lo mostra. */
class WidgetData(
    val village: Village?, val online: OnlineState?, val now: Long, val names: (Int) -> String,
    val hasKey: Boolean = false, val leagues: Leagues? = null, plan: () -> List<Job>,
) {
    val jobs by lazy(plan)

    companion object {
        fun load(context: Context): WidgetData {
            val store = Store(context)
            val village = store.load()
            val online = OnlineStore(context)
            val now = now()
            return WidgetData(village, online.load(), now, Names(context)::get, online.key.isNotEmpty(), Leagues(context)) {
                val data = GameData.load(context)
                village?.let { plan(it, data, PlanStore(context).load(), now, uses = armyUses(store.armies, data.bases)) }.orEmpty()
            }
        }
    }
}

fun builderLine(total: Int, busy: Int) = when (val free = total - busy) {
    0 -> "Tutti i $total costruttori al lavoro"
    1 -> "1 costruttore libero su $total"
    else -> "$free costruttori liberi su $total"
}

fun WidgetData.content(kind: Kind, parts: Set<Part>): WidgetContent {
    if (kind == Kind.BATTLE) return battle(parts)
    val village = village ?: return WidgetContent("Clash Planner", listOf(WidgetRow("Importa il villaggio per iniziare", icon = R.drawable.ic_import)))
    val active = village.timers.filter { it.endsAt > now }
    val shown = active.filter { t -> parts.any { it.slot == t.slot } }
    val lanes = village.lanes(now).filter { it.slot == Slot.BUILDER }
    val busy = lanes.count { it.timer != null }
    return when (kind) {
        Kind.SUMMARY -> WidgetContent(builderLine(lanes.size, busy), summary(village, active, parts), busy to lanes.size)
        Kind.MOVES -> {
            val moves = jobs.filter { j -> parts.any { it.slot == j.slot } }
            WidgetContent("Prossime mosse", moves.take(MAX_ROWS).map { move(it) }.ifEmpty { listOf(WidgetRow("Niente da avviare", "Tutto al massimo per il municipio attuale", icon = R.drawable.ic_star)) })
        }
        // Nel quadrato una riga intera non entra: il livello va accanto al nome e sotto resta solo la data.
        Kind.NEXT -> WidgetContent("", listOf(shown.firstOrNull()?.let {
            timer(it).copy(title = if (it.slot == Slot.HELPER) names(it.id) else target(names(it.id), it.level + 1), detail = (if (it.helped) "circa " else "") + clock(it.endsAt))
        } ?: WidgetRow("Nessun lavoro in corso", builderLine(lanes.size, busy), slot = Slot.BUILDER)))
        else -> WidgetContent(
            if (shown.size == 1) "1 lavoro in corso" else "${shown.size} lavori in corso",
            shown.take(MAX_ROWS).map { timer(it) }.ifEmpty { listOf(WidgetRow("Nessun lavoro in corso", builderLine(lanes.size, busy), slot = Slot.BUILDER)) },
        )
    }
}

/** Più righe non entrano nemmeno a tutto schermo, e ogni figura occupa memoria del widget. */
const val MAX_ROWS = 14

private fun WidgetData.timer(t: Timer) = WidgetRow(
    names(t.id), if (t.slot == Slot.HELPER) "Pronto ${clock(t.endsAt)}" else "Liv. ${t.level + 1} · ${if (t.helped) "circa " else ""}${clock(t.endsAt)}",
    t.endsAt, id = t.id, level = t.level, slot = t.slot,
)

private fun WidgetData.move(j: Job, prefix: String = "") = WidgetRow(
    prefix + target(names(j.id), j.level), if (j.start > now) "${clock(j.start)} · ${price(j)}" else "${price(j)} · ${remaining(j.end - j.start)}",
    j.start.takeIf { it > now }, if (j.start > now) "" else "Adesso", j.id, j.level - 1, j.slot,
)

private fun WidgetData.summary(village: Village, active: List<Timer>, parts: Set<Part>) = Part.entries.filter { it in parts }.mapNotNull { part ->
    when (part) {
        Part.MOVE -> jobs.firstOrNull { it.slot == Slot.BUILDER }?.let { move(it, "Poi: ") }
        Part.WAR -> online?.war?.takeIf { it.end > now && (it.attacksLeft ?: 0) > 0 }?.let { attacks(it) }
        Part.PET -> if (village.sections["pets"].isNullOrEmpty()) null else active.firstOrNull { it.slot == Slot.PET }?.let { timer(it) } ?: WidgetRow("Casa degli animali libera", slot = Slot.PET)
        else -> active.firstOrNull { it.slot == part.slot }?.let { timer(it) }
            ?: WidgetRow(if (part == Part.LAB) "Laboratorio libero" else "Nessun costruttore al lavoro", slot = part.slot)
    }
}

/** Una riga su cosa resta da fare in guerra, con la scadenza che conta adesso. */
private fun WidgetData.attacks(war: War): WidgetRow {
    val icon = R.drawable.ic_war
    val left = war.attacksLeft
    return when {
        war.end <= now -> WidgetRow("Guerra finita", "In attesa di aggiornamento", icon = icon)
        war.start > now -> WidgetRow("Guerra in preparazione", "Attacchi dal ${clock(war.start)}", war.start, icon = icon)
        left == null -> WidgetRow("Non partecipi a questa guerra", "Finisce ${clock(war.end)}", war.end, icon = icon)
        left == 0 -> WidgetRow("Attacchi fatti", "Finisce ${clock(war.end)}", war.end, icon = icon)
        else -> WidgetRow(if (left == 1) "1 attacco in guerra" else "$left attacchi in guerra", "Entro ${clock(war.end)}", war.end, icon = icon)
    }
}

private fun WidgetData.battle(parts: Set<Part>): WidgetContent {
    if (!hasKey) return WidgetContent("Battaglie", listOf(WidgetRow("Serve la chiave API", "Aggiungila nella scheda Battaglie", icon = R.drawable.ic_war)))
    val war = online?.war?.takeIf { Part.WAR in parts }
    val ranked = online?.ranked?.takeIf { Part.RANKED in parts && it.rank != null && it.season + WEEK > now }
    val rows = listOfNotNull(war?.let { attacks(it) }, ranked?.let { r ->
        val total = leagues?.attacks(r.leagueId) ?: 0
        WidgetRow("${r.rank}º posto · ${r.trophies} trofei", leagues?.let { r.zone(it)?.distances() }.orEmpty(), value = if (total > 0) "${r.attacks ?: 0}/$total" else "", id = r.leagueId, icon = R.drawable.ic_trophy)
    })
    val title = when { war == null -> "Battaglie"; war.league -> "Lega: ${war.opponent}"; else -> "Contro ${war.opponent}" }
    return WidgetContent(title, rows.ifEmpty { listOf(WidgetRow("Nessuna battaglia in corso", icon = R.drawable.ic_war)) }, war = war?.takeIf { it.start <= now })
}
