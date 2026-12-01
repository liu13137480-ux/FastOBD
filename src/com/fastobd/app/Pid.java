package com.fastobd.app;

import java.util.Locale;

/**
 * 单个可读数据项的定义与解码。
 * 支持两种协议模式：
 * <ul>
 *   <li>Mode 01（标准 OBD-II，key 形如 010C，应答头 410C）</li>
 *   <li>Mode 22（UDS 读数据，key 形如 22F40D，应答头 62F40D），新能源三电参数走这条</li>
 * </ul>
 */
public final class Pid {

    // 解码公式
    public static final int K_RAW = 0;          // A
    public static final int K_PCT = 1;          // A*100/255
    public static final int K_TEMP = 2;         // A-40
    public static final int K_RPM = 3;          // (A*256+B)/4
    public static final int K_TRIM = 4;         // (A-128)*100/128
    public static final int K_TIMING = 5;       // A/2-64
    public static final int K_MAF = 6;          // (A*256+B)/100
    public static final int K_O2V = 7;          // A/200
    public static final int K_FUELPRESS = 8;    // A*3
    public static final int K_WORD = 9;         // A*256+B
    public static final int K_WORD10 = 10;      // (A*256+B)/10
    public static final int K_WORD100 = 11;     // (A*256+B)/100
    public static final int K_WORD20 = 12;      // (A*256+B)/20
    public static final int K_WORD1000 = 13;    // (A*256+B)/1000
    public static final int K_WORD4 = 14;       // signed (A*256+B)/4
    public static final int K_CAT = 15;         // (A*256+B)/10-40
    public static final int K_ABSLOAD = 16;     // (A*256+B)*100/255
    public static final int K_LAMBDA = 17;      // (A*256+B)/32768
    public static final int K_RAIL = 18;        // (A*256+B)*0.079
    public static final int K_TORQUE = 19;      // A-125
    public static final int K_EGT = 20;         // (A*256+B)/10-40
    public static final int K_ODOMETER = 21;    // (A*2^24+B*2^16+C*2^8+D)/10
    public static final int K_DPF = 22;         // (A*256+B)/100
    public static final int K_SWORD = 23;       // signed A*256+B
    public static final int K_SWORD10 = 24;     // signed (A*256+B)/10
    public static final int K_SWORD100 = 25;    // signed (A*256+B)/100
    /** 线性公式：raw * mul / div + ofs，raw 取 bytes 个字节（大端），可先做位域截取。 */
    public static final int K_LINEAR = 26;

    public static final int MODE_OBD = 0x01;
    public static final int MODE_UDS = 0x22;
    /** 虚拟项：不占总线，值由别的参数在本地算出来（如百公里油耗）。 */
    public static final int MODE_VIRTUAL = 0x7F;

    public final int mode;
    public final int pid;        // Mode 01 时为 PID；Mode 22 时为 16 位 DID
    public final String key;     // 也可直接当命令发："010C" / "22F40D"
    public final String header;  // 应答前缀："410C" / "62F40D"
    public final String label;
    public final String shortName;
    public final String unit;
    public final int bytes;
    public final int kind;
    public final float min;
    public final float max;
    public final int group;
    public final int decimals;
    public final boolean primary;
    public final int icon;

    // ---- 车型库（DriveDeck）来源的项才会用到 ----
    /** 非 null 时直接发这条命令，不再按 mode/pid 拼。 */
    public final String cmd;
    /** 该 PID 所属模块的 CAN 地址（如 7E0），空表示用默认功能寻址。 */
    public final String canHeader;
    public final float mul;
    public final float div;
    public final float ofs;
    public final int bit;
    public final int sbi;

    /** 标准 OBD-II（Mode 01）。 */
    public Pid(int pid, String label, String shortName, String unit, int bytes, int kind,
               float min, float max, int group, int decimals, boolean primary, int icon) {
        this(MODE_OBD, pid, label, shortName, unit, bytes, kind, min, max, group, decimals, primary, icon);
    }

    /**
     * 虚拟派生项：主界面能看到、能拖动，但不发任何总线命令，
     * 值由 {@code MainActivity.injectVirtual()} 用别的参数算出来。
     */
    public static Pid virtual(String key, String label, String shortName, String unit,
                              float min, float max, int group, int decimals, int icon) {
        return new Pid(key, label, shortName, unit, min, max, group, decimals, icon);
    }

