package com.fastobd.app;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 数据目录：把参数表里的所有项按「5 大类 → 小类」重新组织，供主界面添加、
 * 卡片替换、车型库浏览三处共用同一套分类口径。
 *
 * <p>分类是确定性的、一个项只属于一个 (大类, 小类)，所以天然不会跨类重复；
 * 调用方再叠加「已经显示在格子上的" 这一层过滤，就是完整的去重。</p>
 */
public final class DataCatalog {

    public static final int CAT_OBD = 0;      // 传统 OBD
    public static final int CAT_EV = 1;       // 混动·电车
    public static final int CAT_ADAS = 2;     // 智能驾驶
    public static final int CAT_SENSOR = 3;   // 设备传感器
    public static final int CAT_ROOT = 4;     // Root·协议盒（模块级参数）

    public static final String[] CAT_NAMES = {
            "传统 OBD", "混动 · 电车", "智能驾驶", "设备传感器", "Root · 协议盒"};

    public static final String[] CAT_DESC = {
            "标准 01xx 参数，所有车都有",
            "三电：电池 / 电机 / 充电",
            "转向、轮速、挡位、ADAS（需装载车型）",
            "手机 / 平板自带，不需要适配器",
            "车型库里的模块级参数，按控制器分"};

    private static final String[][] SUBS = {
            // 传统 OBD：直接沿用参数表原有的 6 个分组
            {"发动机", "燃油", "进气", "排放", "电气", "行驶"},
            {"电池", "电机", "充电", "整车"},
            {"转向", "轮速", "挡位", "辅助驾驶", "车身状态"},
            {"加速度", "姿态", "坡度与 G 值", "定位", "环境"},
            {"ECM 发动机", "TCM 变速箱", "ABS/ESP 制动", "BCM 车身", "其他模块"},
    };

    private DataCatalog() {
    }

    public static String[] subcats(int cat) {
        if (cat < 0 || cat >= SUBS.length) return new String[0];
        return SUBS[cat].clone();
    }

    // ---------------- 归类 ----------------

    /** 项属于哪个大类。 */
    public static int catOf(Pid p) {
        if (p == null) return CAT_OBD;
        if (p.group == PidTable.G_SENSOR) return CAT_SENSOR;
        if (p.mode == Pid.MODE_VIRTUAL) {
            return PhoneSensors.isSensorKey(p.key) ? CAT_SENSOR : CAT_OBD;
        }
        if (p.cmd != null || p.group == PidTable.G_USER) {
            return isDriveSignal(p) ? CAT_ADAS : CAT_ROOT;
        }
        if (p.group == PidTable.G_EV || p.mode == Pid.MODE_UDS) return CAT_EV;
        return CAT_OBD;
    }

    /** 项在所属大类里的小类下标。 */
    public static int subOf(Pid p) {
        int cat = catOf(p);
        switch (cat) {
            case CAT_OBD:
                // 参数表分组本来就是 0..5，一一对应
                return Math.max(0, Math.min(5, p.group));
            case CAT_EV:
                return evSub(p.label);
            case CAT_ADAS:
                return adasSub(p.label);
            case CAT_SENSOR:
                return sensorSub(p.key);
            case CAT_ROOT:
                return moduleSub(p.label);
            default:
                return 0;
        }
    }

    private static int evSub(String label) {
        String n = norm(label);
        if (n.contains("充电") || n.contains("DC")) return 2;
        if (n.contains("电机") || n.contains("逆变") || n.contains("回收")) return 1;
        if (n.contains("电池") || n.contains("SOC") || n.contains("单体")
                || n.contains("绝缘") || n.contains("SOH") || n.contains("健康")) return 0;
        return 3;
    }

    private static int adasSub(String label) {
        String n = norm(label);
        if (n.contains("转向") || n.contains("转角") || n.contains("方向盘")
                || n.contains("STEER") || n.contains("SAS")) return 0;
        if (n.contains("轮速") || n.contains("车轮") || n.contains("胎压")
                || n.contains("WHL") || n.contains("WHEEL")) return 1;
        if (n.contains("挡") || n.contains("档") || n.contains("GEAR") || n.contains("PRND")) return 2;
        if (n.contains("LKAS") || n.contains("LKA") || n.contains("ACC") || n.contains("AEB")
                || n.contains("LDA") || n.contains("HDA") || n.contains("巡航")
                || n.contains("车道") || n.contains("ADAS")) return 3;
        return 4;
    }

    private static int sensorSub(String key) {
        if (key == null) return 1;
        if (key.equals(PhoneSensors.K_AX) || key.equals(PhoneSensors.K_AY)
                || key.equals(PhoneSensors.K_AZ)) return 0;
        if (key.equals(PhoneSensors.K_PITCH) || key.equals(PhoneSensors.K_ROLL)
                || key.equals(PhoneSensors.K_GX) || key.equals(PhoneSensors.K_GY)
                || key.equals(PhoneSensors.K_GZ)) return 1;
        if (key.equals(PhoneSensors.K_GRADE) || key.equals(PhoneSensors.K_GLON)
                || key.equals(PhoneSensors.K_GLAT) || key.equals(PhoneSensors.K_GSUM)) return 2;
        if (key.equals(PhoneSensors.K_PRES)) return 4;
        return 3;
    }

