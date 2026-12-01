package com.fastobd.app;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 统一的弹窗样式：圆角卡片 + 主题配色，深浅两套都跟 {@link Theme} 走，
 * 不再用系统 AlertDialog（那个在深色主题下整片发黑、分隔线也看不清）。
 */
public final class UiDialog {

    public interface Pick {
        void onPick(int i);
    }

    public interface Multi {
        void onSave(boolean[] checked);
    }

    private UiDialog() {
    }

    // ---------------- 单选 ----------------

    public static void choose(Activity a, String title, String[] items, int def, Pick cb) {
        choose(a, title, items, null, def, items != null && items.length > 14, cb);
    }

    /**
     * @param sub  每项的副标题（可为 null）
     * @param search 是否显示搜索框
     */
    public static void choose(final Activity a, String title, final String[] items, final String[] sub,
                              int def, boolean search, final Pick cb) {
        choose(a, title, items, sub, def, search, cb, null);
    }

    /**
     * 带「上一步」的单选。用来做多级列表（大类 → 小类 → 具体项），
     * 点左下角「上一步」回上一级，不用先取消再重新点进来。
     *
     * @param onBack 为 null 时不显示这个按钮
     */
    public static void choose(final Activity a, String title, final String[] items, final String[] sub,
                              int def, boolean search, final Pick cb, final Runnable onBack) {
        choose(a, title, items, sub, def, search, cb, onBack, null);
    }

    /**
     * @param onClear 左下角「全部清除」；点它先关弹窗再回调，调用方负责重开当前页。
     */
    public static void choose(final Activity a, String title, final String[] items, final String[] sub,
                              int def, boolean search, final Pick cb, final Runnable onBack,
                              final Runnable onClear) {
        if (a == null || a.isFinishing()) return;
        final Dialog dlg = new Dialog(a);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);

        LinearLayout card = card(a);
        card.addView(head(a, title, null));

        final ScrollView sv = new ScrollView(a);
        sv.setVerticalScrollBarEnabled(false);
        sv.setClipToPadding(false);
        sv.setPadding(0, dp(a, 4), 0, dp(a, 6));
        final LinearLayout list = new LinearLayout(a);
        list.setOrientation(LinearLayout.VERTICAL);
        final List<TextView> rows = new ArrayList<TextView>();
        final int[] picked = {def < 0 ? 0 : def};

