package com.fastobd.app;

import android.Manifest;
import android.app.Activity;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ConcurrentHashMap;

/**
 * CAN 数据流（只读监听）。
 *
 * <p>按 ID 汇总显示总线上正在跑的帧：最新 8 字节、周期、计数、变化高亮。
 * 数据来自 ELM327 的 AT MA，硬件决定它抓不全——所以这里不承诺「全部」，
 * 顶部如实显示帧率和 BUFFER FULL 次数。</p>
 */
public class CanMonitorActivity extends Activity {

    private static final int REQ_STORAGE = 501;
    /** 刷新节拍：400ms 够快，又不至于每秒几百次 setText 把界面拖卡。 */
    private static final long TICK_MS = 400L;
    /** 字节变化的绿色高亮持续多久。 */
    private static final long FLASH_MS = 1200L;

    private final Handler ui = new Handler(Looper.getMainLooper());

    private CanMonitor monitor;
    private final CanLogWriter log = new CanLogWriter();

    /** 采集线程写、界面读，全在这把锁里。 */
    private final Object lock = new Object();
    private final LinkedHashMap<Integer, CanIdStat> stats = new LinkedHashMap<Integer, CanIdStat>();
    private final ConcurrentHashMap<Integer, String> notes = new ConcurrentHashMap<Integer, String>();

    private final HashMap<Integer, Row> rows = new HashMap<Integer, Row>();
    private LinearLayout listBox;
    private ScrollView listScroll;
    private LinearLayout emptyBox;
    private View tableHead;

    private TextView tvTitle, tvStatus, tvStats, tvHint;
    private TextView btnPause, btnRec, btnSort, btnAll;

    private boolean paused;
    private boolean sortByCount;
    private boolean demoMode;
    /** 竖屏窄机：把周期/帧数挪到字节行去，否则 8 个字节格加 ID 一列放不下。 */
    private boolean narrow;
    private int filterKey;
    private long t0;
    private int frameTotal;
    private int ratePerSec;
    private int lastCount;
    private long lastRateAt;
    private String adapterText = "";
    private String errorText = "";

