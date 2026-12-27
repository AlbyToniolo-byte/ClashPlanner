package it.alby.clashplanner

import android.content.Context
import android.util.AtomicFile
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Base64
import java.util.zip.Deflater
import java.util.zip.Inflater
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot

/** Lato della griglia del villaggio, in caselle. */
const val GRID = 44

/** [x] e [y] sono la casella in alto a sinistra. [mode] è la direzione per chi spara a cono, altrimenti 1 indica la seconda modalità. */
data class Piece(val id: Int, val x: Int, val y: Int, val mode: Int = 0)
data class Note(val x: Int, val y: Int, val text: String)

/** Ogni tratto di [strokes] alterna x e y in decimi di casella. */
data class Layout(val townHall: Int, val pieces: List<Piece> = emptyList(), val notes: List<Note> = emptyList(), val strokes: List<List<Int>> = emptyList())

/** [aim]: 1 aria, 2 terra, 3 entrambe. Distanze in caselle. */
data class Shot(val range: Float, val min: Float, val dps: Int, val aim: Int)

/** [uses] sono gli edifici fusi per costruire questo: ogni copia ne toglie altrettanti dal totale. */
class Blueprint(val size: Int, val hit: Int, val group: String, val counts: List<Int>, private val rows: List<List<Int>>, private val aim: Int, private val alt: Int, val trigger: Float, val cone: Int, val step: Int, val uses: Map<Int, Int>) {
    val modes get() = if (step > 0) 360 / step else if (alt > 0) 2 else 1
    fun shot(townHall: Int, mode: Int): Shot? {
        val row = rows.lastOrNull { it[0] <= townHall } ?: return null
        val from = if (step == 0 && mode == 1 && row.size > 4) 4 else 1
        return Shot(row[from] / 100f, row[from + 1] / 100f, row[from + 2], if (from == 4) alt else aim)
    }
}

/** Portata di una truppa o raggio di un incantesimo, in caselle. */
data class Reach(val id: Int, val range: Float, val air: Boolean, val spell: Boolean)

class BaseData(json: String) {
    val pieces: Map<Int, Blueprint>
    val reach: List<Reach>
    val townHalls = 2..19

    init {
        fun JSONArray.ints() = List(length()) { getInt(it) }
        fun JSONArray.rows() = List(length()) { getJSONArray(it).ints() }
        val root = JSONObject(json)
        val all = root.getJSONObject("pieces")
        pieces = all.keys().asSequence().associate { id ->
            val o = all.getJSONObject(id)
            val uses = o.optJSONObject("uses")
            id.toInt() to Blueprint(
                o.getInt("size"), o.optInt("hit"), o.getString("group"), o.getJSONArray("counts").ints(), o.optJSONArray("rows")?.rows().orEmpty(),
                o.optInt("aim"), o.optInt("alt"), o.optInt("trigger") / 100f, o.optInt("cone"), o.optInt("step"),
                uses?.keys()?.asSequence()?.associate { it.toInt() to uses.getInt(it) }.orEmpty(),
            )
        }
        reach = root.getJSONArray("reach").rows().map { Reach(it[0], it[1] / 100f, it[2] == 1, false) } +
            root.getJSONArray("radius").rows().map { Reach(it[0], it[1] / 100f, air = false, spell = true) }
    }

    operator fun get(id: Int) = pieces.getValue(id)

    /** Quanti se ne possono avere, tolti quelli già fusi in altri edifici della base. */
    fun total(layout: Layout, id: Int) = total(layout.townHall, layout.pieces.groupingBy { it.id }.eachCount(), id)
    private fun total(townHall: Int, placed: Map<Int, Int>, id: Int) = this[id].counts[townHall - 1] - pieces.entries.sumOf { (m, b) -> (b.uses[id] ?: 0) * (placed[m] ?: 0) }

    internal fun canAdd(townHall: Int, placed: Map<Int, Int>, id: Int) =
        total(townHall, placed, id) > (placed[id] ?: 0) && this[id].uses.all { (part, n) -> total(townHall, placed, part) - (placed[part] ?: 0) >= n }

