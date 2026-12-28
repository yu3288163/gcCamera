package com.engcamera.backend

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/**
 * 离线登录快照层（按「账号 + 线路」隔离）。
 *
 * 断网/后台不可达时，App 仍可使用上次成功同步的登录身份、团队列表、
 * team/detail（水印模板 + 项目档案 + 必填项）与字典候选正常拍照；
 * 只有上传动作暂时入队，待网络恢复后自动续传。
 *
 * 注意：这里只缓存只读快照，不保存密码，也不触碰上传队列（队列按账号独立分槽）。
 */
object OfflineCache {
    private const val ROOT = "offline"
    private const val DICT_TTL_MS = 7L * 24 * 60 * 60 * 1000

    /** 当前账号+线路的稳定隔离键；未登录返回空串 */
    fun accountKey(context: Context): String {
        if (!ApiClient.isLoggedIn()) return ""
        val parts = mutableListOf<String>()
        LegacyPrefs.getString(context, "phone").takeIf { it.isNotBlank() }?.let { parts.add("p:$it") }
        val uid = LegacyPrefs.getInt(context, "user_id", 0)
        if (uid > 0) parts.add("u:$uid")
        parts.add("s:${ApiClient.getBaseUrl()}")
        if (parts.size == 1) parts.add("t:${ApiClient.token()}")
        return md5(parts.joinToString("|")).take(16)
    }

    private fun md5(s: String): String {
        val bytes = MessageDigest.getInstance("MD5").digest(s.toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }

    private fun accountDir(context: Context): File? {
        val key = accountKey(context)
        if (key.isBlank()) return null
        return File(File(context.filesDir, ROOT), key).apply { mkdirs() }
    }

    private fun file(context: Context, name: String): File? =
        accountDir(context)?.let { File(it, name) }

    private fun readJson(f: File?): JSONObject? {
        if (f == null || !f.isFile) return null
        return runCatching { JSONObject(f.readText(Charsets.UTF_8)) }.getOrNull()
    }

    private fun writeJson(f: File?, json: JSONObject) {
        if (f == null) return
        runCatching {
            f.parentFile?.mkdirs()
            f.writeText(json.toString(), Charsets.UTF_8)
        }
    }

    // ---------- 登录身份 ----------

    @Synchronized
    fun saveProfile(context: Context, user: UserInfo) {
        writeJson(file(context, "profile.json"), user.toJson())
    }

    @Synchronized
    fun loadProfile(context: Context): UserInfo? =
        readJson(file(context, "profile.json"))?.let { UserInfo.from(it) }

    // ---------- 团队列表（含 template_config） ----------

    @Synchronized
    fun saveTeams(context: Context, teams: List<TeamInfo>) {
        val arr = JSONArray()
        teams.forEach { arr.put(it.toJson()) }
        writeJson(file(context, "teams.json"), JSONObject().put("list", arr))
    }

    @Synchronized
    fun loadTeams(context: Context): List<TeamInfo> {
        val arr = readJson(file(context, "teams.json"))?.optJSONArray("list") ?: return emptyList()
        return (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }.map(TeamInfo::from)
    }

    // ---------- team/detail 原始响应（模板配置 + 项目档案 + 必填项来源） ----------

    @Synchronized
    fun saveTeamDetail(context: Context, teamId: Int, data: JSONObject) {
        if (teamId <= 0) return
        writeJson(file(context, "team_$teamId.json"), data)
    }

    @Synchronized
    fun loadTeamDetail(context: Context, teamId: Int): JSONObject? {
        if (teamId <= 0) return null
        return readJson(file(context, "team_$teamId.json"))
    }

    // ---------- 字典候选（站点/段落、字段选项、项目字段库、项目列表） ----------

    @Synchronized
    fun saveDict(context: Context, key: String, values: List<String>) {
        val arr = JSONArray()
        values.forEach { arr.put(it) }
        writeJson(
            file(context, "dict_${md5(key)}.json"),
            JSONObject().put("t", System.currentTimeMillis()).put("v", arr),
        )
    }

    @Synchronized
    fun loadDict(context: Context, key: String, maxAgeMs: Long = DICT_TTL_MS): List<String> {
        val o = readJson(file(context, "dict_${md5(key)}.json")) ?: return emptyList()
        if (System.currentTimeMillis() - o.optLong("t", 0L) > maxAgeMs) return emptyList()
        val arr = o.optJSONArray("v") ?: return emptyList()
        return (0 until arr.length()).mapNotNull { arr.optString(it).takeIf { s -> s.isNotBlank() } }
    }

    /** 保存 JSON 数组快照（project_field/list、project/list 等） */
    @Synchronized
    fun saveArray(context: Context, key: String, arr: JSONArray) {
        writeJson(
            file(context, "arr_${md5(key)}.json"),
            JSONObject().put("t", System.currentTimeMillis()).put("v", arr),
        )
    }

    @Synchronized
    fun loadArray(context: Context, key: String, maxAgeMs: Long = DICT_TTL_MS): JSONArray? {
        val o = readJson(file(context, "arr_${md5(key)}.json")) ?: return null
        if (System.currentTimeMillis() - o.optLong("t", 0L) > maxAgeMs) return null
        return o.optJSONArray("v")
    }

    /** 清理当前账号快照（退出登录 / 401 / 402 调用；不影响按账号分槽的待传队列） */
    @Synchronized
    fun clearAccount(context: Context) {
        val dir = accountDir(context) ?: return
        runCatching {
            dir.listFiles()?.forEach { f -> if (f.isFile) f.delete() }
            File(dir, "dict").listFiles()?.forEach { f -> if (f.isFile) f.delete() }
        }
    }

    private fun UserInfo.toJson(): JSONObject = JSONObject().apply {
        put("user_id", userId)
        put("phone", phone)
        put("nickname", nickname)
        put("avatar", avatar)
        put("storage_used", storageUsed)
        put("can_query_antifake", if (canQueryAntifake) 1 else 0)
        put("can_safety_disclosure", if (canSafetyDisclosure) 1 else 0)
        put("can_view_safety", if (canViewSafety) 1 else 0)
        put("can_view_dashboard", if (canViewDashboard) 1 else 0)
        put("is_super_admin", if (isSuperAdmin) 1 else 0)
    }

    private fun TeamInfo.toJson(): JSONObject = JSONObject().apply {
        put("id", teamId)
        put("team_name", teamName)
        put("team_desc", teamDesc)
        put("my_role", role)
        put("role_name", roleName)
        put("member_count", memberCount)
        put("template_config", templateConfig)
        put("field_permissions", fieldPermissions)
        put("create_time", createTime)
    }
}
