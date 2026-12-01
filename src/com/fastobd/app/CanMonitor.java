package com.fastobd.app;

import android.content.Context;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * CAN 总线监听（只读）。
 *
 * <p>用的是 ELM327 的 {@code AT MA}（Monitor All）：适配器把总线上收到的帧原样吐成文本，
 * 我们只解析、不回话。手册明确写了 MA/MR/MT 期间适配器保持静默，不发 ACK 也不发错误帧，
 * 所以监听本身对车是零干扰的——这个功能永远只读，不做发帧。</p>
 *
 * <p><b>为什么是「分片抓拍」而不是一直开着：</b>ELM327 的发送缓冲只有 512 字节
 * （ELM327L 2048），500kbps 总线上 40% 负载就有上千帧/秒，而蓝牙 115200 每秒最多搬
 * 三四百帧。一直开着的结果是几百毫秒就 BUFFER FULL、整段数据全丢。这里改成
 * 抓 300ms → 发一个字符主动停 → 立刻重开，宁可每次丢几十毫秒的缝，也要让表格一直是活的。</p>
 *
 * <p>抓不全是真的，页面上如实显示 BUFFER FULL 次数，不假装全量。</p>
 */
public final class CanMonitor {

    /** 每段监听时长。太长必炸缓冲，太短则开销占比高。 */
    private static final long BURST_MS = 300L;
    /** 段与段之间喘一口，给适配器一点处理时间。 */
    private static final long BURST_GAP_MS = 30L;
    /** 监听中超过这么久一行都没有，就判定适配器不支持/卡死。 */
    private static final long IDLE_LIMIT_MS = 1800L;

    public interface Sink {
        /** 采集线程回调，别在这里碰界面。 */
        void onFrame(CanFrame f);

        void onStatus(String text);

        void onError(String text);

        /** 一段抓拍结束：抓到的帧数、是否撞上 BUFFER FULL。 */
        void onBurst(int frames, boolean bufferFull);
    }

    private final Context app;
    private Transport transport;
    private InputStream in;
    private OutputStream out;

    private volatile boolean running;
    /** 抓完一段、正在等人发命令的间隙：为 true 时暂停 ATMA，让出总线。 */
    private volatile boolean inBurst;
    /** 探针正在独占总线，主循环要停手。 */
    private volatile boolean probing;
    private Thread worker;
    private Sink sink;

    private final byte[] readBuf = new byte[512];
    private final StringBuilder lineBuf = new StringBuilder(64);
    private final CanFrame frame = new CanFrame();

    private long t0;
    private int emptyBursts;
    private int bufferFulls;
    private boolean sawQuestion;
    private String protoText = "";

    public CanMonitor(Context c) {
        this.app = c.getApplicationContext();
    }

    public String protoText() {
        return protoText;
    }

    public int bufferFulls() {
        return bufferFulls;
    }

    public boolean isRunning() {
        return running;
    }

    public void start(Sink s) {
        if (running) return;
        sink = s;
        running = true;
        worker = new Thread(new Runnable() {
            @Override
            public void run() {
                loop();
            }
        }, "can-monitor");
        worker.setDaemon(true);
        worker.start();
    }

    public void stop() {
        running = false;
        closeQuietly();
        if (worker != null) {
            worker.interrupt();
            worker = null;
        }
    }

    // ---------------- 主流程 ----------------

    private void loop() {
        try {
            // 主界面刚被叫停，蓝牙 socket 可能还没完全释放，连不上就等 600ms 再来，
            // 最多三次——比直接弹「连接失败」让用户自己重试靠谱。
            IOException last = null;
            for (int attempt = 0; attempt < 3 && running; attempt++) {
                transport = Conn.build(app);
                if (transport == null) {
                    sink.onError("没有配置适配器，先在设置里选好连接方式");
                    return;
                }
                try {
                    sink.onStatus(attempt == 0 ? "连接 " + transport.label()
                            : "重试连接（第 " + (attempt + 1) + " 次）");
                    transport.connect();
                    in = transport.input();
                    out = transport.output();
                    last = null;
                    break;
                } catch (IOException e) {
                    last = e;
                    closeQuietly();
                    sleep(600);
                }
            }
            if (last != null) throw last;

            if (!init()) return;

            t0 = System.currentTimeMillis();
            sink.onStatus("监听中");
            while (running) {
                if (probing) {
                    sleep(30);
                    continue;
                }
                burst();
                if (running) sleep(BURST_GAP_MS);
            }
            sink.onStatus("已停止");
        } catch (IOException e) {
            if (running) sink.onError(friendly(e.getMessage()));
        } catch (Exception e) {
            if (running) sink.onError(friendly(e.getMessage()));
        } finally {
            closeQuietly();
            running = false;
        }
    }

