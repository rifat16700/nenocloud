package com.drdisagree.teledrive.presentation.components.glass

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.RenderEffect
import android.graphics.RenderNode
import android.graphics.Shader
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.view.PixelCopy
import android.view.View
import android.view.Window
import android.view.WindowManager
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.DialogWindowProvider
import com.drdisagree.teledrive.presentation.theme.ColorOsStyle
import com.drdisagree.teledrive.presentation.theme.LocalColorOsMode
import com.drdisagree.teledrive.presentation.theme.LocalPureBlack
import java.util.Random
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

@Composable
actual fun WindowGlassBackdrop(
    modifier: Modifier,
    cornerRadius: Dp,
    topCornersOnly: Boolean,
    showSheen: Boolean,
    tintOverride: Color
) {
    val enabled = LocalColorOsMode.current
    val dark = ColorOsStyle.isDark()
    val pureBlack = LocalPureBlack.current
    val intensity = ColorOsStyle.glassIntensity()
    val blurFraction = ColorOsStyle.glassBlurFraction()
    val fallback = ColorOsStyle.sheetContainerColor()
    val view = LocalView.current

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        SideEffect {
            applyBehindBlur(view, enabled && blurFraction > 0.01f, blurFraction)
        }
    }

    val tintArgb = when {
        tintOverride != Color.Unspecified -> tintOverride.toArgb()
        !enabled -> fallback.toArgb()
        pureBlack && dark -> {
            val alpha = ((0.88f - 0.23f * intensity).coerceIn(0.60f, 0.90f) * 255f).roundToInt()
            android.graphics.Color.argb(alpha, 0, 0, 0)
        }
        dark -> {
            val alpha = ((0.84f - 0.25f * intensity).coerceIn(0.52f, 0.86f) * 255f).roundToInt()
            android.graphics.Color.argb(alpha, 0, 0, 0)
        }
        else -> {
            val alpha = ((0.94f - 0.16f * intensity).coerceIn(0.70f, 0.95f) * 255f).roundToInt()
            android.graphics.Color.argb(alpha, 255, 255, 255)
        }
    }

    AndroidView(
        modifier = modifier,
        factory = { context -> SheetGlassBackdropView(context) },
        update = { backdropView ->
            backdropView.configure(
                glassEnabled = enabled,
                dark = dark,
                cornerDp = cornerRadius.value,
                topCornersOnly = topCornersOnly,
                showSheen = showSheen,
                tintArgb = tintArgb,
                blurFraction = blurFraction
            )
        }
    )
}

@RequiresApi(Build.VERSION_CODES.S)
private fun applyBehindBlur(view: View, active: Boolean, blurFraction: Float) {
    try {
        val density = view.resources.displayMetrics.density
        val blurPx = if (active) (10f * density * blurFraction).roundToInt().coerceAtLeast(1) else 0

        val dialogWindow = (view.parent as? DialogWindowProvider)?.window
            ?: (view.context as? DialogWindowProvider)?.window
            ?: (generateSequence(view.parent) { (it as? View)?.parent }
                .mapNotNull { it as? DialogWindowProvider }
                .firstOrNull()?.window)

        if (dialogWindow != null) {
            if (active) {
                dialogWindow.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
                dialogWindow.attributes = dialogWindow.attributes.apply {
                    blurBehindRadius = blurPx
                }
            } else {
                dialogWindow.clearFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
                dialogWindow.attributes = dialogWindow.attributes.apply {
                    blurBehindRadius = 0
                }
            }
        }

        val root = view.rootView
        val rootParams = root?.layoutParams as? WindowManager.LayoutParams
        if (rootParams != null) {
            val wm = root.context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
            if (active) {
                rootParams.flags = rootParams.flags or WindowManager.LayoutParams.FLAG_BLUR_BEHIND
                rootParams.blurBehindRadius = blurPx
            } else {
                rootParams.flags = rootParams.flags and WindowManager.LayoutParams.FLAG_BLUR_BEHIND.inv()
                rootParams.blurBehindRadius = 0
            }
            wm?.updateViewLayout(root, rootParams)
        }
    } catch (_: Throwable) {
    }
}

