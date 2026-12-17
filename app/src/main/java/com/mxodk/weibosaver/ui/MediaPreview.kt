package com.mxodk.weibosaver.ui

import android.net.Uri
import android.view.LayoutInflater
import androidx.core.view.WindowCompat
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.background
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.semantics.Role
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.ui.PlayerView
import coil3.compose.SubcomposeAsyncImage
import coil3.request.ImageRequest
import com.mxodk.weibosaver.R
import com.mxodk.weibosaver.entry.ProbeViewModel
import com.mxodk.weibosaver.model.*
import java.util.Locale

private val PreviewBackground = Color(0xFF111318)
private val PreviewControlColor = Color(0xE6292D36)
private val PreviewColors = darkColorScheme(background=PreviewBackground,surface=PreviewBackground,
    onBackground=Color.White,onSurface=Color.White,primary=Color(0xFFB9CDFF))

@Composable
internal fun PreviewSurface(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme=PreviewColors) {
        Surface(color=PreviewBackground,contentColor=Color.White,content=content)
    }
}

@Composable
internal fun PreviewSystemBars() {
    val view = LocalView.current
    SideEffect {
        (view.parent as? DialogWindowProvider)?.window?.let { window ->
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = false
                isAppearanceLightNavigationBars = false
            }
        }
    }
}

