package com.engcamera.backend

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * 旧版后台业务接口层（api/v1 系列接口）。
 * 所有接口与 E:\phpstudy_pro\WWW\shuiyinxiangji\server 完全对应，
 * 覆盖登录、团队、素材、模板、水印外观、安全交底、数据看板、版本更新。
 */
class BackendRepository(private val context: Context) {

    // ---------- 登录与账号 ----------

    suspend fun login(phone: String, password: String, deviceName: String = ""): Result<UserInfo> =
        runCatching {
            val body = JSONObject().apply {
                put("phone", phone)
                put("password", password)
                put("device_name", deviceName.ifBlank { android.os.Build.MODEL })
            }
            val resp = ApiClient.post("login", body).getOrThrow()
            val data = resp.data ?: error(resp.msg.ifBlank { "登录失败" })
            val token = data.str("token")
            if (token.isBlank()) error("服务器未返回登录凭证")
            LegacyPrefs.putString(context, "token", token)
            // 登录优先个人模式：清掉旧账号/上次残留的团队选择，登录后由用户手动进入团队
            LegacyPrefs.remove(context, "cur_team_id")
            runCatching { com.engcamera.legacy.LegacyWatermarkBridge.clearTeamContext() }
            LegacyPrefs.putString(context, "phone", phone)
            data.optJSONObject("user")?.str("nickname")?.takeIf { it.isNotBlank() }?.let {
                LegacyPrefs.putString(context, "nickname", it)
            }
            data.optInt("user_id").takeIf { it > 0 }?.let {
                LegacyPrefs.putInt(context, "user_id", it)
            }
            runCatching { userInfo().getOrThrow() }.getOrDefault(UserInfo(phone = phone, nickname = LegacyPrefs.getString(context, "nickname")))
        }

    suspend fun register(phone: String, password: String): Result<UserInfo> = runCatching {
        val resp = ApiClient.post(
            "register",
            JSONObject().apply { put("phone", phone); put("password", password) },
        ).getOrThrow()
        login(phone, password).getOrThrow()
    }

    suspend fun userInfo(): Result<UserInfo> = runCatching {
        UserInfo.from(ApiClient.get("auth/userInfo").getOrThrow().data)
    }

    suspend fun updateProfile(nickname: String): Result<String> = runCatching {
        ApiClient.post("auth/updateProfile", JSONObject().apply { put("nickname", nickname) })
            .getOrThrow().data?.str("nickname") ?: nickname
    }

    suspend fun changePassword(oldPassword: String, newPassword: String): Result<Unit> = runCatching {
        ApiClient.post(
            "auth/changePassword",
            JSONObject().apply { put("old_password", oldPassword); put("new_password", newPassword) },
        ).getOrThrow()
        Unit
    }

    fun logout() {
        LegacyPrefs.remove(context, "token")
        LegacyPrefs.remove(context, "cur_team_id")
        LegacyPrefs.remove(context, "backend_teams_cache")
    }

    suspend fun photoBeat(): Result<Unit> = runCatching {
        ApiClient.post("auth/photo_beat", JSONObject()).getOrThrow()
        Unit
    }

    // ---------- 版本更新 ----------

