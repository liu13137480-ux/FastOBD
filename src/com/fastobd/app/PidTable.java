package com.fastobd.app;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 数据表：54 项标准 Mode 01 参数 + 24 项新能源三电参数（Mode 22）。
 * 每项都带一个图标资源，界面与悬浮栏共用同一套风格。
 */
public final class PidTable {

    public static final int G_ENGINE = 0;
    public static final int G_FUEL = 1;
    public static final int G_AIR = 2;
    public static final int G_EMIT = 3;
    public static final int G_ELEC = 4;
    public static final int G_DRIVE = 5;
    public static final int G_EV = 6;
    /** 从车型库（DriveDeck）装进来的项。 */
    public static final int G_USER = 7;
    /** 手机 / 平板自带传感器，不走总线。 */
    public static final int G_SENSOR = 8;

    public static final String[] GROUP_NAMES = {
            "发动机", "燃油", "进气", "排放", "电气", "行驶", "三电", "车型", "传感器"};

    private static final Pid[] ALL = {
            // ---------------- 发动机 ----------------
            new Pid(0x04, "发动机负荷", "负荷", "%", 1, Pid.K_PCT, 0, 100, G_ENGINE, 1, true, R.drawable.ic_pid_engine),
            new Pid(0x05, "冷却液温度", "水温", "°C", 1, Pid.K_TEMP, -40, 120, G_ENGINE, 0, true, R.drawable.ic_pid_temp),
            new Pid(0x0C, "发动机转速", "转速", "rpm", 2, Pid.K_RPM, 0, 8000, G_ENGINE, 0, true, R.drawable.ic_pid_gauge),
            new Pid(0x0E, "点火提前角", "点火", "°", 1, Pid.K_TIMING, -64, 64, G_ENGINE, 1, false, R.drawable.ic_pid_bolt),
            new Pid(0x11, "节气门位置", "节气门", "%", 1, Pid.K_PCT, 0, 100, G_ENGINE, 1, true, R.drawable.ic_pid_engine),
            new Pid(0x1F, "运行时间", "运行", "s", 2, Pid.K_WORD, 0, 65535, G_ENGINE, 0, false, R.drawable.ic_pid_gauge),
            new Pid(0x43, "绝对负荷", "绝对负荷", "%", 2, Pid.K_ABSLOAD, 0, 25700, G_ENGINE, 1, false, R.drawable.ic_pid_engine),
            new Pid(0x45, "相对节气门", "相对节气", "%", 1, Pid.K_PCT, 0, 100, G_ENGINE, 1, false, R.drawable.ic_pid_engine),
            new Pid(0x47, "节气门位置B", "节气门B", "%", 1, Pid.K_PCT, 0, 100, G_ENGINE, 1, false, R.drawable.ic_pid_engine),
            new Pid(0x4C, "节气门执行器", "执行器", "%", 1, Pid.K_PCT, 0, 100, G_ENGINE, 1, false, R.drawable.ic_pid_engine),
            new Pid(0x5C, "机油温度", "油温", "°C", 1, Pid.K_TEMP, -40, 160, G_ENGINE, 0, false, R.drawable.ic_pid_temp),
            new Pid(0x61, "需求扭矩", "需求扭矩", "%", 1, Pid.K_TORQUE, -125, 130, G_ENGINE, 0, false, R.drawable.ic_pid_torque),
            new Pid(0x62, "实际扭矩", "实际扭矩", "%", 1, Pid.K_TORQUE, -125, 130, G_ENGINE, 0, false, R.drawable.ic_pid_torque),
            new Pid(0x63, "参考扭矩", "参考扭矩", "Nm", 2, Pid.K_WORD, 0, 65535, G_ENGINE, 0, false, R.drawable.ic_pid_torque),
            new Pid(0x64, "扭矩百分比", "扭矩%", "%", 1, Pid.K_RAW, 0, 255, G_ENGINE, 1, false, R.drawable.ic_pid_torque),
            new Pid(0x67, "冷却液温度2", "水温2", "°C", 2, Pid.K_CAT, -40, 5963, G_ENGINE, 1, false, R.drawable.ic_pid_temp),
            new Pid(0x7F, "发动机总运行", "总运行", "s", 2, Pid.K_WORD, 0, 65535, G_ENGINE, 0, false, R.drawable.ic_pid_gauge),

            // ---------------- 燃油 ----------------
            new Pid(0x06, "短期燃油修正", "短修正", "%", 1, Pid.K_TRIM, -100, 100, G_FUEL, 1, true, R.drawable.ic_pid_fuel),
            new Pid(0x07, "长期燃油修正", "长修正", "%", 1, Pid.K_TRIM, -100, 100, G_FUEL, 1, false, R.drawable.ic_pid_fuel),
            new Pid(0x0A, "燃油压力", "油压", "kPa", 1, Pid.K_FUELPRESS, 0, 765, G_FUEL, 0, false, R.drawable.ic_pid_fuel),
            new Pid(0x22, "燃油轨压力", "轨压", "kPa", 2, Pid.K_RAIL, 0, 765, G_FUEL, 1, false, R.drawable.ic_pid_fuel),
            new Pid(0x23, "燃油轨表压", "轨表压", "kPa", 2, Pid.K_RAIL, 0, 765, G_FUEL, 1, false, R.drawable.ic_pid_fuel),
            new Pid(0x2F, "燃油液位", "油量", "%", 1, Pid.K_PCT, 0, 100, G_FUEL, 1, true, R.drawable.ic_pid_fuel),
            // 标准 OBD 不直接给百公里油耗，用「空气流量 ÷ 车速」在本地算；缺 MAF 或车速太低时显示 --
            Pid.virtual("FUELEFF", "百公里油耗", "油耗", "L/100km", 0, 99.9f, G_FUEL, 1, R.drawable.ic_pid_fuel),
            new Pid(0x44, "指令空燃比", "空燃比", "λ", 2, Pid.K_LAMBDA, 0, 2, G_FUEL, 3, false, R.drawable.ic_pid_fuel),
            new Pid(0x51, "燃油类型", "油品", "", 1, Pid.K_RAW, 0, 23, G_FUEL, 0, false, R.drawable.ic_pid_fuel),
            new Pid(0x5E, "燃油消耗率", "油耗", "L/h", 2, Pid.K_WORD20, 0, 3212, G_FUEL, 2, false, R.drawable.ic_pid_fuel),
            new Pid(0x6D, "燃油压力控制", "压力控制", "kPa", 2, Pid.K_WORD, 0, 65535, G_FUEL, 0, false, R.drawable.ic_pid_fuel),

            // ---------------- 进气 ----------------
            new Pid(0x0B, "进气歧管压力", "歧管压", "kPa", 1, Pid.K_RAW, 0, 255, G_AIR, 0, false, R.drawable.ic_pid_air),
            new Pid(0x0F, "进气温度", "进气温度", "°C", 1, Pid.K_TEMP, -40, 120, G_AIR, 0, true, R.drawable.ic_pid_temp),
            new Pid(0x10, "空气流量", "空气流量", "g/s", 2, Pid.K_MAF, 0, 655, G_AIR, 2, true, R.drawable.ic_pid_air),
            new Pid(0x33, "大气压", "大气压", "kPa", 1, Pid.K_RAW, 0, 255, G_AIR, 0, false, R.drawable.ic_pid_air),
            new Pid(0x46, "环境温度", "环境温度", "°C", 1, Pid.K_TEMP, -40, 120, G_AIR, 0, false, R.drawable.ic_pid_temp),
            new Pid(0x71, "大气压(柴油)", "柴大气压", "kPa", 2, Pid.K_WORD10, 0, 6553, G_AIR, 1, false, R.drawable.ic_pid_air),

            // ---------------- 排放 ----------------
            new Pid(0x14, "氧传感器1", "氧传感1", "V", 2, Pid.K_O2V, 0, 1.275f, G_EMIT, 2, false, R.drawable.ic_pid_leaf),
            new Pid(0x15, "氧传感器2", "氧传感2", "V", 2, Pid.K_O2V, 0, 1.275f, G_EMIT, 2, false, R.drawable.ic_pid_leaf),
            new Pid(0x21, "故障灯里程", "故障里程", "km", 2, Pid.K_WORD, 0, 65535, G_EMIT, 0, false, R.drawable.ic_pid_leaf),
            new Pid(0x2C, "EGR 指令", "EGR指令", "%", 1, Pid.K_PCT, 0, 100, G_EMIT, 1, false, R.drawable.ic_pid_leaf),
            new Pid(0x2D, "EGR 误差", "EGR误差", "%", 1, Pid.K_TRIM, -100, 100, G_EMIT, 1, false, R.drawable.ic_pid_leaf),
            new Pid(0x2E, "蒸发吹扫", "吹扫", "%", 1, Pid.K_PCT, 0, 100, G_EMIT, 1, false, R.drawable.ic_pid_leaf),
            new Pid(0x30, "清码后暖机", "清码暖机", "次", 1, Pid.K_RAW, 0, 255, G_EMIT, 0, false, R.drawable.ic_pid_leaf),
            new Pid(0x31, "清码后距离", "清码距离", "km", 2, Pid.K_WORD, 0, 65535, G_EMIT, 0, false, R.drawable.ic_pid_leaf),
            new Pid(0x32, "蒸发系统压力", "蒸发压力", "Pa", 2, Pid.K_WORD4, -8192, 8191, G_EMIT, 0, false, R.drawable.ic_pid_leaf),
            new Pid(0x3C, "催化器温度1", "催化1", "°C", 2, Pid.K_CAT, -40, 6513, G_EMIT, 1, false, R.drawable.ic_pid_temp),
            new Pid(0x3D, "催化器温度2", "催化2", "°C", 2, Pid.K_CAT, -40, 6513, G_EMIT, 1, false, R.drawable.ic_pid_temp),
            new Pid(0x3E, "催化器温度3", "催化3", "°C", 2, Pid.K_CAT, -40, 6513, G_EMIT, 1, false, R.drawable.ic_pid_temp),
            new Pid(0x78, "排气温度B1S1", "排温B1S1", "°C", 2, Pid.K_EGT, -40, 6513, G_EMIT, 1, false, R.drawable.ic_pid_temp),
            new Pid(0x79, "排气温度B1S2", "排温B1S2", "°C", 2, Pid.K_EGT, -40, 6513, G_EMIT, 1, false, R.drawable.ic_pid_temp),
            new Pid(0x7A, "DPF 压差", "DPF压差", "kPa", 2, Pid.K_DPF, 0, 655, G_EMIT, 2, false, R.drawable.ic_pid_leaf),
            new Pid(0x7C, "DPF 温度", "DPF温度", "°C", 2, Pid.K_EGT, -40, 6513, G_EMIT, 1, false, R.drawable.ic_pid_temp),

            // ---------------- 电气 ----------------
            new Pid(0x42, "模块电压", "电压", "V", 2, Pid.K_WORD1000, 0, 18, G_ELEC, 2, true, R.drawable.ic_pid_bolt),

            // ---------------- 行驶 ----------------
            new Pid(0x0D, "车速", "车速", "km/h", 1, Pid.K_RAW, 0, 255, G_DRIVE, 0, true, R.drawable.ic_pid_speed),
            new Pid(0x49, "加速踏板D", "踏板D", "%", 1, Pid.K_PCT, 0, 100, G_DRIVE, 1, false, R.drawable.ic_pid_speed),
            new Pid(0x4A, "加速踏板E", "踏板E", "%", 1, Pid.K_PCT, 0, 100, G_DRIVE, 1, false, R.drawable.ic_pid_speed),
            new Pid(0xA6, "里程表", "里程", "km", 4, Pid.K_ODOMETER, 0, 429496729, G_DRIVE, 1, true, R.drawable.ic_pid_gauge),

            // ---------------- 三电（新能源，Mode 22 探测） ----------------
            new Pid(0x5B, "电池寿命 SOH", "电池寿命", "%", 1, Pid.K_PCT, 0, 100, G_EV, 0, false, R.drawable.ic_pid_battery),
            new Pid(Pid.MODE_UDS, 0xF40D, "电池 SOC", "SOC", "%", 1, Pid.K_RAW, 0, 100, G_EV, 0, true, R.drawable.ic_pid_battery),
            new Pid(Pid.MODE_UDS, 0xF40E, "电池包电压", "包电压", "V", 2, Pid.K_WORD10, 0, 800, G_EV, 1, true, R.drawable.ic_pid_battery),
            new Pid(Pid.MODE_UDS, 0xF40F, "电池包电流", "包电流", "A", 2, Pid.K_SWORD10, -500, 500, G_EV, 1, true, R.drawable.ic_pid_bolt),
            new Pid(Pid.MODE_UDS, 0xF410, "电池最高温", "电池高温", "°C", 1, Pid.K_TEMP, -40, 120, G_EV, 0, true, R.drawable.ic_pid_temp),
            new Pid(Pid.MODE_UDS, 0xF411, "电池最低温", "电池低温", "°C", 1, Pid.K_TEMP, -40, 120, G_EV, 0, false, R.drawable.ic_pid_temp),
            new Pid(Pid.MODE_UDS, 0xF412, "电池健康度", "健康度", "%", 1, Pid.K_RAW, 0, 100, G_EV, 0, false, R.drawable.ic_pid_battery),
            new Pid(Pid.MODE_UDS, 0xF413, "电机转速", "电机转速", "rpm", 2, Pid.K_RPM, 0, 16000, G_EV, 0, true, R.drawable.ic_pid_motor),
            new Pid(Pid.MODE_UDS, 0xF414, "电机扭矩", "电机扭矩", "Nm", 2, Pid.K_SWORD, -500, 500, G_EV, 0, true, R.drawable.ic_pid_torque),
            new Pid(Pid.MODE_UDS, 0xF415, "电机功率", "电机功率", "kW", 2, Pid.K_SWORD10, -200, 400, G_EV, 1, true, R.drawable.ic_pid_motor),
            new Pid(Pid.MODE_UDS, 0xF416, "充电状态", "充电状态", "", 1, Pid.K_RAW, 0, 6, G_EV, 0, false, R.drawable.ic_pid_plug),
            new Pid(Pid.MODE_UDS, 0xF417, "充电电压", "充电电压", "V", 2, Pid.K_WORD10, 0, 800, G_EV, 1, false, R.drawable.ic_pid_plug),
            new Pid(Pid.MODE_UDS, 0xF418, "充电电流", "充电电流", "A", 2, Pid.K_SWORD10, -500, 500, G_EV, 1, false, R.drawable.ic_pid_plug),
            new Pid(Pid.MODE_UDS, 0xF419, "剩余充电时间", "剩余充电", "min", 1, Pid.K_RAW, 0, 600, G_EV, 0, false, R.drawable.ic_pid_plug),
            new Pid(Pid.MODE_UDS, 0xF41A, "DC-DC 输出", "DC-DC", "V", 2, Pid.K_WORD1000, 0, 16, G_EV, 2, false, R.drawable.ic_pid_bolt),
            new Pid(Pid.MODE_UDS, 0xF41B, "电池容量", "电池容量", "Ah", 2, Pid.K_WORD10, 0, 300, G_EV, 1, false, R.drawable.ic_pid_battery),
            new Pid(Pid.MODE_UDS, 0xF41C, "单体最高压", "最高单体", "mV", 2, Pid.K_WORD, 2500, 4500, G_EV, 0, false, R.drawable.ic_pid_battery),
            new Pid(Pid.MODE_UDS, 0xF41D, "单体最低压", "最低单体", "mV", 2, Pid.K_WORD, 2500, 4500, G_EV, 0, false, R.drawable.ic_pid_battery),
            new Pid(Pid.MODE_UDS, 0xF41E, "绝缘电阻", "绝缘", "kΩ", 2, Pid.K_WORD, 0, 65535, G_EV, 0, false, R.drawable.ic_pid_bolt),
            new Pid(Pid.MODE_UDS, 0xF41F, "能量回收功率", "回收功率", "kW", 2, Pid.K_SWORD10, -100, 200, G_EV, 1, false, R.drawable.ic_pid_motor),
            new Pid(Pid.MODE_UDS, 0xF420, "电机温度", "电机温度", "°C", 1, Pid.K_TEMP, -40, 160, G_EV, 0, false, R.drawable.ic_pid_temp),
            new Pid(Pid.MODE_UDS, 0xF421, "逆变器温度", "逆变器", "°C", 1, Pid.K_TEMP, -40, 160, G_EV, 0, false, R.drawable.ic_pid_temp),
            new Pid(Pid.MODE_UDS, 0xF422, "档位", "档位", "", 1, Pid.K_RAW, 0, 10, G_EV, 0, false, R.drawable.ic_pid_gauge),
            new Pid(Pid.MODE_UDS, 0xF423, "剩余续航", "续航", "km", 2, Pid.K_WORD, 0, 1000, G_EV, 0, true, R.drawable.ic_pid_gauge),

            // ---------------- 设备传感器（手机 / 平板自带，不走总线） ----------------
            // 值由 PhoneSensors 采到，MainActivity 每 400ms 灌进最后一帧。
            Pid.virtual(PhoneSensors.K_AX, "纵向加速度", "纵向加速", "m/s²", -20, 20, G_SENSOR, 2, R.drawable.ic_pid_speed),
            Pid.virtual(PhoneSensors.K_AY, "横向加速度", "横向加速", "m/s²", -20, 20, G_SENSOR, 2, R.drawable.ic_pid_speed),
            Pid.virtual(PhoneSensors.K_AZ, "垂直加速度", "垂直加速", "m/s²", -20, 20, G_SENSOR, 2, R.drawable.ic_pid_speed),
            Pid.virtual(PhoneSensors.K_GLON, "纵向 G 值", "纵向G", "G", -2, 2, G_SENSOR, 2, R.drawable.ic_pid_speed),
            Pid.virtual(PhoneSensors.K_GLAT, "侧向 G 值", "侧向G", "G", -2, 2, G_SENSOR, 2, R.drawable.ic_pid_speed),
            Pid.virtual(PhoneSensors.K_GSUM, "合成 G 值", "合成G", "G", 0, 3, G_SENSOR, 2, R.drawable.ic_pid_speed),
            Pid.virtual(PhoneSensors.K_PITCH, "俯仰角", "俯仰", "°", -90, 90, G_SENSOR, 1, R.drawable.ic_pid_gauge),
            Pid.virtual(PhoneSensors.K_ROLL, "侧倾角", "侧倾", "°", -90, 90, G_SENSOR, 1, R.drawable.ic_pid_gauge),
            Pid.virtual(PhoneSensors.K_GRADE, "坡度", "坡度", "%", -30, 30, G_SENSOR, 1, R.drawable.ic_pid_speed),
            Pid.virtual(PhoneSensors.K_GX, "横滚角速度", "横滚速", "°/s", -500, 500, G_SENSOR, 1, R.drawable.ic_pid_gauge),
            Pid.virtual(PhoneSensors.K_GY, "俯仰角速度", "俯仰速", "°/s", -500, 500, G_SENSOR, 1, R.drawable.ic_pid_gauge),
            Pid.virtual(PhoneSensors.K_GZ, "偏航角速度", "偏航速", "°/s", -500, 500, G_SENSOR, 1, R.drawable.ic_pid_gauge),
            // 方位角没人看得懂，卡片上直接写「东北 45°」
            Pid.virtual(PhoneSensors.K_HDG, "指南针", "方位", "°", 0, 360, G_SENSOR, 0, R.drawable.ic_pid_gauge),
            Pid.virtual(PhoneSensors.K_ALT, "海拔高度", "海拔", "m", -500, 9000, G_SENSOR, 0, R.drawable.ic_pid_air),
            Pid.virtual(PhoneSensors.K_SAT, "卫星数", "卫星", "颗", 0, 64, G_SENSOR, 0, R.drawable.ic_pid_gauge),
            Pid.virtual(PhoneSensors.K_GSPD, "GNSS 车速", "GPS车速", "km/h", 0, 300, G_SENSOR, 1, R.drawable.ic_pid_speed),
            Pid.virtual(PhoneSensors.K_ACC, "定位精度", "精度", "m", 0, 100, G_SENSOR, 1, R.drawable.ic_pid_gauge),
            Pid.virtual(PhoneSensors.K_PRES, "大气压力", "气压", "hPa", 300, 1100, G_SENSOR, 0, R.drawable.ic_pid_air),
    };

