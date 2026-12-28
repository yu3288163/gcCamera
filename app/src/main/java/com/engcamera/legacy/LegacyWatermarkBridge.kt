package com.engcamera.legacy

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import com.engcamera.backend.ApiClient
import com.engcamera.data.FieldType
import com.engcamera.data.WatermarkState
import com.engcamera.watermark.WatermarkRenderer
import com.sy.camera.model.PresetTemplate
import com.sy.camera.utils.AntiFakeCode
import com.sy.camera.utils.PrefsUtil
import com.sy.camera.utils.PresetTemplates
import com.sy.camera.widget.WatermarkView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.roundToInt

/**
 * 老项目水印体系（com.sy.camera.widget.WatermarkView）与新项目相机页的桥接。
 *
 * 设计：老项目 WatermarkView / AntiFakeCode / PrefsUtil / TimeSource / PresetTemplate
 * 原样移植，prefs 仍使用旧版 camera_prefs，保证覆盖安装后：
 *  - 团队模板配置、水印样式、自定义字段完全继承；
 *  - 防伪码算法（HMAC-SHA256 + 同一 SECRET）与后台 AntiFakeService 完全一致；
 *  - 预览与成片由同一个 WatermarkView 绘制，所见即所得。
 */
object LegacyWatermarkBridge {

    @Volatile
    private var view: WatermarkView? = null
    /** 上一次交给 WatermarkView.setAddress 的原始地址；避免每秒重复简化导致「·」累积 */
    private var lastRawAddress: String? = null
    /** 用户在水印弹窗里手动改过的地址，优先于自动定位，直到切换团队模板 */
    private var manualAddressOverride: String? = null

    // ---- 导航二维码（编辑器「导航二维码」开关 → 老水印卡预览/成片同源） ----
    private const val PREF_NAV_QR_ENABLED = "legacy_nav_qr_enabled"
    private const val PREF_NAV_QR_POS = "legacy_nav_qr_pos"
    private const val PREF_NAV_QR_SIZE = "legacy_nav_qr_size"
    private const val PREF_NAV_QR_CAPTION = "legacy_nav_qr_caption"
    private const val DEFAULT_NAV_QR_POS = 2 // 右上
    private const val DEFAULT_NAV_QR_SIZE = 19

    @Volatile private var navQrLat = 0.0
    @Volatile private var navQrLng = 0.0
    @Volatile private var navQrUrl: String? = null
    @Volatile private var navQrEnabled = false
    @Volatile private var navQrPos = DEFAULT_NAV_QR_POS
    private var navQrStyle = com.engcamera.data.NavigationQrStyle()

    private val navQrDrawer = WatermarkView.NavQrDrawer { canvas, w, h ->
        if (navQrEnabled) {
            val url = navQrUrl
            if (!url.isNullOrBlank()) {
                com.engcamera.watermark.NavigationQrRenderer.draw(
                    canvas, w, h, url, navQrPos, 0f, 0f, navQrStyle,
                )
            }
        }
    }

    /** 团队模式下禁止切换模板库模板（对齐用户需求：登录选择团队后提示无法切换模板库） */
    fun teamTemplateLockMessage(): String? =
        if (currentTeamId() > 0) "已选择团队，无法切换使用模板库的模板，请使用团队模板" else null

    /** 上次已应用到当前视图的团队模板签名，避免相机页重建/工作台刷新时重复异步覆盖水印 */
    @Volatile private var lastTeamTemplateKey: String? = null

    // ---- 团队拍摄类型：施工拍照 / 验收拍照（对齐老项目 CameraActivity.acceptanceMode） ----
    // 只切换水印标题，团队模板其余配置（字段/颜色/缩放/透明度/时间模式）完全不变；
    // 上传时由 CameraViewModel 写入 source=construction|acceptance，供后台素材库筛选。
    private val _currentTeamId = MutableStateFlow(0)
    val currentTeamIdFlow: StateFlow<Int> = _currentTeamId.asStateFlow()
    private val _acceptanceMode = MutableStateFlow(false)
    val acceptanceMode: StateFlow<Boolean> = _acceptanceMode.asStateFlow()
    private var teamConstructionTitle = ""
    private var teamAcceptanceTitle = "现场验收记录"
    private var teamShowTitle = false

    private fun acceptancePrefKey(teamId: Int) = "team_acceptance_mode_$teamId"

    /** 按团队持久化施工/验收标题：断网冷启动后切换拍摄类型仍用后台下发的标题 */
    private fun saveTeamTitles(teamId: Int) {
        if (teamId <= 0) return
        PrefsUtil.putString("team_construction_title_$teamId", teamConstructionTitle)
        PrefsUtil.putString("team_acceptance_title_$teamId", teamAcceptanceTitle)
        PrefsUtil.putBoolean("team_show_title_$teamId", teamShowTitle)
    }

    private fun restoreTeamTitles(teamId: Int) {
        if (teamId <= 0) return
        teamConstructionTitle = PrefsUtil.getString("team_construction_title_$teamId", "")
        teamAcceptanceTitle = PrefsUtil.getString("team_acceptance_title_$teamId", "现场验收记录")
            .ifBlank { "现场验收记录" }
        teamShowTitle = PrefsUtil.getBoolean("team_show_title_$teamId", false)
    }

    /** 当前拍摄类型对应的水印标题（施工=后台 title_text，验收=后台 acceptance_title） */
    fun currentSceneTitle(): String =
        if (_acceptanceMode.value) teamAcceptanceTitle else teamConstructionTitle

    /** 当前拍摄类型对应上传 source（后台素材库筛选：construction / acceptance） */
    fun currentCaptureSource(): String =
        if (currentTeamId() > 0) (if (_acceptanceMode.value) "acceptance" else "construction") else ""

    /** 切换施工拍照 / 验收拍照；仅更新 tmpl_title_text 与 WatermarkView 标题，其余模板不动 */
    fun toggleAcceptanceMode(): Boolean {
        val teamId = currentTeamId()
        if (teamId <= 0) return false
        val next = !_acceptanceMode.value
        _acceptanceMode.value = next
        PrefsUtil.putBoolean(acceptancePrefKey(teamId), next)
        val title = currentSceneTitle()
        if (teamShowTitle) {
            PrefsUtil.putString("tmpl_title_text", title)
            view?.post {
                val v = view ?: return@post
                v.setCustomTitle(title)
                v.invalidate()
            }
        }
        return true
    }

    /** 当前生效的原版模板库设计款（null = 经典内置模板）；编辑器顶部预览据此直接阅览 */
    private val _activePreset = MutableStateFlow<PresetTemplate?>(null)
    val activePreset: StateFlow<PresetTemplate?> = _activePreset.asStateFlow()

    /** 当前团队+项目上下文（对齐老项目 CameraActivity 的 projectAttrsMap / requiredFieldNames） */
    data class ProjectContext(
        val teamId: Int = 0,
        val projectId: Int = 0,
        val projectName: String = "",
        val projects: List<JSONObject> = emptyList(),
        val requiredFields: Set<String> = emptySet(),
        val attrs: Map<String, String> = emptyMap(),
    )

    private val _projectContext = MutableStateFlow(ProjectContext())
    val projectContext: StateFlow<ProjectContext> = _projectContext.asStateFlow()

    /** 返回第一个未填写的后台必填字段名；null 表示可以拍照（对齐老项目 getMissingRequiredField） */
    fun missingRequiredField(): String? {
        // 未登录或个人模式一律不校验团队项目必填项，避免残留上下文误拦拍照
        if (!com.engcamera.backend.ApiClient.isLoggedIn() || currentTeamId() <= 0) return null
        val ctx = _projectContext.value
        if (ctx.teamId != currentTeamId() || ctx.requiredFields.isEmpty()) return null
        val v = view ?: return null
        val fields = v.customFields
        for (req in ctx.requiredFields) {
            val filled = fields.any { it.size > 1 && it[0] == req && !it[1].trim().isNullOrEmpty() }
            if (!filled) return req
        }
        return null
    }

    /** token 失效 / 退出登录时清空团队项目上下文，防止残留必填项拦截个人拍照 */
    fun clearTeamContext() {
        currentProjectId = 0
        _projectContext.value = ProjectContext()
        _currentTeamId.value = 0
        _acceptanceMode.value = false
        teamConstructionTitle = ""
        teamAcceptanceTitle = "现场验收记录"
        teamShowTitle = false
        runCatching { WatermarkView.setProjectFieldNames(emptyList()) }
    }

    /** 当前项目档案字段值（供「获取」按钮回填） */
    fun projectAttrValue(label: String): String = _projectContext.value.attrs[label].orEmpty()

    /** 水印外观参数（对齐老项目 WatermarkStyleActivity） */
    data class StyleState(
        val template: Int,
        val templateName: String,
        val fontScale: Float,
        val bgAlpha: Int,
        val bgSizeScale: Float,
        val bgColor: Int,
        val titleBgColor: Int,
        val timeMode: Int,
        val overridden: Boolean,
    )

    fun register(v: WatermarkView?) {
        view = v
        lastRawAddress = null
        if (v != null) {
            // 冷启动恢复团队模式时同步拍摄类型状态（偏好按团队记忆）
            val tid = currentTeamId()
            _currentTeamId.value = tid
            _acceptanceMode.value = if (tid > 0) PrefsUtil.getBoolean(acceptancePrefKey(tid), false) else false
            if (tid > 0) {
                restoreTeamTitles(tid)
                // 冷启动缓存恢复时，以当前拍摄类型为准同步标题，避免与 applyTeamTemplate 异步时序错配
                if (teamShowTitle) {
                    val title = currentSceneTitle()
                    if (title.isNotBlank()) {
                        PrefsUtil.putString("tmpl_title_text", title)
                        v.post { v.setCustomTitle(title); v.invalidate() }
                    }
                }
            }
            // 防伪码统一放到右下角「工程水印 / 真实可验」下方，卡片与右下角都不重复
            v.setShowAntiFakeInCard(false)
            v.setNavQrDrawer(navQrDrawer)
            loadNavQrPrefs()
            loadLocalSettings(v)
        }
    }

    /** 从本地偏好恢复导航二维码开关/位置/样式，并按当前定位生成扫码链接 */
    private fun loadNavQrPrefs() {
        navQrEnabled = PrefsUtil.getBoolean(PREF_NAV_QR_ENABLED, false)
        navQrPos = PrefsUtil.getInt(PREF_NAV_QR_POS, DEFAULT_NAV_QR_POS)
        navQrStyle = com.engcamera.data.NavigationQrStyle(
            sizePercent = PrefsUtil.getInt(PREF_NAV_QR_SIZE, DEFAULT_NAV_QR_SIZE),
            caption = PrefsUtil.getString(PREF_NAV_QR_CAPTION, "扫码导航"),
        ).normalized()
        refreshNavQrUrl()
    }

