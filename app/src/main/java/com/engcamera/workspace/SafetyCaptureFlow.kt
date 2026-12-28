package com.engcamera.workspace

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForwardIos
import androidx.compose.material.icons.filled.ArrowBackIosNew
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

/** 对齐老项目 CameraActivity.SAFETY_SUB_TYPES */
val SAFETY_SUB_TYPES = arrayOf("生产工具", "安全防护", "施工人员", "施工现场", "其他")

/** 安全交底表头（对齐老项目 SafetyFormActivity.startCapture 传入的 EXTRA_SAFETY_HEADER） */
data class SafetyHeader(
    val category: String = "",
    val project: String = "",
    val unit: String = "",
    val site: String = "",
    val workers: String = "",
    val disclosureDate: String = SimpleDateFormat("yyyy-MM-dd", Locale.CHINA).format(Date()),
    val remark: String = "",
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("category", category)
        put("project", project)
        put("unit", unit)
        put("site", site)
        put("workers", workers)
        put("disclosure_date", disclosureDate)
        put("remark", remark)
    }

    companion object {
        fun from(o: JSONObject) = SafetyHeader(
            category = o.optString("category", ""),
            project = o.optString("project", ""),
            unit = o.optString("unit", ""),
            site = o.optString("site", ""),
            workers = o.optString("workers", ""),
            disclosureDate = o.optString("disclosure_date", ""),
            remark = o.optString("remark", ""),
        )
    }
}

/** 交底批次中的单张照片（对齐老项目 CameraActivity.SafetyPhotoItem） */
data class SafetyPhotoItem(
    val id: String = "${System.currentTimeMillis()}_${(Math.random() * 1000).toInt()}",
    val wmPath: String = "",
    val originPath: String = "",
    val subType: String = "施工现场",
    val thumb: Bitmap? = null,
)

/**
 * 离线交底批次持久化（对齐老项目 SafetyBatchManager）：
 * 照片全部入 UploadQueue 后保存 header + batchId；UploadQueue 把该批次全部图片
 * 上传成功时自动调用 safety/create，即使提交时无网络也能续传完成。
 */
object SafetyBatchStore {
    private fun file(context: android.content.Context) = File(context.filesDir, "safety_batches.json")

    @Synchronized
    fun save(context: android.content.Context, batchId: String, header: JSONObject, ids: List<String>) {
        val arr = runCatching { JSONArray(file(context).readText(Charsets.UTF_8)) }.getOrDefault(JSONArray())
        val filtered = JSONArray()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            if (o.optString("batchId", "") != batchId) filtered.put(o)
        }
        filtered.put(JSONObject().apply {
            put("batchId", batchId)
            put("header", header)
            put("taskIds", JSONArray(ids))
            put("createdAt", System.currentTimeMillis())
        })
        file(context).writeText(filtered.toString(), Charsets.UTF_8)
    }

    @Synchronized
    fun find(context: android.content.Context, batchId: String): Pair<JSONObject, Set<String>>? {
        val arr = runCatching { JSONArray(file(context).readText(Charsets.UTF_8)) }.getOrDefault(JSONArray())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            if (o.optString("batchId", "") == batchId) {
                val ids = o.optJSONArray("taskIds")
                val set = mutableSetOf<String>()
                if (ids != null) for (j in 0 until ids.length()) set.add(ids.optString(j, ""))
                val header = o.optJSONObject("header") ?: return null
                return header to set
            }
        }
        return null
    }

    @Synchronized
    fun remove(context: android.content.Context, batchId: String) {
        val arr = runCatching { JSONArray(file(context).readText(Charsets.UTF_8)) }.getOrDefault(JSONArray())
        val kept = JSONArray()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            if (o.optString("batchId", "") != batchId) kept.put(o)
        }
        file(context).writeText(kept.toString(), Charsets.UTF_8)
    }

    fun newBatchId(): String = "SB_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(8)}"
}

