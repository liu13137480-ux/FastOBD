package com.fastobd.app;

import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCallback;
import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.BluetoothGattDescriptor;
import android.bluetooth.BluetoothGattService;
import android.bluetooth.BluetoothManager;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanResult;
import android.bluetooth.le.ScanSettings;
import android.content.Context;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/**
 * BLE（低功耗蓝牙）通道。
 * 常见 ELM327 BLE 模块的透传特征值：HM-10 系 FFE0/FFE1、Nordic UART 6E400001/2/3、
 * 18F0 系 2AF0、FFF0 系 FFF1/FFF2。这里按这几组自动嗅探，谁有写+通知就用谁。
 */
public class BleTransport implements Transport {

    private static final UUID CCCD = UUID.fromString("00002902-0000-1000-8000-00805F9B34FB");

    private static final UUID[] SVC_ORDER = {
            UUID.fromString("0000ffe0-0000-1000-8000-00805f9b34fb"),
            UUID.fromString("6e400001-b5a3-f393-e0a9-e50e24dcca9e"),
            UUID.fromString("000018f0-0000-1000-8000-00805f9b34fb"),
            UUID.fromString("0000fff0-0000-1000-8000-00805f9b34fb"),
            UUID.fromString("0000ff00-0000-1000-8000-00805f9b34fb"),
    };

    private final Context ctx;
    private final String mac;
    private final String devName;

    private BluetoothGatt gatt;
    private BluetoothGattCharacteristic writeChar;
    private BluetoothGattCharacteristic notifyChar;
    private int mtu = 23;

    private final LinkedBlockingQueue<Integer> rx = new LinkedBlockingQueue<Integer>();
    private final CountDownLatch ready = new CountDownLatch(1);
    private volatile String fail;
    private volatile boolean closed;

    public BleTransport(Context ctx, String mac, String name) {
        this.ctx = ctx.getApplicationContext();
        this.mac = mac;
        this.devName = name;
    }

    @Override
    public String label() {
        return devName == null || devName.length() == 0 ? "BLE " + mac : devName;
    }

    @SuppressLint("MissingPermission")
    @Override
    public void connect() throws IOException {
        BluetoothManager bm = (BluetoothManager) ctx.getSystemService(Context.BLUETOOTH_SERVICE);
        BluetoothAdapter adapter = bm == null ? null : bm.getAdapter();
        if (adapter == null) throw new IOException("本机没有蓝牙适配器");
        if (!adapter.isEnabled()) throw new IOException("蓝牙未开启");
        adapter.cancelDiscovery();

        BluetoothDevice device = adapter.getRemoteDevice(mac);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            gatt = device.connectGatt(ctx, false, callback, BluetoothDevice.TRANSPORT_LE);
        } else {
            gatt = device.connectGatt(ctx, false, callback);
        }
        if (gatt == null) throw new IOException("无法建立 GATT 连接");

        boolean ok;
        try {
            ok = ready.await(18, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            close();
            throw new IOException("已取消");
        }
        if (!ok) {
            close();
            throw new IOException("BLE 连接超时（服务未就绪）");
        }
        if (fail != null) {
            close();
            throw new IOException(fail);
        }
    }

    private final BluetoothGattCallback callback = new BluetoothGattCallback() {
        @SuppressLint("MissingPermission")
        @Override
        public void onConnectionStateChange(BluetoothGatt g, int status, int newState) {
            if (newState == BluetoothGatt.STATE_CONNECTED) {
                g.requestConnectionPriority(BluetoothGatt.CONNECTION_PRIORITY_HIGH);
                g.discoverServices();
            } else if (newState == BluetoothGatt.STATE_DISCONNECTED) {
                if (!closed) {
                    fail = "BLE 已断开";
                    ready.countDown();
                }
            }
        }

        @Override
        public void onServicesDiscovered(BluetoothGatt g, int status) {
            if (status != BluetoothGatt.GATT_SUCCESS) {
                fail = "服务发现失败(" + status + ")";
                ready.countDown();
                return;
            }
            if (!pickCharacteristics(g)) {
                fail = "这台设备没有可写的透传特征值";
                ready.countDown();
                return;
            }
            enableNotify(g);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                g.requestMtu(185);
            }
            ready.countDown();
        }

