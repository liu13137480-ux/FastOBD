package com.fastobd.app;

import android.app.Activity;
import android.content.Context;
import android.app.Dialog;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;

/**
 * 双击卡片弹出的三个面板：
 * <ol>
 *   <li>{@link #categorySheet} —— 上面「外观」一组、下面「换数据」一组，两种颜色分开</li>
 *   <li>{@link #styleSheet} —— 六种画法各自一张真画的缩略图，点哪张用哪张</li>
 *   <li>{@link #lookSheet} —— 一张实时预览 + 八个按钮 + 一根滑块，边调边看</li>
 * </ol>
 *
 * <p>都没用系统 AlertDialog：深色主题下那个整片发黑，圆角和描边也跟主界面
 * 对不上。这里全部按 {@link Theme} 现搭。
 */
public final class CardSheets {

    public interface StylePick {
        void onPick(int style);
    }

    public interface LookSave {
        void onSave(CardPrefs.Ov ov);
    }

    /** 分类项：标题 + 副标题。 */
    public static final class Cat {
        public final String name;
        public final String sub;

        public Cat(String name, String sub) {
            this.name = name;
            this.sub = sub;
        }
    }

    private CardSheets() {
    }

    // ---------------- 一、换数据的大菜单 ----------------

    /**
     * @param styleText  「样式」那行右边的当前值，如「曲线图 · 跟随全局」
     * @param lookText   「颜色与字号」那行右边的当前值
     * @param cats       换数据的分类
     */
    public static void categorySheet(final Activity a, String title,
                                     String styleText, String lookText,
                                     final Cat[] cats,
                                     final Runnable onStyle, final Runnable onLook,
                                     final UiDialog.Pick onCat) {
        if (a == null || a.isFinishing()) return;
        final Dialog dlg = new Dialog(a);
        LinearLayout card = card(a);
        card.addView(head(a, title, "上面这一组只改这张卡长什么样，下面这一组换它显示什么数据。"));

        // —— 外观（主题色框）——
        View lookWrap = group(a, "外观", Theme.accent);
        LinearLayout look = body(lookWrap);
        look.addView(actionRow(a, "样式", styleText, Theme.accent, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dlg.dismiss();
                if (onStyle != null) onStyle.run();
            }
        }));
        look.addView(divider(a));
        look.addView(actionRow(a, "颜色与字号", lookText, Theme.accent, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dlg.dismiss();
                if (onLook != null) onLook.run();
            }
        }));
        card.addView(lookWrap);

        // —— 换数据（琥珀色框）——
        View dataWrap = group(a, "换数据", Theme.amber);
        LinearLayout data = body(dataWrap);
        boolean first = true;
        for (int i = 0; i < cats.length; i++) {
            final int idx = i;
            if (!first) data.addView(divider(a));
            first = false;
            data.addView(actionRow(a, cats[i].name, cats[i].sub, Theme.text,
                    new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            dlg.dismiss();
                            if (onCat != null) onCat.onPick(idx);
                        }
                    }));
        }
        card.addView(dataWrap);

        LinearLayout bar = new LinearLayout(a);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.END);
        bar.addView(pill(a, "取消", false, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dlg.dismiss();
            }
        }));
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bp.topMargin = dp(a, 12);
        card.addView(bar, bp);

        show(a, dlg, card, 0.56f);
    }

    // ---------------- 二、六种画法（真预览） ----------------

    public static void styleSheet(final Activity a, final String key, int curStyle,
                                  final StylePick cb, final Runnable onBack) {
        if (a == null || a.isFinishing()) return;
        final Dialog dlg = new Dialog(a);
        LinearLayout card = card(a);
        int global = CardPrefs.globalStyle(a);
        card.addView(head(a, "这张卡片怎么画",
                "缩略图是按当前格子比例真画出来的，点哪张就用哪张。"));

        FlowLayout grid = new FlowLayout(a);
        grid.setGap(dp(a, 10), dp(a, 10));
        int w = dp(a, a.getResources().getConfiguration().screenWidthDp >= 700
                ? 152 : 118);
        int h = CardPreview.heightFor(a, w);

        // 第一格「跟随全局」：用全局那套画，只是打个标记
        grid.addView(styleCell(a, "跟随全局 · " + CardPrefs.STYLE_NAMES[global],
                global, w, h, curStyle < 0, new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        dlg.dismiss();
                        if (cb != null) cb.onPick(-1);
                    }
                }));
        for (int i = 0; i < CardPrefs.STYLE_COUNT; i++) {
            final int style = i;
            grid.addView(styleCell(a, CardPrefs.STYLE_NAMES[i], i, w, h, curStyle == i,
                    new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            dlg.dismiss();
                            if (cb != null) cb.onPick(style);
                        }
                    }));
        }
        LinearLayout.LayoutParams gp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        gp.topMargin = dp(a, 10);
        card.addView(grid, gp);

        TextView note = new TextView(a);
        note.setText("「" + CardPrefs.STYLE_NAMES[curStyle < 0 ? global : curStyle] + "」："
                + CardPrefs.STYLE_DESC[curStyle < 0 ? global : curStyle]);
        note.setTextColor(Theme.accent);
        note.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        LinearLayout.LayoutParams np = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        np.topMargin = dp(a, 8);
        card.addView(note, np);

        // 「上一步」靠左、「取消」靠右：两个挤在右边时边距没留开，
        // 看上去像叠在一起（以前 rightMargin 加在最后一个上，两颗粒子直接贴着）
        LinearLayout bar = new LinearLayout(a);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        if (onBack != null) {
            bar.addView(pill(a, "上一步", false, new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    dlg.dismiss();
                    onBack.run();
                }
            }));
        }
        bar.addView(new View(a), new LinearLayout.LayoutParams(0, 1, 1f));
        bar.addView(pill(a, "取消", false, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dlg.dismiss();
            }
        }));
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bp.topMargin = dp(a, 10);
        card.addView(bar, bp);

        show(a, dlg, card, 0.78f);
    }

    private static View styleCell(Activity a, String caption, int style, int w, int h,
                                  boolean selected, View.OnClickListener click) {
        View cell = CardPreview.cell(a, caption, style, w, h, selected);
        cell.setClickable(true);
        cell.setOnClickListener(click);
        return cell;
    }

    // ---------------- 三、颜色与字号 ----------------

    private static final String[] SLOT_TITLE = {"图标", "名称", "数值", "单位"};
    /** 颜色按钮上的字：第一个同时管图标和圆盘 / 尺子 / 曲线。 */
    private static final String[] COLOR_TITLE = {"图标/图表", "名称", "数值", "单位"};
    // 四个槽位统一 8~150sp：不再按「这一格放得下多少」截上限，
    // 用户设多少就写多少，超长由卡片自己省略/裁切，预览和主界面同一套字号。
    private static final int[] SIZE_MIN = {8, 8, 8, 8};
    private static final int[] SIZE_MAX = {150, 150, 150, 150};

    /**
     * 一张实时预览 + 四个颜色按钮 + 一行色块 + 四个大小按钮 + 一根滑块。
     *
     * <p>改颜色不再弹第二个窗：点某个颜色按钮选中它，下面那行色块直接就是它的调色板，
     * 点一下就换，预览立刻跟着变。四个大小按钮上直接写着这张卡现在实际用的字号，
     * 一进来就看得到（以前只有动过滑块才显示）。
     */
    public static void lookSheet(final Activity a, final Pid p, final String key,
                                 CardPrefs.Ov src, int style, final LookSave save,
                                 final Runnable onBack) {
        if (a == null || a.isFinishing()) return;
        final CardPrefs.Ov ov = src == null ? new CardPrefs.Ov() : src.copy();
        final Dialog dlg = new Dialog(a);
        LinearLayout card = card(a);
        card.addView(head(a, "颜色与字号", "上面这张就是这张卡现在的样子，改哪儿看哪儿。"));

        // 预览
        final LinearLayout previewBox = new LinearLayout(a);
        previewBox.setGravity(Gravity.CENTER_HORIZONTAL);
        LinearLayout.LayoutParams pvp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        pvp.topMargin = dp(a, 2);
        card.addView(previewBox, pvp);

        final int pw = dp(a, a.getResources().getConfiguration().screenWidthDp >= 700
                ? 190 : 150);
        // 比例照着主界面真实格子来，不夹成「好看的」比例：扁格子就画成扁的，
        // 这样面板里调出来的大小就是桌面上的大小
        float rawRatio = CardPreview.cellRatioRaw(a);
        if (rawRatio <= 0) rawRatio = 1.2f;
        rawRatio = Math.max(0.34f, Math.min(2.4f, rawRatio));
        final int ph = Math.round(pw / rawRatio);
        final int finalStyle = style;

        // 这张卡现在实际用多大（一进来就写在按钮上）
        final int[] shown = CardPreview.effectiveSizes(a, p, finalStyle, ov);

        final TextView[] colorBtns = new TextView[4];
        final LinearLayout[] sizeBtns = new LinearLayout[4];
        final TextView[] sizeVals = new TextView[4];

        final int[] colorSlot = {CardPrefs.SLOT_VALUE};   // 色块这一行正在改哪个槽位
        final int[] slot = {-1};                          // 正在调大小的槽位
        final boolean[] done = {false};                   // 「完成」已经存过，别再被 dismiss 存第二遍

        final FlowLayout swatches = new FlowLayout(a);
        swatches.setGap(dp(a, 7), dp(a, 7));

        final TextView swHint = new TextView(a);
        swHint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
        swHint.setTextColor(Theme.dim);

        LinearLayout.LayoutParams shp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        shp.topMargin = dp(a, 9);

        final TextView barLabel = new TextView(a);
        barLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        barLabel.setTextColor(Theme.dim);

        final SeekBar bar = new SeekBar(a);
        bar.setMax(1);
        bar.setEnabled(false);
        // 没选槽位时也要看得见这根条：alpha 压太低整条就没了，
        // 用户只会看到左边一个孤零零的圆点，不知道那是滑动条
        bar.setAlpha(0.8f);

        // 色块点击后要整块重画，但 repaint 还没构造完，先留个壳子回指自己
        final Runnable[] self = new Runnable[1];
        final Runnable repaint = new Runnable() {
            @Override
            public void run() {
                previewBox.removeAllViews();
                previewBox.addView(CardPreview.thumb(a, p, finalStyle, ov, pw, ph,
                        CardPreview.sampleValue(p)));
                for (int i = 0; i < 4; i++) {
                    paintColorBtn(colorBtns[i], i, ov, colorSlot[0] == i);
                    paintSizeBtn(sizeBtns[i], sizeVals[i], i, shown[i], slot[0] == i);
                }
                swHint.setText("点色块改「" + COLOR_TITLE[colorSlot[0]] + "」的颜色");
                fillSwatches(a, swatches, ov, colorSlot[0], self[0] == null ? this : self[0]);
                if (slot[0] < 0) {
                    barLabel.setText("点上面「大小」按钮，再用这根滑块调");
                } else {
                    barLabel.setText("拖动调「" + SLOT_TITLE[slot[0]] + "」大小："
                            + valueLabel(slot[0], shown[slot[0]])
                            + "　·　范围 8–150");
                }
            }
        };

        // —— 四个颜色按钮 ——
        LinearLayout row1 = new LinearLayout(a);
        row1.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < 4; i++) {
            final int idx = i;
            TextView cb = new TextView(a);
            cb.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
            cb.setGravity(Gravity.CENTER);
            cb.setSingleLine(true);
            cb.setIncludeFontPadding(false);
            cb.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    colorSlot[0] = idx;
                    repaint.run();
                }
            });
            colorBtns[i] = cb;
            row1.addView(cb, weightLp(a, 4, 38));
        }
        LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rp.topMargin = dp(a, 6);
        card.addView(row1, rp);

        // —— 色块一行（改的是上面选中的那个槽位）——
        card.addView(swHint, shp);
        LinearLayout swRow = new LinearLayout(a);
        swRow.setOrientation(LinearLayout.HORIZONTAL);
        swRow.setGravity(Gravity.CENTER_VERTICAL);
        swRow.addView(swatches, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        swRow.addView(mini(a, "跟随主题", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                ov.color[colorSlot[0]] = 0;
                repaint.run();
            }
        }), miniLp(a));
        swRow.addView(mini(a, "自定义", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                int now = ov.color[colorSlot[0]];
                UiDialog.colorPick(a, COLOR_TITLE[colorSlot[0]] + "颜色",
                        now == 0 ? Theme.accent : now, true, new UiDialog.ColorPick() {
                            @Override
                            public void onPick(int argb) {
                                ov.color[colorSlot[0]] = argb;
                                repaint.run();
                            }
                        });
            }
        }), miniLp(a));
        LinearLayout.LayoutParams swlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        swlp.topMargin = dp(a, 5);
        card.addView(swRow, swlp);

        // —— 四个大小按钮（带实际数值）——
        LinearLayout row2 = new LinearLayout(a);
        row2.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < 4; i++) {
            final int idx = i;
            LinearLayout box = new LinearLayout(a);
            box.setOrientation(LinearLayout.VERTICAL);
            box.setGravity(Gravity.CENTER);
            TextView t1 = new TextView(a);
            t1.setText(SLOT_TITLE[i]);
            t1.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f);
            t1.setIncludeFontPadding(false);
            t1.setGravity(Gravity.CENTER);
            TextView t2 = new TextView(a);
            t2.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
            t2.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
            t2.setIncludeFontPadding(false);
            t2.setGravity(Gravity.CENTER);
            box.addView(t1);
            box.addView(t2);
            box.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    slot[0] = (slot[0] == idx) ? -1 : idx;
                    if (slot[0] == idx) {
                        // 统一 8~150：不再按格子几何截上限，也没有「这张卡最多 X sp」。
                        int cur = ov.size[idx] > 0 ? ov.size[idx] : shown[idx];
                        cur = Math.max(SIZE_MIN[idx], Math.min(cur, SIZE_MAX[idx]));
                        bar.setMax(SIZE_MAX[idx] - SIZE_MIN[idx]);
                        bar.setProgress(cur - SIZE_MIN[idx]);
                        bar.setEnabled(true);
                        bar.setAlpha(1f);
                    } else {
                        bar.setEnabled(false);
                        bar.setAlpha(0.8f);
                    }
                    repaint.run();
                }
            });
            sizeBtns[i] = box;
            sizeVals[i] = t2;
            row2.addView(box, weightLp(a, 4, 46));
        }
        LinearLayout.LayoutParams rp2 = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rp2.topMargin = dp(a, 10);
        card.addView(row2, rp2);

        // —— 滑块 ——
        LinearLayout barBox = new LinearLayout(a);
        barBox.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.topMargin = dp(a, 6);
        barBox.addView(barLabel, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        bar.setProgressTintList(android.content.res.ColorStateList.valueOf(Theme.accent));
        bar.setThumbTintList(android.content.res.ColorStateList.valueOf(Theme.accent));
        // 轨道用「文字色淡化」而不是描边色：浅色主题下 stroke 几乎白，
        // 铺在白卡上整条看不见，只剩一个孤零零的滑块圆点
        bar.setProgressBackgroundTintList(android.content.res.ColorStateList.valueOf(
                withAlpha(Theme.text, 0.34f)));
        bar.setMinimumHeight(dp(a, 34));
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar sb2, int progress, boolean fromUser) {
                if (!fromUser || slot[0] < 0) return;
                int v = SIZE_MIN[slot[0]] + progress;
                ov.size[slot[0]] = v;
                shown[slot[0]] = v;
                repaint.run();
            }

            @Override
            public void onStartTrackingTouch(SeekBar sb2) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar sb2) {
                // 松手后重新量一遍：超过这一格能放下的量会被压回来，按钮上要显示真值
                int[] real = CardPreview.effectiveSizes(a, p, finalStyle, ov);
                System.arraycopy(real, 0, shown, 0, 4);
                repaint.run();
            }
        });
        barBox.addView(bar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(a, 34)));
        card.addView(barBox, blp);

        // 底部：恢复默认 / 上一步 / 完成
        LinearLayout bottom = new LinearLayout(a);
        bottom.setOrientation(LinearLayout.HORIZONTAL);
        bottom.setGravity(Gravity.CENTER_VERTICAL);
        TextView resetBtn = pill(a, "恢复默认", false, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                ov.reset();
                slot[0] = -1;
                colorSlot[0] = CardPrefs.SLOT_VALUE;
                bar.setEnabled(false);
                bar.setAlpha(0.8f);
                int[] real = CardPreview.effectiveSizes(a, p, finalStyle, ov);
                System.arraycopy(real, 0, shown, 0, 4);
                repaint.run();
                // 明确告诉用户已经恢复，别让人怀疑点了没反应
                android.widget.Toast.makeText(a, "已恢复默认样式",
                        android.widget.Toast.LENGTH_SHORT).show();
            }
        });
        // 按压时压暗一档，松开恢复——按钮反馈更明确
        GradientDrawable resetIdle = new GradientDrawable();
        resetIdle.setCornerRadius(dp(a, 10));
        resetIdle.setColor(Theme.btnBg);
        resetIdle.setStroke(dp(a, 1), Theme.stroke);
        GradientDrawable resetDown = new GradientDrawable();
        resetDown.setCornerRadius(dp(a, 10));
        resetDown.setColor(withAlpha(Theme.btnBg, 0.55f));
        resetDown.setStroke(dp(a, 1), Theme.stroke);
        android.graphics.drawable.StateListDrawable resetState =
                new android.graphics.drawable.StateListDrawable();
        resetState.addState(new int[]{android.R.attr.state_pressed}, resetDown);
        resetState.addState(new int[]{}, resetIdle);
        resetBtn.setBackground(resetState);
        bottom.addView(resetBtn, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        bottom.addView(new View(a), new LinearLayout.LayoutParams(0, 1, 1f));
        if (onBack != null) {
            TextView back = pill(a, "上一步", false, new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    dlg.dismiss();
                    onBack.run();
                }
            });
            LinearLayout.LayoutParams bkp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            bkp.rightMargin = dp(a, 8);
            bottom.addView(back, bkp);
        }
        bottom.addView(pill(a, "完成", true, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                done[0] = true;
                dlg.dismiss();
                if (save != null) save.onSave(ov);
            }
        }));
        LinearLayout.LayoutParams btp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        btp.topMargin = dp(a, 12);
        card.addView(bottom, btp);

        // 弹窗被取消（返回键/点外面）也当「完成」存下来：用户改了半天，
        // 一按返回全丢太气人；真想撤销还有「恢复默认」。
        dlg.setOnDismissListener(new android.content.DialogInterface.OnDismissListener() {
            @Override
            public void onDismiss(android.content.DialogInterface d) {
                if (save != null && !done[0]) {
                    done[0] = true;
                    save.onSave(ov);
                }
            }
        });
        self[0] = repaint;
        repaint.run();
        show(a, dlg, card, 0.52f);
    }

    /** 色块：点哪个就把哪个颜色写进当前槽位。 */
    private static void fillSwatches(Activity a, FlowLayout row, final CardPrefs.Ov ov,
                                     final int slot, final Runnable after) {
        row.removeAllViews();
        int cur = ov.color[slot];
        for (int i = 0; i < Theme.OVERLAY_COLOR_VALUES.length; i++) {
            final int color = Theme.OVERLAY_COLOR_VALUES[i];
            View dot = new View(a);
            dot.setBackground(dotDrawable(a, color,
                    cur != 0 && (cur | 0xFF000000) == (color | 0xFF000000)));
            row.addView(dot, new ViewGroup.LayoutParams(dp(a, 22), dp(a, 22)));
            dot.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    ov.color[slot] = color;
                    after.run();
                }
            });
        }
    }

    private static GradientDrawable dotDrawable(Context c, int color, boolean selected) {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.OVAL);
        d.setColor(color);
        if (selected) d.setStroke(dp(c, 2), Theme.accent);
        else d.setStroke(dp(c, 1), Theme.dark ? 0x55FFFFFF : 0x33000000);
        return d;
    }

    private static void paintColorBtn(TextView t, int slot, CardPrefs.Ov ov, boolean on) {
        int c = ov.color[slot];
        t.setText(COLOR_TITLE[slot] + "色");
        t.setTextColor(c == 0 ? Theme.dim : 0xFF06111A);
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(t.getContext(), 9));
        g.setColor(c == 0 ? Theme.btnBg : c);
        g.setStroke(dp(t.getContext(), on ? 2 : 1),
                on ? Theme.accent : (c == 0 ? Theme.stroke : c));
        t.setBackground(g);
        t.setAlpha(on ? 1f : 0.82f);
    }

    /** 大小按钮：上面小字是槽位名，下面大字是这张卡实际用的 sp/dp。 */
    private static void paintSizeBtn(LinearLayout t, TextView val, int slot, int size,
                                     boolean on) {
        ((TextView) t.getChildAt(0)).setTextColor(on ? 0xFF06111A : Theme.dim);
        val.setText(size > 0 ? size + (slot == 0 ? "dp" : "sp") : "?");
        val.setTextColor(on ? 0xFF06111A : Theme.accent);
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(t.getContext(), 9));
        g.setColor(on ? Theme.accent : Theme.btnBg);
        g.setStroke(dp(t.getContext(), 1), on ? Theme.accent : Theme.stroke);
        t.setBackground(g);
    }

    private static String valueLabel(int slot, int v) {
        return v + (slot == 0 ? " dp" : " sp");
    }

    private static int defaultSize(int slot) {
        switch (slot) {
            case 0:
                return 20;
            case 1:
                return 14;
            case 2:
                return 30;
            default:
                return 13;
        }
    }

    /** 小号胶囊按钮：色块行右边那两颗。 */
    private static TextView mini(Activity a, String text, View.OnClickListener click) {
        TextView t = new TextView(a);
        t.setText(text);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
        t.setGravity(Gravity.CENTER);
        t.setSingleLine(true);
        t.setIncludeFontPadding(false);
        t.setPadding(dp(a, 9), dp(a, 6), dp(a, 9), dp(a, 6));
        t.setTextColor(Theme.dim);
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(a, 8));
        g.setColor(Theme.btnBg);
        g.setStroke(dp(a, 1), Theme.stroke);
        t.setBackground(g);
        t.setOnClickListener(click);
        return t;
    }

    private static LinearLayout.LayoutParams miniLp(Activity a) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = dp(a, 6);
        return lp;
    }

    private static LinearLayout.LayoutParams weightLp(Activity a, float weight, int h) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(a, h), weight);
        lp.rightMargin = dp(a, 3);
        lp.leftMargin = dp(a, 3);
        return lp;
    }

    // ---------------- 骨架 ----------------

    private static LinearLayout card(Activity a) {
        LinearLayout c = new LinearLayout(a);
        c.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable g = new GradientDrawable();
        g.setColor(Theme.card);
        g.setCornerRadius(dp(a, 16));
        g.setStroke(dp(a, 1), Theme.stroke);
        c.setBackground(g);
        boolean narrow = a.getResources().getConfiguration().screenWidthDp < 700;
        c.setPadding(dp(a, narrow ? 12 : 18), dp(a, 14),
                dp(a, narrow ? 12 : 18), dp(a, 14));
        return c;
    }

    private static View head(Activity a, String title, String sub) {
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        TextView t = new TextView(a);
        t.setText(title);
        t.setTextColor(Theme.text);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f);
        t.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
        box.addView(t);
        if (sub != null && sub.length() > 0) {
            TextView s = new TextView(a);
            s.setText(sub);
            s.setTextColor(Theme.dim);
            s.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.topMargin = dp(a, 3);
            lp.bottomMargin = dp(a, 6);
            box.addView(s, lp);
        }
        return box;
    }

    /** 一组：小标题 + 描边方框，框的颜色区分「外观」和「换数据」。 */
    private static LinearLayout group(Activity a, String label, int accent) {
        LinearLayout wrap = new LinearLayout(a);
        wrap.setOrientation(LinearLayout.VERTICAL);
        TextView t = new TextView(a);
        t.setText(label);
        t.setTextColor(accent);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
        t.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(a, 8);
        lp.bottomMargin = dp(a, 4);
        wrap.addView(t, lp);

        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(a, 12));
        g.setColor(withAlpha(accent, 0.06f));
        g.setStroke(dp(a, 1), withAlpha(accent, 0.55f));
        box.setBackground(g);
        box.setPadding(dp(a, 12), dp(a, 4), dp(a, 12), dp(a, 4));
        wrap.addView(box, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        // 调用方要往框里塞行，box 通过 tag 带出去（wrap 才是要挂到卡片上的那个）
        wrap.setTag(box);
        return wrap;
    }

    private static LinearLayout body(View groupWrap) {
        return (LinearLayout) groupWrap.getTag();
    }

    private static View actionRow(Activity a, String title, String sub, int titleColor,
                                  View.OnClickListener click) {
        LinearLayout row = new LinearLayout(a);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setPadding(0, dp(a, 8), 0, dp(a, 8));
        row.setBackgroundColor(Color.TRANSPARENT);
        row.setClickable(true);
        row.setOnClickListener(click);

        LinearLayout line = new LinearLayout(a);
        line.setOrientation(LinearLayout.HORIZONTAL);
        line.setGravity(Gravity.CENTER_VERTICAL);
        TextView t = new TextView(a);
        t.setText(title);
        t.setTextColor(titleColor);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        line.addView(t, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView arrow = new TextView(a);
        arrow.setText("›");
        arrow.setTextColor(Theme.dim);
        arrow.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f);
        line.addView(arrow);
        row.addView(line);

        if (sub != null && sub.length() > 0) {
            TextView s = new TextView(a);
            s.setText(sub);
            s.setTextColor(Theme.dim);
            s.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
            s.setSingleLine(true);
            s.setEllipsize(android.text.TextUtils.TruncateAt.END);
            row.addView(s);
        }
        return row;
    }

    private static View divider(Activity a) {
        View v = new View(a);
        v.setBackgroundColor(Theme.stroke);
        v.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 1));
        return v;
    }

    private static View spacer(Activity a) {
        return new View(a);
    }

    private static TextView pill(Activity a, String text, boolean primary,
                                 View.OnClickListener click) {
        TextView t = new TextView(a);
        t.setText(text);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        t.setGravity(Gravity.CENTER);
        t.setSingleLine(true);
        t.setIncludeFontPadding(false);
        int padX = dp(a, a.getResources().getConfiguration().screenWidthDp < 700
                ? 11 : 16);
        t.setPadding(padX, dp(a, 9), padX, dp(a, 9));
        t.setTextColor(primary ? 0xFF06111A : Theme.dim);
        t.setTypeface(primary ? Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                : Typeface.DEFAULT);
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(a, 10));
        g.setColor(primary ? Theme.accent : Theme.btnBg);
        if (!primary) g.setStroke(dp(a, 1), Theme.stroke);
        t.setBackground(g);
        t.setOnClickListener(click);
        return t;
    }

    /** 内容超出屏幕时自动能滚。 */
    private static void show(Activity a, Dialog dlg, LinearLayout card, float widthFrac) {
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
        ScrollView sv = new ScrollView(a);
        sv.setVerticalScrollBarEnabled(false);
        sv.addView(card);
        dlg.setContentView(sv);
        Window win = dlg.getWindow();
        if (win != null) {
            win.setBackgroundDrawable(new ColorDrawable(0x00000000));
            WindowManager.LayoutParams lp = win.getAttributes();
            int screenW = a.getResources().getDisplayMetrics().widthPixels;
            if (a.getResources().getConfiguration().screenWidthDp < 700) {
                // 竖屏手机按屏幕比例取宽只有 250px 左右：标题、色板、按钮全挤成一团。
                // 改成接近全宽（两边各留一点缝），内容按宽度自然铺开。
                lp.width = screenW - dp(a, 20);
            } else {
                lp.width = Math.round(screenW * widthFrac);
            }
            lp.height = WindowManager.LayoutParams.WRAP_CONTENT;
            win.setAttributes(lp);
            win.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            win.setDimAmount(0.55f);
        }
        dlg.show();
    }

    private static int withAlpha(int color, float a) {
        return (color & 0x00FFFFFF) | (((int) (0xFF * a)) << 24);
    }

    private static int dp(android.content.Context c, float v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density);
    }
}
