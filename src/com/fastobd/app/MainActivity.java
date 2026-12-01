package com.fastobd.app;

import android.Manifest;
import android.app.Activity;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.content.BroadcastReceiver;
import android.content.ClipData;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextPaint;
import android.text.TextUtils;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.util.Log;
import android.util.TypedValue;
import android.view.DragEvent;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 主界面：全参数卡片墙。
 * 布局随窗口宽度自适应（车机全屏 / 桌面画中画小窗），支持分组筛选与长按拖动排序。
 */
public class MainActivity extends Activity {

    static final String VERSION = "0.9.38";

    private static final int REQ_BT = 41;
    private static final int REQ_ENABLE = 42;
    /** root 授权结果缓存：避免每次启动都弹出授权框，又能在已授权时静默复查。 */
    private static final String K_ROOT_OK = "root_ok";
    private static final String K_ROOT_ASKED = "root_asked";

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final StringBuilder logBuffer = new StringBuilder(4096);
    private final Map<String, TextView> valueViews = new LinkedHashMap<String, TextView>();
    /** 非自适应样式（圆表/尺子/文字/曲线）的值更新回调，键与 valueViews 一致。 */
    private final Map<String, CardPaint.Sink> sinks = new HashMap<String, CardPaint.Sink>();
    /** 单卡样式/颜色/字号覆盖，重建网格时一次性从 Prefs 读出来。 */
    private Map<String, CardPrefs.Ov> cardOvs = new HashMap<String, CardPrefs.Ov>();
    /** 上一次画屏用的显示方式，切了就要重建网格。 */
    private int appliedStyle = -1;
    /** 每张卡片右上角的关闭按钮，长按卡片时才显示。 */
    private final Map<String, TextView> closeViews = new HashMap<String, TextView>();
    /** 当前显示着关闭按钮的卡片 key；null 表示没有。 */
    private String cardEditKey;
    private final Map<String, Float> lastValues = new HashMap<String, Float>();
    private final Set<String> supportedKeys = new HashSet<String>();

    private LinearLayout gridBox;
    private ScrollView scrollView;
    private LinearLayout bottomBar;
    private TextView statusView;
    private TextView logView;
    private ScrollView logScroll;
    private TextView overlayButton;
    private TextView dataButton;
    private TextView speedButton;
    private TextView dtcButton;
    /** 数据源是否真的连上了 ECU；测速/检测按钮的可用状态看它。 */
    private boolean linkReady;

    // 给测速页取用的实时快照（OBD 车速 / 转速）。测速页是另一个 Activity，
    // 拿不到这里的 listener，所以用静态字段转发一手；linkAt 用来判断数据是不是新鲜的。
    static volatile float linkSpeed = Float.NaN;
    static volatile float linkRpm = Float.NaN;
    static volatile long linkAt;
    static volatile boolean linkMock;
    /**
     * 用户在底部栏开了模拟：进检测页时本页为了腾串口会把数据源停掉（linkMock 归 false），
     * 但「现在是模拟」这件事得留着，检测页要据此显示粉色标记并生成演示故障码。
     */
    static volatile boolean mockFlag;
    /** 底部栏第一行的流式布局（logo + 标题 + 状态胶囊 + 6 个操作按钮）。 */
    private FlowLayout barRow;
    private final List<TextView> barChips = new ArrayList<TextView>();
    /** 折成 3+3 时装按钮的两行容器；窗口变宽后要连按钮一起收回一长条。 */
    private final List<LinearLayout> splitBarRows = new ArrayList<LinearLayout>();
    private boolean barSplit;
    /** 上次写进偏好的实际列数，避免每次布局都写 SharedPreferences。 */
    private int rememberedGridN = -1;
    private int rememberedGridCols = -1;
    private boolean rememberedGridLand = true;
    private int rememberedGridW = -1;
    private int rememberedGridH = -1;
    private boolean rememberedGridBar;
    /** 主界面已应用的显示偏好：从设置页返回时对比，变了才重建。 */
    private boolean appliedLight;
    private boolean appliedShowBar;
    /** 上次是否显示卡片来源角标。 */
    private boolean appliedShowSource;
    /** 上次应用的主界面格数（0 = 自动），从设置页回来时对比。 */
    private int appliedGridCount;
    private int appliedGridCols;
    /** 上次应用的数值字号设置：从设置页回来时对比，变了就重排卡片。 */
    private long appliedFontSig;
    /** 主界面配色签名：设置页改完颜色回来一比对就知道要不要重建。 */
    private long appliedColorSig;

    private DataSource current;
    private boolean mockMode;

