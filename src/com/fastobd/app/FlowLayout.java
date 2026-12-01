package com.fastobd.app;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;

/**
 * 简易流式布局：一行放不下自动换行。
 * 悬浮栏用它承载任意数量的参数项，窗口宽度不会超出屏幕；
 * 底部工具栏也用它，窗口一窄按钮就折到下一行，不会被挤出屏幕。
 */
public class FlowLayout extends ViewGroup {

    private int gapX;
    private int gapY;
    private int maxWidthPx = 0;
    private int minWidthPx = 0;
    private boolean justifyRows = false;
    /** 弹性空隙：一行放得下时，把剩余宽度全给它（底部栏用它把按钮推到右边）。 */
    private View flexView;
    /** 内容在行内的水平对齐：0 靠左 / 1 居中 / 2 靠右。整屏悬浮栏靠它让开状态栏图标。 */
    private int rowAlign = 0;
    /** 悬浮栏专用：真实屏幕宽度。窗口是 wrap_content，测完一次后系统会拿上一帧宽度当上限，
     *  这里改用真实屏宽做换行基准，条才能继续变宽。普通容器保持 0，按父容器给的上限走。 */
    private int screenWidthPx = 0;
    /** 竖向模式：每个子 View 独占一行（悬浮栏「每行一个数据」）。 */
    private boolean vertical = false;

    public FlowLayout(Context context) {
        super(context);
    }

    /** 横向 = 流式排一行；竖向 = 每个子 View 独占一行。 */
    public void setVertical(boolean on) {
        if (vertical == on) return;
        vertical = on;
        requestLayout();
    }

    public boolean isVertical() {
        return vertical;
    }

    public void setGap(int x, int y) {
        this.gapX = x;
        this.gapY = y;
    }

    /** 一行没铺满时把剩余空间平均分到各项之间（多行时用，底部工具栏用）。 */
    public void setJustifyRows(boolean on) {
        this.justifyRows = on;
        requestLayout();
    }

    /** 设一个「弹性空隙」子 View：整块能排成一行时，多余宽度全部塞给它。 */
    public void setFlexView(View v) {
        this.flexView = v;
        requestLayout();
    }

    /** 行内水平对齐：0 靠左 / 1 居中 / 2 靠右（每行都按这个对齐）。 */
    public void setRowAlign(int align) {
        if (align < 0) align = 0;
        if (align > 2) align = 2;
        if (rowAlign == align) return;
        rowAlign = align;
        requestLayout();
    }

    /** 限制整块宽度上限（px），0 表示不限制。悬浮栏用它实现「宽度百分比」。 */
    public void setMaxWidthPx(int px) {
        this.maxWidthPx = px;
        requestLayout();
    }

    /** 强制整块宽度下限（px），0 表示按内容自适应。悬浮栏用它撑满窗口宽度。 */
    public void setMinWidthPx(int px) {
        this.minWidthPx = px;
        requestLayout();
    }

    public void setScreenWidthPx(int px) {
        this.screenWidthPx = px;
        requestLayout();
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        if (vertical) {
            measureVertical(widthMeasureSpec);
            return;
        }
        int mode = MeasureSpec.getMode(widthMeasureSpec);
        int specSize = MeasureSpec.getSize(widthMeasureSpec);
        int widthLimit = screenWidthPx > 0 ? screenWidthPx : specSize;
        if (maxWidthPx > 0) widthLimit = Math.min(widthLimit, maxWidthPx);
        int available = Math.max(0, widthLimit - getPaddingLeft() - getPaddingRight());
        int x = 0;
        int y = 0;
        int rowH = 0;
        int maxRow = 0;
        for (int i = 0; i < getChildCount(); i++) {
            View child = getChildAt(i);
            if (child.getVisibility() == GONE) continue;
            measureChild(child, available);
            int cw = child.getMeasuredWidth();
            int ch = child.getMeasuredHeight();
            if (x > 0 && x + cw > available) {
                maxRow = Math.max(maxRow, x - gapX);
                y += rowH + gapY;
                x = 0;
                rowH = 0;
            }
            x += cw + gapX;
            rowH = Math.max(rowH, ch);
        }
        maxRow = Math.max(maxRow, Math.max(0, x - gapX));
        int desiredW = Math.max(maxRow + getPaddingLeft() + getPaddingRight(), minWidthPx);
        int desiredH = y + rowH + getPaddingTop() + getPaddingBottom();

        // 悬浮栏：宽度恒等于屏宽（不随内容收缩）；普通容器照父容器的 spec 走。
        int w = screenWidthPx > 0 ? screenWidthPx : desiredW;
        if (screenWidthPx <= 0) {
            // 普通容器（底部工具栏）：不能超出父容器给的上限。
            // 悬浮栏走真实屏宽，不套这条，否则窗口一旦变窄就再也长不回去。
            if (mode == MeasureSpec.EXACTLY) w = specSize;
            else if (mode == MeasureSpec.AT_MOST) w = Math.min(w, specSize);
        }
        setMeasuredDimension(w, desiredH);
    }

