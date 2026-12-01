package com.fastobd.app;

import android.util.Log;

import java.io.InputStream;

/**
 * 极简 root 命令执行器：su -c "cmd"，异步、吞掉输出、失败只写日志。
 * 只给「重启蓝牙释放占用」「重启蓝牙强制重连」这类必须提权的功能用，
 * 调用方自己保证 su 已经授权过。
 */
final class RootShell {

    private static volatile Boolean sRoot;

    private RootShell() {
    }

    /**
     * 是否有可用的 root。命中一次后缓存为 true；
     * 未命中不缓存，避免用户后来在 Magisk 里授权了却要重启 App。
     * 会阻塞（最多约 2.5 秒），别在 UI 线程调。
     */
    static boolean available() {
        Boolean c = sRoot;
        if (c != null && c) return true;
        Process p = null;
        try {
            p = new ProcessBuilder("su", "-c", "id").redirectErrorStream(true).start();
            String out = readAll(p, 2500L);
            boolean ok = out != null && out.contains("uid=0");
            if (ok) sRoot = Boolean.TRUE;
            return ok;
        } catch (Exception e) {
            return false;
        } finally {
            if (p != null) {
                try {
                    p.destroy();
                } catch (Exception ignored) {
                }
            }
        }
    }

    static void exec(final String cmd) {
        new Thread(new Runnable() {
            @Override
            public void run() {
                Process p = null;
                try {
                    p = new ProcessBuilder("su", "-c", cmd)
                            .redirectErrorStream(true)
                            .start();
                    drain(p.getInputStream());
                    Log.i("OBDROOT", "su -c " + cmd + " 已执行");
                } catch (Exception e) {
                    Log.w("OBDROOT", "su -c " + cmd + " 失败: " + e);
                } finally {
                    if (p != null) {
                        try {
                            p.destroy();
                        } catch (Exception ignored) {
                        }
                    }
                }
            }
        }, "obd-root").start();
    }

    /** 同步执行一条 root 命令，等它退出（有上限），返回是否正常结束。 */
    static boolean execSync(String cmd, long timeoutMs) {
        Process p = null;
        try {
            p = new ProcessBuilder("su", "-c", cmd).redirectErrorStream(true).start();
            final InputStream in = p.getInputStream();
            Thread drain = new Thread(new Runnable() {
                @Override
                public void run() {
                    drain(in);
                }
            }, "obd-root-drain");
            drain.setDaemon(true);
            drain.start();
            long deadline = System.currentTimeMillis() + timeoutMs;
            while (System.currentTimeMillis() < deadline) {
                try {
                    p.exitValue();
                    return true;
                } catch (IllegalThreadStateException running) {
                    Thread.sleep(80L);
                }
            }
            return false;
        } catch (Exception e) {
            Log.w("OBDROOT", "su -c " + cmd + " 失败: " + e);
            return false;
        } finally {
            if (p != null) {
                try {
                    p.destroy();
                } catch (Exception ignored) {
                }
            }
        }
    }

    /**
     * 重启蓝牙：先关再开。会短暂断开车载免提和蓝牙音乐（约 4 秒），
     * 调用方必须自己确认用户接受这个副作用。
     * 不同 ROM 的 svc 可能被裁掉，退到 cmd bluetooth_manager。
     */
    static boolean restartBluetooth() {
        if (!available()) return false;
        execSync("svc bluetooth disable 2>/dev/null"
                + " || cmd bluetooth_manager disable 2>/dev/null", 4000L);
        try {
            Thread.sleep(2200L);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        execSync("svc bluetooth enable 2>/dev/null"
                + " || cmd bluetooth_manager enable 2>/dev/null", 4000L);
        Log.i("OBDROOT", "蓝牙已重启");
        return true;
    }

    private static String readAll(final Process p, long timeoutMs) {
        final StringBuilder sb = new StringBuilder();
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                InputStream in = null;
                try {
                    in = p.getInputStream();
                    byte[] buf = new byte[256];
                    int n;
                    while ((n = in.read(buf)) >= 0) {
                        if (sb.length() < 4096) sb.append(new String(buf, 0, n));
                    }
                } catch (Exception ignored) {
                } finally {
                    try {
                        if (in != null) in.close();
                    } catch (Exception ignored) {
                    }
                }
            }
        }, "obd-root-id");
        t.setDaemon(true);
        t.start();
        try {
            t.join(timeoutMs);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        return sb.toString();
    }

    private static void drain(InputStream in) {
        if (in == null) return;
        try {
            byte[] buf = new byte[256];
            while (in.read(buf) >= 0) {
                // 丢掉输出，只为了不让子进程写满管道卡住
            }
        } catch (Exception ignored) {
        } finally {
            try {
                in.close();
            } catch (Exception ignored) {
            }
        }
    }
}
