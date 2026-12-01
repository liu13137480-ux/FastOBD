package com.fastobd.app;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;

/**
 * ELM327 客户端，通道由 {@link Transport} 决定（蓝牙 SPP / BLE / WiFi / USB）：
 * 1) 初始化 AT 指令；2) 读取 0100/0120/0140/0160 支持位图；
 * 3) 可选探测 Mode 22 三电参数；4) 按实际有应答的 PID 循环采样。
 */
public class Elm327Client implements DataSource {

    /** 轮询单条命令的超时：正常应答几十毫秒，这里只兜「不应答」，不用像探测那样留 2.5 秒。 */
    private static final long POLL_TIMEOUT_MS = 1200L;
    /** 一轮读完歇一下，给适配器处理缓冲（15ms 足够，80ms 会白白拖慢刷新）。 */
    private static final long FRAME_GAP_MS = 15L;
    /** 慢变项（里程/清码后距离/催化器温度/DPF …）每隔几轮读一次，别跟转速水温抢带宽。 */
    private static final int SLOW_EVERY = 4;

    private final Transport transport;
    private final boolean probeEv;
    private volatile boolean running;
    private Thread worker;
    private InputStream input;
    private OutputStream output;
    /** 当前 ATSH 设到哪个模块；空表示还是默认 7DF。 */
    private String curHeader = "";
    /** 用户选的通信协议名（"自动" / "ISO 15765-4 CAN (11/500)" …）。 */
    private final String proto;
    /** 只轮询前 N 项（0 = 全部）。项数直接决定一轮耗时（约 180ms/项）。 */
    private final int pollLimit;
    /** 主界面希望读的 key（可见格子）；空则按常用项优先级取前 N 项。 */
    private final List<String> wantKeys;
    /** 最近一次 ATRV 读到的适配器电压，用于诊断"ECU 是否上电"。 */
    private String adapterVolt = "未知";
    /** 当前占着串口的实例。CAN 监听页要独占总线，靠它把采样停下来。 */
    private static volatile Elm327Client active;

    public Elm327Client(Transport transport) {
        this(transport, true, "自动", 0);
    }

    public Elm327Client(Transport transport, boolean probeEv) {
        this(transport, probeEv, "自动", 0);
    }

    public Elm327Client(Transport transport, boolean probeEv, String proto) {
        this(transport, probeEv, proto, 0);
    }

    public Elm327Client(Transport transport, boolean probeEv, String proto, int pollLimit) {
        this(transport, probeEv, proto, pollLimit, null);
    }

    public Elm327Client(Transport transport, boolean probeEv, String proto, int pollLimit,
                        List<String> wantKeys) {
        this.transport = transport;
        this.probeEv = probeEv;
        this.proto = proto == null ? "自动" : proto;
        this.pollLimit = Math.max(0, pollLimit);
        this.wantKeys = wantKeys == null
                ? new ArrayList<String>() : new ArrayList<String>(wantKeys);
    }

    /**
     * 把设置页选的协议映射成 ELM 的 ATSPn。
     * 之前这个选项只存进偏好、从没真正下发，永远走 ATSP0 自动协商，
     * 自动协商猜错时就会 0100 NODATA（适配器在线但读不到 ECU）。
     */
    private String atspCommand() {
        return atspOf(proto);
    }

    /** 协议名 → ATSPn。CAN 监听页也要按同一个协议进监听，所以抽成静态的。 */
    public static String atspOf(String protoName) {
        String p = protoName == null ? "自动" : protoName;
        // ELM327 的协议号：3=ISO9141-2 5=KWP 6=CAN 11/500 7=CAN 29/500 8=CAN 11/250 9=CAN 29/250
        if (p.startsWith("ISO 15765-4 CAN (11/500)")) return "ATSP6";
        if (p.startsWith("ISO 15765-4 CAN (29/500)")) return "ATSP7";
        if (p.startsWith("ISO 15765-4 CAN (11/250)")) return "ATSP8";
        if (p.startsWith("ISO 15765-4 CAN (29/250)")) return "ATSP9";
        if (p.startsWith("ISO 9141")) return "ATSP3";
        if (p.startsWith("ISO 14230")) return "ATSP5";
        return "ATSP0";
    }