    /** 竖向：每个孩子一行，取最宽的那个作为整块宽度（再受窗口宽度约束）。 */
    private void measureVertical(int widthMeasureSpec) {
        int mode = MeasureSpec.getMode(widthMeasureSpec);
        int specSize = MeasureSpec.getSize(widthMeasureSpec);
        int widthLimit = screenWidthPx > 0 ? screenWidthPx : specSize;
        if (maxWidthPx > 0) widthLimit = Math.min(widthLimit, maxWidthPx);
        int available = Math.max(0, widthLimit - getPaddingLeft() - getPaddingRight());
        int maxChildW = 0;
        int totalH = 0;
        int rows = 0;
        for (int i = 0; i < getChildCount(); i++) {
            View child = getChildAt(i);
            if (child.getVisibility() == GONE) continue;
            measureChild(child, available);
            maxChildW = Math.max(maxChildW, child.getMeasuredWidth());
            totalH += child.getMeasuredHeight();
            rows++;
        }
        if (rows > 1) totalH += gapY * (rows - 1);
        int desiredW = Math.max(maxChildW + getPaddingLeft() + getPaddingRight(), minWidthPx);
        int w = screenWidthPx > 0 ? screenWidthPx : desiredW;
        if (screenWidthPx <= 0) {
            if (mode == MeasureSpec.EXACTLY) w = specSize;
            else if (mode == MeasureSpec.AT_MOST) w = Math.min(w, specSize);
        }
        setMeasuredDimension(w, totalH + getPaddingTop() + getPaddingBottom());
    }

    /** 子 View 自带固定宽高（如 dp(28) 的胶囊按钮）时按固定值测，否则按内容测。 */
    private void measureChild(View child, int available) {
        ViewGroup.LayoutParams lp = child.getLayoutParams();
        // width/height >= 0 是写死的像素值（注意 0 也算，弹性空隙就是 0 宽），
        // MATCH_PARENT(-1) / WRAP_CONTENT(-2) 才按内容测。
        int widthSpec = lp != null && lp.width >= 0
                ? MeasureSpec.makeMeasureSpec(lp.width, MeasureSpec.EXACTLY)
                : MeasureSpec.makeMeasureSpec(available, MeasureSpec.AT_MOST);
        int heightSpec = lp != null && lp.height >= 0
                ? MeasureSpec.makeMeasureSpec(lp.height, MeasureSpec.EXACTLY)
                : MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED);
        child.measure(widthSpec, heightSpec);
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        if (vertical) {
            layoutVertical();
            return;
        }
        int n = getChildCount();
        int available = Math.max(0, getWidth() - getPaddingLeft() - getPaddingRight());
        int[] starts = new int[n + 1];
        int[] ends = new int[n + 1];
        int[] tops = new int[n + 1];
        int[] heights = new int[n + 1];
        int rows = 0;
        int x = getPaddingLeft();
        int rowH = 0;
        int rowStart = 0;
        int rowTop = getPaddingTop();
        for (int i = 0; i < n; i++) {
            View child = getChildAt(i);
            if (child.getVisibility() == GONE) continue;
            int cw = child.getMeasuredWidth();
            int ch = child.getMeasuredHeight();
            if (x > getPaddingLeft() && x - getPaddingLeft() + cw > available) {
                starts[rows] = rowStart;
                ends[rows] = i;
                tops[rows] = rowTop;
                heights[rows] = rowH;
                rows++;
                rowTop += rowH + gapY;
                rowStart = i;
                rowH = 0;
                x = getPaddingLeft();
            }
            x += cw + gapX;
            rowH = Math.max(rowH, ch);
        }
        starts[rows] = rowStart;
        ends[rows] = n;
        tops[rows] = rowTop;
        heights[rows] = rowH;
        rows++;

