package com.fastobd.app;

import java.util.Locale;

/**
 * 一个 CAN ID 的汇总统计：最新数据、周期、计数、变化情况、备注。
 *
 * <p>周期只能粗算：ELM327 没有硬件时间戳，时间是按「这一行从串口读出来」的时刻打的，
 * 蓝牙链路的排队抖动本身就有 10~30ms。所以这里用滑动平均 + 最近一个间隔，
 * 显示时默认取平均；精确抖动分析这硬件做不到，也不该假装做得到。</p>
 */
public final class CanIdStat {

    public final int id;
    public final boolean ext;

    public int dlc;
    /** 最新一帧的数据。 */
    public final byte[] data = new byte[8];
    /** 上一帧的数据，用来算哪些字节变了。 */
    public final byte[] prev = new byte[8];

    /** 本帧相对上一帧变了的字节，bit n = 第 n 个字节。 */
    public int changedMask;
    /** 最近一次「有字节变化」的时刻。 */
    public long changedAt = -1;

    public long firstAt;
    public long lastAt;
    /** 累计帧数 / 累计变化次数。 */
    public int count;
    public int changes;

    /** 新出现的 ID：到这个时刻之前整行高亮。 */
    public long newUntil;

    /** 最近一个间隔（ms），以及平均 / 最小 / 最大。 */
    public long lastGap;
    public long avgGap;
    public long minGap = Long.MAX_VALUE;
    public long maxGap;

    /** 备注，用户长按自己写，跨会话保留。 */
    public String note = "";

    public CanIdStat(int id, boolean ext) {
        this.id = id;
        this.ext = ext;
    }

    public String key() {
        return ext ? "x" + Integer.toHexString(id) : Integer.toHexString(id);
    }

    /** 11 位 3 位十六进制、29 位 8 位，固定宽度便于对齐。 */
    public String idHex() {
        return ext ? String.format(Locale.US, "%08X", id)
                : String.format(Locale.US, "%03X", id);
    }

    /**
     * 收到一帧。
     *
     * @param t          会话内毫秒
     * @param freshAfter 超过这个时长没出现再回来，算「重新出现」，要高亮
     */
    public void update(CanFrame f, long t, long freshAfter) {
        if (count == 0) {
            firstAt = t;
            newUntil = t + 3000;        // 第一次见：整行亮 3 秒
        } else if (lastAt >= 0 && t - lastAt > freshAfter) {
            newUntil = t + 3000;        // 停了一阵又回来了，也当新出现
        }

        if (lastAt > 0) {
            long gap = t - lastAt;
            if (gap > 0 && gap < 60000) {
                lastGap = gap;
                avgGap = avgGap == 0 ? gap : (avgGap * 7 + gap) / 8;
                if (gap < minGap) minGap = gap;
                if (gap > maxGap) maxGap = gap;
            }
        }

        int mask = 0;
        if (count > 0 && f.dlc == dlc) {
            for (int i = 0; i < f.dlc; i++) {
                if (f.data[i] != data[i]) mask |= (1 << i);
            }
        }
        if (mask != 0) {
            changes++;
            changedAt = t;
        }
        changedMask = mask;
        System.arraycopy(data, 0, prev, 0, 8);
        System.arraycopy(f.data, 0, data, 0, 8);
        dlc = f.dlc;
        lastAt = t;
        count++;
    }

    /** 停发判定：超过 3 个周期（至少 1 秒）没来。 */
    public boolean isStale(long now) {
        if (count == 0) return false;
        long limit = Math.max(1000L, avgGap * 3);
        return now - lastAt > limit;
    }

    /** 周期文本：小于 1 秒按毫秒，超过按秒。 */
    public String periodText() {
        long p = avgGap > 0 ? avgGap : lastGap;
        if (p <= 0) return "--";
        if (p < 1000) return p + "ms";
        return String.format(Locale.US, "%.1fs", p / 1000f);
    }

    /** 变化频率：每秒变化多少次，用来判断哪个字节在动。 */
    public float changeRate(long now) {
        long span = Math.max(1, now - firstAt);
        return changes * 1000f / span;
    }
}