    private Pid(String vkey, String label, String shortName, String unit,
                float min, float max, int group, int decimals, int icon) {
        this.mode = MODE_VIRTUAL;
        this.pid = 0;
        this.key = vkey;
        this.header = "";
        this.label = label;
        this.shortName = shortName;
        this.unit = unit;
        this.bytes = 0;
        this.kind = K_RAW;
        this.min = min;
        this.max = max;
        this.group = group;
        this.decimals = decimals;
        this.primary = false;
        this.icon = icon;
        this.cmd = null;
        this.canHeader = "";
        this.mul = 0f;
        this.div = 0f;
        this.ofs = 0f;
        this.bit = 1;
        this.sbi = 0;
    }

    public Pid(int mode, int pid, String label, String shortName, String unit, int bytes, int kind,
               float min, float max, int group, int decimals, boolean primary, int icon) {
        this.mode = mode;
        this.pid = pid;
        this.key = mode == MODE_OBD
                ? String.format(Locale.US, "01%02X", pid)
                : String.format(Locale.US, "22%04X", pid);
        this.header = mode == MODE_OBD
                ? String.format(Locale.US, "41%02X", pid)
                : String.format(Locale.US, "62%04X", pid);
        this.label = label;
        this.shortName = shortName;
        this.unit = unit;
        this.bytes = bytes;
        this.kind = kind;
        this.min = min;
        this.max = max;
        this.group = group;
        this.decimals = decimals;
        this.primary = primary;
        this.icon = icon;
        this.cmd = null;
        this.canHeader = "";
        this.mul = 0f;
        this.div = 0f;
        this.ofs = 0f;
        this.bit = 1;
        this.sbi = 0;
    }

    /**
     * 车型库（DriveDeck）里的项：任意服务 + 任意 DID，线性公式解码。
     *
     * @param cmd    完整命令，如 "010C" / "21D9" / "2211A1"
     * @param header 应答前缀，如 "410C" / "61D9" / "6211A1"
     */
    private Pid(String cmd, String canHeader, String header, String label, String shortName,
                String unit, int bytes, float mul, float div, float ofs, int bit, int sbi,
                int group, int decimals, int icon) {
        this(cmd, canHeader, null, header, label, shortName, unit, bytes, mul, div, ofs, bit, sbi,
                group, decimals, icon);
    }

    /**
     * @param keyOverride 非 null 时用它当 key。同一条命令在车型库里可能挂着好几个字段
     *                    （同一帧的第 4 / 第 6 字节、不同换算变体），key 必须能区分开，
     *                    否则按 key 去重会把它们当成同一项、只剩第一条。
     */
    private Pid(String cmd, String canHeader, String keyOverride, String header, String label,
                String shortName, String unit, int bytes, float mul, float div, float ofs,
                int bit, int sbi, int group, int decimals, int icon) {
        this.mode = Pid.MODE_UDS;
        this.pid = 0;
        this.key = keyOverride != null ? keyOverride
                : cmd + (canHeader.length() == 0 ? "" : "@" + canHeader);
        this.header = header;
        this.label = label;
        this.shortName = shortName;
        this.unit = unit;
        this.bytes = bytes;
        this.kind = K_LINEAR;
        this.min = 0f;
        this.max = 0f;
        this.group = group;
        this.decimals = decimals;
        this.primary = false;
        this.icon = icon;
        this.cmd = cmd;
        this.canHeader = canHeader;
        this.mul = mul;
        this.div = div;
        this.ofs = ofs;
        this.bit = bit;
        this.sbi = sbi;
    }

    /**
     * 由车型库的一行定义构造。命令首字节是服务号，应答前缀 = 服务号 + 0x40。
     * 名字里带 [ECM] / [TCM] 这类模块标记，取出来当显示名的前缀更直观。
     */
    public static Pid fromDd(String cmd, String canHeader, int bytes, float mul, float div,
                             float ofs, int bit, int sbi, String name, String unit,
                             int group, int icon) {
        return fromDd(cmd, canHeader, bytes, mul, div, ofs, bit, sbi, name, unit, group, icon, null);
    }

    /**
     * @param keyOverride 需要让同一条命令的多个字段共存时，传一个唯一的 key。
     */
    public static Pid fromDd(String cmd, String canHeader, int bytes, float mul, float div,
                             float ofs, int bit, int sbi, String name, String unit,
                             int group, int icon, String keyOverride) {
        String c = cmd == null ? "" : cmd.trim().toUpperCase(Locale.US).replace(" ", "");
        if (c.length() == 2) c = "01" + c;                 // 只给了 PID，补标准服务号
        String header = "";
        if (c.length() >= 4) {
            int svc;
            try {
                svc = Integer.parseInt(c.substring(0, 2), 16);
            } catch (NumberFormatException e) {
                svc = 0;
            }
            if (svc > 0) header = String.format(Locale.US, "%02X", (svc + 0x40) & 0xFF)
                    + c.substring(2);
        }
        String label = name == null ? c : name.trim();
        String shortName = shorten(label);
        int dec = 0;
        float scale = div == 0f ? mul : mul / div;
        if (scale != 0f && Math.abs(scale) < 1f) dec = 1;
        if (scale != 0f && Math.abs(scale) < 0.1f) dec = 2;
        return new Pid(c, canHeader == null ? "" : canHeader.trim().toUpperCase(Locale.US),
                keyOverride, header, label, shortName, unit == null ? "" : unit.trim(),
                Math.max(1, bytes), mul, div, ofs, bit, sbi, group, dec, icon);
    }

