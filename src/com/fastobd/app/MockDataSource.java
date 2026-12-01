package com.fastobd.app;

import java.util.HashMap;
import java.util.Random;

/** 无硬件时的模拟数据源：覆盖整张 PID 表，数值联动且保持物理合理。 */
public class MockDataSource implements DataSource {

    private volatile boolean running;
    private Thread worker;
    private final Random random = new Random(20261127L);

    @Override
    public void start(final Listener listener) {
        if (running) return;
        running = true;
        listener.onStatus("模拟模式运行中 · " + PidTable.size() + " 项参数");
        listener.onLog("MOCK 生成演示数据，无需 OBD 硬件");
        final java.util.List<String> keys = new java.util.ArrayList<String>();
        for (Pid p : PidTable.all()) keys.add(p.key);
        listener.onSupported(keys);

        worker = new Thread(new Runnable() {
            @Override
            public void run() {
                float speed = 0f;
                float rpm = 780f;
                float coolant = 62f;
                float fuelLevel = 68f;
                long tick = 0L;
                while (running) {
                    tick++;
                    double wave = Math.sin(tick / 22.0);
                    double wave2 = Math.sin(tick / 9.0);
                    float target = (float) (34 + 30 * wave);
                    if (target < 0f) target = 0f;
                    speed += (target - speed) * 0.12f;
                    rpm = 760f + speed * 36f + (float) (wave2 * 120) + (float) (random.nextGaussian() * 25);
                    if (rpm < 640f) rpm = 640f;
                    if (rpm > 6300f) rpm = 6300f;
                    coolant += (92f - coolant) * 0.01f;
                    fuelLevel -= 0.0006f;

                    HashMap<String, Float> frame = new HashMap<String, Float>();
                    Pid[] all = PidTable.all();
                    for (int i = 0; i < all.length; i++) {
                        Pid p = all[i];
                        frame.put(p.key, mockValue(p, i, tick, speed, rpm, coolant, fuelLevel, wave2));
                    }
                    listener.onSnapshot(frame);
                    try {
                        Thread.sleep(260L);
                    } catch (InterruptedException e) {
                        return;
                    }
                }
            }
        }, "mock-obd");
        worker.setDaemon(true);
        worker.start();
    }

    private float mockValue(Pid p, int index, long tick, float speed, float rpm,
                            float coolant, float fuelLevel, double wave2) {
        double w = Math.sin(tick / (18.0 + index % 5) + (index % 7) * 0.9);
        if (p.mode == Pid.MODE_UDS) {
            return evValue(p, tick, speed, w);
        }
        switch (p.pid) {
            case 0x0C:
                return rpm;
            case 0x0D:
                return speed;
            case 0x05:
                return coolant;
            case 0x2F:
                return fuelLevel;
            case 0x04:
                return clamp(18f + speed * 0.55f + (float) wave2 * 4f, 0, 100);
            case 0x11:
                return clamp(9f + speed * 0.42f, 0, 100);
            case 0x0F:
                return 28f + (float) (Math.sin(tick / 40.0) * 3.0);
            case 0x10:
                return clamp(2.2f + speed * 0.55f, 0, 200);
            case 0x42:
                return 13.9f + (float) (Math.sin(tick / 30.0) * 0.15);
            case 0x5E:
                return clamp(0.7f + speed * 0.06f, 0, 20);
            case 0xA6:
                return 86234.5f + tick * 0.02f;
            case 0x1F:
                return 1830f + tick * 0.26f;
            case 0x06:
                return (float) (Math.sin(tick / 6.0) * 3.4);
            case 0x07:
                return (float) (Math.sin(tick / 55.0) * 1.8);
            case 0x0E:
                return 12f + (float) (Math.sin(tick / 12.0) * 6.0);
            case 0x43:
                return clamp(20f + speed * 0.7f, 0, 100);
            case 0x45:
                return clamp(4f + speed * 0.25f, 0, 100);
            case 0x61:
                return clamp(8f + speed * 0.9f, -20, 120);
            case 0x62:
                return clamp(6f + speed * 0.85f, -20, 120);
            // ---- 以下几项若按量程取比例会得到明显不真实的数，单独给合理值 ----
            case 0x21:   // 故障灯亮起后行驶距离
                return 0f;
            case 0x30:   // 清码后暖机次数
                return 3f;
            case 0x31:   // 清码后行驶距离
                return 126f;
            case 0x32:   // 蒸发系统蒸汽压力
                return -60f + (float) w * 70f;
            case 0x33:   // 大气压
                return 100.5f + (float) w * 1.2f;
            case 0x3C:
                return 430f + (float) w * 90f;
            case 0x3D:
                return 385f + (float) w * 70f;
            case 0x3E:
                return 350f + (float) w * 60f;
            case 0x46:   // 环境温度
                return 26f + (float) w * 1.5f;
            case 0x51:   // 燃油类型（1 = 汽油）
                return 1f;
            case 0x5B:   // 电池寿命 SOH
                return 96f;
            case 0x63:   // 参考扭矩
                return 220f + (float) w * 8f;
            case 0x64:   // 扭矩百分比
                return clamp(18f + speed * 0.7f, 0, 100);
            case 0x67:   // 冷却液温度传感器
                return coolant + 1.5f + (float) w * 1.5f;
            case 0x6D:   // 燃油压力控制
                return 350f + (float) w * 20f;
            case 0x71:   // 大气压（柴油）
                return 100.5f + (float) w * 1.0f;
            case 0x78:
                return 420f + (float) w * 70f;
            case 0x79:
                return 380f + (float) w * 60f;
            case 0x7A:   // DPF 压差
                return 6.5f + (float) w * 3.5f;
            case 0x7C:   // DPF 温度
                return 380f + (float) w * 60f;
            case 0x7F:   // 发动机总运行时间
                return 42000f + tick * 0.3f;
            default:
                break;
        }

        switch (p.kind) {
            case Pid.K_PCT:
                return clamp(38f + 12f * (float) w, 0, 100);
            case Pid.K_TEMP:
                return 62f + 6f * (float) w;
            case Pid.K_TRIM:
                return 1.6f * (float) w;
            case Pid.K_O2V:
                return 0.55f + 0.22f * (float) w;
            case Pid.K_FUELPRESS:
                return 330f + 25f * (float) w;
            case Pid.K_RAW:
                return p.max <= 30 ? 1f : clamp(p.max * 0.42f + 15f * (float) w, 0, p.max);
            case Pid.K_WORD:
                return 260f + 30f * (float) w;
            case Pid.K_WORD10:
                return 100.5f + 1.0f * (float) w;
            case Pid.K_WORD100:
                return 7f + 3f * (float) w;
            case Pid.K_WORD4:
                return -50f + 60f * (float) w;
            case Pid.K_CAT:
                return 400f + 90f * (float) w;
            case Pid.K_ABSLOAD:
                return 45f + 10f * (float) w;
            case Pid.K_LAMBDA:
                return 0.99f + 0.03f * (float) w;
            case Pid.K_RAIL:
                return 390f + 40f * (float) w;
            case Pid.K_TORQUE:
                return 12f * (float) w;
            case Pid.K_EGT:
                return 410f + 70f * (float) w;
            case Pid.K_DPF:
                return 6f + 3f * (float) w;
            case Pid.K_TIMING:
                return 11f + 5f * (float) w;
            case Pid.K_MAF:
                return clamp(2.5f + speed * 0.5f, 0, 200);
            default:
                return clamp(p.max * 0.4f, p.min, p.max);
        }
    }

