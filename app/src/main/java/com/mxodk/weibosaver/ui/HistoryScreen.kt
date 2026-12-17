package com.mxodk.weibosaver.ui

import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.Size as AndroidSize
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import coil3.compose.SubcomposeAsyncImage
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import com.mxodk.weibosaver.entry.ProbeViewModel
import com.mxodk.weibosaver.storage.HistoryEntry
import com.mxodk.weibosaver.storage.HistoryMedia
import com.mxodk.weibosaver.storage.readableUri
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val HistoryTime = DateTimeFormatter.ofPattern("HH:mm")
private val HistoryDate = DateTimeFormatter.ofPattern("yyyy年M月d日")
private val videoThumbnails = Dispatchers.IO.limitedParallelism(2)
private fun HistoryEntry.localTime() = Instant.ofEpochMilli(parsedAt).atZone(ZoneId.systemDefault())
private fun dateLabel(date: LocalDate): String = when (date) {
    LocalDate.now() -> "今天"
    LocalDate.now().minusDays(1) -> "昨天"
    else -> date.format(HistoryDate)
}

@Composable
internal fun HistoryPage(vm: ProbeViewModel, entryId: String?, listState: LazyListState, modifier: Modifier,
    onOpen: (String) -> Unit, onBack: () -> Unit, onCopy: (String) -> Unit, onError: (String) -> Unit) {
    val entriesResult by vm.historyEntries.collectAsStateWithLifecycle()
    val detailResult by vm.historyDetail.collectAsStateWithLifecycle()
    val currentDetail = detailResult?.takeIf { it.first == entryId }?.second
    val entries = entriesResult?.getOrNull()
    val detail = currentDetail?.getOrNull()
    val failed = (if (entryId == null) entriesResult?.isFailure else currentDetail?.isFailure) == true
    var confirmId by rememberSaveable { mutableStateOf<String?>(null) }
    var confirmAll by rememberSaveable { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    var previewIndex by rememberSaveable(entryId) { mutableStateOf<Int?>(null) }
    val scope = rememberCoroutineScope()
    Column(modifier.fillMaxSize()) {
        // 为「清空历史」预留同样的标题栏高度，列表到达时标题不重新定位。
        Row(Modifier.fillMaxWidth().heightIn(min=56.dp).padding(
            start=if (entryId == null) ReaderPageHorizontalPadding else 0.dp,end=12.dp,top=4.dp,bottom=4.dp),
            verticalAlignment=Alignment.CenterVertically) {
            if (entryId == null) {
                ReaderPageTitle("解析历史",Modifier.weight(1f))
                if (!entries.isNullOrEmpty()) TextButton(onClick={ confirmAll = true }) { Text("清空历史") }
            } else {
                IconButton(onClick=onBack,modifier=Modifier.size(48.dp).semantics { contentDescription="返回历史列表" }) {
                    // 调整箭头的可见位置，与一级标题左边缘对齐。
                    HistoryGlyph(HistorySymbol.BACK,Modifier.offset(x=(-3.5).dp))
                }
                Text("历史详情",Modifier.weight(1f).offset(x=(-4).dp),style=MaterialTheme.typography.titleMedium,
                    fontSize=20.sp,fontWeight=FontWeight.SemiBold)
            }
        }
        when {
            failed -> HistoryEmpty("历史记录加载失败") { TextButton(onClick=vm::refreshHistory) { Text("重试") } }
            entryId == null && !entries.isNullOrEmpty() -> {
                val groups = remember(entries) { entries.groupBy { it.localTime().toLocalDate() } }
                LazyColumn(state=listState, contentPadding=PaddingValues(horizontal=16.dp, vertical=8.dp),
                    verticalArrangement=Arrangement.spacedBy(10.dp)) {
                    groups.forEach { (date, records) ->
                        item(key=date.toString()) { Text(dateLabel(date), style=MaterialTheme.typography.titleSmall) }
                        items(records, key={ it.id }) { record ->
                            HistoryListCard(record, onOpen={ onOpen(record.id) },
                                onCopy={ onCopy(record.originalLink) },onDelete={ confirmId=record.id })
                        }
                    }
                }
            }
            detail != null -> {
                HistoryDetail(detail, onCopy={ onCopy(detail.originalLink) }, onDelete={ confirmId=detail.id },
                    onPreview={ previewIndex=it })
                previewIndex?.takeIf { it in detail.media.indices }?.let { index ->
                    HistoryPreview(detail.media,index,onClose={ previewIndex=null })
                }
            }
            entryId == null && entriesResult != null -> HistoryEmpty("暂无解析历史")
            entryId != null && currentDetail != null -> HistoryEmpty("这条记录已不存在")
            else -> Unit
        }
    }

    if (confirmAll || confirmId != null) {
        val all = confirmAll
        val id = confirmId
        fun dismiss() { confirmAll=false; confirmId=null }
        fun confirmDelete() {
            deleting=true
            scope.launch {
                try {
                    vm.deleteHistory(if (all) null else requireNotNull(id))
                    dismiss()
                    if (entryId != null) onBack()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    dismiss()
                    onError("未能删除历史记录，请重试")
                } finally { deleting=false }
            }
        }
        val colors = MaterialTheme.colorScheme
        AlertDialog(onDismissRequest={ if (!deleting) dismiss() },
            shape=RoundedCornerShape(22.dp),containerColor=colors.surface,
            title={ Text(if (all) "清空解析历史？" else "删除这条记录？",
                style=MaterialTheme.typography.titleMedium,fontSize=20.sp,fontWeight=FontWeight.SemiBold) },
            text={ Text("已下载的文件仍保存在原位置。",style=MaterialTheme.typography.bodyMedium) },
            confirmButton={
                // 两个操作使用相同的尺寸和样式，字号放大换行时仍同高。
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min),horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                    val button = Modifier.weight(1f).fillMaxHeight().heightIn(min=48.dp)
                    val padding = PaddingValues(horizontal=8.dp,vertical=8.dp)
                    FilledTonalButton(onClick=::dismiss,enabled=!deleting,modifier=button,contentPadding=padding,
                        colors=ButtonDefaults.filledTonalButtonColors(containerColor=colors.surfaceContainer,
                            contentColor=colors.onSurface)) { Text("取消",textAlign=TextAlign.Center) }
                    FilledTonalButton(onClick=::confirmDelete,enabled=!deleting,modifier=button,contentPadding=padding,
                        colors=ButtonDefaults.filledTonalButtonColors(containerColor=colors.errorContainer,
                            contentColor=colors.onErrorContainer)) {
                        Text(if (all) "清空历史" else "删除记录",textAlign=TextAlign.Center)
                    }
                }
            })
    }
}

