package com.fastobd.app;

import android.app.Activity;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.HashMap;
import java.util.Map;

/**
 * 除「自适应」之外的 5 种卡片画法。自适应还是走 MainActivity 原来那套
 * （CardStyle 算字号 + renderValue 填值），这里只管新样式。
 *
 * <p>每种样式都往外递一个 {@link Sink}：主界面每收到一个新值就调它，
 * 由它决定是塞进 TextView 还是交给自绘控件重画。这样主界面的刷新循环
 * 不用为六种样式各写一份。
 */
public final class CardPaint {

    /** 主界面的值更新回调。num 是已经格式化好的字符串，可能是「--」或中文提示。 */
    public interface Sink {
        void set(Pid p, String num);
    }

    private CardPaint() {
    }

    // ---------------- 曲线历史（静态，切样式/重建网格都不丢） ----------------

    /** 一条曲线最多存 180 个点：60 秒、约 3 次/秒，够画满一屏。 */
    private static final int HIST_N = 180;
    private static final Map<String, History> HIST = new HashMap<String, History>();

    static final class History {
        final float[] v = new float[HIST_N];
        final long[] t = new long[HIST_N];
        int count;
        int head;

        void push(float val) {
            pushAt(val, System.currentTimeMillis());
        }

        void pushAt(float val, long when) {
            v[head] = val;
            t[head] = when;
            head = (head + 1) % HIST_N;
            if (count < HIST_N) count++;
        }

        float at(int i) {
            int idx = (head - count + i + HIST_N * 2) % HIST_N;
            return v[idx];
        }

        /** 第 i 个点的采样时刻，曲线图按时间而不是按点数排横坐标。 */
        long timeAt(int i) {
            int idx = (head - count + i + HIST_N * 2) % HIST_N;
            return t[idx];
        }
    }

    static History hist(String key) {
        History h = HIST.get(key);
        if (h == null) {
            h = new History();
            HIST.put(key, h);
        }
        return h;
    }

    // ---------------- 入口 ----------------

    /**
     * 本次 build 是否处于「一致」模式。一致=绝对字号、所有数据一样大、超长省略号，
     * 因此要跳过按位数缩字（fitSp）和各画法的几何上限。每次 build 重算，线程同主线程。
     */
    private static boolean uniformNow;

    /** 本轮 build 里四个槽位是否有手动字号（全局或单卡）；手动时不再按格子几何夹小。 */
    private static final boolean[] MANUAL_SIZE = new boolean[4];

    /**
     * @param out 长度 1 的数组，返回该卡片的更新回调（可能为 null）
     */
    public static View build(Activity a, String key, Pid p, int style, CardPrefs.Ov ov,
                             int cellW, int cellH, Sink[] out) {
        uniformNow = Prefs.fontUniform(a);
        MANUAL_SIZE[0] = Prefs.sizeIconDp(a) > 0;
        MANUAL_SIZE[1] = Prefs.sizeNameSp(a) > 0;
        MANUAL_SIZE[2] = Prefs.sizeValueSp(a) > 0;
        MANUAL_SIZE[3] = Prefs.sizeUnitSp(a) > 0;
        // 没设过覆盖值的卡片没有 Ov，这里补一个空的，免得每种画法都要判空
        if (ov == null) ov = new CardPrefs.Ov();
        CardStyle st = styleOf(a, cellW, cellH, style == CardPrefs.STYLE_TEXT_H);
        java.util.Arrays.fill(LAST_USED, 0);
        if (st != null) {
            LAST_ICON_DP = ov.size[CardPrefs.SLOT_ICON] > 0 ? ov.size[CardPrefs.SLOT_ICON]
                    : Math.round(st.iconPx / a.getResources().getDisplayMetrics().density);
        }
        switch (style) {
            case CardPrefs.STYLE_AUTO:
                return auto(a, key, p, ov, cellW, cellH, st, out);
            case CardPrefs.STYLE_GAUGE:
                return gauge(a, key, p, ov, cellW, cellH, st, out);
            case CardPrefs.STYLE_SCALE:
                return scale(a, key, p, ov, cellW, cellH, st, out);
            case CardPrefs.STYLE_TEXT_V:
                return textV(a, key, p, ov, cellW, cellH, st, out);
            case CardPrefs.STYLE_TEXT_H:
                return textH(a, key, p, ov, cellW, cellH, st, out);
            case CardPrefs.STYLE_CHART:
                return chart(a, key, p, ov, cellW, cellH, st, out);
            default:
                return null;
        }
    }

    /**
     * 全局「字体大小」设置算出来的基准尺寸。
     *
     * <p>六种样式和设置页的预览图都从这里取字号——以前五种新样式各按
     * 自己的「格子高度 × 系数」现算，跟设置页里「字体大小」完全脱钩，
     * 于是设置页调了半天，桌面上一点都不变，看着像两套东西。
     */
    static CardStyle styleOf(Context c, int cellW, int cellH) {
        return styleOf(c, cellW, cellH, false);
    }

    /**
     * @param oneLine 这一格是「名称 / 数值 / 单位」并排的单行布局（文字水平）。
     *                单行没有标签行可分，字号要按整行高算，否则矮格子会算成 9sp。
     */
    static CardStyle styleOf(Context c, int cellW, int cellH, boolean oneLine) {
        if (c == null) return null;
        android.util.DisplayMetrics m = c.getResources().getDisplayMetrics();
        return CardStyle.of(cellW, cellH, Prefs.fontUniform(c),
                Prefs.sizeIconDp(c), Prefs.sizeNameSp(c), Prefs.sizeValueSp(c),
                Prefs.sizeUnitSp(c), m.density, m.scaledDensity, oneLine,
                Prefs.uniformValueSp(c));
    }

    /**
     * 一个槽位最终用多大字号（sp）：单卡单独设过就用它，否则跟全局设置，
     * 全局也是「自适应」时才退回几何兜底值。
     */
    private static float fontSp(CardPrefs.Ov ov, int slot, float globalSp, float fallbackSp) {
        if (ov != null && ov.size[slot] > 0) return ov.size[slot];
        if (globalSp > 0) return globalSp;
        return fallbackSp;
    }

    /**
     * 最近一次 {@link #build} 里，各槽位被「这一格放得下多大」压到的上限（sp）。
     *
     * <p>颜色字号面板要用它给滑块定范围：以前滑块固定 8~96sp，用户拖到 58sp
     * 可单行格子里物理放不下，被静默压回 17sp，看着就像滑块坏了。0 = 这一轮没算过。
     */
    static final float[] LAST_CAP = new float[4];

    /**
     * 最近一次 {@link #build} 里各槽位**真正用上**的字号（sp）。
     *
     * <p>颜色字号面板打开时要直接写「名称 17sp」这种实数：以前只显示手设过的值，
     * 自适应时按钮上是空的，得先动一下滑块才知道现在多大。
     */
    static final float[] LAST_USED = new float[4];

    /** 最近一次 {@link #build} 里图标的实际边长（dp）。 */
    static int LAST_ICON_DP;

