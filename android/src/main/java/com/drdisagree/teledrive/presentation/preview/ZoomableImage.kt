package com.drdisagree.teledrive.presentation.preview

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BrokenImage
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import com.drdisagree.teledrive.core.common.SafeLog
import com.drdisagree.teledrive.presentation.components.EmptyState
import com.drdisagree.teledrive.presentation.theme.LocalStretchEffect
import com.drdisagree.teledrive.resources.Res
import com.drdisagree.teledrive.resources.preview_image_undecodable
import kotlin.math.abs
import kotlin.math.tanh
import kotlinx.coroutines.launch
import me.saket.telephoto.zoomable.ZoomSpec
import me.saket.telephoto.zoomable.coil3.ZoomableAsyncImage
import me.saket.telephoto.zoomable.rememberZoomableImageState
import me.saket.telephoto.zoomable.rememberZoomableState
import org.jetbrains.compose.resources.stringResource

/**
 * Tiles are decoded at the current zoom, so a photo stays sharp without holding the whole image in
 * memory.
 */
@Composable
fun ZoomableImage(
    model: Any,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    imageLoader: ImageLoader? = null,
    onTap: () -> Unit = {},
    onSwipeUp: () -> Unit = {},
    onZoomedChanged: (Boolean) -> Unit = {}
) {
    var undecodable by remember(model) { mutableStateOf(false) }
    if (undecodable) {
        EmptyState(
            icon = Icons.Filled.BrokenImage,
            title = stringResource(Res.string.preview_image_undecodable),
            modifier = modifier.fillMaxSize()
        )
        return
    }

    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val currentOnSwipeUp by rememberUpdatedState(onSwipeUp)
    val request = remember(model) {
        ImageRequest.Builder(context)
            .data(model)
            .listener(onError = { _, result ->
                SafeLog.w(TAG, "Image decode failed", result.throwable)
                undecodable = true
            })
            .build()
    }
    val zoomableState = rememberZoomableState(zoomSpec = ZoomSpec(maxZoomFactor = MAX_ZOOM))
    val currentOnZoomedChanged by rememberUpdatedState(onZoomedChanged)
    val isZoomed = (zoomableState.zoomFraction ?: 0f) > 0.01f
    LaunchedEffect(isZoomed) {
        currentOnZoomedChanged(isZoomed)
    }
    val stretchEnabled = LocalStretchEffect.current
    val scope = rememberCoroutineScope()
    val pullY = remember { Animatable(0f) }

    Box(
        modifier = modifier
            .fillMaxSize()
            .graphicsLayer {
                if (pullY.value != 0f) {
                    translationY = pullY.value * 0.42f
                    val stretch = 1f + abs(pullY.value) / 2400f
                    scaleY = stretch.coerceAtMost(1.045f)
                    scaleX = (1f - (stretch - 1f) * 0.35f).coerceAtLeast(0.975f)
                }
            }
            .pointerInput(model, stretchEnabled) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val startPos = down.position
                    var fired = false
                    var multiTouch = false
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Final)
                        val active = event.changes.filter { it.pressed }
                        if (active.size > 1) multiTouch = true
                        if (active.isEmpty()) break
                        val cur = active.firstOrNull { it.id == down.id } ?: active.first()
                        val dy = cur.position.y - startPos.y
                        val dx = cur.position.x - startPos.x
                        val zoomedIn = (zoomableState.zoomFraction ?: 0f) > 0.03f
                        if (stretchEnabled && !multiTouch && !zoomedIn && abs(dy) > abs(dx) * 1.15f) {
                            val clamped = tanh(dy / 180f) * 72f
                            scope.launch { pullY.snapTo(clamped) }
                        }
                        if (!fired && !multiTouch && !zoomedIn &&
                            dy < -95f && abs(dy) > abs(dx) * 1.4f
                        ) {
                            fired = true
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            currentOnSwipeUp()
                        }
                    }
                    if (pullY.value != 0f) {
                        scope.launch {
                            pullY.animateTo(0f, spring(dampingRatio = 0.50f, stiffness = 420f))
                        }
                    }
                }
            }
    ) {
        ZoomableAsyncImage(
            model = request,
            imageLoader = imageLoader ?: SingletonImageLoader.get(context),
            contentDescription = contentDescription,
            state = rememberZoomableImageState(zoomableState),
            onClick = { onTap() },
            modifier = Modifier.fillMaxSize()
        )
    }
}

private const val TAG = "ZoomableImage"
private const val MAX_ZOOM = 6f
