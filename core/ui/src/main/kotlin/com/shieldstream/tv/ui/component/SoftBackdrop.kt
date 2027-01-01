package com.shieldstream.tv.ui.component

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import coil.compose.AsyncImage
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import coil.size.Scale
import coil.size.Size
import coil.transform.Transformation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.lang.ref.WeakReference
import java.util.Locale

/** Modified build: higher decode size + stronger blur so the softened backdrop blends with the
 * sharp foreground (theme-colour extension) instead of showing blocky low-res banding. */
private const val SoftWidth = 960
private const val SoftHeight = 540

/**
 * Box-blur radius in decoded pixels (three passes). 4 was too soft on the Nokia; 3 keeps shapes
 * readable while still quieting detail behind the rows.
 */
private const val SoftRadius = 12

/**
 * Full-screen backdrop that is blurred once while loading, Muzei-style. The blur runs on Coil's
 * background decoder on a 320×180 bitmap; the result is an ordinary bitmap, so drawing and
 * scrolling cost nothing extra per frame. Avoid GPU `Modifier.blur` for this: it needs API 31 and
 * re-blurs a full-screen layer whenever that layer redraws.
 */
@Composable
fun SoftBackdropImage(url: String, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val request = remember(url) {
        ImageRequest.Builder(context)
            .data(url)
            .size(SoftWidth, SoftHeight)
            .transformations(SoftenTransformation)
            .build()
    }
    AsyncImage(
        model = request,
        contentDescription = null,
        contentScale = ContentScale.Crop,
        modifier = modifier,
    )
}

/**
 * Borderless TV hero stage combining an edge-extended [AmbientBackdropImage] fill with a right-side
 * un-bloated sharp artwork that smoothly feathers into the ambient backdrop and bottom black fade.
 */
