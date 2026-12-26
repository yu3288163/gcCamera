package com.engcamera.projectgroup

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Assignment
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlin.math.roundToInt
import com.engcamera.data.DynamicValues
import com.engcamera.data.ProjectGroupEntry
import com.engcamera.data.ProjectGroups
import com.engcamera.i18n.I18n
import com.engcamera.ui.theme.ChromeScrim
import kotlinx.coroutines.flow.StateFlow

/** 工程组操作接口：编辑器与相机页共用同一套管理能力 */
interface ProjectGroupHandler {
    val projects: StateFlow<ProjectGroups>
    fun selectProject(id: String)
    fun reorderProjects(ids: List<String>)

    /** nameEdited=用户改过预填名（配合"新建工程标题联动"开关，工程名写入新工程标题） */
    fun createProject(name: String, nameEdited: Boolean = false): String
    fun deleteProjects(ids: Set<String>)
    fun renameProject(id: String, name: String)

    /** 批量重置勾选的工程：模板/样式/宽度/字段值全部回默认（保留各自锚点与重力设置） */
    fun resetProjects(ids: Set<String>)
}

/** 工程组「常用模板」收藏项：只存模板标识与名称，点选时实时从模板库取最新配置 */
internal data class FavoriteTemplate(
    val type: String, // "preset" | "named"
    val key: String,
    val name: String,
) {
    fun toJson() = org.json.JSONObject().apply {
        put("type", type)
        put("key", key)
        put("name", name)
    }

    companion object {
        fun from(o: org.json.JSONObject) = FavoriteTemplate(
            type = o.optString("type", "preset"),
            key = o.optString("key"),
            name = o.optString("name"),
        )

        fun load(): List<FavoriteTemplate> = runCatching {
            val raw = com.sy.camera.utils.PrefsUtil.getString("favorite_templates", "")
            if (raw.isBlank()) emptyList()
            else {
                val arr = org.json.JSONArray(raw)
                (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }.map(::from)
            }
        }.getOrDefault(emptyList())

        fun save(list: List<FavoriteTemplate>) {
            com.sy.camera.utils.PrefsUtil.putString(
                "favorite_templates",
                org.json.JSONArray().apply { list.forEach { put(it.toJson()) } }.toString(),
            )
        }
    }
}

