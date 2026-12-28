package com.engcamera.backend

import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

internal fun JSONObject.str(key: String, def: String = ""): String =
    if (isNull(key)) def else optString(key, def)

internal fun JSONObject.integer(key: String, def: Int = 0): Int = optInt(key, def)

internal fun JSONObject.longNum(key: String, def: Long = 0L): Long = optLong(key, def)

internal fun JSONObject.bool(key: String, def: Boolean = false): Boolean =
    if (isNull(key)) def else optInt(key, if (def) 1 else 0) == 1

internal fun JSONObject.obj(key: String): JSONObject? = optJSONObject(key)

internal fun JSONObject.arr(key: String): List<JSONObject> = optJSONArray(key).objects()

/** 后台 data 直接为数组时的统一解析 */
internal fun JSONArray?.objects(): List<JSONObject> =
    if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }

/** 登录用户信息（auth/userInfo） */
data class UserInfo(
    val userId: Int = 0,
    val phone: String = "",
    val nickname: String = "",
    val avatar: String = "",
    val storageUsed: Long = 0L,
    val canQueryAntifake: Boolean = false,
    val canSafetyDisclosure: Boolean = false,
    val canViewSafety: Boolean = false,
    val canViewDashboard: Boolean = false,
    val isSuperAdmin: Boolean = false,
) {
    val displayName: String get() = nickname.ifBlank { phone }
    companion object {
        fun from(o: JSONObject?) = UserInfo(
            userId = o?.integer("user_id") ?: 0,
            phone = o?.str("phone") ?: "",
            nickname = o?.str("nickname") ?: "",
            avatar = o?.str("avatar") ?: "",
            storageUsed = o?.longNum("storage_used") ?: 0L,
            canQueryAntifake = o?.bool("can_query_antifake") == true,
            canSafetyDisclosure = o?.bool("can_safety_disclosure") == true,
            canViewSafety = o?.bool("can_view_safety") == true,
            canViewDashboard = o?.bool("can_view_dashboard") == true,
            isSuperAdmin = o?.bool("is_super_admin") == true,
        )
    }
}

/** 超管中心用户项（super/users 返回，仅 is_super_admin=1 可见） */
data class SuperUser(
    val id: Int = 0,
    val phone: String = "",
    val nickname: String = "",
    val status: Int = 1,
    val canQueryAntifake: Boolean = false,
    val canSafetyDisclosure: Boolean = false,
    val canViewDashboard: Boolean = false,
    val isSuperAdmin: Boolean = false,
    val createTime: String = "",
) {
    companion object {
        fun from(o: JSONObject?) = SuperUser(
            id = o?.integer("id") ?: o?.integer("user_id") ?: 0,
            phone = o?.str("phone") ?: "",
            nickname = o?.str("nickname") ?: "",
            status = o?.integer("status") ?: 1,
            canQueryAntifake = o?.bool("can_query_antifake") == true,
            canSafetyDisclosure = o?.bool("can_safety_disclosure") == true,
            canViewDashboard = o?.bool("can_view_dashboard") == true,
            isSuperAdmin = o?.bool("is_super_admin") == true,
            createTime = o?.str("create_time") ?: "",
        )
    }
}

/** 后台版本信息（version/check） */
data class AppVersionInfo(
    val versionCode: Int = 0,
    val versionName: String = "",
    val apkUrl: String = "",
    val apkUrls: List<String> = emptyList(),
    val releaseNote: String = "",
    val isForce: Boolean = false,
) {
    companion object {
        fun from(o: JSONObject?) = AppVersionInfo(
            versionCode = o?.integer("version_code") ?: 0,
            versionName = o?.str("version_name") ?: "",
            apkUrl = o?.str("apk_url") ?: "",
            apkUrls = o?.optJSONArray("apk_urls")?.let { a ->
                (0 until a.length()).mapNotNull { a.optString(it).takeIf { s -> s.isNotBlank() } }
            } ?: emptyList(),
            releaseNote = o?.str("release_note") ?: "",
            isForce = o?.integer("is_force") == 1,
        )
    }
}

