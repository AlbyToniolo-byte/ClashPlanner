package it.alby.clashplanner

import android.graphics.Bitmap
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlin.math.floor
import kotlin.math.roundToInt

private const val STEP = 28.15f // mezza casella in orizzontale, in pixel delle figure
private const val REACH = 16 // mezzo tratto, poco più del necessario: due vicini si sovrappongono e non lasciano fessure
private const val SPARE = 40 // spazio sopra e sotto, perché il tratto sale e scende
private const val FOOT = 17f // dal centro della casella al piede del pilastro

/** Da questo livello la figura è già un pilastro intero; prima è un angolo, e ai lati si vedono i due bracci. */
private const val TOWERS = 17

/** Livelli fatti di pali, sassi e cristalli: un tratto liscio li snaturerebbe. */
private val ROUGH = setOf(1, 2, 6, 7, 8)

/** Vicini di un muro: a sinistra dietro (x-1), a destra davanti (x+1), a destra dietro (y-1), a sinistra davanti (y+1). */
private const val X0 = 1
private const val X1 = 2
private const val Y0 = 4
private const val Y1 = 8

/** Da quali lati ogni muro tocca un altro muro. */
fun joins(pieces: List<Piece>): Map<Piece, Int> {
    val at = pieces.filter { it.id == WALL }.associateBy { it.x to it.y }
    return at.values.associateWith { p ->
        listOf(X0 to (p.x - 1 to p.y), X1 to (p.x + 1 to p.y), Y0 to (p.x to p.y - 1), Y1 to (p.x to p.y + 1)).sumOf { (bit, near) -> if (near in at) bit else 0 }
    }
}

private fun Raster.solid(x: Int, y: Int) = argb[y * width + x] ushr 24 > 140
private fun Raster.columns() = (0 until width).filter { x -> (0 until height).any { solid(x, it) } }

/** Colore a metà strada tra due pixel, pesato con l'opacità: un punto trasparente non deve scurire l'altro. */
private fun blend(a: Int, b: Int, part: Float): Int {
    val p = (a ushr 24) * (1 - part)
    val q = (b ushr 24) * part
    if (p + q < 1) return 0
    fun channel(shift: Int) = (((a shr shift and 255) * p + (b shr shift and 255) * q) / (p + q)).toInt() shl shift
    return (p + q).toInt() shl 24 or channel(16) or channel(8) or channel(0)
}

/**
 * Tratto di fila lungo una casella. Le figure del gioco mostrano solo un angolo: si prende una colonna del suo braccio e la si ripete,
 * seguendo la pendenza. [right] è il braccio di destra; [rough] ripete un pezzo di braccio, avanti e indietro, al posto di una colonna sola.
 */
fun strip(corner: Raster, right: Boolean, rough: Boolean): Raster {
    val solid = corner.columns()
    val edge = (solid.last() - solid.first() + 1) / 2f
    val n = if (rough) maxOf(3, (edge * 0.4f).toInt()) else 1
    val w = 2 * REACH
    val h = corner.height + 2 * SPARE
    val out = IntArray(w * h)
    for (u in 0 until w) {
        val k = (u % (2 * n)).let { if (it < n) it else 2 * n - 1 - it }
        val from = if (rough) edge * 0.45f + n - 1 - k else edge * 0.6f
        val x = (if (right) corner.width / 2f + from - 1 else corner.width / 2f - from).roundToInt().coerceIn(0, corner.width - 1)
        // Lo spostamento non è di pixel interi: si sfuma tra due righe, altrimenti la cresta è seghettata. L'ombra a terra si lascia fuori, ripetuta farebbe delle strisce.
        val shift = (from - (REACH - u)) * TILT + SPARE
        val whole = floor(shift).toInt()
        val part = shift - whole
        val to = if (right) w - 1 - u else u
        fun at(y: Int) = if (y in 0 until corner.height) corner.argb[y * corner.width + x].let { if (it ushr 24 > 230) it else 0 } else 0
        for (y in 0 until h) out[y * w + to] = blend(at(y - whole), at(y - whole - 1), part)
    }
    return Raster(w, h, out)
}

private fun Raster.image(): ImageBitmap = Bitmap.createBitmap(argb, width, height, Bitmap.Config.ARGB_8888).asImageBitmap()

/** Muri di un livello nella vista 3D, ricavati dalla sua figura. */
class WallArt(figure: Bitmap, level: Int) {
    private val corner = figure.raster()
    private val foot = (0 until corner.height).last { y -> (0 until corner.width).any { corner.solid(it, y) } } + 1
    private val left = strip(corner, false, level in ROUGH).image()
    private val right = strip(corner, true, level in ROUGH).image()
    private val post = Raster(corner.width, corner.height, IntArray(corner.argb.size) {
        if (level >= TOWERS || it % corner.width - corner.width / 2 in -REACH until REACH) corner.argb[it] else 0
    }).image()

    /** Disegna un muro col centro in [center]; [half] è mezza casella sullo schermo. Il pilastro sta sopra i tratti, perché sporge da entrambi i lati. */
    fun draw(scope: DrawScope, center: Offset, half: Float, joins: Int, alpha: Float) = scope.withTransform({
        translate(center.x, center.y)
        scale(half / STEP, half / STEP, Offset.Zero)
        translate(0f, FOOT - foot)
    }) {
        fun part(image: ImageBitmap, from: Int, to: Int) =
            drawImage(image, IntOffset(from, 0), IntSize(to - from, image.height), IntOffset(from - REACH, -SPARE), IntSize(to - from, image.height), alpha)
        val end = 2 * REACH
        // Nel gioco il pilastro c'è solo dove la fila gira, si incrocia o finisce.
        when {
            joins == X0 + X1 -> part(left, 0, end)
            joins == Y0 + Y1 -> part(right, 0, end)
            else -> {
                if (joins and X0 != 0) part(left, 0, REACH)
                if (joins and Y0 != 0) part(right, REACH, end)
                if (joins and X1 != 0) part(left, REACH, end)
                if (joins and Y1 != 0) part(right, 0, REACH)
                drawImage(post, IntOffset.Zero, IntSize(post.width, post.height), IntOffset(-post.width / 2, 0), IntSize(post.width, post.height), alpha)
            }
        }
    }
}