@Composable
internal fun PreviewHeader(position: Int, total: Int, modifier: Modifier, onClose: () -> Unit) {
    Box(modifier.fillMaxWidth().statusBarsPadding()
        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
        .padding(horizontal=10.dp,vertical=4.dp)) {
        IconButton(onClick=onClose, modifier=Modifier.align(Alignment.CenterStart)
            .semantics { contentDescription="关闭预览" }) {
            Box(Modifier.size(40.dp).background(PreviewControlColor,CircleShape),contentAlignment=Alignment.Center) {
                Canvas(Modifier.size(16.dp)) {
                    val stroke = 2.dp.toPx()
                    drawLine(Color.White,Offset(stroke,stroke),Offset(size.width-stroke,size.height-stroke),stroke,StrokeCap.Round)
                    drawLine(Color.White,Offset(size.width-stroke,stroke),Offset(stroke,size.height-stroke),stroke,StrokeCap.Round)
                }
            }
        }
        if (total > 1) {
            Text("$position / $total",Modifier.align(Alignment.Center)
                .padding(horizontal=50.dp).background(PreviewControlColor,CircleShape)
                .padding(horizontal=12.dp,vertical=6.dp), style=MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
private fun lifecycleStarted(): Boolean {
    val owner=LocalLifecycleOwner.current
    var active by remember(owner) { mutableStateOf(owner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) }
    DisposableEffect(owner) {
        val observer=LifecycleEventObserver { _,_ -> active=owner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED) }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    return active
}

@Composable
fun NetworkImage(url: String?, vm: ProbeViewModel, full: Boolean, modifier: Modifier = Modifier,
                 onImageSize: (Int, Int) -> Unit = { _, _ -> }, fallbackUrl: String? = null,
                 fit: Boolean = full) {
    var attempt by remember(url) { mutableIntStateOf(0) }
    val context = LocalContext.current
    if(!lifecycleStarted()) { Box(modifier);return }
    if (url == null) Box(modifier,contentAlignment=Alignment.Center) { Text("暂无预览",style=MaterialTheme.typography.labelSmall) }
    else key(url,attempt) {
        SubcomposeAsyncImage(model=ImageRequest.Builder(context).data(url).size(if(full) 2048 else 384).build(),
            onSuccess={ onImageSize(it.result.image.width, it.result.image.height) },
            imageLoader=vm.imageLoader,contentDescription=if(full) "当前图片大图" else "媒体缩略图",
            contentScale=if(fit) ContentScale.Fit else ContentScale.Crop,modifier=modifier,
            loading={ if (fallbackUrl != null) NetworkImage(fallbackUrl, vm, false, Modifier.fillMaxSize(), fit = true)
                else Box(Modifier.fillMaxSize(),contentAlignment=Alignment.Center) { CircularProgressIndicator(Modifier.size(24.dp)) } },
            error={ if (fallbackUrl != null) NetworkImage(fallbackUrl, vm, false, Modifier.fillMaxSize(),
                    onImageSize = onImageSize, fit = true)
                else Column(Modifier.fillMaxSize().padding(4.dp),horizontalAlignment=Alignment.CenterHorizontally,
                verticalArrangement=Arrangement.Center) {
                Text("图片加载失败",color=MaterialTheme.colorScheme.onSurface,style=MaterialTheme.typography.labelSmall)
                FilledTonalButton(onClick={attempt++}) { Text("重新加载") }
            } })
    }
}

@Composable
fun PreviewDialog(vm: ProbeViewModel, state: ReaderState, saveStill: (String) -> Unit) {
    val post = state.parse.post ?: return
    val index = post.media.indexOfFirst { it.id == state.previewId }
    if(index < 0) return
    val pager=rememberPagerState(initialPage=index,pageCount={post.media.size})
    var zoom by remember { mutableFloatStateOf(1f) }
    val zoomed = zoom > 1f
    val media=post.media[pager.currentPage]
    val settledMedia = post.media[pager.settledPage]
    val active = lifecycleStarted()
    val motionUrl = settledMedia.liveMotion?.url
    var motionState by remember(state.parse.requestId, settledMedia.id, motionUrl) {
        mutableStateOf(MotionState.LOADING)
    }
    var toolsVisible by remember { mutableStateOf(true) }
    var resetZoom by remember { mutableIntStateOf(0) }
    LaunchedEffect(pager.currentPage) {
        zoom=1f
        toolsVisible=true
        vm.preview(post.media[pager.currentPage].id)
    }
    Dialog(onDismissRequest={vm.preview(null)},properties=DialogProperties(usePlatformDefaultWidth=false,decorFitsSystemWindows=false)) {
        PreviewSystemBars()
        PreviewSurface {
            BoxWithConstraints(Modifier.fillMaxSize().clipToBounds()) {
                val toolbarLimit = maxHeight * .45f
                val density = LocalDensity.current
                val navigationBottom = with(density) { WindowInsets.navigationBars.getBottom(this).toDp() }
                // 实况底栏和「播放」共用固定预留区，工具栏显隐时按钮位置不变。
                val liveToolbarSpace = minOf(toolbarLimit,
                    104.dp * density.fontScale.coerceAtLeast(1f) + navigationBottom)
                val hasBottomToolbar = media.kind == MediaKind.LIVE_PHOTO || zoomed
                // 图片占用完整视口；工具栏单独绘制，缩放不会改变其位置和尺寸。
                HorizontalPager(state=pager, userScrollEnabled=!zoomed, modifier=Modifier.fillMaxSize(),
                    key={post.media[it].id}) { page ->
                    val item=post.media[page]
                    if (page != pager.settledPage) {
                        val thumbnail = item.preview?.url ?: item.candidate?.url?.takeIf { item.kind != MediaKind.VIDEO }
                        NetworkImage(thumbnail, vm, false, Modifier.fillMaxSize(), fit = true)
                    } else if(item.kind==MediaKind.VIDEO) VideoPreview(item,vm,Modifier.fillMaxSize()
                        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Vertical))
                        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)),
                        visible=page==pager.currentPage && !pager.isScrollInProgress)
                    else {
                        val showMotion = item.kind == MediaKind.LIVE_PHOTO && motionUrl != null && active &&
                            !pager.isScrollInProgress && motionState.isPlayingAttempt
                        ZoomableImage(item, vm, current=page==pager.currentPage, reset=resetZoom,
                            onTap={ toolsVisible=!toolsVisible },
                            onZoomChanged={ if(page==pager.currentPage) zoom=it }) { frame ->
                            if (showMotion) {
                                LiveMotionPreview(motionUrl, vm, frame, onState = { motionState = it })
                            }
                        }
                    }
                }
                if (active && media.kind == MediaKind.LIVE_PHOTO && media.id == settledMedia.id &&
                    !pager.isScrollInProgress && motionState == MotionState.ENDED) {
                    val rightInset = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)
                    Box(Modifier.align(Alignment.BottomEnd).windowInsetsPadding(rightInset)
                        .padding(end = 12.dp, bottom = liveToolbarSpace + 12.dp)) {
                        // 缩小可见底色，保留足够的点击范围。
                        Box(Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                            .clickable(role = Role.Button) { motionState = MotionState.LOADING },
                            contentAlignment = Alignment.BottomEnd) {
                            Row(Modifier.background(Color(0x9D2F3945), CircleShape)
                                .padding(horizontal = 8.dp, vertical = 5.dp),
                                horizontalArrangement = Arrangement.spacedBy(3.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                LivePhotoGlyph(Modifier.size(16.dp))
                                Text("播放", color = Color.White, style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
                if(toolsVisible || media.kind==MediaKind.VIDEO) {
                    PreviewHeader(pager.currentPage+1,post.media.size,Modifier.align(Alignment.TopCenter)) { vm.preview(null) }
                    if(hasBottomToolbar && media.kind != MediaKind.VIDEO) {
                        val bottomLimit = if (media.kind == MediaKind.LIVE_PHOTO) liveToolbarSpace else toolbarLimit
                        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                            .navigationBarsPadding().padding(horizontal=12.dp,vertical=8.dp)
                            .heightIn(max=(bottomLimit-navigationBottom-16.dp).coerceAtLeast(0.dp))
                            .verticalScroll(rememberScrollState()),
                            horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(4.dp)) {
                            if(media.kind==MediaKind.LIVE_PHOTO) {
                                val message = when {
                                    media.id != settledMedia.id -> null
                                    motionUrl == null -> "实况照片缺少动态资源"
                                    motionState == MotionState.LOADING -> "正在加载实况"
                                    motionState == MotionState.FAILED -> "实况加载失败"
                                    else -> null
                                }
                                if (message != null) Text(message,Modifier.background(PreviewControlColor,CircleShape)
                                    .padding(horizontal=10.dp,vertical=4.dp),style=MaterialTheme.typography.bodySmall)
                            }
                            PreviewActions(zoom=zoom, live=media.kind==MediaKind.LIVE_PHOTO,
                                canSave=media.candidate!=null, onReset={resetZoom++}, onSave={saveStill(media.id)},
                                canRetry = media.kind == MediaKind.LIVE_PHOTO && media.id == settledMedia.id &&
                                    motionState == MotionState.FAILED && !pager.isScrollInProgress,
                                onRetry = { motionState = MotionState.LOADING })
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PreviewActions(zoom: Float, live: Boolean, canSave: Boolean, onReset: () -> Unit, onSave: () -> Unit,
                           canRetry: Boolean, onRetry: () -> Unit) {
    FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        val colors = ButtonDefaults.buttonColors(containerColor=PreviewControlColor,contentColor=Color.White,
            disabledContainerColor=PreviewControlColor,disabledContentColor=Color.White.copy(alpha=.55f))
        if (canRetry) Button(onClick=onRetry,colors=colors) { Text("重新加载") }
        if(live) Button(onClick=onSave,enabled=canSave,colors=colors) { Text("仅保存静态图片") }
        if(zoom>1f) ResetZoomButton(zoom,onReset)
    }
}

@Composable
internal fun ResetZoomButton(zoom: Float, onReset: () -> Unit) {
    Button(onClick=onReset,colors=ButtonDefaults.buttonColors(containerColor=PreviewControlColor,contentColor=Color.White)) {
        Text(String.format(Locale.ROOT,"%.1f×  ·  还原缩放",zoom))
    }
}

@Composable
private fun ZoomableImage(media: ProbeMedia, vm: ProbeViewModel, current: Boolean, reset: Int,
                          onTap: () -> Unit, onZoomChanged: (Float) -> Unit,
                          motion: @Composable (Modifier) -> Unit) {
    ZoomableFrame(media.id,current,reset,onTap,onZoomChanged,motion) { modifier, onSize ->
        NetworkImage(media.candidate?.url ?: media.preview?.url, vm, true, modifier,
            onImageSize=onSize,
            fallbackUrl=(media.preview?.url ?: media.candidate?.url)?.takeIf { media.kind == MediaKind.LIVE_PHOTO })
    }
}

@Composable
internal fun ZoomableFrame(id: String, current: Boolean, reset: Int, onTap: () -> Unit,
    onZoomChanged: (Float) -> Unit, motion: @Composable (Modifier) -> Unit = {},
    image: @Composable (Modifier, (Int, Int) -> Unit) -> Unit) {
    var zoom by remember(id) { mutableFloatStateOf(1f) }
    var offset by remember(id) { mutableStateOf(Offset.Zero) }
    var viewport by remember { mutableStateOf(IntSize.Zero) }
    var imageSize by remember(id) { mutableStateOf(IntSize.Zero) }
    val notify by rememberUpdatedState(onZoomChanged)
    val tap by rememberUpdatedState(onTap)
    fun constrain(value: Offset, scale: Float): Offset {
        val bounds = imagePanBounds(viewport.width, viewport.height, imageSize.width, imageSize.height, scale)
        return Offset(value.x.coerceIn(-bounds.first, bounds.first), value.y.coerceIn(-bounds.second, bounds.second))
    }
    LaunchedEffect(current, reset) {
        zoom=1f
        offset=Offset.Zero
        if(current) notify(1f)
    }
    LaunchedEffect(viewport, imageSize) { offset=constrain(offset, zoom) }
    val gestures=rememberTransformableState { change, pan, _ ->
        if(imageSize.width>0 && imageSize.height>0) {
            zoom=(zoom*change).coerceIn(1f,5f)
            if(zoom<=1.01f) zoom=1f
            offset=constrain(offset+pan, zoom)
            notify(zoom)
        }
    }
    // 原始比例由 Pager 处理横滑，放大后由图片处理平移。双击以点击位置为中心放大。
    Box(Modifier.fillMaxSize().clipToBounds().onSizeChanged { viewport=it }
        .pointerInput(id) {
            detectTapGestures(onTap={tap()}, onDoubleTap={ position ->
                if(imageSize.width>0 && imageSize.height>0) {
                    val next=if(zoom>1f) 1f else 2.5f
                    val center=Offset(viewport.width/2f, viewport.height/2f)
                    offset=if(next==1f) Offset.Zero else constrain((center-position)*(next-1f),next)
                    zoom=next
                    notify(zoom)
                }
            })
        }.transformable(gestures, canPan={zoom>1f}), contentAlignment=Alignment.Center) {
        // 静态图和动态画面共用缩放层，切换画面时保留同一视角。
        BoxWithConstraints(Modifier.fillMaxSize().graphicsLayer {
            scaleX = zoom
            scaleY = zoom
            translationX = offset.x
            translationY = offset.y
        }, contentAlignment = Alignment.Center) {
            image(Modifier.fillMaxSize()) { width, height -> imageSize=IntSize(width,height) }
            // 封面尺寸未知时只显示等比占位，避免视频先填满视口再缩回。
            if (imageSize.width > 0 && imageSize.height > 0) {
                val ratio = imageSize.width.toFloat() / imageSize.height
                val width = minOf(maxWidth, maxHeight * ratio)
                motion(Modifier.size(width, width / ratio))
            }
        }
    }
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
private fun VideoPreview(media: ProbeMedia, vm: ProbeViewModel, modifier: Modifier, visible: Boolean) {
    val url=media.candidate?.url
    if (url == null) Box(modifier,contentAlignment=Alignment.Center) { Text("当前没有可播放的视频资源") }
    else VideoPreviewPlayer(media.id,modifier,visible) { previewSource(url,vm) }
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
internal fun LocalVideoPreview(uri: Uri, modifier: Modifier, visible: Boolean) {
    val context=LocalContext.current
    // 历史视频只打开已校验的本地 content URI，沿用原播放器和操作栏。
    VideoPreviewPlayer(uri.toString(),modifier,visible) {
        ProgressiveMediaSource.Factory(DefaultDataSource.Factory(context))
            .setLoadErrorHandlingPolicy(DefaultLoadErrorHandlingPolicy(0))
            .createMediaSource(MediaItem.fromUri(uri))
    }
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
private fun VideoPreviewPlayer(id: String, modifier: Modifier, visible: Boolean, source: () -> MediaSource) {
    val context=LocalContext.current
    val owner=LocalLifecycleOwner.current
    var active by remember(owner) { mutableStateOf(owner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) }
    var position by remember(id) { mutableLongStateOf(0L) }
    var attempt by remember(id) { mutableIntStateOf(0) }
    var failed by remember(id,attempt) { mutableStateOf(false) }
    DisposableEffect(owner) {
        val observer=LifecycleEventObserver { _,_ -> active=owner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED) }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    Box(modifier,contentAlignment=Alignment.Center) {
        if(failed) Column(horizontalAlignment=Alignment.CenterHorizontally) {
            Text("视频加载失败",color=MaterialTheme.colorScheme.onBackground)
            Button(onClick={attempt++}) { Text("重新加载") }
        } else if(active && visible) key(id,attempt) {
            // 只有可见的当前视频持有播放器；切后台、关闭和切项均释放连接与解码器。
            val player=remember {
                ExoPlayer.Builder(context).build().apply {
                    setMediaSource(source());seekTo(position);playWhenReady=false
                    setAudioAttributes(androidx.media3.common.AudioAttributes.DEFAULT,true)
                    addListener(object:Player.Listener {
                        override fun onPlayerError(error: PlaybackException) { failed=true }
                    })
                    prepare()
                }
            }
            DisposableEffect(player) { onDispose { position=player.currentPosition;player.release() } }
            AndroidView(factory={ LayoutInflater.from(it).inflate(R.layout.video_player,null) as PlayerView },
                update={it.player=player},modifier=Modifier.fillMaxSize(),onRelease={it.player=null})
        } else if(!visible) Box(Modifier.fillMaxSize())
        else Text("返回应用后可继续预览")
    }
}

private enum class MotionState {
    LOADING, PLAYING, ENDED, FAILED;

    val isPlayingAttempt: Boolean get() = this == LOADING || this == PLAYING
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
private fun previewSource(url: String, vm: ProbeViewModel) =
    ProgressiveMediaSource.Factory(OkHttpDataSource.Factory(vm.videoClient))
        .setLoadErrorHandlingPolicy(DefaultLoadErrorHandlingPolicy(0))
        .createMediaSource(MediaItem.fromUri(url))

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
private fun LiveMotionPreview(url: String, vm: ProbeViewModel, modifier: Modifier, onState: (MotionState) -> Unit) {
    val context = LocalContext.current
    val reportState by rememberUpdatedState(onState)
    var frameReady by remember(url) { mutableStateOf(false) }
    val player = remember(url, vm) { ExoPlayer.Builder(context).build() }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onRenderedFirstFrame() {
                frameReady = true
                reportState(MotionState.PLAYING)
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED) reportState(MotionState.ENDED)
            }

            override fun onPlayerError(error: PlaybackException) {
                reportState(MotionState.FAILED)
            }
        }
        player.addListener(listener)
        player.setAudioAttributes(androidx.media3.common.AudioAttributes.DEFAULT, true)
        player.setMediaSource(previewSource(url, vm))
        player.playWhenReady = true
        player.prepare()
        onDispose {
            player.removeListener(listener)
            player.release()
        }
    }
    // 静态图保留在同一显示区域底层，避免首帧尚未合成到屏幕时露出背景。
    AndroidView(factory = {
        (LayoutInflater.from(it).inflate(R.layout.video_player, null) as PlayerView).apply {
            useController = false
            setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
            resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM
            setShutterBackgroundColor(android.graphics.Color.TRANSPARENT)
            isClickable = false
        }
    }, update = {
        it.alpha = if (frameReady) 1f else 0f
        it.player = player
    }, modifier = modifier.clipToBounds(), onRelease = { it.player = null })
}