/** 团队信息（team/my、team/detail） */
data class TeamInfo(
    val teamId: Int = 0,
    val teamName: String = "",
    val teamDesc: String = "",
    val role: Int = 0,
    val roleName: String = "",
    val memberCount: Int = 0,
    val templateConfig: String = "",
    val fieldPermissions: String = "",
    val createTime: Long = 0L,
) {
    val isAdmin: Boolean get() = role >= 2 || roleName.contains("管理员") || roleName.contains("创建者")
    companion object {
        fun from(o: JSONObject) = TeamInfo(
            teamId = o.integer("id", o.integer("team_id")),
            teamName = o.str("team_name"),
            teamDesc = o.str("team_desc", o.str("description")),
            role = o.integer("my_role", o.integer("role")),
            roleName = o.str("role_name").ifBlank {
                when (o.integer("my_role", o.integer("role"))) {
                    2 -> "创建者"
                    1 -> "管理员"
                    else -> ""
                }
            },
            memberCount = o.integer("member_count"),
            templateConfig = o.str("template_config"),
            fieldPermissions = o.str("field_permissions"),
            createTime = o.longNum("create_time"),
        )
    }
}

data class TeamMember(
    val userId: Int = 0,
    val nickname: String = "",
    val phone: String = "",
    val role: Int = 0,
    val roleName: String = "",
    val status: Int = 1,
) {
    companion object {
        fun from(o: JSONObject) = TeamMember(
            userId = o.integer("user_id", o.integer("id")),
            nickname = o.str("nickname"),
            phone = o.str("phone"),
            role = o.integer("role"),
            roleName = o.str("role_name"),
            status = o.integer("status", 1),
        )
    }
}

/** 后台素材（media/list、team/media） */
/** 后台 create_time 兼容整型时间戳与 "yyyy-MM-dd HH:mm:ss" 字符串，统一返回秒级时间戳 */
private fun parseCreateTimeSec(o: JSONObject): Long {
    val n = o.optLong("create_time", 0L)
    if (n > 0L) return if (n > 100_000_000_000L) n / 1000L else n
    val raw = o.optString("create_time", "").trim()
    if (raw.isEmpty()) return 0L
    return runCatching {
        val fmt = if (raw.contains(" ")) "yyyy-MM-dd HH:mm:ss" else "yyyy-MM-dd"
        java.text.SimpleDateFormat(fmt, java.util.Locale.US).parse(raw)?.time?.div(1000L) ?: 0L
    }.getOrDefault(0L)
}

data class MediaItem(
    val id: Int = 0,
    val userId: Int = 0,
    val mediaType: Int = 1,
    val mediaUrl: String = "",
    /** 不带水印的原图地址（后台 original_url），用于查看器「看原图 / 看水印」切换 */
    val originUrl: String = "",
    val waterInfo: String = "",
    val address: String = "",
    val lng: String = "",
    val lat: String = "",
    val weather: String = "",
    val username: String = "",
    val nickname: String = "",
    val phone: String = "",
    val projectId: Int = 0,
    val projectName: String = "",
    val teamId: Int = 0,
    val teamName: String = "",
    val source: String = "",
    val createTime: Long = 0L,
) {
    val isVideo: Boolean get() = mediaType == 2
    companion object {
        fun from(o: JSONObject) = MediaItem(
            id = o.integer("id"),
            userId = o.integer("user_id"),
            mediaType = o.integer("media_type", 1),
            mediaUrl = o.str("media_url", o.str("view_url")),
            originUrl = o.str("original_url"),
            waterInfo = o.str("water_info"),
            address = o.str("address"),
            lng = o.str("lng"),
            lat = o.str("lat"),
            weather = o.str("weather"),
            username = o.str("username"),
            nickname = o.str("nickname"),
            phone = o.str("phone"),
            projectId = o.integer("project_id"),
            projectName = o.str("project_name"),
            teamId = o.integer("team_id"),
            teamName = o.str("team_name"),
            source = o.str("source"),
            createTime = parseCreateTimeSec(o),
        )
    }
}

