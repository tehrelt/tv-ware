package com.tvware.launcher.ui.screens

// Apple-Music-style fluid backdrop: dominant cover colors are baked into a smooth,
// domain-warped palette field, then a small mesh deforms it every frame. Rendering it
// as a textured mesh avoids a GL surface while still giving a real animated gradient.
import android.animation.ValueAnimator
import android.app.ActivityManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Shader
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import java.util.Random
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.sin

private const val MeshColumns = 28
private const val MeshRows = 16
private const val FieldWidth = 320
private const val FieldHeight = 180
private const val LowRamFieldWidth = 256
private const val LowRamFieldHeight = 144
private const val LowRamMeshColumns = 20
private const val LowRamMeshRows = 12
private const val PaletteSize = 6
private const val PaletteBlendMs = 2200
private const val MeshOverscan = 1.12f
private val Tau = (2.0 * PI).toFloat()

private class FluidPalette(val colors: FloatArray, val anchors: FloatArray, val seed: Int)

private class FluidField(val bitmap: Bitmap)

@Composable
internal fun FluidBackground(
    artwork: ImageBitmap?,
    animate: Boolean,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val reducedMotion = remember(context) { !ValueAnimator.areAnimatorsEnabled() }
    val lowRam = remember(context) {
        (context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager)?.isLowRamDevice == true
    }
    val columns = if (lowRam) LowRamMeshColumns else MeshColumns
    val rows = if (lowRam) LowRamMeshRows else MeshRows
    val fieldWidth = if (lowRam) LowRamFieldWidth else FieldWidth
    val fieldHeight = if (lowRam) LowRamFieldHeight else FieldHeight

    var current by remember { mutableStateOf<FluidField?>(null) }
    var previous by remember { mutableStateOf<FluidField?>(null) }
    val blend = remember { Animatable(1f) }
    var phase by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(artwork) {
        val source = artwork ?: return@LaunchedEffect
        val field = withContext(Dispatchers.Default) {
            createFluidField(source.asAndroidBitmap(), fieldWidth, fieldHeight)
        } ?: return@LaunchedEffect
        previous = current
        current = field
        if (previous == null) {
            if (reducedMotion) {
                blend.snapTo(1f)
            } else {
                blend.snapTo(0f)
                blend.animateTo(1f, tween(durationMillis = 700, easing = LinearEasing))
            }
        } else if (reducedMotion) {
            blend.snapTo(1f)
            previous = null
        } else {
            // shortcut: a track change during the blend restarts from the previous target;
            // upgrade to a blended snapshot if rapid skipping ever shows a visible jump.
            blend.snapTo(0f)
            blend.animateTo(1f, tween(durationMillis = PaletteBlendMs, easing = LinearEasing))
            previous = null
        }
    }

    val active = animate && !reducedMotion
    LaunchedEffect(active) {
        if (!active) return@LaunchedEffect
        var lastFrameNanos = 0L
        while (true) {
            withFrameNanos { frameNanos ->
                if (lastFrameNanos != 0L) {
                    // cap the step so a hitch never makes the field jump
                    val delta = (frameNanos - lastFrameNanos).coerceIn(0L, 50_000_000L)
                    phase += delta / 1_000_000_000f
                }
                lastFrameNanos = frameNanos
            }
        }
    }

    val meshPaint = remember { Paint(Paint.FILTER_BITMAP_FLAG) }
    val vertices = remember(columns, rows) { FloatArray((columns + 1) * (rows + 1) * 2) }

    Canvas(modifier) {
        val field = current ?: return@Canvas
        val bitmap = field.bitmap
        if (bitmap.isRecycled) return@Canvas
        val scale = max(size.width / bitmap.width, size.height / bitmap.height) * MeshOverscan
        val width = bitmap.width * scale
        val height = bitmap.height * scale
        val left = (size.width - width) * 0.5f
        val top = (size.height - height) * 0.5f
        fluidMesh(
            vertices = vertices,
            columns = columns,
            rows = rows,
            left = left,
            top = top,
            width = width,
            height = height,
            timeSec = if (reducedMotion) 0f else phase,
        )

        drawIntoCanvas { canvas ->
            val native = canvas.nativeCanvas
            val old = previous
            val mix = blend.value
            if (old != null) {
                meshPaint.alpha = 255
                native.drawBitmapMesh(old.bitmap, columns, rows, vertices, 0, null, 0, meshPaint)
            }
            meshPaint.alpha = (mix * 255f).toInt().coerceIn(0, 255)
            native.drawBitmapMesh(bitmap, columns, rows, vertices, 0, null, 0, meshPaint)
            meshPaint.alpha = 255
        }
    }
}

