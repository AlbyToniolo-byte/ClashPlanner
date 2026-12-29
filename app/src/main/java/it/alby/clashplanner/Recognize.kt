package it.alby.clashplanner

import java.util.concurrent.atomic.AtomicInteger
import java.util.stream.IntStream
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** Immagine ARGB senza classi Android: così il riconoscimento si prova anche sul PC. */
class Raster(val width: Int, val height: Int, val argb: IntArray)

/** Figura di un edificio. [townHall] è il primo municipio che consente quel livello. [anchor] serve solo agli aspetti in più, vedi [POSES]. [image] la legge al momento: tenerle tutte aperte occuperebbe oltre 100 MB. */
class Sprite(val id: Int, val level: Int, val townHall: Int, val anchor: Pair<Float, Float>? = null, val image: () -> Raster?)

/** Base letta da uno screenshot. [doubtful] sono i pezzi da ricontrollare; [tile] è la larghezza di una casella e [x], [y] il vertice in alto della griglia, in pixel dello screenshot. */
class Reading(val layout: Layout, val doubtful: Set<Piece>, val tile: Float, val x: Float, val y: Float)

/** Pixel per casella nelle icone: è la stessa per tutte, quindi basta provarle a una scala sola. */
private const val ICON_TILE = 56.3f
private const val HALF = 12 // pixel per casella nella ricerca veloce
private const val FULL = 24 // pixel per casella nella verifica
private const val SPAN = 72 // caselle esaminate: più della griglia, perché all'inizio non si sa dove cominci
private const val FLOOR = 0.35f // contrasto minimo preteso dallo screenshot: sul prato uniforme ogni figura somiglierebbe a tutto
private const val SURE = 0.6f
private const val WEAK = 0.38f
private const val CLEAR = 0.7f // somiglianza che vale anche un po' lontano dalla posizione attesa

/**
 * Dove cade il piede dell'edificio rispetto al riquadro della figura, in mezze caselle: scarto in orizzontale dal centro e in verticale
 * dal fondo. Misurate su schermate del gioco, contro il bordo luminoso che appare attorno agli edifici.
 */
internal val ANCHORS = mapOf(
    1000000 to (0.12f to -1f), 1000001 to (0.12f to -0.62f), 1000002 to (0.12f to -1.44f), 1000003 to (0.12f to -0.67f), 1000004 to (0.12f to -0.95f),
    1000005 to (0.12f to -0.89f), 1000006 to (-0.05f to -1.17f), 1000007 to (0f to -0.78f), 1000008 to (-0.19f to -0.79f), 1000009 to (0.06f to -1.56f), 1000011 to (0.17f to -1.2f), 1000012 to (0.35f to -1.55f),
    1000013 to (0.14f to -1.1f), 1000014 to (0.12f to -0.5f), 1000015 to (0.2f to -0.66f), 1000019 to (0.12f to -0.67f), 1000020 to (0.12f to -0.56f),
    1000021 to (0.12f to -0.78f), 1000023 to (0.3f to -0.56f), 1000024 to (0.12f to -1f), 1000026 to (-0.13f to -0.78f), 1000027 to (-0.13f to -0.67f),
    1000028 to (0.12f to -0.5f), 1000029 to (0.12f to -1.1f), 1000032 to (0.12f to -1.56f), 1000059 to (-0.62f to -1.22f), 1000064 to (0.29f to -0.56f), 1000067 to (-0.11f to -1.05f),
    1000068 to (0f to -1.44f), 1000070 to (-0.45f to -1f), 1000071 to (0.46f to -1.44f), 1000072 to (0.12f to -0.11f), 1000077 to (0.12f to -0.33f),
    1000079 to (0.12f to -1f), 1000084 to (0.12f to -0.67f), 1000085 to (0.17f to -1f), 1000086 to (0.12f to -0.89f), 1000089 to (0.12f to -0.67f),
    1000093 to (0.12f to -1.44f), 1000102 to (0.12f to -0.67f), 1000105 to (0.12f to -0.67f), 1000106 to (0.12f to -0.33f), 1000107 to (-0.13f to -1f),
    12000002 to (0.17f to -0.89f), 12000005 to (0.25f to -0.22f), 12000006 to (0.17f to 0f), 12000016 to (0.21f to -0.22f), 12000020 to (0.08f to -0.56f),
)
private val ANCHOR = 0.12f to -0.8f

/**
 * Aspetti che gli edifici hanno nel villaggio e non nella loro figura, con l'ancora. Sono in assets/poses: l'Assembladifese con le difese di
 * stagione (torta, candela, cacciatore di eroi), la Torre del rancore a riposo, chiusa, socchiusa o col solo tetto che spunta dietro un
 * altro edificio, e i vessilli di cinque eroi.
 */
internal val POSES = mapOf(
    "1000097-1" to (0.21f to 0.02f), "1000097-2" to (0.27f to -2.21f), "1000097-3" to (-0.7f to -1f), "1000097-4" to (-0.66f to -1f), "1000097-5" to (-0.59f to -0.83f), "1000097-6" to (-0.59f to -0.55f),
    "1000097-7" to ANCHOR, "1000097-8" to ANCHOR, "1000097-9" to ANCHOR, "1000097-10" to ANCHOR,
    "1000086-1" to (0.11f to -1.64f), "1000086-2" to (0.27f to -1.35f), "1000086-3" to (0.12f to -4.54f),
    "1000900-1" to (0.05f to -0.88f), "1000900-2" to (0.16f to -1.07f), "1000900-3" to (-0.05f to -0.88f), "1000900-4" to (0.02f to -1.02f), "1000900-5" to (0.04f to -1.12f),
)

/** Edifici presenti in ogni villaggio e ben riconoscibili: bastano loro per trovare la griglia. */
private val LANDMARKS = setOf(1000002, 1000003, 1000004, 1000005, 1000012)

/** Edifici che cambiano forma da un livello all'altro: la loro ancora è una media, con più margine. */
private val UNEVEN = setOf(TOWN_HALL, 1000015)

/** Edifici che nel gioco guardano a sinistra o a destra, mentre la figura ne mostra una sola. */
private val TURNING = setOf(1000008, 1000013, 1000021, 1000023, 1000067, 1000085, 1000089)

/** Difese che nel villaggio puntano in qualsiasi direzione: il disegno non coincide con la figura, i colori sì. Cannoni e Sputafuoco non ci sono: i loro grigi somigliano a qualunque pavimento scuro. */
private val SPINNING = setOf(1000013, 1000021, 1000067, 1000079, 1000085, 1000086, 1000108)
private const val TINT = 0.605f // sulle schermate provate, sotto questo valore cominciano gli errori
private const val ELIXIR = 1000003
private const val GOLD = 1000005