@Composable
private fun HistoryEmpty(message: String, action: @Composable () -> Unit = {}) {
    Column(Modifier.fillMaxWidth().padding(32.dp), horizontalAlignment=Alignment.CenterHorizontally) {
        Text(message,color=MaterialTheme.colorScheme.onSurfaceVariant)
        action()
    }
}

@Composable
private fun HistoryListCard(record: HistoryEntry, onOpen: () -> Unit, onCopy: () -> Unit, onDelete: () -> Unit) {
    Surface(onClick=onOpen, shape=RoundedCornerShape(16.dp), color=MaterialTheme.colorScheme.surface) {
        Column(Modifier.fillMaxWidth().padding(horizontal=12.dp, vertical=10.dp), verticalArrangement=Arrangement.spacedBy(5.dp)) {
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                Text(record.author.ifBlank { "微博帖子" },Modifier.weight(1f),style=MaterialTheme.typography.titleMedium,
                    maxLines=1,overflow=TextOverflow.Ellipsis)
                Text(record.localTime().format(HistoryTime),style=MaterialTheme.typography.bodySmall,
                    color=MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (record.text.isNotBlank()) Text(record.text,style=MaterialTheme.typography.bodyMedium,maxLines=2,overflow=TextOverflow.Ellipsis)
            Row(verticalAlignment=Alignment.Bottom) {
                if (record.media.isEmpty()) {
                    Text("未下载媒体",Modifier.weight(1f).padding(bottom=12.dp),style=MaterialTheme.typography.bodySmall,
                        color=MaterialTheme.colorScheme.onSurfaceVariant)
                } else Row(Modifier.weight(1f),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                    record.media.forEach { media ->
                        key(media.uri) { LocalHistoryTile(media,Modifier.weight(1f,fill=false).width(60.dp).aspectRatio(1f),compact=true) }
                    }
                    repeat(3-record.media.size) { Spacer(Modifier.weight(1f)) }
                }
                RecordActions(onCopy,onDelete)
            }
        }
    }
}

@Composable
private fun HistoryDetail(record: HistoryEntry, onCopy: () -> Unit, onDelete: () -> Unit, onPreview: (Int) -> Unit) {
    LazyColumn(contentPadding=PaddingValues(horizontal=16.dp, vertical=8.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
        item {
            Surface(shape=RoundedCornerShape(16.dp),color=MaterialTheme.colorScheme.surface) {
                Column(Modifier.fillMaxWidth().padding(12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                    Text(record.author.ifBlank { "微博帖子" },style=MaterialTheme.typography.titleMedium)
                    val time = record.localTime()
                    Text("${dateLabel(time.toLocalDate())} ${time.format(HistoryTime)}",style=MaterialTheme.typography.bodySmall)
                    SelectionContainer { Text(record.text.ifBlank { "未获取到正文" },style=MaterialTheme.typography.bodyMedium) }
                    Box(Modifier.align(Alignment.End)) { RecordActions(onCopy,onDelete) }
                }
            }
        }
        item {
            Row(Modifier.fillMaxWidth().padding(horizontal=4.dp),horizontalArrangement=Arrangement.SpaceBetween) {
                Text("已下载媒体",style=MaterialTheme.typography.titleMedium)
                Text("${record.media.size} 项",style=MaterialTheme.typography.bodySmall)
            }
        }
        if (record.media.isEmpty()) item { HistoryEmpty("未下载媒体") }
        items(record.media.withIndex().chunked(3),key={ it.first().value.uri }) { row ->
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                row.forEach { (index,media) ->
                    LocalHistoryTile(media,Modifier.weight(1f).aspectRatio(1f),onOpen={ onPreview(index) })
                }
                repeat(3-row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun RecordActions(onCopy: () -> Unit, onDelete: () -> Unit) {
    Row {
        IconButton(onClick=onCopy,modifier=Modifier.semantics { contentDescription="复制原链接" },
            colors=IconButtonDefaults.iconButtonColors(contentColor=MaterialTheme.colorScheme.primary)) { HistoryGlyph(HistorySymbol.LINK) }
        IconButton(onClick=onDelete,modifier=Modifier.semantics { contentDescription="删除记录" },
            colors=IconButtonDefaults.iconButtonColors(contentColor=MaterialTheme.colorScheme.error)) { HistoryGlyph(HistorySymbol.DELETE) }
    }
}

private data class ResolvedHistoryMedia(val checked: Boolean = false, val uri: Uri? = null)

@Composable
private fun resolvedHistoryMedia(media: HistoryMedia): State<ResolvedHistoryMedia> {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    return produceState(ResolvedHistoryMedia(),media,owner) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            value = ResolvedHistoryMedia(true, withContext(Dispatchers.IO) { media.readableUri(context) })
        }
    }
}

@Composable
private fun LocalHistoryTile(media: HistoryMedia, modifier: Modifier, compact: Boolean = false,
    full: Boolean = false, onOpen: (() -> Unit)? = null, onSize: (Int, Int) -> Unit = { _, _ -> }) {
    val context = LocalContext.current
    val result by resolvedHistoryMedia(media)
    val uri = result.uri
    val bounds = if (full) modifier else modifier.clip(RoundedCornerShape(9.dp)).background(MaterialTheme.colorScheme.surfaceContainer)
    val label = if (media.isVideo) "打开视频预览" else "打开图片预览"
    Box(if (onOpen != null && uri != null) bounds.clickable(onClickLabel=label,onClick=onOpen) else bounds,
        contentAlignment=Alignment.Center) {
        if (uri != null && media.isVideo) HistoryVideoThumbnail(uri,full)
        else if (uri != null) {
            val request = remember(uri,full) { ImageRequest.Builder(context).data(uri).size(if (full) 2048 else 384)
                .memoryCachePolicy(CachePolicy.DISABLED).diskCachePolicy(CachePolicy.DISABLED).build() }
            SubcomposeAsyncImage(request,contentDescription="已下载图片",modifier=Modifier.fillMaxSize(),
                contentScale=if (full) ContentScale.Fit else ContentScale.Crop,
                onSuccess={ onSize(it.result.image.width,it.result.image.height) },
                error={ HistoryPlaceholder(compact,isVideo=false) })
        } else if (result.checked) HistoryPlaceholder(compact,media.isVideo)
    }
}

@Composable
private fun HistoryVideoThumbnail(uri: Uri, full: Boolean) {
    val context=LocalContext.current
    val thumbnail by produceState<Bitmap?>(null,uri) {
        value=withContext(videoThumbnails) {
            // 先请求系统缩略图，自选目录无法提供时尝试读取本地视频帧。
            runCatching { context.contentResolver.loadThumbnail(uri,AndroidSize(256,256),null) }.getOrNull()
                ?: runCatching {
                    MediaMetadataRetriever().use { player ->
                        player.setDataSource(context,uri)
                        player.getScaledFrameAtTime(-1L,MediaMetadataRetriever.OPTION_CLOSEST_SYNC,256,256)
                    }
                }.getOrNull()
        }
    }
    Box(Modifier.fillMaxSize().semantics { contentDescription="已下载视频" },contentAlignment=Alignment.Center) {
        thumbnail?.let { bitmap ->
            Image(bitmap.asImageBitmap(),null,Modifier.fillMaxSize(),
                contentScale=if (full) ContentScale.Fit else ContentScale.Crop)
        }
        Box(Modifier.size(28.dp).background(Color.Black.copy(alpha=.6f),CircleShape),contentAlignment=Alignment.Center) {
            CompositionLocalProvider(LocalContentColor provides Color.White) { HistoryGlyph(HistorySymbol.PLAY) }
        }
    }
}

@Composable
private fun HistoryPlaceholder(compact: Boolean, isVideo: Boolean) {
    val message = if (isVideo) "原视频不可访问" else "原图不可访问"
    if (compact) HistoryGlyph(HistorySymbol.IMAGE,Modifier.semantics { contentDescription=message })
    else Column(horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(4.dp)) {
        HistoryGlyph(HistorySymbol.IMAGE)
        Text(message,style=MaterialTheme.typography.labelSmall,textAlign=TextAlign.Center)
    }
}

@Composable
private fun HistoryPreview(media: List<HistoryMedia>, initial: Int, onClose: () -> Unit) {
    val pager = rememberPagerState(initialPage=initial,pageCount={ media.size })
    var zoom by remember { mutableFloatStateOf(1f) }
    var reset by remember { mutableIntStateOf(0) }
    var controls by remember { mutableStateOf(true) }
    LaunchedEffect(pager.currentPage) { zoom=1f; controls=true }
    Dialog(onDismissRequest=onClose, properties=DialogProperties(usePlatformDefaultWidth=false,decorFitsSystemWindows=false)) {
        PreviewSystemBars()
        PreviewSurface {
            Box(Modifier.fillMaxSize()) {
                HorizontalPager(state=pager,userScrollEnabled=zoom<=1f,modifier=Modifier.fillMaxSize(),key={ media[it].uri }) { page ->
                    val item=media[page]
                    if (item.isVideo) {
                        if (page==pager.settledPage && !pager.isScrollInProgress) {
                            val result by resolvedHistoryMedia(item)
                            val uri=result.uri
                            if (uri!=null) LocalVideoPreview(uri,Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing),visible=true)
                            else if (result.checked) Box(Modifier.fillMaxSize(),contentAlignment=Alignment.Center) {
                                HistoryPlaceholder(compact=false,isVideo=true)
                            }
                        } else LocalHistoryTile(item,Modifier.fillMaxSize(),full=true)
                    } else ZoomableFrame(item.uri,page==pager.currentPage,reset,{ controls=!controls },
                        { if (page==pager.currentPage) zoom=it }) { modifier, onSize ->
                        LocalHistoryTile(item,modifier,full=true,onSize=onSize)
                    }
                }
                if (controls || media[pager.currentPage].isVideo) {
                    PreviewHeader(pager.currentPage+1,media.size,Modifier.align(Alignment.TopCenter),onClose)
                    if (zoom>1f) Box(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(8.dp)) {
                        ResetZoomButton(zoom) { reset++ }
                    }
                }
            }
        }
    }
}

internal enum class HistorySymbol { LINK, DELETE, CLOCK, PARSE, BACK, IMAGE, PLAY }

@Composable
internal fun HistoryGlyph(symbol: HistorySymbol, modifier: Modifier = Modifier) {
    val color = LocalContentColor.current
    Canvas(modifier.size(22.dp)) {
        val scale = size.width / 24f
        val stroke = Stroke(1.8f*scale)
        fun line(x: Float,y: Float,toX: Float,toY: Float) {
            drawLine(color,Offset(x*scale,y*scale),Offset(toX*scale,toY*scale),stroke.width,StrokeCap.Round)
        }
        fun box(x: Float,y: Float,w: Float,h: Float,r: Float) {
            drawRoundRect(color,Offset(x*scale,y*scale),Size(w*scale,h*scale),CornerRadius(r*scale),style=stroke)
        }
        when (symbol) {
            HistorySymbol.LINK -> rotate(-42f) {
                drawArc(color,45f,275f,false,Offset(2f*scale,8f*scale),Size(10f*scale,8f*scale),style=stroke)
                drawArc(color,225f,275f,false,Offset(12f*scale,8f*scale),Size(10f*scale,8f*scale),style=stroke)
                line(8f,12f,16f,12f)
            }
            HistorySymbol.DELETE -> { box(6f,7f,12f,14f,2f); line(4f,7f,20f,7f); line(9f,4f,15f,4f) }
            HistorySymbol.CLOCK -> { drawCircle(color,9f*scale,style=stroke); line(12f,6f,12f,12f); line(12f,12f,16f,12f) }
            HistorySymbol.PARSE -> { line(5f,19f,18f,6f); line(11f,6f,18f,6f); line(18f,6f,18f,13f) }
            HistorySymbol.BACK -> { line(14f,6f,8f,12f); line(8f,12f,14f,18f) }
            HistorySymbol.IMAGE -> { box(3f,4f,18f,16f,2f); line(5f,17f,10f,12f); line(10f,12f,15f,17f); line(14f,16f,17f,13f); line(17f,13f,20f,16f) }
            HistorySymbol.PLAY -> drawPath(Path().apply {
                moveTo(9f*scale,6f*scale); lineTo(18f*scale,12f*scale); lineTo(9f*scale,18f*scale); close()
            },color)
        }
    }
}
