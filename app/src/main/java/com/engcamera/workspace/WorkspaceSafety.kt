package com.engcamera.workspace

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForwardIos
import androidx.compose.material.icons.filled.ArrowBackIosNew
import androidx.compose.material.icons.filled.ArrowForwardIos
import androidx.compose.material.icons.filled.Close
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import coil.compose.AsyncImage
import com.engcamera.backend.ApiClient
import com.engcamera.backend.SafetyDetail
import com.engcamera.backend.SafetyRecord
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun SafetyPanel(s: WorkspaceState, vm: WorkspaceViewModel) {
    if (!s.loggedIn) return NotLoggedIn()
    val context = LocalContext.current
    var adminMode by remember { mutableStateOf(false) }
    var showForm by remember { mutableStateOf(false) }
    var detail by remember { mutableStateOf<SafetyDetail?>(null) }
    var detailId by remember { mutableIntStateOf(0) }
    var detailIndex by remember { mutableIntStateOf(0) }
    var showAddMenu by remember { mutableStateOf(false) }
    var captureUri by remember { mutableStateOf<Uri?>(null) }

    /** 读取拍照/相册图片字节并补传到当前交底单（对齐老项目 uploadOneFile + submitAppend） */
    val appendFromUri: (Uri, String) -> Unit = { uri, fileName ->
        vm.launch {
            val bytes = withContext(Dispatchers.IO) {
                runCatching { context.contentResolver.openInputStream(uri)?.use { it.readBytes() } }
                    .getOrNull()
            }
            if (bytes == null || bytes.isEmpty()) {
                vm.toast("读取图片失败")
                return@launch
            }
            val id = detailId.takeIf { it > 0 } ?: detail?.header?.id ?: 0
            if (id <= 0) {
                vm.toast("交底编号无效")
                return@launch
            }
            vm.appendSafetyPhoto(id, bytes, fileName, adminMode).fold(
                onSuccess = { updated ->
                    detail = updated
                    detailIndex = updated.photos.lastIndex.coerceAtLeast(0)
                    vm.toast("已追加照片")
                },
                onFailure = { vm.toast("追加失败：${it.message ?: ""}") },
            )
        }
    }

    val takePicture = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        if (ok) captureUri?.let { appendFromUri(it, "camera_${System.currentTimeMillis()}.jpg") }
    }
    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        uri?.let { appendFromUri(it, "pick_${System.currentTimeMillis()}.jpg") }
    }
    fun launchAppendCamera() {
        val dir = File(context.filesDir, "safety_capture").apply { mkdirs() }
        val f = File(dir, "append_${System.currentTimeMillis()}.jpg")
        val uri = runCatching {
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", f)
        }.getOrNull()
        if (uri == null) {
            vm.toast("无法打开相机")
            return
        }
        captureUri = uri
        takePicture.launch(uri)
    }
    val requestCamera = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) launchAppendCamera() else vm.toast("需要相机权限才能拍照补传")
    }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        item {
            SectionCard("安全交底", "共 ${s.safetyTotal} 条记录") {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(
                        selected = !adminMode,
                        onClick = { adminMode = false; vm.loadSafetyMy() },
                        label = { Text("我的交底") },
                    )
                    FilterChip(
                        selected = adminMode,
                        onClick = { adminMode = true; vm.loadSafetyAdmin() },
                        label = { Text("管理查看") },
                    )
                    TextButton(onClick = { showForm = !showForm }) {
                        Text(if (showForm) "收起填报" else "新建交底")
                    }
                }
            }
        }
        if (showForm) {
            item {
                SafetyFormCard(s, vm) { showForm = false }
            }
        }
        items(s.safetyRecords, key = { it.id }) { r ->
            SafetyRecordCard(r, onClick = {
                vm.launch {
                    vm.safetyDetail(r.id, adminMode).fold(
                        onSuccess = { detail = it; detailId = r.id; detailIndex = 0 },
                        onFailure = { vm.toast("加载详情失败：${it.message ?: ""}") },
                    )
                }
            })
        }
    }
    detail?.let { d ->
        SafetyDetailDialog(
            detail = d,
            index = detailIndex,
            appending = s.safetyAppendBusy,
            admin = adminMode,
            onIndexChange = { detailIndex = it },
            onAddPhoto = { showAddMenu = true },
            onDismiss = { detail = null },
        )
    }
    if (showAddMenu) {
        AlertDialog(
            onDismissRequest = { showAddMenu = false },
            title = { Text("添加照片") },
            text = { Text("拍照或从相册选择，将追加到当前交底单") },
            confirmButton = {
                TextButton(onClick = {
                    showAddMenu = false
                    if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                        PackageManager.PERMISSION_GRANTED
                    ) launchAppendCamera() else requestCamera.launch(Manifest.permission.CAMERA)
                }) { Text("拍照") }
            },
            dismissButton = {
                TextButton(onClick = {
                    showAddMenu = false
                    pickImage.launch("image/*")
                }) { Text("从相册选择") }
            },
        )
    }
}