private fun Raster.map(pixel: (Int, Int) -> Int) = Raster(width, height, IntArray(width * height) { pixel(it % width, it / width) })
private fun Raster.mirrored() = map { x, y -> argb[y * width + width - 1 - x] }

/** Le figure dei depositi sono piene fino all'orlo: senza elisir e monete resta la struttura, che si vede anche quando sono vuoti. */
private fun Raster.drained(id: Int) = map { x, y ->
    val p = argb[y * width + x]
    val r = p shr 16 and 255; val g = p shr 8 and 255; val b = p and 255
    val content = if (id == ELIXIR) r > g + 50 && b > g + 50 else y < height * 0.5f && r > b + 60 && g > b + 25
    if (content) 0 else p
}

/** Il castello del clan senza la parte che nel gioco sta sotto lo stemma e il nome del clan. */
private fun Raster.uncrested() = map { x, y -> if (y in height * 20 / 100..height * 65 / 100 && (x in width / 4..width * 3 / 4 || y > height * 52 / 100)) 0 else argb[y * width + x] }

/** Colori da 0 a 1, un vettore per canale. */
private class Pixels(val width: Int, val height: Int) {
    val r = FloatArray(width * height)
    val g = FloatArray(width * height)
    val b = FloatArray(width * height)
}

/** Punti opachi di una figura già rimpicciolita, con i colori tolti della media. */
private class Template(val width: Int, val height: Int, val x: IntArray, val y: IntArray, val r: FloatArray, val g: FloatArray, val b: FloatArray, val mean: FloatArray, val power: Float)

private fun parallel(n: Int, run: (Int) -> Unit) = IntStream.range(0, n).parallel().forEach(run)
private inline fun <T> Iterable<T>.sumFloat(of: (T) -> Float): Float { var s = 0f; for (v in this) s += of(v); return s }

/** Ritaglia i bordi trasparenti e rimpicciolisce a [tile] pixel per casella facendo la media dei pixel coperti; tiene un punto ogni [step]. */
private fun template(image: Raster, tile: Int, step: Int): Template? {
    var x0 = image.width
    var y0 = image.height
    var x1 = -1
    var y1 = -1
    for (y in 0 until image.height) for (x in 0 until image.width) if (image.argb[y * image.width + x] ushr 24 > 128) {
        x0 = minOf(x0, x); x1 = maxOf(x1, x); y0 = minOf(y0, y); y1 = maxOf(y1, y)
    }
    if (x1 < 0) return null
    val scale = ICON_TILE / tile
    val w = ((x1 - x0 + 1) / scale).roundToInt().coerceAtLeast(2)
    val h = ((y1 - y0 + 1) / scale).roundToInt().coerceAtLeast(2)
    val xs = ArrayList<Int>()
    val ys = ArrayList<Int>()
    val colors = ArrayList<FloatArray>()
    for (y in 0 until h) for (x in 0 until w) {
        if ((x + y * 2) % step != 0) continue
        var a = 0f; var r = 0f; var g = 0f; var b = 0f; var n = 0
        for (sy in (y0 + y * scale).toInt()..minOf(y1, (y0 + (y + 1) * scale).toInt())) for (sx in (x0 + x * scale).toInt()..minOf(x1, (x0 + (x + 1) * scale).toInt())) {
            val p = image.argb[sy * image.width + sx]
            val k = (p ushr 24) / 255f
            a += k; r += k * (p shr 16 and 255); g += k * (p shr 8 and 255); b += k * (p and 255); n++
        }
        if (n > 0 && a / n > 0.6f) { xs += x; ys += y; colors += floatArrayOf(r / a / 255, g / a / 255, b / a / 255) }
    }
    if (colors.size < 12) return null
    val mean = FloatArray(3) { c -> colors.sumFloat { it[c] } / colors.size }
    val z = List(3) { c -> FloatArray(colors.size) { colors[it][c] - mean[c] } }
    return Template(w, h, xs.toIntArray(), ys.toIntArray(), z[0], z[1], z[2], mean, z.sumFloat { v -> v.asIterable().sumFloat { it * it } })
}

/** Somiglianza tra la figura e lo screenshot in quel punto: 1 se uguali. Contano sia il disegno sia i colori. */
private fun Pixels.match(t: Template, x: Int, y: Int): Float {
    if (x < 0 || y < 0 || x + t.width > width || y + t.height > height) return -1f
    var sr = 0f; var sg = 0f; var sb = 0f; var square = 0f; var dot = 0f
    for (i in t.x.indices) {
        val p = (y + t.y[i]) * width + x + t.x[i]
        val pr = r[p]; val pg = g[p]; val pb = b[p]
        sr += pr; sg += pg; sb += pb
        square += pr * pr + pg * pg + pb * pb
        dot += pr * t.r[i] + pg * t.g[i] + pb * t.b[i]
    }
    val n = t.x.size
    val power = square - (sr * sr + sg * sg + sb * sb) / n
    val dr = sr / n - t.mean[0]; val dg = sg / n - t.mean[1]; val db = sb / n - t.mean[2]
    return dot / sqrt(maxOf(power, FLOOR * t.power) * t.power) - 0.6f * sqrt(dr * dr + dg * dg + db * db)
}

/**
 * Colori di una figura, divisa in quattro fasce dall'alto in basso: una difesa che gira resta dello stesso colore alla stessa altezza.
 * Contano solo i punti coperti anche dalla figura specchiata, perché il contorno cambia con la direzione.
 */
private class Tint(t: Template) {
    val width = t.width
    val height = t.height
    private val solid = BooleanArray(width * height).also { for (i in t.x.indices) it[t.y[i] * width + t.x[i]] = true }
    private val bands = t.x.indices.groupBy { t.y[it] * 4 / height }.values.mapNotNull { all ->
        val both = all.filter { solid[t.y[it] * width + width - 1 - t.x[it]] }
        if (both.size < 9) return@mapNotNull null
        val colors = histogram(all.size) { i, c -> all[i].let { (if (c == 0) t.r else if (c == 1) t.g else t.b)[it] + t.mean[c] } }
        Triple(IntArray(both.size) { t.x[both[it]] }, IntArray(both.size) { t.y[both[it]] }, colors)
    }

    fun match(p: Pixels, x: Int, y: Int): Float {
        if (x < 0 || y < 0 || x + width > p.width || y + height > p.height || bands.isEmpty()) return -1f
        return bands.sumFloat { (xs, ys, colors) ->
            val here = histogram(xs.size) { i, c -> (if (c == 0) p.r else if (c == 1) p.g else p.b)[(y + ys[i]) * p.width + x + xs[i]] }
            var s = 0f
            for (i in here.indices) s += minOf(here[i], colors[i])
            s
        } / bands.size
    }

