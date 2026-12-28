package com.engcamera.workspace

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.engcamera.backend.ApiClient
import com.engcamera.backend.ApiResponse
import com.engcamera.backend.AppVersionInfo
import com.engcamera.backend.BackendRepository
import com.engcamera.backend.CloudTemplate
import com.engcamera.backend.DashboardInfo
import com.engcamera.backend.LegacyPrefs
import com.engcamera.backend.MediaItem
import com.engcamera.backend.OptionItem
import com.engcamera.backend.SafetyDetail
import com.engcamera.backend.SafetyRecord
import com.engcamera.backend.SessionEvent
import com.engcamera.backend.SuperUser
import com.engcamera.backend.TeamInfo
import com.engcamera.backend.TeamMember
import com.engcamera.backend.Updater
import com.engcamera.backend.UploadQueue
import com.engcamera.backend.UploadTask
import com.engcamera.backend.UserInfo
import com.engcamera.update.UpdateInfo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.json.JSONObject

/** 工作台一次可感知的界面状态 */
data class WorkspaceState(
    val loggedIn: Boolean = false,
    val user: UserInfo? = null,
    val serverUrl: String = ApiClient.BUILTIN_BASE_URLS[0],
    val busy: Boolean = false,
    val message: String = "",
    val teams: List<TeamInfo> = emptyList(),
    val currentTeamId: Int = 0,
    val members: List<TeamMember> = emptyList(),
    val media: List<MediaItem> = emptyList(),
    val mediaCount: Int = 0,
    /** 素材范围：auto=按权限自动选择，mine=我的，team=当前团队，all=全部（超管） */
    val mediaScope: String = "auto",
    val mediaHasMore: Boolean = false,
    val mediaLoadingMore: Boolean = false,
    val mediaPage: Int = 1,
    /** 安全交底表单专用：仅本人素材（后台 safety/create 与 add_photos 均要求 media.user_id == 当前用户） */
    val safetyMedia: List<MediaItem> = emptyList(),
    val myTemplates: List<CloudTemplate> = emptyList(),
    val publicTemplates: List<CloudTemplate> = emptyList(),
    val safetyRecords: List<SafetyRecord> = emptyList(),
    val safetyTotal: Int = 0,
    val safetyOptions: Map<String, List<OptionItem>> = emptyMap(),
    val safetyWorkers: List<String> = emptyList(),
    val safetyAppendBusy: Boolean = false,
    val dashboard: DashboardInfo? = null,
    val uploadTasks: List<UploadTask> = emptyList(),
    val update: UpdateInfo? = null,
    val syncEnabled: Boolean = false,
    val antifakeResult: String = "",
    /** 超管授权中心：仅 is_super_admin=1 时加载与显示 */
    val superUsers: List<SuperUser> = emptyList(),
    val superUsersTotal: Int = 0,
    val superKeyword: String = "",
    val superBusy: Boolean = false,
    /** 基站坐标（全量加载后本地搜索与导航） */
    val stations: List<com.engcamera.backend.BaseStation> = emptyList(),
    val stationKeyword: String = "",
    val stationLoading: Boolean = false,
    val stationError: String = "",
)