    fun canAdd(layout: Layout, id: Int) = canAdd(layout.townHall, layout.pieces.groupingBy { it.id }.eachCount(), id)

    /** Tiene solo ciò che entra nella griglia, non si sovrappone e rientra nelle quantità: serve cambiando municipio e leggendo codici altrui. */
    fun clean(layout: Layout): Layout {
        val taken = BooleanArray(GRID * GRID)
        val placed = mutableMapOf<Int, Int>()
        // Gli edifici fusi passano per primi, perché riducono la quantità degli altri.
        val kept = layout.pieces.filter { it.id in pieces }.sortedBy { this[it.id].uses.isEmpty() }.filter { p ->
            val ok = p.mode in 0 until this[p.id].modes && inside(p) && tiles(p).none { taken[it] } && canAdd(layout.townHall, placed, p.id)
            if (ok) { tiles(p).forEach { taken[it] = true }; placed.merge(p.id, 1, Int::plus) }
            ok
        }.toSet()
        return layout.copy(pieces = layout.pieces.filter { it in kept }.distinct())
    }

    fun inside(p: Piece) = p.x >= 0 && p.y >= 0 && p.x + this[p.id].size <= GRID && p.y + this[p.id].size <= GRID
    fun tiles(p: Piece): List<Int> = this[p.id].size.let { s -> List(s * s) { (p.y + it / s) * GRID + p.x + it % s } }

    /** Vero se tutti i [new] entrano nella base senza toccarsi tra loro. */
    fun fits(layout: Layout, new: List<Piece>): Boolean {
        if (!new.all(::inside)) return false
        val taken = BooleanArray(GRID * GRID)
        for (p in layout.pieces) for (t in tiles(p)) taken[t] = true
        return new.all { p -> tiles(p).all { t -> !taken[t].also { taken[t] = true } } }
    }

    fun at(pieces: List<Piece>, x: Int, y: Int) = pieces.lastOrNull { x in it.x until it.x + this[it.id].size && y in it.y until it.y + this[it.id].size }

    companion object {
        fun load(context: Context) = BaseData(context.assets.open("base.json").bufferedReader().use { it.readText() })
    }
}

/** Direzione in caselle verso cui guarda una difesa orientabile, come Volanò e Sputafuoco; null per le altre. */
fun BaseData.facing(p: Piece): Pair<Float, Float>? {
    val step = this[p.id].step
    if (step == 0) return null
    val angle = Math.toRadians(p.mode * step.toDouble())
    return kotlin.math.cos(angle).toFloat() to kotlin.math.sin(angle).toFloat()
}

/** Nascosto a chi attacca: trappole e Tesla. */
fun BaseData.hidden(id: Int) = this[id].group == "trap" || id == 1000019

enum class Turn { RIGHT, FLIP_X, FLIP_Y }

/** Ruota o specchia il gruppo nel suo riquadro; con [whole] nell'intera griglia. */
fun BaseData.turn(group: List<Piece>, turn: Turn, whole: Boolean = false): List<Piece> {
    if (group.isEmpty()) return group
    val x0 = if (whole) 0 else group.minOf { it.x }
    val y0 = if (whole) 0 else group.minOf { it.y }
    val w = if (whole) GRID else group.maxOf { it.x + this[it.id].size } - x0
    val h = if (whole) GRID else group.maxOf { it.y + this[it.id].size } - y0
    return group.map { p ->
        val b = this[p.id]
        val n = if (b.step > 0) b.modes else 0
        fun aim(d: Int) = if (n == 0) p.mode else Math.floorMod(d, n)
        when (turn) {
            Turn.RIGHT -> Piece(p.id, x0 + h - (p.y - y0) - b.size, y0 + p.x - x0, aim(p.mode + n / 4))
            Turn.FLIP_X -> Piece(p.id, x0 + w - (p.x - x0) - b.size, p.y, aim(n / 2 - p.mode))
            Turn.FLIP_Y -> Piece(p.id, p.x, y0 + h - (p.y - y0) - b.size, aim(-p.mode))
        }
    }
}