    /** Colori in 512 classi. Ogni punto si divide tra le classi vicine, così una luce appena diversa non cambia tutto. */
    private inline fun histogram(n: Int, color: (Int, Int) -> Float): FloatArray {
        val out = FloatArray(512)
        for (i in 0 until n) {
            val r = (color(i, 0) * 8 - 0.5f).coerceIn(0f, 6.999f); val g = (color(i, 1) * 8 - 0.5f).coerceIn(0f, 6.999f); val b = (color(i, 2) * 8 - 0.5f).coerceIn(0f, 6.999f)
            val at = r.toInt() * 64 + g.toInt() * 8 + b.toInt()
            val fr = r - r.toInt(); val fg = g - g.toInt(); val fb = b - b.toInt()
            for (k in 0..7) out[at + (k shr 2) * 64 + (k shr 1 and 1) * 8 + (k and 1)] += (if (k and 4 != 0) fr else 1 - fr) * (if (k and 2 != 0) fg else 1 - fg) * (if (k and 1 != 0) fb else 1 - fb) / n
        }
        return out
    }
}

/** Ridisegna [image] in modo che [tile] pixel diventino [unit] e che il punto ([x0], [y0]) cada nell'angolo, con la media dei pixel coperti. */
private fun resample(image: Raster, tile: Float, unit: Int, x0: Float, y0: Float, w: Int, h: Int): Pixels {
    val k = tile / unit
    val out = Pixels(w, h)
    val taps = maxOf(1, (k * 1.5f).roundToInt())
    parallel(h) { y ->
        for (x in 0 until w) {
            var r = 0f; var g = 0f; var b = 0f; var n = 0
            for (j in 0 until taps) for (i in 0 until taps) {
                val fx = x0 + (x + (i + 0.5f) / taps) * k - 0.5f
                val fy = y0 + (y + (j + 0.5f) / taps) * k - 0.5f
                val ix = fx.toInt(); val iy = fy.toInt()
                if (fx < 0 || fy < 0 || ix + 1 >= image.width || iy + 1 >= image.height) continue
                val at = iy * image.width + ix
                val ax = fx - ix; val ay = fy - iy
                val k00 = (1 - ax) * (1 - ay); val k10 = ax * (1 - ay); val k01 = (1 - ax) * ay; val k11 = ax * ay
                val p = image.argb[at]; val q = image.argb[at + 1]; val s = image.argb[at + image.width]; val t = image.argb[at + image.width + 1]
                r += k00 * (p shr 16 and 255) + k10 * (q shr 16 and 255) + k01 * (s shr 16 and 255) + k11 * (t shr 16 and 255)
                g += k00 * (p shr 8 and 255) + k10 * (q shr 8 and 255) + k01 * (s shr 8 and 255) + k11 * (t shr 8 and 255)
                b += k00 * (p and 255) + k10 * (q and 255) + k01 * (s and 255) + k11 * (t and 255)
                n++
            }
            if (n > 0) { val at = y * w + x; out.r[at] = r / n / 255; out.g[at] = g / n / 255; out.b[at] = b / n / 255 }
        }
    }
    return out
}

/** Media mobile su un quadrato di lato 2[k]+1. */
private fun blur(a: FloatArray, w: Int, h: Int, k: Int): FloatArray {
    val mid = FloatArray(w * h)
    val out = FloatArray(w * h)
    parallel(h) { y ->
        var sum = 0f
        for (x in -k..k) sum += a[y * w + x.coerceIn(0, w - 1)]
        for (x in 0 until w) { mid[y * w + x] = sum / (2 * k + 1); sum += a[y * w + minOf(x + k + 1, w - 1)] - a[y * w + maxOf(x - k, 0)] }
    }
    parallel(w) { x ->
        var sum = 0f
        for (y in -k..k) sum += mid[y.coerceIn(0, h - 1) * w + x]
        for (y in 0 until h) { out[y * w + x] = sum / (2 * k + 1); sum += mid[minOf(y + k + 1, h - 1) * w + x] - mid[maxOf(y - k, 0) * w + x] }
    }
    return out
}

/**
 * Larghezze di casella possibili. Muri, prato e file di edifici si ripetono a ogni casella lungo i due assi della
 * griglia: sommando i pixel lungo ciascun asse restano due segnali, e il loro periodo è la casella.
 */
private fun periods(image: Raster): List<Float> {
    val w = image.width
    val h = image.height
    val light = FloatArray(w * h) { image.argb[it].let { p -> ((p shr 16 and 255) + (p shr 8 and 255) + (p and 255)) / 3f } }
    val base = blur(light, w, h, 3)
    val edge = FloatArray(w * h) { light[it] - base[it] }
    val power = blur(FloatArray(w * h) { edge[it] * edge[it] }, w, h, 12)
    val rows = List(2) { FloatArray((w + h / 0.75f).toInt() + 2) }
    for (y in 0 until h) for (x in 0 until w) {
        // Solo la parte centrale: ai bordi ci sono pulsanti e scenario.
        val d = hypot((x - w / 2f) / 1.33f, y - h / 2f) / (h * 0.42f)
        if (d >= 1) continue
        val fade = cos(PI.toFloat() * d / 2)
        val v = (edge[y * w + x] / (sqrt(maxOf(power[y * w + x], 0f)) + 3)).coerceIn(-2f, 2f) * fade * fade
        rows[0][(x + y / 0.75f).toInt()] += v
        rows[1][(x + (h - y) / 0.75f).toInt()] += v
    }
    val from = 12f
    val step = 0.02f
    val n = 2400
    fun strength(harmonic: Int): FloatArray {
        val out = FloatArray(n)
        parallel(n) { i ->
            val f = 2 * PI * harmonic / (from + i * step)
            val cr = cos(f); val ci = sin(f)
            var all = 1.0
            for (row in rows) {
                // Rotazione ripetuta invece di seno e coseno per ogni punto: è lo stesso conto, molto più rapido.
                var ar = 1.0; var ai = 0.0; var re = 0.0; var im = 0.0
                for (v in row) { re += v * ar; im += v * ai; val t = ar * cr - ai * ci; ai = ar * ci + ai * cr; ar = t }
                all *= hypot(re, im)
            }
            out[i] = sqrt(all).toFloat()
        }
        val near = blur(out, n, 1, 75)
        return FloatArray(n) { out[it] / (near[it] + 1e-6f) }
    }
    val one = strength(1)
    val two = strength(2)
    val sum = FloatArray(n) { one[it] + two[it] }
    val peaks = List(8) {
        val i = sum.indices.maxBy { j -> sum[j] }
        for (j in maxOf(0, i - 30)..minOf(n - 1, i + 30)) sum[j] = 0f
        from + i * step
    }
    // Il picco più alto può essere mezza casella: si prova anche il doppio.
    return (peaks + peaks.take(3).map { it * 2 }).filter { it in 14f..70f }.fold(emptyList()) { out, p -> if (out.any { abs(it - p) < p * 0.012f }) out else out + p }
}

