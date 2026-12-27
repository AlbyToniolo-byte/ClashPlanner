package it.alby.clashplanner

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Blu notte e oro: il riquadro principale resta uguale in chiaro e in scuro, come il cielo sopra il villaggio. */
val Ink = Color(0xFF16284D)
val Gold = Color(0xFFF5C362)

// I ruoli che non si indicano prendono il viola predefinito di Material: vanno elencati tutti quelli usati dai componenti.
// Di notte il villaggio è blu ardesia, di giorno pergamena: toni caldi che ricordano il gioco senza imitarne la grafica.
private val DARK = darkColorScheme(
    primary = Gold, onPrimary = Color(0xFF3A2800), primaryContainer = Color(0xFF5A4312), onPrimaryContainer = Color(0xFFFFE3A8), inversePrimary = Color(0xFF7A5600),
    secondary = Color(0xFFC9C1B2), onSecondary = Color(0xFF2A2116), secondaryContainer = Color(0xFF4A3A16), onSecondaryContainer = Color(0xFFFFE6B0),
    tertiary = Color(0xFF93BDF5), onTertiary = Color(0xFF0B2748), tertiaryContainer = Color(0xFF203A5C), onTertiaryContainer = Color(0xFFD9E7FC),
    background = Color(0xFF10151D), onBackground = Color(0xFFECE5D8), surface = Color(0xFF10151D), onSurface = Color(0xFFECE5D8),
    surfaceVariant = Color(0xFF2A323E), onSurfaceVariant = Color(0xFFAEB4BD), surfaceTint = Color(0xFF10151D),
    inverseSurface = Color(0xFFE6E0D4), inverseOnSurface = Color(0xFF262626), surfaceDim = Color(0xFF10151D), surfaceBright = Color(0xFF333C48),
    surfaceContainerLowest = Color(0xFF0B0F15), surfaceContainerLow = Color(0xFF19202A), surfaceContainer = Color(0xFF151B24),
    surfaceContainerHigh = Color(0xFF222A35), surfaceContainerHighest = Color(0xFF2C3542),
    outline = Color(0xFF7E8794), outlineVariant = Color(0xFF2A323E), error = Color(0xFFFFB4AB),
)
private val LIGHT = lightColorScheme(
    primary = Color(0xFF8F5400), onPrimary = Color.White, primaryContainer = Color(0xFFFFD877), onPrimaryContainer = Color(0xFF3A2400), inversePrimary = Gold,
    secondary = Color(0xFF6B5A43), onSecondary = Color.White, secondaryContainer = Color(0xFFFFE0A0), onSecondaryContainer = Color(0xFF3A2400),
    tertiary = Color(0xFF1F63C6), onTertiary = Color.White, tertiaryContainer = Color(0xFFD6E6FF), onTertiaryContainer = Color(0xFF0B2748),
    background = Color(0xFFF2E8D7), onBackground = Color(0xFF2A2116), surface = Color(0xFFF2E8D7), onSurface = Color(0xFF2A2116),
    surfaceVariant = Color(0xFFE7DAC3), onSurfaceVariant = Color(0xFF6B5D49), surfaceTint = Color(0xFFF2E8D7),
    inverseSurface = Color(0xFF3A3026), inverseOnSurface = Color(0xFFF7EFE2), surfaceDim = Color(0xFFE3D7C3), surfaceBright = Color(0xFFFFFBF3),
    surfaceContainerLowest = Color(0xFFFFFDF8), surfaceContainerLow = Color(0xFFFFF9EF), surfaceContainer = Color(0xFFF7EEDF),
    surfaceContainerHigh = Color(0xFFEFE3CF), surfaceContainerHighest = Color(0xFFE8DAC2),
    outline = Color(0xFF8F7F68), outlineVariant = Color(0xFFE2D1B4), error = Color(0xFFB3261E),
)

/** Titoli e numeri grandi in Lilita One, tondo e pieno come le scritte del gioco; il resto in Roboto, più leggibile. */
private val Display = FontFamily(Font(R.font.lilita_one))

private fun isDark(scheme: ColorScheme) = scheme.background.red < 0.5f

/** Bordo inferiore più scuro sotto card e tasselli: dà lo spessore delle tavolette del gioco senza ombre sfumate. */
@Composable
fun lip(): Color = if (isDark(MaterialTheme.colorScheme)) Color(0xFF06090D) else Color(0xFFD9C39E)

/** Fondo blu notte dei riquadri principali, con il bordo dorato e lo spessore delle card. */
fun Modifier.hero(): Modifier {
    val shape = RoundedCornerShape(28.dp)
    return fillMaxWidth().background(Color(0xFF0B1630), shape).padding(bottom = 4.dp).clip(shape)
        .background(Brush.verticalGradient(listOf(Color(0xFF24407A), Ink)))
        .border(1.dp, Gold.copy(alpha = 0.45f), shape)
}

/** Quattro dimensioni e due pesi in tutta l'app; titoli e numeri grandi con il carattere [Display]. "tnum" dà alle cifre la stessa larghezza, così i tempi restano allineati. */
private val TYPE = Typography().let {
    val strong = FontWeight.SemiBold
    it.copy(
        headlineMedium = TextStyle(fontFamily = Display, fontSize = 32.sp, lineHeight = 40.sp, fontFeatureSettings = "tnum"),
        titleLarge = TextStyle(fontFamily = Display, fontSize = 20.sp, lineHeight = 28.sp, fontFeatureSettings = "tnum"),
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
    val dark = isDark(MaterialTheme.colorScheme)
    return when (this) {
        Slot.BUILDER -> if (dark) Color(0xFFF2B15A) else Color(0xFF9A5B00)
        Slot.LAB -> if (dark) Color(0xFF93BDF5) else Color(0xFF2C5FA8)
        Slot.PET -> if (dark) Color(0xFF8FD694) else Color(0xFF2C7A36)
        Slot.HELPER -> if (dark) Color(0xFF7FD3D6) else Color(0xFF0E6F74)
        Slot.BUILDER_BASE, Slot.OTHER -> if (dark) Color(0xFFC9C3B8) else Color(0xFF655F54)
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
    Text(text, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
    if (note.isNotEmpty()) Text(note, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

private val CARD = RoundedCornerShape(20.dp)

@Composable
fun Panel(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) = Column(
    modifier.fillMaxWidth().background(lip(), CARD).padding(bottom = 3.dp).clip(CARD).background(MaterialTheme.colorScheme.surfaceContainerLow)
        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CARD)
        .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(16.dp),
    Arrangement.spacedBy(8.dp), content = content,
)

/** Tassello del colore di chi lavora, con lo stesso spessore delle card. */
@Composable
fun Badge(icon: Int, tint: Color) {
    val shape = RoundedCornerShape(14.dp)
    Box(Modifier.size(44.dp).background(tint.copy(alpha = 0.32f), shape).padding(bottom = 2.dp).background(tint.copy(alpha = 0.16f), shape), Alignment.Center) {
        Icon(painterResource(icon), null, Modifier.size(22.dp), tint)
    }
}

/** Riga comune a lavori, livelli e aiutanti: simbolo, nome, dettaglio e, a destra, il valore che conta. */
@Composable
fun Entry(icon: Int, tint: Color, title: String, detail: String = "", value: String = "", note: String = "", id: Int? = null, level: Int = 0, below: @Composable () -> Unit = {}) = Panel {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        if (id == null) Badge(icon, tint) else Picture(id, icon, tint, level = level)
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
