package com.fastobd.app;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** 最新一帧数据的全局快照，供悬浮栏和桌面小组件读取。 */
public final class ObdDataStore {

    private static final Map<String, Float> VALUES = new ConcurrentHashMap<String, Float>();
    private static volatile long stamp = 0L;

    private ObdDataStore() {
    }

    public static void push(Map<String, Float> values) {
        if (values == null || values.isEmpty()) return;
        VALUES.putAll(values);
        stamp = System.currentTimeMillis();
    }

    public static float get(String key, float def) {
        Float v = VALUES.get(key);
        return v == null ? def : v;
    }

    /** 没有数据时返回 null，供悬浮栏显示 "--"。 */
    public static Float find(String key) {
        return VALUES.get(key);
    }

    public static long stamp() {
        return stamp;
    }

    public static boolean fresh(long maxAgeMs) {
        return stamp > 0 && System.currentTimeMillis() - stamp <= maxAgeMs;
    }

    public static String text(String key, int decimals, float def) {
        float v = get(key, def);
        return decimals <= 0
                ? String.valueOf(Math.round(v))
                : String.format(java.util.Locale.US, "%." + decimals + "f", v);
    }
}
