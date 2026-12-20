package it.alby.clashplanner

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

/** Immagini di gioco in assets/icons: "id", oppure "id-livello" per edifici e trappole, che cambiano aspetto. */
object Pictures {
    private val cache = LruCache<String, Bitmap>(150)
    private var levels: Map<Int, List<Int>>? = null

    @Synchronized
    private fun levels(context: Context) = levels ?: context.assets.list("icons").orEmpty().filter { '-' in it }
        .groupBy({ it.substringBefore('-').toInt() }, { it.substringAfter('-').toInt() }).also { levels = it }

    fun of(context: Context, id: Int, level: Int = 0): Bitmap? =
        named(context, levels(context)[id]?.let { "$id-${closest(it, level)}" } ?: "$id")

    /** Null se manca. Alcune immagini sono molto grandi: si leggono già ridotte per non sprecare memoria. */
    fun named(context: Context, name: String): Bitmap? = cache[name] ?: runCatching {
        val bytes = context.assets.open("icons/$name").use { it.readBytes() }
        val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, size)
        var sample = 1
        while (maxOf(size.outWidth, size.outHeight) / (sample * 2) >= 170) sample *= 2
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
    }.getOrNull()?.also { cache.put(name, it) }
}

/** Un livello più nuovo delle immagini mostra l'ultimo aspetto conosciuto; uno in costruzione, il primo. */
fun closest(levels: List<Int>, level: Int) = levels.filter { it <= level }.maxOrNull() ?: levels.min()

/** Figura di gioco su fondo del colore di chi lavora. Senza figura resta il simbolo generico [fallback]. */
@Composable
fun Picture(id: Int, fallback: Int, tint: Color, size: Int = 48, level: Int = 0) {
    val context = LocalContext.current
    val image = remember(id, level) { Pictures.of(context, id, level)?.asImageBitmap() }
        ?: return Badge(fallback, if (tint == Color.Transparent) MaterialTheme.colorScheme.onSurfaceVariant else tint)
    Box(Modifier.size(size.dp).background(if (tint == Color.Transparent) tint else tint.copy(alpha = 0.16f), RoundedCornerShape(14.dp)).padding(3.dp), Alignment.Center) {
        Image(image, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
    }
}

/** Immagine piccola accanto a un numero, per i minerali. */
@Composable
fun SmallPicture(name: String, description: String) {
    val context = LocalContext.current
    val image = remember(name) { Pictures.named(context, name)?.asImageBitmap() } ?: return
    Image(image, description, Modifier.size(20.dp), contentScale = ContentScale.Fit)
}

/** Avviso richiesto da Supercell a chi usa le sue immagini. */
@Composable
fun Unofficial() = Text(
    "Materiale non ufficiale, non approvato da Supercell. Per informazioni vedi la Fan Content Policy di Supercell: www.supercell.com/fan-content-policy",
    Modifier.padding(8.dp, 16.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
)
