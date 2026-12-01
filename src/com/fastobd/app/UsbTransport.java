package com.fastobd.app;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.hardware.usb.UsbConstants;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbDeviceConnection;
import android.hardware.usb.UsbEndpoint;
import android.hardware.usb.UsbInterface;
import android.hardware.usb.UsbManager;
import android.os.Build;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/**
 * USB（OTG）串口通道。ELM327 USB 线绝大多数是 CDC-ACM / CH340 / CP2102 / FTDI / PL2303
 * 这几颗芯片，这里按 VID 分别做最小可用的初始化，然后就用 bulk 端点收发。
 */
public class UsbTransport implements Transport {

    public static final String ACTION_USB_PERMISSION = "com.fastobd.app.USB_PERMISSION";

    /** 常见 USB 转串口芯片：{vid, pid, 名字} */
    private static final Object[][] KNOWN = {
            {0x1A86, 0x7523, "CH340"},
            {0x1A86, 0x5523, "CH341"},
            {0x10C4, 0xEA60, "CP2102"},
            {0x0403, 0x6001, "FT232"},
            {0x0403, 0x6015, "FT231"},
            {0x067B, 0x2303, "PL2303"},
            {0x2341, 0x0043, "Arduino"},
    };

    private final Context ctx;
    private final String wantName;
    private UsbDeviceConnection conn;
    private UsbInterface iface;
    private UsbEndpoint epIn;
    private UsbEndpoint epOut;
    private UsbDevice device;
    private Thread pump;
    private volatile boolean running;

    private final LinkedBlockingQueue<Integer> rx = new LinkedBlockingQueue<Integer>();

    public UsbTransport(Context ctx, String deviceName) {
        this.ctx = ctx.getApplicationContext();
        this.wantName = deviceName;
    }

    @Override
    public String label() {
        String chip = device == null ? "" : chipName(device);
        String n = device == null ? wantName : (device.getProductName() == null ? chip : device.getProductName());
        return "USB " + (n == null ? "" : n);
    }

    private static String chipName(UsbDevice d) {
        for (Object[] k : KNOWN) {
            if (d.getVendorId() == (Integer) k[0] && d.getProductId() == (Integer) k[1]) {
                return (String) k[2];
            }
        }
        return String.format("%04X:%04X", d.getVendorId(), d.getProductId());
    }

    private static UsbManager mgr(Context c) {
        return (UsbManager) c.getSystemService(Context.USB_SERVICE);
    }

    /** 列出当前插着的、看起来像串口的设备。返回 {name, chip} */
    public static List<String[]> list(Context c) {
        List<String[]> out = new ArrayList<String[]>();
        UsbManager m = mgr(c);
        if (m == null) return out;
        for (UsbDevice d : m.getDeviceList().values()) {
            if (findEndpoints(d) == null) continue;
            String name = d.getProductName();
            if (name == null || name.length() == 0) name = chipName(d);
            out.add(new String[]{name, chipName(d)});
        }
        return out;
    }

    public static void requestPermission(Context c, UsbDevice d) {
        UsbManager m = mgr(c);
        if (m == null || d == null) return;
        int flags = Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0;
        PendingIntent pi = PendingIntent.getBroadcast(c, 0,
                new Intent(ACTION_USB_PERMISSION).setPackage(c.getPackageName()), flags);
        m.requestPermission(d, pi);
    }

    private static Object[] findEndpoints(UsbDevice d) {
        for (int i = 0; i < d.getInterfaceCount(); i++) {
            UsbInterface it = d.getInterface(i);
            UsbEndpoint in = null, out = null;
            for (int j = 0; j < it.getEndpointCount(); j++) {
                UsbEndpoint ep = it.getEndpoint(j);
                if (ep.getType() != UsbConstants.USB_ENDPOINT_XFER_BULK) continue;
                if (ep.getDirection() == UsbConstants.USB_DIR_IN && in == null) in = ep;
                if (ep.getDirection() == UsbConstants.USB_DIR_OUT && out == null) out = ep;
            }
            if (in != null && out != null) return new Object[]{it, in, out};
        }
        return null;
    }

    private UsbDevice pick() {
        UsbManager m = mgr(ctx);
        if (m == null) return null;
        HashMap<String, UsbDevice> all = m.getDeviceList();
        UsbDevice best = null;
        for (UsbDevice d : all.values()) {
            if (findEndpoints(d) == null) continue;
            String nm = d.getProductName();
            if (wantName != null && wantName.length() > 0 && nm != null && wantName.equals(nm)) {
                return d;
            }
            if (best == null) best = d;
        }
        return best;
    }

