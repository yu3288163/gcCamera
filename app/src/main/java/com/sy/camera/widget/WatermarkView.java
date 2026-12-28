package com.sy.camera.widget;

import android.content.Context;
import android.graphics.Bitmap;
import android.provider.Settings;
import android.util.Log;

import com.sy.camera.model.PresetTemplate;
import com.sy.camera.utils.PrefsUtil;
import com.sy.camera.utils.TimeSource;
import com.sy.camera.utils.AntiFakeCode;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.text.TextUtils;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * 水印视图（对标"今日相机"紧凑水印风格）
 *
 * 参考截图3（今日相机实际效果）：水印区域约占图片左下角 1/5~1/4，
 * 字体较小、排列紧凑，左对齐表格形式。
 *
 * 与之前版本的主要区别：
 *   - 基准单位从 w/360f 缩小到 w/520f（整体缩小约 30%）
 *   - 所有字体缩小 35-45%
 *   - 卡片宽度从 230u 缩到 180u
 *   - 行高更紧凑
 */
public class WatermarkView extends View {

    public static final int TPL_NONE = 0;
    public static final int TPL_TIME = 1;
    public static final int TPL_PROJECT = 2;
    public static final int TPL_ATTENDANCE = 3;
    public static final int TPL_CUSTOM = 4;
    public static final int TPL_DATE = 5;

    // ==================== 预置模板类型（模板库设计款） ====================
    public static final int TPL_PRESET_BIGTIME = 6;    // 大时间卡片族（考勤打卡）
    public static final int TPL_PRESET_HEADER = 7;     // 彩色标题栏卡片族（工程记录）
    public static final int TPL_PRESET_ICONROWS = 8;   // 图标行卡片族（巡检维修）
    public static final int TPL_PRESET_FULLCOLOR = 9;  // 整卡彩色族（施工现场/消防巡检）
    public static final int TPL_PRESET_SCENE = 10;     // 现场拍摄大标题族
    public static final int TPL_PRESET_ANTITHEFT = 11; // 防盗图斜铺水印族
    public static final int TPL_PRESET_CENTER = 12;    // 居中大字水印族（半透明，对标今日水印相机）

    /**
     * 安全交底内置水印模板。
     * 不进入模板菜单（不占用 VISIBLE_TEMPLATES），仅安全交底模式使用；
     * 渲染完全不依赖后台模板配置/预置模板/本地模板字段，只读取交底表单注入的内容。
     */
    public static final int TPL_SAFETY = 13;

    public static final String[] TPL_NAMES = {"无水印", "时间水印", "工程打卡", "考勤打卡", "自定义", "日期水印",
            "大时间打卡", "标题栏卡片", "图标行卡片", "彩色卡片", "现场拍摄", "防盗水印", "居中大字", "安全交底"};

    /** 是否预置模板（模板库中的设计款样式，由 PresetTemplate 驱动） */
    public static boolean isPresetTemplate(int tpl) {
        return tpl >= TPL_PRESET_BIGTIME && tpl <= TPL_PRESET_CENTER;
    }

    // ---- 居中大字水印：后台可调参数（system_config.wm_center_alpha / wm_center_scale）----
    /** 透明度百分比（0-100），默认 55；App 启动时从服务端拉取写入 Prefs */
    public static int centerAlphaPercent() {
        int v = PrefsUtil.getInt("wm_center_alpha", 55);
        return (v < 0) ? 0 : Math.min(100, v);
    }

    /** 字号倍率百分比（50-300），默认 100 */
    public static float centerScalePercent() {
        int v = PrefsUtil.getInt("wm_center_scale", 100);
        if (v < 20) v = 20;
        if (v > 400) v = 400;
        return v / 100f;
    }

    // ==================== 项目档案属性（水印自定义字段可绑定） ====================
    public static final String PA_PROJECT_NAME = "project_name";
    /** 动态字段名（后台 project_field 配置的中文名），不包括固定的「项目名称」 */
    private static final List<String> sProjectFieldNames = new ArrayList<>();

    /** 设置当前可用的项目字段名（CameraActivity 从后台拉取后注入） */
    public static void setProjectFieldNames(Collection<String> names) {
        sProjectFieldNames.clear();
        if (names != null) {
            for (String n : names) {
                if (n != null && !n.trim().isEmpty()) sProjectFieldNames.add(n.trim());
            }
        }
    }

    public static List<String> getProjectAttrKeys() {
        List<String> list = new ArrayList<>();
        list.add(PA_PROJECT_NAME);
        list.addAll(sProjectFieldNames);
        return list;
    }

    public static List<String> getProjectAttrLabels() {
        List<String> list = new ArrayList<>();
        list.add("项目名称");
        list.addAll(sProjectFieldNames);
        return list;
    }

    /** 属性 key → 后台 project 表 JSON 字段名（仅 project_name 映射到 name，动态字段直接就是字段名） */
    public static String attrJsonField(String attrKey) {
        if (PA_PROJECT_NAME.equals(attrKey)) return "name";
        return attrKey;
    }

    /**
     * 从项目对象里取属性值。project 为 /api/v1/project/list 返回的单条项目 JSON，
     * 包含 name（项目名称）和 attrs（动态字段值）。
     */
    public static String getProjectAttrValue(JSONObject project, String attrKey) {
        if (project == null || attrKey == null) return "";
        // 项目名称固定取项目根对象的 name
        if (PA_PROJECT_NAME.equals(attrKey)) {
            String v = project.optString("name", "");
            return v == null ? "" : v;
        }
        // 动态字段从 attrs 对象取
        JSONObject attrs = project.optJSONObject("attrs");
        if (attrs == null) return "";
        String v = attrs.optString(attrKey, "");
        return v == null ? "" : v;
    }

    /**
     * 解析水印自定义字段应绑定的项目属性 key。
     * 优先用显式 bind（模板定义时下拉选择）；否则按字段标签关键字匹配。
     * @return 属性 key，或 null（不绑定）
     */
    public static String matchProjectAttr(String label, String explicitBind) {
        if (explicitBind != null && !explicitBind.isEmpty()) {
            // 显式 bind 直接信任（含 project_name 与动态字段名）
            return explicitBind;
        }
        if (label == null) return null;
        String s = label.replaceAll("[\\s:：]", "");
        // 固定：项目名称
        if (s.contains("项目名称") || s.contains("项目名") || s.contains("工程名称") || s.contains("工程名")) {
            return PA_PROJECT_NAME;
        }
        // 动态字段：标签包含字段名即匹配
        for (String name : sProjectFieldNames) {
            if (s.contains(name)) return name;
        }
        return null;
    }

    /**
     * 菜单中实际展示（且可在拍照页循环切换）的模板顺序：
     * 移除【工程水印】【考勤水印】，且【自定义水印】调整到菜单最后一项。
     * 内部 TPL 常量保持不变（兼容历史字段/团队配置），仅 UI 与循环切换使用此顺序。
     */
    public static final int[] VISIBLE_TEMPLATES = {TPL_NONE, TPL_TIME, TPL_DATE, TPL_CUSTOM};

    /** 返回某模板在可见菜单中的序号（用于循环切换） */
    public static int visibleIndexOf(int tpl) {
        for (int i = 0; i < VISIBLE_TEMPLATES.length; i++) if (VISIBLE_TEMPLATES[i] == tpl) return i;
        return 0;
    }

    /** 循环切换到下一个可见模板 */
    public static int nextVisibleTemplate(int cur) {
        int i = visibleIndexOf(cur);
        return VISIBLE_TEMPLATES[(i + 1) % VISIBLE_TEMPLATES.length];
    }

    /** 判断某模板是否在当前可见菜单中 */
    public static boolean isVisibleTemplate(int tpl) {
        for (int t : VISIBLE_TEMPLATES) if (t == tpl) return true;
        return false;
    }

    /** 自定义字段在 SharedPreferences 中的存储 key（基础名，按模板索引拼接后缀） */
    public static final String PREF_CUSTOM_FIELDS = "watermark_custom_fields";

    /**
     * 按模板索引返回独立的自定义字段 key。
     * 这样每个内置模板（时间/工程/考勤/自定义/日期）都拥有各自的水印字段，
     * 互不影响，解决"添加字段后全局串台、明细对不上"的问题。
     */
    public static String customFieldsKey(int tpl) {
        if (tpl < 0) tpl = 0;
        return PREF_CUSTOM_FIELDS + "_" + tpl;
    }

    /** 按模板独立保存的水印样式 key（字体缩放 / 背景透明度 / 背景尺寸 / 背景色） */
    public static String styleFontKey(int tpl) { return "wm_font_scale_" + tpl; }
    public static String styleBgKey(int tpl)   { return "wm_bg_alpha_" + tpl; }
    public static String styleSizeKey(int tpl) { return "wm_bg_size_" + tpl; }
    public static String styleColorKey(int tpl) { return "wm_bg_color_" + tpl; }
    public static String styleTitleColorKey(int tpl) { return "wm_title_bg_color_" + tpl; }

    /** 水印外观出厂默认值（未保存过偏好时使用） */
    public static final float DEFAULT_FONT_SCALE = 0.65f;  // 字体大小 65%
    public static final int   DEFAULT_BG_ALPHA  = 26;      // 背景不透明度 10%（255 × 0.1 ≈ 26）
    public static final float DEFAULT_BG_SIZE   = 1.0f;    // 背景尺寸 100%

    /** ★ 内置安全交底模板（TPL_SAFETY）专用出厂默认样式：字号 72% / 不透明度 18% / 尺寸 100%
     *  只作用于安全交底水印，其余模板仍然使用上方 DEFAULT_* 取值，互不影响。 */
    public static final float SAFETY_FONT_SCALE = 0.72f;
    public static final int   SAFETY_BG_ALPHA   = 46;      // 255 × 0.18 ≈ 46（低于 20% → 白字加粗）
    public static final float SAFETY_BG_SIZE    = 1.0f;
    /** 触发“白字加粗”的透明度临界值：背景不透明度低于 20%（即 alpha < 51）时启用 */
    public static final int   LOW_ALPHA_THRESHOLD = (int) (0.20f * 255f); // = 51

    /** 按模板独立保存的备注 key（时间水印 / 日期水印 各自独立，不影响其它模板） */
    public static String remarkKey(int tpl) { return "wm_remark_" + tpl; }

    /** 时间显示模式：0=日期+时间 1=仅日期 2=仅时间（全局，所有模板共用） */
    public static final String PREF_TIME_MODE = "watermark_time_mode";

    private int template = TPL_TIME;
    private String timeStr = "";
    private String dateStr = "";
    private String weekStr = "";
    private String address = "";
    private String latLngStr = "";
    private String weather = "";
    private String altitudeStr = "";   // 海拔（如 "海拔350m"）
    private String bearingStr = "";    // 方位角（如 "方位角120°"）
    /** 当前选中的预置模板（TPL_PRESET_* 时非空） */
    private com.sy.camera.model.PresetTemplate preset;
    private List<String[]> customFields = new ArrayList<>();
    /** 自定义模板标题（命名模板的名称，显示为水印卡片标题行；空则无标题） */
    private String customTitle = "";
    /** 备注字段：时间水印 / 日期水印 各自独立，可自定义填写内容 */
    private String remark = "";
    private int position = 0; // 0=左下 1=右下 2=左上 3=右上
    private boolean positionInitialized = false; // 区分"启动时恢复设置"与"用户主动改角"
    private int bgAlpha = DEFAULT_BG_ALPHA; // 背景不透明度 0-255（出厂默认 10% 不透明）
    private int bgColor = -1; // 自定义背景色（ARGB），-1 表示使用默认白色
    private int titleBgColor = -1; // 自定义标题背景色（ARGB），-1 表示使用默认蓝色
    private int timeMode = 0;  // 时间显示模式：0=日期+时间 1=仅日期 2=仅时间

    // 日期格式：0=年.月.日, 1=年.月, 2=月.日
    private int dateFormat = 0;
    // 星期格式：0=周一, 1=星期日
    private int weekdayFormat = 0;

    /** 按模板独立保存的水印样式参数 */
    private float fontScale = DEFAULT_FONT_SCALE;   // 字体缩放（影响整体字号，出厂默认 65%）
    private float bgSizeScale = DEFAULT_BG_SIZE;    // 背景卡片尺寸缩放（独立于字号，出厂默认 100%）
    private int wmRotation = 0;       // 水印整体旋转角度（0/90/180/270），跟随拍摄方向

    /** 后台默认样式（defaultStyle）。本地无个人覆盖时采用，重置即回到此值 */
    private float defFontScale = DEFAULT_FONT_SCALE;
    private int   defBgAlpha = DEFAULT_BG_ALPHA;
    private float defBgSize = DEFAULT_BG_SIZE;
    private int   defBgColor = -1;        // -1 表示使用默认白色
    private int   defTitleBgColor = -1;  // -1 表示使用默认蓝色

    /** 拍照时的照片实际尺寸（用于预览时校准水印位置，避免横屏对齐偏差） */
    private int captureW = 0, captureH = 0;

    /** 防伪：最近一次定位的经纬度 + 设备唯一标识 + 计算出的防伪码 */
    private double wmLat = 0, wmLng = 0;
    private String deviceId = "";
    private String antiFakeCode = "";
    /** 防伪码统一显示在右下角「工程水印 / 真实可验」角标下，卡片内默认不再重复绘制 */
    private boolean showAntiFakeInCard = true;
    private AntiFakeCode.Ticket ticket = null; // 拍照时生成的完整防伪票据(含验真URL)；预览为 null

    /** 手动拖动的像素偏移（相对预设角位置，仅预览态有效） */
    private float offsetX = 0, offsetY = 0;
    /** 归一化锚点：卡片左上角占“画布可用区域”的比例（0..1）。
     *  预览时实时记录，拍照/视频时反算位置，保证“所见即所得”；
     *  并在预览(横屏)与照片(竖图)方向不一致时做 90° 锚点换算。 */
    private float normX = 0.01f, normY = 0.99f; // 默认贴近左下角
    private int lastPreviewW = 0, lastPreviewH = 0;
    private boolean anchorInitialized = false;
    /** 设备重力方向（0/90/180/270，逆时针），用于预览↔照片方向不一致时的锚点换算；
     *  与 wmRotation 分开保存，避免拍照时 wmRotation 被临时置 0 而丢失。 */
    private int deviceOri = 0;
    private float touchLastX = 0, touchLastY = 0;
    private boolean dragging = false;
    /** 本次触摸的落点是否在水印卡片上：只有按在卡片上才允许拖动，
     *  避免"在屏幕上滑动调焦距/切换"时把水印带跑。 */
    private boolean canDrag = false;
    private static final String PREF_OFFSET = "wm_drag_offset";

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

    /**
     * 相机手势回调：本 View 覆盖全屏会拦截触摸，故由 CameraActivity 实现该接口，
     * 把双指捏合缩放 / 空白区域单击对焦 转发到 CameraControl，避免焦距无法调节。
     */
    public interface CameraGestureSink {
        /** 双指捏合缩放，factor 为相对缩放因子（>1 放大） */
        void onPinchZoom(float factor);
        /** 单击水印以外区域，触发相机对焦（屏幕坐标） */
        void onTapFocus(float x, float y);
    }
    private CameraGestureSink gestureSink = null;
    public void setCameraGestureSink(CameraGestureSink sink) { this.gestureSink = sink; }

    /** 双指捏合识别器 */
    private ScaleGestureDetector mScaleDetector;

    /** 当前水印卡片矩形（屏幕坐标，未含拖动 offset / 旋转），用于点击命中检测 */
    private final android.graphics.RectF cardRect = new android.graphics.RectF();
    /** 卡片【旋转后】的外接矩形（未含 offset）：横屏 90/270 时用于命中检测与越界钳制 */
    private final android.graphics.RectF cardRotRect = new android.graphics.RectF();

    /**
     * 水印统一在「可视空间（用户实际看到的朝向）」中计算与绘制，
     * 与拍照结果完全一致（所见即所得）。
     * 预览时 Activity 被锁定为竖屏（portrait），整窗会被系统按设备方向旋转显示，
     * 因此预览画布是「竖屏坐标系」，需用 drawMatrix 把可视空间映射到竖屏画布坐标系，
     * 这样水印才会钉在屏幕物理角落（而非随整窗旋转跑到对侧）。
     */
    private boolean drawPreview = false;                 // 本次绘制是否预览态（区别于拍照/视频合成）
    private final android.graphics.Matrix drawMatrix = new android.graphics.Matrix(); // 可视→竖屏画布 映射
    private final android.graphics.RectF cardRectVisual = new android.graphics.RectF(); // 可视空间卡片矩形（命中检测用）
    private final android.graphics.Matrix invMatrix = new android.graphics.Matrix();   // drawMatrix 的逆，命中检测时把触摸点转回可视空间

    public WatermarkView(Context context) { super(context); init(); }
    public WatermarkView(Context context, AttributeSet attrs) { super(context, attrs); init(); }

    private void init() {
        // 恢复上次拖动位置 + 时间模式（统一使用 PrefsUtil / camera_prefs）
        try {
            offsetX = PrefsUtil.getFloat(PREF_OFFSET + "_x", 0);
            offsetY = PrefsUtil.getFloat(PREF_OFFSET + "_y", 0);
            // 一次性归零：旧版"任意滑动都拖动水印"会在本地累积大量误触偏移，
            // 导致水印长期偏离设定角（横屏尤其明显）。升级后清一次，之后仍可正常拖动保存。
            if (!PrefsUtil.getBoolean(PREF_OFFSET + "_reset_v2", false)) {
                offsetX = 0;
                offsetY = 0;
                PrefsUtil.putFloat(PREF_OFFSET + "_x", 0);
                PrefsUtil.putFloat(PREF_OFFSET + "_y", 0);
                PrefsUtil.putBoolean(PREF_OFFSET + "_reset_v2", true);
            }
            // 一次性迁移：交底模板(TPL_SAFETY)的出厂默认样式已统一为
            // 字号 72% / 不透明度 18% / 尺寸 100%。这里清掉旧版遗留的本地覆盖，
            // 保证所有手机升级后立即看到新默认值（如仍需个性化，可在外观页自行微调）。
            if (!PrefsUtil.getBoolean("wm_style_reset_safety_v1", false)) {
                PrefsUtil.remove(styleFontKey(TPL_SAFETY));
                PrefsUtil.remove(styleBgKey(TPL_SAFETY));
                PrefsUtil.remove(styleSizeKey(TPL_SAFETY));
                PrefsUtil.remove(styleColorKey(TPL_SAFETY));
                PrefsUtil.remove(styleTitleColorKey(TPL_SAFETY));
                PrefsUtil.putBoolean("wm_style_reset_safety_v1", true);
            }
            timeMode = PrefsUtil.getInt(PREF_TIME_MODE, 0);
            deviceId = Settings.Secure.getString(getContext().getContentResolver(), Settings.Secure.ANDROID_ID);
        } catch (Exception ignore) { }
        // 双指捏合缩放识别
        mScaleDetector = new ScaleGestureDetector(getContext(),
                new ScaleGestureDetector.SimpleOnScaleGestureListener() {
                    @Override
                    public boolean onScale(ScaleGestureDetector detector) {
                        if (gestureSink != null) gestureSink.onPinchZoom(detector.getScaleFactor());
                        return true;
                    }
                });
        refreshTime();
    }