// Dithering goes above the scrim, otherwise the scrim's own 8-bit gradient bands.
@Composable
internal fun FluidDither(modifier: Modifier = Modifier) {
    val paint = remember {
        Paint().apply {
            isAntiAlias = false
            isFilterBitmap = false
            shader = BitmapShader(createDitherBitmap(), Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
        }
    }
    Canvas(modifier) {
        drawIntoCanvas { canvas ->
            canvas.nativeCanvas.drawRect(0f, 0f, size.width, size.height, paint)
        }
    }
}

internal fun fluidMesh(
    vertices: FloatArray,
    columns: Int,
    rows: Int,
    left: Float,
    top: Float,
    width: Float,
    height: Float,
    timeSec: Float,
) {
    var index = 0
    for (row in 0..rows) {
        val v = row.toFloat() / rows
        for (column in 0..columns) {
            val u = column.toFloat() / columns
            // pin the border so the texture edge never slides into view
            val envelope = if (column == 0 || column == columns || row == 0 || row == rows) {
                0f
            } else {
                (sin(PI * u) * sin(PI * v)).toFloat()
            }

            val dx = 0.60f * sin(Tau * (0.029f * timeSec + 0.85f * u + 0.35f * v) + 1.7f) +
                0.25f * sin(Tau * (-0.017f * timeSec + 0.55f * u - 0.75f * v) + 4.2f) +
                0.15f * cos(Tau * (0.041f * timeSec - 1.15f * u + 0.45f * v) + 2.6f)
            val dy = 0.55f * cos(Tau * (0.023f * timeSec - 0.65f * u + 0.85f * v) + 0.9f) +
                0.28f * sin(Tau * (0.013f * timeSec + 0.9f * u + 0.4f * v) + 3.4f) +
                0.16f * cos(Tau * (0.037f * timeSec + 0.35f * u - 1.0f * v) + 5.1f)

            val swirlX = 0.30f + 0.10f * sin(Tau * 0.019f * timeSec + 1.2f) - u
            val swirlY = 0.35f + 0.12f * cos(Tau * 0.023f * timeSec + 2.0f) - v
            val swirlWeight = 1f / (1f + 18f * (swirlX * swirlX + swirlY * swirlY))
            val swirlX2 = 0.72f + 0.09f * cos(Tau * 0.021f * timeSec + 4.1f) - u
            val swirlY2 = 0.68f + 0.10f * sin(Tau * 0.017f * timeSec + 0.4f) - v
            val swirlWeight2 = 1f / (1f + 22f * (swirlX2 * swirlX2 + swirlY2 * swirlY2))

            val offsetX = (dx + swirlY * swirlWeight * 1.6f - swirlY2 * swirlWeight2 * 1.4f) * envelope * 0.09f
            val offsetY = (dy - swirlX * swirlWeight * 1.6f + swirlX2 * swirlWeight2 * 1.4f) * envelope * 0.09f
            vertices[index++] = left + (u + offsetX) * width
            vertices[index++] = top + (v + offsetY) * height
        }
    }
}

private fun createFluidField(source: Bitmap, width: Int, height: Int): FluidField? {
    val palette = extractFluidPalette(source) ?: return null
    val seed = palette.seed
    val colors = palette.colors
    val anchors = palette.anchors
    val radii = FloatArray(PaletteSize)
    val seedRotation = ((seed and 0xFF) / 255f) * 1.7f
    for (i in 0 until PaletteSize) {
        radii[i] = 0.012f + 0.010f * ((i * 0.381966f + seedRotation) % 1f)
    }

    val pixels = IntArray(width * height)
    val noiseSeed = seed
    var index = 0
    for (y in 0 until height) {
        val v = y.toFloat() / (height - 1)
        for (x in 0 until width) {
            val u = x.toFloat() / (width - 1)
            val warpX = fluidValueNoise(u * 2.4f + 1.7f, v * 2.4f - 3.1f, noiseSeed) - 0.5f
            val warpY = fluidValueNoise(u * 2.4f - 4.3f, v * 2.4f + 2.2f, noiseSeed + 91) - 0.5f
            val su = u + warpX * 0.34f
            val sv = v + warpY * 0.34f

            var r = 0f
            var g = 0f
            var b = 0f
            var weightSum = 0f
            for (i in 0 until PaletteSize) {
                val dx = su - anchors[i * 2]
                val dy = sv - anchors[i * 2 + 1]
                val weight = 1f / (radii[i] + (dx * dx + dy * dy) * 14f)
                r += colors[i * 3] * weight
                g += colors[i * 3 + 1] * weight
                b += colors[i * 3 + 2] * weight
                weightSum += weight
            }
            // a dark ambient component keeps lyrics readable on bright palettes
            val ambient = weightSum * 0.07f
            r += 0.030f * ambient
            g += 0.030f * ambient
            b += 0.040f * ambient
            weightSum += ambient

            val grain = 0.94f + 0.12f * fluidValueNoise(u * 6.5f, v * 6.5f, noiseSeed + 13)
            val rr = (r / weightSum * 255f * grain).toInt().coerceIn(0, 255)
            val gg = (g / weightSum * 255f * grain).toInt().coerceIn(0, 255)
            val bb = (b / weightSum * 255f * grain).toInt().coerceIn(0, 255)
            pixels[index++] = (0xFF shl 24) or (rr shl 16) or (gg shl 8) or bb
        }
    }
    return FluidField(Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888))
}

