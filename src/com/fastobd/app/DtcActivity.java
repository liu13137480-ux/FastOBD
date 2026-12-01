package com.fastobd.app;

import android.app.Activity;
import android.content.res.Configuration;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Random;

/**
 * 故障码诊断：勾选模块 → 按顺序读取 → 列出故障码并给中文释义。
 *
 * <p>发动机走标准 OBD（Mode 03 已存 / 07 待定 / 0A 永久）；
 * 变速箱、ABS、气囊、车身走 UDS 19 02，分别对应 CAN 头 7E1~7E4。
 * 不同车厂模块地址不完全一致，读不到就标「该模块无应答」，不影响其他模块。
 *
 * <p>主界面开着模拟时没有真适配器可读，这里就直接随机生成几条常见故障码，
 * 目的是让人先看清结果长什么样；标题和按钮旁边都挂粉色「模拟数据」，不装真。
 */
public class DtcActivity extends Activity {

    private static final String[] MOD_NAMES = {"发动机", "变速箱", "ABS", "安全气囊", "车身"};
    private static final String[] MOD_HEADERS = {"7E0", "7E1", "7E2", "7E3", "7E4"};
    private final boolean[] selected = {true, true, true, false, false};

    private LinearLayout listBox;
    private LinearLayout chips;
    private TextView tvProgress, tvEmpty, btnScan, btnClear, tvMockTag, tvMockTag2;
    private boolean busy;
    private int foundCount;
    /** 窄屏（竖屏 / 小窗）单栏排；宽屏才左右分栏。 */
    private boolean wide;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(build());
    }

    // ---------------- 界面 ----------------

    private View build() {
        // 用实际宽度判断而不是 orientation：窗口被拉成长条时 orientation 还是横屏，
        // 硬分两栏会把左右两半都挤成一条缝，结果区更是看不清。
        int wDp = getResources().getConfiguration().screenWidthDp;
        if (wDp <= 0) {
            wDp = Math.round(getResources().getDisplayMetrics().widthPixels
                    / getResources().getDisplayMetrics().density);
        }
        wide = wDp >= 640;

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Theme.bg);
        root.setPadding(dp(14), dp(8), dp(14), dp(8));

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);

        TextView back = new TextView(this);
        back.setText("‹  返回");
        back.setTextColor(Theme.text);
        back.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        back.setPadding(dp(6), dp(6), dp(10), dp(6));
        back.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });
        top.addView(back);

        TextView title = new TextView(this);
        title.setText("故障诊断");
        title.setTextColor(Theme.text);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setPadding(0, 0, dp(8), 0);
        top.addView(title);

        // 标题后面的粉色标记：这一页读到的东西是演示数据，不是真车
        tvMockTag = mockTag();
        top.addView(tvMockTag, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(21)));

        View spacer = new View(this);
        top.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1f));
        root.addView(top);

        if (wide) {
            LinearLayout body = new LinearLayout(this);
            body.setOrientation(LinearLayout.HORIZONTAL);
            body.addView(buildLeftPanel(), new LinearLayout.LayoutParams(dp(330),
                    ViewGroup.LayoutParams.MATCH_PARENT));
            LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.MATCH_PARENT, 1f);
            rp.leftMargin = dp(12);
            body.addView(buildResultPanel(), rp);
            root.addView(body, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        } else {
            // 竖屏：一栏到底，结果紧接在「开始检测」下面，把剩下的面积全给它
            root.addView(buildSinglePanel(), new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        }
        refreshMockTags();
        return root;
    }

    private TextView mockTag() {
        TextView t = new TextView(this);
        t.setText("模拟数据");
        t.setTextColor(0xFF2A0713);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(9), 0, dp(9), 0);
        t.setBackground(round(0xFFFF7EB6, 10, 0, 0));
        t.setVisibility(View.GONE);
        return t;
    }

    private boolean mockOn() {
        return MainActivity.mockFlag;
    }

    private void refreshMockTags() {
        int vis = mockOn() ? View.VISIBLE : View.GONE;
        if (tvMockTag != null) tvMockTag.setVisibility(vis);
        if (tvMockTag2 != null) tvMockTag2.setVisibility(vis);
        if (btnClear != null) {
            // 换到模拟模式后，清码按钮的含义变了：只清掉屏幕上的演示结果
            btnClear.setText("清除故障码");
        }
    }

    /** 检测项目 + 开始按钮 + 进度 + 清码 + 说明（横屏左栏 / 竖屏上半）。 */
    private LinearLayout buildControls() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);

        TextView t = new TextView(this);
        t.setText("检测项目");
        t.setTextColor(Theme.label);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        box.addView(t);

        // 5 个项目固定一行：等分宽度，横屏（左栏 330dp）和竖屏都能放下，
        // 不再用流式换行——「车身」掉到第二行会让整块看起来像被截断了。
        chips = new LinearLayout(this);
        chips.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < MOD_NAMES.length; i++) {
            final int idx = i;
            TextView c = new TextView(this);
            c.setText(MOD_NAMES[i]);
            // 11sp + 轻微横向压缩：最窄的手机竖屏（320dp）也能把「安全气囊」塞进一行
            c.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
            c.setTextScaleX(0.94f);
            c.setGravity(Gravity.CENTER);
            c.setSingleLine(true);
            c.setPadding(dp(2), 0, dp(2), 0);
            c.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (busy) return;
                    selected[idx] = !selected[idx];
                    paintChips();
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(32), 1f);
            if (i > 0) lp.leftMargin = dp(5);
            chips.addView(c, lp);
        }
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cp.topMargin = dp(7);
        box.addView(chips, cp);
        paintChips();

        // 按钮 + 粉色「模拟数据」：模拟时按钮变了意思，就得当场讲明白
        LinearLayout btnRow = new LinearLayout(this);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        btnRow.setGravity(Gravity.CENTER_VERTICAL);

        // 主按钮要一眼看见：纯色压在深背景上偏闷，改成上亮下深的渐变 + 亮描边
        int acc = Theme.accent > 0 ? Theme.accent : 0xFF35E0C8;
        GradientDrawable scanBg = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{lighten(acc, 0.30f), lighten(acc, 0.04f)});
        scanBg.setCornerRadius(dp(12));
        scanBg.setStroke(dp(1), lighten(acc, 0.62f));

        btnScan = new TextView(this);
        btnScan.setText("开始检测");
        btnScan.setTextColor(0xFF04211D);
        btnScan.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        btnScan.setTypeface(Typeface.DEFAULT_BOLD);
        btnScan.setGravity(Gravity.CENTER);
        btnScan.setBackground(scanBg);
        if (android.os.Build.VERSION.SDK_INT >= 21) btnScan.setElevation(dp(2));
        btnScan.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startScan();
            }
        });
        btnRow.addView(btnScan, new LinearLayout.LayoutParams(0, dp(46), 1f));

        tvMockTag2 = mockTag();
        LinearLayout.LayoutParams mp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(34));
        mp.leftMargin = dp(8);
        btnRow.addView(tvMockTag2, mp);

        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bp.topMargin = dp(11);
        box.addView(btnRow, bp);

        tvProgress = new TextView(this);
        tvProgress.setText("选好项目后点「开始检测」；诊断期间请不要拔适配器");
        tvProgress.setTextColor(Theme.dim);
        tvProgress.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        tvProgress.setLineSpacing(dp(2), 1f);
        LinearLayout.LayoutParams pp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        pp.topMargin = dp(9);
        box.addView(tvProgress, pp);

        // 清码按钮：检测完、而且真读到码才显示。空着的时候没必要吓人。
        btnClear = new TextView(this);
        btnClear.setText("清除故障码");
        btnClear.setTextColor(0xFF3A0A20);
        btnClear.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        btnClear.setTypeface(Typeface.DEFAULT_BOLD);
        btnClear.setGravity(Gravity.CENTER);
        btnClear.setBackground(round(0xFFFF7EB6, 12, 0, 0));
        btnClear.setVisibility(View.GONE);
        btnClear.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                confirmClear();
            }
        });
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(40));
        clp.topMargin = dp(9);
        box.addView(btnClear, clp);

        TextView note = new TextView(this);
        note.setText("说明：发动机走标准 OBD（Mode 03/07/0A）；变速箱、ABS 等模块地址各车不同，"
                + "读不到会提示「无应答」，不影响其他模块。厂商专用码只显示原始码。");
        note.setTextColor(Theme.dim);
        note.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10);
        note.setLineSpacing(dp(2), 1f);
        box.addView(note, withTopMargin(dp(11)));
        return box;
    }

    private LinearLayout.LayoutParams withTopMargin(int px) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = px;
        return lp;
    }

    /** 横屏左栏。 */
    private View buildLeftPanel() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(round(Theme.card, 12, Theme.stroke, 1));
        box.setPadding(dp(14), dp(12), dp(14), dp(12));
        box.addView(buildControls(), new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        View filler = new View(this);
        box.addView(filler, new LinearLayout.LayoutParams(0, 0, 1f));
        return box;
    }

    /** 竖屏单栏：项目、按钮、进度、结果一条线下来，结果区吃掉剩余高度。 */
    private View buildSinglePanel() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(round(Theme.card, 12, Theme.stroke, 1));
        box.setPadding(dp(14), dp(12), dp(14), dp(10));

        box.addView(buildControls(), new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView t = new TextView(this);
        t.setText("检测结果");
        t.setTextColor(Theme.label);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tp.topMargin = dp(12);
        box.addView(t, tp);

        ScrollView scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        listBox = new LinearLayout(this);
        listBox.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(listBox, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        sp.topMargin = dp(7);
        box.addView(scroll, sp);

        tvEmpty = new TextView(this);
        tvEmpty.setText("还没有检测结果\n选好项目后点上面的「开始检测」");
        tvEmpty.setTextColor(Theme.dim);
        tvEmpty.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        tvEmpty.setGravity(Gravity.CENTER);
        tvEmpty.setLineSpacing(dp(3), 1f);
        tvEmpty.setPadding(0, dp(46), 0, dp(46));
        listBox.addView(tvEmpty);
        return box;
    }

    /** 横屏右栏：结果列表，占满剩余高度。 */
    private View buildResultPanel() {
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setBackground(round(Theme.card, 12, Theme.stroke, 1));
        wrap.setPadding(dp(12), dp(9), dp(12), dp(8));

        TextView t = new TextView(this);
        t.setText("检测结果");
        t.setTextColor(Theme.label);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        wrap.addView(t);

        ScrollView scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        listBox = new LinearLayout(this);
        listBox.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(listBox, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        sp.topMargin = dp(6);
        wrap.addView(scroll, sp);

        tvEmpty = new TextView(this);
        tvEmpty.setText("还没有检测结果\n选好项目后点左边的「开始检测」");
        tvEmpty.setTextColor(Theme.dim);
        tvEmpty.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        tvEmpty.setGravity(Gravity.CENTER);
        tvEmpty.setLineSpacing(dp(3), 1f);
        tvEmpty.setPadding(0, dp(40), 0, dp(40));
        listBox.addView(tvEmpty);
        return wrap;
    }

    private void paintChips() {
        for (int i = 0; i < chips.getChildCount(); i++) {
            TextView c = (TextView) chips.getChildAt(i);
            boolean on = selected[i];
            c.setTextColor(on ? 0xFF04211D : Theme.dim);
            c.setBackground(round(on ? Theme.accent : Theme.btnBg, 16,
                    on ? 0 : Theme.stroke, on ? 0 : 1));
            c.setTypeface(on ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        }
    }

    // ---------------- 检测 ----------------

    private void startScan() {
        if (busy) return;
        boolean any = false;
        for (boolean b : selected) if (b) any = true;
        if (!any) {
            Toast.makeText(this, "至少选一个检测项目", Toast.LENGTH_SHORT).show();
            return;
        }
        busy = true;
        foundCount = 0;
        btnScan.setText("检测中…");
        btnScan.setAlpha(0.82f);   // 忙时压暗一点点就够，压太狠会看着像坏了
        btnClear.setVisibility(View.GONE);
        listBox.removeAllViews();
        tvEmpty = null;

        if (mockOn()) {
            startMockScan();
            return;
        }
        setProgress("正在连接适配器…");

        new Thread(new Runnable() {
            @Override
            public void run() {
                final StringBuilder summary = new StringBuilder();
                Transport t = null;
                try {
                    t = Conn.build(DtcActivity.this);
                    t.connect();
                    InputStream in = t.input();
                    OutputStream out = t.output();
                    initElm(in, out);

                    for (int i = 0; i < MOD_NAMES.length; i++) {
                        if (!selected[i]) continue;
                        final String name = MOD_NAMES[i];
                        setProgress("正在检测 " + name + "…");
                        if (i == 0) {
                            readEngine(in, out, name, summary);
                        } else {
                            readUds(in, out, name, MOD_HEADERS[i], summary);
                        }
                    }
                    final String text = foundCount == 0
                            ? "检测完成：没有读到故障码" : "检测完成：共 " + foundCount + " 个故障码";
                    setProgress(text);
                } catch (final Exception e) {
                    setProgress("检测中断：" + shortMsg(e));
                    addRow("!", "无法完成检测", shortMsg(e), Theme.red);
                } finally {
                    if (t != null) t.close();
                    finishScan();
                }
            }
        }, "dtc-scan").start();
    }

    /**
     * 模拟检测：没有适配器也能把结果页看清楚。
     * 每个模块随机挑 0~2 条常见码，进度条照常走，最后一样统计条数。
     */
    private void startMockScan() {
        final List<String> pool = DtcDb.allCodes();
        if (pool.isEmpty()) {
            finishScan();
            return;
        }
        setProgress("模拟检测中… 生成演示故障码");
        new Thread(new Runnable() {
            @Override
            public void run() {
                Random rnd = new Random(System.currentTimeMillis());
                try {
                    for (int i = 0; i < MOD_NAMES.length; i++) {
                        if (!selected[i]) continue;
                        final String name = MOD_NAMES[i];
                        setProgress("正在检测 " + name + "（模拟）…");
                        sleep(420);
                        int n = i == 0 ? 1 + rnd.nextInt(3) : rnd.nextInt(3);
                        for (int k = 0; k < n; k++) {
                            String code = pool.get(rnd.nextInt(pool.size()));
                            addCode(code, name + " · 模拟");
                            foundCount++;
                            sleep(110);
                        }
                    }
                    setProgress("检测完成（模拟）：共 " + foundCount + " 个故障码");
                } catch (Exception ignored) {
                } finally {
                    finishScan();
                }
            }
        }, "dtc-mock").start();
    }

    /** 收尾：恢复按钮、按有没有读到码决定是否放出「清除故障码」。 */
    private void finishScan() {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                busy = false;
                btnScan.setText("开始检测");
                btnScan.setAlpha(1f);
                btnClear.setVisibility(foundCount > 0 ? View.VISIBLE : View.GONE);
                if (foundCount == 0) {
                    tvEmpty = new TextView(DtcActivity.this);
                    tvEmpty.setText(mockOn()
                            ? "模拟检测完成：这次随机没有故障码" : "检测完成：没有读到故障码");
                    tvEmpty.setTextColor(Theme.dim);
                    tvEmpty.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
                    tvEmpty.setGravity(Gravity.CENTER);
                    tvEmpty.setPadding(0, dp(36), 0, dp(36));
                    listBox.addView(tvEmpty);
                }
            }
        });
    }

    /** 发动机：03 已存 / 07 待定 / 0A 永久。 */
    private void readEngine(InputStream in, OutputStream out, String name, StringBuilder summary)
            throws IOException {
        String[][] modes = {{"03", "已存"}, {"07", "待定"}, {"0A", "永久"}};
        for (String[] m : modes) {
            String resp = cmd(in, out, m[0], 4500);
            if (resp == null) continue;
            if (resp.contains("NODATA") || resp.contains("UNABLE")
                    || resp.contains("STOPPED") || resp.contains("?")) {
                continue;
            }
            List<String> codes = parseObd(resp, m[0]);
            for (String c : codes) {
                addCode(c, name + " · " + m[1]);
                foundCount++;
            }
            if (!codes.isEmpty()) summary.append(name).append(m[1]).append(codes.size()).append(" ");
        }
    }

    /** 其他模块：切 CAN 头后读 UDS 19 02。 */
    private void readUds(InputStream in, OutputStream out, String name, String header,
                         StringBuilder summary) throws IOException {
        cmd(in, out, "ATSH" + header, 1200);
        String resp = cmd(in, out, "1902", 4500);
        cmd(in, out, "ATSH7DF", 800);
        if (resp == null) return;
        if (resp.contains("NODATA") || resp.contains("UNABLE") || resp.contains("STOPPED")) {
            setProgress(name + " 无应答（该车可能没有独立模块或地址不同）");
            return;
        }
        if (resp.contains("7F1911") || resp.contains("7F19")) {
            setProgress(name + " 不支持故障码读取");
            return;
        }
        List<String> codes = parseUds(resp);
        for (String c : codes) {
            addCode(c, name);
            foundCount++;
        }
        if (codes.isEmpty()) summary.append(name).append("无码 ");
    }

    private void initElm(InputStream in, OutputStream out) throws IOException {
        cmd(in, out, "ATZ", 3200);
        sleep(220);
        cmd(in, out, "ATE0", 1200);
        cmd(in, out, "ATL0", 900);
        cmd(in, out, "ATS0", 900);
        cmd(in, out, "ATSP0", 1800);
        cmd(in, out, "ATSH7DF", 900);
    }

    private void confirmClear() {
        UiDialog.confirm(this, "清除故障码",
                "会把 ECU 里存的故障码和「已就绪」状态一起清掉，年检前清码可能因就绪状态未完成而无法通过。",
                "取消", "确认清除", new Runnable() {
                    @Override
                    public void run() {
                        if (mockOn()) clearMock();
                        else clearDtc();
                    }
                });
    }

    /** 模拟模式下「清码」只是把屏幕上的演示结果擦掉，不发任何指令。 */
    private void clearMock() {
        listBox.removeAllViews();
        foundCount = 0;
        btnClear.setVisibility(View.GONE);
        setProgress("模拟模式：已清空演示结果，没有向车辆发送指令");
        tvEmpty = new TextView(this);
        tvEmpty.setText("演示结果已清空\n再点一次「开始检测」会重新随机生成");
        tvEmpty.setTextColor(Theme.dim);
        tvEmpty.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        tvEmpty.setGravity(Gravity.CENTER);
        tvEmpty.setPadding(0, dp(36), 0, dp(36));
        listBox.addView(tvEmpty);
    }

    /**
     * 清码：Mode 04。会把 ECU 里存的故障码和「已就绪」状态一起清掉，
     * 年检前清码会因为就绪状态未完成而无法通过，所以必须点两次确认。
     */
    private void clearDtc() {
        if (busy) return;
        busy = true;
        btnScan.setAlpha(0.72f);
        setProgress("正在清除故障码…");
        new Thread(new Runnable() {
            @Override
            public void run() {
                Transport t = null;
                String msg;
                try {
                    t = Conn.build(DtcActivity.this);
                    t.connect();
                    InputStream in = t.input();
                    OutputStream out = t.output();
                    initElm(in, out);
                    String resp = cmd(in, out, "04", 4000);
                    msg = resp != null && resp.contains("44") ? "故障码已清除" : "清除指令已发送，请稍后重新检测确认";
                } catch (Exception e) {
                    msg = "清除失败：" + shortMsg(e);
                } finally {
                    if (t != null) t.close();
                }
                final String text = msg;
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        busy = false;
                        btnScan.setAlpha(1f);
                        setProgress(text);
                        if (text.startsWith("故障码已清除")) {
                            listBox.removeAllViews();
                            foundCount = 0;
                            btnClear.setVisibility(View.GONE);
                            tvEmpty = new TextView(DtcActivity.this);
                            tvEmpty.setText("故障码已清除，建议行驶一段后重新检测");
                            tvEmpty.setTextColor(Theme.green);
                            tvEmpty.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
                            tvEmpty.setGravity(Gravity.CENTER);
                            tvEmpty.setPadding(0, dp(30), 0, dp(30));
                            listBox.addView(tvEmpty);
                        }
                    }
                });
            }
        }, "dtc-clear").start();
    }

    // ---------------- 协议 ----------------

    /** 发一条命令，读到 '>' 为止；超时返回已收到的内容。 */
    private static String cmd(InputStream in, OutputStream out, String command, int timeoutMs)
            throws IOException {
        out.write((command + "\r").getBytes());
        out.flush();
        StringBuilder sb = new StringBuilder();
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            int avail = in.available();
            if (avail > 0) {
                int b = in.read();
                if (b < 0) break;
                if (b == '>') break;
                sb.append((char) b);
            } else {
                sleep(15);
            }
        }
        return sb.toString().toUpperCase(Locale.US);
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static String hexOnly(String s) {
        if (s == null) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if ((c >= '0' && c <= '9') || (c >= 'A' && c <= 'F')) sb.append(c);
        }
        return sb.toString();
    }

    /** Mode 03/07/0A：43/47/4A + 数量 + 每 2 字节一个码。 */
    private static List<String> parseObd(String resp, String mode) {
        List<String> out = new ArrayList<String>();
        String head = "03".equals(mode) ? "43" : "07".equals(mode) ? "47" : "4A";
        String h = hexOnly(resp);
        int i = h.indexOf(head);
        if (i < 0) return out;
        // 先按「有数量字节」解析，读不到再从紧邻位置兜一次
        List<String> a = readPairs(h, i + 4);
        if (!a.isEmpty()) return a;
        return readPairs(h, i + 2);
    }

    private static List<String> readPairs(String h, int p) {
        List<String> out = new ArrayList<String>();
        while (p + 4 <= h.length()) {
            int hi, lo;
            try {
                hi = Integer.parseInt(h.substring(p, p + 2), 16);
                lo = Integer.parseInt(h.substring(p + 2, p + 4), 16);
            } catch (NumberFormatException e) {
                break;
            }
            if (hi == 0 && lo == 0) break;
            out.add(code(hi, lo));
            p += 4;
        }
        return out;
    }

    /** UDS 19 02：59 02 + 掩码 + 格式 + 数量(2) 之后，每条 4 字节（3 字节码 + 状态）。 */
    private static List<String> parseUds(String resp) {
        List<String> out = new ArrayList<String>();
        String h = hexOnly(resp);
        int i = h.indexOf("5902");
        if (i < 0) return out;
        int p = i + 12;
        while (p + 8 <= h.length()) {
            int hi, lo;
            try {
                hi = Integer.parseInt(h.substring(p, p + 2), 16);
                lo = Integer.parseInt(h.substring(p + 2, p + 4), 16);
            } catch (NumberFormatException e) {
                break;
            }
            if (hi == 0 && lo == 0) break;
            out.add(code(hi, lo));
            p += 8;
        }
        return out;
    }

    /** 2 字节 DTC → P0301 这种写法。 */
    private static String code(int hi, int lo) {
        char sys;
        switch ((hi >> 6) & 3) {
            case 0:
                sys = 'P';
                break;
            case 1:
                sys = 'C';
                break;
            case 2:
                sys = 'B';
                break;
            default:
                sys = 'U';
                break;
        }
        return String.format(Locale.US, "%c%d%X%02X", sys, (hi >> 4) & 3, hi & 0xF, lo);
    }

    // ---------------- 结果行 ----------------

    private void addCode(final String code, final String where) {
        String cn = DtcDb.lookup(code);
        if (cn == null) {
            cn = DtcDb.isGeneric(code)
                    ? "通用码，暂未收录释义" : "厂商专用码，需查该车型维修手册";
        }
        addRow(code, cn, where, 0xFFFF8A65);
    }

    private void addRow(final String code, final String text, final String where, final int color) {
        final String[] parts = {code, text, where};
        final int col = color;
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                if (tvEmpty != null && tvEmpty.getParent() != null) {
                    listBox.removeView(tvEmpty);
                    tvEmpty = null;
                }
                LinearLayout row = new LinearLayout(DtcActivity.this);
                row.setOrientation(LinearLayout.VERTICAL);
                row.setBackground(round(Theme.cardAlt, 10, Theme.stroke, 1));
                row.setPadding(dp(12), dp(10), dp(12), dp(10));

                LinearLayout head = new LinearLayout(DtcActivity.this);
                head.setOrientation(LinearLayout.HORIZONTAL);
                head.setGravity(Gravity.CENTER_VERTICAL);

                TextView c = new TextView(DtcActivity.this);
                c.setText(parts[0]);
                c.setTextColor(col);
                c.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
                c.setTypeface(Typeface.create(Typeface.MONOSPACE, Typeface.BOLD));
                head.addView(c);

                TextView w = new TextView(DtcActivity.this);
                w.setText(parts[2]);
                w.setTextColor(Theme.dim);
                w.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10);
                LinearLayout.LayoutParams wp = new LinearLayout.LayoutParams(0,
                        ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                wp.leftMargin = dp(8);
                w.setGravity(Gravity.RIGHT);
                head.addView(w, wp);
                row.addView(head);

                TextView t = new TextView(DtcActivity.this);
                t.setText(parts[1]);
                t.setTextColor(Theme.text);
                t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
                LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                tp.topMargin = dp(4);
                row.addView(t, tp);

                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                lp.topMargin = dp(7);
                listBox.addView(row, lp);
            }
        });
    }

    private void setProgress(final String s) {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                if (tvProgress != null) tvProgress.setText(s);
            }
        });
    }

    private static String shortMsg(Throwable e) {
        String m = e.getMessage();
        if (m == null) m = e.getClass().getSimpleName();
        // 去掉 [OFFLINE] 这类给程序看的分类前缀，用户只看中文就够了
        m = m.replaceAll("^\\[[A-Z]+\\]\\s*", "");
        return m.length() > 90 ? m.substring(0, 90) : m;
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    /** 朝白色提亮 t（0~1）：按钮渐变的高光端与描边都从这里取，避免手写死颜色。 */
    private static int lighten(int c, float t) {
        if (t <= 0f) return c;
        if (t > 1f) t = 1f;
        int r = (c >> 16) & 0xFF, g = (c >> 8) & 0xFF, b = c & 0xFF;
        r = (int) (r + (255 - r) * t);
        g = (int) (g + (255 - g) * t);
        b = (int) (b + (255 - b) * t);
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }

    private android.graphics.drawable.Drawable round(int fill, int radiusDp, int stroke, int swDp) {
        android.graphics.drawable.GradientDrawable d =
                new android.graphics.drawable.GradientDrawable();
        d.setColor(fill);
        d.setCornerRadius(dp(radiusDp));
        if (swDp > 0) d.setStroke(dp(swDp), stroke);
        return d;
    }
}
