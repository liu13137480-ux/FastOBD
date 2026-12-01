package com.fastobd.app;

/**
 * 一条 CAN 帧。定长数据放数组里反复用，避免每秒几百帧把 GC 拖死。
 * t 是「会话开始后多少毫秒」，不是墙上时间——ELM327 给不了硬件时间戳，
 * 这里只在数据到达时打点，精度就是蓝牙那点抖动的量级。
 */
public final class CanFrame {

    /** CAN ID：11 位最大 0x7FF，29 位最大 0x1FFFFFFF。 */
    public int id;
    /** 29 位扩展帧。 */
    public boolean ext;
    /** 数据长度 0~8。 */
    public int dlc;
    /** 数据字节，只有前 dlc 个有效。 */
    public final byte[] data = new byte[8];
    /** 到达时刻（会话内毫秒）。 */
    public long t;

    public void set(int id, boolean ext, int dlc, byte[] src, int off, int len, long t) {
        this.id = id;
        this.ext = ext;
        this.dlc = dlc;
        int n = Math.min(8, Math.min(len, dlc));
        for (int i = 0; i < n; i++) data[i] = src[off + i];
        for (int i = n; i < 8; i++) data[i] = 0;
        this.t = t;
    }

    public String idHex() {
        return ext ? String.format(java.util.Locale.US, "%08X", id)
                : String.format(java.util.Locale.US, "%03X", id);
    }

    /** "21 04 7F 00" 这种，空格分隔。 */
    public String dataHex() {
        StringBuilder sb = new StringBuilder(dlc * 3);
        for (int i = 0; i < dlc; i++) {
            if (i > 0) sb.append(' ');
            sb.append(String.format(java.util.Locale.US, "%02X", data[i] & 0xFF));
        }
        return sb.toString();
    }
}
