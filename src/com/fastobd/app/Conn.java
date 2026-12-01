package com.fastobd.app;

import android.content.Context;
import android.text.TextUtils;

/** 按设置里选的连接方式，造出对应的 Transport。 */
public final class Conn {

    public static final String SPP = "spp";
    public static final String BLE = "ble";
    public static final String WIFI = "wifi";
    public static final String USB = "usb";

    private Conn() {
    }

    public static String typeName(String t) {
        if (BLE.equals(t)) return "Bluetooth BLE";
        if (WIFI.equals(t)) return "WiFi";
        if (USB.equals(t)) return "USB";
        return "Bluetooth SPP";
    }

    public static String describe(Context c) {
        String t = Prefs.connType(c);
        if (WIFI.equals(t)) return Prefs.wifiHost(c) + ":" + Prefs.wifiPort(c);
        if (BLE.equals(t)) {
            String n = Prefs.bleName(c);
            return TextUtils.isEmpty(n) ? Prefs.bleMac(c) : n;
        }
        if (USB.equals(t)) {
            String n = Prefs.usbName(c);
            return TextUtils.isEmpty(n) ? "USB 串口" : n;
        }
        String n = Prefs.lastName(c);
        return TextUtils.isEmpty(n) ? Prefs.lastMac(c) : n;
    }

    /** 当前设置是否已经够连了（WiFi 得有 IP，BLE 得有 MAC）。 */
    public static boolean ready(Context c) {
        String t = Prefs.connType(c);
        if (WIFI.equals(t)) return !TextUtils.isEmpty(Prefs.wifiHost(c));
        if (BLE.equals(t)) return !TextUtils.isEmpty(Prefs.bleMac(c));
        if (USB.equals(t)) return true;
        return !TextUtils.isEmpty(Prefs.lastMac(c));
    }

    public static Transport build(Context c) {
        String t = Prefs.connType(c);
        if (WIFI.equals(t)) {
            return new WifiTransport(Prefs.wifiHost(c), Prefs.wifiPort(c), 6000);
        }
        if (BLE.equals(t)) {
            return new BleTransport(c, Prefs.bleMac(c), Prefs.bleName(c));
        }
        if (USB.equals(t)) {
            return new UsbTransport(c, Prefs.usbName(c));
        }
        return new BtSppTransport(Prefs.lastMac(c), Prefs.lastName(c));
    }
}
