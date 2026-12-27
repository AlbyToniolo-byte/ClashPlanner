package it.alby.clashplanner

import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.drawable.Icon
import android.net.Uri
import androidx.compose.ui.geometry.Offset
import androidx.core.content.IntentCompat
import kotlin.math.roundToInt

private const val MAX_SIDE = 2600
private const val READ_BASE = "it.alby.clashplanner.READ_BASE"

/** Scorciatoia nel pannello di condivisione; tenendo premuta l'icona dell'app apre la scelta dell'immagine. */
fun offerReading(context: Context) {
    val label = context.getString(R.string.share_base)
    context.getSystemService(ShortcutManager::class.java)?.pushDynamicShortcut(
        ShortcutInfo.Builder(context, "read-base").setShortLabel(label).setIcon(Icon.createWithResource(context, R.mipmap.ic_launcher))
            .setCategories(setOf(READ_BASE)).setLongLived(true).setIntent(Intent(READ_BASE, null, context, BaseActivity::class.java)).build(),
    )
}

/** Apre un'immagine scelta dall'utente. In memoria normale e non in quella grafica: il riconoscimento deve leggerne i pixel. */
fun picture(context: Context, uri: Uri): Bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
    val scale = MAX_SIDE / maxOf(info.size.width, info.size.height, MAX_SIDE).toFloat()
    decoder.setTargetSize((info.size.width * scale).roundToInt().coerceAtLeast(1), (info.size.height * scale).roundToInt().coerceAtLeast(1))
    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
}

/** Lo screenshot condiviso con l'app; vuoto se va ancora scelto, dalla scorciatoia dell'icona. L'attività è aperta a tutte le app, quindi si accetta solo un contenuto ricevuto e non il percorso di un file. */
fun Intent.sharedPicture(): Uri? =
    if (flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) null
    else if (action == READ_BASE) Uri.EMPTY
    else if (action != Intent.ACTION_SEND) null
    else IntentCompat.getParcelableExtra(this, Intent.EXTRA_STREAM, Uri::class.java)?.takeIf { it.scheme == "content" }

private fun Bitmap.raster() = Raster(width, height, IntArray(width * height).also { getPixels(it, 0, width, 0, 0, width, height) })

/** Tutto si svolge sul telefono: l'immagine non viene inviata né conservata. */
fun BaseData.recognize(context: Context, game: GameData, image: Bitmap, progress: (Float) -> Unit): Reading? {
    val files = context.assets.list("icons").orEmpty().map { "icons/$it" } + POSES.keys.map { "poses/$it" }
    val sprites = files.mapNotNull { path ->
        val name = path.substringAfter('/')
        val id = name.substringBefore('-').toIntOrNull()?.takeIf { it in pieces } ?: return@mapNotNull null
        val level = name.substringAfter('-', "1").toIntOrNull() ?: return@mapNotNull null
        // Il livello 1 si ha con l'edificio: per la Capanna del costruttore i dati riportano invece il municipio in cui diventa una difesa.
        // Per gli edifici più nuovi manca proprio: vale il municipio in cui compaiono.
        val townHall = maxOf(game[id]?.steps?.find { it.level == level && level > 1 }?.townHall ?: 0, this[id].counts.indexOfFirst { it > 0 } + 1)
        Sprite(id, level, townHall, if (path.startsWith("poses/")) POSES[name] else null) { runCatching { context.assets.open(path).use(BitmapFactory::decodeStream)?.raster() }.getOrNull() }
    }
    return recognize(image.raster(), sprites, progress = progress)
}

/** Screenshot da allineare a mano. */
fun BoardView.trace(image: Bitmap) {
    picture = image
    aligning = true
    iso = true
    pictureAt = Offset.Zero
    pictureWidth = GRID * 2f
    doubtful = emptySet()
}

fun BoardView.untrace() { picture = null; aligning = false; doubtful = emptySet() }

/** Mette lo screenshot sotto la griglia, casella su casella. */
fun BoardView.lay(image: Bitmap, reading: Reading) {
    val unit = reading.tile / 2 // pixel dello screenshot per unità della proiezione
    picture = image
    aligning = false
    iso = true
    pictureWidth = image.width / unit
    pictureAt = Offset((image.width / 2f - reading.x) / unit, (image.height / 2f - reading.y) / unit - GRID * TILT)
    doubtful = reading.doubtful
    reset()
}
