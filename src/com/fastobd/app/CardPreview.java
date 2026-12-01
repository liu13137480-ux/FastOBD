package com.fastobd.app;

import android.app.Activity;
import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TextView;

/**
 * 样式预览缩略卡：按真实格子的宽高比缩小，交给 {@link CardPaint} 真渲染。
 *
 * <p>不是画个示意图，是真的跑一遍画卡片的代码——所以字号、游标位置、曲线
 * 网格都跟桌面上一致；用户在「字体大小」里调了字号，预览立刻跟着变。
 */
public final class CardPreview {

    private CardPreview() {
    }

    /** 预览里用的示例参数：转速表这种有意义的比随便挑一个强。 */
    private static Pid samplePid() {
        Pid p = PidTable.byKey("010C");
        if (p != null) return p;
        return PidTable.byKey("010D");
    }

    /**
     * 造一张缩略卡。
     *
     * @param style   CardPrefs 里的样式号（含 STYLE_AUTO）
     * @param widthPx 想要多宽；高度按真实格子比例算，极端比例会被夹住
     * @return 固定尺寸的卡片视图（外层包了容器，保证不被布局撑变形）
     */
    public static View thumb(Activity a, int style, int widthPx, int maxHeightPx) {
        return thumb(a, samplePid(), style, null, widthPx, maxHeightPx);
    }

    public static View thumb(Activity a, Pid p, int style, CardPrefs.Ov ov,
                             int widthPx, int maxHeightPx) {
        if (a == null) return new View(a);
        if (p == null) p = samplePid();
        int w = Math.max(dp(a, 40), widthPx);
        float ratio = cellRatio(a);
        int h = Math.round(w / ratio);
        // 宽高比夹一下：真实格子偶尔是 960x60 这种细条，照搬会什么都看不见
        h = Math.max(Math.round(w * 0.52f), Math.min(Math.round(w * 1.5f), h));
        if (maxHeightPx > 0) h = Math.min(h, maxHeightPx);
        return thumb(a, p, style, ov, w, h, true);
    }

    /**
     * 指定确切宽高造一张（设置页的字体预览、颜色字号面板用这个，尺寸自己控）。
     *
     * @param style CardPrefs 样式号；预览曲线图时会给它单独一份「示例历史」，
     *              不去动真实参数的历史，免得预览把真数据搅乱
     */
    public static View thumb(Activity a, Pid p, int style, CardPrefs.Ov ov,
                             int w, int h, boolean withSample) {
        return thumb(a, p, style, ov, w, h, withSample ? sampleValue(p) : null);
    }

