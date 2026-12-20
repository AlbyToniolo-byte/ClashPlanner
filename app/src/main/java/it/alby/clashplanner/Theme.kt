package it.alby.clashplanner

import android.content.Context
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Viola dell'icona e oro: il riquadro principale resta uguale in chiaro e in scuro. */
val Violet = Color(0xFF3B2A5C)
val Gold = Color(0xFFF5C362)

private val DARK = darkColorScheme(
    primary = Gold, onPrimary = Color(0xFF3A2800), secondaryContainer = Color(0xFF4A3A6E), onSecondaryContainer = Color(0xFFF1EAFB),
    background = Color(0xFF14111C), onBackground = Color(0xFFEDE7F5), surface = Color(0xFF14111C), onSurface = Color(0xFFEDE7F5),
    onSurfaceVariant = Color(0xFFB5ACC4), surfaceContainer = Color(0xFF1C1827), surfaceContainerLow = Color(0xFF211C2D),
    surfaceContainerHighest = Color(0xFF383148), outline = Color(0xFF7B728B), outlineVariant = Color(0xFF383148), error = Color(0xFFFFB4AB),
)
private val LIGHT = lightColorScheme(
    primary = Color(0xFF5B3FA0), onPrimary = Color.White, secondaryContainer = Color(0xFFE6DCF8), onSecondaryContainer = Color(0xFF2A1B4A),
    background = Color(0xFFF6F3FA), onBackground = Color(0xFF1E1829), surface = Color(0xFFF6F3FA), onSurface = Color(0xFF1E1829),
    onSurfaceVariant = Color(0xFF5F576E), surfaceContainer = Color(0xFFEFEAF6), surfaceContainerLow = Color.White,
    surfaceContainerHighest = Color(0xFFE2DBEC), outline = Color(0xFF8A8199), outlineVariant = Color(0xFFDDD5E8), error = Color(0xFFB3261E),
)

/** Quattro dimensioni e due pesi in tutta l'app. "tnum" dà alle cifre la stessa larghezza, così i tempi restano allineati. */
private val TYPE = Typography().let {
    val strong = FontWeight.SemiBold
    it.copy(
        headlineMedium = TextStyle(fontSize = 32.sp, lineHeight = 40.sp, fontWeight = strong, fontFeatureSettings = "tnum"),
        titleLarge = TextStyle(fontSize = 20.sp, lineHeight = 28.sp, fontWeight = strong, fontFeatureSettings = "tnum"),
        titleMedium = TextStyle(fontSize = 16.sp, lineHeight = 22.sp, fontWeight = strong, fontFeatureSettings = "tnum"),
        bodyLarge = TextStyle(fontSize = 16.sp, lineHeight = 24.sp),
        bodyMedium = TextStyle(fontSize = 13.sp, lineHeight = 18.sp, fontFeatureSettings = "tnum"),
        bodySmall = TextStyle(fontSize = 13.sp, lineHeight = 18.sp),
        labelLarge = TextStyle(fontSize = 13.sp, lineHeight = 18.sp, fontWeight = strong),
        labelMedium = TextStyle(fontSize = 13.sp, lineHeight = 18.sp, fontWeight = strong),
    )
}

@Composable
fun ClashTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) =
    MaterialTheme(if (dark) DARK else LIGHT, typography = TYPE, content = content)

val Slot.icon
    get() = when (this) {
        Slot.BUILDER, Slot.BUILDER_BASE, Slot.OTHER -> R.drawable.ic_build
        Slot.LAB -> R.drawable.ic_lab
        Slot.PET -> R.drawable.ic_pet
        Slot.HELPER -> R.drawable.ic_person
    }