        boolean oneRow = rows == 1;
        for (int i = 0; i < rows; i++) {
            layoutRow(starts[i], ends[i], tops[i], heights[i], available, oneRow);
        }
    }

    /** 竖向：每个孩子独占一行，水平方向按 rowAlign 对齐。 */
    private void layoutVertical() {
        int available = Math.max(0, getWidth() - getPaddingLeft() - getPaddingRight());
        int y = getPaddingTop();
        for (int i = 0; i < getChildCount(); i++) {
            View child = getChildAt(i);
            if (child.getVisibility() == GONE) continue;
            int cw = child.getMeasuredWidth();
            int ch = child.getMeasuredHeight();
            int x = getPaddingLeft();
            if (rowAlign != 0 && cw < available) {
                int slack = available - cw;
                x += rowAlign == 2 ? slack : slack / 2;
            }
            child.layout(x, y, x + cw, y + ch);
            y += ch + gapY;
        }
    }

    /** 逐行摆放：行内垂直居中；一行时多余宽度给弹性空隙，多行时分到各项之间。 */
    private void layoutRow(int from, int to, int top, int rowH, int available, boolean oneRow) {
        int count = 0;
        int contentW = 0;
        boolean flexInRow = false;
        for (int i = from; i < to; i++) {
            View child = getChildAt(i);
            if (child.getVisibility() == GONE) continue;
            count++;
            contentW += child.getMeasuredWidth();
            if (child == flexView) flexInRow = true;
        }
        if (count == 0) return;

        int step = gapX;
        int flexExtra = 0;
        /** 均分除不尽的零头，前几个间隙各多摊 1px，右端才能和上一行严丝合缝。 */
        int stepCarry = 0;
        if (count > 1) {
            int natural = contentW + gapX * (count - 1);
            if (natural < available) {
                int slack = available - natural;
                if (oneRow && flexInRow) {
                    flexExtra = slack;                                  // 一行：空白全给弹性空隙
                } else if (justifyRows) {
                    // 空白别超过内容的八成：四五个胶囊被扯得满屏乱飞更难看，
                    // 这种「收尾行」保持靠左，上面几行照样两端对齐。
                    if (slack * 5 <= contentW * 4) {
                        step = gapX + slack / (count - 1);
                        stepCarry = slack % (count - 1);
                    }
                }
            }
        }

        int x = getPaddingLeft();
        if (rowAlign != 0 && !flexInRow) {
            int rowW = contentW + gapX * (count - 1);
            int slack = available - rowW;
            if (slack > 0) x += rowAlign == 2 ? slack : slack / 2;
        }
        int carryLeft = stepCarry;
        for (int i = from; i < to; i++) {
            View child = getChildAt(i);
            if (child.getVisibility() == GONE) continue;
            int cw = child.getMeasuredWidth() + (child == flexView ? flexExtra : 0);
            int ch = child.getMeasuredHeight();
            int childTop = top + Math.max(0, (rowH - ch) / 2);
            child.layout(x, childTop, x + cw, childTop + ch);
            int add = step;
            if (carryLeft > 0) {
                add++;
                carryLeft--;
            }
            x += cw + add;
        }
    }
}
