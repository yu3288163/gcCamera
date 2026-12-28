package com.engcamera.legacy

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.engcamera.backend.ApiClient
import com.sy.camera.utils.TemplateStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * 老项目「模板管理 / 新建模板」完整流程（对齐 TemplateActivity + TemplateStore）：
 * - 顶部固定实时预览（真实 WatermarkView 水印卡）
 * - 模板标题 / 标题·地点·经纬度开关 / 时间显示方式
 * - 动态自定义字段行（标签 + 值）
 * - 字体大小 / 背景不透明度 / 背景尺寸 / 背景色 / 标题背景色
 * - 保存模板（写 named_templates.json 并同步后台 template/create、template/update）
 * - 我的模板库（应用 / 修改 / 删除 / 申请发布）与公共模板库（只读应用）
 */
@Composable
fun LegacyTemplateBuilderDialog(
    initialTab: Tab = Tab.EDIT,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val loggedIn = remember { ApiClient.isLoggedIn() }
    var tab by remember { mutableStateOf(if (loggedIn) initialTab else Tab.EDIT) }
    var toast by remember { mutableStateOf("") }

    fun showToast(msg: String) { toast = msg }

    var draft by remember {
        mutableStateOf(
            LegacyWatermarkBridge.NamedDraft(
                title = com.sy.camera.utils.PrefsUtil.getString("tmpl_title_text", "现场拍照"),
                showTitle = com.sy.camera.utils.PrefsUtil.getBoolean("tmpl_show_title", true),
                showLocation = com.sy.camera.utils.PrefsUtil.getBoolean("tmpl_show_location", true),
                showCoords = com.sy.camera.utils.PrefsUtil.getBoolean("tmpl_show_coords", true),
                timeMode = com.sy.camera.utils.PrefsUtil.getInt("tmpl_time_mode", 0),
                fontScale = com.sy.camera.utils.PrefsUtil.getInt("tmpl_font_scale", 100) / 100f,
                bgAlpha = com.sy.camera.utils.PrefsUtil.getInt("tmpl_bg_alpha", 180),
                bgSizeScale = com.sy.camera.utils.PrefsUtil.getInt("tmpl_bg_size", 100) / 100f,
                bgColor = com.sy.camera.utils.PrefsUtil.getInt("tmpl_bg_color", -1),
                titleBgColor = com.sy.camera.utils.PrefsUtil.getInt("tmpl_title_bg_color", -1),
                customFields = com.sy.camera.utils.PrefsUtil
                    .getString("tmpl_custom_fields", "[]")
                    .let { raw ->
                        runCatching {
                            val arr = JSONArray(raw)
                            (0 until arr.length()).mapNotNull { i ->
                                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                                val label = o.optString("label", "")
                                if (label.isBlank() || label in LegacyWatermarkBridge.NamedDraft.INTERNAL_KEYS) {
                                    null
                                } else {
                                    arrayOf(label, o.optString("value", ""), "")
                                }
                            }
                        }.getOrDefault(emptyList())
                    },
            ),
        )
    }
    /** 当前正在修改的模板（null = 新建） */
    var editing by remember { mutableStateOf<TemplateStore.NamedTemplate?>(null) }
    var showNameDialog by remember { mutableStateOf(false) }
    var templateName by remember { mutableStateOf("") }
    var myTemplates by remember { mutableStateOf(emptyList<TemplateStore.NamedTemplate>()) }
    var publicTemplates by remember { mutableStateOf(emptyList<JSONObject>()) }
    var myStatus by remember { mutableStateOf(mapOf<Long, Int>()) }

    fun reloadLocal() {
        myTemplates = runCatching { TemplateStore.getTemplates(context) }.getOrDefault(emptyList())
    }

    /** 从后台拉取我的模板与公共模板，合并到本地 named_templates.json（清缓存不丢） */
    fun syncFromServer(silent: Boolean = false) {
        if (!ApiClient.isLoggedIn()) {
            reloadLocal()
            return
        }
        scope.launch {
            val res = ApiClient.get("template/list")
            res.onSuccess { resp ->
                val d = resp.data ?: return@onSuccess
                val keepIds = mutableSetOf<Long>()
                val statusMap = mutableMapOf<Long, Int>()
                val myArr = d.optJSONArray("my")
                val local = runCatching { TemplateStore.getTemplates(context) }.getOrDefault(emptyList())
                if (myArr != null) {
                    for (i in 0 until myArr.length()) {
                        val o = myArr.optJSONObject(i) ?: continue
                        val id = o.optLong("id", 0)
                        val name = o.optString("template_name", "")
                        if (id <= 0 || name.isBlank()) continue
                        keepIds.add(id)
                        statusMap[id] = o.optInt("status", 1)
                        if (local.any { it.serverId == id || it.name == name }) {
                            TemplateStore.setServerId(context, name, id)
                        } else {
                            val fields = runCatching {
                                val cfg = JSONObject(o.optString("template_config", "{}"))
                                val list = mutableListOf<Array<String>>()
                                for (k in listOf(
                                    "show_title", "show_location", "show_coords", "time_mode",
                                    "font_scale", "bg_alpha", "bg_size", "bg_color", "title_bg_color", "title_text",
                                )) list.add(arrayOf(k, cfg.optString(k, "")))
                                cfg.optJSONArray("fields")?.let { fa ->
                                    for (j in 0 until fa.length()) {
                                        val p = fa.optJSONArray(j) ?: continue
                                        list.add(arrayOf(p.optString(0), p.optString(1), p.optString(2)))
                                    }
                                }
                                list
                            }.getOrDefault(emptyList())
                            TemplateStore.saveTemplateByServerId(
                                context, name, fields, id, o.optInt("bg_color", -1),
                            )
                        }
                    }
                }
                val pub = mutableListOf<JSONObject>()
                d.optJSONArray("public")?.let { pa ->
                    for (i in 0 until pa.length()) {
                        pa.optJSONObject(i)?.let { o ->
                            pub.add(o)
                            o.optLong("id", 0).takeIf { it > 0 }?.let { keepIds.add(it) }
                        }
                    }
                }
                TemplateStore.pruneServerTemplates(context, keepIds)
                myStatus = statusMap
                publicTemplates = pub
                reloadLocal()
                if (!silent) withContext(Dispatchers.Main) { showToast("已从后台同步模板") }
            }
        }
    }

    fun applyDraft(d: LegacyWatermarkBridge.NamedDraft, name: String) {
        LegacyWatermarkBridge.teamTemplateLockMessage()?.let {
            showToast(it)
            return
        }
        LegacyWatermarkBridge.applyNamedDraft(d)
        com.sy.camera.utils.PrefsUtil.putString("tmpl_title_text", d.title.trim())
        com.sy.camera.utils.PrefsUtil.putString("tmpl_custom_fields", JSONArray().apply {
            d.customFields.filter { it.firstOrNull().orEmpty().isNotBlank() }.forEach { f ->
                put(JSONObject().apply {
                    put("label", f.getOrElse(0) { "" })
                    put("value", f.getOrElse(1) { "" })
                })
            }
        }.toString())
        showToast("已应用模板：$name")
    }

    /** 保存/更新模板：先落本地命名模板库，再推送后台 */
    fun saveDraft(name: String) {
        val clean = name.trim()
        if (clean.isEmpty()) { showToast("请填写模板名称"); return }
        val serverId = editing?.serverId ?: 0L
        TemplateStore.saveTemplateByServerId(
            context, clean, draft.toFields(), serverId, draft.bgColor, draft.titleBgColor,
        )
        reloadLocal()
        showNameDialog = false
        editing = null
        if (!loggedIn) {
            applyDraft(draft, clean)
            tab = Tab.MY
            showToast("已保存到本地模板缓存：$clean（登录后可同步后台）")
            return
        }
        applyDraft(draft, clean)
        tab = Tab.MY
        val cfg = draft.toConfigJson()
        scope.launch {
            val params = JSONObject().apply {
                put("template_name", clean)
                put("template_config", cfg)
                put("bg_color", draft.bgColor)
                if (serverId > 0) put("template_id", serverId)
            }
            val res = ApiClient.post(
                if (serverId > 0) "template/update" else "template/create", params,
            )
            res.onSuccess { resp ->
                val id = resp.data?.optLong("id", serverId) ?: serverId
                if (id > 0 && id != serverId) TemplateStore.setServerId(context, clean, id)
                reloadLocal()
                withContext(Dispatchers.Main) { showToast("已同步到后台：$clean") }
            }.onFailure { e ->
                withContext(Dispatchers.Main) { showToast("后台同步失败（已存本地）：${e.message ?: ""}") }
            }
        }
    }

    // 本地模板始终可读；登录后静默拉取后台「我的模板 / 公共模板」合并到本地缓存
    LaunchedEffect(loggedIn) {
        reloadLocal()
        if (loggedIn) syncFromServer(silent = true)
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(0.94f).fillMaxHeight(0.90f),
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            shadowElevation = 12.dp,
        ) {
            Column(Modifier.fillMaxWidth()) {
                Row(
                    Modifier.fillMaxWidth().padding(start = 20.dp, end = 10.dp, top = 16.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("模板管理", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        Text(
                            if (editing != null) "正在修改：「${editing!!.name}」"
                            else if (loggedIn) "新建模板 / 我的模板库 / 公共模板"
                            else "新建模板 / 我的模板库（本地缓存）",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = "关闭", modifier = Modifier.size(20.dp))
                    }
                }
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    (if (loggedIn) listOf(Tab.EDIT, Tab.MY, Tab.PUBLIC) else listOf(Tab.EDIT, Tab.MY)).forEach { t ->
                        FilterChip(
                            selected = tab == t,
                            onClick = { tab = t; if (t == Tab.MY) reloadLocal() },
                            label = {
                                Text(
                                    when (t) {
                                        Tab.EDIT -> "新建/编辑"
                                        Tab.MY -> "我的模板"
                                        Tab.PUBLIC -> "公共模板"
                                    },
                                )
                            },
                        )
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                when (tab) {
                    Tab.EDIT -> EditTemplateBody(
                        draft = draft,
                        showSync = loggedIn,
                        onDraftChange = { draft = it },
                        onShowNameDialog = {
                            templateName = editing?.name ?: ""
                            showNameDialog = true
                        },
                        onReset = {
                            draft = LegacyWatermarkBridge.NamedDraft()
                            editing = null
                            showToast("已重置为默认")
                        },
                        onSync = { syncFromServer() },
                    )
                    Tab.MY -> MyTemplatesBody(
                        templates = myTemplates,
                        status = myStatus,
                        onRefresh = { reloadLocal(); syncFromServer() },
                        onApply = { t ->
                            val d = LegacyWatermarkBridge.NamedDraft.fromFields(
                                t.fields, t.bgColor, t.titleBgColor,
                            )
                            draft = d
                            editing = null
                            applyDraft(d, t.name)
                        },
                        onEdit = { t ->
                            draft = LegacyWatermarkBridge.NamedDraft.fromFields(
                                t.fields, t.bgColor, t.titleBgColor,
                            )
                            editing = t
                            tab = Tab.EDIT
                        },
                        onDelete = { t ->
                            TemplateStore.deleteTemplate(context, t.name)
                            if (t.serverId > 0) {
                                scope.launch {
                                    ApiClient.post(
                                        "template/delete",
                                        JSONObject().apply { put("template_id", t.serverId) },
                                    )
                                }
                            }
                            if (editing?.name == t.name) editing = null
                            reloadLocal()
                            showToast("已删除：${t.name}")
                        },
                        onApplyPublic = { t ->
                            if (t.serverId <= 0) {
                                showToast("请先同步到后台再申请发布")
                            } else {
                                scope.launch {
                                    ApiClient.post(
                                        "template/apply_public",
                                        JSONObject().apply { put("template_id", t.serverId) },
                                    ).onSuccess {
                                        myStatus = myStatus + (t.serverId to 2)
                                        showToast("已提交，等待超管授权")
                                    }.onFailure {
                                        showToast("申请失败：${it.message ?: ""}")
                                    }
                                }
                            }
                        },
                    )
                    Tab.PUBLIC -> PublicTemplatesBody(
                        templates = publicTemplates,
                        onRefresh = { syncFromServer() },
                        onApply = { o ->
                            val d = runCatching {
                                val cfg = JSONObject(o.optString("template_config", "{}"))
                                val list = mutableListOf<Array<String>>()
                                for (k in listOf(
                                    "show_title", "show_location", "show_coords", "time_mode",
                                    "font_scale", "bg_alpha", "bg_size", "bg_color", "title_bg_color", "title_text",
                                )) list.add(arrayOf(k, cfg.optString(k, "")))
                                cfg.optJSONArray("fields")?.let { fa ->
                                    for (j in 0 until fa.length()) {
                                        val p = fa.optJSONArray(j) ?: continue
                                        list.add(arrayOf(p.optString(0), p.optString(1), p.optString(2)))
                                    }
                                }
                                LegacyWatermarkBridge.NamedDraft.fromFields(
                                    list, o.optInt("bg_color", -1), cfg.optInt("title_bg_color", -1),
                                )
                            }.getOrDefault(LegacyWatermarkBridge.NamedDraft())
                            draft = d
                            editing = null
                            applyDraft(d, o.optString("template_name", "公共模板"))
                        },
                    )
                }

                if (toast.isNotBlank()) {
                    Surface(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp).fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.primaryContainer,
                    ) {
                        Text(
                            toast,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    }
                }
            }
        }
    }

    if (showNameDialog) {
        AlertDialog(
            onDismissRequest = { showNameDialog = false },
            title = { Text(if (editing != null) "更新模板" else "保存模板") },
            text = {
                OutlinedTextField(
                    value = templateName,
                    onValueChange = { templateName = it },
                    label = { Text("模板名称（如：现场拍照）") },
                    singleLine = true,
                )
            },
            confirmButton = {
                TextButton(onClick = { saveDraft(templateName) }) { Text("保存") }
            },
            dismissButton = {
                TextButton(onClick = { showNameDialog = false }) { Text("取消") }
            },
        )
    }
}

enum class Tab { EDIT, MY, PUBLIC }

@Composable
private fun EditTemplateBody(
    draft: LegacyWatermarkBridge.NamedDraft,
    showSync: Boolean,
    onDraftChange: (LegacyWatermarkBridge.NamedDraft) -> Unit,
    onShowNameDialog: () -> Unit,
    onReset: () -> Unit,
    onSync: () -> Unit,
) {
    val previewW = with(LocalDensity.current) { 320.dp.toPx() }.toInt().coerceAtLeast(1)
    val previewH = with(LocalDensity.current) { 200.dp.toPx() }.toInt().coerceAtLeast(1)
    val preview = remember(draft, previewW, previewH) {
        LegacyWatermarkBridge.namedDraftPreview(draft, previewW, previewH)
    }
    val fields = remember { mutableStateListOf<Array<String>>() }
    androidx.compose.runtime.LaunchedEffect(draft.customFields) {
        fields.clear()
        fields.addAll(draft.customFields)
    }
    fun syncFields() {
        onDraftChange(draft.copy(customFields = fields.map { it.copyOf() }))
    }

    Column(Modifier.fillMaxWidth().fillMaxSize()) {
        Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp)) {
            // 顶部固定真实水印预览
            Box(
                Modifier.fillMaxWidth().height(190.dp).clip(RoundedCornerShape(14.dp))
                    .background(Color(0xFF8B92A2)),
                contentAlignment = Alignment.Center,
            ) {
                if (preview != null) {
                    Image(
                        bitmap = preview.asImageBitmap(),
                        contentDescription = "模板实时预览",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
            Spacer(Modifier.height(12.dp))

            SectionTitle("基础信息")
            SwitchRow("显示标题", draft.showTitle) { onDraftChange(draft.copy(showTitle = it)) }
            if (draft.showTitle) {
                OutlinedTextField(
                    value = draft.title,
                    onValueChange = { onDraftChange(draft.copy(title = it)) },
                    label = { Text("模板标题") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(6.dp))
            }
            SwitchRow("显示地点", draft.showLocation) { onDraftChange(draft.copy(showLocation = it)) }
            SwitchRow("显示经纬度", draft.showCoords) { onDraftChange(draft.copy(showCoords = it)) }
            Spacer(Modifier.height(8.dp))
            Text("时间显示方式", style = MaterialTheme.typography.labelMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("日期+时间", "仅日期", "仅时间").forEachIndexed { idx, label ->
                    FilterChip(
                        selected = draft.timeMode == idx,
                        onClick = { onDraftChange(draft.copy(timeMode = idx)) },
                        label = { Text(label) },
                    )
                }
            }
            Spacer(Modifier.height(12.dp))

            SectionTitle("自定义字段")
            fields.forEachIndexed { index, row ->
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedTextField(
                        value = row[0],
                        onValueChange = { row[0] = it; syncFields() },
                        label = { Text("字段名") },
                        singleLine = true,
                        modifier = Modifier.weight(0.9f),
                    )
                    Spacer(Modifier.width(6.dp))
                    OutlinedTextField(
                        value = row[1],
                        onValueChange = { row[1] = it; syncFields() },
                        label = { Text("内容") },
                        singleLine = true,
                        modifier = Modifier.weight(1.1f),
                    )
                    IconButton(onClick = {
                        fields.removeAt(index)
                        syncFields()
                    }) {
                        Icon(Icons.Default.Delete, contentDescription = "删除字段", modifier = Modifier.size(18.dp))
                    }
                }
            }
            TextButton(onClick = {
                fields.add(arrayOf("", "", ""))
                syncFields()
            }) {
                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("添加字段")
            }
            Spacer(Modifier.height(8.dp))

            SectionTitle("样式设置")
            Text("字体大小：${(draft.fontScale * 100).toInt()}%", style = MaterialTheme.typography.labelMedium)
            Slider(
                value = draft.fontScale,
                onValueChange = { onDraftChange(draft.copy(fontScale = it)) },
                valueRange = 0.5f..3f,
            )
            Text("背景不透明度：约 ${(draft.bgAlpha * 100f / 255f).toInt()}%", style = MaterialTheme.typography.labelMedium)
            Slider(
                value = draft.bgAlpha.toFloat(),
                onValueChange = { onDraftChange(draft.copy(bgAlpha = it.toInt())) },
                valueRange = 0f..255f,
            )
            Text("背景尺寸：${(draft.bgSizeScale * 100).toInt()}%", style = MaterialTheme.typography.labelMedium)
            Slider(
                value = draft.bgSizeScale,
                onValueChange = { onDraftChange(draft.copy(bgSizeScale = it)) },
                valueRange = 0.5f..3f,
            )
            ColorRow("卡片背景色", draft.bgColor) { onDraftChange(draft.copy(bgColor = it)) }
            ColorRow("标题背景色", draft.titleBgColor) { onDraftChange(draft.copy(titleBgColor = it)) }
            Spacer(Modifier.height(12.dp))
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (showSync) TextButton(onClick = onSync) { Text("后台同步") }
            TextButton(onClick = onReset) { Text("重置") }
            Spacer(Modifier.weight(1f))
            Button(onClick = onShowNameDialog) { Text("保存模板") }
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 6.dp)) {
        Box(
            Modifier.size(width = 3.dp, height = 16.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(MaterialTheme.colorScheme.primary),
        )
        Spacer(Modifier.width(8.dp))
        Text(text, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable { onChange(!checked) }.padding(vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun ColorRow(label: String, color: Int, onPick: (Int) -> Unit) {
    Text(label, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(top = 6.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        val choices = listOf(
            "默认" to -1,
            "白" to 0xFFFFFF,
            "浅蓝" to 0xE3F2FD,
            "浅绿" to 0xE8F5E9,
            "浅黄" to 0xFFF8E1,
            "深蓝" to 0x2563EB,
            "黑" to 0x1F2937,
        )
        choices.forEach { (name, rgb) ->
            Surface(
                onClick = { onPick(rgb) },
                shape = RoundedCornerShape(8.dp),
                color = if (rgb < 0) MaterialTheme.colorScheme.surfaceVariant else Color(rgb),
                border = BorderStroke(
                    if (color == rgb) 2.dp else 1.dp,
                    if (color == rgb) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.outlineVariant,
                ),
                modifier = Modifier.size(34.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        name,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (rgb < 0 || rgb == 0x1F2937 || rgb == 0x2563EB) Color.White else Color.Black,
                    )
                }
            }
        }
    }
}

@Composable
private fun MyTemplatesBody(
    templates: List<TemplateStore.NamedTemplate>,
    status: Map<Long, Int>,
    onRefresh: () -> Unit,
    onApply: (TemplateStore.NamedTemplate) -> Unit,
    onEdit: (TemplateStore.NamedTemplate) -> Unit,
    onDelete: (TemplateStore.NamedTemplate) -> Unit,
    onApplyPublic: (TemplateStore.NamedTemplate) -> Unit,
) {
    Column(Modifier.fillMaxWidth().fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("我的模板（${templates.size}）", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            TextButton(onClick = onRefresh) {
                Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(4.dp))
                Text("同步")
            }
        }
        Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp)) {
            if (templates.isEmpty()) {
                Text(
                    "暂无保存的模板，切到「新建/编辑」配好字段后点「保存模板」",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 30.dp),
                )
            } else {
                templates.forEach { t ->
                    val fieldCount = t.fields.count {
                        it.firstOrNull().orEmpty().isNotBlank() &&
                            it[0] !in LegacyWatermarkBridge.NamedDraft.INTERNAL_KEYS
                    }
                    val st = if (t.serverId > 0) status[t.serverId] ?: 1 else 1
                    Column(
                        Modifier.fillMaxWidth().padding(vertical = 5.dp).clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.surface)
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                    ) {
                        Text(
                            t.name + "（$fieldCount 字段）" + if (st == 2) " · 待授权" else "",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            color = if (st == 2) Color(0xFFE65100) else MaterialTheme.colorScheme.onSurface,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 4.dp)) {
                            TextButton(onClick = { onApply(t) }) { Text("应用") }
                            TextButton(onClick = { onEdit(t) }) { Text("修改") }
                            if (st == 1 && t.serverId > 0) {
                                TextButton(onClick = { onApplyPublic(t) }) { Text("申请发布") }
                            }
                            TextButton(onClick = { onDelete(t) }) {
                                Text("删除", color = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PublicTemplatesBody(
    templates: List<JSONObject>,
    onRefresh: () -> Unit,
    onApply: (JSONObject) -> Unit,
) {
    Column(Modifier.fillMaxWidth().fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("公共模板（${templates.size}）", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            TextButton(onClick = onRefresh) { Text("刷新") }
        }
        Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp)) {
            if (templates.isEmpty()) {
                Text(
                    "暂无公共模板。超管在后台授权的模板会出现在这里。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 30.dp),
                )
            } else {
                templates.forEach { o ->
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 5.dp).clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.surface)
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "🌐 " + o.optString("template_name", "公共模板"),
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        TextButton(onClick = { onApply(o) }) { Text("应用") }
                    }
                }
            }
        }
    }
}
