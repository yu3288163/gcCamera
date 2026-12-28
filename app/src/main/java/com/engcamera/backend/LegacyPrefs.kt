package com.engcamera.backend

import android.content.Context

/**
 * 旧版水印相机（com.sy.camera）的 SharedPreferences 兼容层。
 * 包名保持一致后，覆盖安装可直接读取旧版登录后保存的 token、服务器地址、团队等状态，
 * 不需要用户重新登录或重新配置。
 */
object LegacyPrefs {
    private const val NAME = "camera_prefs"

    fun prefs(context: Context) =
        context.getSharedPreferences(NAME, Context.MODE_PRIVATE)

    fun getString(context: Context, key: String, def: String = ""): String =
        prefs(context).getString(key, def) ?: def

    fun getInt(context: Context, key: String, def: Int = 0): Int =
        prefs(context).getInt(key, def)

    fun getLong(context: Context, key: String, def: Long = 0L): Long =
        prefs(context).getLong(key, def)

    fun getBoolean(context: Context, key: String, def: Boolean = false): Boolean =
        prefs(context).getBoolean(key, def)

    fun putString(context: Context, key: String, value: String) {
        prefs(context).edit().putString(key, value).apply()
    }

    fun putInt(context: Context, key: String, value: Int) {
        prefs(context).edit().putInt(key, value).apply()
    }

    fun putBoolean(context: Context, key: String, value: Boolean) {
        prefs(context).edit().putBoolean(key, value).apply()
    }

    fun remove(context: Context, key: String) {
        prefs(context).edit().remove(key).apply()
    }

    fun allKeys(context: Context): Set<String> = prefs(context).all.keys
}