/** 相机页与编辑器共用同一份工程顺序和水印配置。 */
@Composable
fun ProjectGroupSelector(
    visible: Boolean,
    handler: ProjectGroupHandler,
    dynamic: DynamicValues,
    onDismiss: () -> Unit,
    /** 后台我的团队（登录后拉取），直接在本面板点选切换 */
    teams: List<com.engcamera.backend.TeamInfo> = emptyList(),
    currentTeamId: Int = 0,
    onSelectTeam: (Int) -> Unit = {},
    onRefreshTeams: () -> Unit = {},
    /** 切换当前团队项目：重新绑定项目档案字段与必填项 */
    onSelectProject: (Int) -> Unit = {},
    /** 从原版模板库点选模板（替代无意义的「新建工程」输入框） */
    onPickTemplate: (com.sy.camera.model.PresetTemplate) -> Unit = {},
    /** 打开原版「新建/编辑模板」页（对齐老项目 TemplateActivity） */
    onOpenBuilder: () -> Unit = {},
    /** 点选本地命名模板（TemplateStore） */
    onPickNamed: (com.sy.camera.utils.TemplateStore.NamedTemplate) -> Unit = {},
    /** 登录后从工程组面板直接进「安全交底 · 在线拍照」（对齐老项目 SafetyFormActivity） */
    onOpenSafety: () -> Unit = {},
) {
    var showCreate by remember { mutableStateOf(false) }
    var showFavoritePicker by remember { mutableStateOf(false) }
    var favorites by remember { mutableStateOf(emptyList<FavoriteTemplate>()) }
    val pickerContext = LocalContext.current
    val loggedIn = com.engcamera.backend.ApiClient.isLoggedIn()

    BackHandler(enabled = visible) { onDismiss() }

    LaunchedEffect(visible, loggedIn) {
        if (visible) {
            favorites = FavoriteTemplate.load()
            if (loggedIn) onRefreshTeams()
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val maxPanelHeight = maxHeight * 0.78f
        // 用固定的短距离替代整块面板高度，工程数增多时滑动速度也保持一致。
        val lift = with(LocalDensity.current) { 28.dp.roundToPx() }

        // 遮罩：独立淡入淡出
        AnimatedVisibility(
            visible = visible,
            enter = fadeIn(tween(170)),
            exit = fadeOut(tween(150)),
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(ChromeScrim)
                    .pointerInput(Unit) { detectTapGestures { onDismiss() } },
            )
        }

        // 面板：居中圆角+阴影，从底部滑入
        AnimatedVisibility(
            visible = visible,
            enter = slideInVertically(tween(210, easing = FastOutSlowInEasing)) { lift } +
                fadeIn(tween(160)),
            exit = slideOutVertically(tween(150, easing = FastOutSlowInEasing)) { lift } +
                fadeOut(tween(140)),
            modifier = Modifier.align(Alignment.Center),
        ) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth(0.94f)
                    .heightIn(max = maxPanelHeight),
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                shadowElevation = 12.dp,
            ) {
                Column(Modifier.fillMaxWidth()) {
                    ProjectGroupHeader(
                        onCreate = { showCreate = true },
                        onOpenFavorites = { showFavoritePicker = true },
                        onOpenSafety = if (loggedIn) {
                            {
                                onDismiss()
                                onOpenSafety()
                            }
                        } else null,
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                    // 用户自选常用模板：点选直接应用，替代无实际作用的固定「默认工程」
                    if (favorites.isNotEmpty()) {
                        FavoriteTemplatesSection(
                            favorites = favorites,
                            onPick = { fav ->
                                val applied = applyFavorite(pickerContext, fav, onPickTemplate, onPickNamed)
                                if (applied) onDismiss()
                                else {
                                    favorites = favorites.filterNot { it.key == fav.key && it.type == fav.type }
                                    FavoriteTemplate.save(favorites)
                                    android.widget.Toast.makeText(
                                        pickerContext, "常用模板已失效，已移出常用",
                                        android.widget.Toast.LENGTH_SHORT,
                                    ).show()
                                }
                            },
                            onRemove = { fav ->
                                favorites = favorites.filterNot { it.key == fav.key && it.type == fav.type }
                                FavoriteTemplate.save(favorites)
                            },
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    }

                    // 后台团队（仅登录后显示，绝不使用离线缓存冒充团队）：团队拍照直接上传
                    if (loggedIn && teams.isNotEmpty()) {
                        TeamPickerSection(
                            teams = teams,
                            currentTeamId = currentTeamId,
                            onSelectTeam = onSelectTeam,
                            onRefresh = onRefreshTeams,
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        if (currentTeamId > 0) {
                            val projectCtx by com.engcamera.legacy.LegacyWatermarkBridge.projectContext.collectAsState()
                            ProjectPickerSection(
                                projects = projectCtx.projects,
                                currentProjectId = projectCtx.projectId,
                                onSelectProject = onSelectProject,
                            )
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        }
                    }

                }
            }
        }

        if (showCreate) {
            TemplatePickerDialog(
                onDismiss = { showCreate = false },
                onPick = { preset ->
                    showCreate = false
                    onPickTemplate(preset)
                    onDismiss()
                },
                onPickNamed = { named ->
                    showCreate = false
                    onPickNamed(named)
                    onDismiss()
                },
                onOpenBuilder = {
                    showCreate = false
                    onOpenBuilder()
                },
            )
        }

        if (showFavoritePicker) {
            TemplatePickerDialog(
                favoriteMode = true,
                favorites = favorites,
                onToggleFavorite = { fav ->
                    favorites = if (favorites.any { it.type == fav.type && it.key == fav.key }) {
                        favorites.filterNot { it.type == fav.type && it.key == fav.key }
                    } else {
                        favorites + fav
                    }
                    FavoriteTemplate.save(favorites)
                },
                onDismiss = { showFavoritePicker = false },
                onPick = {},
                onPickNamed = {},
                onOpenBuilder = {},
            )
        }
    }
}

private fun applyFavorite(
    context: android.content.Context,
    fav: FavoriteTemplate,
    onPickTemplate: (com.sy.camera.model.PresetTemplate) -> Unit,
    onPickNamed: (com.sy.camera.utils.TemplateStore.NamedTemplate) -> Unit,
): Boolean {
    return runCatching {
        if (fav.type == "named") {
            val named = com.sy.camera.utils.TemplateStore.getTemplates(context)
                .firstOrNull { it.name == fav.key }
                ?: return false
            onPickNamed(named)
            true
        } else {
            val preset = com.engcamera.legacy.LegacyWatermarkBridge.availablePresets()
                .firstOrNull { it.id.toString() == fav.key }
                ?: return false
            onPickTemplate(preset)
            true
        }
    }.getOrDefault(false)
}

/**
 * 项目名从年份开始显示到最后一个字（隐藏年份之前的单位/前缀，不改动后台原始数据）：
 * 如「中国移动贵州公司…2026年无线网700M第三批新建项目」→「2026年无线网700M第三批新建项目」。
 * 没有年份时按原样显示，避免截断掉「2」这类半个年份数字。
 */
internal fun displayProjectTail(raw: String): String {
    val s = raw.trim()
    if (s.isEmpty()) return s
    val year = Regex("(?:19|20)\\d{2}").find(s)
    return if (year != null) s.substring(year.range.first) else s
}

/**
 * 原版模板库（对齐老项目 TemplateGalleryActivity：分类 Tab + 真实缩略图网格），
 * 点选即应用模板，替代"复制当前工程水印 + 输入工程名"的空壳新建对话框。
 */
@Composable
private fun TemplatePickerDialog(
    onDismiss: () -> Unit,
    onPick: (com.sy.camera.model.PresetTemplate) -> Unit,
    onPickNamed: (com.sy.camera.utils.TemplateStore.NamedTemplate) -> Unit,
    onOpenBuilder: () -> Unit,
    favoriteMode: Boolean = false,
    favorites: List<FavoriteTemplate> = emptyList(),
    onToggleFavorite: (FavoriteTemplate) -> Unit = {},
) {
    val context = LocalContext.current
    val loggedIn = remember { com.engcamera.backend.ApiClient.isLoggedIn() }
    val presets = remember { com.engcamera.legacy.LegacyWatermarkBridge.availablePresets() }
    val categories = com.sy.camera.utils.PresetTemplates.CATEGORY_KEYS
    val categoryNames = com.sy.camera.utils.PresetTemplates.CATEGORY_NAMES
    val namedKey = "__named__"
    var category by remember { mutableStateOf(categories.firstOrNull().orEmpty()) }
    val currentPresetId = com.engcamera.legacy.LegacyWatermarkBridge.currentPresetId()
    val currentNamedTitle = com.sy.camera.utils.PrefsUtil.getString("custom_template_title", "")
    val items = presets.filter { it.category == category }
    var namedTemplates by remember {
        mutableStateOf(emptyList<com.sy.camera.utils.TemplateStore.NamedTemplate>())
    }
    // 切到「我的模板」时先读本地，再静默从后台 template/list 合并（未登录不请求）
    LaunchedEffect(category, loggedIn) {
        if (category == namedKey) {
            namedTemplates = runCatching {
                com.sy.camera.utils.TemplateStore.getTemplates(context)
            }.getOrDefault(emptyList())
            if (loggedIn) {
                runCatching {
                    val resp = com.engcamera.backend.ApiClient.get("template/list").getOrThrow()
                    val arr = resp.data?.optJSONArray("my") ?: return@runCatching
                    val local = com.sy.camera.utils.TemplateStore.getTemplates(context)
                    for (i in 0 until arr.length()) {
                        val o = arr.optJSONObject(i) ?: continue
                        val id = o.optLong("id", 0)
                        val name = o.optString("template_name", "")
                        if (id <= 0 || name.isBlank()) continue
                        val fields = runCatching {
                            val cfg = org.json.JSONObject(o.optString("template_config", "{}"))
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
                        if (local.any { it.serverId == id || it.name == name }) {
                            com.sy.camera.utils.TemplateStore.setServerId(context, name, id)
                        } else {
                            com.sy.camera.utils.TemplateStore.saveTemplateByServerId(
                                context, name, fields, id, o.optInt("bg_color", -1),
                            )
                        }
                    }
                    namedTemplates = com.sy.camera.utils.TemplateStore.getTemplates(context)
                }
            }
        }
    }
    val cardWidth = with(LocalDensity.current) { 150.dp.toPx() }.roundToInt()

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(0.94f).fillMaxHeight(0.78f),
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
                        Text(
                            if (favoriteMode) "添加常用模板" else "模板库",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                        )
                        Spacer(Modifier.height(3.dp))
                        Text(
                            if (favoriteMode) "点选模板加入 / 移出常用，工程组面板一键切换"
                            else "点选现有模板应用，或新建自定义模板",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    // 未登录也可新建模板，仅保存到本地缓存（登录后自动同步后台）
                    if (!favoriteMode) Surface(
                        onClick = onOpenBuilder,
                        shape = RoundedCornerShape(50),
                        color = MaterialTheme.colorScheme.primaryContainer,
                    ) {
                        Row(
                            Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                Icons.Default.Add,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                "新建模板",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                        }
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(
                            Icons.Default.Close,
                            contentDescription = "关闭",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    (categories.toList() + namedKey)
                        .forEachIndexed { idx, key ->
                        val selected = key == category
                        Surface(
                            onClick = { category = key },
                            shape = RoundedCornerShape(50),
                            color = if (selected) MaterialTheme.colorScheme.primaryContainer
                            else MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier.padding(end = 6.dp),
                        ) {
                            Text(
                                if (key == namedKey) "我的模板" else (categoryNames.getOrNull(idx) ?: key),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                                color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer
                                else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            )
                        }
                    }
                }
                Column(
                    Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState())
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (category == namedKey) {
                        if (namedTemplates.isEmpty()) {
                            Box(Modifier.fillMaxWidth().padding(vertical = 40.dp), contentAlignment = Alignment.Center) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text("还没有自建模板", style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Spacer(Modifier.height(8.dp))
                                    TextButton(onClick = onOpenBuilder) { Text("立即新建模板") }
                                }
                            }
                        } else {
                            namedTemplates.chunked(2).forEach { row ->
                                Row(
                                    Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    row.forEach { named ->
                                        val draft = com.engcamera.legacy.LegacyWatermarkBridge.NamedDraft.fromFields(
                                            named.fields, named.bgColor, named.titleBgColor,
                                        )
                                        val bmp = remember(named, cardWidth) {
                                            com.engcamera.legacy.LegacyWatermarkBridge.namedDraftPreview(
                                                draft, cardWidth, (cardWidth * 1.3f).roundToInt(),
                                            )
                                        }
                                        val isFav = favorites.any { it.type == "named" && it.key == named.name }
                                        LegacyNamedTemplateCard(
                                            name = named.name,
                                            bitmap = bmp,
                                            selected = if (favoriteMode) isFav else named.name == currentNamedTitle,
                                            modifier = Modifier.weight(1f),
                                            onPick = {
                                                if (favoriteMode) onToggleFavorite(FavoriteTemplate("named", named.name, named.name))
                                                else onPickNamed(named)
                                            },
                                        )
                                    }
                                    if (row.size == 1) Spacer(Modifier.weight(1f))
                                }
                            }
                        }
                    } else if (items.isEmpty()) {
                        Box(Modifier.fillMaxWidth().padding(vertical = 40.dp), contentAlignment = Alignment.Center) {
                            Text("该分类暂无模板", style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    } else {
                        items.chunked(2).forEach { row ->
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                row.forEach { preset ->
                                    val isFav = favorites.any { it.type == "preset" && it.key == preset.id.toString() }
                                    LegacyTemplateCard(
                                        preset = preset,
                                        selected = if (favoriteMode) isFav else preset.id == currentPresetId,
                                        widthPx = cardWidth,
                                        modifier = Modifier.weight(1f),
                                        onPick = {
                                            if (favoriteMode) onToggleFavorite(
                                                FavoriteTemplate("preset", preset.id.toString(), preset.name),
                                            ) else onPick(preset)
                                        },
                                    )
                                }
                                if (row.size == 1) Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FavoriteTemplatesSection(
    favorites: List<FavoriteTemplate>,
    onPick: (FavoriteTemplate) -> Unit,
    onRemove: (FavoriteTemplate) -> Unit,
) {
    val context = LocalContext.current
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "常用模板",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f),
            )
            Text(
                "点选切换 · × 移出",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.height(6.dp))
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            favorites.forEach { fav ->
                val bmp = remember(fav.type, fav.key) {
                    runCatching {
                        if (fav.type == "named") {
                            val named = com.sy.camera.utils.TemplateStore.getTemplates(context)
                                .firstOrNull { it.name == fav.key } ?: return@runCatching null
                            val draft = com.engcamera.legacy.LegacyWatermarkBridge.NamedDraft.fromFields(
                                named.fields, named.bgColor, named.titleBgColor,
                            )
                            com.engcamera.legacy.LegacyWatermarkBridge.namedDraftPreview(draft, 260, 338)
                        } else {
                            val preset = com.engcamera.legacy.LegacyWatermarkBridge.availablePresets()
                                .firstOrNull { it.id.toString() == fav.key } ?: return@runCatching null
                            com.engcamera.legacy.LegacyWatermarkBridge.presetPreview(preset, 260)
                        }
                    }.getOrNull()
                }
                FavoriteCard(
                    name = fav.name,
                    bitmap = bmp,
                    onPick = { onPick(fav) },
                    onRemove = { onRemove(fav) },
                )
            }
        }
    }
}

@Composable
private fun FavoriteCard(
    name: String,
    bitmap: android.graphics.Bitmap?,
    onPick: () -> Unit,
    onRemove: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Column(
        modifier = Modifier.width(124.dp).clip(RoundedCornerShape(14.dp))
            .background(colors.surfaceVariant)
            .border(1.dp, colors.outlineVariant, RoundedCornerShape(14.dp))
            .clickable(onClick = onPick),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.fillMaxWidth().padding(4.dp).aspectRatio(1.3f)
                .clip(RoundedCornerShape(10.dp))
                .background(colors.surface),
        ) {
            if (bitmap != null) {
                Image(
                    bitmap = bitmap.asImageBitmap(),
                    contentDescription = name,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Text(
                    name,
                    modifier = Modifier.align(Alignment.Center),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Box(
                Modifier.align(Alignment.TopEnd).padding(3.dp).size(20.dp)
                    .background(colors.surfaceContainerHigh, CircleShape)
                    .clickable(onClick = onRemove),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Default.Close,
                    contentDescription = "移出常用",
                    tint = colors.onSurfaceVariant,
                    modifier = Modifier.size(13.dp),
                )
            }
        }
        Text(
            name,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Medium,
            color = colors.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 5.dp),
        )
    }
}

@Composable
private fun LegacyNamedTemplateCard(
    name: String,
    bitmap: android.graphics.Bitmap?,
    selected: Boolean,
    modifier: Modifier,
    onPick: () -> Unit,
) {
    Column(
        modifier = modifier.clip(RoundedCornerShape(14.dp)).clickable(onClick = onPick),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(1.3f).clip(RoundedCornerShape(14.dp))
                .background(MaterialTheme.colorScheme.surface)
                .border(
                    width = if (selected) 2.dp else 1.dp,
                    color = if (selected) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.outlineVariant,
                    shape = RoundedCornerShape(14.dp),
                ),
        ) {
            if (bitmap != null) {
                Image(
                    bitmap = bitmap.asImageBitmap(),
                    contentDescription = name,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize().padding(4.dp),
                )
            } else {
                Text(name, modifier = Modifier.align(Alignment.Center))
            }
            if (selected) {
                Box(
                    Modifier.align(Alignment.TopEnd).padding(5.dp).size(20.dp)
                        .background(MaterialTheme.colorScheme.primary, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Default.Check,
                        contentDescription = "当前模板",
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(13.dp),
                    )
                }
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(
            name,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun LegacyTemplateCard(
    preset: com.sy.camera.model.PresetTemplate,
    selected: Boolean,
    widthPx: Int,
    modifier: Modifier,
    onPick: () -> Unit,
) {
    val bmp = remember(preset, widthPx) {
        com.engcamera.legacy.LegacyWatermarkBridge.presetPreview(preset, widthPx)
    }
    Column(
        modifier = modifier.clip(RoundedCornerShape(14.dp)).clickable(onClick = onPick),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(1.3f).clip(RoundedCornerShape(14.dp))
                .background(MaterialTheme.colorScheme.surface)
                .border(
                    width = if (selected) 2.dp else 1.dp,
                    color = if (selected) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.outlineVariant,
                    shape = RoundedCornerShape(14.dp),
                ),
        ) {
            if (bmp != null) {
                Image(
                    bitmap = bmp.asImageBitmap(),
                    contentDescription = preset.name,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize().padding(4.dp),
                )
            } else {
                Text(preset.name, modifier = Modifier.align(Alignment.Center))
            }
            if (selected) {
                Box(
                    Modifier.align(Alignment.TopEnd).padding(5.dp).size(20.dp)
                        .background(MaterialTheme.colorScheme.primary, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Default.Check,
                        contentDescription = "当前模板",
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(13.dp),
                    )
                }
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(
            preset.name,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** 后台团队选择区：与本地工程组同面板，登录后点选团队即切换拍摄归属与水印模板 */
@Composable
private fun TeamPickerSection(
    teams: List<com.engcamera.backend.TeamInfo>,
    currentTeamId: Int,
    onSelectTeam: (Int) -> Unit,
    onRefresh: () -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                I18n.t("团队"),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onRefresh) { Text(I18n.t("刷新")) }
        }
        Spacer(Modifier.height(4.dp))
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(max = 180.dp)
                .verticalScroll(rememberScrollState()),
        ) {
            // 个人拍照模式置顶：登录后默认个人模式，团队列表在其下方
            Surface(
                onClick = { onSelectTeam(0) },
                shape = RoundedCornerShape(12.dp),
                color = if (currentTeamId <= 0) {
                    MaterialTheme.colorScheme.primaryContainer
                } else {
                    MaterialTheme.colorScheme.surfaceVariant
                },
                modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        I18n.t("个人拍照模式"),
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f),
                    )
                    if (currentTeamId <= 0) {
                        Icon(
                            Icons.Default.Check,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }
            teams.forEach { team ->
                val selected = team.teamId == currentTeamId
                Surface(
                    onClick = { onSelectTeam(team.teamId) },
                    shape = RoundedCornerShape(12.dp),
                    color = if (selected) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant
                    },
                    modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
                ) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                team.teamName.ifBlank { "团队 #${team.teamId}" },
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            val sub = listOfNotNull(
                                team.roleName.takeIf { it.isNotBlank() },
                                "成员 ${team.memberCount}".takeIf { team.memberCount > 0 },
                            ).joinToString(" · ")
                            if (sub.isNotBlank()) {
                                Text(
                                    sub,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        if (selected) {
                            Icon(
                                Icons.Default.Check,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

/** 后台项目选择区：切换项目即重新绑定项目档案字段与后台必填项 */
@Composable
private fun ProjectPickerSection(
    projects: List<org.json.JSONObject>,
    currentProjectId: Int,
    onSelectProject: (Int) -> Unit,
) {
    if (projects.isEmpty()) return
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
        Text(
            "项目（${projects.size}）",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
        )
        Spacer(Modifier.height(4.dp))
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(max = 180.dp)
                .verticalScroll(rememberScrollState()),
        ) {
            projects.forEach { p ->
                val pid = p.optInt("id", 0)
                val selected = pid == currentProjectId
                Surface(
                    onClick = { onSelectProject(pid) },
                    shape = RoundedCornerShape(12.dp),
                    color = if (selected) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant
                    },
                    modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
                ) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                displayProjectTail(p.optString("name", "项目 #$pid")),
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Medium,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (p.optInt("allow_upload", 0) == 1) {
                                Text(
                                    "允许上传",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                        if (selected) {
                            Icon(
                                Icons.Default.Check,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ProjectGroupHeader(
    onCreate: () -> Unit,
    onOpenFavorites: () -> Unit,
    onOpenSafety: (() -> Unit)? = null,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = 20.dp, end = 14.dp, top = 16.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                I18n.t("工程组"),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.height(3.dp))
            Text(
                "常用模板一键切换 · 后台团队与项目",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(6.dp))
        Surface(
            onClick = onOpenFavorites,
            shape = RoundedCornerShape(50),
            color = MaterialTheme.colorScheme.surfaceVariant,
            modifier = Modifier.padding(end = 6.dp),
        ) {
            Row(
                Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    Icons.Default.Add,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(15.dp),
                )
                Spacer(Modifier.width(3.dp))
                Text(
                    "常用",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Surface(
            onClick = onCreate,
            shape = RoundedCornerShape(50),
            color = MaterialTheme.colorScheme.secondaryContainer,
        ) {
            Row(
                Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    Icons.Default.AutoFixHigh,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.width(4.dp))
                Text(
                    I18n.t("模板库"),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                )
            }
        }
        if (onOpenSafety != null) {
            Surface(
                onClick = onOpenSafety,
                shape = RoundedCornerShape(50),
                color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier.padding(start = 6.dp),
            ) {
                Row(
                    Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        Icons.AutoMirrored.Filled.Assignment,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        "安全交底",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
            }
        }
    }
}