/** La fila di muri più lunga, in orizzontale o in verticale, che passa da [wall]. */
fun wallLine(pieces: List<Piece>, wall: Piece): List<Piece> {
    val walls = pieces.filter { it.id == WALL }.associateBy { it.x to it.y }
    fun run(dx: Int, dy: Int) = listOf(-1, 1).flatMap { s -> generateSequence(1) { it + 1 }.map { walls[wall.x + dx * s * it to wall.y + dy * s * it] }.takeWhile { it != null }.filterNotNull() } + wall
    return maxOf(run(1, 0), run(0, 1), compareBy { it.size })
}

/** Caselle libere attorno al gruppo, da riempire di muri. */
fun BaseData.ring(layout: Layout, group: Collection<Piece>): List<Piece> {
    val inner = group.flatMap(::tiles).toSet()
    val taken = layout.pieces.flatMap(::tiles).toSet()
    return inner.flatMap { t -> (-1..1).flatMap { dy -> (-1..1).map { dx -> t % GRID + dx to t / GRID + dy } } }.distinct()
        .filter { (x, y) -> x in 0 until GRID && y in 0 until GRID && y * GRID + x !in taken }.map { (x, y) -> Piece(WALL, x, y) }
}

/** Distanza di un punto dalla parte colpibile di un edificio: attorno resta un bordo su cui si cammina. */
fun BaseData.distance(p: Piece, x: Float, y: Float): Float {
    val b = this[p.id]
    val edge = (b.size - b.hit) / 2f
    fun out(v: Float, from: Int) = maxOf(from + edge - v, v - (from + b.size - edge), 0f)
    return hypot(out(x, p.x), out(y, p.y))
}

/** Se la difesa [p] può sparare a un'unità in quel punto. */
fun BaseData.covers(townHall: Int, p: Piece, x: Float, y: Float, air: Boolean): Boolean {
    val b = this[p.id]
    val shot = b.shot(townHall, p.mode) ?: return false
    if (shot.aim and (if (air) 1 else 2) == 0) return false
    val dx = x - p.x - b.size / 2f
    val dy = y - p.y - b.size / 2f
    if (hypot(dx, dy) !in shot.min..shot.range) return false
    if (b.cone == 0) return true
    val off = Math.toDegrees(atan2(dy, dx).toDouble()) - p.mode * b.step
    return abs(Math.IEEEremainder(off, 360.0)) <= b.cone / 2.0
}

/** Danno al secondo che arriva al centro di ogni casella se tutte le difese a portata sparano lì. */
fun BaseData.heat(layout: Layout, air: Boolean): IntArray {
    val armed = layout.pieces.mapNotNull { p -> this[p.id].shot(layout.townHall, p.mode)?.takeIf { it.dps > 0 }?.let { p to it.dps } }
    return IntArray(GRID * GRID) { t -> armed.sumOf { (p, dps) -> if (covers(layout.townHall, p, t % GRID + 0.5f, t / GRID + 0.5f, air)) dps else 0 } }
}

/** Prefisso che distingue un codice base da qualsiasi altro testo copiato. */
private const val CODE = "CPBASE1."
private const val MAX_JSON = 200_000

fun Layout.toJson(): JSONObject = JSONObject().put("th", townHall)
    .put("p", JSONObject().also { o -> for ((id, same) in pieces.groupBy { it.id }) o.put("$id", JSONArray(same.flatMap { listOf(it.x, it.y, it.mode) })) })
    .put("n", JSONArray().also { a -> for (n in notes) a.put(JSONArray().put(n.x).put(n.y).put(n.text)) })
    .put("s", JSONArray().also { a -> for (s in strokes) a.put(JSONArray(s)) })

const val MAX_NOTE = 120
const val MAX_NOTES = 50
const val MAX_POINTS = 20_000