@Composable
private fun SafetyRecordCard(r: SafetyRecord, onClick: () -> Unit) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 5.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(Modifier.fillMaxWidth().padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    listOfNotNull(r.category.ifBlank { null }, r.disclosureDate.ifBlank { null }).joinToString(" · "),
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text("${r.photoCount} 张", style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary)
            }
            Spacer(Modifier.height(4.dp))
            val lines = listOfNotNull(
                r.project.ifBlank { null },
                r.unit.ifBlank { null },
                r.site.ifBlank { null },
                r.workers.ifBlank { null },
                r.username.ifBlank { null },
            )
            if (lines.isNotEmpty()) {
                Text(
                    lines.joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (r.remark.isNotBlank()) {
                Text(
                    r.remark,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/**
 * 安全交底表头字段（工作台「关联素材」与相机页「在线拍照」共用同一套可搜索补全表单）：
 * 施工类型 / 施工项目 / 施工单位 / 站点段落 / 施工人员 / 交底日期 / 备注说明。
 */
@Composable
fun SafetyHeaderFields(
    category: String,
    onCategory: (String) -> Unit,
    project: String,
    onProject: (String) -> Unit,
    unit: String,
    onUnit: (String) -> Unit,
    site: String,
    onSite: (String) -> Unit,
    workers: List<String>,
    onWorkersChange: (List<String>) -> Unit,
    remark: String,
    onRemark: (String) -> Unit,
    roster: List<String> = emptyList(),
    loadOptions: suspend (String, String, String, String) -> List<String>,
    loadRoster: suspend (String) -> List<String> = { emptyList() },
) {
    var workerInput by remember { mutableStateOf("") }
    var showWorkers by remember { mutableStateOf(false) }
    var localRoster by remember { mutableStateOf(roster) }
    val date = remember { SimpleDateFormat("yyyy-MM-dd", Locale.CHINA).format(Date()) }

    LaunchedEffect(roster) { if (roster.isNotEmpty()) localRoster = roster }
    LaunchedEffect(Unit) {
        runCatching { loadRoster("") }.getOrDefault(emptyList())
            .takeIf { it.isNotEmpty() }?.let { localRoster = it }
    }

    // 所有后台字典字段统一为「输入即模糊搜索 + 下拉候选点选 + 可自定义输入 + 一键清空」
    com.engcamera.legacy.BackendSuggestField(
        value = category,
        onValueChange = onCategory,
        label = "施工类型",
        hint = "选择类型（无线 / 传输）",
        required = true,
        loadOptions = { kw -> loadOptions("category", "", "", kw) },
    )
    Spacer(Modifier.height(8.dp))
    com.engcamera.legacy.BackendSuggestField(
        value = project,
        onValueChange = onProject,
        label = "施工项目",
        hint = "按施工类型联动，可搜索选择",
        loadOptions = { kw -> loadOptions("project", category, "", kw) },
    )
    Spacer(Modifier.height(8.dp))
    com.engcamera.legacy.BackendSuggestField(
        value = unit,
        onValueChange = onUnit,
        label = "施工单位",
        hint = "按类型二级联动，可搜索选择",
        loadOptions = { kw -> loadOptions("unit", category, "", kw) },
    )
    Spacer(Modifier.height(8.dp))
    com.engcamera.legacy.BackendSuggestField(
        value = site,
        onValueChange = onSite,
        label = "站点 / 段落",
        hint = "根据施工项目联动显示",
        loadOptions = { kw -> loadOptions("site", category, project, kw) },
    )
    Spacer(Modifier.height(8.dp))
    Text("施工人员", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(
            value = workerInput,
            onValueChange = { workerInput = it },
            label = { Text("手动输入姓名（可批量，逗号分隔）") },
            singleLine = true,
            modifier = Modifier.weight(1f),
            trailingIcon = {
                if (workerInput.isNotEmpty()) {
                    IconButton(onClick = { workerInput = "" }, modifier = Modifier.size(28.dp)) {
                        Icon(
                            Icons.Default.Close,
                            contentDescription = "删除输入",
                            modifier = Modifier.size(18.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            },
        )
        Spacer(Modifier.width(6.dp))
        Button(onClick = {
            val added = workerInput.split(",", "，", "、", ";", "；", " ", "\n")
                .map { it.trim() }.filter { it.isNotEmpty() }
            onWorkersChange((workers + added).distinct())
            workerInput = ""
        }) { Text("添加") }
    }
    if (workers.isNotEmpty()) {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
            workers.forEach { name ->
                FilterChip(
                    selected = true,
                    onClick = { onWorkersChange(workers.filter { it != name }) },
                    label = { Text(name, maxLines = 1) },
                    modifier = Modifier.padding(end = 4.dp),
                )
            }
        }
    }
    TextButton(onClick = { showWorkers = !showWorkers }) {
        Text(if (showWorkers) "收起班组名册" else "从班组名册选择")
    }
    if (showWorkers) {
        if (localRoster.isEmpty()) {
            Text("暂无班组名册，可直接手动输入", style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
                localRoster.forEach { name ->
                    FilterChip(
                        selected = name in workers,
                        onClick = {
                            onWorkersChange(if (name in workers) workers.filter { it != name } else workers + name)
                        },
                        label = { Text(name, maxLines = 1) },
                        modifier = Modifier.padding(end = 4.dp),
                    )
                }
            }
        }
    }
    Spacer(Modifier.height(8.dp))
    Text("交底日期", style = MaterialTheme.typography.labelMedium)
    Text(date, style = MaterialTheme.typography.bodyMedium)
    Spacer(Modifier.height(8.dp))
    OutlinedTextField(
        value = remark, onValueChange = onRemark,
        label = { Text("备注说明") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
        trailingIcon = {
            if (remark.isNotEmpty()) {
                IconButton(onClick = { onRemark("") }, modifier = Modifier.size(28.dp)) {
                    Icon(
                        Icons.Default.Close,
                        contentDescription = "删除备注",
                        modifier = Modifier.size(18.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
    )
}

@Composable
private fun SafetyFormCard(s: WorkspaceState, vm: WorkspaceViewModel, onDone: () -> Unit) {
    var category by remember { mutableStateOf("") }
    var project by remember { mutableStateOf("") }
    var unit by remember { mutableStateOf("") }
    var site by remember { mutableStateOf("") }
    val selectedWorkers = remember { mutableStateListOf<String>() }
    var remark by remember { mutableStateOf("") }
    val date = remember {
        SimpleDateFormat("yyyy-MM-dd", Locale.CHINA).format(Date())
    }
    val selectedPhotos = remember { mutableStateListOf<Int>() }

    // 打开表单即加载班组名册与本人素材（对齐老项目 SafetyFormActivity.setupCategory）
    LaunchedEffect(Unit) {
        vm.loadSafetyWorkers()
        vm.loadSafetyMedia()
    }

    SectionCard("填写安全交底", "关联已上传素材，至少选择一张照片") {
        SafetyHeaderFields(
            category = category,
            onCategory = { category = it; project = ""; unit = ""; site = "" },
            project = project,
            onProject = { project = it; site = "" },
            unit = unit,
            onUnit = { unit = it },
            site = site,
            onSite = { site = it },
            workers = selectedWorkers,
            onWorkersChange = { list -> selectedWorkers.clear(); selectedWorkers.addAll(list) },
            remark = remark,
            onRemark = { remark = it },
            roster = s.safetyWorkers,
            loadOptions = { key, cat, proj, kw -> vm.searchSafetyOptions(key, cat, proj, kw) },
            loadRoster = { kw -> vm.searchSafetyWorkers(kw) },
        )
        Spacer(Modifier.height(10.dp))
        Text("选择关联照片（${selectedPhotos.size}）", fontWeight = FontWeight.Medium)
        val ownMedia = s.safetyMedia.filter { it.userId == 0 || it.userId == s.user?.userId }
        if (ownMedia.isEmpty()) {
            Text(
                "暂无本人已上传素材，请先用相机拍照上传后再填报交底",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
                ownMedia.take(30).forEach { m ->
                    val picked = selectedPhotos.contains(m.id)
                    Box(
                        Modifier
                            .size(64.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(
                                if (picked) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.surfaceContainerHigh,
                            )
                            .clickable {
                                if (picked) selectedPhotos.remove(m.id) else selectedPhotos.add(m.id)
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        AsyncImage(
                            model = ApiClient.fixMediaUrl(m.mediaUrl),
                            contentDescription = m.address,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.size(58.dp).clip(RoundedCornerShape(6.dp)),
                        )
                    }
                    Spacer(Modifier.width(4.dp))
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Button(
            onClick = {
                val header = JSONObject().apply {
                    put("category", category.trim())
                    put("project", project.trim())
                    put("unit", unit.trim())
                    put("site", site.trim())
                    put("workers", selectedWorkers.joinToString("、"))
                    put("disclosure_date", date)
                    put("remark", remark.trim())
                }
                val photos = selectedPhotos.map { JSONObject().put("media_id", it).put("sub_type", "") }
                vm.submitSafety(header, photos)
                selectedPhotos.clear()
                selectedWorkers.clear()
                onDone()
            },
            enabled = category.isNotBlank() && selectedWorkers.isNotEmpty() && selectedPhotos.isNotEmpty(),
            modifier = Modifier.fillMaxWidth(),
        ) { Text("提交交底") }
    }
}

@Composable
private fun SafetyDetailDialog(
    detail: SafetyDetail,
    index: Int,
    appending: Boolean,
    admin: Boolean,
    onIndexChange: (Int) -> Unit,
    onAddPhoto: () -> Unit,
    onDismiss: () -> Unit,
) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier
                .fillMaxWidth()
                .background(androidx.compose.ui.graphics.Color(0xFF0C0E12)),
        ) {
            Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "交底明细 · ${detail.header.category} · ${detail.header.disclosureDate}",
                    color = androidx.compose.ui.graphics.Color.White,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onDismiss) { Text("关闭") }
            }
            val h = detail.header
            val infoLines = listOfNotNull(
                "日期：${h.disclosureDate}",
                "类别：${h.category}",
                "项目：${h.project}".takeIf { h.project.isNotBlank() },
                "单位：${h.unit}".takeIf { h.unit.isNotBlank() },
                "站点/段落：${h.site}".takeIf { h.site.isNotBlank() },
                "人员：${h.workers}".takeIf { h.workers.isNotBlank() },
                "备注：${h.remark}".takeIf { h.remark.isNotBlank() },
            )
            Text(
                infoLines.joinToString("\n"),
                style = MaterialTheme.typography.labelSmall,
                color = androidx.compose.ui.graphics.Color(0xFFC3C6CF),
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp),
            )
            val photos = detail.photos
            if (photos.isNotEmpty()) {
                val i = index.coerceIn(0, photos.lastIndex)
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(320.dp),
                ) {
                    // 左右直接滑动切图 + 双击放大；< > 按钮保留作为快捷入口
                    SwipePhotoViewer(
                        count = photos.size,
                        index = i,
                        onIndexChange = onIndexChange,
                    ) { page ->
                        AsyncImage(
                            model = ApiClient.fixMediaUrl(photos[page].viewUrl),
                            contentDescription = photos[page].address,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                    if (i > 0) {
                        IconButton(onClick = { onIndexChange(i - 1) }, modifier = Modifier.align(Alignment.CenterStart)) {
                            Icon(Icons.Default.ArrowBackIosNew, contentDescription = "上一张",
                                tint = androidx.compose.ui.graphics.Color.White)
                        }
                    }
                    if (i < photos.lastIndex) {
                        IconButton(onClick = { onIndexChange(i + 1) }, modifier = Modifier.align(Alignment.CenterEnd)) {
                            Icon(Icons.AutoMirrored.Filled.ArrowForwardIos, contentDescription = "下一张",
                                tint = androidx.compose.ui.graphics.Color.White)
                        }
                    }
                }
                Text(
                    "${i + 1} / ${photos.size}  ${photos[i].address}",
                    style = MaterialTheme.typography.labelSmall,
                    color = androidx.compose.ui.graphics.Color(0xFFC3C6CF),
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                )
            } else {
                Text(
                    "暂无照片",
                    style = MaterialTheme.typography.bodySmall,
                    color = androidx.compose.ui.graphics.Color(0xFFC3C6CF),
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
                )
            }
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (!admin && detail.canAppend) {
                    Button(
                        onClick = onAddPhoto,
                        enabled = !appending,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(if (appending) "上传中..." else "添加照片")
                    }
                    if (appending) {
                        Spacer(Modifier.width(8.dp))
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                    }
                } else if (admin) {
                    Text(
                        "管理查看模式，仅本人交底支持补传",
                        style = MaterialTheme.typography.labelSmall,
                        color = androidx.compose.ui.graphics.Color(0xFFC3C6CF),
                        modifier = Modifier.weight(1f),
                    )
                } else if (!detail.appendEnabled) {
                    Text(
                        "当前未开启补拍追加功能",
                        style = MaterialTheme.typography.labelSmall,
                        color = androidx.compose.ui.graphics.Color(0xFFC3C6CF),
                        modifier = Modifier.weight(1f),
                    )
                } else if (detail.appendDeadline > 0 &&
                    System.currentTimeMillis() / 1000 >= detail.appendDeadline
                ) {
                    Text(
                        "已超过可补拍期限，无法继续添加照片" +
                            if (detail.appendDays > 0) "（生成后 ${detail.appendDays} 个自然日内可补拍）" else "",
                        style = MaterialTheme.typography.labelSmall,
                        color = androidx.compose.ui.graphics.Color(0xFFFFB4AB),
                        modifier = Modifier.weight(1f),
                    )
                } else {
                    Text(
                        "当前不允许补传照片",
                        style = MaterialTheme.typography.labelSmall,
                        color = androidx.compose.ui.graphics.Color(0xFFC3C6CF),
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}