    /** 同 {@link #fontSp}，但再压一道几何上限：字号再大也不能顶出这一格。 */
    private static float fontSp(CardPrefs.Ov ov, int slot, float globalSp,
                                float fallbackSp, float maxSp) {
        if (slot >= 0 && slot < LAST_CAP.length) LAST_CAP[slot] = maxSp;
        float wanted = fontSp(ov, slot, globalSp, fallbackSp);
        boolean manual = (ov != null && ov.size[slot] > 0)
                || (slot >= 0 && slot < MANUAL_SIZE.length && MANUAL_SIZE[slot]);
        // 自适应才按格子几何夹上限；用户手动设过的字号一律照写，超长交给省略/裁切。
        float v = manual ? wanted : Math.min(wanted, maxSp);
        if (slot >= 0 && slot < LAST_USED.length) LAST_USED[slot] = v;
        return v;
    }

    static void used(int slot, float v) {
        if (slot >= 0 && slot < LAST_USED.length && v > 0) LAST_USED[slot] = v;
    }

    /** 图标色：单卡没设就跟随全局「图标和图表」色；都没设返回 0 = 跟分组/数值色。 */
    private static int artColor(CardPrefs.Ov ov, int valueColor) {
        int c = color(ov, CardPrefs.SLOT_ICON, Theme.iconColor);
        return c != 0 ? c : valueColor;
    }

    // ---------------- 自适应（图标+名称 / 数值+单位） ----------------

