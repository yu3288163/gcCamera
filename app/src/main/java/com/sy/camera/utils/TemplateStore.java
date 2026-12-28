package com.sy.camera.utils;

import android.content.Context;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * 命名模板库：把一组自定义字段保存为命名模板，可随时选用 / 删除。
 * 存储结构（JSON 文件，位于 getExternalFilesDir/getFilesDir）：
 * [ { "name": "项目A", "serverId": 0, "bgColor": -1, "titleBgColor": -1,
 *     "fields": [ ["项目名","XX大厦",""], ["班组","一班",""] ] }, ... ]
 *
 * 支持 serverId：从后台 api/v1/template/list 同步下来的模板会记录后台 ID，
 * 删除时可同步删除后台记录；清除 App 缓存后重新进入会从后台自动恢复。
 *
 * 注意：从 SharedPreferences 迁移到文件存储，避免系统"清除缓存"/应用内重置把本地模板冲掉。
 */
public class TemplateStore {

    private static final String FILE_NAME = "named_templates.json";

    private static File storeFile(Context c) {
        File dir = c.getExternalFilesDir(null);
        if (dir == null) dir = c.getFilesDir();
        return new File(dir, FILE_NAME);
    }

    private static String readFile(File f) {
        if (!f.exists()) return "[]";
        try (FileInputStream is = new FileInputStream(f)) {
            byte[] buf = new byte[(int) f.length()];
            int n = is.read(buf);
            return n > 0 ? new String(buf, 0, n, StandardCharsets.UTF_8) : "[]";
        } catch (Exception e) {
            return "[]";
        }
    }

    private static void writeFile(File f, String text) {
        try (FileOutputStream os = new FileOutputStream(f)) {
            os.write(text.getBytes(StandardCharsets.UTF_8));
        } catch (Exception ignored) {
        }
    }

