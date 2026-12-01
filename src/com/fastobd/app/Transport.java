package com.fastobd.app;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/**
 * ELM327 的物理通道抽象：蓝牙 SPP、BLE GATT、WiFi(TCP)、USB(串口) 都实现它。
 * Elm327Client 只认 InputStream / OutputStream，不再关心底下是什么线。
 */
public interface Transport {

    /** 建立通道；失败抛 IOException，消息会直接显示到界面状态栏。 */
    void connect() throws IOException;

    InputStream input() throws IOException;

    OutputStream output() throws IOException;

    void close();

    /** 界面上显示的名字，例如 "BLE OBDII" / "192.168.31.181:35000" / "USB CH340"。 */
    String label();
}