    private fun refreshNavQrUrl() {
        val next = if (navQrLat != 0.0 || navQrLng != 0.0) {
            runCatching {
                com.engcamera.data.NavigationLinks.url(navQrLat, navQrLng, 6)
            }.getOrNull()
        } else null
        if (next != navQrUrl) {
            navQrUrl = next
            view?.post { view?.invalidate() }
        }
    }

    /** 当前团队 ID（团队拍照模式：>0 时拍照直接上传到该团队） */
    /** 未登录时一律视为个人模式，避免过期 token / 残留 cur_team_id 误进团队字段弹窗 */
    fun currentTeamId(): Int =
        if (!com.engcamera.backend.ApiClient.isLoggedIn()) 0
        else PrefsUtil.getInt("cur_team_id", 0)

    /** 编辑器「显示经纬度」开关联动到老水印卡；只控制水印文字，不影响照片 EXIF GPS / 二维码 */
    fun setShowLatLng(enabled: Boolean) {
        PrefsUtil.putBoolean("tmpl_show_coords", enabled)
        val effective = enabled && PrefsUtil.getBoolean("tmpl_show_location", true)
        view?.post {
            val v = view ?: return@post
            v.setShowLatLng(effective)
            v.invalidate()
        }
    }

    /** 一次性迁移：老用户升级后默认全部显示经纬度，之后仍可手动关闭 */
    fun ensureCoordsDefaultOn() {
        if (PrefsUtil.getBoolean("coords_default_on_v1", false)) return
        PrefsUtil.putBoolean("tmpl_show_coords", true)
        runCatching {
            for (k in PrefsUtil.getAllKeys()) {
                if (k.startsWith("wm_showlatlng_")) PrefsUtil.remove(k)
            }
        }
        PrefsUtil.putBoolean("coords_default_on_v1", true)
    }

    fun setCurrentTeamId(teamId: Int) {
        lastTeamTemplateKey = null
        _currentTeamId.value = teamId
        if (teamId > 0) {
            PrefsUtil.putInt("cur_team_id", teamId)
            // 按团队恢复上次选择的拍摄类型（施工 / 验收）与后台标题
            _acceptanceMode.value = PrefsUtil.getBoolean(acceptancePrefKey(teamId), false)
            restoreTeamTitles(teamId)
        } else {
            PrefsUtil.remove("cur_team_id")
            _acceptanceMode.value = false
            teamConstructionTitle = ""
            teamAcceptanceTitle = "现场验收记录"
            teamShowTitle = false
            currentProjectId = 0
            _projectContext.value = ProjectContext()
            WatermarkView.setProjectFieldNames(emptyList())
            manualAddressOverride = null
            lastRawAddress = null
            // 对齐老项目 exitTeamMode：还原进团队前备份的个人模板/样式/自定义字段，
            // 否则团队水印与项目字段会残留在个人拍照模式里。
            restorePersonalConfig()
            reloadPersonalWatermark()
        }
    }

    // ==================== 团队 ↔ 个人模式配置备份/还原（对齐老项目 CameraActivity） ====================
    private val TEAM_CFG_INT_KEYS = arrayOf(
        "watermark_template", "tmpl_time_mode", "tmpl_font_scale",
        "tmpl_bg_alpha", "tmpl_bg_size", "tmpl_bg_color", "tmpl_title_bg_color",
    )
    private val TEAM_CFG_BOOL_KEYS = arrayOf(
        "tmpl_show_title", "tmpl_show_location", "tmpl_show_coords",
    )
    private val TEAM_CFG_STR_KEYS = arrayOf("tmpl_title_text")
    private const val TEAM_CFG_BACKUP = "team_cfg_backup_v1"
    private const val TEAM_CFG_BACKUP_DONE = "team_cfg_backup_v1_done"
    private const val CUSTOM_FIELDS_PREFIX = "watermark_custom_fields_"

    /** 进入团队模板前备份个人配置（只备份一次，反复切团队不覆盖） */
    private fun backupPersonalConfig() {
        if (PrefsUtil.getBoolean(TEAM_CFG_BACKUP_DONE, false)) return
        runCatching {
            val o = JSONObject()
            for (k in TEAM_CFG_INT_KEYS) if (PrefsUtil.contains(k)) o.put(k, PrefsUtil.getInt(k, 0))
            for (k in TEAM_CFG_BOOL_KEYS) if (PrefsUtil.contains(k)) o.put(k, PrefsUtil.getBoolean(k, false))
            for (k in TEAM_CFG_STR_KEYS) if (PrefsUtil.contains(k)) o.put(k, PrefsUtil.getString(k, ""))
            for (k in PrefsUtil.getAllKeys()) {
                if (k.startsWith(CUSTOM_FIELDS_PREFIX) || k == "watermark_preset_id") {
                    o.put(k, PrefsUtil.getString(k, ""))
                }
            }
            PrefsUtil.putString(TEAM_CFG_BACKUP, o.toString())
            PrefsUtil.putBoolean(TEAM_CFG_BACKUP_DONE, true)
        }
    }

    /** 退出团队模式：清掉团队下发的模板键并还原个人配置 */
    private fun restorePersonalConfig() {
        runCatching {
            for (k in TEAM_CFG_INT_KEYS) PrefsUtil.remove(k)
            for (k in TEAM_CFG_BOOL_KEYS) PrefsUtil.remove(k)
            for (k in TEAM_CFG_STR_KEYS) PrefsUtil.remove(k)
            PrefsUtil.remove("custom_template_title")
            PrefsUtil.remove("watermark_preset_id")
            for (k in PrefsUtil.getAllKeys().toList()) {
                if (k.startsWith(CUSTOM_FIELDS_PREFIX)) PrefsUtil.remove(k)
            }
            val s = PrefsUtil.getString(TEAM_CFG_BACKUP, "")
            if (s.isNotEmpty()) {
                val o = JSONObject(s)
                for (k in TEAM_CFG_INT_KEYS) if (o.has(k)) PrefsUtil.putInt(k, o.optInt(k))
                for (k in TEAM_CFG_BOOL_KEYS) if (o.has(k)) PrefsUtil.putBoolean(k, o.optBoolean(k))
                for (k in TEAM_CFG_STR_KEYS) if (o.has(k)) PrefsUtil.putString(k, o.optString(k, ""))
                for (k in o.keys()) {
                    if (k.startsWith(CUSTOM_FIELDS_PREFIX) || k == "watermark_preset_id") {
                        PrefsUtil.putString(k, o.optString(k, ""))
                    }
                }
            } else {
                // 无备份（旧版本升级上来）：回到默认「工作记录」蓝头卡片，而非经典时间水印
                PrefsUtil.putInt("watermark_template", WatermarkView.TPL_PRESET_HEADER)
                PrefsUtil.putString("watermark_preset_id", com.sy.camera.utils.PresetTemplates.DEFAULT_PRESET_ID)
            }
        }
        PrefsUtil.remove(TEAM_CFG_BACKUP)
        PrefsUtil.remove(TEAM_CFG_BACKUP_DONE)
    }

    /** 重新按个人配置渲染水印卡（清掉团队标题/坐标开关/字段残留） */
    private fun reloadPersonalWatermark() {
        val v = view ?: return
        v.post {
            val cur = view ?: return@post
            loadLocalSettings(cur)
            cur.setCustomTitle("")
            val showLoc = PrefsUtil.getBoolean("tmpl_show_location", true)
            cur.setShowLocation(showLoc)
            cur.setShowLatLng(showLoc && PrefsUtil.getBoolean("tmpl_show_coords", true))
            cur.setPosition(PrefsUtil.getInt("set_wm_position", 0))
            cur.invalidate()
        }
    }

    /** 个人云端同步开关（老项目设置页「拍照同步」；团队模式下不受此开关限制） */
    fun syncEnabled(): Boolean = PrefsUtil.getBoolean("set_sync", false)

    fun setSyncEnabled(enabled: Boolean) = PrefsUtil.putBoolean("set_sync", enabled)

    /** 把相机定位/天气同步到老项目水印（可在任意线程调用） */
    fun syncLocation(address: String, lat: Double, lng: Double, weather: String) {
        // LocationSource._text 会把坐标拼成「地址 (lat, lng)」，老 WatermarkView 自己有
        // 独立的经纬度字段，这里先剥掉末尾坐标括号，避免地址被二次简化后截断出「(23.18...」。
        val pureAddress = address.replace(Regex("\\s*\\(\\s*-?\\d+\\.\\d+\\s*,\\s*-?\\d+\\.\\d+\\s*\\)\\s*$"), "").trim()
        val effective = manualAddressOverride ?: pureAddress
        val changed = effective.isNotBlank() && effective != lastRawAddress
        if (changed) lastRawAddress = effective
        if (lat != 0.0 || lng != 0.0) {
            if (kotlin.math.abs(lat - navQrLat) > 1e-6 || kotlin.math.abs(lng - navQrLng) > 1e-6) {
                navQrLat = lat
                navQrLng = lng
                refreshNavQrUrl()
            }
        }
        view?.post {
            val v = view ?: return@post
            if (changed) v.setAddress(effective)
            if (lat != 0.0 || lng != 0.0) v.setLatLng(lat, lng)
            if (weather.isNotBlank()) v.setWeather(weather)
            v.refreshTime()
        }
    }

    fun refreshTime() {
        view?.post { view?.refreshTime() }
    }

    /**
     * 当前老项目原版防伪码（16 位大写十六进制，HMAC-SHA256）。
     * 取景预览和拍照票据都由 WatermarkView 维护，这里直接复用，保证右下角
     * 「工程水印 / 真实可验」角标与水印卡、后台验真完全一致。
     */
    fun currentAntiFakeCode(): String {
        val fromView = runCatching { view?.antiFakeCode?.takeIf { it.isNotBlank() } }.getOrNull()
        if (!fromView.isNullOrBlank()) return fromView
        return runCatching {
            val ctx = com.sy.camera.CameraApp.getContext()
            val dev = android.provider.Settings.Secure.getString(
                ctx?.contentResolver, android.provider.Settings.Secure.ANDROID_ID,
            )
            AntiFakeCode.previewCode(com.sy.camera.utils.TimeSource.nowMillis(), 0.0, 0.0, dev)
        }.getOrDefault("0000000000000000")
    }

