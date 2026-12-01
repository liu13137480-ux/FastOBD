package com.fastobd.app;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.List;

/** 轻量偏好存储：主题、上次蓝牙设备、卡片顺序、悬浮栏与小组件配置。 */
public final class Prefs {

    private static final String FILE = "obd_link";

    public static final String K_LAST_NAME = "bt_last_name";
    public static final String K_LAST_MAC = "bt_last_mac";
    public static final String K_AUTO_CONNECT = "bt_auto_connect";   // 打开应用时自动连上次的设备
    public static final String K_BT_HISTORY = "bt_history";          // 连过的设备 mac|名字;mac|名字
    public static final String K_ORDER = "card_order";
    public static final String K_OVERLAY = "overlay_keys";
    public static final String K_OVERLAY_MODE = "overlay_mode";   // icon / text / none
    public static final String K_OVERLAY_SCALE = "overlay_scale"; // 悬浮栏字号百分比 70~200
    public static final String K_OVERLAY_WIDTH = "overlay_width"; // 悬浮栏最大宽度，屏宽百分比 5~100
    public static final String K_OVERLAY_FULL = "overlay_full_width"; // 宽度是否整屏
    public static final String K_OVERLAY_ALIGN = "overlay_align"; // 非整屏时 0 靠左 / 1 正中 / 2 靠右
    public static final String K_OVERLAY_TRANS = "overlay_bg_trans"; // 背景透明度 0~100
    public static final String K_OVERLAY_TEXT_COLOR = "overlay_text_color"; // 数值颜色索引，0 跟主题
    public static final String K_OVERLAY_UNIT_COLOR = "overlay_unit_color"; // 单位颜色索引，0 跟主题
    public static final String K_OVERLAY_PREFIX_COLOR = "overlay_prefix_color"; // 文字前缀颜色索引，默认纯黑
    public static final String K_OVERLAY_ORIENT = "overlay_orient";   // 0 横向（一行）/ 1 竖向（每行一个数据）
    public static final String K_OVERLAY_TIME = "overlay_time";       // 是否在连接状态后显示 HH:mm:ss
    public static final String K_OVERLAY_TIME_COLOR = "overlay_time_color"; // 时间颜色索引，0 跟主题
    public static final String K_OVERLAY_OVER_SB = "overlay_over_statusbar"; // 能否拖到状态栏上
    public static final String K_OVERLAY_ON = "overlay_on"; // 上次退出时悬浮栏是否开着
    public static final String K_OVERLAY_TAKEOVER = "overlay_takeover_sb"; // 占用状态栏那一行（需 root）
    public static final String K_SHOW_BAR = "show_bottom_bar";    // 是否显示底部工具栏与日志
    /** 卡片右下角是否显示数据来源（OBD / 车型库 / 传感器 / 计算）。 */
    public static final String K_SHOW_SOURCE = "show_data_source";
    public static final String K_OVERLAY_X = "overlay_x";
    /** 锁定位置：钉住不动，并且完全穿透触摸。 */
    public static final String K_OVERLAY_LOCK = "overlay_lock";
    public static final String K_OVERLAY_Y = "overlay_y";
    public static final String K_ONLY_SUPPORTED = "only_supported";
    public static final String K_LIGHT = "light_theme";
    public static final String K_EV_PROBE = "ev_probe";
    /** 每次连接只轮询前 N 项（0 = 全部）。项数越少，一轮刷新越快。 */
    public static final String K_POLL_LIMIT = "poll_limit";
    /** 主界面固定显示几格（0 = 自动，按屏幕能放多少放多少）。 */
    public static final String K_GRID_COUNT = "grid_count";
    /** 每行显示几格（0 = 自动，按屏幕宽度反推）。 */
    public static final String K_GRID_COLS = "grid_cols";
    /** 主界面最近一次实际排出来的格数 / 列数 / 方向，给设置页示意图对齐用。 */
    public static final String K_GRID_LAST_N = "grid_last_n";
    public static final String K_GRID_LAST_COLS = "grid_last_cols";
    public static final String K_GRID_LAST_LAND = "grid_last_land";
    /** 主界面最近一次 ScrollView 的可视宽高（px），设置页字号示意图按它折算格子大小。 */
    public static final String K_GRID_LAST_W = "grid_last_w";
    public static final String K_GRID_LAST_H = "grid_last_h";
    /** 记可视宽高时的屏幕宽高：横竖屏切换后设置页示意图按比例折算，不拿旧方向的绝对像素。 */
    public static final String K_GRID_LAST_SW = "grid_last_sw";
    public static final String K_GRID_LAST_SH = "grid_last_sh";
    /** 记可视宽高时底部工具栏是否显示：设置页切换开关后据此即时换算预览高度。 */
    public static final String K_GRID_LAST_BAR = "grid_last_bar";
    // —— 主界面字号：0 = 自适应（原来的「每格放大到最大」），50~150 = 按百分比缩放 ——
    // —— 主界面字号：0 = 自适应，否则是绝对字号 ——
    public static final String K_SIZE_ICON = "size_icon_dp";     // 图标 dp
    public static final String K_SIZE_NAME = "size_name_sp";     // 名称 sp
    public static final String K_SIZE_VALUE = "size_value_sp";   // 数值 sp
    public static final String K_SIZE_UNIT = "size_unit_sp";     // 单位 sp
    /** 「一致」：图标/名称小、数值/单位大的固定层级。 */
    public static final String K_FONT_UNIFORM = "font_uniform";
    /** 「一致」模式的数值基准 sp；其余三项按 20:14:34:20 等比缩放，0 = 默认 34sp。 */
    public static final String K_UNIFORM_VALUE = "uniform_value_sp";
    // —— 自定义颜色：都存 ARGB，0 表示「跟随主题」——
    public static final String K_THEME_DAY = "theme_accent_day";     // 白天主题强调色
    public static final String K_THEME_NIGHT = "theme_accent_night"; // 夜晚主题强调色
    public static final String K_UI_MAIN_BG = "ui_main_bg";          // 主界面整体背景
    public static final String K_UI_CARD_BG = "ui_card_bg";          // 数据（卡片）背景
    public static final String K_UI_NAME = "ui_name_color";          // 名称颜色
    public static final String K_UI_VALUE = "ui_value_color";        // 数值颜色
    public static final String K_UI_UNIT = "ui_unit_color";          // 单位颜色
    public static final String K_UI_ICON = "ui_icon_color";          // 图标颜色
    // 悬浮栏三种颜色各自的自定义值（0 = 用预设索引或跟随主题）
    public static final String K_OV_TEXT_CUSTOM = "ov_text_custom";
    public static final String K_OV_UNIT_CUSTOM = "ov_unit_custom";
    public static final String K_OV_PREFIX_CUSTOM = "ov_prefix_custom";
    public static final String K_OV_TIME_CUSTOM = "ov_time_custom";