private class SheetGlassBackdropView(context: Context) : View(context) {
    private val density = resources.displayMetrics.density
    private val pagePaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val tintPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val fallbackPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val sheenPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = max(1f, density)
    }
    private val grainPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = BitmapShader(noiseBitmap(), Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
        alpha = 10
    }
    private val rect = RectF()
    private val clipPath = Path()
    private val shaderMatrix = Matrix()
    private val loc = IntArray(2)
    private var radii = FloatArray(8)

    private var glassEnabled = true
    private var dark = true
    private var cornerPx = 28f * density
    private var topCornersOnly = false
    private var showSheen = true
    private var tintArgb = 0xA6000000.toInt()
    private var blurFraction = 0.65f

    private var pageShader: BitmapShader? = null
    private var pageOrigin = IntArray(2)
    private var pageScaleX = 1f
    private var pageScaleY = 1f
    private var copyRequested = false
    private var drawnX = Int.MIN_VALUE
    private var drawnY = Int.MIN_VALUE

    private var blurNode: RenderNode? = null
    private var blurEffectBlurPx = -1f

    private val preDrawListener = android.view.ViewTreeObserver.OnPreDrawListener {
        getLocationOnScreen(loc)
        if (loc[0] != drawnX || loc[1] != drawnY) {
            invalidate()
        }
        true
    }

    init {
        setWillNotDraw(false)
        pagePaint.colorFilter = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(1.4f) })
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            blurNode = RenderNode("SheetGlassBackdrop")
        }
    }

    fun configure(
        glassEnabled: Boolean,
        dark: Boolean,
        cornerDp: Float,
        topCornersOnly: Boolean,
        showSheen: Boolean,
        tintArgb: Int,
        blurFraction: Float
    ) {
        val cornerChanged = this.cornerPx != cornerDp * density || this.topCornersOnly != topCornersOnly
        val blurChanged = this.blurFraction != blurFraction || this.glassEnabled != glassEnabled
        this.glassEnabled = glassEnabled
        this.dark = dark
        this.cornerPx = cornerDp * density
        this.topCornersOnly = topCornersOnly
        this.showSheen = showSheen
        this.tintArgb = tintArgb
        this.blurFraction = blurFraction

        tintPaint.color = tintArgb
        fallbackPaint.color = if (dark) {
            android.graphics.Color.argb(232, 16, 17, 21)
        } else {
            android.graphics.Color.argb(242, 246, 247, 250)
        }
        rimPaint.color = if (dark) 0x3DFFFFFF else 0x1F000000

        if (cornerChanged || radii[0] != cornerPx) {
            radii = if (topCornersOnly) {
                floatArrayOf(cornerPx, cornerPx, cornerPx, cornerPx, 0f, 0f, 0f, 0f)
            } else {
                FloatArray(8) { cornerPx }
            }
            updateShaders(width, height)
        }
        if (blurChanged && glassEnabled && !copyRequested) {
            requestPageCopy()
        }
        if (blurChanged) {
            blurEffectBlurPx = -1f
        }
        invalidate()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        viewTreeObserver.addOnPreDrawListener(preDrawListener)
        if (glassEnabled && pageShader == null) {
            requestPageCopy()
        }
    }

    override fun onDetachedFromWindow() {
        viewTreeObserver.removeOnPreDrawListener(preDrawListener)
        copyRequested = false
        super.onDetachedFromWindow()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        updateShaders(w, h)
        if (glassEnabled && pageShader == null && !copyRequested && w > 0 && h > 0) {
            requestPageCopy()
        }
    }

    private fun updateShaders(w: Int, h: Int) {
        if (w <= 0 || h <= 0) return
        val sheenColor = if (dark) 0x1AFFFFFF else 0x80FFFFFF.toInt()
        val sheenHeight = min(72f * density, h.toFloat()).coerceAtLeast(1f)
        sheenPaint.shader = LinearGradient(
            0f,
            0f,
            0f,
            sheenHeight,
            sheenColor,
            0,
            Shader.TileMode.CLAMP
        )
    }

    private fun requestPageCopy() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val activity = findActivity(context) ?: return
        val pageWindow: Window = activity.window ?: return
        val decor = pageWindow.peekDecorView() ?: return
        val pageW = decor.width
        val pageH = decor.height
        if (pageW <= 0 || pageH <= 0) return

        copyRequested = true
        val scale = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) SCALE_GPU else SCALE_CPU
        val w = max(1, pageW / scale)
        val h = max(1, pageH / scale)
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val origin = IntArray(2)
        decor.getLocationOnScreen(origin)

        try {
            PixelCopy.request(pageWindow, bitmap, { result ->
                if (result == PixelCopy.SUCCESS) {
                    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S && blurFraction > 0.02f) {
                        val radius = max(1, (3f * blurFraction).roundToInt())
                        boxBlur(bitmap, radius)
                    }
                    MAIN_HANDLER.post {
                        pageOrigin = origin
                        pageScaleX = pageW / bitmap.width.toFloat()
                        pageScaleY = pageH / bitmap.height.toFloat()
                        pageShader = BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).also {
                            pagePaint.shader = it
                        }
                        invalidate()
                    }
                } else {
                    MAIN_HANDLER.post { copyRequested = false }
                }
            }, workerHandler())
        } catch (_: Throwable) {
            copyRequested = false
        }
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        getLocationOnScreen(loc)
        drawnX = loc[0]
        drawnY = loc[1]

        rect.set(0f, 0f, w, h)
        clipPath.rewind()
        clipPath.addRoundRect(rect, radii, Path.Direction.CW)

        val save = canvas.save()
        canvas.clipPath(clipPath)

        val shader = pageShader
        if (!glassEnabled) {
            canvas.drawRect(rect, tintPaint)
        } else if (shader == null) {
            canvas.drawRect(rect, fallbackPaint)
        } else {
            shaderMatrix.setScale(pageScaleX, pageScaleY)
            shaderMatrix.postTranslate(
                (pageOrigin[0] - loc[0]).toFloat(),
                (pageOrigin[1] - loc[1]).toFloat()
            )
            shader.setLocalMatrix(shaderMatrix)

            val node = blurNode
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && node != null && canvas.isHardwareAccelerated && blurFraction > 0.01f) {
                val targetBlur = (47f / SCALE_GPU) * blurFraction.coerceIn(0.05f, 1.35f)
                if (targetBlur != blurEffectBlurPx) {
                    blurEffectBlurPx = targetBlur
                    node.setRenderEffect(
                        RenderEffect.createBlurEffect(
                            targetBlur,
                            targetBlur,
                            Shader.TileMode.CLAMP
                        )
                    )
                }
                node.setPosition(0, 0, ceil(w / SCALE_GPU).toInt().coerceAtLeast(1), ceil(h / SCALE_GPU).toInt().coerceAtLeast(1))
                node.pivotX = 0f
                node.pivotY = 0f
                node.scaleX = SCALE_GPU.toFloat()
                node.scaleY = SCALE_GPU.toFloat()
                val rec = node.beginRecording()
                rec.scale(1f / SCALE_GPU, 1f / SCALE_GPU)
                rec.drawRect(rect, pagePaint)
                node.endRecording()
                canvas.drawRenderNode(node)
            } else {
                canvas.drawRect(rect, pagePaint)
            }

            canvas.drawRect(rect, tintPaint)
            canvas.drawRect(rect, grainPaint)
        }

        if (glassEnabled && showSheen) {
            val sheenH = min(72f * density, h)
            canvas.drawRect(0f, 0f, w, sheenH, sheenPaint)
        }

        canvas.restoreToCount(save)

        if (glassEnabled) {
            val halfStroke = rimPaint.strokeWidth * 0.5f
            rect.inset(halfStroke, halfStroke)
            clipPath.rewind()
            clipPath.addRoundRect(rect, radii, Path.Direction.CW)
            canvas.drawPath(clipPath, rimPaint)
        }
    }

    companion object {
        private const val SCALE_GPU = 4
        private const val SCALE_CPU = 8
        private val MAIN_HANDLER = Handler(Looper.getMainLooper())
        @Volatile
        private var worker: Handler? = null
        @Volatile
        private var sNoise: Bitmap? = null

        private fun workerHandler(): Handler {
            worker?.let { return it }
            synchronized(this) {
                worker?.let { return it }
                val thread = HandlerThread("SheetGlassWorker").apply { start() }
                return Handler(thread.looper).also { worker = it }
            }
        }

        private fun noiseBitmap(): Bitmap {
            sNoise?.let { return it }
            val size = 96
            val px = IntArray(size * size)
            val random = Random(7)
            for (i in px.indices) {
                val v = random.nextInt(256)
                px[i] = 0xFF000000.toInt() or (v shl 16) or (v shl 8) or v
            }
            return Bitmap.createBitmap(px, size, size, Bitmap.Config.ARGB_8888).also { sNoise = it }
        }

        private fun findActivity(context: Context): Activity? {
            var ctx: Context? = context
            while (ctx is ContextWrapper) {
                if (ctx is Activity) return ctx
                ctx = ctx.baseContext
            }
            return null
        }

        private fun boxBlur(bitmap: Bitmap, radius: Int) {
            val w = bitmap.width
            val h = bitmap.height
            val a = IntArray(w * h)
            val b = IntArray(w * h)
            bitmap.getPixels(a, 0, w, 0, 0, w, h)
            for (pass in 0 until 3) {
                boxPass(a, b, w, h, radius, horizontal = true)
                boxPass(b, a, w, h, radius, horizontal = false)
            }
            bitmap.setPixels(a, 0, w, 0, 0, w, h)
        }

        private fun boxPass(src: IntArray, dst: IntArray, w: Int, h: Int, r: Int, horizontal: Boolean) {
            val lines = if (horizontal) h else w
            val len = if (horizontal) w else h
            val step = if (horizontal) 1 else w
            for (line in 0 until lines) {
                val start = if (horizontal) line * w else line
                for (i in 0 until len) {
                    var sa = 0
                    var sr = 0
                    var sg = 0
                    var sb = 0
                    var n = 0
                    val kStart = max(0, i - r)
                    val kEnd = min(len - 1, i + r)
                    for (k in kStart..kEnd) {
                        val c = src[start + k * step]
                        sa += c ushr 24
                        sr += (c ushr 16) and 0xFF
                        sg += (c ushr 8) and 0xFF
                        sb += c and 0xFF
                        n++
                    }
                    dst[start + i * step] = (sa / n shl 24) or (sr / n shl 16) or (sg / n shl 8) or (sb / n)
                }
            }
        }
    }
}
