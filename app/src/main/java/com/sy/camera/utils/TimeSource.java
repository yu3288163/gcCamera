package com.sy.camera.utils;

/**
 * 统一时间源：水印显示的时间从这里取，而不是裸用手机系统时钟。
 *
 * 关键点：默认使用手机系统时间（System.currentTimeMillis()），但若成功从网络时间
 * 服务器取得偏移量，则自动叠加偏移，使水印时间 = 真实网络时间。这样即使用户手动
 * 修改了手机时钟，水印时间依然以网络时间为准，无法"以假乱真"。
 *
 * 取偏移是一次性的：offset = 网络时间 - 手机当前时间；之后
 * nowMillis() = 手机时间 + offset，近似等于实时网络时间（秒级误差可忽略）。
 */
public class TimeSource {
    private static long offset = 0;            // 网络时间 - 手机时间
    private static boolean networkVerified = false;

    /** 由 SNTP 客户端在网络线程回调中调用，写入计算出的偏移 */
    public static void setNetworkOffset(long netMillisAtFetch, long localMillisAtFetch) {
        offset = netMillisAtFetch - localMillisAtFetch;
        networkVerified = true;
    }

    /** 当前（网络校准后的）毫秒时间戳 */
    public static long nowMillis() {
        return System.currentTimeMillis() + (networkVerified ? offset : 0);
    }

    /** 水印时间是否经过网络校准（用于验真提示与界面标记） */
    public static boolean isNetworkVerified() {
        return networkVerified;
    }
}
