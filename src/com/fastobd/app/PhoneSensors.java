package com.fastobd.app;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.location.GnssStatus;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;

import java.util.HashMap;
import java.util.Map;

/**
 * 手机 / 平板自带传感器采集。
 *
 * <p>只做“读”，不做融合滤波到极致：加速度用低通分离重力，再算俯仰/侧倾与坡度；
 * 陀螺仪给原始角速度；GNSS 给速度、航向、海拔、星数。所有值写进一张表，
 * 主界面按 key 取用，取不到就是 --。</p>
 *
 * <p>注意：姿态角是“设备相对地面”的角，不是车辆坐标系。手机横竖放、
 * 支架角度不同，读数会差一个固定偏置——这是物理事实，界面上必须让用户知道。</p>
 */
public final class PhoneSensors implements SensorEventListener, LocationListener {

    /** 传感器数据项 key 与 PidTable 里的定义必须一致。 */
    public static final String K_AX = "SEN_AX";       // 纵向（设备 X）加速度 m/s²
    public static final String K_AY = "SEN_AY";       // 横向（设备 Y）
    public static final String K_AZ = "SEN_AZ";       // 垂直（设备 Z）
    public static final String K_GX = "SEN_GX";       // 绕 X 角速度 °/s
    public static final String K_GY = "SEN_GY";
    public static final String K_GZ = "SEN_GZ";
    public static final String K_PITCH = "SEN_PITCH"; // 俯仰角 °
    public static final String K_ROLL = "SEN_ROLL";   // 侧倾角 °
    public static final String K_GRADE = "SEN_GRADE"; // 坡度 %
    public static final String K_GLON = "SEN_GLON";   // 纵向 G
    public static final String K_GLAT = "SEN_GLAT";   // 侧向 G
    public static final String K_GSUM = "SEN_GSUM";   // 合成 G
    public static final String K_HDG = "SEN_HDG";     // 航向 °
    public static final String K_ALT = "SEN_ALT";     // 海拔 m
    public static final String K_SAT = "SEN_SAT";     // 卫星数
    public static final String K_GSPD = "SEN_GSPD";   // GNSS 速度 km/h
    public static final String K_ACC = "SEN_ACC";     // 定位精度 m
    public static final String K_PRES = "SEN_PRES";   // 气压 hPa

    /** 这 5 项完全靠 GNSS，拿不到时必须说明原因，不能只丢一个「--」。 */
    public static final String[] GNSS_KEYS = {K_HDG, K_ALT, K_SAT, K_GSPD, K_ACC};
    public static final String GNSS_OFF_PERM = "需定位权限";
    public static final String GNSS_OFF_COARSE = "仅大致定位";
    public static final String GNSS_OFF_SWITCH = "定位未开启";

    private static final float G = 9.80665f;
    private static final float LP = 0.90f;            // 重力低通系数

    private static final PhoneSensors INST = new PhoneSensors();

    public static PhoneSensors get() {
        return INST;
    }

    private final Map<String, Float> values = new HashMap<String, Float>();
    private SensorManager sm;
    private LocationManager lm;
    private boolean running;
    private boolean gnssOn;
    /** 非 null 表示 GNSS 现在拿不到数据，值就是给用户看的原因。 */
    private String gnssBlock;

    private final float[] gravity = new float[3];
    private boolean gravityReady;

    private PhoneSensors() {
    }

    public static boolean isSensorKey(String key) {
        return key != null && key.startsWith("SEN_");
    }

    /** 是否是必须靠 GNSS 才有值的项。 */
    public static boolean isGnssKey(String key) {
        if (key == null) return false;
        for (String k : GNSS_KEYS) {
            if (k.equals(key)) return true;
        }
        return false;
    }

    /** 八个方位，从正北开始顺时针。 */
    private static final String[] DIR8 = {"北", "东北", "东", "东南", "南", "西南", "西", "西北"};

    /**
     * 方位角 → 人话。220° 写成「西南 220」，没人会去心算 220 度朝哪边。
     * 8 个方位、每档 45°，按最近的算（22.5° 为界）。
     */
    public static String bearingText(float deg) {
        float d = deg % 360f;
        if (d < 0f) d += 360f;
        int idx = Math.round(d / 45f) % 8;
        int shown = Math.round(d);
        if (shown >= 360) shown = 0;
        return DIR8[idx] + " " + shown;
    }