    /** 所选协议是否真的生效：ATDPN 末位就是 ELM 当前报的协议号（A6 = 自动协商到 6）。 */
    private void checkProtoApplied(String sp, String dpn, Listener listener) {
        if (sp == null || dpn == null || sp.length() < 5 || dpn.length() == 0) return;
        if ("ATSP0".equals(sp)) return;
        char want = sp.charAt(sp.length() - 1);
        char got = dpn.charAt(dpn.length() - 1);
        if (want != got) {
            listener.onLog("WARN 协议未按所选生效：期望 " + sp + "，适配器报 " + dpn
                    + "（可能被适配器固件忽略，或该协议下 ECU 无应答）");
        }
    }

    /** 老接口：直接给 mac 就走经典蓝牙 SPP。 */
    public Elm327Client(String deviceName, String mac, boolean probeEv) {
        this(new BtSppTransport(mac, deviceName), probeEv, "自动", 0);
    }

    /** 老接口 + 指定协议。 */
    public Elm327Client(String deviceName, String mac, boolean probeEv, String proto) {
        this(new BtSppTransport(mac, deviceName), probeEv, proto, 0);
    }

    public Elm327Client(String deviceName, String mac, boolean probeEv, String proto, int limit) {
        this(new BtSppTransport(mac, deviceName), probeEv, proto, limit);
    }

    public Elm327Client(String deviceName, String mac, boolean probeEv, String proto, int limit,
                        List<String> wantKeys) {
        this(new BtSppTransport(mac, deviceName), probeEv, proto, limit, wantKeys);
    }

    @Override
    public String describe() {
        return transport == null ? "ELM327" : transport.label();
    }

    @Override
    public boolean isRunning() {
        return running;
    }

    @Override
    public void start(final Listener listener) {
        if (running) return;
        running = true;
        active = this;
        worker = new Thread(new Runnable() {
            @Override
            public void run() {
                connectAndPoll(listener);
            }
        }, "elm327");
        worker.setDaemon(true);
        worker.start();
    }

