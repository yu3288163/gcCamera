package com.sy.camera.utils;

import android.graphics.Color;

import com.sy.camera.model.PresetTemplate;
import com.sy.camera.widget.WatermarkView;

import java.util.ArrayList;
import java.util.List;

/**
 * 预置模板注册表：本地内置全部预置水印模板（对标今日水印相机模板库）。
 *
 * 分类：通用 / 考勤打卡 / 工程记录 / 现场拍照（首批）。
 * 预置模板不依赖服务端，离线可用；用户自定义的命名模板在「通用」分类展示。
 */
public class PresetTemplates {

    public static final String CAT_GENERAL = "general";
    public static final String CAT_ATTENDANCE = "attendance";
    public static final String CAT_ENGINEERING = "engineering";
    public static final String CAT_SITE = "site";

    /** 分类 Tab 展示顺序 */
    public static final String[] CATEGORY_KEYS = {CAT_GENERAL, CAT_ATTENDANCE, CAT_ENGINEERING, CAT_SITE};
    public static final String[] CATEGORY_NAMES = {"通用模板", "考勤打卡", "工程记录", "现场拍照"};

    /** 默认水印：「工作记录」蓝头卡片（工作区域 / 工作内容 / 拍摄时间） */
    public static final String DEFAULT_PRESET_ID = "gc_gzjl";

    // ---- 参考截图取色 ----
    private static final int GRAY_CARD   = Color.parseColor("#8B92A2"); // 考勤灰卡
    private static final int DARK_CARD   = Color.parseColor("#4A4A4A"); // 自定义深灰卡
    private static final int GREEN_BADGE = Color.parseColor("#2FBF71"); // 打卡绿徽章
    private static final int BLUE_HEADER = Color.parseColor("#3D7EEC"); // 工程记录蓝
    private static final int NAVY_HEADER = Color.parseColor("#3F4A6E"); // 工作记录深蓝
    private static final int GREEN_HEADER= Color.parseColor("#3FA97B"); // 设备巡检绿
    private static final int GRAY_HEADER = Color.parseColor("#6E7B8B"); // 巡检维修灰
    private static final int RED_HEADER  = Color.parseColor("#E4554C"); // 故障维修红
    private static final int DUTY_BLUE   = Color.parseColor("#3B82F6"); // 值班巡检蓝
    private static final int FIRE_RED    = Color.parseColor("#D7263D"); // 消防巡检红
    private static final int SITE_YELLOW = Color.parseColor("#F2B90D"); // 施工现场黄
    private static final int BODY_WHITE  = Color.parseColor("#FFFFFF");
    private static final int BODY_GRAY   = Color.parseColor("#EFF1F5");
    private static final int WHITE       = Color.parseColor("#FFFFFF");
    private static final int BLACK       = Color.parseColor("#222222");

    private static final List<PresetTemplate> PRESETS = new ArrayList<>();