/** Un colore per chi lavora: si riconosce il tipo di miglioramento prima di leggere. */
@Composable
fun Slot.tint(): Color {
    val dark = MaterialTheme.colorScheme.background.red < 0.5f
    return when (this) {
        Slot.BUILDER -> if (dark) Color(0xFFF2B15A) else Color(0xFF9A5B00)
        Slot.LAB -> if (dark) Color(0xFFD79BF0) else Color(0xFF8A2FB0)
        Slot.PET -> if (dark) Color(0xFF8FD694) else Color(0xFF2C7A36)
        Slot.HELPER -> if (dark) Color(0xFF7FD3D6) else Color(0xFF0E6F74)
        Slot.BUILDER_BASE, Slot.OTHER -> if (dark) Color(0xFF93BDF5) else Color(0xFF2C5FA8)
    }
}

/** Una colonna sul telefono chiuso, due sul pieghevole aperto. */
@Composable
fun Columns(content: LazyGridScope.() -> Unit) = LazyVerticalGrid(
    GridCells.Adaptive(320.dp), Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 24.dp),
    verticalArrangement = Arrangement.spacedBy(8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), content = content,
)

fun LazyGridScope.wide(content: @Composable () -> Unit) = item(span = { GridItemSpan(maxLineSpan) }) { content() }

@Composable
fun Header(text: String, note: String = "") = Row(Modifier.fillMaxWidth().padding(4.dp, 16.dp, 4.dp, 0.dp), verticalAlignment = Alignment.CenterVertically) {
    Text(text, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
    if (note.isNotEmpty()) Text(note, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
fun Panel(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) = Column(
    modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(MaterialTheme.colorScheme.surfaceContainerLow)
        .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(16.dp),
    Arrangement.spacedBy(8.dp), content = content,
)

private val PICTURES = LruCache<Int, ImageBitmap>(150)

/** Immagine di gioco; null se manca. Alcune sono molto grandi: si leggono già ridotte per non sprecare memoria. */
private fun picture(context: Context, id: Int): ImageBitmap? = PICTURES[id] ?: runCatching {
    val bytes = context.assets.open("icons/$id").use { it.readBytes() }
    val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, size)
    var sample = 1
    while (maxOf(size.outWidth, size.outHeight) / (sample * 2) >= 170) sample *= 2
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample }).asImageBitmap()
}.getOrNull()?.also { PICTURES.put(id, it) }

/** Figura di gioco su fondo del colore di chi lavora. Senza figura resta il simbolo generico [fallback]. */
@Composable
fun Picture(id: Int, fallback: Int, tint: Color, size: Int = 48) {
    val context = LocalContext.current
    val image = remember(id) { picture(context, id) } ?: return Badge(fallback, if (tint == Color.Transparent) MaterialTheme.colorScheme.onSurfaceVariant else tint)
    Box(Modifier.size(size.dp).background(if (tint == Color.Transparent) tint else tint.copy(alpha = 0.16f), RoundedCornerShape(14.dp)).padding(3.dp), Alignment.Center) {
        Image(image, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
    }
}

/** Avviso richiesto da Supercell a chi usa le sue immagini. */
@Composable
fun Unofficial() = Text(
    "Materiale non ufficiale, non approvato da Supercell. Per informazioni vedi la Fan Content Policy di Supercell: www.supercell.com/fan-content-policy",
    Modifier.padding(8.dp, 16.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
)

@Composable
fun Badge(icon: Int, tint: Color) = Box(Modifier.size(44.dp).background(tint.copy(alpha = 0.16f), CircleShape), Alignment.Center) {
    Icon(painterResource(icon), null, Modifier.size(22.dp), tint)
}

/** Riga comune a lavori, livelli e aiutanti: simbolo, nome, dettaglio e, a destra, il valore che conta. */
@Composable
fun Entry(icon: Int, tint: Color, title: String, detail: String = "", value: String = "", note: String = "", id: Int? = null, below: @Composable () -> Unit = {}) = Panel {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        if (id == null) Badge(icon, tint) else Picture(id, icon, tint)
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
            if (detail.isNotEmpty()) Text(detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (note.isNotEmpty()) Text(note, style = MaterialTheme.typography.labelMedium, color = tint)
        }
        Column(horizontalAlignment = Alignment.End) {
            if (value.isNotEmpty()) Text(value, style = MaterialTheme.typography.titleMedium, softWrap = false)
            below()
        }
    }
}