    /** 初始化：能少发就少发，每一条都要等 OK，免得后面解析错位。 */
    private boolean init() throws IOException {
        at("ATZ", 3500);
        sleep(250);
        at("ATE0", 1500);
        at("ATL0", 1000);
        at("ATS1", 1000);            // 空格要留着，它是分列的唯一依据
        String sp = Elm327Client.atspOf(Prefs.vehProto(app));
        at(sp, 2000);
        // ATSP0（自动）时适配器得先看见一次请求才认协议，否则 ATMA 不收帧
        at("0100", 1800);
        String dpn = at("ATDPN", 1200).trim();
        protoText = describeProto(sp, dpn);
        String ati = at("ATI", 1200).trim();
        sink.onStatus(ati.length() == 0 ? "已连接" : ati);
        at("ATH1", 1000);            // 要 CAN ID
        at("ATCAF0", 1000);          // 关掉自动格式化，否则数据被裁成 8 字节 OEM 格式
        return true;
    }

    /** 抓一段。 */
    private void burst() throws IOException {
        inBurst = true;
        try {
            burstBody();
        } finally {
            inBurst = false;
        }
    }

    private void burstBody() throws IOException {
        int frames = 0;
        boolean bufferFull = false;
        long lastData = System.currentTimeMillis();
        long end = lastData + BURST_MS;

        write("ATMA\r");
        while (running && System.currentTimeMillis() < end) {
            String line = readLine(250);
            long now = System.currentTimeMillis();
            if (line == null) {
                if (now - lastData > IDLE_LIMIT_MS) {
                    stopMonitor();
                    throw new IOException("监听中一直收不到数据，适配器可能不支持或总线没通");
                }
                continue;
            }
            lastData = now;
            if (">".equals(line)) continue;

            String u = line.trim().toUpperCase(Locale.US);
            if (u.startsWith("BUFFER FULL")) {
                bufferFull = true;
                bufferFulls++;
                break;
            }
            if (u.startsWith("STOPPED")) break;
            if (u.startsWith("?")) {
                sawQuestion = true;     // 适配器说「不认识这个命令」
                continue;
            }
            if (u.startsWith("<DATA ERROR") || u.startsWith("CAN ERROR")
                    || u.startsWith("BUS INIT") || u.startsWith("NO DATA")
                    || u.startsWith("SEARCHING") || u.startsWith("UNABLE TO CONNECT")) {
                continue;                       // 系统提示行，不是帧
            }
            if (!parseInto(line, frame)) continue;
            frame.t = now - t0;
            frames++;
            sink.onFrame(frame);
        }

        stopMonitor();

        if (frames == 0) {
            emptyBursts++;
            if (sawQuestion && emptyBursts >= 2) {
                throw new IOException("这个适配器不支持 AT MA 监听（回了 ?），换 OBDLink/STN 系列才行");
            }
            if (emptyBursts >= 4) {
                throw new IOException("连续抓不到 CAN 帧：确认点火已到 ON，且这条总线在 OBD 口 6/14 脚上");
            }
        } else {
            emptyBursts = 0;
        }
        sink.onBurst(frames, bufferFull);
    }

    // ---------------- 探针：暂停监听，问一句，看谁答 ----------------

    /** 一次探针的全部结果。 */
    public static final class Probe {
        public final String cmd;
        public final List<String> raw = new ArrayList<String>();
        public final List<Frame> frames = new ArrayList<Frame>();
        public String note = "";
        public long tookMs;

        Probe(String cmd) {
            this.cmd = cmd;
        }

        public boolean empty() {
            return frames.isEmpty();
        }
    }

    /** 从一帧里拆出来的 CAN 报文。 */
    public static final class Frame {
        public int id;
        public boolean ext;
        public int dlc;
        public int[] data = new int[8];
        public int len;

        public String idHex() {
            return ext ? String.format(Locale.US, "%08X", id)
                    : String.format(Locale.US, "%03X", id);
        }