    /** 读取某模板的样式并应用到当前实例。
     *  优先级：本地个人覆盖值(wm_*_{tpl}) > 后台/模板默认样式(defXxx)。
     *  仅当本地从未覆盖过某一项时，才回落到该模板的 defaultStyle（后台默认值），
     *  从而实现「后台默认 + App 个人可覆盖 + 重置回到默认」。 */
    public void loadStyle(int tpl) {
        try {
            String kf = styleFontKey(tpl), ka = styleBgKey(tpl), ks = styleSizeKey(tpl);
            String kc = styleColorKey(tpl), ktc = styleTitleColorKey(tpl);
            if (isPresetTemplate(tpl)) {
                // 预置模板默认保持原始设计尺寸（100%），App 端调节相对原始尺寸缩放
                defFontScale = 1.0f;
                defBgSize = 1.0f;
            }
            fontScale   = PrefsUtil.contains(kf) ? PrefsUtil.getFloat(kf, defFontScale) : defFontScale;
            bgAlpha     = PrefsUtil.contains(ka) ? PrefsUtil.getInt(ka, defBgAlpha)     : defBgAlpha;
            bgSizeScale = PrefsUtil.contains(ks) ? PrefsUtil.getFloat(ks, defBgSize)    : defBgSize;
            // 背景色默认来源：自定义模板(TPL_CUSTOM)回落全局 tmpl_bg_color（命名模板应用后写入），其余回落 defBgColor
            int defC  = (tpl == TPL_CUSTOM) ? PrefsUtil.getInt("tmpl_bg_color", defBgColor) : defBgColor;
            int defTC = (tpl == TPL_CUSTOM) ? PrefsUtil.getInt("tmpl_title_bg_color", defTitleBgColor) : defTitleBgColor;
            int savedC  = PrefsUtil.contains(kc)  ? PrefsUtil.getInt(kc, -1)  : defC;
            int savedTC = PrefsUtil.contains(ktc) ? PrefsUtil.getInt(ktc, -1) : defTC;
            this.bgColor = (savedC >= 0) ? (savedC & 0x00FFFFFF) : -1;
            this.titleBgColor = (savedTC >= 0) ? (savedTC & 0x00FFFFFF) : -1;
        } catch (Exception ignore) { }
        invalidate();
    }

    /** 设置当前模板的后台默认样式（defaultStyle）。本地无个人覆盖时使用此值。 */
    public void setDefaultStyle(float fontScale, int bgAlpha, float bgSizeScale, int bgColor, int titleBgColor) {
        this.defFontScale = fontScale;
        this.defBgAlpha = bgAlpha;
        this.defBgSize = bgSizeScale;
        this.defBgColor = bgColor;
        this.defTitleBgColor = titleBgColor;
    }

    /** 清除本地对该模板的个人覆盖，回到后台默认样式 */
    public void resetStyle(int tpl) {
        PrefsUtil.remove(styleFontKey(tpl));
        PrefsUtil.remove(styleBgKey(tpl));
        PrefsUtil.remove(styleSizeKey(tpl));
        PrefsUtil.remove(styleColorKey(tpl));
        PrefsUtil.remove(styleTitleColorKey(tpl));
        loadStyle(tpl);
    }

    /** 当前样式相对后台默认是否被个人修改过（用于重置按钮显隐） */
    public boolean isStyleOverridden() {
        return Math.abs(fontScale - defFontScale) > 0.001f
                || bgAlpha != defBgAlpha
                || Math.abs(bgSizeScale - defBgSize) > 0.001f
                || normalize(bgColor) != normalize(defBgColor)
                || normalize(titleBgColor) != normalize(defTitleBgColor);
    }

    private static int normalize(int c) { return c < 0 ? -1 : (c & 0x00FFFFFF); }

    /** 把当前样式持久化到指定模板的槽位 */
    public void persistStyle(int tpl) {
        try {
            PrefsUtil.putFloat(styleFontKey(tpl), fontScale);
            PrefsUtil.putInt(styleBgKey(tpl), bgAlpha);
            PrefsUtil.putFloat(styleSizeKey(tpl), bgSizeScale);
            int bgOut = (bgColor >= 0) ? (bgColor & 0x00FFFFFF) : -1;
            int titleOut = (titleBgColor >= 0) ? (titleBgColor & 0x00FFFFFF) : -1;
            // 仅写「模板独立覆盖 key」(wm_*_{tpl})；不写全局 tmpl_*，避免污染后台默认样式来源
            PrefsUtil.putInt(styleColorKey(tpl), bgOut);
            PrefsUtil.putInt(styleTitleColorKey(tpl), titleOut);
        } catch (Exception ignore) { }
    }

    public void setBgAlpha(int alpha) {
        this.bgAlpha = Math.max(0, Math.min(255, alpha));
        invalidate();
    }
    public int getBgAlpha() { return bgAlpha; }

    public void setBgColor(int color) { this.bgColor = (color < 0) ? -1 : (color & 0x00FFFFFF); invalidate(); }
    public int getBgColor() { return bgColor; }

    public void setTitleBgColor(int color) { this.titleBgColor = (color < 0) ? -1 : (color & 0x00FFFFFF); invalidate(); }
    public int getTitleBgColor() { return titleBgColor; }

    public void setFontScale(float s) { this.fontScale = Math.max(0.5f, Math.min(3.0f, s)); invalidate(); }
    public float getFontScale() { return fontScale; }

    public void setBgSizeScale(float s) { this.bgSizeScale = Math.max(0.5f, Math.min(3.0f, s)); invalidate(); }
    public float getBgSizeScale() { return bgSizeScale; }

    /** 水印整体旋转角度（历史保留字段，已不再用于旋转水印本身）。
     *  水印始终按正向（文字可读方向）显示，横竖屏只影响其在画布中的位置。 */
    public void setWatermarkRotation(int deg) {
        int d = ((deg % 360) + 360) % 360;
        this.wmRotation = (d == 90 || d == 180 || d == 270) ? d : 0;
        invalidate();
    }

    /** 记录设备重力方向（不用于旋转水印，仅用于在预览与照片方向不同时换算锚点） */
    public void setDeviceOrientation(int deg) {
        this.deviceOri = ((deg % 360) + 360) % 360;
    }

    /** 清除手动拖动偏移（恢复预设角位置），并同步清理本地保存值 */
    public void resetOffset() {
        offsetX = 0;
        offsetY = 0;
        try {
            PrefsUtil.putFloat(PREF_OFFSET + "_x", 0);
            PrefsUtil.putFloat(PREF_OFFSET + "_y", 0);
        } catch (Exception ignore) { }
    }
    public int getWatermarkRotation() { return wmRotation; }

    /** 时间显示模式：0=日期+时间 1=仅日期 2=仅时间 */
    public void setTimeMode(int mode) {
        this.timeMode = Math.max(0, Math.min(2, mode));
        try {
            PrefsUtil.putInt(PREF_TIME_MODE, this.timeMode);
        } catch (Exception ignore) { }
        invalidate();
    }
    public int getTimeMode() { return timeMode; }

    public void setDateFormat(int format) {
        this.dateFormat = Math.max(0, Math.min(2, format));
        PrefsUtil.putInt("tmpl_date_format", this.dateFormat);
        refreshTime();
        invalidate();
    }

    public int getDateFormat() { return dateFormat; }

    /** 时间格式：0=时分, 1=时分秒（通过timeMode间接控制） */
    public void setTimeFormat(int format) {
        // timeMode: 0=日期+时间, 1=仅日期, 2=仅时间
        // 这里format参数实际上是时间模式的补充，保持兼容
        invalidate();
    }

    public void setWeekdayFormat(int format) {
        this.weekdayFormat = Math.max(0, Math.min(1, format));
        PrefsUtil.putInt("tmpl_weekday_format", this.weekdayFormat);
        refreshTime();
        invalidate();
    }

    public int getWeekdayFormat() { return weekdayFormat; }

    /** 文字颜色：黑色（白底黑字，对标今日相机） */
    private static final int TEXT_COLOR = 0xFF000000;

    /** 生成带当前透明度的背景色值（支持自定义底色或默认白色） */
    private int bgColor() {
        if (bgColor >= 0) return (bgAlpha << 24) | (bgColor & 0x00FFFFFF);
        return (bgAlpha << 24) | 0xFFFFFF;
    }

    /** 允许用户手动把水印拖动到任意位置；双指捏合缩放焦距；仅点击水印区域才弹窗 */
    @Override
    public boolean onTouchEvent(MotionEvent e) {
        // 始终把事件喂给缩放识别器（单指无副作用）；双指时仅缩放，不拖动/弹窗
        if (gestureSink != null) mScaleDetector.onTouchEvent(e);
        if (e.getPointerCount() >= 2) return true;

        switch (e.getAction()) {
            case MotionEvent.ACTION_DOWN:
                touchLastX = e.getX();
                touchLastY = e.getY();
                dragging = false;
                // ★ 只有按在水印卡片上才允许拖动；落在空白区域的滑动（调焦/滑动切换）
                //   不再带着水印跑位（修复"手一滑水印就自动跑"）。
                canDrag = hitWatermark(e.getX(), e.getY());
                return true;
            case MotionEvent.ACTION_MOVE: {
                float dx = e.getX() - touchLastX;
                float dy = e.getY() - touchLastY;
                if (!dragging && canDrag && (Math.abs(dx) > 6 || Math.abs(dy) > 6)) dragging = true;
                if (dragging) {
                    // 触摸位移在「竖屏画布坐标系」，需转回「可视空间」再累加到偏移，
                    // 否则横屏整窗旋转后拖动方向与手指相反/错位。
                    float[] d = new float[]{dx, dy};
                    invMatrix.mapVectors(d);
                    offsetX += d[0];
                    offsetY += d[1];
                    touchLastX = e.getX();
                    touchLastY = e.getY();
                    invalidate();
                }
                return true;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if (dragging) {
                    // 持久化偏移（统一使用 PrefsUtil / camera_prefs）
                    try {
                        PrefsUtil.putFloat(PREF_OFFSET + "_x", offsetX);
                        PrefsUtil.putFloat(PREF_OFFSET + "_y", offsetY);
                    } catch (Exception ignore) { }
                    dragging = false;
                } else {
                    // 单击：命中水印卡片区域才弹窗；否则转交相机对焦
                    if (hitWatermark(e.getX(), e.getY())) {
                        performClick();
                    } else if (gestureSink != null) {
                        gestureSink.onTapFocus(e.getX(), e.getY());
                    }
                }
                return true;
        }
        return true;
    }

    /** 点击坐标（竖屏画布坐标系，即 MotionEvent 原始值）是否落在水印卡片内。
     *  预览时水印绘制在「可视空间」并经 drawMatrix 映射到竖屏画布，
     *  故先把触摸点用逆矩阵转回可视空间，再与 cardRectVisual 比对，
     *  保证横屏下也能精准命中（不会因整窗旋转而误判）。 */
    public boolean hitWatermark(float x, float y) {
        if (template == TPL_NONE) return false;
        // 防盗平铺族占满全图：不可拖动，也不吞单击对焦
        if (preset != null && preset.tplType == TPL_PRESET_ANTITHEFT) return false;
        // 居中大字族：卡片占满全屏，不能整屏当命中区（会吞掉单击对焦），
        // 改用 drawCenterCard 计算的「标题带 + 字段块」联合区域
        android.graphics.RectF zone = (preset != null && preset.tplType == TPL_PRESET_CENTER)
                ? centerHitRect : cardRectVisual;
        if (zone.isEmpty()) return false;
        float[] p = new float[]{x, y};
        if (drawPreview) invMatrix.mapPoints(p);
        return zone.contains(p[0], p[1]);
    }

    @Override
    public boolean performClick() {
        super.performClick();
        return true;
    }

    public void setTemplate(int tpl) { this.template = tpl; invalidate(); }
    public int getTemplate() { return template; }

    /** 手动编辑地址：跳过 simplifyAddress()，避免「雷山·XX村」被二次简化/「·」累积 */
    public void setManualAddress(String addr) {
        if (addr == null || addr.trim().isEmpty()) this.address = "";
        else if (looksLikeCoord(addr.trim())) this.address = "定位中...";
        else this.address = addr.trim();
        invalidate();
    }

    public void setShowAntiFakeInCard(boolean show) { this.showAntiFakeInCard = show; invalidate(); }
    public boolean isShowAntiFakeInCard() { return showAntiFakeInCard; }

    public void setAddress(String addr) {
        if (addr == null) { this.address = ""; }
        // 防御：检测到坐标格式时替换为"定位中..."，绝不在水印上显示原始经纬度
        else if (looksLikeCoord(addr)) { this.address = "定位中..."; }
        else {
            // 打印原始地址，方便调试和根据真实返回制定过滤规则
            Log.d("WatermarkAddr", "raw=" + addr);
            this.address = simplifyAddress(addr);
            Log.d("WatermarkAddr", "simple=" + this.address);
        }
        invalidate();
    }

    /**
     * 简化地址用于水印显示，形如「雷山县·舞水街道」。
     * 规则（基于真实高德逆地理返回归纳）：
     *  1) 去掉省 / 自治区 / 自治州（及民族称谓）等上级前缀；
     *  2) 取「县/市」作为第一段；
     *  3) 第二段取最具体的地点（乡镇之后的末端地点），并：
     *     - 去掉地点开头的县级冗余前缀（如“雷山”“雷山县”）；
     *     - 去掉地点开头的自治州简称（如“黔东南”），保留“州人民医院”这类机构名；
     *     - 去掉地点开头的道路名（如“韶山南路”）仅当它后面还有机构名；
     *     - 若末端只是“X省道”这类过泛的省级路，则退回用乡镇名；
     *     - 若县级未显式出现（如“生态环境局雷山分局”），从结尾“X分局”反推县名并去尾。
     */
    private static String simplifyAddress(String addr) {
        if (addr == null || addr.isEmpty()) return "";

        // 0) 去掉国名前缀
        String s = addr.replaceAll("^(中国|中华人民共和国)", "").trim();
        if (s.isEmpty()) return "";

        // 1) 去掉省级
        s = s.replaceFirst("^[\\u4e00-\\u9fff]{2,10}(?:省|自治区|特别行政区)", "").trim();

        // 2) 去掉自治州（记录简称，用于后续清理地点里的“黔东南”前缀）
        String prefShort = "";
        java.util.regex.Matcher mz = java.util.regex.Pattern.compile("^([\\u4e00-\\u9fff]{2,12}自治州)").matcher(s);
        if (mz.find()) {
            prefShort = mz.group(1).replace("自治州", "")
                    .replaceAll("(?:苗族|侗族|壮族|布依族|土家族|彝族|白族|哈尼族|傣族|傈僳族|藏族|蒙古族|回族|维吾尔族|哈萨克族|黎族|朝鲜族|满族|瑶族|仡佬族|水族|仫佬族|毛南族|羌族|高山族|拉祜族|佤族|纳西族|景颇族|布朗族|阿昌族|普米族|怒族|德昂族|独龙族|基诺族|鄂温克族|鄂伦春族|达斡尔族|赫哲族|京族|塔塔尔族|俄罗斯族|乌孜别克族|柯尔克孜族|塔吉克族|锡伯族)", "");
            s = s.substring(mz.group(1).length()).trim();
        } else {
            s = s.replaceFirst("^[\\u4e00-\\u9fff]{2,6}(?:地区|盟)", "").trim();
        }

        // 3) 提取县级政区（县/区/旗，或市）
        String county = extract(s, "^([\\u4e00-\\u9fff&&[^小社]]{1,6}(?:县|旗|区))");
        boolean countyInferred = false;
        if (county.isEmpty()) county = extract(s, "^([\\u4e00-\\u9fff&&[^小社]]{1,6}市)");
        // 3.1) 县级未显式出现时，尝试从“X分局 / X县 / X市”反推（如“生态环境局雷山分局”→雷山县）
        if (county.isEmpty()) {
            java.util.regex.Matcher mf = java.util.regex.Pattern.compile("([\\u4e00-\\u9fff]{2})分局$").matcher(s);
            if (mf.find()) { county = mf.group(1) + "县"; countyInferred = true; }
        }
        String countyShort = county.replaceAll("(县|区|市)$", "");

        // 4) 县级之后的剩余部分
        String rest = s;
        if (!county.isEmpty() && !countyInferred) {
            int idx = s.indexOf(county);
            if (idx >= 0) rest = s.substring(idx + county.length()).trim();
        }

        // 5) 拆分乡镇/街道 与 末端地点
        String town = "";
        java.util.regex.Matcher mt = java.util.regex.Pattern.compile("^([\\u4e00-\\u9fff&&[^小社]]{1,8}(?:镇|乡|民族乡|街道|街道办事处))").matcher(rest);
        if (mt.find()) {
            town = mt.group(1);
            rest = rest.substring(town.length()).trim();
        }

        // 6) 末端地点清理
        String poi = rest;
        // 6.1 去掉县级冗余前缀（如“雷山”“雷山县”）
        if (!countyShort.isEmpty()) {
            poi = poi.replaceFirst("^" + java.util.regex.Pattern.quote(countyShort), "").trim();
            poi = poi.replaceFirst("^[\\u4e00-\\u9fff]{0,2}(?:县|区|市)", "").trim();
        }
        // 6.2 去掉自治州简称前缀（如“黔东南州人民医院”→“州人民医院”）
        if (!prefShort.isEmpty()) {
            poi = poi.replaceFirst(java.util.regex.Pattern.quote(prefShort) + "州", "州").trim();
            poi = poi.replaceFirst("^" + java.util.regex.Pattern.quote(prefShort), "").trim();
        }
        // 6.3 去掉开头的道路名，仅当它后面还跟有机构/地点（避免误删“解放路”等独立路名）
        poi = poi.replaceFirst("^[\\u4e00-\\u9fff]+(?:路|道|街|巷)(?=[\\u4e00-\\u9fff])", "").trim();
        // 6.4 去掉地点结尾的县级冗余（无论县级是显式还是反推，都清掉重复的“雷山分局”等）
        if (!countyShort.isEmpty()) {
            poi = poi.replaceFirst(java.util.regex.Pattern.quote(countyShort) + "(?:县|市|分局|区)$", "").trim();
        }
        // 6.5 县级是“县”时，地点开头的“州”通常是冗余的自治州残片（如“黔东南州”被替换后留下的“州”），去掉；
        //     县级是“市”时（“凯里市·州人民医院”）保留“州”，因为它属于机构名。
        if (county.endsWith("县") && poi.startsWith("州")) {
            poi = poi.substring(1).trim();
        }

        // 7) 选择第二段
        String place;
        if (!poi.isEmpty()) {
            // 末端只是“X省道”这类过泛的省级路 → 退回用乡镇名
            if (poi.matches("^\\d*省道$") && !town.isEmpty()) place = town;
            else place = poi;
        } else if (!town.isEmpty()) {
            place = town;
        } else {
            place = rest;
        }

        // 8) 组装「县·地点」
        StringBuilder sb = new StringBuilder();
        if (!county.isEmpty()) sb.append(county);
        if (!place.isEmpty() && !place.equals(county)) {
            if (sb.length() > 0) sb.append("·");
            sb.append(place);
        }
        String result = sb.toString().trim();
        if (result.length() > 16) result = result.substring(0, 16) + "…";
        return result.isEmpty() ? (s.length() > 16 ? s.substring(0, 16) + "…" : s) : result;
    }

    private static String extract(String s, String regex) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile(regex).matcher(s);
        return m.find() ? m.group(1) : "";
    }