    private List<String> order = new ArrayList<String>();
    private boolean supportedOnly;
    private boolean compact;
    private int columns = 6;
    private int cellHeight = 80;
    /** 卡片实际宽高（px）：按可视面积算出来，卡片内容照这个尺寸铺满。 */
    private int lastGridW;
    private int lastGridH;
    private int cellHeightPx;
    private int cellWidthPx;
    private float cardScale = 1f;
    /** 四个元素（图标 / 名称 / 数值 / 单位）的手动绝对字号：0 = 自适应。 */
    private int iconDp;
    private int nameSpManual;
    private int valueSpManual;
    private int unitSpManual;
    /** 「一致」：固定层级，所有卡片共用一套字号。 */
    private boolean uniformFont;
    /** 每格的数值字号上限 / 单位比例 / 可用宽度 / 颜色，用来把数字铺满格子。 */
    private final HashMap<String, CardText> cardTexts = new HashMap<String, CardText>();
    private final TextPaint measurePaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);

    /** 与一个卡片数值相关的度量参数。 */
    private static final class CardText {
        final float wantSp;
        final float unitRatio;
        final int maxW;
        final int color;
        /** 单位颜色：单卡设过就用单卡的，否则跟主题。 */
        final int unitColor;
        /** true = 自适应：数值按本卡宽度收窄；false = 手动/一致：统一字号、超长省略。 */
        final boolean autoFit;

        CardText(float wantSp, float unitRatio, int maxW, int color, int unitColor,
                 boolean autoFit) {
            this.wantSp = wantSp;
            this.unitRatio = unitRatio;
            this.maxW = maxW;
            this.color = color;
            this.unitColor = unitColor;
            this.autoFit = autoFit;
        }
    }
    private int layoutBucket = -1;
    private boolean rebuildLock;

    private String rootState = "未检测";

    private String statusText = "待机";
    private String sourceText = "未连接";

    // 蓝牙
    private BluetoothAdapter adapter;
    private BroadcastReceiver btReceiver;
    private boolean discoveryOn;
    private boolean autoRun;
    private boolean userInitiated;

    // 连接看护：连不上时 root 下重启蓝牙强制重连一次；连上后掉线则静默重连。
    private boolean wantConnected;      // 当前是否期望保持连接（用户主动停止时为 false）
    private boolean btEverConnected;    // 本次尝试是否成功连上过（用于区分「没连上」和「连上又断」）
    private boolean btRestartTried;     // 本次会话是否已重启过蓝牙，避免反复重启
    private int reconnectTries;
    /** 从测速/检测页返回后要自动把实时采样接回来。 */
    private boolean pendingReconnect;
    /** 当前实例的弱引用：CAN 监听页要独占串口时就从这里把采样停掉。 */
    private static java.lang.ref.WeakReference<MainActivity> INST;

    /**
     * 把独占的串口让出去（CAN 监听页进来时调用）。
     * 停掉当前采样并标记 pendingReconnect，回到本页 onResume 会自动重连。
     */
    public static void yieldBus() {
        MainActivity m = INST == null ? null : INST.get();
        if (m == null) return;
        m.pendingReconnect = true;
        m.wantConnected = false;
        m.ui.removeCallbacks(m.reconnectRunnable);
        m.stopSource();
        m.setStatus("CAN 监听着，采样已暂停");
        m.appendLog("INFO 串口交给 CAN 监听页，回来自动重连");
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        INST = new java.lang.ref.WeakReference<MainActivity>(this);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        Theme.apply(this);

        supportedOnly = Prefs.getBool(this, Prefs.K_ONLY_SUPPORTED, true);
        order = Prefs.order(this);
        setContentView(buildUi());

        appendLog("INFO FastOBD " + VERSION + " · 数据表 " + PidTable.size() + " 项");
        autoProbeRootOnLaunch();
        restoreOverlaySoon();

        ui.postDelayed(new Runnable() {
            @Override
            public void run() {
                autoConnect();
            }
        }, 400);

        if (getIntent() != null && getIntent().getBooleanExtra("overlay_config", false)) {
            ui.postDelayed(new Runnable() {
                @Override
                public void run() {
                    showOverlayConfig();
                }
            }, 700);
        }
        handleCmd(getIntent());
    }

    /** 从全屏设置页发过来的指令：connect / disconnect。 */
    private void handleCmd(Intent intent) {
        if (intent == null) return;
        if (intent.getBooleanExtra("disconnect", false)) {
            stopSource();
            setStatus("已断开");
            appendLog("INFO 已断开数据源");
            intent.removeExtra("disconnect");
            return;
        }
        if (intent.getBooleanExtra("connect", false)) {
            intent.removeExtra("connect");
            ui.postDelayed(new Runnable() {
                @Override
                public void run() {
                    connectByPrefs();
                }
            }, 350);
            return;
        }
        if (intent.getBooleanExtra("mock", false)) {
            intent.removeExtra("mock");
            ui.postDelayed(new Runnable() {
                @Override
                public void run() {
                    toggleData();
                }
            }, 350);
            return;
        }
        if (intent.getBooleanExtra("scan", false)) {
            intent.removeExtra("scan");
            ui.postDelayed(new Runnable() {
                @Override
                public void run() {
                    startScan();
                }
            }, 350);
        }
    }

    /** 按设置页里选的通道（SPP / BLE / WiFi / USB）连接。 */
    private void connectByPrefs() {
        if (!Conn.ready(this)) {
            setStatus("还没配置转接器");
            appendLog("WARN 设置里还没填转接器位址");
            openSettings();
            return;
        }
        autoRun = true;
        wantConnected = true;
        btEverConnected = false;
        reconnectTries = 0;
        String label = Conn.describe(this);
        appendLog("LINK " + Conn.typeName(Prefs.connType(this)) + " " + label);
        setStatus("连接中 " + label);
        startSource(new Elm327Client(Conn.build(this),
                Prefs.getBool(this, Prefs.K_EV_PROBE, false), Prefs.vehProto(this),
                0, visibleKeys()));
    }

    private void openSettings() {
        try {
            startActivity(new Intent(this, SettingsActivity.class));
        } catch (Exception e) {
            Toast.makeText(this, "无法打开设置", Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (intent != null && intent.getBooleanExtra("overlay_config", false)) {
            ui.postDelayed(new Runnable() {
                @Override
                public void run() {
                    showOverlayConfig();
                }
            }, 300);
        }
        handleCmd(intent);
    }

    @Override
    protected void onStart() {
        super.onStart();
        // 画中画里 Activity 只到 started 状态、不会 resume，但它确实还看得见，
        // 悬浮栏得算「应用可见」，否则拉起来就锁死触摸。
        OverlayService.APP_VISIBLE = true;
    }

    @Override
    protected void onResume() {
        super.onResume();
        ui.removeCallbacks(lockOverlayCheck);
        // 只有在本应用界面里，悬浮栏才允许拖动
        OverlayService.APP_VISIBLE = true;
        OverlayService.setInteractive(true);
        // 设置页是另一个 Activity：主题 / 底部栏在那里改完后本页不会被重建，
        // 回到这里必须自己比对偏好并刷新，否则看到的还是旧配色和旧工具栏。
        syncDisplayPrefs();
        syncSensors();
        // 从测速 / 检测页回来：那两页为了独占串口把采样停了，这里接回来
        if (pendingReconnect && current == null) {
            pendingReconnect = false;
            ui.postDelayed(new Runnable() {
                @Override
                public void run() {
                    if (current != null) return;
                    autoRun = false;
                    userInitiated = true;
                    autoConnect();
                }
            }, 700L);
        }
        // 有些桌面（野菜桌面）缩放窗口时只改 Surface、不重发配置，
        // 回到前台时再按真实像素兜一次底。
        ui.postDelayed(gridRecheck, 80);
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) ui.postDelayed(gridRecheck, 80);
    }

    @Override
    protected void onPause() {
        // 画中画（pinned）里 Activity 同样是 paused，但用户还看得见、还要拖悬浮栏，
        // 所以不能立刻锁死触摸。等 300ms 再判断：进了 PiP 就继续可点，
        // 真的切到别的应用才恢复到「不可点击」。
        ui.postDelayed(lockOverlayCheck, 300);
        // 界面不在前台就不采传感器，回到前台 onResume 会重新接上
        ui.removeCallbacks(sensorTick);
        if (sensorBound) {
            sensorBound = false;
            PhoneSensors.get().stop();
        }
        super.onPause();
    }

    private final Runnable lockOverlayCheck = new Runnable() {
        @Override
        public void run() {
            if (isFinishing()) return;
            if (inPip || isInPipMode()) return;   // 画中画：保持可拖动
            if (hasWindowFocus()) return;         // 已经回到前台
            OverlayService.APP_VISIBLE = false;
            OverlayService.setInteractive(false);
        }
    };

    private boolean inPip;

    @Override
    public void onPictureInPictureModeChanged(boolean isInPictureInPictureMode) {
        // API 24 / 25 走这个版本，API 26+ 走带 Configuration 的那个
        super.onPictureInPictureModeChanged(isInPictureInPictureMode);
        inPip = isInPictureInPictureMode;
        OverlayService.APP_VISIBLE = true;
        OverlayService.setInteractive(true);
    }

    @Override
    public void onPictureInPictureModeChanged(boolean isInPictureInPictureMode,
                                              android.content.res.Configuration newConfig) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig);
        inPip = isInPictureInPictureMode;
        // 进出画中画都刷新一次：进去要保证能点，出来继续能点
        OverlayService.APP_VISIBLE = true;
        OverlayService.setInteractive(true);
    }

    /**
     * 窗口被拖动缩放（野菜桌面小窗 / 分屏 / 画中画 / 旋转）时系统只改配置、
     * 不重建 Activity，这里在布局落定后按 ScrollView 的真实像素再算一次。
     * 两次是因为有些桌面先把窗口改大、下一帧才把 Surface 尺寸同步过来。
     */
    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        // 竖屏折过的 3+3，转回横屏要收回一长条，否则底部栏一直占两行、把数据格子挤掉
        relayoutBar();
        ui.removeCallbacks(gridRecheck);
        ui.postDelayed(gridRecheck, 60);
        ui.postDelayed(gridRecheck, 220);
    }

    private final Runnable gridRecheck = new Runnable() {
        @Override
        public void run() {
            recomputeGrid();
        }
    };

    /** 按当前可视像素重算网格；尺寸没变就什么都不做。 */
    private void recomputeGrid() {
        if (scrollView == null) return;
        int w = scrollView.getWidth();
        int h = scrollView.getHeight();
        if (w <= 0 || h <= 0) return;
        if (Math.abs(w - lastGridW) <= 2 && Math.abs(h - lastGridH) <= 2) return;
        lastGridW = w;
        lastGridH = h;
        if (applyGridMetrics(w, h)) {
            fillGrid();
            refreshValues();
        }
    }

    /**
     * 加减卡片后立即按当前可视区重算行列并重铺。
     *
     * <p>以前只调 fillGrid()：格数 9→10 行数从 3 变 4，但行高还是 3 行的，
     * 多出来的一行被挤出可视区；反过来 10→9 会留一大片空白，要等旋转窗口才恢复。
     */
    private void relayoutGrid() {
        if (scrollView != null) {
            int w = scrollView.getWidth();
            int h = scrollView.getHeight();
            if (w > 0 && h > 0) {
                lastGridW = w;
                lastGridH = h;
                applyGridMetrics(w, h);
            }
        }
        fillGrid();
    }

    private boolean isInPipMode() {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && isInPictureInPictureMode();
    }

    private int dp(float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v,
                getResources().getDisplayMetrics()));
    }

    private int widthDp() {
        return getResources().getConfiguration().screenWidthDp;
    }

    private int heightDp() {
        return getResources().getConfiguration().screenHeightDp;
    }

    private int bucket(int wDp) {
        if (wDp < 500) return 0;
        if (wDp < 700) return 1;
        if (wDp < 900) return 2;
        if (wDp < 1100) return 3;
        return 4;
    }

    /**
     * 按可视像素算网格：列数看宽度、行数看高度，格子铺满整块可视区。
     *
     * 以前这里有两套算法打架：buildUi 用 widthDp 算列数（最少 3 列），
     * 布局回调又按像素算（窄窗口会算出 2 列），于是 root 一布局就判定
     * 「列数不一致」→ rebuildUi → 再布局 → 又重建，最后停在 buildUi 的默认值上：
     * 卡片按 dp(74) 的固定行高排，窗口拉高后行数没变多，窗口压扁后最后一行被切。
     * 现在只有这一套算法，buildUi 只给兜底值，列数变了直接用 fillGrid 重排，不重建整页。
     *
     * 行高用整除向下取整：整块高度 = 行数 × (行高 + 6dp) 一定 <= 可视高度，
     * 最下面一行永远是完整的（不会露半格）。
     */
    private boolean applyGridMetrics(int wPx, int hPx) {
        float d = getResources().getDisplayMetrics().density;
        int gap = dp(6);                        // 每格左右各 3dp、上下各 3dp
        int targetW = Math.round(152 * d);
        int minCellH = Math.round(58 * d);      // bestColumns 评分用的「理想最小行高」
        int hardMinCellH = Math.round(40 * d);  // 真放不下时才允许压到这么矮，再矮就只能滚动
        int maxCellH = Math.round(240 * d);

        int n = Math.max(1, visibleKeys().size());
        int fixed = Prefs.gridCount(this);
        boolean autoGrid = fixed <= 0;
        if (autoGrid) fixed = 8;                // 自动 = 8 格：横屏 4×2、竖屏 2×4

        // 列数：自动模式按屏幕方向写死 4 / 2，不再看「每行个数」；
        // 手动模式优先用用户指定的列数，否则反推最整齐的排法。
        int c;
        int wantCols = Prefs.gridCols(this);
        if (autoGrid) {
            c = wPx >= hPx ? 4 : 2;
            if (c > n) c = Math.max(1, n);
            if (c > 1 && (wPx - gap * c) / c < Math.round(90 * d)) c = c / 2;
        } else if (wantCols > 0) {
            // 手动指定的每行个数优先，格子窄了也好、宽了也好，按用户选的排
            c = Math.min(wantCols, Math.max(1, n));
        } else if (n >= 4) {
            c = bestColumns(n, wPx, hPx, gap, minCellH, maxCellH);
        } else {
            c = Math.round(wPx / d / 152f);
            int minC = Math.min(2, n);
            if (c < minC) c = minC;
            if (c > 8) c = 8;
            if (c > n) c = n;
        }

        // 左右两侧各 3dp 外边距也算进去，否则整行会溢出 gap 像素、右边被切
        int cellW = (wPx - gap * c) / c;

        // 行数：按「格数」算而不是按「现有项数」算，否则数据不够时下面的空格子不画出来
        int total = Math.max(n, fixed);
        int need = (total + c - 1) / c;
        // 固定格数时按算好的行数排完，宁可滚动也不要留半行空格
        int r = need;

        // 行高 = 可视高度的等分值，向下取整：整块 <= 可视高度，最后一行永远完整
        // 行高 = 可视高度的等分值，向下取整：整块 <= 可视高度，最后一行永远完整。
        // 以前这里夹 58dp 下限，横屏矮窗口每行只有 ~52dp 时被顶回 58dp，4 行超出几十像素，
        // 最后一行只露个标签（看起来像被底部栏遮住）。现在只有矮到 40dp 以下才兜底。
        int cellH = (hPx - gap * r) / r;
        if (cellH < hardMinCellH) cellH = hardMinCellH;
        if (cellH > maxCellH) cellH = maxCellH;

        // 记住这次实际排出来的列数：设置页示意图按它画，才不会跟主界面对不上
        rememberGridCols(n, c, wPx >= hPx);
        // 记住可视区宽高：设置页的字号示意图按它折算当前格子大小
        boolean barNow = Prefs.showBar(this);
        if (wPx != rememberedGridW || hPx != rememberedGridH || barNow != rememberedGridBar) {
            rememberedGridW = wPx;
            rememberedGridH = hPx;
            rememberedGridBar = barNow;
            Prefs.rememberGridSize(this, wPx, hPx,
                    getResources().getDisplayMetrics().widthPixels,
                    getResources().getDisplayMetrics().heightPixels);
        }
        // 即使格子宽高没变，也通知一次：设置页开着时底部栏开关等偏好变化
        // 可能只改了可视区，没有走到上面的写入分支。
        Prefs.notifyGridMeasured();

        if (c == columns && cellW == cellWidthPx && cellH == cellHeightPx) return false;
        columns = c;
        cellWidthPx = cellW;
        cellHeightPx = cellH;
        cellHeight = Math.round(cellH / d);
        Log.i("OBDGRID", "w=" + wPx + " h=" + hPx + " n=" + n + " -> " + c
                + "列 x " + r + "行 格 " + cellW + "x" + cellH
                + " (" + Math.round(cellW / d) + "x" + Math.round(cellH / d) + "dp)");
        return true;
    }

    /** 把本次实际用的「格数 / 列数 / 方向」记下来，设置页的示意图照着画。 */
    private void rememberGridCols(int n, int cols, boolean land) {
        if (n == rememberedGridN && cols == rememberedGridCols && land == rememberedGridLand) return;
        rememberedGridN = n;
        rememberedGridCols = cols;
        rememberedGridLand = land;
        Prefs.rememberGridCols(this, n, cols, land);
    }

    /**
     * 固定格数（8/12/16/20/24）时挑最整齐的列数。
     *
     * 以前直接按 152dp 目标宽反推列数：1920 宽 ÷ 152dp 算出 7 列，8 格就排成
     * 「7 + 1」——第二行孤零零一张卡、右边一大片空白。这里改成枚举 1~8 列逐个打分：
     * 空格子（半行）重罚、格子宽高比越接近 1.5 越好、格宽别离 190dp 太远，
     * 同分取列数少的（格子更大）。于是 8 格落 4×2、12 格落 4×3、20 格落 5×4。
     */
    private int bestColumns(int n, int wPx, int hPx, int gap, int minCellH, int maxCellH) {
        float d = getResources().getDisplayMetrics().density;
        int minCellW = Math.round(96 * d);   // 再窄名字和数值就挤成一列了
        int best = Math.min(n, 4);
        double bestScore = Double.MAX_VALUE;
        for (int c = 1; c <= 8; c++) {
            if (c > n) break;
            int r = (n + c - 1) / c;
            int cellW = (wPx - gap * c) / c;
            int cellH = (hPx - gap * r) / r;
            if (cellH > maxCellH) cellH = maxCellH;
            if (cellH < minCellH) cellH = minCellH;
            if (cellW < minCellW) continue;
            if (r * minCellH + (r - 1) * gap > hPx) continue;   // 这么多行一屏放不下

            double score = (r * c - n) * 120.0;                       // 空格子最扎眼
            score += Math.abs(Math.log((cellW / d) / 190f)) * 18.0;   // 格宽离 190dp 越远越差
            score += Math.abs(Math.log(((float) cellW / cellH) / 1.5f)) * 45.0;
            score += c * 1.2;                                          // 同分优先大格子
            if (score < bestScore) {
                bestScore = score;
                best = c;
            }
        }
        return Math.max(1, Math.min(best, n));
    }

    // ---------------- 界面 ----------------

    private View buildUi() {
        Theme.apply(this);
        appliedLight = Prefs.getBool(this, Prefs.K_LIGHT, false);
        appliedShowBar = Prefs.showBar(this);
        appliedShowSource = Prefs.showSource(this);
        appliedGridCount = Prefs.gridCount(this);
        appliedGridCols = Prefs.gridCols(this);
        appliedFontSig = Prefs.fontSignature(this);
        iconDp = Prefs.sizeIconDp(this);
        nameSpManual = Prefs.sizeNameSp(this);
        valueSpManual = Prefs.sizeValueSp(this);
        unitSpManual = Prefs.sizeUnitSp(this);
        uniformFont = Prefs.fontUniform(this);
        appliedColorSig = Prefs.colorSignature(this);
        appliedStyle = CardPrefs.globalStyle(this);
        cardOvs = CardPrefs.load(this);
        valueViews.clear();
        sinks.clear();
        // 换一套视图后上一套的按钮记录和「已折行」状态都得清掉，否则重建一次
        // 就会把已经挪到第二行的旧按钮再挪一遍，四个按钮叠在一起。
        barChips.clear();
        barSplit = false;
        splitBarRows.clear();
        int wDp = widthDp();
        compact = wDp < 700;
        // 网格尺寸统一交给 applyGridMetrics 在布局后按真实像素算，
        // 这里只给兜底值，保证首帧有尺寸可画。
        columns = compact ? 2 : 4;
        layoutBucket = columns;
        cellHeight = compact ? 74 : 80;
        cellHeightPx = dp(cellHeight);
        cellWidthPx = Math.max(dp(60), Math.round(132 * getResources().getDisplayMetrics().density));
        // 换了一套视图，上一套记录的尺寸不能带走，否则首次布局会被 2px 容差挡掉
        lastGridW = 0;
        lastGridH = 0;

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Theme.mainBg);
        int padH = compact ? 5 : 9;
        root.setPadding(dp(padH), dp(5), dp(padH), dp(5));

        ScrollView scroll = new ScrollView(this);
        scrollView = scroll;
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setClipToPadding(false);
        // 让内容区铺满可视区域：这样卡片之外的空白都归 gridBox，长按都能调出设置
        scroll.setFillViewport(true);

        gridBox = new LinearLayout(this);
        gridBox.setOrientation(LinearLayout.VERTICAL);
        fillGrid();
        scroll.addView(gridBox, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        bottomBar = (LinearLayout) buildBottomBar();
        bottomBar.setVisibility(Prefs.showBar(this) ? View.VISIBLE : View.GONE);
        root.addView(bottomBar, withMargin(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT),
                0, dp(5), 0, 0));

        // 可视区域一变（旋转 / 画中画缩放）就按新面积重算行列与格子大小
        scroll.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override
            public void onLayoutChange(View v, int l, int t, int r, int b,
                                       int ol, int ot, int or, int ob) {
                int w = r - l;
                int h = b - t;
                if (w <= 0 || h <= 0) return;
                // 小窗 / 画中画里可视区域会来回抖 1~2px，不设阈值就会
                // 「重建卡片 → 重新布局 → 再重建」打成死循环，主线程被占满，界面又白又点不动。
                if (Math.abs(w - lastGridW) <= 2 && Math.abs(h - lastGridH) <= 2) return;
                lastGridW = w;
                lastGridH = h;
                if (applyGridMetrics(w, h)) {
                    fillGrid();
                    refreshValues();
                }
            }
        });

        // 卡片之外的空白处：长按进入设置（隐藏底部栏后也能调出设置）
        bindBlankLongPress(root);
        bindBlankLongPress(scroll);
        bindBlankLongPress(gridBox);
        // 空白处双击 = 加一格（只在没铺满时有用）
        bindBlankDoubleTap(gridBox);

        return root;
    }

    private void bindBlankLongPress(View v) {
        v.setOnLongClickListener(new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View view) {
                openSettings();
                return true;
            }
        });
    }

    private long lastBlankTapAt;
    private long lastCardTapAt;
    private String lastCardTapKey;
    private float lastCardTapX, lastCardTapY;

    /**
     * 一张卡片上的全部手势：长按（亮 ×＋拖拽换位）、单击（收起别人的 ×）、
     * 双击（打开选择框）、以及作为拖拽落点的监听。
     *
     * <p>这些必须绑在「外面那层 cell」统一做：非自适应样式（圆表/尺子/文字/
     * 曲线）走 CardPaint 直接返回，根本走不到原来写在 makeCard 后半段的那段
     * 绑定，结果就是换了样式之后长按不出 ×、双击也没反应。
     *
     * <p>双击用 ACTION_DOWN 计数，不用 onClick 计数：手指粗、屏幕慢的时候，
     * 第二下常被系统当成长按或直接吞掉，onClick 只到一次，双击永远凑不齐。
     * 一律返回 false，事件继续往下走，单击、长按、× 全都不受影响。
     */
    private void bindCardGestures(View card, final String key) {
        card.setOnTouchListener(new View.OnTouchListener() {
            @Override
            public boolean onTouch(View v, MotionEvent e) {
                if (e.getActionMasked() != MotionEvent.ACTION_DOWN) return false;
                long now = System.currentTimeMillis();
                boolean near = Math.abs(e.getX() - lastCardTapX) < dp(60)
                        && Math.abs(e.getY() - lastCardTapY) < dp(60);
                if (now - lastCardTapAt <= 900L && near && key.equals(lastCardTapKey)) {
                    lastCardTapAt = 0L;
                    lastCardTapKey = null;
                    v.post(new Runnable() {
                        @Override
                        public void run() {
                            replaceCardByPick(key);
                        }
                    });
                    return false;
                }
                lastCardTapAt = now;
                lastCardTapKey = key;
                lastCardTapX = e.getX();
                lastCardTapY = e.getY();
                return false;
            }
        });

        card.setOnLongClickListener(new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                // 长按一次就好：右上角亮出 ×，同时立刻进入拖拽状态——
                // 想换位就直接拖，想关闭就松手再点 ×，不用长按两次。
                showCloseButton(key);
                return startCardDrag(v, key);
            }
        });
        // 点已亮出 × 的那张卡片本身不算「点别处」，不收起按钮，避免手指还没
        // 落到 × 上就消失。
        card.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (cardEditKey != null && !key.equals(cardEditKey)) hideCloseButton();
            }
        });
        // 作为别张卡片拖过来的落点
        card.setOnDragListener(new View.OnDragListener() {
            @Override
            public boolean onDrag(View v, DragEvent event) {
                switch (event.getAction()) {
                    case DragEvent.ACTION_DRAG_STARTED:
                        return true;
                    case DragEvent.ACTION_DRAG_ENTERED:
                        v.setAlpha(0.45f);
                        return true;
                    case DragEvent.ACTION_DRAG_EXITED:
                        v.setAlpha(1f);
                        return true;
                    case DragEvent.ACTION_DROP:
                        v.setAlpha(1f);
                        Object local = event.getLocalState();
                        if (local instanceof String) moveCard((String) local, key);
                        return true;
                    case DragEvent.ACTION_DRAG_ENDED:
                        v.setAlpha(1f);
                        return true;
                    default:
                        return false;
                }
            }
        });
    }

    /** 空白处双击：自己按两次「按下」的间隔判断，同样不接管事件。 */
    private void bindBlankDoubleTap(View v) {
        v.setOnTouchListener(new View.OnTouchListener() {
            @Override
            public boolean onTouch(View view, MotionEvent e) {
                if (e.getActionMasked() != MotionEvent.ACTION_DOWN) return false;
                long now = System.currentTimeMillis();
                if (now - lastBlankTapAt > 800L) {
                    lastBlankTapAt = now;          // 第一下，等第二下
                    return false;
                }
                lastBlankTapAt = 0L;
                view.post(new Runnable() {
                    @Override
                    public void run() {
                        addSlotByPick();
                    }
                });
                return false;
            }
        });
    }

    /**
     * 双击空白加一格：只要界面上真的还有空框就能加，加完格数自动跟着更新。
     *
     * <p>空框数按「实际铺出来的格子」算，不能按「格数 - 项数」算：末行不满时
     * 会多补几个空格（7 列铺 27 格就是 4 行 28 格），按格数算会得出「已经满了」，
     * 人却明明看见两个空框，点了没反应。这里统一按行数 × 列数减已有项数。
     */
    private void addSlotByPick() {
        int cap = Prefs.gridCount(this);
        if (cap <= 0) cap = 8;
        List<String> vis = visibleKeys();
        int holes = holesLeft(vis, cap);
        if (holes <= 0) {
            Toast.makeText(this, "格子已经满了（" + cap
                    + " 格）：先长按卡片点 × 关掉一项，或到设置里把格数调大",
                    Toast.LENGTH_LONG).show();
            return;
        }
        pickCategory("添加数据 · 还空 " + holes + " 格", null);
    }

    /** 第一级：5 大类，副标题直接标出这一类还能加几项。第一级没有「上一步」。 */
    private void pickCategory(final String title, final String oldKey) {
        final Set<String> shown = DataCatalog.keySet(visibleKeys());
        final int n = DataCatalog.CAT_NAMES.length;
        final boolean edit = oldKey != null;

        CardSheets.Cat[] cats = new CardSheets.Cat[n];
        for (int i = 0; i < n; i++) {
            String sub;
            int c = DataCatalog.count(i, shown);
            if (c > 0) {
                sub = c + " 项可选 · " + DataCatalog.CAT_DESC[i];
            } else if (i == DataCatalog.CAT_ADAS || i == DataCatalog.CAT_ROOT) {
                sub = "暂无可选项 · 先到 设置 → 车辆 装载本车参数";
            } else {
                sub = "暂无可选项 · " + DataCatalog.CAT_DESC[i];
            }
            cats[i] = new CardSheets.Cat(DataCatalog.CAT_NAMES[i], sub);
        }

        String styleText = null, lookText = null;
        if (edit) {
            CardPrefs.Ov ov = cardOvs.get(oldKey);
            int cur = (ov != null && ov.style >= 0) ? ov.style : CardPrefs.globalStyle(this);
            styleText = CardPrefs.STYLE_NAMES[cur]
                    + ((ov != null && ov.style >= 0) ? " · 本卡单独" : " · 跟随全局");
            lookText = (ov != null && ov.any()) ? "本卡已单独设置过" : "跟随主题";
        }

        CardSheets.categorySheet(this, title, styleText, lookText, cats,
                edit ? new Runnable() {
                    @Override
                    public void run() {
                        pickCardStyle(oldKey);
                    }
                } : null,
                edit ? new Runnable() {
                    @Override
                    public void run() {
                        pickCardLook(oldKey);
                    }
                } : null,
                new UiDialog.Pick() {
                    @Override
                    public void onPick(int which) {
                        pickSub(which, oldKey, title);
                    }
                });
    }

    // ---------------- 单张卡片的外观 ----------------

    /** 五个档位：0 = 自适应（按格子自己算），其余是绝对尺寸。 */
    private static final String[] SIZE_NAMES = {"自适应", "小", "中", "大", "很大"};
    private static final int[][] SIZE_STEPS = {
            {0, 12, 16, 20, 26},    // 图标（dp）
            {0, 9, 11, 14, 17},     // 名称（sp）
            {0, 16, 22, 30, 40},    // 数值（sp）
            {0, 8, 10, 13, 16}};    // 单位（sp）
    private static final String[] SLOT_NAMES = {"图标", "名称", "数值", "单位"};

    private CardPrefs.Ov ovOf(String key) {
        CardPrefs.Ov ov = cardOvs.get(key);
        if (ov == null) {
            ov = CardPrefs.get(this, key);
            cardOvs.put(key, ov);
        }
        return ov;
    }

    private void saveOv(String key, CardPrefs.Ov ov) {
        CardPrefs.put(this, key, ov);
        cardOvs = CardPrefs.load(this);
        fillGrid();
        refreshValues();
    }

    /** 这张卡片用哪种画法。 */
    private void pickCardStyle(final String key) {
        final CardPrefs.Ov ov = ovOf(key);
        CardSheets.styleSheet(this, key, ov.style, new CardSheets.StylePick() {
            @Override
            public void onPick(int style) {
                CardPrefs.Ov o = ovOf(key);
                o.style = style;
                saveOv(key, o);
                Toast.makeText(MainActivity.this, style < 0 ? "已改为跟随全局"
                        : "已改为「" + CardPrefs.STYLE_NAMES[style] + "」",
                        Toast.LENGTH_SHORT).show();
            }
        }, new Runnable() {
            @Override
            public void run() {
                backToCategory(key);
            }
        });
    }

    /** 图标 / 名称 / 数值 / 单位：一张实时预览 + 八个按钮 + 一根滑块。 */
    private void pickCardLook(final String key) {
        final CardPrefs.Ov ov = ovOf(key);
        Pid p = PidTable.byKey(key);
        int style = ov.style >= 0 ? ov.style : CardPrefs.globalStyle(this);
        CardSheets.lookSheet(this, p, key, ov, style, new CardSheets.LookSave() {
            @Override
            public void onSave(CardPrefs.Ov out) {
                CardPrefs.put(MainActivity.this, key, out);
                cardOvs = CardPrefs.load(MainActivity.this);
                fillGrid();
                refreshValues();
            }
        }, new Runnable() {
            @Override
            public void run() {
                backToCategory(key);
            }
        });
    }

    /** 从二级面板返回「换数据」大菜单。 */
    private void backToCategory(String key) {
        Pid p = PidTable.byKey(key);
        String label = p == null ? "这张卡" : p.label;
        pickCategory("更换「" + label + "」的数据", key);
    }

    /** 第二级：该大类下的小类；「上一步」回第一级。 */
    private void pickSub(final int cat, final String oldKey, final String topTitle) {
        final Set<String> shown = DataCatalog.keySet(visibleKeys());
        String[] subs = DataCatalog.subcats(cat);
        final String[] names = new String[subs.length];
        final String[] desc = new String[subs.length];
        for (int i = 0; i < subs.length; i++) {
            names[i] = subs[i];
            int c = DataCatalog.items(cat, i, shown).size();
            desc[i] = c > 0 ? c + " 项" : "空";
        }
        UiDialog.choose(this, DataCatalog.CAT_NAMES[cat], names, desc, 0, false,
                new UiDialog.Pick() {
                    @Override
                    public void onPick(int which) {
                        pickItem(cat, which, oldKey, topTitle);
                    }
                }, new Runnable() {
                    @Override
                    public void run() {
                        pickCategory(topTitle, oldKey);
                    }
                });
    }

    /** 第三级：具体项目。已在格子上的不再列出，这就是去重。「上一步」回小类。 */
    private void pickItem(final int cat, final int sub, final String oldKey, final String topTitle) {
        final Set<String> shown = DataCatalog.keySet(visibleKeys());
        final List<Pid> list = DataCatalog.items(cat, sub, shown);
        if (list.isEmpty()) {
            Toast.makeText(this, "这一类暂时没有可添加的项", Toast.LENGTH_SHORT).show();
            return;
        }
        final List<String> cand = new ArrayList<String>();
        String[] names = new String[list.size()];
        String[] subs = new String[list.size()];
        for (int i = 0; i < list.size(); i++) {
            Pid p = list.get(i);
            cand.add(p.key);
            names[i] = p.label;
            String u = p.unit == null || p.unit.length() == 0 ? "无单位" : p.unit;
            subs[i] = u + " · " + DataCatalog.sourceOf(p);
        }
        String title = oldKey == null ? DataCatalog.CAT_NAMES[cat] + " · " + DataCatalog.subcats(cat)[sub]
                : "更换数据 · " + DataCatalog.subcats(cat)[sub];
        UiDialog.choose(this, title, names, subs, 0, list.size() > 12, new UiDialog.Pick() {
            @Override
            public void onPick(int which) {
                if (which < 0 || which >= cand.size()) return;
                if (oldKey == null) addKeyToGrid(cand.get(which));
                else swapCard(oldKey, cand.get(which));
            }
        }, new Runnable() {
            @Override
            public void run() {
                pickSub(cat, oldKey, topTitle);
            }
        });
    }

    /** 把一项加到当前最后一个可见格子后面；格数不够时自动 +1。 */
    private void addKeyToGrid(String key) {
        if (key == null) return;
        int cap = Prefs.gridCount(this);
        if (cap <= 0) cap = 8;
        List<String> vis = visibleKeys();
        int pos = order.indexOf(key);
        if (pos < 0 || pos >= cap) {
            if (pos >= 0) order.remove(pos);
            int at = vis.isEmpty() ? -1 : order.indexOf(vis.get(vis.size() - 1));
            if (at >= 0) order.add(at + 1, key);
            else order.add(0, key);
            Prefs.saveOrder(this, order);
        }
        // 加一项格数 +1（和关闭减一对称），最多 36 格
        if (vis.size() + 1 > cap && cap < 36) {
            Prefs.setGridCount(this, vis.size() + 1);
            appendLog("INFO 主界面显示 " + (vis.size() + 1) + " 格");
        }
        relayoutGrid();
        refreshValues();
        syncSensors();
    }

    /** 原地换：新参数顶到旧参数的位置，旧参数挪回新参数原来的位置。 */
    private void swapCard(String oldKey, String newKey) {
        if (newKey == null || newKey.equals(oldKey)) return;
        Pid old = PidTable.byKey(oldKey);
        int oldPos = order.indexOf(oldKey);
        order.remove(oldKey);
        if (oldPos >= 0) {
            int newPos = order.indexOf(newKey);
            if (newPos >= 0) order.set(newPos, oldKey);
            order.add(Math.min(oldPos, order.size()), newKey);
        } else {
            order.add(0, newKey);
        }
        Prefs.saveOrder(this, order);
        lastValues.remove(oldKey);
        cardEditKey = null;
        Pid np = PidTable.byKey(newKey);
        appendLog("INFO 卡片 " + (old == null ? oldKey : old.label)
                + " → " + (np == null ? newKey : np.label));
        fillGrid();
        refreshValues();
        syncSensors();
    }

    /** 当前铺出来的网格里还剩几个空框（末行不满补出来的也算）。 */
    private int holesLeft(List<String> vis, int cap) {
        int slots = Math.max(vis.size(), cap);
        int cols = Math.max(1, columns);
        int rows = (slots + cols - 1) / cols;
        return Math.max(0, rows * cols - vis.size());
    }

    /**
     * 双击一张正常卡片 → 弹出选择框，把这张卡片的参数换成别的。
     * 位置不变：旧参数标成隐藏，新参数插到旧参数原来的位置。
     */
    private void replaceCardByPick(final String oldKey) {
        final Pid old = PidTable.byKey(oldKey);
        pickCategory("更换「" + (old == null ? oldKey : old.label) + "」的数据", oldKey);
    }

    /**
     * 底部一条栏：品牌 + 状态 + 操作按钮 + 日志。
     * 在设置里关掉「显示底部工具栏」后整条隐藏，界面只剩数据。
     */
    private View buildBottomBar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.VERTICAL);
        bar.setPadding(dp(9), dp(6), dp(9), dp(6));
        bar.setBackground(round(Theme.card, 12, Theme.stroke, 1));

        // 流式布局：窗口宽时一行放全，竖屏 / 小窗放不下时按钮自动折到下一行，
        // 不会再像横向滚动那样把后面几个按钮挤出屏幕。
        FlowLayout row = new FlowLayout(this);
        barRow = row;
        row.setGap(dp(6), dp(4));
        row.setJustifyRows(true);

        ImageView logo = new ImageView(this);
        logo.setImageResource(R.drawable.ic_pid_bolt);
        logo.setColorFilter(Theme.accent);
        row.addView(logo, new ViewGroup.LayoutParams(dp(15), dp(15)));

        TextView title = new TextView(this);
        title.setText("FastOBD");
        title.setTextColor(Theme.text);
        title.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, compact ? 12.5f : 13.5f);
        title.setLetterSpacing(0.06f);
        row.addView(title, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        statusView = new TextView(this);
        statusView.setText(statusText);
        statusView.setTextColor(Theme.accent);
        statusView.setTextSize(TypedValue.COMPLEX_UNIT_SP, compact ? 9f : 9.5f);
        statusView.setPadding(dp(7), dp(2), dp(7), dp(2));
        statusView.setBackground(round(Theme.cardAlt, 10, Theme.stroke, 1));
        statusView.setSingleLine(true);
        statusView.setEllipsize(TextUtils.TruncateAt.END);
        statusView.setMaxWidth(dp(compact ? 120 : 190));
        row.addView(statusView, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // 弹性空隙：一行放得下时把按钮推到右边，放不下时被挤成 0，按钮自己换行
        View spacer = new View(this);
        row.addView(spacer, new ViewGroup.LayoutParams(0, 1));
        row.setFlexView(spacer);

        TextView connect = chip("连接", Theme.accent, 0xFF04211D, "连接设备", R.drawable.ic_act_bt);
        connect.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                chooseDevice();
            }
        });
        connect.setOnLongClickListener(new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                startScan();
                return true;
            }
        });
        row.addView(connect, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(28)));
        barChips.add(connect);

        dataButton = chip("模拟", Theme.amber, 0xFF2A1C05, "模拟 / 停止数据", R.drawable.ic_pid_bolt);
        dataButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                toggleData();
            }
        });
        row.addView(dataButton, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(28)));
        barChips.add(dataButton);

        overlayButton = chip(OverlayService.RUNNING ? "关闭悬浮" : "悬浮", Theme.violet,
                0xFF221338, "悬浮栏开关", R.drawable.ic_act_bar);
        overlayButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                toggleOverlay();
            }
        });
        row.addView(overlayButton, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(28)));
        barChips.add(overlayButton);

        // 测速 / 检测：只有真的连上适配器才可点，没连接时是灰的，避免点了什么都没发生
        speedButton = chip("测速", Theme.green, 0xFF05291A, "GPS 加速测试", R.drawable.ic_pid_speed);
        speedButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openSpeed();
            }
        });
        row.addView(speedButton, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(28)));
        barChips.add(speedButton);

        dtcButton = chip("检测", 0xFFFF7EB6, 0xFF3A0A20, "读取故障码", R.drawable.ic_pid_engine);
        dtcButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openDtc();
            }
        });
        row.addView(dtcButton, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(28)));
        barChips.add(dtcButton);
        updateActionButtons();

        TextView settings = chip("设置", Theme.blue, 0xFF06182E, "设置", R.drawable.ic_act_gear);
        settings.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openSettings();
            }
        });
        // 长按也进新版全屏设置页
        settings.setOnLongClickListener(new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                openSettings();
                return true;
            }
        });
        row.addView(settings, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(28)));
        barChips.add(settings);

        // 高度 WRAP_CONTENT：折成两行时整条跟着变高，日志区自动让位
        bar.addView(row, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        logView = new TextView(this);
        logView.setTextColor(Theme.label);
        logView.setTextSize(TypedValue.COMPLEX_UNIT_SP, compact ? 12f : 12.5f);
        logView.setTypeface(Typeface.MONOSPACE);
        logView.setLineSpacing(dp(2), 1f);
        logView.setText(logColorized());

        logScroll = new ScrollView(this);
        logScroll.setVerticalScrollBarEnabled(false);
        logScroll.setBackground(round(Theme.cardAlt, 8, Theme.stroke, 1));
        logScroll.setPadding(dp(9), dp(4), dp(9), dp(4));
        logScroll.addView(logView);
        logScroll.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showFullLog();
            }
        });
        int logH = hDpLog();
        bar.addView(logScroll, withMargin(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(logH)), 0, dp(6), 0, 0));

        // 布局完成后再决定「四个按钮要不要整排下移」：竖屏 / 小窗里常常是 3 个挤在第一行、
        // 第 4 个掉到第二行，看着像丢了一个。这里检测到换行就整体挪下去，保持 4 个并排。
        bar.post(new Runnable() {
            @Override
            public void run() {
                splitBarIfNeeded();
                syncLogHeight();
            }
        });
        // 分屏拖动 / 旋转改变宽度时重新判断：宽了收回一长条，窄了再折 3+3
        bar.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override
            public void onLayoutChange(View v, int l, int t, int r, int b,
                                       int ol, int ot, int or, int ob) {
                if (r - l != or - ol) relayoutBar();
                else splitBarIfNeeded();   // 宽度没变但高度变了：可能刚收回一长条又折行
                syncLogHeight();
            }
        });
        return bar;
    }

    /** 日志区固定 5 行高：字号 12.5sp，行高约 1.17 倍 + 2dp 行距，上下各 4dp 内边距。 */
    private int hDpLog() {
        float sp = compact ? 12f : 12.5f;
        float line = sp * 1.17f + 2f;
        return Math.round(line * 5f) + 8;
    }

    /**
     * 按字体的真实行高把日志区钉成正好 5 行。上面那个 dp 估算是首帧兜底，
     * 实际字体行高随 ROM / 字号缩放会差 1~3px，差一点就露半行或裁一行。
     */
    private void syncLogHeight() {
        if (logView == null || logScroll == null) return;
        int lh = logView.getLineHeight();
        if (lh <= 0) return;
        ViewGroup.LayoutParams lp = logScroll.getLayoutParams();
        if (!(lp instanceof LinearLayout.LayoutParams)) return;
        int h = lh * 5 + logScroll.getPaddingTop() + logScroll.getPaddingBottom() + dp(2);
        if (lp.height == h) return;
        lp.height = h;
        logScroll.setLayoutParams(lp);
    }

    /**
     * 操作按钮排布：按钮都在 barRow（流式布局）里，宽度放不下会自己折行。
     * 6 个按钮时，检测到折行就把它们整体挪成 3+3 两行（≤4 个仍一行）。
     */
    private void splitBarIfNeeded() {
        if (barSplit || barRow == null || bottomBar == null || barChips.size() < 4) return;

        TextView first = barChips.get(0);
        TextView last = barChips.get(barChips.size() - 1);
        if (first.getHeight() == 0 || last.getHeight() == 0) return;   // 还没量过
        if (first.getTop() == last.getTop()) return;                   // 一行放得下

        // 折行了：把按钮从 barRow 拆出来，整整齐齐排成 3+3 两行
        barSplit = true;
        for (TextView c : barChips) barRow.removeView(c);
        int n = barChips.size();
        int perRow = 3;
        int insertAt = Math.max(0, bottomBar.indexOfChild(barRow) + 1);
        LinearLayout rowNow = null;
        for (int i = 0; i < n; i++) {
            if (i % perRow == 0) {
                rowNow = new LinearLayout(this);
                rowNow.setOrientation(LinearLayout.HORIZONTAL);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                lp.topMargin = dp(6);
                bottomBar.addView(rowNow, insertAt++, lp);
                splitBarRows.add(rowNow);
            }
            TextView c = barChips.get(i);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(30), 1f);
            if (i % perRow != 0) lp.leftMargin = dp(6);
            rowNow.addView(c, lp);
        }
    }

    /**
     * 竖屏 / 窄窗会折成 3+3；转回横屏、窗口拉宽后必须收回「标题 + 6 按钮一行」。
     *
     * <p>之前只折不回：竖屏折过一次后，横屏也一直占两行，底部栏变高，把上面的
     * 数据格子挤掉——表现就是横屏最后一行只露个标签、像被遮住。这里成对处理。
     */
    private void relayoutBar() {
        if (barRow == null || bottomBar == null) return;
        if (!barSplit) {
            splitBarIfNeeded();
            return;
        }
        for (LinearLayout r : splitBarRows) {
            r.removeAllViews();          // 先摘按钮，否则 addView 会报已有 parent
            bottomBar.removeView(r);
        }
        splitBarRows.clear();
        barSplit = false;
        for (TextView c : barChips) {
            barRow.addView(c, new ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, dp(28)));
        }
        // FlowLayout 重新量完再决定还要不要折（窄窗里会再折回去）
        barRow.postDelayed(new Runnable() {
            @Override
            public void run() {
                splitBarIfNeeded();
            }
        }, 60);
    }

    private void showFullLog() {
        UiDialog.scrollText(this, "运行日志",
                logBuffer.length() == 0 ? "暂无日志" : logBuffer.toString(), "完成");
    }

    private TextView chip(String text, int bg, int fg, String desc) {
        return chip(text, bg, fg, desc, 0);
    }

    /** 胶囊按钮：可带左侧矢量小图标（图标与文字之间留 4dp，绝不重叠）。 */
    private TextView chip(String text, int bg, int fg, String desc, int iconRes) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, compact ? 10.5f : 11f);
        t.setTextColor(fg);
        t.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
        t.setGravity(Gravity.CENTER);
        t.setSingleLine(true);
        t.setBackground(round(bg, 13, 0x00000000, 0));
        if (iconRes != 0) {
            applyChipIcon(t, iconRes, fg);
        } else {
            t.setPadding(dp(10), 0, dp(10), 0);
        }
        t.setMinWidth(dp(42));
        t.setContentDescription(desc);
        return t;
    }

    private void applyChipIcon(TextView t, int iconRes, int fg) {
        Drawable d = getResources().getDrawable(iconRes, getTheme());
        if (d == null) return;
        d = d.mutate();
        d.setTint(fg);
        int s = dp(12);
        d.setBounds(0, 0, s, s);
        t.setCompoundDrawables(d, null, null, null);
        t.setCompoundDrawablePadding(dp(4));
        t.setPadding(dp(9), 0, dp(12), 0);
        t.setTag(iconRes);
    }

    private void paintChip(TextView v, int bg, int fg) {
        v.setTextColor(fg);
        v.setBackground(round(bg, 13, 0x00000000, 0));
        Object tag = v.getTag();
        if (tag instanceof Integer && ((Integer) tag) > 0) {
            Drawable d = v.getCompoundDrawables()[0];
            if (d != null) d.setTint(fg);
            v.setPadding(dp(9), 0, dp(12), 0);
        } else {
            v.setPadding(dp(10), 0, dp(10), 0);
        }
    }

    private LinearLayout.LayoutParams withMargin(LinearLayout.LayoutParams lp,
                                                 int l, int t, int r, int b) {
        lp.setMargins(l, t, r, b);
        return lp;
    }

    private List<String> visibleKeys() {
        List<String> out = new ArrayList<String>();
        boolean filter = supportedOnly && !supportedKeys.isEmpty();
        // 设置里定了几格就只看顺序里的前几项：「自动」按横屏 4×2 / 竖屏 2×4 的 8 格
        int limit = Prefs.gridCount(this);
        if (limit <= 0) limit = 8;
        for (String k : order) {
            if (out.size() >= limit) break;
            Pid p = PidTable.byKey(k);
            if (p == null) continue;
            boolean virtual = p.mode == Pid.MODE_VIRTUAL;
            // 虚拟项（百公里油耗）不在支持位图里，但用户放进来就该显示；
            // 读不到依赖参数时数值会是 --，由用户自己决定换不换掉。
            if (!virtual && filter && !supportedKeys.contains(k)) continue;
            // 三电项只在真正读到时才占位置：纯油车连上去也不该多出一屏空卡片
            if (!virtual && p.group == PidTable.G_EV && !supportedKeys.isEmpty()
                    && !supportedKeys.contains(k)) continue;
            out.add(k);
        }
        return out;
    }

    private void fillGrid() {
        if (gridBox == null) return;
        valueViews.clear();
        sinks.clear();
        cardTexts.clear();
        closeViews.clear();
        cardOvs = CardPrefs.load(this);
        // 重建期间先摘掉编辑态，重建完再按原 key 复原「×」——拖完换位、刷新后
        // 用户看到的仍是刚才那张卡片的关闭按钮，不用再长按一次。
        String editing = cardEditKey;
        cardEditKey = null;
        gridBox.removeAllViews();
        List<String> keys = visibleKeys();
        if (keys.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText("暂无数据：点底部「模拟」，或连接 ELM327 适配器");
            empty.setTextColor(Theme.dim);
            empty.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(0, dp(28), 0, dp(28));
            bindBlankLongPress(empty);
            bindBlankDoubleTap(empty);
            gridBox.addView(empty, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            return;
        }
        // 按「格数」铺满：数据不够时最后留空框，双击空框可以补一项
        int cap = Prefs.gridCount(this);
        if (cap <= 0) cap = 8;
        int slots = Math.max(keys.size(), cap);
        for (int i = 0; i < slots; i += columns) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setBaselineAligned(false);
            for (int j = 0; j < columns; j++) {
                int idx = i + j;
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        0, cellHeightPx > 0 ? cellHeightPx : dp(cellHeight), 1f);
                lp.setMargins(dp(3), dp(3), dp(3), dp(3));
                if (idx < keys.size()) {
                    row.addView(makeCard(keys.get(idx)), lp);
                } else {
                    // 空格子画个淡边框：既表示「这里留空」，也提示可以双击补一项
                    View hole = new View(this);
                    hole.setBackground(round(0x00000000, 10, Theme.stroke, 1));
                    hole.setAlpha(0.55f);
                    bindBlankLongPress(hole);
                    bindBlankDoubleTap(hole);
                    row.addView(hole, lp);
                }
            }
            gridBox.addView(row);
        }
        if (editing != null) showCloseButton(editing);
    }

    /** 标签文字：全名放不下就用短名，短名也放不下就交给 TextView 省略。 */
    private String labelFor(Pid p, float sp, int maxW) {
        float sd = getResources().getDisplayMetrics().scaledDensity;
        measurePaint.setTypeface(Typeface.DEFAULT);
        measurePaint.setTextSize(sp * sd);
        if (measurePaint.measureText(p.label) <= maxW) return p.label;
        if (p.shortName != null && p.shortName.length() > 0
                && measurePaint.measureText(p.shortName) <= maxW) {
            return p.shortName;
        }
        return p.label;
    }

    /**
     * 画一格数值：字号先按「格子高度」取铺满值，若这串数字 + 单位比格子还宽，
     * 再按宽度等比收窄，保证字够大又不会被裁。单位用小一号字、灰色，和数值同一基线。
     */
    private void renderValue(String key, TextView tv, Pid p, String num) {
        // 圆表/尺子/曲线这几种不用 TextView 装值，交给各自的回调重画
        CardPaint.Sink sink = sinks.get(key);
        if (sink != null) {
            sink.set(p, num);
            return;
        }
        // GNSS 五项拿不到数据时，直接写原因（需定位权限 / 仅大致定位 / 定位未开启），
        // 否则客户看到永远不变的 --，只会以为是传感器坏了。
        if ("--".equals(num) && PhoneSensors.isGnssKey(key)) {
            String why = PhoneSensors.get().gnssBlockText();
            if (why != null) {
                CardText ctg = cardTexts.get(key);
                float sdg = getResources().getDisplayMetrics().scaledDensity;
                float spg = ctg == null ? 14f : ctg.wantSp * 0.62f;
                if (ctg != null) {
                    measurePaint.setTypeface(Typeface.DEFAULT);
                    measurePaint.setTextSize(spg * sdg);
                    float w = measurePaint.measureText(why);
                    float lim = ctg.maxW * 0.93f;
                    if (w > lim && w > 0f) spg = Math.max(8f, spg * lim / w);
                }
                tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, Math.max(8f, spg));
                tv.setTextColor(Theme.dim);
                tv.setText(why);
                return;
            }
        }
        // 指南针：度数换成「西南 220°」。裸度数得自己在心里转一圈，客户看不懂。
        final boolean compass = PhoneSensors.K_HDG.equals(key) && !"--".equals(num);
        if (compass) {
            Float hv = lastValues.get(key);
            num = PhoneSensors.bearingText(hv == null ? 0f : hv) + "°";
        }
        final String unit = compass ? "" : p.unit;

        CardText ct = cardTexts.get(key);
        if (ct == null) {
            tv.setText(num);
            return;
        }
        float sd = getResources().getDisplayMetrics().scaledDensity;
        float sp = ct.wantSp;
        if (ct.autoFit) {
            // 自适应模式：数值 + 单位比格子宽就等比收窄，保证不裁；
            // 手动/一致模式不再逐格收，所有卡片同一个字号，超长交给 TextView 省略。
            measurePaint.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
            measurePaint.setTextSize(sp * sd);
            float total = measurePaint.measureText(num);
            if (unit.length() > 0) {
                measurePaint.setTypeface(Typeface.DEFAULT);
                measurePaint.setTextSize(sp * ct.unitRatio * sd);
                total += measurePaint.measureText(" " + unit);
            }
            float limit = ct.maxW * 0.93f;     // 留 7% 余量：TextView 内部排版比这里算的略宽
            if (total > limit && total > 0f) {
                sp = Math.max(8f, sp * limit / total);
            }
        }
        if (Math.abs(tv.getTextSize() - sp * sd) > 0.8f) {
            tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        }
        // 还没有数据时用中性灰，别让整屏「--」五颜六色
        int color = "--".equals(num) ? Theme.dim : ct.color;
        if (unit.length() > 0) {
            SpannableStringBuilder sb = new SpannableStringBuilder(num);
            int start = sb.length();
            sb.append(' ').append(unit);
            if (ct.unitRatio != 1f) {
                sb.setSpan(new RelativeSizeSpan(ct.unitRatio), start, sb.length(),
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            sb.setSpan(new ForegroundColorSpan(ct.unitColor), start, sb.length(),
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            tv.setTextColor(color);
            tv.setText(sb);
        } else {
            tv.setTextColor(color);
            tv.setText(num);
        }
    }

    /** 圆形仪表 / 尺子 / 文字 / 曲线：样式不是自适应时走这里。 */
    private View makeStyledCard(String key, Pid p) {
        CardPrefs.Ov ov = cardOvs.get(key);
        if (ov == null) ov = new CardPrefs.Ov();
        int style = ov.style >= 0 ? ov.style : CardPrefs.globalStyle(this);
        if (style == CardPrefs.STYLE_AUTO || p == null) return null;
        CardPaint.Sink[] sink = new CardPaint.Sink[1];
        View body = CardPaint.build(this, key, p, style, ov, cellWidthPx, cellHeightPx, sink);
        if (body == null) return null;
        if (sink[0] != null) sinks.put(key, sink[0]);
        // renderValue 的调用点都先查 valueViews，这里放个不挂到界面上的占位，
        // 免得新样式的卡片因为「没有 TextView」被整个跳过。
        valueViews.put(key, new TextView(this));
        return wrapCell(key, p, body, cellHeightPx);
    }

    /** 给卡片套上「×」关闭按钮、来源角标，以及长按拖拽 / 双击换数据的手势。 */
    private View wrapCell(final String key, Pid p, View card, int cellH) {
        int innerH = Math.max(dp(26), Math.round(cellH * 0.9f));
        card.setTag(key);
        bindCardGestures(card, key);
        // 外面再套一层，好把「×」压在卡片右上角
        FrameLayout cell = new FrameLayout(this);
        cell.setTag(key);
        cell.addView(card, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        TextView closer = new TextView(this);
        closer.setText("×");
        closer.setTextColor(0xFFFFFFFF);
        closer.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        closer.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
        closer.setGravity(Gravity.CENTER);
        closer.setIncludeFontPadding(false);
        closer.setBackground(round(Theme.red, 9, 0x00000000, 0));
        int cs = Math.max(dp(17), Math.round(innerH * 0.26f));
        FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams(cs, cs);
        clp.gravity = Gravity.TOP | Gravity.END;
        clp.topMargin = dp(2);
        clp.rightMargin = dp(2);
        closer.setVisibility(View.GONE);
        closer.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                closeCard(key);
            }
        });
        cell.addView(closer, clp);
        closeViews.put(key, closer);

        // 右下角来源小字：数据从哪来（OBD / 车型库 / 传感器 / 计算）。
        // 只压在卡片上，不占布局高度，所以不会挤到数值；设置里可以整屏关掉。
        if (Prefs.showSource(this)) {
            TextView src = new TextView(this);
            src.setText(DataCatalog.sourceShort(p));
            src.setTextColor(Theme.dim);
            src.setTextSize(TypedValue.COMPLEX_UNIT_SP,
                    Math.max(6.5f, Math.min(9f, innerH * 0.075f)));
            src.setIncludeFontPadding(false);
            src.setSingleLine(true);
            src.setAlpha(0.9f);
            FrameLayout.LayoutParams slp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            slp.gravity = Gravity.BOTTOM | Gravity.END;
            slp.rightMargin = dp(5);
            slp.bottomMargin = dp(2);
            cell.addView(src, slp);
        }
        return cell;
    }

    private View makeCard(final String key) {
        final Pid p = PidTable.byKey(key);
        // 非「自适应」的样式交给 CardPaint；自适应继续走下面这套（字号由 CardStyle 精算）
        View styled = makeStyledCard(key, p);
        if (styled != null) return styled;
        // 单卡颜色优先；没设才用全局，全局没设再按分组上色
        CardPrefs.Ov ov = cardOvs.get(key);
        int accent = pick(ov, CardPrefs.SLOT_VALUE,
                Theme.valueColor != 0 ? Theme.valueColor : Theme.group(p.group));
        int nameColor = pick(ov, CardPrefs.SLOT_NAME, Theme.nameColor);
        int unitColor = pick(ov, CardPrefs.SLOT_UNIT, Theme.unitColor);
        int iconColor = pick(ov, CardPrefs.SLOT_ICON, Theme.iconColor);

        // —— 卡片内容铺满格子 ——
        // 尺寸计算统一交给 CardStyle（设置页的字号示意图也用同一套）：
        // 自适应 = 每格各自最大；手动 = 绝对 sp/dp，同一字号给所有卡片；
        // 「一致」= 图标/名称小、数值/单位大的固定层级。
        CardStyle st = CardStyle.of(cellWidthPx, cellHeightPx, uniformFont,
                iconDp, nameSpManual, valueSpManual, unitSpManual,
                getResources().getDisplayMetrics().density,
                getResources().getDisplayMetrics().scaledDensity, false,
                Prefs.uniformValueSp(this));
        int padH = st.padH;
        int padV = st.padV;
        int innerW = st.innerW;
        int innerH = st.innerH;
        int labelH = st.labelH;
        int valueH = st.valueH;
        int iconPx = st.iconPx;
        int gapPx = st.gapPx;
        float labelSp = st.nameSp;
        float wantSp = st.valueSp;
        float unitRatio = st.unitRatio;
        if (ov != null) {
            if (ov.size[CardPrefs.SLOT_NAME] > 0) labelSp = ov.size[CardPrefs.SLOT_NAME];
            if (ov.size[CardPrefs.SLOT_VALUE] > 0) wantSp = ov.size[CardPrefs.SLOT_VALUE];
            if (ov.size[CardPrefs.SLOT_UNIT] > 0 && wantSp > 0) {
                unitRatio = ov.size[CardPrefs.SLOT_UNIT] / wantSp;
            }
            if (ov.size[CardPrefs.SLOT_ICON] > 0) iconPx = dp(ov.size[CardPrefs.SLOT_ICON]);
        }

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setGravity(Gravity.CENTER);
        card.setBackground(round(Theme.mainCard, 10, Theme.groupStroke(p.group), 1));
        card.setPadding(padH, padV, padH, padV);
        card.setTag(key);

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);

        ImageView icon = new ImageView(this);
        // icon == 0：用户在「添加 PID」里选了「无」，图标位一并不占，别给名字留个空槽
        if (p.icon != 0) {
            icon.setImageResource(p.icon);
            // 图标本身是青色描边矢量图，只有用户单独指定了颜色才染色
            if (iconColor != 0) icon.setColorFilter(iconColor);
        } else {
            icon.setVisibility(View.GONE);
        }
        top.addView(icon, new LinearLayout.LayoutParams(p.icon == 0 ? 0 : iconPx, iconPx));

        // 标签：放得下用全名，放不下换短名，再不行才省略号
        TextView name = new TextView(this);
        name.setText(labelFor(p, labelSp, Math.max(dp(12),
                p.icon == 0 ? innerW : innerW - iconPx - gapPx)));
        name.setTextColor(nameColor);
        name.setTextSize(TypedValue.COMPLEX_UNIT_SP, labelSp);
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.END);
        name.setIncludeFontPadding(false);
        name.setGravity(Gravity.CENTER_VERTICAL);
        name.setLineSpacing(0f, 1f);
        LinearLayout.LayoutParams nameLp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        nameLp.leftMargin = gapPx;
        top.addView(name, nameLp);
        card.addView(top, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, labelH));

        TextView value = new TextView(this);
        value.setText("--");
        value.setTextColor(accent);
        value.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
        value.setTextSize(TypedValue.COMPLEX_UNIT_SP, wantSp);
        value.setSingleLine(true);
        value.setEllipsize(TextUtils.TruncateAt.END);
        value.setIncludeFontPadding(false);
        value.setLineSpacing(0f, 1f);
        value.setGravity(Gravity.CENTER_VERTICAL);
        card.addView(value, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, valueH));

        cardTexts.put(key, new CardText(wantSp, unitRatio, innerW, accent, unitColor,
                st.autoFitValue));
        renderValue(key, value, p, "--");
        valueViews.put(key, value);

        return wrapCell(key, p, card, cellHeightPx);
    }

    /** 长按卡片后，把 × 亮在这张卡片的右上角。 */
    private void showCloseButton(String key) {
        TextView c = closeViews.get(key);
        if (c == null) {
            cardEditKey = null;
            return;
        }
        if (cardEditKey != null && !cardEditKey.equals(key)) hideCloseButton();
        c.setVisibility(View.VISIBLE);
        c.bringToFront();
        cardEditKey = key;
    }

    private void hideCloseButton() {
        if (cardEditKey == null) return;
        TextView c = closeViews.get(cardEditKey);
        if (c != null) c.setVisibility(View.GONE);
        cardEditKey = null;
    }

    /**
     * 手指按在屏幕任何地方时，只要不是按在「亮着 × 的那张卡片」或那个 × 上，
     * 就收起 ×。滚动列表、点空白、点别的卡片都算「点别处」。
     */
    @Override
    public boolean dispatchTouchEvent(MotionEvent ev) {
        if (ev.getActionMasked() == MotionEvent.ACTION_DOWN && cardEditKey != null) {
            if (!hitEditingCard(ev.getRawX(), ev.getRawY())) hideCloseButton();
        }
        return super.dispatchTouchEvent(ev);
    }

    /** 落点是否在编辑中的卡片（含右上角 ×）范围内；× 周围放宽一点，好点中。 */
    private boolean hitEditingCard(float x, float y) {
        String k = cardEditKey;
        if (k == null) return false;
        if (within(closeViews.get(k), x, y, dp(8))) return true;
        return within(gridBox == null ? null : gridBox.findViewWithTag(k), x, y, 0);
    }

    private boolean within(View v, float x, float y, int slop) {
        if (v == null || v.getVisibility() != View.VISIBLE || v.getWidth() <= 0) return false;
        int[] loc = new int[2];
        v.getLocationOnScreen(loc);
        return x >= loc[0] - slop && x <= loc[0] + v.getWidth() + slop
                && y >= loc[1] - slop && y <= loc[1] + v.getHeight() + slop;
    }

    /**
     * 关闭一张卡片：从顺序里真正删掉，后面的项顶上，末尾留空框（不自动补）。
     * 格数减一（自动 8 → 删 1 个变「7 格」，设置页标题跟着变），空框只是视觉补位。
     */
    private void closeCard(String key) {
        Pid p = PidTable.byKey(key);
        order.remove(key);
        Prefs.saveOrder(this, order);
        // 删一个，格数跟着减一：自动(0)时按默认 8 格减，手动时按当前格数减
        int before = Prefs.gridCount(this);
        if (before <= 0) before = 8;
        // 至少留 1 格：以前减到 0 会被当成「自动」，界面一下子又冒出 8 项
        int after = Math.max(1, before - 1);
        Prefs.setGridCount(this, after);
        // 列数固化，保持删除后的矩形形状（横屏 4 列 / 竖屏 2 列），避免 bestColumns 反推乱排；
        // 只剩 1 格时列数也跟着收成 1，不然设置页会显示「1 格 / 3 列」。
        Prefs.setGridCols(this, Math.max(1, Math.min(columns, after)));
        lastValues.remove(key);
        cardEditKey = null;
        appendLog("INFO 已关闭「" + (p == null ? key : p.label) + "」");
        relayoutGrid();
        refreshValues();
        syncSensors();
    }

    private boolean startCardDrag(View v, String key) {
        ClipData data = ClipData.newPlainText("obd-pid", key);
        View.DragShadowBuilder shadow = new View.DragShadowBuilder(v);
        boolean ok;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            ok = v.startDragAndDrop(data, shadow, key, 0);
        } else {
            ok = v.startDrag(data, shadow, key, 0);
        }
        if (ok) {
            Toast.makeText(this, "拖到目标卡片上松手换位 · 点右上角 × 关闭这项",
                    Toast.LENGTH_SHORT).show();
        }
        return true;
    }

    private void moveCard(String from, String to) {
        if (from == null || to == null || from.equals(to)) return;
        int fi = order.indexOf(from);
        int ti = order.indexOf(to);
        if (fi < 0 || ti < 0) return;
        // 用移除前的目标下标插入：被拖动的卡片占据目标卡片原来的位置
        order.remove(fi);
        order.add(ti, from);
        Prefs.saveOrder(this, order);
        appendLog("INFO 卡片换位 " + PidTable.byKey(from).label
                + " → " + PidTable.byKey(to).label);
        ui.post(new Runnable() {
            @Override
            public void run() {
                fillGrid();
                refreshValues();
            }
        });
    }

    /** 单卡覆盖色：设过就用，没设（0）用默认。 */
    private int pick(CardPrefs.Ov ov, int slot, int def) {
        return ov != null && ov.color[slot] != 0 ? ov.color[slot] : def;
    }

    private GradientDrawable round(int fill, int radiusDp, int strokeColor, int strokeWidthDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        d.setCornerRadius(dp(radiusDp));
        if (strokeWidthDp > 0) d.setStroke(dp(strokeWidthDp), strokeColor);
        return d;
    }

    private void rebuildUi() {
        setContentView(buildUi());
        if (statusView != null) statusView.setText(statusText);
        if (logView != null) logView.setText(logColorized());
        updateDataButton();
        updateOverlayButton();
        refreshValues();
        // 列数要等这一帧布局完才算出来（buildUi 里只给兜底值），晚一点再记日志，
        // 否则不管实际几列都写成「4 列布局」。
        final View v = logView;
        if (v != null) {
            v.post(new Runnable() {
                @Override
                public void run() {
                    appendLog("INFO 界面已刷新，当前 " + columns + " 列布局");
                }
            });
        }
    }

    // ---------------- 数据 ----------------

    private final DataSource.Listener listener = new DataSource.Listener() {
        @Override
        public void onStatus(final String status) {
            ui.post(new Runnable() {
                @Override
                public void run() {
                    if (status != null && status.startsWith("已连接")) {
                        btEverConnected = true;
                        reconnectTries = 0;
                        linkReady = true;
                        updateActionButtons();
                    }
                    setStatus(status);
                    if (status != null && ("连接断开".equals(status) || "已断开".equals(status)
                            || status.startsWith("异常"))) {
                        linkReady = false;
                        updateActionButtons();
                        handleLinkLost();
                    }
                }
            });
        }

        @Override
        public void onLog(final String line) {
            ui.post(new Runnable() {
                @Override
                public void run() {
                    appendLog(line);
                }
            });
        }

        @Override
        public void onSnapshot(HashMap<String, Float> values) {
            ObdDataStore.push(values);
            final HashMap<String, Float> copy = values;
            ui.post(new Runnable() {
                @Override
                public void run() {
                    applyFrame(copy);
                }
            });
        }

        @Override
        public void onSupported(final List<String> keys) {
            ui.post(new Runnable() {
                @Override
                public void run() {
                    supportedKeys.clear();
                    supportedKeys.addAll(keys);
                    if (supportedOnly) {
                        fillGrid();
                        refreshValues();
                    }
                    appendLog("INFO 本车支持 " + keys.size() + " 项参数，可长按卡片调整顺序");
                }
            });
        }
    };

    private void applyFrame(HashMap<String, Float> frame) {
        injectVirtual(frame);
        for (Map.Entry<String, Float> e : frame.entrySet()) {
            String key = e.getKey();
            Pid p = PidTable.byKey(key);
            if (p == null) continue;
            float v = e.getValue();
            lastValues.put(key, v);
            TextView tv = valueViews.get(key);
            if (tv != null) {
                renderValue(key, tv, p, p.format(v));
            }
        }
        long now = System.currentTimeMillis();
        // 转给测速页：车速、转速各存一份，附时间戳让对面判断新鲜度
        Float sp = lastValues.get("010D");
        if (sp != null) linkSpeed = sp;
        Float rp = lastValues.get("010C");
        if (rp != null) linkRpm = rp;
        linkAt = now;
        linkMock = mockMode;
    }

    /**
     * 派生项：百公里油耗 = 空气流量换算的 L/h ÷ 车速 × 100。
     * 汽油按 AFR 14.7、密度 0.74kg/L 折算，系数 0.3311；
     * 没有 MAF（柴油车、部分新车）或车速低于 5km/h 时不出值，卡片显示 --。
     */
    private void injectVirtual(HashMap<String, Float> frame) {
        Float maf = frame.get("0110");
        Float spd = frame.get("010D");
        if (maf == null || spd == null || maf <= 0f || spd < 5f) {
            frame.remove("FUELEFF");
            return;
        }
        float eff = maf * 0.3311f * 100f / spd;
        if (eff < 0f) eff = 0f;
        if (eff > 99.9f) eff = 99.9f;
        frame.put("FUELEFF", eff);
    }

    private void refreshValues() {
        for (Map.Entry<String, Float> e : lastValues.entrySet()) {
            TextView tv = valueViews.get(e.getKey());
            Pid p = PidTable.byKey(e.getKey());
            if (tv != null && p != null) {
                renderValue(e.getKey(), tv, p, p.format(e.getValue()));
            }
        }
    }

    // ---------------- 手机传感器 ----------------

    /** 界面里有没有传感器项；有才注册监听，没有就停掉省电。 */
    private boolean sensorBound;

    private final Runnable sensorTick = new Runnable() {
        @Override
        public void run() {
            if (!sensorBound || isFinishing()) return;
            pushSensors();
            ui.postDelayed(this, 400L);
        }
    };

    private void syncSensors() {
        boolean need = false;
        for (String k : visibleKeys()) {
            if (PhoneSensors.isSensorKey(k)) {
                need = true;
                break;
            }
        }
        ui.removeCallbacks(sensorTick);
        if (!need) {
            if (sensorBound) {
                sensorBound = false;
                PhoneSensors.get().stop();
            }
            return;
        }
        if (!sensorBound) {
            sensorBound = true;
            PhoneSensors.get().start(this);
        } else {
            // 用户可能刚在设置页授了定位权限、或刚打开系统定位开关，
            // 回到主界面时重试一次，不用杀进程重启。
            PhoneSensors.get().retryGnss(this);
        }
        pushSensors();
        ui.postDelayed(sensorTick, 400L);
    }

    /** 把传感器当前值刷到对应的卡片上（只刷屏上真有的那几项）。 */
    private void pushSensors() {
        Map<String, Float> snap = PhoneSensors.get().snapshot();
        for (Map.Entry<String, Float> e : snap.entrySet()) {
            String key = e.getKey();
            TextView tv = valueViews.get(key);
            if (tv == null) continue;
            Pid p = PidTable.byKey(key);
            if (p == null) continue;
            float v = e.getValue();
            lastValues.put(key, v);
            renderValue(key, tv, p, p.format(v));
        }
        // GNSS 拿不到数据时不会进 snapshot，这里单独把原因刷上屏
        if (PhoneSensors.get().gnssBlockText() != null) {
            for (String k : PhoneSensors.GNSS_KEYS) {
                TextView tv = valueViews.get(k);
                if (tv == null) continue;
                Pid p = PidTable.byKey(k);
                if (p != null) renderValue(k, tv, p, "--");
            }
        }
    }

    private void startSource(DataSource source) {
        stopSource();
        linkReady = false;
        current = source;
        mockMode = source instanceof MockDataSource;
        sourceText = "数据源: " + source.describe();
        mockFlag = source instanceof MockDataSource;
        updateDataButton();
        updateActionButtons();
        source.start(listener);
    }

    private void stopSource() {
        if (current != null) {
            current.stop();
            current = null;
        }
        mockMode = false;
        linkReady = false;
        updateDataButton();
        updateActionButtons();
    }

    private void toggleData() {
        if (current != null) {
            boolean wasMock = mockMode;
            // 用户主动停止：放弃看护，别让它自动重连回来
            wantConnected = false;
            btRestartTried = false;
            reconnectTries = 0;
            ui.removeCallbacks(reconnectRunnable);
            stopSource();
            mockFlag = false;
            setStatus("已断开");
            appendLog(wasMock ? "INFO 已停止模拟数据" : "INFO 已断开数据源");
            return;
        }
        startSource(new MockDataSource());
        setStatus("模拟模式运行中");
    }

    private void updateDataButton() {
        if (dataButton == null) return;
        if (current != null) {
            dataButton.setText("停止");
            paintChip(dataButton, Theme.red, 0xFF2B0B06);
        } else {
            dataButton.setText("模拟");
            paintChip(dataButton, Theme.amber, 0xFF2A1C05);
        }
    }

    /** 测速 / 检测随时可进：没连上时测速只能看 GPS，检测页会提示先连适配器。 */
    private void updateActionButtons() {
        if (speedButton != null) {
            speedButton.setEnabled(true);
            speedButton.setAlpha(1f);
        }
        if (dtcButton != null) {
            dtcButton.setEnabled(true);
            dtcButton.setAlpha(1f);
        }
    }

    private void openSpeed() {
        try {
            startActivity(new Intent(this, SpeedActivity.class));
        } catch (Exception e) {
            Toast.makeText(this, "打不开测速页：" + e.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    private void openDtc() {
        // 一个适配器同一时间只能开一条 SPP 通道，进检测页前先把实时采样停掉
        pendingReconnect = true;
        wantConnected = false;
        ui.removeCallbacks(reconnectRunnable);
        stopSource();
        try {
            startActivity(new Intent(this, DtcActivity.class));
        } catch (Exception e) {
            Toast.makeText(this, "打不开检测页：" + e.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    private void updateOverlayButton() {
        if (overlayButton == null) return;
        String want = OverlayService.RUNNING ? "关闭悬浮" : "悬浮";
        if (!want.contentEquals(overlayButton.getText())) overlayButton.setText(want);
    }

    /** 服务是异步启停的，多点延迟刷新按钮文案，避免状态停在上一次。 */
    private void refreshOverlayButtonSoon() {
        for (final long delay : new long[]{120L, 400L, 800L}) {
            ui.postDelayed(new Runnable() {
                @Override
                public void run() {
                    updateOverlayButton();
                }
            }, delay);
        }
    }

    private void setStatus(String s) {
        statusText = s;
        if (statusView != null) statusView.setText(s);
    }

    private void appendLog(String line) {
        logBuffer.append(line).append('\n');
        if (logBuffer.length() > 8000) {
            logBuffer.delete(0, logBuffer.length() - 8000);
        }
        if (logView == null) return;
        logView.setText(logColorized());
        if (logScroll != null) {
            logScroll.post(new Runnable() {
                @Override
                public void run() {
                    logScroll.fullScroll(View.FOCUS_DOWN);
                }
            });
        }
    }

    /** 日志逐行上色：错误红、警告黄、其余用比原来更亮的正文灰，方便一眼扫到异常。 */
    private CharSequence logColorized() {
        SpannableStringBuilder sb = new SpannableStringBuilder(logBuffer);
        int n = sb.length();
        int start = 0;
        while (start < n) {
            int end = start;
            while (end < n && sb.charAt(end) != '\n') end++;
            int color = Theme.label;
            char c0 = sb.charAt(start);
            if (c0 == 'E') color = Theme.red;          // ERR
            else if (c0 == 'W') color = Theme.amber;   // WARN
            else if (c0 == 'P') color = Theme.accent;  // POLL
            if (end > start) {
                sb.setSpan(new ForegroundColorSpan(color), start, end,
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            start = end + 1;
        }
        return sb;
    }

    // ---------------- 悬浮栏 / 小组件 ----------------

    private void toggleOverlay() {
        if (OverlayService.RUNNING) {
            Prefs.setOverlayOn(this, false);
            stopService(new Intent(this, OverlayService.class));
            // RUNNING 是在 Service.onDestroy 里置位的，晚一点再刷按钮
            refreshOverlayButtonSoon();
            Toast.makeText(this, "悬浮栏已关闭", Toast.LENGTH_SHORT).show();
            return;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "请先授予「显示在其他应用上层」权限", Toast.LENGTH_LONG).show();
            try {
                startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:" + getPackageName())));
            } catch (Exception e) {
                appendLog("ERR 无法打开悬浮窗权限页: " + e);
            }
            return;
        }
        if (!startOverlay()) return;
        Prefs.setOverlayOn(this, true);
        updateOverlayButton();
        refreshOverlayButtonSoon();
        ui.postDelayed(new Runnable() {
            @Override
            public void run() {
                OverlayService.setInteractive(true);
            }
        }, 500);
        appendLog("INFO 悬浮栏已启动；按住可拖到屏幕任意位置，锁定后完全穿透");
    }

    private boolean startOverlay() {
        try {
            Intent intent = new Intent(this, OverlayService.class);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(intent);
            } else {
                startService(intent);
            }
            return true;
        } catch (Exception e) {
            appendLog("ERR 悬浮栏启动失败: " + e);
            return false;
        }
    }

    /**
     * 上次是开着悬浮栏的，这次进来自动恢复 —— 关掉应用、被系统杀进程、重启车机都一样。
     * 开关状态存在 Prefs.K_OVERLAY_ON，用户自己点「关闭悬浮」时才会写成 false。
     */
    private void restoreOverlaySoon() {
        if (!Prefs.overlayOn(this)) return;
        ui.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (isFinishing()) return;
                if (OverlayService.RUNNING) return;
                if (!Prefs.overlayOn(MainActivity.this)) return;
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(MainActivity.this)) {
                    appendLog("WARN 悬浮栏上次是开着的，但悬浮窗权限被收回了");
                    return;
                }
                if (!startOverlay()) return;
                appendLog("INFO 已恢复上次开着的悬浮栏");
                refreshOverlayButtonSoon();
                ui.postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        OverlayService.setInteractive(true);
                    }
                }, 500);
            }
        }, 700);
    }

    /** 悬浮栏显示哪些参数（不限项数）。 */
    private void showOverlayConfig() {
        pickKeys("悬浮栏显示内容（不限项数）", Prefs.overlayKeys(this),
                new KeySaver() {
                    @Override
                    public void save(List<String> keys) {
                        Prefs.saveOverlayKeys(MainActivity.this, keys);
                        appendLog("INFO 悬浮栏显示项更新为 " + keys.size() + " 项");
                        OverlayService.reloadConfig();
                    }
                });
    }

    private interface KeySaver {
        void save(List<String> keys);
    }

    private void pickKeys(String title, List<String> selected, final KeySaver saver) {
        // 跟主界面「换数据」统一：5 大类 → 小类 → 具体项，带「上一步」和已选数量
        UiDialog.pickOverlayKeys(this, selected, new UiDialog.KeysSave() {
            @Override
            public void onSave(List<String> keys) {
                saver.save(keys);
            }
        });
    }

    private void showPrefixDialog() {
        final String[] items = {"图标", "文字", "不显示前缀"};
        final String[] values = {"icon", "text", "none"};
        String cur = Prefs.overlayMode(this);
        int idx = 0;
        for (int i = 0; i < values.length; i++) {
            if (values[i].equals(cur)) idx = i;
        }
        UiDialog.choose(this, "悬浮栏每项前缀", items, idx, new UiDialog.Pick() {
            @Override
            public void onPick(int i) {
                Prefs.putString(MainActivity.this, Prefs.K_OVERLAY_MODE, values[i]);
                OverlayService.reloadConfig();
            }
        });
    }

    // ---------------- 设置面板 ----------------






    /** 申请 / 检测 root（su）。成功后可把悬浮栏拖到状态栏上。 */

    /**
     * 启动时静默复查 root：之前授权过就每次都复查（Magisk 已记住授权，不会再弹窗）；
     * 从没问过则问一次，被拒绝后不再自动打扰，等用户点设置里的「Root 权限」再申请。
     */
    private void autoProbeRootOnLaunch() {
        final boolean ok = Prefs.getBool(this, K_ROOT_OK, false);
        final boolean asked = Prefs.getBool(this, K_ROOT_ASKED, false);
        if (!ok && asked) return;
        new Thread(new Runnable() {
            @Override
            public void run() {
                final String state = probeRoot();
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        rootState = state;
                        Prefs.putBool(MainActivity.this, K_ROOT_ASKED, true);
                        Prefs.putBool(MainActivity.this, K_ROOT_OK, state.startsWith("已"));
                        if (state.startsWith("已")) {
                            Prefs.setOverlayOverStatusBar(MainActivity.this, true);
                            OverlayService.refreshTopLimit();
                        }
                    }
                });
            }
        }).start();
    }

    /** 执行 su -c id，判断是否拿到 uid=0。stdout/stderr 分别异步读，避免管道阻塞。 */
    private static String probeRoot() {
        Process p = null;
        try {
            p = Runtime.getRuntime().exec(new String[]{"su", "-c", "id"});
            final StringBuilder out = new StringBuilder();
            final StringBuilder err = new StringBuilder();
            Thread t1 = drain(p.getInputStream(), out);
            Thread t2 = drain(p.getErrorStream(), err);
            t1.join(20000);
            t2.join(3000);
            try {
                p.waitFor();
            } catch (InterruptedException ignored) {
            }
            String o = out.toString();
            if (o.contains("uid=0")) return "已授权（root）";
            String e = err.toString().toLowerCase();
            if (e.contains("denied") || e.contains("rejected")
                    || e.contains("refused") || e.contains("not allowed")) {
                return "未授权（已拒绝）";
            }
            return "未授权";
        } catch (Exception ex) {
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

    private static Thread drain(final java.io.InputStream in, final StringBuilder sink) {
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                BufferedReader r = null;
                try {
                    r = new BufferedReader(new InputStreamReader(in));
                    String line;
                    while ((line = r.readLine()) != null) sink.append(line).append('\n');
                } catch (Exception ignored) {
                } finally {
                    if (r != null) {
                        try {
                            r.close();
                        } catch (Exception ignored) {
                        }
                    }
                }
            }
        });
        t.setDaemon(true);
        t.start();
        return t;
    }


    private void toggleTheme() {
        boolean light = Prefs.getBool(this, Prefs.K_LIGHT, false);
        Prefs.putBool(this, Prefs.K_LIGHT, !light);
        Theme.apply(this);
        rebuildUi();
        OverlayService.reloadConfig();
        Toast.makeText(this, Theme.dark ? "已切换深色模式" : "已切换白天模式",
                Toast.LENGTH_SHORT).show();
    }

    /** 从全屏设置页返回时核对显示偏好：主题变了整页重绘，工具栏变了只切可见性。 */
    private void syncDisplayPrefs() {
        // 颜色改过就整页重建：卡片背景 / 名称 / 数值 / 单位 / 图标都写在 View 上，
        // 不重建只能看到旧颜色。
        long sig = Prefs.colorSignature(this);
        if (sig != appliedColorSig) {
            appliedColorSig = sig;
            Theme.apply(this);
            rebuildUi();
            OverlayService.reloadConfig();
            return;
        }
        boolean light = Prefs.getBool(this, Prefs.K_LIGHT, false);
        boolean bar = Prefs.showBar(this);
        int grid = Prefs.gridCount(this);
        int gridCols = Prefs.gridCols(this);
        if (light != appliedLight) {
            appliedLight = light;
            Theme.apply(this);
            rebuildUi();
            OverlayService.reloadConfig();
        } else if (bar != appliedShowBar) {
            applyBarVisibility();
        }
        // 主界面显示方式改了：六种画法差别很大，整屏卡片重建
        int cardStyle = CardPrefs.globalStyle(this);
        if (cardStyle != appliedStyle) {
            appliedStyle = cardStyle;
            if (gridBox != null) {
                cardOvs = CardPrefs.load(this);
                fillGrid();
                refreshValues();
            }
            appendLog("INFO 显示方式：" + CardPrefs.STYLE_NAMES[cardStyle]);
        }
        // 来源角标开关：只影响卡片右下角那行小字，重建卡片即可
        boolean showSrc = Prefs.showSource(this);
        if (showSrc != appliedShowSource) {
            appliedShowSource = showSrc;
            fillGrid();
            refreshValues();
        }
        // 格子数量改了要重新排：先用新数量重算行列，再重建卡片
        if (grid != appliedGridCount || gridCols != appliedGridCols) {
            appliedGridCount = grid;
            appliedGridCols = gridCols;
            if (gridBox != null) {
                int w = lastGridW;
                int h = lastGridH;
                if (w > 0 && h > 0) applyGridMetrics(w, h);
                fillGrid();
                refreshValues();
                appendLog("INFO 主界面显示 " + (grid == 0 ? "自动" : grid + " 格"));
            }
        }
        // 四个字号百分比改了：卡片要按新字号重排（格子尺寸没变，不用动 applyGridMetrics）
        long fontSig = Prefs.fontSignature(this);
        if (fontSig != appliedFontSig) {
            appliedFontSig = fontSig;
            iconDp = Prefs.sizeIconDp(this);
            nameSpManual = Prefs.sizeNameSp(this);
            valueSpManual = Prefs.sizeValueSp(this);
            unitSpManual = Prefs.sizeUnitSp(this);
            uniformFont = Prefs.fontUniform(this);
            if (gridBox != null) {
                fillGrid();
                refreshValues();
            }
        }
    }

    private void applyBarVisibility() {
        appliedShowBar = Prefs.showBar(this);
        if (bottomBar != null) {
            bottomBar.setVisibility(appliedShowBar ? View.VISIBLE : View.GONE);
        }
    }



    // ---------------- 蓝牙 ----------------

    private boolean hasBtPermission() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            return checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)
                    == PackageManager.PERMISSION_GRANTED;
        }
        return checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
                && checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED;
    }

    private void requestBt() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            requestPermissions(new String[]{
                    Manifest.permission.BLUETOOTH_CONNECT,
                    Manifest.permission.BLUETOOTH_SCAN}, REQ_BT);
        } else {
            requestPermissions(new String[]{
                    Manifest.permission.ACCESS_FINE_LOCATION}, REQ_BT);
        }
    }

    /**
     * 常见 OBD 适配器的广播名关键字。名字只用来「排前面」和「快速命中」，
     * 不作准入门槛——杂牌常叫 CHX、KISSBOBO 甚至纯 MAC 尾号，认不出来的靠
     * bondedObdDevice() 的单一设备兜底和 SDP 探测来覆盖。
     */
    private static final String[] OBD_NAME_HINTS = {
            "obd", "elm", "vlink", "v-link", "konnwei", "vgate", "icar", "maxidiag",
            "kkl", "autophix", "launch", "obdlink", "veepeak", "obdcheck", "kw902",
            "carista", "kiwi", "thinkdiag", "thinkcar", "bafx", "vident", "easydiag",
            "x431", "fixd", "bluedriver", "drprix", "cancheck", "foxwell", "innova",
            "autel", "icar2", "obdii", "obd2", "miniol", "scantool"
    };

    private static final String[] AUDIO_NAME_HINTS = {
            "headset", "headphone", "audio", "buds", "airpods", "speaker",
            "soundbar", "car kit", "hands-free", "handsfree", "hfp", "a2dp"
    };

    private static boolean looksLikeObd(String name) {
        if (name == null) return false;
        String n = name.toLowerCase(Locale.US);
        for (String h : OBD_NAME_HINTS) {
            if (n.contains(h)) return true;
        }
        return false;
    }

    private static boolean looksLikeAudio(String name) {
        if (name == null) return false;
        String n = name.toLowerCase(Locale.US);
        for (String h : AUDIO_NAME_HINTS) {
            if (n.contains(h)) return true;
        }
        return false;
    }

    private String safeName(BluetoothDevice d) {
        try {
            String n = d.getName();
            return n == null ? "OBD 适配器" : n;
        } catch (SecurityException e) {
            return "OBD 适配器";
        }
    }

    /**
     * 启动时自动连接：上次设备 > 历史里还配对着的设备 > 已配对里像 OBD 的 > 扫描。
     * 自动连接可以在设置里关掉；蓝牙没开（或休眠）时先自己打开再连。
     */
    /**
     * 连接看护：
     * ① 连上过又断（熄火、跑远、适配器休眠）→ 静默重连，不动蓝牙开关，避免断掉车载免提；
     * ② 从没连上 → root 下重启蓝牙强制重连一次，并弹窗告知；
     * ③ 没有 root，或已经重启过 → 只做一次普通重试，不反复折腾。
     */
    private void handleLinkLost() {
        if (!wantConnected || current == null) return;
        final boolean isBt = Conn.SPP.equals(Prefs.connType(this));

        if (btEverConnected) {
            if (reconnectTries < 3) {
                reconnectTries++;
                appendLog("INFO 链路中断，3 秒后自动重连（第 " + reconnectTries + " 次）");
                setStatus("重连中…");
                stopSource();
                ui.postDelayed(reconnectRunnable, 3000L);
            } else {
                wantConnected = false;
                setStatus("已断开");
                appendLog("WARN 连续 3 次重连失败，停止自动重连");
            }
            return;
        }

        if (isBt && !btRestartTried) {
            btRestartTried = true;
            stopSource();
            appendLog("WARN 蓝牙连接失败，检查 root 权限");
            setStatus("连接失败");
            new Thread(new Runnable() {
                @Override
                public void run() {
                    final boolean root = RootShell.available();
                    if (!root) {
                        ui.post(new Runnable() {
                            @Override
                            public void run() {
                                wantConnected = false;
                                setStatus("未连接");
                                appendLog("WARN 连接失败，且没有 root 权限，无法重启蓝牙");
                            }
                        });
                        return;
                    }
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            appendLog("WARN 无法连接 OBD，重启蓝牙后重试");
                            appendLog("WARN 若系统蓝牙一直显示连接中：重新插拔 OBD，再连接并输入 0000 或 1234");
                            UiDialog.info(MainActivity.this, "无法连接 OBD",
                                    "蓝牙连接失败，正在重启蓝牙并自动重连。\n"
                                            + "如果系统蓝牙一直显示「正在连接」，请重新插拔 OBD，"
                                            + "再次连接并输入配对密码 0000 或 1234。\n"
                                            + "密码不对就再插拔一次，重新输入。",
                                    "知道了");
                        }
                    });
                    final boolean ok = RootShell.restartBluetooth();
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            if (!ok) {
                                wantConnected = false;
                                setStatus("未连接");
                                appendLog("WARN 重启蓝牙失败");
                                return;
                            }
                            appendLog("INFO 蓝牙已重启，等待系统就绪后重连");
                            ui.postDelayed(reconnectRunnable, 4500L);
                        }
                    });
                }
            }, "obd-recover").start();
            return;
        }

        if (reconnectTries < 1) {
            reconnectTries++;
            appendLog("INFO 3 秒后重试连接");
            stopSource();
            ui.postDelayed(reconnectRunnable, 3000L);
        } else {
            wantConnected = false;
            setStatus("未连接");
        }
    }

    private final Runnable reconnectRunnable = new Runnable() {
        @Override
        public void run() {
            if (!wantConnected) return;
            autoRun = false;
            userInitiated = true;   // 用户此前已表达连接意图，绕过「自动连接已关」的开关
            autoConnect();
        }
    };

    private void autoConnect() {
        if (current != null || autoRun) return;
        if (!Prefs.autoConnect(this) && !userInitiated) {
            setStatus("待机（自动连接已关）");
            appendLog("INFO 自动连接已关，点「连接蓝牙设备」选择适配器");
            return;
        }
        autoRun = true;
        userInitiated = false;
        try {
            adapter = BluetoothAdapter.getDefaultAdapter();
        } catch (Exception e) {
            adapter = null;
        }
        if (adapter == null) {
            setStatus("无蓝牙硬件");
            appendLog("WARN 本机没有蓝牙适配器，可点「模拟」查看界面");
            return;
        }
        if (!hasBtPermission()) {
            autoRun = false;
            requestBt();
            return;
        }
        try {
            if (!adapter.isEnabled()) {
                // 车机上蓝牙常年休眠：不再等用户点，直接打开（Root 下用系统服务，最稳）
                setStatus("正在打开蓝牙…");
                appendLog("INFO 检测到蓝牙未开启，自动打开");
                if (!switchBluetooth(true)) {
                    setStatus("蓝牙未开启");
                    appendLog("WARN 无法自动打开蓝牙，请检查系统设置");
                    return;
                }
                btWaitTries = 0;
                ui.removeCallbacks(btWaitRetry);
                ui.postDelayed(btWaitRetry, 1200);
                return;
            }
            BluetoothDevice dev = preferredDevice();
            String why = "上次设备";
            if (dev == null) {
                dev = bondedObdDevice();
                why = "已配对 OBD";
            }
            if (dev != null) {
                connectDevice(dev, why);
            } else {
                setStatus("未连接");
                appendLog("INFO 没找到已配对的 OBD，改为扫描附近设备");
                startScan();
            }
        } catch (SecurityException e) {
            appendLog("ERR 蓝牙权限: " + e);
            setStatus("缺少蓝牙权限");
        } catch (Exception e) {
            appendLog("ERR 自动连接: " + e);
            setStatus("未连接");
        }
    }

    /** 打开 / 关闭蓝牙：先走系统 API，被拒（targetSdk 33+）再用 root 命令兜底。 */
    private boolean switchBluetooth(boolean on) {
        try {
            if (adapter == null) adapter = BluetoothAdapter.getDefaultAdapter();
            if (adapter == null) return false;
            if (adapter.isEnabled() == on) return true;
            try {
                if (on ? adapter.enable() : adapter.disable()) return true;
            } catch (Exception ignored) {
            }
            RootShell.exec(on ? "svc bluetooth enable" : "svc bluetooth disable");
            return true;
        } catch (Exception e) {
            appendLog("WARN 切换蓝牙失败: " + e);
            return false;
        }
    }

    private int btWaitTries;
    /** 等系统把蓝牙真正打开（车机上偶尔要几秒）再继续连接。 */
    private final Runnable btWaitRetry = new Runnable() {
        @Override
        public void run() {
            boolean on = false;
            try {
                on = adapter != null && adapter.isEnabled();
            } catch (Exception ignored) {
            }
            if (on) {
                appendLog("INFO 蓝牙已打开，继续连接");
                autoRun = false;
                autoConnect();
                return;
            }
            if (btWaitTries++ < 5) {
                ui.postDelayed(this, 1200);
                return;
            }
            setStatus("蓝牙未开启");
            appendLog("WARN 自动打开蓝牙失败，请在系统设置里手动打开");
        }
    };

    private boolean hasBondedDevices() {
        try {
            return adapter != null && !adapter.getBondedDevices().isEmpty();
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * 优先连的设备：上次连过的那个 > 历史列表里还处于配对状态的第一个。
     * 历史列表让用户换过适配器之后也能自动连回之前那台。
     */
    private BluetoothDevice preferredDevice() {
        BluetoothDevice d = savedDevice();
        if (d != null) return d;
        for (String[] h : Prefs.btHistory(this)) {
            try {
                BluetoothDevice x = adapter.getRemoteDevice(h[0]);
                if (x.getBondState() == BluetoothDevice.BOND_BONDED) return x;
            } catch (Exception ignored) {
            }
        }
        return null;
    }

    private BluetoothDevice savedDevice() {
        String mac = Prefs.lastMac(this);
        if (TextUtils.isEmpty(mac)) return null;
        try {
            BluetoothDevice d = adapter.getRemoteDevice(mac);
            if (d.getBondState() == BluetoothDevice.BOND_BONDED) return d;
        } catch (Exception ignored) {
        }
        return null;
    }

    private BluetoothDevice bondedObdDevice() {
        try {
            List<BluetoothDevice> list = new ArrayList<BluetoothDevice>(adapter.getBondedDevices());
            for (BluetoothDevice d : list) {
                if (looksLikeObd(safeName(d))) return d;
            }
            // 只有一个已配对设备时直接试它：杂牌适配器常叫 CHX、KISSBOBO 或纯 MAC 尾号，
            // 靠名字永远认不出来，而车机上通常就只配了这一个外设。
            // 但排除蓝牙耳机/音箱，否则会把车载免提当成 OBD 连。
            if (list.size() == 1 && !looksLikeAudio(safeName(list.get(0)))) {
                return list.get(0);
            }
        } catch (SecurityException ignored) {
        }
        return null;
    }

    private void connectDevice(BluetoothDevice d, String why) {
        final String name = safeName(d);
        final String mac = d.getAddress();
        wantConnected = true;
        btEverConnected = false;
        reconnectTries = 0;
        Prefs.rememberDevice(this, name, mac);
        Prefs.rememberBtHistory(this, mac, name);
        sourceText = name + " · " + mac;
        appendLog("LINK " + why + " " + name + " " + mac);
        startSource(new Elm327Client(name, mac,
                Prefs.getBool(this, Prefs.K_EV_PROBE, false), Prefs.vehProto(this),
                0, visibleKeys()));
        setStatus("连接中 " + name);
    }

    private void startScan() {
        userInitiated = true;
        if (adapter == null) {
            try {
                adapter = BluetoothAdapter.getDefaultAdapter();
            } catch (Exception ignored) {
            }
        }
        if (adapter == null) {
            showDialog("没有蓝牙适配器", "当前设备不提供蓝牙硬件，可点「模拟」验证界面。");
            return;
        }
        if (!hasBtPermission()) {
            autoRun = false;
            requestBt();
            return;
        }
        if (discoveryOn) return;
        try {
            if (!adapter.isEnabled()) {
                setStatus("蓝牙未开启");
                startActivityForResult(new Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE), REQ_ENABLE);
                return;
            }
            registerBtReceiver();
            boolean ok = adapter.startDiscovery();
            if (!ok) {
                appendLog("WARN 无法启动蓝牙扫描");
                setStatus("未连接");
                return;
            }
            discoveryOn = true;
            setStatus("扫描 OBD 设备…");
            appendLog("SCAN 开始搜索附近蓝牙（12 秒）");
            ui.postDelayed(scanTimeout, 12000L);
        } catch (SecurityException e) {
            appendLog("ERR 扫描失败: " + e);
        } catch (Exception e) {
            appendLog("ERR 扫描异常: " + e);
        }
    }

    private final Runnable scanTimeout = new Runnable() {
        @Override
        public void run() {
            if (!discoveryOn) return;
            stopScan();
            setStatus("未连接");
            appendLog("SCAN 未发现 OBD 设备，请点「连接」手动选择");
        }
    };

    private void stopScan() {
        discoveryOn = false;
        ui.removeCallbacks(scanTimeout);
        try {
            if (adapter != null && adapter.isDiscovering()) adapter.cancelDiscovery();
        } catch (Exception ignored) {
        }
        unregisterBtReceiver();
    }

    private void registerBtReceiver() {
        if (btReceiver != null) return;
        btReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                String action = intent.getAction();
                if (BluetoothDevice.ACTION_FOUND.equals(action)) {
                    BluetoothDevice d = intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);
                    if (d == null) return;
                    String name = safeName(d);
                    appendLog("SCAN 发现 " + name + " " + d.getAddress());
                    if (looksLikeObd(name)) {
                        try {
                            stopScan();
                            // 不弹系统配对框：insecure RFCOMM 直接连，
                            // 少数必须加密的适配器由 BtSppTransport 内部回落到 secure 通道
                            appendLog("LINK 扫描命中 " + name + "，直接尝试连接");
                            connectDevice(d, "扫描命中");
                        } catch (Exception e) {
                            appendLog("ERR 连接失败: " + e);
                        }
                    }
                } else if (BluetoothDevice.ACTION_BOND_STATE_CHANGED.equals(action)) {
                    BluetoothDevice d = intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);
                    int state = intent.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, -1);
                    if (d == null) return;
                    String name = safeName(d);
                    if (state == BluetoothDevice.BOND_BONDED && looksLikeObd(name)) {
                        stopScan();
                        connectDevice(d, "配对完成");
                    }
                }
            }
        };
        IntentFilter f = new IntentFilter(BluetoothDevice.ACTION_FOUND);
        f.addAction(BluetoothDevice.ACTION_BOND_STATE_CHANGED);
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                registerReceiver(btReceiver, f, Context.RECEIVER_NOT_EXPORTED);
            } else {
                registerReceiver(btReceiver, f);
            }
        } catch (Exception e) {
            btReceiver = null;
            appendLog("WARN 注册扫描广播失败: " + e);
        }
    }

    private void unregisterBtReceiver() {
        if (btReceiver == null) return;
        try {
            unregisterReceiver(btReceiver);
        } catch (Exception ignored) {
        }
        btReceiver = null;
    }

    private void chooseDevice() {
        userInitiated = true;
        btRestartTried = false;
        reconnectTries = 0;
        ui.removeCallbacks(reconnectRunnable);
        if (!hasBtPermission()) {
            autoRun = false;
            requestBt();
            return;
        }
        try {
            adapter = BluetoothAdapter.getDefaultAdapter();
        } catch (Exception e) {
            adapter = null;
        }
        if (adapter == null) {
            showDialog("没有蓝牙适配器", "当前设备不提供蓝牙硬件，可点「模拟」验证界面与启动流程。");
            appendLog("WARN BluetoothAdapter == null");
            return;
        }
        try {
            if (!adapter.isEnabled()) {
                startActivityForResult(new Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE), REQ_ENABLE);
                return;
            }
        } catch (SecurityException e) {
            appendLog("ERR 读取蓝牙状态: " + e);
            return;
        }

        final List<String> labels = new ArrayList<String>();
        final List<String> addrs = new ArrayList<String>();
        final String lastMac = Prefs.lastMac(this);
        try {
            List<BluetoothDevice> bonded = new ArrayList<BluetoothDevice>(adapter.getBondedDevices());
            // 排序：上次设备 → 连过的历史设备（按最近顺序）→ 其他像 OBD 的 → 其余已配对设备
            List<BluetoothDevice> sorted = new ArrayList<BluetoothDevice>();
            BluetoothDevice last = null;
            for (BluetoothDevice d : bonded) {
                if (d.getAddress().equals(lastMac)) {
                    last = d;
                    sorted.add(0, d);
                    break;
                }
            }
            for (String[] h : Prefs.btHistory(this)) {
                if (last != null && h[0].equals(last.getAddress())) continue;
                for (BluetoothDevice d : bonded) {
                    if (d.getAddress().equals(h[0]) && !sorted.contains(d)) sorted.add(d);
                }
            }
            for (BluetoothDevice d : bonded) {
                if (!sorted.contains(d) && looksLikeObd(safeName(d))) sorted.add(d);
            }
            for (BluetoothDevice d : bonded) {
                if (!sorted.contains(d)) sorted.add(d);
            }
            java.util.Set<String> historyMacs = new java.util.HashSet<String>();
            for (String[] h : Prefs.btHistory(this)) historyMacs.add(h[0]);
            for (BluetoothDevice d : sorted) {
                String name = safeName(d);
                String mark;
                if (d.getAddress().equals(lastMac)) mark = "★ ";
                else if (historyMacs.contains(d.getAddress())) mark = "↺ ";
                else mark = "";
                labels.add(mark + name + "  ·  " + d.getAddress()
                        + (d.getAddress().equals(lastMac) ? "（上次）" : ""));
                addrs.add(d.getAddress());
            }
        } catch (SecurityException e) {
            showDialog("权限被拒绝", "读取已配对设备需要蓝牙权限，请重新授予。");
            return;
        }
        if (labels.isEmpty()) {
            labels.add("还没有已配对的设备，先扫描");
            addrs.add("");
        }
        labels.add("🔍 扫描附近设备");
        addrs.add("");

        final String[] labelArr = labels.toArray(new String[0]);
        UiDialog.choose(this, "选择 ELM327 设备", labelArr, 0, new UiDialog.Pick() {
            @Override
            public void onPick(int which) {
                String mac = addrs.get(which);
                if (mac.length() == 0) {
                    startScan();
                    return;
                }
                try {
                    BluetoothDevice d = adapter.getRemoteDevice(mac);
                    connectDevice(d, "手动选择");
                } catch (Exception e) {
                    appendLog("ERR 连接设备: " + e);
                }
            }
        });
    }

    private void showDialog(String title, String message) {
        UiDialog.info(this, title, message, "知道了");
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode != REQ_BT) return;
        boolean granted = grantResults.length > 0
                && grantResults[0] == PackageManager.PERMISSION_GRANTED;
        if (granted) {
            autoRun = false;
            autoConnect();
        } else {
            Toast.makeText(this, "蓝牙权限被拒绝", Toast.LENGTH_SHORT).show();
            appendLog("WARN 蓝牙权限被拒绝");
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_ENABLE) {
            autoRun = false;
            ui.postDelayed(new Runnable() {
                @Override
                public void run() {
                    autoConnect();
                }
            }, 900);
        }
    }

    @Override
    protected void onDestroy() {
        wantConnected = false;
        stopScan();
        stopSource();
        ui.removeCallbacks(btWaitRetry);
        ui.removeCallbacks(reconnectRunnable);
        super.onDestroy();
    }
}
