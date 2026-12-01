package com.fastobd.app;

import java.util.HashMap;
import java.util.List;

/** 数据来源抽象：真实 ELM327 或内置模拟数据，统一回调整帧快照。 */
public interface DataSource {

    void start(Listener listener);

    void stop();

    boolean isRunning();

    String describe();

    interface Listener {
        void onStatus(String status);

        void onLog(String line);

        /** key 形如 "010C"，value 为已解码的物理量。 */
        void onSnapshot(HashMap<String, Float> values);

        /** 本车 ECU 实际支持的 PID key 列表，完成握手后回调一次。 */
        void onSupported(List<String> keys);
    }
}