/** Passo e vertice della griglia, a meno di un numero intero di caselle. [trust] dice di quanto i voti concordi superano il caso. [centerX] e [centerY] dicono in quale casella sta il centro degli edifici. */
private class Lattice(val tile: Float, val x: Float, val y: Float, val trust: Float, val centerX: Float, val centerY: Float)

/** Cerca i punti di riferimento a una data scala: ognuno vota per la posizione della griglia. */
private fun lattice(image: Raster, tile: Float, marks: List<Pair<Sprite, Template>>, size: (Int) -> Int): Lattice? {
    class Vote(val score: Float, val x: Float, val y: Float, val size: Int)
    val k = tile / HALF
    val pixels = resample(image, tile, HALF, 0f, 0f, (image.width / k).toInt(), (image.height / k).toInt())
    val votes = arrayOfNulls<List<Vote>>(marks.size)
    parallel(marks.size) { i ->
        val (sprite, t) = marks[i]
        val best = ArrayList<Triple<Float, Int, Int>>()
        for (y in 0 until pixels.height - t.height step 2) for (x in 0 until pixels.width - t.width step 2) {
            if (pixels.match(t, x, y) < 0.42f) continue
            var top = Triple(-1f, 0, 0)
            for (dy in -1..1) for (dx in -1..1) pixels.match(t, x + dx, y + dy).let { if (it > top.first) top = Triple(it, x + dx, y + dy) }
            if (top.first < 0.58f) continue
            val near = best.indexOfFirst { abs(it.second - top.second) < 12 && abs(it.third - top.third) < 9 }
            if (near < 0) best += top else if (best[near].first < top.first) best[near] = top
        }
        val (ax, ay) = ANCHORS[sprite.id] ?: ANCHOR
        // Angolo basso del piede, in caselle: la parte intera dipende dalla base, quella decimale solo dalla griglia.
        votes[i] = best.map { (score, x, y) ->
            val px = (x + t.width / 2f) / (HALF / 2f) - ax
            val py = (y + t.height) / (HALF * 0.375f) - ay
            Vote(score, (px + py) / 2, (py - px) / 2, size(sprite.id))
        }
    }
    fun off(a: Float, b: Float) = (a - b).let { it - Math.round(it) }
    // Una base ha edifici di municipi vicini: ogni fascia vota da sola, altrimenti le figure dei livelli estranei aggiungono solo rumore.
    return marks.indices.groupBy { minOf(marks[it].first.townHall / 5, 2) }.values.mapNotNull { tier ->
        // Lo stesso edificio risponde a più livelli: conta una volta sola, col migliore.
        val all = tier.flatMap { votes[it].orEmpty() }.sortedByDescending { it.score }.fold(mutableListOf<Vote>()) { out, v -> if (out.none { abs(it.x - v.x) < 1.5f && abs(it.y - v.y) < 1.5f }) out += v; out }
        if (all.size < 3) return@mapNotNull null
        fun group(c: Vote) = all.filter { abs(off(it.x, c.x)) < 0.22f && abs(off(it.y, c.y)) < 0.22f }
        val center = all.maxBy { c -> group(c).sumFloat { it.score } }
        val group = group(center)
        val weight = group.sumFloat { it.score }
        val fx = center.x + group.sumFloat { off(it.x, center.x) * it.score } / weight
        val fy = center.y + group.sumFloat { off(it.y, center.y) * it.score } / weight
        val chance = 0.19f * all.size // parte dei voti che cadrebbe comunque in quel riquadro
        // Al centro la mediana e non gli estremi: un solo voto sbagliato in mezzo allo scenario li sposterebbe.
        fun middle(v: List<Float>) = v.sorted()[v.size / 2]
        Lattice(tile, (fx - fy) * tile / 2, (fx + fy) * tile * 0.375f, (weight - chance) / sqrt(chance + 0.5f), middle(group.map { it.x - it.size / 2f - fx }), middle(group.map { it.y - it.size / 2f - fy }))
    }.maxByOrNull { it.trust }
}