        public String dataHex() {
            StringBuilder b = new StringBuilder();
            for (int i = 0; i < len; i++) {
                if (i > 0) b.append(' ');
                b.append(String.format(Locale.US, "%02X", data[i]));
            }
            return b.toString();
        }
    }

    /**
     * 发一条命令并收应答。调用期间监听会暂停（适配器必须退出 ATMA 才能接受指令），
     * 返回后自动恢复。
     */
    public Probe probe(String cmd, long timeoutMs) {
        Probe p = new Probe(cmd);
        probing = true;
        try {
            // 等当前这段抓完：它结束时会自己发空格退出 ATMA
            long waitTo = System.currentTimeMillis() + 2500;
            while (inBurst && System.currentTimeMillis() < waitTo) sleep(15);
            stopMonitor();
            sleep(50);
            drainInput();

            long t0 = System.currentTimeMillis();
            write(cmd + "\r");
            long deadline = t0 + timeoutMs;
            while (System.currentTimeMillis() < deadline) {
                String line = readLine(deadline - System.currentTimeMillis());
                if (line == null) break;
                if (">".equals(line)) break;
                String u = line.trim();
                if (u.length() == 0) continue;
                p.raw.add(u);
                Frame f = parseFrame(u);
                if (f != null) p.frames.add(f);
            }
            p.tookMs = System.currentTimeMillis() - t0;
            p.note = explain(p);
        } catch (IOException e) {
            p.note = friendly(e.getMessage());
        } finally {
            probing = false;
        }
        return p;
    }

    /** 把最常见的几种应答翻成人话：能认出 PID 的直接给值。 */
    private static String explain(Probe p) {
        if (p.raw.isEmpty()) return "没有应答（车不理这条命令，或这个模块不在总线上）";
        for (String line : p.raw) {
            String u = line.toUpperCase(Locale.US);
            if (u.startsWith("NO DATA")) return "NO DATA：车没回这条命令，多半不支持";
            if (u.startsWith("?")) return "适配器不认识这条命令";
            if (u.startsWith("STOPPED") || u.startsWith("BUFFER FULL")) continue;
        }
        for (Frame f : p.frames) {
            if (f.len >= 3 && f.data[0] == 0x41) {
                int pid = f.data[1];
                Pid pd = PidTable.byKey(String.format(Locale.US, "01%02X", pid));
                if (pd != null) {
                    int need = Math.min(pd.bytes, f.len - 2);
                    if (need >= pd.bytes) {
                        int[] b = new int[pd.bytes];
                        for (int i = 0; i < pd.bytes; i++) b[i] = f.data[2 + i];
                        float v = pd.decode(b);
                        String unit = pd.unit == null ? "" : " " + pd.unit;
                        return "标准 PID " + String.format(Locale.US, "01%02X", pid)
                                + " → " + pd.label + " = " + pd.format(v) + unit;
                    }
                }
                return "标准 PID " + String.format(Locale.US, "01%02X", pid) + " 有应答";
            }
            if (f.len >= 4 && f.data[0] == 0x62) {
                int did = (f.data[1] << 8) | f.data[2];
                return String.format(Locale.US, "UDS %04X 有应答（%d 字节数据）", did, f.len - 3);
            }
            if (f.len >= 2 && f.data[0] == 0x7F) {
                return String.format(Locale.US,
                        "车明确拒绝了这条命令（7F %02X %02X：不支持 / 需要先解锁）",
                        f.data[1], f.len > 2 ? f.data[2] : 0);
            }
        }
        return "有应答，但不是可解析的数据帧";
    }