    // ---------------- 生命周期 ----------------

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        loadNotes();
        buildUi();
        t0 = System.currentTimeMillis();
        if (Conn.ready(this)) {
            startMonitor();
        } else {
            tvStatus.setText("未连接");
            tvStatus.setTextColor(Theme.amber);
            showEmpty("还没配置适配器", "先到设置里选好蓝牙 / Wi-Fi / USB 转接器，再回来监听。");
        }
        ui.postDelayed(tick, TICK_MS);
    }

    @Override
    protected void onDestroy() {
        ui.removeCallbacks(tick);
        ui.removeCallbacks(demoTick);
        if (monitor != null) monitor.stop();
        log.close();
        super.onDestroy();
    }

    @Override
    public void onBackPressed() {
        if (monitor != null) monitor.stop();
        log.close();
        finish();
    }

    // ---------------- 界面 ----------------

    private void buildUi() {
        // 480dp 竖屏也算窄：标题 + 状态 + 统计挤一行会顶出屏幕右边
        narrow = getResources().getConfiguration().screenWidthDp < 700;
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Theme.bg);
        root.setPadding(dp(14), dp(10), dp(14), dp(8));

        // 标题行
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);

        TextView back = new TextView(this);
        back.setText("←");
        back.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        back.setTextColor(Theme.label);
        back.setGravity(Gravity.CENTER);
        back.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                onBackPressed();
            }
        });
        bar.addView(back, new LinearLayout.LayoutParams(dp(34), dp(34)));

        tvTitle = new TextView(this);
        tvTitle.setText("CAN 数据流");
        tvTitle.setTextColor(Theme.text);
        tvTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        tvTitle.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tp.leftMargin = dp(4);
        bar.addView(tvTitle, tp);

        tvStatus = new TextView(this);
        tvStatus.setText("准备中");
        tvStatus.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        tvStatus.setTextColor(Theme.accent);
        tvStatus.setPadding(dp(10), dp(3), dp(10), dp(3));
        tvStatus.setSingleLine(true);
        tvStatus.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sp.leftMargin = dp(10);
        bar.addView(tvStatus, sp);

        View flex = new View(this);
        bar.addView(flex, new LinearLayout.LayoutParams(0, 1, 1f));

        tvStats = new TextView(this);
        tvStats.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        tvStats.setTextColor(Theme.dim);
        tvStats.setGravity(Gravity.RIGHT);
        if (narrow) {
            // 竖屏：ID 数 / 帧率 / 采集时长单独占一行，右边对齐，
            // 不再把顶栏顶出屏幕（截图里最上面的字被切掉了）
            root.addView(bar);
            LinearLayout statRow = new LinearLayout(this);
            statRow.setOrientation(LinearLayout.HORIZONTAL);
            statRow.setGravity(Gravity.END);
            statRow.addView(tvStats, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT));
            LinearLayout.LayoutParams srp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            srp.topMargin = dp(2);
            root.addView(statRow, srp);
        } else {
            bar.addView(tvStats);
            root.addView(bar);
        }

        // 工具条
        LinearLayout tools = new LinearLayout(this);
        tools.setOrientation(LinearLayout.HORIZONTAL);
        tools.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams toolsLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        toolsLp.topMargin = dp(8);
        root.addView(tools, toolsLp);

        btnPause = chip("暂停", false);
        btnPause.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                paused = !paused;
                paintChips();
                if (paused) {
                    tvHint.setText("画面已冻结 · 仍在采集 · 录制继续（恢复后直接补上）");
                } else {
                    tvHint.setText("已恢复刷新");
                }
            }
        });
        tools.addView(btnPause, chipLp());

        btnRec = chip("录制", false);
        btnRec.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                toggleRecord();
            }
        });
        btnRec.setOnLongClickListener(new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                toast(log.isOpen() ? "正在写：" + log.path()
                        : "录制文件存到「下载/FastOBD/」，文件名带开始时间");
                return true;
            }
        });
        tools.addView(btnRec, chipLp());

        btnSort = chip("排序：ID", false);
        btnSort.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                sortByCount = !sortByCount;
                btnSort.setText(sortByCount ? "排序：活跃" : "排序：ID");
                paintChips();
            }
        });
        tools.addView(btnSort, chipLp());

        TextView clear = chip("清空", false);
        clear.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                synchronized (lock) {
                    stats.clear();
                }
                for (Row r : rows.values()) listBox.removeView(r.root);
                rows.clear();
                frameTotal = 0;
                lastCount = 0;
                filterKey = 0;
                tvHint.setText("表格已清空 · 录制文件不受影响");
            }
        });
        tools.addView(clear, chipLp());

        TextView probe = chip("探针", false);
        probe.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openProbe();
            }
        });
        probe.setOnLongClickListener(new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                toast("暂停监听、单独发一条命令，看谁回答；也能一次扫出这车支持哪些 PID");
                return true;
            }
        });
        tools.addView(probe, chipLp());

        btnAll = chip("显示全部", true);
        btnAll.setVisibility(View.GONE);
        btnAll.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                filterKey = 0;
            }
        });
        tools.addView(btnAll, chipLp());

        // 表头
        tableHead = buildHead();
        LinearLayout.LayoutParams hp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hp.topMargin = dp(10);
        root.addView(tableHead, hp);

        // 列表
        listBox = new LinearLayout(this);
        listBox.setOrientation(LinearLayout.VERTICAL);
        ScrollView sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        sv.setClipToPadding(false);
        sv.addView(listBox, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(sv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        listScroll = sv;

        // 空状态
        emptyBox = buildEmpty();
        root.addView(emptyBox, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        tvHint = new TextView(this);
        // 这行固定警告在真车/演示数据下都显得很假，进来时留空；
        // 只有暂停、清空、录制等真的发生了才写提示。
        tvHint.setTextColor(Theme.dim);
        tvHint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hlp.topMargin = dp(6);
        root.addView(tvHint, hlp);

        setContentView(root);
    }

    private View buildHead() {
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.VERTICAL);
        head.setPadding(dp(10), 0, dp(10), dp(4));

        LinearLayout l1 = new LinearLayout(this);
        l1.setOrientation(LinearLayout.HORIZONTAL);
        l1.addView(headText("CAN ID", dp(66), Gravity.LEFT));
        l1.addView(headText("模块 / 备注", 0, Gravity.LEFT, 1f));
        if (narrow) {
            l1.addView(headText("周期 / 帧数", dp(96), Gravity.RIGHT));
        } else {
            l1.addView(headText("周期", dp(52), Gravity.RIGHT));
            l1.addView(headText("帧数", dp(52), Gravity.RIGHT));
        }
        head.addView(l1);
        return head;
    }

    private TextView headText(String s, int w, int gravity) {
        return headText(s, w, gravity, 0f);
    }

    private TextView headText(String s, int w, int gravity, float weight) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextColor(Theme.dim);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
        t.setGravity(gravity);
        LinearLayout.LayoutParams lp = weight > 0
                ? new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, weight)
                : new LinearLayout.LayoutParams(w, ViewGroup.LayoutParams.WRAP_CONTENT);
        t.setLayoutParams(lp);
        return t;
    }

    private LinearLayout buildEmpty() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        box.setVisibility(View.GONE);

        TextView msg = new TextView(this);
        msg.setId(android.R.id.message);
        msg.setTextColor(Theme.label);
        msg.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        msg.setGravity(Gravity.CENTER);
        msg.setLineSpacing(dp(4), 1f);
        msg.setPadding(dp(20), dp(10), dp(20), dp(10));
        box.addView(msg);

        LinearLayout btns = new LinearLayout(this);
        btns.setOrientation(LinearLayout.HORIZONTAL);
        btns.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bp.topMargin = dp(14);
        box.addView(btns, bp);

        TextView retry = bigBtn("重试连接", true);
        retry.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                hideEmpty();
                startMonitor();
            }
        });
        btns.addView(retry, new LinearLayout.LayoutParams(dp(120), dp(40)));

        TextView demo = bigBtn("演示数据", false);
        LinearLayout.LayoutParams dp2 = new LinearLayout.LayoutParams(dp(120), dp(40));
        dp2.leftMargin = dp(10);
        demo.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                hideEmpty();
                startDemo();
            }
        });
        btns.addView(demo, dp2);
        return box;
    }

    // ---------------- 采集 ----------------

    private void startMonitor() {
        ui.removeCallbacks(demoTick);
        if (monitor != null) monitor.stop();
        errorText = "";
        demoMode = false;
        tvStatus.setText("连接中…");
        tvStatus.setTextColor(Theme.amber);
        // 主界面还在后台轮询，串口只有一条：先让它把总线交出来
        MainActivity.yieldBus();

        final CanMonitor m = new CanMonitor(this);
        monitor = m;
        m.start(new CanMonitor.Sink() {
            @Override
            public void onFrame(CanFrame f) {
                handleFrame(f);
            }

            @Override
            public void onStatus(String text) {
                final String s = text;
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (demoMode) return;
                        adapterText = s;
                        tvStatus.setText(s);
                        tvStatus.setTextColor(Theme.accent);
                    }
                });
            }

            @Override
            public void onError(String text) {
                final String s = text;
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (demoMode) return;
                        errorText = s;
                        tvStatus.setText("未连接");
                        tvStatus.setTextColor(Theme.red);
                        showEmpty("监听失败", s + "\n\n适配器不支持监听可以用「演示数据」先看界面。");
                    }
                });
            }

            @Override
            public void onBurst(int frames, boolean bufferFull) {
            }
        });
    }

    private void handleFrame(CanFrame f) {
        long now = f.t;
        synchronized (lock) {
            int key = f.ext ? (f.id | 0x20000000) : f.id;
            CanIdStat s = stats.get(key);
            boolean isNew = s == null;
            if (s == null) {
                s = new CanIdStat(f.id, f.ext);
                s.note = notes.containsKey(key) ? notes.get(key) : "";
                stats.put(key, s);
            }
            s.update(f, now, 3000L);
            frameTotal++;
        }
        if (log.isOpen()) writeLog(f);
    }

    private void writeLog(CanFrame f) {
        int key = f.ext ? (f.id | 0x20000000) : f.id;
        String note = notes.get(key);
        if (note == null) note = guessName(f.id, f.ext);
        long period;
        synchronized (lock) {
            CanIdStat st = stats.get(key);
            period = st == null ? 0 : st.avgGap;
        }
        log.line(String.format(Locale.US, "%.3f,%s,\"%s\",%d,%s,%d",
                f.t / 1000f, f.idHex(), note.replace("\"", "''"), f.dlc,
                f.dataHex(), period));
    }

    // ---------------- 刷新 ----------------

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            refresh();
            ui.postDelayed(this, TICK_MS);
        }
    };

    private void refresh() {
        long now = System.currentTimeMillis() - t0;
        if (lastRateAt == 0) lastRateAt = System.currentTimeMillis();
        long dt = System.currentTimeMillis() - lastRateAt;
        if (dt >= 900) {
            ratePerSec = (int) ((frameTotal - lastCount) * 1000L / dt);
            lastCount = frameTotal;
            lastRateAt = System.currentTimeMillis();
        }

        int n;
        synchronized (lock) {
            n = stats.size();
            if (!paused) {
                List<CanIdStat> list = new ArrayList<CanIdStat>(stats.values());
                Collections.sort(list, new Comparator<CanIdStat>() {
                    @Override
                    public int compare(CanIdStat a, CanIdStat b) {
                        if (sortByCount && a.count != b.count) return b.count - a.count;
                        // 默认按 ID 升序：11 位在前、29 位在后，翻表时位置不会乱跳
                        if (a.ext != b.ext) return a.ext ? 1 : -1;
                        return a.id - b.id;
                    }
                });
                int idx = 0;
                for (CanIdStat s : list) {
                    int key = s.ext ? (s.id | 0x20000000) : s.id;
                    Row r = rows.get(key);
                    if (r == null) {
                        r = createRow(s);
                        rows.put(key, r);
                        listBox.addView(r.root);
                    }
                    boolean show = filterKey == 0 || filterKey == key;
                    r.root.setVisibility(show ? View.VISIBLE : View.GONE);
                    if (!show) continue;
                    bind(r, s, now);
                    int at = listBox.indexOfChild(r.root);
                    if (at != idx) {
                        listBox.removeView(r.root);
                        listBox.addView(r.root, idx);
                    }
                    idx++;
                }
            }
        }
        tvStats.setText(n + " 个 ID · " + ratePerSec + " 帧/秒 · 采集 " + clock(now));
        paintChips();
    }

    private void bind(Row r, CanIdStat s, long now) {
        boolean fresh = s.newUntil > now;
        boolean stale = s.isStale(now);

        r.id.setText(s.idHex());
        String note = s.note == null ? "" : s.note;
        if (note.length() == 0) note = guessName(s.id, s.ext);
        if (stale) note = note.length() == 0 ? "停发" : note + " · 停发";
        r.note.setText(note);
        r.period.setText(s.periodText());
        r.count.setText(String.valueOf(s.count));

        for (int i = 0; i < 8; i++) {
            TextView t = r.bytes[i];
            if (i < s.dlc) {
                String hex = String.format(Locale.US, "%02X", s.data[i] & 0xFF);
                t.setText(hex);
                boolean flash = s.changedMask != 0 && (s.changedMask & (1 << i)) != 0
                        && s.changedAt >= 0 && now - s.changedAt < FLASH_MS;
                t.setTextColor(flash ? Theme.accent : Theme.label);
                t.setBackground(flash ? round(tint(Theme.accent, 0.20f), 4, 0, 0) : null);
            } else {
                t.setText("·");
                t.setTextColor(Theme.stroke);
                t.setBackground(null);
            }
        }
        if (r.lastDlc != 0 && r.lastDlc != s.dlc) r.dlcChangedAt = now;
        r.lastDlc = s.dlc;
        boolean dlcFlash = r.dlcChangedAt > 0 && now - r.dlcChangedAt < 2500;
        r.dlc.setText("DLC " + s.dlc);
        r.dlc.setTextColor(dlcFlash ? Theme.red : Theme.dim);

        int fill = fresh ? tint(Theme.amber, 0.10f) : Theme.card;
        int stroke = fresh ? Theme.amber : Theme.stroke;
        r.root.setBackground(round(fill, 9, stroke, 1));
        r.id.setTextColor(fresh ? Theme.amber : (stale ? Theme.dim : Theme.accent));
        r.count.setTextColor(stale ? Theme.dim : Theme.label);

        if (r.open) {
            r.detail.setVisibility(View.VISIBLE);
            r.detail.setText(detailText(s, now));
        } else if (r.detail.getVisibility() != View.GONE) {
            r.detail.setVisibility(View.GONE);
        }
    }

    private String detailText(CanIdStat s, long now) {
        long span = Math.max(1, now - s.firstAt);
        return "周期 最小 " + s.minGap + "ms / 平均 " + s.avgGap + "ms / 最大 " + s.maxGap + "ms\n"
                + "累计 " + s.count + " 帧，其中 " + s.changes + " 帧数据有变化（"
                + String.format(Locale.US, "%.2f", s.changeRate(now)) + " 次/秒）\n"
                + "存在 " + (span / 1000) + " 秒，最后更新 " + ((now - s.lastAt) / 1000) + " 秒前";
    }

    // ---------------- 行 ----------------

    private final class Row {
        LinearLayout root;
        TextView id, note, period, count, dlc, detail;
        LinearLayout actions;
        final TextView[] bytes = new TextView[8];
        boolean open;
        int lastDlc;
        long dlcChangedAt;
    }

    private Row createRow(final CanIdStat s) {
        final Row r = new Row();
        final int key = s.ext ? (s.id | 0x20000000) : s.id;

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(10), dp(7), dp(10), dp(7));
        root.setBackground(round(Theme.card, 9, Theme.stroke, 1));
        LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rp.bottomMargin = dp(4);
        root.setLayoutParams(rp);
        r.root = root;

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);

        r.id = mono(12.5f, Theme.accent, true);
        r.id.setLayoutParams(new LinearLayout.LayoutParams(dp(66), dp(20)));
        top.addView(r.id);

        r.note = new TextView(this);
        r.note.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        r.note.setTextColor(Theme.dim);
        r.note.setSingleLine(true);
        r.note.setEllipsize(TextUtils.TruncateAt.END);
        r.note.setLayoutParams(new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        top.addView(r.note);

        r.period = mono(11f, Theme.label, false);
        r.period.setGravity(Gravity.RIGHT);
        r.count = mono(11f, Theme.label, false);
        r.count.setGravity(Gravity.RIGHT);
        if (narrow) {
            // 窄屏：顶行只留 ID + 备注，周期和帧数跟字节挤一行，省出宽度
            r.period.setLayoutParams(new LinearLayout.LayoutParams(dp(46), dp(20)));
            r.count.setLayoutParams(new LinearLayout.LayoutParams(dp(46), dp(20)));
            r.count.setGravity(Gravity.RIGHT);
        } else {
            r.period.setLayoutParams(new LinearLayout.LayoutParams(dp(52), dp(20)));
            r.count.setLayoutParams(new LinearLayout.LayoutParams(dp(52), dp(20)));
            top.addView(r.period);
            top.addView(r.count);
        }

        root.addView(top, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout dataRow = new LinearLayout(this);
        dataRow.setOrientation(LinearLayout.HORIZONTAL);
        dataRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams dp2 = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dp2.topMargin = dp(3);

        for (int i = 0; i < 8; i++) {
            TextView t = mono(11.5f, Theme.label, false);
            t.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(narrow ? 20 : 25), dp(20));
            if (i > 0) lp.leftMargin = dp(2);
            t.setLayoutParams(lp);
            r.bytes[i] = t;
            dataRow.addView(t);
        }
        r.dlc = new TextView(this);
        r.dlc.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10);
        r.dlc.setTextColor(Theme.dim);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dlp.leftMargin = dp(8);
        r.dlc.setLayoutParams(dlp);
        dataRow.addView(r.dlc);
        if (narrow) {
            LinearLayout.LayoutParams pl = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            pl.leftMargin = dp(6);
            dataRow.addView(r.period, pl);
            LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            cl.leftMargin = dp(4);
            dataRow.addView(r.count, cl);
        }
        if (narrow) {
            LinearLayout.LayoutParams pl = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            pl.leftMargin = dp(6);
            dataRow.addView(r.period, pl);
            LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            cl.leftMargin = dp(4);
            dataRow.addView(r.count, cl);
        }
        root.addView(dataRow, dp2);

        r.detail = new TextView(this);
        r.detail.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        r.detail.setTextColor(Theme.dim);
        r.detail.setLineSpacing(dp(3), 1f);
        r.detail.setVisibility(View.GONE);
        LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dl.topMargin = dp(6);
        root.addView(r.detail, dl);

        LinearLayout acts = new LinearLayout(this);
        acts.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams ap = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ap.topMargin = dp(6);
        TextView only = mini("只看这个 ID");
        only.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                filterKey = key;
                tvHint.setText("只显示 " + s.idHex() + "，点工具条「显示全部」退出");
            }
        });
        acts.addView(only);
        TextView noteBtn = mini("写备注");
        noteBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                editNote(s);
            }
        });
        LinearLayout.LayoutParams np = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        np.leftMargin = dp(8);
        acts.addView(noteBtn, np);
        root.addView(acts, ap);
        r.actions = acts;
        r.actions.setVisibility(View.GONE);

        root.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                r.open = !r.open;
                r.detail.setVisibility(r.open ? View.VISIBLE : View.GONE);
                r.actions.setVisibility(r.open ? View.VISIBLE : View.GONE);
            }
        });
        root.setOnLongClickListener(new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                editNote(s);
                return true;
            }
        });
        return r;
    }

    // ---------------- 备注 ----------------

    private void editNote(final CanIdStat s) {
        final int key = s.ext ? (s.id | 0x20000000) : s.id;
        UiDialog.form(this, "给 " + s.idHex() + " 写个备注", "备注会存在本机，录制文件里也会带上",
                new String[]{"名称"}, new String[]{"例如 ABS 轮速 / 电池电压"},
                new String[]{s.note == null ? "" : s.note}, new UiDialog.Form() {
                    @Override
                    public void onOk(String[] v) {
                        String n = v[0] == null ? "" : v[0].trim();
                        synchronized (lock) {
                            s.note = n;
                        }
                        if (n.length() == 0) notes.remove(key);
                        else notes.put(key, n);
                        saveNotes();
                        Row r = rows.get(key);
                        if (r != null) r.note.setText(n.length() == 0
                                ? guessName(s.id, s.ext) : n);
                    }
                });
    }

    private void loadNotes() {
        String all = Prefs.getString(this, "can_notes", "");
        if (all.length() == 0) return;
        for (String line : all.split("\n")) {
            int i = line.indexOf('\t');
            if (i <= 0) continue;
            try {
                notes.put(Integer.parseInt(line.substring(0, i)), line.substring(i + 1));
            } catch (Exception ignored) {
            }
        }
    }

    private void saveNotes() {
        StringBuilder sb = new StringBuilder();
        for (java.util.Map.Entry<Integer, String> e : notes.entrySet()) {
            if (sb.length() > 0) sb.append('\n');
            sb.append(e.getKey()).append('\t').append(e.getValue());
        }
        Prefs.putString(this, "can_notes", sb.toString());
    }

    /** 只认几个全网通用的诊断地址，别的一律留空——猜错比不猜更糟。 */
    private String guessName(int id, boolean ext) {
        if (ext) return "";
        if (id >= 0x7E8 && id <= 0x7EF) return "发动机应答";
        if (id >= 0x7E0 && id <= 0x7E7) return "诊断请求";
        if (id == 0x7DF) return "广播请求";
        return "";
    }

    // ---------------- 录制 ----------------

    private void toggleRecord() {
        if (log.isOpen()) {
            String p = log.path();
            log.close();
            paintChips();
            tvHint.setText("录制已保存：" + p);
            toast("已保存到 " + p);
            return;
        }
        if (Build.VERSION.SDK_INT <= 28
                && checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE}, REQ_STORAGE);
            return;
        }
        startRecord();
    }

    private void startRecord() {
        String head = "FastOBD CAN 数据流 v1"
                + "\n开始 " + new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
                .format(new java.util.Date())
                + "\n车辆 " + Prefs.vehBrand(this) + " " + Prefs.vehModel(this)
                + "\n协议 " + (monitor == null ? "未知" : monitor.protoText())
                + "\n适配器 " + adapterText
                + "\n说明 只读监听；ELM327 缓冲有限，负载高时会丢帧（看 BUFFER FULL 次数）"
                + (demoMode ? "\n注意 本文件是演示数据" : "");
        if (log.open(this, head)) {
            paintChips();
            tvHint.setText("录制中：" + log.path());
        } else {
            toast("写文件失败：" + log.error());
        }
    }

    @Override
    public void onRequestPermissionsResult(int req, String[] perms, int[] res) {
        super.onRequestPermissionsResult(req, perms, res);
        if (req == REQ_STORAGE) {
            if (res.length > 0 && res[0] == PackageManager.PERMISSION_GRANTED) startRecord();
            else toast("没有存储权限，录不了文件");
        }
    }

    // ---------------- 演示 ----------------

    private final CanFrame demoFrame = new CanFrame();
    private int demoStep;

    private void startDemo() {
        if (monitor != null) monitor.stop();
        monitor = null;
        demoMode = true;
        errorText = "";
        t0 = System.currentTimeMillis();
        tvStatus.setText("演示数据（未连车）");
        tvStatus.setTextColor(Theme.amber);
        tvHint.setText("这是内置的假数据，用来看界面；接上适配器后点「重试连接」");
        ui.postDelayed(demoTick, 40);
    }

    private final Runnable demoTick = new Runnable() {
        @Override
        public void run() {
            demoStep++;
            long t = System.currentTimeMillis() - t0;
            int step = demoStep;

            // 每个 ID 用不同的分频，周期才有差异（40/80/120/200/320/400ms），
            // 全发同一拍的话每行周期都是 40ms，看不出周期这一列在干嘛。
            if (step % 1 == 0) {
                int base = 40 + (int) (30 * Math.sin(step / 18.0));
                emit(0x0C9, new int[]{base + 1, base, base - 1, base, 0x13, 0x2A, step & 0xFF}, t);
            }
            if (step % 2 == 0) {
                emit(0x3F1, new int[]{0x0C, 0x80, (step / 3) & 0xFF, 0, 0, 0, 0}, t);
            }
            if (step % 3 == 0) {
                emit(0x0D1, new int[]{step & 0xFF, (step >> 8) & 0xFF, 0, 0}, t);
            }
            if (step % 5 == 0) {
                int base = 40 + (int) (30 * Math.sin(step / 18.0));
                emit(0x7E8, new int[]{0x06, 0x41, 0x0D, base & 0xFF, 0, 0, 0}, t);
            }
            if (step % 8 == 0) {
                emit(0x2F1, t % 9000 > 6000
                        ? new int[]{1, 2, 3, 4} : new int[]{1, 2, 3, 4, 5, 6, 7, 8}, t);
            }
            if (step % 10 == 0) {
                emit(0x5A2, new int[]{0x00, 0x00, 0x31, 0, 0, 0, 0}, t);
            }
            // 每 15 秒里冒出来 7 秒再消失：反复演示「新出现」和「停发」两种状态
            long cycle = t % 15000;
            if (cycle > 5000 && cycle < 12000) {
                emit(0x1A4, new int[]{0x01, 0x00, 0, 0, 0, 0, 0}, t);
            }
            ui.postDelayed(this, 40);
        }
    };

    private void emit(int id, int[] bytes, long t) {
        demoFrame.set(id, false, bytes.length, toBytes(bytes), 0, bytes.length, t);
        handleFrame(demoFrame);
    }

    private static byte[] toBytes(int[] v) {
        byte[] b = new byte[v.length];
        for (int i = 0; i < v.length; i++) b[i] = (byte) v[i];
        return b;
    }

    // ---------------- 小工具 ----------------

    private void paintChips() {
        style(btnPause, paused, paused ? "继续" : "暂停");
        style(btnRec, log.isOpen(), log.isOpen() ? "停止录制" : "录制");
        style(btnSort, sortByCount, sortByCount ? "排序：活跃" : "排序：ID");
        if (btnAll != null) btnAll.setVisibility(filterKey == 0 ? View.GONE : View.VISIBLE);
    }

    private TextView chip(String text, boolean on) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(10), 0, dp(10), 0);
        style(t, on, text);
        return t;
    }

    private void style(TextView t, boolean on, String text) {
        t.setText(text);
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(14));
        g.setColor(on ? tint(Theme.accent, 0.18f) : Theme.card);
        g.setStroke(dp(1), on ? Theme.accent : Theme.stroke);
        t.setBackground(g);
        t.setTextColor(on ? Theme.accent : Theme.label);
    }

    private LinearLayout.LayoutParams chipLp() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(30));
        lp.rightMargin = dp(8);
        return lp;
    }

    private TextView bigBtn(String text, boolean primary) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setGravity(Gravity.CENTER);
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(20));
        g.setColor(primary ? Theme.accent : Theme.card);
        g.setStroke(dp(1), primary ? Theme.accent : Theme.stroke);
        t.setBackground(g);
        t.setTextColor(primary ? 0xFF04211D : Theme.label);
        return t;
    }

    private TextView mini(String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        t.setPadding(dp(10), dp(4), dp(10), dp(4));
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(12));
        g.setColor(Theme.cardAlt);
        g.setStroke(dp(1), Theme.stroke);
        t.setBackground(g);
        t.setTextColor(Theme.accent);
        return t;
    }

    private TextView mono(float sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setTextColor(color);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTypeface(Typeface.MONOSPACE, bold ? Typeface.BOLD : Typeface.NORMAL);
        t.setIncludeFontPadding(false);
        return t;
    }

    // ---------------- 请求探针 ----------------

    /** 预设命令：名字里带用途，免得用户还要背 PID 表。 */
    private static final String[] PROBE_NAMES = {
            "010C · 读转速", "010D · 读车速", "0100 · 支持位图",
            "0902 · 读 VIN", "3E00 · 握手保活", "扫一遍：这车支持哪些 PID", "自己输入一条命令"};
    private static final String[] PROBE_CMDS = {"010C", "010D", "0100", "0902", "3E00"};

    private void openProbe() {
        if (demoMode || monitor == null || !monitor.isRunning()) {
            toast("探针要连着适配器才能用——演示数据是本地编的，问不出东西");
            return;
        }
        String[] subs = new String[PROBE_NAMES.length];
        subs[0] = "最常用，验证总线和应答格式";
        subs[1] = "配合数据流核对车速在第几个字节";
        subs[2] = "32 位位图，一眼看出支持哪些标准参数";
        subs[3] = "17 位 VIN，能读出来说明这条路是通的";
        subs[4] = "很多模块要先握一次手才肯继续应答";
        subs[5] = "连问六次，约十秒，出清单";
        subs[6] = "2212F1 这种私有 DID 也可以自己填";
        UiDialog.choose(this, "请求探针", PROBE_NAMES, subs, 0, false, new UiDialog.Pick() {
            @Override
            public void onPick(int which) {
                if (which == 5) {
                    runScan();
                } else if (which == 6) {
                    askProbeCommand();
                } else {
                    runProbe(PROBE_CMDS[which]);
                }
            }
        });
    }

    private void askProbeCommand() {
        UiDialog.form(this, "发一条命令", "十六进制，不带空格；AT 开头的适配器指令也可以",
                new String[]{"命令"}, new String[]{"010C / 2212F1 / ATRV"},
                new String[]{""}, new UiDialog.Form() {
                    @Override
                    public void onOk(String[] v) {
                        String cmd = v[0] == null ? "" : v[0].trim().toUpperCase(java.util.Locale.US);
                        if (cmd.length() == 0) return;
                        runProbe(cmd);
                    }
                });
    }

    private void runProbe(final String cmd) {
        tvHint.setText("探针 " + cmd + " · 监听已暂停，收到应答后自动恢复");
        new Thread(new Runnable() {
            @Override
            public void run() {
                final CanMonitor.Probe p = monitor == null ? null : monitor.probe(cmd, 2200);
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        showProbe(cmd, p);
                    }
                });
            }
        }, "can-probe").start();
    }

    private void showProbe(String cmd, CanMonitor.Probe p) {
        StringBuilder b = new StringBuilder();
        b.append("命令  ").append(cmd).append('\n');
        if (p == null) {
            b.append("\n监听已停止，没法发命令。");
        } else {
            b.append("耗时  ").append(p.tookMs).append(" ms\n\n");
            if (p.raw.isEmpty()) {
                b.append("（一个字都没回）\n");
            } else {
                b.append("原始应答\n");
                for (String line : p.raw) b.append("  ").append(line).append('\n');
            }
            b.append('\n').append(p.note);
        }
        tvHint.setText("探针完成，监听已恢复");
        UiDialog.scrollText(this, "探针结果", b.toString(), "知道了");
    }

    private void runScan() {
        tvHint.setText("扫描中…逐个问 0100/0120/0140…，大约十秒");
        new Thread(new Runnable() {
            @Override
            public void run() {
                final java.util.List<Integer> list =
                        monitor == null ? null : monitor.scanPids();
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        showScan(list);
                    }
                });
            }
        }, "can-scan").start();
    }

    private void showScan(java.util.List<Integer> list) {
        tvHint.setText("扫描完成，监听已恢复");
        StringBuilder b = new StringBuilder();
        if (list == null || list.isEmpty()) {
            b.append("没问到任何标准 PID。\n\n");
            b.append("可能原因：\n");
            b.append("· 点火没到 ON，或发动机没转\n");
            b.append("· 这条线上只有厂家私有帧，不回答标准请求\n");
            b.append("· 适配器不支持（便宜的克隆芯片常见）\n");
        } else {
            b.append("这车支持 ").append(list.size()).append(" 项标准 PID：\n\n");
            int col = 0;
            for (Integer pid : list) {
                b.append(String.format(java.util.Locale.US, "01%02X", pid)).append("  ");
                if (++col % 6 == 0) b.append('\n');
            }
            if (col % 6 != 0) b.append('\n');
            b.append("\n对照：上面每一项前面补上 01 就是发出去的命令。\n");
            b.append("想知道某一项的具体值，把命令抄进「自己输入一条命令」再发一次。");
        }
        UiDialog.scrollText(this, "本车支持的 PID", b.toString(), "知道了");
    }

    private void showEmpty(String title, String body) {
        tableHead.setVisibility(View.GONE);
        if (listScroll != null) listScroll.setVisibility(View.GONE);
        emptyBox.setVisibility(View.VISIBLE);
        TextView msg = (TextView) emptyBox.findViewById(android.R.id.message);
        if (msg != null) msg.setText(title + "\n\n" + body);
    }

    private void hideEmpty() {
        emptyBox.setVisibility(View.GONE);
        tableHead.setVisibility(View.VISIBLE);
        if (listScroll != null) listScroll.setVisibility(View.VISIBLE);
    }

    private static String clock(long ms) {
        int s = (int) (ms / 1000);
        return String.format(Locale.US, "%02d:%02d", s / 60, s % 60);
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private static int tint(int color, float alpha) {
        int a = Math.round(255 * alpha);
        return (a << 24) | (color & 0x00FFFFFF);
    }

    private GradientDrawable round(int fill, int radiusDp, int stroke, int strokeDp) {
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(radiusDp));
        g.setColor(fill);
        if (stroke != 0 && strokeDp > 0) g.setStroke(dp(strokeDp), stroke);
        return g;
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }
}