/** Legge una base da uno screenshot del villaggio. Null se non si trova la griglia. [progress] va da 0 a 1 e arriva da più thread: se lancia un'eccezione la lettura si ferma. */
fun BaseData.recognize(image: Raster, sprites: List<Sprite>, log: (String) -> Unit = {}, progress: (Float) -> Unit = {}): Reading? {
    class Hit(val score: Float, val sprite: Sprite, val x: Int, val y: Int)
    class Shape(val sprite: Sprite, val side: Int, val quick: Template, val half: Template, val full: Template)
    val mark = arrayOfNulls<Template>(sprites.size)
    val drawn = arrayOfNulls<List<Shape>>(sprites.size)
    parallel(sprites.size) { i ->
        val s = sprites[i]
        val picture = s.image() ?: return@parallel
        fun shape(image: Raster, side: Int = 1): Shape? {
            val half = template(image, HALF, 1) ?: return null
            return Shape(s, side, template(image, HALF, 5) ?: half, half, template(image, FULL, 2) ?: return null)
        }
        drawn[i] = listOfNotNull(shape(picture), if (s.id in TURNING) shape(picture.mirrored(), -1) else null, if (s.id == ELIXIR || s.id == GOLD) shape(picture.drained(s.id)) else null, if (s.id == CLAN_CASTLE) shape(picture.uncrested()) else null)
        if (s.id in LANDMARKS) mark[i] = template(picture, HALF, 3)
    }
    val shapes = drawn.flatMap { it.orEmpty() }
    fun size(id: Int) = this[id].size
    // Prima le caselle grandi: la ricerca costa quattro volte meno a ogni raddoppio.
    val scales = periods(image).sortedDescending()
    log("passi $scales")
    progress(0.1f)
    val marks = sprites.indices.mapNotNull { i -> mark[i]?.let { sprites[i] to it } }
    var best: Lattice? = null
    for ((i, scale) in scales.withIndex()) {
        val l = lattice(image, scale, marks, ::size)
        log("$scale fiducia ${l?.trust}")
        progress(0.1f + 0.4f * (i + 1) / scales.size)
        if (l != null && l.trust > (best?.trust ?: 0f)) best = l
        if ((best?.trust ?: 0f) > 4f) break // alle scale sbagliate non supera 2
    }
    val found = best ?: return null
    if (found.trust < 2f) return null

    // La griglia esaminata è più grande di quella vera e centrata sugli edifici; i vertici cadono su pixel interi.
    val ox = Math.round(found.centerX) - SPAN / 2
    val oy = Math.round(found.centerY) - SPAN / 2
    val left = SPAN / 2 + 2
    val top = 6
    fun grid(unit: Int) = resample(
        image, found.tile, unit, found.x + (ox - oy) * found.tile / 2 - left * found.tile, found.y + (ox + oy) * found.tile * 0.375f - top * found.tile * 0.75f,
        2 * left * unit, ((SPAN + top + 2) * unit * 0.75f).toInt(),
    )
    val small = grid(HALF)
    val large = grid(FULL)
    val hits = arrayOfNulls<List<Hit>>(shapes.size)
    val done = AtomicInteger()
    parallel(shapes.size) { i ->
        val s = shapes[i].sprite
        val a = shapes[i].quick; val b = shapes[i].half; val c = shapes[i].full
        if (s.id == WALL) return@parallel
        val n = size(s.id)
        val (dx, ay) = s.anchor ?: ANCHORS[s.id] ?: ANCHOR
        val ax = dx * shapes[i].side
        val slack = if (s.id in ANCHORS && s.id !in UNEVEN) 2 else 4
        // Il municipio c'è sempre ma spesso sta sotto insegne e decorazioni: di lui si tiene anche una somiglianza debole.
        val low = if (s.id == TOWN_HALL) 0.13f else 0f
        val list = ArrayList<Hit>()
        fun atX(unit: Int, x: Int, y: Int, t: Template) = ((left + (x - y + ax) / 2f) * unit - t.width / 2f).roundToInt()
        fun atY(unit: Int, x: Int, y: Int, t: Template) = ((top + (x + y + 2 * n + ay) / 2f) * unit * 0.75f - t.height).roundToInt()
        for (y in 0..SPAN - n) for (x in 0..SPAN - n) {
            val hx = atX(HALF, x, y, b); val hy = atY(HALF, x, y, b)
            // Prima pochi punti, poi tutti, poi a piena risoluzione: quasi ogni posizione si scarta al primo passo.
            var best = -1f
            for (dy in -4..4 step 2) best = maxOf(best, small.match(a, hx, hy + dy))
            if (best < 0.2f - low) continue
            best = -1f
            var far = -1f
            for (dy in -4..4) for (dx in -2..2) small.match(b, hx + dx, hy + dy).let { if (dy in -slack..slack && dx in -1..1) best = maxOf(best, it) else far = maxOf(far, it) }
            // L'ancora è misurata su un livello solo e gli altri possono scostarsene: più lontano si accetta soltanto una somiglianza netta.
            val wide = far > CLEAR && far > best
            if (best < 0.32f - low && !wide) continue
            val fx = atX(FULL, x, y, c); val fy = atY(FULL, x, y, c)
            best = -1f
            for (dy in 1 - slack * 2 until slack * 2) for (dx in -2..2) best = maxOf(best, large.match(c, fx + dx, fy + dy))
            if (wide) for (dy in -8..8) for (dx in -4..4) large.match(c, fx + dx, fy + dy).let { if (it > CLEAR) best = maxOf(best, it) }
            if (best > WEAK - low) list += Hit(best, s, x, y)
        }
        hits[i] = list
        progress(0.5f + 0.4f * done.incrementAndGet() / shapes.size)
    }
    progress(0.9f)
    val any = hits.flatMap { it.orEmpty() }.sortedByDescending { it.score }
    // Il livello lo dice l'insieme degli edifici riconosciuti con certezza: ognuno richiede un municipio minimo, e conta il terzo più alto perché
    // uno o due errori non bastino. Livelli diversi possono avere la stessa figura: vale il primo.
    val proofs = any.filter { it.score > 0.7f && it.sprite.id != TOWN_HALL && this[it.sprite.id].group != "trap" }.groupBy { Triple(it.sprite.id, it.x, it.y) }.values
        .map { same -> maxOf(same.filter { it.score > same[0].score - 0.02f }.minOf { it.sprite.townHall }, this[same[0].sprite.id].counts.indexOfFirst { it > 0 } + 1) }.sortedDescending()
    val proven = proofs.getOrNull(2) ?: proofs.lastOrNull()
    // La figura del municipio può solo confermarlo o alzarlo, per chi ha gli edifici indietro. Da sola inganna: quelle dei primi livelli somigliano a troppe cose.
    val seen = any.firstOrNull { it.sprite.id == TOWN_HALL && it.score > SURE && it.sprite.level >= (proven ?: 0) }?.sprite?.level
    val level = (seen ?: proven ?: townHalls.last).coerceIn(townHalls)
    val all = any.filter { it.sprite.townHall <= level && (it.sprite.id != TOWN_HALL || it.sprite.level == level) }
    log("municipio $level")

    // Ultimo aspetto che ogni edificio può avere: una figura molto più vecchia è semplice e somiglia a troppe cose.
    val newest = all.groupBy { it.sprite.id }.mapValues { (id, _) -> sprites.filter { it.id == id && it.townHall <= level }.maxOf { it.townHall } }
    fun old(h: Hit) = h.sprite.townHall < newest.getValue(h.sprite.id) - 5

    val taken = BooleanArray(SPAN * SPAN)
    val fence = BooleanArray(SPAN * SPAN)
    val count = HashMap<Int, Int>()
    val kept = ArrayList<Hit>()
    /** Assegna i pezzi dal più somigliante, senza sovrapporli e senza superare quelli che il municipio consente, tolti quelli usati nelle fusioni. */
    fun assign(xs: IntRange, ys: IntRange, from: List<Hit> = all, sure: Float = 2f, least: (Hit) -> Float) {
        for (h in from) {
            val b = this[h.sprite.id]
            if (h.score < least(h) || h.x !in xs || h.y !in ys || h.x + b.size - 1 !in xs || h.y + b.size - 1 !in ys || !canAdd(level, count, h.sprite.id)) continue
            val cells = List(b.size * b.size) { (h.y + it / b.size) * SPAN + h.x + it % b.size }
            val crossed = cells.count { fence[it] }
            // Un muro attraversa un edificio solo se uno dei due è sbagliato: una linea è un muro vero, un blocco pieno è l'edificio. Oltre sure vince comunque l'edificio.
            val touched = if (h.score > TINT && b.size > 2) 1 else 0 // una casella sola non è una linea
            if (cells.any { taken[it] } || crossed > touched && crossed * 4 <= cells.size * 3 && h.score < sure) continue
            for (c in cells) { taken[c] = true; fence[c] = false }
            count.merge(h.sprite.id, 1, Int::plus)
            kept += h
        }
    }
    val strict = { h: Hit ->
        val b = this[h.sprite.id]
        when { old(h) -> 0.72f; b.group == "trap" -> if (b.size == 1) 0.75f else SURE; else -> 0.5f }
    }
    // Prima dovunque, per capire dove finisce la griglia; poi solo lì dentro.
    assign(0 until SPAN, 0 until SPAN, least = strict)
    val loose = kept.filter { it.score > SURE && this[it.sprite.id].group != "trap" }
    if (loose.isEmpty()) return null
    val ground = Ground(large, left, top, taken)
    val spanX = loose.minOf { it.x } to loose.maxOf { it.x + size(it.sprite.id) }
    val spanY = loose.minOf { it.y } to loose.maxOf { it.y + size(it.sprite.id) }
    val gx = ground.border(true, spanY, loose.map { Triple(it.x, size(it.sprite.id), it.score) })
    val gy = ground.border(false, spanX, loose.map { Triple(it.y, size(it.sprite.id), it.score) })
    log("finestra $gx $gy, pezzi $spanX $spanY")
    val xs = gx until gx + GRID
    val ys = gy until gy + GRID
    val bare = ground.bare(gx, gy)
    /** Pavimento vuoto con un muro dietro: insieme somigliano un poco a una torre. */
    fun phantom(h: Hit): Boolean {
        if (h.score > 0.65f) return false
        val n = size(h.sprite.id)
        return (0 until n * n).count { bare[(h.y + it / n) * SPAN + h.x + it % n] } * 3 >= n * n
    }
    taken.fill(false)
    count.clear()
    kept.clear()
    val firm = all.filterNot(::phantom)
    assign(xs, ys, firm, least = strict)
    assign(xs, ys, firm) { if (it.sprite.id == TOWN_HALL) 0f else 2f }
    val bricks = sprites.filter { it.id == WALL && it.townHall <= level }.mapNotNull { s -> s.image()?.let(::palette) }
    fun fences(all: Boolean) { fence.fill(false); for (w in ground.walls(gx, gy, bricks, all)) fence[w] = true }
    fences(false)
    // Difese girate: qui basta il colore. Si cercano solo quelle che mancano, dove è rimasto posto.
    val turned = sprites.filter { it.id in SPINNING && it.anchor == null && it.townHall <= level && it.townHall >= (newest[it.id] ?: 0) - 5 && canAdd(level, count, it.id) }
    val tinted = arrayOfNulls<List<Hit>>(turned.size)
    parallel(turned.size) { i ->
        val s = turned[i]
        val n = size(s.id)
        val tint = Tint(template(s.image() ?: return@parallel, FULL, 1) ?: return@parallel)
        tinted[i] = (0..GRID - n).flatMap { y -> (0..GRID - n).map { x -> x + gx to y + gy } }.filter { (x, y) -> (0 until n * n).none { taken[(y + it / n) * SPAN + x + it % n] } }.mapNotNull { (x, y) ->
            val score = tint.match(large, ((left + (x - y) / 2f) * FULL - tint.width / 2f).roundToInt(), ((top + (x + y + 2 * n - 1) / 2f) * FULL * 0.75f - tint.height).roundToInt())
            if (score > TINT) Hit(score, s, x, y) else null
        }
    }
    assign(xs, ys, tinted.flatMap { it.orEmpty() }.sortedByDescending { it.score }, TINT + 0.045f) { TINT }
    // Difese coperte: si accettano deboli, ma solo dove è rimasto posto e se il municipio ne ha ancora. Risultano incerte.
    fun covered(least: Float) = assign(xs, ys, firm) { if (old(it) || this[it.sprite.id].group == "trap") 2f else least }
    covered(0.45f)
    // I muri meno evidenti si seguono solo ora: passando prima occuperebbero gli edifici riconosciuti dopo.
    fences(true)
    covered(WEAK)
    val pieces = kept.map { Piece(it.sprite.id, it.x - gx, it.y - gy) to it.score }
    for ((p, score) in pieces) log("${(score * 100).roundToInt()} ${p.id} ${p.x} ${p.y}")
    val layout = clean(Layout(level, pieces.map { it.first } + fence.indices.filter { fence[it] }.map { Piece(WALL, it % SPAN - gx, it / SPAN - gy) }))
    val vx = ox + gx
    val vy = oy + gy
    return Reading(layout, pieces.filter { it.second < SURE }.map { it.first }.toSet() intersect layout.pieces.toSet(), found.tile, found.x + (vx - vy) * found.tile / 2, found.y + (vx + vy) * found.tile * 0.375f)
}