/** 安全交底记录（safety/my、safety/admin_list） */
data class SafetyRecord(
    val id: Int = 0,
    val category: String = "",
    val project: String = "",
    val unit: String = "",
    val site: String = "",
    val workers: String = "",
    val disclosureDate: String = "",
    val remark: String = "",
    val photoCount: Int = 0,
    val createdAt: Long = 0L,
    val username: String = "",
    val teamName: String = "",
    val canAppend: Boolean = false,
    val appendEnabled: Boolean = false,
    val appendDays: Int = 0,
    val appendDeadline: Long = 0L,
) {
    companion object {
        fun from(o: JSONObject) = SafetyRecord(
            id = o.integer("id"),
            category = o.str("category"),
            project = o.str("project"),
            unit = o.str("unit"),
            site = o.str("site"),
            workers = o.str("workers"),
            disclosureDate = o.str("disclosure_date"),
            remark = o.str("remark"),
            photoCount = o.integer("photo_count"),
            createdAt = o.longNum("created_at"),
            username = o.str("username"),
            teamName = o.str("team_name"),
            canAppend = o.bool("can_append"),
            appendEnabled = o.bool("append_enabled"),
            appendDays = o.integer("append_days"),
            appendDeadline = o.longNum("append_deadline"),
        )
    }
}

data class SafetyPhoto(
    val subType: String = "",
    val viewUrl: String = "",
    val address: String = "",
    val waterInfo: String = "",
) {
    companion object {
        fun from(o: JSONObject) = SafetyPhoto(
            subType = o.str("sub_type"),
            viewUrl = o.str("view_url"),
            address = o.str("address"),
            waterInfo = o.str("water_info"),
        )
    }
}

data class SafetyDetail(
    val header: SafetyRecord,
    val photos: List<SafetyPhoto>,
    val canAppend: Boolean = false,
    val appendEnabled: Boolean = false,
    val appendDays: Int = 0,
    val appendDeadline: Long = 0L,
) {
    companion object {
        fun from(o: JSONObject?) = SafetyDetail(
            header = SafetyRecord.from(o?.obj("header") ?: JSONObject()),
            photos = o?.arr("photos")?.map(SafetyPhoto::from) ?: emptyList(),
            canAppend = o?.bool("can_append") == true,
            appendEnabled = o?.bool("append_enabled") == true,
            appendDays = o?.integer("append_days") ?: 0,
            appendDeadline = o?.longNum("append_deadline") ?: 0L,
        )
    }
}

/** 选项字典（safety/options、project/list 等） */
data class OptionItem(val id: Int = 0, val value: String = "", val sort: Int = 0) {
    companion object {
        fun from(o: JSONObject) = OptionItem(o.integer("id"), o.str("value", o.str("name")), o.integer("sort"))
    }
}

/** 数据看板（dashboard） */
data class DashboardInfo(
    val myToday: Int = 0,
    val my7day: List<OptionItem> = emptyList(),
    val teamToday: Int = 0,
    val inTeam: Boolean = false,
    val isSuper: Boolean = false,
    val global: JSONObject? = null,
) {
    companion object {
        fun from(o: JSONObject?) = DashboardInfo(
            myToday = o?.integer("my_today") ?: 0,
            my7day = o?.arr("my_7day")?.map {
                OptionItem(value = it.str("date"), id = it.integer("count"))
            } ?: emptyList(),
            teamToday = o?.integer("team_today") ?: 0,
            inTeam = o?.bool("in_team") == true,
            isSuper = o?.bool("is_super") == true,
            global = o?.obj("global"),
        )
    }
}