@Composable
fun FeatheredBackdropStage(
    heroUrl: String?,
    ambientUrl: String?,
    stageHeight: Dp,
    modifier: Modifier = Modifier,
    heroWidthFraction: Float = 0.62f,
    leftScrimAlpha: Float = 0.74f,
    topPadding: Dp = 0.dp,
    endPadding: Dp = 0.dp,
    verticalBias: Float = -0.05f,
    fadeBottomToBlack: Boolean = true,
) {
    val context = LocalContext.current
    Box(
        modifier
            .fillMaxWidth()
            .height(stageHeight),
    ) {
        if (ambientUrl != null) {
            AmbientBackdropImage(
                url = ambientUrl,
                modifier = Modifier.fillMaxSize(),
            )
        }
        if (heroUrl != null) {
            var settledHeroUrl by remember { mutableStateOf(heroUrl) }
            val activeHeroUrl = settledHeroUrl
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = topPadding, end = endPadding)
                    .fillMaxWidth(heroWidthFraction)
                    .fillMaxHeight()
                    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                    .drawWithContent {
                        drawContent()
                        drawRect(
                            brush = if (endPadding > 0.dp) {
                                Brush.horizontalGradient(
                                    0f to Color.Transparent,
                                    0.28f to Color.White.copy(alpha = 0.65f),
                                    0.45f to Color.White,
                                    0.78f to Color.White,
                                    1f to Color.Transparent,
                                )
                            } else {
                                Brush.horizontalGradient(
                                    0f to Color.Transparent,
                                    0.26f to Color.White.copy(alpha = 0.65f),
                                    0.44f to Color.White,
                                )
                            },
                            blendMode = BlendMode.DstIn,
                        )
                        drawRect(
                            brush = Brush.verticalGradient(
                                0f to if (topPadding > 0.dp) Color.Transparent else Color.White,
                                0.14f to Color.White,
                                0.68f to Color.White,
                                1f to Color.Transparent,
                            ),
                            blendMode = BlendMode.DstIn,
                        )
                    },
            ) {
                if (activeHeroUrl != null) {
                    val settledRequest = remember(activeHeroUrl, context) {
                        ImageRequest.Builder(context)
                            .data(activeHeroUrl)
                            .size(960, 720)
                            .crossfade(false)
                            .build()
                    }
                    AsyncImage(
                        model = settledRequest,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        alignment = BiasAlignment(0f, verticalBias),
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                if (heroUrl != activeHeroUrl) {
                    val heroRequest = remember(heroUrl, context) {
                        ImageRequest.Builder(context)
                            .data(heroUrl)
                            .size(960, 720)
                            .crossfade(false)
                            .build()
                    }
                    AsyncImage(
                        model = heroRequest,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        alignment = BiasAlignment(0f, verticalBias),
                        onSuccess = { settledHeroUrl = heroUrl },
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }
        if (leftScrimAlpha > 0f) {
            Box(
                Modifier.fillMaxSize().background(
                    Brush.horizontalGradient(
                        0f to Color.Black.copy(alpha = leftScrimAlpha),
                        0.38f to Color.Black.copy(alpha = 0.36f),
                        0.72f to Color.Transparent,
                    ),
                ),
            )
        }
        if (fadeBottomToBlack) {
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(
                        0.58f to Color.Transparent,
                        0.96f to Color.Black,
                        1f to Color.Black,
                    ),
                ),
            )
        }
    }
}

/**
 * Edge-extended ambient color wash decoded once on Coil's background thread from a tiny
 * [AmbientSize] bitmap: clamping box-blur smears the poster's edge colors smoothly outward
 * without per-frame GPU blur cost.
 */
@Composable
fun AmbientBackdropImage(
    url: String,
    modifier: Modifier = Modifier,
    onSuccess: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    var settledUrl by remember { mutableStateOf(url) }
    val activeUrl = settledUrl
    Box(modifier) {
        val settledRequest = remember(activeUrl, context) {
            ImageRequest.Builder(context)
                .data(activeUrl)
                .size(AmbientWidth, AmbientHeight)
                .transformations(AmbientTransformation)
                .crossfade(false)
                .build()
        }
        AsyncImage(
            model = settledRequest,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            onSuccess = if (url == activeUrl && onSuccess != null) { { onSuccess() } } else null,
            modifier = Modifier.fillMaxSize(),
        )
        if (url != activeUrl) {
            val nextRequest = remember(url, context) {
                ImageRequest.Builder(context)
                    .data(url)
                    .size(AmbientWidth, AmbientHeight)
                    .transformations(AmbientTransformation)
                    .crossfade(false)
                    .build()
            }
            AsyncImage(
                model = nextRequest,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                onSuccess = {
                    settledUrl = url
                    onSuccess?.invoke()
                },
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

/**
 * Renders the full-screen TV hero backdrop (ambient blurred wash + right-side sharp feathered
 * artwork + horizontal/vertical scrims) baked once on Coil's background thread into a single flat
 * opaque bitmap.
 *
 * Drawing a single opaque bitmap eliminates runtime `CompositingStrategy.Offscreen` FBOs,
 * `BlendMode.DstIn` passes, and multi-layer alpha-blended scrims that saturate low-end TV GPUs
 * (such as Mali-G31 on 1080p Android TVs).
 */
@Composable
fun BakedHeroBackdropImage(
    url: String,
    modifier: Modifier = Modifier,
    stageHeightFraction: Float = 0.78f,
    heroWidthFraction: Float = 0.40f,
    topPaddingFraction: Float = 0.022f,
    endPaddingFraction: Float = 0.075f,
    verticalBias: Float = -0.05f,
    leftScrimAlpha: Float = 0.10f,
    leftScrimMidAlpha: Float = 0.04f,
    bottomScrimAlpha: Float = 0.72f,
    publishForRail: Boolean = false,
) {
    val context = LocalContext.current
    val transformation = remember(
        stageHeightFraction,
        heroWidthFraction,
        topPaddingFraction,
        endPaddingFraction,
        verticalBias,
        leftScrimAlpha,
        leftScrimMidAlpha,
        bottomScrimAlpha,
        url,
    ) {
        BakedHeroBackdropTransformation(
            sourceUrl = url,
            stageHeightFraction = stageHeightFraction,
            heroWidthFraction = heroWidthFraction,
            topPaddingFraction = topPaddingFraction,
            endPaddingFraction = endPaddingFraction,
            verticalBias = verticalBias,
            leftScrimAlpha = leftScrimAlpha,
            leftScrimMidAlpha = leftScrimMidAlpha,
            bottomScrimAlpha = bottomScrimAlpha,
        )
    }
    val memKey = "$url|${transformation.cacheKey}"
    var settledBitmap by remember {
        mutableStateOf<androidx.compose.ui.graphics.ImageBitmap?>(getCachedHeroBitmap(memKey))
    }
    LaunchedEffect(memKey, publishForRail, context) {
        getCachedHeroBitmap(memKey)?.let { cached ->
            settledBitmap = cached
            if (publishForRail) {
                getCachedRailStrips(url)?.let { HeroBackdropSync.publish(url, it) }
            }
            return@LaunchedEffect
        }
        val request = ImageRequest.Builder(context)
            .data(url)
            // Keep vertical 2:3 posters at crisp native width (~640x960 FIT) without decoding oversized 960x1440.
            .size(HeroInputWidth, HeroInputHeight)
            .scale(Scale.FIT)
            .allowHardware(false)
            .transformations(transformation)
            .crossfade(false)
            .build()
        val result = context.imageLoader.execute(request)
        if (result is SuccessResult) {
            val bmp = result.drawable.toBitmap().asImageBitmap()
            putCachedHeroBitmap(memKey, bmp)
            // Swap hero backdrop and left-rail strips on the exact same main-thread turn so there
            // is never a visible split between the sidebar and main artwork.
            if (publishForRail) {
                getCachedRailStrips(url)?.let { HeroBackdropSync.publish(url, it) }
            }
            settledBitmap = bmp
        }
    }
    val bmp = settledBitmap
    if (bmp != null) {
        Image(
            bitmap = bmp,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = modifier,
        )
    }
}

private const val BakedHeroWidth = 1280
private const val BakedHeroHeight = 720
private const val HeroInputWidth = 640
private const val HeroInputHeight = 960
private const val AmbientWidth = 160
private const val AmbientHeight = 90
private const val AmbientRadius = 9

data class RailAmbientStrips(
    val collapsed: androidx.compose.ui.graphics.ImageBitmap,
    val expanded: androidx.compose.ui.graphics.ImageBitmap,
)

/**
 * Shared atomic slot updated by [BakedHeroBackdropImage] on the exact same turn its hero bitmap
 * finishes decoding, keeping [NavRail]'s color-matched frosted strip perfectly synchronized with
 * the main artwork (zero split loading, zero duplicate blur).
 */
object HeroBackdropSync {
    private val _current = MutableStateFlow<Pair<String, RailAmbientStrips>?>(null)
    val current: StateFlow<Pair<String, RailAmbientStrips>?> = _current.asStateFlow()

    internal fun publish(url: String, strips: RailAmbientStrips) {
        _current.value = url to strips
    }
}

// Zero-overhead WeakReference indexes so revisiting a hero swaps on the exact same frame as the title
// without holding extra memory (Coil's MemoryCache remains the single owner of hero bitmaps).
private val bakedHeroWeakCache = object : LinkedHashMap<String, WeakReference<androidx.compose.ui.graphics.ImageBitmap>>(16, 0.75f, true) {
    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, WeakReference<androidx.compose.ui.graphics.ImageBitmap>>?): Boolean = size > 16
}

private val railStripsCache = object : LinkedHashMap<String, RailAmbientStrips>(12, 0.75f, true) {
    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, RailAmbientStrips>?): Boolean = size > 12
}

private fun getCachedHeroBitmap(key: String): androidx.compose.ui.graphics.ImageBitmap? = synchronized(bakedHeroWeakCache) {
    bakedHeroWeakCache[key]?.get()
}

private fun putCachedHeroBitmap(key: String, bitmap: androidx.compose.ui.graphics.ImageBitmap) = synchronized(bakedHeroWeakCache) {
    bakedHeroWeakCache[key] = WeakReference(bitmap)
}

private fun getCachedRailStrips(url: String): RailAmbientStrips? = synchronized(railStripsCache) {
    railStripsCache[url]
}

private fun putCachedRailStrips(url: String, strips: RailAmbientStrips) = synchronized(railStripsCache) {
    railStripsCache[url] = strips
}

private fun fmtFrac(v: Float): String = String.format(Locale.US, "%.3f", v)

private class BakedHeroBackdropTransformation(
    private val sourceUrl: String,
    private val stageHeightFraction: Float,
    private val heroWidthFraction: Float,
    private val topPaddingFraction: Float,
    private val endPaddingFraction: Float,
    private val verticalBias: Float,
    private val leftScrimAlpha: Float,
    private val leftScrimMidAlpha: Float,
    private val bottomScrimAlpha: Float,
) : Transformation {
    override val cacheKey: String =
        "bakedHero-$BakedHeroWidth-$BakedHeroHeight-" +
            "${fmtFrac(stageHeightFraction)}-${fmtFrac(heroWidthFraction)}-" +
            "${fmtFrac(topPaddingFraction)}-${fmtFrac(endPaddingFraction)}-" +
            "${fmtFrac(verticalBias)}-${fmtFrac(leftScrimAlpha)}-" +
            "${fmtFrac(leftScrimMidAlpha)}-${fmtFrac(bottomScrimAlpha)}"

    private val filterPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)

    override suspend fun transform(input: Bitmap, size: Size): Bitmap {
        val safeInput = if (input.config == Bitmap.Config.HARDWARE) {
            input.copy(Bitmap.Config.ARGB_8888, false)
        } else {
            input
        }
        val out = Bitmap.createBitmap(BakedHeroWidth, BakedHeroHeight, Bitmap.Config.RGB_565)
        val canvas = Canvas(out)

        // 1. Blurred ambient wash computed at 160x90 (9x fewer pixels than 480x270) and bilinearly upscaled.
        // Also derive both tiny (54x90, ~19 KB) pre-feathered rail strips from the same blur pass so
        // NavRail updates atomically with the main backdrop with zero split loading.
        val ambient = buildAmbientBitmap(safeInput)
        val collapsedStrip = buildFeatheredRailStrip(
            ambient = ambient,
            featherStartFraction = 54f / 136f,
            topScrimAlpha = 0.14f,
            midScrimAlpha = 0.44f,
            bottomScrimAlpha = 0.72f,
            frostAlpha = 0.06f,
        ).asImageBitmap()
        val expandedStrip = buildFeatheredRailStrip(
            ambient = ambient,
            featherStartFraction = 216f / 316f,
            topScrimAlpha = 0.14f,
            midScrimAlpha = 0.44f,
            bottomScrimAlpha = 0.72f,
            frostAlpha = 0.10f,
        ).asImageBitmap()
        putCachedRailStrips(sourceUrl, RailAmbientStrips(collapsed = collapsedStrip, expanded = expandedStrip))
        canvas.drawBitmap(ambient, null, Rect(0, 0, BakedHeroWidth, BakedHeroHeight), filterPaint)
        ambient.recycle()

        // 2. Right-side sharp hero artwork pre-feathered directly into an off-thread Bitmap (no runtime GPU FBO).
        val stageH = (BakedHeroHeight * stageHeightFraction).toInt().coerceIn(1, BakedHeroHeight)
        val topPad = (BakedHeroHeight * topPaddingFraction).toInt().coerceIn(0, stageH - 1)
        val endPad = (BakedHeroWidth * endPaddingFraction).toInt().coerceIn(0, BakedHeroWidth - 1)
        val heroW = (BakedHeroWidth * heroWidthFraction).toInt().coerceIn(1, BakedHeroWidth)
        val heroH = (stageH - topPad).coerceAtLeast(1)
        val heroLeft = (BakedHeroWidth - endPad - heroW).coerceAtLeast(0)

        val heroBitmap = Bitmap.createBitmap(heroW, heroH, Bitmap.Config.ARGB_8888)
        val heroCanvas = Canvas(heroBitmap)
        val srcRect = centerCropRect(safeInput.width, safeInput.height, heroW, heroH, verticalBias)
        heroCanvas.drawBitmap(safeInput, srcRect, Rect(0, 0, heroW, heroH), filterPaint)

        val maskPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG).apply {
            xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
        }
        maskPaint.shader = if (endPad > 0) {
            LinearGradient(
                0f, 0f, heroW.toFloat(), 0f,
                intArrayOf(0x00FFFFFF, 0xA6FFFFFF.toInt(), 0xFFFFFFFF.toInt(), 0xFFFFFFFF.toInt(), 0x00FFFFFF),
                floatArrayOf(0f, 0.28f, 0.45f, 0.78f, 1f),
                Shader.TileMode.CLAMP,
            )
        } else {
            LinearGradient(
                0f, 0f, heroW.toFloat(), 0f,
                intArrayOf(0x00FFFFFF, 0xA6FFFFFF.toInt(), 0xFFFFFFFF.toInt()),
                floatArrayOf(0f, 0.26f, 0.44f),
                Shader.TileMode.CLAMP,
            )
        }
        heroCanvas.drawRect(0f, 0f, heroW.toFloat(), heroH.toFloat(), maskPaint)

        val topColor = if (topPad > 0) 0x00FFFFFF else 0xFFFFFFFF.toInt()
        maskPaint.shader = LinearGradient(
            0f, 0f, 0f, heroH.toFloat(),
            intArrayOf(topColor, 0xFFFFFFFF.toInt(), 0xFFFFFFFF.toInt(), 0x00FFFFFF),
            floatArrayOf(0f, 0.14f, 0.68f, 1f),
            Shader.TileMode.CLAMP,
        )
        heroCanvas.drawRect(0f, 0f, heroW.toFloat(), heroH.toFloat(), maskPaint)

        canvas.drawBitmap(heroBitmap, heroLeft.toFloat(), topPad.toFloat(), filterPaint)
        heroBitmap.recycle()

        // 3. Bake left horizontal scrim and full vertical scrim directly into the opaque output bitmap.
        val scrimPaint = Paint(Paint.DITHER_FLAG)
        if (leftScrimAlpha > 0f) {
            scrimPaint.shader = LinearGradient(
                0f, 0f, BakedHeroWidth.toFloat(), 0f,
                intArrayOf(
                    argbBlack(leftScrimAlpha),
                    argbBlack(leftScrimMidAlpha),
                    0x00000000,
                ),
                floatArrayOf(0f, 0.32f, 0.56f),
                Shader.TileMode.CLAMP,
            )
            canvas.drawRect(0f, 0f, BakedHeroWidth.toFloat(), BakedHeroHeight.toFloat(), scrimPaint)
        }
        scrimPaint.shader = LinearGradient(
            0f, 0f, 0f, BakedHeroHeight.toFloat(),
            intArrayOf(
                argbBlack(0.14f),
                argbBlack(0.44f),
                argbBlack(bottomScrimAlpha),
            ),
            floatArrayOf(0f, 0.52f, 1f),
            Shader.TileMode.CLAMP,
        )
        canvas.drawRect(0f, 0f, BakedHeroWidth.toFloat(), BakedHeroHeight.toFloat(), scrimPaint)

        if (safeInput !== input) safeInput.recycle()
        return out
    }
}

private fun argbBlack(alpha: Float): Int = ((alpha.coerceIn(0f, 1f) * 255f).toInt() shl 24)

private fun centerCropRect(srcW: Int, srcH: Int, dstW: Int, dstH: Int, verticalBias: Float): Rect {
    val srcAspect = srcW.toFloat() / srcH.coerceAtLeast(1)
    val dstAspect = dstW.toFloat() / dstH.coerceAtLeast(1)
    return if (srcAspect > dstAspect) {
        val cropW = (srcH * dstAspect).toInt().coerceIn(1, srcW)
        val left = (srcW - cropW) / 2
        Rect(left, 0, left + cropW, srcH)
    } else {
        val cropH = (srcW / dstAspect).toInt().coerceIn(1, srcH)
        val biasFraction = ((verticalBias + 1f) * 0.5f).coerceIn(0f, 1f)
        val top = ((srcH - cropH) * biasFraction).toInt().coerceIn(0, (srcH - cropH).coerceAtLeast(0))
        Rect(0, top, srcW, top + cropH)
    }
}

private val ambientThreadBuffers = object : ThreadLocal<Pair<IntArray, IntArray>>() {
    override fun initialValue(): Pair<IntArray, IntArray> =
        IntArray(AmbientWidth * AmbientHeight) to IntArray(AmbientWidth * AmbientHeight)
}

private fun buildAmbientBitmap(input: Bitmap): Bitmap {
    val safe = if (input.config == Bitmap.Config.HARDWARE) {
        input.copy(Bitmap.Config.ARGB_8888, false)
    } else {
        input
    }
    val scaled = if (safe.width == AmbientWidth && safe.height == AmbientHeight) {
        safe
    } else {
        Bitmap.createScaledBitmap(safe, AmbientWidth, AmbientHeight, true)
    }
    val (pixels, scratch) = ambientThreadBuffers.get()!!
    scaled.getPixels(pixels, 0, AmbientWidth, 0, 0, AmbientWidth, AmbientHeight)
    if (scaled !== safe) scaled.recycle()
    if (safe !== input) safe.recycle()
    boxBlurWithScratch(pixels, scratch, AmbientWidth, AmbientHeight, AmbientRadius, passes = 3)
    val output = Bitmap.createBitmap(AmbientWidth, AmbientHeight, Bitmap.Config.ARGB_8888)
    output.setPixels(pixels, 0, AmbientWidth, 0, 0, AmbientWidth, AmbientHeight)
    return output
}

/**
 * Tiny pre-feathered left-rail ambient strip (`56×90` ARGB_8888, ~20 KB) so [NavRail] can draw its
 * live color-matched frosted edge with a single standard alpha-blended blit — zero Offscreen FBO,
 * zero `BlendMode.DstIn`, zero `GradientCache` churn.
 */
@Composable
fun FeatheredRailAmbientImage(
    url: String,
    modifier: Modifier = Modifier,
    featherStartFraction: Float = 0.68f,
    topScrimAlpha: Float = 0.14f,
    midScrimAlpha: Float = 0.44f,
    bottomScrimAlpha: Float = 0.72f,
    frostAlpha: Float = 0.10f,
    onReady: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val transformation = remember(featherStartFraction, topScrimAlpha, midScrimAlpha, bottomScrimAlpha, frostAlpha) {
        RailAmbientTransformation(featherStartFraction, topScrimAlpha, midScrimAlpha, bottomScrimAlpha, frostAlpha)
    }
    var settledBitmap by remember { mutableStateOf<androidx.compose.ui.graphics.ImageBitmap?>(null) }
    LaunchedEffect(url, transformation, context) {
        val request = ImageRequest.Builder(context)
            .data(url)
            .size(AmbientWidth, AmbientHeight)
            .allowHardware(false)
            .transformations(transformation)
            .crossfade(false)
            .build()
        val result = context.imageLoader.execute(request)
        if (result is SuccessResult) {
            settledBitmap = result.drawable.toBitmap().asImageBitmap()
            onReady?.invoke()
        }
    }
    val bmp = settledBitmap
    if (bmp != null) {
        Image(
            bitmap = bmp,
            contentDescription = null,
            contentScale = ContentScale.FillBounds,
            modifier = modifier,
        )
    }
}

private const val RailStripWidth = 54

private class RailAmbientTransformation(
    private val featherStartFraction: Float,
    private val topScrimAlpha: Float,
    private val midScrimAlpha: Float,
    private val bottomScrimAlpha: Float,
    private val frostAlpha: Float,
) : Transformation {
    override val cacheKey: String =
        "railAmbient-$RailStripWidth-$AmbientHeight-${fmtFrac(featherStartFraction)}-${fmtFrac(frostAlpha)}"

    override suspend fun transform(input: Bitmap, size: Size): Bitmap {
        val ambient = buildAmbientBitmap(input)
        return buildFeatheredRailStrip(
            ambient = ambient,
            featherStartFraction = featherStartFraction,
            topScrimAlpha = topScrimAlpha,
            midScrimAlpha = midScrimAlpha,
            bottomScrimAlpha = bottomScrimAlpha,
            frostAlpha = frostAlpha,
        ).also { ambient.recycle() }
    }
}

private fun buildFeatheredRailStrip(
    ambient: Bitmap,
    featherStartFraction: Float,
    topScrimAlpha: Float,
    midScrimAlpha: Float,
    bottomScrimAlpha: Float,
    frostAlpha: Float,
): Bitmap {
    val strip = Bitmap.createBitmap(RailStripWidth, AmbientHeight, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(strip)
    val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
    canvas.drawBitmap(
        ambient,
        Rect(0, 0, RailStripWidth, AmbientHeight),
        RectF(0f, 0f, RailStripWidth.toFloat(), AmbientHeight.toFloat()),
        paint,
    )

    // Vertical darkening scrim + subtle white frost tint baked directly on CPU.
    val scrim = Paint(Paint.DITHER_FLAG)
    scrim.shader = LinearGradient(
        0f, 0f, 0f, AmbientHeight.toFloat(),
        intArrayOf(argbBlack(topScrimAlpha), argbBlack(midScrimAlpha), argbBlack(bottomScrimAlpha)),
        floatArrayOf(0f, 0.52f, 1f),
        Shader.TileMode.CLAMP,
    )
    canvas.drawRect(0f, 0f, RailStripWidth.toFloat(), AmbientHeight.toFloat(), scrim)

    if (frostAlpha > 0.001f) {
        val peak = (frostAlpha * 255f).toInt().coerceIn(0, 255)
        val mid = (frostAlpha * 0.5f * 255f).toInt().coerceIn(0, 255)
        scrim.shader = LinearGradient(
            0f, 0f, RailStripWidth.toFloat(), 0f,
            intArrayOf((peak shl 24) or 0x00FFFFFF, (mid shl 24) or 0x00FFFFFF, 0x00FFFFFF),
            floatArrayOf(0f, 0.65f, 1f),
            Shader.TileMode.CLAMP,
        )
        canvas.drawRect(0f, 0f, RailStripWidth.toFloat(), AmbientHeight.toFloat(), scrim)
    }

    // Bake smooth horizontal alpha feather straight into pixels (zero runtime DstIn / FBO).
    val rowPixels = IntArray(RailStripWidth * AmbientHeight)
    strip.getPixels(rowPixels, 0, RailStripWidth, 0, 0, RailStripWidth, AmbientHeight)
    val start = featherStartFraction.coerceIn(0f, 0.99f)
    val span = (1f - start).coerceAtLeast(0.01f)
    val alphaLut = IntArray(RailStripWidth) { x ->
        val fx = x.toFloat() / (RailStripWidth - 1).coerceAtLeast(1)
        val a = if (fx <= start) {
            1f
        } else {
            val t = ((fx - start) / span).coerceIn(0f, 1f)
            val inv = 1f - t
            inv * inv
        }
        (a * 255f).toInt().coerceIn(0, 255)
    }
    for (y in 0 until AmbientHeight) {
        val base = y * RailStripWidth
        for (x in 0 until RailStripWidth) {
            val px = rowPixels[base + x]
            val outA = (((px ushr 24) * alphaLut[x]) + 127) / 255
            rowPixels[base + x] = (outA shl 24) or (px and 0x00FFFFFF)
        }
    }
    strip.setPixels(rowPixels, 0, RailStripWidth, 0, 0, RailStripWidth, AmbientHeight)
    return strip
}

private object AmbientTransformation : Transformation {
    override val cacheKey: String = "ambient-$AmbientWidth-$AmbientRadius-8888"

    override suspend fun transform(input: Bitmap, size: Size): Bitmap = buildAmbientBitmap(input)
}

private object SoftenTransformation : Transformation {
    override val cacheKey: String = "soften-$SoftWidth-$SoftRadius-565"

    override suspend fun transform(input: Bitmap, size: Size): Bitmap {
        val source = if (input.width > SoftWidth) {
            val height = (input.height * SoftWidth.toFloat() / input.width).toInt().coerceAtLeast(1)
            Bitmap.createScaledBitmap(input, SoftWidth, height, true)
        } else {
            input
        }
        val width = source.width
        val height = source.height
        val pixels = IntArray(width * height)
        val scratch = IntArray(pixels.size)
        source.getPixels(pixels, 0, width, 0, 0, width, height)
        val hasAlpha = source.hasAlpha()
        if (source !== input) source.recycle()
        boxBlurWithScratch(pixels, scratch, width, height, SoftRadius, passes = 3)
        val config = if (hasAlpha) Bitmap.Config.ARGB_8888 else Bitmap.Config.RGB_565
        val output = Bitmap.createBitmap(width, height, config)
        output.setPixels(pixels, 0, width, 0, 0, width, height)
        return output
    }
}

/**
 * Approximates a Gaussian blur with [passes] horizontal and vertical box blurs. Edges clamp, so
 * the borders do not darken. Operates in place on ARGB pixels.
 */
internal fun boxBlur(pixels: IntArray, width: Int, height: Int, radius: Int, passes: Int = 3) {
    if (radius <= 0 || width <= 0 || height <= 0) return
    val scratch = IntArray(pixels.size)
    boxBlurWithScratch(pixels, scratch, width, height, radius, passes)
}

private fun boxBlurWithScratch(
    pixels: IntArray,
    scratch: IntArray,
    width: Int,
    height: Int,
    radius: Int,
    passes: Int = 3,
) {
    if (radius <= 0 || width <= 0 || height <= 0) return
    repeat(passes) {
        blurLine(pixels, scratch, lines = height, length = width, lineStride = width, step = 1, radius = radius)
        blurLine(scratch, pixels, lines = width, length = height, lineStride = 1, step = width, radius = radius)
    }
}

private fun blurLine(src: IntArray, dst: IntArray, lines: Int, length: Int, lineStride: Int, step: Int, radius: Int) {
    val window = radius * 2 + 1
    val last = length - 1
    for (line in 0 until lines) {
        val base = line * lineStride
        var a = 0
        var r = 0
        var g = 0
        var b = 0
        for (k in -radius..radius) {
            val p = src[base + k.coerceIn(0, last) * step]
            a += p ushr 24
            r += (p shr 16) and 0xFF
            g += (p shr 8) and 0xFF
            b += p and 0xFF
        }
        for (i in 0..last) {
            dst[base + i * step] = ((a / window) shl 24) or ((r / window) shl 16) or ((g / window) shl 8) or (b / window)
            val out = src[base + (i - radius).coerceIn(0, last) * step]
            val enter = src[base + (i + radius + 1).coerceIn(0, last) * step]
            a += (enter ushr 24) - (out ushr 24)
            r += ((enter shr 16) and 0xFF) - ((out shr 16) and 0xFF)
            g += ((enter shr 8) and 0xFF) - ((out shr 8) and 0xFF)
            b += (enter and 0xFF) - (out and 0xFF)
        }
    }
}
