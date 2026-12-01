package com.fastobd.app;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothSocket;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.reflect.Method;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 经典蓝牙串口（SPP），大部分 ELM327 蓝牙适配器走这条。
 *
 * <p>连接顺序（与行业通用做法一致，不能颠倒）：
 * <ol>
 *   <li>insecure RFCOMM：跳过配对、不弹系统配对框，覆盖绝大多数廉价 ELM327；</li>
 *   <li>secure RFCOMM：给 OBDLink MX+ 这类要求加密连接的原厂适配器；</li>
 *   <li>反射固定通道 1 / 2：山寨模块 SDP 记录残缺、只监听硬编码通道时用。</li>
 * </ol>
 *
 * <p>每一步都有硬超时。{@code BluetoothSocket.connect()} 本身没有超时参数，
 * 对端不在时会永久阻塞，必须另起线程并在超时后 close 打断，否则整个连接线程挂死。
 *
 * <p>失败会用 {@link #C_TIMEOUT} 这类前缀标出类别，上层据此决定「换 BLE / 重试 / 重启蓝牙」。
 */
public class BtSppTransport implements Transport {

    private static final UUID SPP_UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB");

    /** 连接超时，对端不在时能立刻判定，不用干等。 */
    private static final long TIMEOUT_UUID_MS = 4200L;
    private static final long TIMEOUT_CHANNEL_MS = 3200L;

    /** 失败分类前缀。 */
    public static final String C_TIMEOUT = "[TIMEOUT]";
    public static final String C_AUTH = "[AUTH]";
    public static final String C_BUSY = "[BUSY]";
    public static final String C_NOSVC = "[NOSVC]";
    public static final String C_SLEEP = "[SLEEP]";
    public static final String C_OFFLINE = "[OFFLINE]";
    public static final String C_OTHER = "[OTHER]";

    private final String mac;
    private final String name;
    private BluetoothSocket socket;

    public BtSppTransport(String mac, String name) {
        this.mac = mac;
        this.name = name;
    }

    @Override
    public String label() {
        return name == null || name.length() == 0 ? "SPP " + mac : name;
    }

    /** 取异常里的分类前缀，没有则归到 OTHER。 */
    public static String codeOf(Throwable t) {
        if (t == null) return C_OTHER;
        String m = t.getMessage();
        if (m == null) return C_OTHER;
        for (String c : new String[]{C_TIMEOUT, C_AUTH, C_BUSY, C_NOSVC, C_SLEEP, C_OFFLINE, C_OTHER}) {
            if (m.startsWith(c)) return c;
        }
        return C_OTHER;
    }

    @Override
    public void connect() throws IOException {
        BluetoothAdapter adapter = BluetoothAdapter.getDefaultAdapter();
        if (adapter == null) throw new IOException(C_OFFLINE + " 本机没有蓝牙适配器");
        if (!adapter.isEnabled()) throw new IOException(C_OFFLINE + " 蓝牙未开启");
        try {
            adapter.cancelDiscovery();
        } catch (Exception ignored) {
        }
        BluetoothDevice device;
        try {
            device = adapter.getRemoteDevice(mac);
        } catch (Exception e) {
            throw new IOException(C_OTHER + " 设备地址无效 " + mac);
        }

        IOException last = null;

        // ① insecure：不配对、不弹框
        try {
            openUuid(device, false);
            return;
        } catch (IOException e) {
            last = e;
            close();
        }
        String code = codeOf(last);
        if (C_OFFLINE.equals(code)) throw last;
        if (C_NOSVC.equals(code)) {
            // 对端没有串口服务，八成是 BLE 适配器，别在 SPP 上继续耗时间
            throw new IOException(C_NOSVC + " 对端没有 SPP 串口服务（可能是 BLE 设备）");
        }

        // ② secure：要求加密连接的原厂适配器
        sleepQuietly(350L);
        try {
            openUuid(device, true);
            return;
        } catch (IOException e) {
            last = e;
            close();
        }
        if (C_OFFLINE.equals(codeOf(last))) throw last;

        // ③ 反射固定通道
        for (int ch = 1; ch <= 2; ch++) {
            sleepQuietly(280L);
            try {
                openChannel(device, ch);
                return;
            } catch (IOException e) {
                last = e;
                close();
            }
        }
        throw last == null ? new IOException(C_OTHER + " SPP 连接失败") : last;
    }

    private void openUuid(BluetoothDevice d, boolean secure) throws IOException {
        BluetoothSocket s = null;
        try {
            s = secure
                    ? d.createRfcommSocketToServiceRecord(SPP_UUID)
                    : d.createInsecureRfcommSocketToServiceRecord(SPP_UUID);
            connectWithTimeout(s, TIMEOUT_UUID_MS, secure ? "安全通道" : "直连通道");
            socket = s;
        } catch (SecurityException e) {
            closeQuietly(s);
            throw new IOException(C_AUTH + " 缺少蓝牙连接权限");
        } catch (IOException e) {
            closeQuietly(s);
            throw e;
        }
    }

    private void openChannel(BluetoothDevice d, int ch) throws IOException {
        BluetoothSocket s;
        try {
            Method m = d.getClass().getMethod("createInsecureRfcommSocket", int.class);
            s = (BluetoothSocket) m.invoke(d, ch);
        } catch (Exception e) {
            throw new IOException(C_OTHER + " 通道 " + ch + " 不可用");
        }
        if (s == null) throw new IOException(C_OTHER + " 通道 " + ch + " 为空");
        try {
            connectWithTimeout(s, TIMEOUT_CHANNEL_MS, "通道 " + ch);
            socket = s;
        } catch (SecurityException e) {
            closeQuietly(s);
            throw new IOException(C_AUTH + " 缺少蓝牙连接权限");
        } catch (IOException e) {
            closeQuietly(s);
            throw e;
        }
    }

    /** 在独立线程里 connect，超时就 close 把阻塞打断。 */
    private void connectWithTimeout(final BluetoothSocket s, long timeoutMs, String phase)
            throws IOException {
        final AtomicReference<Throwable> err = new AtomicReference<Throwable>();
        final CountDownLatch done = new CountDownLatch(1);
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    s.connect();
                } catch (Throwable e) {
                    err.set(e);
                } finally {
                    done.countDown();
                }
            }
        }, "spp-connect");
        t.setDaemon(true);
        t.start();
        try {
            if (!done.await(timeoutMs, TimeUnit.MILLISECONDS)) {
                closeQuietly(s);
                done.await(500L, TimeUnit.MILLISECONDS);
                throw new IOException(C_TIMEOUT + " " + phase + "超时（"
                        + (timeoutMs / 1000) + " 秒无应答）");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            closeQuietly(s);
            throw new IOException(C_OTHER + " 已取消");
        }
        Throwable e = err.get();
        if (e != null) throw translate(e, phase);
    }

    /** 把底层各种奇怪 message 归成四类，方便上层判断该重试还是该换协议。 */
    private IOException translate(Throwable e, String phase) {
        if (e instanceof SecurityException) {
            return new IOException(C_AUTH + " 缺少蓝牙连接权限");
        }
        String m = e.getMessage() == null ? e.toString() : e.getMessage();
        String low = m.toLowerCase(Locale.US);
        if (low.contains("service discovery")) {
            return new IOException(C_NOSVC + " " + phase + "服务发现失败（对端无串口服务）");
        }
        if (low.contains("socket closed") || low.contains("broken pipe")
                || low.contains("connection reset") || low.contains("econnreset")
                || low.contains("connection refused") || low.contains("busy")) {
            return new IOException(C_BUSY + " " + phase + "被拒绝或已被占用: " + m);
        }
        if (low.contains("read failed") || low.contains("socket might closed")
                || low.contains("not ready") || low.contains("not connected")) {
            return new IOException(C_SLEEP + " " + phase + "适配器未就绪: " + m);
        }
        if (low.contains("timeout") || low.contains("timed out")) {
            return new IOException(C_TIMEOUT + " " + phase + "超时: " + m);
        }
        if (low.contains("permission") || low.contains("not authorized")) {
            return new IOException(C_AUTH + " " + phase + "未授权: " + m);
        }
        if (e instanceof IOException) {
            return new IOException(C_OTHER + " " + phase + ": " + m);
        }
        return new IOException(C_OTHER + " " + phase + ": " + e);
    }

    private static void closeQuietly(BluetoothSocket s) {
        if (s == null) return;
        try {
            s.close();
        } catch (Exception ignored) {
        }
    }

    private static void sleepQuietly(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    @Override
    public InputStream input() throws IOException {
        if (socket == null) throw new IOException("通道未就绪");
        return socket.getInputStream();
    }

    @Override
    public OutputStream output() throws IOException {
        if (socket == null) throw new IOException("通道未就绪");
        return socket.getOutputStream();
    }

    @Override
    public void close() {
        closeQuietly(socket);
        socket = null;
    }
}
