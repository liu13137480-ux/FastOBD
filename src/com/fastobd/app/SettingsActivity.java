package com.fastobd.app;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.PorterDuff;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.text.InputType;
import android.text.TextPaint;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStreamWriter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 全屏设置页：左侧分区导航 + 右侧卡片。
 * 分区：连线 / 车辆（含自定义 PID）/ 悬浮栏 / 小组件 / 显示 / 数据与设备 / 关于。
 */
public class SettingsActivity extends Activity {

    private static final String[] SECTIONS = {
            "连接", "车辆", "悬浮", "显示", "权限", "关于"};
    private static final int[] SECTION_ICONS = {
            R.drawable.ic_act_bt, R.drawable.ic_pid_gauge, R.drawable.ic_act_bar,
            R.drawable.ic_act_gear, R.drawable.ic_pid_bolt, R.drawable.ic_stat};

    private static final String[] CONN_TYPES = {Conn.BLE, Conn.SPP, Conn.WIFI, Conn.USB};
    private static final String[] PROTOCOLS = {
            "自动", "ISO 15765-4 CAN (11/500)", "ISO 15765-4 CAN (11/250)",
            "ISO 15765-4 CAN (29/500)", "ISO 15765-4 CAN (29/250)",
            "ISO 9141-2", "ISO 14230-4 KWP"};
    private static final String[] BRANDS = {
            "标准 OBD-II", "通用基本传感器", "自定义（手动输入）"};
    private static final String[] ALIGN_NAMES = {"靠左", "正中", "靠右"};
    private static final String[] ORIENT_NAMES = {"横向", "竖向"};
    private static final String[] PREFIX_NAMES = {"图标", "文字", "不显示"};
    private static final String[] PREFIX_VALUES = {"icon", "text", "none"};

    private static final String ROOT_OK = "root_ok";
    private static final String ROOT_ASKED = "root_asked";

    private LinearLayout navBox;
    private ScrollView navScroll;
    private FrameLayout content;
    private final List<TextView> navItems = new ArrayList<TextView>();
    private boolean wasWide;
    private int section = 0;
    private String statusText = "尚未连接适配器";
    private String rootState = "未检测";

    private LinearLayout fieldsBox;
    private TextView statusView;
    /** select() 重建同分区时要把滚动条放回原处，-1 表示新分区从顶部开始。 */
    private int pendingScrollY = -1;
    /** 换主题要 recreate，滚动位置存在静态字段里跨重建带过去（同进程，安全）。 */
    private static int sRestoreScroll = -1;
    private TextView overlaySwitchView;
    private TextView overlayHintView;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Theme.apply(this);
        getWindow().setStatusBarColor(Theme.bg);
        getWindow().setNavigationBarColor(Theme.bg);
        migratePrefs();
        rootState = Prefs.getBool(this, ROOT_OK, false) ? "已授权" : "未检测";
        setContentView(build());
        ensureBtPermission();