private fun extractFluidPalette(source: Bitmap): FluidPalette? {
    if (source.isRecycled || source.width <= 0 || source.height <= 0) return null
    val softwareSource = if (source.config == Bitmap.Config.HARDWARE || source.config == null) {
        runCatching { source.copy(Bitmap.Config.ARGB_8888, false) }.getOrNull() ?: return null
    } else {
        source
    }
    val sampleSize = 48
    val sample = runCatching {
        Bitmap.createScaledBitmap(softwareSource, sampleSize, sampleSize, true)
    }.getOrNull() ?: return null
    val pixels = IntArray(sampleSize * sampleSize)
    sample.getPixels(pixels, 0, sampleSize, 0, 0, sampleSize, sampleSize)
    if (sample !== softwareSource) sample.recycle()

    val count = pixels.size
    val red = FloatArray(count)
    val green = FloatArray(count)
    val blue = FloatArray(count)
    val weight = FloatArray(count)
    var seed = 17
    for (i in 0 until count) {
        val color = pixels[i]
        val r = ((color shr 16) and 0xFF) / 255f
        val g = ((color shr 8) and 0xFF) / 255f
        val b = (color and 0xFF) / 255f
        red[i] = r
        green[i] = g
        blue[i] = b
        val maxChannel = max(r, max(g, b))
        val minChannel = minOf(r, g, b)
        val saturation = if (maxChannel > 0f) (maxChannel - minChannel) / maxChannel else 0f
        weight[i] = 0.15f + saturation * saturation * 3.2f + maxChannel * (1f - maxChannel) * 0.5f
        seed = seed * 31 + color
    }

    val centers = FloatArray(PaletteSize * 3)
    var first = 0
    var bestWeight = -1f
    for (i in 0 until count) {
        if (weight[i] > bestWeight) {
            bestWeight = weight[i]
            first = i
        }
    }
    centers[0] = red[first]
    centers[1] = green[first]
    centers[2] = blue[first]

    val nearest = FloatArray(count) { Float.MAX_VALUE }
    for (k in 1 until PaletteSize) {
        val centerIndex = (k - 1) * 3
        var pick = 0
        var pickScore = -1f
        for (i in 0 until count) {
            val dx = red[i] - centers[centerIndex]
            val dy = green[i] - centers[centerIndex + 1]
            val dz = blue[i] - centers[centerIndex + 2]
            val distance = dx * dx + dy * dy + dz * dz
            if (distance < nearest[i]) nearest[i] = distance
            val score = nearest[i] * (0.5f + weight[i])
            if (score > pickScore) {
                pickScore = score
                pick = i
            }
        }
        centers[k * 3] = red[pick]
        centers[k * 3 + 1] = green[pick]
        centers[k * 3 + 2] = blue[pick]
    }

    val sums = FloatArray(PaletteSize * 3)
    val clusterWeight = FloatArray(PaletteSize)
    repeat(8) {
        sums.fill(0f)
        clusterWeight.fill(0f)
        for (i in 0 until count) {
            var pick = 0
            var pickDistance = Float.MAX_VALUE
            for (k in 0 until PaletteSize) {
                val dx = red[i] - centers[k * 3]
                val dy = green[i] - centers[k * 3 + 1]
                val dz = blue[i] - centers[k * 3 + 2]
                val distance = dx * dx + dy * dy + dz * dz
                if (distance < pickDistance) {
                    pickDistance = distance
                    pick = k
                }
            }
            val w = weight[i]
            sums[pick * 3] += red[i] * w
            sums[pick * 3 + 1] += green[i] * w
            sums[pick * 3 + 2] += blue[i] * w
            clusterWeight[pick] += w
        }
        for (k in 0 until PaletteSize) {
            if (clusterWeight[k] > 0f) {
                centers[k * 3] = sums[k * 3] / clusterWeight[k]
                centers[k * 3 + 1] = sums[k * 3 + 1] / clusterWeight[k]
                centers[k * 3 + 2] = sums[k * 3 + 2] / clusterWeight[k]
            }
        }
    }

    val order = (0 until PaletteSize)
        .filter { clusterWeight[it] > 0f }
        .sortedByDescending { clusterWeight[it] }
    if (order.isEmpty()) return null

    val posX = FloatArray(PaletteSize)
    val posY = FloatArray(PaletteSize)
    val posWeight = FloatArray(PaletteSize)
    for (i in 0 until count) {
        var pick = 0
        var pickDistance = Float.MAX_VALUE
        for (k in 0 until PaletteSize) {
            val dx = red[i] - centers[k * 3]
            val dy = green[i] - centers[k * 3 + 1]
            val dz = blue[i] - centers[k * 3 + 2]
            val distance = dx * dx + dy * dy + dz * dz
            if (distance < pickDistance) {
                pickDistance = distance
                pick = k
            }
        }
        val w = weight[i]
        posX[pick] += (i % sampleSize) / (sampleSize - 1f) * w
        posY[pick] += (i / sampleSize) / (sampleSize - 1f) * w
        posWeight[pick] += w
    }

    val seedRotation = ((seed and 0xFF) / 255f) * 1.7f
    val hsv = FloatArray(3)
    val colors = FloatArray(PaletteSize * 3)
    val anchors = FloatArray(PaletteSize * 2)
    for (i in 0 until PaletteSize) {
        val cluster = order.getOrElse(i) { order.last() }
        Color.RGBToHSV(
            (centers[cluster * 3] * 255f).toInt().coerceIn(0, 255),
            (centers[cluster * 3 + 1] * 255f).toInt().coerceIn(0, 255),
            (centers[cluster * 3 + 2] * 255f).toInt().coerceIn(0, 255),
            hsv,
        )
        hsv[1] = (hsv[1] * 1.45f + 0.15f).coerceIn(0f, 1f)
        hsv[2] = hsv[2].coerceIn(0.40f, 0.80f)
        val color = Color.HSVToColor(hsv)
        colors[i * 3] = Color.red(color) / 255f
        colors[i * 3 + 1] = Color.green(color) / 255f
        colors[i * 3 + 2] = Color.blue(color) / 255f

        // keep the cover's spatial color layout, softened by a seeded spread
        val centroidX = if (posWeight[cluster] > 0f) posX[cluster] / posWeight[cluster] else 0.5f
        val centroidY = if (posWeight[cluster] > 0f) posY[cluster] / posWeight[cluster] else 0.5f
        val angle = i * 2.399963f + seedRotation
        val radius = 0.16f + 0.30f * ((i * 0.618034f + 0.17f) % 1f)
        val ringX = 0.5f + cos(angle) * radius
        val ringY = 0.5f + sin(angle) * radius * 0.78f
        anchors[i * 2] = (centroidX * 0.55f + ringX * 0.45f).coerceIn(0.06f, 0.94f)
        anchors[i * 2 + 1] = (centroidY * 0.55f + ringY * 0.45f).coerceIn(0.06f, 0.94f)
    }
    return FluidPalette(colors, anchors, seed and 0x7FFFFFFF)
}

