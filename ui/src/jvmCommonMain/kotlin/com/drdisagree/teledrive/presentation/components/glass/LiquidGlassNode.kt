package com.drdisagree.teledrive.presentation.components.glass

import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageBitmapConfig
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.RenderEffect
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.positionOnScreen
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.GlobalPositionAwareModifierNode
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.node.requireGraphicsContext
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.ceil
import kotlin.math.min
import kotlin.random.Random

internal class LiquidGlassNode(
    private var backdrop: GlassBackdrop,
    private var style: GlassStyle
) : Modifier.Node(), DrawModifierNode, GlobalPositionAwareModifierNode {

    private var glassLayer: GraphicsLayer? = null
    private var shadowLayer: GraphicsLayer? = null
    private var positionOnScreen = Offset.Zero
    private var effectSpec: GlassEffectSpec? = null
    private var effect: RenderEffect? = null
    private var shapeKey: Any? = null
    private var outline = Path()
    private var highlightKey: Any? = null
    private var highlightBrush: Brush? = null
    private var shadowRadius = -1f
    private var shadowEffect: RenderEffect? = null
    private var shadowKey: Any? = null

    override fun onAttach() {
        val context = requireGraphicsContext()
        glassLayer = context.createGraphicsLayer()
        shadowLayer = context.createGraphicsLayer()
    }

    override fun onDetach() {
        val context = requireGraphicsContext()
        glassLayer?.let(context::releaseGraphicsLayer)
        shadowLayer?.let(context::releaseGraphicsLayer)
        glassLayer = null
        shadowLayer = null
    }

    fun update(backdrop: GlassBackdrop, style: GlassStyle) {
        this.backdrop = backdrop
        this.style = style
        shapeKey = null
        highlightKey = null
        shadowKey = null
        invalidateDraw()
    }

    override fun onGloballyPositioned(coordinates: LayoutCoordinates) {
        val position = coordinates.positionOnScreen()
        if (position != positionOnScreen) {
            positionOnScreen = position
            invalidateDraw()
        }
    }

    override fun ContentDrawScope.draw() {
        if (size.minDimension <= 0f) return drawContent()
        val corner = (style.cornerRadius?.toPx() ?: (size.height / 2f)).coerceAtMost(size.minDimension / 2f)
        updateShape(corner)
        drawShadow(corner)
        drawGlass(corner)
        drawContent()
    }

    private fun DrawScope.updateShape(corner: Float) {
        val key = Triple(size, corner, style)
        if (key == shapeKey) return
        shapeKey = key
        outline = roundedPath(Offset.Zero, corner)
    }

    private fun DrawScope.roundedPath(offset: Offset, corner: Float): Path = Path().apply {
        addRoundRect(
            RoundRect(
                left = offset.x,
                top = offset.y,
                right = offset.x + size.width,
                bottom = offset.y + size.height,
                cornerRadius = CornerRadius(corner)
            )
        )
    }

    private fun DrawScope.drawShadow(corner: Float) {
        val layer = shadowLayer ?: return
        if (style.shadowColor.alpha <= 0f || style.shadowRadius <= 0.dp) return
        val radius = style.shadowRadius.toPx()
        val margin = ceil(radius * 3f).toInt()
        if (radius != shadowRadius) {
            shadowRadius = radius
            shadowEffect = if (radius > 0f && liveRenderEffectBlurSupported) {
                BlurEffect(radius, radius, TileMode.Decal)
            } else {
                null
            }
            shadowKey = null
        }
        val key = Triple(size, corner, style.shadowColor)
        if (key != shadowKey) {
            shadowKey = key
            layer.renderEffect = shadowEffect
            val color = style.shadowColor
            val shapeSize = size
            val topLeft = Offset(margin.toFloat(), margin + style.shadowOffsetY.toPx())
            layer.record(IntSize(size.width.toInt() + margin * 2, size.height.toInt() + margin * 2)) {
                drawRoundRect(
                    color = color,
                    topLeft = topLeft,
                    size = shapeSize,
                    cornerRadius = CornerRadius(corner)
                )
            }
        }
        if (shadowEffect != null) {
            translate(-margin.toFloat(), -margin.toFloat()) { drawLayer(layer) }
        }
    }

    private fun DrawScope.drawGlass(corner: Float) {
        val layer = glassLayer ?: return
        val blurPx = style.blurRadius.toPx()
        val live = liveRenderEffectBlurSupported
        val scale = if (live) {
            GlassTuning.downsampleForBlur(density, blurPx)
        } else {
            // Android 10-11 (API 26-30): hardware bilinear downscale produces soft backdrop frost.
            if (blurPx > 1f) 6f else 1f
        }
        val shift = positionOnScreen - backdrop.origin
        layer.renderEffect = if (live) effectFor(corner, scale) else null
        layer.record(
            IntSize(
                ceil(size.width / scale).toInt().coerceAtLeast(1),
                ceil(size.height / scale).toInt().coerceAtLeast(1)
            )
        ) {
            scale(1f / scale, pivot = Offset.Zero) {
                translate(-shift.x, -shift.y) { drawLayer(backdrop.layer) }
            }
        }

        clipPath(outline) {
            scale(scale, pivot = Offset.Zero) { drawLayer(layer) }

            // 1. Glass tint overlay (#66000000 dark / #D9F2F2F4 light, scaled by user slider)
            val tint = if (live) style.tint else style.fallbackTint
            if (tint.alpha > 0f) {
                drawRect(tint)
            }

            // 2. Optional top-down glass sheen (sheets / cards)
            if (style.sheenAlpha > 0f) {
                val sheenHeight = min(72.dp.toPx(), size.height)
                drawRect(
                    brush = Brush.verticalGradient(
                        0f to Color.White.copy(alpha = style.sheenAlpha),
                        1f to Color.Transparent,
                        startY = 0f,
                        endY = sheenHeight
                    ),
                    size = Size(size.width, sheenHeight)
                )
            }

            // 3. Fine surface grain (~4% luminance noise)
            if (style.grainEnabled) {
                drawRect(
                    brush = noiseBrush,
                    alpha = GlassTuning.NOISE_ALPHA
                )
            }

            // 4. 45-degree additive specular rim highlight (AGSL on API 33+/Skia, linear fallback on 26-32)
            if (style.highlightColor.alpha > 0f) {
                val strokeWidth = style.rimTopWidth.toPx().coerceAtLeast(1f)
                drawPath(
                    path = outline,
                    brush = resolveHighlightBrush(corner),
                    style = Stroke(width = strokeWidth),
                    blendMode = BlendMode.Plus
                )
            }
        }
    }

    private fun DrawScope.resolveHighlightBrush(corner: Float): Brush {
        val key = Triple(size, corner, style.highlightColor)
        val cached = highlightBrush
        if (key == highlightKey && cached != null) return cached
        highlightKey = key
        val computed = glassHighlightBrush(
            width = size.width,
            height = size.height,
            cornerRadius = corner,
            color = style.highlightColor
        ) ?: Brush.verticalGradient(
            0.0f to Color(0x66FFFFFF),
            0.35f to Color(0x14FFFFFF),
            0.70f to Color(0x0AFFFFFF),
            1.0f to Color(0x2EFFFFFF),
            startY = 0f,
            endY = size.height
        )
        highlightBrush = computed
        return computed
    }

    private fun DrawScope.effectFor(corner: Float, scale: Float): RenderEffect? {
        val blurPx = style.blurRadius.toPx()
        val refrHeightPx = GlassTuning.REFRACTION_HEIGHT.toPx()
        val refrAmountPx = GlassTuning.REFRACTION_AMOUNT.toPx()
        val thickness = min(
            refrHeightPx,
            size.minDimension / 2.2f
        ).coerceAtLeast(1f)
        val tint = style.tint
        val sigma = GlassTuning.blurSigma(blurPx / scale)
        val spec = GlassEffectSpec(
            centerX = size.width / 2f / scale,
            centerY = size.height / 2f / scale,
            halfWidth = size.width / 2f / scale,
            halfHeight = size.height / 2f / scale,
            cornerRadius = corner / scale,
            thickness = thickness / scale,
            tintRed = tint.red * tint.alpha,
            tintGreen = tint.green * tint.alpha,
            tintBlue = tint.blue * tint.alpha,
            tintAlpha = tint.alpha,
            blurSigma = sigma,
            saturation = GlassTuning.SATURATION,
            refractIntensity = style.refractIntensity,
            refractionHeight = thickness / scale,
            refractionAmount = min(refrAmountPx, size.minDimension / 2.2f).coerceAtLeast(1f) / scale,
            depthEffect = 1f,
            chromaticAberration = 1f
        )
        if (spec != effectSpec) {
            effectSpec = spec
            effect = liquidGlassEffect(spec)
        }
        return effect
    }

    companion object {
        private val noiseBrush: ShaderBrush by lazy {
            ShaderBrush(ImageShader(createNoiseBitmap(), TileMode.Repeated, TileMode.Repeated))
        }

        private fun createNoiseBitmap(): ImageBitmap {
            val size = 64
            val bitmap = ImageBitmap(size, size, ImageBitmapConfig.Argb8888)
            val canvas = androidx.compose.ui.graphics.Canvas(bitmap)
            val paint = androidx.compose.ui.graphics.Paint()
            val random = Random(7)
            for (y in 0 until size) {
                for (x in 0 until size) {
                    val v = random.nextInt(256) / 255f
                    paint.color = Color(v, v, v, 1f)
                    canvas.drawRect(
                        left = x.toFloat(),
                        top = y.toFloat(),
                        right = x + 1f,
                        bottom = y + 1f,
                        paint = paint
                    )
                }
            }
            return bitmap
        }
    }
}