/** Aggiunge un colore a 512 classi, sfumato sulle vicine: due viola quasi uguali devono somigliarsi. */
private fun FloatArray.tally(r: Int, g: Int, b: Int) {
    for (i in -1..1) for (j in -1..1) for (k in -1..1) if (r + i in 0..7 && g + j in 0..7 && b + k in 0..7) this[(r + i) * 64 + (g + j) * 8 + b + k] += 1f / (1 shl (3 + abs(i) + abs(j) + abs(k)))
}
private fun FloatArray.normalize() { val total = sum(); for (i in indices) this[i] /= total }

/** Colori di una figura intera, senza la sua ombra. */
private fun palette(image: Raster) = FloatArray(512).also { out ->
    for (p in image.argb) if (p ushr 24 > 230) out.tally(p shr 21 and 7, p shr 13 and 7, p shr 5 and 7)
    out.normalize()
}

/** Il terreno casella per casella: serve per i muri, che cambiano forma a seconda dei vicini, e per il bordo della zona edificabile. */
private class Ground(private val pixels: Pixels, left: Int, top: Int, private val taken: BooleanArray) {
    private val n = SPAN * SPAN
    // Rombo della casella, un po' più alto perché il muro sporge, e la sua parte centrale.
    private val area = (0 until FULL * FULL).filter { abs(it % FULL - 11.5f) / 13 + abs(it / FULL - 12f) / 17 < 1 }
    private val core = (0 until FULL * FULL).filter { abs(it % FULL - 11.5f) / 8 + abs(it / FULL - 12f) / 8 < 1 }
    private val visible = BooleanArray(n)
    /** Disegno della casella, senza la media e a norma 1. */
    private val patch = Array(n) { FloatArray(area.size * 3) }
    private val mean = Array(n) { FloatArray(3) }
    private val contrast = FloatArray(n)
    private val center = Array(n) { FloatArray(3) }
    private val centerContrast = FloatArray(n)
    private val palette = Array(n) { FloatArray(512) }