        for (int i = 0; i < items.length; i++) {
            final int idx = i;
            final TextView row = item(a, items[i], sub == null ? null : sub[i], i == picked[0]);
            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    picked[0] = idx;
                    dlg.dismiss();
                    if (cb != null) cb.onPick(idx);
                }
            });
            rows.add(row);
            list.addView(row, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        sv.addView(list);

        final EditText sbox = search ? searchBox(a, list, items) : null;
        if (sbox != null) card.addView(sbox, matchWrap(a, 10));
        card.addView(sv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        card.addView(footer(a,
                onClear == null ? null : "全部清除",
                onClear == null ? null : new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        dlg.dismiss();
                        onClear.run();
                    }
                },
                onBack == null ? null : "上一步",
                onBack == null ? null : new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        dlg.dismiss();
                        onBack.run();
                    }
                },
                "取消", new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        dlg.dismiss();
                    }
                }, null, null));

        show(a, dlg, card, heightPx(a, items.length, sub != null, sbox != null));
    }

    // ---------------- 带国旗筛选的单选（品牌列表用） ----------------

    /** 国别 → 国旗。认不出来的国家不显示国旗，只显示名字。 */
    private static String flagOf(String country) {
        if (country == null) return "";
        if ("中国".equals(country)) return "\uD83C\uDDE8\uD83C\uDDF3";
        if ("美国".equals(country)) return "\uD83C\uDDFA\uD83C\uDDF8";
        if ("日本".equals(country)) return "\uD83C\uDDEF\uD83C\uDDF5";
        if ("德国".equals(country)) return "\uD83C\uDDE9\uD83C\uDDEA";
        if ("韩国".equals(country)) return "\uD83C\uDDF0\uD83C\uDDF7";
        if ("英国".equals(country)) return "\uD83C\uDDEC\uD83C\uDDE7";
        if ("法国".equals(country)) return "\uD83C\uDDEB\uD83C\uDDF7";
        if ("意大利".equals(country)) return "\uD83C\uDDEE\uD83C\uDDF9";
        if ("俄罗斯".equals(country)) return "\uD83C\uDDF7\uD83C\uDDFA";
        if ("西班牙".equals(country)) return "\uD83C\uDDEA\uD83C\uDDF8";
        if ("瑞典".equals(country)) return "\uD83C\uDDF8\uD83C\uDDEA";
        if ("捷克".equals(country)) return "\uD83C\uDDE8\uD83C\uDDFF";
        if ("罗马尼亚".equals(country)) return "\uD83C\uDDF7\uD83C\uDDF4";
        if ("乌克兰".equals(country)) return "\uD83C\uDDFA\uD83C\uDDE6";
        if ("白俄".equals(country)) return "\uD83C\uDDE7\uD83C\uDDFE";
        if ("乌兹别克".equals(country)) return "\uD83C\uDDFA\uD83C\uDDFF";
        if ("伊朗".equals(country)) return "\uD83C\uDDEE\uD83C\uDDF7";
        if ("印度".equals(country)) return "\uD83C\uDDEE\uD83C\uDDF3";
        if ("马来西亚".equals(country)) return "\uD83C\uDDF2\uD83C\uDDFE";
        if ("澳洲".equals(country)) return "\uD83C\uDDE6\uD83C\uDDFA";
        if ("奥地利".equals(country)) return "\uD83C\uDDE6\uD83C\uDDF9";
        return "";
    }

    /** 国旗条最多铺几行（横屏通常 2 行，竖屏 3 行；再窄就留给它滑）。 */
    private static final int FLAG_ROWS = 3;

    /**
     * 单选 + 顶部国旗筛选。
     *
     * @param groups 与 items 等长，每项所属国别（通用项传空串）
     */
    public static void chooseFlags(final Activity a, String title, final String[] items,
                                   final String[] sub, final String[] groups, int def,
                                   final Pick cb) {
        if (a == null || a.isFinishing()) return;
        final Dialog dlg = new Dialog(a);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);

        final LinearLayout card = card(a);
        card.addView(head(a, title, "点国旗只看该国车厂，再点一次恢复全部"));

        // 按品牌数排国家：中国固定第一，其余多的在前
        final java.util.LinkedHashMap<String, Integer> cnt =
                new java.util.LinkedHashMap<String, Integer>();
        for (String g : groups) {
            if (g == null || g.length() == 0) continue;
            Integer n = cnt.get(g);
            cnt.put(g, n == null ? 1 : n + 1);
        }
        final List<String> keys = new ArrayList<String>(cnt.keySet());
        java.util.Collections.sort(keys, new java.util.Comparator<String>() {
            @Override
            public int compare(String x, String y) {
                boolean cx = "中国".equals(x);
                boolean cy = "中国".equals(y);
                if (cx != cy) return cx ? -1 : 1;
                int vx = cnt.get(x);
                int vy = cnt.get(y);
                if (vx != vy) return vy - vx;
                return x.compareTo(y);
            }
        });
        final List<String> flags = new ArrayList<String>(keys);   // 所有国家都要，两行排不完就滚

        final ScrollView sv = new ScrollView(a);
        sv.setVerticalScrollBarEnabled(false);
        sv.setClipToPadding(false);
        sv.setPadding(0, dp(a, 4), 0, dp(a, 6));
        final LinearLayout list = new LinearLayout(a);
        list.setOrientation(LinearLayout.VERTICAL);
        final int[] picked = {def < 0 ? 0 : def};
        final String[] active = {null};
        final String[] query = {""};

        for (int i = 0; i < items.length; i++) {
            final int idx = i;
            final TextView row = item(a, items[i], sub == null ? null : sub[i], i == picked[0]);
            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    picked[0] = idx;
                    dlg.dismiss();
                    if (cb != null) cb.onPick(idx);
                }
            });
            list.addView(row, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        sv.addView(list);

        // 国旗条：所有国家都列出来，一行放不下就换行，固定占两行高度，
        // 21 个国家排到第三行时也能竖着滑动看，不会被挤成一条线。
        final FlowLayout flagRow = new FlowLayout(a);
        // 间距收紧一点：21 个国家要在两行里全露出来，不能靠滑动才发现还有别的
        flagRow.setGap(dp(a, 4), dp(a, 6));
        // 品牌条按内容自然流式排列：早先为了两行都顶到左右边缘用了两端对齐，
        // 结果胶囊被拉伸、间距忽大忽小，看着像硬凑的表格。这里不再 justify。
        final int chipH = dp(a, 30);
        final List<TextView> flagViews = new ArrayList<TextView>();
        final Runnable refresh = new Runnable() {
            @Override
            public void run() {
                String q = query[0];
                for (int i = 0; i < list.getChildCount() && i < items.length; i++) {
                    String g = groups == null || i >= groups.length ? "" : groups[i];
                    boolean hit = (active[0] == null || active[0].equals(g))
                            && (q.length() == 0
                            || (items[i] + " " + (sub == null ? "" : sub[i]))
                            .toLowerCase().contains(q));
                    list.getChildAt(i).setVisibility(hit ? View.VISIBLE : View.GONE);
                }
            }
        };

        for (int i = 0; i < flags.size(); i++) {
            final String country = flags.get(i);
            final TextView chip = flagChip(a, flagOf(country) + " " + country, false);
            chip.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    // 再点同一个就取消筛选，回到全部
                    active[0] = country.equals(active[0]) ? null : country;
                    for (int k = 0; k < flagViews.size(); k++) {
                        TextView f = flagViews.get(k);
                        boolean on = f == v && active[0] != null;
                        paintFlag(a, f, on);
                    }
                    refresh.run();
                }
            });
            flagViews.add(chip);
            flagRow.addView(chip, new ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, chipH));
        }
        ScrollView hs = new ScrollView(a);
        hs.setVerticalScrollBarEnabled(false);
        hs.setClipToPadding(false);
        // 必须铺满宽度：FlowLayout 按自身宽度决定在哪换行，只给 WRAP_CONTENT
        // 它就会拿「最长那一行」当宽度，第二行还剩一大截空白就提前折行了。
        hs.addView(flagRow, new android.widget.FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        // 高度按内容走：横屏两行、竖屏三行都能完整露出来，不会被固定的两行高度切掉半行。
        // 真到了四行（极窄）才需要竖滑，FLAG_ROWS 是给下面算弹窗高度用的。
        LinearLayout.LayoutParams hp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hp.leftMargin = dp(a, 20);
        hp.rightMargin = dp(a, 20);
        hp.topMargin = dp(a, 2);
        card.addView(hs, hp);

        final EditText sbox = searchBox2(a, new Search() {
            @Override
            public void onQuery(String q) {
                query[0] = q;
                refresh.run();
            }
        });
        card.addView(sbox, matchWrap(a, 8));
        card.addView(sv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        card.addView(footer(a, "取消", null, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dlg.dismiss();
            }
        }, null));

        // 品牌名最长到 18 个字（英国阿斯顿马丁AstonMartin），窄弹窗里会被省略成一样的前缀，
        // 所以这类列表单独放宽到 720dp；手机屏不够就贴边。
        show(a, dlg, card, heightPx(a, items.length, sub != null, true), 720);
    }

    public interface Search {
        void onQuery(String q);
    }

    // ---------------- 取色 ----------------

    public interface ColorPick {
        /** @param argb 具体颜色；0 表示「跟随主题」 */
        void onPick(int argb);
    }

    /**
     * 取色弹窗：预设色板 + 红绿蓝三根滑杆，实时预览。
     *
     * @param current     当前颜色（0 = 跟随主题，进来时先显示主题强调色）
     * @param allowFollow 是否给「跟随主题」按钮（主题色本身不能跟随）
     */
    public static void colorPick(final Activity a, String title, int current,
                                 final boolean allowFollow, final ColorPick cb) {
        if (a == null || a.isFinishing()) return;
        final Dialog dlg = new Dialog(a);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout card = card(a);
        card.addView(head(a, title, "拖滑杆调色，点色块可快速取色"));

        int base = current == 0 ? Theme.accent : current;
        final int[] rgb = {(base >> 16) & 0xFF, (base >> 8) & 0xFF, base & 0xFF};
        final android.widget.SeekBar[] bars = new android.widget.SeekBar[3];

        LinearLayout body = new LinearLayout(a);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(a, 20), dp(a, 4), dp(a, 20), dp(a, 8));

        // 预览条：直接显示当前色和 #RRGGBB，深色浅色文字自动反着来
        final TextView preview = new TextView(a);
        preview.setGravity(Gravity.CENTER);
        preview.setTypeface(Typeface.DEFAULT_BOLD);
        preview.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        body.addView(preview, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(a, 54)));

        final TextView[] hexText = new TextView[1];
        final Runnable refresh = new Runnable() {
            @Override
            public void run() {
                int c = 0xFF000000 | (rgb[0] << 16) | (rgb[1] << 8) | rgb[2];
                GradientDrawable g = new GradientDrawable();
                g.setCornerRadius(dp(a, 12));
                g.setColor(c);
                g.setStroke(dp(a, 1), Theme.stroke);
                preview.setBackground(g);
                preview.setTextColor(luma(c) > 0.62 ? 0xFF102028 : 0xFFFFFFFF);
                preview.setText(String.format("#%02X%02X%02X", rgb[0], rgb[1], rgb[2]));
            }
        };

        for (int i = 0; i < 3; i++) {
            body.addView(rgbLine(a, i, rgb, bars, refresh));
        }
        refresh.run();

        // 预设色块：点一下直接跳到那个颜色
        final FlowLayout presets = new FlowLayout(a);
        presets.setGap(dp(a, 8), dp(a, 8));
        for (int i = 0; i < Theme.OVERLAY_COLOR_VALUES.length; i++) {
            final int color = Theme.OVERLAY_COLOR_VALUES[i];
            View dot = new View(a);
            GradientDrawable gd = new GradientDrawable();
            gd.setShape(GradientDrawable.OVAL);
            gd.setColor(color);
            gd.setStroke(dp(a, 1), Theme.stroke);
            dot.setBackground(gd);
            dot.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    rgb[0] = (color >> 16) & 0xFF;
                    rgb[1] = (color >> 8) & 0xFF;
                    rgb[2] = color & 0xFF;
                    refresh.run();
                    // 滑杆位置也要跟着跳
                    for (int k = 0; k < 3; k++) {
                        if (bars[k] != null) bars[k].setProgress(rgb[k]);
                    }
                }
            });
            presets.addView(dot, new ViewGroup.LayoutParams(dp(a, 28), dp(a, 28)));
        }
        LinearLayout.LayoutParams pp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        pp.topMargin = dp(a, 10);
        body.addView(presets, pp);

        card.addView(body);

        // 底部：跟随主题（可选） + 取消 + 确定
        LinearLayout bar = new LinearLayout(a);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(a, 12), dp(a, 8), dp(a, 12), dp(a, 12));
        if (allowFollow) {
            TextView follow = btn(a, "跟随主题", false, new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    dlg.dismiss();
                    if (cb != null) cb.onPick(0);
                }
            });
            bar.addView(follow, new LinearLayout.LayoutParams(dp(a, 96), dp(a, 38)));
        }
        View spacer = new View(a);
        bar.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1f));
        bar.addView(btn(a, "取消", false, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dlg.dismiss();
            }
        }), btnLp(a, false));
        bar.addView(btn(a, "确定", true, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dlg.dismiss();
                if (cb != null) cb.onPick(0xFF000000 | (rgb[0] << 16) | (rgb[1] << 8) | rgb[2]);
            }
        }), btnLp(a, true));
        card.addView(bar);

        show(a, dlg, card, dp(a, 420), 460);
    }

    /** R/G/B 一行：标签 + 滑杆 + 数值。 */
    private static View rgbLine(final Activity a, final int which, final int[] rgb,
                                final android.widget.SeekBar[] sink, final Runnable onChange) {
        String[] names = {"R", "G", "B"};
        LinearLayout line = new LinearLayout(a);
        line.setOrientation(LinearLayout.HORIZONTAL);
        line.setGravity(Gravity.CENTER_VERTICAL);

        TextView lb = new TextView(a);
        lb.setText(names[which]);
        lb.setTextColor(Theme.dim);
        lb.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        lb.setTypeface(Typeface.DEFAULT_BOLD);
        line.addView(lb, new LinearLayout.LayoutParams(dp(a, 18), dp(a, 24)));

        final TextView num = new TextView(a);
        num.setText(String.valueOf(rgb[which]));
        num.setTextColor(Theme.label);
        num.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        num.setGravity(Gravity.CENTER);
        line.addView(num, new LinearLayout.LayoutParams(dp(a, 34), dp(a, 24)));

        android.widget.SeekBar sb = new android.widget.SeekBar(a);
        sb.setMax(255);
        sb.setProgress(rgb[which]);
        sb.setOnSeekBarChangeListener(new android.widget.SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(android.widget.SeekBar s, int value, boolean fromUser) {
                rgb[which] = value;
                num.setText(String.valueOf(value));
                onChange.run();
            }

            @Override
            public void onStartTrackingTouch(android.widget.SeekBar s) {
            }

            @Override
            public void onStopTrackingTouch(android.widget.SeekBar s) {
            }
        });
        line.addView(sb, new LinearLayout.LayoutParams(0, dp(a, 30), 1f));
        sink[which] = sb;

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(a, 2);
        line.setLayoutParams(lp);
        return line;
    }

    /** 亮度（0 黑 ~ 1 白），决定压在这个颜色上的字用深色还是白色。 */
    private static float luma(int c) {
        float r = ((c >> 16) & 0xFF) / 255f;
        float g = ((c >> 8) & 0xFF) / 255f;
        float b = (c & 0xFF) / 255f;
        return 0.299f * r + 0.587f * g + 0.114f * b;
    }

    private static TextView flagChip(Activity a, String text, boolean on) {
        TextView t = new TextView(a);
        t.setText(text);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        t.setGravity(Gravity.CENTER);
        t.setSingleLine(true);
        t.setPadding(dp(a, 5), 0, dp(a, 5), 0);
        paintFlag(a, t, on);
        return t;
    }

    private static void paintFlag(Activity a, TextView t, boolean on) {
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(a, 15));
        g.setColor(on ? tint(Theme.accent, 0.18f) : Theme.cardAlt);
        g.setStroke(dp(a, 1), on ? Theme.accent : Theme.stroke);
        t.setBackground(g);
        t.setTextColor(on ? Theme.accent : Theme.label);
        t.setTypeface(on ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
    }

    private static EditText searchBox2(Activity a, final Search cb) {
        final EditText e = new EditText(a);
        e.setHint("输入关键字筛选");
        e.setTextColor(Theme.text);
        e.setHintTextColor(Theme.dim);
        e.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        e.setSingleLine(true);
        e.setPadding(dp(a, 14), dp(a, 8), dp(a, 14), dp(a, 8));
        GradientDrawable g = new GradientDrawable();
        g.setColor(Theme.cardAlt);
        g.setCornerRadius(dp(a, 18));
        g.setStroke(dp(a, 1), Theme.stroke);
        e.setBackground(g);
        e.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int st, int c, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int st, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                if (cb != null) cb.onQuery(s.toString().trim().toLowerCase());
            }
        });
        return e;
    }

    // ---------------- 表单 ----------------

    public interface Form {
        void onOk(String[] values);
    }

    /**
     * 竖排表单：每行一个「字段名 + 输入框」。
     *
     * @param labels 字段名
     * @param hints  输入提示（可为 null）
     * @param defs   默认值（可为 null）
     */
    public static void form(final Activity a, String title, String subtitle, final String[] labels,
                            final String[] hints, final String[] defs, final Form cb) {
        if (a == null || a.isFinishing()) return;
        final Dialog dlg = new Dialog(a);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout card = card(a);
        card.addView(head(a, title, subtitle));

        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(a, 20), dp(a, 2), dp(a, 20), dp(a, 2));
        final EditText[] inputs = new EditText[labels.length];
        for (int i = 0; i < labels.length; i++) {
            LinearLayout line = new LinearLayout(a);
            line.setOrientation(LinearLayout.VERTICAL);

            TextView lb = new TextView(a);
            lb.setText(labels[i]);
            lb.setTextColor(Theme.dim);
            lb.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
            line.addView(lb);

            EditText e = new EditText(a);
            e.setTextColor(Theme.text);
            e.setHintTextColor(Theme.dim);
            e.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
            e.setSingleLine(true);
            if (hints != null && hints[i] != null) e.setHint(hints[i]);
            if (defs != null && defs[i] != null) e.setText(defs[i]);
            e.setPadding(dp(a, 12), dp(a, 7), dp(a, 12), dp(a, 7));
            GradientDrawable g = new GradientDrawable();
            g.setColor(Theme.cardAlt);
            g.setCornerRadius(dp(a, 10));
            g.setStroke(dp(a, 1), Theme.stroke);
            e.setBackground(g);
            inputs[i] = e;

            LinearLayout.LayoutParams ep = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            ep.topMargin = dp(a, 3);
            line.addView(e, ep);

            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i > 0) lp.topMargin = dp(a, 10);
            box.addView(line, lp);
        }

        ScrollView sv = new ScrollView(a);
        sv.setVerticalScrollBarEnabled(false);
        sv.addView(box);
        card.addView(sv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        card.addView(footer(a, "取消", "确定", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dlg.dismiss();
            }
        }, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String[] out = new String[inputs.length];
                for (int i = 0; i < inputs.length; i++) out[i] = inputs[i].getText().toString();
                dlg.dismiss();
                if (cb != null) cb.onOk(out);
            }
        }));

        int sh = a.getResources().getDisplayMetrics().heightPixels;
        int h = Math.min((int) (sh * 0.86f), dp(a, 72) * labels.length + dp(a, 150));
        show(a, dlg, card, h);
    }

    // ---------------- 表单（带图标选择） ----------------

    public interface FormIcon {
        /**
         * @param values 与 labels 等长
         * @param icon   选中的图标资源 id；0 表示「不画图标」
         */
        void onOk(String[] values, int icon);
    }

    /**
     * 竖排表单 + 顶部图标选择。给「添加 PID」用：字段和原来一样，
     * 只是多一行可选图标，省得再弹第二个窗让人点两次「确定」。
     *
     * @param iconRes   可选图标资源 id（由调用方给，UiDialog 不认具体资源）
     * @param iconNames 每个图标下面的小字
     * @param defIcon   默认选中的图标 id
     */
    public static void formWithIcon(final Activity a, String title, String subtitle,
                                    final String[] labels, final String[] hints, final String[] defs,
                                    final int[] iconRes, final String[] iconNames, int defIcon,
                                    final FormIcon cb) {
        if (a == null || a.isFinishing()) return;
        final Dialog dlg = new Dialog(a);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout card = card(a);
        card.addView(head(a, title, subtitle));

        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(a, 20), dp(a, 2), dp(a, 20), dp(a, 2));

        // ---- 图标行：一排小格，选中那格描边 + 变色 ----
        final int[] picked = {defIcon};
        if (iconRes != null && iconRes.length > 0) {
            TextView lb = new TextView(a);
            lb.setText("图标");
            lb.setTextColor(Theme.dim);
            lb.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
            box.addView(lb);

            final FlowLayout grid = new FlowLayout(a);
            grid.setGap(dp(a, 6), dp(a, 6));
            LinearLayout.LayoutParams gp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            gp.topMargin = dp(a, 4);
            box.addView(grid, gp);

            final List<View> cells = new ArrayList<View>();
            final List<android.widget.ImageView> imgs = new ArrayList<android.widget.ImageView>();
            final List<TextView> caps = new ArrayList<TextView>();

            // 「无」放最前面：不想画图标的人不用往后翻
            View none = iconCell(a, 0, "无", picked[0] == 0);
            none.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    paintIcons(cells, imgs, caps, picked, 0);
                }
            });
            cells.add(none);
            grid.addView(none, new ViewGroup.LayoutParams(dp(a, 54), dp(a, 58)));

            for (int i = 0; i < iconRes.length; i++) {
                final int res = iconRes[i];
                View cell = iconCell(a, res, iconNames == null || i >= iconNames.length
                        ? "" : iconNames[i], picked[0] == res);
                cell.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        paintIcons(cells, imgs, caps, picked, res);
                    }
                });
                cells.add(cell);
                imgs.add((android.widget.ImageView) ((ViewGroup) cell).getChildAt(0));
                caps.add((TextView) ((ViewGroup) cell).getChildAt(1));
                grid.addView(cell, new ViewGroup.LayoutParams(dp(a, 54), dp(a, 58)));
            }
            // 第 0 格是「无」，图标格从 1 开始，补进去保持下标对齐
            imgs.add(0, null);
            caps.add(0, (TextView) ((ViewGroup) none).getChildAt(1));
        }

        // ---- 文字字段 ----
        final EditText[] inputs = new EditText[labels.length];
        for (int i = 0; i < labels.length; i++) {
            LinearLayout line = new LinearLayout(a);
            line.setOrientation(LinearLayout.VERTICAL);

            TextView lb = new TextView(a);
            lb.setText(labels[i]);
            lb.setTextColor(Theme.dim);
            lb.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
            line.addView(lb);

            EditText e = new EditText(a);
            e.setTextColor(Theme.text);
            e.setHintTextColor(Theme.dim);
            e.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
            e.setSingleLine(true);
            if (hints != null && hints[i] != null) e.setHint(hints[i]);
            if (defs != null && defs[i] != null) e.setText(defs[i]);
            e.setPadding(dp(a, 12), dp(a, 7), dp(a, 12), dp(a, 7));
            GradientDrawable g = new GradientDrawable();
            g.setColor(Theme.cardAlt);
            g.setCornerRadius(dp(a, 10));
            g.setStroke(dp(a, 1), Theme.stroke);
            e.setBackground(g);
            inputs[i] = e;

            LinearLayout.LayoutParams ep = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            ep.topMargin = dp(a, 3);
            line.addView(e, ep);

            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i > 0) lp.topMargin = dp(a, 10);
            box.addView(line, lp);
        }

        ScrollView sv = new ScrollView(a);
        sv.setVerticalScrollBarEnabled(false);
        sv.addView(box);
        card.addView(sv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        card.addView(footer(a, "取消", "确定", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dlg.dismiss();
            }
        }, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String[] out = new String[inputs.length];
                for (int i = 0; i < inputs.length; i++) out[i] = inputs[i].getText().toString();
                dlg.dismiss();
                if (cb != null) cb.onOk(out, picked[0]);
            }
        }));

        int sh = a.getResources().getDisplayMetrics().heightPixels;
        int h = Math.min((int) (sh * 0.9f),
                dp(a, 92) * Math.max(3, labels.length) + dp(a, 120) + dp(a, 150));
        show(a, dlg, card, h);
    }

    /** 一个图标格：上图下字。res 为 0 时画一个「—」表示不选图标。 */
    private static View iconCell(Activity a, int res, String name, boolean on) {
        LinearLayout cell = new LinearLayout(a);
        cell.setOrientation(LinearLayout.VERTICAL);
        cell.setGravity(Gravity.CENTER);

        if (res == 0) {
            TextView dash = new TextView(a);
            dash.setText("—");
            dash.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
            dash.setGravity(Gravity.CENTER);
            dash.setTextColor(Theme.label);
            cell.addView(dash, new LinearLayout.LayoutParams(dp(a, 24), dp(a, 24)));
        } else {
            android.widget.ImageView img = new android.widget.ImageView(a);
            img.setImageResource(res);
            img.setColorFilter(on ? Theme.accent : Theme.label);
            cell.addView(img, new LinearLayout.LayoutParams(dp(a, 24), dp(a, 24)));
        }

        TextView cap = new TextView(a);
        cap.setText(name == null ? "" : name);
        cap.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f);
        cap.setGravity(Gravity.CENTER);
        cap.setSingleLine(true);
        cap.setTextColor(on ? Theme.accent : Theme.dim);
        cap.setTypeface(on ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        cell.addView(cap);

        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(a, 10));
        g.setColor(on ? tint(Theme.accent, 0.14f) : Color.TRANSPARENT);
        if (on) g.setStroke(dp(a, 1), tint(Theme.accent, 0.55f));
        cell.setBackground(g);
        cell.setTag(Integer.valueOf(res));      // 记住自己代表哪个图标，重画时要靠它
        return cell;
    }

    /** 重画图标格：选中态跟着 res 走，只有它的 tag 对得上才亮。 */
    private static void paintIcons(List<View> cells, List<android.widget.ImageView> imgs,
                                   List<TextView> caps, int[] picked, int res) {
        picked[0] = res;
        if (cells == null) return;
        for (int i = 0; i < cells.size(); i++) {
            View cell = cells.get(i);
            Object tag = cell.getTag();
            boolean on = tag instanceof Integer && ((Integer) tag).intValue() == res;
            GradientDrawable g = new GradientDrawable();
            Activity a = (Activity) cell.getContext();
            g.setCornerRadius(dp(a, 10));
            g.setColor(on ? tint(Theme.accent, 0.14f) : Color.TRANSPARENT);
            if (on) g.setStroke(dp(a, 1), tint(Theme.accent, 0.55f));
            cell.setBackground(g);
            if (imgs != null && i < imgs.size() && imgs.get(i) != null) {
                imgs.get(i).setColorFilter(on ? Theme.accent : Theme.label);
            }
            if (caps != null && i < caps.size() && caps.get(i) != null) {
                caps.get(i).setTextColor(on ? Theme.accent : Theme.dim);
                caps.get(i).setTypeface(on ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
            }
        }
    }

    // ---------------- 多选 ----------------

    public static void multi(final Activity a, String title, String subtitle, final String[] items,
                             final String[] sub, final boolean[] checked, final Multi cb) {
        multi(a, title, subtitle, items, sub, checked, cb, null);
    }

    /** 带「上一步」的多选（车型库 大类 → 小类 用），点它退回上一级。 */
    public static void multi(final Activity a, String title, String subtitle, final String[] items,
                             final String[] sub, final boolean[] checked, final Multi cb,
                             final Runnable onBack) {
        multi(a, title, subtitle, items, sub, checked, cb, onBack, false);
    }

    /**
     * @param showCount true 时在列表上方多一行「本类已选 X / N 项」，勾选时实时更新。
     *                  悬浮栏按分类挑数据时用，省得用户在近百项里翻来翻去不知道选了多少。
     */
    public static void multi(final Activity a, String title, String subtitle, final String[] items,
                             final String[] sub, final boolean[] checked, final Multi cb,
                             final Runnable onBack, boolean showCount) {
        multi(a, title, subtitle, items, sub, checked, cb, onBack, showCount, null);
    }

    /**
     * @param onClear 左下角「全部清除」；点它先关弹窗再回调，调用方负责重开当前页。
     */
    public static void multi(final Activity a, String title, String subtitle, final String[] items,
                             final String[] sub, final boolean[] checked, final Multi cb,
                             final Runnable onBack, boolean showCount, final Runnable onClear) {
        if (a == null || a.isFinishing()) return;
        final Dialog dlg = new Dialog(a);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);

        final LinearLayout card = card(a);
        card.addView(head(a, title, subtitle));

        final TextView countView;
        if (showCount) {
            countView = new TextView(a);
            countView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
            countView.setTextColor(Theme.accent);
            card.addView(countView, matchWrap(a, 4));
        } else {
            countView = null;
        }
        if (countView != null) {
            int n0 = 0;
            for (boolean b : checked) if (b) n0++;
            countView.setText("本类已选 " + n0 + " / " + items.length + " 项");
        }

        final ScrollView sv = new ScrollView(a);
        sv.setVerticalScrollBarEnabled(false);
        sv.setClipToPadding(false);
        sv.setPadding(0, dp(a, 4), 0, dp(a, 6));
        final LinearLayout list = new LinearLayout(a);
        list.setOrientation(LinearLayout.VERTICAL);

        for (int i = 0; i < items.length; i++) {
            final int idx = i;
            final TextView row = item(a, items[i], sub == null ? null : sub[i], checked[i]);
            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    checked[idx] = !checked[idx];
                    paint(a, row, checked[idx]);
                    if (countView != null) {
                        int n = 0;
                        for (boolean b : checked) if (b) n++;
                        countView.setText("本类已选 " + n + " / " + items.length + " 项");
                    }
                }
            });
            list.addView(row, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        sv.addView(list);

        final EditText sbox = items.length > 14 ? searchBox(a, list, items) : null;
        if (sbox != null) card.addView(sbox, matchWrap(a, 10));
        card.addView(sv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        card.addView(footer(a,
                onClear == null ? null : "全部清除",
                onClear == null ? null : new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        dlg.dismiss();
                        onClear.run();
                    }
                },
                onBack == null ? null : "上一步",
                onBack == null ? null : new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        dlg.dismiss();
                        onBack.run();
                    }
                },
                "取消", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dlg.dismiss();
            }
        }, "保存", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dlg.dismiss();
                if (cb != null) cb.onSave(checked);
            }
        }));

        show(a, dlg, card, heightPx(a, items.length, sub != null, sbox != null));
    }

    // ---------------- 悬浮栏数据：大类 → 小类 → 具体项（多选） ----------------

    public interface KeysSave {
        void onSave(List<String> keys);
    }

    /**
     * 悬浮栏显示内容：跟主界面「换数据」一样按 5 大类 → 小类 → 具体项三级走，
     * 不再把近百项摊成一长条。每一级都标出已选数量，最后一级有「上一步」。
     */
    public static void pickOverlayKeys(final Activity a, List<String> selected,
                                       final KeysSave saver) {
        if (a == null || a.isFinishing()) return;
        final Set<String> sel = new LinkedHashSet<String>();
        if (selected != null) {
            for (String k : selected) if (k != null) sel.add(k);
        }
        pickOverlayCat(a, sel, saver);
    }

    private static int pickedIn(List<Pid> list, Set<String> sel) {
        int n = 0;
        for (Pid p : list) if (sel.contains(p.key)) n++;
        return n;
    }

    /**
     * 左下角「全部清除」：清掉所有分类的已选，立即保存（允许 0 项），
     * 弹小提示后由调用方重开当前页，让「已选 N 项」立刻归零。
     */
    private static Runnable clearOverlayAll(final Activity a, final Set<String> sel,
                                            final KeysSave saver, final Runnable reopen) {
        return new Runnable() {
            @Override
            public void run() {
                sel.clear();
                if (saver != null) saver.onSave(new ArrayList<String>());
                Toast.makeText(a, "已清除全部已选数据", Toast.LENGTH_SHORT).show();
                if (reopen != null) reopen.run();
            }
        };
    }

    private static void pickOverlayCat(final Activity a, final Set<String> sel,
                                       final KeysSave saver) {
        int n = DataCatalog.CAT_NAMES.length;
        String[] names = new String[n];
        String[] subs = new String[n];
        for (int i = 0; i < n; i++) {
            List<Pid> list = DataCatalog.items(i, -1, null);
            names[i] = DataCatalog.CAT_NAMES[i];
            subs[i] = "已选 " + pickedIn(list, sel) + " / " + list.size()
                    + " 项 · " + DataCatalog.CAT_DESC[i];
        }
        choose(a, "悬浮栏显示内容 · 已选 " + sel.size() + " 项", names, subs, 0, false,
                new Pick() {
                    @Override
                    public void onPick(int i) {
                        pickOverlaySub(a, sel, saver, i);
                    }
                }, null, clearOverlayAll(a, sel, saver, new Runnable() {
                    @Override
                    public void run() {
                        pickOverlayCat(a, sel, saver);
                    }
                }));
    }

    private static void pickOverlaySub(final Activity a, final Set<String> sel,
                                       final KeysSave saver, final int cat) {
        String[] raw = DataCatalog.subcats(cat);
        String[] names = new String[raw.length];
        String[] subs = new String[raw.length];
        for (int i = 0; i < raw.length; i++) {
            List<Pid> list = DataCatalog.items(cat, i, null);
            names[i] = raw[i];
            subs[i] = "已选 " + pickedIn(list, sel) + " / " + list.size() + " 项";
        }
        choose(a, DataCatalog.CAT_NAMES[cat] + " · 已选 " + sel.size() + " 项",
                names, subs, 0, false, new Pick() {
                    @Override
                    public void onPick(int i) {
                        pickOverlayItem(a, sel, saver, cat, i);
                    }
                }, new Runnable() {
                    @Override
                    public void run() {
                        pickOverlayCat(a, sel, saver);
                    }
                }, clearOverlayAll(a, sel, saver, new Runnable() {
                    @Override
                    public void run() {
                        pickOverlaySub(a, sel, saver, cat);
                    }
                }));
    }

    private static void pickOverlayItem(final Activity a, final Set<String> sel,
                                        final KeysSave saver, final int cat, final int sub) {
        final List<Pid> list = DataCatalog.items(cat, sub, null);
        if (list.isEmpty()) {
            Toast.makeText(a, "这一类暂时没有数据，换一类看看", Toast.LENGTH_SHORT).show();
            pickOverlaySub(a, sel, saver, cat);
            return;
        }
        String[] names = new String[list.size()];
        String[] subs = new String[list.size()];
        final boolean[] checked = new boolean[list.size()];
        for (int i = 0; i < list.size(); i++) {
            Pid p = list.get(i);
            names[i] = p.label;
            String u = p.unit == null || p.unit.length() == 0 ? "无单位" : p.unit;
            subs[i] = u + " · " + DataCatalog.sourceOf(p);
            checked[i] = sel.contains(p.key);
        }
        String title = DataCatalog.CAT_NAMES[cat] + " · " + DataCatalog.subcats(cat)[sub];
        multi(a, title, "合计已选 " + sel.size() + " 项 · 勾选要显示的",
                names, subs, checked, new Multi() {
                    @Override
                    public void onSave(boolean[] on) {
                        applyPicks(sel, list, on);
                        // 用户允许一项都不选：清空后悬浮栏只剩时间/状态圆点
                        if (saver != null) saver.onSave(new ArrayList<String>(sel));
                    }
                }, new Runnable() {
                    @Override
                    public void run() {
                        // 「上一步」先把这一页勾过的存回总集合，再去小类页
                        applyPicks(sel, list, checked);
                        pickOverlaySub(a, sel, saver, cat);
                    }
                }, true, clearOverlayAll(a, sel, saver, new Runnable() {
                    @Override
                    public void run() {
                        pickOverlayItem(a, sel, saver, cat, sub);
                    }
                }));
    }

    /** 把这一页的勾选合进总集合：勾上的补进来，取消的删掉。 */
    private static void applyPicks(Set<String> sel, List<Pid> list, boolean[] on) {
        for (int i = 0; i < list.size() && i < on.length; i++) {
            if (on[i]) sel.add(list.get(i).key);
            else sel.remove(list.get(i).key);
        }
    }

    /** 多选项直接替换列表（用于「只看已选」这类切换，暂未用到）。 */
    public static void refreshRow(Activity a, TextView row, boolean on) {
        paint(a, row, on);
    }

    /** 可滚动的长文本（日志之类）。 */
    public static void scrollText(Activity a, String title, String text, String okText) {
        if (a == null || a.isFinishing()) return;
        final Dialog dlg = new Dialog(a);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout card = card(a);
        card.addView(head(a, title, null));

        TextView body = new TextView(a);
        body.setText(text == null || text.length() == 0 ? "暂无内容" : text);
        body.setTextColor(Theme.label);
        body.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        body.setTypeface(android.graphics.Typeface.MONOSPACE);
        body.setTextIsSelectable(true);
        body.setPadding(dp(a, 14), dp(a, 10), dp(a, 14), dp(a, 10));
        GradientDrawable g = new GradientDrawable();
        g.setColor(Theme.cardAlt);
        g.setCornerRadius(dp(a, 12));
        body.setBackground(g);

        ScrollView sv = new ScrollView(a);
        sv.setVerticalScrollBarEnabled(false);
        sv.addView(body);
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        sp.leftMargin = dp(a, 16);
        sp.rightMargin = dp(a, 16);
        card.addView(sv, sp);

        card.addView(footer(a, null, okText == null ? "完成" : okText, null,
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        dlg.dismiss();
                    }
                }));
        show(a, dlg, card, (int) (a.getResources().getDisplayMetrics().heightPixels * 0.66f));
    }

    // ---------------- 信息 / 确认 ----------------

    public static void info(Activity a, String title, String message, String okText) {
        if (a == null || a.isFinishing()) return;
        final Dialog dlg = new Dialog(a);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dlg.setCanceledOnTouchOutside(true);
        LinearLayout card = card(a);
        card.setPadding(dp(a, 20), dp(a, 20), dp(a, 20), dp(a, 16));

        // 标题行：左边一个强调色圆标，右边标题。以前只有一行标题 + 一条说明，
        // 弹窗却被撑到 300dp 高，下面一大片空白，看着像没加载完。
        LinearLayout titleRow = new LinearLayout(a);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);

        TextView badge = new TextView(a);
        badge.setText("!");
        badge.setTextColor(Theme.accent);
        badge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 19);
        badge.setTypeface(Typeface.DEFAULT_BOLD);
        badge.setGravity(Gravity.CENTER);
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.OVAL);
        bg.setColor(tint(Theme.accent, 0.16f));
        bg.setStroke(dp(a, 1), tint(Theme.accent, 0.5f));
        badge.setBackground(bg);
        titleRow.addView(badge, new LinearLayout.LayoutParams(dp(a, 38), dp(a, 38)));

        TextView t = new TextView(a);
        t.setText(title == null ? "" : title);
        t.setTextColor(Theme.text);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setLineSpacing(dp(a, 2), 1f);
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tp.leftMargin = dp(a, 12);
        titleRow.addView(t, tp);
        card.addView(titleRow);

        TextView body = new TextView(a);
        body.setText(message == null ? "" : message);
        body.setTextColor(Theme.label);
        body.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        body.setLineSpacing(dp(a, 5), 1f);
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bp.topMargin = dp(a, 14);
        card.addView(body, bp);

        LinearLayout bar = new LinearLayout(a);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        bar.addView(btn(a, okText == null ? "知道了" : okText, true,
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        dlg.dismiss();
                    }
                }), new LinearLayout.LayoutParams(dp(a, 96), dp(a, 40)));
        LinearLayout.LayoutParams fp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        fp.topMargin = dp(a, 18);
        card.addView(bar, fp);

        showWrap(a, dlg, card, 360);
    }

    /**
     * 确认弹窗：标题 + 一句说明 + 底部「取消 / 确认」，高度随内容走。
     * 不走 choose()——那个会把选项列表和底栏的取消都渲染出来，
     * 列表里若再放一个「取消」项就会出现两个取消，还会留一大片空白。
     */
    public static void confirm(final Activity a, String title, String message,
                               String cancelText, String okText, final Runnable onOk) {
        if (a == null || a.isFinishing()) return;
        final Dialog dlg = new Dialog(a);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dlg.setCanceledOnTouchOutside(true);
        LinearLayout card = card(a);
        card.setPadding(dp(a, 20), dp(a, 20), dp(a, 20), dp(a, 16));

        LinearLayout titleRow = new LinearLayout(a);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);

        TextView badge = new TextView(a);
        badge.setText("?");
        badge.setTextColor(Theme.accent);
        badge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 19);
        badge.setTypeface(Typeface.DEFAULT_BOLD);
        badge.setGravity(Gravity.CENTER);
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.OVAL);
        bg.setColor(tint(Theme.accent, 0.16f));
        bg.setStroke(dp(a, 1), tint(Theme.accent, 0.5f));
        badge.setBackground(bg);
        titleRow.addView(badge, new LinearLayout.LayoutParams(dp(a, 38), dp(a, 38)));

        TextView t = new TextView(a);
        t.setText(title == null ? "" : title);
        t.setTextColor(Theme.text);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setLineSpacing(dp(a, 2), 1f);
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tp.leftMargin = dp(a, 12);
        titleRow.addView(t, tp);
        card.addView(titleRow);

        TextView body = new TextView(a);
        body.setText(message == null ? "" : message);
        body.setTextColor(Theme.label);
        body.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        body.setLineSpacing(dp(a, 5), 1f);
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bp.topMargin = dp(a, 14);
        card.addView(body, bp);

        View bar = footer(a, cancelText == null ? "取消" : cancelText,
                okText == null ? "确认" : okText,
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        dlg.dismiss();
                    }
                },
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        dlg.dismiss();
                        if (onOk != null) onOk.run();
                    }
                });
        LinearLayout.LayoutParams fp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        fp.topMargin = dp(a, 14);
        card.addView(bar, fp);

        showWrap(a, dlg, card, 360);
    }

    // ---------------- 组件 ----------------

    /**
     * 弹窗总高度（像素）：标题 + 可选搜索框 + 列表 + 按钮，不超过屏幕 82%。
     * 列表只按可视项数算，超出的滚动看，避免弹窗顶出屏幕。
     */
    private static int heightPx(Activity a, int count, boolean twoLine, boolean search) {
        int sh = a.getResources().getDisplayMetrics().heightPixels;
        int want = dp(a, 52) + (search ? dp(a, 50) : 0) + dp(a, 54)
                + Math.max(dp(a, 100), count * dp(a, twoLine ? 62 : 48));
        int max = (int) (sh * 0.92f) - dp(a, 8);
        return Math.max(dp(a, 220), Math.min(want, max));
    }

    private static void show(Activity a, Dialog dlg, View card, int heightPx) {
        show(a, dlg, card, heightPx, 460);
    }

    /**
     * 信息类弹窗：宽度固定、高度随内容，不再给一个 300dp 的固定高度留出一大片空白；
     * 点弹窗外面也能关掉。
     */
    private static void showWrap(Activity a, Dialog dlg, View card, int maxWidthDp) {
        dlg.setContentView(card);
        Window w = dlg.getWindow();
        int sw = a.getResources().getDisplayMetrics().widthPixels;
        int wantW = Math.min(sw - dp(a, 48), dp(a, maxWidthDp));
        if (wantW < dp(a, 240)) wantW = Math.min(sw, dp(a, 240));
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            WindowManager.LayoutParams lp = w.getAttributes();
            lp.dimAmount = 0.62f;
            lp.width = wantW;
            lp.height = ViewGroup.LayoutParams.WRAP_CONTENT;
            w.setAttributes(lp);
        }
        try {
            dlg.show();
        } catch (Exception ignored) {
            return;
        }
        Window w2 = dlg.getWindow();
        if (w2 != null) {
            w2.setLayout(wantW, ViewGroup.LayoutParams.WRAP_CONTENT);
        }
    }

    /**
     * @param maxWidthDp 弹窗最大宽度（dp）。品牌这类名字长的列表传大一点，
     *                   手机屏不够时自动贴边留 24dp。
     */
    private static void show(Activity a, Dialog dlg, View card, int heightPx, int maxWidthDp) {
        dlg.setContentView(card);
        Window w = dlg.getWindow();
        int sw = a.getResources().getDisplayMetrics().widthPixels;
        int wantW = Math.min(sw - dp(a, 24), dp(a, maxWidthDp));
        if (wantW < dp(a, 240)) wantW = Math.min(sw, dp(a, 240));
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
            WindowManager.LayoutParams lp = w.getAttributes();
            lp.dimAmount = 0.62f;
            lp.width = wantW;
            lp.height = heightPx;
            w.setAttributes(lp);
        }
        try {
            dlg.show();
        } catch (Exception ignored) {
            return;
        }
        Window w2 = dlg.getWindow();
        if (w2 != null) {
            w2.setLayout(wantW, heightPx);
        }
    }

    private static LinearLayout card(Activity a) {
        LinearLayout c = new LinearLayout(a);
        c.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable g = new GradientDrawable();
        g.setColor(Theme.card);
        g.setCornerRadius(dp(a, 18));
        g.setStroke(dp(a, 1), Theme.stroke);
        c.setBackground(g);
        c.setPadding(0, dp(a, 6), 0, 0);
        return c;
    }

    private static View head(Activity a, String title, String subtitle) {
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(a, 20), dp(a, 14), dp(a, 20), dp(a, 10));

        TextView t = new TextView(a);
        t.setText(title == null ? "" : title);
        t.setTextColor(Theme.text);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        box.addView(t);

        if (subtitle != null && subtitle.length() > 0) {
            TextView s = new TextView(a);
            s.setText(subtitle);
            s.setTextColor(Theme.dim);
            s.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            sp.topMargin = dp(a, 4);
            box.addView(s, sp);
        }
        return box;
    }

    private static TextView item(Activity a, String text, String sub, boolean on) {
        TextView row = new TextView(a);
        if (sub == null || sub.length() == 0) {
            row.setText(text);
            row.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        } else {
            android.text.SpannableStringBuilder sb = new android.text.SpannableStringBuilder();
            sb.append(text);
            sb.setSpan(new android.text.style.ForegroundColorSpan(on ? Theme.accent : Theme.text),
                    0, sb.length(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            sb.append('\n');
            int st = sb.length();
            sb.append(sub);
            sb.setSpan(new android.text.style.ForegroundColorSpan(Theme.dim), st, sb.length(),
                    android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            sb.setSpan(new android.text.style.RelativeSizeSpan(0.86f), st, sb.length(),
                    android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            row.setText(sb);
            row.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        }
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(a, 20), dp(a, 11), dp(a, 20), dp(a, 11));
        row.setLineSpacing(dp(a, 3), 1f);
        row.setEllipsize(TextUtils.TruncateAt.END);
        row.setMaxLines(sub == null || sub.length() == 0 ? 1 : 2);
        paint(a, row, on);
        return row;
    }

    private static void paint(Activity a, TextView row, boolean on) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(on ? tint(Theme.accent, 0.14f) : Color.TRANSPARENT);
        g.setCornerRadius(dp(a, 10));
        if (on) g.setStroke(dp(a, 1), tint(Theme.accent, 0.55f));
        row.setBackground(g);

        CharSequence text = row.getText();
        if (text instanceof android.text.Spannable) {
            // 双行项：第一个前景色 span 是标题，跟着选中态改
            android.text.Spannable sp = (android.text.Spannable) text;
            android.text.style.ForegroundColorSpan[] spans = sp.getSpans(0, sp.length(),
                    android.text.style.ForegroundColorSpan.class);
            if (spans.length > 0) {
                int st = sp.getSpanStart(spans[0]);
                int en = sp.getSpanEnd(spans[0]);
                sp.setSpan(new android.text.style.ForegroundColorSpan(on ? Theme.accent : Theme.text),
                        st, en, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                row.setText(sp);
            }
        } else {
            row.setTextColor(on ? Theme.accent : Theme.text);
        }
    }

    /** 给颜色加透明度，用来做选中底色。 */
    private static int tint(int color, float alpha) {
        int a = Math.round(255 * alpha);
        return (a << 24) | (color & 0x00FFFFFF);
    }

    private static View footer(Activity a, String cancel, String ok,
                               View.OnClickListener onCancel, View.OnClickListener onOk) {
        return footer(a, null, null, cancel, onCancel, ok, onOk);
    }

    /**
     * 底栏：左边「上一步」（可空），右边「取消 / 确定」。
     * 中间用一条弹性空隙把两边撑开，只有 back 存在时才加，原来右对齐的样子不变。
     */
    private static View footer(Activity a, String back, View.OnClickListener onBack,
                               String cancel, View.OnClickListener onCancel,
                               String ok, View.OnClickListener onOk) {
        LinearLayout bar = new LinearLayout(a);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(a, 12), dp(a, 8), dp(a, 12), dp(a, 12));

        if (back != null) {
            bar.addView(btn(a, back, false, onBack), btnLp(a, false));
            View gap = new View(a);
            bar.addView(gap, new LinearLayout.LayoutParams(0, 1, 1f));
        }
        if (cancel != null) {
            bar.addView(btn(a, cancel, false, onCancel), btnLp(a, back != null || ok != null));
        }
        if (ok != null) {
            bar.addView(btn(a, ok, true, onOk), btnLp(a, cancel != null));
        }
        return bar;
    }

    /**
     * 底栏加强版：最左边还能放一个「全部清除」按钮（带按压明暗反馈），
     * 后面依次是「上一步」和右边的「取消 / 保存」。给悬浮栏选数据用。
     */
    private static View footer(final Activity a, String clear, View.OnClickListener onClear,
                               String back, View.OnClickListener onBack,
                               String cancel, View.OnClickListener onCancel,
                               String ok, View.OnClickListener onOk) {
        if (clear == null) {
            return footer(a, back, onBack, cancel, onCancel, ok, onOk);
        }
        LinearLayout bar = new LinearLayout(a);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(a, 10), dp(a, 8), dp(a, 10), dp(a, 12));

        TextView clearBtn = btn(a, clear, false, onClear);
        // 跟「取消」完全同款：同样的 84dp 宽、圆角、底色和描边，
        // 只把按下去时的底色压暗一档，给一个明确的按压反馈。
        GradientDrawable idle = new GradientDrawable();
        idle.setCornerRadius(dp(a, 19));
        idle.setColor(Theme.btnBg);
        idle.setStroke(dp(a, 1), Theme.stroke);
        GradientDrawable down = new GradientDrawable();
        down.setCornerRadius(dp(a, 19));
        down.setColor(tint(Theme.btnBg, 0.55f));
        down.setStroke(dp(a, 1), Theme.stroke);
        android.graphics.drawable.StateListDrawable state =
                new android.graphics.drawable.StateListDrawable();
        state.addState(new int[]{android.R.attr.state_pressed}, down);
        state.addState(new int[]{}, idle);
        clearBtn.setBackground(state);
        bar.addView(clearBtn, btnLp(a, false));

        View gap = new View(a);
        bar.addView(gap, new LinearLayout.LayoutParams(0, 1, 1f));

        if (back != null) {
            bar.addView(btn(a, back, false, onBack), btnLp(a, false));
        }
        if (cancel != null) {
            bar.addView(btn(a, cancel, false, onCancel), btnLp(a, back != null || ok != null));
        }
        if (ok != null) {
            bar.addView(btn(a, ok, true, onOk), btnLp(a, cancel != null));
        }
        return bar;
    }

    private static LinearLayout.LayoutParams btnLp(Activity a, boolean leftGap) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(a, 84), dp(a, 38));
        if (leftGap) lp.leftMargin = dp(a, 8);
        return lp;
    }

    private static TextView btn(Activity a, String text, boolean primary, View.OnClickListener click) {
        TextView t = new TextView(a);
        t.setText(text);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setGravity(Gravity.CENTER);
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(a, 19));
        if (primary) {
            g.setColor(Theme.accent);
            t.setTextColor(0xFF04211D);
        } else {
            g.setColor(Theme.btnBg);
            g.setStroke(dp(a, 1), Theme.stroke);
            t.setTextColor(Theme.label);
        }
        t.setBackground(g);
        t.setOnClickListener(click);
        return t;
    }

    /** 搜索框：输入时按关键字过滤列表里的行。 */
    private static EditText searchBox(final Activity a, final LinearLayout list, final String[] items) {
        final EditText e = new EditText(a);
        e.setHint("输入关键字筛选");
        e.setTextColor(Theme.text);
        e.setHintTextColor(Theme.dim);
        e.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        e.setSingleLine(true);
        e.setPadding(dp(a, 14), dp(a, 8), dp(a, 14), dp(a, 8));
        GradientDrawable g = new GradientDrawable();
        g.setColor(Theme.cardAlt);
        g.setCornerRadius(dp(a, 18));
        g.setStroke(dp(a, 1), Theme.stroke);
        e.setBackground(g);
        e.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int st, int c, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int st, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                String q = s.toString().trim().toLowerCase();
                // list 里子 View 顺序与 items 一一对应
                for (int i = 0; i < list.getChildCount() && i < items.length; i++) {
                    View v = list.getChildAt(i);
                    boolean hit = q.length() == 0
                            || items[i].toLowerCase().contains(q);
                    v.setVisibility(hit ? View.VISIBLE : View.GONE);
                }
            }
        });
        return e;
    }

    private static LinearLayout.LayoutParams matchWrap(Activity a, int top) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(a, top);
        lp.leftMargin = dp(a, 20);
        lp.rightMargin = dp(a, 20);
        return lp;
    }

    private static int dp(Activity a, int v) {
        return Math.round(v * a.getResources().getDisplayMetrics().density);
    }
}