    /** 从旧版 camera_prefs 恢复模板、位置、样式与自定义字段 */
    /** 安全交底在线拍照表头（非 null 时接管水印，避免异步恢复把交底水印冲掉） */
    private var safetyHeader: com.engcamera.workspace.SafetyHeader? = null

    /** 进入安全交底拍照：把表头注入内置交底模板 TPL_SAFETY，取景/预览/烧制同源 */
    fun applySafetyHeader(header: com.engcamera.workspace.SafetyHeader) {
        safetyHeader = header
        view?.let { v -> v.post { applySafetyHeaderLocked(v, header) } }
    }

    /** 退出安全交底拍照：恢复进入前的本地水印配置 */
    fun restoreAfterSafety() {
        safetyHeader = null
        view?.let { loadLocalSettings(it) }
    }

    private fun applySafetyHeaderLocked(v: WatermarkView, header: com.engcamera.workspace.SafetyHeader) {
        v.setPreset(null)
        v.setCustomTitle("")
        v.setDefaultStyle(
            WatermarkView.SAFETY_FONT_SCALE,
            WatermarkView.SAFETY_BG_ALPHA,
            WatermarkView.SAFETY_BG_SIZE, -1, -1,
        )
        v.setTemplate(WatermarkView.TPL_SAFETY)
        v.loadStyle(WatermarkView.TPL_SAFETY)
        v.setCustomFields(
            listOf(
                arrayOf("施工类别", header.category),
                arrayOf("施工项目", header.project),
                arrayOf("施工单位", header.unit),
                arrayOf("站点/段落", header.site),
                arrayOf("施工人员", header.workers),
                arrayOf("备注说明", header.remark),
            ),
        )
        v.setShowLocation(true)
        v.setShowLatLng(true)
        v.invalidate()
    }

    private fun loadLocalSettings(v: WatermarkView) {
        safetyHeader?.let { applySafetyHeaderLocked(v, it); return }
        // 升级兼容：个人模式下若残留团队模板痕迹（且无个人配置备份），回退到干净个人默认
        if (currentTeamId() <= 0 && !PrefsUtil.getBoolean(TEAM_CFG_BACKUP_DONE, false) &&
            PrefsUtil.contains("tmpl_title_text")
        ) {
            restorePersonalConfig()
        }
        runCatching {
            // 默认水印：「工作记录」蓝头卡片；只做一次迁移，不覆盖用户后续选择/团队模板
            if (currentTeamId() <= 0 && !PrefsUtil.getBoolean("default_wm_gzjl_v1", false)) {
                PrefsUtil.putBoolean("default_wm_gzjl_v1", true)
                PresetTemplates.byId(PresetTemplates.DEFAULT_PRESET_ID)?.let { def ->
                    PrefsUtil.putInt("watermark_template", def.tplType)
                    PrefsUtil.putString("watermark_preset_id", def.id)
                }
            }
            val tpl = PrefsUtil.getInt("watermark_template", WatermarkView.TPL_TIME)
            val validTpl = if (tpl in 0 until WatermarkView.TPL_NAMES.size) tpl else WatermarkView.TPL_TIME
            // 恢复上次选中的预置模板（模板库设计款），对齐老项目 CameraActivity.onCreate
            val preset = if (WatermarkView.isPresetTemplate(validTpl)) {
                PresetTemplates.byId(PrefsUtil.getString("watermark_preset_id", ""))
            } else null
            _activePreset.value = preset
            v.setPreset(preset)
            val effectiveTpl = preset?.tplType ?: validTpl
            v.setTemplate(effectiveTpl)
            v.setPosition(PrefsUtil.getInt("set_wm_position", 0))
            v.loadStyle(effectiveTpl)
            if (preset == null) {
                if (currentTeamId() > 0) {
                    // 团队模板：后台下发的标题/颜色/缩放/透明度已在 applyTeamTemplate 中持久化，
                    // 视图重建时同步恢复，不依赖异步接口回填，避免进出工作台后退化成「时间」经典水印
                    val showTitle = PrefsUtil.getBoolean("tmpl_show_title", false)
                    v.setCustomTitle(if (showTitle) PrefsUtil.getString("tmpl_title_text", "") else "")
                    v.setTimeMode(PrefsUtil.getInt("tmpl_time_mode", 0))
                    if (PrefsUtil.contains("tmpl_font_scale")) {
                        v.setFontScale(PrefsUtil.getInt("tmpl_font_scale", 100) / 100f)
                    }
                    if (PrefsUtil.contains("tmpl_bg_alpha")) {
                        v.setBgAlpha(PrefsUtil.getInt("tmpl_bg_alpha", 180))
                    }
                    if (PrefsUtil.contains("tmpl_bg_size")) {
                        v.setBgSizeScale(PrefsUtil.getInt("tmpl_bg_size", 100) / 100f)
                    }
                    if (PrefsUtil.contains("tmpl_bg_color")) {
                        v.setBgColor(PrefsUtil.getInt("tmpl_bg_color", -1))
                    }
                    if (PrefsUtil.contains("tmpl_title_bg_color")) {
                        v.setTitleBgColor(PrefsUtil.getInt("tmpl_title_bg_color", -1))
                    }
                } else {
                    v.setCustomTitle(PrefsUtil.getString("editor_wm_title", ""))
                }
            }
            // 位置开关只决定水印是否显示地点；后台定位与 EXIF GPS 始终继续获取
            val showLocation = PrefsUtil.getBoolean("tmpl_show_location", true)
            v.setShowLocation(showLocation)
            v.setShowLatLng(showLocation && PrefsUtil.getBoolean("tmpl_show_coords", true))
            if (preset == null && currentTeamId() > 0) {
                v.setTimeMode(PrefsUtil.getInt("tmpl_time_mode", 0))
            } else {
                v.setTimeMode(PrefsUtil.getInt(WatermarkView.PREF_TIME_MODE, 0))
            }
            val cf = PrefsUtil.getString(WatermarkView.customFieldsKey(effectiveTpl), "")
            // 无保存值时必须显式清空内存中的旧字段，否则退出团队模式后团队项目字段会残留在视图上
            v.setCustomFields(if (cf.isNotBlank()) WatermarkView.parseCustomFields(cf) else emptyList())
            v.loadRemark(effectiveTpl)
            v.invalidate()
        }
    }

    /** 位置显隐开关：全局偏好 + 当前预设覆盖同步写；关闭时水印上的地点与经纬度一并隐藏 */
    fun setShowLocation(enabled: Boolean) {
        PrefsUtil.putBoolean("tmpl_show_location", enabled)
        val effectiveCoords = enabled && PrefsUtil.getBoolean("tmpl_show_coords", true)
        val v = view
        if (v != null) {
            if (v.preset != null) {
                PrefsUtil.putBoolean("wm_showloc_" + v.preset.id, enabled)
                PrefsUtil.putBoolean("wm_showlatlng_" + v.preset.id, effectiveCoords)
            }
            v.post {
                val cur = view ?: return@post
                cur.setShowLocation(enabled)
                cur.setShowLatLng(effectiveCoords)
                cur.invalidate()
            }
        }
    }

    /** 点击水印卡片时，触摸点是否命中当前水印卡片（用于只在水印区域拦截面板横滑） */
    fun isWatermarkHit(x: Float, y: Float): Boolean = view?.hitWatermark(x, y) == true

    /** 弹窗编辑所需的水印快照（主线程调用） */
    data class EditSnapshot(
        val template: Int,
        val templateName: String,
        val preset: PresetTemplate?,
        val address: String,
        val remark: String,
        val customFields: List<List<String>>,
        val presetTextSlots: List<Pair<Int, PresetTemplate.Field>>,
        val presetSlotValues: Map<Int, String>,
        val extraFields: List<Pair<String, String>>,
        val teamLocked: Boolean,
    )

    fun snapshotForEdit(): EditSnapshot {
        val v = view
        if (v == null) {
            return EditSnapshot(
                template = WatermarkView.TPL_TIME,
                templateName = WatermarkView.TPL_NAMES.getOrNull(WatermarkView.TPL_TIME).orEmpty(),
                preset = null, address = "", remark = "", customFields = emptyList(),
                presetTextSlots = emptyList(), presetSlotValues = emptyMap(),
                extraFields = emptyList(), teamLocked = currentTeamId() > 0,
            )
        }
        val tpl = v.template
        val preset = v.preset
        val addr = manualAddressOverride ?: lastRawAddress ?: v.address
        val cf = v.customFields.map { listOf(it.getOrElse(0) { "" }, it.getOrElse(1) { "" }, it.getOrElse(2) { "" }) }
        val slots = mutableListOf<Pair<Int, PresetTemplate.Field>>()
        val slotVals = mutableMapOf<Int, String>()
        val extras = mutableListOf<Pair<String, String>>()
        if (preset != null) {
            preset.fields.forEachIndexed { idx, f ->
                if (f.type == PresetTemplate.F_TEXT) {
                    slots += idx to f
                    slotVals[idx] = PrefsUtil.getString(preset.presetFieldKey(idx), "")
                }
            }
            for (ef in v.extraFields) {
                extras += ef.label to PrefsUtil.getString(
                    preset.presetFieldKey(ef.slot.coerceAtLeast(preset.fields.size)), "",
                )
            }
        }
        return EditSnapshot(
            template = tpl,
            templateName = preset?.name ?: WatermarkView.TPL_NAMES.getOrNull(tpl).orEmpty(),
            preset = preset,
            address = addr,
            remark = v.remark,
            customFields = cf,
            presetTextSlots = slots,
            presetSlotValues = slotVals,
            extraFields = extras,
            teamLocked = currentTeamId() > 0,
        )
    }

    /** 保存「修改水印字段」弹窗（经典模板）：地点 / 备注 / 自定义字段 */
    fun saveFieldEdit(address: String, remark: String?, customFields: List<List<String>>?) {
        val v = view ?: return
        val tpl = v.template
        val newAddr = address.trim()
        if (newAddr.isEmpty()) {
            manualAddressOverride = null
            lastRawAddress = null
        } else if (newAddr != manualAddressOverride) {
            manualAddressOverride = newAddr
            lastRawAddress = newAddr
            v.post { v.setManualAddress(newAddr) }
        }
        if (customFields != null) {
            val fields = customFields.map { row ->
                arrayOf(row.getOrElse(0) { "" }, row.getOrElse(1) { "" }, row.getOrElse(2) { "" })
            }
            v.post { v.setCustomFields(fields) }
            // 团队锁定只锁字段结构，成员现场填写的值仍按模板槽位持久化
            PrefsUtil.putString(
                WatermarkView.customFieldsKey(tpl),
                WatermarkView.serializeCustomFields(fields),
            )
            // 与老项目 saveTeamFieldValues 一致：锁定字段结构但持久化成员现场填写的值
            saveTeamFieldValues(currentTeamId(), currentProjectId, fields)
        }
        if (remark != null) {
            v.post {
                v.setRemark(remark)
                v.persistRemark(tpl)
            }
        }
    }

