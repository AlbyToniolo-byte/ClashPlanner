package it.alby.clashplanner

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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Nero opaco e oro: il riquadro principale resta uguale in chiaro e in scuro. */
val Ink = Color(0xFF262626)
val Gold = Color(0xFFF5C362)

// I ruoli che non si indicano prendono il viola predefinito di Material: vanno elencati tutti quelli usati dai componenti.
private val DARK = darkColorScheme(
    primary = Gold, onPrimary = Color(0xFF3A2800), primaryContainer = Color(0xFF4A3A14), onPrimaryContainer = Color(0xFFFFE3A8), inversePrimary = Color(0xFF7A5600),
    secondary = Color(0xFFCFCBC4), onSecondary = Color(0xFF262626), secondaryContainer = Color(0xFF3A3A3A), onSecondaryContainer = Color(0xFFF2F2F2),
    tertiary = Color(0xFF93BDF5), onTertiary = Color(0xFF0B2748), tertiaryContainer = Color(0xFF203A5C), onTertiaryContainer = Color(0xFFD9E7FC),
    background = Color(0xFF121212), onBackground = Color(0xFFEDEDED), surface = Color(0xFF121212), onSurface = Color(0xFFEDEDED),
    surfaceVariant = Color(0xFF303030), onSurfaceVariant = Color(0xFFB3B3B3), surfaceTint = Color(0xFF121212),
    inverseSurface = Color(0xFFE6E6E6), inverseOnSurface = Color(0xFF262626), surfaceDim = Color(0xFF121212), surfaceBright = Color(0xFF383838),
    surfaceContainerLowest = Color(0xFF0D0D0D), surfaceContainerLow = Color(0xFF1E1E1E), surfaceContainer = Color(0xFF191919),
    surfaceContainerHigh = Color(0xFF272727), surfaceContainerHighest = Color(0xFF333333),
    outline = Color(0xFF7D7D7D), outlineVariant = Color(0xFF333333), error = Color(0xFFFFB4AB),
)
private val LIGHT = lightColorScheme(
    primary = Color(0xFF7A5600), onPrimary = Color.White, primaryContainer = Color(0xFFFFE3A8), onPrimaryContainer = Color(0xFF2A1D00), inversePrimary = Gold,
    secondary = Color(0xFF5C5C5C), onSecondary = Color.White, secondaryContainer = Color(0xFFE2E2E2), onSecondaryContainer = Color(0xFF1C1C1C),
    tertiary = Color(0xFF2C5FA8), onTertiary = Color.White, tertiaryContainer = Color(0xFFD9E7FC), onTertiaryContainer = Color(0xFF0B2748),
    background = Color(0xFFF5F5F5), onBackground = Color(0xFF1C1C1C), surface = Color(0xFFF5F5F5), onSurface = Color(0xFF1C1C1C),
    surfaceVariant = Color(0xFFE2E2E2), onSurfaceVariant = Color(0xFF5C5C5C), surfaceTint = Color(0xFFF5F5F5),
    inverseSurface = Color(0xFF303030), inverseOnSurface = Color(0xFFF2F2F2), surfaceDim = Color(0xFFDADADA), surfaceBright = Color.White,
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color.White, surfaceContainer = Color(0xFFEDEDED),
    surfaceContainerHigh = Color(0xFFE8E8E8), surfaceContainerHighest = Color(0xFFE0E0E0),
    outline = Color(0xFF858585), outlineVariant = Color(0xFFD9D9D9), error = Color(0xFFB3261E),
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
    Text(text, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
    if (note.isNotEmpty()) Text(note, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
fun Panel(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) = Column(
    modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(MaterialTheme.colorScheme.surfaceContainerLow)
        .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(16.dp),
    Arrangement.spacedBy(8.dp), content = content,
)

@Composable
fun Badge(icon: Int, tint: Color) = Box(Modifier.size(44.dp).background(tint.copy(alpha = 0.16f), CircleShape), Alignment.Center) {
    Icon(painterResource(icon), null, Modifier.size(22.dp), tint)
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
