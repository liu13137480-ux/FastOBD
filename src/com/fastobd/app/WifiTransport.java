package com.fastobd.app;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;

/**
 * WiFi 适配器：ELM327 以太网/WiFi 版通常是裸 TCP 服务端，默认 35000 端口；
 * 连电脑上的模拟器也是这条路（填电脑 IP 即可）。
 */
public class WifiTransport implements Transport {

    private final String host;
    private final int port;
    private final int timeoutMs;
    private Socket socket;

    public WifiTransport(String host, int port, int timeoutMs) {
        this.host = host;
        this.port = port;
        this.timeoutMs = timeoutMs;
    }

    @Override
    public String label() {
        return host + ":" + port;
    }

    @Override
    public void connect() throws IOException {
        Socket s = new Socket();
        s.connect(new InetSocketAddress(host, port), timeoutMs);
        s.setTcpNoDelay(true);
        s.setSoTimeout(0);
        socket = s;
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
        try {
            if (socket != null) socket.close();
        } catch (IOException ignored) {
        }
        socket = null;
    }
}