    /**
     * 自适应：图标和名称一行、数值和单位一行，字号全交给 CardStyle。
     *
     * <p>主界面画自适应仍然走 MainActivity 原来那套（它还要处理长标签换短名、
     * 分组描边等细节）；这里这份是给预览图用的，布局同样式同字号，保证
     * 「设置里看到的样子」和「桌面上看到的样子」是一个东西。
     */
    static View auto(Activity a, String key, Pid p, CardPrefs.Ov ov,
                     int cellW, int cellH, CardStyle st, Sink[] out) {
        int padH = st == null ? dp(a, 6) : st.padH;
        int padV = st == null ? dp(a, 4) : st.padV;
        int iconPx = st == null ? dp(a, 18)
                : (ov.size[CardPrefs.SLOT_ICON] > 0 ? dp(a, ov.size[CardPrefs.SLOT_ICON])
                : st.iconPx);
        int gap = st == null ? dp(a, 3) : st.gapPx;
        float baseNameSp = st == null ? 11f : st.nameSp;
        final float baseValueSp = st == null ? 20f : st.valueSp;
        float baseUnitSp = st == null ? baseValueSp * 0.44f : baseValueSp * st.unitRatio;
        // 单卡设过大小的优先，否则用 CardStyle 算出来的自适应值
        float nameSp = fontSp(ov, CardPrefs.SLOT_NAME, baseNameSp, baseNameSp);
        final float valueSp = fontSp(ov, CardPrefs.SLOT_VALUE, baseValueSp, baseValueSp);
        float unitSp = fontSp(ov, CardPrefs.SLOT_UNIT, baseUnitSp, baseUnitSp);

        int cName = color(ov, CardPrefs.SLOT_NAME, Theme.nameColor);
        final int cValue = color(ov, CardPrefs.SLOT_VALUE,
                Theme.valueColor != 0 ? Theme.valueColor : Theme.group(p.group));
        int cUnit = color(ov, CardPrefs.SLOT_UNIT, Theme.unitColor);
        int cIcon = color(ov, CardPrefs.SLOT_ICON, Theme.iconColor);

        LinearLayout card = shell(a, p, padH, padV);

        LinearLayout top = new LinearLayout(a);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        if (p.icon != 0) {
            ImageView icon = new ImageView(a);
            icon.setImageResource(p.icon);
            if (cIcon != 0) icon.setColorFilter(cIcon);
            top.addView(icon, new LinearLayout.LayoutParams(iconPx, iconPx));
        }
        TextView name = new TextView(a);
        name.setText(shortLabelOf(p));
        name.setTextColor(cName);
        name.setTextSize(TypedValue.COMPLEX_UNIT_SP, nameSp);
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.END);
        name.setIncludeFontPadding(false);
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        nlp.leftMargin = p.icon == 0 ? 0 : gap;
        top.addView(name, nlp);
        card.addView(top, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 0.34f));

        LinearLayout bottom = new LinearLayout(a);
        bottom.setOrientation(LinearLayout.HORIZONTAL);
        bottom.setGravity(Gravity.CENTER_VERTICAL);

        // 数值 + 单位挤一行，宽度得先分好：单位最长按 42% 算，
        // 剩下的给数值。不然「L/100km」会被压成「L...」
        final float sd = a.getResources().getDisplayMetrics().scaledDensity;
        final float availW = Math.max(dp(a, 30), cellW - padH * 2);
        String uTxt = p.unit == null ? "" : p.unit;
        final float unitMaxSp = uTxt.length() == 0 ? unitSp
                : Math.min(unitSp, availW * 0.42f / (sd * 0.55f * uTxt.length()));
        final float valueMaxSp = Math.min(valueSp,
                availW * 0.58f / (sd * 0.62f * 4f));

        used(CardPrefs.SLOT_NAME, nameSp);
        used(CardPrefs.SLOT_VALUE, Math.min(valueSp, valueMaxSp));
        used(CardPrefs.SLOT_UNIT, unitMaxSp);

        final TextView value = new TextView(a);
        value.setText("--");
        value.setTextColor(cValue);
        value.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
        value.setTextSize(TypedValue.COMPLEX_UNIT_SP, valueSp);
        value.setSingleLine(true);
        value.setIncludeFontPadding(false);
        value.setGravity(Gravity.CENTER_VERTICAL);
        bottom.addView(value, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView unit = new TextView(a);
        unit.setText(uTxt);
        unit.setTextColor(cUnit);
        unit.setTextSize(TypedValue.COMPLEX_UNIT_SP, unitMaxSp);
        unit.setSingleLine(true);
        unit.setEllipsize(TextUtils.TruncateAt.END);
        unit.setIncludeFontPadding(false);
        unit.setGravity(Gravity.BOTTOM);
        LinearLayout.LayoutParams ulp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ulp.leftMargin = dp(a, 2);
        bottom.addView(unit, ulp);
        card.addView(bottom, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 0.66f));

        // 手动设过字号就用绝对值；自适应仍按这一格宽度能放下的上限画，
        // 免得长数值把单位挤出格子。
        final boolean manualValue = Prefs.sizeValueSp(a) > 0
                || (ov != null && ov.size[CardPrefs.SLOT_VALUE] > 0);
        final boolean manualUnit = Prefs.sizeUnitSp(a) > 0
                || (ov != null && ov.size[CardPrefs.SLOT_UNIT] > 0);
        final float shownValueSp = manualValue ? valueSp : valueMaxSp;
        final float shownUnitSp = manualUnit ? unitSp : unitMaxSp;
        if (manualUnit) unit.setTextSize(TypedValue.COMPLEX_UNIT_SP, shownUnitSp);
        out[0] = new Sink() {
            @Override
            public void set(Pid pp, String num) {
                boolean ok = !Float.isNaN(parse(num));
                putValue(value, num, ok ? shownValueSp : Math.min(shownValueSp, 12f),
                        ok ? cValue : Theme.dim);
            }
        };
        return card;
    }

    // ---------------- 圆形仪表 ----------------

    private static View gauge(Activity a, String key, Pid p, CardPrefs.Ov ov,
                              int cellW, int cellH, CardStyle st, Sink[] out) {
        final float d = a.getResources().getDisplayMetrics().density;
        final float sd = a.getResources().getDisplayMetrics().scaledDensity;
        int padH = Math.max(dp(a, 3), Math.round(cellW * 0.035f));
        int padV = Math.max(dp(a, 2), Math.round(cellH * 0.035f));
        int innerW = Math.max(dp(a, 24), cellW - padH * 2);
        int innerH = Math.max(dp(a, 20), cellH - padV * 2);
        final float r = Math.min(innerW, innerH) / 2f;

        int cName = color(ov, CardPrefs.SLOT_NAME, Theme.nameColor);
        final int cValue = color(ov, CardPrefs.SLOT_VALUE,
                Theme.valueColor != 0 ? Theme.valueColor : Theme.group(p.group));
        int cUnit = color(ov, CardPrefs.SLOT_UNIT, Theme.unitColor);

        LinearLayout card = shell(a, p, padH, padV);
        FrameLayout stage = new FrameLayout(a);
        card.addView(stage, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        final GaugeView gv = new GaugeView(a);
        // 「图标和图表」色：设了就跟着走，没设还是跟数值色，跟以前一样
        gv.setColors(artColor(ov, cValue), Theme.cardAlt, Theme.dim);
        float[] range = rangeOf(p);
        gv.setRange(range[0], range[1]);
        stage.addView(gv, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout txt = new LinearLayout(a);
        txt.setOrientation(LinearLayout.VERTICAL);
        txt.setGravity(Gravity.CENTER_HORIZONTAL);

        final TextView value = new TextView(a);
        value.setText("--");
        value.setTextColor(cValue);
        value.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
        value.setMinWidth(dp(a, 34));
        // 圆盘里能放的字号上限：再大就顶到弧线上了
        final float maxValueSp = Math.min(r * 0.62f, innerH * 0.52f) / sd;
        final float baseValueSp = fontSp(ov, CardPrefs.SLOT_VALUE,
                st == null ? 0 : st.valueSp, maxValueSp, maxValueSp);
        value.setTextSize(TypedValue.COMPLEX_UNIT_SP, baseValueSp);
        value.setSingleLine(true);
        value.setIncludeFontPadding(false);
        value.setGravity(Gravity.CENTER);
        value.setTextScaleX(0.94f);
        txt.addView(value, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // 名称和单位合成一行放最底下：格子小的时候圆下半部只够两行
        TextView sub = new TextView(a);
        sub.setText(labelOf(p) + (p.unit == null || p.unit.length() == 0 ? "" : " · " + p.unit));
        sub.setTextColor(cName);
        float maxNameSp = Math.max(dp(a, 8), r * 0.17f) / sd;
        sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, fontSp(ov, CardPrefs.SLOT_NAME,
                st == null ? 0 : st.nameSp, maxNameSp, maxNameSp));
        sub.setSingleLine(true);
        sub.setEllipsize(TextUtils.TruncateAt.END);
        sub.setIncludeFontPadding(false);
        sub.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                innerW, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = dp(a, 1);
        txt.addView(sub, slp);
        if (p.unit != null && p.unit.length() > 0) sub.setTextColor(cUnit);

        FrameLayout.LayoutParams tp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tp.gravity = Gravity.CENTER;
        txt.setTranslationY(r * 0.40f);
        stage.addView(txt, tp);

        out[0] = new Sink() {
            @Override
            public void set(Pid pp, String num) {
                float v = parse(num);
                if (Float.isNaN(v)) {
                    putValue(value, num, Math.min(baseValueSp, 12f), Theme.dim);
                    gv.setValue(Float.NaN);
                } else {
                    putValue(value, num, baseValueSp, cValue);
                    gv.setValue(v);
                }
            }
        };
        return card;
    }

    /** 圆盘：外圈轨道 + 进度弧 + 刻度 + 指针，全部 Canvas 画。 */
    static final class GaugeView extends View {
        private static final float START = 135f;
        private static final float SWEEP = 270f;

        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF oval = new RectF();
        private float value = Float.NaN;
        private float lo = 0f;
        private float hi = 100f;
        private int accent = 0xFF35E0C8;
        private int track = 0xFF1E2A2E;
        private int tick = 0xFF8A939B;

        GaugeView(Context c) {
            super(c);
        }

        private int dp(float v) {
            return CardPaint.dp(getContext(), v);
        }

        void setColors(int accent, int track, int tick) {
            this.accent = accent;
            this.track = track;
            this.tick = tick;
        }

        void setRange(float lo, float hi) {
            this.lo = lo;
            this.hi = hi > lo ? hi : lo + 1f;
        }

        void setValue(float v) {
            if (Float.isNaN(v) && Float.isNaN(value)) return;
            if (!Float.isNaN(v) && Math.abs(v - value) < 0.0001f) return;
            value = v;
            invalidate();
        }

        private float frac() {
            if (Float.isNaN(value)) return 0f;
            float f = (value - lo) / (hi - lo);
            return Math.max(0f, Math.min(1f, f));
        }

        @Override
        protected void onDraw(Canvas c) {
            int w = getWidth();
            int h = getHeight();
            if (w <= 0 || h <= 0) return;
            float pad = Math.min(w, h) * 0.055f;
            float r = Math.min(w, h) / 2f - pad;
            float cx = w / 2f;
            float cy = h / 2f;
            float band = Math.max(dp(3), r * 0.10f);

            p.setStyle(Paint.Style.STROKE);
            p.setStrokeCap(Paint.Cap.BUTT);
            p.setStrokeWidth(band);
            p.setColor(track);
            oval.set(cx - r, cy - r, cx + r, cy + r);
            c.drawArc(oval, START, SWEEP, false, p);

            float f = frac();
            if (f > 0.002f) {
                p.setColor(accent);
                c.drawArc(oval, START, SWEEP * f, false, p);
            }

            boolean small = r > dp(30);
            int steps = small ? 36 : 9;
            for (int i = 0; i <= steps; i++) {
                boolean big = small ? (i % 4 == 0) : true;
                float ang = START + SWEEP * i / (float) steps;
                double rad = Math.toRadians(ang);
                float inner = r - band - dp(1);
                float len = big ? r * 0.085f : r * 0.042f;
                p.setStrokeWidth(big ? Math.max(dp(1), r * 0.016f)
                        : Math.max(1f, r * 0.009f));
                p.setColor(big ? tick : withAlpha(tick, 0.45f));
                float x1 = (float) (cx + Math.cos(rad) * inner);
                float y1 = (float) (cy + Math.sin(rad) * inner);
                float x2 = (float) (cx + Math.cos(rad) * (inner - len));
                float y2 = (float) (cy + Math.sin(rad) * (inner - len));
                c.drawLine(x1, y1, x2, y2, p);
            }

            if (r > dp(40)) {
                p.setStyle(Paint.Style.FILL);
                p.setTextAlign(Paint.Align.CENTER);
                p.setTypeface(Typeface.DEFAULT);
                int maxLen = 1;
                for (int i = 0; i <= 4; i++) {
                    maxLen = Math.max(maxLen,
                            tickText(lo + (hi - lo) * i / 4f).length());
                }
                // 5 个字符以上就得缩，否则「43M」这类会挤到弧线上
                p.setTextSize(r * 0.135f * Math.min(1f, 4.2f / Math.max(3, maxLen)));
                p.setColor(withAlpha(tick, 0.85f));
                for (int i = 0; i <= 4; i++) {
                    float ang = START + SWEEP * i / 4f;
                    double rad = Math.toRadians(ang);
                    float rr = r - band - r * 0.235f;
                    float x = (float) (cx + Math.cos(rad) * rr);
                    float y = (float) (cy + Math.sin(rad) * rr);
                    float v = lo + (hi - lo) * i / 4f;
                    c.drawText(tickText(v), x, y + r * 0.045f, p);
                }
            }

            if (!Float.isNaN(value)) {
                float ang = START + SWEEP * f;
                double rad = Math.toRadians(ang);
                float len = r * 0.72f;
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeCap(Paint.Cap.ROUND);
                p.setStrokeWidth(Math.max(dp(2), r * 0.032f));
                p.setColor(accent);
                c.drawLine(cx, cy, (float) (cx + Math.cos(rad) * len),
                        (float) (cy + Math.sin(rad) * len), p);
                p.setStyle(Paint.Style.FILL);
                c.drawCircle(cx, cy, Math.max(dp(3), r * 0.07f), p);
            }
        }
    }

    // ---------------- 线性尺子 ----------------

    private static View scale(Activity a, String key, Pid p, CardPrefs.Ov ov,
                              int cellW, int cellH, CardStyle st, Sink[] out) {
        final float sd = a.getResources().getDisplayMetrics().scaledDensity;
        int padH = Math.max(dp(a, 5), Math.round(cellW * 0.055f));
        int padV = Math.max(dp(a, 3), Math.round(cellH * 0.05f));
        int innerW = Math.max(dp(a, 24), cellW - padH * 2);
        int innerH = Math.max(dp(a, 20), cellH - padV * 2);

        int cName = color(ov, CardPrefs.SLOT_NAME, Theme.nameColor);
        final int cValue = color(ov, CardPrefs.SLOT_VALUE,
                Theme.valueColor != 0 ? Theme.valueColor : Theme.group(p.group));
        int cUnit = color(ov, CardPrefs.SLOT_UNIT, Theme.unitColor);

        LinearLayout card = shell(a, p, padH, padV);
        card.setVerticalGravity(Gravity.CENTER_VERTICAL);

        LinearLayout head = new LinearLayout(a);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);

        TextView name = new TextView(a);
        name.setText(labelOf(p));
        name.setTextColor(cName);
        float maxNameSp = Math.max(dp(a, 8), innerH * 0.13f) / sd;
        name.setTextSize(TypedValue.COMPLEX_UNIT_SP, fontSp(ov, CardPrefs.SLOT_NAME,
                st == null ? 0 : st.nameSp, maxNameSp, maxNameSp));
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.END);
        name.setIncludeFontPadding(false);
        head.addView(name, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView unit = new TextView(a);
        unit.setText(p.unit == null ? "" : p.unit);
        unit.setTextColor(cUnit);
        float maxUnitSp = Math.max(dp(a, 7), innerH * 0.11f) / sd;
        unit.setTextSize(TypedValue.COMPLEX_UNIT_SP, fontSp(ov, CardPrefs.SLOT_UNIT,
                st == null ? 0 : st.valueSp * 0.44f, maxUnitSp, maxUnitSp));
        unit.setSingleLine(true);
        unit.setIncludeFontPadding(false);
        LinearLayout.LayoutParams ulp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ulp.leftMargin = dp(a, 4);
        head.addView(unit, ulp);
        card.addView(head, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 0.24f));

        final TextView value = new TextView(a);
        value.setText("--");
        value.setTextColor(cValue);
        value.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
        final float maxValueSp = innerH * 0.40f / sd;
        final float baseValueSp = fontSp(ov, CardPrefs.SLOT_VALUE,
                st == null ? 0 : st.valueSp, maxValueSp, maxValueSp);
        value.setTextSize(TypedValue.COMPLEX_UNIT_SP, baseValueSp);
        value.setSingleLine(true);
        value.setEllipsize(TextUtils.TruncateAt.END);
        value.setIncludeFontPadding(false);
        value.setGravity(Gravity.CENTER_VERTICAL);
        card.addView(value, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 0.40f));

        final ScaleView bar = new ScaleView(a);
        bar.setColors(artColor(ov, cValue), Theme.stroke, Theme.dim);
        float[] range = rangeOf(p);
        bar.setRange(range[0], range[1]);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 0.32f);
        blp.topMargin = dp(a, 2);
        card.addView(bar, blp);

        out[0] = new Sink() {
            @Override
            public void set(Pid pp, String num) {
                float v = parse(num);
                if (Float.isNaN(v)) {
                    putValue(value, num, Math.min(baseValueSp, 12f), Theme.dim);
                    bar.setValue(Float.NaN);
                } else {
                    putValue(value, num, baseValueSp, cValue);
                    bar.setValue(v);
                }
            }
        };
        return card;
    }

    /** 一根圆角长条 + 刻度 + 游标。 */
    static final class ScaleView extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF bar = new RectF();
        private float value = Float.NaN;
        private float lo = 0f;
        private float hi = 100f;
        private int accent = 0xFF35E0C8;
        private int track = 0xFF1E2A2E;
        private int tick = 0xFF8A939B;

        ScaleView(Context c) {
            super(c);
        }

        private int dp(float v) {
            return CardPaint.dp(getContext(), v);
        }

        void setColors(int accent, int track, int tick) {
            this.accent = accent;
            this.track = track;
            this.tick = tick;
        }

        void setRange(float lo, float hi) {
            this.lo = lo;
            this.hi = hi > lo ? hi : lo + 1f;
        }

        void setValue(float v) {
            if (Float.isNaN(v) && Float.isNaN(value)) return;
            if (!Float.isNaN(v) && Math.abs(v - value) < 0.0001f) return;
            value = v;
            invalidate();
        }

        private float frac() {
            if (Float.isNaN(value)) return 0f;
            float f = (value - lo) / (hi - lo);
            return Math.max(0f, Math.min(1f, f));
        }

        @Override
        protected void onDraw(Canvas c) {
            int w = getWidth();
            int h = getHeight();
            if (w <= 0 || h <= 0) return;
            float bh = Math.max(dp(6), Math.min(h * 0.46f, dp(15)));
            float cy = h / 2f;
            bar.set(0, cy - bh / 2f, w, cy + bh / 2f);

            p.setStyle(Paint.Style.FILL);
            p.setColor(track);
            c.drawRoundRect(bar, bh / 2f, bh / 2f, p);

            float f = frac();
            if (f > 0.001f) {
                p.setColor(withAlpha(accent, 0.45f));
                c.drawRoundRect(new RectF(0, cy - bh / 2f, Math.max(bh, w * f), cy + bh / 2f),
                        bh / 2f, bh / 2f, p);
            }

            // 刻度：11 根细线，压在条上方一点点
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(Math.max(1f, dp(1)));
            p.setColor(withAlpha(tick, 0.5f));
            for (int i = 0; i <= 10; i++) {
                float x = w * i / 10f;
                if (x < 1) x = 1;
                if (x > w - 1) x = w - 1;
                float len = (i % 5 == 0) ? bh * 0.62f : bh * 0.34f;
                c.drawLine(x, cy - bh / 2f + dp(1), x, cy - bh / 2f + len, p);
            }

            if (!Float.isNaN(value)) {
                float x = Math.max(bh, Math.min(w - bh, w * f));
                p.setStyle(Paint.Style.FILL);
                p.setColor(accent);
                c.drawCircle(x, cy, bh * 0.92f, p);
            }
        }
    }

    // ---------------- 文字：垂直 / 水平 ----------------

    private static View textV(Activity a, String key, Pid p, CardPrefs.Ov ov,
                              int cellW, int cellH, CardStyle st, Sink[] out) {
        final float sd = a.getResources().getDisplayMetrics().scaledDensity;
        int padH = Math.max(dp(a, 4), Math.round(cellW * 0.05f));
        int padV = Math.max(dp(a, 3), Math.round(cellH * 0.05f));
        int innerH = Math.max(dp(a, 20), cellH - padV * 2);
        int innerW = Math.max(dp(a, 24), cellW - padH * 2);

        int cName = color(ov, CardPrefs.SLOT_NAME, Theme.nameColor);
        final int cValue = color(ov, CardPrefs.SLOT_VALUE,
                Theme.valueColor != 0 ? Theme.valueColor : Theme.group(p.group));
        int cUnit = color(ov, CardPrefs.SLOT_UNIT, Theme.unitColor);

        LinearLayout card = shell(a, p, padH, padV);
        card.setGravity(Gravity.CENTER);

        float maxNameSp = Math.max(dp(a, 8), innerH * 0.15f) / sd;
        float maxValueSp = innerH * 0.36f / sd;
        float maxUnitSp = Math.max(dp(a, 7), innerH * 0.13f) / sd;
        TextView name = oneLine(a, labelOf(p), cName,
                fontSp(ov, CardPrefs.SLOT_NAME, st == null ? 0 : st.nameSp,
                        maxNameSp, maxNameSp) * sd, innerW, false);
        final float baseValueSp = fontSp(ov, CardPrefs.SLOT_VALUE,
                st == null ? 0 : st.valueSp, maxValueSp, maxValueSp);
        final TextView value = oneLine(a, "--", cValue, baseValueSp * sd, innerW, true);
        TextView unit = oneLine(a, p.unit == null ? "" : p.unit, cUnit,
                fontSp(ov, CardPrefs.SLOT_UNIT, st == null ? 0 : st.valueSp * 0.44f,
                        maxUnitSp, maxUnitSp) * sd, innerW, false);

        card.addView(name, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 0.9f));
        card.addView(value, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1.5f));
        card.addView(unit, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 0.8f));

        out[0] = new Sink() {
            @Override
            public void set(Pid pp, String num) {
                boolean ok = !Float.isNaN(parse(num));
                putValue(value, num, ok ? baseValueSp : Math.min(baseValueSp, 11f),
                        ok ? cValue : Theme.dim);
            }
        };
        return card;
    }

    private static View textH(Activity a, String key, Pid p, CardPrefs.Ov ov,
                              int cellW, int cellH, CardStyle st, Sink[] out) {
        final float sd = a.getResources().getDisplayMetrics().scaledDensity;
        int padH = Math.max(dp(a, 4), Math.round(cellW * 0.05f));
        int padV = Math.max(dp(a, 3), Math.round(cellH * 0.05f));
        int innerH = Math.max(dp(a, 20), cellH - padV * 2);
        int innerW = Math.max(dp(a, 24), cellW - padH * 2);

        int cName = color(ov, CardPrefs.SLOT_NAME, Theme.nameColor);
        final int cValue = color(ov, CardPrefs.SLOT_VALUE,
                Theme.valueColor != 0 ? Theme.valueColor : Theme.group(p.group));
        int cUnit = color(ov, CardPrefs.SLOT_UNIT, Theme.unitColor);

        LinearLayout card = shell(a, p, padH, padV);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);

        // 三块按 28 / 44 / 28 分宽度，字号也按各自分到的宽度算：
        // 只按高度算的话，「km/h」「L/100km」会把中间的数值挤成 0 宽。
        float nameW = innerW * 0.28f;
        float valueW = innerW * 0.44f;
        float unitW = innerW * 0.28f;

        // 一行只占一行高，所以字号的天然上限是「单行能塞进 innerH」；
        // 原来按 innerH*0.46 算（那是三行布局的系数），16 格每行 2 个时
        // 格子只有五六十像素高，算出来才 15sp，看着小得离谱。
        float lineMaxSp = innerH * 0.84f / sd;
        String shortName = shortLabelOf(p);
        // 宽度预算留 1.18 倍余量：中文字宽约等于字号，再算上 TextView 自身
        // 的字距和边距，刚好卡满就会出现「转...」这种半截字
        float maxNameSp = Math.min(lineMaxSp,
                nameW / (sd * Math.max(2, shortName.length()) * 1.18f));
        float maxValueSp = Math.min(lineMaxSp, valueW / (sd * 0.62f * 4.4f));
        String u = p.unit == null ? "" : p.unit;
        float maxUnitSp = Math.min(lineMaxSp,
                unitW / (sd * 0.58f * Math.max(2, u.length()) * 1.15f));

        TextView name = new TextView(a);
        // 一行里塞三样，名称只能用短名（「发动机转速」→「转速」）
        name.setText(shortName);
        name.setTextColor(cName);
        name.setTextSize(TypedValue.COMPLEX_UNIT_SP, fontSp(ov, CardPrefs.SLOT_NAME,
                st == null ? 0 : st.nameSp, maxNameSp, maxNameSp));
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.END);
        name.setIncludeFontPadding(false);
        name.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);

        final TextView value = new TextView(a);
        value.setText("--");
        value.setTextColor(cValue);
        value.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
        final float baseValueSp = fontSp(ov, CardPrefs.SLOT_VALUE,
                st == null ? 0 : st.valueSp, maxValueSp, maxValueSp);
        value.setTextSize(TypedValue.COMPLEX_UNIT_SP, baseValueSp);
        value.setSingleLine(true);
        value.setIncludeFontPadding(false);
        value.setGravity(Gravity.CENTER);
        value.setTextScaleX(0.96f);

        TextView unit = new TextView(a);
        unit.setText(u);
        unit.setTextColor(cUnit);
        unit.setTextSize(TypedValue.COMPLEX_UNIT_SP, fontSp(ov, CardPrefs.SLOT_UNIT,
                st == null ? 0 : st.valueSp * st.unitRatio, maxUnitSp, maxUnitSp));
        unit.setSingleLine(true);
        unit.setEllipsize(TextUtils.TruncateAt.END);
        unit.setIncludeFontPadding(false);
        unit.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);

        card.addView(name, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 2.8f));
        // 名称和数值之间留一口气：字号提到十几 sp 以后，只隔 3dp 会粘成一串
        LinearLayout.LayoutParams vlp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 4.4f);
        vlp.leftMargin = Math.max(dp(a, 6), Math.round(baseValueSp * sd * 0.5f));
        card.addView(value, vlp);
        LinearLayout.LayoutParams ulp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 2.8f);
        ulp.leftMargin = dp(a, 4);
        card.addView(unit, ulp);

        out[0] = new Sink() {
            @Override
            public void set(Pid pp, String num) {
                boolean ok = !Float.isNaN(parse(num));
                putValue(value, num, ok ? baseValueSp : Math.min(baseValueSp, 11f),
                        ok ? cValue : Theme.dim);
            }
        };
        return card;
    }

    // ---------------- 曲线图 ----------------

    private static View chart(Activity a, String key, Pid p, CardPrefs.Ov ov,
                              int cellW, int cellH, CardStyle st, Sink[] out) {
        final float sd = a.getResources().getDisplayMetrics().scaledDensity;
        int padH = Math.max(dp(a, 4), Math.round(cellW * 0.05f));
        int padV = Math.max(dp(a, 3), Math.round(cellH * 0.045f));
        int innerH = Math.max(dp(a, 20), cellH - padV * 2);
        int innerW = Math.max(dp(a, 24), cellW - padH * 2);

        int cName = color(ov, CardPrefs.SLOT_NAME, Theme.nameColor);
        final int cValue = color(ov, CardPrefs.SLOT_VALUE,
                Theme.valueColor != 0 ? Theme.valueColor : Theme.group(p.group));
        int cUnit = color(ov, CardPrefs.SLOT_UNIT, Theme.unitColor);

        LinearLayout card = shell(a, p, padH, padV);

        LinearLayout head = new LinearLayout(a);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.BOTTOM);

        TextView name = new TextView(a);
        name.setText(shortLabelOf(p));
        name.setTextColor(cName);
        float maxNameSp = Math.max(dp(a, 7), innerH * 0.15f) / sd;
        name.setTextSize(TypedValue.COMPLEX_UNIT_SP, fontSp(ov, CardPrefs.SLOT_NAME,
                st == null ? 0 : st.nameSp, maxNameSp, maxNameSp));
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.END);
        name.setIncludeFontPadding(false);
        head.addView(name, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        final TextView value = new TextView(a);
        value.setText("--");
        value.setTextColor(cValue);
        value.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
        // 字号还要看宽度：只按高度算，19.6 就能把右边的 L/100km 顶出卡外被切掉
        final float maxValueSp = Math.min(innerH * 0.46f / sd,
                innerW * 0.62f / (sd * 0.62f * 4.4f));
        final float baseValueSp = fontSp(ov, CardPrefs.SLOT_VALUE,
                st == null ? 0 : st.valueSp, maxValueSp, maxValueSp);
        value.setTextSize(TypedValue.COMPLEX_UNIT_SP, baseValueSp);
        value.setSingleLine(true);
        value.setIncludeFontPadding(false);
        LinearLayout.LayoutParams vlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        vlp.leftMargin = dp(a, 4);
        head.addView(value, vlp);

        TextView unit = new TextView(a);
        unit.setText(p.unit == null ? "" : p.unit);
        unit.setTextColor(cUnit);
        String chartUnit = p.unit == null ? "" : p.unit;
        float maxUnitSp = Math.max(dp(a, 7), innerH * 0.16f) / sd;
        if (chartUnit.length() > 0) {
            maxUnitSp = Math.min(maxUnitSp,
                    innerW * 0.40f / (sd * 0.55f * chartUnit.length()));
        }
        unit.setTextSize(TypedValue.COMPLEX_UNIT_SP, fontSp(ov, CardPrefs.SLOT_UNIT,
                st == null ? 0 : st.valueSp * 0.44f, maxUnitSp, maxUnitSp));
        unit.setSingleLine(true);
        unit.setIncludeFontPadding(false);
        LinearLayout.LayoutParams ulp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ulp.leftMargin = dp(a, 3);
        head.addView(unit, ulp);

        card.addView(head, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        final ChartView cv = new ChartView(a);
        cv.setColors(artColor(ov, cValue), Theme.stroke, Theme.dim);
        final History h = hist(key);
        cv.setHistory(h);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        clp.topMargin = dp(a, 2);
        card.addView(cv, clp);

        out[0] = new Sink() {
            @Override
            public void set(Pid pp, String num) {
                float v = parse(num);
                if (Float.isNaN(v)) {
                    putValue(value, num, Math.min(baseValueSp, 11f), Theme.dim);
                } else {
                    putValue(value, num, baseValueSp, cValue);
                    h.push(v);
                    cv.invalidate();
                }
            }
        };
        return card;
    }

    /**
     * 折线 + 面积渐变 + 坐标轴。
     *
     * <p>坐标轴分三样：左侧 Y 轴带数值（不然只看得出一条线在动，不知道
     * 大概在什么区间）、底部 X 轴每 10 秒一根刻度（知道这 60 秒怎么走过来的）、
     * 当前值一条水平虚线（一眼对上左边的刻度）。
     */
    static final class ChartView extends View {
        /** 图表窗口：60 秒，和 History 的 180 点对得上。 */
        static final long WINDOW_MS = 60000L;

        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint tp = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path line = new Path();
        private final Path area = new Path();
        private History hist;
        private int accent = 0xFF35E0C8;
        private int grid = 0xFF8A939B;
        private int label = 0xFF8A939B;

        ChartView(Context c) {
            super(c);
        }

        private int dp(float v) {
            return CardPaint.dp(getContext(), v);
        }

        void setColors(int accent, int grid, int label) {
            this.accent = accent;
            this.grid = grid;
            this.label = label;
        }

        void setHistory(History h) {
            hist = h;
        }

        @Override
        protected void onDraw(Canvas c) {
            int w = getWidth();
            int h = getHeight();
            if (w <= 0 || h <= 0) return;

            float lbl = Math.max(dp(7f), Math.min(dp(13f), h * 0.085f));
            tp.setTypeface(Typeface.DEFAULT);
            tp.setTextSize(lbl);
            tp.setColor(withAlpha(label, 0.88f));


            // 值域：空的时候给个占位区间，只画网格不标数，免得写死 0-100 误导人
            boolean hasData = hist != null && hist.count >= 2;
            float lo = 0f, hi = 100f;
            float step = 25f;
            if (hasData) {
                lo = Float.MAX_VALUE;
                hi = -Float.MAX_VALUE;
                for (int i = 0; i < hist.count; i++) {
                    float v = hist.at(i);
                    if (v < lo) lo = v;
                    if (v > hi) hi = v;
                }
                if (hi - lo < 0.0001f) {
                    lo -= 1f;
                    hi += 1f;
                }
                float pad = (hi - lo) * 0.10f;
                float dataLo = lo - pad;
                float dataHi = hi + pad;
                // 4 条横线正好落在整数刻度上：先取 1/2/5×10^n 的步长，
                // 再把下界对齐到步长、上界抬到「下界 + 3 步」，既不写
                // 2667/1333 这种怪数，也不会把曲线顶出框
                step = niceStep((dataHi - dataLo) / 3f);
                lo = (float) Math.floor(dataLo / step) * step;
                while (lo + step * 3 < dataHi) step = niceStep(step * 1.5f);
                hi = lo + step * 3;
            }

            // 左侧留白按实际刻度文字量：不然「86.235K」会被挤出屏幕只留「235K」
            String[] yLabels = new String[4];
            float maxLabelW = 0f;
            for (int i = 0; i < 4; i++) {
                yLabels[i] = hasData ? axisText(lo + step * i, hi - lo) : "";
                maxLabelW = Math.max(maxLabelW, tp.measureText(yLabels[i]));
            }
            // 格子太矮（16 格每行 2 个这种扁条）就没地方写字了：
            // 4 条刻度的数字会叠在卡片名上糊成一团，不如只留网格
            boolean showY = h >= dp(52);
            boolean showX = h >= dp(64);
            float lp = showY ? Math.max(dp(20), maxLabelW + dp(3)) : dp(3);
            lp = Math.min(lp, w * 0.46f);
            float bp = showX ? lbl * 1.5f : dp(2);
            float plotL = lp;
            float plotR = w - dp(4);
            float plotT = dp(2);
            float plotB = h - bp;
            float plotW = Math.max(1f, plotR - plotL);
            float plotH = Math.max(1f, plotB - plotT);
            if (plotW < dp(20) || plotH < dp(10)) return;

            // —— Y 轴：4 条横线 + 左侧数值 ——
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(Math.max(1f, dp(0.8f)));
            for (int i = 0; i <= 3; i++) {
                float y = plotB - plotH * i / 3f;
                p.setColor(withAlpha(grid, i == 0 ? 0.40f : 0.20f));
                c.drawLine(plotL, y, plotR, y, p);
                String t = yLabels[i];
                if (showY && t.length() > 0) {
                    float tw = tp.measureText(t);
                    // 最上面那条原来是 y + 0.36 倍字高，正好被画布裁掉半行
                    float ty = y + lbl * 0.36f;
                    ty = Math.max(plotT + lbl * 0.86f, Math.min(plotB, ty));
                    c.drawText(t, Math.max(dp(1), plotL - dp(3) - tw), ty, tp);
                }
            }
            // 左侧竖轴 + 底部横轴
            p.setColor(withAlpha(grid, 0.45f));
            c.drawLine(plotL, plotT, plotL, plotB, p);
            c.drawLine(plotL, plotB, plotR, plotB, p);

            // —— X 轴：每 10 秒一根竖线，按宽度决定标不标字 ——
            float now = hasData ? hist.timeAt(hist.count - 1) : System.currentTimeMillis();
            for (int sec = 0; sec <= 60; sec += 10) {
                float x = plotL + plotW * sec / 60f;
                p.setColor(withAlpha(grid, 0.13f));
                c.drawLine(x, plotT, x, plotB, p);
                // 竖线每 10 秒一根，字按宽度稀疏：宽了全标，窄了只标首/中/尾，
                // 不然「-50s-40s-30s」会糊成一团挤在图底下
                boolean mark;
                if (!showX) mark = false;
                else if (plotW >= dp(300)) mark = true;
                else if (plotW >= dp(190)) mark = sec % 20 == 0;
                else mark = sec == 0 || sec == 30 || sec == 60;
                if (!mark) continue;
                String t = sec >= 60 ? "现在" : "-" + (60 - sec) + "s";
                float tw = tp.measureText(t);
                float tx = Math.min(plotR - tw, Math.max(plotL, x - tw / 2f));
                c.drawText(t, tx, h - lbl * 0.28f, tp);
            }

            if (!hasData) return;

            // —— 数据点按「时间」排横坐标：采样不均匀也不会挤在一头 ——
            long tEnd = hist.timeAt(hist.count - 1);
            int n = hist.count;
            float lastX = plotL;
            float lastY = plotB;
            line.reset();
            area.reset();
            boolean started = false;
            for (int i = 0; i < n; i++) {
                long dt = tEnd - hist.timeAt(i);
                if (dt > WINDOW_MS) continue;             // 超出 60 秒的丢掉
                float x = plotR - plotW * (float) dt / WINDOW_MS;
                float v = hist.at(i);
                float y = plotB - (v - lo) / (hi - lo) * plotH;
                if (y < plotT) y = plotT;
                if (y > plotB) y = plotB;
                if (!started) {
                    line.moveTo(x, y);
                    area.moveTo(x, plotB);
                    area.lineTo(x, y);
                    started = true;
                } else {
                    line.lineTo(x, y);
                    area.lineTo(x, y);
                }
                lastX = x;
                lastY = y;
            }
            if (!started) return;
            area.lineTo(lastX, plotB);
            area.close();

            int save = c.save();
            c.clipRect(plotL, plotT, plotR, plotB);

            p.setStyle(Paint.Style.FILL);
            p.setColor(withAlpha(accent, 0.16f));
            c.drawPath(area, p);

            // 当前值的水平虚线：对上左边的刻度就知道现在是高还是低
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(Math.max(1f, dp(0.9f)));
            p.setColor(withAlpha(accent, 0.55f));
            if (p.getPathEffect() == null) {
                p.setPathEffect(new android.graphics.DashPathEffect(
                        new float[]{dp(3), dp(2.4f)}, 0));
            }
            c.drawLine(plotL, lastY, plotR, lastY, p);
            p.setPathEffect(null);

            p.setStrokeWidth(Math.max(dp(1.4f), dp(1.6f)));
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeJoin(Paint.Join.ROUND);
            p.setColor(accent);
            c.drawPath(line, p);

            p.setStyle(Paint.Style.FILL);
            c.drawCircle(lastX, lastY, Math.max(dp(1.5f), dp(2.2f)), p);
            c.restoreToCount(save);
        }
    }

    // ---------------- 工具 ----------------

    /** 卡片本体：底色 + 圆角 + 分组描边，六种样式共用。 */
    private static LinearLayout shell(Activity a, Pid p, int padH, int padV) {
        LinearLayout card = new LinearLayout(a);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setGravity(Gravity.CENTER);
        GradientDrawable g = new GradientDrawable();
        g.setColor(Theme.mainCard);
        g.setCornerRadius(dp(a, 10));
        g.setStroke(dp(a, 1), Theme.groupStroke(p.group));
        card.setBackground(g);
        card.setPadding(padH, padV, padH, padV);
        return card;
    }

    /** 把数值写到 TextView 上；位数多了就把字号收一收，等价于自动缩排。 */
    private static void putValue(TextView tv, String num, float baseSp, int color) {
        String t = num == null ? "--" : num;
        tv.setText(t);
        tv.setTextColor(color);
        // 「一致」= 所有数据显示一样大，超长交给省略号，绝不按位数缩。
        if (uniformNow) {
            tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, baseSp);
            tv.setSingleLine(true);
            tv.setEllipsize(TextUtils.TruncateAt.END);
        } else {
            tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, fitSp(baseSp, t.length()));
        }
    }

    /** 1~3 位原大，4/5/6/7+ 位依次收到 86%/72%/60%/50%。 */
    private static float fitSp(float baseSp, int len) {
        if (len <= 3) return baseSp;
        if (len == 4) return baseSp * 0.86f;
        if (len == 5) return baseSp * 0.72f;
        if (len == 6) return baseSp * 0.60f;
        return baseSp * 0.50f;
    }

    private static TextView oneLine(Activity a, String text, int color, float px, int maxW,
                                    boolean bold) {
        TextView tv = new TextView(a);
        tv.setText(text);
        tv.setTextColor(color);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp(a, px));
        tv.setSingleLine(true);
        tv.setEllipsize(TextUtils.TruncateAt.END);
        tv.setIncludeFontPadding(false);
        tv.setGravity(Gravity.CENTER);
        if (bold) tv.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
        tv.setMaxWidth(maxW);
        return tv;
    }

    private static String labelOf(Pid p) {
        if (p == null) return "";
        return p.label == null ? "" : p.label;
    }

    /** 短名：「发动机转速」→「转速」，一行模式里用。 */
    private static String shortLabelOf(Pid p) {
        if (p == null) return "";
        if (p.shortName != null && p.shortName.length() > 0) return p.shortName;
        return labelOf(p);
    }

    /** 短名：「发动机转速」→「转速」，一行模式里用。 */

    /** 仪表的量程：优先用 PID 自己定义的范围，没定义就按常见值兜。 */
    static float[] rangeOf(Pid p) {
        float lo = p == null ? 0f : p.min;
        float hi = p == null ? 100f : p.max;
        if (!(hi > lo)) {
            if (p != null && p.key != null && p.key.startsWith("010C")) {
                lo = 0f;
                hi = 8000f;
            } else if (p != null && p.key != null && p.key.startsWith("010D")) {
                lo = 0f;
                hi = 220f;
            } else {
                lo = 0f;
                hi = 100f;
            }
        }
        return new float[]{lo, hi};
    }

    /** 刻度步长取 1 / 2 / 5 × 10^n，读起来才顺。 */
    private static float niceStep(float raw) {
        if (!(raw > 0) || Float.isInfinite(raw)) return 1f;
        float exp = (float) Math.floor(Math.log10(raw));
        float base = (float) Math.pow(10, exp);
        float f = raw / base;
        if (f <= 1f) return base;
        if (f <= 2f) return 2f * base;
        if (f <= 5f) return 5f * base;
        return 10f * base;
    }

    /**
     * 坐标轴刻度文字：跨度大就取整，跨度小就保留小数；
     * 上万用 K / 上百万用 M，但小数位够多，86.24K 和 86.27K 能分开。
     */
    private static String axisText(float v, float span) {
        float a = Math.abs(v);
        String suffix = "";
        float x = v;
        // 只有在「跨度也够大」时才缩写成 K/M：里程 86235 面前后只差 1，
        // 缩成 86.235K 四个刻度全长一样，读不出区间，不如直接写整数
        if (a >= 1000000f && span >= a * 0.005f) {
            x = v / 1000000f;
            suffix = "M";
        } else if (a >= 10000f && span >= a * 0.005f) {
            x = v / 1000f;
            suffix = "K";
        }
        int dec;
        if (suffix.length() > 0) {
            dec = Math.abs(x) < 100f ? 2 : 1;
        } else if (span < 0.1f) {
            dec = 3;
        } else if (span < 1f) {
            dec = 2;
        } else if (span < 10f) {
            dec = 1;
        } else {
            dec = 0;
        }
        String t = String.format(java.util.Locale.US, "%." + dec + "f", x);
        if (t.indexOf('.') >= 0) {
            while (t.endsWith("0")) t = t.substring(0, t.length() - 1);
            if (t.endsWith(".")) t = t.substring(0, t.length() - 1);
        }
        return t + suffix;
    }

    private static String tickText(float v) {
        float a = Math.abs(v);
        if (a >= 1000000f) return trim1(v / 1000000f) + "M";
        if (a >= 100000f) return Math.round(v / 1000f) + "K";
        if (a >= 10000f) return trim1(v / 1000f) + "K";
        if (a >= 1000f) return String.valueOf(Math.round(v));
        if (a >= 10f) return String.valueOf(Math.round(v));
        return String.format(java.util.Locale.US, "%.0f", v);
    }

    /** 1.2 / 12 / 120 这种，去掉多余的 .0。 */
    private static String trim1(float v) {
        String t = String.format(java.util.Locale.US, "%.1f", v);
        if (t.endsWith(".0")) t = t.substring(0, t.length() - 2);
        return t;
    }

    /** 从格式化好的字符串里抠出数字：带千分位逗号、带单位、带中文都试一遍。 */
    static float parse(String s) {
        if (s == null) return Float.NaN;
        StringBuilder sb = new StringBuilder();
        boolean dot = false;
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (ch >= '0' && ch <= '9') {
                sb.append(ch);
            } else if (ch == '-' && sb.length() == 0) {
                sb.append(ch);
            } else if (ch == '.' && !dot) {
                dot = true;
                sb.append(ch);
            } else if (ch == ',' ) {
                // 千分位，忽略
            } else if (sb.length() > 0) {
                break;
            }
        }
        if (sb.length() == 0) return Float.NaN;
        try {
            return Float.parseFloat(sb.toString());
        } catch (Exception e) {
            return Float.NaN;
        }
    }

    private static int color(CardPrefs.Ov ov, int slot, int def) {
        return ov != null && ov.color[slot] != 0 ? ov.color[slot] : def;
    }

    private static int withAlpha(int c, float a) {
        int alpha = Math.round(((c >>> 24) & 0xFF) * a);
        return (alpha << 24) | (c & 0x00FFFFFF);
    }

    static int dp(Context c, float v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density);
    }

    /** px → sp。 */
    static float sp(Activity a, float px) {
        return Math.max(1f, px / a.getResources().getDisplayMetrics().scaledDensity);
    }
}