    static {
        // ==================== 考勤打卡（大时间族） ====================
        PRESETS.add(new PresetTemplate("kq_dk2", "考勤打卡2", CAT_ATTENDANCE,
                WatermarkView.TPL_PRESET_BIGTIME, "badge_bigtime",
                GREEN_BADGE, GRAY_CARD, WHITE, "✓ 打卡",
                new PresetTemplate.Field[]{}));

        PRESETS.add(new PresetTemplate("kq_ty2", "通用打卡2", CAT_ATTENDANCE,
                WatermarkView.TPL_PRESET_BIGTIME, "pill_bigtime",
                GRAY_CARD, GRAY_CARD, WHITE, "",
                new PresetTemplate.Field[]{
                        new PresetTemplate.Field(PresetTemplate.F_TEXT, "打卡人", "张珊珊")}));

        PRESETS.add(new PresetTemplate("kq_ty1", "通用打卡1", CAT_ATTENDANCE,
                WatermarkView.TPL_PRESET_BIGTIME, "vline_bigtime",
                GRAY_CARD, GRAY_CARD, WHITE, "",
                new PresetTemplate.Field[]{
                        new PresetTemplate.Field(PresetTemplate.F_TEXT, "姓名", "张珊珊")}));

        PRESETS.add(new PresetTemplate("kq_qd", "签到打卡", CAT_ATTENDANCE,
                WatermarkView.TPL_PRESET_BIGTIME, "split_bigtime",
                GRAY_CARD, GRAY_CARD, WHITE, "签到打卡",
                new PresetTemplate.Field[]{
                        new PresetTemplate.Field(PresetTemplate.F_TEXT, "签到人", "小张")}));

        PRESETS.add(new PresetTemplate("kq_zdy1", "自定义水印1", CAT_ATTENDANCE,
                WatermarkView.TPL_PRESET_BIGTIME, "vline_rows",
                Color.parseColor("#F5C518"), DARK_CARD, WHITE, "",
                new PresetTemplate.Field[]{
                        new PresetTemplate.Field(PresetTemplate.F_TEXT, "标题", "自定义文字")}));

        PRESETS.add(new PresetTemplate("kq_zdy2", "自定义水印2", CAT_ATTENDANCE,
                WatermarkView.TPL_PRESET_BIGTIME, "split_bigtime2",
                DARK_CARD, DARK_CARD, WHITE, "",
                new PresetTemplate.Field[]{}));

        // ==================== 工程记录 ====================
        PRESETS.add(new PresetTemplate("gc_gcjl", "工程记录", CAT_ENGINEERING,
                WatermarkView.TPL_PRESET_HEADER, "header_rows",
                BLUE_HEADER, BODY_WHITE, BLACK, "工程记录",
                new PresetTemplate.Field[]{
                        new PresetTemplate.Field(PresetTemplate.F_TEXT, "施工内容", "混凝土浇筑"),
                        new PresetTemplate.Field(PresetTemplate.F_DATETIME, "拍摄时间", ""),
                        new PresetTemplate.Field(PresetTemplate.F_ENV, "", "")}));

        PRESETS.add(new PresetTemplate("gc_gzjl", "工作记录", CAT_ENGINEERING,
                WatermarkView.TPL_PRESET_HEADER, "header_rows",
                BLUE_HEADER, BODY_GRAY, BLACK, "工作记录",
                new PresetTemplate.Field[]{
                        new PresetTemplate.Field(PresetTemplate.F_TEXT, "工作区域", "一号区域"),
                        new PresetTemplate.Field(PresetTemplate.F_TEXT, "工作内容", "日常巡查"),
                        new PresetTemplate.Field(PresetTemplate.F_DATETIME, "拍摄时间", "")}));

        PRESETS.add(new PresetTemplate("gc_sbxj", "巡检维护", CAT_ENGINEERING,
                WatermarkView.TPL_PRESET_HEADER, "header_rows_footer",
                GREEN_HEADER, BODY_WHITE, BLACK, "设备巡检维护",
                new PresetTemplate.Field[]{
                        new PresetTemplate.Field(PresetTemplate.F_TEXT, "设备名称", "设备A"),
                        new PresetTemplate.Field(PresetTemplate.F_TEXT, "巡检人", "默认"),
                        new PresetTemplate.Field(PresetTemplate.F_DATETIME, "拍摄时间", ""),
                        new PresetTemplate.Field(PresetTemplate.F_TEXT, "单位名称", "默认文本")}));

        PRESETS.add(new PresetTemplate("gc_sgxc", "施工现场", CAT_ENGINEERING,
                WatermarkView.TPL_PRESET_FULLCOLOR, "full_bigtime",
                SITE_YELLOW, SITE_YELLOW, BLACK, "施工现场",
                new PresetTemplate.Field[]{}));

        PRESETS.add(new PresetTemplate("gc_xjwx", "巡检维修", CAT_ENGINEERING,
                WatermarkView.TPL_PRESET_ICONROWS, "iconrows",
                GRAY_HEADER, BODY_GRAY, BLACK, "巡检维修",
                new PresetTemplate.Field[]{
                        new PresetTemplate.Field(PresetTemplate.F_TEXT, "拍摄人", "自定义文字"),
                        new PresetTemplate.Field(PresetTemplate.F_DATETIME, "拍摄时间", ""),
                        new PresetTemplate.Field(PresetTemplate.F_TEXT, "工作记录", "工作记录 工作区域 工作内容")}));

        PRESETS.add(new PresetTemplate("gc_gzwx", "故障维修", CAT_ENGINEERING,
                WatermarkView.TPL_PRESET_ICONROWS, "iconrows",
                RED_HEADER, BODY_GRAY, BLACK, "故障维修",
                new PresetTemplate.Field[]{
                        new PresetTemplate.Field(PresetTemplate.F_TEXT, "拍摄人", "自定义文字"),
                        new PresetTemplate.Field(PresetTemplate.F_DATETIME, "拍摄时间", ""),
                        new PresetTemplate.Field(PresetTemplate.F_TEXT, "工作记录", "工作记录 工作区域 工作内容")}));

        PRESETS.add(new PresetTemplate("gc_zbxj", "值班巡检", CAT_ENGINEERING,
                WatermarkView.TPL_PRESET_ICONROWS, "iconrows",
                DUTY_BLUE, BODY_GRAY, BLACK, "值班巡检",
                new PresetTemplate.Field[]{
                        new PresetTemplate.Field(PresetTemplate.F_TEXT, "拍摄人", "自定义文字"),
                        new PresetTemplate.Field(PresetTemplate.F_DATETIME, "拍摄时间", ""),
                        new PresetTemplate.Field(PresetTemplate.F_TEXT, "工作记录", "工作记录 工作区域 工作内容")}));

        PRESETS.add(new PresetTemplate("gc_xfxj", "消防巡检", CAT_ENGINEERING,
                WatermarkView.TPL_PRESET_FULLCOLOR, "fire_inspect",
                FIRE_RED, FIRE_RED, WHITE, "消防巡检",
                new PresetTemplate.Field[]{
                        new PresetTemplate.Field(PresetTemplate.F_TEXT, "巡检区域", "自定义文字"),
                        new PresetTemplate.Field(PresetTemplate.F_TEXT, "维修人员", "自定义文字"),
                        new PresetTemplate.Field(PresetTemplate.F_TEXT, "地点", "自定义文字"),
                        new PresetTemplate.Field(PresetTemplate.F_TEXT, "备注", "自定义文字")}));

        // ==================== 通用模板（高亮备注系列，参考今日水印截图） ====================
        PRESETS.add(new PresetTemplate("ty_bz_hl", "高亮备注", CAT_GENERAL,
                WatermarkView.TPL_PRESET_BIGTIME, "badge_bigtime_highlight",
                GRAY_CARD, GRAY_CARD, WHITE, "打卡",
                new PresetTemplate.Field[]{
                        new PresetTemplate.Field(PresetTemplate.F_TEXT, "", "上班打卡")}));

        PRESETS.add(new PresetTemplate("ty_gc_hl", "工程高亮水印", CAT_GENERAL,
                WatermarkView.TPL_PRESET_HEADER, "header_rows_highlight",
                BLUE_HEADER, BODY_WHITE, BLACK, "工程记录",
                new PresetTemplate.Field[]{
                        new PresetTemplate.Field(PresetTemplate.F_DATETIME, "拍摄时间", ""),
                        new PresetTemplate.Field(PresetTemplate.F_TEXT, "备注", "请输入内容...")}));

        PRESETS.add(new PresetTemplate("ty_zdy_hl", "自定义备注高亮", CAT_GENERAL,
                WatermarkView.TPL_PRESET_HEADER, "header_top_highlight",
                DARK_CARD, DARK_CARD, WHITE, "",
                new PresetTemplate.Field[]{
                        new PresetTemplate.Field(PresetTemplate.F_TEXT, "备注", "高亮内容..."),
                        new PresetTemplate.Field(PresetTemplate.F_DATETIME, "拍摄时间", ""),
                        new PresetTemplate.Field(PresetTemplate.F_LOCATION, "地点", "")}));

        PRESETS.add(new PresetTemplate("ty_kq_hl", "考勤高亮水印", CAT_GENERAL,
                WatermarkView.TPL_PRESET_BIGTIME, "badge_bigtime_highlight",
                GRAY_CARD, GRAY_CARD, WHITE, "打卡",
                new PresetTemplate.Field[]{
                        new PresetTemplate.Field(PresetTemplate.F_TEXT, "备注", "高亮内容...")}));

        PRESETS.add(new PresetTemplate("ty_spr_hl", "拍摄人高亮", CAT_GENERAL,
                WatermarkView.TPL_PRESET_CENTER, "center_highlight",
                GRAY_CARD, GRAY_CARD, WHITE, "",
                new PresetTemplate.Field[]{
                        new PresetTemplate.Field(PresetTemplate.F_DATETIME, "拍摄时间", ""),
                        new PresetTemplate.Field(PresetTemplate.F_LOCATION, "地点", ""),
                        new PresetTemplate.Field(PresetTemplate.F_TEXT, "拍摄人", "高亮内容...")}));

        PRESETS.add(new PresetTemplate("ty_gzjl_hl", "工作记录高亮", CAT_GENERAL,
                WatermarkView.TPL_PRESET_HEADER, "header_rows_highlight",
                NAVY_HEADER, BODY_GRAY, BLACK, "工作记录",
                new PresetTemplate.Field[]{
                        new PresetTemplate.Field(PresetTemplate.F_DATETIME, "拍摄时间", ""),
                        new PresetTemplate.Field(PresetTemplate.F_LOCATION, "地点", ""),
                        new PresetTemplate.Field(PresetTemplate.F_TEXT, "备注", "请输入内容...")}));

        // ==================== 现场拍照（居中大字半透明水印，透明度/字号后台可调） ====================
        PRESETS.add(new PresetTemplate("xc_xcps1", "现场拍摄1", CAT_SITE,
                WatermarkView.TPL_PRESET_CENTER, "center_title",
                GRAY_CARD, GRAY_CARD, WHITE, "现场拍摄",
                new PresetTemplate.Field[]{
                        new PresetTemplate.Field(PresetTemplate.F_LNG, "经度", ""),
                        new PresetTemplate.Field(PresetTemplate.F_DATETIME_S, "时间", "")}));

        PRESETS.add(new PresetTemplate("xc_xcps", "现场拍照", CAT_SITE,
                WatermarkView.TPL_PRESET_CENTER, "center_title",
                GRAY_CARD, GRAY_CARD, WHITE, "现场拍照",
                new PresetTemplate.Field[]{
                        new PresetTemplate.Field(PresetTemplate.F_LNG, "经度", ""),
                        new PresetTemplate.Field(PresetTemplate.F_DATETIME_S, "时间", "")}));

        PRESETS.add(new PresetTemplate("xc_fdt", "防盗图水印", CAT_SITE,
                WatermarkView.TPL_PRESET_ANTITHEFT, "antitheft",
                GRAY_CARD, GRAY_CARD, WHITE, "",
                new PresetTemplate.Field[]{
                        new PresetTemplate.Field(PresetTemplate.F_TEXT, "平铺文字", "现场拍摄  盗图必究")}));
    }

    /** 全部预置模板 */
    public static List<PresetTemplate> all() {
        return PRESETS;
    }

    /** 按分类取预置模板（通用分类没有预置项，返回空） */
    public static List<PresetTemplate> byCategory(String category) {
        List<PresetTemplate> out = new ArrayList<>();
        for (PresetTemplate p : PRESETS) {
            if (p.category.equals(category)) out.add(p);
        }
        return out;
    }

    /** 按 id 查找，找不到返回 null */
    public static PresetTemplate byId(String id) {
        if (id == null) return null;
        for (PresetTemplate p : PRESETS) {
            if (p.id.equals(id)) return p;
        }
        return null;
    }

    public static String categoryName(String key) {
        for (int i = 0; i < CATEGORY_KEYS.length; i++) {
            if (CATEGORY_KEYS[i].equals(key)) return CATEGORY_NAMES[i];
        }
        return key;
    }
}
