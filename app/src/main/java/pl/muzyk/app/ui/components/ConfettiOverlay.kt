package pl.muzyk.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import pl.muzyk.app.model.ConfettiKind
import kotlin.math.cos
import kotlin.random.Random

private data class ConfettiParticle(
    var x: Float,
    var y: Float,
    var vx: Float,
    var vy: Float,
    val width: Float,
    val height: Float,
    val color: Color,
    var rotationDeg: Float,
    val angularVelocityDeg: Float,
    var tumblePhase: Float,
    val tumbleSpeed: Float,
    val isCircle: Boolean
)

private fun paletteForConfetti(kind: ConfettiKind): List<Color> = when (kind) {
    ConfettiKind.NONE -> emptyList()
    ConfettiKind.GREEN -> listOf(
        Color(0xFF22C55E),
        Color(0xFF16A34A),
        Color(0xFF4ADE80),
        Color(0xFF86EFAC)
    )
    ConfettiKind.RED_GREEN -> listOf(
        Color(0xFFEF4444),
        Color(0xFFDC2626),
        Color(0xFF22C55E),
        Color(0xFF16A34A)
    )
    ConfettiKind.GREEN_RED_BLUE -> listOf(
        Color(0xFF22C55E),
        Color(0xFFEF4444),
        Color(0xFF3B82F6),
        Color(0xFF2563EB)
    )
    ConfettiKind.GOLD -> listOf(
        Color(0xFFFACC15),
        Color(0xFFEAB308),
        Color(0xFFFDE047),
        Color(0xFFF59E0B),
        Color(0xFFFEF08A)
    )
}

@Composable
fun ConfettiOverlay(
    kind: ConfettiKind,
    triggerKey: Int = 0,
    modifier: Modifier = Modifier
) {
    if (kind == ConfettiKind.NONE) return

    var canvasSize by remember { mutableStateOf(IntSize.Zero) }
    var particles by remember(kind, triggerKey, canvasSize) {
        mutableStateOf<List<ConfettiParticle>>(emptyList())
    }
    var frameTick by remember { mutableLongStateOf(0L) }
    var elapsedSec by remember(kind, triggerKey) { mutableFloatStateOf(0f) }

    LaunchedEffect(kind, triggerKey, canvasSize) {
        val w = canvasSize.width.toFloat()
        val h = canvasSize.height.toFloat()
        if (w <= 1f || h <= 1f) return@LaunchedEffect

        val palette = paletteForConfetti(kind)
        if (palette.isEmpty()) return@LaunchedEffect

        val rng = Random(triggerKey * 9973 + kind.ordinal * 313 + canvasSize.width)
        val countPerSide = 60
        val spawned = ArrayList<ConfettiParticle>(countPerSide * 2)

        for (side in 0..1) {
            val fromLeft = side == 0
            for (i in 0 until countPerSide) {
                val startX = if (fromLeft) 0f else w
                val startY = h * (0.35f + rng.nextFloat() * 0.45f)
                val horizontalSpeed = w * (0.24f + rng.nextFloat() * 0.62f)
                val vx = if (fromLeft) horizontalSpeed else -horizontalSpeed
                val vy = -h * (0.45f + rng.nextFloat() * 0.70f)
                val pieceW = 8f + rng.nextFloat() * 10f
                val pieceH = 5f + rng.nextFloat() * 7f
                spawned.add(
                    ConfettiParticle(
                        x = startX,
                        y = startY,
                        vx = vx,
                        vy = vy,
                        width = pieceW,
                        height = pieceH,
                        color = palette[rng.nextInt(palette.size)],
                        rotationDeg = rng.nextFloat() * 360f,
                        angularVelocityDeg = (rng.nextFloat() - 0.5f) * 420f,
                        tumblePhase = rng.nextFloat() * 6.283f,
                        tumbleSpeed = 4f + rng.nextFloat() * 6f,
                        isCircle = rng.nextFloat() < 0.16f
                    )
                )
            }
        }
        particles = spawned
        elapsedSec = 0f

        val gravity = h * 1.15f
        val maxDurationSec = 4.2f
        var lastNanos = 0L

        while (elapsedSec < maxDurationSec) {
            withFrameNanos { frameNanos ->
                if (lastNanos == 0L) {
                    lastNanos = frameNanos
                    return@withFrameNanos
                }
                val dt = ((frameNanos - lastNanos) / 1_000_000_000f).coerceIn(0f, 0.05f)
                lastNanos = frameNanos
                elapsedSec += dt

                val drag = (1f - 1.15f * dt).coerceAtLeast(0.85f)
                var anyVisible = false
                for (p in spawned) {
                    p.vx *= drag
                    p.vy = p.vy * (1f - 0.25f * dt).coerceAtLeast(0.92f) + gravity * dt
                    p.x += p.vx * dt
                    p.y += p.vy * dt
                    p.rotationDeg += p.angularVelocityDeg * dt
                    p.tumblePhase += p.tumbleSpeed * dt
                    if (p.y <= h + 40f) {
                        anyVisible = true
                    }
                }
                frameTick++
                if (!anyVisible && elapsedSec > 0.6f) {
                    elapsedSec = maxDurationSec
                }
            }
        }
    }

    Canvas(
        modifier = modifier
            .fillMaxSize()
            .onSizeChanged { canvasSize = it }
    ) {
        // Read frameTick inside Canvas draw scope so updates don't recompose parent screens.
        @Suppress("UNUSED_VARIABLE")
        val tick = frameTick
        val fadeAlpha = if (elapsedSec > 3.2f) {
            (1f - (elapsedSec - 3.2f) / 1.0f).coerceIn(0f, 1f)
        } else {
            1f
        }
        if (fadeAlpha <= 0f) return@Canvas

        for (p in particles) {
            if (p.y < -40f || p.y > size.height + 40f || p.x < -40f || p.x > size.width + 40f) {
                continue
            }
            val tumbleScaleY = (0.25f + 0.75f * kotlin.math.abs(cos(p.tumblePhase)))
            val color = p.color.copy(alpha = fadeAlpha)
            withTransform({
                translate(left = p.x, top = p.y)
                rotate(degrees = p.rotationDeg, pivot = Offset.Zero)
                scale(scaleX = 1f, scaleY = tumbleScaleY, pivot = Offset.Zero)
            }) {
                if (p.isCircle) {
                    drawCircle(
                        color = color,
                        radius = p.width * 0.45f,
                        center = Offset.Zero
                    )
                } else {
                    drawRect(
                        color = color,
                        topLeft = Offset(-p.width / 2f, -p.height / 2f),
                        size = Size(p.width, p.height)
                    )
                }
            }
        }
    }
}