    private void connectAndPoll(Listener listener) {
        try {
            if (transport == null) {
                listener.onStatus("没有可用的连接通道");
                return;
            }
            listener.onStatus("连接中 " + transport.label());
            transport.connect();
            input = transport.input();
            output = transport.output();
            listener.onLog("LINK 通道已建立 " + transport.label());

            // 与首版(0.1.x，真车实测能读)完全一致：只发这五条，超时也用首版的值。
            // 0.8.6 曾额外发 ATH0/ATCAF1/ATST32，结果本机 ELM 应答错位：
            // 请求 0120 却拿到上一条 0100 的应答(4100BE3EA813)，位图与轮询全废。
            // 带 CAN 头(7E8 06 41xx)不影响解析——两版都是 indexOf("41xx") 找应答。
            at("ATZ", 3500, listener);
            Thread.sleep(250L);
            at("ATE0", 1500, listener);
            at("ATL0", 1000, listener);
            at("ATS0", 1000, listener);
            String sp = atspCommand();
            at(sp, 2000, listener);
            listener.onLog("ELM 版本: " + at("ATI", 1500, listener));
            String dpn = at("ATDPN", 1500, listener);
            listener.onLog("LINK 协议: " + sp + " -> " + dpn);
            checkProtoApplied(sp, dpn, listener);
            // 读 OBD 口电压：发动机没上电/适配器没插好时这里会明显偏低（<12V），
            // 是「AT 全通但 0100 无应答」最快的判别依据。
            adapterVolt = at("ATRV", 1500, listener);
            listener.onLog("LINK 适配器电压: " + adapterVolt);

            List<Pid> supported = discover(listener);
            // 常见场景：先连上 App，再拧钥匙。ECU 未上电时总线上没人应答，
            // 这里不直接退化成默认项，而是每 5 秒重探一次，点火后自动接上。
            if (supported.isEmpty()) {
                listener.onStatus("等待 ECU 上电…");
                listener.onLog("WARN 总线上没有 ECU 应答（适配器 " + adapterVolt
                        + "），多半是点火开关还没到 ON。每 5 秒自动重试。");
                int tries = 0;
                while (running && supported.isEmpty()) {
                    try {
                        Thread.sleep(5000L);
                    } catch (InterruptedException ie) {
                        return;   // 用户点了停止
                    }
                    if (!running) break;
                    tries++;
                    at("ATSP0", 1800, listener);   // 每轮放开自动协商再探
                    supported = discover(listener);
                    if (!supported.isEmpty()) {
                        listener.onLog("INFO 已检测到 ECU 应答，开始采样");
                    } else if (tries % 4 == 0) {
                        adapterVolt = at("ATRV", 1500, listener);
                        listener.onLog("WARN 仍在等待 ECU（已重试 " + tries
                                + " 次，电压 " + adapterVolt + "），请确认点火已到 ON");
                    }
                }
                if (!running) return;
            }
            if (supported.isEmpty()) {
                supported = fallback();
                listener.onLog("WARN 未读到支持位图，退化为 " + supported.size() + " 项默认参数");
            }
            int allSupport = supported.size();
            supported = applyLimit(supported);
            if (supported.size() < allSupport) {
                listener.onLog("INFO 按主界面格子读 " + supported.size() + " 项（车上共 "
                        + allSupport + " 项），其余不轮询，刷新更快");
            }
            listener.onStatus("已连接 · 采样 " + supported.size() + " 项");
            listener.onLog("INFO 可读取 " + supported.size() + " 项参数");
            listener.onLog("INFO 采样策略：常用项每轮刷新，慢变项每 " + SLOW_EVERY
                    + " 轮刷新一次，主参数更快");
            List<String> keys = new ArrayList<String>();
            for (Pid p : supported) keys.add(p.key);
            listener.onSupported(keys);

            HashMap<String, Integer> misses = new HashMap<String, Integer>();
            int cycle = 0;
            int blankStreak = 0;      // 连续多少轮整帧无数据
            boolean recovered = false; // 是否已自动复位过一次
            while (running) {
                HashMap<String, Float> frame = new HashMap<String, Float>();
                List<Pid> stale = new ArrayList<Pid>();
                long frameStart = System.currentTimeMillis();
                // 廉价 ELM 每条 Mode 01 往返约 200ms，32 项全读一轮要 6 秒多。
                // 所以分频：常用项每轮读；慢变项（里程、清码后距离、催化器温度、
                // DPF 等）拆成 4 份轮流读，每轮只多带 1/4，主参数刷新快一倍多。
                boolean firstTurn = (cycle == 0);
                int polled = 0;
                for (int i = 0; i < supported.size() && running; i++) {
                    Pid p = supported.get(i);
                    boolean fast = p.primary || p.cmd != null;   // 车型库项用户自己加的，也算常用
                    // 第一轮全读，先把整屏填满；之后慢变项按轮次交错
                    if (!firstTurn && !fast && (i % SLOW_EVERY) != (cycle % SLOW_EVERY)) continue;
                    polled++;
                    // 车型库的项大多指定了模块地址（7E0 / 7E1 / …），要先把头切过去
                    if (p.canHeader != null && p.canHeader.length() > 0) {
                        useHeader(p.canHeader);
                    } else if (curHeader.length() > 0) {
                        useHeader("");
                    }
                    String cmd = p.cmd == null ? p.key : p.cmd;
                    // 正常应答几十毫秒就回，超时值只影响「不应答」的坏项；
                    // 从 2500 降到 1200，坏项不再拖住整轮。
                    String resp = send(cmd, POLL_TIMEOUT_MS);
                    // 标准 Mode 01 项校验应答头，错位时重读一次（真车慢 ELM 偶发）
                    if (p.mode == Pid.MODE_OBD && resp.indexOf(p.header) < 0) {
                        resp = send(cmd, POLL_TIMEOUT_MS);
                    }
                    float v = parseValue(p, resp);
                    // 前两轮把第一条的收发原样打出来，方便定位"连上但没数据"
                    if (cycle < 2 && polled == 1) {
                        listener.onLog("RX " + cmd + " -> [" + resp + "]");
                    }
                    if (!Float.isNaN(v)) {
                        frame.put(p.key, v);
                        misses.remove(p.key);
                    } else {
                        Integer m = misses.get(p.key);
                        int n = m == null ? 1 : m + 1;
                        misses.put(p.key, n);
                        // 被位图报支持、却一直不回话的项每轮都要白等一次超时，
                        // 连续几次没数据就移出轮询；UDS 项本来就靠"有应答"挑出来，3 次即可。
                        int limit = p.mode == Pid.MODE_UDS ? 3 : (fast ? 6 : 2);
                        if (n >= limit) stale.add(p);
                    }
                }
                if (!stale.isEmpty()) {
                    supported.removeAll(stale);
                    StringBuilder names = new StringBuilder();
                    for (Pid p : stale) {
                        if (names.length() > 0) names.append('、');
                        names.append(p.shortName);
                    }
                    listener.onLog("INFO " + stale.size() + " 项始终无应答，已移出轮询（"
                            + names + "），刷新会更快");
                    List<String> ks = new ArrayList<String>();
                    for (Pid p : supported) ks.add(p.key);
                    listener.onSupported(ks);
                }
                long frameMs = System.currentTimeMillis() - frameStart;
                cycle++;
                if (!frame.isEmpty()) {
                    blankStreak = 0;
                    listener.onSnapshot(frame);
                    if (cycle % 10 == 0) {
                        listener.onLog("POLL " + cycle + " 轮 · " + frame.size() + "/" + polled
                                + " 项 · " + frameMs + "ms/轮 · " + (polled == 0 ? 0 : frameMs / polled)
                                + "ms/条" + (firstTurn ? " · 全量" : ""));
                    }
                } else {
                    blankStreak++;
                    if (cycle <= 3 || blankStreak == 5) {
                        listener.onLog("WARN 第 " + cycle + " 轮无数据（连续 " + blankStreak + " 轮）");
                    }
                    // 连上、位图也读到，却长时间一个应答都没有：多半是 ELM 卡在上次协议状态。
                    // 复位后重新初始化 + 重新探测一次，只对第一次触发，避免死循环。
                    if (blankStreak == 5 && !recovered) {
                        recovered = true;
                        listener.onLog("WARN 连续无应答，正在复位 ELM 并重新协商协议…");
                        try {
                            curHeader = "";
                            at("ATZ", 3500, listener);
                            Thread.sleep(250L);
                            at("ATE0", 1500, listener);
                            at("ATL0", 1000, listener);
                            at("ATS0", 1000, listener);
                            String sp2 = atspCommand();
                            at(sp2, 2000, listener);
                            String dpn2 = at("ATDPN", 1500, listener);
                            listener.onLog("LINK 重协商协议: " + sp2 + " -> " + dpn2);
                            checkProtoApplied(sp2, dpn2, listener);
                            listener.onLog("LINK 适配器电压: " + at("ATRV", 1500, listener));
                            List<Pid> again = discover(listener);
                            if (!again.isEmpty()) {
                                supported = applyLimit(again);
                                misses.clear();
                                List<String> ks = new ArrayList<String>();
                                for (Pid p : supported) ks.add(p.key);
                                listener.onStatus("已连接 · 采样 " + supported.size() + " 项");
                                listener.onSupported(ks);
                            }
                            blankStreak = 0;
                        } catch (IOException e) {
                            listener.onLog("ERR 复位失败: " + e.getMessage());
                        }
                    }
                }
                Thread.sleep(FRAME_GAP_MS);
            }
        } catch (InterruptedException ignored) {
            // 主动停止
        } catch (SecurityException e) {
            listener.onStatus("缺少蓝牙权限");
            listener.onLog("ERR " + e);
        } catch (IOException e) {
            if (running) {
                listener.onStatus("连接断开");
                listener.onLog("ERR " + e.getMessage());
            }
        } catch (Exception e) {
            listener.onStatus("异常: " + e.getClass().getSimpleName());
            listener.onLog("ERR " + e);
        } finally {
            closeQuietly();
            running = false;
            listener.onStatus("已断开");
        }
    }