    /** 返回全部命名模板（字段为 List<String[]>，顺序 [label, value, bind]） */
    public static List<NamedTemplate> getTemplates(Context c) {
        List<NamedTemplate> result = new ArrayList<>();
        String raw = readFile(storeFile(c));
        try {
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                String name = o.optString("name", "");
                long serverId = o.optLong("serverId", 0);
                int bgColor = o.optInt("bgColor", -1);
                int titleBgColor = o.optInt("titleBgColor", -1);
                JSONArray fArr = o.optJSONArray("fields");
                List<String[]> fields = new ArrayList<>();
                if (fArr != null) {
                    for (int j = 0; j < fArr.length(); j++) {
                        JSONArray pair = fArr.getJSONArray(j);
                        fields.add(new String[]{
                                pair.optString(0, ""),
                                pair.optString(1, ""),
                                pair.optString(2, "")
                        });
                    }
                }
                result.add(new NamedTemplate(name, fields, serverId, bgColor, titleBgColor));
            }
        } catch (JSONException e) {
            // 数据损坏时返回空列表，避免崩溃
        }
        return result;
    }

    /** 保存一个命名模板（同名则覆盖），serverId=0 表示仅本地 */
    public static void saveTemplate(Context c, String name, List<String[]> fields) {
        saveTemplate(c, name, fields, 0);
    }

    /** 保存一个命名模板（同名则覆盖），可指定后台 serverId */
    public static void saveTemplate(Context c, String name, List<String[]> fields, long serverId) {
        if (name == null || name.trim().isEmpty()) return;
        name = name.trim();
        List<NamedTemplate> all = getTemplates(c);
        List<NamedTemplate> next = new ArrayList<>();
        for (NamedTemplate t : all) {
            if (!t.name.equals(name)) next.add(t); // 去掉同名旧模板
        }
        next.add(new NamedTemplate(name, fields, serverId));
        write(c, next);
    }

    /** 用后台 ID 保存或覆盖一个模板（后台同步专用） */
    public static void saveTemplateByServerId(Context c, String name, List<String[]> fields, long serverId) {
        saveTemplateByServerId(c, name, fields, serverId, -1);
    }

    /** 用后台 ID 保存或覆盖一个模板（支持背景色） */
    public static void saveTemplateByServerId(Context c, String name, List<String[]> fields, long serverId, int bgColor) {
        saveTemplateByServerId(c, name, fields, serverId, bgColor, -1);
    }

    public static void saveTemplateByServerId(Context c, String name, List<String[]> fields, long serverId, int bgColor, int titleBgColor) {
        if (name == null || name.trim().isEmpty()) return;
        name = name.trim();
        List<NamedTemplate> all = getTemplates(c);
        List<NamedTemplate> next = new ArrayList<>();
        // 同名或同 serverId 的旧记录都去掉，避免重复
        for (NamedTemplate t : all) {
            if (!t.name.equals(name) && (serverId <= 0 || t.serverId != serverId)) next.add(t);
        }
        next.add(new NamedTemplate(name, fields, serverId, bgColor, titleBgColor));
        write(c, next);
    }

    /** 判断一组字段是否"含有效值"（任一字段的 value 非空） */
    private static boolean hasAnyValue(List<String[]> fields) {
        if (fields == null) return false;
        for (String[] f : fields) {
            if (f != null && f.length > 1 && f[1] != null && !f[1].trim().isEmpty()) return true;
        }
        return false;
    }

    /**
     * 后台同步合并专用：仅在「本地无同名/同 serverId 模板」或「即将写入的模板带值、且本地同名模板无值」时覆盖。
     * 防止后台把 value 存空后，每次进模板管理都把本地已填好的值冲掉（用户保存的字段值需持久保留）。
     */
    public static void mergeTemplateByServerId(Context c, String name, List<String[]> fields, long serverId) {
        mergeTemplateByServerId(c, name, fields, serverId, -1);
    }

    /**
     * 后台同步合并专用（支持背景色）
     */
    public static void mergeTemplateByServerId(Context c, String name, List<String[]> fields, long serverId, int bgColor) {
        mergeTemplateByServerId(c, name, fields, serverId, bgColor, -1);
    }

    public static void mergeTemplateByServerId(Context c, String name, List<String[]> fields, long serverId, int bgColor, int titleBgColor) {
        if (name == null || name.trim().isEmpty()) return;
        name = name.trim();
        List<NamedTemplate> all = getTemplates(c);
        List<NamedTemplate> next = new ArrayList<>();
        NamedTemplate localMatch = null;
        for (NamedTemplate t : all) {
            if (t.name.equals(name) || (serverId > 0 && t.serverId == serverId)) {
                localMatch = t;
                break;
            }
        }
        // 本地已有同模板：若本地有值而即将写入的为空 → 保留本地，不覆盖
        if (localMatch != null && hasAnyValue(localMatch.fields) && !hasAnyValue(fields)) {
            next.add(localMatch); // 保留原本地（含值）记录
            // 把其余不冲突的也带上
            for (NamedTemplate t : all) {
                if (t != localMatch && !t.name.equals(name) && (serverId <= 0 || t.serverId != serverId)) next.add(t);
            }
            write(c, next);
            return;
        }
        // 其余情况：正常覆盖/新增
        for (NamedTemplate t : all) {
            if (!t.name.equals(name) && (serverId <= 0 || t.serverId != serverId)) next.add(t);
        }
        next.add(new NamedTemplate(name, fields, serverId, bgColor, titleBgColor));
        write(c, next);
    }

    /** 删除指定名称的模板 */
    public static void deleteTemplate(Context c, String name) {
        List<NamedTemplate> next = new ArrayList<>();
        for (NamedTemplate t : getTemplates(c)) {
            if (!t.name.equals(name)) next.add(t);
        }
        write(c, next);
    }

    /**
     * 删除所有不在给定 serverId 集合中的后台同步模板（serverId > 0）。
     * 用于后台下架/取消公共/删除模板后，清理 App 本地缓存，避免已下架模板仍显示。
     * 本地自建模板（serverId <= 0）始终保留。
     */
    public static void pruneServerTemplates(Context c, java.util.Collection<Long> keepIds) {
        List<NamedTemplate> next = new ArrayList<>();
        for (NamedTemplate t : getTemplates(c)) {
            if (t.serverId <= 0 || keepIds.contains(t.serverId)) {
                next.add(t);
            }
        }
        write(c, next);
    }

    /**
     * 把本地某模板认领/绑定到后台 serverId（不动其字段/样式/颜色）。
     * 用于从后台同步回来时，让本地已有模板与后台记录建立起关联，便于后续更新/删除。
     */
    public static void setServerId(Context c, String name, long serverId) {
        if (name == null || name.trim().isEmpty() || serverId <= 0) return;
        name = name.trim();
        List<NamedTemplate> all = getTemplates(c);
        List<NamedTemplate> next = new ArrayList<>();
        boolean found = false;
        for (NamedTemplate t : all) {
            if (!found && t.name.equals(name)) {
                next.add(new NamedTemplate(t.name, t.fields, serverId, t.bgColor, t.titleBgColor));
                found = true;
            } else {
                next.add(t);
            }
        }
        if (found) write(c, next);
    }

    private static void write(Context c, List<NamedTemplate> list) {
        JSONArray arr = new JSONArray();
        try {
            for (NamedTemplate t : list) {
                JSONObject o = new JSONObject();
                o.put("name", t.name);
                o.put("serverId", t.serverId);
                o.put("bgColor", t.bgColor);
                o.put("titleBgColor", t.titleBgColor);
                JSONArray fArr = new JSONArray();
                for (String[] f : t.fields) {
                    JSONArray pair = new JSONArray();
                    pair.put(f.length > 0 ? f[0] : "");
                    pair.put(f.length > 1 ? f[1] : "");
                    pair.put(f.length > 2 ? f[2] : "");
                    fArr.put(pair);
                }
                o.put("fields", fArr);
                arr.put(o);
            }
            writeFile(storeFile(c), arr.toString());
        } catch (JSONException e) {
            // 写入失败静默忽略
        }
    }

    /** 命名模板数据载体 */
    public static class NamedTemplate {
        public final String name;
        public final List<String[]> fields;
        public final long serverId;
        public final int bgColor;       // 卡片背景色（ARGB），-1 表示使用默认
        public final int titleBgColor;  // 标题背景色（ARGB），-1 表示使用默认蓝色

        public NamedTemplate(String name, List<String[]> fields) {
            this(name, fields, 0);
        }

        public NamedTemplate(String name, List<String[]> fields, long serverId) {
            this(name, fields, serverId, -1);
        }

        public NamedTemplate(String name, List<String[]> fields, long serverId, int bgColor) {
            this(name, fields, serverId, bgColor, -1);
        }

        public NamedTemplate(String name, List<String[]> fields, long serverId, int bgColor, int titleBgColor) {
            this.name = name;
            this.fields = fields == null ? new ArrayList<>() : fields;
            this.serverId = serverId;
            this.bgColor = bgColor;
            this.titleBgColor = titleBgColor;
        }
    }
}