/** 安全交底「在线拍照」表单：填完表头后拉起相机连续拍照，而不是关联历史素材 */
@Composable
fun SafetyOnlineForm(
    initial: SafetyHeader = SafetyHeader(),
    onDraftChange: (SafetyHeader) -> Unit = {},
    loadOptions: suspend (String, String, String, String) -> List<String>,
    loadRoster: suspend (String) -> List<String> = { emptyList() },
    onStartCapture: (SafetyHeader) -> Unit,
    onDismiss: () -> Unit,
) {
    var category by remember { mutableStateOf(initial.category) }
    var project by remember { mutableStateOf(initial.project) }
    var unit by remember { mutableStateOf(initial.unit) }
    var site by remember { mutableStateOf(initial.site) }
    val workers = remember { mutableStateListOf<String>().apply { addAll(initial.workers.split(",").filter { it.isNotBlank() }) } }
    var remark by remember { mutableStateOf(initial.remark) }
    var error by remember { mutableStateOf<String?>(null) }

    androidx.compose.runtime.LaunchedEffect(
        category, project, unit, site, workers.joinToString(","), remark,
    ) {
        onDraftChange(
            SafetyHeader(
                category = category, project = project, unit = unit, site = site,
                workers = workers.joinToString(","), disclosureDate = initial.disclosureDate,
                remark = remark,
            ),
        )
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 680.dp),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 8.dp),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 14.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "安全交底 · 在线拍照",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onDismiss) { Text("退出") }
            }
            Text(
                "填写表头后进入连续拍照，水印自动带上交底信息；提交后自动生成一条交底记录",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(10.dp))
            SafetyHeaderFields(
                category = category,
                onCategory = { category = it; project = ""; unit = ""; site = "" },
                project = project,
                onProject = { project = it; site = "" },
                unit = unit,
                onUnit = { unit = it },
                site = site,
                onSite = { site = it },
                workers = workers,
                onWorkersChange = { list -> workers.clear(); workers.addAll(list) },
                remark = remark,
                onRemark = { remark = it },
                loadOptions = loadOptions,
                loadRoster = loadRoster,
            )
            if (error != null) {
                Spacer(Modifier.height(6.dp))
                Text(error!!, color = Color(0xFFFF8A80), style = MaterialTheme.typography.labelSmall)
            }
            Spacer(Modifier.height(12.dp))
            Button(
                onClick = {
                    when {
                        category.isBlank() -> error = "请选择施工类别"
                        workers.isEmpty() -> error = "请至少选择或添加一名施工人员"
                        else -> onStartCapture(
                            SafetyHeader(
                                category = category.trim(),
                                project = project.trim(),
                                unit = unit.trim(),
                                site = site.trim(),
                                workers = workers.joinToString(","),
                                remark = remark.trim(),
                            ),
                        )
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("开始拍照") }
        }
    }
}

/**
 * 安全交底在线拍照批次面板：保持与普通拍照一致的「中央大圆快门」布局，
 * 不再用占空间的大块自定义面板；已拍缩略图点开即全屏放大查看/左右滑动/改类型/删除。
 */