    @Override
    public void connect() throws IOException {
        UsbManager m = mgr(ctx);
        if (m == null) throw new IOException("本机没有 USB 服务");
        UsbDevice d = pick();
        if (d == null) throw new IOException("没找到 USB 串口设备（OTG 线插好了吗）");
        if (!m.hasPermission(d)) throw new IOException("USB 未授权，点「授权 USB」再试");
        Object[] eps = findEndpoints(d);
        if (eps == null) throw new IOException("设备没有可用的 bulk 端点");
        iface = (UsbInterface) eps[0];
        epIn = (UsbEndpoint) eps[1];
        epOut = (UsbEndpoint) eps[2];
        conn = m.openDevice(d);
        if (conn == null) throw new IOException("打开 USB 设备失败");
        if (!conn.claimInterface(iface, true)) throw new IOException("占用接口失败（被别的程序占了？）");
        device = d;
        initChip(d, conn);
        running = true;
        pump = new Thread(new Runnable() {
            @Override
            public void run() {
                byte[] buf = new byte[4096];
                while (running) {
                    int n = conn.bulkTransfer(epIn, buf, buf.length, 300);
                    if (n > 0) {
                        for (int i = 0; i < n; i++) rx.offer(buf[i] & 0xFF);
                    }
                }
            }
        }, "usb-rx");
        pump.setDaemon(true);
        pump.start();
    }

    /** 各芯片的初始化：给了就发，失败也不影响后面收发（便宜线经常不理这些请求）。 */
    private void initChip(UsbDevice d, UsbDeviceConnection c) {
        int vid = d.getVendorId();
        try {
            if (d.getInterfaceCount() > 0
                    && d.getInterface(0).getInterfaceClass() == UsbConstants.USB_CLASS_COMM) {
                // CDC-ACM：115200 8N1，然后拉 DTR/RTS
                byte[] line = {0x00, (byte) 0xC2, 0x01, 0x00, 0x08, 0x00, 0x00};
                c.controlTransfer(0x21, 0x20, 0, 0, line, line.length, 400);
                c.controlTransfer(0x21, 0x22, 0x03, 0, null, 0, 400);
            }
            if (vid == 0x1A86) {
                // CH340/CH341：厂商初始化
                c.controlTransfer(0x40, 0xA1, 0x0000, 0x0000, null, 0, 300);
                c.controlTransfer(0x40, 0x9A, 0x1312, 0xD982, null, 0, 300);
                c.controlTransfer(0x40, 0x9A, 0x0F2C, 0x0009, null, 0, 300);
                c.controlTransfer(0x40, 0xA4, 0x00FF, 0x0000, null, 0, 300);
            } else if (vid == 0x0403) {
                // FTDI：复位 + 115200 8N1
                c.controlTransfer(0x40, 0x00, 0x0000, 0, null, 0, 300);
                c.controlTransfer(0x40, 0x03, 0x4138, 0, null, 0, 300);
                c.controlTransfer(0x40, 0x04, 0x0008, 0, null, 0, 300);
            } else if (vid == 0x10C4) {
                // CP210x：使能接口 + 115200 + 8N1
                c.controlTransfer(0x41, 0x00, 0x0001, 0, null, 0, 300);
                c.controlTransfer(0x41, 0x1E, 0x0000, 0, new byte[]{
                        (byte) 0x00, (byte) 0xC2, 0x01, 0x00}, 4, 300);
                c.controlTransfer(0x41, 0x03, 0x0800, 0, null, 0, 300);
            } else if (vid == 0x067B) {
                // PL2303：115200 8N1
                c.controlTransfer(0x21, 0x20, 0, 0,
                        new byte[]{0x00, (byte) 0xC2, 0x01, 0x00, 0x08, 0x00, 0x00}, 7, 300);
                c.controlTransfer(0x21, 0x22, 0x03, 0, null, 0, 300);
            }
        } catch (Exception ignored) {
        }
    }

    private final InputStream in = new InputStream() {
        @Override
        public int read() throws IOException {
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
            if (conn == null || epOut == null) throw new IOException("USB 通道未就绪");
            byte[] part = new byte[len];
            System.arraycopy(b, off, part, 0, len);
            int n = conn.bulkTransfer(epOut, part, len, 1500);
            if (n < 0) throw new IOException("USB 写入失败");
        }
    };

    @Override
    public InputStream input() {
        return in;
    }

    @Override
    public OutputStream output() {
        return out;
    }

    @Override
    public void close() {
        running = false;
        try {
            if (conn != null && iface != null) conn.releaseInterface(iface);
        } catch (Exception ignored) {
        }
        try {
            if (conn != null) conn.close();
        } catch (Exception ignored) {
        }
        conn = null;
        iface = null;
        epIn = null;
        epOut = null;
        rx.clear();
    }
}