    init {
        val planes = listOf(pixels.r, pixels.g, pixels.b)
        parallel(n) { t ->
            val x = t % SPAN
            val y = t / SPAN
            val px = ((left + (x - y) / 2f) * FULL - 12).roundToInt()
            val py = ((top + (x + y + 2) / 2f) * FULL * 0.75f - 25).roundToInt()
            if (px < 0 || py < 0 || px + FULL > pixels.width || py + FULL > pixels.height) return@parallel
            fun at(i: Int, c: Int) = planes[c][(py + i / FULL) * pixels.width + px + i % FULL]
            var power = 0f
            for (c in 0..2) {
                val m = area.sumFloat { at(it, c) } / area.size
                val v = area.sumFloat { (at(it, c) - m).let { d -> d * d } }
                val k = core.sumFloat { at(it, c) } / core.size
                mean[t][c] = m
                center[t][c] = k
                power += v
                contrast[t] += sqrt(v / area.size) / 3
                centerContrast[t] += sqrt(core.sumFloat { (at(it, c) - k).let { d -> d * d } } / core.size) / 3
                for (i in area.indices) patch[t][i * 3 + c] = at(area[i], c) - m
            }
            visible[t] = mean[t].sum() > 0.01f
            val norm = maxOf(sqrt(power), 0.6f)
            for (i in patch[t].indices) patch[t][i] /= norm
            for (i in core) palette[t].tally((at(i, 0) * 8).toInt().coerceIn(0, 7), (at(i, 1) * 8).toInt().coerceIn(0, 7), (at(i, 2) * 8).toInt().coerceIn(0, 7))
            palette[t].normalize()
        }
    }

    private fun apart(a: FloatArray, b: FloatArray): Float { val r = a[0] - b[0]; val g = a[1] - b[1]; val c = a[2] - b[2]; return sqrt(r * r + g * g + c * c) }
    private fun like(a: Int, b: Int): Float { val p = patch[a]; val q = patch[b]; var s = 0f; for (i in p.indices) s += p[i] * q[i]; return s - apart(mean[a], mean[b]) }
    private fun shared(a: FloatArray, b: FloatArray): Float { var s = 0f; for (i in a.indices) s += minOf(a[i], b[i]); return s }
    private fun average(tiles: List<Int>) = FloatArray(512) { i -> tiles.sumFloat { palette[it][i] } / tiles.size }

    private fun BooleanArray.at(t: Int, dx: Int, dy: Int): Boolean { val x = t % SPAN + dx; val y = t / SPAN + dy; return x in 0 until SPAN && y in 0 until SPAN && this[y * SPAN + x] }

    /** Caselle dove si vede il pavimento vuoto: uniformi e del colore che hanno quasi tutte le altre. */
    fun bare(gx: Int, gy: Int): BooleanArray {
        val tiles = (0 until n).filter { !taken[it] && visible[it] && it % SPAN in gx until gx + GRID && it / SPAN in gy until gy + GRID }
        if (tiles.size < 50) return BooleanArray(n)
        val calm = tiles.map { contrast[it] }.sorted()[tiles.size * 35 / 100]
        val floor = average(tiles.filter { contrast[it] <= calm })
        return BooleanArray(n) { contrast[it] <= calm * 1.05f && shared(palette[it], floor) > 0.65f }
    }

    /** Le caselle in fila, almeno quattro di seguito e larghe una sola: un blocco è un edificio. */
    private fun chains(on: BooleanArray): List<Int> {
        val seen = BooleanArray(n)
        return (0 until n).filter { on[it] }.flatMap { first ->
            val group = ArrayList<Int>()
            if (!seen[first]) { seen[first] = true; group += first }
            var i = 0
            while (i < group.size) { val t = group[i++]; for ((dx, dy) in listOf(1 to 0, -1 to 0, 0 to 1, 0 to -1)) if (on.at(t, dx, dy)) (t + dy * SPAN + dx).let { if (!seen[it]) { seen[it] = true; group += it } } }
            if (group.size < 4 || group.any { on.at(it, 1, 0) && on.at(it, 0, 1) && on.at(it, 1, 1) }) emptyList() else group
        }
    }

