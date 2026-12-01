package com.fastobd.app;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

/**
 * 主界面卡片外观：全局显示方式（6 选 1）+ 单张卡片的样式 / 颜色 / 字号覆盖。
 *
 * <p>单卡覆盖存成一段 JSON：{@code {"010C":[-1,0,0,0,0,0,0,0,0], ...}}，
 * 十个数字依次是：样式（-1 跟随全局）、图标/名称/数值/单位四个颜色（0 跟随主题）、
 * 图标/名称/数值/单位四个尺寸（0 自适应）。用 JSON 而不是十个 Pref 键，
 * 是因为 PID 的 key 里带 # 和数字，拆成键名后不好认，也容易撞。
 */
public final class CardPrefs {

    public static final int STYLE_AUTO = 0;
    public static final int STYLE_GAUGE = 1;
    public static final int STYLE_SCALE = 2;
    public static final int STYLE_TEXT_V = 3;
    public static final int STYLE_TEXT_H = 4;
    public static final int STYLE_CHART = 5;
    public static final int STYLE_COUNT = 6;

    public static final String[] STYLE_NAMES = {
            "自适应", "圆形仪表", "线性尺子", "文字垂直", "文字水平", "曲线图"};

    public static final String[] STYLE_DESC = {
            "图标 + 名称 + 数值，按格子自动放到最大（原来的样子）",
            "圆盘刻度加指针，像仪表台上的转速表",
            "一根横刻度尺，游标指出当前值",
            "去掉图标，名称 / 数值 / 单位竖着三行",
            "去掉图标，名称 / 数值 / 单位挤在同一行",
            "顶上一行文字，下面是最近一分钟的折线"};

    /** 单卡覆盖的四个槽位，颜色和字号共用同一套下标。 */
    public static final int SLOT_ICON = 0;
    public static final int SLOT_NAME = 1;
    public static final int SLOT_VALUE = 2;
    public static final int SLOT_UNIT = 3;

    private static final String K_STYLE = "main_card_style";
    private static final String K_OVERRIDE = "card_override";

    private CardPrefs() {
    }

    public static int globalStyle(Context c) {
        int v = Prefs.getInt(c, K_STYLE, STYLE_AUTO);
        return (v < 0 || v >= STYLE_COUNT) ? STYLE_AUTO : v;
    }

    public static void setGlobalStyle(Context c, int v) {
        Prefs.putInt(c, K_STYLE, Math.max(0, Math.min(STYLE_COUNT - 1, v)));
    }

    /** 一张卡片的覆盖值。全 0 / -1 就是「完全跟随全局」。 */
    public static final class Ov {
        public int style = -1;
        public final int[] color = new int[4];   // 0 = 跟随主题
        public final int[] size = new int[4];    // 0 = 自适应；图标是 dp，其余是 sp

        public boolean any() {
            if (style >= 0) return true;
            for (int i = 0; i < 4; i++) {
                if (color[i] != 0 || size[i] != 0) return true;
            }
            return false;
        }

        /** 复制一份：弹窗里改的是副本，点「完成」才落盘，取消就不动原值。 */
        public Ov copy() {
            Ov o = new Ov();
            o.style = style;
            System.arraycopy(color, 0, o.color, 0, 4);
            System.arraycopy(size, 0, o.size, 0, 4);
            return o;
        }

        public void reset() {
            style = -1;
            for (int i = 0; i < 4; i++) {
                color[i] = 0;
                size[i] = 0;
            }
        }
    }

    /** 一次读出全部覆盖值：主界面重建网格时只解析一次 JSON。 */
    public static Map<String, Ov> load(Context c) {
        Map<String, Ov> out = new HashMap<String, Ov>();
        String raw = Prefs.getString(c, K_OVERRIDE, "");
        if (raw == null || raw.length() == 0) return out;
        try {
            JSONObject all = new JSONObject(raw);
            Iterator<String> it = all.keys();
            while (it.hasNext()) {
                String k = it.next();
                JSONArray a = all.optJSONArray(k);
                if (a == null) continue;
                Ov ov = new Ov();
                ov.style = a.optInt(0, -1);
                for (int i = 0; i < 4; i++) {
                    ov.color[i] = a.optInt(1 + i, 0);
                    ov.size[i] = a.optInt(5 + i, 0);
                }
                if (ov.any()) out.put(k, ov);
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    public static void save(Context c, Map<String, Ov> all) {
        try {
            JSONObject obj = new JSONObject();
            for (Map.Entry<String, Ov> e : all.entrySet()) {
                Ov ov = e.getValue();
                if (ov == null || !ov.any()) continue;
                JSONArray a = new JSONArray();
                a.put(ov.style);
                for (int i = 0; i < 4; i++) a.put(ov.color[i]);
                for (int i = 0; i < 4; i++) a.put(ov.size[i]);
                obj.put(e.getKey(), a);
            }
            Prefs.putString(c, K_OVERRIDE, obj.toString());
        } catch (Exception ignored) {
        }
    }

    public static Ov get(Context c, String key) {
        Ov ov = load(c).get(key);
        return ov == null ? new Ov() : ov;
    }

    public static void put(Context c, String key, Ov ov) {
        Map<String, Ov> all = load(c);
        if (ov == null || !ov.any()) all.remove(key);
        else all.put(key, ov);
        save(c, all);
    }
}