    /** 检测是否像坐标字符串（如 "108.081679°E" 或 "108.08,26.37" 或 "xxx附近"） */
    private static boolean looksLikeCoord(String s) {
        if (s == null || s.isEmpty()) return false;
        return s.matches(".*\\d+\\.\\d*[°DdEeNnWw].*")
            || s.matches("^\\d+\\.?\\d*,\\s*\\d+\\.?\\d*.*")
            || s.matches(".+附近.*");
    }
    public void setLatLng(double lat, double lng) {
        this.latLngStr = String.format(Locale.CHINA, "%.6f°E  %.6f°N", lng, lat);
        this.wmLat = lat;
        this.wmLng = lng;
        recomputeAntiFakeCode();
        invalidate();
    }
    public void setWeather(String w) { this.weather = w == null ? "" : w; invalidate(); }

    /** 海拔（米），来自定位回调；<=0 时清空不显示 */
    public void setAltitude(double meters) {
        this.altitudeStr = meters > 0 ? ("海拔" + Math.round(meters) + "m") : "";
        invalidate();
    }

    /** 方位角（度），来自定位回调 */
    public void setBearing(float deg) {
        this.bearingStr = deg > 0 ? ("方位角" + Math.round(deg) + "°") : "";
        invalidate();
    }

    // 运行时地点/经纬度显示开关（可覆盖 preset 默认值，持久化在 Prefs 中）
    private boolean showLocation = false;
    private boolean showLatLng = false;

    private static String showLocKey(String id) { return "wm_showloc_" + id; }
    private static String showLatLngKey(String id) { return "wm_showlatlng_" + id; }

    public boolean isShowLocation() { return showLocation; }
    public boolean isShowLatLng() { return showLatLng; }

    public void setShowLocation(boolean v) {
        if (showLocation == v) return;
        showLocation = v;
        if (preset != null) PrefsUtil.putBoolean(showLocKey(preset.id), v);
        effCache = null;
        invalidate();
    }

    public void setShowLatLng(boolean v) {
        if (showLatLng == v) return;
        showLatLng = v;
        if (preset != null) PrefsUtil.putBoolean(showLatLngKey(preset.id), v);
        effCache = null;
        invalidate();
    }

    /** 设置当前预置模板（模板库设计款）；传 null 表示使用内置经典模板 */
    public void setPreset(com.sy.camera.model.PresetTemplate p) {
        this.preset = p;
        if (p != null) {
            // 优先读取用户此前的覆盖设置；没有则用模板默认值
            showLocation = PrefsUtil.getBoolean(showLocKey(p.id), p.showLocation);
            showLatLng = PrefsUtil.getBoolean(showLatLngKey(p.id), p.showLatLng);
        } else {
            showLocation = false;
            showLatLng = false;
        }
        effCache = null; // 字段合并列表随模板失效
        invalidate();
    }

    /** 用户在 App 端增删字段后调用，刷新合并字段列表并重绘 */
    public void notifyFieldsChanged() {
        effCache = null;
        invalidate();
    }

    /** 自定义字段标签缓存（JSON 解析结果） */
    private com.sy.camera.model.PresetTemplate.Field[] effCache;

    /**
     * 有效字段列表 = 模板基础字段（已过滤地点/经纬度，若布局走附录行） + 用户 App 端添加的自定义字段。
     * 自定义字段标签存 Prefs（preset.presetExtraKey() 的 JSON 数组），
     * 值沿用文本字段机制（slot = 基础字段数 + 序号）。
     * 渲染代码一律通过本方法取字段，禁止直接读 F()。
     */
    private com.sy.camera.model.PresetTemplate.Field[] F() {
        if (effCache != null) return effCache;
        com.sy.camera.model.PresetTemplate.Field[] base = filterBaseFields();
        java.util.List<com.sy.camera.model.PresetTemplate.Field> filtered = new java.util.ArrayList<>();
        boolean hasLoc = false, hasLatLng = false;
        for (com.sy.camera.model.PresetTemplate.Field f : base) {
            filtered.add(f);
            if (f.type == PresetTemplate.F_LOCATION || f.type == PresetTemplate.F_CITY) hasLoc = true;
            if (f.type == PresetTemplate.F_LATLNG || f.type == PresetTemplate.F_LNG
                    || f.type == PresetTemplate.F_LAT || f.type == PresetTemplate.F_ENV) hasLatLng = true;
        }
        // 只有非附录布局才把地点/经纬度作为普通字段补齐；附录布局统一由底部 drawLocLatLngAppendix 绘制
        if (!isLocLatLngAppendixLayout()) {
            if (showLocation && !hasLoc) filtered.add(new PresetTemplate.Field(PresetTemplate.F_LOCATION, "地点", ""));
            if (showLatLng && !hasLatLng) filtered.add(new PresetTemplate.Field(PresetTemplate.F_LATLNG, "经纬度", ""));
        }

        com.sy.camera.model.PresetTemplate.Field[] extra = parseExtraFields();
        if (extra.length == 0) {
            effCache = filtered.toArray(new com.sy.camera.model.PresetTemplate.Field[0]);
            return effCache;
        }
        com.sy.camera.model.PresetTemplate.Field[] all =
                new com.sy.camera.model.PresetTemplate.Field[filtered.size() + extra.length];
        for (int i = 0; i < filtered.size(); i++) all[i] = filtered.get(i);
        // 自定义字段的持久化槽位必须基于【原始基础字段长度】，否则基础字段被地点/经纬度开关
        // 过滤后，保存时用的 key 与读取时的数组下标会对不上，导致自定义字段值显示为空。
        int baseLen = (preset == null || preset.fields == null) ? 0 : preset.fields.length;
        for (int i = 0; i < extra.length; i++) {
            extra[i].slot = baseLen + i;
            all[filtered.size() + i] = extra[i];
        }
        effCache = all;
        return all;
    }

    /** 供编辑弹窗读取当前自定义字段标签列表 */
    public com.sy.camera.model.PresetTemplate.Field[] getExtraFields() {
        return parseExtraFields();
    }

    /** 解析用户自定义字段标签 JSON：[{"label":"xx"},...]，同时回填已保存的值 */
    private com.sy.camera.model.PresetTemplate.Field[] parseExtraFields() {
        String raw = PrefsUtil.getString(preset.presetExtraKey(), "");
        if (raw == null || raw.isEmpty()) return new com.sy.camera.model.PresetTemplate.Field[0];
        try {
            org.json.JSONArray arr = new org.json.JSONArray(raw);
            java.util.List<com.sy.camera.model.PresetTemplate.Field> out = new java.util.ArrayList<>();
            int baseLen = (preset == null || preset.fields == null) ? 0 : preset.fields.length;
            for (int i = 0; i < arr.length(); i++) {
                org.json.JSONObject o = arr.optJSONObject(i);
                String label = o == null ? "" : o.optString("label", "").trim();
                if (label.isEmpty()) continue;
                int slot = baseLen + out.size();
                String val = PrefsUtil.getString(preset.presetFieldKey(slot), "");
                com.sy.camera.model.PresetTemplate.Field f =
                        new com.sy.camera.model.PresetTemplate.Field(
                                com.sy.camera.model.PresetTemplate.F_TEXT, label, val);
                f.slot = slot;
                out.add(f);
            }
            return out.toArray(new com.sy.camera.model.PresetTemplate.Field[0]);
        } catch (Exception e) {
            return new com.sy.camera.model.PresetTemplate.Field[0];
        }
    }

    public com.sy.camera.model.PresetTemplate getPreset() { return preset; }

    public String getAddress() { return address; }
    public String getLatLngStr() { return latLngStr; }
    public String getWeather() { return weather; }
    public String getTimeStr() { return timeStr; }

    /** 设置预设角（0=左下 1=右下 2=左上 3=右上）：用户主动改角时清除拖动偏移，回到该角标准位置。
     *  启动时也会调用一次（恢复设置），故用 positionInitialized 区分，避免把上次拖动位置清掉。 */
    public void setPosition(int pos) {
        if (positionInitialized && this.position != pos) resetOffset();
        this.position = pos;
        positionInitialized = true;
        invalidate();
    }
    public int getPosition() { return position; }

    public void setCustomFields(List<String[]> fields) {
        this.customFields = fields == null ? new ArrayList<>() : fields;
        invalidate();
    }

    /** 设置自定义模板标题（命名模板名称，显示为水印卡片标题行） */
    public void setCustomTitle(String title) {
        this.customTitle = title == null ? "" : title;
        invalidate();
    }

    public String getCustomTitle() { return customTitle; }

    /** 备注字段（时间水印 / 日期水印 专属，可自定义填写内容） */
    public void setRemark(String r) { this.remark = r == null ? "" : r; invalidate(); }
    public String getRemark() { return remark; }

    /** 读取某模板独立保存的备注并应用到当前实例 */
    public void loadRemark(int tpl) {
        try {
            remark = PrefsUtil.getString(remarkKey(tpl), "");
        } catch (Exception ignore) { }
        invalidate();
    }

    /** 把当前备注持久化到指定模板的槽位 */
    public void persistRemark(int tpl) {
        try {
            PrefsUtil.putString(remarkKey(tpl), remark);
        } catch (Exception ignore) { }
    }

    /** 返回当前自定义字段副本（格式：List<String[]>，每个元素 [label, value]） */
    public List<String[]> getCustomFields() {
        List<String[]> copy = new ArrayList<>();
        for (String[] f : customFields) {
            copy.add(new String[]{f != null && f.length > 0 ? f[0] : "",
                    f != null && f.length > 1 ? f[1] : "",
                    f != null && f.length > 2 ? f[2] : ""});
        }
        return copy;
    }

