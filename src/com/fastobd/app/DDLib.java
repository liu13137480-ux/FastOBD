package com.fastobd.app;

import android.content.Context;
import android.content.res.AssetManager;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Reader;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.zip.GZIPInputStream;

/**
 * 车型参数库（来源：DriveDeck 云端全量，166 品牌 / 1304 配置 / 12.6 万条 PID）。
 *
 * <p>数据放在 assets/dd2：index.json 是品牌 → 车型 → 组号，g/&lt;组号&gt;.json.gz 是组内 PID。
 * 用户在设置里挑中的项会落到 files/dd_selected.json，下次启动由 {@link PidTable#init} 接回来。</p>
 *
 * <p>index.json 结构（与旧 dd 同构，只是字段变多）：
 * <ul>
 *   <li>brands: [显示名, 配置数, 国别, 中文名, 英文名]</li>
 *   <li>cars:   [车型名, 描述, [组号...], {proto,init,hdr,obd2,exp,rows,dl}]</li>
 *   <li>map:    显示名 → [cars 下标...]</li>
 * </ul>
 * 旧 dd 的 brands 只有两项、cars 只有三项，读的时候都兼容。</p>
 */
public final class DDLib {

    private static final String DIR = "dd2";
    private static final String FILE = "dd_selected.json";

    /** 单位枚举 → 显示文本（DriveDeck 的 UN 字段）。认不出来的留空，不瞎猜。 */
    private static final String[] UNITS = new String[80];

    static {
        for (int i = 0; i < UNITS.length; i++) UNITS[i] = "";
        UNITS[1] = "km/h";
        UNITS[3] = "km";
        UNITS[5] = "kPa";
        UNITS[6] = "rpm";
        UNITS[7] = "°";
        UNITS[8] = "g/s";
        UNITS[10] = "V";
        UNITS[12] = "L/h";
        UNITS[13] = "Nm";
        UNITS[14] = "%";
        UNITS[15] = "°C";
        UNITS[16] = "°C";
        UNITS[17] = "s";
        UNITS[19] = "A";
        UNITS[24] = "L";
        UNITS[36] = "%";
        UNITS[38] = "%";
        UNITS[44] = "ms";
        UNITS[48] = "kPa";
        UNITS[49] = "V";
        UNITS[52] = "kPa";
        UNITS[59] = "A";
        UNITS[62] = "A";
        UNITS[68] = "L/h";
        UNITS[69] = "kPa";
    }

    /** 一个车型配置（品牌下的一个参数集）。 */
    public static final class Car {
        public final String name;
        public final String desc;
        public final int[] groups;
        /** 索引里记的参数行数（含无法解码的），用来在车型列表直接标「N 项参数」。 */
        public final int rows;

        Car(String name, String desc, int[] groups) {
            this(name, desc, groups, 0);
        }

        Car(String name, String desc, int[] groups, int rows) {
            this.name = name;
            this.desc = desc;
            this.groups = groups;
            this.rows = rows;
        }

        public String title() {
            return desc == null || desc.length() == 0 ? name : name + " · " + desc;
        }
    }

    private static JSONObject index;

    private DDLib() {
    }

    private static synchronized JSONObject index(Context c) {
        if (index != null) return index;
        try {
            index = new JSONObject(readAsset(c, DIR + "/index.json"));
        } catch (Exception e) {
            index = new JSONObject();
        }
        return index;
    }