    private List<Pid> discover(Listener listener) {
        List<Pid> out = new ArrayList<Pid>();
        int[] bases = {0x00, 0x20, 0x40, 0x60};
        for (int base : bases) {
            if (!running) break;
            String cmd = String.format(Locale.US, "01%02X", base);
            String resp;
            String wantHead = String.format(Locale.US, "41%02X", base);
            try {
                resp = send(cmd, 2500);
                // 真车 ELM 偶发应答错位：请求 0120 却拿到上一条 0100 的应答。
                // 校验应答头与命令是否匹配，不匹配就再读一次。
                if (resp.toUpperCase(Locale.US).indexOf(wantHead) < 0) {
                    resp = send(cmd, 2500);
                }
            } catch (IOException e) {
                break;
            }
            listener.onLog("> " + cmd + "   < " + resp);
            // NODATA = 适配器把请求发上总线了，但没有 ECU 回。自动协商模式下最常见，
            // 先按 CAN 11/500（绝大多数 2008 年后的车）强制一次再问，能救回一大半。
            String up = resp.toUpperCase(Locale.US);
            if ((up.indexOf("NODATA") >= 0 || up.indexOf("NO DATA") >= 0)
                    && "ATSP0".equals(atspCommand())) {
                listener.onLog("WARN 自动协商无应答，改试强制 ATSP6 (CAN 11/500)");
                try {
                    at("ATSP6", 2000, listener);
                    resp = send(cmd, 2500);
                    if (resp.toUpperCase(Locale.US).indexOf(wantHead) < 0) {
                        resp = send(cmd, 2500);
                    }
                    listener.onLog("> " + cmd + "(ATSP6)   < " + resp);
                    listener.onLog("LINK 协议: ATSP6 -> " + at("ATDPN", 1500, listener));
                } catch (IOException e) {
                    break;
                }
            }
            List<Pid> page = PidTable.parseSupport(resp, base);
            if (page.isEmpty()) break;   // 该页无支持项，后续页也不必查
            out.addAll(page);
            // 位图说没有下一页就直接收工：常见车 0x60 页都为空，能省 2.5 秒
            if (!PidTable.hasNextPage(resp, base)) break;
        }
        // 三电参数只对新能源有意义。纯油车对 22F4xx 也可能应答——国产车常用统一的
        // UDS 服务，未定义的 DID 会回别的模块数据，套上电池公式就是「电机功率
        // 2355 kW / 电池 -40℃」这种离谱值。
        // 判据：0x5B（高压电池剩余寿命）只有混动/纯电才报；
        //       0x2F 油量 / 0x0A 油压 / 0x3C 催化器温度 只有烧油的车才报。
        boolean hv = supports(out, 0x5B);
        boolean burnsFuel = supports(out, 0x2F) || supports(out, 0x0A) || supports(out, 0x3C);
        if (hv || (!burnsFuel && probeEv)) {
            probeUds(out, listener);
        } else if (burnsFuel) {
            listener.onLog("EV 燃油车（无 01 5B，有油量/油压/催化器），跳过三电探测");
        }

        // 车型库里挑出来的项：用户自己装的，不等位图，直接进轮询（没应答会被自动移出）
        List<Pid> extra = PidTable.userList();
        if (!extra.isEmpty()) {
            int added = 0;
            for (Pid p : extra) {
                boolean dup = false;
                for (Pid q : out) if (q.key.equals(p.key)) dup = true;
                if (!dup) {
                    out.add(p);
                    added++;
                }
            }
            listener.onLog("CAR 车型库参数 " + added + " 项加入采样");
        }
        return out;
    }

