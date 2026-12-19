package app.callerface.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Deterministic avatar look for a number.
 *
 * The seed is derived from the number itself, so the same caller always gets the
 * same colour and shape without storing anything. The shape list and the hue list
 * are append only: changing the order changes how every existing contact looks.
 */
object AvatarSpec {
    const val SHAPES = 12
    const val COLORS = 10

    fun shape(seed: Int): AvatarShape = AvatarShape.entries[
        Math.floorMod(seed, SHAPES),
    ]

    fun colorIndex(seed: Int): Int = Math.floorMod(seed / SHAPES, COLORS)

    fun hue(index: Int): Color = HUES[Math.floorMod(index, HUES.size)]

    /** Radix step 9 key hues. */
    val HUES: List<Color> = listOf(
        Color(0xFF0090FF),
        Color(0xFF00A2C7),
        Color(0xFF12A594),
        Color(0xFF30A46C),
        Color(0xFFBDEE63),
        Color(0xFFFFC53D),
        Color(0xFFF76B15),
        Color(0xFFE5484D),
        Color(0xFFD6409F),
        Color(0xFF8E4EC6),
    )
}

/** The avatar silhouettes. */
enum class AvatarShape {
    CIRCLE,
    SQUIRCLE,
    ROUNDED_SQUARE,
    PEBBLE,
    TEARDROP,
    HEXAGON,
    OCTAGON,
    DIAMOND,
    ARCH,
    PILL,
    LENS,
    HOUSE,
}

/**
 * Draws the generated avatar for a number.
 *
 * Used when no photo is known: a coloured shape with the first letter of the name,
 * or of the number when there is no name.
 */
@Composable
fun GeneratedAvatar(
    seed: Int,
    label: String?,
    modifier: Modifier = Modifier,
    size: Dp = 48.dp,
) {
    val shape = AvatarSpec.shape(seed)
    val color = AvatarSpec.hue(AvatarSpec.colorIndex(seed))
    val initial = label?.trim()?.firstOrNull()?.uppercase() ?: "?"

    Box(
        modifier = modifier
            .size(size)
            .clip(shape.toComposeShape())
            .background(color),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = initial,
            color = Color.White,
            fontWeight = FontWeight.Black,
            fontSize = (size.value * 0.42f).sp,
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.titleLarge,
        )
    }
}

/** Maps an [AvatarShape] to a Compose [Shape]. */
fun AvatarShape.toComposeShape(): Shape = when (this) {
    AvatarShape.CIRCLE -> androidx.compose.foundation.shape.CircleShape
    AvatarShape.SQUIRCLE -> androidx.compose.foundation.shape.RoundedCornerShape(percent = 30)
    AvatarShape.ROUNDED_SQUARE -> androidx.compose.foundation.shape.RoundedCornerShape(percent = 18)
    AvatarShape.PEBBLE -> androidx.compose.foundation.shape.RoundedCornerShape(
        topStart = 50.dp,
        topEnd = 30.dp,
        bottomEnd = 50.dp,
        bottomStart = 30.dp,
    )
    AvatarShape.TEARDROP -> androidx.compose.foundation.shape.RoundedCornerShape(
        topStart = 60.dp,
        topEnd = 20.dp,
        bottomEnd = 50.dp,
        bottomStart = 50.dp,
    )
    AvatarShape.HEXAGON -> androidx.compose.foundation.shape.RoundedCornerShape(percent = 12)
    AvatarShape.OCTAGON -> androidx.compose.foundation.shape.RoundedCornerShape(percent = 24)
    AvatarShape.DIAMOND -> androidx.compose.foundation.shape.RoundedCornerShape(percent = 8)
    AvatarShape.ARCH -> androidx.compose.foundation.shape.RoundedCornerShape(
        topStart = 60.dp,
        topEnd = 60.dp,
        bottomEnd = 12.dp,
        bottomStart = 12.dp,
    )
    AvatarShape.PILL -> androidx.compose.foundation.shape.RoundedCornerShape(percent = 50)
    AvatarShape.LENS -> androidx.compose.foundation.shape.RoundedCornerShape(
        topStart = 70.dp,
        topEnd = 70.dp,
        bottomEnd = 10.dp,
        bottomStart = 10.dp,
    )
    AvatarShape.HOUSE -> androidx.compose.foundation.shape.RoundedCornerShape(
        topStart = 50.dp,
        topEnd = 50.dp,
        bottomEnd = 10.dp,
        bottomStart = 10.dp,
    )
}
