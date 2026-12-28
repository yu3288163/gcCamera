package com.engcamera.workspace

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForwardIos
import androidx.compose.material.icons.filled.ArrowBackIosNew
import androidx.compose.material.icons.filled.ArrowForwardIos
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.engcamera.backend.ApiClient
import com.engcamera.backend.MediaItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun MediaPanel(s: WorkspaceState, vm: WorkspaceViewModel) {
    if (!s.loggedIn) return NotLoggedIn()
    val context = LocalContext.current
    var keyword by remember { mutableStateOf("") }
    var viewing by remember { mutableIntStateOf(-1) }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedTextField(
                value = keyword,
                onValueChange = { keyword = it },
                label = { Text("搜索地址 / 水印 / 拍摄人") },
                singleLine = true,
                modifier = Modifier.weight(1f),
                trailingIcon = {
                    IconButton(onClick = { vm.loadMedia(keyword = keyword) }) {
                        Icon(Icons.Default.Search, contentDescription = "搜索")
                    }
                },
            )
            Spacer(Modifier.width(8.dp))
            TextButton(onClick = { vm.loadMedia(keyword = keyword) }) { Text("刷新") }
        }
        // 素材范围：对齐老项目 AlbumActivity 的个人 + 团队 + 超管全量
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            FilterChip(
                selected = s.mediaScope == "mine",
                onClick = { vm.loadMedia("mine", keyword) },
                label = { Text("我的素材") },
            )
            if (s.currentTeamId > 0) {
                FilterChip(
                    selected = s.mediaScope == "team",
                    onClick = { vm.loadMedia("team", keyword) },
                    label = { Text("团队素材") },
                )
            }
            if (s.user?.isSuperAdmin == true) {
                FilterChip(
                    selected = s.mediaScope == "all" || s.mediaScope == "auto",
                    onClick = { vm.loadMedia("all", keyword) },
                    label = { Text("全部素材（超管）") },
                )
            }
        }
        Text(
            "共 ${s.mediaCount} 条 · 已加载 ${s.media.size} 条",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp),
        )
        if (s.media.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("暂无素材", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(6.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                items(s.media, key = { it.id }) { item ->
                    val idx = s.media.indexOf(item)
                    Card(
                        shape = RoundedCornerShape(8.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(1f)
                            .clickable { viewing = idx },
                    ) {
                        Box(Modifier.fillMaxSize()) {
                            AsyncImage(
                                model = ApiClient.fixMediaUrl(item.mediaUrl),
                                contentDescription = item.address,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                            if (item.address.isNotBlank()) {
                                Text(
                                    item.address,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = androidx.compose.ui.graphics.Color.White,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier
                                        .align(Alignment.BottomStart)
                                        .fillMaxWidth()
                                        .background(androidx.compose.ui.graphics.Color(0x99000000))
                                        .padding(horizontal = 4.dp, vertical = 2.dp),
                                )
                            }
                        }
                    }
                }
                item(span = { GridItemSpan(3) }) {
                    if (s.mediaHasMore) {
                        Box(Modifier.fillMaxWidth().padding(vertical = 10.dp), contentAlignment = Alignment.Center) {
                            Button(
                                onClick = { vm.loadMedia(keyword = keyword, append = true) },
                                enabled = !s.mediaLoadingMore,
                            ) {
                                Text(if (s.mediaLoadingMore) "加载中..." else "加载更多（${s.media.size}/${s.mediaCount}）")
                            }
                        }
                    } else {
                        Text(
                            "已显示全部 ${s.media.size} 条",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 10.dp).fillMaxWidth(),
                        )
                    }
                }
            }
        }
    }
    if (viewing in s.media.indices) {
        MediaViewerDialog(
            items = s.media,
            index = viewing,
            onIndexChange = { viewing = it },
            onDismiss = { viewing = -1 },
            onDelete = { id ->
                vm.deleteMedia(id)
                viewing = -1
            },
            onDownload = { item, url ->
                vm.toast("正在下载到相册：${item.address.ifBlank { item.id.toString() }}")
                vm.downloadMedia(context, item, url)
            },
        )
    }
}

