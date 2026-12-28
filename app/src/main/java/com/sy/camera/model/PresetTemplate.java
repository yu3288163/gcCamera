package com.sy.camera.model;

/**
 * 预置水印模板定义（本地内置，无需服务端下发）。
 *
 * 一个预置模板 = 视觉样式（tplType + layout 变体 + 配色）+ 字段槽位列表。
 * 字段槽位分两类：
 *   - 自动数据：时间/日期/星期/地点/经纬度/天气/海拔/方位角等，绘制时从 WatermarkView 实时数据取值；
 *   - 文本：用户可编辑的自定义文字（如 巡检人/施工内容），默认值 def，
 *     用户修改后的值持久化在 PrefsUtil（key 见 presetFieldKey）。
 */
public class PresetTemplate {

    // ---- 字段槽位类型 ----
    public static final int F_TIME = 0;        // 时间 11:30
    public static final int F_DATE = 1;        // 日期 2021-09-15
    public static final int F_WEEK = 2;        // 星期 星期三
    public static final int F_DATETIME = 3;    // 日期+时间 2021-09-15 11:30
    public static final int F_LOCATION = 4;    // 地址（已简化）
    public static final int F_LATLNG = 5;      // 经纬度
    public static final int F_WEATHER = 6;     // 天气
    public static final int F_ALTITUDE = 7;    // 海拔
    public static final int F_BEARING = 8;     // 方位角
    public static final int F_LNG = 9;         // 仅经度
    public static final int F_DATETIME_S = 10; // 日期+时间（含秒）
    public static final int F_TEXT = 11;       // 用户自定义文本
    public static final int F_ENV = 12;        // 环境组合行：经纬度，天气，海拔，方位角
    public static final int F_DATE_CN = 13;    // 中文日期 2023年10月20日
    public static final int F_DATEWEEK_CN = 14;// 中文日期+星期 2023年10月13日 星期五
    public static final int F_CITY = 15;       // 仅城市（地址的第一段或简化地址）
    public static final int F_LAT = 16;        // 仅纬度

    public static class Field {
        public final int type;
        public final String label;   // 行标签（可为空串）
        public final String def;     // F_TEXT 的默认文本
        /** 持久化槽位索引：F_TEXT 字段的值存在 PresetTemplate.presetFieldKey(slot)。
         *  -1 表示未指定，绘制时回退使用当前数组下标（兼容旧数据）。 */
        public int slot = -1;

        public Field(int type, String label, String def) {
            this.type = type;
            this.label = label == null ? "" : label;
            this.def = def == null ? "" : def;
        }
    }

    public final String id;         // 唯一标识，如 "kq_dk2"
    public final String name;       // 展示名，如 "考勤打卡2"
    public final String category;   // 分类，见 PresetTemplates.CAT_*
    public final int tplType;       // WatermarkView.TPL_PRESET_*
    public final String layout;     // 族内布局变体
    public final int themeColor;    // 主题色（标题栏/徽章/整卡），ARGB
    public final int bodyColor;     // 卡身颜色，ARGB
    public final int textColor;     // 主文字色，ARGB
    public final String title;      // 标题/徽章文字（可为空）
    public final Field[] fields;    // 字段槽位
    public final int bgColor;       // 模板背景色 ARGB；-1 表示未单独设置（回落 bodyColor）
    public final int bgAlpha;       // 背景透明度 0-100，100=完全不透明
    public final boolean showLocation; // 是否显示地点
    public final boolean showLatLng;   // 是否显示经纬度
    public final boolean enabled;      // 后台是否启用；本地内置模板默认 true

    /** 旧构造器：背景色回落卡身色、不透明度默认 100；默认显示经纬度（用户可手动关闭水印显示）；启用默认 true */
    public PresetTemplate(String id, String name, String category, int tplType, String layout,
                          int themeColor, int bodyColor, int textColor, String title, Field[] fields) {
        this(id, name, category, tplType, layout, themeColor, bodyColor, textColor, title, fields, -1, 100, false, true, true);
    }

    public PresetTemplate(String id, String name, String category, int tplType, String layout,
                          int themeColor, int bodyColor, int textColor, String title, Field[] fields,
                          int bgColor, int bgAlpha) {
        this(id, name, category, tplType, layout, themeColor, bodyColor, textColor, title, fields, bgColor, bgAlpha, false, true, true);
    }

    public PresetTemplate(String id, String name, String category, int tplType, String layout,
                          int themeColor, int bodyColor, int textColor, String title, Field[] fields,
                          int bgColor, int bgAlpha, boolean showLocation, boolean showLatLng) {
        this(id, name, category, tplType, layout, themeColor, bodyColor, textColor, title, fields, bgColor, bgAlpha, showLocation, showLatLng, true);
    }

    public PresetTemplate(String id, String name, String category, int tplType, String layout,
                          int themeColor, int bodyColor, int textColor, String title, Field[] fields,
                          int bgColor, int bgAlpha, boolean showLocation, boolean showLatLng, boolean enabled) {
        this.id = id;
        this.name = name;
        this.category = category;
        this.tplType = tplType;
        this.layout = layout;
        this.themeColor = themeColor;
        this.bodyColor = bodyColor;
        this.textColor = textColor;
        this.title = title == null ? "" : title;
        this.fields = fields == null ? new Field[0] : fields;
        this.bgColor = bgColor;
        this.bgAlpha = bgAlpha;
        this.showLocation = showLocation;
        this.showLatLng = showLatLng;
        this.enabled = enabled;
    }

    /** 用户自定义文本字段的持久化 key */
    public String presetFieldKey(int slotIndex) {
        return "wm_preset_f_" + id + "_" + slotIndex;
    }

    /** 用户在 App 端添加的自定义字段标签列表（JSON 数组）的持久化 key */
    public String presetExtraKey() {
        return "wm_preset_extra_" + id;
    }
}