    suspend fun checkVersion(): Result<AppVersionInfo?> = runCatching {
        val code = runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).versionCode
        }.getOrDefault(0)
        AppVersionInfo.from(ApiClient.get("version/check?version_code=$code").getOrThrow().data)
    }

    // ---------- 团队 ----------

    suspend fun myTeams(): Result<List<TeamInfo>> = runCatching {
        ApiClient.get("team/my").getOrThrow().dataArray.objects().map(TeamInfo::from)
    }

    suspend fun teamDetail(teamId: Int): Result<TeamInfo> = runCatching {
        val d = ApiClient.get("team/detail?team_id=$teamId").getOrThrow().data
            ?: error("团队不存在")
        TeamInfo.from(d.obj("team") ?: d)
    }

    suspend fun teamMembers(teamId: Int): Result<List<TeamMember>> = runCatching {
        ApiClient.get("team/members?team_id=$teamId").getOrThrow().dataArray.objects().map(TeamMember::from)
    }

    suspend fun createTeam(
        name: String,
        desc: String = "",
        templateConfig: String = "",
        fieldPermissions: String = "",
    ): Result<TeamInfo> = runCatching {
        val body = JSONObject().apply {
            put("team_name", name)
            put("team_desc", desc)
            if (templateConfig.isNotBlank()) put("template_config", templateConfig)
            if (fieldPermissions.isNotBlank()) put("field_permissions", fieldPermissions)
        }
        val resp = ApiClient.post("team/create", body).getOrThrow()
        val id = resp.data?.integer("team_id", resp.data.integer("id")) ?: 0
        TeamInfo(teamId = id, teamName = name, teamDesc = desc, role = 3, roleName = "创建者")
    }

    suspend fun joinTeam(teamId: Int): Result<Unit> = runCatching {
        ApiClient.post("team/join", JSONObject().apply { put("team_id", teamId) }).getOrThrow()
        Unit
    }

    suspend fun leaveTeam(teamId: Int): Result<Unit> = runCatching {
        ApiClient.post("team/leave", JSONObject().apply { put("team_id", teamId) }).getOrThrow()
        Unit
    }

    suspend fun disbandTeam(teamId: Int): Result<Unit> = runCatching {
        ApiClient.post("team/disband", JSONObject().apply { put("team_id", teamId) }).getOrThrow()
        Unit
    }

    suspend fun addTeamMember(teamId: Int, phone: String): Result<Unit> = runCatching {
        ApiClient.post(
            "team/add_member",
            JSONObject().apply { put("team_id", teamId); put("phone", phone) },
        ).getOrThrow()
        Unit
    }

    suspend fun removeTeamMember(teamId: Int, memberId: Int): Result<Unit> = runCatching {
        ApiClient.post(
            "team/remove_member",
            JSONObject().apply { put("team_id", teamId); put("member_id", memberId) },
        ).getOrThrow()
        Unit
    }

    suspend fun setTeamTemplate(
        teamId: Int,
        templateConfig: String,
        fieldPermissions: String = "{}",
    ): Result<Unit> = runCatching {
        ApiClient.post(
            "team/set_template",
            JSONObject().apply {
                put("team_id", teamId)
                put("template_config", templateConfig)
                put("field_permissions", fieldPermissions)
            },
        ).getOrThrow()
        Unit
    }

    // ---------- 素材与上传 ----------

    suspend fun mediaList(
        page: Int = 1,
        size: Int = 20,
        mediaType: Int = 0,
        teamId: Int = 0,
        scope: String = "",
        keyword: String = "",
    ): Result<Pair<List<MediaItem>, Int>> = runCatching {
        val q = buildList {
            add("page=$page"); add("size=$size")
            if (mediaType > 0) add("media_type=$mediaType")
            if (teamId > 0) add("team_id=$teamId")
            if (scope.isNotBlank()) add("scope=$scope")
            if (keyword.isNotBlank()) add("keyword=$keyword")
        }.joinToString("&")
        val resp = ApiClient.get("media/list?$q").getOrThrow()
        resp.dataArray.objects().map(MediaItem::from) to resp.totalCount
    }

    suspend fun teamMedia(
        teamId: Int,
        page: Int = 1,
        size: Int = 20,
        keyword: String = "",
    ): Result<Pair<List<MediaItem>, Int>> = runCatching {
        val q = buildList {
            add("team_id=$teamId"); add("page=$page"); add("size=$size")
            if (keyword.isNotBlank()) add("keyword=$keyword")
        }.joinToString("&")
        val resp = ApiClient.get("team/media?$q").getOrThrow()
        resp.dataArray.objects().map(MediaItem::from) to resp.totalCount
    }

    suspend fun uploadMedia(
        fileName: String,
        bytes: ByteArray,
        fields: Map<String, String> = emptyMap(),
        originFileName: String? = null,
        originBytes: ByteArray? = null,
    ): Result<MediaItem> = runCatching {
        val resp = ApiClient.upload("media/upload", fields, fileName, bytes, originFileName, originBytes)
            .getOrThrow()
        val d = resp.data ?: error(resp.msg.ifBlank { "上传失败" })
        MediaItem(
            id = d.integer("media_id", d.integer("id")),
            mediaUrl = d.str("media_url"),
            address = d.str("address"),
        )
    }

    suspend fun deleteMedia(mediaId: Int): Result<Unit> = runCatching {
        ApiClient.post("media/delete", JSONObject().apply { put("media_id", mediaId) }).getOrThrow()
        Unit
    }

    suspend fun mediaDownloadUrl(mediaId: Int): String =
        ApiClient.getBaseUrl() + "/api/v1/media/download?media_id=$mediaId"

    // ---------- 模板与水印外观 ----------

    suspend fun cloudTemplates(): Result<Pair<List<CloudTemplate>, List<CloudTemplate>>> = runCatching {
        val d = ApiClient.get("template/list").getOrThrow().data
        val my = d?.arr("my")?.map(CloudTemplate::from) ?: emptyList()
        val pub = d?.arr("public")?.map(CloudTemplate::from) ?: emptyList()
        my to pub
    }

    suspend fun createTemplate(
        name: String,
        config: String,
        previewUrl: String = "",
        bgColor: Int = -1,
        applyPublic: Boolean = false,
        category: String = "",
    ): Result<Int> = runCatching {
        val resp = ApiClient.post(
            "template/create",
            JSONObject().apply {
                put("template_name", name)
                put("template_config", config)
                put("preview_url", previewUrl)
                put("bg_color", bgColor)
                put("apply_public", if (applyPublic) 1 else 0)
                put("category", category)
            },
        ).getOrThrow()
        resp.data?.integer("template_id", resp.data.integer("id")) ?: 0
    }

    suspend fun updateTemplate(
        templateId: Int,
        name: String? = null,
        config: String? = null,
        bgColor: Int? = null,
    ): Result<Unit> = runCatching {
        val body = JSONObject().apply { put("template_id", templateId) }
        if (name != null) body.put("template_name", name)
        if (config != null) body.put("template_config", config)
        if (bgColor != null) body.put("bg_color", bgColor)
        ApiClient.post("template/update", body).getOrThrow()
        Unit
    }

    suspend fun deleteTemplate(templateId: Int): Result<Unit> = runCatching {
        ApiClient.post("template/delete", JSONObject().apply { put("template_id", templateId) })
            .getOrThrow()
        Unit
    }

    suspend fun applyPublicTemplate(templateId: Int): Result<Unit> = runCatching {
        ApiClient.post("template/apply_public", JSONObject().apply { put("template_id", templateId) })
            .getOrThrow()
        Unit
    }

    suspend fun presetTemplates(): Result<Pair<List<JSONObject>, Int>> = runCatching {
        val d = ApiClient.get("preset/list").getOrThrow().data
        (d?.arr("list") ?: emptyList()) to (d?.integer("version") ?: 0)
    }

    suspend fun watermarkStyle(): Result<Pair<Int, Int>> = runCatching {
        val d = ApiClient.get("common/wm_style").getOrThrow().data
        (d?.integer("alpha", 55) ?: 55) to (d?.integer("scale", 100) ?: 100)
    }

    // ---------- 安全交底 ----------

    suspend fun safetyOptions(
        fieldKey: String,
        category: String = "",
        project: String = "",
        keyword: String = "",
    ): Result<List<OptionItem>> = runCatching {
        val q = buildList {
            add("field_key=$fieldKey")
            if (category.isNotBlank()) add("category=$category")
            if (project.isNotBlank()) add("project=$project")
            if (keyword.isNotBlank()) add("keyword=$keyword")
        }.joinToString("&")
        ApiClient.get("safety/options?$q").getOrThrow().dataArray.objects().map(OptionItem::from)
    }

    suspend fun safetyWorkers(): Result<List<String>> = runCatching {
        val d = ApiClient.get("safety/workers").getOrThrow().dataArray
            ?: return@runCatching emptyList()
        (0 until d.length()).mapNotNull { d.optString(it).takeIf { s -> s.isNotBlank() } }
    }

    suspend fun safetyCreate(header: JSONObject, photos: List<JSONObject>): Result<Int> = runCatching {
        val body = JSONObject().apply {
            put("header", header)
            put("photos", JSONArray(photos))
        }
        ApiClient.post("safety/create", body).getOrThrow().data?.integer("disclosure_id") ?: 0
    }

    suspend fun safetyAddPhotos(disclosureId: Int, photos: List<JSONObject>): Result<Unit> = runCatching {
        ApiClient.post(
            "safety/add_photos",
            JSONObject().apply {
                put("disclosure_id", disclosureId)
                put("photos", JSONArray(photos))
            },
        ).getOrThrow()
        Unit
    }

    suspend fun safetyMy(page: Int = 1, size: Int = 20): Result<Pair<List<SafetyRecord>, Int>> = runCatching {
        val resp = ApiClient.get("safety/my?page=$page&size=$size").getOrThrow()
        resp.dataArray.objects().map(SafetyRecord::from) to resp.totalCount
    }

    suspend fun safetyMyDetail(id: Int): Result<SafetyDetail> = runCatching {
        SafetyDetail.from(ApiClient.get("safety/my_detail?id=$id").getOrThrow().data)
    }

    suspend fun safetyAdminList(
        page: Int = 1,
        keyword: String = "",
    ): Result<Pair<List<SafetyRecord>, Int>> = runCatching {
        val resp = ApiClient.get(
            "safety/admin_list?page=$page&size=20" + if (keyword.isNotBlank()) "&keyword=$keyword" else "",
        ).getOrThrow()
        resp.dataArray.objects().map(SafetyRecord::from) to resp.totalCount
    }

    suspend fun safetyAdminDetail(id: Int): Result<SafetyDetail> = runCatching {
        SafetyDetail.from(ApiClient.get("safety/admin_detail?id=$id").getOrThrow().data)
    }

    // ---------- 其他 ----------

    suspend fun dashboard(): Result<DashboardInfo> = runCatching {
        DashboardInfo.from(ApiClient.get("dashboard").getOrThrow().data)
    }

    suspend fun projects(): Result<List<OptionItem>> = runCatching {
        val resp = ApiClient.get("project/list").getOrThrow()
        (resp.dataArray.objects() + resp.data?.arr("list").orEmpty()).map(OptionItem::from)
    }

    suspend fun projectFields(): Result<List<OptionItem>> = runCatching {
        val resp = ApiClient.get("project_field/list").getOrThrow()
        (resp.dataArray.objects() + resp.data?.arr("list").orEmpty()).map(OptionItem::from)
    }

    suspend fun watermarkSiteOptions(project: String, keyword: String = ""): Result<List<OptionItem>> =
        runCatching {
            val q = "project=$project" + if (keyword.isNotBlank()) "&keyword=$keyword" else ""
            ApiClient.get("watermark/site_options?$q").getOrThrow().dataArray.objects().map(OptionItem::from)
        }

    suspend fun commonGeo(lng: String, lat: String): Result<String> = runCatching {
        ApiClient.get("common/geo?lng=$lng&lat=$lat").getOrThrow().data?.str("address") ?: ""
    }

    suspend fun commonWeather(lng: String, lat: String): Result<JSONObject?> = runCatching {
        ApiClient.get("common/weather?lng=$lng&lat=$lat").getOrThrow().data
    }

    suspend fun antifakeReport(body: JSONObject): Result<JSONObject?> = runCatching {
        ApiClient.post("antifake/report", body).getOrThrow().data
    }

    suspend fun antifakeQuery(code: String): Result<JSONObject?> = runCatching {
        ApiClient.get("antifake/query?c=$code").getOrThrow().data
    }

    // ---------- 基站坐标（只读，供查询与导航） ----------

    suspend fun stationPoints(): Result<List<BaseStation>> = runCatching {
        BaseStation.listFrom(ApiClient.get("station/points").getOrThrow())
    }

    suspend fun stationList(keyword: String, page: Int = 1, size: Int = 100): Result<Pair<List<BaseStation>, Int>> =
        runCatching {
            val q = "page=$page&size=$size" +
                if (keyword.isNotBlank()) "&keyword=${java.net.URLEncoder.encode(keyword, "UTF-8")}" else ""
            val resp = ApiClient.get("station/list?$q").getOrThrow()
            BaseStation.listFrom(resp) to resp.totalCount
        }
}