    /** 精确位置（ACCESS_FINE_LOCATION）。GNSS 星数与速度必须靠它。 */
    public static boolean hasFineLocation(Context c) {
        if (c == null) return false;
        if (Build.VERSION.SDK_INT < 23) return true;
        try {
            return c.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)
                    == PackageManager.PERMISSION_GRANTED;
        } catch (Exception e) {
            return false;
        }
    }

    /** 有定位权限就算（精确或大致）。蓝牙扫描在 Android 11 及以下也用它。 */
    public static boolean hasLocationPerm(Context c) {
        if (c == null) return false;
        if (Build.VERSION.SDK_INT < 23) return true;
        try {
            return c.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)
                    == PackageManager.PERMISSION_GRANTED
                    || c.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION)
                    == PackageManager.PERMISSION_GRANTED;
        } catch (Exception e) {
            return false;
        }
    }

    /** GNSS 现在为什么没数据；null 表示正常（或者还没开始采）。 */
    public String gnssBlockText() {
        return gnssBlock;
    }

    /** 权限或定位开关可能是在设置页 / 系统里改的，回前台时重试一次。 */
    public void retryGnss(Context c) {
        if (c == null) return;
        if (gnssOn) {
            // 已经在采：只检查定位总开关有没有被关掉，关了就把原因写上屏
            try {
                if (lm != null && !lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                    stopGnss();
                    gnssBlock = GNSS_OFF_SWITCH;
                }
            } catch (Exception ignored) {
            }
            return;
        }
        startGnss(c);
    }

    public synchronized Float value(String key) {
        return values.get(key);
    }

    public synchronized Map<String, Float> snapshot() {
        return new HashMap<String, Float>(values);
    }

    public boolean running() {
        return running;
    }

    /** 至少注册上一个传感器才算真的在采。 */
    public void start(Context c) {
        if (running || c == null) return;
        sm = (SensorManager) c.getSystemService(Context.SENSOR_SERVICE);
        if (sm == null) return;
        Sensor acc = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
        Sensor gyr = sm.getDefaultSensor(Sensor.TYPE_GYROSCOPE);
        Sensor pres = sm.getDefaultSensor(Sensor.TYPE_PRESSURE);
        boolean ok = false;
        if (acc != null) ok |= sm.registerListener(this, acc, SensorManager.SENSOR_DELAY_UI);
        if (gyr != null) ok |= sm.registerListener(this, gyr, SensorManager.SENSOR_DELAY_UI);
        if (pres != null) ok |= sm.registerListener(this, pres, SensorManager.SENSOR_DELAY_UI);
        startGnss(c);
        running = ok;
    }

    public void stop() {
        if (sm != null) sm.unregisterListener(this);
        stopGnss();
        running = false;
    }

    private void startGnss(Context c) {
        if (gnssOn) return;
        // 先查权限再调系统接口：没权限时 requestLocationUpdates 会抛
        // SecurityException，被 catch 吞掉的话界面上只会看到永远空着的 --。
        if (!hasLocationPerm(c)) {
            gnssBlock = GNSS_OFF_PERM;
            return;
        }
        if (!hasFineLocation(c)) {
            // 用户只给了「大致位置」：网络定位拿不到星数，速度和航向也不可信，
            // 与其显示 0，不如直接说明。
            gnssBlock = GNSS_OFF_COARSE;
            return;
        }
        try {
            lm = (LocationManager) c.getSystemService(Context.LOCATION_SERVICE);
            if (lm == null) return;
            if (!lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                gnssBlock = GNSS_OFF_SWITCH;
                return;
            }
            lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 1f, this);
            lm.registerGnssStatusCallback(gnssCb, null);
            gnssBlock = null;
            gnssOn = true;
        } catch (SecurityException se) {
            gnssBlock = GNSS_OFF_PERM;
        } catch (Exception ignored) {
        }
    }

    private void stopGnss() {
        if (!gnssOn || lm == null) return;
        try {
            lm.removeUpdates(this);
            lm.unregisterGnssStatusCallback(gnssCb);
        } catch (Exception ignored) {
        }
        gnssOn = false;
    }

    private final GnssStatus.Callback gnssCb = new GnssStatus.Callback() {
        @Override
        public void onSatelliteStatusChanged(GnssStatus status) {
            int used = 0;
            for (int i = 0; i < status.getSatelliteCount(); i++) {
                if (status.usedInFix(i)) used++;
            }
            put(K_SAT, used);
        }
    };

    // ---------------- 传感器回调 ----------------

    @Override
    public void onSensorChanged(SensorEvent e) {
        int t = e.sensor.getType();
        if (t == Sensor.TYPE_ACCELEROMETER) {
            float x = e.values[0], y = e.values[1], z = e.values[2];
            if (!gravityReady) {
                gravity[0] = x;
                gravity[1] = y;
                gravity[2] = z;
                gravityReady = true;
            } else {
                gravity[0] = LP * gravity[0] + (1 - LP) * x;
                gravity[1] = LP * gravity[1] + (1 - LP) * y;
                gravity[2] = LP * gravity[2] + (1 - LP) * z;
            }
            put(K_AX, x);
            put(K_AY, y);
            put(K_AZ, z);
            // 用重力向量算姿态：屏幕朝上为人脸坐标系，俯仰绕 X、侧倾绕 Y
            float gx = gravity[0], gy = gravity[1], gz = gravity[2];
            float norm = (float) Math.sqrt(gx * gx + gy * gy + gz * gz);
            if (norm > 0.1f) {
                float pitch = (float) Math.toDegrees(Math.atan2(-gy, Math.sqrt(gx * gx + gz * gz)));
                float roll = (float) Math.toDegrees(Math.atan2(gx, gz));
                put(K_PITCH, pitch);
                put(K_ROLL, roll);
                // 坡度按俯仰角换算成百分比，限幅 ±30% 免得倒置时爆表
                float grade = (float) (Math.tan(Math.toRadians(pitch)) * 100.0);
                if (grade > 30f) grade = 30f;
                if (grade < -30f) grade = -30f;
                put(K_GRADE, grade);
            }
            float gLong = x / G, gLat = y / G;
            put(K_GLON, gLong);
            put(K_GLAT, gLat);
            put(K_GSUM, (float) Math.sqrt(gLong * gLong + gLat * gLat));
        } else if (t == Sensor.TYPE_GYROSCOPE) {
            put(K_GX, (float) Math.toDegrees(e.values[0]));
            put(K_GY, (float) Math.toDegrees(e.values[1]));
            put(K_GZ, (float) Math.toDegrees(e.values[2]));
        } else if (t == Sensor.TYPE_PRESSURE) {
            put(K_PRES, e.values[0]);
        }
    }

    @Override
    public void onAccuracyChanged(Sensor sensor, int accuracy) {
    }

    // ---------------- GNSS ----------------

    @Override
    public void onLocationChanged(Location loc) {
        if (loc == null) return;
        if (loc.hasSpeed()) put(K_GSPD, loc.getSpeed() * 3.6f);
        // 停着的时候 GPS 报的方位是假的（多数芯片直接给 0，看起来像「正北」）。
        // 所以只在真的在动（>3.6 km/h）时才收下；停车后保留最后一次的行进方向。
        if (loc.hasBearing() && loc.hasSpeed() && loc.getSpeed() > 1.0f) {
            put(K_HDG, loc.getBearing());
        }
        if (loc.hasAltitude()) put(K_ALT, (float) loc.getAltitude());
        if (loc.hasAccuracy()) put(K_ACC, loc.getAccuracy());
    }

    @Override
    public void onStatusChanged(String provider, int status, Bundle extras) {
    }

    @Override
    public void onProviderEnabled(String provider) {
    }

    @Override
    public void onProviderDisabled(String provider) {
    }

    private synchronized void put(String k, float v) {
        if (Float.isNaN(v) || Float.isInfinite(v)) return;
        values.put(k, v);
    }
}