    /**
     * 卡片标题用的短名：去掉 [ECM] 这类模块标记和尾部括号说明。
     * 不硬截断，放不下交给 TextView 省略，至少能看出是哪一项。
     */
    private static String shorten(String s) {
        String n = s == null ? "" : s.trim();
        if (n.startsWith("[")) {
            int e = n.indexOf(']');
            if (e > 0 && e <= 10) n = n.substring(e + 1).trim();
        }
        if (n.endsWith(")") || n.endsWith("）")) {
            int i = Math.max(n.lastIndexOf('('), n.lastIndexOf('（'));
            if (i > 3) n = n.substring(0, i).trim();
        }
        if (n.length() == 0) n = s == null ? "" : s.trim();
        return n.length() > 22 ? n.substring(0, 22) : n;
    }

    public float decode(int[] b) {
        switch (kind) {
            case K_RAW:
                return b[0];
            case K_PCT:
                return b[0] * 100f / 255f;
            case K_TEMP:
                return b[0] - 40f;
            case K_RPM:
                return ((b[0] << 8) + b[1]) / 4f;
            case K_TRIM:
                return (b[0] - 128) * 100f / 128f;
            case K_TIMING:
                return b[0] / 2f - 64f;
            case K_MAF:
                return ((b[0] << 8) + b[1]) / 100f;
            case K_O2V:
                return b[0] / 200f;
            case K_FUELPRESS:
                return b[0] * 3f;
            case K_WORD:
                return (b[0] << 8) + b[1];
            case K_SWORD:
                return (short) ((b[0] << 8) + b[1]);
            case K_WORD10:
                return ((b[0] << 8) + b[1]) / 10f;
            case K_SWORD10:
                return (short) ((b[0] << 8) + b[1]) / 10f;
            case K_WORD100:
                return ((b[0] << 8) + b[1]) / 100f;
            case K_SWORD100:
                return (short) ((b[0] << 8) + b[1]) / 100f;
            case K_WORD20:
                return ((b[0] << 8) + b[1]) / 20f;
            case K_WORD1000:
                return ((b[0] << 8) + b[1]) / 1000f;
            case K_WORD4:
                return (short) ((b[0] << 8) + b[1]) / 4f;
            case K_CAT:
                return ((b[0] << 8) + b[1]) / 10f - 40f;
            case K_ABSLOAD:
                return ((b[0] << 8) + b[1]) * 100f / 255f;
            case K_LAMBDA:
                return ((b[0] << 8) + b[1]) / 32768f;
            case K_RAIL:
                return ((b[0] << 8) + b[1]) * 0.079f;
            case K_TORQUE:
                return b[0] - 125f;
            case K_EGT:
                return ((b[0] << 8) + b[1]) / 10f - 40f;
            case K_DPF:
                return ((b[0] << 8) + b[1]) / 100f;
            case K_ODOMETER:
                return (((long) b[0] << 24) + (b[1] << 16) + (b[2] << 8) + b[3]) / 10f;
            case K_LINEAR: {
                long raw = 0;
                for (int i = 0; i < b.length && i < 4; i++) raw = (raw << 8) | (b[i] & 0xFF);
                // BIT > 1 才当作位域：从 sbi 位开始取 bit 位
                if (bit > 1 && bit < 32) {
                    long mask = (1L << bit) - 1L;
                    raw = (raw >> Math.max(0, sbi)) & mask;
                }
                float scale = div == 0f ? mul : mul / div;
                return (float) raw * scale + ofs;
            }
            default:
                return b[0];
        }
    }

    /**
     * 解码值是否落在该项的合理量程内。
     * 用来挡「别人的数据被错解成自己的值」——纯油车对 22F4xx 也可能应答，
     * 按电池公式解出来就是 2355 kW / -40℃ 这类离谱数字。
     */
    public boolean inRange(float v) {
        if (Float.isNaN(v) || Float.isInfinite(v)) return false;
        if (min == 0f && max == 0f) return true;   // 车型库项没定义量程，不拦
        return v >= min - 0.5f && v <= max + 0.5f;
    }

    public String format(float v) {
        if (decimals <= 0) return String.valueOf(Math.round(v));
        return String.format(Locale.US, "%." + decimals + "f", v);
    }
}