    /** 保存预置模板弹窗：地点 / F_TEXT 槽位 / 用户自定义字段行 */
    fun savePresetFieldEdit(
        address: String,
        slotValues: Map<Int, String>,
        extraFields: List<Pair<String, String>>,
    ) {
        val v = view ?: return
        val p = v.preset ?: return
        val newAddr = address.trim()
        if (newAddr.isEmpty()) {
            manualAddressOverride = null
            lastRawAddress = null
        } else if (newAddr != manualAddressOverride) {
            manualAddressOverride = newAddr
            lastRawAddress = newAddr
            v.post { v.setManualAddress(newAddr) }
        }
        for ((slot, value) in slotValues) {
            val def = p.fields.getOrNull(slot)?.def
            val key = p.presetFieldKey(slot)
            if (value.isBlank() || (!def.isNullOrEmpty() && value == def)) PrefsUtil.remove(key)
            else PrefsUtil.putString(key, value)
        }
        val arr = JSONArray()
        val baseLen = p.fields.size
        var k = 0
        for ((label, value) in extraFields) {
            if (label.isBlank()) continue
            arr.put(JSONObject().put("label", label.trim()))
            PrefsUtil.putString(p.presetFieldKey(baseLen + k), value.trim())
            k++
        }
        PrefsUtil.putString(p.presetExtraKey(), arr.toString())
        v.post {
            v.notifyFieldsChanged()
            v.invalidate()
        }
    }

    fun availablePresets(): List<PresetTemplate> = runCatching { PresetTemplates.all() }.getOrDefault(emptyList())

    fun currentPresetId(): String = PrefsUtil.getString("watermark_preset_id", "")

    /** 渲染老项目预置模板的真实缩略图（模板库带预览选择用，不注册为主视图） */
    fun presetPreview(p: PresetTemplate, widthPx: Int): Bitmap? = runCatching {
        val ctx = com.sy.camera.CameraApp.getContext() ?: return@runCatching null
        val v = WatermarkView(ctx)
        v.setPreset(p)
        v.setTemplate(p.tplType)
        v.setAddress(currentAddress().takeIf { it.isNotBlank() } ?: "雷山·州人民医院")
        v.setWeather(currentWeather().takeIf { it.isNotBlank() } ?: "阴 16.6℃")
        v.renderPresetCard(widthPx)
    }.getOrNull()

    /** 应用模板库设计款（对齐老项目 CameraActivity.applyPresetToCamera） */
    fun applyPreset(p: PresetTemplate) {
        PrefsUtil.putInt("watermark_template", p.tplType)
        PrefsUtil.putString("watermark_preset_id", p.id)
        _activePreset.value = p
        manualAddressOverride = null
        lastRawAddress = null
        view?.post {
            val v = view ?: return@post
            v.setPreset(p)
            v.setDefaultStyle(1.0f, 200, 1.0f, -1, -1)
            v.setTemplate(p.tplType)
            v.loadStyle(p.tplType)
            val showLoc = PrefsUtil.getBoolean("tmpl_show_location", true)
            v.setShowLocation(showLoc)
            v.setShowLatLng(showLoc && PrefsUtil.getBoolean("tmpl_show_coords", true))
            v.invalidate()
        }
    }

    /**
     * 把 engCamera 水印编辑器的「模板 + 启用字段」同步到老项目 WatermarkView。
     *
     * 相机取景与拍照成片的主水印均由 WatermarkView 绘制；此前编辑器只改 engCamera 自己的
     * WatermarkState，导致「编辑器里选了模板、加了字段，返回相机却仍是时间水印」。
     * 团队模式由后台 template_config / 项目字段锁定，此处不覆盖（仅个人模式生效）。
     */
    fun syncEditorState(state: WatermarkState) {
        if (currentTeamId() > 0) return
        val v = view ?: return
        val tpl = mapEditorTemplate(state.templateId)
        var title = ""
        var remark = ""
        val custom = mutableListOf<Array<String>>()
        for (f in state.fields) {
            if (!f.enabled) continue
            when (f.type) {
                FieldType.PROJECT_NAME, FieldType.CUSTOM -> {
                    if (f.label.isNotBlank() || f.value.isNotBlank()) {
                        custom.add(arrayOf(
                            f.label, f.value,
                            if (f.type == FieldType.PROJECT_NAME) WatermarkView.PA_PROJECT_NAME else "",
                        ))
                    }
                }
                FieldType.NOTE -> {
                    // 编辑器「添加字段」新增的文字字段也是 NOTE 类型：只有模板自带的「备注」行
                    // 映射到老视图的备注，其余按 [标签, 值] 作为自定义字段行显示，避免标签丢失。
                    if (f.label.trim() in setOf("备注", "备注说明")) {
                        remark = f.value
                    } else if (f.label.isNotBlank() || f.value.isNotBlank()) {
                        custom.add(arrayOf(f.label, f.value, ""))
                    }
                }
                else -> Unit
            }
            if (f.isTitle) {
                val t = f.value.ifBlank { f.label }.trim()
                if (t.isNotEmpty()) title = t
            }
        }
        // 位置：后台始终定位，编辑器「位置」开关只决定烧制/预览水印是否显示地点文字
        val showLocation = state.fields.firstOrNull { it.type == FieldType.LOCATION }?.enabled == true
        val showCoords = state.style.showLatLng
        // 导航二维码：开关/位置/样式/扫码坐标全部同步到老水印卡，保证预览与成片同源
        val qrField = state.fields.firstOrNull { it.type == FieldType.NAV_QR }

        // 当前仍是原版预置模板（如默认「工作记录」）时：不拆掉水印卡，
        // 仅同步位置显隐、经纬度显隐和导航二维码，避免进编辑器改开关后退化为经典模板。
        val activePreset = v.preset ?: _activePreset.value
        if (activePreset != null) {
            syncNavQr(qrField)
            PrefsUtil.putBoolean("tmpl_show_coords", showCoords)
            setShowLocation(showLocation)
            return
        }

        syncNavQr(qrField)

        PrefsUtil.putInt("watermark_template", tpl)
        PrefsUtil.remove("watermark_preset_id")
        PrefsUtil.putString("editor_wm_title", title)
        PrefsUtil.putString(WatermarkView.customFieldsKey(tpl), WatermarkView.serializeCustomFields(custom))
        PrefsUtil.putBoolean("tmpl_show_location", showLocation)
        PrefsUtil.putBoolean("tmpl_show_coords", showCoords)
        _activePreset.value = null
        manualAddressOverride = null
        lastRawAddress = null
        if (v.preset != null) PrefsUtil.putBoolean("wm_showloc_" + v.preset.id, showLocation)
        v.setPreset(null)
        v.setTemplate(tpl)
        v.loadStyle(tpl)
        v.setCustomTitle(title)
        v.setCustomFields(custom)
        v.setShowLocation(showLocation)
        v.setShowLatLng(showLocation && showCoords)
        v.setRemark(remark)
        v.persistRemark(tpl)
        v.invalidate()
    }

    /** 把编辑器导航二维码字段同步到老水印卡（扫码链接取实时定位，位置/样式取字段设置） */
    private fun syncNavQr(qr: com.engcamera.data.WatermarkField?) {
        val enabled = qr?.enabled == true
        val pos = qr?.navPosition?.takeIf { it in 0..8 } ?: DEFAULT_NAV_QR_POS
        val style = (qr?.navStyle ?: com.engcamera.data.NavigationQrStyle()).normalized()
        navQrEnabled = enabled
        navQrPos = pos
        navQrStyle = style
        PrefsUtil.putBoolean(PREF_NAV_QR_ENABLED, enabled)
        PrefsUtil.putInt(PREF_NAV_QR_POS, pos)
        PrefsUtil.putInt(PREF_NAV_QR_SIZE, style.sizePercent)
        PrefsUtil.putString(PREF_NAV_QR_CAPTION, style.caption)
        refreshNavQrUrl()
        view?.post { view?.invalidate() }
    }

    /** engCamera 编辑器模板 → 老项目经典模板（经典模板均支持 customFields 行） */
    private fun mapEditorTemplate(id: String): Int {
        val lower = id.lowercase()
        return when {
            "time" in lower || "时间" in id -> WatermarkView.TPL_TIME
            "attendance" in lower || "打卡" in id -> WatermarkView.TPL_ATTENDANCE
            else -> WatermarkView.TPL_CUSTOM
        }
    }

    /** 恢复经典内置模板（不做自动简化时的地址重置） */
    fun applyClassicTemplate(tpl: Int) {
        if (tpl !in 0 until WatermarkView.TPL_NAMES.size) return
        PrefsUtil.putInt("watermark_template", tpl)
        PrefsUtil.remove("watermark_preset_id")
        _activePreset.value = null
        view?.post {
            val v = view ?: return@post
            v.setPreset(null)
            v.setTemplate(tpl)
            v.loadStyle(tpl)
            v.loadRemark(tpl)
            val showLoc = PrefsUtil.getBoolean("tmpl_show_location", true)
            v.setShowLocation(showLoc)
            v.setShowLatLng(showLoc && PrefsUtil.getBoolean("tmpl_show_coords", true))
            val cf = PrefsUtil.getString(WatermarkView.customFieldsKey(tpl), "")
            if (cf.isNotBlank()) v.setCustomFields(WatermarkView.parseCustomFields(cf))
            v.invalidate()
        }
    }

    /** 拉取后台「居中大字水印」透明度/字号配置（对齐 CameraActivity.fetchWmStyle） */
    suspend fun fetchWmStyle() = runCatching {
        val d = ApiClient.get("common/wm_style").getOrThrow().data ?: return@runCatching
        val alpha = d.optInt("alpha", 55)
        val scale = d.optInt("scale", 100)
        if (alpha in 0..100) PrefsUtil.putInt("wm_center_alpha", alpha)
        if (scale in 20..400) PrefsUtil.putInt("wm_center_scale", scale)
        view?.post { view?.invalidate() }
    }