    private static final Map<String, Pid> BY_KEY = new HashMap<String, Pid>();
    private static final Map<Integer, Pid> BY_PID = new HashMap<Integer, Pid>();

    /** 车型库装进来的项；null 表示还没加载过。 */
    private static Pid[] user;
    private static Pid[] merged;

    static {
        for (Pid p : ALL) {
            BY_KEY.put(p.key, p);
            if (p.mode == Pid.MODE_OBD) BY_PID.put(p.pid, p);
        }
    }

    private PidTable() {
    }

    /** 应用启动时调一次，把上次装好的车型数据接进来。 */
    public static synchronized void init(android.content.Context c) {
        if (user != null) return;
        user = DDLib.installed(c);
        rebuild();
    }

    /** 换掉车型库那部分（空数组表示清空）。 */
    public static synchronized void setUser(Pid[] list) {
        user = list == null ? new Pid[0] : list;
        rebuild();
    }

    public static int userCount() {
        return user == null ? 0 : user.length;
    }

    private static void rebuild() {
        int n = user == null ? 0 : user.length;
        merged = new Pid[ALL.length + n];
        System.arraycopy(ALL, 0, merged, 0, ALL.length);
        if (n > 0) System.arraycopy(user, 0, merged, ALL.length, n);
        for (Pid p : ALL) {
            BY_KEY.put(p.key, p);
            if (p.mode == Pid.MODE_OBD) BY_PID.put(p.pid, p);
        }
        for (int i = 0; i < n; i++) BY_KEY.put(user[i].key, user[i]);
    }