@Composable
private fun MediaViewerDialog(
    items: List<MediaItem>,
    index: Int,
    onIndexChange: (Int) -> Unit,
    onDismiss: () -> Unit,
    onDelete: (Int) -> Unit,
    onDownload: (MediaItem, String) -> Unit,
) {
    val item = items[index]
    val viewerContext = LocalContext.current
    var confirmDelete by remember { mutableStateOf(false) }
    var showOrigin by remember { mutableStateOf(false) }
    val hasOrigin = item.originUrl.isNotBlank()
    val hasCoord = (item.lat.toDoubleOrNull() ?: 0.0) != 0.0 &&
        (item.lng.toDoubleOrNull() ?: 0.0) != 0.0
    val displayUrl = if (showOrigin && hasOrigin) {
        ApiClient.fixMediaUrl(item.originUrl)
    } else {
        ApiClient.fixMediaUrl(item.mediaUrl)
    }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .background(androidx.compose.ui.graphics.Color(0xFF0C0E12)),
        ) {
            Row(
                Modifier.fillMaxWidth().padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Default.ArrowBackIosNew, contentDescription = "关闭",
                        tint = androidx.compose.ui.graphics.Color.White)
                }
                Text(
                    "${index + 1} / ${items.size}",
                    color = androidx.compose.ui.graphics.Color.White,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = { onDownload(item, displayUrl) }) {
                    Icon(Icons.Default.Download, contentDescription = "保存到相册",
                        tint = androidx.compose.ui.graphics.Color.White)
                }
                IconButton(onClick = { confirmDelete = true }) {
                    Icon(Icons.Default.Delete, contentDescription = "删除",
                        tint = androidx.compose.ui.graphics.Color(0xFFFF8A80))
                }
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                // 左右直接滑动切图 + 双击放大；< > 按钮保留作为快捷入口
                SwipePhotoViewer(
                    count = items.size,
                    index = index,
                    onIndexChange = onIndexChange,
                    modifier = Modifier.padding(horizontal = 8.dp),
                ) { page ->
                    val it = items[page]
                    val url = if (showOrigin && it.originUrl.isNotBlank()) {
                        ApiClient.fixMediaUrl(it.originUrl)
                    } else {
                        ApiClient.fixMediaUrl(it.mediaUrl)
                    }
                    AsyncImage(
                        model = url,
                        contentDescription = it.address,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                if (index > 0) {
                    IconButton(
                        onClick = { onIndexChange(index - 1) },
                        modifier = Modifier.align(Alignment.CenterStart).size(48.dp),
                    ) {
                        Icon(Icons.Default.ArrowBackIosNew, contentDescription = "上一张",
                            tint = androidx.compose.ui.graphics.Color.White)
                    }
                }
                if (index < items.size - 1) {
                    IconButton(
                        onClick = { onIndexChange(index + 1) },
                        modifier = Modifier.align(Alignment.CenterEnd).size(48.dp),
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowForwardIos, contentDescription = "下一张",
                            tint = androidx.compose.ui.graphics.Color.White)
                    }
                }
            }
            Column(
                Modifier
                    .fillMaxWidth()
                    .background(androidx.compose.ui.graphics.Color(0xDD191C20))
                    .padding(14.dp),
            ) {
                if (hasOrigin || hasCoord) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (hasOrigin) {
                            Button(onClick = { showOrigin = !showOrigin }) {
                                Text(if (showOrigin) "看水印图" else "看原图（无水印）")
                            }
                        }
                        if (hasCoord) {
                            Button(
                                onClick = {
                                    com.engcamera.util.MapNavigation.open(
                                        viewerContext, item.lat, item.lng, item.address,
                                    )
                                },
                            ) {
                                Icon(Icons.Default.LocationOn, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("导航到这里")
                            }
                        }
                        if (hasOrigin) {
                            Text(
                                if (showOrigin) "当前：原图" else "当前：水印图",
                                color = androidx.compose.ui.graphics.Color(0xFFA2C9FF),
                                style = MaterialTheme.typography.labelSmall,
                            )
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                }
                Text(
                    listOfNotNull(item.address.ifBlank { null }, item.projectName.ifBlank { null }).joinToString(" · "),
                    color = androidx.compose.ui.graphics.Color.White,
                    style = MaterialTheme.typography.titleSmall,
                )
                val time = runCatching {
                    SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.CHINA).format(Date(item.createTime * 1000))
                }.getOrDefault("")
                Text(
                    listOfNotNull(item.username.ifBlank { null }, item.teamName.ifBlank { null }, time.ifBlank { null })
                        .joinToString(" · "),
                    color = androidx.compose.ui.graphics.Color(0xFFC3C6CF),
                    style = MaterialTheme.typography.labelSmall,
                )
                if (item.waterInfo.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        item.waterInfo,
                        color = androidx.compose.ui.graphics.Color(0xFFA2C9FF),
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("删除素材") },
            text = { Text("确定从后台删除这条素材吗？") },
            confirmButton = {
                Button(onClick = { confirmDelete = false; onDelete(item.id) }) { Text("删除") }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text("取消") }
            },
        )
    }
}

fun WorkspaceViewModel.downloadMedia(context: Context, item: MediaItem, urlArg: String? = null) = launch {
    val url = urlArg?.takeIf { it.isNotBlank() } ?: ApiClient.fixMediaUrl(item.mediaUrl)
    val isOrigin = url == ApiClient.fixMediaUrl(item.originUrl) && item.originUrl.isNotBlank()
    val result = runCatching {
        withContext(Dispatchers.IO) {
            val conn = URL(url).openConnection() as HttpURLConnection
            conn.connectTimeout = 15_000
            conn.readTimeout = 30_000
            val bytes = try {
                conn.inputStream.use { it.readBytes() }
            } finally {
                conn.disconnect()
            }
            val name = "${if (isOrigin) "ORIG" else "WM"}_${System.currentTimeMillis()}.jpg"
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, name)
                put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                put(
                    MediaStore.Images.Media.RELATIVE_PATH,
                    Environment.DIRECTORY_PICTURES + "/水印相机",
                )
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
            val uri: Uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                ?: error("保存失败")
            context.contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
            values.clear()
            values.put(MediaStore.Images.Media.IS_PENDING, 0)
            context.contentResolver.update(uri, values, null, null)
            uri
        }
    }
    result.fold(
        onSuccess = { toast("已保存到相册 Pictures/水印相机") },
        onFailure = { toast("下载失败：${it.message ?: ""}") },
    )
}
