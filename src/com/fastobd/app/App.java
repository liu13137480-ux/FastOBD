package com.fastobd.app;

import android.app.Application;

/** 应用入口：把上次装好的车型参数在进程启动时接回数据表。 */
public class App extends Application {

    @Override
    public void onCreate() {
        super.onCreate();
        try {
            PidTable.init(this);
        } catch (Exception ignored) {
        }
    }
}