    public static final String DEF_OVERLAY = "010C,010D,0105,0104,0142";

    private Prefs() {
    }

    private static SharedPreferences sp(Context c) {
        return c.getApplicationContext().getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    public static String getString(Context c, String k, String def) {
        return sp(c).getString(k, def);
    }

    public static void putString(Context c, String k, String v) {
        sp(c).edit().putString(k, v).apply();
    }

    public static int getInt(Context c, String k, int def) {
        return sp(c).getInt(k, def);
    }

    public static void putInt(Context c, String k, int v) {
        sp(c).edit().putInt(k, v).apply();
    }

    public static boolean getBool(Context c, String k, boolean def) {
        return sp(c).getBoolean(k, def);
    }

    public static void putBool(Context c, String k, boolean v) {
        sp(c).edit().putBoolean(k, v).apply();
    }

    public static void rememberDevice(Context c, String name, String mac) {
        sp(c).edit()
                .putString(K_LAST_NAME, name == null ? "" : name)
                .putString(K_LAST_MAC, mac == null ? "" : mac)
                .apply();
    }

    public static String lastMac(Context c) {
        String v = getString(c, K_LAST_MAC, "");
        return v == null ? "" : v;
    }

    public static String lastName(Context c) {
        String v = getString(c, K_LAST_NAME, "");
        return v == null ? "" : v;
    }

    /**
     * 打开应用时是否自动连接上次的 OBD 设备。默认开。
     * 关掉后启动不再扫描 / 连设备，只在用户点「连接」时连。
     */
    public static boolean autoConnect(Context c) {
        return getBool(c, K_AUTO_CONNECT, true);
    }

    public static void setAutoConnect(Context c, boolean v) {
        putBool(c, K_AUTO_CONNECT, v);
    }

    /** 连过的设备列表，最近的排前面。每项是 {mac, 名字}。 */
    public static List<String[]> btHistory(Context c) {
        String raw = getString(c, K_BT_HISTORY, "");
        List<String[]> out = new ArrayList<String[]>();
        if (raw == null || raw.trim().length() == 0) return out;
        for (String part : raw.split(";")) {
            if (part == null) continue;
            int bar = part.indexOf('|');
            String mac = bar > 0 ? part.substring(0, bar).trim() : part.trim();
            String name = bar > 0 ? part.substring(bar + 1).trim() : "";
            if (mac.length() == 0) continue;
            boolean dup = false;
            for (String[] d : out) if (d[0].equals(mac)) dup = true;
            if (!dup) out.add(new String[]{mac, name});
        }
        return out;
    }

    /** 记住一个连过的设备：最近一个排最前，最多留 8 个。 */
    public static void rememberBtHistory(Context c, String mac, String name) {
        if (mac == null || mac.length() == 0) return;
        List<String[]> list = btHistory(c);
        StringBuilder sb = new StringBuilder();
        sb.append(mac).append('|').append(name == null ? "" : name.replace('|', ' ')
                .replace(';', ' '));
        int keep = 1;
        for (String[] d : list) {
            if (d[0].equals(mac) || keep >= 8) continue;
            sb.append(';').append(d[0]).append('|').append(d[1].replace('|', ' ')
                    .replace(';', ' '));
            keep++;
        }
        putString(c, K_BT_HISTORY, sb.toString());
    }

    public static void clearBtHistory(Context c) {
        putString(c, K_BT_HISTORY, "");
    }

    /**
     * 首次使用的默认 8 项：转速、车速、水温、油量、百公里油耗、环境温度、总里程、负荷。
     * 覆盖最常看的工况，一轮约 1.5 秒，首屏出数比原来快一倍多。
     */
    private static final String DEF_ORDER =
            "010C,010D,0105,012F,FUELEFF,0146,01A6,0104";

    /** 卡片顺序：始终返回完整列表（新版本新增的 PID 追加到末尾）。 */
    public static List<String> order(Context c) {
        List<String> all = new ArrayList<String>();
        for (Pid p : PidTable.all()) all.add(p.key);
        List<String> out = new ArrayList<String>();
        String raw = getString(c, K_ORDER, "");
        if (raw != null && raw.length() > 0) {
            List<String> saved = new ArrayList<String>();
            String[] parts = raw.split(",");
            for (String s : parts) {
                String k = s.trim();
                if (all.contains(k) && !saved.contains(k)) saved.add(k);
            }
            // 老版本从没调过顺序时，存下来的正好是参数表原顺序。
            // 这种「没动过」的情况迁移到新的默认 8 项；真调过就原样保留。
            boolean untouched = saved.size() >= 8;
            for (int i = 0; untouched && i < 8; i++) {
                if (!saved.get(i).equals(all.get(i))) untouched = false;
            }
            if (!untouched) {
                out.addAll(saved);
            } else {
                addDefaultOrder(out, all);
            }
        } else {
            addDefaultOrder(out, all);
        }
        for (String k : all) {
            if (!out.contains(k)) out.add(k);
        }
        return out;
    }

    /** 默认 8 项排最前，其余按参数表顺序跟在后面。 */
    private static void addDefaultOrder(List<String> out, List<String> all) {
        for (String s : DEF_ORDER.split(",")) {
            String k = s.trim();
            if (all.contains(k) && !out.contains(k)) out.add(k);
        }
    }

    public static void saveOrder(Context c, List<String> keys) {
        putString(c, K_ORDER, join(keys));
    }

    /**
     * 主界面上被「×」关掉的项。不删出 order，只是不显示，
     * 这样格子里会真的留出空位，双击空位还能加回来。
     */
    public static final String K_GRID_HIDDEN = "grid_hidden";

    public static List<String> hiddenKeys(Context c) {
        List<String> out = new ArrayList<String>();
        String raw = getString(c, K_GRID_HIDDEN, "");
        if (raw == null || raw.trim().length() == 0) return out;
        for (String s : raw.split(",")) {
            String k = s.trim();
            if (k.length() > 0 && !out.contains(k)) out.add(k);
        }
        return out;
    }

    public static void setHidden(Context c, List<String> keys) {
        putString(c, K_GRID_HIDDEN, join(keys));
    }

    public static void clearHidden(Context c) {
        putString(c, K_GRID_HIDDEN, "");
    }

    public static List<String> overlayKeys(Context c) {
        // 显式清空（存成空串）要真的是 0 项，不能被通用 keys() 灌回默认 5 项。
        String raw = getString(c, K_OVERLAY, DEF_OVERLAY);
        if (raw != null && raw.trim().length() == 0) return new ArrayList<String>();
        return keys(c, K_OVERLAY, DEF_OVERLAY);
    }

    public static void saveOverlayKeys(Context c, List<String> keys) {
        putString(c, K_OVERLAY, join(keys));
    }

    public static String overlayMode(Context c) {
        String v = getString(c, K_OVERLAY_MODE, "icon");
        if (!"icon".equals(v) && !"text".equals(v) && !"none".equals(v)) v = "icon";
        return v;
    }

    /**
     * 悬浮栏字号百分比（70 ~ 200）。老版本存的是 0/1/2 档位，这里做兼容换算。
     */
    public static int overlayScalePercent(Context c) {
        int v = getInt(c, K_OVERLAY_SCALE, 100);
        if (v <= 2) {
            // 旧档位 0 小 / 1 中 / 2 大
            v = v == 0 ? 85 : (v == 2 ? 120 : 100);
            putInt(c, K_OVERLAY_SCALE, v);
        }
        if (v < 70) v = 70;
        if (v > 200) v = 200;
        return v;
    }

    public static void setOverlayScalePercent(Context c, int percent) {
        if (percent < 70) percent = 70;
        if (percent > 200) percent = 200;
        putInt(c, K_OVERLAY_SCALE, percent);
    }

    /** 悬浮栏自定义宽度（屏宽百分比 40 ~ 100），项多时在这个宽度内换行。 */
    public static int overlayWidthPercent(Context c) {
        int v = getInt(c, K_OVERLAY_WIDTH, 100);
        if (v < 5) v = 5;
        if (v > 100) v = 100;
        return v;
    }

    public static void setOverlayWidthPercent(Context c, int percent) {
        if (percent < 5) percent = 5;
        if (percent > 100) percent = 100;
        putInt(c, K_OVERLAY_WIDTH, percent);
    }

    /** 悬浮栏宽度模式：开 = 整屏，关 = 按 [overlayWidthPercent] 自定义宽度。 */
    public static boolean overlayFullWidth(Context c) {
        return getBool(c, K_OVERLAY_FULL, true);
    }

    public static void setOverlayFullWidth(Context c, boolean v) {
        putBool(c, K_OVERLAY_FULL, v);
    }

    /** 自定义宽度时的水平对齐：0 靠左 / 1 正中 / 2 靠右。 */
    public static int overlayAlign(Context c) {
        int v = getInt(c, K_OVERLAY_ALIGN, 1);
        if (v < 0) v = 0;
        if (v > 2) v = 2;
        return v;
    }

    public static void setOverlayAlign(Context c, int v) {
        if (v < 0) v = 0;
        if (v > 2) v = 2;
        putInt(c, K_OVERLAY_ALIGN, v);
    }

    /**
     * 悬浮栏背景透明度 0 ~ 100：0 完全不透明，100 完全透明（全透明时边框也隐藏）。
     * 默认 5，和之前写死的 0xF2 底色基本一致。
     */
    public static int overlayBgTransparency(Context c) {
        int v = getInt(c, K_OVERLAY_TRANS, 5);
        if (v < 0) v = 0;
        if (v > 100) v = 100;
        return v;
    }

    public static void setOverlayBgTransparency(Context c, int v) {
        if (v < 0) v = 0;
        if (v > 100) v = 100;
        putInt(c, K_OVERLAY_TRANS, v);
    }

    /** 悬浮栏数值颜色索引（0 = 跟随主题，1~9 对应 Theme.OVERLAY_COLOR_VALUES）。 */
    public static int overlayTextColorIndex(Context c) {
        int v = getInt(c, K_OVERLAY_TEXT_COLOR, 0);
        if (v < 0 || v > Theme.OVERLAY_COLOR_VALUES.length) v = 0;
        return v;
    }

    public static void setOverlayTextColorIndex(Context c, int v) {
        putInt(c, K_OVERLAY_TEXT_COLOR, v);
    }

    public static int overlayUnitColorIndex(Context c) {
        int v = getInt(c, K_OVERLAY_UNIT_COLOR, 0);
        if (v < 0 || v > Theme.OVERLAY_COLOR_VALUES.length) v = 0;
        return v;
    }

    public static void setOverlayUnitColorIndex(Context c, int v) {
        putInt(c, K_OVERLAY_UNIT_COLOR, v);
    }

    /**
     * 悬浮栏「纯文字前缀」颜色索引。
     * 默认 1 = 黑（Theme.OVERLAY_COLOR_VALUES[0]），0 才表示跟随主题。
     */
    public static int overlayPrefixColorIndex(Context c) {
        int v = getInt(c, K_OVERLAY_PREFIX_COLOR, 1);
        if (v < 0 || v > Theme.OVERLAY_COLOR_VALUES.length) v = 1;
        return v;
    }

    public static void setOverlayPrefixColorIndex(Context c, int v) {
        putInt(c, K_OVERLAY_PREFIX_COLOR, v);
    }

    /** 悬浮栏排列方向：0 横向（所有数据一行）/ 1 竖向（每行一个数据）。 */
    public static int overlayOrient(Context c) {
        int v = getInt(c, K_OVERLAY_ORIENT, 0);
        return v == 1 ? 1 : 0;
    }

    public static void setOverlayOrient(Context c, int v) {
        putInt(c, K_OVERLAY_ORIENT, v == 1 ? 1 : 0);
    }

    /** 悬浮栏是否在连接状态圆点后显示当前时间（HH:mm:ss）。 */
    public static boolean overlayShowTime(Context c) {
        return getBool(c, K_OVERLAY_TIME, false);
    }

    public static void setOverlayShowTime(Context c, boolean v) {
        putBool(c, K_OVERLAY_TIME, v);
    }

    /** 悬浮栏时间颜色索引（0 = 跟随主题）。 */
    public static int overlayTimeColorIndex(Context c) {
        int v = getInt(c, K_OVERLAY_TIME_COLOR, 0);
        if (v < 0 || v > Theme.OVERLAY_COLOR_VALUES.length) v = 0;
        return v;
    }

    public static void setOverlayTimeColorIndex(Context c, int v) {
        putInt(c, K_OVERLAY_TIME_COLOR, v);
    }

    /**
     * 任意界面颜色，0 一律表示「跟随主题」。
     * 用 getInt/putInt 存 ARGB，比存颜色索引自由：色板外的颜色也能记住。
     */
    public static int uiColor(Context c, String key) {
        return getInt(c, key, 0);
    }

    public static void setUiColor(Context c, String key, int argb) {
        putInt(c, key, argb);
    }

    /**
     * 主界面配色的指纹：主题色 + 6 项自定义色。
     * 主界面回到前台时比一下，变了就整页重建，没变就不动（省得每次回来都闪一下）。
     */
    public static long colorSignature(Context c) {
        String[] keys = {K_THEME_DAY, K_THEME_NIGHT, K_UI_MAIN_BG, K_UI_CARD_BG,
                K_UI_NAME, K_UI_VALUE, K_UI_UNIT, K_UI_ICON};
        long h = 17;
        for (String k : keys) h = h * 31 + getInt(c, k, 0);
        return h;
    }

    /** 悬浮栏是否允许拖到状态栏区域（覆盖状态栏）。 */
    public static boolean overlayOverStatusBar(Context c) {
        return getBool(c, K_OVERLAY_OVER_SB, true);
    }

    public static void setOverlayOverStatusBar(Context c, boolean v) {
        putBool(c, K_OVERLAY_OVER_SB, v);
    }

    /**
     * 悬浮栏「开关状态」——记住用户上次的选择。
     * 关掉应用、被系统清掉进程、甚至重启车机之后，下次打开都按它恢复。
     */
    public static boolean overlayOn(Context c) {
        return getBool(c, K_OVERLAY_ON, false);
    }

    public static void setOverlayOn(Context c, boolean v) {
        putBool(c, K_OVERLAY_ON, v);
    }

    /** 占用状态栏：悬浮栏挪到屏幕最上一行，用 root 把系统状态栏的时钟 / 图标临时关掉。 */
    public static boolean overlayTakeoverStatusBar(Context c) {
        return getBool(c, K_OVERLAY_TAKEOVER, false);
    }

    public static void setOverlayTakeoverStatusBar(Context c, boolean v) {
        putBool(c, K_OVERLAY_TAKEOVER, v);
    }

    /** 底部工具栏 / 日志是否显示（关掉后整个界面只剩数据）。 */
    public static boolean showBar(Context c) {
        return getBool(c, K_SHOW_BAR, true);
    }

    public static void setShowBar(Context c, boolean v) {
        putBool(c, K_SHOW_BAR, v);
    }

    /** 卡片右下角是否显示「数据来源」小字。 */
    public static boolean showSource(Context c) {
        return getBool(c, K_SHOW_SOURCE, true);
    }

    public static void setShowSource(Context c, boolean v) {
        putBool(c, K_SHOW_SOURCE, v);
    }

    // ---------------- 连接方式（蓝牙 SPP / BLE / WiFi / USB） ----------------

    public static final String K_CONN = "conn_type";          // spp / ble / wifi / usb
    public static final String K_WIFI_HOST = "wifi_host";
    public static final String K_WIFI_PORT = "wifi_port";
    public static final String K_BLE_MAC = "ble_mac";
    public static final String K_BLE_NAME = "ble_name";
    public static final String K_USB_NAME = "usb_name";
    public static final String K_VEH_BRAND = "veh_brand";
    public static final String K_VEH_MODEL = "veh_model";
    public static final String K_VEH_PROTO = "veh_proto";

    public static String connType(Context c) {
        String v = getString(c, K_CONN, "spp");
        if (!"ble".equals(v) && !"wifi".equals(v) && !"usb".equals(v)) v = "spp";
        return v;
    }

    public static void setConnType(Context c, String v) {
        putString(c, K_CONN, v);
    }

    public static String wifiHost(Context c) {
        return getString(c, K_WIFI_HOST, "127.0.0.1");
    }

    public static int wifiPort(Context c) {
        return getInt(c, K_WIFI_PORT, 35000);
    }

    public static String bleMac(Context c) {
        return getString(c, K_BLE_MAC, "");
    }

    public static String bleName(Context c) {
        return getString(c, K_BLE_NAME, "");
    }

    public static String usbName(Context c) {
        return getString(c, K_USB_NAME, "");
    }

    public static String vehBrand(Context c) {
        return getString(c, K_VEH_BRAND, "标准 OBD-II");
    }

    public static String vehModel(Context c) {
        return getString(c, K_VEH_MODEL, "通用基本传感器");
    }

    public static String vehProto(Context c) {
        return getString(c, K_VEH_PROTO, "自动");
    }

    /** 连接后最多轮询多少项；0 表示不限。可选 8 / 12 / 16 / 20 / 24。 */
    public static int pollLimit(Context c) {
        int v = getInt(c, K_POLL_LIMIT, 0);
        if (v < 0) v = 0;
        if (v > 64) v = 64;
        return v;
    }

    public static void setPollLimit(Context c, int v) {
        if (v < 0) v = 0;
        if (v > 64) v = 64;
        putInt(c, K_POLL_LIMIT, v);
    }

    /** 主界面固定格子数；0 = 自动（横屏 4×2、竖屏 2×4）。默认不设 = 自动。 */
    public static int gridCount(Context c) {
        int v = getInt(c, K_GRID_COUNT, 0);
        if (v < 0) v = 0;
        if (v > 36) v = 36;
        return v;
    }

    public static void setGridCount(Context c, int v) {
        if (v < 0) v = 0;
        putInt(c, K_GRID_COUNT, v);
    }

    /** 每行几格；0 = 自动。 */
    public static int gridCols(Context c) {
        int v = getInt(c, K_GRID_COLS, 0);
        if (v < 0) v = 0;
        if (v > 8) v = 8;
        return v;
    }

    public static void setGridCols(Context c, int v) {
        if (v < 0) v = 0;
        if (v > 8) v = 8;
        putInt(c, K_GRID_COLS, v);
    }

    /** 主界面最近一次实际排出来的「格数 / 列数 / 是否横屏」，设置页示意图拿它对上真机排法。 */
    public static void rememberGridCols(Context c, int n, int cols, boolean land) {
        putInt(c, K_GRID_LAST_N, n);
        putInt(c, K_GRID_LAST_COLS, cols);
        putBool(c, K_GRID_LAST_LAND, land);
    }

    public static int gridLastN(Context c) {
        return getInt(c, K_GRID_LAST_N, -1);
    }

    public static int gridLastCols(Context c) {
        return getInt(c, K_GRID_LAST_COLS, 0);
    }

    public static boolean gridLastLand(Context c) {
        return getBool(c, K_GRID_LAST_LAND, true);
    }

    public static void rememberGridSize(Context c, int w, int h, int screenW, int screenH) {
        putInt(c, K_GRID_LAST_W, w);
        putInt(c, K_GRID_LAST_H, h);
        putInt(c, K_GRID_LAST_SW, screenW);
        putInt(c, K_GRID_LAST_SH, screenH);
        putBool(c, K_GRID_LAST_BAR, showBar(c));
        // 主界面每一次重算完成都通知一次：设置页的字体预览要跟着真实格子走，
        // 不能只在转屏时靠定时器猜时机。
        notifyGridMeasured();
    }

    /** 记住网格尺寸时底部工具栏是否开着（没记过按开着算）。 */
    public static boolean gridLastBar(Context c) {
        return getBool(c, K_GRID_LAST_BAR, true);
    }

    /**
     * 网格尺寸变化监听：只用于设置页实时刷新字体预览。
     * 主线程调用；设置页 onStart 注册、onStop 注销，不持有 Activity 引用。
     */
    private static final List<Runnable> GRID_LISTENERS = new ArrayList<Runnable>();

    public static void addGridListener(Runnable r) {
        if (r != null && !GRID_LISTENERS.contains(r)) GRID_LISTENERS.add(r);
    }

    public static void removeGridListener(Runnable r) {
        if (r != null) GRID_LISTENERS.remove(r);
    }

    public static void notifyGridMeasured() {
        for (Runnable r : new ArrayList<Runnable>(GRID_LISTENERS)) r.run();
    }

    public static int gridLastW(Context c) {
        return getInt(c, K_GRID_LAST_W, 0);
    }

    public static int gridLastH(Context c) {
        return getInt(c, K_GRID_LAST_H, 0);
    }

    public static int gridLastScreenW(Context c) {
        return getInt(c, K_GRID_LAST_SW, 0);
    }

    public static int gridLastScreenH(Context c) {
        return getInt(c, K_GRID_LAST_SH, 0);
    }

    /** 「一致」模式：固定层级，所有卡片共用同一套字号。 */
    public static boolean fontUniform(Context c) {
        return getBool(c, K_FONT_UNIFORM, false);
    }

    public static void setFontUniform(Context c, boolean v) {
        putBool(c, K_FONT_UNIFORM, v);
    }

    /** 「一致」模式的数值基准 sp（默认 34），其余图标/名称/单位按 20:14:34:20 缩放。 */
    public static int uniformValueSp(Context c) {
        return clampSize(getInt(c, K_UNIFORM_VALUE, 34), 8, 150);
    }

    public static void setUniformValueSp(Context c, int v) {
        putInt(c, K_UNIFORM_VALUE, clampSize(v, 8, 150));
    }

    /** 手动字号（绝对值）：0 = 自适应。用户要求四档范围统一 8~150。 */
    public static int sizeIconDp(Context c) {
        return clampSize(getInt(c, K_SIZE_ICON, 0), 8, 150);
    }

    public static void setSizeIconDp(Context c, int v) {
        putInt(c, K_SIZE_ICON, v <= 0 ? 0 : clampSize(v, 8, 150));
    }

    public static int sizeNameSp(Context c) {
        return clampSize(getInt(c, K_SIZE_NAME, 0), 8, 150);
    }

    public static void setSizeNameSp(Context c, int v) {
        putInt(c, K_SIZE_NAME, v <= 0 ? 0 : clampSize(v, 8, 150));
    }

    public static int sizeValueSp(Context c) {
        return clampSize(getInt(c, K_SIZE_VALUE, 0), 8, 150);
    }

    public static void setSizeValueSp(Context c, int v) {
        putInt(c, K_SIZE_VALUE, v <= 0 ? 0 : clampSize(v, 8, 150));
    }

    public static int sizeUnitSp(Context c) {
        return clampSize(getInt(c, K_SIZE_UNIT, 0), 8, 150);
    }

    public static void setSizeUnitSp(Context c, int v) {
        putInt(c, K_SIZE_UNIT, v <= 0 ? 0 : clampSize(v, 8, 150));
    }

    private static int clampSize(int v, int min, int max) {
        if (v == 0) return 0;
        if (v < min) return min;
        if (v > max) return max;
        return v;
    }

    /** 四个字号设置合起来的签名：从设置页回来一比对就知道要不要重排卡片。 */
    public static long fontSignature(Context c) {
        long sig = fontUniform(c) ? 1 : 0;
        sig = sig * 100 + sizeIconDp(c);
        sig = sig * 100 + sizeNameSp(c);
        sig = sig * 100 + sizeValueSp(c);
        sig = sig * 100 + sizeUnitSp(c);
        sig = sig * 100 + uniformValueSp(c);
        return sig;
    }

    private static List<String> keys(Context c, String pref, String def) {
        String raw = getString(c, pref, def);
        List<String> out = new ArrayList<String>();
        if (raw == null || raw.trim().length() == 0) raw = def;
        String[] parts = raw.split(",");
        for (String s : parts) {
            String k = s.trim();
            if (k.length() > 0 && PidTable.byKey(k) != null && !out.contains(k)) out.add(k);
        }
        if (out.isEmpty()) {
            for (String s : def.split(",")) {
                String k = s.trim();
                if (PidTable.byKey(k) != null) out.add(k);
            }
        }
        return out;
    }

    private static String join(List<String> keys) {
        StringBuilder sb = new StringBuilder();
        for (String k : keys) {
            if (sb.length() > 0) sb.append(',');
            sb.append(k);
        }
        return sb.toString();
    }
}
