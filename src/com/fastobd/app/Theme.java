package com.fastobd.app;

import android.content.Context;

/**
 * 深色 / 白天两套配色。所有界面（主界面、悬浮栏、小组件）都从这里取色，
 * 切换主题后各处保持一致。
 */
public final class Theme {

    public static boolean dark = true;

    public static int bg;
    public static int bgAlt;
    public static int card;
    public static int cardAlt;
    public static int stroke;
    public static int text;
    /** 卡片标签专用色：所有格子统一，不再一半黑一半灰。 */
    public static int label;
    public static int dim;
    public static int accent;
    public static int amber;
    public static int violet;
    public static int blue;
    public static int red;
    public static int green;
    public static int btnBg;

    // —— 主界面可单独改的 6 项（0 = 跟随主题）——
    /** 主界面整体背景。 */
    public static int mainBg;
    /** 数据格子（卡片）背景。 */
    public static int mainCard;
    /** 格子里的参数名颜色。 */
    public static int nameColor;
    /** 数值颜色，0 = 各分组自己的色（默认那样五颜六色）。 */
    public static int valueColor;
    /** 单位颜色。 */
    public static int unitColor;
    /** 左侧图标颜色，0 = 跟分组色。 */
    public static int iconColor;

    /** 白天 / 夜晚两套强调色，可在设置里换成任意颜色。 */
    public static int accentDay;
    public static int accentNight;

    /** 悬浮栏可选的文字颜色：都是明亮色系，深浅背景上都能看清。 */
    public static final String[] OVERLAY_COLOR_NAMES = {
            "黑", "白", "红", "黄", "蓝", "粉", "橙", "绿", "紫"};
    public static final int[] OVERLAY_COLOR_VALUES = {
            0xFF1A1A1A, 0xFFFFFFFF, 0xFFFF4D4D, 0xFFFFD400, 0xFF4C9AFF,
            0xFFFF7EB6, 0xFFFF9F2E, 0xFF3DDC84, 0xFFB47CFF};

    /** 颜色索引 → ARGB，越界按 0 返回（0 表示「跟随主题」）。 */
    public static int overlayColor(int index) {
        if (index <= 0 || index > OVERLAY_COLOR_VALUES.length) return 0;
        return OVERLAY_COLOR_VALUES[index - 1];
    }

    public static int overlayColorIndex(int color) {
        for (int i = 0; i < OVERLAY_COLOR_VALUES.length; i++) {
            if (OVERLAY_COLOR_VALUES[i] == color) return i + 1;
        }
        return 0;
    }

    /** 分组色：发动机/燃油/进气/排放/电气/行驶/三电 */
    private static final int[] DARK_GROUP = {
            0xFF35E0C8, 0xFFFFB547, 0xFF6FA8FF, 0xFFB07CFF,
            0xFF5BD98A, 0xFFFF8A65, 0xFF3FD0F0};
    private static final int[] LIGHT_GROUP = {
            0xFF0E907E, 0xFFA96A05, 0xFF2560C4, 0xFF7040C8,
            0xFF2A8049, 0xFFBE4E2A, 0xFF0A86AD};

    static {
        assign(true);
    }

    private Theme() {
    }

    public static void apply(Context c) {
        dark = !Prefs.getBool(c, Prefs.K_LIGHT, false);
        assign(dark);
        // 强调色：白天 / 夜晚各存一个，没设过就用内置那套
        accentDay = pick(Prefs.uiColor(c, Prefs.K_THEME_DAY), 0xFF0B9683);
        accentNight = pick(Prefs.uiColor(c, Prefs.K_THEME_NIGHT), 0xFF35E0C8);
        accent = dark ? accentNight : accentDay;
        // 主界面 6 项：没设过就跟着上面这套主题走
        mainBg = pick(Prefs.uiColor(c, Prefs.K_UI_MAIN_BG), bg);
        mainCard = pick(Prefs.uiColor(c, Prefs.K_UI_CARD_BG), card);
        nameColor = pick(Prefs.uiColor(c, Prefs.K_UI_NAME), label);
        unitColor = pick(Prefs.uiColor(c, Prefs.K_UI_UNIT), dim);
        valueColor = Prefs.uiColor(c, Prefs.K_UI_VALUE);   // 0 = 用分组色
        iconColor = Prefs.uiColor(c, Prefs.K_UI_ICON);     // 0 = 用分组色
    }

    private static int pick(int custom, int fallback) {
        return custom == 0 ? fallback : custom;
    }

    private static void assign(boolean d) {
        if (d) {
            bg = 0xFF070B10;
            bgAlt = 0xFF0B1218;
            card = 0xFF101A23;
            cardAlt = 0xFF0C141C;
            stroke = 0xFF1E2C38;
            text = 0xFFEAF3F8;
            label = 0xFFB4C7D4;
            dim = 0xFF869CAC;
            accent = 0xFF35E0C8;
            amber = 0xFFFFB547;
            violet = 0xFFB07CFF;
            blue = 0xFF6FA8FF;
            red = 0xFFFF6B57;
            green = 0xFF5BD98A;
            btnBg = 0xFF16222D;
        } else {
            bg = 0xFFEDF2F7;
            bgAlt = 0xFFFFFFFF;
            card = 0xFFFFFFFF;
            cardAlt = 0xFFF6FAFD;
            stroke = 0xFFD5E1EA;
            text = 0xFF0C1A24;
            label = 0xFF33475A;
            dim = 0xFF5D7686;
            accent = 0xFF0B9683;
            amber = 0xFFA96A05;
            violet = 0xFF7040C8;
            blue = 0xFF2560C4;
            red = 0xFFC33D2B;
            green = 0xFF2A8049;
            btnBg = 0xFFE1EAF2;
        }
        // 兜底：还没走过 apply() 时（静态初始化、小组件预览）也有一套能用的值
        mainBg = bg;
        mainCard = card;
        nameColor = label;
        unitColor = dim;
        valueColor = 0;
        iconColor = 0;
        accentDay = 0xFF0B9683;
        accentNight = 0xFF35E0C8;
    }

    public static int group(int g) {
        int[] a = dark ? DARK_GROUP : LIGHT_GROUP;
        return a[((g % a.length) + a.length) % a.length];
    }

    /** 卡片背景：深色略亮于底、白天为纯白。 */
    public static int cardFill() {
        return card;
    }

    /** 分组色做成 20% 透明度，用作卡片描边。 */
    public static int groupStroke(int g) {
        return (group(g) & 0x00FFFFFF) | 0x59000000;
    }
}
