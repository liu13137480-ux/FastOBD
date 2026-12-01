package com.fastobd.app;

/**
 * 一个数据格子里「图标 / 名称 / 数值 / 单位」的尺寸计算。
 *
 * <p>主界面和设置页的字号示意图共用这一套。
 * 普通模式：每一项没手动设过就按格子自动取最大，设过就用绝对 sp/dp（同一字号给所有卡片，
 * 长内容末尾省略，不再每格各缩各的）。
 * 「一致」模式：固定层级——图标/名称按标签行（36%）算小字，数值按数值行（64%）放到最大，
 * 单位是数值的 0.6；所有卡片共用这一套，长内容省略。
 */
public final class CardStyle {

    /** 最小图标（dp）。 */
    public static final int MIN_ICON_DP = 9;
    /**
     * 一致模式的固定层级比例（图标dp : 名称sp : 数值sp : 单位sp = 20 : 14 : 34 : 20）。
     *
     * <p>用户可调数值基准（Prefs.uniformValueSp），其余三项按这个比例等比缩放。
     * 关键：一致模式不再看格子宽高——预览卡小、主界面格子大，若各按几何算就永远
     * 两套字号。现在所有格子、所有预览卡都用同一个绝对字号，超长交给 TextView
     * 省略号，保证「所有数据看起来一模一样」。
     */
    public static final float UNIFORM_ICON_DP = 20f;
    public static final float UNIFORM_NAME_SP = 14f;
    public static final float UNIFORM_VALUE_SP = 34f;
    public static final float UNIFORM_UNIT_SP = 20f;

    public final int padH;
    public final int padV;
    public final int innerW;
    public final int innerH;
    public final int labelH;
    public final int valueH;
    public final int iconPx;
    public final int gapPx;
    public final float nameSp;
    public final float valueSp;
    public final float unitRatio;
    public final boolean uniform;
    /** 数值是否走「每格各自收窄」（只有自适应模式才为 true）。 */
    public final boolean autoFitValue;

    private CardStyle(int padH, int padV, int innerW, int innerH, int labelH, int valueH,
                      int iconPx, int gapPx, float nameSp, float valueSp,
                      float unitRatio, boolean uniform, boolean autoFitValue) {
        this.padH = padH;
        this.padV = padV;
        this.innerW = innerW;
        this.innerH = innerH;
        this.labelH = labelH;
        this.valueH = valueH;
        this.iconPx = iconPx;
        this.gapPx = gapPx;
        this.nameSp = nameSp;
        this.valueSp = valueSp;
        this.unitRatio = unitRatio;
        this.uniform = uniform;
        this.autoFitValue = autoFitValue;
    }

    /**
     * @param uniform 「一致」模式
     * @param iconDp 图标手动大小（dp，0 = 自适应）
     * @param nameSp 名称手动字号（sp，0 = 自适应）
     * @param valueSp 数值手动字号（sp，0 = 自适应）
     * @param unitSp 单位手动字号（sp，0 = 自适应）
     * @param uniformBaseSp 「一致」模式的数值基准 sp；0 = 用默认 34
     */
    public static CardStyle of(int cellW, int cellH, boolean uniform,
                               int iconDp, int nameSp, int valueSp, int unitSp,
                               float density, float scaledDensity) {
        return of(cellW, cellH, uniform, iconDp, nameSp, valueSp, unitSp,
                density, scaledDensity, false, 0);
    }

    /** 兼容旧调用（不带一致基准）。 */
    public static CardStyle of(int cellW, int cellH, boolean uniform,
                               int iconDp, int nameSp, int valueSp, int unitSp,
                               float density, float scaledDensity, boolean oneLine) {
        return of(cellW, cellH, uniform, iconDp, nameSp, valueSp, unitSp,
                density, scaledDensity, oneLine, 0);
    }