    /** 同上，但直接指定卡里显示的数字（设置页「常规/长数值/长单位」三张靠它）。 */
    public static View thumb(Activity a, Pid p, int style, CardPrefs.Ov ov,
                             int w, int h, String shownValue) {
        FrameLayout box = new FrameLayout(a);
        if (p == null) p = samplePid();
        String key = p.key;
        if (style == CardPrefs.STYLE_CHART) {
            key = "preview:" + p.key;
            seed(p, key);
        }
        CardPaint.Sink[] sink = new CardPaint.Sink[1];
        View card = CardPaint.build(a, key, p, style, ov, w, h, sink);
        if (card == null) {
            TextView tv = new TextView(a);
            tv.setText("这个样式画不出来");
            tv.setTextColor(Theme.dim);
            tv.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 10f);
            tv.setGravity(Gravity.CENTER);
            card = tv;
        }
        if (shownValue != null && sink[0] != null) sink[0].set(p, shownValue);
        box.addView(card, new FrameLayout.LayoutParams(w, h));
        return box;
    }

    /**
     * 「字体大小」三张实时预览专用：先按主界面真实格子像素画一遍，再整张等比缩小。
     *
     * <p>以前是拿一个写死的 200×125dp 小格子重画，字号被这个小格子的几何再压一次，
     * 用户拖滑块时看到的和桌面上完全是两套。这里直接复用桌面那次的格子尺寸
     * （{@link #cellSize}），画完再缩到想要的预览宽度——比例、字号、省略号
     * 都跟主界面同源，拖滑块就是实时预览。
     */
    public static View thumbScaled(Activity a, Pid p, int style, CardPrefs.Ov ov,
                                   int targetW, String shownValue) {
        if (a == null) return new View(a);
        if (p == null) p = samplePid();
        String key = p.key;
        if (style == CardPrefs.STYLE_CHART) {
            key = "preview:" + p.key;
            seed(p, key);
        }
        int[] cs = cellSize(a);
        int cw = cs[0] > 0 ? cs[0] : Math.max(dp(a, 160), targetW);
        int ch = cs[1] > 0 ? cs[1] : dp(a, 90);
        // 真实格子比预览框还窄时就跟着变窄，别在右边留一块空白；
        // 反过来（14 格每行 2 个那种扁条）才等比缩小。
        int w = Math.min(targetW, cw);
        float scale = (float) w / cw;
        int ph = Math.max(dp(a, 22), Math.round(ch * scale));

        FrameLayout box = new FrameLayout(a);
        box.setClipChildren(true);
        CardPaint.Sink[] sink = new CardPaint.Sink[1];
        View card = CardPaint.build(a, key, p, style, ov, cw, ch, sink);
        if (card == null) {
            TextView tv = new TextView(a);
            tv.setText("这个样式画不出来");
            tv.setTextColor(Theme.dim);
            tv.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 10f);
            tv.setGravity(Gravity.CENTER);
            card = tv;
        }
        if (shownValue != null && sink[0] != null) sink[0].set(p, shownValue);
        card.setPivotX(0f);
        card.setPivotY(0f);
        card.setScaleX(scale);
        card.setScaleY(scale);
        box.addView(card, new FrameLayout.LayoutParams(cw, ch));
        box.setLayoutParams(new FrameLayout.LayoutParams(w, ph));
        return box;
    }

    /** 给曲线预览攒一条假曲线（60 秒里上下起伏），一眼能看出这是折线图。 */
    private static void seed(Pid p, String key) {
        CardPaint.History h = CardPaint.hist(key);
        if (h.count >= 20) return;
        h.count = 0;
        float[] r = CardPaint.rangeOf(p);
        long now = System.currentTimeMillis();
        int n = 40;
        for (int i = 0; i < n; i++) {
            float f = (float) i / (n - 1);
            // 先降后升再回中，像真的在跑
            double wave = Math.sin(f * Math.PI * 2.2) * 0.28 + Math.sin(f * 7.0) * 0.06;
            float val = r[0] + (r[1] - r[0]) * (float) (0.5 + wave);
            h.pushAt(val, now - (long) (60000L * (1 - f)));
        }
    }

    /** 造一个像样的示例值：取量程 42% 处，绝大多数参数看着都自然。 */
    public static String sampleValue(Pid p) {
        if (p == null) return "--";
        float[] r = CardPaint.rangeOf(p);
        float v = r[0] + (r[1] - r[0]) * 0.42f;
        if (p.unit != null && (p.unit.contains("km") || p.unit.contains("L/100km"))) {
            return String.format(java.util.Locale.US, "%.0f", v);
        }
        if (v >= 100f) return String.format(java.util.Locale.US, "%.0f", v);
        return String.format(java.util.Locale.US, "%.1f", v);
    }

    /**
     * 这个样式在这格子里，某个槽位最多能放到多少 sp（几何上限）。
     *
     * <p>做法是「探一次」：把该槽位的字号设成一个不可能的大值，让
     * {@link CardPaint#build} 照常画一遍，被几何压回来的那个值就是上限。
     * 好处是不用把六种画法的上限公式再抄一遍——画法以后怎么改，
     * 这里都不用跟着改。
     *
     * @return 上限 sp；0 = 这个样式对该槽位没有上限概念（调用方自己兜底）
     */
    public static float capSp(Activity a, Pid p, int style, CardPrefs.Ov ov,
                              int slot, int cellW, int cellH) {
        if (a == null || p == null || ov == null) return 0f;
        if (slot < 0 || slot > CardPrefs.SLOT_UNIT) return 0f;
        for (int i = 0; i < CardPaint.LAST_CAP.length; i++) CardPaint.LAST_CAP[i] = 0f;
        CardPrefs.Ov probe = ov.copy();
        probe.size[slot] = 400;
        CardPaint.Sink[] sink = new CardPaint.Sink[1];
        CardPaint.build(a, "cap:" + p.key, p, style, probe,
                Math.max(1, cellW), Math.max(1, cellH), sink);
        return CardPaint.LAST_CAP[slot];
    }

    /**
     * 这张卡在真实格子里「实际用上」的尺寸：{图标 dp, 名称 sp, 数值 sp, 单位 sp}。
     *
     * <p>颜色字号面板一打开就靠它把数字写在按钮上——以前只有手设过的槽位才有数字，
     * 自适应时按钮是空的，得先动一下滑块才显示，用户根本不知道现在多大。
     */
    public static int[] effectiveSizes(Activity a, Pid p, int style, CardPrefs.Ov ov) {
        int[] out = new int[4];
        if (a == null || p == null) return out;
        int[] cs = cellSize(a);
        int w = cs[0] > 0 ? cs[0] : dp(a, 160);
        int h = cs[1] > 0 ? cs[1] : dp(a, 90);
        CardPrefs.Ov probe = ov == null ? new CardPrefs.Ov() : ov.copy();
        CardPaint.Sink[] sink = new CardPaint.Sink[1];
        CardPaint.build(a, "size:" + p.key, p, style, probe, w, h, sink);
        for (int i = 0; i < out.length; i++) out[i] = Math.round(CardPaint.LAST_USED[i]);
        out[CardPrefs.SLOT_ICON] = CardPaint.LAST_ICON_DP;
        // 手动设过的值就是用户要的字号，不再让按钮显示被格子几何压回来的数：
        // 8~150 全开放，超长由卡片省略/裁切，按钮上写多少就是实际设了多少。
        // 单卡没覆盖时取全局手动字号；两个都是 0 才用自适应实测量。
        int[] global = {Prefs.sizeIconDp(a), Prefs.sizeNameSp(a),
                Prefs.sizeValueSp(a), Prefs.sizeUnitSp(a)};
        for (int i = 0; i < out.length; i++) {
            int manual = ov != null && ov.size[i] > 0 ? ov.size[i] : global[i];
            if (manual > 0) out[i] = manual;
        }
        return out;
    }

    /** 主界面当前格子的宽高比；没量到过就按 4:3 算。 */
    public static float cellRatio(Context c) {
        int gw = Prefs.gridLastW(c);
        int gh = Prefs.gridLastH(c);
        int n = Prefs.gridCount(c);
        if (n <= 0) n = 8;
        int cols = Prefs.gridCols(c);
        if (cols <= 0) {
            boolean land = c.getResources().getConfiguration().orientation
                    == android.content.res.Configuration.ORIENTATION_LANDSCAPE;
            cols = autoCols(n, land);
        }
        cols = Math.max(1, Math.min(cols, n));
        int rows = Math.max(1, (n + cols - 1) / cols);
        if (gw <= 0 || gh <= 0) return 4f / 3f;
        float cw = (float) gw / cols;
        float ch = (float) gh / rows;
        if (cw <= 0 || ch <= 0) return 4f / 3f;
        float r = cw / ch;
        return Math.max(0.45f, Math.min(3.2f, r));
    }

    /**
     * 主界面一格的实际像素宽高（{宽, 高}）。
     *
     * <p>注意 Prefs.gridLastW/H 存的是**整个网格区域**的尺寸，不是一格的；
     * 直接拿去算字号上限会大出好几倍，滑块就白调了。这里按行列数除掉，
     * 再各扣掉一点格间距。
     */
    public static int[] cellSize(Context c) {
        int gw = Prefs.gridLastW(c);
        int gh = Prefs.gridLastH(c);
        // 旋转后主界面在后台不会重新量网格，记住的还是旧方向的宽高。
        // 用「记住时的屏幕宽高 → 现在的屏幕宽高」换算一次：同方向按边缩放，
        // 换方向则连宽高一起交换。这样设置页转屏后立刻按新方向重画，
        // 不用等回到主界面再量一遍。
        int sw = Prefs.gridLastScreenW(c);
        int sh = Prefs.gridLastScreenH(c);
        android.util.DisplayMetrics dm = c.getResources().getDisplayMetrics();
        if (gw > 0 && gh > 0 && sw > 0 && sh > 0) {
            boolean landNow = c.getResources().getConfiguration().orientation
                    == android.content.res.Configuration.ORIENTATION_LANDSCAPE;
            boolean landThen = sw > sh;
            if (landNow == landThen) {
                gw = Math.round(gw * (float) dm.widthPixels / sw);
                gh = Math.round(gh * (float) dm.heightPixels / sh);
            } else {
                int nw = Math.round(gh * (float) dm.widthPixels / sh);
                gh = Math.round(gw * (float) dm.heightPixels / sw);
                gw = nw;
            }
        }
        // 底部工具栏开关在设置页就能改，主界面此时在后台不会重新量网格。
        // 按记录时的开关状态换算可视高度：关掉工具栏 → 格子变高；打开 → 变矮。
        // 等主界面回到前台真正量完，会通过 Prefs 的监听再刷一次精确值。
        boolean barThen = Prefs.gridLastBar(c);
        boolean barNow = Prefs.showBar(c);
        if (gh > 0 && barThen != barNow) {
            boolean land = c.getResources().getConfiguration().orientation
                    == android.content.res.Configuration.ORIENTATION_LANDSCAPE;
            float barRatio = land ? 0.17f : 0.20f;
            if (barThen) gh = Math.round(gh / (1f - barRatio));
            else gh = Math.round(gh * (1f - barRatio));
        }
        int n = Prefs.gridCount(c);
        if (n <= 0) n = 8;
        int cols = Prefs.gridCols(c);
        if (cols <= 0) {
            boolean land = c.getResources().getConfiguration().orientation
                    == android.content.res.Configuration.ORIENTATION_LANDSCAPE;
            cols = autoCols(n, land);
        }
        cols = Math.max(1, Math.min(cols, n));
        int rows = Math.max(1, (n + cols - 1) / cols);
        if (gw <= 0 || gh <= 0) return new int[]{0, 0};
        int gap = Math.round(6 * c.getResources().getDisplayMetrics().density);
        return new int[]{Math.max(1, gw / cols - gap), Math.max(1, gh / rows - gap)};
    }

    /**
     * 主界面一格的真实宽高比（不做夹取）。量不到时返回 0。
     *
     * <p>字号面板拿它画预览：格数是 16、每行 2 个时，一格就是 2.8:1 的扁条，
     * 预览再夹成 1.6:1 的话「面板里看着挺大、桌面上被压扁」，等于又回到
     * 「设置页和桌面两套东西」。
     */
    public static float cellRatioRaw(Context c) {
        int[] cs = cellSize(c);
        if (cs[0] <= 0 || cs[1] <= 0) return 0f;
        return (float) cs[0] / cs[1];
    }

    /** 预览格的整格宽度（卡片 + 左右内边）。 */
    public static int cellW(Context c, int w) {
        return w + dp(c, 10);
    }

    /** 预览格的整格高度（卡片 + 标题行）。 */
    public static int cellH(Context c, int h) {
        return h + dp(c, 30);
    }

    /** 给定宽度，按（夹过的）格子比例算出合适的高度。 */
    public static int heightFor(Context c, int w) {
        float r = Math.max(0.72f, Math.min(1.6f, cellRatio(c)));
        return Math.round(w / r);
    }

    private static int autoCols(int n, boolean land) {
        if (n <= 4) return land ? 2 : 1;
        if (n <= 9) return land ? 3 : 2;
        if (n <= 16) return land ? 4 : 2;
        return land ? 4 : 3;
    }

    /**
     * 一格预览：上面是卡片（确切宽高），下面一行说明小字。选中时描主题色边框。
     */
    public static View cell(Activity a, String caption, int style, int w, int h,
                            boolean selected) {
        FrameLayout cell = new FrameLayout(a);
        View card = thumb(a, samplePid(), style, null, w, h, true);
        FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams(w, h);
        clp.leftMargin = dp(a, 5);
        clp.topMargin = dp(a, 5);
        cell.addView(card, clp);

        TextView tv = new TextView(a);
        tv.setText(caption);
        tv.setTextColor(selected ? Theme.accent : Theme.dim);
        tv.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 10f);
        tv.setGravity(Gravity.CENTER);
        tv.setSingleLine(true);
        tv.setIncludeFontPadding(false);
        FrameLayout.LayoutParams tlp = new FrameLayout.LayoutParams(
                w, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.leftMargin = dp(a, 5);
        tlp.topMargin = dp(a, 5) + h + dp(a, 4);
        cell.addView(tv, tlp);

        GradientDrawable bg = new GradientDrawable();
        bg.setColor(selected ? 0x1A35E0C8 : 0x00000000);
        bg.setCornerRadius(dp(a, 10));
        bg.setStroke(dp(a, selected ? 2 : 1), selected ? Theme.accent : Theme.stroke);
        cell.setBackground(bg);
        cell.setLayoutParams(new ViewGroup.LayoutParams(cellW(a, w), cellH(a, h)));
        return cell;
    }

    static int dp(Context c, float v) {
        return CardPaint.dp(c, v);
    }
}