fun BaseData.layout(o: JSONObject): Layout {
    fun JSONArray.ints() = List(length()) { getInt(it) }
    val all = o.getJSONObject("p")
    val pieces = all.keys().asSequence().flatMap { id -> all.getJSONArray(id).ints().chunked(3).map { (x, y, mode) -> Piece(id.toInt(), x, y, mode) } }.toList()
    val notes = o.optJSONArray("n")?.let { a -> List(minOf(a.length(), MAX_NOTES)) { a.getJSONArray(it).run { Note(getInt(0).coerceIn(0, GRID - 1), getInt(1).coerceIn(0, GRID - 1), getString(2).take(MAX_NOTE)) } } }
    val strokes = o.optJSONArray("s")?.let { a -> List(a.length()) { a.getJSONArray(it).ints().let { s -> s.take(s.size / 2 * 2) }.map { v -> v.coerceIn(0, GRID * 10) } } }
    var points = 0
    return clean(Layout(o.getInt("th").coerceIn(townHalls), pieces, notes.orEmpty(), strokes.orEmpty().takeWhile { points += it.size; points <= MAX_POINTS }))
}

/** Testo da inviare: chi ha l'app lo incolla e ritrova la base. */
fun Layout.toCode(): String {
    val deflater = Deflater(Deflater.BEST_COMPRESSION).apply { setInput(toJson().toString().toByteArray()); finish() }
    val out = ByteArrayOutputStream()
    val buffer = ByteArray(4096)
    while (!deflater.finished()) out.write(buffer, 0, deflater.deflate(buffer))
    deflater.end()
    return CODE + Base64.getUrlEncoder().withoutPadding().encodeToString(out.toByteArray())
}

/** Null se nel testo non c'è un codice leggibile. Arriva da altri: si limita quanto può espandersi. */
fun BaseData.readCode(text: String): Layout? = runCatching {
    val code = Regex(Regex.escape(CODE) + "([A-Za-z0-9_-]+)").find(text)!!.groupValues[1]
    val inflater = Inflater().apply { setInput(Base64.getUrlDecoder().decode(code)) }
    val bytes = ByteArray(MAX_JSON)
    var size = 0
    while (!inflater.finished()) {
        val n = inflater.inflate(bytes, size, bytes.size - size)
        require(n > 0 || inflater.finished())
        size += n
    }
    inflater.end()
    layout(JSONObject(String(bytes, 0, size)))
}.getOrNull()

data class Version(val at: Long, val layout: Layout)
data class SavedBase(val id: Long, val name: String, val layout: Layout, val versions: List<Version> = emptyList())

fun List<SavedBase>.toJson() = JSONArray().also { a ->
    for (b in this) a.put(JSONObject().put("id", b.id).put("name", b.name).put("layout", b.layout.toJson())
        .put("versions", JSONArray().also { v -> for (x in b.versions) v.put(JSONObject().put("at", x.at).put("layout", x.layout.toJson())) }))
}.toString()

fun BaseData.savedBases(json: String): List<SavedBase> = JSONArray(json).let { a ->
    List(a.length()) { i ->
        val o = a.getJSONObject(i)
        val versions = o.getJSONArray("versions")
        SavedBase(o.getLong("id"), o.getString("name"), layout(o.getJSONObject("layout")), List(versions.length()) { versions.getJSONObject(it).run { Version(getLong("at"), layout(getJSONObject("layout"))) } })
    }
}

class BaseStore(context: Context, private val data: BaseData) {
    private val path = File(context.filesDir, "bases.json")
    private val file = AtomicFile(path)

    /** Un file illeggibile si mette da parte: il prossimo salvataggio non deve cancellarlo. */
    fun load(): List<SavedBase> {
        val text = runCatching { file.readFully().decodeToString() }.getOrNull() ?: return emptyList()
        return runCatching { data.savedBases(text) }.getOrElse { path.renameTo(File(path.path + ".illeggibile")); emptyList() }
    }

    fun save(bases: List<SavedBase>) {
        val out = file.startWrite()
        try {
            out.write(bases.toJson().toByteArray())
            file.finishWrite(out)
        } catch (e: Exception) {
            file.failWrite(out)
            throw e
        }
    }
}
