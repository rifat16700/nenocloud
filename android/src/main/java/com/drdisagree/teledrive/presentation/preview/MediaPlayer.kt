package com.drdisagree.teledrive.presentation.preview

import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import android.util.Rational
import android.view.WindowManager
import androidx.activity.compose.LocalActivity
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color as ComposeColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.mediacodec.MediaCodecDecoderException
import androidx.media3.exoplayer.mediacodec.MediaCodecRenderer
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.exoplayer.upstream.DefaultAllocator
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import coil3.compose.AsyncImage
import com.drdisagree.teledrive.core.common.SafeLog
import com.drdisagree.teledrive.core.media.PipController
import com.drdisagree.teledrive.core.media.TelegramDataSourceFactory
import com.drdisagree.teledrive.core.media.ThumbnailModel
import com.drdisagree.teledrive.presentation.platform.rememberIsTv
import com.drdisagree.teledrive.resources.Res
import com.drdisagree.teledrive.resources.common_retry
import com.drdisagree.teledrive.resources.player_codec_unsupported
import com.drdisagree.teledrive.resources.player_playback_failed
import com.drdisagree.teledrive.resources.player_unlock_controls
import android.content.Context
import android.view.LayoutInflater
import androidx.compose.runtime.key
import com.drdisagree.teledrive.R
import com.drdisagree.teledrive.presentation.components.LiquidGlassProgressBar
import com.drdisagree.teledrive.presentation.components.colorOsSpringPress
import com.drdisagree.teledrive.presentation.components.glass.LocalLiquidGlass
import java.io.BufferedInputStream
import java.io.EOFException
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.ConcurrentHashMap
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject

/**
 * PlayerView renders only the video; controls are Compose so they follow the theme and window
 * insets.
 */
