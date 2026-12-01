package com.fastobd.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.graphics.PixelFormat;
import android.graphics.Point;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.hardware.display.DisplayManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Display;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.text.SimpleDateFormat;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 悬浮栏：一条可贴住状态栏的实时数据条。
 * <ul>
 *   <li>内容、图标/文字前缀、字号均由偏好决定，项数不限，放不下自动换行</li>
 *   <li>只有 FastOBD 在前台时才可拖动，其余时候窗口不接收触摸（锁定）</li>
 *   <li>贴到状态栏时高度不变，不再加内边距</li>
 * </ul>
 */
public class OverlayService extends Service {

    public static volatile boolean RUNNING = false;
    /** 应用界面是否「看得见」（前台或画中画）。悬浮栏起来时按它决定要不要锁触摸。 */
    public static volatile boolean APP_VISIBLE = false;

    private static final String CHANNEL_ID = "obd_overlay";
    private static final int NOTIFY_ID = 1001;
    private static final long FRESH_MS = 8000L;

    /**
     * 占用状态栏时用 root 执行的命令。
     * 系统状态栏是 SystemUI 的窗口、层级永远高于 TYPE_APPLICATION_OVERLAY，
     * 任何 App（包括有 root 的）都没法把窗口画到它上面；能做的只有把那一行的「内容」关掉，
     * 让系统状态栏变成一条透明空条，悬浮栏再顶到 y=0 独占这行。
     */
    private static final String TAKEOVER_ON =
            "cmd statusbar send-disable-flag system-icons clock notification-icons";
    private static final String TAKEOVER_OFF = "cmd statusbar send-disable-flag none";

    private static OverlayService instance;

    private WindowManager windowManager;
    private View bar;
    private WindowManager.LayoutParams params;
    private FlowLayout content;
    private TextView dotView;
    private TextView timeView;

    private final Map<String, TextView> valueViews = new HashMap<String, TextView>();
    private TextView waitingView;
    private final Handler handler = new Handler(Looper.getMainLooper());

    private boolean interactive = false;
    private int statusBarH;
    /** 是否「占用状态栏」：真 = 悬浮栏固定贴在屏幕最上一行，系统状态栏的时钟/图标已被关掉。 */
    private boolean takeover = false;
    /** 当前是否铺满整屏，以及上一帧的屏幕尺寸（用来发现旋转 / 分辨率变化） */
    private boolean fillWidth = true;
    private int lastScreenW;
    private int lastScreenH;

    /** 旋转屏幕 / 改分辨率后，按新的屏幕尺寸重算悬浮栏宽度和可拖动范围。 */
    private void checkDisplay() {
        int w = screenWidth();
        int h = screenHeight();
        if (w == lastScreenW && h == lastScreenH) return;
        lastScreenW = w;
        lastScreenH = h;
        statusBarH = statusBarHeight();
        applyWidthLimit();
        clampParams();
        try {
            windowManager.updateViewLayout(bar, params);
        } catch (Exception ignored) {
        }
    }

    private final Runnable ticker = new Runnable() {
        @Override
        public void run() {
            refresh();
            checkDisplay();
            handler.postDelayed(this, 400L);
        }
    };

    /** 主界面 onResume/onPause 调用：只有应用在前台时悬浮栏才可拖动。 */
    public static void setInteractive(final boolean on) {
        final OverlayService s = instance;
        if (s == null) return;
        s.handler.post(new Runnable() {
            @Override
            public void run() {
                s.applyInteractive(on);
            }
        });
    }

    /** 只重算宽度 / 对齐 / 背景，不重建数据项（拖滑块时用，避免每帧重建整条）。 */
    public static void reloadLayout() {
        final OverlayService s = instance;
        if (s == null) return;
        s.handler.post(new Runnable() {
            @Override
            public void run() {
                s.applyWidthLimit();
            }
        });
    }