    public static Pid[] all() {
        return merged == null ? ALL : merged;
    }

    public static int size() {
        return all().length;
    }

    public static Pid byKey(String key) {
        return BY_KEY.get(key);
    }

    public static Pid byPid(int pid) {
        return BY_PID.get(pid);
    }

    /**
     * 这条命令是不是已经由内置标准参数覆盖。
     * 车型库里常收录「010C 转速」这类和标准 PID 完全相同的项，
     * 装进来会和内置项重复轮询，同一个值占两条往返时间——装的时候直接滤掉。
     */
    public static boolean isBuiltinCmd(String cmd) {
        if (cmd == null) return false;
        String c = cmd.trim().toUpperCase(Locale.US);
        for (Pid p : ALL) {
            if (p.mode == Pid.MODE_OBD && p.key.equals(c)) return true;
        }
        return false;
    }

    /** Mode 22 需要逐条探测的项（只含内置的三电参数）。 */    public static List<Pid> udsList() {
        List<Pid> out = new ArrayList<Pid>();
        for (Pid p : ALL) {
            if (p.mode == Pid.MODE_UDS) out.add(p);
        }
        return out;
    }

    /** 用户从车型库里装进来的项。 */
    public static List<Pid> userList() {
        List<Pid> out = new ArrayList<Pid>();
        if (user == null) return out;
        for (Pid p : user) out.add(p);
        return out;
    }