    /** 切换 ATSH；空串表示回到默认 7DF。只在变化时发，别拖慢轮询。 */
    private void useHeader(String hdr) {
        String want = hdr == null || hdr.length() == 0 ? "" : hdr.trim().toUpperCase(Locale.US);
        if (want.equals(curHeader)) return;
        try {
            send("ATSH" + (want.length() == 0 ? "7DF" : want), 1500);
            curHeader = want;
        } catch (IOException ignored) {
        }
    }

    /** 支持位图里有没有这个标准 PID。 */
    private boolean supports(List<Pid> list, int pid) {
        for (Pid p : list) {
            if (p.mode == Pid.MODE_OBD && p.pid == pid) return true;
        }
        return false;
    }

    /**
     * 新能源三电参数没有标准支持位图，只能逐条试读，有应答且数值落在合理量程内才留下。
     * 是否调用由 discover 决定，这里不再看 probeEv。
     */
    private void probeUds(List<Pid> out, Listener listener) {
        List<Pid> candidates = PidTable.udsList();
        if (candidates.isEmpty()) return;
        listener.onStatus("探测三电参数…");
        int found = 0;
        for (Pid p : candidates) {
            if (!running) return;
            try {
                String resp = send(p.key, 2500);
                if (!Float.isNaN(parseValue(p, resp))) {
                    out.add(p);
                    found++;
                }
            } catch (IOException e) {
                return;
            }
        }
        listener.onLog("EV 三电参数命中 " + found + "/" + candidates.size() + " 项");
        if (found > 0) {
            listener.onStatus("已连接 · 含 " + found + " 项三电参数");
        }
    }