    public static List<String[]> parseCustomFields(String json) {
        List<String[]> list = new ArrayList<>();
        if (TextUtils.isEmpty(json)) return list;
        try {
            JSONArray arr = new JSONArray(json);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                list.add(new String[]{o.optString("label", ""), o.optString("value", ""), o.optString("bind", "")});
            }
        } catch (Exception ignore) { }
        return list;
    }

    public static String serializeCustomFields(List<String[]> fields) {
        try {
            JSONArray arr = new JSONArray();
            for (String[] f : fields) {
                JSONObject o = new JSONObject();
                o.put("label", f != null && f.length > 0 ? f[0] : "");
                o.put("value", f != null && f.length > 1 ? f[1] : "");
                o.put("bind", f != null && f.length > 2 ? f[2] : "");
                arr.put(o);
            }
            return arr.toString();
        } catch (Exception ignore) { }
        return "[]";
    }

    public void refreshTime() {
        // ★ 时间取自统一时间源（网络校准后即为真实网络时间，防用户改手机时钟造假）
        Date now = new Date(TimeSource.nowMillis());
        timeStr = new SimpleDateFormat("HH:mm", Locale.CHINA).format(now);
        dateStr = new SimpleDateFormat("yyyy.MM.dd", Locale.CHINA).format(now);
        weekStr = new SimpleDateFormat("EEEE", Locale.CHINA).format(now);
        recomputeAntiFakeCode();
        invalidate();
    }

    /** 重新计算防伪码（预览用轻量码，不含 nonce，避免每秒重算） */
    private void recomputeAntiFakeCode() {
        antiFakeCode = AntiFakeCode.previewCode(TimeSource.nowMillis(), wmLat, wmLng, deviceId);
    }

    public String getAntiFakeCode() { return antiFakeCode; }

    /**
     * 生成可供后台搜索/展示的水印信息文本。
     * 每行格式：字段名：值，与水印卡片显示保持一致，便于后台按字段名搜索。
     */
    public String buildWaterInfoText() {
        StringBuilder sb = new StringBuilder();
        if (template >= 0 && template < TPL_NAMES.length) {
            sb.append("模板：").append(TPL_NAMES[template]).append("\n");
        }
        if (template != TPL_DATE) {
            sb.append("时间：").append(fmtTime()).append("\n");
        } else {
            sb.append("日期：").append(dateStr).append("\n");
            sb.append("星期：").append(weekStr).append("\n");
        }
        if (!TextUtils.isEmpty(address)) {
            sb.append("地点：").append(address).append("\n");
        }
        if (!TextUtils.isEmpty(latLngStr)) {
            sb.append("经纬度：").append(latLngStr).append("\n");
        }
        if (!TextUtils.isEmpty(weather)) {
            sb.append("天气：").append(weather).append("\n");
        }
        for (String[] f : customFields) {
            if (f == null) continue;
            String label = f.length > 0 ? f[0] : "";
            String value = f.length > 1 ? f[1] : "";
            if (TextUtils.isEmpty(label) && TextUtils.isEmpty(value)) continue;
            if (TextUtils.isEmpty(label)) label = "备注";
            sb.append(label).append("：").append(value).append("\n");
        }
        if (!TextUtils.isEmpty(antiFakeCode)) {
            sb.append("防伪：").append(antiFakeCode).append("\n");
        }
        // 备注：仅时间水印 / 日期水印 模板显示（与卡片渲染保持一致）
        if ((template == TPL_TIME || template == TPL_DATE) && !TextUtils.isEmpty(remark)) {
            sb.append("备注：").append(remark).append("\n");
        }
        return sb.toString().trim();
    }

    /**
     * 导航二维码外部绘制钩子：由 LegacyWatermarkBridge 注入，
     * 让取景预览、编辑器预览与烧制成片共用同一套扫码导航绘制（右上角 · 19%）。
     */
    public interface NavQrDrawer {
        void draw(Canvas canvas, int width, int height);
    }
    private NavQrDrawer navQrDrawer;

    public void setNavQrDrawer(NavQrDrawer drawer) {
        this.navQrDrawer = drawer;
        invalidate();
    }

    /**
     * 拍照前调用：生成完整防伪票据（含一次性 nonce 的防伪码 + 验真 URL）。
     * 之后 applyTo() 合成照片时会把防伪码以紧凑文字形式画进水印卡片。
     */
    public void prepareCapture() {
        try {
            ticket = AntiFakeCode.make(TimeSource.nowMillis(), wmLat, wmLng, deviceId);
            antiFakeCode = ticket.code;
        } catch (Exception e) {
            ticket = null;
            recomputeAntiFakeCode();
        }
        invalidate();
    }

    /** 拍照前记录照片尺寸，用于横屏对齐校准 */
    public void setCaptureSize(int w, int h) {
        this.captureW = w;
        this.captureH = h;
    }

    /** 拍照完成后调用：清除拍照态的防伪票据，恢复预览 */
    public void clearCapture() {
        ticket = null;
        captureW = 0; captureH = 0; // 重置照片尺寸，避免后续预览用上一张照片尺寸算水印大小
        recomputeAntiFakeCode();
        invalidate();
    }

    /** 拍照态的防伪票据（含验真 URL）；预览态为 null */
    public AntiFakeCode.Ticket getAntiFakeTicket() { return ticket; }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        drawWatermark(canvas, getWidth(), getHeight(), true);
    }

    public Bitmap applyTo(Bitmap photo) {
        if (template == TPL_NONE) return photo;
        // 必须复制到独立 Bitmap，绝不在原图上绘制，否则双存时的"原图版"会被画上水印。
        Bitmap out = photo.copy(Bitmap.Config.ARGB_8888, true);
        Canvas canvas = new Canvas(out);
        drawWatermark(canvas, out.getWidth(), out.getHeight(), false);
        return out;
    }

    /**
     * 仅把水印渲染到一张透明背景的 Bitmap（不依赖已有照片）。
     * 用于视频水印烧录：按视频帧宽高生成，水印位置/字号随宽高自适应。
     * 无水印模板时返回全透明 Bitmap（调用方据此跳过烧录）。
     */
    public Bitmap renderToBitmap(int w, int h) {
        if (template == TPL_NONE || w <= 0 || h <= 0) {
            return Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888);
        }
        // 视频帧始终按自身坐标系正向渲染水印（播放时由视频元数据负责旋转），
        // 这里临时强制 wmRotation=0，避免预览层的重力旋转影响视频水印。
        int savedRot = wmRotation;
        wmRotation = 0;
        Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(out);
        drawWatermark(canvas, w, h, false);
        wmRotation = savedRot;
        return out;
    }

    // ==================== 核心绘制（紧凑版） ====================

    private void drawWatermark(Canvas c, int w, int h, boolean preview) {
        if (template == TPL_NONE || w <= 0 || h <= 0) return;
        drawPreview = preview;
        // ★ 统一在「可视空间」计算：用户实际看到的朝向。
        //   预览时 Activity 锁定竖屏，传入的(w,h)是竖屏画布尺寸(PW×PH)；
        //   当设备横屏(deviceOri=90/270)时，用户看到的是横向画面，
        //   故把可视尺寸换算为(长边 × 短边)=(PH×PW)，与拍照帧(已是正确朝向)一致。
        //   这样预览与拍照共用同一套位置/尺寸逻辑，彻底实现所见即所得。
        int VW, VH;
        if (preview && (deviceOri == 90 || deviceOri == 270)) {
            VW = Math.max(w, h);
            VH = Math.min(w, h);
        } else {
            VW = w; VH = h;
        }
        // 基准单位：放大水印。分母 460 由用户要求"再大一点"从 520 调小。
        // 若已知照片尺寸(captureW>0)，优先用它校准 u 值，保证预览与照片水印大小一致。
        float refW = (captureW > 0) ? captureW : VW;
        float refH = (captureH > 0) ? captureH : VH;
        // 基准单位必须取【短边】，保证横竖屏水印尺寸、边距完全一致。
        float u = Math.min(refW, refH) / 460f;
        float[] origin = calcOrigin(VW, VH, u);
        switch (template) {
            case TPL_TIME: drawTplTime(c, VW, VH, u, origin); break;
            case TPL_PROJECT: drawTplProject(c, VW, VH, u, origin); break;
            case TPL_ATTENDANCE: drawTplAttendance(c, VW, VH, u, origin); break;
            case TPL_CUSTOM: drawTplCustom(c, VW, VH, u, origin); break;
            case TPL_DATE: drawTplDate(c, VW, VH, u, origin); break;
            case TPL_SAFETY: drawTplSafety(c, VW, VH, u, origin); break;
            default:
                if (isPresetTemplate(template) && preset != null) drawPreset(c, VW, VH, u);
                break;
        }
        // 导航二维码作为独立图层绘在画面上，与水印卡片/防伪角标互不遮挡
        if (navQrDrawer != null) navQrDrawer.draw(c, VW, VH);
    }

    // ==================== 通用白底卡片渲染（白底黑字 + 透明度可调） ====================

    /** 时间显示文本：按 timeMode 控制是否包含具体时间 */
    private String fmtTime() {
        if (timeMode == 1) return dateStr + "  " + weekStr;            // 仅日期
        if (timeMode == 2) return timeStr;                              // 仅时间
        return dateStr + "  " + timeStr + "  " + weekStr;               // 日期+时间
    }

    /** 构建基础行列表（供自定义模板使用） */
    private List<String[]> buildBaseRows() {
        List<String[]> rows = new ArrayList<>();
        // 时间显示模式：0=日期+时间 1=仅日期 2=仅时间
        int mode = PrefsUtil.getInt("tmpl_time_mode", 0);
        boolean showLocation = PrefsUtil.getBoolean("tmpl_show_location", true);
        boolean showCoords = PrefsUtil.getBoolean("tmpl_show_coords", true);

        // 时间（按模式控制日期/时间/星期的组合显示）
        if (mode == 0) {
            rows.add(new String[]{"时间", fmtTime()});
        } else if (mode == 1) {
            rows.add(new String[]{"日期", dateStr + "  " + weekStr});
        } else if (mode == 2) {
            rows.add(new String[]{"时间", timeStr});
        }

        // 地点
        if (showLocation) {
            rows.add(new String[]{"地点", TextUtils.isEmpty(address) ? "定位中..." : address});
        }

        // 经纬度
        if (showCoords && !TextUtils.isEmpty(latLngStr)) {
            rows.add(new String[]{"经纬度", latLngStr});
        }

        addCustomFields(rows);
        if (!TextUtils.isEmpty(remark)) rows.add(new String[]{"备注", remark});
        if (showAntiFakeInCard && !TextUtils.isEmpty(antiFakeCode)) rows.add(new String[]{"防伪", antiFakeCode});
        return rows;
    }

    /** 把自定义字段追加进行列表 */
    private void addCustomFields(List<String[]> rows) {
        for (String[] f : customFields) {
            if (f == null) continue;
            String label = f.length > 0 ? f[0] : "";
            String value = f.length > 1 ? f[1] : "";
            if (TextUtils.isEmpty(label) && TextUtils.isEmpty(value)) continue;
            rows.add(new String[]{label, value});
        }
    }

    /** 把备注追加进行列表（仅当备注非空时；防伪始终在最后，故插入到防伪行之前） */
    private void addRemark(List<String[]> rows) {
        if (TextUtils.isEmpty(remark)) return;
        int idx = rows.size() - 1; // buildBaseRows 末尾是防伪行
        if (showAntiFakeInCard && idx >= 0 && "防伪".equals(rows.get(idx)[0])) {
            rows.add(idx, new String[]{"备注", remark});
        } else {
            rows.add(new String[]{"备注", remark});
        }
    }

    // ==================== 安全交底内置水印模板（不依赖后台模板体系） ====================

    /**
     * 安全交底专用水印：固定 11 行 ——
     * 时间 / 地点 / 经纬度 / 天气 / 施工类别 / 施工项目 / 施工单位 / 站点·段落 / 施工人员 / 备注说明 / 防伪。
     *
     * 样式与打印版交底单一致：白字 + 黑色描边直接叠在照片上（无底色），
     * 标签列两端对齐到统一宽度、"："对齐同一竖线，值超长自动折行并与值首列对齐。
     *
     * 该模板完全内置：不读取后台模板配置、不读取预置模板、不读取本地模板字段；
     * 交底内容只来自「安全交底表单」通过 setCustomFields 注入的 6 个字段。
     */
    private void drawTplSafety(Canvas c, int w, int h, float u, float[] origin) {
        // 内置交底模板：行序与安全交底单一致，某项为空也不增删行，版式稳定。
        // 渲染复用通用卡片 drawCard()：字体大小 / 背景透明度 / 背景色 / 背景尺寸 / 位置(含拖动)
        // 全部走「水印外观」页保存的本地样式 → 交底照片外观可自由调节，且与经典模板观感统一。
        // （透明度调到 20% 以下时，卡片渲染会自动切成"白字加粗无底色"的浮字样式）
        List<String[]> rows = new ArrayList<>();
        rows.add(new String[]{"时间", dateStr + " " + timeStr + " " + weekStr});
        rows.add(new String[]{"地点", TextUtils.isEmpty(address) ? "定位中..." : address});
        rows.add(new String[]{"经纬度", TextUtils.isEmpty(latLngStr) ? "定位中..." : latLngStr});
        rows.add(new String[]{"天气", weather == null ? "" : weather});
        rows.add(new String[]{"施工类别", safetyFieldValue("施工类别")});
        rows.add(new String[]{"施工项目", safetyFieldValue("施工项目")});
        rows.add(new String[]{"施工单位", safetyFieldValue("施工单位")});
        rows.add(new String[]{"站点/段落", safetyFieldValue("站点/段落")});
        rows.add(new String[]{"施工人员", safetyFieldValue("施工人员")});
        rows.add(new String[]{"备注说明", safetyFieldValue("备注说明")});
        if (showAntiFakeInCard) rows.add(new String[]{"防伪", antiFakeCode});
        drawCard(c, w, h, u, origin, "安全交底", rows);
    }

    /** 安全交底模板专用：按标签从交底字段中取值（找不到返回空串） */
    private String safetyFieldValue(String label) {
        for (String[] f : customFields) {
            if (f == null || f.length == 0) continue;
            if (label.equals(f[0])) return (f.length > 1 && f[1] != null) ? f[1] : "";
        }
        return "";
    }

    /** 白字 + 黑描边绘制单行文字（先描边后填充，任意照片底色上都清晰可读） */
    private void drawTextOutlined(Canvas c, Paint p, String text, float x, float baseline, float strokeW) {
        if (TextUtils.isEmpty(text)) return;
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(strokeW);
        p.setStrokeJoin(Paint.Join.ROUND);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setColor(0xCC000000);
        c.drawText(text, x, baseline, p);
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xFFFFFFFF);
        c.drawText(text, x, baseline, p);
    }

    /** 两端对齐 + 描边的单行文字（安全交底标签列专用） */
    private void drawJustifiedOutlined(Canvas c, Paint p, String text, float x, float baseline,
                                       float targetW, float strokeW) {
        if (TextUtils.isEmpty(text)) return;
        float textW = p.measureText(text);
        if (text.length() <= 1 || textW >= targetW) {
            drawTextOutlined(c, p, text, x, baseline, strokeW);
            return;
        }
        int n = text.length();
        float gap = (targetW - textW) / (n - 1);
        float cx = x;
        for (int i = 0; i < n; i++) {
            String ch = text.substring(i, i + 1);
            drawTextOutlined(c, p, ch, cx, baseline, strokeW);
            cx += p.measureText(ch) + gap;
        }
    }

    /** 模板5：日期水印（仅日期，不含时间） */
    private void drawTplDate(Canvas c, int w, int h, float u, float[] origin) {
        List<String[]> rows = new ArrayList<>();
        rows.add(new String[]{"日期", dateStr});
        rows.add(new String[]{"星期", weekStr + (TextUtils.isEmpty(weather) ? "" : "  " + weather)});
        rows.add(new String[]{"地点", TextUtils.isEmpty(address) ? "定位中..." : address});
        addCustomFields(rows);
        if (!TextUtils.isEmpty(remark)) rows.add(new String[]{"备注", remark});
        drawCard(c, w, h, u, origin, null, rows);
    }

    /** 模板1：时间水印（白底黑字卡片） */
    private void drawTplTime(Canvas c, int w, int h, float u, float[] origin) {
        List<String[]> rows = buildBaseRows();
        addRemark(rows);
        drawCard(c, w, h, u, origin, "时间水印", rows);
    }

    /** 模板2：工程打卡 */
    private void drawTplProject(Canvas c, int w, int h, float u, float[] origin) {
        drawCard(c, w, h, u, origin, "打  卡", buildBaseRows());
    }

    /** 模板3：考勤打卡 */
    private void drawTplAttendance(Canvas c, int w, int h, float u, float[] origin) {
        List<String[]> rows = new ArrayList<>();
        rows.add(new String[]{"时间", fmtTime()});
        rows.add(new String[]{"日期", dateStr + "  " + weekStr});
        rows.add(new String[]{"地点", TextUtils.isEmpty(address) ? "定位中..." : address});
        addCustomFields(rows);
        drawCard(c, w, h, u, origin, "考勤打卡", rows);
    }

    /** 模板4：自定义（支持标题+自定义字段） */
    private void drawTplCustom(Canvas c, int w, int h, float u, float[] origin) {
        drawCard(c, w, h, u, origin, TextUtils.isEmpty(customTitle) ? null : customTitle, buildBaseRows());
    }

    /**
     * 通用白底卡片渲染：先画白色半透明背景（在文字之下），再画黑色文字。
     * 支持按模板独立控制的：字体缩放(fontScale) / 背景尺寸(bgSizeScale)。
     * 水印始终正向显示，不随设备方向旋转，仅按 position 定位到指定角。
     * @param title 标题（可为 null）；非 null 时作为加粗黑字标题行
     * @param rows  行数据，每行为 [标签, 值]
     */
    private void drawCard(Canvas c, int w, int h, float u, float[] origin,
                          String title, List<String[]> rows) {
        if (rows == null || rows.isEmpty()) return;
        float gu = u * bgSizeScale;   // 几何尺寸单位（受"背景尺寸"控制，独立于字号）
        float fu = u * fontScale;     // 字号单位（受"字体大小"控制）
        float cardW = 236 * gu;

        float titleH = TextUtils.isEmpty(title) ? 0 : 30 * fu;
        float rowH = 19f * fu;
        float pad = 9 * gu;

        // 先测出标签列统一宽度，用于计算值可用宽度
        Paint measurePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        measurePaint.setTypeface(Typeface.DEFAULT);
        measurePaint.setTextSize(13f * fu);
        float labelColW = 0;
        for (String[] row : rows) {
            if (row != null && !TextUtils.isEmpty(row[0])) {
                float lw = measurePaint.measureText(row[0]);
                if (lw > labelColW) labelColW = lw;
            }
        }
        // 标签列最多占卡片可用宽度的 60%，避免把值挤没
        labelColW = Math.min(labelColW, (cardW - pad * 2) * 0.6f);
        float colonW = measurePaint.measureText("：");
        float labelValueGap = 3 * gu;

        // 预先测量每行值需要几行（长单位名称自动换行，最多 3 行）
        List<List<String>> rowValueLines = new ArrayList<>();
        int totalValueLines = 0;
        for (String[] row : rows) {
            boolean isAntiFake = "防伪".equals(row[0]);
            String val = row[1] == null ? "" : row[1];
            float valSize = isAntiFake ? 10f * fu : 13f * fu;
            measurePaint.setTextSize(valSize);
            float maxValW = cardW - pad * 2 - labelColW - colonW - labelValueGap;
            List<String> lines = breakLines(measurePaint, val, Math.max(1f, maxValW), 3);
            if (lines.isEmpty()) lines.add("");
            rowValueLines.add(lines);
            totalValueLines += lines.size();
        }

        float bodyH = totalValueLines * rowH + pad;
        float cardH = titleH + bodyH + pad;

        // ===== 水印位置：统一在「可视空间」计算（预览与拍照共用，所见即所得）=====
        // 此处 w/h 已是可视空间尺寸（drawWatermark 已为横屏预览换算成 长×短）。
        // 预览态：基于 position 角 + 用户拖动偏移并钳制，同时记录归一化锚点 normX/normY；
        // 拍照/视频态：直接用归一化锚点反算（两边同处一个可视空间，无需再换算方向）。
        // 文字始终正向显示（可读），不随设备方向旋转。
        float left, top, bottom;
        if (drawPreview) {
            float baseLeft = (position == 1 || position == 3) ? (w - cardW - 10 * gu) : (10 * gu);
            float baseTop  = (position == 2 || position == 3) ? (12 * gu) : ((h - 12 * gu) - cardH);
            float offLeft = baseLeft + offsetX;
            float offTop  = baseTop + offsetY;
            float maxLeft = w - cardW, maxTop = h - cardH;
            float cl = (maxLeft < 0) ? maxLeft / 2f : Math.max(0, Math.min(maxLeft, offLeft));
            float ct = (maxTop < 0) ? maxTop / 2f : Math.max(0, Math.min(maxTop, offTop));
            // 写回偏移（仅预览），保证拖动手感连续、且下次绘制不跑位
            offsetX += (cl - offLeft);
            offsetY += (ct - offTop);
            left = cl; top = ct;
            // 记录归一化锚点（卡片左上角占“可视空间可用区域”的比例），供拍照反算
            normX = left / Math.max(1f, w - cardW);
            normY = top / Math.max(1f, h - cardH);
            lastPreviewW = w; lastPreviewH = h;
            anchorInitialized = true;
        } else {
            // 拍照 / 视频：用归一化锚点，与预览所见一致
            if (!anchorInitialized) {
                // 兜底（拍照前一定走过预览，正常不会进这里）：按 position 给默认角
                normX = (position == 1 || position == 3) ? 0.99f : 0.01f;
                normY = (position == 2 || position == 3) ? 0.01f : 0.99f;
            }
            left = normX * Math.max(1f, w - cardW);
            top  = normY * Math.max(1f, h - cardH);
        }
        bottom = top + cardH;

        // 可视空间卡片矩形（命中检测比对基准，单位与触摸点映射一致）
        cardRectVisual.set(left, top, left + cardW, bottom);

        // 预览时把「可视空间」映射到「竖屏画布坐标系」：
        // Activity 锁定竖屏，整窗会被系统按 deviceOri 旋转显示。
        // 例：deviceOri=90（左横屏）系统把竖屏画布顺时针转 90° 才能显示成横屏，
        //     因此 visual→竖屏画布 应逆时针转 90°，即 -deviceOri。
        // 之前写成 +deviceOri，导致水印被系统再转一次后方向/位置都跑到对侧。
        c.save();
        if (drawPreview) {
            drawMatrix.reset();
            drawMatrix.postRotate(-deviceOri, w / 2f, h / 2f);
            drawMatrix.postTranslate(getWidth() / 2f - w / 2f, getHeight() / 2f - h / 2f);
            c.concat(drawMatrix);
            // 同步逆矩阵：命中检测/拖动时把竖屏画布坐标的触摸点转回可视空间
            if (!invMatrix.invert(drawMatrix)) invMatrix.reset();
            cardRect.set(cardRectVisual);
        } else {
            drawMatrix.reset();
            invMatrix.reset();
            cardRect.set(cardRectVisual);
        }

        // ★ 透明度低于 20%（背景不透明度 alpha < 51）时，文字改为白色并加粗，
        //   保证在极淡背景或深色照片上仍清晰可读（与界面“背景透明度”滑块语义一致）。
        //   加粗对全部水印文字生效（标题恒定加粗，所有行文字统一加粗），不依赖是否变白。
        boolean lowAlpha = bgAlpha < LOW_ALPHA_THRESHOLD;
        int textColor = lowAlpha ? 0xFFFFFFFF : TEXT_COLOR;
        Typeface rowTf = lowAlpha ? Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                                  : Typeface.DEFAULT;

        Paint tp = new Paint(Paint.ANTI_ALIAS_FLAG);

        // 卡片背景：先按整体圆角裁剪，再分别绘制 body + 标题栏
        c.save();
        Path cardPath = new Path();
        cardPath.addRoundRect(new RectF(left, top, left + cardW, bottom), 5 * gu, 5 * gu, Path.Direction.CW);
        c.clipPath(cardPath);

        // 白色半透明 body 背景
        tp.setColor(bgColor());
        c.drawRect(left, top, left + cardW, bottom, tp);

        // 标题栏（顶部彩色横条，默认蓝色）
        if (!TextUtils.isEmpty(title)) {
            // titleBgColor 以 24 位 RGB 存储，绘制前补满不透明 alpha
            int tbc = titleBgColor >= 0 ? (0xFF000000 | titleBgColor) : Color.parseColor("#2563eb");
            tp.setColor(tbc);
            c.drawRect(left, top, left + cardW, top + titleH, tp);
        }
        c.restore();

        float ry;
        // 标题文字（白色、居中）
        if (!TextUtils.isEmpty(title)) {
            tp.setColor(Color.WHITE);
            tp.setTextSize(15 * fu);
            tp.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
            float titleW = tp.measureText(title);
            c.drawText(title, left + (cardW - titleW) / 2, top + titleH / 2 + 5.5f * fu, tp);
            ry = top + titleH + pad / 2;
        } else {
            ry = top + pad / 2;
        }

        // 行：标签列两端对齐（汉字间均匀插入空格拉伸至等宽），冒号统一竖线，值自动换行
        for (int i = 0; i < rows.size(); i++) {
            String[] row = rows.get(i);
            List<String> lines = rowValueLines.get(i);
            float firstBaseline = ry + rowH - 5.5f * fu;
            boolean isAntiFake = "防伪".equals(row[0]);
            String label = row[0];
            float valSize = isAntiFake ? 10f * fu : 13f * fu;

            // 标签：两端对齐拉伸（汉字间补空格），右边界（冒号）统一在一条竖线
            if (!TextUtils.isEmpty(label)) {
                tp.setColor(textColor);
                tp.setTextSize(13f * fu);
                tp.setTypeface(rowTf);
                drawJustifiedText(c, tp, label, left + pad, firstBaseline, labelColW);
            }
            // 冒号紧贴标签列右侧
            tp.setColor(textColor);
            tp.setTextSize(13f * fu);
            tp.setTypeface(rowTf);
            c.drawText("：", left + pad + labelColW, firstBaseline, tp);

            // 值从标签列右侧统一列开始左对齐，超长自动换行
            tp.setColor(textColor);
            tp.setTextSize(valSize);
            tp.setTypeface(rowTf);
            float valX = left + pad + labelColW + colonW + labelValueGap;
            for (int j = 0; j < lines.size(); j++) {
                c.drawText(lines.get(j), valX, firstBaseline + j * rowH, tp);
            }
            ry += rowH * lines.size();
        }
        c.restore();
    }

    /**
     * 把文字在 [x, x+targetW] 区间内做两端对齐：汉字间均匀插入空格拉伸，
     * 实现类似"经　　度 / 拍摄时间"的双列两端对齐排版。单字或已超宽则原样绘制。
     */
    private void drawJustifiedText(Canvas c, Paint p, String text, float x, float baseline, float targetW) {
        if (TextUtils.isEmpty(text)) return;
        float textW = p.measureText(text);
        if (text.length() <= 1 || textW >= targetW) {
            c.drawText(text, x, baseline, p);
            return;
        }
        int n = text.length();
        float gap = (targetW - textW) / (n - 1);
        float cx = x;
        for (int i = 0; i < n; i++) {
            String ch = text.substring(i, i + 1);
            c.drawText(ch, cx, baseline, p);
            cx += p.measureText(ch) + gap;
        }
    }

    private float[] calcOrigin(int w, int h, float u) {
        float margin = 10 * u;
        switch (position) {
            case 1: return new float[]{w - 210 * u - margin, 0};
            case 2: return new float[]{margin, 0};
            case 3: return new float[]{w - 210 * u - margin, 0};
            default: return new float[]{margin, 0};
        }
    }

    private static List<String> breakLines(Paint p, String text, float maxWidth, int maxLines) {
        List<String> lines = new ArrayList<>();
        if (TextUtils.isEmpty(text)) return lines;
        int start = 0;
        while (start < text.length() && lines.size() < maxLines) {
            int count = p.breakText(text, start, text.length(), true, maxWidth, null);
            if (count <= 0) break;
            String line = text.substring(start, start + count);
            if (lines.size() == maxLines - 1 && start + count < text.length()) {
                while (line.length() > 1 && p.measureText(line + "…") > maxWidth) {
                    line = line.substring(0, line.length() - 1);
                }
                line += "…";
            }
            lines.add(line);
            start += count;
        }
        return lines;
    }

    // ==================== 预置模板渲染（模板库设计款） ====================

    /** 预置模板卡片统一宽度（u 单位） */
    private static final float PRESET_CARD_W = 240f;
    /** 高亮字段条背景色（截图中的黄色高亮） */
    private static final int HIGHLIGHT_YELLOW = Color.parseColor("#F5C518");

    /** 预置模板绘制入口：测量 → 定位（与 drawCard 共用锚点/拖动/矩阵逻辑）→ 绘制 */
    private void drawPreset(Canvas c, int w, int h, float u) {
        // App 端可调：字体大小(fontScale) + 背景尺寸(bgSizeScale) 合并为整体缩放，安全直观
        u = u * fontScale * bgSizeScale;
        // 居中大字族 / 防盗平铺族：全屏布局（防盗族=Word 式全图斜铺文字），
        // 卡片占满画面，不支持拖动（无可移动空间，定位由内部逻辑接管）
        if (preset != null && (preset.tplType == TPL_PRESET_CENTER || preset.tplType == TPL_PRESET_ANTITHEFT)) {
            float[] lt = placePresetCard(c, w, h, u, w, h);
            if (preset.tplType == TPL_PRESET_CENTER) {
                drawCenterCard(c, lt[0], lt[1], u, w, h);
            } else {
                drawAntitheftCard(c, lt[0], lt[1], u, w, h);
            }
            c.restore(); // 配对 placePresetCard 内部的 save
            // 防伪徽章统一画在照片右下角（不受矩阵/拖动影响），居中族与防盗族都画
            drawAntiFakeBadge(c, 0, 0, u, w, h);
            return;
        }
        float[] sz = measurePreset(u);
        float[] lt = placePresetCard(c, w, h, u, sz[0], sz[1]);
        drawPresetContent(c, lt[0], lt[1], u);
        c.restore(); // 配对 placePresetCard 内部的 save
        // 防伪徽章统一画在照片右下角（不受卡片位置/拖动影响）
        drawAntiFakeBadge(c, 0, 0, u, w, h);
    }

    /** 渲染预置模板到精确尺寸的 Bitmap（模板库网格预览用，跳过定位/矩阵） */
    public Bitmap renderPresetCard(int widthPx) {
        if (preset == null || widthPx <= 0) {
            return Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888);
        }
        float u = widthPx / 260f;
        // App 端可调：字体大小(fontScale) + 背景尺寸(bgSizeScale) 合并为整体缩放
        u = u * fontScale * bgSizeScale;
        // 居中大字族 / 防盗平铺族：按 3:4 模拟画面绘制，铺灰底模拟照片背景
        if (preset.tplType == TPL_PRESET_CENTER || preset.tplType == TPL_PRESET_ANTITHEFT) {
            int bw = widthPx;
            int bh = Math.round(widthPx * 4f / 3f);
            Bitmap out = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888);
            Canvas pc = new Canvas(out);
            pc.drawColor(Color.parseColor("#8B92A2"));
            if (preset.tplType == TPL_PRESET_CENTER) {
                drawCenterCard(pc, 0, 0, u, bw, bh);
                drawAntiFakeBadge(pc, 0, 0, u, bw, bh);
            } else {
                drawAntitheftCard(pc, 0, 0, u, bw, bh);
                drawAntiFakeBadge(pc, 0, 0, u, bw, bh);
            }
            return out;
        }
        float[] sz = measurePreset(u);
        int bw2 = Math.max(1, Math.round(sz[0]));
        int bh2 = Math.max(1, Math.round(sz[1]));
        Bitmap out2 = Bitmap.createBitmap(bw2, bh2, Bitmap.Config.ARGB_8888);
        Canvas pc2 = new Canvas(out2);
        drawPresetContent(pc2, 0, 0, u);
        drawAntiFakeBadge(pc2, 0, 0, u, bw2, bh2);
        return out2;
    }

    /** 渲染经典卡片（旧 drawCard 系模板）到 Bitmap：居中锚点绘制后按卡片区域裁剪（模板库预览用） */
    public Bitmap renderClassicCard(int widthPx) {
        if (widthPx <= 0) return Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888);
        int big = widthPx * 2;
        float sx = normX, sy = normY;
        boolean sa = anchorInitialized;
        int sr = wmRotation;
        normX = 0.5f; normY = 0.5f; anchorInitialized = true; wmRotation = 0;
        Bitmap tmp = Bitmap.createBitmap(big, big, Bitmap.Config.ARGB_8888);
        drawWatermark(new Canvas(tmp), big, big, false);
        normX = sx; normY = sy; anchorInitialized = sa; wmRotation = sr;
        android.graphics.RectF r = cardRectVisual;
        int pad = big / 60;
        int x = Math.max(0, Math.round(r.left) - pad);
        int y = Math.max(0, Math.round(r.top) - pad);
        int bw = Math.min(big - x, Math.round(r.width()) + pad * 2);
        int bh = Math.min(big - y, Math.round(r.height()) + pad * 2);
        if (bw <= 0 || bh <= 0) return tmp;
        return Bitmap.createBitmap(tmp, x, y, bw, bh);
    }

    /**
     * 预置模板卡片定位：与 drawCard 相同的位置/拖动/矩阵逻辑。
     * 注意：本方法内部 c.save() 并 concat 预览矩阵，调用方绘制完成后必须 c.restore()。
     * @return [left, top]
     */
    private float[] placePresetCard(Canvas c, int w, int h, float gu, float cardW, float cardH) {
        float left, top;
        // 居中大字族 / 防盗平铺族：默认锚点为画面正中（占满全屏，拖动无意义）
        boolean centerTpl = (preset != null
                && (preset.tplType == TPL_PRESET_CENTER || preset.tplType == TPL_PRESET_ANTITHEFT));
        if (drawPreview) {
            float baseLeft = centerTpl ? ((w - cardW) / 2f)
                    : ((position == 1 || position == 3) ? (w - cardW - 10 * gu) : (10 * gu));
            float baseTop  = centerTpl ? ((h - cardH) / 2f)
                    : ((position == 2 || position == 3) ? (12 * gu) : ((h - 12 * gu) - cardH));
            float offLeft = baseLeft + offsetX;
            float offTop  = baseTop + offsetY;
            float maxLeft = w - cardW, maxTop = h - cardH;
            float cl = (maxLeft < 0) ? maxLeft / 2f : Math.max(0, Math.min(maxLeft, offLeft));
            float ct = (maxTop < 0) ? maxTop / 2f : Math.max(0, Math.min(maxTop, offTop));
            offsetX += (cl - offLeft);
            offsetY += (ct - offTop);
            left = cl; top = ct;
            normX = left / Math.max(1f, w - cardW);
            normY = top / Math.max(1f, h - cardH);
            lastPreviewW = w; lastPreviewH = h;
            anchorInitialized = true;
        } else {
            if (!anchorInitialized) {
                if (centerTpl) {
                    normX = 0.5f; normY = 0.5f;
                } else {
                    normX = (position == 1 || position == 3) ? 0.99f : 0.01f;
                    normY = (position == 2 || position == 3) ? 0.01f : 0.99f;
                }
            }
            left = normX * Math.max(1f, w - cardW);
            top  = normY * Math.max(1f, h - cardH);
        }
        cardRectVisual.set(left, top, left + cardW, top + cardH);
        c.save();
        if (drawPreview) {
            drawMatrix.reset();
            drawMatrix.postRotate(-deviceOri, w / 2f, h / 2f);
            drawMatrix.postTranslate(getWidth() / 2f - w / 2f, getHeight() / 2f - h / 2f);
            c.concat(drawMatrix);
            if (!invMatrix.invert(drawMatrix)) invMatrix.reset();
            cardRect.set(cardRectVisual);
        } else {
            drawMatrix.reset();
            invMatrix.reset();
            cardRect.set(cardRectVisual);
        }
        return new float[]{left, top};
    }

    /** 测量预置模板卡片尺寸，返回 [宽, 高]（像素） */
    private float[] measurePreset(float u) {
        switch (preset.tplType) {
            case TPL_PRESET_BIGTIME: return measureBigTime(u);
            case TPL_PRESET_HEADER: return measureHeader(u);
            case TPL_PRESET_ICONROWS:
                return new float[]{PRESET_CARD_W * u, (30 + 8 + F().length * 22 + 12) * u};
            case TPL_PRESET_FULLCOLOR:
                return "fire_inspect".equals(preset.layout) ? measureFire(u) : measureFullBigTime(u);
            case TPL_PRESET_SCENE:
                return new float[]{PRESET_CARD_W * u, (12 + 28 + 8 + F().length * 20 + 12) * u};
            // 防盗平铺族走全屏路径（drawPreset 专用），不走卡片测量
            case TPL_PRESET_CENTER:
                return measureCenter(u);
        }
        return new float[]{PRESET_CARD_W * u, 60 * u};
    }

    /** 绘制预置模板内容（不含定位/矩阵），(left,top) 为卡片左上角 */
    private void drawPresetContent(Canvas c, float left, float top, float u) {
        switch (preset.tplType) {
            case TPL_PRESET_BIGTIME: drawBigTimeCard(c, left, top, u); break;
            case TPL_PRESET_HEADER: drawHeaderCard(c, left, top, u); break;
            case TPL_PRESET_ICONROWS: drawIconRowsCard(c, left, top, u); break;
            case TPL_PRESET_FULLCOLOR:
                if ("fire_inspect".equals(preset.layout)) drawFireCard(c, left, top, u);
                else drawFullBigTimeCard(c, left, top, u);
                break;
            case TPL_PRESET_SCENE: drawSceneCard(c, left, top, u); break;
            // 防盗平铺族/居中大字族不走此处（drawPreset/renderPresetCard 专用路径，需全屏宽高）
        }
    }

    /**
     * 预置模板（设计款）下，把项目档案值写入「标签命中项目字段」的文本槽位。
     *
     * 背景：预置模板的字段值存放在各自的槽位（presetFieldKey），渲染时完全不读取
     * customFields，而项目档案（项目名称/建设单位/施工单位/监理责任人…）正是通过
     * customFields 下发的。因此团队+项目模式下若不显式回填，照片上就看不到这些
     * 必填信息（这是"预置模板一选，水印里项目字段全消失"的根因）。
     *
     * 仅覆盖「标签能匹配到项目属性」的文本字段，其余字段与用户手填内容不受影响。
     *
     * @param project /api/v1/project/list 返回的单条项目 JSON（含 name 与 attrs）
     * @return 是否写入了新值（true 时已自动重绘）
     */
    public boolean applyProjectValuesToPreset(JSONObject project) {
        if (preset == null || project == null) return false;
        com.sy.camera.model.PresetTemplate.Field[] fs = F();
        if (fs == null || fs.length == 0) return false;
        boolean changed = false;
        for (int i = 0; i < fs.length; i++) {
            com.sy.camera.model.PresetTemplate.Field f = fs[i];
            if (f == null || f.type != PresetTemplate.F_TEXT) continue;
            String label = f.label == null ? "" : f.label.trim();
            if (label.isEmpty()) continue;
            String attrKey = matchProjectAttr(label, null);
            if (attrKey == null) continue;
            String v = getProjectAttrValue(project, attrKey);
            if (v == null || v.isEmpty()) continue;
            int slot = (f.slot >= 0) ? f.slot : i;
            String old = PrefsUtil.getString(preset.presetFieldKey(slot), "");
            if (!v.equals(old)) {
                PrefsUtil.putString(preset.presetFieldKey(slot), v);
                changed = true;
            }
        }
        if (changed) invalidate();
        return changed;
    }

    // ---------- 通用小工具 ----------

    /** 文本垂直居中时的 baseline */
    private static float centerBaseline(Paint p, float centerY) {
        Paint.FontMetrics fm = p.getFontMetrics();
        return centerY - (fm.ascent + fm.descent) / 2f;
    }

    /** 超出 maxW 时末尾省略 */
    private String fitText(Paint p, String text, float maxW) {
        if (text == null) return "";
        if (p.measureText(text) <= maxW) return text;
        String t = text;
        while (t.length() > 1 && p.measureText(t + "…") > maxW) t = t.substring(0, t.length() - 1);
        return t + "…";
    }

    // ---------- 防伪「真实可验」徽章（新模板右下角） ----------

    /**
     * 在画面右下角绘制「真实可验 / 防伪码」半透明徽章。
     * 不随卡片位置移动，始终固定在整个图片的右下角，低调半透明。
     * 两行文字均水平居中；防伪码显示完整（不截断）；无码时不绘制。
     */
    /**
     * 解析后的模板背景色：优先用 bg_color（后台可配），未单独设置则回落 bodyColor；
     * 再按 bg_alpha（后台可配，0-100，100=不透明）应用透明度。
     * 不配置时与旧行为完全一致（bodyColor + 不透明）。
     */
    /**
     * 预置模板卡片背景色。
     * 支持「App 端个人覆盖」优先于后台预置默认：水印外观页调过的值（styleColorKey/styleBgKey 存在）
     * 优先使用；否则回落到后台预置的 preset.bgColor/bgAlpha。
     * bgAlpha 在 App 端为 0-255，preset 端为 0-100，此处做换算。
     */
    private int presetBgColor() {
        if (preset == null) return 0xFF000000;
        // 颜色与透明度各自独立判断是否被 App 端覆盖，避免「只调透明度时无效」
        int c = PrefsUtil.contains(styleColorKey(this.template))
                ? (bgColor >= 0 ? bgColor : 0xFFFFFF)
                : (preset.bgColor != -1 ? preset.bgColor : preset.bodyColor);
        int alpha = PrefsUtil.contains(styleBgKey(this.template))
                ? Math.max(0, Math.min(255, bgAlpha))
                : Math.round(255f * Math.max(0, Math.min(100, preset.bgAlpha)) / 100f);
        return Color.argb(alpha, Color.red(c), Color.green(c), Color.blue(c));
    }

    /** 预置模板标题/徽章主题色：App 端个人覆盖（styleTitleColorKey）优先，否则后台预置默认 */
    private int presetTitleColor() {
        if (preset == null) return Color.parseColor("#2563eb");
        if (PrefsUtil.contains(styleTitleColorKey(this.template))) {
            return titleBgColor >= 0 ? (0xFF000000 | titleBgColor) : Color.parseColor("#2563eb");
        }
        // 未覆盖时回落后台预置主题色（修复无限递归）
        return (preset.themeColor != 0) ? preset.themeColor : Color.parseColor("#2563eb");
    }

    private void drawAntiFakeBadge(Canvas c, float left, float top, float u, float canvasW, float canvasH) {
        if (!showAntiFakeInCard || TextUtils.isEmpty(antiFakeCode)) return;
        // 完整防伪码（不再截断前 8 位，避免"显示不全"）
        String code = antiFakeCode;

        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(Color.WHITE);
        p.setAntiAlias(true);

        // 两行文字：真实可验 / 防伪码（先量宽，再切换居中对齐绘制）
        p.setTextSize(7.5f * u);
        p.setTypeface(Typeface.DEFAULT_BOLD);
        float w1 = p.measureText("真实可验");
        p.setTextSize(6.5f * u);
        p.setTypeface(Typeface.MONOSPACE);
        float w2 = p.measureText("防伪 " + code);
        float contentW = Math.max(w1, w2);

        float padX = 5 * u;
        float padY = 3.5f * u;
        float badgeW = contentW + padX * 2;
        float lineH1 = 9 * u;
        float lineH2 = 7.5f * u;
        float badgeH = padY * 2 + lineH1 + lineH2;

        // 画面右下角定位，留 8u 边距
        float bx = left + canvasW - badgeW - 8 * u;
        float by = top + canvasH - badgeH - 8 * u;

        // 半透明深色圆角底：颜色从模板 bodyColor 压暗，alpha 控制在较低水平
        Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG);
        int body = preset != null ? preset.bodyColor : 0xFF000000;
        int dark = Color.argb(
                Math.round(255 * 0.42f),
                Math.max(0, Color.red(body) / 8),
                Math.max(0, Color.green(body) / 8),
                Math.max(0, Color.blue(body) / 8));
        bg.setColor(dark);
        RectF rect = new RectF(bx, by, bx + badgeW, by + badgeH);
        c.drawRoundRect(rect, 3 * u, 3 * u, bg);

        // 两行均水平居中于徽章
        float cx = bx + badgeW / 2f;
        p.setTextAlign(Paint.Align.CENTER);

        float y = by + padY + lineH1 / 2f;
        // 真实可验
        p.setTextSize(7.5f * u);
        p.setTypeface(Typeface.DEFAULT_BOLD);
        c.drawText("真实可验", cx, centerBaseline(p, y), p);
        // 防伪码
        y += lineH1;
        p.setTextSize(6.5f * u);
        p.setTypeface(Typeface.MONOSPACE);
        c.drawText("防伪 " + code, cx, centerBaseline(p, y), p);
    }

    /** 是否大时间族布局（考勤打卡/通用打卡/签到等）：地点与经纬度统一由底部附录行绘制 */
    private boolean isBigtimeLayout() {
        if (preset == null) return false;
        switch (preset.layout) {
            case "badge_bigtime":
            case "badge_bigtime_highlight":
            case "pill_bigtime":
            case "vline_bigtime":
            case "split_bigtime":
            case "split_bigtime2":
            case "vline_rows":
                return true;
        }
        return false;
    }

    /** 是否彩色标题栏卡片族（工程记录/工作记录等） */
    private boolean isHeaderLayout() {
        return preset != null && preset.layout != null && preset.layout.startsWith("header_");
    }

    /** 地点/经纬度是否由底部附录行统一绘制（大时间族 + 彩色标题栏族） */
    private boolean isLocLatLngAppendixLayout() {
        return isBigtimeLayout() || isHeaderLayout();
    }

    /**
     * 过滤后的模板基础字段（不含地点/经纬度，如果当前布局走附录行绘制）。
     * 同时给 F_TEXT 基础字段绑定原始索引槽位，保证值读取 key 与保存时一致。
     */
    private com.sy.camera.model.PresetTemplate.Field[] filterBaseFields() {
        if (preset == null || preset.fields == null) return new com.sy.camera.model.PresetTemplate.Field[0];
        java.util.List<com.sy.camera.model.PresetTemplate.Field> list = new java.util.ArrayList<>();
        boolean appendix = isLocLatLngAppendixLayout();
        for (int i = 0; i < preset.fields.length; i++) {
            com.sy.camera.model.PresetTemplate.Field f = preset.fields[i];
            if (f == null) continue;
            boolean isLoc = (f.type == PresetTemplate.F_LOCATION || f.type == PresetTemplate.F_CITY);
            boolean isLatLng = (f.type == PresetTemplate.F_LATLNG || f.type == PresetTemplate.F_LNG
                    || f.type == PresetTemplate.F_LAT || f.type == PresetTemplate.F_ENV);
            if (appendix && (isLoc || isLatLng)) continue;
            // 文本字段的持久化槽位固定为原始索引（CameraActivity 保存时用的 key）
            if (f.type == PresetTemplate.F_TEXT && f.slot < 0) {
                f.slot = i;
            }
            list.add(f);
        }
        return list.toArray(new com.sy.camera.model.PresetTemplate.Field[0]);
    }

    /**
     * 大时间族各布局已经"占用"的字段数量（这些字段已在固定区域展示）。
     * 若模板字段数超过占用数，剩余字段以附加行形式补齐，避免"新增字段不显示"。
     */
    private int bigtimeUsedCount() {
        switch (preset.layout) {
            case "badge_bigtime":
            case "split_bigtime2":
                return 0;
            case "badge_bigtime_highlight":
                return 1; // 最后一个字段用于底部黄色高亮条
            case "pill_bigtime":
            case "vline_bigtime":
            case "split_bigtime":
            case "vline_rows":
                return 1; // 第一个字段用于固定区域
            default:
                return 0;
        }
    }

    /** 绘制大时间族固定区域之外的附加字段行（紧凑列表），返回这些行所占高度 */
    private float drawPresetExtraRows(Canvas c, float left, float top, float u, int startIdx, int endIdx, float maxW) {
        if (startIdx >= endIdx || preset == null) return 0;
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        float pad = 12 * u;
        float y = top;
        float rowH = 16 * u;
        com.sy.camera.model.PresetTemplate.Field[] fs = F();
        for (int i = startIdx; i < endIdx && i < fs.length; i++) {
            com.sy.camera.model.PresetTemplate.Field f = fs[i];
            String value = presetFieldValue(f, i);
            p.setTextSize(11.5f * u);
            p.setTypeface(Typeface.DEFAULT_BOLD);
            p.setColor(preset.textColor);
            String label = TextUtils.isEmpty(f.label) ? "备注" : (f.label + "：");
            float lw = p.measureText(label);
            c.drawText(label, left + pad, centerBaseline(p, y + rowH / 2f), p);
            p.setTypeface(Typeface.DEFAULT);
            p.setColor(0xE6FFFFFF);
            c.drawText(fitText(p, value, Math.max(10 * u, maxW - lw)), left + pad + lw, centerBaseline(p, y + rowH / 2f), p);
            y += rowH;
        }
        return (y - top) + 6 * u; // 行高 + 与下一元素的 6u 间距
    }

    /**
     * 大时间族底部附录行：依次绘制「地点」「经纬度」（受开关控制，默认均关闭）。
     * 与字段列表解耦，保证所有大时间族模板都能统一开关地点/经纬度，且不与其他布局重复绘制。
     * 返回占用高度。
     */
    private float drawLocLatLngAppendix(Canvas c, float left, float top, float u, float cardW) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        float pad = 12 * u;
        float rowH = 22 * u;
        float y = top;
        int rows = 0;
        if (showLocation) {
            String loc = presetAutoValue(com.sy.camera.model.PresetTemplate.F_LOCATION);
            drawIcon(c, com.engcamera.R.drawable.ic_wm_location, left + pad, y + 5 * u, 12 * u, preset.textColor);
            p.setTextSize(12 * u);
            p.setTypeface(Typeface.DEFAULT);
            p.setColor(preset.textColor);
            c.drawText(fitText(p, loc, cardW - pad * 2 - 16 * u), left + pad + 16 * u, centerBaseline(p, y + 11 * u), p);
            y += rowH;
            rows++;
        }
        if (showLatLng) {
            String ll = TextUtils.isEmpty(latLngStr) ? "定位中..." : latLngStr;
            drawIcon(c, com.engcamera.R.drawable.ic_wm_location, left + pad, y + 5 * u, 12 * u, preset.textColor);
            p.setTextSize(12 * u);
            p.setTypeface(Typeface.DEFAULT);
            p.setColor(preset.textColor);
            c.drawText(fitText(p, ll, cardW - pad * 2 - 16 * u), left + pad + 16 * u, centerBaseline(p, y + 11 * u), p);
            y += rowH;
            rows++;
        }
        return rows * rowH;
    }

    private final java.util.HashMap<Integer, android.graphics.drawable.Drawable> iconCache = new java.util.HashMap<>();

    /** 绘制矢量图标（随 color 着色） */
    private void drawIcon(Canvas c, int resId, float x, float y, float size, int color) {
        android.graphics.drawable.Drawable d = iconCache.get(resId);
        if (d == null) {
            d = androidx.core.content.ContextCompat.getDrawable(getContext(), resId);
            if (d == null) return;
            d = d.mutate();
            iconCache.put(resId, d);
        }
        d.setTint(color);
        d.setBounds(Math.round(x), Math.round(y), Math.round(x + size), Math.round(y + size));
        d.draw(c);
    }

    /** 取字段值：TEXT 读用户修改值（无则默认），其余为实时自动数据 */
    private String presetFieldValue(com.sy.camera.model.PresetTemplate.Field f, int slot) {
        if (f.type == com.sy.camera.model.PresetTemplate.F_TEXT) {
            // 优先使用字段上记录的持久化槽位，避免基础字段被过滤后数组下标错位
            int keySlot = (f.slot >= 0) ? f.slot : slot;
            String val = PrefsUtil.getString(preset.presetFieldKey(keySlot), f.def);
            // 防御旧版 bug：默认值被当作 EditText text 保存，导致用户输入被拼在默认值前。
            // 若持久化值以默认值结尾，则截掉尾部默认值，仅保留用户真正输入的内容。
            if (val != null && f.def != null && !f.def.isEmpty() && val.length() > f.def.length()) {
                String trimmed = val.trim();
                if (trimmed.endsWith(f.def)) {
                    String userPart = trimmed.substring(0, trimmed.length() - f.def.length()).trim();
                    if (!userPart.isEmpty()) return userPart;
                    // 截完后为空，说明就是默认值本身，直接回落默认
                    return f.def;
                }
            }
            return val;
        }
        return presetAutoValue(f.type);
    }

    /** 自动数据字段取值 */
    private String presetAutoValue(int type) {
        Date now = new Date();
        switch (type) {
            case com.sy.camera.model.PresetTemplate.F_TIME: return timeStr;
            case com.sy.camera.model.PresetTemplate.F_DATE: return dateStr;
            case com.sy.camera.model.PresetTemplate.F_WEEK: return weekStr;
            case com.sy.camera.model.PresetTemplate.F_DATETIME: return dateStr + " " + timeStr;
            case com.sy.camera.model.PresetTemplate.F_DATETIME_S:
                return new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.CHINA).format(now);
            case com.sy.camera.model.PresetTemplate.F_DATE_CN:
                return new SimpleDateFormat("yyyy年M月d日", Locale.CHINA).format(now);
            case com.sy.camera.model.PresetTemplate.F_DATEWEEK_CN:
                return new SimpleDateFormat("yyyy年M月d日", Locale.CHINA).format(now) + " " + weekStr;
            case com.sy.camera.model.PresetTemplate.F_LOCATION:
                return TextUtils.isEmpty(address) ? "定位中..." : simplifyAddress(address);
            case com.sy.camera.model.PresetTemplate.F_CITY: {
                // F_CITY 保持「仅城市/县」的简化语义，先从完整地址里提取
                String a = TextUtils.isEmpty(address) ? "定位中..." : simplifyAddress(address);
                int i = a.indexOf('·');
                return i > 0 ? a.substring(0, i) : a;
            }
            case com.sy.camera.model.PresetTemplate.F_LATLNG: return latLngStr;
            case com.sy.camera.model.PresetTemplate.F_LNG: {
                int i = latLngStr.indexOf("  ");
                return i > 0 ? latLngStr.substring(0, i) : latLngStr;
            }
            case com.sy.camera.model.PresetTemplate.F_LAT: {
                int i = latLngStr.indexOf("  ");
                return i > 0 ? latLngStr.substring(i + 2) : latLngStr;
            }
            case com.sy.camera.model.PresetTemplate.F_WEATHER: return weather;
            case com.sy.camera.model.PresetTemplate.F_ALTITUDE: return altitudeStr;
            case com.sy.camera.model.PresetTemplate.F_BEARING: return bearingStr;
            case com.sy.camera.model.PresetTemplate.F_ENV: {
                StringBuilder sb = new StringBuilder();
                appendSep(sb, latLngStr);
                appendSep(sb, weather);
                appendSep(sb, altitudeStr);
                appendSep(sb, bearingStr);
                return sb.length() > 0 ? sb.toString() : "经纬度，天气，海拔，方位角";
            }
        }
        return "";
    }

    private static void appendSep(StringBuilder sb, String s) {
        if (TextUtils.isEmpty(s)) return;
        if (sb.length() > 0) sb.append("  ");
        sb.append(s);
    }

    /** 高亮条文字：label 为空时只显示 value，否则 "label：value" */
    private static String highlightText(com.sy.camera.model.PresetTemplate.Field f, String value) {
        if (f == null) return "";
        String v = TextUtils.isEmpty(value) ? f.def : value;
        if (TextUtils.isEmpty(f.label)) return v;
        return f.label + "：" + v;
    }

    private static int darken(int color) {
        float f = 0.72f;
        return Color.argb(Color.alpha(color),
                Math.round(Color.red(color) * f),
                Math.round(Color.green(color) * f),
                Math.round(Color.blue(color) * f));
    }

    // ---------- 族1：大时间卡片（考勤打卡） ----------

    /** 仅固定布局所需高度（不含附加字段行）；底部按开关预留地点/经纬度附录行高度 */
    private float measureBigTimeFixed(float u) {
        int locRows = (showLocation ? 1 : 0) + (showLatLng ? 1 : 0);
        // 各布局“不含地点/经纬度附录”的基础高度
        float base;
        switch (preset.layout) {
            case "badge_bigtime":          base = 12 + 26 + 10 + 16 + 12; break;
            case "badge_bigtime_highlight":base = 12 + 26 + 10 + 16 + 6 + 24 + 12; break;
            case "pill_bigtime":           base = 12 + 22 + 6 + 42 + 4 + 16 + 4 + 12; break;
            case "vline_bigtime":          base = 12 + 28 + 8 + 18 + 12; break;
            case "split_bigtime":          base = 12 + 34 + 12; break;
            case "split_bigtime2":         base = 12 + 40 + 12; break;
            case "vline_rows":             base = 12 + 20 + 6 + 16 * 3 + 4 + 12; break;
            default: base = 80; break;
        }
        return (base + locRows * 22) * u; // 每行附录（图标12 + 文字 + 间距）约 22u
    }

    private float[] measureBigTime(float u) {
        float h = measureBigTimeFixed(u);
        // 固定布局之外的字段以附加行补齐高度，避免新增字段被吞掉
        int extra = Math.max(0, F().length - bigtimeUsedCount());
        if (extra > 0) h += extra * 16 * u + 6 * u;
        return new float[]{PRESET_CARD_W * u, h};
    }

    private void drawBigTimeCard(Canvas c, float left, float top, float u) {
        float cardW = PRESET_CARD_W * u;
        float cardH = measureBigTime(u)[1];
        float fixedH = measureBigTimeFixed(u); // 固定布局高度，附加行在它下方追加
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(presetBgColor());
        c.drawRoundRect(new RectF(left, top, left + cardW, top + cardH), 8 * u, 8 * u, p);

        switch (preset.layout) {
            case "badge_bigtime":          drawBigTimeBadge(c, left, top, u, p, false); break;
            case "badge_bigtime_highlight":drawBigTimeBadge(c, left, top, u, p, true); break;
            case "pill_bigtime":           drawBigTimePill(c, left, top, u, cardW, p); break;
            case "vline_bigtime":          drawBigTimeVline(c, left, top, u, fixedH, p); break;
            case "split_bigtime":          drawBigTimeSplit(c, left, top, u, fixedH, p, true); break;
            case "split_bigtime2":         drawBigTimeSplit(c, left, top, u, fixedH, p, false); break;
            case "vline_rows":             drawBigTimeVlineRows(c, left, top, u, fixedH, p); break;
        }

        // 固定区域之外的新增字段（仅文本字段）：以紧凑行补齐在卡片底部
        int used = bigtimeUsedCount();
        int total = F().length;
        int locRows = (showLocation ? 1 : 0) + (showLatLng ? 1 : 0);
        float appendixH = locRows * 22 * u;
        int exStart = used, exEnd = total;
        if ("badge_bigtime_highlight".equals(preset.layout) && total > 0) {
            exEnd = total - 1; // 高亮条占用最后一个字段
        }
        int exCount = Math.max(0, exEnd - exStart);
        float extraH = exCount > 0 ? (exCount * 16 * u + 6 * u) : 0;
        float appTop = top + cardH - appendixH;
        float exTop = appTop - extraH;
        if (exCount > 0) {
            drawPresetExtraRows(c, left, exTop, u, exStart, exEnd, cardW - 24 * u);
        }
        // 地点 / 经纬度附录行（大时间族统一在底部绘制；vline_rows 由自带布局处理）
        if (locRows > 0 && !"vline_rows".equals(preset.layout)) {
            drawLocLatLngAppendix(c, left, appTop, u, cardW);
        }
    }

    /** 考勤打卡2：绿徽章 + 大时间 / 星期日期 / 定位胶囊；withHighlight 在底部追加黄色高亮条 */
    private void drawBigTimeBadge(Canvas c, float left, float top, float u, Paint p, boolean withHighlight) {
        float pad = 12 * u;
        float y = top + pad;
        // 徽章
        p.setTextSize(14 * u);
        p.setTypeface(Typeface.DEFAULT_BOLD);
        float badgeH = 26 * u;
        String badge = preset.title;
        float badgeW = p.measureText(badge) + 22 * u;
        p.setColor(presetTitleColor());
        c.drawRoundRect(new RectF(left + pad, y, left + pad + badgeW, y + badgeH), 6 * u, 6 * u, p);
        p.setColor(preset.textColor);
        c.drawText(badge, left + pad + 11 * u, centerBaseline(p, y + badgeH / 2f), p);
        // 大时间（徽章右侧）
        p.setTextSize(26 * u);
        c.drawText(timeStr, left + pad + badgeW + 12 * u, centerBaseline(p, y + badgeH / 2f), p);
        // 星期 + 日期
        float y2 = y + badgeH + 10 * u;
        p.setTextSize(13 * u);
        p.setTypeface(Typeface.DEFAULT);
        p.setColor(0xE6FFFFFF);
        c.drawText(weekStr + "  " + dateStr.replace('.', '/'), left + pad, centerBaseline(p, y2 + 8 * u), p);
        // 注：地点/经纬度统一由卡片底部附录行（drawLocLatLngAppendix）绘制

        if (withHighlight) {
            float hlH = 24 * u;
            float fixedH = measureBigTimeFixed(u);
            float hlTop = top + fixedH - hlH;
            p.setColor(HIGHLIGHT_YELLOW);
            c.drawRect(left, hlTop, left + PRESET_CARD_W * u, hlTop + hlH, p);
            com.sy.camera.model.PresetTemplate.Field[] fs = F();
            String text = "";
            if (fs.length > 0) {
                com.sy.camera.model.PresetTemplate.Field f = fs[fs.length - 1];
                text = highlightText(f, presetFieldValue(f, fs.length - 1));
            }
            p.setTextSize(12 * u);
            p.setTypeface(Typeface.DEFAULT_BOLD);
            p.setColor(Color.BLACK);
            c.drawText(fitText(p, text, PRESET_CARD_W * u - pad * 2), left + pad, centerBaseline(p, hlTop + hlH / 2f), p);
        }
    }

    /** 通用打卡2：顶部胶囊 + 居中大时间 + 日期星期 + 定位 */
    private void drawBigTimePill(Canvas c, float left, float top, float u, float cardW, Paint p) {
        float y = top + 12 * u;
        String name = F().length > 0 ? presetFieldValue(F()[0], 0) : "";
        // 顶部胶囊
        String pillText = name + "的打卡";
        p.setTextSize(12 * u);
        p.setTypeface(Typeface.DEFAULT);
        float pillH = 22 * u;
        float pillW = p.measureText(pillText) + 24 * u;
        float pillX = left + (cardW - pillW) / 2f;
        p.setColor(0x26FFFFFF);
        c.drawRoundRect(new RectF(pillX, y, pillX + pillW, y + pillH), 11 * u, 11 * u, p);
        p.setColor(preset.textColor);
        c.drawText(pillText, pillX + 12 * u, centerBaseline(p, y + pillH / 2f), p);
        // 大时间
        y += pillH + 6 * u;
        p.setTextSize(38 * u);
        p.setTypeface(Typeface.DEFAULT_BOLD);
        float tw = p.measureText(timeStr);
        c.drawText(timeStr, left + (cardW - tw) / 2f, centerBaseline(p, y + 21 * u), p);
        // 日期+星期
        y += 42 * u + 4 * u;
        p.setTextSize(12 * u);
        p.setTypeface(Typeface.DEFAULT);
        p.setColor(0xE6FFFFFF);
        String dw = presetAutoValue(com.sy.camera.model.PresetTemplate.F_DATEWEEK_CN);
        float dwW = p.measureText(dw);
        c.drawText(dw, left + (cardW - dwW) / 2f, centerBaseline(p, y + 8 * u), p);
        // 注：地点/经纬度统一由卡片底部附录行（drawLocLatLngAppendix）绘制
    }

    /** 通用打卡1：左侧竖线 + 大时间/日期 + 定位 + 姓名 */
    private void drawBigTimeVline(Canvas c, float left, float top, float u, float cardH, Paint p) {
        float pad = 12 * u;
        p.setColor(0xE6FFFFFF);
        c.drawRect(left + pad, top + pad, left + pad + 2.5f * u, top + cardH - pad, p);
        float x = left + pad + 10 * u;
        float y = top + pad;
        // 大时间 + 日期（同一 baseline）
        p.setTextSize(24 * u);
        p.setTypeface(Typeface.DEFAULT_BOLD);
        p.setColor(preset.textColor);
        float baseline = centerBaseline(p, y + 14 * u);
        c.drawText(timeStr, x, baseline, p);
        float tw = p.measureText(timeStr);
        p.setTextSize(12 * u);
        p.setTypeface(Typeface.DEFAULT);
        p.setColor(0xE6FFFFFF);
        c.drawText(dateStr, x + tw + 8 * u, baseline, p);
        // 姓名行（定位统一由卡片底部附录行绘制）
        y += 28 * u + 8 * u;
        String name = F().length > 0 ? presetFieldValue(F()[0], 0) : "";
        drawIcon(c, com.engcamera.R.drawable.ic_wm_person, x, y + 2.5f * u, 13 * u, 0xE6FFFFFF);
        c.drawText(name, x + 13 * u + 4 * u, centerBaseline(p, y + 9 * u), p);
    }

    /** 左右双列：左大时间，右信息行。withDivider=签到打卡（竖分隔线+标题·姓名），否则自定义水印2 */
    private void drawBigTimeSplit(Canvas c, float left, float top, float u, float cardH, Paint p, boolean withDivider) {
        float pad = 12 * u;
        float midY = top + cardH / 2f;
        p.setTextSize(withDivider ? 26 * u : 28 * u);
        p.setTypeface(Typeface.DEFAULT_BOLD);
        p.setColor(preset.textColor);
        float x = left + pad;
        float timeW = p.measureText(timeStr);
        if (withDivider) {
            c.drawText(timeStr, x, centerBaseline(p, midY - 9 * u), p);
            p.setTextSize(11 * u);
            p.setTypeface(Typeface.DEFAULT);
            p.setColor(0xE6FFFFFF);
            c.drawText(dateStr, x, centerBaseline(p, midY + 9 * u), p);
            // 分隔竖线
            float divX = x + timeW + 14 * u;
            p.setColor(0x80FFFFFF);
            c.drawRect(divX, top + pad, divX + 1.2f * u, top + cardH - pad, p);
            // 右列
            float rx = divX + 12 * u;
            String who = F().length > 0 ? presetFieldValue(F()[0], 0) : "";
            p.setTextSize(14 * u);
            p.setTypeface(Typeface.DEFAULT_BOLD);
            p.setColor(preset.textColor);
            c.drawText(preset.title + "·" + who, rx, centerBaseline(p, midY - 9 * u), p);
            // 地点/经纬度统一由卡片底部附录行绘制
        } else {
            c.drawText(timeStr, x, centerBaseline(p, midY), p);
            float rx = x + timeW + 14 * u;
            float maxW = left + PRESET_CARD_W * u - pad - rx;
            p.setTextSize(12 * u);
            p.setTypeface(Typeface.DEFAULT);
            p.setColor(0xE6FFFFFF);
            String line1 = dateStr + "  " + weekStr + (TextUtils.isEmpty(weather) ? "" : "  " + weather);
            c.drawText(fitText(p, line1, maxW), rx, centerBaseline(p, midY - 9 * u), p);
            // 地点/经纬度统一由卡片底部附录行绘制
        }
    }

    /** 自定义水印1：黄竖线 + 标题 + 经纬度海拔 / 时间 / 地址 */
    private void drawBigTimeVlineRows(Canvas c, float left, float top, float u, float cardH, Paint p) {
        float pad = 12 * u;
        p.setColor(presetTitleColor());
        c.drawRect(left + pad, top + pad, left + pad + 3 * u, top + cardH - pad, p);
        float x = left + pad + 11 * u;
        float maxW = left + PRESET_CARD_W * u - pad - x;
        float y = top + pad;
        String title = F().length > 0 ? presetFieldValue(F()[0], 0) : "";
        p.setTextSize(15 * u);
        p.setTypeface(Typeface.DEFAULT_BOLD);
        p.setColor(preset.textColor);
        c.drawText(fitText(p, title, maxW), x, centerBaseline(p, y + 10 * u), p);
        y += 20 * u + 6 * u;
        p.setTextSize(12 * u);
        p.setTypeface(Typeface.DEFAULT);
        p.setColor(0xE6FFFFFF);
        StringBuilder loc = new StringBuilder();
        if (showLatLng && !TextUtils.isEmpty(latLngStr)) loc.append(latLngStr);
        if (!TextUtils.isEmpty(altitudeStr)) {
            if (loc.length() > 0) loc.append("  ");
            loc.append(altitudeStr);
        }
        c.drawText(fitText(p, loc.toString(), maxW), x, centerBaseline(p, y + 8 * u), p);
        y += 16 * u;
        c.drawText(dateStr + "  " + timeStr, x, centerBaseline(p, y + 8 * u), p);
        y += 16 * u;
        if (showLocation) {
            c.drawText(fitText(p, presetAutoValue(com.sy.camera.model.PresetTemplate.F_LOCATION), maxW), x, centerBaseline(p, y + 8 * u), p);
        }
    }

    // ---------- 族2：彩色标题栏卡片（工程记录/工作记录/巡检维护） ----------

    private float[] measureHeader(float u) {
        boolean footer = "header_rows_footer".equals(preset.layout) || "header_rows_highlight".equals(preset.layout);
        boolean topHl = "header_top_highlight".equals(preset.layout);
        com.sy.camera.model.PresetTemplate.Field[] base = filterBaseFields();
        com.sy.camera.model.PresetTemplate.Field[] extra = parseExtraFields();
        int bodyStart = 0, bodyEnd = base.length;
        if (topHl && base.length > 0) bodyStart = 1;
        if (footer && base.length > 0) bodyEnd = base.length - 1;
        int bodyRows = Math.max(0, bodyEnd - bodyStart) + extra.length;
        int locRows = (showLocation ? 1 : 0) + (showLatLng ? 1 : 0);
        float headerH = topHl ? 24 : 30;
        float h = headerH + 8 + bodyRows * 20 + 10 + (footer ? 24 : 0);
        if (locRows > 0) {
            // 附录行位于白色正文区与黄色高亮条之间：正文底部留白 6，附录后间距 6
            h = headerH + 8 + bodyRows * 20 + 6 + locRows * 22 + 6 + (footer ? 24 : 0);
        }
        return new float[]{PRESET_CARD_W * u, h * u};
    }

    private void drawHeaderCard(Canvas c, float left, float top, float u) {
        float cardW = PRESET_CARD_W * u;
        float cardH = measureHeader(u)[1];
        boolean footer = "header_rows_footer".equals(preset.layout);
        boolean bottomHl = "header_rows_highlight".equals(preset.layout);
        boolean topHl = "header_top_highlight".equals(preset.layout);
        com.sy.camera.model.PresetTemplate.Field[] base = filterBaseFields();
        com.sy.camera.model.PresetTemplate.Field[] extra = parseExtraFields();
        com.sy.camera.model.PresetTemplate.Field topField = null;
        com.sy.camera.model.PresetTemplate.Field bottomField = null;
        int bodyStart = 0, bodyEnd = base.length;
        if (topHl && base.length > 0) {
            topField = base[0];
            bodyStart = 1;
        }
        if ((footer || bottomHl) && base.length > 0) {
            bottomField = base[base.length - 1];
            bodyEnd = base.length - 1;
        }
        int bodyRows = Math.max(0, bodyEnd - bodyStart) + extra.length;
        int locRows = (showLocation ? 1 : 0) + (showLatLng ? 1 : 0);
        float headerH = topHl ? 24 * u : 30 * u;
        float hlH = (footer || bottomHl) ? 24 * u : 0;
        float appendixH = locRows * 22 * u;
        // 正文区底部：从顶部往下 headerH + 8 + bodyRows*20
        float bodyBottom = top + headerH + 8 * u + bodyRows * 20 * u;
        float appendixTop = bodyBottom + 6 * u;
        float hlTop = appendixTop + appendixH + 6 * u;
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

        c.save();
        Path cardPath = new Path();
        cardPath.addRoundRect(new RectF(left, top, left + cardW, top + cardH), 6 * u, 6 * u, Path.Direction.CW);
        c.clipPath(cardPath);
        p.setColor(presetBgColor());
        c.drawRect(left, top, left + cardW, top + cardH, p);
        if (topHl) {
            p.setColor(HIGHLIGHT_YELLOW);
            c.drawRect(left, top, left + cardW, top + headerH, p);
        } else {
            p.setColor(presetTitleColor());
            c.drawRect(left, top, left + cardW, top + headerH, p);
        }
        if (footer || bottomHl) {
            p.setColor(bottomHl ? HIGHLIGHT_YELLOW : presetTitleColor());
            c.drawRect(left, hlTop, left + cardW, hlTop + hlH, p);
        }
        c.restore();

        // 标题：左侧圆点 + 居中白字（仅在非顶部高亮时显示）
        if (!topHl) {
            p.setColor(Color.WHITE);
            c.drawCircle(left + 16 * u, top + headerH / 2f, 2.5f * u, p);
            p.setTextSize(15 * u);
            p.setTypeface(Typeface.DEFAULT_BOLD);
            float tw = p.measureText(preset.title);
            c.drawText(preset.title, left + (cardW - tw) / 2f, centerBaseline(p, top + headerH / 2f), p);
        }

        // 正文行（基础字段 body + 自定义字段，均渲染在白色区域）
        float y = top + headerH + 8 * u;
        float pad = 12 * u;
        for (int i = bodyStart; i < bodyEnd; i++) {
            drawHeaderBodyRow(c, left, y, u, cardW, base[i], base[i].slot >= 0 ? base[i].slot : i);
            y += 20 * u;
        }
        for (int i = 0; i < extra.length; i++) {
            drawHeaderBodyRow(c, left, y, u, cardW, extra[i], extra[i].slot >= 0 ? extra[i].slot : -1);
            y += 20 * u;
        }

        // 顶部高亮条文字
        if (topHl && topField != null) {
            String text = highlightText(topField, presetFieldValue(topField,
                    topField.slot >= 0 ? topField.slot : 0));
            p.setTextSize(12 * u);
            p.setTypeface(Typeface.DEFAULT_BOLD);
            p.setColor(Color.BLACK);
            c.drawText(fitText(p, text, cardW - pad * 2), left + pad, centerBaseline(p, top + headerH / 2f), p);
        }

        // 底栏文字
        if ((footer || bottomHl) && bottomField != null) {
            String text = highlightText(bottomField, presetFieldValue(bottomField,
                    bottomField.slot >= 0 ? bottomField.slot : base.length - 1));
            p.setTextSize(12 * u);
            p.setTypeface(Typeface.DEFAULT_BOLD);
            p.setColor(bottomHl ? Color.BLACK : Color.WHITE);
            c.drawText(fitText(p, text, cardW - pad * 2), left + pad, centerBaseline(p, hlTop + hlH / 2f), p);
        }

        // 地点 / 经纬度统一在正文区与黄色高亮条之间绘制
        if (locRows > 0) {
            drawLocLatLngAppendix(c, left, appendixTop, u, cardW);
        }
    }

    /** 绘制 header 族正文单行（白色背景上的标签+值） */
    private void drawHeaderBodyRow(Canvas c, float left, float y, float u, float cardW,
                                   com.sy.camera.model.PresetTemplate.Field f, int slot) {
        if (f == null) return;
        float pad = 12 * u;
        String raw = presetFieldValue(f, slot);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        float baseline = centerBaseline(p, y + 10 * u);
        if (f.type == com.sy.camera.model.PresetTemplate.F_ENV) {
            p.setTextSize(11 * u);
            p.setTypeface(Typeface.DEFAULT);
            p.setColor(0xAA333333);
            c.drawText(fitText(p, raw, cardW - pad * 2), left + pad, baseline, p);
        } else {
            p.setTextSize(13 * u);
            p.setTypeface(Typeface.DEFAULT_BOLD);
            p.setColor(preset.textColor);
            String label = f.label.isEmpty() ? "" : (f.label + "：");
            float lw = f.label.isEmpty() ? 0 : p.measureText(label);
            if (!f.label.isEmpty()) c.drawText(label, left + pad, baseline, p);
            p.setTypeface(Typeface.DEFAULT);
            p.setColor(0xDD333333);
            c.drawText(fitText(p, raw, cardW - pad * 2 - lw), left + pad + lw, baseline, p);
        }
    }

    // ---------- 族3：图标行卡片（巡检维修/故障维修/值班巡检） ----------

    private void drawIconRowsCard(Canvas c, float left, float top, float u) {
        float cardW = PRESET_CARD_W * u;
        float cardH = (30 + 8 + F().length * 22 + 12) * u;
        float headerH = 30 * u;
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

        c.save();
        Path cardPath = new Path();
        cardPath.addRoundRect(new RectF(left, top, left + cardW, top + cardH), 6 * u, 6 * u, Path.Direction.CW);
        c.clipPath(cardPath);
        p.setColor(presetBgColor());
        c.drawRect(left, top, left + cardW, top + cardH, p);
        p.setColor(presetTitleColor());
        c.drawRect(left, top, left + cardW, top + headerH, p);
        c.restore();

        // 标题栏：图标 + 标题（整体居中）
        p.setTextSize(15 * u);
        p.setTypeface(Typeface.DEFAULT_BOLD);
        float titleW = p.measureText(preset.title);
        float iconSize = 17 * u;
        float groupW = iconSize + 6 * u + titleW;
        float gx = left + (cardW - groupW) / 2f;
        drawIcon(c, headerIconFor(preset.id), gx, top + (headerH - iconSize) / 2f, iconSize, Color.WHITE);
        p.setColor(Color.WHITE);
        c.drawText(preset.title, gx + iconSize + 6 * u, centerBaseline(p, top + headerH / 2f), p);

        // 正文行：行图标 + 标签 + 值
        int[] rowIcons = {com.engcamera.R.drawable.ic_wm_person,
                com.engcamera.R.drawable.ic_wm_clock,
                com.engcamera.R.drawable.ic_wm_note};
        float y = top + headerH + 8 * u;
        float pad = 14 * u;
        for (int i = 0; i < F().length; i++) {
            com.sy.camera.model.PresetTemplate.Field f = F()[i];
            float iconS = 13 * u;
            drawIcon(c, rowIcons[Math.min(i, rowIcons.length - 1)], left + pad, y + 4.5f * u, iconS, presetTitleColor());
            float baseline = centerBaseline(p, y + 11 * u);
            p.setTextSize(13 * u);
            p.setTypeface(Typeface.DEFAULT_BOLD);
            p.setColor(preset.textColor);
            String label = f.label + "：";
            float lx = left + pad + iconS + 6 * u;
            c.drawText(label, lx, baseline, p);
            float labelW = p.measureText(label);
            p.setTypeface(Typeface.DEFAULT);
            p.setColor(0xDD333333);
            float maxW = left + cardW - pad - (lx + labelW);
            c.drawText(fitText(p, presetFieldValue(f, i), Math.max(10 * u, maxW)), lx + labelW, baseline, p);
            y += 22 * u;
        }
    }

    private int headerIconFor(String id) {
        if ("gc_gzwx".equals(id)) return com.engcamera.R.drawable.ic_wm_warning;
        if ("gc_zbxj".equals(id)) return com.engcamera.R.drawable.ic_wm_shield;
        return com.engcamera.R.drawable.ic_wm_wrench;
    }

    // ---------- 族4：整卡彩色（施工现场/消防巡检） ----------

    private float[] measureFullBigTime(float u) {
        // 大时间块之下若有字段行（含用户自定义字段），卡片高度随之增长
        int rows = F().length;
        float h = (12 + 20 + 8 + 6 + 8 + 40 + (rows > 0 ? 4 + rows * 20 : 0) + 12) * u;
        return new float[]{PRESET_CARD_W * u, h};
    }

    private float[] measureFire(float u) {
        return new float[]{PRESET_CARD_W * u, (12 + 20 + 6 + 32 + 4 + 15 + 12) * u};
    }

    /** 施工现场：黄色整卡 + 锯齿分隔线 + 大时间 */
    private void drawFullBigTimeCard(Canvas c, float left, float top, float u) {
        float cardW = PRESET_CARD_W * u;
        float cardH = measureFullBigTime(u)[1];
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(presetBgColor());
        c.drawRoundRect(new RectF(left, top, left + cardW, top + cardH), 6 * u, 6 * u, p);

        float pad = 12 * u;
        float y = top + pad;
        p.setColor(preset.textColor);
        c.drawCircle(left + pad + 3 * u, y + 10 * u, 3 * u, p);
        p.setTextSize(16 * u);
        p.setTypeface(Typeface.DEFAULT_BOLD);
        c.drawText(preset.title, left + pad + 10 * u, centerBaseline(p, y + 10 * u), p);
        // 锯齿分隔线
        y += 20 * u + 8 * u;
        drawZigzag(c, left + pad, y + 3 * u, left + cardW - pad, 8 * u, 2 * u, preset.textColor, p);
        // 大时间 + 右侧星期/日期
        y += 6 * u + 8 * u;
        p.setTextSize(32 * u);
        p.setTypeface(Typeface.DEFAULT_BOLD);
        float baseline = centerBaseline(p, y + 20 * u);
        c.drawText(timeStr, left + pad, baseline, p);
        float tw = p.measureText(timeStr);
        float rx = left + pad + tw + 14 * u;
        p.setTextSize(12 * u);
        p.setTypeface(Typeface.DEFAULT);
        c.drawText(weekStr, rx, centerBaseline(p, y + 11 * u), p);
        c.drawText(presetAutoValue(com.sy.camera.model.PresetTemplate.F_DATE_CN), rx, centerBaseline(p, y + 29 * u), p);

        // —— 字段行（模板字段 + 用户自定义字段）：大时间块之下逐行排布 ——
        com.sy.camera.model.PresetTemplate.Field[] fs = F();
        if (fs.length > 0) {
            y += 40 * u + 4 * u;
            p.setTextSize(13 * u);
            p.setTypeface(Typeface.DEFAULT);
            float maxW = cardW - pad * 2;
            for (int i = 0; i < fs.length; i++) {
                com.sy.camera.model.PresetTemplate.Field f = fs[i];
                String line = fitText(p, f.label + "：" + presetFieldValue(f, i), maxW);
                c.drawText(line, left + pad, centerBaseline(p, y + 10 * u), p);
                y += 20 * u;
            }
        }
    }

    /** 锯齿分隔线 */
    private void drawZigzag(Canvas c, float x0, float yCenter, float x1, float wavelength, float amp, int color, Paint p) {
        p.setColor(color);
        p.setStrokeWidth(1.2f * (wavelength / 8f));
        p.setStyle(Paint.Style.STROKE);
        Path path = new Path();
        boolean up = true;
        float x = x0;
        path.moveTo(x, yCenter);
        while (x + wavelength <= x1) {
            path.lineTo(x + wavelength / 2f, yCenter + (up ? -amp : amp));
            path.lineTo(x + wavelength, yCenter);
            x += wavelength;
            up = !up;
        }
        c.drawPath(path, p);
        p.setStyle(Paint.Style.FILL);
    }

    /** 消防巡检：红色整卡，左列徽章+大时间+日期，右列字段 */
    private void drawFireCard(Canvas c, float left, float top, float u) {
        float cardW = PRESET_CARD_W * u;
        float cardH = measureFire(u)[1];
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(presetBgColor());
        c.drawRoundRect(new RectF(left, top, left + cardW, top + cardH), 6 * u, 6 * u, p);

        float pad = 12 * u;
        float y = top + pad;
        // 徽章
        p.setTextSize(12 * u);
        p.setTypeface(Typeface.DEFAULT_BOLD);
        float badgeH = 20 * u;
        float badgeW = p.measureText(preset.title) + 14 * u;
        p.setColor(darken(presetTitleColor()));
        c.drawRoundRect(new RectF(left + pad, y, left + pad + badgeW, y + badgeH), 3 * u, 3 * u, p);
        p.setColor(Color.WHITE);
        c.drawText(preset.title, left + pad + 7 * u, centerBaseline(p, y + badgeH / 2f), p);
        // 大时间
        y += badgeH + 6 * u;
        p.setTextSize(28 * u);
        c.drawText(timeStr, left + pad, centerBaseline(p, y + 16 * u), p);
        float tw = p.measureText(timeStr);
        // 日期
        y += 32 * u + 4 * u;
        p.setTextSize(11 * u);
        p.setTypeface(Typeface.DEFAULT);
        p.setColor(0xE6FFFFFF);
        c.drawText(presetAutoValue(com.sy.camera.model.PresetTemplate.F_DATE_CN), left + pad, centerBaseline(p, y + 7.5f * u), p);
        // 右列字段
        float rx = left + pad + Math.max(tw, badgeW) + 14 * u;
        float maxW = left + cardW - pad - rx;
        float ry = top + pad;
        for (int i = 0; i < F().length; i++) {
            com.sy.camera.model.PresetTemplate.Field f = F()[i];
            float baseline = centerBaseline(p, ry + 9.5f * u);
            p.setTextSize(11.5f * u);
            p.setTypeface(Typeface.DEFAULT_BOLD);
            p.setColor(Color.WHITE);
            String label = f.label + "：";
            c.drawText(label, rx, baseline, p);
            float lw = p.measureText(label);
            p.setTypeface(Typeface.DEFAULT);
            p.setColor(0xE6FFFFFF);
            c.drawText(fitText(p, presetFieldValue(f, i), Math.max(10 * u, maxW - lw)), rx + lw, baseline, p);
            ry += 19 * u;
        }
    }

    // ---------- 族5：现场拍摄大标题 ----------

    private void drawSceneCard(Canvas c, float left, float top, float u) {
        float cardW = PRESET_CARD_W * u;
        float cardH = (12 + 28 + 8 + F().length * 20 + 12) * u;
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(presetBgColor());
        c.drawRoundRect(new RectF(left, top, left + cardW, top + cardH), 6 * u, 6 * u, p);

        float pad = 12 * u;
        float y = top + pad;
        p.setTextSize(24 * u);
        p.setTypeface(Typeface.DEFAULT_BOLD);
        p.setColor(preset.textColor);
        c.drawText(preset.title, left + pad, centerBaseline(p, y + 14 * u), p);
        y += 28 * u + 8 * u;
        for (int i = 0; i < F().length; i++) {
            com.sy.camera.model.PresetTemplate.Field f = F()[i];
            float baseline = centerBaseline(p, y + 10 * u);
            p.setTextSize(13 * u);
            p.setTypeface(Typeface.DEFAULT_BOLD);
            p.setColor(preset.textColor);
            String label = f.label + "：";
            c.drawText(label, left + pad, baseline, p);
            float lw = p.measureText(label);
            p.setTypeface(Typeface.DEFAULT);
            p.setColor(0xE6FFFFFF);
            c.drawText(fitText(p, presetFieldValue(f, i), cardW - pad * 2 - lw), left + pad + lw, baseline, p);
            y += 20 * u;
        }
    }

    // ---------- 族6：防盗图水印（Word 式全图斜铺平铺文字） ----------

    /**
     * 防盗水印：对标 Word「水印」效果——平铺文字以固定倾角斜向铺满整张照片，
     * 半透明、无底卡。左下角保留小号时间/日期作取证信息。
     */
    private void drawAntitheftCard(Canvas c, float left, float top, float u, float w, float h) {
        String tile = F().length > 0 ? presetFieldValue(F()[0], 0) : "";
        if (TextUtils.isEmpty(tile)) {
            tile = TextUtils.isEmpty(preset.title) ? "现场拍摄  盗图必究" : preset.title;
        }

        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        // Word 水印常用 35%-40% 半透明；轻微阴影保证亮背景下仍可辨认
        int alpha = Math.round(255f * 0.38f);
        p.setColor((preset.textColor & 0x00FFFFFF) | (alpha << 24));
        p.setTypeface(Typeface.DEFAULT_BOLD);
        p.setTextSize(22 * u);
        p.setShadowLayer(1.5f * u, 0, 0, (alpha / 2) << 24);

        c.save();
        float cx = left + w / 2f, cy = top + h / 2f;
        c.rotate(-30, cx, cy);
        float gapX = p.measureText(tile) + 46 * u; // 列间距 = 文字宽 + 间隙
        float rowH = 110 * u;                      // 行间距
        float rangeX = (w + h) / 2f + gapX;        // 旋转后按对角线范围铺，保证边角全覆盖
        float rangeY = (w + h) / 2f + rowH;
        int row = 0;
        for (float ry = cy - rangeY; ry <= cy + rangeY; ry += rowH, row++) {
            float stagger = (row % 2 == 0) ? 0 : gapX / 2f; // 奇偶行错位半列，铺得更自然
            for (float rx = cx - rangeX + stagger; rx <= cx + rangeX; rx += gapX) {
                c.drawText(tile, rx, ry, p);
            }
        }
        c.restore();

        // 左下角小号时间 + 星期日期（防盗取证信息，低调不抢画面）
        p.setShadowLayer(0, 0, 0, 0);
        p.setTextSize(16 * u);
        p.setTypeface(Typeface.DEFAULT_BOLD);
        p.setColor(0xCCFFFFFF);
        c.drawText(timeStr, left + 14 * u, centerBaseline(p, top + h - 24 * u), p);
        p.setTextSize(10 * u);
        p.setTypeface(Typeface.DEFAULT);
        p.setColor(0xB3FFFFFF);
        c.drawText(weekStr + " " + presetAutoValue(com.sy.camera.model.PresetTemplate.F_DATE_CN),
                left + 14 * u, centerBaseline(p, top + h - 9 * u), p);
    }

    // ---------- 族7：居中大字水印（半透明，样式参数后台可调） ----------

    /** 居中大字标题字号基准（u 单位），乘以后台 wm_center_scale 倍率 */
    private static final float CENTER_TITLE_SIZE = 64f;

    /** 测量居中大字水印整体占位：标题一行 + 字段行 */
    private float[] measureCenter(float u) {
        float scale = centerScalePercent();
        boolean hl = "center_highlight".equals(preset.layout);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setTextSize(CENTER_TITLE_SIZE * u * scale);
        p.setTypeface(Typeface.DEFAULT_BOLD);
        float titleW = p.measureText(preset.title);
        float fieldW = 0;
        p.setTextSize(13 * u);
        for (int i = 0; i < F().length; i++) {
            float wpx = p.measureText(F()[i].label + "：" + presetFieldValue(F()[i], i));
            if (wpx > fieldW) fieldW = wpx;
        }
        float contentW = Math.max(titleW, fieldW);
        float pad = 10 * u;
        float h = (14 + CENTER_TITLE_SIZE * scale + 6 + F().length * 18 + 14 + (hl ? 28 : 0)) * u;
        return new float[]{contentW + pad * 2, h};
    }

    /** 字段块行高与字号（u 单位），对标今日水印相机的左下角信息栏比例 */
    private static final float CENTER_FIELD_SIZE = 15f;
    private static final float CENTER_FIELD_GAP = 27f;
    private static final float CENTER_FIELD_MARGIN = 18f;

    /** 居中大字族的点击命中区（标题带 ∪ 字段块），随每次绘制刷新 */
    private final android.graphics.RectF centerHitRect = new android.graphics.RectF();

    /** 绘制居中大字水印（全屏）：大标题居中（38% 高度处）+ 信息字段沉底左下角 */
    private void drawCenterCard(Canvas c, float left, float top, float u, float w, float h) {
        float scale = centerScalePercent();
        boolean hl = "center_highlight".equals(preset.layout);
        int alpha = Math.round(255f * centerAlphaPercent() / 100f);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setTypeface(Typeface.DEFAULT_BOLD);
        p.setColor((preset.textColor & 0x00FFFFFF) | (alpha << 24));
        // 轻微暗色描边，保证浅色背景下仍可辨认
        p.setStyle(Paint.Style.FILL_AND_STROKE);
        p.setStrokeWidth(1.2f * u);
        p.setShadowLayer(2f * u, 0, 0, ((alpha / 2) << 24));

        // —— 大标题：画面水平居中、垂直 38% 高度处 ——
        p.setTextSize(CENTER_TITLE_SIZE * u * scale);
        String title = fitText(p, preset.title, w - 24 * u);
        float titleW = p.measureText(title);
        float titleY = top + h * 0.38f;
        c.drawText(title, left + (w - titleW) / 2f, centerBaseline(p, titleY), p);

        // —— 信息字段：左下角一行行排布（经度/纬度/地址/时间…），底部留边距 ——
        com.sy.camera.model.PresetTemplate.Field[] fs = F();
        p.setTextSize(CENTER_FIELD_SIZE * u);
        p.setStrokeWidth(0.7f * u);
        float fx = left + CENTER_FIELD_MARGIN * u;
        float lineH = CENTER_FIELD_GAP * u;
        float hlReserve = hl ? 28 * u : 0;
        float y0 = top + h - CENTER_FIELD_MARGIN * u - (fs.length - 1) * lineH - hlReserve; // 从底部往上排
        float maxW = w - CENTER_FIELD_MARGIN * 2 * u;
        float fieldTextW = 0;
        for (int i = 0; i < fs.length; i++) {
            com.sy.camera.model.PresetTemplate.Field f = fs[i];
            String line = fitText(p, f.label + "：" + presetFieldValue(f, i), maxW);
            fieldTextW = Math.max(fieldTextW, p.measureText(line));
            c.drawText(line, fx, centerBaseline(p, y0 + i * lineH), p);
        }

        // —— 底部黄色高亮条（center_highlight）：取最后一个字段 ——
        if (hl && fs.length > 0) {
            com.sy.camera.model.PresetTemplate.Field f = fs[fs.length - 1];
            String text = highlightText(f, presetFieldValue(f, fs.length - 1));
            float hlH = 24 * u;
            float hlTop = top + h - hlH;
            p.setStyle(Paint.Style.FILL);
            p.setStrokeWidth(0);
            p.setColor(HIGHLIGHT_YELLOW);
            p.setShadowLayer(0, 0, 0, 0);
            c.drawRect(left, hlTop, left + w, hlTop + hlH, p);
            p.setTextSize(13 * u);
            p.setTypeface(Typeface.DEFAULT_BOLD);
            p.setColor(Color.BLACK);
            String fitted = fitText(p, text, w - 24 * u);
            float tw = p.measureText(fitted);
            c.drawText(fitted, left + (w - tw) / 2f, centerBaseline(p, hlTop + hlH / 2f), p);
            // 恢复描边样式（虽然函数即将结束，保持语义清晰）
            p.setStyle(Paint.Style.FILL_AND_STROKE);
            p.setStrokeWidth(1.2f * u);
        }

        // —— 命中区 = 标题带 ∪ 字段块（点击这两块弹编辑窗，其余区域透传给相机对焦） ——
        float hitPad = 12 * u;
        float titleH = CENTER_TITLE_SIZE * u * scale;
        centerHitRect.set(left + (w - titleW) / 2f - hitPad, titleY - titleH,
                left + (w + titleW) / 2f + hitPad, titleY + titleH * 0.4f);
        if (fs.length > 0) {
            centerHitRect.union(fx - hitPad, y0 - lineH * 0.7f,
                    fx + fieldTextW + hitPad, y0 + (fs.length - 1) * lineH + CENTER_FIELD_SIZE * u * 0.6f);
        }
    }
}
