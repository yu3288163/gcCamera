package com.sy.camera;

import android.content.Context;

/**
 * 兼容旧版水印组件（PrefsUtil 等）的 Context 桥接。
 * 新应用入口为 com.engcamera.EngCameraApp，由其 onCreate 调用 setContext(this)。
 */
public final class CameraApp {
    private static Context context;

    private CameraApp() {}

    public static void setContext(Context ctx) {
        if (ctx != null) context = ctx.getApplicationContext();
    }

    public static Context getContext() {
        return context;
    }
}