    /**
     * 进入团队拍摄模式：拉取 team/detail 并按后台 template_config 应用水印与字段权限。
     * 1:1 对齐老项目 CameraActivity.loadTeamTemplate。
     */
    suspend fun applyTeamTemplate(teamId: Int) = runCatching {
        if (safetyHeader != null) return@runCatching
        backupPersonalConfig()
        // 断网时回退按账号隔离的 team/detail 快照，保证团队水印/字段/必填项与在线一致
        val cachedCtx = ApiClient.context()
        val d = runCatching { ApiClient.get("team/detail?team_id=$teamId").getOrThrow().data }
            .getOrNull()?.also { com.engcamera.backend.OfflineCache.saveTeamDetail(cachedCtx, teamId, it) }
            ?: com.engcamera.backend.OfflineCache.loadTeamDetail(cachedCtx, teamId)
            ?: error("team/detail 返回空数据")
        val tplStr = d.optString("template_config", "")
        if (tplStr.isBlank()) {
            // 团队未配模板时仍要绑定项目字段，避免水印退化成「时间/地点/防伪」三行
            loadTeamProjectContext(teamId)
            return@runCatching
        }
        val tc = JSONObject(tplStr)
        // 同一团队模板已应用过且当前视图存在时，不做重复异步覆盖（进出工作台/相机页重建时
        // loadLocalSettings 已按持久化参数同步恢复，避免多个 applyTeamTemplate 抢占同一个 View）
        val signature = "$teamId|$tplStr"
        if (view != null && signature == lastTeamTemplateKey) {
            loadTeamProjectContext(teamId)
            return@runCatching
        }
        lastTeamTemplateKey = signature
        var tpl = tc.optInt("template", WatermarkView.TPL_TIME)
        if (tpl !in 0 until WatermarkView.TPL_NAMES.size) tpl = WatermarkView.TPL_TIME
        val showTitle = isConfigOn(tc, "show_title", 0)
        if (showTitle) tpl = WatermarkView.TPL_CUSTOM
        val pos = tc.optInt("watermark_pos", 0)
        val titleText = tc.optString("title_text", "现场拍照")
        var acceptanceTitle = tc.optString("acceptance_title", "现场验收记录")
        if (acceptanceTitle.isBlank()) acceptanceTitle = "现场验收记录"
        val titleBgColor = tc.optInt("title_bg_color", -1)
        val bgColor = tc.optInt("bg_color", -1)
        val showLocation = isConfigOn(tc, "show_location", 1)
        val showCoords = isConfigOn(tc, "show_coords", 1)
        val timeMode = tc.optInt("time_mode", 0)
        val fontScale = tc.optInt("font_scale", 100)
        val bgAlpha = tc.optInt("bg_alpha", 180)
        val bgSize = tc.optInt("bg_size", 100)

        val fields = mutableListOf<Array<String>>()
        val fieldsArr: JSONArray? = tc.optJSONArray("fields")
        if (fieldsArr != null) {
            for (i in 0 until fieldsArr.length()) {
                val row = fieldsArr.optJSONArray(i) ?: continue
                val label = row.optString(0, "")
                val value = row.optString(1, "")
                val bind = row.optString(2, "")
                if (label.isNotEmpty()) fields.add(arrayOf(label, value, bind))
            }
        }
        val oldCf = tc.optJSONArray("custom_fields")
        if (fields.isEmpty() && oldCf != null) {
            for (i in 0 until oldCf.length()) {
                val o = oldCf.optJSONObject(i) ?: continue
                val label = o.optString("label", "")
                val value = o.optString("value", "")
                val bind = o.optString("bind", "")
                if (label.isNotEmpty()) fields.add(arrayOf(label, value, bind))
            }
        }

        val cfJson = WatermarkView.serializeCustomFields(fields)
        teamConstructionTitle = titleText
        teamAcceptanceTitle = acceptanceTitle
        teamShowTitle = showTitle
        saveTeamTitles(teamId)
        val activeTitle = currentSceneTitle().ifBlank {
            PrefsUtil.getString("tmpl_title_text", titleText).ifBlank { titleText }
        }
        // 对齐老项目 CameraActivity.loadTeamTemplate：按当前拍摄类型回填标题
        PrefsUtil.putBoolean("tmpl_show_title", showTitle)
        PrefsUtil.putString("tmpl_title_text", activeTitle)
        PrefsUtil.putInt("tmpl_title_bg_color", titleBgColor)
        PrefsUtil.putInt("tmpl_bg_color", bgColor)
        PrefsUtil.putBoolean("tmpl_show_location", showLocation)
        PrefsUtil.putBoolean("tmpl_show_coords", showCoords)
        PrefsUtil.putInt("tmpl_time_mode", timeMode)
        PrefsUtil.putInt("tmpl_font_scale", fontScale)
        PrefsUtil.putInt("tmpl_bg_alpha", bgAlpha)
        PrefsUtil.putInt("tmpl_bg_size", bgSize)
        PrefsUtil.putInt("set_wm_position", pos)
        PrefsUtil.putString(WatermarkView.customFieldsKey(WatermarkView.TPL_CUSTOM), cfJson)
        PrefsUtil.putInt("watermark_template", tpl)
        PrefsUtil.remove("watermark_preset_id")
        _activePreset.value = null
        // 切换团队模板后恢复自动定位，避免沿用上个团队手动改过的地址
        manualAddressOverride = null
        lastRawAddress = null

        view?.post {
            val v = view ?: return@post
            v.setPreset(null)
            v.setTemplate(tpl)
            v.setPosition(pos)
            v.setCustomTitle(if (showTitle) activeTitle else "")
            v.setCustomFields(fields)
            v.setFontScale(fontScale / 100f)
            v.setBgAlpha(bgAlpha)
            v.setBgSizeScale(bgSize / 100f)
            v.setBgColor(bgColor)
            v.setTitleBgColor(titleBgColor)
            v.setTimeMode(timeMode)
            v.setShowLocation(showLocation)
            v.setShowLatLng(showCoords)
            // 持久化团队模板样式，返回相机页重建 WatermarkView 时 loadStyle 可立即还原
            v.persistStyle(tpl)
            v.invalidate()
        }
        // 对齐老项目 CameraActivity.loadTeamTemplate 末尾的 applyProjectBinding()
        loadTeamProjectContext(teamId)
    }

    /** 当前团队项目 ID（上传时写入 project_id，与老项目一致） */
    private var currentProjectId: Int = 0
    fun currentProjectId(): Int = currentProjectId