@OptIn(UnstableApi::class)
@Composable
fun MediaPlayer(
    content: PreviewContent,
    title: String,
    fileId: String,
    dataSourceFactory: TelegramDataSourceFactory,
    isActivePage: Boolean,
    controlsVisible: Boolean = true,
    controlsHeld: Boolean = false,
    allowBackgroundPlayback: Boolean = false,
    preferredAudioLanguage: String = "",
    preferredSubtitleLanguage: String = "",
    onPreferredAudioLanguage: (String) -> Unit = {},
    onPreferredSubtitleLanguage: (String) -> Unit = {},
    onControlsVisibilityChanged: (Boolean) -> Unit = {},
    resumePosition: suspend () -> Long = { 0L },
    onSavePosition: (Long, Long) -> Unit = { _, _ -> },
    session: PlayerSession = remember { PlayerSession() },
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val activePage by rememberUpdatedState(isActivePage)
    val notifyControls by rememberUpdatedState(onControlsVisibilityChanged)
    val audioLanguage by rememberUpdatedState(preferredAudioLanguage)
    val subtitleLanguage by rememberUpdatedState(preferredSubtitleLanguage)
    val savePosition by rememberUpdatedState(onSavePosition)
    val rememberPosition: (ExoPlayer) -> Unit = { current ->
        val duration = current.duration
        if (duration != C.TIME_UNSET && duration > 0) {
            savePosition(current.currentPosition, duration)
        }
    }

    val holder = remember(content) { mutableStateOf<ExoPlayer?>(null) }
    val player = holder.value
    val failedDecoders = remember(content) { mutableSetOf<String>() }

    LaunchedEffect(holder, isActivePage) {
        if (!isActivePage || holder.value != null) return@LaunchedEffect
        val startAt = resumePosition()
        val renderers = DefaultRenderersFactory(context)
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
            .setEnableDecoderFallback(true)
            .setMediaCodecSelector { mimeType, requiresSecureDecoder, requiresTunnelingDecoder ->
                MediaCodecSelector.DEFAULT
                    .getDecoderInfos(mimeType, requiresSecureDecoder, requiresTunnelingDecoder)
                    .filterNot { it.name in failedDecoders }
            }
        val loadControl = DefaultLoadControl.Builder()
            .setTargetBufferBytes(MAX_BUFFER_BYTES)
            .build()
        val builder = ExoPlayer.Builder(context, renderers).setLoadControl(loadControl)
        holder.value = builder.build().apply {
            trackSelectionParameters = trackSelectionParameters.buildUpon()
                .setPreferredAudioLanguage(audioLanguage.ifEmpty { null })
                .setPreferredTextLanguage(subtitleLanguage.ifEmpty { null })
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, subtitleLanguage.isEmpty())
                .build()
            when (content) {
                is PreviewContent.LocalMedia -> {
                    setMediaItem(MediaItem.fromUri(Uri.fromFile(File(content.path))))
                }

                is PreviewContent.StreamedMedia -> {
                    val factory = if (content.parts.isNotEmpty()) {
                        dataSourceFactory.createParted(
                            parts = content.parts,
                            encrypted = content.encrypted
                        )
                    } else {
                        dataSourceFactory.create(content.remoteFileId)
                    }
                    val source = ProgressiveMediaSource.Factory(factory)
                        .createMediaSource(MediaItem.fromUri("telegram://stream"))
                    setMediaSource(source)
                }

                else -> Unit
            }
            if (startAt > 0) seekTo(startAt)
            prepare()
            playWhenReady = true
        }
    }

    DisposableEffect(holder) {
        onDispose {
            holder.value?.let { current ->
                rememberPosition(current)
                current.release()
            }
        }
    }

    DisposableEffect(player, isActivePage) {
        if (!isActivePage) player?.let { current ->
            current.pause()
            rememberPosition(current)
        }
        onDispose { }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    val backgroundAllowed by rememberUpdatedState(allowBackgroundPlayback)
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP && !backgroundAllowed) {
                player?.let { current ->
                    current.pause()
                    rememberPosition(current)
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val audioOnly = when (content) {
        is PreviewContent.LocalMedia -> content.isAudio
        is PreviewContent.StreamedMedia -> content.isAudio
        else -> false
    }

    var interactionTick by remember { mutableIntStateOf(0) }
    var locked by remember(content) { mutableStateOf(false) }
    var lockHintVisible by remember(content) { mutableStateOf(false) }
    val visibleControls by rememberUpdatedState(controlsVisible)
    var resizeMode by session::resizeMode
    LaunchedEffect(player) { player?.setPlaybackSpeed(session.speed) }
    var playing by remember(player) { mutableStateOf(player?.isPlaying == true) }
    var sized by remember(player) { mutableStateOf((player?.videoSize?.width ?: 0) > 0) }
    var videoRatio by remember(player) {
        mutableStateOf(player?.videoSize?.toRational())
    }
    var decoderFailed by remember(player) { mutableStateOf(false) }
    var playbackFailed by remember(player) { mutableStateOf(false) }

    DisposableEffect(player) {
        if (player == null) return@DisposableEffect onDispose { }
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                playing = isPlaying
            }

            override fun onVideoSizeChanged(videoSize: VideoSize) {
                sized = videoSize.width > 0 && videoSize.height > 0
                videoRatio = videoSize.toRational()
            }

            override fun onTracksChanged(tracks: Tracks) {
                if (tracks.containsType(C.TRACK_TYPE_VIDEO) &&
                    !tracks.isTypeSupported(C.TRACK_TYPE_VIDEO, true)
                ) {
                    player.pause()
                    decoderFailed = true
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                SafeLog.w(TAG, "Playback error ${error.errorCodeName}", error)
                when (error.errorCode) {
                    PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED -> {
                        decoderFailed = true
                    }

                    PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
                    PlaybackException.ERROR_CODE_DECODING_FAILED,
                    PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
                    PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED -> {
                        val decoder = error.failedDecoderName()
                        if (decoder != null && failedDecoders.add(decoder)) {
                            player.prepare()
                        } else {
                            decoderFailed = true
                        }
                    }

                    else -> playbackFailed = true
                }
            }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }

    LaunchedEffect(controlsVisible, controlsHeld, playing, interactionTick, activePage, audioOnly) {
        if (!controlsVisible || controlsHeld || !playing || !activePage || audioOnly) {
            return@LaunchedEffect
        }
        delay(CONTROLLER_TIMEOUT_MS.milliseconds)
        notifyControls(false)
    }

    LaunchedEffect(locked, lockHintVisible) {
        if (!locked) {
            lockHintVisible = false
            return@LaunchedEffect
        }
        if (!lockHintVisible) return@LaunchedEffect
        delay(CONTROLLER_TIMEOUT_MS.milliseconds)
        lockHintVisible = false
    }

    val pipController = koinInject<PipController>()
    val inPipMode by pipController.inPipMode.collectAsStateWithLifecycle()
    val pipAvailable by pipController.available.collectAsStateWithLifecycle()

    val pipOwner = remember { Any() }
    DisposableEffect(pipController, pipOwner, videoRatio, activePage, audioOnly) {
        pipController.offerVideo(pipOwner, videoRatio.takeIf { activePage && !audioOnly })
        onDispose { pipController.offerVideo(pipOwner, null) }
    }

    val activity = LocalActivity.current
    val glass = LocalLiquidGlass.current
    DisposableEffect(activity, playing, activePage, audioOnly) {
        val window = activity?.window
        val holding = playing && activePage && !audioOnly
        if (holding) window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose {
            if (holding) window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    val darkTheme = MaterialTheme.colorScheme.surface.luminance() < LIGHT_LUMINANCE
    val stageColor = when {
        audioOnly -> ComposeColor.Transparent
        darkTheme -> ComposeColor.Black
        else -> MaterialTheme.colorScheme.surfaceContainerLowest
    }

    val tv = rememberIsTv()
    val stageFocus = remember { FocusRequester() }
    val playFocus = remember { FocusRequester() }
    var focusPlayOnShow by remember { mutableStateOf(false) }
    LaunchedEffect(tv, isActivePage, controlsVisible, player) {
        if (!tv || !isActivePage || player == null) return@LaunchedEffect
        if (!controlsVisible) {
            runCatching { stageFocus.requestFocus() }
        } else if (focusPlayOnShow) {
            focusPlayOnShow = false
            withFrameNanos { }
            runCatching { playFocus.requestFocus() }
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(stageColor)
            .focusRequester(stageFocus)
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                interactionTick++
                val current = player ?: return@onPreviewKeyEvent false
                val action = RemoteKeys.playerAction(
                    event.nativeKeyEvent.keyCode,
                    controlsVisible = visibleControls || locked
                ) ?: return@onPreviewKeyEvent false
                when (action) {
                    RemoteAction.TOGGLE_PLAY ->
                        if (current.isPlaying) current.pause() else current.play()

                    RemoteAction.PLAY -> current.play()
                    RemoteAction.PAUSE -> current.pause()
                    RemoteAction.SEEK_BACK -> current.seekTo(
                        (current.currentPosition - SEEK_STEP_MS).coerceAtLeast(0)
                    )

                    RemoteAction.SEEK_FORWARD -> current.seekTo(
                        (current.currentPosition + SEEK_STEP_MS)
                            .coerceAtMost(current.duration.coerceAtLeast(0))
                    )

                    RemoteAction.SHOW_CONTROLS -> {
                        focusPlayOnShow = true
                        notifyControls(true)
                    }
                }
                true
            }
            .focusable()
    ) {
        if (audioOnly && player != null) {
            AudioStage(
                player = player,
                fallbackTitle = title,
                modifier = Modifier.align(Alignment.Center)
            )
        }
        if (!audioOnly && player != null) {
            key(glass) {
                AndroidView(
                    factory = { viewContext ->
                        createPlayerView(viewContext, glass).apply {
                            useController = false
                            this.player = player
                            setBackgroundColor(Color.TRANSPARENT)
                            setShutterBackgroundColor(Color.TRANSPARENT)
                        }
                    },
                    update = { view ->
                        view.player = player
                        view.resizeMode = when (resizeMode) {
                            PlayerResizeMode.FIT -> AspectRatioFrameLayout.RESIZE_MODE_FIT
                            PlayerResizeMode.ZOOM -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                            PlayerResizeMode.FILL -> AspectRatioFrameLayout.RESIZE_MODE_FILL
                        }
                    },
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
        if (!audioOnly && !sized) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(stageColor)
            ) {
                AsyncImage(
                    model = ThumbnailModel(fileId),
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
        if (decoderFailed || playbackFailed) {
            Column(
                modifier = Modifier
                    .matchParentSize()
                    .background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.6f))
                    .padding(horizontal = 32.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(
                    imageVector = Icons.Outlined.ErrorOutline,
                    contentDescription = null,
                    modifier = Modifier.size(48.dp),
                    tint = MaterialTheme.colorScheme.error
                )
                Text(
                    text = stringResource(
                        if (decoderFailed) {
                            Res.string.player_codec_unsupported
                        } else {
                            Res.string.player_playback_failed
                        }
                    ),
                    modifier = Modifier.padding(top = 16.dp),
                    style = MaterialTheme.typography.bodyLarge,
                    textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onSurface
                )
                if (playbackFailed && player != null) {
                    Button(
                        onClick = {
                            playbackFailed = false
                            player.prepare()
                            player.play()
                        },
                        modifier = Modifier
                            .padding(top = 20.dp)
                            .colorOsSpringPress(0.95f),
                        shapes = ButtonDefaults.shapes()
                    ) {
                        Text(stringResource(Res.string.common_retry))
                    }
                }
            }
        }
        if (!inPipMode) {
            PlayerGestureArea(
                onTap = {
                    if (locked) {
                        lockHintVisible = !lockHintVisible
                    } else {
                        notifyControls(!visibleControls)
                    }
                },
                onAdjustStart = { if (visibleControls) notifyControls(false) },
                dragEnabled = !locked && !audioOnly,
                chromeVisible = controlsVisible,
                modifier = Modifier.matchParentSize()
            )
        }
        if (player != null) {
            PlayerControls(
                player = player,
                session = session,
                visible = controlsVisible &&
                        !locked &&
                        !inPipMode &&
                        !decoderFailed &&
                        !playbackFailed,
                audioOnly = audioOnly,
                resizeMode = resizeMode,
                onCycleResizeMode = { resizeMode = resizeMode.next() },
                onInteraction = { interactionTick++ },
                onEnterPip = activity
                    ?.takeIf { pipAvailable }
                    ?.let { host -> { pipController.enter(host) } },
                onLock = {
                    locked = true
                    lockHintVisible = true
                    notifyControls(false)
                },
                onPreferredAudioLanguage = onPreferredAudioLanguage,
                onPreferredSubtitleLanguage = onPreferredSubtitleLanguage,
                playFocusRequester = playFocus
            )
        }
        if (locked) {
            AnimatedVisibility(
                visible = lockHintVisible,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .navigationBarsPadding()
                    .padding(start = 24.dp)
            ) {
                FilledIconButton(
                    onClick = {
                        locked = false
                        lockHintVisible = false
                        notifyControls(true)
                    },
                    modifier = Modifier.colorOsSpringPress(0.88f, pullStrength = 1.1f),
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = ComposeColor.Black.copy(alpha = LOCK_ALPHA),
                        contentColor = ComposeColor.White
                    )
                ) {
                    Icon(
                        imageVector = Icons.Filled.LockOpen,
                        contentDescription = stringResource(Res.string.player_unlock_controls)
                    )
                }
            }
        }
    }
}

/** Embedded cover art is used when present, with the track tags falling back to the file name. */
@Composable
private fun AudioStage(player: Player, fallbackTitle: String, modifier: Modifier = Modifier) {
    var metadata by remember(player) { mutableStateOf(player.mediaMetadata) }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onMediaMetadataChanged(mediaMetadata: MediaMetadata) {
                metadata = mediaMetadata
            }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }

    val artwork = remember(metadata) {
        metadata.artworkData?.let { bytes ->
            runCatching {
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
            }.getOrNull()
        }
    }

    Column(
        modifier = modifier.padding(horizontal = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Surface(
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            tonalElevation = 3.dp,
            modifier = Modifier.size(ARTWORK_SIZE)
        ) {
            if (artwork != null) {
                Image(
                    bitmap = artwork,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Filled.MusicNote,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(AUDIO_ICON_SIZE)
                    )
                }
            }
        }
        Text(
            text = metadata.title?.toString() ?: fallbackTitle,
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 24.dp)
        )
        metadata.artist?.toString()?.let { artist ->
            Text(
                text = artist,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 6.dp)
            )
        }
        metadata.albumTitle?.toString()?.let { album ->
            Text(
                text = album,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp)
            )
        }
    }
}

private fun VideoSize.toRational(): Rational? =
    if (width > 0 && height > 0) Rational(width, height) else null

private const val TAG = "MediaPlayer"
private const val CONTROLLER_TIMEOUT_MS = 3_000L
private const val SEEK_STEP_MS = 10_000L
private const val MAX_BUFFER_BYTES = 20 * 1024 * 1024
private const val LOCK_ALPHA = 0.7f
private const val LIGHT_LUMINANCE = 0.5f

private val AUDIO_ICON_SIZE = 96.dp

private val ARTWORK_SIZE = 260.dp

@OptIn(UnstableApi::class)
private fun PlaybackException.failedDecoderName(): String? =
    generateSequence<Throwable>(this) { it.cause }
        .firstNotNullOfOrNull { cause ->
            when (cause) {
                is MediaCodecRenderer.DecoderInitializationException -> cause.codecInfo?.name
                is MediaCodecDecoderException -> cause.codecInfo?.name
                else -> null
            }
        }

private fun createPlayerView(context: Context, textureSurface: Boolean): PlayerView =
    if (textureSurface) {
        LayoutInflater.from(context).inflate(R.layout.texture_player_view, null) as PlayerView
    } else {
        PlayerView(context)
    }

@UnstableApi
private class GooglePhotosOkHttpDataSource(
    private val client: OkHttpClient
) : BaseDataSource(/* isNetwork = */ true) {

    private var dataSpec: DataSpec? = null
    private var response: Response? = null
    private var byteStream: InputStream? = null
    private var bytesRemaining: Long = C.LENGTH_UNSET.toLong()
    private var opened = false

    override fun open(dataSpec: DataSpec): Long {
        this.dataSpec = dataSpec
        val origUrl = dataSpec.uri.toString()
        val effectiveUrl = resolvedRedirectUrls[origUrl] ?: origUrl
        transferInitializing(dataSpec)

        val reqBuilder = Request.Builder()
            .url(effectiveUrl)
            .header("User-Agent", GOOGLE_PHOTOS_UA)
            .header("Referer", "https://photos.google.com/")

        val start = dataSpec.position
        val len = dataSpec.length
        if (start > 0L || len != C.LENGTH_UNSET.toLong()) {
            val end = if (len != C.LENGTH_UNSET.toLong()) (start + len - 1L).toString() else ""
            reqBuilder.header("Range", "bytes=$start-$end")
        }

        val resp = try {
            client.newCall(reqBuilder.build()).execute()
        } catch (e: IOException) {
            if (effectiveUrl != origUrl) {
                resolvedRedirectUrls.remove(origUrl)
            }
            throw HttpDataSource.HttpDataSourceException.createForIOException(
                e,
                dataSpec,
                HttpDataSource.HttpDataSourceException.TYPE_OPEN
            )
        }
        response = resp
        if (!resp.isSuccessful) {
            val code = resp.code
            resp.close()
            response = null
            if (effectiveUrl != origUrl && (code == 403 || code == 404 || code == 410)) {
                resolvedRedirectUrls.remove(origUrl)
            }
            throw HttpDataSource.InvalidResponseCodeException(
                code,
                resp.message,
                null,
                emptyMap(),
                dataSpec,
                ByteArray(0)
            )
        }
        val finalUrl = resp.request.url.toString()
        if (finalUrl != origUrl && finalUrl.startsWith("https://")) {
            if (resolvedRedirectUrls.size >= 64) {
                resolvedRedirectUrls.clear()
            }
            resolvedRedirectUrls[origUrl] = finalUrl
        }
        val body = resp.body ?: run {
            resp.close()
            response = null
            throw HttpDataSource.HttpDataSourceException(
                "Empty video response body",
                dataSpec,
                PlaybackException.ERROR_CODE_IO_UNSPECIFIED,
                HttpDataSource.HttpDataSourceException.TYPE_OPEN
            )
        }
        byteStream = BufferedInputStream(body.byteStream(), 32 * 1024)
        val contentLength = body.contentLength()
        bytesRemaining = when {
            len != C.LENGTH_UNSET.toLong() -> len
            contentLength >= 0L -> contentLength
            else -> C.LENGTH_UNSET.toLong()
        }
        opened = true
        transferStarted(dataSpec)
        return bytesRemaining
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (bytesRemaining == 0L) return C.RESULT_END_OF_INPUT
        val stream = byteStream ?: return C.RESULT_END_OF_INPUT
        val toRead = if (bytesRemaining != C.LENGTH_UNSET.toLong()) {
            minOf(length.toLong(), bytesRemaining).toInt()
        } else length
        val read = try {
            stream.read(buffer, offset, toRead)
        } catch (e: IOException) {
            throw HttpDataSource.HttpDataSourceException.createForIOException(
                e,
                dataSpec!!,
                HttpDataSource.HttpDataSourceException.TYPE_READ
            )
        }
        if (read == -1) {
            if (bytesRemaining != C.LENGTH_UNSET.toLong() && bytesRemaining > 0L) {
                throw HttpDataSource.HttpDataSourceException.createForIOException(
                    EOFException(),
                    dataSpec!!,
                    HttpDataSource.HttpDataSourceException.TYPE_READ
                )
            }
            return C.RESULT_END_OF_INPUT
        }
        if (bytesRemaining != C.LENGTH_UNSET.toLong()) {
            bytesRemaining -= read.toLong()
        }
        bytesTransferred(read)
        return read
    }

    override fun getUri(): Uri? = response?.request?.url?.toString()?.let(Uri::parse) ?: dataSpec?.uri

    override fun close() {
        dataSpec = null
        runCatching { byteStream?.close() }
        byteStream = null
        runCatching { response?.close() }
        response = null
        if (opened) {
            opened = false
            transferEnded()
        }
    }

    private companion object {
        const val GOOGLE_PHOTOS_UA =
            "Mozilla/5.0 (Linux; Android 15; Pixel 9 Pro) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
        val resolvedRedirectUrls = ConcurrentHashMap<String, String>()
    }
}

@OptIn(UnstableApi::class)
@Composable
fun GPhotosExoVideoPlayer(
    streamUrls: List<String>,
    okHttpClient: OkHttpClient?,
    thumbnailUrl: String,
    imageLoader: coil3.ImageLoader,
    isActivePage: Boolean,
    chromeVisible: Boolean,
    onChromeVisibleChange: (Boolean) -> Unit,
    availableQualities: List<String>,
    selectedQuality: String,
    onSelectQuality: (String) -> Unit,
    onRetryStream: () -> Unit = {},
    onResolveFallbackUrls: (suspend () -> List<String>)? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val glass = LocalLiquidGlass.current
    var errorMessage by remember(streamUrls.firstOrNull()) { mutableStateOf<String?>(null) }
    var isPlaying by remember { mutableStateOf(false) }
    var isBuffering by remember { mutableStateOf(true) }
    var sized by remember { mutableStateOf(false) }
    var candidateIndex by remember(streamUrls) { mutableIntStateOf(0) }
    var deepCandidates by remember(streamUrls) { mutableStateOf<List<String>>(emptyList()) }
    var deepAttempted by remember(streamUrls) { mutableStateOf(false) }
    var localRetryNonce by remember { mutableIntStateOf(0) }

    var resizeMode by remember { mutableStateOf(PlayerResizeMode.FIT) }
    var locked by remember { mutableStateOf(false) }
    var lockHintVisible by remember { mutableStateOf(false) }
    var interactionTick by remember { mutableIntStateOf(0) }
    var savedPositionMs by remember { mutableStateOf(0L) }
    val session = remember { PlayerSession() }
    val coroutineScope = androidx.compose.runtime.rememberCoroutineScope()

    val effectiveList = remember(streamUrls, deepCandidates) {
        (streamUrls + deepCandidates).filter { it.isNotBlank() }.distinct()
    }
    val activeUrl = effectiveList.getOrNull(candidateIndex).orEmpty()

    val pipController = koinInject<PipController>()
    val inPipMode by pipController.inPipMode.collectAsStateWithLifecycle()
    val pipAvailable by pipController.available.collectAsStateWithLifecycle()

    val player = remember(okHttpClient, localRetryNonce) {
        val renderers = DefaultRenderersFactory(context)
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER)
        // Aggressive fast-start buffering so new Google Photos videos render frame 1 ASAP
        val loadControl = DefaultLoadControl.Builder()
            .setAllocator(DefaultAllocator(true, 32 * 1024))
            .setBufferDurationsMs(
                /* minBufferMs = */ 6_000,
                /* maxBufferMs = */ 30_000,
                /* bufferForPlaybackMs = */ 250,
                /* bufferForPlaybackAfterRebufferMs = */ 900
            )
            .build()
        val builder = ExoPlayer.Builder(context, renderers)
            .setLoadControl(loadControl)
            .setWakeMode(C.WAKE_MODE_NETWORK)
        if (okHttpClient != null) {
            val dsFactory = DataSource.Factory { GooglePhotosOkHttpDataSource(okHttpClient) }
            builder.setMediaSourceFactory(ProgressiveMediaSource.Factory(dsFactory))
        }
        builder.build()
    }

    // Proactively resolve direct CDN stream URL in parallel as soon as the video page opens
    LaunchedEffect(isActivePage, streamUrls, onResolveFallbackUrls) {
        if (!isActivePage || onResolveFallbackUrls == null || deepAttempted) return@LaunchedEffect
        val resolved = runCatching { onResolveFallbackUrls() }.getOrDefault(emptyList())
            .filter { it.isNotBlank() && it !in effectiveList }
        if (resolved.isNotEmpty()) {
            deepAttempted = true
            val beforeCount = effectiveList.size
            deepCandidates = resolved
            // If video hasn't rendered first frame yet, switch immediately to the verified CDN URL
            if (!sized) {
                candidateIndex = beforeCount
            }
        }
    }

    LaunchedEffect(player, activeUrl) {
        if (activeUrl.isBlank()) return@LaunchedEffect
        val resumeAt = savedPositionMs.coerceAtLeast(player.currentPosition.coerceAtLeast(0L))
        if (resumeAt > 0L) savedPositionMs = resumeAt
        errorMessage = null
        isBuffering = true
        player.setMediaItem(MediaItem.fromUri(activeUrl))
        if (resumeAt > 0L) {
            player.seekTo(resumeAt)
        }
        player.setPlaybackSpeed(session.speed)
        player.prepare()
    }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                isBuffering = playbackState == Player.STATE_BUFFERING || playbackState == Player.STATE_IDLE
            }

            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }

            override fun onRenderedFirstFrame() {
                sized = true
                isBuffering = false
                if (savedPositionMs > 0L && kotlin.math.abs(player.currentPosition - savedPositionMs) > 1_200L) {
                    player.seekTo(savedPositionMs)
                }
                savedPositionMs = 0L
            }

            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (videoSize.width > 0 && videoSize.height > 0) {
                    sized = true
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                if (player.currentPosition > 0L) {
                    savedPositionMs = player.currentPosition
                }
                val nextIdx = candidateIndex + 1
                if (nextIdx < effectiveList.size) {
                    candidateIndex = nextIdx
                    return
                }
                if (!deepAttempted && onResolveFallbackUrls != null) {
                    deepAttempted = true
                    coroutineScope.launch {
                        val extra = runCatching { onResolveFallbackUrls() }.getOrDefault(emptyList())
                            .filter { it !in effectiveList }
                        if (extra.isNotEmpty()) {
                            deepCandidates = extra
                            candidateIndex = effectiveList.size
                        } else {
                            SafeLog.w(TAG, "G-photos ExoPlayer failed: ${error.errorCodeName}", error)
                            errorMessage = "Can't play this video (${error.errorCodeName})"
                            isBuffering = false
                        }
                    }
                    return
                }
                SafeLog.w(TAG, "G-photos ExoPlayer failed: ${error.errorCodeName}", error)
                errorMessage = "Can't play this video (${error.errorCodeName})"
                isBuffering = false
            }
        }
        player.addListener(listener)
        onDispose {
            player.removeListener(listener)
            player.release()
        }
    }

    LaunchedEffect(player, isActivePage) {
        player.playWhenReady = isActivePage
        if (!isActivePage && player.isPlaying) {
            player.pause()
        }
    }

    LaunchedEffect(chromeVisible, isPlaying, interactionTick, isActivePage, locked) {
        if (!chromeVisible || !isPlaying || !isActivePage || locked) return@LaunchedEffect
        delay(CONTROLLER_TIMEOUT_MS.milliseconds)
        onChromeVisibleChange(false)
    }

    LaunchedEffect(locked, lockHintVisible) {
        if (!locked) {
            lockHintVisible = false
            return@LaunchedEffect
        }
        if (!lockHintVisible) return@LaunchedEffect
        delay(CONTROLLER_TIMEOUT_MS.milliseconds)
        lockHintVisible = false
    }

    DisposableEffect(activity, isPlaying, isActivePage) {
        val window = activity?.window
        val holding = isPlaying && isActivePage
        if (holding) window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose {
            if (holding) window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        if ((!sized || !isPlaying) && thumbnailUrl.isNotBlank() && !sized) {
            AsyncImage(
                model = thumbnailUrl,
                imageLoader = imageLoader,
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize()
            )
        }
        key(glass) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    createPlayerView(ctx, glass).apply {
                        this.player = player
                        useController = false
                        setBackgroundColor(Color.TRANSPARENT)
                        setShutterBackgroundColor(Color.TRANSPARENT)
                    }
                },
                update = { view ->
                    if (view.player !== player) view.player = player
                    view.resizeMode = when (resizeMode) {
                        PlayerResizeMode.FIT -> AspectRatioFrameLayout.RESIZE_MODE_FIT
                        PlayerResizeMode.ZOOM -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                        PlayerResizeMode.FILL -> AspectRatioFrameLayout.RESIZE_MODE_FILL
                    }
                }
            )
        }

        if (!inPipMode) {
            PlayerGestureArea(
                onTap = {
                    if (locked) {
                        lockHintVisible = !lockHintVisible
                    } else {
                        onChromeVisibleChange(!chromeVisible)
                    }
                },
                onAdjustStart = {
                    if (chromeVisible) onChromeVisibleChange(false)
                },
                dragEnabled = !locked,
                chromeVisible = chromeVisible,
                modifier = Modifier.matchParentSize()
            )
        }

        PlayerControls(
            player = player,
            session = session,
            visible = chromeVisible && !locked && !inPipMode && errorMessage == null,
            audioOnly = false,
            resizeMode = resizeMode,
            onCycleResizeMode = { resizeMode = resizeMode.next() },
            onInteraction = { interactionTick++ },
            onEnterPip = activity
                ?.takeIf { pipAvailable }
                ?.let { host -> { pipController.enter(host) } },
            onLock = {
                locked = true
                lockHintVisible = true
                onChromeVisibleChange(false)
            },
            qualities = availableQualities,
            selectedQuality = selectedQuality,
            onSelectQuality = { q ->
                savedPositionMs = player.currentPosition.coerceAtLeast(0L)
                onSelectQuality(q)
            }
        )

        if (locked) {
            AnimatedVisibility(
                visible = lockHintVisible,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(bottom = 32.dp)
            ) {
                FilledIconButton(
                    onClick = {
                        locked = false
                        onChromeVisibleChange(true)
                    },
                    modifier = Modifier.colorOsSpringPress(0.90f, pullStrength = 1.0f),
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = ComposeColor.Black.copy(alpha = LOCK_ALPHA),
                        contentColor = ComposeColor.White
                    )
                ) {
                    Icon(
                        imageVector = Icons.Filled.LockOpen,
                        contentDescription = "Unlock controls"
                    )
                }
            }
        }

        if (isBuffering && errorMessage == null && !chromeVisible) {
            LiquidGlassProgressBar(
                modifier = Modifier.width(140.dp),
                color = ComposeColor.White,
                height = 4.dp
            )
        }

        errorMessage?.let { msg ->
            Surface(
                color = ComposeColor.Black.copy(alpha = 0.72f),
                shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp)
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(msg, color = ComposeColor.White, textAlign = TextAlign.Center)
                    Button(onClick = {
                        errorMessage = null
                        isBuffering = true
                        candidateIndex = 0
                        deepAttempted = false
                        deepCandidates = emptyList()
                        localRetryNonce++
                        onRetryStream()
                    }) {
                        Text("Retry")
                    }
                }
            }
        }
    }
}