    /** 配置变更后刷新内容。 */
    public static void reloadConfig() {
        final OverlayService s = instance;
        if (s == null) return;
        s.handler.post(new Runnable() {
            @Override
            public void run() {
                Theme.apply(s);
                s.buildContent();
                s.applyStyle();
                s.applyWidthLimit();
                s.refresh();
            }
        });
    }

    /** 「占用状态栏」开关变了：重设位置、通知 SystemUI 关/开状态栏内容。 */
    public static void reloadTakeover() {
        final OverlayService s = instance;
        if (s == null) return;
        s.handler.post(new Runnable() {
            @Override
            public void run() {
                s.applyTakeover();
            }
        });
    }

    private void applyTakeover() {
        boolean on = Prefs.overlayTakeoverStatusBar(this);
        takeover = on;
        RootShell.exec(on ? TAKEOVER_ON : TAKEOVER_OFF);
        if (params == null || bar == null) return;
        if (on) {
            params.y = 0;
        } else {
            statusBarH = statusBarHeight();
            params.y = Math.max(minY(), Prefs.getInt(this, Prefs.K_OVERLAY_Y, statusBarH));
        }
        applyWidthLimit();
        try {
            windowManager.updateViewLayout(bar, params);
        } catch (Exception ignored) {
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        instance = this;
        Theme.apply(this);
        statusBarH = statusBarHeight();
        takeover = Prefs.overlayTakeoverStatusBar(this);
        startForegroundCompat();
        buildBar();
        lastScreenW = screenWidth();
        lastScreenH = screenHeight();
        RUNNING = true;
        if (takeover) RootShell.exec(TAKEOVER_ON);
        handler.post(ticker);
    }

    private int dp(float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v,
                getResources().getDisplayMetrics()));
    }

    /**
     * 系统屏幕宽高 —— 不是应用当前窗口的大小。
     * 应用跑在画中画 / 自由窗口 / 第三方桌面里时，Resources 的分辨率只是那个小窗口，
     * 拿它当基准悬浮栏就会跟着窗口缩水；这里问 WindowManager 要它所在 display 的真实尺寸。
     */
    private int screenWidth() {
        Point p = realDisplaySize();
        int real = p != null ? p.x : 0;
        int res = getResources().getDisplayMetrics().widthPixels;
        // 有些车机 / 第三方桌面会把应用的 Resources 配置成「当前窗口尺寸」，
        // 拿它当屏宽会把悬浮栏缩成一小块。取两者较大的那个，永远按整块屏幕算。
        return Math.max(real, res);
    }

    private int screenHeight() {
        Point p = realDisplaySize();
        int real = p != null ? p.y : 0;
        int res = getResources().getDisplayMetrics().heightPixels;
        return Math.max(real, res);
    }

    private Point realDisplaySize() {
        try {
            if (windowManager == null) {
                windowManager = (WindowManager) getSystemService(Context.WINDOW_SERVICE);
            }
            Display d = windowManager == null ? null : windowManager.getDefaultDisplay();
            if (d == null) {
                DisplayManager dm = (DisplayManager) getSystemService(Context.DISPLAY_SERVICE);
                d = dm == null ? null : dm.getDisplay(Display.DEFAULT_DISPLAY);
            }
            if (d != null) {
                Point p = new Point();
                d.getRealSize(p);
                if (p.x > 0 && p.y > 0) return p;
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    /** 悬浮栏宽度：整屏 = 屏宽；比例 0 = 按内容自适应（wrap_content）；其余按屏宽百分比。 */
    private int targetWidthPx() {
        int sw = screenWidth();
        if (Prefs.overlayFullWidth(this)) return sw;
        int pct = Prefs.overlayWidthPercent(this);
        if (pct <= 0) return ViewGroup.LayoutParams.WRAP_CONTENT;
        int w = Math.round(sw * pct / 100f);
        return Math.max(1, Math.min(sw, w));
    }

    /** 水平定位：整屏用 LEFT 贴边；自定义宽度按「靠左 / 正中 / 靠右」走 gravity。 */
    private int horizontalGravity() {
        if (Prefs.overlayFullWidth(this)) return Gravity.LEFT;
        int a = Prefs.overlayAlign(this);
        if (a == 0) return Gravity.LEFT;
        if (a == 2) return Gravity.RIGHT;
        return Gravity.CENTER_HORIZONTAL;
    }

    private int statusBarHeight() {
        int id = getResources().getIdentifier("status_bar_height", "dimen", "android");
        int h = id > 0 ? getResources().getDimensionPixelSize(id) : dp(24);
        return h > 0 ? h : dp(24);
    }

    private float scale() {
        // 百分比字号 70~200，转成倍率
        return Prefs.overlayScalePercent(this) / 100f;
    }

    private void buildBar() {
        windowManager = (WindowManager) getSystemService(Context.WINDOW_SERVICE);

        content = new FlowLayout(this);
        content.setVertical(Prefs.overlayOrient(this) == 1);
        content.setGap(dp(2), dp(2));
        content.setPadding(dp(10), dp(5), dp(10), dp(5));
        fillWidth = Prefs.overlayFullWidth(this);
        applyBackground();

        int flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;

        params = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                        ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                        : WindowManager.LayoutParams.TYPE_PHONE,
                flags,
                PixelFormat.TRANSLUCENT);
        params.gravity = Gravity.TOP | Gravity.LEFT;

        // 可以拖到屏幕上任何地方，横竖位置都记住；从没拖过才按「对齐方式」摆一次
        int savedY = Prefs.getInt(this, Prefs.K_OVERLAY_Y, statusBarH);
        params.x = restoredX();
        params.y = takeover ? 0 : Math.max(minY(), savedY);

        content.setOnTouchListener(new View.OnTouchListener() {
            private float downX;
            private float downY;
            private int startY;
            private int startX;
            private boolean dragging;

            @Override
            public boolean onTouch(View v, MotionEvent event) {
                switch (event.getAction()) {
                    case MotionEvent.ACTION_DOWN:
                        downX = event.getRawX();
                        downY = event.getRawY();
                        startY = params.y;
                        startX = params.x;
                        dragging = false;
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        float dx = event.getRawX() - downX;
                        float dy = event.getRawY() - downY;
                        if (!dragging && (Math.abs(dx) > dp(4) || Math.abs(dy) > dp(4))) {
                            dragging = true;
                            content.setAlpha(0.85f);
                        }
                        if (dragging) {
                            if (takeover) return true;   // 占用状态栏时固定在最上一行，不跟手
                            params.x = startX + (int) dx;
                            params.y = startY + (int) dy;
                            clampParams();
                            try {
                                windowManager.updateViewLayout(bar, params);
                            } catch (IllegalArgumentException ignored) {
                            }
                        }
                        return true;
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        content.setAlpha(1f);
                        if (dragging && !takeover) {
                            // 靠近顶部就吸附，高度保持不变（允许贴到状态栏时吸附到 0）
                            if (params.y < minY() + dp(18)) params.y = minY();
                            clampParams();
                            try {
                                windowManager.updateViewLayout(bar, params);
                            } catch (IllegalArgumentException ignored) {
                            }
                            Prefs.putInt(OverlayService.this, Prefs.K_OVERLAY_Y, params.y);
                            Prefs.putInt(OverlayService.this, Prefs.K_OVERLAY_X, params.x);
                        }
                        return true;
                    default:
                        return dragging;
                }
            }
        });

        bar = content;
        buildContent();
        applyWidthLimit();
        // 首次 addView 就带上正确的触摸标志：应用不可见时别抢触摸。
        // （addView 之后立刻 updateViewLayout 往往还没 attached，改了也不生效）
        interactive = APP_VISIBLE;
        if (locked() || takeover) params.flags |= WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
        content.setAlpha(1f);
        try {
            windowManager.addView(bar, params);
        } catch (Exception e) {
            stopSelf();
            return;
        }
        handler.post(new Runnable() {
            @Override
            public void run() {
                applyInteractive(APP_VISIBLE);
            }
        });
    }

    private void applyStyle() {
        if (content == null) return;
        applyBackground();
        if (dotView != null) dotView.setTextColor(Theme.accent);
        if (timeView != null) timeView.setTextColor(timeColor());
        if (params != null) applyInteractive(interactive);
    }

    /**
     * 按偏好设置窗口宽度与位置：整屏 / 自定义宽度，靠左 / 正中 / 靠右。
     * 窗口宽度写死成像素值、视图最小宽度也等于它，
     * 数据项多少都不会缩成一小块。
     */
    private void applyWidthLimit() {
        if (content == null || params == null) return;
        fillWidth = Prefs.overlayFullWidth(this);
        content.setVertical(Prefs.overlayOrient(this) == 1);
        int w = targetWidthPx();
        boolean autoWidth = w == ViewGroup.LayoutParams.WRAP_CONTENT;
        params.width = w;
        params.gravity = Gravity.TOP | Gravity.LEFT;
        clampParams();
        // 比例 0：按最宽数据收紧。但「圆点+时间」这一行也要完整显示，
        // 给个容纳它的下限，免得窗口窄到时间被截成「1…」。
        content.setScreenWidthPx(autoWidth ? 0 : w);
        content.setMinWidthPx(autoWidth
                ? Math.min(dp(104), screenWidth()) : w);
        content.setMaxWidthPx(0);
        // 整屏时窗口铺满两端，靠左/居中/靠右改成控制「内容」在行内的位置，
        // 这样数据可以让开状态栏右侧的时间 / WiFi / 电量图标。
        content.setRowAlign(fillWidth ? Prefs.overlayAlign(this) : 0);
        applyBackground();
        if (bar != null && windowManager != null && bar.isAttachedToWindow()) {
            try {
                windowManager.updateViewLayout(bar, params);
            } catch (IllegalArgumentException ignored) {
            }
        }
    }

    /** 背景底色：透明度可调，全透明时连 1px 边框一起隐藏；整屏模式不要边框。 */
    private void applyBackground() {
        if (content == null) return;
        int t = Prefs.overlayBgTransparency(this);
        int alpha = Math.round(255f * (100 - t) / 100f);
        int base = Theme.dark ? 0x0A1016 : 0xFFFFFF;
        GradientDrawable d = new GradientDrawable();
        d.setColor((alpha << 24) | base);
        // 铺满屏幕时两端贴边，圆角改为直角，避免屏幕边缘出现被切掉的弧
        d.setCornerRadius(fillWidth ? 0 : dp(16));
        // 整屏时用户可能把内容靠左/靠右让开状态栏图标，这时候再画一圈边框就很碍眼
        if (t < 100 && !fillWidth) {
            d.setStroke(dp(1), Theme.dark ? 0x5535E0C8 : 0x442560C4);
        }
        content.setBackground(d);
    }

    /** 按偏好重建所有数据项（图标 / 文字 / 不显示前缀）。 */
    private void buildContent() {
        if (content == null) return;
        content.removeAllViews();
        valueViews.clear();
        waitingView = null;
        timeView = null;

        dotView = new TextView(this);
        dotView.setText("●");
        dotView.setTextColor(Theme.accent);
        dotView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9f * Math.max(0.9f, scale()));
        dotView.setIncludeFontPadding(false);
        dotView.setGravity(Gravity.CENTER);
        dotView.setPadding(dp(3), 0, dp(4), 0);

        boolean vertical = Prefs.overlayOrient(this) == 1;
        boolean showTime = Prefs.overlayShowTime(this);
        if (!showTime) {
            // 不选时间：状态圆点单独占一行（横向时就是行首，竖向时是完整一行）
            content.addView(dotView);
        } else {
            timeView = new TextView(this);
            // 时间跟数据数值一样大（数值在 makeItem 里是 12.5f * scale），
            // 以前固定 11sp 看着比下面的 rpm / °C 小一圈
            timeView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f * Math.max(0.9f, scale()));
            timeView.setIncludeFontPadding(false);
            timeView.setGravity(Gravity.CENTER_VERTICAL);
            timeView.setTextColor(timeColor());
            timeView.setText(nowTime());
            // 宽度自适应（0%）时窗口很窄，时间不能折成竖排，宁可省略也保持一行
            timeView.setSingleLine(true);
            timeView.setEllipsize(android.text.TextUtils.TruncateAt.END);
            if (vertical) {
                // 竖向：连接状态 + 时间同一行，用一个横向小条作为一个「整行」交给 FlowLayout
                LinearLayout status = new LinearLayout(this);
                status.setOrientation(LinearLayout.HORIZONTAL);
                status.setGravity(Gravity.CENTER_VERTICAL);
                status.addView(dotView, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                status.addView(timeView, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                content.addView(status);
            } else {
                // 横向：圆点 + 时间跟在行首，数据继续往后排
                content.addView(dotView);
                content.addView(timeView);
            }
        }

        String mode = Prefs.overlayMode(this);
        float sc = scale();
        for (String key : Prefs.overlayKeys(this)) {
            Pid p = PidTable.byKey(key);
            if (p == null) continue;
            content.addView(makeItem(p, mode, sc));
        }
        if (content.getChildCount() == 1) {
            TextView empty = new TextView(this);
            empty.setText("未选择显示项");
            empty.setTextColor(Theme.dim);
            empty.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
            content.addView(empty);
        }
        refresh();
    }

    private View makeItem(Pid p, String mode, float sc) {
        LinearLayout item = new LinearLayout(this);
        item.setOrientation(LinearLayout.HORIZONTAL);
        item.setGravity(Gravity.CENTER_VERTICAL);
        item.setPadding(dp(3), 0, dp(3), 0);

        if ("icon".equals(mode)) {
            ImageView icon = new ImageView(this);
            icon.setImageResource(p.icon);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    Math.round(dp(13) * sc), Math.round(dp(13) * sc));
            lp.rightMargin = dp(3);
            item.addView(icon, lp);
        } else if ("text".equals(mode)) {
            TextView label = new TextView(this);
            label.setText(p.shortName);
            label.setTextColor(prefixColor());
            label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f * sc);
            label.setPadding(0, 0, dp(3), 0);
            item.addView(label);
        }

        TextView value = new TextView(this);
        value.setText("--");
        value.setTextColor(valueColor());
        value.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
        value.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f * sc);
        value.setIncludeFontPadding(false);
        item.addView(value);

        if (p.unit.length() > 0) {
            TextView unit = new TextView(this);
            unit.setText(p.unit);
            unit.setTextColor(unitColor());
            unit.setTextSize(TypedValue.COMPLEX_UNIT_SP, 8.5f * sc);
            unit.setPadding(dp(2), 0, 0, 0);
            item.addView(unit);
        }
        valueViews.put(p.key, value);
        return item;
    }

    /** 数值颜色：自定义色 > 预设色 > 跟随主题。 */
    private int valueColor() {
        int custom = Prefs.uiColor(this, Prefs.K_OV_TEXT_CUSTOM);
        if (custom != 0) return custom;
        int c = Theme.overlayColor(Prefs.overlayTextColorIndex(this));
        return c != 0 ? c : Theme.text;
    }

    /** 单位颜色：同样没选就跟随主题的次要文字色。 */
    private int unitColor() {
        int custom = Prefs.uiColor(this, Prefs.K_OV_UNIT_CUSTOM);
        if (custom != 0) return custom;
        int c = Theme.overlayColor(Prefs.overlayUnitColorIndex(this));
        return c != 0 ? c : Theme.dim;
    }

    /** 纯文字前缀的颜色：默认纯黑，可在设置里换成其他明亮色或任意自定义色。 */
    private int prefixColor() {
        int custom = Prefs.uiColor(this, Prefs.K_OV_PREFIX_CUSTOM);
        if (custom != 0) return custom;
        int c = Theme.overlayColor(Prefs.overlayPrefixColorIndex(this));
        return c != 0 ? c : Theme.dim;
    }

    /** 时间颜色：自定义色 > 预设色 > 跟随主题（次要文字色）。 */
    private int timeColor() {
        int custom = Prefs.uiColor(this, Prefs.K_OV_TIME_CUSTOM);
        if (custom != 0) return custom;
        int c = Theme.overlayColor(Prefs.overlayTimeColorIndex(this));
        return c != 0 ? c : Theme.dim;
    }

    /** 当前时间，24 小时制显示到秒。 */
    private static String nowTime() {
        return new SimpleDateFormat("HH:mm:ss", Locale.getDefault())
                .format(new java.util.Date());
    }

    private void applyInteractive(boolean on) {
        interactive = on;
        if (bar == null || params == null || windowManager == null) return;
        if (!bar.isAttachedToWindow()) return;
        // 没被锁就一直可拖 —— 包括在别的应用上面，这是「任意地方都能拖」的意思
        boolean touch = !locked() && !takeover;
        if (touch) {
            params.flags &= ~WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
        } else {
            params.flags |= WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
        }
        content.setAlpha(touch || takeover ? 1f : 0.94f);
        try {
            windowManager.updateViewLayout(bar, params);
        } catch (IllegalArgumentException ignored) {
        }
    }

    @Override
    public void onConfigurationChanged(android.content.res.Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        handler.post(new Runnable() {
            @Override
            public void run() {
                statusBarH = statusBarHeight();
                if (takeover) RootShell.exec(TAKEOVER_ON);   // SystemUI 重启后禁用标记会清空，补一次
                applyWidthLimit();
                clampParams();
                try {
                    windowManager.updateViewLayout(bar, params);
                } catch (Exception ignored) {
                }
            }
        });
    }

    /**
     * 纵向最小位置 = 状态栏下沿。
     * 状态栏是系统窗口，层级永远高于 TYPE_APPLICATION_OVERLAY：
     * 把条拖到 y=0 让它盖住状态栏，触摸事件会先被状态栏吃掉，
     * 表现就是「悬浮栏点了没反应」。所以这里不再允许盖住状态栏，
     * 这个开关改成「贴紧状态栏 / 往下让 8dp」。
     */
    private int minY() {
        // 占用状态栏时系统状态栏那一行已经空了，悬浮栏可以直接顶到屏幕最上沿
        if (takeover) return 0;
        int base = Math.max(statusBarH, 0);
        return Prefs.overlayOverStatusBar(this) ? base : base + dp(8);
    }

    private void clampParams() {
        int screenH = screenHeight();
        int screenW = screenWidth();
        int barH = bar == null ? 0 : bar.getHeight();
        int barW = bar == null ? 0 : bar.getWidth();
        if (params.width > 0) barW = params.width;
        int minY = minY();
        int maxY = Math.max(minY, screenH - barH);
        if (takeover) {
            params.y = 0;
            return;
        }
        if (barW > 0) {
            int maxX = Math.max(0, screenW - barW);
            if (params.x > maxX) params.x = maxX;
            if (params.x < 0) params.x = 0;
        }
        if (params.y > maxY) params.y = maxY;
        if (params.y < minY) params.y = minY;
    }


    /** 没拖过就用设置里的对齐方式算个初始横坐标；拖过就用记住的。 */
    private int restoredX() {
        int x = Prefs.getInt(this, Prefs.K_OVERLAY_X, -1);
        if (x >= 0) return x;
        int sw = screenWidth();
        int w = targetWidthPx();
        if (w <= 0) w = Math.min(dp(140), sw);   // wrap_content 时先按估宽定位，后面会 clamp
        int a = Prefs.overlayAlign(this);
        if (a == 1) return Math.max(0, (sw - w) / 2);
        if (a == 2) return Math.max(0, sw - w);
        return 0;
    }

    /** 锁了就完全穿透：钉在原位，触摸直接落到下面的应用上。 */
    private boolean locked() {
        return Prefs.getBool(this, Prefs.K_OVERLAY_LOCK, false);
    }

    /** 设置里改了「锁定位置」后调用。 */
    public static void reloadTouch() {
        final OverlayService s = instance;
        if (s == null) return;
        s.handler.post(new Runnable() {
            @Override
            public void run() {
                s.applyInteractive(true);
            }
        });
    }

    /** 设置里改了「覆盖状态栏」后，重新夹紧位置。 */
    public static void refreshTopLimit() {
        final OverlayService s = instance;
        if (s == null) return;
        s.handler.post(new Runnable() {
            @Override
            public void run() {
                s.clampParams();
                try {
                    s.windowManager.updateViewLayout(s.bar, s.params);
                } catch (Exception ignored) {
                }
            }
        });
    }

    private void refresh() {
        if (timeView != null) {
            String t = nowTime();
            if (!t.equals(timeView.getText().toString())) timeView.setText(t);
            timeView.setTextColor(timeColor());
        }
        if (valueViews.isEmpty()) return;
        boolean fresh = ObdDataStore.fresh(FRESH_MS);
        if (dotView != null) dotView.setTextColor(fresh ? Theme.accent : Theme.amber);
        if (!fresh) {
            // 没有数据时只留一行提示，避免一屏 "--" 显得杂乱
            if (waitingView == null) {
                for (TextView tv : valueViews.values()) {
                    if (tv.getParent() != null) ((View) tv.getParent()).setVisibility(View.GONE);
                }
                waitingView = new TextView(this);
                waitingView.setText("FastOBD  等待数据");
                waitingView.setTextColor(Theme.dim);
                waitingView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f * scale());
                content.addView(waitingView);
            }
            return;
        }
        if (waitingView != null) {
            content.removeView(waitingView);
            waitingView = null;
            for (TextView tv : valueViews.values()) {
                if (tv.getParent() != null) ((View) tv.getParent()).setVisibility(View.VISIBLE);
            }
        }
        for (Map.Entry<String, TextView> e : valueViews.entrySet()) {
            Pid p = PidTable.byKey(e.getKey());
            if (p == null) continue;
            Float v = fresh ? ObdDataStore.find(e.getKey()) : null;
            e.getValue().setText(v == null ? "--" : p.format(v));
        }
    }

    private void startForegroundCompat() {
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && nm != null) {
            NotificationChannel channel = new NotificationChannel(CHANNEL_ID, "OBD 悬浮栏",
                    NotificationManager.IMPORTANCE_LOW);
            channel.setShowBadge(false);
            nm.createNotificationChannel(channel);
        }
        Notification.Builder builder;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            builder = new Notification.Builder(this, CHANNEL_ID);
        } else {
            builder = new Notification.Builder(this);
        }
        Notification notification = builder
                .setContentTitle("OBD 悬浮栏运行中")
                .setContentText("在本应用界面内可拖动，离开后自动锁定")
                .setSmallIcon(R.drawable.ic_stat)
                .setOngoing(true)
                .build();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFY_ID, notification,
                    android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
        } else {
            startForeground(NOTIFY_ID, notification);
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        return START_STICKY;
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onDestroy() {
        // 关掉悬浮栏时把系统状态栏的时钟/图标放回来，别把用户的界面留在「空状态栏」上
        if (takeover) {
            takeover = false;
            RootShell.exec(TAKEOVER_OFF);
        }
        RUNNING = false;
        instance = null;
        handler.removeCallbacks(ticker);
        if (windowManager != null && bar != null) {
            try {
                windowManager.removeView(bar);
            } catch (Exception ignored) {
            }
        }
        bar = null;
        super.onDestroy();
    }
}
