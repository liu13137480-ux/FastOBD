package com.fastobd.app;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.location.GnssStatus;
import android.location.GpsStatus;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.media.AudioManager;
import android.media.ToneGenerator;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * 加速测试（重写版）。
 *
 * <p>布局：顶部 6 个数据格，横屏一排、竖屏两排，按可用宽度自适应；
 * 中部只有圆环+实时时速+准备/暂停，整体在自己的容器里居中；
 * 横屏「左表右列」，竖屏纵向分区。三段实时测速默认为 0-50 / 0-100 / 0-150，
 * 均可长按改区间；每次触发或按暂停都会按当前区间标签落一条记录，记录可滚动。
 *
 * <p>速度优先取 OBD 快照，拿不到再退回 GPS。GPS 死区与防抖按精度自适应。
 */
public class SpeedActivity extends Activity implements LocationListener {

    private static final int REQ_LOC = 911;
    private static final String SP = "speed_test";
    /** 只保留 3 组：0-50 / 0-100 / 0-150（全部可长按修改）。 */
    private static final int SEG = 3;
    /** 记录上限：足够长，可滚动查看； Preference 里也不至于无限膨胀。 */
    private static final int HIST_MAX = 200;

    private final float[] from = {0f, 0f, 0f};
    private final float[] to = {50f, 100f, 150f};
    private final long[] tBegin = new long[SEG];
    private final long[] tDone = new long[SEG];
    private final long[] best = new long[SEG];
    /** 该段最近一次有效成绩的完成时刻，用于行内日期时间。 */
    private final long[] segWhen = new long[SEG];

    private final List<String> hLabel = new ArrayList<String>();
    private final List<String> hWhen = new ArrayList<String>();
    private final List<Long> hMs = new ArrayList<Long>();

    private LocationManager lm;
    private Gauge gauge;
    private TextView tvSpeed, tvSat, tvAlt, tvAcc, tvClock, tvHint, tvSrc;
    private TextView tvObdSpeed, tvRpm, tvMockTag;
    private TextView tvTimer, tvTimerUnit;
    private TextView btnReady, btnPause;
    private LinearLayout timerBox;
    private LinearLayout actRow;
    private LinearLayout histBox;
    private final TextView[] segLabels = new TextView[SEG];
    private final TextView[] segValues = new TextView[SEG];
    private final TextView[] segDates = new TextView[SEG];

    private float lastAlt = Float.NaN;
    private String lastClockText = "";

    // ---- 计时状态机：RUN 是默认（不按「准备」也能自动计时，老习惯不变）----
    private static final int ST_RUN = 0, ST_READY = 1, ST_PAUSE = 2;
    private int state = ST_RUN;
    private long readyAt = -1;
    private int lastCount = -1;
    private ToneGenerator tone;
    /** 清空后先「待命」：等车真正停稳再允许开新一趟。 */
    private boolean armed = true;

    private final Handler ui = new Handler(Looper.getMainLooper());

    private float gpsDeadband = 0.8f;
    private long gpsDebounceMs = 1200L;
    private float deadband = 0.8f;
    private long debounceMs = 1200L;