/** 云模板（template/list） */
data class CloudTemplate(
    val id: Int = 0,
    val templateName: String = "",
    val templateConfig: String = "",
    val previewUrl: String = "",
    val bgColor: Int = -1,
    val category: String = "",
    val isPublic: Boolean = false,
    val status: Int = 1,
    val createTime: Long = 0L,
) {
    companion object {
        fun from(o: JSONObject) = CloudTemplate(
            id = o.integer("id"),
            templateName = o.str("template_name"),
            templateConfig = o.str("template_config"),
            previewUrl = o.str("preview_url"),
            bgColor = o.integer("bg_color", -1),
            category = o.str("category"),
            isPublic = o.bool("is_public"),
            status = o.integer("status", 1),
            createTime = o.longNum("create_time"),
        )
    }
}

/** 离线上传队列任务（兼容旧版 files/upload_queue.json） */
data class UploadTask(
    val id: String = UUID.randomUUID().toString(),
    val wmPath: String = "",
    val originPath: String = "",
    val teamId: Int = 0,
    val projectId: Int = 0,
    val mediaType: Int = 1,
    val waterInfo: String = "",
    val address: String = "",
    val lng: String = "",
    val lat: String = "",
    val weather: String = "",
    val status: String = "pending",
    val createdAt: Long = System.currentTimeMillis(),
    val attempts: Int = 0,
    val source: String = "",
    val mediaId: Int = 0,
    val safetyBatchId: String = "",
    val safetySubType: String = "",
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("wmPath", wmPath)
        put("originPath", originPath)
        put("teamId", teamId)
        put("projectId", projectId)
        put("mediaType", mediaType)
        put("waterInfo", waterInfo)
        put("address", address)
        put("lng", lng)
        put("lat", lat)
        put("weather", weather)
        put("status", status)
        put("createdAt", createdAt)
        put("attempts", attempts)
        put("source", source)
        put("mediaId", mediaId)
        put("safetyBatchId", safetyBatchId)
        put("safetySubType", safetySubType)
    }

    companion object {
        fun from(o: JSONObject) = UploadTask(
            id = o.str("id", UUID.randomUUID().toString()),
            wmPath = o.str("wmPath"),
            originPath = o.str("originPath"),
            teamId = o.integer("teamId"),
            projectId = o.integer("projectId"),
            mediaType = o.integer("mediaType", 1),
            waterInfo = o.str("waterInfo"),
            address = o.str("address"),
            lng = o.str("lng"),
            lat = o.str("lat"),
            weather = o.str("weather"),
            status = o.str("status", "pending"),
            createdAt = o.longNum("createdAt"),
            attempts = o.integer("attempts"),
            source = o.str("source"),
            mediaId = o.integer("mediaId"),
            safetyBatchId = o.str("safetyBatchId"),
            safetySubType = o.str("safetySubType"),
        )
    }
}

/** 基站坐标数据（/api/v1/station/list|points，WGS-84 经纬度） */
data class BaseStation(
    val id: Int = 0,
    val name: String = "",
    val longitude: String = "",
    val latitude: String = "",
    val remark: String = "",
) {
    val latDouble: Double? get() = latitude.toDoubleOrNull()?.takeIf { it != 0.0 }
    val lngDouble: Double? get() = longitude.toDoubleOrNull()?.takeIf { it != 0.0 }
    companion object {
        fun from(o: JSONObject) = BaseStation(
            id = o.integer("id"),
            name = o.str("name"),
            longitude = o.str("longitude"),
            latitude = o.str("latitude"),
            remark = o.str("remark"),
        )
        fun listFrom(resp: ApiResponse): List<BaseStation> =
            (resp.dataArray?.objects() ?: resp.data?.optJSONArray("list")?.objects() ?: emptyList())
                .map { from(it) }
    }
}