    /** 三电（混动 / 纯电）演示值。 */
    private float evValue(Pid p, long tick, float speed, double w) {
        switch (p.pid) {
            case 0xF40D:
                return clamp(66f - (float) (speed * 0.03f) + (float) w * 0.6f, 0, 100);
            case 0xF40E:
                return 396.4f + (float) w * 2.4f;
            case 0xF40F:
                return 42f + speed * 0.35f + (float) w * 6f;
            case 0xF410:
                return 31f + (float) w * 1.6f;
            case 0xF411:
                return 27f + (float) w * 1.4f;
            case 0xF412:
                return 96f;
            case 0xF413:
                return 620f + speed * 46f + (float) w * 40f;
            case 0xF414:
                return 96f + speed * 1.4f + (float) w * 18f;
            case 0xF415:
                return 22.6f + speed * 0.42f + (float) w * 3.2f;
            case 0xF416:   // 0 未充电 / 1 交流慢充 / 2 直流快充
                return 0f;
            case 0xF417:
                return 0f;
            case 0xF418:
                return 0f;
            case 0xF419:
                return 0f;
            case 0xF41A:
                return 13.92f + (float) w * 0.06f;
            case 0xF41B:
                return 168.5f;
            case 0xF41C:
                return 3982f + (float) w * 4f;
            case 0xF41D:
                return 3966f + (float) w * 4f;
            case 0xF41E:
                return 3500f + (float) w * 120f;
            case 0xF41F:
                return -12.4f + (float) w * 5f;
            case 0xF420:
                return 47f + (float) w * 3f;
            case 0xF421:
                return 41f + (float) w * 2.5f;
            case 0xF422:
                return 3f;
            case 0xF423:
                return clamp(388f - speed * 0.02f, 0, 600);
            default:
                return clamp(p.max * 0.4f, p.min, p.max);
        }
    }

    private float clamp(float v, float lo, float hi) {
        return v < lo ? lo : (v > hi ? hi : v);
    }

    @Override
    public void stop() {
        running = false;
        if (worker != null) {
            worker.interrupt();
            worker = null;
        }
    }

    @Override
    public boolean isRunning() {
        return running;
    }

    @Override
    public String describe() {
        return "MOCK · " + PidTable.size() + " 项";
    }
}