private fun fluidValueNoise(x: Float, y: Float, seed: Int): Float {
    val xi = floor(x).toInt()
    val yi = floor(y).toInt()
    val xf = x - xi
    val yf = y - yi
    val u = xf * xf * (3f - 2f * xf)
    val v = yf * yf * (3f - 2f * yf)
    val a = fluidHash(xi, yi, seed)
    val b = fluidHash(xi + 1, yi, seed)
    val c = fluidHash(xi, yi + 1, seed)
    val d = fluidHash(xi + 1, yi + 1, seed)
    val top = a + (b - a) * u
    val bottom = c + (d - c) * u
    return top + (bottom - top) * v
}

private fun fluidHash(x: Int, y: Int, seed: Int): Float {
    var h = x * 374761393 + y * 668265263 + seed * 1442695041
    h = (h xor (h ushr 13)) * 1274126177
    return ((h xor (h ushr 16)) and 0x7FFFFFFF) / 2147483647f
}

private fun createDitherBitmap(): Bitmap {
    val size = 128
    val random = Random(1234)
    val pixels = IntArray(size * size)
    for (i in pixels.indices) {
        val level = if (random.nextBoolean()) 255 else 0
        val alpha = 1 + random.nextInt(3)
        pixels[i] = (alpha shl 24) or (level shl 16) or (level shl 8) or level
    }
    return Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888)
}