@Composable
fun SafetyCapturePanel(
    batch: List<SafetyPhotoItem>,
    subType: String,
    submitting: Boolean,
    onChangeSubType: (String) -> Unit,
    onOpenViewer: (Int) -> Unit,
    onSubmit: () -> Unit,
    onBackToForm: () -> Unit,
    shutter: @Composable (Modifier) -> Unit,
) {
    val shell = RoundedCornerShape(10.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(bottom = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // 紧凑状态条：张数 + 返回表头 + 提交交底
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "安全交底 · 已拍 ${batch.size} 张",
                color = Color.White,
                style = MaterialTheme.typography.labelMedium,
                modifier = Modifier.weight(1f),
            )
            TextButton(
                onClick = onBackToForm,
                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
            ) { Text("返回表头", color = Color(0xFF90CAF9), fontSize = 11.sp) }
            Button(
                onClick = onSubmit,
                enabled = batch.size >= 2 && !submitting,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                modifier = Modifier.height(30.dp),
            ) { Text(if (submitting) "提交中…" else "提交交底", fontSize = 11.sp) }
        }
        // 与普通 BottomBar 同高的下行：左=已拍缩略图（点开放大查看），中=标准大圆快门，右=当前子类型
        Box(Modifier.fillMaxWidth().height(80.dp)) {
            Box(
                Modifier
                    .align(Alignment.CenterStart)
                    .padding(start = 24.dp)
                    .size(52.dp)
                    .clip(shell)
                    .background(Color(0x33FFFFFF))
                    .clickable { if (batch.isNotEmpty()) onOpenViewer(batch.lastIndex) },
                contentAlignment = Alignment.Center,
            ) {
                val last = batch.lastOrNull()
                if (last != null) {
                    last.thumb?.let {
                        Image(
                            bitmap = it.asImageBitmap(),
                            contentDescription = "已拍交底照片",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                    Text(
                        "${batch.size}",
                        color = Color.White,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .background(Color(0xCC000000), RoundedCornerShape(bottomStart = 6.dp))
                            .padding(horizontal = 5.dp),
                    )
                } else {
                    Icon(
                        Icons.Default.PhotoCamera,
                        contentDescription = "暂无交底照片",
                        tint = Color.White,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
            // 中央大圆快门（与普通拍照完全同源）
            shutter(Modifier.align(Alignment.Center))
            Box(
                Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 24.dp)
                    .clip(shell)
                    .background(Color(0x33FFFFFF))
                    .clickable {
                        val idx = SAFETY_SUB_TYPES.indexOf(subType)
                        onChangeSubType(SAFETY_SUB_TYPES[(idx + 1) % SAFETY_SUB_TYPES.size])
                    }
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(subType, color = Color.White, fontSize = 11.sp, maxLines = 1)
            }
        }
        // 子类型胶囊（紧凑一行，决定下一张照片的类型）
        Row(
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 10.dp),
        ) {
            SAFETY_SUB_TYPES.forEach { t ->
                FilterChip(
                    selected = t == subType,
                    onClick = { onChangeSubType(t) },
                    label = { Text(t, fontSize = 10.sp) },
                    modifier = Modifier.padding(end = 4.dp),
                )
            }
        }
        Spacer(Modifier.height(4.dp))
    }
}

/** 交底已拍照片全屏查看：左右滑动 + 双击放大 + 改单张子类型 + 删除 */
@Composable
fun SafetyBatchViewerDialog(
    batch: List<SafetyPhotoItem>,
    initialIndex: Int,
    onPickPhotoSubType: (String, String) -> Unit,
    onRemovePhoto: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var index by remember(initialIndex) {
        mutableIntStateOf(initialIndex.coerceIn(0, (batch.size - 1).coerceAtLeast(0)))
    }
    val current = batch.getOrNull(index)
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier
                .fillMaxSize()
                .background(Color(0xFF0C0E12)),
        ) {
            Row(
                Modifier.fillMaxWidth().padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Default.ArrowBackIosNew, contentDescription = "关闭", tint = Color.White)
                }
                Text(
                    "交底照片 ${index + 1} / ${batch.size}",
                    color = Color.White,
                    modifier = Modifier.weight(1f),
                )
                if (current != null) {
                    IconButton(onClick = {
                        onRemovePhoto(current.id)
                        if (batch.size <= 1) onDismiss()
                        else index = (index - 1).coerceAtLeast(0)
                    }) {
                        Icon(Icons.Default.Delete, contentDescription = "删除本张", tint = Color(0xFFFF8A80))
                    }
                }
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                SwipePhotoViewer(
                    count = batch.size,
                    index = index,
                    onIndexChange = { index = it },
                ) { page ->
                    val item = batch[page]
                    val wmFile = item.wmPath.takeIf { it.isNotBlank() }?.let(::File)
                    if (wmFile?.exists() == true) {
                        // 放大查看加载烧制后的高清水印图，而不是 1/8 缩略图
                        AsyncImage(
                            model = wmFile,
                            contentDescription = item.subType,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        item.thumb?.let {
                            Image(
                                bitmap = it.asImageBitmap(),
                                contentDescription = item.subType,
                                contentScale = ContentScale.Fit,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                    }
                }
                if (index > 0) {
                    IconButton(
                        onClick = { index = (index - 1).coerceAtLeast(0) },
                        modifier = Modifier.align(Alignment.CenterStart).size(48.dp),
                    ) {
                        Icon(Icons.Default.ArrowBackIosNew, contentDescription = "上一张", tint = Color.White)
                    }
                }
                if (index < batch.size - 1) {
                    IconButton(
                        onClick = { index = (index + 1).coerceAtMost(batch.size - 1) },
                        modifier = Modifier.align(Alignment.CenterEnd).size(48.dp),
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowForwardIos, contentDescription = "下一张", tint = Color.White)
                    }
                }
            }
            Column(
                Modifier
                    .fillMaxWidth()
                    .background(Color(0xDD191C20))
                    .padding(horizontal = 12.dp, vertical = 10.dp),
            ) {
                Text("修改本张照片子类型（左右滑动可切换照片，双击可放大）",
                    color = Color(0xFFC3C6CF), style = MaterialTheme.typography.labelSmall)
                Spacer(Modifier.height(6.dp))
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                ) {
                    SAFETY_SUB_TYPES.forEach { t ->
                        FilterChip(
                            selected = current?.subType == t,
                            onClick = { if (current != null) onPickPhotoSubType(current.id, t) },
                            label = { Text(t, fontSize = 11.sp) },
                            modifier = Modifier.padding(end = 4.dp),
                        )
                    }
                }
            }
        }
    }
}