    /**
     * 拉取后台项目字段库 + 团队项目列表，补齐并绑定水印字段（1:1 对齐老项目 applyProjectBinding）。
     * 老项目团队模板的 fields 常为空，项目字段由这里从 project_field/list + project/list 自动生成：
     * 项目名称 / 建设单位 / 监理单位 / 施工单位 / 监理责任人 / 施工站点/段落 / 备注…
     */
    suspend fun loadTeamProjectContext(teamId: Int) = runCatching {
        if (teamId <= 0) return@runCatching
        val offlineCtx = ApiClient.context()
        // 1. 项目字段库（决定排序与项目属性名）
        val fieldArr = runCatching {
            ApiClient.get("project_field/list").getOrThrow().dataArray
        }.getOrNull()
        val effectiveFields = if (fieldArr != null && fieldArr.length() > 0) {
            PrefsUtil.putString("project_field_template", fieldArr.toString())
            com.engcamera.backend.OfflineCache.saveArray(offlineCtx, "project_field/list", fieldArr)
            fieldArr
        } else {
            com.engcamera.backend.OfflineCache.loadArray(offlineCtx, "project_field/list")
                ?: runCatching { JSONArray(PrefsUtil.getString("project_field_template", "[]")) }
                    .getOrDefault(JSONArray())
        }
        val fieldIdToName = mutableMapOf<Int, String>()
        val nameToRequired = mutableMapOf<String, Boolean>()
        val libraryOrder = mutableListOf<String>()
        for (i in 0 until effectiveFields.length()) {
            val o = effectiveFields.optJSONObject(i) ?: continue
            val name = o.optString("name", "").trim()
            val fid = o.optInt("id", 0)
            if (name.isNotEmpty()) {
                libraryOrder.add(name)
                if (fid > 0) fieldIdToName[fid] = name
                nameToRequired[name] = o.optInt("required", 0) == 1
            }
        }

        // 2. 团队项目列表（含档案属性 attrs），弱网时回退缓存
        val projArr = runCatching {
            ApiClient.get("project/list?team_id=$teamId").getOrThrow().dataArray
        }.getOrNull()
        val effectiveProjects = if (projArr != null && projArr.length() > 0) {
            PrefsUtil.putString("proj_list_$teamId", projArr.toString())
            com.engcamera.backend.OfflineCache.saveArray(offlineCtx, "project/list/$teamId", projArr)
            projArr
        } else {
            com.engcamera.backend.OfflineCache.loadArray(offlineCtx, "project/list/$teamId")
                ?: runCatching { JSONArray(PrefsUtil.getString("proj_list_$teamId", "[]")) }
                    .getOrDefault(JSONArray())
        }
        var proj: JSONObject? = null
        val lastId = PrefsUtil.getInt("proj_last_id_$teamId", 0)
        for (i in 0 until effectiveProjects.length()) {
            val o = effectiveProjects.optJSONObject(i) ?: continue
            if (o.optInt("id", 0) == lastId) { proj = o; break }
        }
        if (proj == null) {
            // 优先 allow_upload=1 的项目，否则第一项（对齐 ensureValidProjectSelection）
            for (i in 0 until effectiveProjects.length()) {
                val o = effectiveProjects.optJSONObject(i) ?: continue
                if (o.optInt("allow_upload", 0) == 1) { proj = o; break }
            }
            if (proj == null && effectiveProjects.length() > 0) {
                proj = effectiveProjects.optJSONObject(0)
            }
        }
        currentProjectId = proj?.optInt("id", 0) ?: 0
        val projectName = proj?.optString("name", "").orEmpty()
        if (currentProjectId > 0) {
            PrefsUtil.putInt("proj_last_id_$teamId", currentProjectId)
            PrefsUtil.putString("proj_last_name_$teamId", projectName)
        }

        // 3. 当前项目启用字段名
        val enabledNames = mutableListOf<String>()
        if (proj != null) {
            val fids = proj.optJSONArray("field_ids")
            if (fids != null) {
                for (i in 0 until fids.length()) {
                    fieldIdToName[fids.optInt(i, 0)]?.let { if (it.isNotBlank()) enabledNames.add(it) }
                }
            }
            if (enabledNames.isEmpty()) {
                proj.optJSONObject("attrs")?.keys()?.forEach { enabledNames.add(it) }
            }
        }
        if (enabledNames.isEmpty()) enabledNames.addAll(libraryOrder)
        WatermarkView.setProjectFieldNames(enabledNames)

        // 3.1 必填项集合：仅「已选中项目 + 项目启用字段 + 字段库 required=1」时生效
        // （与老项目 CameraActivity.applyProjectBinding 完全一致；个人/未选项目不拦截）
        val requiredNames = if (proj != null) {
            enabledNames.filter { nameToRequired[it] == true }.toSet()
        } else emptySet()
        val attrs = proj?.optJSONObject("attrs")
        val attrMap = mutableMapOf<String, String>()
        attrs?.keys()?.forEach { k -> attrMap[k] = attrs.optString(k, "") }
        val projectList = mutableListOf<JSONObject>()
        for (i in 0 until effectiveProjects.length()) {
            effectiveProjects.optJSONObject(i)?.let { projectList.add(it) }
        }
        _projectContext.value = ProjectContext(
            teamId = teamId,
            projectId = currentProjectId,
            projectName = projectName,
            projects = projectList,
            requiredFields = requiredNames,
            attrs = attrMap,
        )
        val savedVals = loadTeamFieldValues(teamId, currentProjectId)

        // 4. 补齐占位行、按字段库排序、回填项目档案值
        view?.post {
            val v = view ?: return@post
            val fields = v.customFields.map {
                arrayOf(it.getOrElse(0) { "" }, it.getOrElse(1) { "" }, it.getOrElse(2) { "" })
            }.toMutableList()
            val attrs = proj?.optJSONObject("attrs")
            if (proj != null || enabledNames.isNotEmpty()) {
                for (fieldName in enabledNames) {
                    if (fieldName.isEmpty()) continue
                    if (fields.none { it[0] == fieldName }) {
                        fields.add(arrayOf(fieldName, attrs?.optString(fieldName, "") ?: "", fieldName))
                    }
                }
            }
            if (proj != null && fields.none { it[0] == "项目名称" }) {
                val pn = proj.optString("name", "")
                if (pn.isNotBlank()) fields.add(0, arrayOf("项目名称", pn, WatermarkView.PA_PROJECT_NAME))
            }
            if (libraryOrder.isNotEmpty()) {
                val projName = fields.filter { it[0] == "项目名称" }
                val inLib = fields.filter { it[0] != "项目名称" && it[0] in libraryOrder }
                val outLib = fields.filter { it[0] != "项目名称" && it[0] !in libraryOrder }
                val ordered = mutableListOf<Array<String>>()
                ordered.addAll(projName)
                for (ln in libraryOrder) {
                    inLib.firstOrNull { it[0] == ln }?.let { ordered.add(it) }
                }
                ordered.addAll(outLib)
                fields.clear()
                fields.addAll(ordered)
            }
            if (proj != null) {
                for (i in fields.indices) {
                    val f = fields[i]
                    val attrKey = WatermarkView.matchProjectAttr(f[0], f.getOrNull(2)) ?: continue
                    val bound = WatermarkView.getProjectAttrValue(proj, attrKey)
                    if (f[1] != bound) fields[i] = arrayOf(f[0], bound, f.getOrNull(2) ?: "")
                }
                v.applyProjectValuesToPreset(proj)
            }
            // 成员现场填写的值按 团队+项目 维度回填（对齐老项目 loadTeamFieldValues）：
            // 项目档案已带出的值以档案为准；档案为空（如「施工站点/段落」）则保留成员填过的值。
            if (savedVals.isNotEmpty()) {
                for (i in fields.indices) {
                    val f = fields[i]
                    val sv = savedVals[f[0]] ?: continue
                    val boundKey = if (proj != null) WatermarkView.matchProjectAttr(f[0], f.getOrNull(2)) else null
                    val boundVal = if (proj != null && boundKey != null) {
                        WatermarkView.getProjectAttrValue(proj, boundKey)
                    } else ""
                    if (boundVal.isEmpty() && f[1] != sv) {
                        fields[i] = arrayOf(f[0], sv, f.getOrNull(2) ?: "")
                    }
                }
            }
            v.setCustomFields(fields)
            PrefsUtil.putString(
                WatermarkView.customFieldsKey(v.template),
                WatermarkView.serializeCustomFields(fields),
            )
            v.invalidate()
        }
    }

    /** 成员填写的字段值按 团队+项目 维度持久化（与老项目 TFV_PREFIX 同键） */
    private fun loadTeamFieldValues(teamId: Int, projectId: Int): Map<String, String> {
        val map = mutableMapOf<String, String>()
        runCatching {
            val o = JSONObject(PrefsUtil.getString("tfv_${teamId}_${projectId}", "{}"))
            o.keys().forEach { k -> map[k] = o.optString(k, "") }
        }
        return map
    }

    private fun saveTeamFieldValues(teamId: Int, projectId: Int, fields: List<Array<String>>) {
        runCatching {
            val o = JSONObject()
            for (f in fields) {
                if (f[0].isNotBlank()) o.put(f[0], f.getOrElse(1) { "" })
            }
            PrefsUtil.putString("tfv_${teamId}_${projectId}", o.toString())
        }
    }

    /** 切换当前团队项目：写记忆 ID 并重新绑定项目档案与必填项（对齐老项目 showProjectPicker） */
    suspend fun selectProject(teamId: Int, projectId: Int) {
        if (teamId <= 0) return
        PrefsUtil.putInt("proj_last_id_$teamId", projectId)
        _projectContext.value.projects.firstOrNull { it.optInt("id") == projectId }
            ?.let { PrefsUtil.putString("proj_last_name_$teamId", it.optString("name", "")) }
        loadTeamProjectContext(teamId)
    }