    private List<Pid> fallback() {
        List<Pid> out = new ArrayList<Pid>();
        for (Pid p : PidTable.all()) {
            if (p.primary && p.mode == Pid.MODE_OBD) out.add(p);
        }
        return out;
    }

    /**
     * 决定只轮询哪几项。
     * 优先按主界面可见格子来：界面上有几个框就读几条，既符合预期，
     * 也把一轮耗时压到最低（一项约 180ms）。
     */
    private List<Pid> applyLimit(List<Pid> list) {
        if (!wantKeys.isEmpty()) {
            List<Pid> picked = new ArrayList<Pid>();
            for (String k : wantKeys) {
                Pid p = PidTable.byKey(k);
                if (p == null || p.mode == Pid.MODE_VIRTUAL) continue;
                if (list.contains(p) && !picked.contains(p)) picked.add(p);
            }
            // 派生项依赖：算百公里油耗必须先有车速和空气流量
            need(picked, list, "010D");
            if (wantKeys.contains("FUELEFF")) need(picked, list, "0110");
            if (!picked.isEmpty()) return picked;
            // 用户选的项当前车一个都不支持，退回按常用项取前 N
        }
        if (pollLimit <= 0 || list.size() <= pollLimit) return list;
        List<Pid> out = new ArrayList<Pid>();
        for (Pid p : list) {
            if (p.primary && out.size() < pollLimit) out.add(p);
        }
        for (Pid p : list) {
            if (out.size() >= pollLimit) break;
            if (!out.contains(p)) out.add(p);
        }
        return out;
    }