class WorkspaceViewModel(app: Application) : AndroidViewModel(app) {
    private val repo = BackendRepository(app)
    private val antiFakeQueue = (app as com.engcamera.EngCameraApp).container.antiFakeQueue
    private val queue = (app as com.engcamera.EngCameraApp).container.uploadQueue
    private val _state = MutableStateFlow(
        WorkspaceState(
            loggedIn = ApiClient.isLoggedIn(),
            serverUrl = ApiClient.getBaseUrl(),
            currentTeamId = com.engcamera.legacy.LegacyWatermarkBridge.currentTeamId(),
            syncEnabled = com.engcamera.legacy.LegacyWatermarkBridge.syncEnabled(),
        ),
    )
    val state: StateFlow<WorkspaceState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            ApiClient.sessionEvents.collect { ev ->
                val msg = when (ev) {
                    is SessionEvent.Expired -> "登录已过期，请重新登录：${ev.msg}"
                    is SessionEvent.Kicked -> "账号已在其他设备登录，本机已退出：${ev.msg}"
                }
                com.engcamera.backend.OfflineCache.clearAccount(getApplication())
                repo.logout()
                _state.update { it.copy(loggedIn = false, user = null, message = msg) }
            }
        }
        if (ApiClient.isLoggedIn()) {
            // 先显示按账号隔离的离线快照，避免断网冷启动工作台一片空白
            val cachedUser = com.engcamera.backend.OfflineCache.loadProfile(getApplication())
            val cachedTeams = com.engcamera.backend.OfflineCache.loadTeams(getApplication())
            _state.update { it.copy(user = cachedUser ?: it.user, teams = cachedTeams) }
            refreshAll()
        }
        viewModelScope.launch {
            com.engcamera.backend.OfflineSyncCoordinator.refreshEvents.collect {
                if (ApiClient.isLoggedIn()) refreshAll()
            }
        }
    }

    fun toast(msg: String) = _state.update { it.copy(message = msg) }
    fun clearMessage() = _state.update { it.copy(message = "") }

    fun launch(block: suspend kotlinx.coroutines.CoroutineScope.() -> Unit) =
        viewModelScope.launch(block = block)

    private fun runBusy(block: suspend () -> Unit) = viewModelScope.launch {
        _state.update { it.copy(busy = true) }
        try {
            block()
        } catch (t: Throwable) {
            _state.update { it.copy(message = t.message ?: "操作失败") }
        } finally {
            _state.update { it.copy(busy = false) }
        }
    }

    private fun <T> Result<T>.report(onOk: (T) -> Unit) {
        fold(
            onSuccess = onOk,
            onFailure = { _state.update { s -> s.copy(message = it.message ?: "请求失败") } },
        )
    }

    // ---------- 登录与服务器 ----------

    fun setServer(url: String) {
        val normalized = ApiClient.normalizeBaseUrl(url)
        if (normalized.isBlank()) return toast("请输入有效的服务器地址")
        ApiClient.setBaseUrl(normalized)
        _state.update {
            it.copy(serverUrl = normalized, message = "服务器线路已切换：${ApiClient.displayServerLabel(normalized)}")
        }
    }

    fun resetServerToDefault() = setServer(ApiClient.BUILTIN_BASE_URLS[0])

    fun login(phone: String, password: String) = runBusy {
        repo.login(phone.trim(), password).report { user ->
            com.engcamera.backend.OfflineCache.saveProfile(getApplication(), user)
            _state.update { it.copy(loggedIn = true, user = user, message = "欢迎，${user.displayName}") }
            refreshAll()
            // 登录后立即续传未登录时拍照保存的防伪票据
            viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
                runCatching { antiFakeQueue.process(repo) }
            }
        }
    }

    fun register(phone: String, password: String) = runBusy {
        repo.register(phone.trim(), password).report { user ->
            com.engcamera.backend.OfflineCache.saveProfile(getApplication(), user)
            _state.update { it.copy(loggedIn = true, user = user, message = "注册成功，欢迎 ${user.displayName}") }
            refreshAll()
            viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
                runCatching { antiFakeQueue.process(repo) }
            }
        }
    }

    fun logout() {
        com.engcamera.backend.OfflineCache.clearAccount(getApplication())
        repo.logout()
        com.engcamera.legacy.LegacyWatermarkBridge.setCurrentTeamId(0)
        _state.update {
            it.copy(
                loggedIn = false,
                user = null,
                teams = emptyList(),
                members = emptyList(),
                media = emptyList(),
                myTemplates = emptyList(),
                publicTemplates = emptyList(),
                safetyRecords = emptyList(),
                dashboard = null,
                superUsers = emptyList(),
                superUsersTotal = 0,
                superKeyword = "",
                superBusy = false,
                stations = emptyList(),
                stationKeyword = "",
                stationError = "",
                message = "已退出登录",
            )
        }
    }

    fun refreshAll() = runBusy {
        if (!ApiClient.isLoggedIn()) return@runBusy
        if (!ApiClient.isOnline) {
            val ctx = getApplication<Application>()
            val teams = com.engcamera.backend.OfflineCache.loadTeams(ctx)
            val cachedUser = com.engcamera.backend.OfflineCache.loadProfile(ctx)
            val saved = _state.value.currentTeamId
            val teamId = if (teams.any { it.teamId == saved }) saved else 0
            _state.update {
                it.copy(
                    loggedIn = true,
                    user = cachedUser ?: it.user,
                    teams = teams,
                    currentTeamId = teamId,
                    uploadTasks = queue.all(),
                )
            }
            return@runBusy
        }
        repo.userInfo().report { user ->
            com.engcamera.backend.OfflineCache.saveProfile(getApplication(), user)
            _state.update { it.copy(loggedIn = true, user = user) }
        }
        repo.myTeams().report { teams ->
            com.engcamera.backend.OfflineCache.saveTeams(getApplication(), teams)
            val saved = _state.value.currentTeamId
            val valid = teams.any { it.teamId == saved }
            // 默认个人模式：只有用户此前明确选过有效团队时才保留团队模式，不自动选中第一个团队
            val teamId = if (valid) saved else 0
            com.engcamera.legacy.LegacyWatermarkBridge.setCurrentTeamId(teamId)
            _state.update { it.copy(teams = teams, currentTeamId = teamId) }
            if (teamId > 0) {
                loadTeamData(teamId)
                // 团队模板由相机页 CameraViewModel 统一应用；此处再调一次会与返回相机页时
                // 的 WatermarkView 重建恢复并发抢占，导致水印在团队卡/时间条之间跳变
            } else loadMedia()
        }
        viewModelScope.launch {
            runCatching { com.engcamera.legacy.LegacyWatermarkBridge.fetchWmStyle() }
            queue.process(repo)
        }
        repo.cloudTemplates().report { (my, pub) ->
            _state.update { it.copy(myTemplates = my, publicTemplates = pub) }
        }
        repo.safetyMy().report { (list, total) ->
            _state.update { it.copy(safetyRecords = list, safetyTotal = total) }
        }
        if (_state.value.user?.canViewDashboard == true || _state.value.user?.isSuperAdmin == true) {
            repo.dashboard().report { d -> _state.update { it.copy(dashboard = d) } }
        }
        _state.update { it.copy(uploadTasks = queue.all()) }
        checkUpdate(silent = true)
    }

    fun checkUpdate(silent: Boolean = false) = runBusy {
        repo.checkVersion().report { info ->
            val curCode = runCatching {
                getApplication<android.app.Application>().packageManager
                    .getPackageInfo(getApplication<android.app.Application>().packageName, 0).versionCode
            }.getOrDefault(0)
            if (info != null && info.versionCode > curCode) {
                val u = UpdateInfo.from(info)
                _state.update { it.copy(update = u, message = if (silent) it.message else "发现新版本 ${u.version}") }
            } else if (!silent) {
                _state.update { it.copy(update = null, message = "已是最新版本") }
            }
        }
    }

    fun applyUpdate() = runBusy {
        val u = _state.value.update ?: return@runBusy
        Updater.downloadAndInstall(
            getApplication(),
            AppVersionInfo(
                versionCode = u.versionCode,
                versionName = u.version,
                apkUrl = u.url,
                apkUrls = u.apkUrls,
                releaseNote = u.releaseNote,
                isForce = u.isForce,
            ),
        ).fold(
            onSuccess = { _state.update { it.copy(message = "已开始安装新版本") } },
            onFailure = { _state.update { it.copy(message = "更新下载失败：${it.message ?: ""}") } },
        )
    }

    fun updateProfile(nickname: String) = runBusy {
        repo.updateProfile(nickname).report { name ->
            _state.update { it.copy(user = it.user?.copy(nickname = name), message = "昵称已更新") }
            LegacyPrefs.putString(getApplication(), "nickname", name)
        }
    }

    // ---------- 团队 ----------

    fun selectTeam(teamId: Int) {
        com.engcamera.legacy.LegacyWatermarkBridge.setCurrentTeamId(teamId)
        _state.update { it.copy(currentTeamId = teamId) }
        loadTeamData(teamId)
        viewModelScope.launch {
            com.engcamera.legacy.LegacyWatermarkBridge.applyTeamTemplate(teamId)
        }
        toast(if (teamId > 0) "已切换团队：拍照将自动使用该团队水印并直接上传" else "已切换为个人拍照模式")
    }

    private fun loadTeamData(teamId: Int) = viewModelScope.launch {
        repo.teamMembers(teamId).report { _state.update { it.copy(members = it.members) } }
        // 超管保持「全部素材」视图，普通成员随当前团队加载
        loadMedia()
    }

    fun createTeam(name: String, desc: String = "") = runBusy {
        // 对齐老项目 TeamActivity.doCreate：默认模板配置 + 字段权限
        val defaultTpl = JSONObject().apply {
            put("template", 2)
            put("custom_fields", org.json.JSONArray())
            put("watermark_pos", 0)
            put("wm_style", 0)
        }.toString()
        val defaultPerm = JSONObject().apply {
            put("time_editable", true)
            put("address_editable", true)
            put("latlng_editable", false)
            put("weather_editable", false)
        }.toString()
        repo.createTeam(name, desc, defaultTpl, defaultPerm).report {
            _state.update { it.copy(message = "团队已创建：$name") }
            refreshAll()
        }
    }

    fun joinTeam(teamId: Int) = runBusy {
        repo.joinTeam(teamId).report {
            _state.update { it.copy(message = "已加入团队") }
            refreshAll()
        }
    }

    fun leaveTeam(teamId: Int) = runBusy {
        repo.leaveTeam(teamId).report {
            _state.update { it.copy(message = "已退出团队") }
            refreshAll()
        }
    }

    fun disbandTeam(teamId: Int) = runBusy {
        repo.disbandTeam(teamId).report {
            _state.update { it.copy(message = "团队已解散") }
            refreshAll()
        }
    }

    fun addTeamMember(teamId: Int, phone: String) = runBusy {
        repo.addTeamMember(teamId, phone.trim()).report {
            toast("已添加成员")
            loadTeamData(teamId)
        }
    }

    fun removeTeamMember(teamId: Int, memberId: Int) = runBusy {
        repo.removeTeamMember(teamId, memberId).report {
            toast("已移除成员")
            loadTeamData(teamId)
        }
    }

    // ---------- 素材与图片浏览 ----------

    @Volatile
    private var mediaLoading = false

    /**
     * 素材列表：对齐老项目 AlbumActivity 的 size=50 + 滚动加载更多，
     * 超管默认可看全部用户图片（scope=all），普通成员按当前团队/个人加载。
     */
    fun loadMedia(scope: String? = null, keyword: String = "", append: Boolean = false) {
        if (mediaLoading) return
        val cur = _state.value
        val resolved = when (scope ?: cur.mediaScope) {
            "auto" -> when {
                cur.user?.isSuperAdmin == true -> "all"
                cur.currentTeamId > 0 -> "team"
                else -> "mine"
            }
            else -> scope ?: cur.mediaScope
        }
        val page = if (append) cur.mediaPage + 1 else 1
        mediaLoading = true
        _state.update { it.copy(mediaLoadingMore = append) }
        launch {
            try {
                val result = when (resolved) {
                    "all" -> repo.mediaList(page = page, size = 50, scope = "all", keyword = keyword)
                    "team" -> repo.teamMedia(teamId = cur.currentTeamId, page = page, size = 50, keyword = keyword)
                    else -> repo.mediaList(page = page, size = 50, keyword = keyword)
                }
                result.report { (list, count) ->
                    val merged = if (append) {
                        val seen = cur.media.map { it.id }.toMutableSet()
                        cur.media + list.filter { seen.add(it.id) }
                    } else list
                    val hasMore = list.size >= 50 && merged.size < count
                    _state.update {
                        it.copy(
                            media = merged, mediaCount = count, mediaScope = resolved,
                            mediaPage = page, mediaHasMore = hasMore, mediaLoadingMore = false,
                        )
                    }
                }
            } finally {
                mediaLoading = false
                _state.update { it.copy(mediaLoadingMore = false) }
            }
        }
    }

    fun deleteMedia(mediaId: Int) = runBusy {
        repo.deleteMedia(mediaId).report {
            toast("素材已删除")
            loadMedia()
        }
    }

    // ---------- 模板与水印外观 ----------

    fun loadTemplates() = runBusy {
        repo.cloudTemplates().report { (my, pub) ->
            _state.update { it.copy(myTemplates = my, publicTemplates = pub) }
        }
    }

    fun createTemplate(name: String, config: String, applyPublic: Boolean = false) = runBusy {
        repo.createTemplate(name, config, applyPublic = applyPublic).report {
            toast("模板已保存到云端")
            loadTemplates()
        }
    }

    fun deleteTemplate(id: Int) = runBusy {
        repo.deleteTemplate(id).report {
            toast("模板已删除")
            loadTemplates()
        }
    }

    fun applyPublicTemplate(id: Int) = runBusy {
        repo.applyPublicTemplate(id).report {
            toast("已申请发布为公共模板")
            loadTemplates()
        }
    }

    fun loadWatermarkStyle() = runBusy {
        com.engcamera.legacy.LegacyWatermarkBridge.fetchWmStyle().fold(
            onSuccess = { toast("已同步后台水印外观参数") },
            onFailure = { toast("同步水印外观失败：${it.message ?: ""}") },
        )
    }

    fun setSyncEnabled(enabled: Boolean) {
        com.engcamera.legacy.LegacyWatermarkBridge.setSyncEnabled(enabled)
        _state.update { it.copy(syncEnabled = enabled, message = if (enabled) "已开启个人拍照同步" else "已关闭个人拍照同步") }
    }

    /** 防伪码验真：公开接口 /api/v1/antifake/verify 与带权限查询 /query */
    fun queryAntifake(code: String) = runBusy {
        val c = code.trim().uppercase()
        if (c.isBlank()) return@runBusy toast("请输入防伪码")
        // 先走公开验真（不需要特殊权限），再尝试带权限查询补充上报元数据
        val d = ApiClient.get("antifake/verify?c=$c").getOrThrow().data
        val authentic = d?.optBoolean("authentic") == true
        val logged = d?.optBoolean("logged") == true
        val sb = StringBuilder()
        sb.append("防伪码：$c\n")
        sb.append(if (authentic) "HMAC 校验：通过（真实）\n" else "HMAC 校验：未通过（无完整参数或伪造）\n")
        sb.append(if (logged) "后台上报：已记录\n" else "后台上报：未查询到记录\n")
        d?.optString("logged_at", "").orEmpty().takeIf { it.isNotBlank() }?.let { sb.append("上报时间：$it\n") }
        d?.optString("address", "").orEmpty().takeIf { it.isNotBlank() }?.let { sb.append("拍摄地点：$it\n") }
        d?.optString("media_url", "").orEmpty().takeIf { it.isNotBlank() }?.let { sb.append("关联素材：$it\n") }
        _state.update { it.copy(antifakeResult = sb.toString().trim()) }
    }

    suspend fun backendPresetInfo(onInfo: (String) -> Unit) {
        repo.presetTemplates().fold(
            onSuccess = { (list, version) -> onInfo("预置模板 ${list.size} 个 · 版本 $version") },
            onFailure = { toast("同步预置模板失败：${it.message ?: ""}") },
        )
    }

    // ---------- 安全交底 ----------

    /** 只加载本人素材，避免选到团队他人的照片导致 safety/create 报「无权关联他人图片」 */
    fun loadSafetyMedia() = runBusy {
        repo.mediaList(page = 1, size = 50, teamId = 0).report { (list, _) ->
            _state.update { it.copy(safetyMedia = list) }
        }
    }

    fun loadSafetyOptions(fieldKey: String, category: String = "", project: String = "") = runBusy {
        repo.safetyOptions(fieldKey, category, project).report { list ->
            _state.update { it.copy(safetyOptions = it.safetyOptions + (fieldKey to list)) }
        }
    }

    /** 供可搜索下拉实时按关键字向后台模糊查询（对齐老项目 SafetyFormActivity.fetchOptions） */
    suspend fun searchSafetyOptions(
        fieldKey: String,
        category: String = "",
        project: String = "",
        keyword: String = "",
    ): List<String> = repo.safetyOptions(fieldKey, category, project, keyword)
        .getOrDefault(emptyList()).map { it.value.trim() }.filter { it.isNotEmpty() }

    fun loadSafetyWorkers() = runBusy {
        repo.safetyWorkers().report { list ->
            _state.update { it.copy(safetyWorkers = list) }
        }
    }

    suspend fun searchSafetyWorkers(keyword: String = ""): List<String> {
        val all = if (_state.value.safetyWorkers.isNotEmpty()) {
            _state.value.safetyWorkers
        } else {
            repo.safetyWorkers().getOrDefault(emptyList()).also { list ->
                if (list.isNotEmpty()) _state.update { it.copy(safetyWorkers = list) }
            }
        }
        return all.filter { keyword.isBlank() || it.contains(keyword, ignoreCase = true) }
    }

    fun submitSafety(header: JSONObject, photos: List<JSONObject>) = runBusy {
        repo.safetyCreate(header, photos).report { id ->
            toast("安全交底已提交（编号 $id）")
            loadSafetyMy()
        }
    }

    fun loadSafetyMy() = runBusy {
        repo.safetyMy().report { (list, total) ->
            _state.update { it.copy(safetyRecords = list, safetyTotal = total) }
        }
    }

    fun loadSafetyAdmin(keyword: String = "") = runBusy {
        repo.safetyAdminList(keyword = keyword).report { (list, total) ->
            _state.update { it.copy(safetyRecords = list, safetyTotal = total) }
        }
    }

    suspend fun safetyDetail(id: Int, admin: Boolean = false): Result<SafetyDetail> =
        if (admin) repo.safetyAdminDetail(id) else repo.safetyMyDetail(id)

    /**
     * 安全交底补传图片（对齐老项目 SafetyDetailActivity）：
     * 先上传素材取得 media_id，再调用 safety/add_photos 追加到同一条交底单，最后刷新详情。
     */
    suspend fun appendSafetyPhoto(
        disclosureId: Int,
        bytes: ByteArray,
        fileName: String,
        admin: Boolean = false,
    ): Result<SafetyDetail> {
        _state.update { it.copy(safetyAppendBusy = true) }
        return try {
            runCatching {
                val media = repo.uploadMedia(fileName, bytes).getOrThrow()
                require(media.id > 0) { "上传成功但缺少图片ID" }
                val photo = JSONObject().put("media_id", media.id).put("sub_type", "")
                repo.safetyAddPhotos(disclosureId, listOf(photo)).getOrThrow()
                (if (admin) repo.safetyAdminDetail(disclosureId) else repo.safetyMyDetail(disclosureId))
                    .getOrThrow()
            }.also { r ->
                if (r.isSuccess) {
                    if (admin) loadSafetyAdmin() else loadSafetyMy()
                }
            }
        } finally {
            _state.update { it.copy(safetyAppendBusy = false) }
        }
    }

    // ---------- 同步与上传 ----------

    fun processUploads() = runBusy {
        val n = queue.process(repo)
        _state.update { it.copy(uploadTasks = queue.all(), message = if (n > 0) "已同步 $n 张素材" else "暂无可同步素材") }
    }

    fun retryUploads() = runBusy {
        queue.retryAll()
        val n = queue.process(repo)
        _state.update { it.copy(uploadTasks = queue.all(), message = "重试完成，成功 $n 项") }
    }

    fun refreshUploads() = viewModelScope.launch {
        _state.update { it.copy(uploadTasks = queue.all()) }
    }

    // ---------- 超管授权中心（仅 is_super_admin=1 显示与操作，对齐老项目 SuperAdminActivity） ----------

    private fun requireSuperAdmin(): Boolean {
        if (_state.value.user?.isSuperAdmin != true) {
            toast("无权限：仅超管可操作")
            return false
        }
        return true
    }

    fun loadSuperUsers(keyword: String = "") = viewModelScope.launch {
        if (!requireSuperAdmin()) return@launch
        _state.update { it.copy(superBusy = true, superKeyword = keyword) }
        try {
            val api = if (keyword.isBlank()) {
                "super/users"
            } else {
                "super/users?keyword=" + java.net.URLEncoder.encode(keyword, "UTF-8")
            }
            ApiClient.get(api).fold(
                onSuccess = { resp ->
                    val arr = resp.dataArray ?: resp.data?.optJSONArray("data")
                    val list = mutableListOf<SuperUser>()
                    if (arr != null) {
                        for (i in 0 until arr.length()) {
                            arr.optJSONObject(i)?.let { list.add(SuperUser.from(it)) }
                        }
                    }
                    _state.update { it.copy(superUsers = list, superUsersTotal = resp.totalCount) }
                },
                onFailure = { toast("加载用户失败：${it.message ?: ""}") },
            )
        } finally {
            _state.update { it.copy(superBusy = false) }
        }
    }

    private fun superAction(api: String, params: JSONObject, tip: String) = viewModelScope.launch {
        if (!requireSuperAdmin()) return@launch
        ApiClient.post(api, params).fold(
            onSuccess = { resp ->
                toast(resp.msg.ifBlank { tip })
                loadSuperUsers(_state.value.superKeyword)
            },
            onFailure = { toast("操作失败：${it.message ?: ""}") },
        )
    }

    /** 授权/取消 App 端防伪票据查询入口 */
    fun superSetQuery(userId: Int, flag: Int) = superAction(
        "super/user/set_query",
        JSONObject().put("user_id", userId).put("flag", flag),
        if (flag == 1) "已授权防伪查询" else "已取消防伪查询授权",
    )

    /** 授权/取消安全交底填写 */
    fun superSetSafetyDisclosure(userId: Int, flag: Int) = superAction(
        "super/user/set_safety_disclosure",
        JSONObject().put("user_id", userId).put("flag", flag),
        if (flag == 1) "已授权安全交底" else "已取消安全交底授权",
    )

    /** 授权/取消数据看板 */
    fun superSetDashboard(userId: Int, flag: Int) = superAction(
        "super/user/set_dashboard",
        JSONObject().put("user_id", userId).put("flag", flag),
        if (flag == 1) "已授权数据看板" else "已取消数据看板授权",
    )

    /** 设为/取消超管（UI 层须二次确认） */
    fun superSetSuper(userId: Int, flag: Int) = superAction(
        "super/user/set_super",
        JSONObject().put("user_id", userId).put("flag", flag),
        if (flag == 1) "已设为超管" else "已取消超管",
    )

    /** 启用/禁用用户（后台禁止禁用自己） */
    fun superSetStatus(userId: Int, status: Int) = superAction(
        "super/user/set_status",
        JSONObject().put("user_id", userId).put("status", status),
        if (status == 1) "已启用" else "已禁用",
    )

    /** 修改用户昵称 */
    fun superRename(userId: Int, nickname: String) = superAction(
        "super/user/rename",
        JSONObject().put("user_id", userId).put("nickname", nickname),
        "已修改昵称",
    )

    // ---------- 基站坐标（一次拉取全量，本地搜索与导航） ----------

    fun setStationKeyword(keyword: String) = _state.update { it.copy(stationKeyword = keyword) }

    fun loadStations(force: Boolean = false) = viewModelScope.launch {
        if (!ApiClient.isLoggedIn()) {
            _state.update { it.copy(stationError = "请先登录账号后查看基站数据") }
            return@launch
        }
        val cur = _state.value
        if (!force && cur.stations.isNotEmpty() && cur.stationError.isBlank()) return@launch
        _state.update { it.copy(stationLoading = true, stationError = "") }
        repo.stationPoints().fold(
            onSuccess = { list ->
                _state.update { it.copy(stations = list, stationLoading = false, stationError = "") }
            },
            onFailure = { e ->
                _state.update {
                    it.copy(
                        stationLoading = false,
                        stationError = e.message ?: "基站数据加载失败，请检查网络后重试",
                    )
                }
            },
        )
    }
}