    /** 位图第 32 位（最后一字节的最低位，即 PID 0x20/0x40/0x60）表示还有下一页。 */
    public static boolean hasNextPage(String resp, int basePid) {
        if (resp == null) return false;
        String h = resp.toUpperCase(Locale.US).replace(" ", "").replace("\r", "").replace("\n", "");
        String head = String.format(Locale.US, "41%02X", basePid);
        int idx = h.indexOf(head);
        if (idx < 0) return false;
        String bits = h.substring(idx + head.length());
        if (bits.length() < 8) return false;
        try {
            int last = Integer.parseInt(bits.substring(6, 8), 16);
            return (last & 0x01) != 0;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    /** 从 "4100BE3FA813" 这类响应里解析出 ECU 支持的标准 PID（只保留表里有的）。 */
    public static List<Pid> parseSupport(String resp, int basePid) {
        List<Pid> out = new ArrayList<Pid>();
        if (resp == null) return out;
        String h = resp.toUpperCase(Locale.US).replace(" ", "").replace("\r", "").replace("\n", "");
        String head = String.format(Locale.US, "41%02X", basePid);
        int idx = h.indexOf(head);
        if (idx < 0) return out;
        String bits = h.substring(idx + head.length());
        if (bits.length() < 8) return out;
        long mask;
        try {
            mask = Long.parseLong(bits.substring(0, 8), 16);
        } catch (NumberFormatException e) {
            return out;
        }
        for (int i = 0; i < 32; i++) {
            if ((mask & (1L << (31 - i))) != 0L) {
                Pid p = byPid(basePid + 1 + i);
                if (p != null) out.add(p);
            }
        }
        return out;
    }
}