    /** 车型库的名字带 [ECM] / [TCM] 这类模块标记，按它分小类最准。 */
    private static int moduleSub(String label) {
        String n = norm(label);
        if (n.contains("ECM") || n.contains("发动机")) return 0;
        if (n.contains("TCM") || n.contains("变速") || n.contains("波箱")) return 1;
        if (n.contains("ABS") || n.contains("ESP") || n.contains("制动") || n.contains("刹车")) return 2;
        if (n.contains("BCM") || n.contains("车身") || n.contains("灯光")
                || n.contains("门") || n.contains("空调")) return 3;
        return 4;
    }

    /** 车型库项里，属于“驾驶相关”的那部分归到智能驾驶，其余归模块参数。 */
    private static boolean isDriveSignal(Pid p) {
        String n = norm(p.label);
        return n.contains("转向") || n.contains("转角") || n.contains("方向盘")
                || n.contains("STEER") || n.contains("SAS")
                || n.contains("轮速") || n.contains("车轮") || n.contains("WHL")
                || n.contains("WHEEL") || n.contains("胎压")
                || n.contains("挡") || n.contains("档") || n.contains("GEAR") || n.contains("PRND")
                || n.contains("LKAS") || n.contains("LKA") || n.contains("ACC")
                || n.contains("AEB") || n.contains("LDA") || n.contains("巡航")
                || n.contains("车道") || n.contains("ADAS")
                || n.contains("刹车") || n.contains("制动") || n.contains("踏板")
                || n.contains("横摆") || n.contains("偏航") || n.contains("YAW")
                || n.contains("ESP") || n.contains("ESC") || n.contains("TCS") || n.contains("ABS");
    }

    private static String norm(String s) {
        return s == null ? "" : s.toUpperCase(Locale.US).replace(" ", "");
    }

    // ---------------- 取项 ----------------

    /** 全部项（含内置 + 车型库 + 传感器）。 */
    public static List<Pid> all() {
        return Arrays.asList(PidTable.all());
    }

    /** 某大类下某小类的项，跳过 exclude 里的 key（已经显示在格子上的）。 */
    public static List<Pid> items(int cat, int sub, Set<String> exclude) {
        List<Pid> out = new ArrayList<Pid>();
        for (Pid p : PidTable.all()) {
            if (exclude != null && exclude.contains(p.key)) continue;
            if (catOf(p) != cat) continue;
            if (sub >= 0 && subOf(p) != sub) continue;
            out.add(p);
        }
        return out;
    }

    /** 某大类下可添加的项数。 */
    public static int count(int cat, Set<String> exclude) {
        return items(cat, -1, exclude).size();
    }

    /** 按给定列表统计某大类下的小类分布，用于车型库只列该车型能读的项。 */
    public static int countIn(List<Pid> src, int cat, Set<String> exclude) {
        if (src == null) return 0;
        int n = 0;
        for (Pid p : src) {
            if (exclude != null && exclude.contains(p.key)) continue;
            if (catOf(p) == cat) n++;
        }
        return n;
    }

    public static List<Pid> itemsIn(List<Pid> src, int cat, int sub, Set<String> exclude) {
        List<Pid> out = new ArrayList<Pid>();
        if (src == null) return out;
        for (Pid p : src) {
            if (exclude != null && exclude.contains(p.key)) continue;
            if (catOf(p) != cat) continue;
            if (sub >= 0 && subOf(p) != sub) continue;
            out.add(p);
        }
        return out;
    }

    // ---------------- 来源角标 ----------------

    /** 卡片右下角那行小字：值从哪来。 */
    public static String sourceOf(Pid p) {
        if (p == null) return "";
        if (PhoneSensors.isSensorKey(p.key)) return "传感器";
        if (p.mode == Pid.MODE_VIRTUAL) return "计算";
        if (p.cmd != null) return "车型库";
        if (p.mode == Pid.MODE_UDS) return "UDS";
        return "OBD";
    }

    /** 更短的写法，窄卡片上用。 */
    public static String sourceShort(Pid p) {
        if (p == null) return "";
        if (PhoneSensors.isSensorKey(p.key)) return "传感器";
        if (p.mode == Pid.MODE_VIRTUAL) return "计算";
        if (p.cmd != null) return "车型库";
        if (p.mode == Pid.MODE_UDS) return "UDS";
        return "OBD";
    }

    /** 把一段 key 列表变成 set，顺便挡掉 null。 */
    public static Set<String> keySet(List<String> keys) {
        Set<String> s = new HashSet<String>();
        if (keys != null) {
            for (String k : keys) {
                if (k != null) s.add(k);
            }
        }
        return s;
    }
}