    /**
     * I tratti dritti di muro sono la stessa figura ripetuta decine di volte in fila: si riconoscono da questo, a qualsiasi livello.
     * Pilastri e angoli si aggiungono dopo, perché hanno gli stessi colori e stanno attaccati ai tratti. [bricks] sono i colori dei muri
     * possibili; con [all] si seguono anche le file a zigzag.
     */
    fun walls(gx: Int, gy: Int, bricks: List<FloatArray>, all: Boolean): List<Int> {
        val free = BooleanArray(n) { !taken[it] && visible[it] && it % SPAN in gx until gx + GRID && it / SPAN in gy until gy + GRID }
        val tiles = (0 until n).filter { free[it] }
        if (tiles.size < 50) return emptyList()
        val calm = tiles.map { contrast[it] }.sorted()[tiles.size * 35 / 100]
        val flat = tiles.filter { contrast[it] <= calm }
        val grass = average(flat)
        val floor = FloatArray(3) { c -> flat.map { center[it][c] }.sorted()[flat.size / 2] }
        val stands = FloatArray(n) { apart(center[it], floor) + centerContrast[it] }
        val lively = tiles.filter { contrast[it] > 0.06f }
        val same = arrayOfNulls<BooleanArray>(n)
        parallel(lively.size) { i -> val s = BooleanArray(n); for (o in lively) s[o] = like(lively[i], o) > 0.71f; same[lively[i]] = s }
        fun rows(s: BooleanArray, step: Int) = lively.count { s[it] && it + step < n && s[it + step] }
        val lean = IntArray(n)
        for (t in lively) lean[t] = rows(same[t]!!, 1) - rows(same[t]!!, SPAN)
        // Le caselle accanto a un muro si ripetono anche loro, ma al centro hanno il prato: per questo conta quanto il centro si stacca.
        fun models(from: List<Int>, least: Int) = listOf(1, -1).map { side -> from.maxByOrNull { side * lean[it] * stands[it] }?.takeIf { side * lean[it] >= least }?.let { t -> from.filter { same[t]!![it] } }.orEmpty() }
        val along = List(2) { BooleanArray(n) }
        fun mark(models: List<List<Int>>) = parallel(lively.size) { i ->
            val t = lively[i]
            val (a, b) = models.map { m -> if (m.isEmpty()) -1f else m.map { like(t, it) }.sortedDescending().take(5).average().toFloat() }
            if (maxOf(a, b) > 0.62f) along[if (a >= b) 0 else 1][t] = true
        }
        mark(models(lively, 5))
        // Una parte dei muri può essere di un altro livello, con un altro disegno: si cerca di nuovo lontano da quelli già trovati. Vale solo
        // se si stacca dal prato quanto i primi, altrimenti sono le caselle ripetute del bordo.
        val found = BooleanArray(n) { along[0][it] || along[1][it] }
        val first = lively.filter { found[it] }
        val apart = first.sumFloat { stands[it] } / maxOf(first.size, 1)
        val others = models(lively.filter { t -> (0 until 9).none { found.at(t, it % 3 - 1, it / 3 - 1) } }, 6)
        mark(others.map { m -> if (m.isNotEmpty() && m.sumFloat { stands[it] } / m.size > 0.7f * apart) m else emptyList() })
        val (row, column) = along
        // Un livello con pochi muri, magari a zigzag, non si ripete abbastanza: lo si riconosce dai colori della sua figura, dove forma file sottili.
        val thin = if (!all) emptyList() else {
            val near = IntArray(n) { -1 }
            parallel(tiles.size) { i ->
                val t = tiles[i]
                val like = bricks.map { shared(palette[t], it) }
                val best = like.maxOrNull() ?: 0f
                if (!row[t] && !column[t] && best > maxOf(0.6f, shared(palette[t], grass) + 0.2f)) near[t] = like.indexOf(best)
            }
            bricks.indices.map { b -> chains(BooleanArray(n) { near[it] == b }) }.maxByOrNull { it.size }?.takeIf { it.size >= 8 }.orEmpty()
        }
        val examples = along.map { r -> lively.filter { r[it] } }.filter { it.isNotEmpty() }.map(::average)
        if (examples.isEmpty()) return emptyList()
        val colors = listOfNotNull(FloatArray(512) { i -> examples.sumFloat { it[i] } / examples.size }, if (thin.isEmpty()) null else average(thin))
        val tint = FloatArray(n) { t -> if (free[t]) colors.maxOf { shared(palette[t], it) } else 0f }
        val lawn = FloatArray(n) { if (free[it]) shared(palette[it], grass) else 0f }
        val pillar = BooleanArray(n) { free[it] && tint[it] > 0.45f && tint[it] > lawn[it] }
        val out = BooleanArray(n) { row[it] || column[it] }
        for (t in thin) out[t] = true
        val sides = listOf(1 to 0, -1 to 0, 0 to 1, 0 to -1)
        for (t in lively) if (out[t] && sides.none { (dx, dy) -> out.at(t, dx, dy) || pillar.at(t, dx, dy) }) out[t] = false
        repeat(2) {
            val now = out.copyOf()
            for (t in tiles) if (!now[t] && pillar[t]) {
                val end = sides.any { (dx, dy) -> now.at(t, dx, dy) && (if (dy == 0) row else column).at(t, dx, dy) }
                if (end || sides.count { (dx, dy) -> now.at(t, dx, dy) } >= 2) out[t] = true
            }
        }
        // A zigzag ogni muro ne tocca uno solo già trovato: si segue la fila un passo alla volta, senza mai allargarla a un blocco.
        fun block(t: Int) = listOf(1 to 1, 1 to -1, -1 to 1, -1 to -1).any { (dx, dy) -> out.at(t, dx, 0) && out.at(t, 0, dy) && out.at(t, dx, dy) }
        var growing = all
        while (growing) {
            growing = false
            for (t in tiles) if (!out[t] && pillar[t] && tint[t] > 0.6f && sides.any { (dx, dy) -> out.at(t, dx, dy) } && !block(t)) { out[t] = true; growing = true }
        }
        // Tratti coperti da una figura davanti: si completano se la fila riprende poco dopo e in mezzo non si vede il prato.
        for (gap in 1..3) for ((dx, dy) in listOf(1 to 0, 0 to 1)) for (t in tiles) {
            if (!out[t] || !out.at(t, dx * (gap + 1), dy * (gap + 1))) continue
            val between = (1..gap).map { t + it * (dx + dy * SPAN) }
            if (between.all { free[it] && !out[it] && lawn[it] < 0.6f && contrast[it] > calm * 1.5f }) for (b in between) out[b] = true
        }
        // Un muro isolato si accetta solo in mezzo al prato libero, dove non può essere il pezzo di qualcos'altro.
        val clear = BooleanArray(n) { lawn[it] > 0.45f }
        for (t in tiles) if (!out[t] && pillar[t] && tint[t] > 0.55f && (0 until 9).count { it != 4 && clear.at(t, it % 3 - 1, it / 3 - 1) } >= 7) out[t] = true
        // Un muro chiuso da muri su ogni lato non serve a nessuno: quel blocco è un edificio non riconosciuto.
        return tiles.filter { t -> out[t] && (0 until 9).any { !out.at(t, it % 3 - 1, it / 3 - 1) } }
    }

    /**
     * Prima casella della griglia lungo un asse. I pezzi riconosciuti bene ([pieces]: inizio, lato, somiglianza) devono starci dentro; tra le
     * posizioni rimaste vince quella dove il terreno cambia colore a entrambi i bordi e, se non cambia, quella che centra la base.
     */
    fun border(acrossX: Boolean, other: Pair<Int, Int>, pieces: List<Triple<Int, Int, Float>>): Int {
        fun tile(a: Int, b: Int) = if (acrossX) b * SPAN + a else a * SPAN + b
        val change = FloatArray(SPAN + 1)
        for (k in 1 until SPAN) {
            val steps = (other.first until other.second).map { tile(k - 1, it) to tile(k, it) }.filter { (a, b) -> !taken[a] && !taken[b] && visible[a] && visible[b] && contrast[a] < 0.12f && contrast[b] < 0.12f }
            if (steps.size >= 6) change[k] = steps.map { (a, b) -> apart(center[a], center[b]) }.sorted()[steps.size / 2]
        }
        val middle = (pieces.minOf { it.first } + pieces.maxOf { it.first + it.second } - GRID) / 2f
        return (0..SPAN - GRID).maxBy { g ->
            pieces.sumFloat { (at, size, score) -> if (at >= g && at + size <= g + GRID) (score - 0.5f) * 2 else 0f } +
                change[g] + change[g + GRID] - 0.001f * abs(g - middle)
        }
    }
}