    private long movingSince;
    private long lastMoveAt;
    private float lastAccuracy;
    private int sats = -1;
    private float gpsSpeed;
    private boolean obdLive;
    private boolean mockLive;
    private boolean lastWasObd;
    private boolean wide;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        loadPrefs();
        setContentView(build());
        ensureLocation();
        ui.post(ticker);
    }

    @Override
    protected void onDestroy() {
        ui.removeCallbacks(ticker);
        stopGps();
        if (tone != null) {
            try {
                tone.release();
            } catch (Exception ignored) {
            }
            tone = null;
        }
        super.onDestroy();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (lm != null) startGps();
    }

    @Override
    protected void onPause() {
        stopGps();
        super.onPause();
    }

    /**
     * 清单里声明了自己处理 configChanges，旋转/分屏不会重建 Activity，
     * 所以这里必须把整棵视图按新的宽高重排，否则又变回「写死」。
     */
    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        setContentView(build());
        applyStatic();
        paintSegs();
        paintHistory();
    }

    // ---------------- 界面 ----------------

    private boolean isWide() {
        Configuration c = getResources().getConfiguration();
        int wDp = c.screenWidthDp;
        if (wDp <= 0) {
            wDp = Math.round(getResources().getDisplayMetrics().widthPixels
                    / getResources().getDisplayMetrics().density);
        }
        // 横屏一定一排；竖屏只有 ReallyWide（平板/车机竖屏）才一排。
        return c.orientation == Configuration.ORIENTATION_LANDSCAPE || wDp >= 640;
    }

    private View build() {
        wide = isWide();

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(0xFF05080C);
        root.setPadding(dp(12), dp(6), dp(12), dp(8));

        root.addView(buildTop(), new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(36)));

        LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ip.topMargin = dp(6);
        root.addView(buildInfo(), ip);

        LinearLayout body = new LinearLayout(this);
        body.setOrientation(wide ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);

        View stage = buildStage();
        View list = buildList();
        if (wide) {
            body.addView(stage, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.MATCH_PARENT, 1f));
            LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.MATCH_PARENT, 1.08f);
            rp.leftMargin = dp(12);
            body.addView(list, rp);
        } else {
            body.addView(stage, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
            lp.topMargin = dp(8);
            body.addView(list, lp);
        }
        LinearLayout.LayoutParams bodyLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        bodyLp.topMargin = dp(8);
        root.addView(body, bodyLp);

        tvHint = new TextView(this);
        tvHint.setText("长按分段成绩可改区间 · 找一段平直、安全的路再跑");
        tvHint.setTextColor(0xFF5C6770);
        tvHint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
        tvHint.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams hp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hp.topMargin = dp(4);
        root.addView(tvHint, hp);
        return root;
    }

    private View buildTop() {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);

        TextView back = new TextView(this);
        back.setText("‹  返回");
        back.setTextColor(0xFFD8DEE4);
        back.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        back.setPadding(dp(8), dp(6), dp(10), dp(6));
        back.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });
        bar.addView(back);

        TextView title = new TextView(this);
        title.setText("加速测试");
        title.setTextColor(0xFFFFFFFF);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setPadding(0, 0, dp(10), 0);
        bar.addView(title);

        tvMockTag = new TextView(this);
        tvMockTag.setText("模拟数据");
        tvMockTag.setTextColor(0xFF2A0713);
        tvMockTag.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        tvMockTag.setTypeface(Typeface.DEFAULT_BOLD);
        tvMockTag.setGravity(Gravity.CENTER);
        tvMockTag.setPadding(dp(9), 0, dp(9), 0);
        tvMockTag.setBackground(round(0xFFFF7EB6, 10, 0, 0));
        tvMockTag.setVisibility(MainActivity.mockFlag ? View.VISIBLE : View.GONE);
        bar.addView(tvMockTag, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(22)));

        View gap = new View(this);
        bar.addView(gap, new LinearLayout.LayoutParams(0, 1, 1f));

        tvSrc = new TextView(this);
        tvSrc.setText("等待数据");
        tvSrc.setTextColor(0xFFCBD5DE);
        tvSrc.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        tvSrc.setGravity(Gravity.CENTER);
        tvSrc.setPadding(dp(12), 0, dp(12), 0);
        tvSrc.setBackground(round(0xFF121A22, 11, 0xFF25313C, 1));
        bar.addView(tvSrc, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(26)));
        return bar;
    }

    /** 顶部 6 格：横屏 1×6，竖屏 2×3；按列数循环生成，不再写死行数。 */
    private View buildInfo() {
        final String[] labels = {"卫星", "精度", "海拔", "GPS 时间", "OBD 车速", "转速"};
        int cols = wide ? 6 : 3;

        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        for (int r = 0; r * cols < labels.length; r++) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            for (int c = 0; c < cols; c++) {
                int i = r * cols + c;
                if (i >= labels.length) break;
                TextView v = infoCell(row, labels[i]);
                if (i == 0) tvSat = v;
                else if (i == 1) tvAcc = v;
                else if (i == 2) tvAlt = v;
                else if (i == 3) tvClock = v;
                else if (i == 4) tvObdSpeed = v;
                else tvRpm = v;
            }
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (r > 0) lp.topMargin = dp(5);
            wrap.addView(row, lp);
        }

        if (tvClock != null) {
            tvClock.setText("--:--:--");
            tvClock.setTextSize(TypedValue.COMPLEX_UNIT_SP, wide ? 20f : 19f);
            tvClock.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
            tvClock.setSingleLine(true);
            tvClock.setGravity(Gravity.CENTER);
            tvClock.setTextScaleX(0.94f);
        }
        return wrap;
    }

    private TextView infoCell(LinearLayout row, String label) {
        LinearLayout cell = new LinearLayout(this);
        cell.setOrientation(LinearLayout.VERTICAL);
        cell.setGravity(Gravity.CENTER);
        cell.setMinimumHeight(dp(wide ? 58 : 54));
        cell.setPadding(dp(4), dp(6), dp(4), dp(6));
        cell.setBackground(round(0xFF0C1218, 10, 0xFF1B242D, 1));

        TextView l = new TextView(this);
        l.setText(label);
        l.setTextColor(0xFF7A858F);
        l.setTextSize(TypedValue.COMPLEX_UNIT_SP, wide ? 11f : 10.5f);
        l.setGravity(Gravity.CENTER);
        cell.addView(l);

        TextView v = new TextView(this);
        v.setText("--");
        v.setTextColor(0xFFEAF1F7);
        v.setTextSize(TypedValue.COMPLEX_UNIT_SP, wide ? 23f : 21f);
        v.setTypeface(Typeface.create("sans-serif-black", Typeface.BOLD));
        v.setGravity(Gravity.CENTER);
        v.setSingleLine(true);
        v.setIncludeFontPadding(false);
        LinearLayout.LayoutParams vp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        vp.topMargin = dp(1);
        cell.addView(v, vp);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        if (row.getChildCount() > 0) lp.leftMargin = dp(6);
        row.addView(cell, lp);
        return v;
    }

    /**
     * 中部：圆环撑满整块容器；时速数字在圆心偏上，倒计时/大计时与按钮叠在圆环下方缺口里，
     * 不再单独占行，最大化利用屏幕面积。
     */
    private View buildStage() {
        FrameLayout stage = new FrameLayout(this);

        gauge = new Gauge(this);
        stage.addView(gauge, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT, Gravity.CENTER));

        LinearLayout sc = new LinearLayout(this);
        sc.setOrientation(LinearLayout.VERTICAL);
        sc.setGravity(Gravity.CENTER);
        tvSpeed = new TextView(this);
        tvSpeed.setText("0");
        tvSpeed.setTextColor(0xFFFFFFFF);
        tvSpeed.setTextSize(TypedValue.COMPLEX_UNIT_SP, wide ? 108 : 96);
        tvSpeed.setTypeface(Typeface.create("sans-serif-black", Typeface.BOLD));
        tvSpeed.setShadowLayer(dp(16), 0f, 0f, 0x5535E0C8);
        tvSpeed.setIncludeFontPadding(false);
        tvSpeed.setGravity(Gravity.CENTER);
        sc.addView(tvSpeed);

        TextView unit = new TextView(this);
        unit.setText("km/h");
        unit.setTextColor(0xFF35E0C8);
        unit.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        unit.setTypeface(Typeface.DEFAULT_BOLD);
        unit.setGravity(Gravity.CENTER);
        sc.addView(unit);
        // 竖屏圆环更大、计时器更靠上，km/h 需多上移一点才不被 0.000 挡住
        sc.setTranslationY(dp(wide ? -40 : -44));
        stage.addView(sc, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));

        // 倒计时与大计时共用同一块，放在圆环下方缺口；删掉「0-100 km/h · 秒」标题
        LinearLayout ctrl = new LinearLayout(this);
        ctrl.setOrientation(LinearLayout.VERTICAL);
        ctrl.setGravity(Gravity.CENTER);

        timerBox = new LinearLayout(this);
        timerBox.setOrientation(LinearLayout.VERTICAL);
        timerBox.setGravity(Gravity.CENTER);
        // 计时器本体保持屏幕正中：左占位与右侧「秒」等宽，抵消秒字占用的宽度
        LinearLayout timerRow = new LinearLayout(this);
        timerRow.setOrientation(LinearLayout.HORIZONTAL);
        timerRow.setGravity(Gravity.CENTER_VERTICAL);
        int unitW = dp(wide ? 30 : 26);
        View leftPad = new View(this);
        timerRow.addView(leftPad, new LinearLayout.LayoutParams(unitW, 1));
        tvTimer = new TextView(this);
        tvTimer.setText("0.000");
        tvTimer.setTextColor(0xFF5FF3DA);
        tvTimer.setTextSize(TypedValue.COMPLEX_UNIT_SP, wide ? 76 : 64);
        tvTimer.setTypeface(Typeface.create("sans-serif-black", Typeface.BOLD));
        tvTimer.setShadowLayer(dp(16), 0f, 0f, 0x6635E0C8);
        tvTimer.setIncludeFontPadding(false);
        tvTimer.setGravity(Gravity.CENTER);
        tvTimer.setTextScaleX(0.94f);
        timerRow.addView(tvTimer, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        tvTimerUnit = new TextView(this);
        tvTimerUnit.setText("秒");
        tvTimerUnit.setTextColor(0xFF5FF3DA);
        tvTimerUnit.setTextSize(TypedValue.COMPLEX_UNIT_SP, wide ? 16 : 15);
        tvTimerUnit.setTypeface(Typeface.create("sans-serif-black", Typeface.BOLD));
        tvTimerUnit.setShadowLayer(dp(16), 0f, 0f, 0x6635E0C8);
        tvTimerUnit.setIncludeFontPadding(false);
        tvTimerUnit.setGravity(Gravity.CENTER);
        tvTimerUnit.setPadding(dp(4), dp(0), dp(0), dp(0));
        LinearLayout.LayoutParams unitLp = new LinearLayout.LayoutParams(unitW,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        // 与数字顶部区域齐平：垂直居中后略上移一点，不再飘到圆环上方
        unitLp.topMargin = dp(wide ? -12 : -10);
        timerRow.addView(tvTimerUnit, unitLp);
        timerBox.addView(timerRow, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        ctrl.addView(timerBox, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        actRow = new LinearLayout(this);
        actRow.setOrientation(LinearLayout.HORIZONTAL);
        actRow.setGravity(Gravity.CENTER);
        btnReady = actionButton("准备", 0xFF35E0C8, 0xFF04211D);
        btnReady.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startReady();
            }
        });
        actRow.addView(btnReady, new LinearLayout.LayoutParams(
                dp(wide ? 120 : 108), dp(wide ? 40 : 38)));

        btnPause = actionButton("暂停", 0xFFFFB547, 0xFF2A1C05);
        btnPause.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                togglePause();
            }
        });
        LinearLayout.LayoutParams p2 = new LinearLayout.LayoutParams(
                dp(wide ? 120 : 108), dp(wide ? 40 : 38));
        p2.leftMargin = dp(10);
        actRow.addView(btnPause, p2);
        LinearLayout.LayoutParams ap = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ap.topMargin = dp(4);
        ctrl.addView(actRow, ap);

        FrameLayout.LayoutParams cp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM);
        cp.bottomMargin = dp(wide ? 12 : 8);
        stage.addView(ctrl, cp);
        return stage;
    }

    private TextView actionButton(String text, int fill, int fg) {
        TextView b = new TextView(this);
        b.setText(text);
        b.setTextColor(fg);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setGravity(Gravity.CENTER);
        b.setBackground(round(fill, 20, 0, 0));
        return b;
    }

    /** 右侧/下半：3 组实时测速 + 可滚动的最近成绩。 */
    private View buildList() {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);

        LinearLayout segs = new LinearLayout(this);
        segs.setOrientation(LinearLayout.VERTICAL);
        for (int i = 0; i < SEG; i++) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(wide ? 54 : 52));
            lp.bottomMargin = dp(5);
            segs.addView(buildSegRow(i), lp);
        }
        col.addView(segs, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout histHead = new LinearLayout(this);
        histHead.setOrientation(LinearLayout.HORIZONTAL);
        histHead.setGravity(Gravity.CENTER_VERTICAL);
        TextView ht = new TextView(this);
        ht.setText("最近成绩");
        ht.setTextColor(0xFF8A939B);
        ht.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        histHead.addView(ht);
        View hs = new View(this);
        histHead.addView(hs, new LinearLayout.LayoutParams(0, 1, 1f));
        TextView hc = new TextView(this);
        hc.setText("长按清空");
        hc.setTextColor(0xFF4C565E);
        hc.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10);
        hc.setPadding(dp(8), dp(2), dp(2), dp(2));
        hc.setOnLongClickListener(new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                hLabel.clear();
                hWhen.clear();
                hMs.clear();
                savePrefs();
                paintHistory();
                Toast.makeText(SpeedActivity.this, "已清空测速记录", Toast.LENGTH_SHORT).show();
                return true;
            }
        });
        histHead.addView(hc);
        LinearLayout.LayoutParams hp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hp.topMargin = dp(8);
        col.addView(histHead, hp);

        ScrollView sc = new ScrollView(this);
        sc.setVerticalScrollBarEnabled(true);
        histBox = new LinearLayout(this);
        histBox.setOrientation(LinearLayout.VERTICAL);
        sc.addView(histBox, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        col.addView(sc, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        paintHistory();
        return col;
    }

    /** 一条分段：左区间+日期时间，右本轮实时计时；长按改区间。 */
    private View buildSegRow(final int i) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackground(round(0xFF0E141A, 10, 0xFF1E2730, 1));
        row.setPadding(dp(12), dp(4), dp(14), dp(4));

        LinearLayout left = new LinearLayout(this);
        left.setOrientation(LinearLayout.VERTICAL);
        TextView label = new TextView(this);
        label.setText(labelOf(i));
        label.setTextColor(0xFFA7B2BC);
        label.setTextSize(TypedValue.COMPLEX_UNIT_SP, wide ? 16 : 17);
        label.setTypeface(Typeface.DEFAULT_BOLD);
        segLabels[i] = label;
        left.addView(label);

        TextView when = new TextView(this);
        when.setText("—");
        when.setTextColor(0xFF4C565E);
        when.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        when.setSingleLine(true);
        when.setTextScaleX(0.9f);
        segDates[i] = when;
        left.addView(when);
        row.addView(left, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView val = new TextView(this);
        val.setText("--");
        val.setTextColor(0xFFFFFFFF);
        val.setTextSize(TypedValue.COMPLEX_UNIT_SP, wide ? 27 : 26);
        val.setTypeface(Typeface.create("sans-serif-black", Typeface.BOLD));
        val.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL);
        val.setSingleLine(true);
        val.setIncludeFontPadding(false);
        segValues[i] = val;
        row.addView(val, new LinearLayout.LayoutParams(
                dp(wide ? 118 : 108), ViewGroup.LayoutParams.WRAP_CONTENT));

        row.setOnLongClickListener(new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                editRange(i);
                return true;
            }
        });
        return row;
    }

    // ---------------- 渲染 ----------------

    private void paintSegs() {
        long now = System.currentTimeMillis();
        for (int i = 0; i < SEG; i++) {
            if (segLabels[i] != null) segLabels[i].setText(labelOf(i));
            if (segValues[i] != null) {
                if (tDone[i] > 0) {
                    segValues[i].setText(secs(tDone[i]));
                    segValues[i].setTextColor(0xFF35E0C8);
                } else if (tBegin[i] > 0 && state == ST_RUN) {
                    segValues[i].setText(secs(now - tBegin[i]));
                    segValues[i].setTextColor(0xFF5FF3DA);
                } else {
                    segValues[i].setText("--");
                    segValues[i].setTextColor(0xFFFFFFFF);
                }
            }
            if (segDates[i] != null) {
                segDates[i].setText(segWhen[i] > 0 ? stamp(segWhen[i]) : "—");
            }
        }
    }

    private void paintHistory() {
        if (histBox == null) return;
        histBox.removeAllViews();
        if (hMs.isEmpty()) {
            TextView e = new TextView(this);
            e.setText("还没有记录：跑完或按暂停会自动存一条");
            e.setTextColor(0xFF4C565E);
            e.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            e.setGravity(Gravity.CENTER);
            e.setPadding(0, dp(14), 0, dp(14));
            histBox.addView(e);
            return;
        }
        for (int i = 0; i < hMs.size(); i++) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(2), dp(5), dp(2), dp(5));

            LinearLayout left = new LinearLayout(this);
            left.setOrientation(LinearLayout.VERTICAL);
            TextView lab = new TextView(this);
            lab.setText(hLabel.get(i));
            lab.setTextColor(0xFFEAF1F7);
            lab.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
            lab.setTypeface(Typeface.DEFAULT_BOLD);
            left.addView(lab);

            TextView when = new TextView(this);
            when.setText(hWhen.get(i));
            when.setTextColor(0xFF7A858F);
            when.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
            when.setSingleLine(true);
            when.setTextScaleX(0.9f);
            left.addView(when);
            row.addView(left, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            TextView v = new TextView(this);
            v.setText(secs(hMs.get(i)));
            v.setTextColor(0xFFFFD166);
            v.setTextSize(TypedValue.COMPLEX_UNIT_SP, wide ? 21 : 20);
            v.setTypeface(Typeface.create(Typeface.MONOSPACE, Typeface.BOLD));
            v.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL);
            v.setSingleLine(true);
            v.setIncludeFontPadding(false);
            row.addView(v);

            TextView u = new TextView(this);
            u.setText(" 秒");
            u.setTextColor(0xFF6B757D);
            u.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
            u.setGravity(Gravity.BOTTOM);
            u.setPadding(0, 0, dp(4), dp(3));
            row.addView(u);

            final int idx = i;
            row.setOnLongClickListener(new View.OnLongClickListener() {
                @Override
                public boolean onLongClick(View v) {
                    if (idx >= 0 && idx < hMs.size()) {
                        hLabel.remove(idx);
                        hWhen.remove(idx);
                        hMs.remove(idx);
                        savePrefs();
                        paintHistory();
                        Toast.makeText(SpeedActivity.this, "已删除该条记录", Toast.LENGTH_SHORT).show();
                    }
                    return true;
                }
            });
            histBox.addView(row, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT));
        }
    }

    /** 重建视图后把已知静态值立刻贴回去，等下一拍 ticker 再刷新动态值。 */
    private void applyStatic() {
        if (tvSat != null) tvSat.setText(sats < 0 ? "--" : sats + " 颗");
        if (tvAcc != null) tvAcc.setText(lastAccuracy > 0.5f
                ? String.format(Locale.US, "%.0f m", lastAccuracy) : "--");
        if (tvAlt != null) tvAlt.setText(!Float.isNaN(lastAlt)
                ? String.format(Locale.US, "%.0f m", lastAlt) : "--");
        if (tvClock != null && lastClockText.length() > 0) tvClock.setText(lastClockText);
        if (tvObdSpeed != null) tvObdSpeed.setText(obdLive
                ? String.format(Locale.US, "%.0f", MainActivity.linkSpeed) : "--");
        if (tvRpm != null) {
            boolean hasRpm = obdLive && !Float.isNaN(MainActivity.linkRpm);
            tvRpm.setText(hasRpm ? String.format(Locale.US, "%.0f", MainActivity.linkRpm) : "--");
        }
        if (tvSrc != null) {
            // 右上角只显示数据源，不再重复显示「模拟数据」（标题栏左侧已有粉色标记）
            tvSrc.setText(obdLive ? "OBD 实时" : "GPS 车速");
            tvSrc.setTextColor(0xFFCBD5DE);
        }
        if (tvMockTag != null) tvMockTag.setVisibility(mockLive ? View.VISIBLE : View.GONE);
        if (btnPause != null) setPauseLabel("暂停".equals(btnPause.getText().toString())
                ? "暂停" : "清空");
    }

    // ---------------- 记录 ----------------

    private void recordResult(int idx, long ms, long at) {
        if (ms <= 0) return;
        hLabel.add(0, labelOf(idx));
        hWhen.add(0, stamp(at));
        hMs.add(0, ms);
        while (hMs.size() > HIST_MAX) {
            hLabel.remove(hLabel.size() - 1);
            hWhen.remove(hWhen.size() - 1);
            hMs.remove(hMs.size() - 1);
        }
        savePrefs();
        ui.post(new Runnable() {
            @Override
            public void run() {
                paintHistory();
            }
        });
    }

    private static String stamp(long at) {
        return new SimpleDateFormat("yyyy年MM月dd日 HH:mm:ss", Locale.US).format(new Date(at));
    }

    // ---------------- 定位 ----------------

    private void ensureLocation() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M
                && checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION}, REQ_LOC);
            return;
        }
        startGps();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode != REQ_LOC) return;
        if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            startGps();
        } else {
            Toast.makeText(this, "没有定位权限，只能用 OBD 车速测速", Toast.LENGTH_LONG).show();
            if (tvHint != null) tvHint.setText("没有定位权限：GPS 星数与海拔不可用，OBD 车速照常");
        }
    }

    private void startGps() {
        if (lm != null) return;
        try {
            lm = (LocationManager) getSystemService(Context.LOCATION_SERVICE);
            if (lm == null) {
                if (tvHint != null) tvHint.setText("本机没有定位服务：GPS 信息不可用，OBD 车速照常");
                return;
            }
            if (!lm.isProviderEnabled(LocationManager.GPS_PROVIDER) && !obdLive) {
                if (tvHint != null) tvHint.setText("系统定位（GPS）没开：没有 OBD 数据时测不出速度");
            }
            lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 200L, 1f, this);
            if (Build.VERSION.SDK_INT >= 24) {
                lm.registerGnssStatusCallback(gnssCallback, null);
            } else {
                lm.addGpsStatusListener(gpsStatus);
            }
        } catch (SecurityException e) {
            lm = null;
            if (tvHint != null) tvHint.setText("没有定位权限：" + e.getMessage());
        } catch (Exception e) {
            lm = null;
        }
    }

    private void stopGps() {
        if (lm == null) return;
        try {
            lm.removeUpdates(this);
            if (Build.VERSION.SDK_INT >= 24) {
                lm.unregisterGnssStatusCallback(gnssCallback);
            } else {
                lm.removeGpsStatusListener(gpsStatus);
            }
        } catch (Exception ignored) {
        }
        lm = null;
    }

    private final GnssStatus.Callback gnssCallback = new GnssStatus.Callback() {
        @Override
        public void onSatelliteStatusChanged(GnssStatus status) {
            int used = 0;
            for (int i = 0; i < status.getSatelliteCount(); i++) {
                if (status.usedInFix(i)) used++;
            }
            sats = used;
            ui.post(new Runnable() {
                @Override
                public void run() {
                    if (tvSat != null) tvSat.setText(sats < 0 ? "--" : sats + " 颗");
                }
            });
        }
    };

    private final GpsStatus.Listener gpsStatus = new GpsStatus.Listener() {
        @Override
        public void onGpsStatusChanged(int event) {
            try {
                int n = 0;
                for (android.location.GpsSatellite s : lm.getGpsStatus(null).getSatellites()) n++;
                sats = n;
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        if (tvSat != null) tvSat.setText(sats < 0 ? "--" : sats + " 颗");
                    }
                });
            } catch (Exception ignored) {
            }
        }
    };

    @Override
    public void onLocationChanged(Location loc) {
        if (loc == null) return;
        float acc = loc.hasAccuracy() ? loc.getAccuracy() : 99f;
        lastAccuracy = acc;
        applyAccuracy(acc);

        float v = loc.hasSpeed() ? loc.getSpeed() * 3.6f : 0f;
        gpsSpeed = Math.max(0f, v);

        if (tvAcc != null) {
            tvAcc.setText(acc > 0.5f ? String.format(Locale.US, "%.0f m", acc) : "--");
        }
        if (loc.hasAltitude()) lastAlt = (float) loc.getAltitude();
        if (tvAlt != null) {
            tvAlt.setText(!Float.isNaN(lastAlt)
                    ? String.format(Locale.US, "%.0f m", lastAlt) : "--");
        }
        lastClockText = new SimpleDateFormat("HH:mm:ss", Locale.US)
                .format(new Date(loc.getTime()));
        if (tvClock != null) tvClock.setText(lastClockText);
    }

    private void applyAccuracy(float acc) {
        if (acc <= 0) return;
        if (acc <= 2f) {
            gpsDeadband = 0.3f;
            gpsDebounceMs = 500L;
        } else if (acc <= 8f) {
            gpsDeadband = 0.8f;
            gpsDebounceMs = 1200L;
        } else {
            gpsDeadband = 1.5f;
            gpsDebounceMs = 2000L;
        }
    }

    // ---------------- 准备 / 暂停 ----------------

    private void startReady() {
        clearRuns(false);
        armed = true;
        state = ST_READY;
        readyAt = System.currentTimeMillis();
        lastCount = -1;
        // 倒数阶段（5 4 3 2 1 开始）不显示「秒」，只占位不跳动
        if (tvTimerUnit != null) tvTimerUnit.setVisibility(View.INVISIBLE);
        setPauseLabel("暂停");
    }

    /**
     * 暂停：只冻结计时，不落任何新记录。只有真正跑到目标速度（tDone 已写）才由 onHit 保存；
     * 没到 100/150 的段不会凭空生成成绩。再点一下清空本次，不动历史。
     */
    private void togglePause() {
        if (state == ST_PAUSE) {
            clearRuns(true);
            armed = false;
            state = ST_RUN;
            setPauseLabel("暂停");
            return;
        }
        if (state == ST_READY) {
            state = ST_RUN;
            readyAt = -1;
            setPauseLabel("暂停");
            if (tvTimer != null) {
                tvTimer.setText("0.000");
                tvTimer.setTextColor(0xFF5FF3DA);
            }
            if (tvTimerUnit != null) tvTimerUnit.setVisibility(View.VISIBLE);
            paintSegs();
            return;
        }
        state = ST_PAUSE;
        setPauseLabel("清空");
        paintSegs();
    }

    private void setPauseLabel(String s) {
        if (btnPause == null) return;
        btnPause.setText(s);
        boolean clear = "清空".equals(s);
        btnPause.setTextColor(clear ? 0xFF3A0A20 : 0xFF2A1C05);
        btnPause.setBackground(round(clear ? 0xFFFF7EB6 : 0xFFFFB547, 20, 0, 0));
    }

    private boolean tickReady(long now) {
        if (state != ST_READY) return false;
        long passed = now - readyAt;
        int left = 5 - (int) (passed / 1000L);
        if (left > 0) {
            if (left != lastCount) {
                lastCount = left;
                if (tvTimer != null) {
                    tvTimer.setText(String.valueOf(left));
                    tvTimer.setTextColor(0xFFFFD166);
                }
                beep(false);
            }
            return true;
        }
        if (lastCount != 0) {
            lastCount = 0;
            if (tvTimer != null) {
                tvTimer.setText("开始");
                tvTimer.setTextColor(0xFF5FF3DA);
            }
            beep(true);
            ui.postDelayed(new Runnable() {
                @Override
                public void run() {
                    if (state == ST_READY) {
                        state = ST_RUN;
                        readyAt = -1;
                        if (tvTimer != null) {
                            tvTimer.setText("0.000");
                            tvTimer.setTextColor(0xFF5FF3DA);
                        }
                        if (tvTimerUnit != null) tvTimerUnit.setVisibility(View.VISIBLE);
                    }
                }
            }, 600L);
        }
        return true;
    }

    private void beep(boolean longBeep) {
        try {
            if (tone == null) tone = new ToneGenerator(AudioManager.STREAM_MUSIC, 88);
            tone.startTone(longBeep ? ToneGenerator.TONE_PROP_BEEP2
                    : ToneGenerator.TONE_PROP_BEEP, longBeep ? 420 : 150);
        } catch (Exception ignored) {
        }
    }

    private void advance(float v, long now) {
        if (state != ST_RUN) return;
        if (!armed) {
            if (v < 1.0f) armed = true;
            return;
        }
        float gate = Math.max(1.2f, deadband);

        if (v < 1.0f) {
            if (anyRunning() && now - lastMoveAt > 2500L) resetRuns();
            return;
        }
        lastMoveAt = now;

        if (v >= gate) {
            if (movingSince == 0) movingSince = now;
        } else {
            movingSince = 0;
        }
        boolean moving = movingSince != 0 && now - movingSince >= debounceMs;
        if (!moving) return;

        for (int i = 0; i < SEG; i++) {
            if (tBegin[i] == 0 && v >= from[i]) {
                tBegin[i] = movingSince;
            }
            if (tBegin[i] != 0 && tDone[i] == 0 && v >= to[i]) {
                tDone[i] = now - tBegin[i];
                onHit(i, tDone[i]);
            }
        }
    }

    private void onHit(int i, long ms) {
        long at = System.currentTimeMillis();
        segWhen[i] = at;
        recordResult(i, ms, at);
        if (best[i] == 0 || ms < best[i]) {
            best[i] = ms;
            savePrefs();
        }
    }

    private boolean anyRunning() {
        for (int i = 0; i < SEG; i++) if (tBegin[i] != 0) return true;
        return false;
    }

    private void resetRuns() {
        clearRuns(false);
    }

    private void clearRuns(boolean resetColor) {
        for (int i = 0; i < SEG; i++) {
            tBegin[i] = 0;
            tDone[i] = 0;
            segWhen[i] = 0;
        }
        movingSince = 0;
        ui.post(new Runnable() {
            @Override
            public void run() {
                if (tvTimer != null) {
                    tvTimer.setText("0.000");
                    if (resetColor) tvTimer.setTextColor(0xFF5FF3DA);
                }
                paintSegs();
            }
        });
    }

    private final Runnable ticker = new Runnable() {
        @Override
        public void run() {
            long now = System.currentTimeMillis();

            obdLive = now - MainActivity.linkAt < 3000L
                    && !Float.isNaN(MainActivity.linkSpeed);
            mockLive = obdLive ? MainActivity.linkMock : MainActivity.mockFlag;

            if (obdLive != lastWasObd) {
                if (anyRunning()) resetRuns();
                lastWasObd = obdLive;
            }
            deadband = obdLive ? 0.5f : gpsDeadband;
            debounceMs = obdLive ? 350L : gpsDebounceMs;

            float v = obdLive ? MainActivity.linkSpeed : gpsSpeed;
            if (v < 0) v = 0f;

            if (tvSpeed != null) tvSpeed.setText(String.valueOf(Math.round(v)));
            if (gauge != null) gauge.setSpeed(v);
            if (tvObdSpeed != null) {
                tvObdSpeed.setText(obdLive
                        ? String.format(Locale.US, "%.0f", MainActivity.linkSpeed) : "--");
            }
            if (tvRpm != null) {
                boolean hasRpm = obdLive && !Float.isNaN(MainActivity.linkRpm);
                tvRpm.setText(hasRpm
                        ? String.format(Locale.US, "%.0f", MainActivity.linkRpm) : "--");
            }
            if (tvSrc != null) {
                tvSrc.setText(obdLive ? "OBD 实时" : "GPS 车速");
                tvSrc.setTextColor(0xFFCBD5DE);
            }
            if (tvMockTag != null) tvMockTag.setVisibility(mockLive ? View.VISIBLE : View.GONE);

            advance(v, now);

            if (tickReady(now)) {
                paintSegs();
                ui.postDelayed(this, 50L);
                return;
            }
            // 大计时器跟随主计时段（默认 0-100），暂停时冻在最后值
            if (tvTimer != null && state != ST_PAUSE) {
                if (tDone[1] > 0) {
                    tvTimer.setText(secs(tDone[1]));
                } else if (tBegin[1] > 0) {
                    tvTimer.setText(secs(now - tBegin[1]));
                } else {
                    tvTimer.setText("0.000");
                }
                tvTimer.setTextColor(0xFF5FF3DA);
            }
            paintSegs();
            ui.postDelayed(this, 50L);
        }
    };

    private static String secs(long ms) {
        return String.format(Locale.US, "%.3f", ms / 1000f);
    }

    // ---------------- 分段区间 ----------------

    private String labelOf(int i) {
        return trim(from[i]) + "-" + trim(to[i]);
    }

    private static String trim(float f) {
        return f == Math.round(f) ? String.valueOf(Math.round(f)) : String.valueOf(f);
    }

    /** 三段都可长按改起点/终点，改完立刻生效，历史记录保留旧标签。 */
    private void editRange(final int idx) {
        final String[] labels = {"起点 km/h", "终点 km/h"};
        final String[] defs = {trim(from[idx]), trim(to[idx])};
        UiDialog.form(this, labelOf(idx) + " 区间", "改完立刻生效，之后成绩按新区间保存",
                labels, null, defs, new UiDialog.Form() {
                    @Override
                    public void onOk(String[] values) {
                        try {
                            float a = Float.parseFloat(values[0].trim());
                            float b = Float.parseFloat(values[1].trim());
                            if (a < 0 || b <= a || b > 400) {
                                Toast.makeText(SpeedActivity.this,
                                        "区间不合法：终点要大于起点", Toast.LENGTH_SHORT).show();
                                return;
                            }
                            from[idx] = a;
                            to[idx] = b;
                            tBegin[idx] = 0;
                            tDone[idx] = 0;
                            best[idx] = 0;
                            segWhen[idx] = 0;
                            paintSegs();
                            savePrefs();
                        } catch (Exception e) {
                            Toast.makeText(SpeedActivity.this, "请输入数字", Toast.LENGTH_SHORT).show();
                        }
                    }
                });
    }

    // ---------------- 存储 ----------------

    private void loadPrefs() {
        SharedPreferences sp = getSharedPreferences(SP, MODE_PRIVATE);
        for (int i = 0; i < SEG; i++) {
            from[i] = sp.getFloat("v3_from_" + i, from[i]);
            to[i] = sp.getFloat("v3_to_" + i, to[i]);
            best[i] = sp.getLong("v3_best_" + i, 0L);
            segWhen[i] = sp.getLong("v3_when_" + i, 0L);
        }
        String hist = sp.getString("v3_hist", "");
        if (hist == null || hist.length() == 0) {
            // 迁移旧版只有 0-100 的记录
            String old = sp.getString("hist", "");
            if (old != null && old.length() > 0) {
                for (String part : old.split(";")) {
                    int bar = part.indexOf('|');
                    if (bar <= 0 || bar >= part.length() - 1) continue;
                    try {
                        hLabel.add("0-100");
                        hWhen.add(part.substring(0, bar));
                        hMs.add(Long.parseLong(part.substring(bar + 1)));
                    } catch (NumberFormatException ignored) {
                    }
                }
            }
            return;
        }
        for (String part : hist.split(";")) {
            String[] f = part.split("\\|");
            if (f.length < 3) continue;
            try {
                hLabel.add(f[0]);
                hWhen.add(normalizeWhen(f[1]));
                hMs.add(Long.parseLong(f[2]));
            } catch (NumberFormatException ignored) {
            }
        }
    }

    /** 旧记录里的 yyyy.MM.dd-HH-mm-ss-SSS 统一转成中文日期格式。 */
    private static String normalizeWhen(String s) {
        if (s == null || !s.matches("\\d{4}\\.\\d{2}\\.\\d{2}-\\d{2}-\\d{2}-\\d{2}-\\d{3}")) {
            return s == null ? "" : s;
        }
        try {
            Date d = new SimpleDateFormat("yyyy.MM.dd-HH-mm-ss-SSS", Locale.US).parse(s);
            return d == null ? s : stamp(d.getTime());
        } catch (Exception ignored) {
            return s;
        }
    }

    private void savePrefs() {
        SharedPreferences.Editor e = getSharedPreferences(SP, MODE_PRIVATE).edit();
        for (int i = 0; i < SEG; i++) {
            e.putFloat("v3_from_" + i, from[i]);
            e.putFloat("v3_to_" + i, to[i]);
            e.putLong("v3_best_" + i, best[i]);
            e.putLong("v3_when_" + i, segWhen[i]);
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < hMs.size(); i++) {
            if (sb.length() > 0) sb.append(';');
            sb.append(hLabel.get(i)).append('|')
                    .append(hWhen.get(i)).append('|')
                    .append(hMs.get(i));
        }
        e.putString("v3_hist", sb.toString());
        e.apply();
    }

    // ---------------- 工具 ----------------

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private android.graphics.drawable.Drawable round(int fill, int radiusDp, int stroke, int swDp) {
        android.graphics.drawable.GradientDrawable d =
                new android.graphics.drawable.GradientDrawable();
        d.setColor(fill);
        d.setCornerRadius(dp(radiusDp));
        if (swDp > 0) d.setStroke(dp(swDp), stroke);
        return d;
    }

    /** 强制正方形的 270° 圆弧仪表；由父容器 gravity 居中，不会偏。 */
    static class Gauge extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF oval = new RectF();
        private float speed;
        private float max = 160f;

        Gauge(Context c) {
            super(c);
            paint.setStyle(Paint.Style.STROKE);
        }

        void setSpeed(float v) {
            speed = v;
            invalidate();
        }

        @Override
        protected void onMeasure(int widthSpec, int heightSpec) {
            int w = MeasureSpec.getSize(widthSpec);
            int h = MeasureSpec.getSize(heightSpec);
            int size = Math.min(w, h);
            if (size <= 0) size = 100;
            setMeasuredDimension(size, size);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float d = getResources().getDisplayMetrics().density;
            float pad = 5 * d;
            float size = Math.min(getWidth() - pad * 2, getHeight() - pad * 2);
            if (size < 10 * d) return;
            float left = (getWidth() - size) / 2f;
            float top = (getHeight() - size) / 2f;
            oval.set(left, top, left + size, top + size);

            paint.setStrokeWidth(9 * d);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setColor(0xFF18212A);
            canvas.drawArc(oval, 135, 270, false, paint);

            float ratio = Math.min(1f, speed / max);
            if (ratio > 0.001f) {
                paint.setColor(speed >= 100 ? 0xFF54E08A : 0xFF35E0C8);
                paint.setShadowLayer(12 * d, 0, 0, speed >= 100 ? 0x8054E08A : 0x8035E0C8);
                canvas.drawArc(oval, 135, 270 * ratio, false, paint);
                paint.clearShadowLayer();
            }
        }
    }
}
