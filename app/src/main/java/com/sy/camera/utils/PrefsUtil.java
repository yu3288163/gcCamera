package com.sy.camera.utils;

import android.content.Context;
import android.content.SharedPreferences;
import com.sy.camera.CameraApp;

public class PrefsUtil {
    private static final String NAME = "camera_prefs";
    private static SharedPreferences getPrefs() {
        return CameraApp.getContext().getSharedPreferences(NAME, Context.MODE_PRIVATE);
    }

    public static void putString(String key, String val) {
        getPrefs().edit().putString(key, val).apply();
    }
    public static String getString(String key, String def) {
        return getPrefs().getString(key, def);
    }
    public static void putInt(String key, int val) {
        getPrefs().edit().putInt(key, val).apply();
    }
    public static int getInt(String key, int def) {
        return getPrefs().getInt(key, def);
    }
    public static void putFloat(String key, float val) {
        getPrefs().edit().putFloat(key, val).apply();
    }
    public static float getFloat(String key, float def) {
        return getPrefs().getFloat(key, def);
    }
    public static void putBoolean(String key, boolean val) {
        getPrefs().edit().putBoolean(key, val).apply();
    }
    public static boolean getBoolean(String key, boolean def) {
        return getPrefs().getBoolean(key, def);
    }
    public static boolean contains(String key) {
        return getPrefs().contains(key);
    }
    public static void remove(String key) {
        getPrefs().edit().remove(key).apply();
    }

    /** 全量键名（诊断用，只读） */
    public static java.util.Set<String> getAllKeys() {
        return getPrefs().getAll().keySet();
    }

    public static void clear() {
        getPrefs().edit().clear().apply();
    }
}