        @Override
        public void onMtuChanged(BluetoothGatt g, int newMtu, int status) {
            if (status == BluetoothGatt.GATT_SUCCESS && newMtu > mtu) mtu = newMtu;
        }

        @SuppressLint("MissingPermission")
        @Override
        public void onCharacteristicChanged(BluetoothGatt g, BluetoothGattCharacteristic ch, byte[] value) {
            push(value);
        }

        @SuppressWarnings("deprecation")
        @Override
        public void onCharacteristicChanged(BluetoothGatt g, BluetoothGattCharacteristic ch) {
            push(ch.getValue());
        }
    };

    private void push(byte[] v) {
        if (v == null) return;
        for (byte b : v) rx.offer(b & 0xFF);
    }

    @SuppressLint("MissingPermission")
    private boolean pickCharacteristics(BluetoothGatt g) {
        List<BluetoothGattService> services = g.getServices();
        if (services == null) return false;

        List<BluetoothGattService> ordered = new ArrayList<BluetoothGattService>();
        for (UUID want : SVC_ORDER) {
            BluetoothGattService s = g.getService(want);
            if (s != null) ordered.add(s);
        }
        for (BluetoothGattService s : services) {
            if (!ordered.contains(s)) ordered.add(s);
        }

        for (BluetoothGattService s : ordered) {
            BluetoothGattCharacteristic w = null;
            BluetoothGattCharacteristic n = null;
            for (BluetoothGattCharacteristic c : s.getCharacteristics()) {
                int p = c.getProperties();
                boolean canWrite = (p & BluetoothGattCharacteristic.PROPERTY_WRITE) != 0
                        || (p & BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) != 0;
                boolean canNotify = (p & BluetoothGattCharacteristic.PROPERTY_NOTIFY) != 0
                        || (p & BluetoothGattCharacteristic.PROPERTY_INDICATE) != 0;
                if (canWrite && w == null) w = c;
                if (canNotify && n == null) n = c;
                if (canWrite && canNotify && w == c && n == null) n = c;
            }
            if (w != null && n != null) {
                writeChar = w;
                notifyChar = n;
                return true;
            }
        }
        return false;
    }

    @SuppressLint("MissingPermission")
    private void enableNotify(BluetoothGatt g) {
        try {
            g.setCharacteristicNotification(notifyChar, true);
            BluetoothGattDescriptor d = notifyChar.getDescriptor(CCCD);
            if (d != null) {
                boolean indicate = (notifyChar.getProperties()
                        & BluetoothGattCharacteristic.PROPERTY_INDICATE) != 0
                        && (notifyChar.getProperties()
                        & BluetoothGattCharacteristic.PROPERTY_NOTIFY) == 0;
                d.setValue(indicate ? BluetoothGattDescriptor.ENABLE_INDICATION_VALUE
                        : BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE);
                g.writeDescriptor(d);
            }
        } catch (SecurityException ignored) {
        }
    }

    private final InputStream in = new InputStream() {
        @Override
        public int read() throws IOException {
            if (closed) return -1;
            try {
                Integer v = rx.poll(400, TimeUnit.MILLISECONDS);
                return v == null ? -1 : v;
            } catch (InterruptedException e) {
                throw new IOException("interrupted");
            }
        }

        @Override
        public int available() {
            return rx.size();
        }
    };

    private final OutputStream out = new OutputStream() {
        @Override
        public void write(int b) throws IOException {
            write(new byte[]{(byte) b}, 0, 1);
        }

        @Override
        public void write(byte[] b, int off, int len) throws IOException {
            if (writeChar == null || gatt == null) throw new IOException("BLE 通道未就绪");
            int chunk = Math.max(20, mtu - 3);
            int pos = 0;
            while (pos < len) {
                int n = Math.min(chunk, len - pos);
                byte[] part = new byte[n];
                System.arraycopy(b, off + pos, part, 0, n);
                if (!writeOnce(part)) throw new IOException("BLE 写入失败");
                pos += n;
                try {
                    Thread.sleep(8L);
                } catch (InterruptedException e) {
                    throw new IOException("interrupted");
                }
            }
        }
    };

    @SuppressLint("MissingPermission")
    private boolean writeOnce(byte[] part) {
        BluetoothGattCharacteristic c = writeChar;
        boolean noResp = (c.getProperties()
                & BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) != 0
                && (c.getProperties() & BluetoothGattCharacteristic.PROPERTY_WRITE) == 0;
        int type = noResp
                ? BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
                : BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT;
        try {
            if (Build.VERSION.SDK_INT >= 33) {
                int r = gatt.writeCharacteristic(c, part, type);
                return r == BluetoothGatt.GATT_SUCCESS;
            }
            c.setWriteType(type);
            c.setValue(part);
            return gatt.writeCharacteristic(c);
        } catch (SecurityException e) {
            return false;
        }
    }

    @Override
    public InputStream input() {
        return in;
    }

    @Override
    public OutputStream output() {
        return out;
    }

    @SuppressLint("MissingPermission")
    @Override
    public void close() {
        closed = true;
        try {
            if (gatt != null) {
                gatt.disconnect();
                gatt.close();
            }
        } catch (Exception ignored) {
        }
        gatt = null;
        writeChar = null;
        notifyChar = null;
        rx.clear();
        ready.countDown();
    }

    // ---------------- 扫描 ----------------

    public interface ScanListener {
        void onFound(String name, String mac, int rssi);

        void onDone(String error);
    }

    /** 扫 BLE 设备 durationMs 毫秒，按 mac 去重回调。 */
    @SuppressLint("MissingPermission")
    public static void scan(Context ctx, final long durationMs, final ScanListener l) {
        final BluetoothManager bm = (BluetoothManager) ctx.getSystemService(Context.BLUETOOTH_SERVICE);
        final BluetoothAdapter adapter = bm == null ? null : bm.getAdapter();
        if (adapter == null || !adapter.isEnabled()) {
            l.onDone("蓝牙未开启");
            return;
        }
        final BluetoothLeScanner scanner = adapter.getBluetoothLeScanner();
        if (scanner == null) {
            l.onDone("本机不支持 BLE 扫描");
            return;
        }
        final Handler h = new Handler(Looper.getMainLooper());
        final Map<String, Boolean> seen = new LinkedHashMap<String, Boolean>();
        final ScanCallback cb = new ScanCallback() {
            @Override
            public void onScanResult(int type, ScanResult r) {
                BluetoothDevice d = r.getDevice();
                String mac = d == null ? null : d.getAddress();
                if (mac == null || seen.containsKey(mac)) return;
                seen.put(mac, Boolean.TRUE);
                String nm = r.getScanRecord() == null ? null : r.getScanRecord().getDeviceName();
                if (nm == null || nm.length() == 0) nm = d.getName();
                l.onFound(nm == null ? "" : nm, mac, r.getRssi());
            }

            @Override
            public void onScanFailed(int errorCode) {
                l.onDone("扫描失败 " + errorCode);
            }
        };
        try {
            ScanSettings st = new ScanSettings.Builder()
                    .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build();
            scanner.startScan(null, st, cb);
        } catch (Exception e) {
            l.onDone("扫描启动失败: " + e.getMessage());
            return;
        }
        h.postDelayed(new Runnable() {
            @Override
            public void run() {
                try {
                    scanner.stopScan(cb);
                } catch (Exception ignored) {
                }
                l.onDone(null);
            }
        }, durationMs);
    }

    /** 供设置页列历史设备用。 */
    public static List<String[]> knownBle(Context ctx) {
        List<String[]> out = new LinkedList<String[]>();
        try {
            BluetoothManager bm = (BluetoothManager) ctx.getSystemService(Context.BLUETOOTH_SERVICE);
            BluetoothAdapter a = bm == null ? null : bm.getAdapter();
            if (a == null) return out;
            for (BluetoothDevice d : a.getBondedDevices()) {
                out.add(new String[]{d.getAddress(), d.getName() == null ? "" : d.getName()});
            }
        } catch (SecurityException ignored) {
        }
        return out;
    }
}