    /**
     * @param oneLine 单行布局（名称 | 数值 | 单位 并排，见 CardPaint#textH）。
     *
     * <p>单行没有「标签行 / 数值行」的分层，字号的天然上限只有这一行的高度。
     * 以前不分布局统一按三行算：16 格每行 2 个时格子只有 50 多像素高，
     * 切出 32% 给标签行、再压到 9sp，桌面上小到看不清——设置页里把字号
     * 调到 30sp 也没用，因为最终取的是两者的小值。
     */
    public static CardStyle of(int cellW, int cellH, boolean uniform,
                               int iconDp, int nameSp, int valueSp, int unitSp,
                               float density, float scaledDensity, boolean oneLine,
                               int uniformBaseSp) {
        if (cellW <= 0) cellW = Math.round(132 * density);
        if (cellH <= 0) cellH = Math.round(84 * density);
        int minIcon = Math.round(MIN_ICON_DP * density);
        int padH = Math.max(Math.round(4 * density), Math.round(cellW * 0.055f));
        int padV = Math.max(Math.round(3 * density), Math.round(cellH * 0.05f));
        int innerW = Math.max(Math.round(30 * density), cellW - padH * 2);
        int innerH = Math.max(Math.round(26 * density), cellH - padV * 2);

        if (oneLine) {
            // 三样并排，行高就是内高：不再切标签行，字号直接用这一行能装下的最大值。
            // 这里不套 innerH 的 26dp 下限（那是给两三行布局留底的），否则矮格子
            // 会被撑出比实际还高的行，字号反而顶出边界。
            int rowH = Math.max(Math.round(14 * density), cellH - padV * 2);
            float lineMax = rowH * 0.86f / scaledDensity;
            float value;
            float name;
            float unitRatio;
            if (uniform) {
                // 「一致」= 绝对字号，跟格子尺寸完全无关：预览卡小、主界面格子大也
                // 用同一个数，超长交给 TextView 省略号。base 可由滑块调（20:14:34:20）。
                float base = uniformBaseSp > 0 ? uniformBaseSp : UNIFORM_VALUE_SP;
                value = base;
                name = base * UNIFORM_NAME_SP / UNIFORM_VALUE_SP;
                unitRatio = UNIFORM_UNIT_SP / UNIFORM_VALUE_SP;
            } else {
                // 手动设过就用绝对值，不再按这一行的高度夹回去：用户明确要 8~150 全开放。
                value = valueSp > 0 ? valueSp : Math.max(10f, lineMax);
                name = nameSp > 0 ? nameSp : Math.max(10f, lineMax);
                unitRatio = unitSp > 0 ? unitSp / Math.max(1f, value) : 0.68f;
            }
            if (unitRatio < 0.1f) unitRatio = 0.1f;
            // 单位没手动设过时才限 2 倍；设过就按用户的绝对字号走
            if (unitSp <= 0 && unitRatio > 2f) unitRatio = 2f;
            float uniformBase = uniformBaseSp > 0 ? uniformBaseSp : UNIFORM_VALUE_SP;
            int icon = iconDp > 0 ? Math.round(iconDp * density)
                    : uniform ? Math.round(uniformBase * UNIFORM_ICON_DP
                            / UNIFORM_VALUE_SP * density)
                    : Math.max(minIcon, Math.round(rowH * 0.78f));
            return new CardStyle(padH, padV, innerW, rowH, rowH, rowH,
                    icon, Math.max(Math.round(3 * density), Math.round(rowH * 0.16f)),
                    name, value, unitRatio, uniform, valueSp <= 0);
        }

        if (uniform) {
            // 绝对字号，跟格子宽高一概无关：主界面和预览卡同一套，超长用省略号。
            // 比例 图标:名称:数值:单位 = 20:14:34:20，数值基准由滑块调。
            float base = uniformBaseSp > 0 ? uniformBaseSp : UNIFORM_VALUE_SP;
            int labelH = Math.round(innerH * 0.36f);
            int valueH = innerH - labelH;
            int gapPx = Math.max(Math.round(3 * density), Math.round(labelH * 0.18f));
            float name = base * UNIFORM_NAME_SP / UNIFORM_VALUE_SP;
            float value = base;
            int iconPx = Math.round(base * UNIFORM_ICON_DP / UNIFORM_VALUE_SP * density);
            int icon = Math.max(minIcon, iconPx);
            float unitRatio = UNIFORM_UNIT_SP / UNIFORM_VALUE_SP;
            return new CardStyle(padH, padV, innerW, innerH, labelH, valueH,
                    icon, gapPx, name, value, unitRatio, true, false);
        }

        int labelH = Math.round(innerH * 0.32f);
        if (labelH < Math.round(15 * density)) {
            labelH = Math.min(innerH - Math.round(16 * density), Math.round(15 * density));
        }
        if (labelH < 0) labelH = 0;
        int valueH = innerH - labelH;
        int gapPx = Math.max(Math.round(3 * density), Math.round(labelH * 0.18f));

        float name;
        if (nameSp > 0) {
            name = nameSp;   // 手动字号不被标签行几何夹住
        } else {
            name = Math.max(9f, Math.min(18f, labelH * 0.78f / scaledDensity));
            name = Math.max(7f, Math.min(name, labelH * 0.92f / scaledDensity));
        }
        float value;
        if (valueSp > 0) {
            value = valueSp; // 手动字号不被数值行几何夹住
        } else {
            value = Math.max(12f, valueH * 0.78f / scaledDensity);
            value = Math.max(8f, Math.min(value, valueH * 0.95f / scaledDensity));
        }

        int icon;
        if (iconDp > 0) {
            icon = Math.round(iconDp * density);  // 手动图标不被标签行/内宽夹住
        } else {
            icon = Math.max(minIcon, Math.round(labelH * 0.86f));
            icon = Math.min(icon, Math.max(minIcon, Math.round(labelH * 0.98f)));
            icon = Math.min(icon, Math.max(minIcon, Math.round(innerW * 0.30f)));
        }

        float unitRatio = unitSp > 0 ? unitSp / value : 0.44f;
        if (unitRatio < 0.1f) unitRatio = 0.1f;
        if (unitSp <= 0) {
            // 只有自适应时才按数值行限高；手动设过就按用户的绝对字号走
            float maxUnitRatio = (valueH * 0.95f / scaledDensity) / value;
            if (unitRatio > maxUnitRatio) unitRatio = maxUnitRatio;
            if (unitRatio > 2f) unitRatio = 2f;
        }

        boolean autoFit = valueSp <= 0;
        return new CardStyle(padH, padV, innerW, innerH, labelH, valueH,
                icon, gapPx, name, value, unitRatio, false, autoFit);
    }
}