    /** 按当前项目 + 关键字拉取「施工站点/段落」候选（共享后台安全交底字典） */
    suspend fun siteOptions(keyword: String = ""): List<String> = runCatching {
        val proj = _projectContext.value.projectName
        if (proj.isBlank()) return@runCatching emptyList()
        val q = StringBuilder("watermark/site_options?project=")
        q.append(java.net.URLEncoder.encode(proj, "UTF-8"))
        if (keyword.isNotBlank()) {
            q.append("&keyword=").append(java.net.URLEncoder.encode(keyword, "UTF-8"))
        }
        val offlineCtx = ApiClient.context()
        val cacheKey = "site:$proj"
        val resp = runCatching { ApiClient.get(q.toString()).getOrThrow() }.getOrNull()
        val arr = resp?.dataArray ?: resp?.data?.optJSONArray("data")
        val out = mutableListOf<String>()
        if (arr != null) {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i)
                // 后台站点字典返回 [{id, value, sort}]；先取 value，兼容纯字符串数组
                val s = o?.optString("value", "").orEmpty()
                    .ifBlank { if (o == null) arr.optString(i, "") else "" }
                if (s.isNotBlank() && s !in out) out.add(s)
            }
            com.engcamera.backend.OfflineCache.saveDict(offlineCtx, cacheKey, out)
        } else {
            for (s in com.engcamera.backend.OfflineCache.loadDict(offlineCtx, cacheKey)) {
                if (s.isNotBlank() && s !in out &&
                    (keyword.isBlank() || s.contains(keyword, ignoreCase = true))
                ) out.add(s)
            }
        }
        out
    }.getOrDefault(emptyList())

    /**
     * 后台字段统一候选取值（对齐老项目 AutoComplete 可搜索补全）：
     * - 站点/段落 → watermark/site_options?project=<当前项目>&keyword=
     * - 项目名称 / 施工单位 / 施工类别 → safety/options?field_key=...&keyword=
     * - 建设单位 / 监理单位 / 监理责任人等项目档案字段 → 团队项目档案同名属性去重
     * 候选仅作补全建议，用户始终可以自定义输入任意内容。
     */
    suspend fun fieldOptions(
        label: String,
        keyword: String = "",
        projectName: String = "",
    ): List<String> {
        val out = LinkedHashSet<String>()
        val kw = keyword.trim()
        fun addCandidate(v: String?) {
            val s = v?.trim().orEmpty()
            if (s.isNotEmpty() && (kw.isEmpty() || s.contains(kw, ignoreCase = true))) out.add(s)
        }
        val ctx = _projectContext.value
        val proj = projectName.ifBlank { ctx.projectName }

        val offlineCtx = ApiClient.context()
        if (label.contains("站点") || label.contains("段落")) {
            val cacheKey = "site:$proj"
            runCatching {
                val q = StringBuilder("watermark/site_options?project=")
                q.append(java.net.URLEncoder.encode(proj, "UTF-8"))
                if (kw.isNotEmpty()) q.append("&keyword=").append(java.net.URLEncoder.encode(kw, "UTF-8"))
                val resp = runCatching { ApiClient.get(q.toString()).getOrThrow() }.getOrNull()
                val arr = resp?.dataArray ?: resp?.data?.optJSONArray("data")
                if (arr != null) {
                    val values = mutableListOf<String>()
                    for (i in 0 until arr.length()) {
                        val o = arr.optJSONObject(i)
                        val s = o?.optString("value", "").orEmpty()
                            .ifBlank { if (o == null) arr.optString(i, "") else "" }
                        addCandidate(s)
                        if (s.isNotBlank() && s !in values) values.add(s)
                    }
                    com.engcamera.backend.OfflineCache.saveDict(offlineCtx, cacheKey, values)
                } else {
                    com.engcamera.backend.OfflineCache.loadDict(offlineCtx, cacheKey).forEach(::addCandidate)
                }
            }
        } else {
            val dictKey = when {
                label == "项目名称" || label.contains("施工项目") -> "project"
                label.contains("施工单位") -> "unit"
                label.contains("施工类别") -> "category"
                else -> ""
            }
            if (dictKey.isNotEmpty()) {
                runCatching {
                    val q = StringBuilder("safety/options?field_key=$dictKey")
                    if (kw.isNotEmpty()) q.append("&keyword=").append(java.net.URLEncoder.encode(kw, "UTF-8"))
                    val cacheKey = "safety:$dictKey"
                    val resp = runCatching { ApiClient.get(q.toString()).getOrThrow() }.getOrNull()
                    val arr = resp?.dataArray ?: resp?.data?.optJSONArray("data")
                    if (arr != null) {
                        val values = mutableListOf<String>()
                        for (i in 0 until arr.length()) {
                            val s = arr.optJSONObject(i)?.optString("value", "").orEmpty()
                            addCandidate(s)
                            if (s.isNotBlank() && s !in values) values.add(s)
                        }
                        com.engcamera.backend.OfflineCache.saveDict(offlineCtx, cacheKey, values)
                    } else {
                        com.engcamera.backend.OfflineCache.loadDict(offlineCtx, cacheKey).forEach(::addCandidate)
                    }
                }
            }
        }

        // 团队项目档案（全部项目的名称或同名属性）作为补充与离线兜底
        val attrKey = if (label == "项目名称") "name" else label
        ctx.projects.forEach { p ->
            if (attrKey == "name") {
                addCandidate(p.optString("name", ""))
            } else {
                val attrs = p.optJSONObject("attrs")
                addCandidate(attrs?.optString(attrKey, ""))
                if (attrs == null) addCandidate(p.optString(attrKey, ""))
            }
        }
        val currentAttr = if (attrKey == "name") ctx.projectName else ctx.attrs[label].orEmpty()
        if (currentAttr.isNotBlank() && currentAttr !in out &&
            (kw.isEmpty() || currentAttr.contains(kw, ignoreCase = true))
        ) {
            return listOf(currentAttr) + out
        }
        return out.toList()
    }

    private fun isConfigOn(cfg: JSONObject, key: String, defaultVal: Int): Boolean {
        val v = cfg.opt(key) ?: return defaultVal == 1
        return when (v) {
            is Boolean -> v
            else -> "1" == v.toString()
        }
    }

    /**
     * 拍照前生成防伪码并烧录老项目水印（必须在主线程执行 View 绘制）。
     * 防伪码统一绘到右下角「工程水印 / 相机 真实可验」下方，与取景预览完全一致，
     * 卡片内不再出现重复防伪行。
     */
    suspend fun capture(
        photo: Bitmap,
        cornerState: WatermarkState? = null,
    ): Pair<Bitmap, AntiFakeCode.Ticket?> = withContext(Dispatchers.Main) {
        AntiFakeCode.setVerifyBaseUrl(ApiClient.getBaseUrl())
        val v = view
        if (v == null) {
            photo to null
        } else {
            runCatching {
                v.setShowAntiFakeInCard(false)
                v.setWatermarkRotation(0)
                v.setCaptureSize(photo.width, photo.height)
                v.prepareCapture()
                val ticket = v.getAntiFakeTicket()
                val out = v.applyTo(photo)
                v.clearCapture()
                // 右下角角标 + 防伪码（与取景页 WatermarkOverlay 的 cornerMarks 同源）
                if (cornerState != null) {
                    val marks = cornerState.copy(
                        marksEnabled = true, antiFake = true,
                        fields = emptyList(), photoFooter = false,
                    )
                    WatermarkRenderer.drawFrameMarks(
                        Canvas(out), out.width, out.height, marks,
                        ticket?.code ?: currentAntiFakeCode(), null,
                    )
                }
                out to ticket
            }.getOrElse {
                v.clearCapture()
                photo.copy(Bitmap.Config.ARGB_8888, true) to null
            }
        }
    }

    /** 拍照保存成功后把防伪票据上报后台 /api/v1/antifake/report */
    suspend fun reportAntiFake(ticket: AntiFakeCode.Ticket?, address: String): Result<Unit> = runCatching {
        if (ticket == null || ticket.code.isBlank()) return@runCatching
        val body = JSONObject().apply {
            put("code", ticket.code)
            put("time", ticket.timeMs)
            put("geo", ticket.geo)
            put("dev", ticket.dev)
            put("nonce", ticket.nonce)
            put("address", address)
        }
        ApiClient.post("antifake/report", body).getOrThrow()
        Unit
    }

    // ---------- 水印外观（对齐老项目 WatermarkStyleActivity） ----------

    /** 当前模板的后台/出厂默认样式，作为外观页的「重置」基准 */
    private fun configureStyleDefaults(v: WatermarkView, tpl: Int) {
        var fs = WatermarkView.DEFAULT_FONT_SCALE
        var a = WatermarkView.DEFAULT_BG_ALPHA
        var bs = WatermarkView.DEFAULT_BG_SIZE
        var c = -1
        var tc = -1
        if (tpl == WatermarkView.TPL_CUSTOM) {
            fs = PrefsUtil.getInt("tmpl_font_scale", 100) / 100f
            a = PrefsUtil.getInt("tmpl_bg_alpha", 180)
            bs = PrefsUtil.getInt("tmpl_bg_size", 100) / 100f
            c = PrefsUtil.getInt("tmpl_bg_color", -1)
            tc = PrefsUtil.getInt("tmpl_title_bg_color", -1)
        } else if (tpl == WatermarkView.TPL_SAFETY) {
            fs = WatermarkView.SAFETY_FONT_SCALE
            a = WatermarkView.SAFETY_BG_ALPHA
            bs = WatermarkView.SAFETY_BG_SIZE
        } else if (WatermarkView.isPresetTemplate(tpl)) {
            fs = 1.0f
            bs = 1.0f
        }
        v.setDefaultStyle(fs, a, bs, c, tc)
        v.loadStyle(tpl)
    }

    fun currentStyle(): StyleState {
        val v = view
        val tpl = v?.template ?: PrefsUtil.getInt("watermark_template", WatermarkView.TPL_TIME)
        return StyleState(
            template = tpl,
            templateName = _activePreset.value?.name
                ?: WatermarkView.TPL_NAMES.getOrNull(tpl).orEmpty(),
            fontScale = v?.fontScale ?: WatermarkView.DEFAULT_FONT_SCALE,
            bgAlpha = v?.bgAlpha ?: WatermarkView.DEFAULT_BG_ALPHA,
            bgSizeScale = v?.bgSizeScale ?: WatermarkView.DEFAULT_BG_SIZE,
            bgColor = v?.bgColor ?: -1,
            titleBgColor = v?.titleBgColor ?: -1,
            timeMode = PrefsUtil.getInt(WatermarkView.PREF_TIME_MODE, 0),
            overridden = v?.isStyleOverridden == true,
        )
    }

    /** 调整外观并持久化到当前模板（个人偏好，不改团队字段结构） */
    fun applyStyle(
        fontScale: Float,
        bgAlpha: Int,
        bgSizeScale: Float,
        bgColor: Int,
        titleBgColor: Int,
        timeMode: Int,
    ) {
        val v = view ?: return
        val tpl = v.template
        v.setFontScale(fontScale)
        v.setBgAlpha(bgAlpha)
        v.setBgSizeScale(bgSizeScale)
        v.setBgColor(bgColor)
        v.setTitleBgColor(titleBgColor)
        v.setTimeMode(timeMode)
        v.persistStyle(tpl)
        v.invalidate()
    }

    fun resetStyle() {
        val v = view ?: return
        configureStyleDefaults(v, v.template)
        v.resetStyle(v.template)
        v.invalidate()
    }

    /**
     * 渲染当前模板/预设 + 当前外观参数的实时预览位图。
     * 用独立 WatermarkView 绘制，绝不改动主取景视图状态。
     */
    fun stylePreview(widthPx: Int, heightPx: Int): Bitmap? = runCatching {
        val ctx = com.sy.camera.CameraApp.getContext() ?: return@runCatching null
        val src = view
        val tpl = src?.template ?: PrefsUtil.getInt("watermark_template", WatermarkView.TPL_TIME)
        val preset = src?.preset ?: _activePreset.value
        val st = currentStyle()
        val v = WatermarkView(ctx)
        v.setNavQrDrawer(navQrDrawer)
        v.setPreset(preset)
        v.setTemplate(tpl)
        configureStyleDefaults(v, tpl)
        v.setFontScale(st.fontScale)
        v.setBgAlpha(st.bgAlpha)
        v.setBgSizeScale(st.bgSizeScale)
        v.setBgColor(st.bgColor)
        v.setTitleBgColor(st.titleBgColor)
        v.setTimeMode(st.timeMode)
        // 同步经典模板的标题/自定义字段/备注/位置/开关，保证编辑器预览与相机取景、成片一致
        v.setShowAntiFakeInCard(false)
        v.setPosition(PrefsUtil.getInt("set_wm_position", 0))
        if (preset == null) {
            v.setCustomTitle(src?.customTitle.orEmpty())
            v.setCustomFields(
                src?.customFields?.map { row ->
                    arrayOf(
                        row.getOrElse(0) { "" }, row.getOrElse(1) { "" }, row.getOrElse(2) { "" },
                    )
                } ?: emptyList(),
            )
            v.setRemark(src?.remark.orEmpty())
        }
        val showLoc = PrefsUtil.getBoolean("tmpl_show_location", true)
        v.setShowLocation(showLoc)
        v.setShowLatLng(showLoc && PrefsUtil.getBoolean("tmpl_show_coords", true))
        v.setAddress(currentAddress().takeIf { it.isNotBlank() } ?: "雷山·州人民医院")
        v.setWeather(currentWeather().takeIf { it.isNotBlank() } ?: "阴 16.6℃")
        // 一律按完整画面渲染（含预置模板与导航二维码），与相机取景/成片真正同源
        val w = widthPx.coerceAtLeast(1)
        val h = heightPx.coerceAtLeast(1)
        val bg = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        bg.eraseColor(Color.parseColor("#8B92A2"))
        val out = v.applyTo(bg)
        bg.recycle()
        out
    }.getOrNull()

    fun buildWaterInfoText(): String = view?.buildWaterInfoText().orEmpty()
    fun currentAddress(): String = view?.address.orEmpty()
    fun currentWeather(): String = view?.weather.orEmpty()

    // ==================== 原版命名模板（TemplateActivity / TemplateStore） ====================

    /** 命名模板编辑草稿；字段顺序与老项目 TemplateStore 的 fields 一致 */
    data class NamedDraft(
        val title: String = "现场拍照",
        val showTitle: Boolean = true,
        val showLocation: Boolean = true,
        val showCoords: Boolean = true,
        val timeMode: Int = 0,
        val fontScale: Float = 1.0f,
        val bgAlpha: Int = 180,
        val bgSizeScale: Float = 1.0f,
        val bgColor: Int = -1,
        val titleBgColor: Int = -1,
        val customFields: List<Array<String>> = emptyList(),
    ) {
        companion object {
            val INTERNAL_KEYS = setOf(
                "show_title", "show_location", "show_coords", "time_mode",
                "font_scale", "bg_alpha", "bg_size", "bg_color", "title_bg_color",
                "title_text",
            )

            /** 从 TemplateStore / 后台 template_config 的 fields 还原草稿 */
            fun fromFields(fields: List<Array<String>>, fallbackColor: Int = -1, fallbackTitleColor: Int = -1): NamedDraft {
                var title = "现场拍照"
                var showTitle = true
                var showLocation = true
                var showCoords = true
                var timeMode = 0
                var font = 100
                var alpha = 180
                var size = 100
                var bg = fallbackColor
                var titleBg = fallbackTitleColor
                val custom = mutableListOf<Array<String>>()
                for (f in fields) {
                    val k = f.getOrElse(0) { "" }
                    val v = f.getOrElse(1) { "" }
                    when (k) {
                        "title_text" -> title = v
                        "show_title" -> showTitle = v != "0"
                        "show_location" -> showLocation = v != "0"
                        "show_coords" -> showCoords = v == "1"
                        "time_mode" -> timeMode = v.toIntOrNull()?.coerceIn(0, 2) ?: 0
                        "font_scale" -> font = v.toIntOrNull() ?: 100
                        "bg_alpha" -> alpha = v.toIntOrNull() ?: 180
                        "bg_size" -> size = v.toIntOrNull() ?: 100
                        "bg_color" -> bg = v.toIntOrNull()?.takeIf { it >= 0 } ?: -1
                        "title_bg_color" -> titleBg = v.toIntOrNull()?.takeIf { it >= 0 } ?: -1
                        else -> if (k.isNotBlank()) custom.add(arrayOf(k, v, f.getOrElse(2) { "" }))
                    }
                }
                return NamedDraft(
                    title = title, showTitle = showTitle, showLocation = showLocation,
                    showCoords = showCoords, timeMode = timeMode,
                    fontScale = (font / 100f).coerceIn(0.5f, 3f),
                    bgAlpha = alpha.coerceIn(0, 255),
                    bgSizeScale = (size / 100f).coerceIn(0.5f, 3f),
                    bgColor = bg, titleBgColor = titleBg, customFields = custom,
                )
            }
        }

        /** 序列化为命名模板存储格式（含内部开关/样式与自定义字段） */
        fun toFields(): List<Array<String>> = buildList {
            add(arrayOf("show_title", if (showTitle) "1" else "0"))
            add(arrayOf("show_location", if (showLocation) "1" else "0"))
            add(arrayOf("show_coords", if (showCoords) "1" else "0"))
            add(arrayOf("time_mode", timeMode.toString()))
            add(arrayOf("font_scale", (fontScale * 100f).roundToInt().toString()))
            add(arrayOf("bg_alpha", bgAlpha.toString()))
            add(arrayOf("bg_size", (bgSizeScale * 100f).roundToInt().toString()))
            add(arrayOf("bg_color", bgColor.toString()))
            add(arrayOf("title_bg_color", titleBgColor.toString()))
            add(arrayOf("title_text", title.trim()))
            addAll(customFields.filter { it.firstOrNull().orEmpty().isNotBlank() })
        }

        /** 序列化为后台 template_config（与老项目 TemplateActivity.buildConfigJson 一致） */
        fun toConfigJson(): String = JSONObject().apply {
            put("show_title", if (showTitle) "1" else "0")
            put("show_location", if (showLocation) "1" else "0")
            put("show_coords", if (showCoords) "1" else "0")
            put("time_mode", timeMode.toString())
            put("font_scale", (fontScale * 100f).roundToInt().toString())
            put("bg_alpha", bgAlpha.toString())
            put("bg_size", (bgSizeScale * 100f).roundToInt().toString())
            put("bg_color", bgColor.toString())
            put("title_bg_color", titleBgColor.toString())
            put("title_text", title.trim())
            put("fields", JSONArray().apply {
                customFields.filter { it.firstOrNull().orEmpty().isNotBlank() }.forEach { f ->
                    put(JSONArray().apply {
                        put(f.getOrElse(0) { "" })
                        put(f.getOrElse(1) { "" })
                        put(f.getOrElse(2) { "" })
                    })
                }
            })
        }.toString()
    }

    /** 把命名模板的全局 tmpl_* / 样式 / 自定义字段应用到相机水印（对齐老项目 applyNamedTemplate） */
    fun applyNamedDraft(d: NamedDraft) {
        PrefsUtil.putInt("watermark_template", WatermarkView.TPL_CUSTOM)
        PrefsUtil.putString("custom_template_title", d.title.trim())
        PrefsUtil.putString("editor_wm_title", d.title.trim())
        PrefsUtil.remove("watermark_preset_id")
        PrefsUtil.putBoolean("tmpl_show_title", d.showTitle)
        PrefsUtil.putBoolean("tmpl_show_location", d.showLocation)
        PrefsUtil.putBoolean("tmpl_show_coords", d.showCoords)
        PrefsUtil.putInt("tmpl_time_mode", d.timeMode)
        PrefsUtil.putInt("tmpl_font_scale", (d.fontScale * 100f).roundToInt())
        PrefsUtil.putInt("tmpl_bg_alpha", d.bgAlpha)
        PrefsUtil.putInt("tmpl_bg_size", (d.bgSizeScale * 100f).roundToInt())
        PrefsUtil.putInt("tmpl_bg_color", d.bgColor)
        PrefsUtil.putInt("tmpl_title_bg_color", d.titleBgColor)
        val custom = d.customFields.filter { it.firstOrNull().orEmpty().isNotBlank() }
        PrefsUtil.putString(
            WatermarkView.customFieldsKey(WatermarkView.TPL_CUSTOM),
            WatermarkView.serializeCustomFields(custom),
        )
        _activePreset.value = null
        manualAddressOverride = null
        lastRawAddress = null
        val v = view ?: return
        // 清掉 TPL_CUSTOM 的个人覆盖槽位，让 loadStyle 回落到命名模板自身颜色
        v.resetStyle(WatermarkView.TPL_CUSTOM)
        v.setPreset(null)
        v.setTemplate(WatermarkView.TPL_CUSTOM)
        configureStyleDefaults(v, WatermarkView.TPL_CUSTOM)
        v.setFontScale(d.fontScale)
        v.setBgAlpha(d.bgAlpha)
        v.setBgSizeScale(d.bgSizeScale)
        v.setBgColor(d.bgColor)
        v.setTitleBgColor(d.titleBgColor)
        v.setTimeMode(d.timeMode)
        v.setCustomTitle(if (d.showTitle) d.title.trim() else "")
        v.setCustomFields(custom)
        v.setShowLocation(d.showLocation)
        v.setShowLatLng(d.showCoords)
        v.setRemark("")
        v.persistRemark(WatermarkView.TPL_CUSTOM)
        v.setShowAntiFakeInCard(false)
        v.invalidate()
    }

    /** 渲染命名模板草稿的实时预览（独立 WatermarkView，与相机取景/成片同源，不改主视图） */
    fun namedDraftPreview(d: NamedDraft, widthPx: Int, heightPx: Int): Bitmap? = runCatching {
        val ctx = com.sy.camera.CameraApp.getContext() ?: return@runCatching null
        val keys = arrayOf(
            "tmpl_show_title", "tmpl_show_location", "tmpl_show_coords", "tmpl_time_mode",
            "tmpl_bg_color", "tmpl_title_bg_color",
        )
        // 按原始类型快照（Boolean/Int 混存，getString 会 ClassCastException）
        val prefs = ctx.getSharedPreferences("camera_prefs", android.content.Context.MODE_PRIVATE)
        val all = prefs.all
        val saved = keys.associateWith { all[it] }
        try {
            PrefsUtil.putBoolean("tmpl_show_title", d.showTitle)
            PrefsUtil.putBoolean("tmpl_show_location", d.showLocation)
            PrefsUtil.putBoolean("tmpl_show_coords", d.showCoords)
            PrefsUtil.putInt("tmpl_time_mode", d.timeMode)
            PrefsUtil.putInt("tmpl_bg_color", d.bgColor)
            PrefsUtil.putInt("tmpl_title_bg_color", d.titleBgColor)
            val v = WatermarkView(ctx)
            v.setPreset(null)
            v.setTemplate(WatermarkView.TPL_CUSTOM)
            v.setShowAntiFakeInCard(false)
            v.setPosition(PrefsUtil.getInt("set_wm_position", 0))
            configureStyleDefaults(v, WatermarkView.TPL_CUSTOM)
            v.setFontScale(d.fontScale)
            v.setBgAlpha(d.bgAlpha)
            v.setBgSizeScale(d.bgSizeScale)
            v.setBgColor(d.bgColor)
            v.setTitleBgColor(d.titleBgColor)
            v.setTimeMode(d.timeMode)
            v.setCustomTitle(if (d.showTitle) d.title.trim() else "")
            v.setCustomFields(d.customFields.filter { it.firstOrNull().orEmpty().isNotBlank() })
            v.setShowLocation(d.showLocation)
            v.setShowLatLng(d.showCoords)
            v.setRemark("")
            v.setAddress(currentAddress().takeIf { it.isNotBlank() } ?: "雷山·州人民医院")
            v.setWeather(currentWeather().takeIf { it.isNotBlank() } ?: "阴 16.6℃")
            val w = widthPx.coerceAtLeast(1)
            val h = heightPx.coerceAtLeast(1)
            // 居中展示真实水印卡片（与 renderClassicCard 相同绘制源），避免小卡片缩在角落
            val card = v.renderClassicCard(w)
            val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val cv = android.graphics.Canvas(out)
            cv.drawColor(Color.parseColor("#8B92A2"))
            val pad = (w * 0.04f).toInt()
            val scale = minOf(
                (w - pad * 2).toFloat() / card.width.coerceAtLeast(1),
                (h - pad * 2).toFloat() / card.height.coerceAtLeast(1),
                1.0f,
            )
            val dw = (card.width * scale).toInt().coerceAtLeast(1)
            val dh = (card.height * scale).toInt().coerceAtLeast(1)
            val left = (w - dw) / 2f
            val top = (h - dh) / 2f
            cv.drawBitmap(
                card, null,
                android.graphics.RectF(left, top, left + dw, top + dh),
                android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG or android.graphics.Paint.FILTER_BITMAP_FLAG),
            )
            card.recycle()
            out
        } finally {
            val ed = prefs.edit()
            for (k in keys) {
                when (val v = saved[k]) {
                    is Boolean -> ed.putBoolean(k, v)
                    is Int -> ed.putInt(k, v)
                    is String -> ed.putString(k, v)
                    else -> ed.remove(k)
                }
            }
            ed.apply()
        }
    }.onFailure {
        android.util.Log.e("LegacyWatermarkBridge", "namedDraftPreview failed", it)
    }.getOrNull()
}