    /** 把一行 "7E8 06 41 0C 1A F8 ..." 拆成帧。 */
    private static Frame parseFrame(String line) {
        String[] t = line.trim().split("\\s+");
        if (t.length < 3) return null;
        Frame f = new Frame();
        int i;
        try {
            if (t[0].length() == 3) {
                f.id = Integer.parseInt(t[0], 16);
                f.ext = false;
                i = 1;
            } else if (t[0].length() == 2 && t.length >= 6) {
                // 29 位 ID 会被 ELM327 拆成四段两字符
                f.id = (Integer.parseInt(t[0], 16) << 24)
                        | (Integer.parseInt(t[1], 16) << 16)
                        | (Integer.parseInt(t[2], 16) << 8)
                        | Integer.parseInt(t[3], 16);
                f.ext = true;
                i = 4;
            } else {
                return null;
            }
            f.dlc = Integer.parseInt(t[i], 16);
            i++;
            int n = 0;
            while (i < t.length && n < 8) {
                if (t[i].length() != 2) break;
                f.data[n++] = Integer.parseInt(t[i], 16);
                i++;
            }
            f.len = n;
            return n > 0 ? f : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private void drainInput() {
        try {
            lineBuf.setLength(0);
            if (in == null) return;
            int guard = 0;
            while (in.available() > 0 && guard++ < 40) {
                int n = Math.min(in.available(), readBuf.length);
                if (in.read(readBuf, 0, n) <= 0) break;
            }
        } catch (Exception ignored) {
        }
    }

    /**
     * 扫一遍这车支持哪些标准 PID：从 0100 的 32 位位图开始，一段一段往下问。
     * 六次请求就能把 01 开头全部问完，比逐个试快得多。
     */
    public List<Integer> scanPids() {
        List<Integer> out = new ArrayList<Integer>();
        int base = 0;
        while (base <= 0xA0) {
            Probe p = probe(String.format(Locale.US, "01%02X", base), 1600);
            int[] map = bitmapOf(p, base);
            if (map == null) break;         // 这一段都不支持，后面更不会有
            for (int i = 0; i < 32; i++) {
                if ((map[i / 8] & (0x80 >> (i % 8))) != 0) out.add(base + 1 + i);
            }
            base += 0x20;
        }
        return out;
    }

    private static int[] bitmapOf(Probe p, int base) {
        for (Frame f : p.frames) {
            if (f.len >= 6 && f.data[0] == 0x41 && f.data[1] == base) {
                return new int[]{f.data[2], f.data[3], f.data[4], f.data[5]};
            }
        }
        return null;
    }

    /** 发一个字符让适配器退出监听，再把残留读干净。 */
    private void stopMonitor() {
        if (out == null) return;
        try {
            out.write(' ');
            out.flush();
        } catch (IOException ignored) {
            return;
        }
        long until = System.currentTimeMillis() + 600L;
        while (running && System.currentTimeMillis() < until) {
            String line;
            try {
                line = readLine(120);
            } catch (IOException e) {
                return;
            }
            if (line == null) break;
            if (">".equals(line) || line.trim().toUpperCase(Locale.US).startsWith("STOPPED")) {
                return;
            }
        }
        // 有的固件不认空格，补一个回车收场
        try {
            out.write('\r');
            out.flush();
        } catch (IOException ignored) {
        }
        until = System.currentTimeMillis() + 300L;
        while (running && System.currentTimeMillis() < until) {
            try {
                if (readLine(100) == null) break;
            } catch (IOException e) {
                return;
            }
        }
    }

    // ---------------- 帧解析 ----------------

    /**
     * 解析一行文本帧。
     *
     * <p>ATH1 + ATCAF0 + ATS1 下，ELM 的输出是：
     * 11 位 {@code 7E8 8 06 41 0D 1A 00 00 00}，
     * 29 位 {@code 18 DA F1 10 8 06 41 0D ...}（ID 被拆成四段两字符）。</p>
     */
    private boolean parseInto(String line, CanFrame out) {
        String s = line.trim();
        if (s.length() < 5) return false;
        // 先按空白切；步进不用 regex，几万行下来差不少
        String[] tok = new String[16];
        int n = 0;
        int start = -1;
        for (int i = 0; i <= s.length(); i++) {
            boolean sep = i == s.length() || s.charAt(i) == ' ' || s.charAt(i) == '\t';
            if (sep) {
                if (start >= 0) {
                    if (n < tok.length) tok[n++] = s.substring(start, i);
                    start = -1;
                }
            } else if (start < 0) {
                start = i;
            }
        }
        if (n < 2) return false;

        int id;
        boolean ext;
        int dlc;
        int dataAt;

        if (tok[0].length() == 3 && tok[1].length() == 1) {
            // 11 位：ID(3) + DLC(1) + 数据
            id = hex(tok[0]);
            if (id < 0) return false;
            ext = false;
            dlc = tok[1].charAt(0) - '0';
            dataAt = 2;
        } else if (n >= 5 && tok[0].length() == 2 && tok[1].length() == 2
                && tok[2].length() == 2 && tok[3].length() == 2 && tok[4].length() == 1) {
            // 29 位：ID 四段 + DLC + 数据
            id = (hex(tok[0]) << 24) | (hex(tok[1]) << 16) | (hex(tok[2]) << 8) | hex(tok[3]);
            if (id < 0) return false;
            ext = true;
            dlc = tok[4].charAt(0) - '0';
            dataAt = 5;
        } else {
            return false;
        }
        if (dlc < 0 || dlc > 8) return false;

        int avail = n - dataAt;
        if (avail <= 0) {
            out.set(id, ext, 0, readBuf, 0, 0, 0);
            return true;
        }
        byte[] tmp = new byte[8];
        int got = Math.min(8, avail);
        for (int i = 0; i < got; i++) {
            int v = hex(tok[dataAt + i]);
            if (v < 0) return false;
            tmp[i] = (byte) v;
        }
        out.set(id, ext, Math.min(dlc, got), tmp, 0, got, 0);
        return true;
    }

    private static int hex(String s) {
        int v = 0;
        for (int i = 0; i < s.length(); i++) {
            int d = Character.digit(s.charAt(i), 16);
            if (d < 0) return -1;
            v = (v << 4) | d;
        }
        return v;
    }

    private String describeProto(String sp, String dpn) {
        String p = dpn == null ? "" : dpn.trim();
        if (p.startsWith("A")) p = p.substring(1);
        String name;
        switch (p) {
            case "6": name = "CAN 11/500"; break;
            case "7": name = "CAN 29/500"; break;
            case "8": name = "CAN 11/250"; break;
            case "9": name = "CAN 29/250"; break;
            case "3": name = "ISO 9141"; break;
            case "5": name = "KWP"; break;
            case "0": name = "未识别"; break;
            default: name = p.length() == 0 ? "未知" : p;
        }
        return name;
    }

    // ---------------- 串口小工具 ----------------

    private void write(String s) throws IOException {
        if (out == null) throw new IOException("通道已关闭");
        out.write(s.getBytes("US-ASCII"));
        out.flush();
    }

    private String at(String cmd, long timeoutMs) throws IOException {
        write(cmd + "\r");
        StringBuilder sb = new StringBuilder();
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            String line = readLine(deadline - System.currentTimeMillis());
            if (line == null) break;
            if (">".equals(line)) break;
            if (sb.length() > 0) sb.append('/');
            sb.append(line.trim());
        }
        return sb.toString();
    }

    /**
     * 读一行（\r 结尾）。返回 ">" 表示提示符，null 表示超时。
     * 监听模式下数据是不停的，这里不做整行缓冲以外的任何处理。
     */
    private String readLine(long timeoutMs) throws IOException {
        if (timeoutMs <= 0) timeoutMs = 1;
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            if (in == null) return null;
            int n = in.available();
            if (n <= 0) {
                sleep(2);
                continue;
            }
            if (n > readBuf.length) n = readBuf.length;
            int r = in.read(readBuf, 0, n);
            if (r < 0) {
                sleep(2);
                continue;
            }
            for (int i = 0; i < r; i++) {
                char c = (char) (readBuf[i] & 0xFF);
                if (c == '\r') {
                    if (lineBuf.length() == 0) continue;
                    String s = lineBuf.toString();
                    lineBuf.setLength(0);
                    return s;
                }
                if (c == '>') {
                    if (lineBuf.length() > 0) lineBuf.setLength(0);
                    return ">";
                }
                if (c != '\n') lineBuf.append(c);
                if (lineBuf.length() > 512) lineBuf.setLength(0);   // 花屏时别把内存吃了
            }
        }
        return null;
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private String friendly(String msg) {
        String m = msg == null ? "" : msg;
        if (m.contains("read failed") || m.contains("socket")) {
            return "连接断了（" + m + "）";
        }
        return m.length() == 0 ? "监听失败，原因不明" : m;
    }

    private void closeQuietly() {
        try {
            if (in != null) in.close();
        } catch (Exception ignored) {
        }
        try {
            if (out != null) out.close();
        } catch (Exception ignored) {
        }
        try {
            if (transport != null) transport.close();
        } catch (Exception ignored) {
        }
        in = null;
        out = null;
        transport = null;
    }
}