        String pending = Prefs.getString(this, "settings_section", "0");
        try {
            section = Math.max(0, Math.min(SECTIONS.length - 1, Integer.parseInt(pending)));
        } catch (Exception ignored) {
        }
        int want = getIntent() == null ? -1 : getIntent().getIntExtra("section", -1);
        if (want >= 0 && want < SECTIONS.length) section = want;
        // 用掉就清掉，否则切主题 recreate() 时会被这个旧值拉回原来的分区
        if (getIntent() != null) getIntent().removeExtra("section");
        select(section);
    }

    /** 老版本存的是繁体默认值，这里替换成简体，避免下拉框对不上号。 */
    private void migratePrefs() {
        fixPref(Prefs.K_VEH_BRAND, "標準 OBD-II", "标准 OBD-II");
        fixPref(Prefs.K_VEH_MODEL, "通用基本感測器", "通用基本传感器");
        fixPref(Prefs.K_VEH_PROTO, "自動", "自动");
    }

    private void fixPref(String key, String from, String to) {
        String cur = Prefs.getString(this, key, "");
        if (from.equals(cur)) Prefs.putString(this, key, to);
    }

    /** 扫 BLE / 读配对表都要权限，进页面先要一次。 */
    private void ensureBtPermission() {
        if (Build.VERSION.SDK_INT >= 31) {
            if (checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN) != PackageManager.PERMISSION_GRANTED
                    || checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[]{Manifest.permission.BLUETOOTH_SCAN,
                        Manifest.permission.BLUETOOTH_CONNECT}, 77);
            }
        } else if (Build.VERSION.SDK_INT >= 23) {
            if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION}, 77);
            }
        }
    }

    @Override
    protected void onStart() {
        super.onStart();
        // 主界面每次量完网格都通知这里：设置页的字体预览必须跟真实格子同步，
        // 尤其是底部工具栏开关这类只改可视高度、不改方向的操作。
        Prefs.addGridListener(fontPreviewRecheck);
    }

    @Override
    protected void onStop() {
        Prefs.removeGridListener(fontPreviewRecheck);
        super.onStop();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (intent == null) return;
        int want = intent.getIntExtra("section", -1);
        if (want >= 0 && want < SECTIONS.length) select(want);
    }

    /**
     * 本页声明了 configChanges，旋转/分屏时系统不重建 Activity，
     * 所以横屏启动后转到竖屏会一直留着侧栏布局（菜单挤在 198dp 里显示不全）。
     * 这里只在宽窄模式真的切换时重建骨架，并保留当前分区。
     */
    @Override
    public void onConfigurationChanged(android.content.res.Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        boolean wide = newConfig.screenWidthDp >= 600;
        if (wide == wasWide) {
            // 同一宽窄模式下窗口尺寸变了：示意图按新的格子重算（一致模式尤其要重算）
            if (fontPreview != null) fontPreview.refresh();
            refreshFontPreviewLater();
            return;
        }
        navItems.clear();
        setContentView(build());
        select(section);
        refreshFontPreviewLater();
    }

    /** 转屏后主界面在后台要过一两帧才重新量网格，等它量完再刷一次预览。 */
    private final Runnable fontPreviewRecheck = new Runnable() {
        @Override
        public void run() {
            if (fontPreview != null) fontPreview.refresh();
        }
    };

    private void refreshFontPreviewLater() {
        if (content == null) return;
        content.removeCallbacks(fontPreviewRecheck);
        content.postDelayed(fontPreviewRecheck, 300);
        content.postDelayed(fontPreviewRecheck, 800);
    }

    // ---------------- 骨架 ----------------

    private View build() {
        boolean wide = getResources().getConfiguration().screenWidthDp >= 600;
        wasWide = wide;

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(wide ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        root.setBackgroundColor(Theme.bg);

        LinearLayout right = new LinearLayout(this);
        right.setOrientation(LinearLayout.VERTICAL);

        if (wide) {
            root.addView(buildSidebar(), new LinearLayout.LayoutParams(dp(126),
                    ViewGroup.LayoutParams.MATCH_PARENT));
            right.addView(buildTopBar(), new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(52)));
        } else {
            right.addView(buildTopBar(), new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(50)));
            // 窄屏标签栏连同白色背景一起收进左右 18dp，和下面卡片同宽
            LinearLayout.LayoutParams tabLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(46));
            tabLp.leftMargin = dp(18);
            tabLp.rightMargin = dp(18);
            right.addView(buildTabs(), tabLp);
        }

        content = new FrameLayout(this);
        right.addView(content, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        if (wide) {
            root.addView(right, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        } else {
            root.addView(right, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        }
        return root;
    }

    /** 窄屏：顶部标签栏，7 项均分宽度、只留文字，竖屏一屏看全。 */
    private View buildTabs() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setBackground(round(Theme.bgAlt, 12, 0, 0));
        row.setPadding(dp(3), dp(6), dp(3), dp(6));

        for (int i = 0; i < SECTIONS.length; i++) {
            final int idx = i;
            LinearLayout item = new LinearLayout(this);
            item.setOrientation(LinearLayout.HORIZONTAL);
            item.setGravity(Gravity.CENTER);
            item.setPadding(0, dp(8), 0, dp(8));

            // 图标保留在 child 0，select() 里按 ImageView 取；竖屏隐藏省宽度。
            ImageView ic = new ImageView(this);
            ic.setImageResource(SECTION_ICONS[i]);
            ic.setVisibility(View.GONE);
            item.addView(ic, new LinearLayout.LayoutParams(0, 0));

            TextView label = new TextView(this);
            label.setText(SECTIONS[i]);
            label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
            label.setTextColor(Theme.label);
            label.setSingleLine(true);
            label.setEllipsize(TextUtils.TruncateAt.END);
            label.setGravity(Gravity.CENTER);
            item.addView(label, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            item.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    select(idx);
                }
            });
            LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
            row.addView(item, ip);
            navItems.add(label);
        }
        return row;
    }

    private View buildSidebar() {
        LinearLayout side = new LinearLayout(this);
        side.setOrientation(LinearLayout.VERTICAL);
        side.setBackgroundColor(Theme.bgAlt);
        side.setPadding(dp(8), dp(16), dp(8), dp(12));

        TextView t = new TextView(this);
        t.setText("FastOBD");
        t.setTextColor(Theme.text);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        side.addView(t);

        TextView v = new TextView(this);
        v.setText("版本 " + MainActivity.VERSION);
        v.setTextColor(Theme.dim);
        v.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        LinearLayout.LayoutParams vp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        vp.bottomMargin = dp(8);
        side.addView(v, vp);

        navBox = new LinearLayout(this);
        navBox.setOrientation(LinearLayout.VERTICAL);
        for (int i = 0; i < SECTIONS.length; i++) {
            final int idx = i;
            LinearLayout item = new LinearLayout(this);
            item.setOrientation(LinearLayout.HORIZONTAL);
            item.setGravity(Gravity.CENTER_VERTICAL);
            item.setPadding(dp(7), dp(7), dp(5), dp(7));

            ImageView ic = new ImageView(this);
            ic.setImageResource(SECTION_ICONS[i]);
            ic.setColorFilter(Theme.dim);
            item.addView(ic, new LinearLayout.LayoutParams(dp(13), dp(13)));

            TextView label = new TextView(this);
            label.setText(SECTIONS[i]);
            label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
            label.setTextColor(Theme.label);
            label.setSingleLine(true);
            label.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.leftMargin = dp(7);
            item.addView(label, lp);

            item.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v2) {
                    select(idx);
                }
            });
            LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            ip.bottomMargin = dp(2);
            navBox.addView(item, ip);
            item.setTag(label);
            navItems.add(label);
        }
        // 横屏时高度吃紧，导航本身要能滚，否则后面几项会被挤出屏幕
        navScroll = new ScrollView(this);
        navScroll.setVerticalScrollBarEnabled(false);
        navScroll.addView(navBox, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        side.addView(navScroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        return side;
    }

    /** 顶栏只留返回，不放标题、不放「Android 设置」。 */
    private View buildTopBar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(16), 0, dp(16), 0);
        bar.setBackgroundColor(Theme.bg);

        TextView back = new TextView(this);
        back.setText("‹  返回");
        back.setTextColor(Theme.text);
        back.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        back.setGravity(Gravity.CENTER_VERTICAL);
        back.setPadding(dp(6), 0, dp(10), 0);
        back.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });
        bar.addView(back, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(34)));
        return bar;
    }

    private void select(int idx) {
        if (idx < 0 || idx >= SECTIONS.length) return;
        // 同一分区刷新（开关 / 宽度等）必须保留滚动位置，否则一点设置就弹回顶部。
        boolean samePage = idx == section && content != null && content.getChildCount() > 0;
        int keepY = 0;
        if (samePage) {
            View old = content.getChildAt(0);
            if (old instanceof ScrollView) keepY = ((ScrollView) old).getScrollY();
        }
        section = idx;
        Prefs.putString(this, "settings_section", String.valueOf(idx));
        if (!samePage) {
            for (int i = 0; i < navItems.size(); i++) {
                TextView label = navItems.get(i);
                boolean on = i == idx;
                label.setTextColor(on ? Theme.accent : Theme.label);
                View parent = (View) label.getParent();
                parent.setBackground(on ? round(Theme.card, 10, Theme.stroke, 1) : null);
                ImageView ic = parent instanceof LinearLayout
                        ? (ImageView) ((LinearLayout) parent).getChildAt(0) : null;
                if (ic != null) ic.setColorFilter(on ? Theme.accent : Theme.dim);
            }
        }
        pendingScrollY = samePage ? keepY : -1;
        content.removeAllViews();
        View page;
        if (idx == 0) page = pageConn();
        else if (idx == 1) page = pageVehicle();
        else if (idx == 2) page = pageOverlay();
        else if (idx == 3) page = pageDisplay();
        else if (idx == 4) page = pagePerms();
        else page = pageAbout();
        content.addView(page, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        if (!samePage && navScroll != null) {
            final View sel = navBox == null || idx >= navBox.getChildCount()
                    ? null : navBox.getChildAt(idx);
            if (sel != null) {
                navScroll.post(new Runnable() {
                    @Override
                    public void run() {
                        // 只在选中项被挡在视野外时才滚，避免一进来就把「连线」顶出屏幕
                        int top = sel.getTop();
                        int h = sel.getHeight();
                        int vh = navScroll.getHeight();
                        int y = navScroll.getScrollY();
                        // 布局未完成时 vh=0，任何项都会被误判成"在视野外"，
                        // 结果把第一项「连线」滚出屏幕。测量完再判断。
                        if (vh <= 0 || h <= 0) return;
                        if (top < y) {
                            navScroll.smoothScrollTo(0, Math.max(0, top - dp(8)));
                        } else if (top + h > y + vh) {
                            navScroll.smoothScrollTo(0, top + h - vh + dp(8));
                        }
                    }
                });
            }
        }
    }

    // ---------------- 页面：连线 ----------------

    private View pageConn() {
        LinearLayout col = column();
        col.addView(connCard());
        col.addView(protoCard());
        col.addView(adapterCard());
        col.addView(hintCard("支持四种通道",
                "BLE 走 GATT 透传（HM-10 / Nordic UART）；SPP 是经典蓝牙串口（多数 ELM327）；"
                        + "WiFi 填 IP:端口；USB 需 OTG 线 + CDC/CH340/CP2102/FTDI/PL2303 芯片。"));
        return wrap(col);
    }

    /** 通信协议挪到连线页：协议属于"怎么连"，不属于"什么车"。 */
    private View protoCard() {
        LinearLayout card = card("通信协议");
        final TextView proto = pill(Prefs.vehProto(this));
        proto.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                int cur = indexOf(PROTOCOLS, Prefs.vehProto(SettingsActivity.this));
                UiDialog.choose(SettingsActivity.this, "通信协议", PROTOCOLS, cur < 0 ? 0 : cur,
                        new UiDialog.Pick() {
                            @Override
                            public void onPick(int i) {
                                Prefs.putString(SettingsActivity.this, Prefs.K_VEH_PROTO, PROTOCOLS[i]);
                                proto.setText(PROTOCOLS[i]);
                                toast("重连后生效");
                            }
                        });
            }
        });
        card.addView(row("协议", proto));
        card.addView(hintText("一般留「自动」，由适配器按 ISO 15765 / ISO 9141 / KWP 自行协商。"
                + "手动选时：乘用车最常见 11/500，商用车多为 29/500；选错会一直 NODATA，"
                + "连接日志里的「LINK 协议」会显示适配器实际采用的协议号。"));
        return card;
    }

    /** 适配器操作：重新扫描、重新连接、清除已记住设备。 */
    private View adapterCard() {
        LinearLayout card = card("适配器操作");

        card.addView(actionRow("重新扫描设备", "回主界面扫描", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                goMain("scan");
            }
        }));

        card.addView(actionRow("重新连接", Conn.typeName(Prefs.connType(this)),
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        goMain("scan");
                    }
                }));

        String remembered = Prefs.lastName(this).length() > 0 ? Prefs.lastName(this)
                : (Prefs.bleName(this).length() > 0 ? Prefs.bleName(this)
                : (Prefs.wifiHost(this).length() > 0 ? Prefs.wifiHost(this) : "无"));
        card.addView(actionRow("清除已记住设备", remembered, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Prefs.putString(SettingsActivity.this, Prefs.K_LAST_MAC, "");
                Prefs.putString(SettingsActivity.this, Prefs.K_LAST_NAME, "");
                Prefs.putString(SettingsActivity.this, Prefs.K_BLE_MAC, "");
                Prefs.putString(SettingsActivity.this, Prefs.K_BLE_NAME, "");
                Prefs.clearBtHistory(SettingsActivity.this);
                toast("已清除记住的适配器");
                select(section);
            }
        }));
        card.addView(hintText("清除后下次要从头选设备；不会动已经装好的车型参数。"));
        return card;
    }

    private void goMain(String extra) {
        Intent i = new Intent(this, MainActivity.class);
        i.putExtra(extra, true);
        i.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        startActivity(i);
        finish();
    }

    private View connCard() {
        LinearLayout card = card("适配器");
        final String[] type = {Prefs.connType(this)};

        final TextView typeValue = pill(Conn.typeName(type[0]));
        typeValue.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String[] names = new String[CONN_TYPES.length];
                for (int i = 0; i < CONN_TYPES.length; i++) names[i] = Conn.typeName(CONN_TYPES[i]);
                int cur = indexOf(CONN_TYPES, type[0]);
                choose("连接方式", names, cur < 0 ? 0 : cur, new Pick() {
                    @Override
                    public void onPick(int i) {
                        type[0] = CONN_TYPES[i];
                        Prefs.setConnType(SettingsActivity.this, type[0]);
                        typeValue.setText(Conn.typeName(type[0]));
                        rebuildConnFields();
                    }
                });
            }
        });
        card.addView(row("连接方式", typeValue));

        fieldsBox = new LinearLayout(this);
        fieldsBox.setOrientation(LinearLayout.VERTICAL);
        card.addView(fieldsBox);
        rebuildConnFields();

        final boolean auto = Prefs.autoConnect(this);
        card.addView(row("自动连接", switchPill(auto, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                boolean next = !Prefs.autoConnect(SettingsActivity.this);
                Prefs.setAutoConnect(SettingsActivity.this, next);
                toast(next ? "下次打开会自动连上次的设备" : "已关闭自动连接");
                select(section);
            }
        })));

        TextView st = new TextView(this);
        st.setText(statusText);
        st.setTextColor(Theme.dim);
        st.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sp.topMargin = dp(10);
        card.addView(st, sp);
        statusView = st;

        LinearLayout btns = new LinearLayout(this);
        btns.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bp.topMargin = dp(12);

        TextView connect = primaryBtn("连接");
        connect.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                doConnect();
            }
        });
        btns.addView(connect, new LinearLayout.LayoutParams(0, dp(44), 1f));

        TextView off = ghostBtn("断开");
        LinearLayout.LayoutParams op = new LinearLayout.LayoutParams(0, dp(44), 0.55f);
        op.leftMargin = dp(10);
        off.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Intent i = new Intent(SettingsActivity.this, MainActivity.class);
                i.putExtra("disconnect", true);
                i.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
                startActivity(i);
                toast("已断开");
            }
        });
        btns.addView(off, op);
        card.addView(btns, bp);
        return card;
    }

    private void rebuildConnFields() {
        if (fieldsBox == null) return;
        fieldsBox.removeAllViews();
        String t = Prefs.connType(this);
        if (Conn.WIFI.equals(t)) {
            final EditText host = input(Prefs.wifiHost(this), InputType.TYPE_CLASS_TEXT);
            host.setOnFocusChangeListener(new View.OnFocusChangeListener() {
                @Override
                public void onFocusChange(View v, boolean hasFocus) {
                    if (!hasFocus) Prefs.putString(SettingsActivity.this, Prefs.K_WIFI_HOST,
                            host.getText().toString().trim());
                }
            });
            fieldsBox.addView(row("地址", host));

            final EditText port = input(String.valueOf(Prefs.wifiPort(this)),
                    InputType.TYPE_CLASS_NUMBER);
            port.setOnFocusChangeListener(new View.OnFocusChangeListener() {
                @Override
                public void onFocusChange(View v, boolean hasFocus) {
                    if (!hasFocus) {
                        try {
                            Prefs.putInt(SettingsActivity.this, Prefs.K_WIFI_PORT,
                                    Integer.parseInt(port.getText().toString().trim()));
                        } catch (Exception ignored) {
                        }
                    }
                }
            });
            fieldsBox.addView(row("端口", port));
        } else if (Conn.USB.equals(t)) {
            final TextView dev = pill(TextUtils.isEmpty(Prefs.usbName(this))
                    ? "尚未选择" : Prefs.usbName(this));
            dev.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    final List<String[]> list = UsbTransport.list(SettingsActivity.this);
                    if (list.isEmpty()) {
                        toast("没检测到 USB 串口设备");
                        return;
                    }
                    String[] names = new String[list.size()];
                    for (int i = 0; i < list.size(); i++) names[i] = list.get(i)[0] + "  " + list.get(i)[1];
                    choose("USB 设备", names, 0, new Pick() {
                        @Override
                        public void onPick(int i) {
                            Prefs.putString(SettingsActivity.this, Prefs.K_USB_NAME, list.get(i)[0]);
                            dev.setText(list.get(i)[0]);
                        }
                    });
                }
            });
            fieldsBox.addView(row("设备", dev));

            TextView perm = ghostBtn("授权 USB");
            perm.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    android.hardware.usb.UsbManager m = (android.hardware.usb.UsbManager)
                            getSystemService(Context.USB_SERVICE);
                    if (m == null) {
                        toast("本机无 USB 服务");
                        return;
                    }
                    boolean any = false;
                    for (android.hardware.usb.UsbDevice d : m.getDeviceList().values()) {
                        UsbTransport.requestPermission(SettingsActivity.this, d);
                        any = true;
                    }
                    toast(any ? "已弹出授权，请点允许" : "没插设备");
                }
            });
            LinearLayout.LayoutParams pp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(40));
            pp.topMargin = dp(8);
            fieldsBox.addView(perm, pp);
        } else if (Conn.BLE.equals(t)) {
            final TextView dev = pill(TextUtils.isEmpty(Prefs.bleName(this))
                    ? (TextUtils.isEmpty(Prefs.bleMac(this)) ? "尚未选择" : Prefs.bleMac(this))
                    : Prefs.bleName(this));
            dev.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    pickBle(dev);
                }
            });
            fieldsBox.addView(row("设备", dev));

            TextView scan = ghostBtn("搜索适配器");
            scan.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    pickBle(dev);
                }
            });
            LinearLayout.LayoutParams pp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(40));
            pp.topMargin = dp(8);
            fieldsBox.addView(scan, pp);
        } else {
            final TextView dev = pill(TextUtils.isEmpty(Prefs.lastName(this))
                    ? (TextUtils.isEmpty(Prefs.lastMac(this)) ? "尚未选择" : Prefs.lastMac(this))
                    : Prefs.lastName(this));
            dev.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    pickSpp(dev);
                }
            });
            fieldsBox.addView(row("设备", dev));
            fieldsBox.addView(hintText("SPP 需要先在系统蓝牙里配对一次。"));
        }
    }

    private void pickBle(final TextView target) {
        toast("正在扫描 BLE 适配器，约 8 秒…");
        final List<String[]> found = new ArrayList<String[]>();
        BleTransport.scan(this, 8000, new BleTransport.ScanListener() {
            @Override
            public void onFound(String name, String mac, int rssi) {
                boolean dup = false;
                for (String[] f : found) if (f[1].equals(mac)) dup = true;
                if (!dup) found.add(new String[]{name.length() == 0 ? "(未命名)" : name, mac});
            }

            @Override
            public void onDone(final String error) {
                if (error != null) toast(error);
                if (found.isEmpty()) {
                    toast("没搜到设备，确认适配器已上电");
                    return;
                }
                String[] names = new String[found.size()];
                for (int i = 0; i < found.size(); i++) {
                    names[i] = found.get(i)[0] + "  " + found.get(i)[1];
                }
                UiDialog.choose(SettingsActivity.this, "选择 BLE 设备", names, 0,
                        new UiDialog.Pick() {
                            @Override
                            public void onPick(int i) {
                                Prefs.putString(SettingsActivity.this, Prefs.K_BLE_MAC, found.get(i)[1]);
                                Prefs.putString(SettingsActivity.this, Prefs.K_BLE_NAME, found.get(i)[0]);
                                target.setText(found.get(i)[0]);
                            }
                        });
            }
        });
    }

    private void pickSpp(final TextView target) {
        final List<String[]> list = new ArrayList<String[]>();
        try {
            android.bluetooth.BluetoothAdapter a = android.bluetooth.BluetoothAdapter.getDefaultAdapter();
            if (a != null && a.isEnabled()) {
                for (android.bluetooth.BluetoothDevice d : a.getBondedDevices()) {
                    list.add(new String[]{d.getName() == null ? d.getAddress() : d.getName(),
                            d.getAddress()});
                }
            }
        } catch (SecurityException ignored) {
        }
        if (list.isEmpty()) {
            toast("系统蓝牙里还没有配对过的设备");
            return;
        }
        String[] names = new String[list.size()];
        for (int i = 0; i < list.size(); i++) names[i] = list.get(i)[0] + "  " + list.get(i)[1];
        choose("选择蓝牙设备", names, 0, new Pick() {
            @Override
            public void onPick(int i) {
                Prefs.rememberDevice(SettingsActivity.this, list.get(i)[0], list.get(i)[1]);
                Prefs.rememberBtHistory(SettingsActivity.this, list.get(i)[1], list.get(i)[0]);
                target.setText(list.get(i)[0]);
            }
        });
    }

    private void doConnect() {
        if (!Conn.ready(this)) {
            toast("先把适配器地址填好");
            return;
        }
        statusText = "正在连接 " + Conn.describe(this);
        if (statusView != null) statusView.setText(statusText);
        Intent i = new Intent(this, MainActivity.class);
        i.putExtra("connect", true);
        i.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        startActivity(i);
        finish();
    }

    // ---------------- 页面：车辆（含自定义 PID） ----------------

    private View pageVehicle() {
        LinearLayout col = column();
        LinearLayout card = card("车辆");

        final TextView brand = pill(prettyBrand(Prefs.vehBrand(this)));
        brand.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                pickBrand(brand);
            }
        });
        card.addView(row("品牌", brand));

        final TextView model = pill(Prefs.vehModel(this));
        model.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                pickCar(model);
            }
        });
        card.addView(row("车型", model));

        final boolean only = Prefs.getBool(this, Prefs.K_ONLY_SUPPORTED, true);
        card.addView(row("参数范围", switchPill(only, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                boolean next = !Prefs.getBool(SettingsActivity.this, Prefs.K_ONLY_SUPPORTED, true);
                Prefs.putBool(SettingsActivity.this, Prefs.K_ONLY_SUPPORTED, next);
                select(section);
            }
        })));
        card.addView(hintText(only
                ? "当前只显示适配器回报支持的参数"
                : "当前显示全部参数，不支持的会一直显示 --"));

        final boolean ev = Prefs.getBool(this, Prefs.K_EV_PROBE, false);
        card.addView(row("三电探测", switchPill(ev, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                boolean next = !Prefs.getBool(SettingsActivity.this, Prefs.K_EV_PROBE, false);
                Prefs.putBool(SettingsActivity.this, Prefs.K_EV_PROBE, next);
                toast(next ? "重连后开始探测三电参数" : "已关闭三电参数探测");
                select(section);
            }
        })));
        card.addView(hintText(ev
                ? "正在试读电池/电机 DID；纯油车也会应答这些地址，读到的是别的模块数据"
                : "纯电/混动才需要。燃油车自动跳过，连接更快，也不会冒出错误的电池数据"));

        TextView updated = new TextView(this);
        updated.setText("目录已更新 · 数据表 " + PidTable.size() + " 项"
                + (PidTable.userCount() == 0 ? "" : "（含车型库 " + PidTable.userCount() + " 项）"));
        updated.setTextColor(Theme.green);
        updated.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        LinearLayout.LayoutParams up = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        up.topMargin = dp(12);
        card.addView(updated, up);

        TextView save = ghostBtn("保存配置文件");
        save.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                exportProfile();
            }
        });
        LinearLayout.LayoutParams sap = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(44));
        sap.topMargin = dp(12);
        card.addView(save, sap);
        col.addView(card);

        col.addView(ddCard());
        col.addView(pidCard());
        col.addView(canCard());
        return wrap(col);
    }

    /** CAN 数据流入口：只读监听，进页面前先把主界面的采样停掉。 */
    private View canCard() {
        LinearLayout card = card("CAN 数据流（实验）");
        card.addView(hintText("把 OBD 口上正在跑的 CAN 帧按 ID 汇总显示：最新 8 字节、周期、帧数，"
                + "变化的字节会闪一下。只读监听，不会往总线上发任何东西。"));

        TextView warn = hintText("注意：适配器缓冲只有几百字节，总线忙时会丢帧，页面里会如实显示 BUFFER FULL 次数；"
                + "打开期间主界面暂停采样，退出后自动接回。");
        warn.setTextColor(Theme.amber);
        LinearLayout.LayoutParams wp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        wp.topMargin = dp(6);
        card.addView(warn, wp);

        TextView open = primaryBtn("打开监视");
        open.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (Prefs.getBool(SettingsActivity.this, "can_intro_ok", false)) {
                    openCanMonitor();
                    return;
                }
                UiDialog.confirm(SettingsActivity.this, "CAN 数据流（只读）",
                        "这页会独占适配器：进入后主界面的实时数据会暂停，退出时自动接回。\n\n"
                                + "只监听、不发送，对车没有影响。总线负载高时抓不全，"
                                + "页面顶部会显示实际帧率和丢帧次数。",
                        "取消", "开始监听", new Runnable() {
                            @Override
                            public void run() {
                                Prefs.putBool(SettingsActivity.this, "can_intro_ok", true);
                                openCanMonitor();
                            }
                        });
            }
        });
        LinearLayout.LayoutParams op = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(44));
        op.topMargin = dp(12);
        card.addView(open, op);

        TextView where = hintText("录制文件存到手机「下载/FastOBD/」，按开始时间命名，CSV 格式，"
                + "可以直接发给修理厂或厂家。");
        LinearLayout.LayoutParams w2 = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        w2.topMargin = dp(8);
        card.addView(where, w2);
        return card;
    }

    private void openCanMonitor() {
        // 没配适配器也照样进页面：里面会显示「未连接」+ 演示数据，
        // 直接弹一句「没配适配器」把人挡在门外，反而看不到这功能长什么样。
        // 先把主界面的采样停掉，把蓝牙通道让出来；监听页自己还会再确认一次
        MainActivity.yieldBus();
        try {
            startActivity(new android.content.Intent(this, CanMonitorActivity.class));
        } catch (Exception e) {
            toast("打不开监听页：" + e.getMessage());
        }
    }

    // ---------------- 车辆：DriveDeck 车型参数库 ----------------

    private static final String K_DD_CAR = "dd_car";

    private View ddCard() {
        LinearLayout card = card("车型参数库");

        int installed = PidTable.userCount();
        String label = DDLib.installedLabel(this);

        card.addView(hintText(installed == 0
                ? "166 个品牌、1304 个车型配置、12.6 万条参数。选好品牌和车型后可以把"
                + "该车的专用参数挑进主界面。"
                : "当前来自：" + (label.length() == 0 ? "车型库" : label)));

        LinearLayout btns = new LinearLayout(this);
        btns.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(44));
        bp.topMargin = dp(12);

        TextView browse = primaryBtn("浏览 / 挑选参数");
        browse.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                browseCarPids();
            }
        });
        btns.addView(browse, new LinearLayout.LayoutParams(0, dp(44), 1f));

        TextView clear = ghostBtn("清空");
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(0, dp(44), 0.4f);
        cp.leftMargin = dp(10);
        clear.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (PidTable.userCount() == 0) {
                    toast("还没有装车型参数");
                    return;
                }
                DDLib.clear(SettingsActivity.this);
                toast("已清空车型参数");
                select(section);
            }
        });
        btns.addView(clear, cp);
        card.addView(btns, bp);

        // 原来这里是一条带底色的胶囊，太抢眼；装了几项是次要信息，
        // 用一行普通文字放在按钮下方就够，名字也改成「额外选择参数」更准确。
        LinearLayout sum = new LinearLayout(this);
        sum.setOrientation(LinearLayout.HORIZONTAL);
        sum.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sp.topMargin = dp(12);

        TextView name = new TextView(this);
        name.setText("额外选择参数");
        name.setTextColor(Theme.dim);
        name.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        sum.addView(name, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView state = new TextView(this);
        state.setText(installed == 0 ? "未装载" : installed + " 项");
        state.setTextColor(installed == 0 ? Theme.dim : Theme.accent);
        state.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        state.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams stp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        stp.leftMargin = dp(10);
        sum.addView(state, stp);
        card.addView(sum, sp);
        return card;
    }

    /** 车型库里的一行配置名常常很长（含配置清单），弹窗标题只取前半段。 */
    private String carShort(String name) {
        String s = name == null ? "" : name.trim();
        int cut = s.indexOf('[');
        int p = s.indexOf('(');
        if (cut < 0 || (p >= 0 && p < cut)) cut = p;
        if (cut > 4) s = s.substring(0, cut).trim();
        if (s.length() > 24) s = s.substring(0, 24) + "…";
        return s.length() == 0 ? "车型参数" : s;
    }

    /** 品牌下拉：第一项是通用 OBD-II，后面是车型库里的品牌，顶部可按国旗筛国别。 */
    private String prettyBrand(String org) {
        if (org == null || org.length() == 0) return "";
        for (String[] b : DDLib.brands(this)) {
            if (!b[0].equals(org)) continue;
            String head = b[3].length() > 0 ? b[3] : (b[4].length() > 0 ? b[4] : org);
            return b[2].length() == 0 ? head : b[2] + " " + head;
        }
        return org;
    }

    private void pickBrand(final TextView target) {
        final List<String[]> brands = DDLib.brands(this);
        final String[] items = new String[brands.size() + 1];
        final String[] subs = new String[brands.size() + 1];
        final String[] groups = new String[brands.size() + 1];
        items[0] = "标准 OBD-II（通用）";
        subs[0] = "只读 01xx 标准参数，不加载车型库";
        groups[0] = "";
        int cur = 0;
        String now = Prefs.vehBrand(this);
        for (int i = 0; i < brands.size(); i++) {
            // 索引里的原名是「国别+中文+英文」拼在一起的（中国哈弗Haval），
            // 列表里加个空格分隔，英文挪到副标题，长名字就不会挤成一坨；
            // 存下来的仍然是原名，车型查找照旧按原名匹配。
            String cn = brands.get(i)[3];
            String en = brands.get(i)[4];
            String country = brands.get(i)[2];
            String head = cn.length() > 0 ? cn : (en.length() > 0 ? en : brands.get(i)[0]);
            items[i + 1] = country.length() == 0 ? head : country + " " + head;
            subs[i + 1] = brands.get(i)[1] + " 个车型配置"
                    + (en.length() == 0 || en.equals(head) ? "" : " · " + en);
            groups[i + 1] = country;
            if (brands.get(i)[0].equals(now)) cur = i + 1;
        }
        UiDialog.chooseFlags(this, "选择品牌", items, subs, groups, cur, new UiDialog.Pick() {
            @Override
            public void onPick(int i) {
                if (i == 0) {
                    Prefs.putString(SettingsActivity.this, Prefs.K_VEH_BRAND, "标准 OBD-II");
                    Prefs.putString(SettingsActivity.this, Prefs.K_VEH_MODEL, "通用基本传感器");
                    Prefs.putInt(SettingsActivity.this, K_DD_CAR, -1);
                } else {
                    Prefs.putString(SettingsActivity.this, Prefs.K_VEH_BRAND, brands.get(i - 1)[0]);
                    Prefs.putString(SettingsActivity.this, Prefs.K_VEH_MODEL, "未选择车型");
                    Prefs.putInt(SettingsActivity.this, K_DD_CAR, -1);
                }
                select(section);
            }
        });
    }

    /** 车型下拉：读车型库里该品牌下的配置。 */
    private void pickCar(final TextView target) {
        final String brand = Prefs.vehBrand(this);
        final List<DDLib.Car> cars = DDLib.cars(this, brand);
        if (cars.isEmpty()) {
            toast("「" + prettyBrand(brand) + "」还没有车型配置，先用通用参数");
            return;
        }
        String[] items = new String[cars.size()];
        String[] subs = new String[cars.size()];
        int cur = 0;
        String now = Prefs.vehModel(this);
        for (int i = 0; i < cars.size(); i++) {
            items[i] = cars.get(i).name;
            int g = cars.get(i).groups.length;
            // 以前写「N 组参数」，可每个车型就 1 组，看不出多少条；改成可装载条数才有意义
            int n = DDLib.pidCount(this, cars.get(i));
            String cnt = n > 0 ? n + " 项参数" : g + " 组参数";
            subs[i] = (cars.get(i).desc.length() == 0 ? "" : cars.get(i).desc + " · ") + cnt;
            if (cars.get(i).name.equals(now)) cur = i;
        }
        UiDialog.choose(this, prettyBrand(brand) + " · 选择车型", items, subs, cur, cars.size() > 10,
                new UiDialog.Pick() {
                    @Override
                    public void onPick(int i) {
                        Prefs.putString(SettingsActivity.this, Prefs.K_VEH_MODEL, cars.get(i).name);
                        Prefs.putInt(SettingsActivity.this, K_DD_CAR, i);
                        select(section);
                        toast("已选 " + cars.get(i).name);
                    }
                });
    }

    /** 把该车型的参数列出来：先选大类、再选小类，勾选后并入已装载的项。 */
    private void browseCarPids() {
        String brand = Prefs.vehBrand(this);
        int idx = Prefs.getInt(this, K_DD_CAR, -1);
        final List<DDLib.Car> cars = DDLib.cars(this, brand);
        if (idx < 0 || idx >= cars.size()) {
            toast("先在「车辆」里选好品牌和车型");
            return;
        }
        final DDLib.Car car = cars.get(idx);
        final List<Pid> pids = DDLib.pids(this, car);
        if (pids.isEmpty()) {
            toast("这个车型库里没有可解码的参数，可先选「标准 OBD-II（通用）」");
            return;
        }
        pickCarCat(car, pids);
    }

    /** 车型库第一级：5 大类。 */
    private void pickCarCat(final DDLib.Car car, final List<Pid> pids) {
        int n = DataCatalog.CAT_NAMES.length;
        String[] names = new String[n];
        String[] subs = new String[n];
        for (int i = 0; i < n; i++) {
            names[i] = DataCatalog.CAT_NAMES[i];
            int c = DataCatalog.countIn(pids, i, null);
            subs[i] = (c > 0 ? c + " 项" : "本车型无") + " · " + DataCatalog.CAT_DESC[i];
        }
        UiDialog.choose(this, "选择类别", names, subs, 0, false,
                new UiDialog.Pick() {
                    @Override
                    public void onPick(int cat) {
                        pickCarSubcat(car, pids, cat);
                    }
                });
    }

    /** 车型库第二级：该大类下的小类，「上一步」回大类别表。 */
    private void pickCarSubcat(final DDLib.Car car, final List<Pid> pids, final int cat) {
        String[] sc = DataCatalog.subcats(cat);
        final String[] sd = new String[sc.length];
        for (int i = 0; i < sc.length; i++) {
            int c = DataCatalog.itemsIn(pids, cat, i, null).size();
            sd[i] = c > 0 ? c + " 项" : "空";
        }
        UiDialog.choose(this, DataCatalog.CAT_NAMES[cat], sc, sd, 0, false,
                new UiDialog.Pick() {
                    @Override
                    public void onPick(int sub) {
                        pickCarSub(car, pids, cat, sub);
                    }
                }, new Runnable() {
            @Override
            public void run() {
                pickCarCat(car, pids);
            }
        });
    }

    /** 某小类下的参数多选：保存时并入已装载的项，不会冲掉别的类。 */
    private void pickCarSub(final DDLib.Car car, final List<Pid> pids, int cat, int sub) {
        final List<Pid> list = DataCatalog.itemsIn(pids, cat, sub, null);
        if (list.isEmpty()) {
            toast("这一小类在本车型里没有参数");
            return;
        }
        List<String> installedKeys = new ArrayList<String>();
        for (Pid p : PidTable.userList()) installedKeys.add(p.key);
        String[] items = new String[list.size()];
        String[] subs = new String[list.size()];
        boolean[] checked = new boolean[list.size()];
        final Set<String> inSub = new HashSet<String>();
        for (int i = 0; i < list.size(); i++) {
            Pid p = list.get(i);
            inSub.add(p.key);
            items[i] = p.label;
            String head = p.cmd == null ? "" : p.cmd;
            if (p.canHeader != null && p.canHeader.length() > 0) head = head + " @" + p.canHeader;
            subs[i] = p.unit.length() == 0 ? head : head + " · " + p.unit;
            checked[i] = installedKeys.contains(p.key);
        }
        UiDialog.multi(this, DataCatalog.subcats(cat)[sub],
                carShort(car.name) + " · " + list.size() + " 项可选 · 已装载 "
                        + PidTable.userCount() + " 项", items, subs, checked,
                new UiDialog.Multi() {
                    @Override
                    public void onSave(boolean[] picked) {
                        List<Pid> next = new ArrayList<Pid>();
                        for (Pid p : PidTable.userList()) {
                            if (!inSub.contains(p.key)) next.add(p);
                        }
                        for (int i = 0; i < list.size(); i++) {
                            if (picked[i]) next.add(list.get(i));
                        }
                        if (next.isEmpty()) {
                            DDLib.clear(SettingsActivity.this);
                            toast("未选任何参数，已清空");
                        } else {
                            DDLib.install(SettingsActivity.this, next, car.name);
                            toast("已装载 " + next.size() + " 项，回主界面查看");
                        }
                        select(section);
                    }
                }, new Runnable() {
            @Override
            public void run() {
                pickCarSubcat(car, pids, cat);
            }
        });
    }

    /** 自定义 PID：参数表说明 + 手动添加 + 导入导出。 */
    private View pidCard() {
        LinearLayout card = card("自定义 PID");
        card.addView(hintText("参数表共 " + PidTable.size() + " 项，支持哪些 PID 由适配器回报的"
                + " 0100/0120/0140/0160 位图自动决定；不支持的项会被隐藏或显示 --。"));

        TextView add = primaryBtn("添加 PID");
        add.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                addCustomPid();
            }
        });
        LinearLayout.LayoutParams ap = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(44));
        ap.topMargin = dp(12);
        card.addView(add, ap);

        LinearLayout btns = new LinearLayout(this);
        btns.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(44));
        bp.topMargin = dp(10);

        TextView exp = ghostBtn("导出配置");
        exp.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                exportProfile();
            }
        });
        btns.addView(exp, new LinearLayout.LayoutParams(0, dp(44), 1f));

        TextView imp = ghostBtn("查看已导出");
        LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(0, dp(44), 1f);
        ip.leftMargin = dp(10);
        imp.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                File dir = getExternalFilesDir(null);
                File f = new File(dir == null ? getFilesDir() : dir, "vehicle_profile.json");
                toast(f.exists() ? "配置文件：" + f.getAbsolutePath() : "还没导出过配置文件");
            }
        });
        btns.addView(imp, ip);
        card.addView(btns, bp);

        TextView reset = ghostBtn("重置卡片排序");
        reset.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Prefs.putString(SettingsActivity.this, Prefs.K_ORDER, "");
                Prefs.clearHidden(SettingsActivity.this);
                toast("卡片顺序已重置，回主界面生效");
            }
        });
        LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(40));
        rp.topMargin = dp(8);
        card.addView(reset, rp);
        return card;
    }

    /**
     * 手动加一条参数：命令 + 线性解析，与车型库的项结构一致，能直接进轮询和主界面。
     * 用来补车型库里没有、但自己知道 DID 的项（变速箱油温、电瓶电流之类）。
     */
    private void addCustomPid() {
        UiDialog.formWithIcon(this, "添加 PID",
                "命令填 010C、2212F1 这类；数值按 原始值 × 系数 ÷ 除数 + 偏移 计算",
                new String[]{"名称", "命令", "字节数", "系数", "除数", "偏移", "单位"},
                new String[]{"变速箱油温", "010C / 2212F1", "1~4",
                        "默认 1", "默认 0（不除）", "可为负", "°C / V / rpm"},
                new String[]{"", "", "2", "1", "0", "0", ""},
                DDLib.ICON_RES, DDLib.ICON_NAMES, R.drawable.ic_pid_engine,
                new UiDialog.FormIcon() {
                    @Override
                    public void onOk(String[] v, int icon) {
                        String name = v[0] == null ? "" : v[0].trim();
                        String cmd = v[1] == null ? "" : v[1].trim().toUpperCase()
                                .replace(" ", "");
                        if (name.length() == 0) {
                            toast("请填名称");
                            return;
                        }
                        if (cmd.length() < 2 || cmd.length() > 6 || (cmd.length() & 1) != 0
                                || !cmd.matches("[0-9A-F]+")) {
                            toast("命令要 2~6 位十六进制，如 010C、2212F1");
                            return;
                        }
                        int bytes;
                        float mul, div, ofs;
                        try {
                            bytes = Integer.parseInt(v[2].trim());
                            mul = Float.parseFloat(v[3].trim());
                            div = Float.parseFloat(v[4].trim());
                            ofs = Float.parseFloat(v[5].trim());
                        } catch (Exception e) {
                            toast("字节数 / 系数 / 除数 / 偏移要填数字");
                            return;
                        }
                        if (bytes < 1 || bytes > 4) {
                            toast("字节数只能 1~4");
                            return;
                        }
                        if (mul == 0f && div == 0f) {
                            toast("系数和除数不能同时为 0");
                            return;
                        }
                        String unit = v[6] == null ? "" : v[6].trim();

                        Pid p = Pid.fromDd(cmd, "", bytes, mul, div, ofs, 0, 0,
                                name, unit, PidTable.G_USER, icon);
                        for (Pid q : PidTable.userList()) {
                            if (q.key.equals(p.key)) {
                                // 同一条命令已经装过：换个 key，两条并存互不覆盖
                                p = Pid.fromDd(cmd, "", bytes, mul, div, ofs, 0, 0,
                                        name, unit, PidTable.G_USER,
                                        icon, p.key + "#add" + System.nanoTime());
                            }
                        }
                        List<Pid> cur = new ArrayList<Pid>();
                        for (Pid q : PidTable.userList()) cur.add(q);
                        cur.add(p);
                        String label = DDLib.installedLabel(SettingsActivity.this);
                        DDLib.install(SettingsActivity.this, cur,
                                label.length() == 0 ? "手动添加" : label);
                        toast("已添加「" + name + "」，回主界面查看");
                        select(section);
                    }
                });
    }

    /** 把当前车型 + PID 表导出成 JSON，放到应用外部目录，方便拷出来。 */
    private void exportProfile() {        try {
            File dir = getExternalFilesDir(null);
            if (dir == null) dir = getFilesDir();
            File f = new File(dir, "vehicle_profile.json");
            StringBuilder sb = new StringBuilder();
            sb.append("{\n  \"version\": \"").append(MainActivity.VERSION).append("\",\n");
            sb.append("  \"brand\": \"").append(Prefs.vehBrand(this)).append("\",\n");
            sb.append("  \"model\": \"").append(Prefs.vehModel(this)).append("\",\n");
            sb.append("  \"protocol\": \"").append(Prefs.vehProto(this)).append("\",\n");
            sb.append("  \"conn\": \"").append(Conn.typeName(Prefs.connType(this))).append("\",\n");
            sb.append("  \"pids\": ").append(PidTable.size()).append("\n}\n");
            FileOutputStream fo = new FileOutputStream(f);
            OutputStreamWriter w = new OutputStreamWriter(fo, "UTF-8");
            w.write(sb.toString());
            w.close();
            toast("已存到 " + f.getAbsolutePath());
        } catch (Exception e) {
            toast("导出失败: " + e.getMessage());
        }
    }

    // ---------------- 页面：悬浮栏 ----------------

    private View pageOverlay() {
        LinearLayout col = column();

        LinearLayout card = card("悬浮栏");
        final boolean running = OverlayService.RUNNING;
        TextView sw = switchPill(running, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                toggleOverlay();
            }
        });
        overlaySwitchView = sw;
        card.addView(row("开关", sw));
        overlayHintView = hintText(running
                ? "悬浮栏正在桌面上显示，按住就能拖到屏幕任何位置"
                : "打开后回到桌面就能看到，按住拖动可换位置");
        card.addView(overlayHintView);

        // 锁定：钉住位置，并且完全不吃触摸，点在它上面会直接落到下面的应用
        final boolean lockNow = Prefs.getBool(this, Prefs.K_OVERLAY_LOCK, false);
        final TextView lock = pill(lockNow ? "已锁定" : "可拖动");
        lock.setTextColor(lockNow ? Theme.amber : Theme.accent);
        lock.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                boolean next = !Prefs.getBool(SettingsActivity.this, Prefs.K_OVERLAY_LOCK, false);
                Prefs.putBool(SettingsActivity.this, Prefs.K_OVERLAY_LOCK, next);
                OverlayService.reloadTouch();
                select(section);
                toast(next ? "已锁定：不能再拖，点击也会穿透到下面的应用"
                        : "已解锁：随时可以拖");
            }
        });
        card.addView(row("拖动 / 锁定", lock));
        card.addView(hintText("锁定后位置固定，而且完全穿透——在它上面划屏幕、点按钮都不受影响。"));


        final List<String> okeys = Prefs.overlayKeys(this);
        TextView content = pill(okeys.size() + " 项");
        content.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                pickKeys("悬浮栏显示内容（不限项数）", Prefs.overlayKeys(SettingsActivity.this),
                        new KeySaver() {
                            @Override
                            public void save(List<String> keys) {
                                Prefs.saveOverlayKeys(SettingsActivity.this, keys);
                                OverlayService.reloadConfig();
                                select(section);
                            }
                        });
            }
        });
        card.addView(row("显示内容", content));

        final TextView prefix = pill(PREFIX_NAMES[prefixIndex()]);
        prefix.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                choose("每项前缀", PREFIX_NAMES, prefixIndex(), new Pick() {
                    @Override
                    public void onPick(int i) {
                        Prefs.putString(SettingsActivity.this, Prefs.K_OVERLAY_MODE, PREFIX_VALUES[i]);
                        OverlayService.reloadConfig();
                        prefix.setText(PREFIX_NAMES[i]);
                    }
                });
            }
        });
        card.addView(row("每项前缀", prefix));

        // 时间：显示时在连接状态圆点后加 HH:mm:ss；竖向时和时间同占一行。
        // 用户要求放在「悬浮栏」卡片、紧跟每项前缀，不再埋在「字号与排版」里。
        final boolean showTime = Prefs.overlayShowTime(this);
        card.addView(row("显示时间", switchPill(showTime, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Prefs.setOverlayShowTime(SettingsActivity.this,
                        !Prefs.overlayShowTime(SettingsActivity.this));
                OverlayService.reloadConfig();
                select(section);
            }
        })));
        card.addView(hintText("显示后在连接状态后面加上当前时间（到秒）。横向跟在数据同一行，竖向时连接状态和时间独占一行。"));

        final boolean overSb = Prefs.overlayOverStatusBar(this);
        final boolean takeSb = Prefs.overlayTakeoverStatusBar(this);
        card.addView(row("贴紧状态栏", switchPill(overSb, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (Prefs.overlayTakeoverStatusBar(SettingsActivity.this)) {
                    toast("先关掉下面的「占用状态栏」再调这个");
                    return;
                }
                boolean next = !Prefs.overlayOverStatusBar(SettingsActivity.this);
                Prefs.setOverlayOverStatusBar(SettingsActivity.this, next);
                OverlayService.refreshTopLimit();
                select(section);
            }
        })));

        final boolean rootOk = rootState.startsWith("已");
        card.addView(row("占用状态栏", switchPill(takeSb, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (!Prefs.overlayTakeoverStatusBar(SettingsActivity.this) && !rootOk) {
                    toast("这个模式要 Root：正在申请授权，允许后再点一次");
                    checkRoot();
                    return;
                }
                boolean next = !Prefs.overlayTakeoverStatusBar(SettingsActivity.this);
                Prefs.setOverlayTakeoverStatusBar(SettingsActivity.this, next);
                OverlayService.reloadTakeover();
                toast(next ? "系统状态栏的时钟/图标已关闭" : "系统状态栏已恢复");
                select(section);
            }
        })));
        card.addView(hintText(rootOk ? "已取得 Root，可以把悬浮栏挪到最上一行"
                : "需要 Root 权限：" + rootState));
        col.addView(card);

        LinearLayout look = card("字号与排版");

        // 排列方向：横向一行排完 / 竖向每行只显示一个数据
        final int orient = Prefs.overlayOrient(this);
        look.addView(row("排列方向", segRow(ORIENT_NAMES, orient, new Pick() {
            @Override
            public void onPick(int i) {
                Prefs.setOverlayOrient(SettingsActivity.this, i);
                OverlayService.reloadConfig();
            }
        })));

        look.addView(sliderBox("字号", 70, 200, Prefs.overlayScalePercent(this), "%",
                new SlideCb() {
                    @Override
                    public void onChange(int v) {
                        Prefs.setOverlayScalePercent(SettingsActivity.this, v);
                        OverlayService.reloadConfig();
                    }

                    @Override
                    public void onStop(int v) {
                        OverlayService.reloadConfig();
                    }
                }));

        // 宽度：整屏 / 比例 两个按钮 + 一根滑块。整屏时滑块仍在但变灰，
        // 比例模式 0~100：0 = 按最宽数据自适应（竖向最紧凑），100 = 整屏宽。
        final boolean full = Prefs.overlayFullWidth(this);
        widthHint = hintText(full
                ? "整屏时控制数据靠哪边排，靠左能避开右侧的时间 / WiFi / 电量图标"
                : "0% 时按最宽的数据自动收紧，竖向显示最紧凑");
        final int widthMode = full ? 0 : 1;
        final TextView[] widthBtns = new TextView[2];
        LinearLayout widthSeg = new LinearLayout(this);
        widthSeg.setOrientation(LinearLayout.HORIZONTAL);
        String[] widthNames = {"整屏", "比例"};
        for (int i = 0; i < 2; i++) {
            final int mode = i;
            TextView b = ghostBtn(widthNames[i]);
            final boolean on = i == widthMode;
            b.setTextColor(on ? 0xFF04211D : Theme.dim);
            b.setBackground(round(on ? Theme.accent : Theme.btnBg, 16,
                    on ? 0 : Theme.stroke, on ? 0 : 1));
            b.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    Prefs.setOverlayFullWidth(SettingsActivity.this, mode == 0);
                    for (int j = 0; j < 2; j++) {
                        boolean sel = j == mode;
                        widthBtns[j].setTextColor(sel ? 0xFF04211D : Theme.dim);
                        widthBtns[j].setBackground(round(sel ? Theme.accent : Theme.btnBg, 16,
                                sel ? 0 : Theme.stroke, sel ? 0 : 1));
                    }
                    widthHint.setText(mode == 0
                            ? "整屏时控制数据靠哪边排，靠左能避开右侧的时间 / WiFi / 电量图标"
                            : "0% 时按最宽的数据自动收紧，竖向显示最紧凑");
                    refreshWidthBar();
                    OverlayService.reloadLayout();
                }
            });
            widthBtns[i] = b;
            LinearLayout.LayoutParams wbp = new LinearLayout.LayoutParams(0, dp(32), 1f);
            if (i == 0) wbp.rightMargin = dp(6);
            widthSeg.addView(b, wbp);
        }
        look.addView(row("宽度", widthSeg));

        final LinearLayout widthBox = settingsBox();
        TextView widthHead = settingsHead(widthBox, "宽度比例",
                Prefs.overlayWidthPercent(this) + "%");
        widthBar = new SeekBar(this);
        widthBar.setMax(100);
        widthBar.setProgress(Prefs.overlayWidthPercent(this));
        widthBar.setProgressTintList(android.content.res.ColorStateList.valueOf(Theme.accent));
        widthBar.setThumbTintList(android.content.res.ColorStateList.valueOf(Theme.accent));
        widthBar.setProgressBackgroundTintList(android.content.res.ColorStateList.valueOf(
                (Theme.text & 0x00FFFFFF) | 0x57000000));
        GradientDrawable wThumb = new GradientDrawable();
        wThumb.setShape(GradientDrawable.OVAL);
        wThumb.setColor(Theme.accent);
        wThumb.setSize(dp(14), dp(14));
        widthBar.setThumb(wThumb);
        widthBar.setPadding(dp(7), 0, dp(7), 0);
        widthBar.setMinimumHeight(dp(34));
        widthBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                widthHead.setText(progress + "%");
                if (!fromUser) return;
                Prefs.setOverlayWidthPercent(SettingsActivity.this, progress);
                OverlayService.reloadLayout();
            }

            @Override
            public void onStartTrackingTouch(SeekBar bar) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar bar) {
                OverlayService.reloadLayout();
            }
        });
        widthBox.addView(widthBar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(34)));
        look.addView(widthBox, withTopMargin(dp(9)));
        refreshWidthBar();

        final int align = Prefs.overlayAlign(this);
        look.addView(segRow(ALIGN_NAMES, align, new Pick() {
            @Override
            public void onPick(int i) {
                Prefs.setOverlayAlign(SettingsActivity.this, i);
                OverlayService.reloadLayout();
            }
        }), withTopMargin(dp(9)));
        look.addView(widthHint);
        col.addView(look);

        LinearLayout bg = card("背景与颜色");
        bg.addView(sliderBox("背景透明度", 0, 100, Prefs.overlayBgTransparency(this), "%",
                new SlideCb() {
                    @Override
                    public void onChange(int v) {
                        Prefs.setOverlayBgTransparency(SettingsActivity.this, v);
                        OverlayService.reloadConfig();
                    }

                    @Override
                    public void onStop(int v) {
                        OverlayService.reloadConfig();
                    }
                }));
        bg.addView(overlayColorCard());
        col.addView(bg);
        return wrap(col);
    }

    private int prefixIndex() {
        String m = Prefs.overlayMode(this);
        for (int i = 0; i < PREFIX_VALUES.length; i++) if (PREFIX_VALUES[i].equals(m)) return i;
        return 0;
    }

    private void toggleOverlay() {
        if (OverlayService.RUNNING) {
            Prefs.setOverlayOn(this, false);
            stopService(new Intent(this, OverlayService.class));
            toast("悬浮栏已关闭");
            setOverlayPills(false);
            return;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
            toast("请先授予「显示在其他应用上层」权限");
            try {
                startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:" + getPackageName())));
            } catch (Exception ignored) {
            }
            return;
        }
        try {
            Intent intent = new Intent(this, OverlayService.class);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(intent);
            } else {
                startService(intent);
            }
        } catch (Exception e) {
            toast("悬浮栏启动失败: " + e.getMessage());
            return;
        }
        Prefs.setOverlayOn(this, true);
        toast("悬浮栏已开启");
        setOverlayPills(true);
    }

    /** 开关状态原位更新；以前这里延迟重建三次，页面会连续跳回顶部。 */
    private void setOverlayPills(boolean on) {
        if (overlaySwitchView != null) {
            overlaySwitchView.setText(on ? "开" : "关");
            overlaySwitchView.setTextColor(on ? Theme.accent : Theme.dim);
        }
        if (overlayHintView != null) {
            overlayHintView.setText(on
                    ? "悬浮栏正在桌面上显示，可在主界面内拖动位置"
                    : "打开后回到桌面就能看到，长按拖动可换位置");
        }
    }

    /** 悬浮颜色四槽位：数值 / 单位 / 前缀 / 时间。 */
    private static final String[] OV_COLOR_TITLES = {"数值颜色", "单位颜色", "前缀颜色", "时间颜色"};

    /**
     * 悬浮栏颜色：三个按钮选槽位 + 下面一行色板。
     *
     * <p>以前是三块「9 色横滚条 + 自定义」，竖屏要滚三次才改完三种颜色；
     * 现在跟主界面颜色一样，按钮选谁、色板改谁，只占一行。
     */
    private View overlayColorCard() {
        final int[] sel = {0};
        final View[] chips = new View[OV_COLOR_TITLES.length];
        final TextView[] chipLabels = new TextView[OV_COLOR_TITLES.length];
        final View[] chipDots = new View[OV_COLOR_TITLES.length];
        final FlowLayout swatches = new FlowLayout(this);
        swatches.setGap(dp(8), dp(8));
        final TextView now = new TextView(this);
        now.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
        now.setTextColor(Theme.dim);
        final Runnable[] paint = new Runnable[1];

        paint[0] = new Runnable() {
            @Override
            public void run() {
                final int kind = sel[0];
                for (int i = 0; i < OV_COLOR_TITLES.length; i++) {
                    boolean on = i == sel[0];
                    int custom = Prefs.uiColor(SettingsActivity.this, customKey(i));
                    int idx = overlayColorIndex(i);
                    int c = custom != 0 ? custom
                            : (idx > 0 ? Theme.OVERLAY_COLOR_VALUES[idx - 1] : Theme.dim);
                    chipDots[i].setBackground(dotDrawable(c, on));
                    chipLabels[i].setTextColor(on ? Theme.accent : Theme.text);
                    chipLabels[i].setTypeface(on ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
                    GradientDrawable g = new GradientDrawable();
                    g.setCornerRadius(dp(9));
                    g.setColor(on ? ((Theme.accent & 0x00FFFFFF) | 0x24000000) : Theme.btnBg);
                    g.setStroke(dp(on ? 2 : 1), on ? Theme.accent : Theme.stroke);
                    chips[i].setBackground(g);
                }
                now.setText("「" + OV_COLOR_TITLES[kind] + "」现在用：" + colorLabel(kind));
                swatches.removeAllViews();
                boolean custom = Prefs.uiColor(SettingsActivity.this, customKey(kind)) != 0;
                int cur = overlayColorIndex(kind);
                for (int i = 0; i < Theme.OVERLAY_COLOR_VALUES.length; i++) {
                    final int color = Theme.OVERLAY_COLOR_VALUES[i];
                    final int idx = i + 1;
                    View dot = new View(SettingsActivity.this);
                    dot.setBackground(dotDrawable(color, !custom && cur == idx));
                    dotRowSize(dot, dp(24), dp(24));
                    dot.setOnClickListener(new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            applyColorChoice(kind, idx);
                            paint[0].run();
                        }
                    });
                    swatches.addView(dot);
                }
            }
        };

        FlowLayout chipRow = new FlowLayout(this);
        chipRow.setGap(dp(7), dp(7));
        for (int i = 0; i < OV_COLOR_TITLES.length; i++) {
            final int idx = i;
            LinearLayout chip = new LinearLayout(this);
            chip.setOrientation(LinearLayout.HORIZONTAL);
            chip.setGravity(Gravity.CENTER_VERTICAL);
            chip.setPadding(dp(10), dp(7), dp(12), dp(7));
            View dot = new View(this);
            chip.addView(dot, new LinearLayout.LayoutParams(dp(11), dp(11)));
            TextView label = new TextView(this);
            label.setText(OV_COLOR_TITLES[i]);
            label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.leftMargin = dp(6);
            chip.addView(label, lp);
            chips[i] = chip;
            chipDots[i] = dot;
            chipLabels[i] = label;
            chip.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    sel[0] = idx;
                    paint[0].run();
                }
            });
            chipRow.addView(chip);
        }
        LinearLayout.LayoutParams crp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        crp.topMargin = dp(9);
        crp.bottomMargin = dp(2);

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.addView(chipRow, crp);
        box.addView(now, withTopMargin(dp(6)));

        LinearLayout swRow = new LinearLayout(this);
        swRow.setOrientation(LinearLayout.HORIZONTAL);
        swRow.setGravity(Gravity.CENTER_VERTICAL);
        swRow.addView(swatches, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView follow = ghostBtn("跟随主题");
        follow.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
        follow.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                applyColorChoice(sel[0], 0);
                paint[0].run();
            }
        });
        swRow.addView(follow, new LinearLayout.LayoutParams(dp(64), dp(26)));
        TextView custom = ghostBtn("自定义");
        custom.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
        custom.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                final int kind = sel[0];
                int c = Prefs.uiColor(SettingsActivity.this, customKey(kind));
                if (c == 0) {
                    int i = overlayColorIndex(kind);
                    c = i > 0 ? Theme.OVERLAY_COLOR_VALUES[i - 1] : Theme.accent;
                }
                UiDialog.colorPick(SettingsActivity.this, OV_COLOR_TITLES[kind], c, true,
                        new UiDialog.ColorPick() {
                            @Override
                            public void onPick(int argb) {
                                Prefs.setUiColor(SettingsActivity.this, customKey(kind), argb);
                                if (argb == 0) applyColorChoice(kind, kind == 2 ? 1 : 0);
                                else OverlayService.reloadConfig();
                                paint[0].run();
                            }
                        });
            }
        });
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(dp(64), dp(26));
        clp.leftMargin = dp(8);
        swRow.addView(custom, clp);
        box.addView(swRow, withTopMargin(dp(8)));

        paint[0].run();
        return box;
    }

    /** 给色点一个固定尺寸（View 没有 TextView 那种默认尺寸）。 */
    private void dotRowSize(View v, int w, int h) {
        v.setLayoutParams(new ViewGroup.LayoutParams(w, h));
    }

    /** 9 色圆点 + 「自定义」，kind = 0 数值 / 1 单位 / 2 前缀。 */
    private View colorBox(final int kind) {
        final boolean unit = kind == 1;
        final boolean prefix = kind == 2;
        final int cur = overlayColorIndex(kind);

        LinearLayout box = settingsBox();
        TextView value = settingsHead(box, prefix ? "前缀颜色" : (unit ? "单位颜色" : "数值颜色"),
                colorLabel(kind));
        final TextView valueView = value;

        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        final List<View> dots = new ArrayList<View>();
        for (int i = 1; i <= Theme.OVERLAY_COLOR_VALUES.length; i++) {
            final int idx = i;
            View dot = new View(this);
            dot.setBackground(dotDrawable(Theme.OVERLAY_COLOR_VALUES[i - 1], cur == i));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(26), dp(26));
            lp.rightMargin = dp(8);
            row.addView(dot, lp);
            dots.add(dot);
            dot.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    applyColorChoice(kind, idx);
                    updateColorBox(kind, dots, valueView);
                }
            });
        }
        // 预设色之外还能自己调：点开取色器选任意颜色，选「跟随主题」就退回主题色
        TextView custom = ghostBtn("自定义");
        custom.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                int now = Prefs.uiColor(SettingsActivity.this, customKey(kind));
                if (now == 0) {
                    int idx = overlayColorIndex(kind);
                    now = idx > 0 ? Theme.OVERLAY_COLOR_VALUES[idx - 1] : Theme.accent;
                }
                UiDialog.colorPick(SettingsActivity.this,
                        prefix ? "前缀颜色" : (unit ? "单位颜色" : "数值颜色"), now, true,
                        new UiDialog.ColorPick() {
                            @Override
                            public void onPick(int argb) {
                                Prefs.setUiColor(SettingsActivity.this, customKey(kind), argb);
                                if (argb == 0) applyColorChoice(kind, prefix ? 1 : 0);
                                else OverlayService.reloadConfig();
                                updateColorBox(kind, dots, valueView);
                            }
                        });
            }
        });
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(dp(70), dp(28));
        rlp.leftMargin = dp(4);
        row.addView(custom, rlp);
        hs.addView(row);
        box.addView(hs, withTopMargin(dp(9)));
        return box;
    }

    private String customKey(int kind) {
        if (kind == 2) return Prefs.K_OV_PREFIX_CUSTOM;
        if (kind == 1) return Prefs.K_OV_UNIT_CUSTOM;
        if (kind == 3) return Prefs.K_OV_TIME_CUSTOM;
        return Prefs.K_OV_TEXT_CUSTOM;
    }

    /** 标题右侧那行字：自定义色优先，其次预设名，都没有才算跟随主题。 */
    private String colorLabel(int kind) {
        int custom = Prefs.uiColor(this, customKey(kind));
        if (custom != 0) return hexOf(custom);
        int idx = overlayColorIndex(kind);
        return idx == 0 ? "跟随主题" : Theme.OVERLAY_COLOR_NAMES[idx - 1];
    }

    private int overlayColorIndex(int kind) {
        if (kind == 2) return Prefs.overlayPrefixColorIndex(this);
        if (kind == 1) return Prefs.overlayUnitColorIndex(this);
        if (kind == 3) return Prefs.overlayTimeColorIndex(this);
        return Prefs.overlayTextColorIndex(this);
    }

    /** 色点只更新自己的选中圈和标题，不重建整页，避免滚动位置乱跳。 */
    private void updateColorBox(int kind, List<View> dots, TextView value) {
        int now = overlayColorIndex(kind);
        boolean custom = Prefs.uiColor(this, customKey(kind)) != 0;
        for (int i = 0; i < dots.size(); i++) {
            dots.get(i).setBackground(dotDrawable(Theme.OVERLAY_COLOR_VALUES[i],
                    !custom && now == i + 1));
        }
        value.setText(colorLabel(kind));
    }

    private void applyColorChoice(int kind, int idx) {
        if (kind == 2) {
            Prefs.setOverlayPrefixColorIndex(this, idx);
        } else if (kind == 1) {
            Prefs.setOverlayUnitColorIndex(this, idx);
        } else if (kind == 3) {
            Prefs.setOverlayTimeColorIndex(this, idx);
        } else {
            Prefs.setOverlayTextColorIndex(this, idx);
        }
        Prefs.setUiColor(this, customKey(kind), 0);   // 选了预设就清掉自定义色
        OverlayService.reloadConfig();
    }

    private GradientDrawable dotDrawable(int color, boolean selected) {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.OVAL);
        d.setColor(color);
        if (selected) {
            d.setStroke(dp(2), Theme.accent);
        } else {
            d.setStroke(dp(1), Theme.dark ? 0x55FFFFFF : 0x33000000);
        }
        return d;
    }

    // ---------------- 颜色行（预设色 + 自定义） ----------------

    private String hexOf(int c) {
        return String.format("#%06X", 0xFFFFFF & c);
    }

    /** 颜色改了要通知三处：设置页自己、主界面（回前台时按签名重建）、悬浮栏 / 小组件。 */
    private void applyColorsEverywhere() {
        Theme.apply(this);
        OverlayService.reloadConfig();
    }

    /**
     * 主题色：第一行选「浅系 / 深系」，第二行就是当前这套的色板。
     *
     * <p>以前两套各占三行（标题 + 色点 + 自定义），「外观」被撑得很长；
     * 现在一套主题只有两行，切换和改色都在这两行里完成。
     */
    private View themeAccentBox() {
        final boolean light = Prefs.getBool(this, Prefs.K_LIGHT, false);
        final String key = light ? Prefs.K_THEME_DAY : Prefs.K_THEME_NIGHT;
        final int cur = Prefs.uiColor(this, key);

        LinearLayout box = settingsBox();

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);

        TextView day = autoChip("浅系主题色", light);
        day.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        day.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                switchThemeMode(false);
            }
        });
        TextView night = autoChip("深系主题色", !light);
        night.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        night.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                switchThemeMode(true);
            }
        });
        head.addView(day, new LinearLayout.LayoutParams(0, dp(30), 1f));
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(0, dp(30), 1f);
        nlp.leftMargin = dp(8);
        head.addView(night, nlp);

        // 主题色右边不再显示色值文本——「默认」改成真正的按钮，放到第二行
        // 「自定义」左侧，一眼能看到也能点。
        box.addView(head);

        final List<View> dots = new ArrayList<View>();
        LinearLayout colorRow = new LinearLayout(this);
        colorRow.setOrientation(LinearLayout.HORIZONTAL);
        colorRow.setGravity(Gravity.CENTER_VERTICAL);
        FlowLayout row = new FlowLayout(this);
        row.setGap(dp(8), dp(8));
        for (int i = 0; i < Theme.OVERLAY_COLOR_VALUES.length; i++) {
            final int color = Theme.OVERLAY_COLOR_VALUES[i];
            View dot = new View(this);
            dot.setBackground(dotDrawable(color,
                    cur != 0 && (cur | 0xFF000000) == (color | 0xFF000000)));
            row.addView(dot, new ViewGroup.LayoutParams(dp(24), dp(24)));
            dots.add(dot);
            dot.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    saveThemeColor(key, !light, color);
                }
            });
        }

        TextView custom = ghostBtn("自定义");
        custom.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                UiDialog.colorPick(SettingsActivity.this, "主题色",
                        Prefs.uiColor(SettingsActivity.this, key) == 0
                                ? defaultColorFor(key) : Prefs.uiColor(SettingsActivity.this, key),
                        false, new UiDialog.ColorPick() {
                            @Override
                            public void onPick(int argb) {
                                saveThemeColor(key, !light, argb);
                            }
                        });
            }
        });
        colorRow.addView(row, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        // 「默认」在「自定义」左侧：清掉这套主题的自定义色，回到 Theme 内置色
        TextView defBtn = ghostBtn("默认");
        defBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        defBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Prefs.setUiColor(SettingsActivity.this, key, 0);
                Theme.apply(SettingsActivity.this);
                OverlayService.reloadConfig();
                recreateKeepingScroll();
                toast("已恢复默认主题色");
            }
        });
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(dp(52), dp(26));
        dlp.leftMargin = dp(10);
        colorRow.addView(defBtn, dlp);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(dp(64), dp(26));
        clp.leftMargin = dp(6);
        colorRow.addView(custom, clp);
        box.addView(colorRow, withTopMargin(dp(9)));
        return box;
    }

    /** 单选小圆点：选中是「强调色外圈 + 实心点」，未选是空圈。 */
    private Drawable radioDrawable(boolean on) {
        if (!on) {
            GradientDrawable ring = new GradientDrawable();
            ring.setShape(GradientDrawable.OVAL);
            ring.setStroke(dp(1), Theme.dark ? 0x66FFFFFF : 0x44000000);
            return ring;
        }
        GradientDrawable ring = new GradientDrawable();
        ring.setShape(GradientDrawable.OVAL);
        ring.setStroke(dp(2), Theme.accent);
        GradientDrawable dot = new GradientDrawable();
        dot.setShape(GradientDrawable.OVAL);
        dot.setColor(Theme.accent);
        LayerDrawable ld = new LayerDrawable(new Drawable[]{ring, dot});
        int inset = dp(4);
        ld.setLayerInset(1, inset, inset, inset, inset);
        return ld;
    }

    /** 只切模式（点标题 / 圆点）。已经在这套上就什么都不做，别白重建一次。 */
    private void switchThemeMode(boolean darkMode) {
        if (Prefs.getBool(this, Prefs.K_LIGHT, false) == !darkMode) return;
        Prefs.putBool(this, Prefs.K_LIGHT, !darkMode);
        Theme.apply(this);
        // 悬浮栏 / 小组件是独立 View，不跟着 recreate，得主动通知它们重取色
        OverlayService.reloadConfig();
        recreateKeepingScroll();
    }

    /** 写主题色；当前不是这套主题就连模式一起切过去，然后重建让整页配色跟上。 */
    private void saveThemeColor(String key, boolean darkMode, int argb) {
        if (argb == 0) return;                 // 主题色本身没有「跟随主题」
        Prefs.setUiColor(this, key, argb);
        Prefs.putBool(this, Prefs.K_LIGHT, !darkMode);
        Theme.apply(this);
        OverlayService.reloadConfig();
        recreateKeepingScroll();
    }

    /** recreate 会把滚动位置丢掉，先记下再重建（「外观」在顶部，但别的地方也会用到）。 */
    private void recreateKeepingScroll() {
        View page = content == null || content.getChildCount() == 0
                ? null : content.getChildAt(0);
        sRestoreScroll = page instanceof ScrollView ? ((ScrollView) page).getScrollY() : -1;
        recreate();
    }

    /**
     * 通用颜色行：一排预设色点 + 「自定义」取色。
     * 传 0 给 color 表示「跟随主题」，标题右侧直接写出来，方便一眼看出当前状态。
     */
    private View colorPrefBox(final String title, final String key, final boolean allowFollow) {
        int cur = Prefs.uiColor(this, key);
        // 主题色本身不能「跟随主题」，没设过就写「默认」
        final String zeroText = allowFollow ? "跟随主题" : "默认";
        LinearLayout box = settingsBox();
        final TextView value = settingsHead(box, title, cur == 0 ? zeroText : hexOf(cur));
        final List<View> dots = new ArrayList<View>();

        // 色点用流式布局、自定义固定在右边：屏幕窄了色点自己换行，
        // 「自定义」始终看得见，不会被挤出屏幕、也不会孤零零掉到下一行。
        LinearLayout colorRow = new LinearLayout(this);
        colorRow.setOrientation(LinearLayout.HORIZONTAL);
        colorRow.setGravity(Gravity.CENTER_VERTICAL);
        FlowLayout row = new FlowLayout(this);
        row.setGap(dp(8), dp(8));
        for (int i = 0; i < Theme.OVERLAY_COLOR_VALUES.length; i++) {
            final int color = Theme.OVERLAY_COLOR_VALUES[i];
            final View dot = new View(this);
            dot.setBackground(dotDrawable(color, cur != 0 && (cur | 0xFF000000) == (color | 0xFF000000)));
            row.addView(dot, new ViewGroup.LayoutParams(dp(26), dp(26)));
            dots.add(dot);
            dot.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    Prefs.setUiColor(SettingsActivity.this, key, color);
                    applyColorsEverywhere();
                    repaintDots(dots, color);
                    value.setText(hexOf(color));
                }
            });
        }

        TextView custom = ghostBtn("自定义");
        custom.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                int now = Prefs.uiColor(SettingsActivity.this, key);
                UiDialog.colorPick(SettingsActivity.this, title,
                        now == 0 ? defaultColorFor(key) : now, allowFollow,
                        new UiDialog.ColorPick() {
                            @Override
                            public void onPick(int argb) {
                                Prefs.setUiColor(SettingsActivity.this, key, argb);
                                applyColorsEverywhere();
                                repaintDots(dots, argb);
                                value.setText(argb == 0 ? zeroText : hexOf(argb));
                                // 主题色会影响整页配色，重建一次最省心
                                if (Prefs.K_THEME_DAY.equals(key) || Prefs.K_THEME_NIGHT.equals(key)) {
                                    recreate();
                                }
                            }
                        });
            }
        });
        colorRow.addView(row, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(dp(64), dp(26));
        clp.leftMargin = dp(10);
        colorRow.addView(custom, clp);
        box.addView(colorRow, withTopMargin(dp(9)));
        return box;
    }

    /** 还没设过颜色时，取色器里先显示这个「默认值」，而不是当前模式的强调色。 */
    private int defaultColorFor(String key) {
        if (Prefs.K_THEME_DAY.equals(key)) return 0xFF0B9683;
        if (Prefs.K_THEME_NIGHT.equals(key)) return 0xFF35E0C8;
        return Theme.accent;
    }

    /** 只重画色点的选中圈，不重建页面，滚动位置不会跳。 */
    private void repaintDots(List<View> dots, int cur) {
        for (int i = 0; i < dots.size(); i++) {
            int color = Theme.OVERLAY_COLOR_VALUES[i];
            dots.get(i).setBackground(dotDrawable(color,
                    cur != 0 && (cur | 0xFF000000) == (color | 0xFF000000)));
        }
    }

    // ---------------- 页面：显示 ----------------

    private GridPreview pvLand, pvPort;
    // 数据格子：四个按钮选「这根滑块调什么」，只留一根滑块
    private SeekBar gridBar;
    private TextView gridValue;
    private TextView[] gridChips;
    private TextView gridHint;
    /** 0 自动8格 / 1 总共格子 / 2 每行格数 / 3 每列格数。 */
    private int gridMode = -1;

    /**
     * 主界面显示方式：六种画法整屏统一切换。
     * 单张卡片想用别的画法，在主界面双击那张卡 → 样式，只改它自己。
     */
    private View styleCard() {
        LinearLayout card = card("显示方式");
        final int cur = CardPrefs.globalStyle(this);
        card.addView(hintText("整屏统一用哪种画法，下面是按当前格子比例真画出来的六种效果。"
                + "想只改某一张，回主界面双击那张卡片，在「样式」里单独设——单卡的设置会盖过这里。"));

        // 竖屏窗口窄：200dp 一张会撑得老高，还只能挤一张；压到 140dp 后
        // 两张并排放得下，整块预览区高度也跟下面的字体预览一致。
        int w = dp(getResources().getConfiguration().screenWidthDp >= 700 ? 200 : 140);
        int h = CardPreview.heightFor(this, w);
        FlowLayout row = new FlowLayout(this);
        row.setGap(dp(10), dp(10));
        for (int i = 0; i < CardPrefs.STYLE_COUNT; i++) {
            final int idx = i;
            View cell = CardPreview.cell(this, CardPrefs.STYLE_NAMES[i], i, w, h, i == cur);
            cell.setClickable(true);
            cell.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    CardPrefs.setGlobalStyle(SettingsActivity.this, idx);
                    toast("显示方式：" + CardPrefs.STYLE_NAMES[idx]);
                    section = 3;
                    select(3);
                }
            });
            row.addView(cell, new ViewGroup.LayoutParams(
                    CardPreview.cellW(this, w), CardPreview.cellH(this, h)));
        }
        LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rp.topMargin = dp(9);
        card.addView(row, rp);

        TextView desc = hintText(CardPrefs.STYLE_DESC[cur]);
        desc.setTextColor(Theme.accent);
        LinearLayout.LayoutParams dp2 = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dp2.topMargin = dp(8);
        card.addView(desc, dp2);
        return card;
    }

    private View gridPickCard() {
        LinearLayout card = card("数据格子");
        final int gc = Prefs.gridCount(this);
        final int gcols = Prefs.gridCols(this);
        gridHint = hintText(gridHintText());
        card.addView(gridHint);

        LinearLayout pvRow = new LinearLayout(this);
        pvRow.setOrientation(LinearLayout.HORIZONTAL);
        pvRow.setGravity(Gravity.TOP);
        pvLand = new GridPreview(this, false);
        pvPort = new GridPreview(this, true);
        pvRow.addView(wrapPreview("横屏", pvLand), new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        LinearLayout.LayoutParams prp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        prp.leftMargin = dp(10);
        pvRow.addView(wrapPreview("竖屏", pvPort), prp);
        card.addView(pvRow, withTopMargin(dp(2)));

        // —— 一根滑块 + 四个按钮：点哪个，滑块就调哪个 ——
        LinearLayout gbox = settingsBox();
        String[] names = {"自动8格", "总共格子", "每行格数", "每列格数"};
        gridChips = new TextView[4];
        LinearLayout chipRow = new LinearLayout(this);
        chipRow.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < 4; i++) {
            final int mode = i;
            TextView chip = autoChip(names[i], false);
            chip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
            chip.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    gridMode = mode;
                    applyGridMode();
                    refreshGridUi();
                }
            });
            gridChips[i] = chip;
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(30), 1f);
            if (i > 0) lp.leftMargin = dp(6);
            chipRow.addView(chip, lp);
        }
        gbox.addView(chipRow);

        LinearLayout barRow = new LinearLayout(this);
        barRow.setOrientation(LinearLayout.HORIZONTAL);
        barRow.setGravity(Gravity.CENTER_VERTICAL);
        gridValue = new TextView(this);
        gridValue.setTextColor(Theme.accent);
        gridValue.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        gridValue.setTypeface(Typeface.DEFAULT_BOLD);
        gridValue.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        barRow.addView(gridValue, new LinearLayout.LayoutParams(dp(58),
                ViewGroup.LayoutParams.WRAP_CONTENT));
        gridBar = new SeekBar(this);
        android.content.res.ColorStateList tint =
                android.content.res.ColorStateList.valueOf(Theme.accent);
        gridBar.setProgressTintList(tint);
        gridBar.setThumbTintList(tint);
        gridBar.setProgressBackgroundTintList(
                android.content.res.ColorStateList.valueOf(Theme.stroke));
        gridBar.setMinimumHeight(dp(34));
        gridBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (!fromUser) return;
                applyGridValue(progress + 1);
                refreshGridUi();
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
            }
        });
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(0, dp(34), 1f);
        blp.leftMargin = dp(6);
        barRow.addView(gridBar, blp);
        gbox.addView(barRow, withTopMargin(dp(2)));
        card.addView(gbox);

        if (gridMode < 0) gridMode = gc == 0 ? 0 : 1;
        refreshGridUi();
        card.addView(hintText("想换哪几项就在主界面长按拖动；空着的格子双击可以直接加一项。"));
        return card;
    }

    // —— 字体大小：图标 / 名称 / 数值 / 单位，各带「自适应」开关 ——

    // —— 字体大小：六个模式按钮 + 一根滑块 ——

    /**
     * 字体大小：自适应 / 图标 / 名称 / 数值 / 单位 / 全部一致，六个按钮选一个，
     * 下面一根滑块调当前模式的字号。
     *
     * <p>自适应 = 每格按自己的空间放到最大（滑块变灰）；
     * 图标/名称/数值/单位 = 固定绝对字号，范围 8~150；
     * 全部一致 = 数值基准 + 图标/名称/单位按 20:14:34:20 等比，所有格子一样大，
     * 超长用省略号，预览卡和主界面完全同一套。
     */
    private View fontCard() {
        LinearLayout card = card("字体大小");
        card.addView(hintText("选一个模式，用下面的滑块调。「自适应」每格放到最大；"
                + "「全部一致」让所有格子同样大、超长省略号。"));

        fontPreview = new FontPreview(this);
        LinearLayout.LayoutParams pp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        pp.topMargin = dp(8);
        card.addView(fontPreview, pp);

        LinearLayout box = settingsBox();

        // 六个模式按钮：0 自适应 / 1 图标 / 2 名称 / 3 数值 / 4 单位 / 5 全部一致
        final String[] names = {"自适应", "图标大小", "名称大小", "数值大小", "单位大小", "全部一致"};
        fontModeBtns = new TextView[names.length];
        LinearLayout chips = new LinearLayout(this);
        for (int i = 0; i < names.length; i++) {
            final int mode = i;
            TextView chip = autoChip(names[i], false);
            chip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
            chip.setPadding(dp(2), dp(2), dp(2), dp(2));
            chip.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    switchFontMode(mode);
                }
            });
            fontModeBtns[i] = chip;
            LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(0, dp(28), 1f);
            cp.setMargins(i == 0 ? 0 : dp(3), 0, 0, 0);
            chips.addView(chip, cp);
        }
        box.addView(chips);

        fontModeValue = new TextView(this);
        fontModeValue.setTextColor(Theme.accent);
        fontModeValue.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        fontModeValue.setTypeface(Typeface.DEFAULT_BOLD);
        fontModeValue.setGravity(Gravity.CENTER);
        box.addView(fontModeValue, withTopMargin(dp(10)));

        fontBar = new SeekBar(this);
        fontBar.setMax(150 - 8);
        android.content.res.ColorStateList tint =
                android.content.res.ColorStateList.valueOf(Theme.accent);
        fontBar.setProgressTintList(tint);
        fontBar.setThumbTintList(tint);
        fontBar.setProgressBackgroundTintList(android.content.res.ColorStateList.valueOf(
                (Theme.text & 0x00FFFFFF) | 0x57000000));
        GradientDrawable thumb = new GradientDrawable();
        thumb.setShape(GradientDrawable.OVAL);
        thumb.setColor(Theme.accent);
        thumb.setSize(dp(14), dp(14));
        fontBar.setThumb(thumb);
        fontBar.setPadding(dp(7), 0, dp(7), 0);
        fontBar.setMinimumHeight(dp(34));
        fontBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                if (!fromUser) return;
                applyFontValue(8 + progress);
                refreshFontUi();
                if (fontPreview != null) fontPreview.refresh();
            }

            @Override
            public void onStartTrackingTouch(SeekBar bar) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar bar) {
            }
        });
        box.addView(fontBar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(34)));

        card.addView(box);
        card.addView(hintText("自适应时滑块变灰不可拖。调过的值立即生效，回到桌面就能看到。"));

        // 初始模式：一致优先，否则看有没有手动设过字号
        uniformFont = Prefs.fontUniform(this);
        if (uniformFont) fontMode = 5;
        else if (Prefs.sizeValueSp(this) > 0) fontMode = 3;
        else if (Prefs.sizeNameSp(this) > 0) fontMode = 2;
        else if (Prefs.sizeIconDp(this) > 0) fontMode = 1;
        else if (Prefs.sizeUnitSp(this) > 0) fontMode = 4;
        else fontMode = 0;
        refreshFontUi();
        fontPreview.refresh();
        return card;
    }

    /** 切模式：一致 / 自适应都是开关，四个大小模式只选中不改值（值由滑块调）。 */
    private void switchFontMode(int mode) {
        if (mode == 5) {
            if (!uniformFont) Prefs.setFontUniform(this, true);
            uniformFont = true;
        } else {
            if (uniformFont) {
                uniformFont = false;
                Prefs.setFontUniform(this, false);
            }
            if (mode == 0) {
                // 自适应：四档全清 0，回到「每格放到最大」
                Prefs.setSizeIconDp(this, 0);
                Prefs.setSizeNameSp(this, 0);
                Prefs.setSizeValueSp(this, 0);
                Prefs.setSizeUnitSp(this, 0);
            }
        }
        fontMode = mode;
        refreshFontUi();
        if (fontPreview != null) fontPreview.refresh();
    }

    /** 滑块动了：写当前模式对应的字号。 */
    private void applyFontValue(int v) {
        v = Math.max(8, Math.min(150, v));
        switch (fontMode) {
            case 1:
                Prefs.setSizeIconDp(this, v);
                break;
            case 2:
                Prefs.setSizeNameSp(this, v);
                break;
            case 3:
                Prefs.setSizeValueSp(this, v);
                break;
            case 4:
                Prefs.setSizeUnitSp(this, v);
                break;
            case 5:
                Prefs.setUniformValueSp(this, v);
                break;
            default:
                break;
        }
    }

    private int fontValueNow() {
        switch (fontMode) {
            case 1:
                return valOr(Prefs.sizeIconDp(this), 24);
            case 2:
                return valOr(Prefs.sizeNameSp(this), 14);
            case 3:
                return valOr(Prefs.sizeValueSp(this), 40);
            case 4:
                return valOr(Prefs.sizeUnitSp(this), 18);
            case 5:
                return Prefs.uniformValueSp(this);
            default:
                return 34;
        }
    }

    private static int valOr(int v, int def) {
        return v > 0 ? v : def;
    }

    /** 六个按钮高亮、滑块灰/亮、当前字号文案，一次刷完。 */
    private void refreshFontUi() {
        if (fontModeBtns != null) {
            for (int i = 0; i < fontModeBtns.length; i++) {
                paintAutoChip(fontModeBtns[i], i == fontMode);
            }
        }
        boolean auto = fontMode == 0;
        if (fontBar != null) {
            fontBar.setEnabled(!auto);
            fontBar.setAlpha(auto ? 0.35f : 1f);
            fontBar.setProgress(Math.max(0, Math.min(150 - 8, fontValueNow() - 8)));
        }
        if (fontModeValue != null) {
            if (auto) {
                fontModeValue.setText("自适应（每格自动放大）");
            } else if (fontMode == 5) {
                int base = Prefs.uniformValueSp(this);
                fontModeValue.setText("数值 " + base + "sp　·　图标 "
                        + Math.round(base * CardStyle.UNIFORM_ICON_DP / CardStyle.UNIFORM_VALUE_SP)
                        + "dp　名称 "
                        + Math.round(base * CardStyle.UNIFORM_NAME_SP / CardStyle.UNIFORM_VALUE_SP)
                        + "sp　单位 "
                        + Math.round(base * CardStyle.UNIFORM_UNIT_SP / CardStyle.UNIFORM_VALUE_SP)
                        + "sp");
            } else {
                String unit = (fontMode == 1) ? "dp" : "sp";
                fontModeValue.setText(fontValueNow() + unit);
            }
        }
    }

    private TextView[] fontModeBtns;
    private TextView fontModeValue;
    private SeekBar fontBar;
    private int fontMode;
    /** 是否处于「全部一致」模式（和 Prefs 同步，供本页刷新用）。 */
    private boolean uniformFont;
    private FontPreview fontPreview;

    // 悬浮宽度：整屏时滑块仍在但变灰（用户要求「显示但灰色」）
    private SeekBar widthBar;
    private TextView widthHint;

    private void refreshWidthBar() {
        if (widthBar == null) return;
        boolean full = Prefs.overlayFullWidth(this);
        widthBar.setEnabled(!full);
        widthBar.setAlpha(full ? 0.35f : 1f);
    }


    /**
     * 字号示意图：用主界面同一套 CardStyle 和当前格子的真实像素，画「常规 / 长数值 / 长单位」
     * 三张卡。宽屏能并排就并排，手机竖屏放不下就竖着排；改任何字号/一致都立即重绘。
     */
    /**
     * 字体大小示意图：按「当前显示方式」真渲染三张卡。
     *
     * <p>以前这里是手绘的自适应布局，跟桌面上选的样式没关系——用户在桌面上
     * 用曲线图，设置页却始终画「图标+名称/数值+单位」，看着就像两套东西。
     * 现在直接调 CardPaint 画，设置页看到什么，桌面上就是什么。
     */
    private final class FontPreview extends LinearLayout {
        private final String[] captions = {"常规", "长数值", "长单位"};
        private final String[] keys = {"0105", "FUELEFF", "010C"};
        private final String[] values = {"78", "20.6", "123456.7"};

        FontPreview(Context c) {
            super(c);
            setOrientation(LinearLayout.VERTICAL);
        }

        void refresh() {
            removeAllViews();
            if (getChildCount() > 0) removeAllViews();
            int style = CardPrefs.globalStyle(SettingsActivity.this);
            int gap = dp(10);
            // 预览宽度按屏幕取，高度不再自己定：由主界面格子的比例决定。
            int w = dp(getResources().getConfiguration().screenWidthDp >= 700
                    ? 200 : 140);
            // 不再给预览写死一个 200×125dp 的漂亮格子：按主界面真实格子画完再等比缩，
            // 这样 14 格每行 2 个那种扁格子在预览里也是扁的，调字号才等于实时预览。
            FlowLayout row = new FlowLayout(SettingsActivity.this);
            row.setGap(gap, gap);
            for (int i = 0; i < captions.length; i++) {
                Pid p = PidTable.byKey(keys[i]);
                if (p == null) p = PidTable.byKey("010C");
                LinearLayout col = new LinearLayout(SettingsActivity.this);
                col.setOrientation(LinearLayout.VERTICAL);
                col.addView(CardPreview.thumbScaled(SettingsActivity.this, p, style, null,
                        w, values[i]));
                TextView cap = new TextView(SettingsActivity.this);
                cap.setText(captions[i]);
                cap.setTextColor(Theme.dim);
                cap.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
                cap.setGravity(Gravity.CENTER);
                cap.setIncludeFontPadding(false);
                LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                        w, ViewGroup.LayoutParams.WRAP_CONTENT);
                clp.topMargin = dp(4);
                col.addView(cap, clp);
                row.addView(col);
            }
            LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rp.topMargin = dp(4);
            addView(row, rp);
        }
    }

    private TextView autoChip(boolean on) {
        return autoChip("自动", on);
    }

    private TextView autoChip(String label, boolean on) {
        TextView t = new TextView(this);
        t.setText(label);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        t.setGravity(Gravity.CENTER);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        paintAutoChip(t, on);
        t.setTag(on);
        return t;
    }

    private void paintAutoChip(TextView t, boolean on) {
        t.setTextColor(on ? 0xFF04211D : Theme.dim);
        t.setBackground(round(on ? Theme.accent : Theme.btnBg, 13,
                on ? 0 : Theme.stroke, on ? 0 : 1));
        t.setTag(on);
    }

    /**
     * 切到某个模式时把偏好补成「能调」的状态：
     * 自动 → 清 0；从自动切到手动 → 先把当前的自动值落下来，滑块不会跳。
     */
    private void applyGridMode() {
        int n = Prefs.gridCount(this);
        int cols = Prefs.gridCols(this);
        if (gridMode == 0) {
            Prefs.setGridCount(this, 0);
            Prefs.setGridCols(this, 0);
            return;
        }
        if (n == 0) n = 8;
        Prefs.setGridCount(this, n);
        if (gridMode == 2 && cols == 0) {
            Prefs.setGridCols(this, Math.max(1, Math.min(8, effectiveCols())));
        } else if (gridMode == 3 && cols == 0) {
            Prefs.setGridCols(this, Math.max(1, Math.min(8, effectiveCols())));
        }
    }

    /** 滑块动了：按当前模式写对应的偏好。 */
    private void applyGridValue(int v) {
        switch (gridMode) {
            case 1:
                Prefs.setGridCount(this, Math.max(1, Math.min(36, v)));
                break;
            case 2:
                Prefs.setGridCols(this, Math.max(1, Math.min(8, v)));
                if (Prefs.gridCount(this) == 0) Prefs.setGridCount(this, Math.max(v, 8));
                break;
            case 3:
                int cols = Math.max(1, Math.min(8, effectiveCols()));
                int total = Math.max(1, Math.min(36, cols * Math.max(1, Math.min(8, v))));
                Prefs.setGridCount(this, total);
                break;
            default:
                break;
        }
    }

    /** 四个按钮的选中态、滑块范围 / 进度、右侧数值、说明文字，一次刷完。 */
    private void refreshGridUi() {
        int n = Prefs.gridCount(this);
        int cols = Prefs.gridCols(this);
        boolean auto = n == 0;

        if (gridChips != null) {
            for (int i = 0; i < gridChips.length; i++) {
                paintAutoChip(gridChips[i], i == gridMode);
            }
        }
        if (gridBar != null) {
            if (gridMode == 0) {
                gridBar.setMax(1);
                gridBar.setProgress(0);
                gridBar.setEnabled(false);
                gridBar.setAlpha(0.45f);
            } else {
                int max = gridMode == 1 ? 36 : 8;
                gridBar.setMax(max - 1);
                gridBar.setProgress(Math.max(0, Math.min(max - 1, gridValueNow() - 1)));
                gridBar.setEnabled(true);
                gridBar.setAlpha(1f);
            }
        }
        if (gridValue != null) {
            switch (gridMode) {
                case 0:
                    gridValue.setText("8 格");
                    break;
                case 1:
                    gridValue.setText((auto ? 8 : n) + " 格");
                    break;
                case 2:
                    gridValue.setText(effectiveCols() + " 个");
                    break;
                default:
                    gridValue.setText(rowsFor(auto ? 8 : n, cols) + " 个");
                    break;
            }
        }
        if (gridHint != null) gridHint.setText(gridHintText());
        refreshGridPreview();
    }

    /** 当前模式下滑块代表的那个数。 */
    private int gridValueNow() {
        int n = Prefs.gridCount(this);
        if (n == 0) n = 8;
        switch (gridMode) {
            case 1:
                return n;
            case 2:
                return Math.max(1, Math.min(8, effectiveCols()));
            case 3:
                return Math.max(1, Math.min(8, rowsFor(n, Prefs.gridCols(this))));
            default:
                return 8;
        }
    }

    /** 两个示意图各带一个居中标签。 */
    private View wrapPreview(String title, GridPreview pv) {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.addView(pv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(82)));
        TextView t = new TextView(this);
        t.setText(title);
        t.setTextColor(Theme.dim);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
        t.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tp.topMargin = dp(4);
        col.addView(t, tp);
        return col;
    }

    /** 没手动指列数时，按总格数猜一个最整齐的列数，和主界面的算法保持同一倾向。 */
    /** 由格数与每行个数反推行数（每行自动时用主界面这次实际排出来的列数）。 */
    private int rowsFor(int n, int cols) {
        if (n <= 0) n = 8;
        int c = cols > 0 ? Math.min(cols, n) : autoColsFor(n, isLandscape());
        return Math.max(1, (n + c - 1) / c);
    }

    private int effectiveCols() {
        int cols = Prefs.gridCols(this);
        int n = Prefs.gridCount(this);
        if (cols > 0) return Math.min(cols, Math.max(1, n));
        if (n <= 0) return isLandscape() ? 4 : 2;   // 自动：横屏 4 列、竖屏 2 列
        return autoColsFor(n, isLandscape());
    }

    /**
     * 每行「自动」时的列数：优先用主界面这次真正排出来的列数（Prefs 里记着），
     * 没有记录才按格数猜。这样设置页示意图不会和主界面 5 列/7 列对不上。
     */
    private int autoColsFor(int n, boolean landscape) {
        if (n <= 0) return landscape ? 4 : 2;
        if (Prefs.gridLastN(this) == n && Prefs.gridLastLand(this) == landscape) {
            int c = Prefs.gridLastCols(this);
            if (c > 0) return Math.min(c, n);
        }
        return guessCols(n, !landscape);
    }

    private boolean isLandscape() {
        return getResources().getConfiguration().orientation
                == Configuration.ORIENTATION_LANDSCAPE;
    }

    /** 数据格子顶部的说明：随「自动8格 / 手动」状态变，不然切完还留着旧说法。 */
    private String gridHintText() {
        int gc = Prefs.gridCount(this);
        int gcols = Prefs.gridCols(this);
        if (gc == 0) {
            return "「自动8格」= 横屏每行 4 个 / 每列 2 个，竖屏每行 2 个 / 每列 4 个（共 8 格）；"
                    + "此时滑块不可拖。点上面任意一个按钮就能改成手动。";
        }
        int rows = rowsFor(gc, gcols);
        String cols = gcols == 0 ? "按窗口自动排" : gcols + " 个";
        return "当前：共 " + gc + " 格，每行 " + cols + "，每列 " + rows + " 个。格数优先，"
                + "数据不够时留空。";
    }

    private void refreshGridPreview() {
        if (gridHint != null) gridHint.setText(gridHintText());
        if (fontPreview != null) fontPreview.refresh();
        if (pvLand == null || pvPort == null) return;
        int n = Prefs.gridCount(this);
        if (n <= 0) {
            // 自动：固定横屏 4×2、竖屏 2×4，下面的手动设置一律不参与
            pvLand.setGrid(4, 2, 8);
            pvPort.setGrid(2, 4, 8);
            return;
        }
        int manual = Prefs.gridCols(this);
        // 横屏宽、竖屏窄，同是「自动」两边的列数并不一样，示意图得各画各的
        int cLand = manual > 0 ? Math.min(manual, n) : autoColsFor(n, true);
        int cPort = manual > 0 ? Math.min(manual, n) : autoColsFor(n, false);
        pvLand.setGrid(cLand, Math.max(1, (n + cLand - 1) / cLand), n);
        pvPort.setGrid(cPort, Math.max(1, (n + cPort - 1) / cPort), n);
    }

    private int guessCols(int n, boolean portrait) {
        if (n <= 1) return 1;
        if (portrait) return n >= 4 ? 2 : n;     // 竖屏一般只放得下 2 列
        if (n <= 2) return n;
        if (n <= 6) return 3;
        if (n <= 12) return 4;
        if (n <= 20) return 5;
        return 6;
    }

    /** 数据格子示意图：外框当屏幕，里面按 cols × rows 画圆角小格，超出总数的画空框。 */
    private static class GridPreview extends View {
        private final boolean portrait;
        private int cols = 4;
        private int rows = 2;
        private int filled = 8;

        GridPreview(Context c, boolean portrait) {
            super(c);
            this.portrait = portrait;
        }

        void setGrid(int c, int r, int n) {
            cols = Math.max(1, c);
            rows = Math.max(1, r);
            filled = Math.max(0, n);
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float d = getResources().getDisplayMetrics().density;
            float aspect = portrait ? 9f / 16f : 16f / 9f;
            float w = getWidth() - d;
            float h = getHeight() - d;
            if (w <= 0 || h <= 0) return;
            if (w / h > aspect) w = h * aspect;
            else h = w / aspect;
            float left = (getWidth() - w) / 2f;
            float top = (getHeight() - h) / 2f;

            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setColor(Theme.bgAlt);
            canvas.drawRoundRect(new RectF(left, top, left + w, top + h), 5 * d, 5 * d, p);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(d);
            p.setColor(Theme.stroke);
            canvas.drawRoundRect(new RectF(left, top, left + w, top + h), 5 * d, 5 * d, p);

            float gap = 2.4f * d;
            // 主界面底部那条工具栏（按钮 + 日志）也会占掉一块可视高度。示意图要跟
            // 桌面一致，就得按开关先扣掉这条占位，格子只画在剩下的区域里。
            float barH = Prefs.showBar(getContext()) ? h * (portrait ? 0.20f : 0.17f) : 0f;
            float gridBottom = top + h - barH;
            if (barH > 0) {
                float by = gridBottom + gap * 0.5f;
                p.setStyle(Paint.Style.FILL);
                p.setColor(Theme.cardAlt);
                canvas.drawRoundRect(new RectF(left + gap, by, left + w - gap,
                        top + h - gap * 0.5f), 3 * d, 3 * d, p);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(0.8f * d);
                p.setColor(Theme.stroke);
                canvas.drawRoundRect(new RectF(left + gap, by, left + w - gap,
                        top + h - gap * 0.5f), 3 * d, 3 * d, p);
                // 几个小圆点代表连接 / 悬浮 / 设置那排按钮，只是占位，不写文字
                p.setStyle(Paint.Style.FILL);
                p.setColor(Theme.accent);
                p.setAlpha(170);
                float r = Math.max(1.2f * d, (barH - gap * 2) * 0.18f);
                float step = (w - gap * 2) / 6f;
                for (int i = 0; i < 6; i++) {
                    float cx = left + gap + step * (i + 0.5f);
                    float cy = (by + top + h - gap * 0.5f) / 2f;
                    canvas.drawCircle(cx, cy, r, p);
                }
                p.setAlpha(255);
            }
            float iw = (w - gap * (cols + 1)) / cols;
            float ih = (gridBottom - top - gap * (rows + 1)) / rows;
            if (iw <= 0 || ih <= 0) return;

            int idx = 0;
            for (int r = 0; r < rows; r++) {
                for (int c = 0; c < cols; c++) {
                    float x = left + gap + c * (iw + gap);
                    float y = top + gap + r * (ih + gap);
                    idx++;
                    if (idx <= filled) {
                        p.setStyle(Paint.Style.FILL);
                        p.setColor(Theme.accent);
                        p.setAlpha(210);
                        canvas.drawRoundRect(new RectF(x, y, x + iw, y + ih),
                                2.5f * d, 2.5f * d, p);
                    } else {
                        p.setAlpha(255);
                        p.setStyle(Paint.Style.STROKE);
                        p.setStrokeWidth(d);
                        p.setColor(Theme.stroke);
                        canvas.drawRoundRect(new RectF(x, y, x + iw, y + ih),
                                2.5f * d, 2.5f * d, p);
                    }
                }
            }
            p.setAlpha(255);
        }
    }

    private View pageDisplay() {
        LinearLayout col = column();
        // 先定「显示几格、怎么排」，再调字号与配色：这是最常改的几件事，放最上面省一次滚动
        col.addView(styleCard());
        col.addView(gridPickCard());
        col.addView(fontCard());

        LinearLayout card = card("外观");

        // 浅 / 深两套主题各自一行：左边小圆点标出当前生效的那套，点一下就能切过去，
        // 不再单开一行「主题 [深色]」开关 —— 两行本身就是开关 + 色板，更省地方。
        card.addView(themeAccentBox());

        final TextView bar = pill(Prefs.showBar(this) ? "显示" : "隐藏");
        bar.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                boolean next = !Prefs.showBar(SettingsActivity.this);
                Prefs.setShowBar(SettingsActivity.this, next);
                bar.setText(next ? "显示" : "隐藏");
                // 数据格子示意图按开关重新留占位，跟主界面保持一致
                if (pvLand != null) pvLand.invalidate();
                if (pvPort != null) pvPort.invalidate();
                // 字体预览也要联动：主界面此刻在后台不会重量网格，先按工具栏
                // 占比换算一次高度立刻重画，回到主界面后再按实测值刷一次。
                if (fontPreview != null) fontPreview.refresh();
                refreshFontPreviewLater();
            }
        });
        card.addView(row("底部工具栏", bar));

        final TextView src = pill(Prefs.showSource(this) ? "显示" : "隐藏");
        src.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                boolean next = !Prefs.showSource(SettingsActivity.this);
                Prefs.setShowSource(SettingsActivity.this, next);
                src.setText(next ? "显示" : "隐藏");
            }
        });
        card.addView(row("数据来源角标", src));
        card.addView(hintText("每张卡片右下角标出数据来自 OBD / 车型库 / 传感器 / 计算；关掉后整屏更干净。"));
        col.addView(card);

        // 主界面配色：项目做成按钮，色板只留一行
        col.addView(mainColorCard());

        col.addView(hintCard("提示", "设置改完回到主界面即生效；切换主题会重建这个页面。"));
        return wrap(col);
    }

    // —— 主界面颜色：一排按钮 + 一行色板 ——

    private static final String[] MAIN_COLOR_TITLES = {
            "整体背景", "数据背景", "名称", "数值", "单位", "图标和图表"};
    private static final String[] MAIN_COLOR_KEYS = {
            Prefs.K_UI_MAIN_BG, Prefs.K_UI_CARD_BG, Prefs.K_UI_NAME,
            Prefs.K_UI_VALUE, Prefs.K_UI_UNIT, Prefs.K_UI_ICON};

    /**
     * 主界面配色：6 个项目做成按钮，色板只留一行。
     *
     * <p>以前每一项都摊开一行 9 个色点 + 两个按钮，六项就是六行，整页拉得很长。
     * 现在点哪个按钮，下面那行色块就改哪个；按钮上带一个小色点，
     * 不用点开也知道当前是什么色。
     */
    private View mainColorCard() {
        LinearLayout card = card("主界面颜色");
        card.addView(hintText("点一个按钮选中它，下面那行色块就改它的颜色。"
                + "「图标和图表」同时管图标和圆盘 / 尺子 / 曲线；没选颜色时图表跟数值色走。"));

        final int[] sel = {0};
        final View[] chipViews = new View[MAIN_COLOR_TITLES.length];
        final View[] chipDots = new View[MAIN_COLOR_TITLES.length];
        final TextView[] chipLabels = new TextView[MAIN_COLOR_TITLES.length];
        final FlowLayout dotRow = new FlowLayout(this);
        dotRow.setGap(dp(8), dp(8));
        final TextView nowText = new TextView(this);
        nowText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
        nowText.setTextColor(Theme.dim);
        final Runnable[] paint = new Runnable[1];

        paint[0] = new Runnable() {
            @Override
            public void run() {
                for (int i = 0; i < MAIN_COLOR_TITLES.length; i++) {
                    boolean on = i == sel[0];
                    int c = Prefs.uiColor(SettingsActivity.this, MAIN_COLOR_KEYS[i]);
                    chipLabels[i].setTextColor(on ? Theme.accent : Theme.text);
                    chipLabels[i].setTypeface(on ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
                    chipDots[i].setBackground(dotDrawable(c != 0 ? c : Theme.dim, on));
                    GradientDrawable g = new GradientDrawable();
                    g.setCornerRadius(dp(9));
                    g.setColor(on ? ((Theme.accent & 0x00FFFFFF) | 0x24000000) : Theme.btnBg);
                    g.setStroke(dp(on ? 2 : 1), on ? Theme.accent : Theme.stroke);
                    chipViews[i].setBackground(g);
                }
                final int cur = Prefs.uiColor(SettingsActivity.this, MAIN_COLOR_KEYS[sel[0]]);
                nowText.setText("「" + MAIN_COLOR_TITLES[sel[0]] + "」现在用："
                        + (cur == 0 ? "跟随主题" : hexOf(cur)));
                dotRow.removeAllViews();
                for (int i = 0; i < Theme.OVERLAY_COLOR_VALUES.length; i++) {
                    final int color = Theme.OVERLAY_COLOR_VALUES[i];
                    View dot = new View(SettingsActivity.this);
                    dot.setBackground(dotDrawable(color, cur != 0
                            && (cur | 0xFF000000) == (color | 0xFF000000)));
                    dotRow.addView(dot, new ViewGroup.LayoutParams(dp(24), dp(24)));
                    dot.setOnClickListener(new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            Prefs.setUiColor(SettingsActivity.this,
                                    MAIN_COLOR_KEYS[sel[0]], color);
                            applyColorsEverywhere();
                            paint[0].run();
                        }
                    });
                }
            }
        };

        FlowLayout chipRow = new FlowLayout(this);
        chipRow.setGap(dp(7), dp(7));
        for (int i = 0; i < MAIN_COLOR_TITLES.length; i++) {
            final int idx = i;
            LinearLayout chip = new LinearLayout(this);
            chip.setOrientation(LinearLayout.HORIZONTAL);
            chip.setGravity(Gravity.CENTER_VERTICAL);
            chip.setPadding(dp(10), dp(7), dp(12), dp(7));

            View dot = new View(this);
            chip.addView(dot, new LinearLayout.LayoutParams(dp(11), dp(11)));

            TextView label = new TextView(this);
            label.setText(MAIN_COLOR_TITLES[i]);
            label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.leftMargin = dp(6);
            chip.addView(label, lp);

            chipViews[i] = chip;
            chipDots[i] = dot;
            chipLabels[i] = label;
            chip.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    sel[0] = idx;
                    paint[0].run();
                }
            });
            chipRow.addView(chip);
        }
        // 和上面的「外观」一样把按钮+色板装进灰底 settingsBox，风格对齐
        LinearLayout colorBox = settingsBox();
        LinearLayout.LayoutParams crp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        crp.topMargin = dp(2);
        colorBox.addView(chipRow, crp);

        colorBox.addView(nowText, withTopMargin(dp(10)));

        LinearLayout swRow = new LinearLayout(this);
        swRow.setOrientation(LinearLayout.HORIZONTAL);
        swRow.setGravity(Gravity.CENTER_VERTICAL);
        swRow.addView(dotRow, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView follow = ghostBtn("跟随主题");
        follow.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
        follow.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Prefs.setUiColor(SettingsActivity.this, MAIN_COLOR_KEYS[sel[0]], 0);
                applyColorsEverywhere();
                paint[0].run();
            }
        });
        swRow.addView(follow, new LinearLayout.LayoutParams(dp(64), dp(26)));

        TextView custom = ghostBtn("自定义");
        custom.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
        custom.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                final String key = MAIN_COLOR_KEYS[sel[0]];
                int now = Prefs.uiColor(SettingsActivity.this, key);
                UiDialog.colorPick(SettingsActivity.this, MAIN_COLOR_TITLES[sel[0]] + "颜色",
                        now == 0 ? Theme.accent : now, true, new UiDialog.ColorPick() {
                            @Override
                            public void onPick(int argb) {
                                Prefs.setUiColor(SettingsActivity.this, key, argb);
                                applyColorsEverywhere();
                                paint[0].run();
                            }
                        });
            }
        });
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(dp(64), dp(26));
        clp.leftMargin = dp(8);
        swRow.addView(custom, clp);
        colorBox.addView(swRow, withTopMargin(dp(8)));

        card.addView(colorBox);
        paint[0].run();
        return card;
    }

    // ---------------- 页面：权限 ----------------

    private View pagePerms() {
        LinearLayout col = column();
        LinearLayout card = card("系统权限");

        final boolean overlay = Build.VERSION.SDK_INT < Build.VERSION_CODES.M
                || Settings.canDrawOverlays(this);
        card.addView(permRow("悬浮窗", overlay, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (overlay) {
                    toast("已授权");
                    return;
                }
                try {
                    startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                            Uri.parse("package:" + getPackageName())));
                } catch (Exception e) {
                    toast("打不开系统设置: " + e.getMessage());
                }
            }
        }));
        card.addView(hintText("「显示在其他应用上层」：悬浮栏和桌面数据条都要用它。"));

        final boolean notif = Build.VERSION.SDK_INT < 33
                || checkSelfPermission("android.permission.POST_NOTIFICATIONS")
                == PackageManager.PERMISSION_GRANTED;
        card.addView(permRow("通知", notif, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (Build.VERSION.SDK_INT >= 33 && !notif) {
                    requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 78);
                    return;
                }
                openAppDetail();
            }
        }));
        card.addView(hintText("前台服务通知，用来保证熄屏后采样不被系统掐断。"));

        final boolean bt = hasBtPerm();
        card.addView(permRow("蓝牙扫描 / 连接", bt, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (bt) {
                    openAppDetail();
                    return;
                }
                ensureBtPermission();
                toast("已发起申请，允许后返回");
            }
        }));

        // 定位：0 = 没给，1 = 只给了「大致位置」，2 = 精确位置
        final int loc = locationState();
        TextView locPill = pill(loc == 2 ? "已授权" : (loc == 1 ? "仅大致" : "未授权"));
        locPill.setTextColor(loc == 2 ? Theme.green : Theme.amber);
        View.OnClickListener locClick = new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (loc == 2) {
                    toast("已授权（精确位置）");
                    return;
                }
                requestPermissions(new String[]{
                        Manifest.permission.ACCESS_FINE_LOCATION,
                        Manifest.permission.ACCESS_COARSE_LOCATION}, 79);
            }
        };
        locPill.setOnClickListener(locClick);
        View locRow = row("定位", locPill);
        locRow.setOnClickListener(locClick);
        card.addView(locRow);
        card.addView(hintText("「设备传感器」里的航向、海拔、卫星数、GNSS 车速、定位精度要靠它；"
                + "只给「大致位置」时这五项不出数。"));

        final boolean rootOk = rootState.startsWith("已");
        card.addView(permRow("Root", rootOk, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                checkRoot();
            }
        }));
        card.addView(hintText(rootOk ? "已取得 Root，可开启悬浮栏的「占用状态栏」"
                : "只有把悬浮栏挪到状态栏那一行才需要，其余功能不用 Root"));
        col.addView(card);

        LinearLayout more = card("其它");
        more.addView(actionRow("电池优化白名单", "去系统设置", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                try {
                    startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
                } catch (Exception e) {
                    openAppDetail();
                }
            }
        }));
        more.addView(actionRow("应用信息", getPackageName(), new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openAppDetail();
            }
        }));
        more.addView(hintText("国产 ROM 常按后台策略掐断长连接，掉线频繁时把本应用加进白名单。"));
        col.addView(more);
        return wrap(col);
    }

    /** 定位权限三态：0 = 没给，1 = 只给「大致位置」，2 = 精确位置。 */
    private int locationState() {
        if (PhoneSensors.hasFineLocation(this)) return 2;
        if (PhoneSensors.hasLocationPerm(this)) return 1;
        return 0;
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] results) {
        super.onRequestPermissionsResult(code, perms, results);
        if (code == 77 || code == 78 || code == 79) {
            // 权限变了要重画这一页，否则药丸还停在「未授权」
            select(section);
        }
    }

    private boolean hasBtPerm() {
        if (Build.VERSION.SDK_INT >= 31) {
            return checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED
                    && checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED;
        }
        if (Build.VERSION.SDK_INT >= 23) {
            return checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
        }
        return true;
    }

    private void openAppDetail() {
        try {
            Intent i = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:" + getPackageName()));
            startActivity(i);
        } catch (Exception e) {
            toast("打不开应用信息页");
        }
    }

    /** 一行「权限名 + 状态药丸」，点整行去处理。 */
    private View permRow(String label, boolean granted, View.OnClickListener click) {
        TextView v = pill(granted ? "已授权" : "未授权");
        v.setTextColor(granted ? Theme.green : Theme.amber);
        v.setOnClickListener(click);
        View r = row(label, v);
        r.setOnClickListener(click);
        return r;
    }

    private View actionRow(String label, String value, View.OnClickListener click) {
        TextView v = pill(value == null || value.length() == 0 ? "›" : value);
        v.setOnClickListener(click);
        return row(label, v);
    }

    private void checkRoot() {
        toast("正在申请 Root 权限，请在系统弹窗中点「允许」");
        new Thread(new Runnable() {
            @Override
            public void run() {
                final String state = probeRoot();
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        rootState = state;
                        boolean ok = state.startsWith("已");
                        Prefs.putBool(SettingsActivity.this, ROOT_ASKED, true);
                        Prefs.putBool(SettingsActivity.this, ROOT_OK, ok);
                        if (ok) {
                            Prefs.setOverlayOverStatusBar(SettingsActivity.this, true);
                            OverlayService.refreshTopLimit();
                        }
                        toast(state);
                        select(section);
                    }
                });
            }
        }).start();
    }

    /** su -c id，拿到 uid=0 就算已授权。 */
    private static String probeRoot() {
        Process p = null;
        try {
            p = Runtime.getRuntime().exec(new String[]{"su", "-c", "id"});
            StringBuilder out = new StringBuilder();
            java.io.BufferedReader r = new java.io.BufferedReader(
                    new java.io.InputStreamReader(p.getInputStream()));
            String line;
            while ((line = r.readLine()) != null) out.append(line);
            r.close();
            p.waitFor();
            if (out.toString().contains("uid=0")) return "已授权";
            return "未授权";
        } catch (Exception e) {
            return "无 root（su 不可用）";
        } finally {
            if (p != null) {
                try {
                    p.destroy();
                } catch (Exception ignored) {
                }
            }
        }
    }

    // ---------------- 页面：关于 ----------------

    private View pageAbout() {
        LinearLayout col = column();
        LinearLayout card = card("关于");

        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.HORIZONTAL);
        body.setGravity(Gravity.CENTER_VERTICAL);
        body.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout info = new LinearLayout(this);
        info.setOrientation(LinearLayout.VERTICAL);
        info.setLayoutParams(new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        info.addView(hintText("FastOBD " + MainActivity.VERSION + " · 车用 OBD-II 仪表"));
        info.addView(hintText("支持通道：Bluetooth SPP / BLE / WiFi(TCP) / USB 串口"));
        info.addView(hintText("数据表：" + PidTable.size() + " 项，含 Mode 01 标准 PID 与 Mode 22 三电参数"));
        info.addView(hintText("作者：浪客乄剑心"));
        body.addView(info);

        ImageView avatar = new ImageView(this);
        avatar.setImageResource(R.drawable.avatar_author);
        avatar.setScaleType(ImageView.ScaleType.FIT_CENTER);
        avatar.setBackground(round(Theme.accent, 48, Theme.stroke, 1));
        avatar.setPadding(dp(2), dp(2), dp(2), dp(2));
        LinearLayout.LayoutParams ap = new LinearLayout.LayoutParams(dp(96), dp(96));
        ap.leftMargin = dp(12);
        avatar.setLayoutParams(ap);
        avatar.setContentDescription("作者头像");
        avatar.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW,
                            Uri.parse("https://space.bilibili.com/32685113")));
                } catch (Exception e) {
                    toast("没有可用的浏览器");
                }
            }
        });
        body.addView(avatar);

        card.addView(body);
        col.addView(card);
        return wrap(col);
    }

    // ---------------- 选参数 / 小工具 ----------------

    private interface Pick {
        void onPick(int i);
    }

    private interface KeySaver {
        void save(List<String> keys);
    }

    private interface SlideCb {
        void onChange(int v);

        void onStop(int v);
    }

    private void pickKeys(String title, List<String> selected, final KeySaver saver) {
        // 悬浮栏参数按 5 大类 → 小类 → 具体项三级挑，跟主界面「换数据」一个口径；
        // 以前近百项平铺一长条，滑半天都找不到想要的那一项。
        UiDialog.pickOverlayKeys(this, selected, new UiDialog.KeysSave() {
            @Override
            public void onSave(List<String> keys) {
                saver.save(keys);
            }
        });
    }

    private void choose(String title, String[] items, int def, final Pick cb) {
        UiDialog.choose(this, title, items, def, new UiDialog.Pick() {
            @Override
            public void onPick(int i) {
                cb.onPick(i);
            }
        });
    }

    private int indexOf(String[] arr, String v) {
        for (int i = 0; i < arr.length; i++) if (arr[i].equals(v)) return i;
        return -1;
    }

    private LinearLayout column() {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(18), dp(10), dp(18), dp(18));
        return col;
    }

    private ScrollView wrap(View child) {
        final ScrollView sv = new ScrollView(this);
        // 换主题会重建页面，那一次的滚动位置存在静态字段里，这里接着用
        final int restore = pendingScrollY >= 0 ? pendingScrollY : sRestoreScroll;
        pendingScrollY = -1;
        sRestoreScroll = -1;
        sv.setFillViewport(true);
        sv.setVerticalScrollBarEnabled(false);
        // 走焦模式下焦点会落到最后一个可点项，把页面顶到最底下；这里让容器自己先吃焦点
        sv.setFocusable(true);
        sv.setDescendantFocusability(ViewGroup.FOCUS_BEFORE_DESCENDANTS);
        sv.addView(child, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        sv.post(new Runnable() {
            @Override
            public void run() {
                sv.requestFocus();
                sv.scrollTo(0, Math.max(0, restore));
            }
        });
        // 布局稳定之后再压一次，避免焦点/测量把页面顶到最底下或弹回顶部
        sv.postDelayed(new Runnable() {
            @Override
            public void run() {
                int want = Math.max(0, restore);
                if (Math.abs(sv.getScrollY() - want) > dp(4)) sv.scrollTo(0, want);
            }
        }, 350);
        return sv;
    }

    private LinearLayout card(String title) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setBackground(round(Theme.card, 14, Theme.stroke, 1));
        c.setPadding(dp(16), dp(14), dp(16), dp(14));

        TextView t = new TextView(this);
        t.setText(title);
        t.setTextColor(Theme.text);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tp.bottomMargin = dp(12);
        c.addView(t, tp);

        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cp.bottomMargin = dp(12);
        c.setLayoutParams(cp);
        return c;
    }

    private View hintCard(String title, String body) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setBackground(round(Theme.cardAlt, 14, Theme.stroke, 1));
        c.setPadding(dp(16), dp(12), dp(16), dp(12));
        TextView t = new TextView(this);
        t.setText(title);
        t.setTextColor(Theme.label);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        c.addView(t);
        TextView b = new TextView(this);
        b.setText(body);
        b.setTextColor(Theme.dim);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        b.setLineSpacing(dp(3), 1f);
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bp.topMargin = dp(6);
        c.addView(b, bp);
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cp.topMargin = dp(12);
        c.setLayoutParams(cp);
        return c;
    }

    private TextView hintText(String s) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextColor(Theme.dim);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        t.setLineSpacing(dp(3), 1f);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        p.topMargin = dp(6);
        t.setLayoutParams(p);
        return t;
    }

    private View row(String label, View control) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rp.topMargin = dp(9);
        r.setLayoutParams(rp);

        TextView l = new TextView(this);
        l.setText(label);
        l.setTextColor(Theme.label);
        l.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        l.setSingleLine(true);
        l.setEllipsize(TextUtils.TruncateAt.END);
        r.addView(l, new LinearLayout.LayoutParams(dp(118),
                ViewGroup.LayoutParams.WRAP_CONTENT));

        r.addView(control, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        return r;
    }

    /** 开 / 关 药丸，开是强调色，关是灰字。 */
    private TextView switchPill(boolean on, View.OnClickListener click) {
        TextView t = pill(on ? "开" : "关");
        t.setTextColor(on ? Theme.accent : Theme.dim);
        t.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
        t.setGravity(Gravity.CENTER);
        t.setOnClickListener(click);
        return t;
    }

    /** 设置块外框：和卡片同色，用来装滑块 / 色点。 */
    private LinearLayout settingsBox() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(14), dp(10), dp(14), dp(10));
        box.setBackground(round(Theme.cardAlt, 10, Theme.stroke, 1));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(8);
        box.setLayoutParams(lp);
        return box;
    }

    private TextView settingsHead(LinearLayout box, String title, String value) {
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);

        TextView l = new TextView(this);
        l.setText(title);
        l.setTextColor(Theme.text);
        l.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        head.addView(l, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView v = new TextView(this);
        v.setText(value);
        v.setTextColor(Theme.accent);
        v.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        v.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
        head.addView(v);
        box.addView(head);
        return v;
    }

    /** 标题 + 数值 + 滑块的组合块。 */
    private View sliderBox(String title, int min, int max, int cur, final String suffix,
                           final SlideCb cb) {
        LinearLayout box = settingsBox();
        final TextView val = settingsHead(box, title, cur + suffix);

        final int base = min;
        SeekBar seek = new SeekBar(this);
        seek.setMax(max - min);
        seek.setProgress(Math.max(0, cur - min));
        // 默认 thumb 在进度 0/100% 时会有一半画到控件外被裁掉，
        // 换成已知尺寸的圆点，并留出半个圆点的内边距，两端都能完整显示。
        int thumbDp = 14;
        GradientDrawable thumb = new GradientDrawable();
        thumb.setShape(GradientDrawable.OVAL);
        thumb.setColor(Theme.accent);
        thumb.setSize(dp(thumbDp), dp(thumbDp));
        seek.setThumb(thumb);
        int pad = dp(thumbDp / 2);
        seek.setPadding(pad, 0, pad, 0);
        try {
            seek.getProgressDrawable().setColorFilter(Theme.accent, PorterDuff.Mode.SRC_IN);
        } catch (Exception ignored) {
        }
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                int v = base + Math.max(0, progress);
                val.setText(v + suffix);
                if (fromUser) cb.onChange(v);
            }

            @Override
            public void onStartTrackingTouch(SeekBar bar) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar bar) {
                cb.onStop(base + bar.getProgress());
            }
        });
        box.addView(seek, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(34)));
        return box;
    }

    /** 三选一的分段按钮行。 */
    private View segRow(String[] names, int cur, final Pick cb) {
        LinearLayout seg = new LinearLayout(this);
        seg.setOrientation(LinearLayout.HORIZONTAL);
        final List<TextView> buttons = new ArrayList<TextView>();
        for (int i = 0; i < names.length; i++) {
            final int idx = i;
            TextView b = ghostBtn(names[i]);
            boolean on = i == cur;
            b.setTextColor(on ? 0xFF04211D : Theme.dim);
            b.setBackground(round(on ? Theme.accent : Theme.btnBg, 16, on ? 0 : Theme.stroke,
                    on ? 0 : 1));
            buttons.add(b);
            b.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    for (int j = 0; j < buttons.size(); j++) {
                        boolean on = j == idx;
                        TextView t = buttons.get(j);
                        t.setTextColor(on ? 0xFF04211D : Theme.dim);
                        t.setBackground(round(on ? Theme.accent : Theme.btnBg, 16,
                                on ? 0 : Theme.stroke, on ? 0 : 1));
                    }
                    cb.onPick(idx);
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(32), 1f);
            if (i < names.length - 1) lp.rightMargin = dp(6);
            seg.addView(b, lp);
        }
        return seg;
    }

    private LinearLayout.LayoutParams withTopMargin(int px) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = px;
        return lp;
    }

    private TextView pill(String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextColor(Theme.text);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        t.setGravity(Gravity.CENTER_VERTICAL);
        t.setPadding(dp(14), dp(11), dp(14), dp(11));
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        t.setBackground(round(Theme.cardAlt, 22, Theme.stroke, 1));
        t.setCompoundDrawablePadding(dp(8));
        return t;
    }

    private EditText input(String text, int type) {
        EditText e = new EditText(this);
        e.setText(text);
        e.setTextColor(Theme.text);
        e.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        e.setSingleLine(true);
        e.setPadding(dp(14), dp(9), dp(14), dp(9));
        e.setBackground(round(Theme.cardAlt, 22, Theme.stroke, 1));
        if (type != 0) e.setInputType(type);
        return e;
    }

    private TextView primaryBtn(String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextColor(0xFF04211D);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        t.setGravity(Gravity.CENTER);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setBackground(round(Theme.accent, 22, 0, 0));
        return t;
    }

    private TextView ghostBtn(String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextColor(Theme.text);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        t.setGravity(Gravity.CENTER);
        t.setBackground(round(Theme.btnBg, 22, Theme.stroke, 1));
        return t;
    }

    private GradientDrawable round(int fill, int radiusDp, int stroke, int strokeDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        g.setCornerRadius(dp(radiusDp));
        if (strokeDp > 0) g.setStroke(dp(strokeDp), stroke);
        return g;
    }

    private int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }
}