    /** 品牌列表，每项 {显示名, 车型数, 国别, 中文名, 英文名}。旧格式只有前两项，后面补空串。 */
    public static List<String[]> brands(Context c) {
        List<String[]> out = new ArrayList<String[]>();
        try {
            JSONArray arr = index(c).optJSONArray("brands");
            if (arr == null) return out;
            for (int i = 0; i < arr.length(); i++) {
                JSONArray one = arr.optJSONArray(i);
                if (one == null) continue;
                out.add(new String[]{one.optString(0), String.valueOf(one.optInt(1)),
                        one.optString(2, ""), one.optString(3, ""), one.optString(4, "")});
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    /**
     * 按国别分组统计，用于弹窗顶部的国旗筛选项。返回按车型数从多到少排的 {国别, 品牌数}。
     * 中国固定排第一（用户要求），其余按品牌数降序。
     */
    public static List<String[]> countries(Context c) {
        LinkedHashMap<String, Integer> cnt = new LinkedHashMap<String, Integer>();
        for (String[] b : brands(c)) {
            String k = b[2] == null ? "" : b[2];
            if (k.length() == 0) continue;
            Integer n = cnt.get(k);
            cnt.put(k, n == null ? 1 : n + 1);
        }
        List<String[]> out = new ArrayList<String[]>();
        for (java.util.Map.Entry<String, Integer> e : cnt.entrySet()) {
            out.add(new String[]{e.getKey(), String.valueOf(e.getValue())});
        }
        java.util.Collections.sort(out, new java.util.Comparator<String[]>() {
            @Override
            public int compare(String[] a, String[] b) {
                boolean ca = "中国".equals(a[0]);
                boolean cb = "中国".equals(b[0]);
                if (ca != cb) return ca ? -1 : 1;
                int na = Integer.parseInt(a[1]);
                int nb = Integer.parseInt(b[1]);
                if (na != nb) return nb - na;
                return a[0].compareTo(b[0]);
            }
        });
        return out;
    }

    /** 某个品牌下的所有车型配置。 */
    public static List<Car> cars(Context c, String brand) {
        List<Car> out = new ArrayList<Car>();
        if (brand == null || brand.length() == 0) return out;
        try {
            JSONObject map = index(c).optJSONObject("map");
            JSONArray cars = index(c).optJSONArray("cars");
            if (map == null || cars == null) return out;
            JSONArray idx = map.optJSONArray(brand);
            if (idx == null) return out;
            for (int i = 0; i < idx.length(); i++) {
                JSONArray row = cars.optJSONArray(idx.optInt(i));
                if (row == null) continue;
                JSONArray gs = row.optJSONArray(2);
                int[] groups = new int[gs == null ? 0 : gs.length()];
                for (int k = 0; k < groups.length; k++) groups[k] = gs.optInt(k);
                JSONObject meta = row.optJSONObject(3);
                out.add(new Car(row.optString(0, "未命名"), row.optString(1, ""), groups,
                        meta == null ? 0 : meta.optInt("rows", 0)));
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    /**
     * 该车型所有组的 PID。
     *
     * <p>不再按命令去重：车型库里同一条命令常常挂着好几个字段（同一帧的第 4 / 第 6 字节、
     * 不同换算变体 v.1~v.14），按命令去重会把它们当成一项、只剩第一条，这正是
     * 「选了车型却只多出 1 项」的原因。这里改成按「命令 + 模块 + 起始位 + 位宽」区分，
     * 仍然重复的再补序号。</p>
     */
    public static List<Pid> pids(Context c, Car car) {
        List<Pid> out = new ArrayList<Pid>();
        if (car == null) return out;
        LinkedHashMap<String, Pid> seen = new LinkedHashMap<String, Pid>();
        for (int g : car.groups) {
            try {
                JSONArray rows = new JSONArray(readGz(c, DIR + "/g/" + g + ".json.gz"));
                for (int i = 0; i < rows.length(); i++) {
                    JSONArray r = rows.optJSONArray(i);
                    if (r == null) continue;
                    String cmd = normalize(r.optString(0, ""));
                    if (!validCmd(cmd)) continue;
                    int dl = r.optInt(3, 0);
                    if (dl <= 0 || dl > 8) continue;
                    String name = r.optString(10, "").trim();
                    if (name.length() == 0) continue;
                    if (name.length() > 40) name = name.substring(0, 40);
                    String hdr = r.optString(1, "");
                    int un = r.optInt(9, 0);
                    String unit = un >= 0 && un < UNITS.length ? UNITS[un] : "";
                    float mul = (float) r.optDouble(4, 1);
                    float div = (float) r.optDouble(5, 0);
                    float ofs = (float) r.optDouble(6, 0);
                    int bit = r.optInt(7, 0);
                    int sbi = r.optInt(8, 0);
                    // 库里 5603 行换算系数全是 0，解出来永远是 0，直接跳过不占轮询
                    if (mul == 0f && div == 0f) continue;

                    Pid p = Pid.fromDd(cmd, hdr, dl, mul, div, ofs, bit, sbi,
                            name, unit, PidTable.G_USER, iconFor(name));
                    if (seen.containsKey(p.key)) {
                        String base = p.key + "#" + sbi + "-" + bit
                                + "-" + num(mul) + "-" + num(div) + "-" + num(ofs);
                        String key = base;
                        int n = 2;
                        while (seen.containsKey(key)) key = base + "-" + (n++);
                        p = Pid.fromDd(cmd, hdr, dl, mul, div, ofs, bit, sbi,
                                name, unit, PidTable.G_USER, iconFor(name), key);
                    }
                    seen.put(p.key, p);
                }
            } catch (Exception ignored) {
            }
        }
        out.addAll(seen.values());
        return out;
    }

    private static final java.util.HashMap<String, Integer> COUNT_CACHE =
            new java.util.HashMap<String, Integer>();

    /**
     * 该车型真正能装进数据表的条数，跟 pids() 完全同一套过滤和去重，
     * 所以车型列表上写「N 项参数」和点开后的「N 项可选」永远对得上。
     * 索引里的 rows 是源数据行数（含系数不全、命令超长的废行），会偏大。
     */
    public static int pidCount(Context c, Car car) {
        if (car == null) return 0;
        StringBuilder k = new StringBuilder(car.name);
        for (int g : car.groups) k.append('#').append(g);
        String key = k.toString();
        Integer hit = COUNT_CACHE.get(key);
        if (hit != null) return hit;
        int n = pids(c, car).size();
        COUNT_CACHE.put(key, n);
        return n;
    }

    private static String normalize(String s) {
        if (s == null) return "";
        String c = s.trim().toUpperCase(java.util.Locale.US).replace(" ", "");
        if (c.startsWith("0X")) c = c.substring(2);       // 库里 188 行带 0X 前缀
        return c;
    }

    /** 只收 ELM 单帧发得出去的命令：偶数长、全 hex、2~6 个字符（1~3 字节）。 */
    private static boolean validCmd(String c) {
        if (c == null || c.length() < 2 || c.length() > 6 || (c.length() & 1) != 0) return false;
        for (int i = 0; i < c.length(); i++) {
            char ch = c.charAt(i);
            boolean hex = (ch >= '0' && ch <= '9') || (ch >= 'A' && ch <= 'F');
            if (!hex) return false;
        }
        // 单独一个字节（如 "7E0" 这种 CAN 地址被误当命令）没有服务号，跳过
        return true;
    }

    private static String num(float v) {
        if (v == Math.round(v)) return String.valueOf((long) v);
        return String.valueOf(Math.round(v * 1000000f) / 1000000f);
    }

    /**
     * 卡片可选图标：加一项只要在这里补一行，添加表单会自动多出一个可选格。
     * 存盘存的是 key（字符串），不存资源 id——R 里的 id 每次编译都会变，
     * 存 id 升级一次 App 图标就全错位了。
     */
    public static final String[] ICON_KEYS = {"engine", "temp", "fuel", "gauge", "speed",
            "battery", "bolt", "air", "motor", "leaf", "plug", "torque"};
    public static final String[] ICON_NAMES = {"发动机", "温度", "燃油", "仪表", "车速",
            "电池", "电瓶", "进气", "电机", "环保", "插头", "扭矩"};
    public static final int[] ICON_RES = {R.drawable.ic_pid_engine, R.drawable.ic_pid_temp,
            R.drawable.ic_pid_fuel, R.drawable.ic_pid_gauge, R.drawable.ic_pid_speed,
            R.drawable.ic_pid_battery, R.drawable.ic_pid_bolt, R.drawable.ic_pid_air,
            R.drawable.ic_pid_motor, R.drawable.ic_pid_leaf, R.drawable.ic_pid_plug,
            R.drawable.ic_pid_torque};

    /** 图标 key → 资源 id；认不出来返回 0（= 不画图标）。 */
    public static int iconRes(String key) {
        if (key == null || key.length() == 0) return 0;
        for (int i = 0; i < ICON_KEYS.length; i++) {
            if (ICON_KEYS[i].equals(key)) return ICON_RES[i];
        }
        return 0;
    }

    /** 资源 id → 图标 key；0 或认不出来返回空串。 */
    public static String iconKey(int res) {
        if (res == 0) return "";
        for (int i = 0; i < ICON_RES.length; i++) {
            if (ICON_RES[i] == res) return ICON_KEYS[i];
        }
        return "";
    }

    /** 按名字给个图标，纯装饰。中文名匹配不上时作为兜底。 */
    public static int iconFor(String name) {
        String n = name == null ? "" : name.toLowerCase();
        if (n.contains("temp")) return R.drawable.ic_pid_temp;
        if (n.contains("volt") || n.contains("batt")) return R.drawable.ic_pid_bolt;
        if (n.contains("speed") || n.contains("rpm")) return R.drawable.ic_pid_gauge;
        if (n.contains("press") || n.contains("boost")) return R.drawable.ic_pid_air;
        if (n.contains("fuel") || n.contains("inject")) return R.drawable.ic_pid_fuel;
        if (n.contains("torque")) return R.drawable.ic_pid_torque;
        if (n.contains("soc") || n.contains("current")) return R.drawable.ic_pid_battery;
        if (n.contains("motor") || n.contains("power")) return R.drawable.ic_pid_motor;
        if (n.contains("wheel")) return R.drawable.ic_pid_speed;
        return R.drawable.ic_pid_engine;
    }

    // ---------------- 已装项 ----------------

    /** 上次装好的项；没有就返回空数组。 */
    public static Pid[] installed(Context c) {
        ArrayList<Pid> out = new ArrayList<Pid>();
        File f = new File(c.getFilesDir(), FILE);
        if (!f.exists()) return new Pid[0];
        try {
            String text = readFile(f);
            JSONObject root = new JSONObject(text);
            JSONArray rows = root.optJSONArray("pids");
            for (int i = 0; rows != null && i < rows.length(); i++) {
                JSONArray r = rows.optJSONArray(i);
                if (r == null) continue;
                String name = r.optString(8, "");
                // 旧文件只有 10 列，没有图标这一项：按名字猜，保持原样。
                // 新文件第 11 列就算是空串也照用——那是用户主动选的「无图标」。
                int icon = r.length() > 10 ? iconRes(r.optString(10, "")) : iconFor(name);
                out.add(Pid.fromDd(r.optString(0, ""), r.optString(1, ""), r.optInt(2, 1),
                        (float) r.optDouble(3, 1), (float) r.optDouble(4, 0),
                        (float) r.optDouble(5, 0), r.optInt(6, 0), r.optInt(7, 0),
                        name, r.optString(9, ""), PidTable.G_USER, icon));
            }
        } catch (Exception ignored) {
        }
        return out.toArray(new Pid[0]);
    }

    /** 记住当前装的是哪台车，用于界面上显示。 */
    public static String installedLabel(Context c) {
        return Prefs.getString(c, "dd_label", "");
    }

    /** 装入选中的项（覆盖旧的）。 */
    public static void install(Context c, List<Pid> pids, String label) {
        // 装之前先跟内置表校验去重：
        //  1) 命令就是标准 01xx 的，内置已经有，再装一份只会重复轮询；
        //  2) 同一车型里出现完全相同的（命令+模块+名字+单位）只留一条。
        List<Pid> keep = new ArrayList<Pid>();
        java.util.HashSet<String> sig = new java.util.HashSet<String>();
        if (pids != null) {
            for (Pid p : pids) {
                if (p.cmd != null && (p.canHeader == null || p.canHeader.length() == 0)
                        && PidTable.isBuiltinCmd(p.cmd)) continue;
                String s = (p.cmd == null ? "" : p.cmd) + "|"
                        + (p.canHeader == null ? "" : p.canHeader) + "|"
                        + p.label + "|" + p.unit + "|" + p.bit + "|" + p.sbi;
                if (!sig.add(s)) continue;
                keep.add(p);
            }
        }
        pids = keep;
        try {
            JSONArray rows = new JSONArray();
            for (Pid p : pids) {
                JSONArray r = new JSONArray();
                r.put(p.cmd == null ? p.key : p.cmd);
                r.put(p.canHeader == null ? "" : p.canHeader);
                r.put(p.bytes);
                r.put(p.mul);
                r.put(p.div);
                r.put(p.ofs);
                r.put(p.bit);
                r.put(p.sbi);
                r.put(p.label);
                r.put(p.unit);
                r.put(iconKey(p.icon));      // 第 11 列：图标 key，空串表示有意不画图标
                rows.put(r);
            }
            JSONObject root = new JSONObject();
            root.put("version", MainActivity.VERSION);
            root.put("label", label == null ? "" : label);
            root.put("pids", rows);
            File f = new File(c.getFilesDir(), FILE);
            FileOutputStream fo = new FileOutputStream(f);
            OutputStreamWriter w = new OutputStreamWriter(fo, "UTF-8");
            w.write(root.toString());
            w.close();
        } catch (Exception ignored) {
        }
        Prefs.putString(c, "dd_label", label == null ? "" : label);
        PidTable.setUser(pids.toArray(new Pid[0]));
    }

    public static void clear(Context c) {
        File f = new File(c.getFilesDir(), FILE);
        if (f.exists()) f.delete();
        Prefs.putString(c, "dd_label", "");
        PidTable.setUser(new Pid[0]);
    }

    // ---------------- 读资源 ----------------

    private static String readAsset(Context c, String path) throws Exception {
        AssetManager am = c.getAssets();
        InputStream in = am.open(path);
        return slurp(in);
    }

    private static String readGz(Context c, String path) throws Exception {
        InputStream in = new GZIPInputStream(c.getAssets().open(path));
        return slurp(in);
    }

    private static String slurp(InputStream in) throws Exception {
        try {
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
            return new String(bo.toByteArray(), "UTF-8");
        } finally {
            try {
                in.close();
            } catch (Exception ignored) {
            }
        }
    }

    private static String readFile(File f) throws Exception {
        Reader r = new InputStreamReader(new FileInputStream(f), "UTF-8");
        try {
            StringBuilder sb = new StringBuilder();
            char[] buf = new char[4096];
            int n;
            while ((n = r.read(buf)) > 0) sb.append(buf, 0, n);
            return sb.toString();
        } finally {
            try {
                r.close();
            } catch (Exception ignored) {
            }
        }
    }
}