    private static void need(List<Pid> picked, List<Pid> supported, String key) {
        Pid p = PidTable.byKey(key);
        if (p != null && supported.contains(p) && !picked.contains(p)) picked.add(p);
    }

    private float parseValue(Pid p, String resp) {
        if (resp == null) return Float.NaN;
        String h = resp.toUpperCase(Locale.US).replace(" ", "").replace("\r", "").replace("\n", "");
        if (h.contains("NODATA") || h.contains("SEARCHING") || h.contains("UNABLE")
                || h.contains("STOPPED") || h.contains("?")) {
            return Float.NaN;
        }
        int idx = h.indexOf(p.header);
        if (idx < 0) return Float.NaN;
        int start = idx + p.header.length();
        if (start + p.bytes * 2 > h.length()) return Float.NaN;
        int[] b = new int[p.bytes];
        for (int i = 0; i < p.bytes; i++) {
            try {
                b[i] = Integer.parseInt(h.substring(start + i * 2, start + i * 2 + 2), 16);
            } catch (NumberFormatException e) {
                return Float.NaN;
            }
        }
        float v = p.decode(b);
        // 三电项最容易张冠李戴：同一个 DID 在别的模块里可能是完全不同的数据，
        // 套上电池/电机公式就会得到 2355 kW 这种值，必须过一遍合理量程。
        if (p.group == PidTable.G_EV && !p.inRange(v)) return Float.NaN;
        return v;
    }

    private String at(String cmd, long timeoutMs, Listener listener) throws IOException {
        String resp = send(cmd, timeoutMs);
        if (resp.length() > 0) listener.onLog("> " + cmd + "   < " + resp);
        return resp;
    }

    private String send(String cmd, long timeoutMs) throws IOException {
        if (output == null || input == null) throw new IOException("通道未就绪");
        // 发新命令前丢掉输入流里上一条的残留字节。真车 ELM 慢应答时，
        // 上一条可能在超时后才到达，若不清理就会被下一条读到（0120 拿到 4100 的错位）。
        try {
            int stale = input.available();
            if (stale > 0) input.skip(stale);
        } catch (Exception ignored) {
        }
        output.write((cmd + "\r").getBytes("US-ASCII"));
        output.flush();
        return readUntilPrompt(timeoutMs);
    }

    private String readUntilPrompt(long timeoutMs) throws IOException {
        StringBuilder sb = new StringBuilder();
        byte[] buf = new byte[256];
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            int n = input.available();
            if (n > 0) {
                if (n > buf.length) n = buf.length;
                int r = input.read(buf, 0, n);
                if (r < 0) continue;          // BLE/USB 的流用 -1 表示"此刻没数据"
                boolean done = false;
                for (int i = 0; i < r; i++) {
                    char c = (char) (buf[i] & 0xFF);
                    if (c == '>') {           // 提示符：这一条应答结束
                        done = true;
                        break;
                    }
                    if (c != '\r' && c != '\n' && c != ' ') sb.append(c);
                }
                if (done) break;
            } else {
                try {
                    Thread.sleep(3L);         // 批量读 + 3ms 轮询，比逐字节读快一截
                } catch (InterruptedException e) {
                    throw new IOException("interrupted");
                }
            }
        }
        return sb.toString().trim();
    }

    private void closeQuietly() {
        try {
            if (input != null) input.close();
        } catch (IOException ignored) {
        }
        try {
            if (output != null) output.close();
        } catch (IOException ignored) {
        }
        try {
            if (transport != null) transport.close();
        } catch (Exception ignored) {
        }
        input = null;
        output = null;
    }

    /** 让占用串口的实例停掉（CAN 监听页进入前调用）。 */
    public static void releaseBus() {
        Elm327Client c = active;
        active = null;
        if (c != null) c.stop();
    }

    @Override
    public void stop() {
        running = false;
        if (active == this) active = null;
        closeQuietly();
        if (worker != null) {
            worker.interrupt();
            worker = null;
        }
    }
}
